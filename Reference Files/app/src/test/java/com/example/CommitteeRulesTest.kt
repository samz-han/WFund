package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.model.CommitteeRulesData
import com.example.ui.reports.ReportsScreen
import com.example.ui.theme.AmanahTheme
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.CommitteeRulesPdfGenerator
import com.example.util.PdfCanvasBackend
import com.example.util.WhatsAppShareHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

private class RulesTestPdfCanvasBackend : PdfCanvasBackend {
    private val bitmaps = mutableListOf<Bitmap>()

    override fun beginPage(width: Int, height: Int, pageNumber: Int): Canvas {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmaps.add(bmp)
        return Canvas(bmp)
    }

    override fun endPage() {}

    override fun writeTo(file: File) {
        file.writeBytes("%PDF-1.4\n%pages=${bitmaps.size}\n".toByteArray())
    }

    override fun close() {
        bitmaps.forEach { it.recycle() }
        bitmaps.clear()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CommitteeRulesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var vmStore: ViewModelStore

    private fun createVm(): AmanahViewModel = ViewModelProvider(
        vmStore,
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = AmanahViewModel(app) as T
        }
    )[AmanahViewModel::class.java]

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        vmStore = ViewModelStore()
        AppDatabase.resetInstanceForTesting()
        app.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        app.deleteDatabase("amanah_circle.db")
    }

    @After
    fun tearDown() {
        vmStore.clear()
        AppDatabase.resetInstanceForTesting()
        app.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        app.deleteDatabase("amanah_circle.db")
    }

    private fun idleBriefly() {
        Thread.sleep(25)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun committeeRulesData_containsAll12NumberedSectionsInUrduAndEnglishWith5thDueDate() {
        val numbered = CommitteeRulesData.sections.filter { it.number != null }
        assertEquals(12, numbered.size)
        assertEquals((1..12).toList(), numbered.mapNotNull { it.number })

        CommitteeRulesData.sections.forEach { sec ->
            assertTrue("Urdu title blank for ${sec.id}", sec.urduTitle.isNotBlank())
            assertTrue("English title blank for ${sec.id}", sec.englishTitle.isNotBlank())
            assertTrue("Urdu paragraphs empty for ${sec.id}", sec.urduParagraphs.isNotEmpty())
            assertTrue("English paragraphs empty for ${sec.id}", sec.englishParagraphs.isNotEmpty())
        }

        val urduFull = CommitteeRulesData.buildShareableRulesText(isUrdu = true)
        val englishFull = CommitteeRulesData.buildShareableRulesText(isUrdu = false)
        assertTrue(urduFull.contains("5 تاریخ"))
        assertTrue(englishFull.contains("5th of every month"))
    }

    @Test
    fun committeeRulesPdf_generatesValidMultiPageUrduAndEnglishPdfsWithinMargins() {
        val urduRes = CommitteeRulesPdfGenerator.generateRulesPdfFile(
            context = app,
            isUrdu = true,
            backend = RulesTestPdfCanvasBackend()
        )
        assertNotNull(urduRes.file)
        assertTrue(urduRes.file!!.exists())
        assertTrue(urduRes.pageCount >= 2)
        val leftBound = urduRes.margin - 0.5f
        val rightBound = urduRes.pageWidth - urduRes.margin + 0.5f
        val urduOut = urduRes.drawnSpans.filter { it.left < leftBound || it.right > rightBound }
        assertTrue("Urdu spans exceeded bounds: ${urduOut.take(5)}", urduOut.isEmpty())
        urduRes.file.delete()

        val enRes = CommitteeRulesPdfGenerator.generateRulesPdfFile(
            context = app,
            isUrdu = false,
            backend = RulesTestPdfCanvasBackend()
        )
        assertNotNull(enRes.file)
        assertTrue(enRes.file!!.exists())
        assertTrue(enRes.pageCount >= 2)
        val enOut = enRes.drawnSpans.filter { it.left < leftBound || it.right > rightBound }
        assertTrue("English spans exceeded bounds: ${enOut.take(5)}", enOut.isEmpty())
        enRes.file.delete()
    }

    @Test
    fun whatsappReminder_mentionsFifthOfEveryMonthDueDate() {
        val msg = WhatsAppShareHelper.buildMonthlyUnpaidMessage(
            monthName = "September 2026",
            unpaidMembers = listOf("Ali" to 1000L),
            totalOutstanding = 1000L
        )
        assertTrue(msg.contains("5th of every month"))
    }

    @Test
    fun reportsScreen_opensUrduRulesViewerAndSwitchesToEnglish() {
        val vm = createVm()
        composeRule.setContent {
            AmanahTheme {
                ReportsScreen(viewModel = vm)
            }
        }
        composeRule.waitForIdle()
        idleBriefly()

        composeRule.onNodeWithTag("report_card_rules").assertIsDisplayed()
        composeRule.onNodeWithTag("rules_view_btn").performClick()
        composeRule.waitForIdle()
        idleBriefly()

        composeRule.onNodeWithTag("committee_rules_dialog").assertIsDisplayed()
        assertTrue(
            composeRule.onAllNodesWithText("امانہ سرکل کا تعارف اور مقصد", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        composeRule.onNodeWithTag("rules_lang_english_btn").performClick()
        composeRule.waitForIdle()
        idleBriefly()

        assertTrue(
            composeRule.onAllNodesWithText("Introduction & Purpose of Amanah Circle", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        composeRule.onNodeWithTag("rules_dialog_close_btn").performClick()
        composeRule.waitForIdle()
        idleBriefly()
        assertEquals(0, composeRule.onAllNodesWithText("Introduction & Purpose of Amanah Circle", substring = true).fetchSemanticsNodes().size)
    }
}
