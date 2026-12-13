package com.example

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.data.db.AppDatabase
import com.example.data.repository.AmanahRepository
import com.example.data.repository.ConfirmLevel
import com.example.data.repository.RestoreResult
import com.example.ui.backup.BackupRestoreDialog
import com.example.ui.theme.AmanahTheme
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.DocumentStorageHelper
import com.example.util.DriveBackupScheduler
import com.example.util.DriveUnauthorizedException
import com.example.util.GoogleDriveBackupManager
import com.example.util.ZipBackupHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GoogleDriveBackupTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var db: AppDatabase
    private lateinit var repository: AmanahRepository
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        AppDatabase.resetInstanceForTesting()
        prefs = context.getSharedPreferences(GoogleDriveBackupManager.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        context.deleteDatabase("amanah_circle.db")
        DocumentStorageHelper.deleteAllDocuments(context)

        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().build()
        )

        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = AmanahRepository(db)
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
        AppDatabase.resetInstanceForTesting()
        prefs.edit().clear().commit()
        context.deleteDatabase("amanah_circle.db")
        DocumentStorageHelper.deleteAllDocuments(context)
    }

    @Test
    fun driveUpload_createsVisibleFolderPrunesBeyondFiveAndRoundTripsZipRestore() = runBlocking {
        // Seed DB + document scan so zip includes real data + scan
        repository.setOpeningBalances(50_000L, 25_000L)
        val memberId = repository.addMember(
            name = "Zainab Fatima",
            phone = "03001112233",
            cnic = "35202-1234567-1",
            monthlyContribution = 2_000L
        )
        val scanDir = File(context.filesDir, DocumentStorageHelper.DOCUMENTS_DIR).apply { mkdirs() }
        val scanFile = File(scanDir, "doc_member_${memberId}.jpg").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6))
        }
        repository.updateMemberDocumentScan(memberId, scanFile.absolutePath)
        val exportedJson = repository.exportDataAsJson()

        var folderCreated = false
        val deletedIds = mutableListOf<String>()
        var uploadedZipBytes = ByteArray(0)

        val existingSix = listOf(
            Triple("f1", "amanah_circle_backup_2026-12-02_060000.zip", "2026-12-02T06:00:00.000Z"),
            Triple("f2", "amanah_circle_backup_2026-12-01_060000.zip", "2026-12-01T06:00:00.000Z"),
            Triple("f3", "amanah_circle_backup_2026-11-30_060000.zip", "2026-11-30T06:00:00.000Z"),
            Triple("f4", "amanah_circle_backup_2026-11-29_060000.zip", "2026-11-29T06:00:00.000Z"),
            Triple("f5", "amanah_circle_backup_2026-11-28_060000.zip", "2026-11-28T06:00:00.000Z"),
            Triple("f6", "amanah_circle_backup_2026-11-27_060000.zip", "2026-11-27T06:00:00.000Z")
        )
        val cloudFiles = mutableListOf<Triple<String, String, String>>().apply {
            addAll(existingSix)
        }

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path ?: ""
                return when {
                    path.startsWith("/oauth2/v3/userinfo") -> {
                        MockResponse().setResponseCode(200).setBody("""{"email":"admin@amanah.test"}""")
                    }
                    request.method == "GET" && path.startsWith("/drive/v3/files?") -> {
                        val q = request.requestUrl?.queryParameter("q").orEmpty()
                        if (q.contains("mimeType = 'application/vnd.google-apps.folder'")) {
                            val filesArr = if (folderCreated) {
                                JSONArray().put(JSONObject().put("id", "folder_123").put("name", GoogleDriveBackupManager.DRIVE_FOLDER_NAME))
                            } else {
                                JSONArray()
                            }
                            MockResponse().setResponseCode(200).setBody(JSONObject().put("files", filesArr).toString())
                        } else {
                            val arr = JSONArray()
                            cloudFiles.forEach { (id, name, time) ->
                                arr.put(
                                    JSONObject()
                                        .put("id", id)
                                        .put("name", name)
                                        .put("createdTime", time)
                                        .put("size", "4096")
                                )
                            }
                            MockResponse().setResponseCode(200).setBody(JSONObject().put("files", arr).toString())
                        }
                    }
                    request.method == "POST" && path.startsWith("/drive/v3/files") -> {
                        folderCreated = true
                        MockResponse().setResponseCode(200)
                            .setBody("""{"id":"folder_123","name":"${GoogleDriveBackupManager.DRIVE_FOLDER_NAME}"}""")
                    }
                    request.method == "POST" && path.startsWith("/upload/drive/v3/files") -> {
                        val rawBody = request.body.readByteArray()
                        // Extract zip payload after second part header (\r\n\r\n)
                        val bodyStr = String(rawBody, Charsets.ISO_8859_1)
                        val zipStartIdx = bodyStr.indexOf("PK\u0003\u0004")
                        val boundaryEndIdx = bodyStr.lastIndexOf("\r\n--")
                        if (zipStartIdx >= 0 && boundaryEndIdx > zipStartIdx) {
                            uploadedZipBytes = rawBody.copyOfRange(zipStartIdx, boundaryEndIdx)
                        }
                        val newEntry = Triple("f_new", "amanah_circle_backup_2026-12-02_063000.zip", "2026-12-02T06:30:00.000Z")
                        cloudFiles.add(0, newEntry)
                        MockResponse().setResponseCode(200).setBody(
                            JSONObject()
                                .put("id", newEntry.first)
                                .put("name", newEntry.second)
                                .put("createdTime", newEntry.third)
                                .put("size", uploadedZipBytes.size.toString())
                                .toString()
                        )
                    }
                    request.method == "DELETE" && path.startsWith("/drive/v3/files/") -> {
                        val idToDelete = path.substringAfterLast("/").substringBefore("?")
                        deletedIds.add(idToDelete)
                        cloudFiles.removeAll { it.first == idToDelete }
                        MockResponse().setResponseCode(204)
                    }
                    request.method == "GET" && path.contains("alt=media") -> {
                        MockResponse()
                            .setResponseCode(200)
                            .setBody(okio.Buffer().write(uploadedZipBytes))
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val manager = GoogleDriveBackupManager(
            driveApiBaseUrl = server.url("/drive/v3").toString().trimEnd('/'),
            driveUploadBaseUrl = server.url("/upload/drive/v3").toString().trimEnd('/'),
            userInfoUrl = server.url("/oauth2/v3/userinfo").toString()
        )

        val email = manager.fetchAccountEmail("test_token")
        assertEquals("admin@amanah.test", email)

        val outcome = manager.performZipBackupUpload(
            context = context,
            backupJson = exportedJson,
            accessToken = "test_token",
            cachedFolderId = null
        )

        assertTrue(folderCreated)
        assertEquals("folder_123", outcome.folderId)
        assertEquals(2, outcome.prunedCount) // 7 total -> kept newest 5, pruned f5 & f6
        assertEquals(listOf("f5", "f6"), deletedIds)
        assertEquals(5, outcome.latestFiles.size)
        assertTrue(uploadedZipBytes.isNotEmpty())

        // Wipe local DB & docs, then download from Drive and restore through Level 2 preview
        repository.resetAllData()
        DocumentStorageHelper.deleteAllDocuments(context)
        assertEquals(0, repository.allMembers.first().size)

        val downloadedZip = File(context.cacheDir, "downloaded_drive.zip")
        manager.downloadBackupFile("test_token", outcome.uploadedFile.id, downloadedZip)
        val staged = downloadedZip.inputStream().use { ZipBackupHelper.stageBackupFromZip(context, it) }
        assertNotNull(staged)
        val preview = repository.previewRestoreBackup(staged!!.jsonContent, staged.documentCount)
        assertEquals(ConfirmLevel.LEVEL_2, preview.level)
        assertTrue(preview.supportsBackupFirst)

        val restoreResult = repository.restoreDataWithResult(staged.jsonContent, context = context)
        assertTrue(restoreResult is RestoreResult.Success)
        ZipBackupHelper.commitStagedDocuments(context, staged.stagingDir)

        val restoredMember = repository.allMembers.first().single()
        assertEquals("Zainab Fatima", restoredMember.fullName)
        assertNotNull(restoredMember.documentScanUri)
        assertTrue(File(restoredMember.documentScanUri!!).exists())
    }

    @Test
    fun driveManager_throwsDriveUnauthorizedOnHttp401() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"code":401}}"""))
        val manager = GoogleDriveBackupManager(
            driveApiBaseUrl = server.url("/drive/v3").toString().trimEnd('/'),
            driveUploadBaseUrl = server.url("/upload/drive/v3").toString().trimEnd('/'),
            userInfoUrl = server.url("/oauth2/v3/userinfo").toString()
        )
        var threw = false
        try {
            manager.ensureBackupFolder("expired_token", null)
        } catch (_: DriveUnauthorizedException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun driveBackupScheduler_enqueuesAndCancelsDailyConnectedWork() {
        DriveBackupScheduler.scheduleDailyAutoBackup(context)
        val wm = WorkManager.getInstance(context)
        val infos = wm.getWorkInfosForUniqueWork(DriveBackupScheduler.UNIQUE_WORK_NAME).get()
        assertEquals(1, infos.size)
        assertEquals(WorkInfo.State.ENQUEUED, infos[0].state)
        assertEquals(NetworkType.CONNECTED, infos[0].constraints.requiredNetworkType)

        DriveBackupScheduler.cancelDailyAutoBackup(context)
        val afterCancel = wm.getWorkInfosForUniqueWork(DriveBackupScheduler.UNIQUE_WORK_NAME).get()
        assertTrue(afterCancel.isEmpty() || afterCancel.all { it.state == WorkInfo.State.CANCELLED })
    }

    @Test
    fun backupRestoreDialog_showsDriveStatesToggleAndDisconnectConfirmation() {
        // 1. Disconnected initial state shows Connect Google Drive button
        val store = ViewModelStore()
        val vm = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = AmanahViewModel(app) as T
            }
        )[AmanahViewModel::class.java]

        composeRule.setContent {
            AmanahTheme {
                BackupRestoreDialog(viewModel = vm, onDismiss = {})
            }
        }

        composeRule.onNodeWithTag("drive_backup_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("drive_connect_btn").performScrollTo().assertIsDisplayed()

        // 2. Simulate connected Drive account -> shows connected email, auto-backup switch, and Disconnect button
        GoogleDriveBackupManager.saveConnectedState(prefs, "committee@gmail.com", "folder_abc")
        vm.refreshDriveStateFromPrefs()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("committee@gmail.com").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("drive_backup_now_btn").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("drive_refresh_btn").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("drive_auto_backup_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("drive_switch_account_btn").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("drive_disconnect_btn").performScrollTo().assertIsDisplayed()

        // Toggle Daily Auto-Backup ON -> updates preference and schedules WorkManager
        composeRule.onNodeWithTag("drive_auto_backup_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(vm.driveConnectionState.value.autoBackupEnabled)

        // Switching to a new Google account resets stale folder/sync state cleanly
        val switchedState = GoogleDriveBackupManager.saveConnectedState(
            prefs = prefs,
            email = "wfund66@gmail.com",
            folderId = "new_owner_folder",
            resetLastSync = true
        )
        assertEquals("wfund66@gmail.com", switchedState.accountEmail)
        assertEquals("new_owner_folder", switchedState.folderId)
        assertEquals(0L, switchedState.lastBackupTimestamp)
        assertFalse(switchedState.autoBackupEnabled)
        vm.refreshDriveStateFromPrefs()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("wfund66@gmail.com").performScrollTo().assertIsDisplayed()

        // Tap Disconnect -> opens Level 1 confirmation dialog, does NOT disconnect until confirmed
        composeRule.onNodeWithTag("drive_disconnect_btn").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("confirm_disconnect_drive_btn").assertIsDisplayed()
        assertTrue(vm.driveConnectionState.value.isConnected)

        // Confirm Disconnect -> clears state and returns to Connect Google Drive button
        composeRule.onNodeWithTag("confirm_disconnect_drive_btn").performClick()
        composeRule.waitUntil(3_000) { !vm.driveConnectionState.value.isConnected }
        composeRule.waitForIdle()
        assertFalse(vm.driveConnectionState.value.isConnected)
        composeRule.onNodeWithTag("drive_connect_btn").performScrollTo().assertIsDisplayed()

        store.clear()
    }
}
