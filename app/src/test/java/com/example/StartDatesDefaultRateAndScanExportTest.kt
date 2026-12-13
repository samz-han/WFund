package com.example

import android.app.Application
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import android.os.Environment
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.repository.AmanahRepository
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.DateUtils
import com.example.util.DocumentStorageHelper
import com.example.util.JoiningFormGenerator
import com.example.util.PdfCanvasBackend
import com.example.util.ScanShareAndExportHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar

private class ScanExportTestPdfCanvasBackend : PdfCanvasBackend {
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
class StartDatesDefaultRateAndScanExportTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: AmanahRepository

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        AppDatabase.resetInstanceForTesting()
        context.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = AmanahRepository(db)
        DocumentStorageHelper.deleteAllDocuments(context)
    }

    @After
    fun tearDown() {
        db.close()
        AppDatabase.resetInstanceForTesting()
        context.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.deleteDatabase("amanah_circle.db")
        context.deleteDatabase("migration_v3_rate_keep.db")
        DocumentStorageHelper.deleteAllDocuments(context)
    }

    private fun monthToMidMillis(yearMonth: String): Long {
        val parts = yearMonth.split("-")
        return Calendar.getInstance().apply {
            set(parts[0].toInt(), parts[1].toInt() - 1, 15, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun defaultRate_is1000OnFreshDb_andPreservesSaved1500OnUpgradedDb() = runBlocking {
        // Fresh DB with no saved rate defaults to Rs. 1,000
        assertEquals(1_000L, repository.getRateForMonth(DateUtils.getCurrentYearMonth()))

        val store = ViewModelStore()
        val vm = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = AmanahViewModel(app) as T
            }
        )[AmanahViewModel::class.java]
        assertEquals(1_000L, vm.currentRate.value)
        store.clear()

        // Existing committee migrated from v3 with saved 1,500 keeps 1,500 instead of reverting to 1,000
        val dbName = "migration_v3_rate_keep.db"
        context.deleteDatabase(dbName)
        val now = System.currentTimeMillis()
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `members` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `fullName` TEXT NOT NULL, `phoneNumber` TEXT NOT NULL, `cnic` TEXT, `joiningDate` INTEGER NOT NULL, `monthlyContribution` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, `documentScanUri` TEXT, `remarks` TEXT, `exitDate` INTEGER, `dueFromMonth` TEXT)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `contributions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memberId` INTEGER NOT NULL, `yearMonth` TEXT NOT NULL, `amountDue` INTEGER NOT NULL, `amountPaid` INTEGER NOT NULL, `paymentDate` INTEGER, `paymentMethod` TEXT NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT, `isSettled` INTEGER NOT NULL DEFAULT 0)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_contributions_memberId_yearMonth` ON `contributions` (`memberId`, `yearMonth`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `loans` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memberId` INTEGER NOT NULL, `loanAmount` INTEGER NOT NULL, `loanDate` INTEGER NOT NULL, `loanReason` TEXT, `monthlyInstallment` INTEGER NOT NULL, `repaymentDurationMonths` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `totalRepaid` INTEGER NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `loan_repayments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `loanId` INTEGER NOT NULL, `memberId` INTEGER NOT NULL, `amount` INTEGER NOT NULL, `repaymentDate` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `remarks` TEXT, `forYearMonth` TEXT NOT NULL DEFAULT '')")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `amount` INTEGER NOT NULL, `date` INTEGER NOT NULL, `memberId` INTEGER, `paymentMethod` TEXT NOT NULL, `description` TEXT NOT NULL, `remarks` TEXT, `referenceId` INTEGER, `linkedContributionIds` TEXT)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `treasury` (`id` INTEGER NOT NULL, `cashBalance` INTEGER NOT NULL, `bankBalance` INTEGER NOT NULL, `isInitialized` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `contribution_rates` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `effectiveFromMonth` TEXT NOT NULL, `amount` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                        db.execSQL("INSERT INTO `members` (`fullName`, `phoneNumber`, `joiningDate`, `monthlyContribution`, `isActive`) VALUES ('Existing Member', '03001110000', $now, 1500, 1)")
                    }
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        helper.writableDatabase.close()

        val upgradedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6
            )
            .allowMainThreadQueries()
            .build()
        val upgradedRepo = AmanahRepository(upgradedDb)
        assertEquals(1_500L, upgradedRepo.getRateForMonth(DateUtils.getCurrentYearMonth()))
        upgradedDb.close()
    }

    @Test
    fun sameMonthStartAndBackdatedStart_createsPastUnpaidRowsAndUpdatesSafely() = runBlocking {
        repository.setOpeningBalances(50_000L, 50_000L)
        val currentYm = DateUtils.getCurrentYearMonth()
        val prevYm = DateUtils.getPreviousMonth(currentYm)
        val twoMonthsAgoYm = DateUtils.getPreviousMonth(prevYm)
        val threeMonthsAgoYm = DateUtils.getPreviousMonth(twoMonthsAgoYm)

        repository.changeMonthlyAmount(1_500L, "0000-01")
        repository.changeMonthlyAmount(2_000L, prevYm)

        val joinMillis = monthToMidMillis(twoMonthsAgoYm)
        // Same-month start = twoMonthsAgoYm -> creates UNPAID rows for [twoMonthsAgoYm, prevYm, currentYm]
        val memberId = repository.addMember(
            name = "Same Month Starter",
            phone = "03001234567",
            cnic = null,
            monthlyContribution = 2_000L,
            joiningDate = joinMillis,
            dueFromMonth = twoMonthsAgoYm
        )

        val member = repository.getMember(memberId)!!
        assertEquals(joinMillis, member.joiningDate)
        assertEquals(twoMonthsAgoYm, member.dueFromMonth)

        val contribs = db.contributionDao().getContributionsForMember(memberId).first().associateBy { it.yearMonth }
        assertEquals(setOf(twoMonthsAgoYm, prevYm, currentYm), contribs.keys)
        assertEquals(1_500L, contribs[twoMonthsAgoYm]!!.amountDue)
        assertEquals(2_000L, contribs[prevYm]!!.amountDue)
        assertEquals(2_000L, contribs[currentYm]!!.amountDue)
        assertTrue(contribs.values.all { it.status == PaymentStatus.UNPAID.name && it.amountPaid == 0L })

        // Pay prevYm, then shift dueFromMonth earlier to threeMonthsAgoYm -> creates threeMonthsAgoYm UNPAID while keeping prevYm PAID
        repository.recordContributionPayment(memberId, prevYm, 2_000L, PaymentMethod.CASH)
        repository.updateMemberDetails(member.copy(dueFromMonth = threeMonthsAgoYm))

        val afterEarlier = db.contributionDao().getContributionsForMember(memberId).first().associateBy { it.yearMonth }
        assertTrue(afterEarlier.containsKey(threeMonthsAgoYm))
        assertEquals(PaymentStatus.UNPAID.name, afterEarlier[threeMonthsAgoYm]!!.status)
        assertEquals(PaymentStatus.PAID.name, afterEarlier[prevYm]!!.status)

        // Move dueFromMonth forward to prevYm -> deletes untouched UNPAID rows before prevYm (threeMonthsAgoYm, twoMonthsAgoYm)
        repository.updateMemberDetails(member.copy(dueFromMonth = prevYm))
        val afterLater = db.contributionDao().getContributionsForMember(memberId).first().associateBy { it.yearMonth }
        assertFalse(afterLater.containsKey(threeMonthsAgoYm))
        assertFalse(afterLater.containsKey(twoMonthsAgoYm))
        assertEquals(PaymentStatus.PAID.name, afterLater[prevYm]!!.status)
    }

    @Test
    fun highResolutionScan_preservesCrispColorAndNormalizesExifOrientation() {
        // 1. Large 3200x1800 color image scales cleanly to max edge 2400px in crisp JPEG
        val tempDir = File(context.cacheDir, "test_scans").apply { mkdirs() }
        val bigSource = File(tempDir, "big_source.png")
        val bigBmp = Bitmap.createBitmap(3200, 1800, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(12, 110, 76))
        }
        FileOutputStream(bigSource).use { bigBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bigBmp.recycle()

        val savedMemberScan = DocumentStorageHelper.saveDocumentFromFile(context, bigSource, 42L)
        assertNotNull(savedMemberScan)
        val outBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(savedMemberScan, outBounds)
        assertEquals(2400, outBounds.outWidth)
        assertEquals(1350, outBounds.outHeight)

        // 2. EXIF ROTATE_90 image (1600x900) rotates upright to (900x1600)
        val exifSource = File(tempDir, "exif_rot90.jpg")
        val rectBmp = Bitmap.createBitmap(1600, 900, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(200, 150, 40))
        }
        FileOutputStream(exifSource).use { rectBmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        rectBmp.recycle()
        ExifInterface(exifSource.absolutePath).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }

        val savedLoanScan = DocumentStorageHelper.saveLoanDocumentFromFile(context, exifSource, 99L)
        assertNotNull(savedLoanScan)
        val loanBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(savedLoanScan, loanBounds)
        assertEquals(900, loanBounds.outWidth)
        assertEquals(1600, loanBounds.outHeight)

        // 3. Camera capture file -> save & stage & promote round-trip
        val camDir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
        val captureFile = File(camDir, "cap_test.jpg")
        val camBmp = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(30, 80, 150))
        }
        FileOutputStream(captureFile).use { camBmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        camBmp.recycle()

        val savedFromCam = DocumentStorageHelper.saveDocumentFromFile(context, captureFile, 77L)
        assertNotNull(savedFromCam)
        assertTrue(File(savedFromCam!!).exists())

        val stagedLoanCam = DocumentStorageHelper.stageLoanDocumentFromFile(context, captureFile, 88L)
        assertNotNull(stagedLoanCam)
        val promotedLoanCam = DocumentStorageHelper.promoteStagedLoanDocument(context, stagedLoanCam, 88L)
        assertNotNull(promotedLoanCam)
        assertTrue(File(promotedLoanCam!!).exists())

        tempDir.deleteRecursively()
    }

    @Test
    fun combinedPdfAndImageShare_includeMemberAndLoanDetailsWithinMargins() = runBlocking {
        repository.setOpeningBalances(80_000L, 40_000L)
        val joinDate = monthToMidMillis("2026-08")
        val memberId = repository.addMember(
            name = "Muhammad Tariq Mehmood Khan",
            phone = "0300-9988776",
            cnic = "35202-1122334-5",
            monthlyContribution = 2_000L,
            joiningDate = joinDate,
            dueFromMonth = "2026-08"
        )
        val scanDir = File(context.filesDir, DocumentStorageHelper.DOCUMENTS_DIR).apply { mkdirs() }
        val memberScanFile = File(scanDir, "doc_member_${memberId}_hq.jpg")
        val sampleBmp = Bitmap.createBitmap(800, 1000, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        FileOutputStream(memberScanFile).use { sampleBmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        sampleBmp.recycle()
        repository.updateMemberDocumentScan(memberId, memberScanFile.absolutePath)

        val member = repository.getMember(memberId)!!
        val memberPdfResult = ScanShareAndExportHelper.generateMemberScanPdfFile(
            context = context,
            member = member,
            currentRate = 2_000L,
            totalContributions = 4_000L,
            outstandingLoan = 0L,
            scanPath = memberScanFile.absolutePath,
            backend = ScanExportTestPdfCanvasBackend()
        )
        assertNotNull(memberPdfResult.file)
        assertTrue(memberPdfResult.file!!.exists())
        val memberPdfText = memberPdfResult.drawnSpans.joinToString(" ") { it.text }
        assertTrue(memberPdfText.contains(JoiningFormGenerator.COMMITTEE_NAME_HEADER))
        assertTrue(memberPdfText.contains("Muhammad Tariq Mehmood Khan"))
        assertTrue(memberPdfText.contains("35202-1122334-5"))
        assertTrue(memberPdfText.contains("August 2026"))
        assertTrue(memberPdfResult.drawnSpans.none { it.text.contains("..") })
        val outOfBounds = memberPdfResult.drawnSpans.filter {
            it.left < memberPdfResult.margin - 0.5f || it.right > memberPdfResult.pageWidth - memberPdfResult.margin + 0.5f
        }
        assertTrue("Expected zero out-of-bounds spans, found $outOfBounds", outOfBounds.isEmpty())

        // Loan scan combined PDF
        val loanId = repository.disburseLoan(
            memberId = memberId,
            loanAmount = 12_000L,
            loanReason = "Home repairs and utility deposit support",
            monthlyInstallment = 2_000L,
            durationMonths = 6,
            paymentMethod = PaymentMethod.BANK_TRANSFER,
            remarks = null
        )
        val loanDir = File(context.filesDir, DocumentStorageHelper.LOAN_DOCUMENTS_DIR).apply { mkdirs() }
        val loanScanFile = File(loanDir, "doc_loan_${loanId}_hq.jpg")
        val loanBmp = Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.LTGRAY) }
        FileOutputStream(loanScanFile).use { loanBmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        loanBmp.recycle()
        repository.updateLoanDocumentScan(loanId, loanScanFile.absolutePath)

        val loan = repository.allLoans.first().single()
        val loanPdfResult = ScanShareAndExportHelper.generateLoanScanPdfFile(
            context = context,
            loan = loan,
            member = member,
            scanPath = loanScanFile.absolutePath,
            backend = ScanExportTestPdfCanvasBackend()
        )
        assertNotNull(loanPdfResult.file)
        val loanPdfText = loanPdfResult.drawnSpans.joinToString(" ") { it.text }
        assertTrue(loanPdfText.contains("#$loanId"))
        assertTrue(loanPdfText.contains("Twelve Thousand Rupees Only"))
        assertTrue(loanPdfText.contains("Muhammad Tariq Mehmood Khan"))
        assertTrue(loanPdfResult.drawnSpans.none { it.text.contains("..") })

        // Share JPEG + Member Details fires ACTION_SEND chooser with image/jpeg + details caption
        val shared = ScanShareAndExportHelper.shareScanImageWithDetails(
            context = context,
            scanPath = memberScanFile.absolutePath,
            subject = "Member Scan",
            caption = ScanShareAndExportHelper.buildMemberDetailsCaption(member, 2_000L, 4_000L, 0L)
        )
        assertTrue(shared)
        val chooserIntent = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(chooserIntent)
        assertEquals(Intent.ACTION_CHOOSER, chooserIntent.action)
        @Suppress("DEPRECATION")
        val innerIntent = chooserIntent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, innerIntent.action)
        assertEquals("image/jpeg", innerIntent.type)
        assertTrue(innerIntent.getStringExtra(Intent.EXTRA_TEXT)!!.contains("Muhammad Tariq Mehmood Khan"))
        @Suppress("DEPRECATION")
        val streamUri = innerIntent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        assertNotNull(streamUri)

        // Export URI write fallback (for pre-Android Q / SAF picker) writes exact JPEG bytes
        val exportDestFile = File(context.cacheDir, "exported_copy.jpg")
        val writeRes = ScanShareAndExportHelper.writeScanToUri(
            context = context,
            sourcePath = memberScanFile.absolutePath,
            destUri = Uri.fromFile(exportDestFile)
        )
        assertTrue(writeRes.isSuccess)
        assertEquals(memberScanFile.length(), exportDestFile.length())
        assertTrue(Environment.DIRECTORY_DOWNLOADS == "Download")

        // Verify FileProvider temp camera URI creation with the same FileProvider cache context
        val camPair = DocumentStorageHelper.createTempCameraCaptureUri(context)
        assertNotNull(camPair)
        assertEquals("com.amanahcircle.app.fileprovider", camPair!!.first.authority)
    }
}
