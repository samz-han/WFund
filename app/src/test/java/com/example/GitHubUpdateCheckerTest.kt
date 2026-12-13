package com.example

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.ui.auth.AboutDialog
import com.example.ui.theme.AmanahTheme
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.GitHubReleaseInfo
import com.example.util.GitHubUpdateChecker
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GitHubUpdateCheckerTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        AppDatabase.resetInstanceForTesting()
        prefs = context.getSharedPreferences(GitHubUpdateChecker.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
        AppDatabase.resetInstanceForTesting()
        prefs.edit().clear().commit()
    }

    @Test
    fun repoNormalizationAndSemanticVersionComparison_workAcrossFormats() {
        assertEquals("assam/amanah-circle", GitHubUpdateChecker.normalizeRepoSlug("assam/amanah-circle"))
        assertEquals("assam/amanah-circle", GitHubUpdateChecker.normalizeRepoSlug("https://github.com/assam/amanah-circle"))
        assertEquals("assam/amanah-circle", GitHubUpdateChecker.normalizeRepoSlug("https://github.com/assam/amanah-circle.git"))
        assertEquals("assam/amanah-circle", GitHubUpdateChecker.normalizeRepoSlug("github.com/assam/amanah-circle/releases"))
        assertNull(GitHubUpdateChecker.normalizeRepoSlug(""))
        assertNull(GitHubUpdateChecker.normalizeRepoSlug("onlyowner"))
        assertNull(GitHubUpdateChecker.normalizeRepoSlug("bad slug/repo name"))

        assertTrue(GitHubUpdateChecker.compareSemanticVersions("v1.0.1", "1.0.0") > 0)
        assertTrue(GitHubUpdateChecker.compareSemanticVersions("1.0.10", "1.0.2") > 0)
        assertTrue(GitHubUpdateChecker.compareSemanticVersions("2.0", "1.9.9") > 0)
        assertEquals(0, GitHubUpdateChecker.compareSemanticVersions("v1.0.0", "1.0.0"))
        assertTrue(GitHubUpdateChecker.compareSemanticVersions("0.9.9", "1.0.0") < 0)
    }

    @Test
    fun checkLatestRelease_detectsNewApkReleaseUpToDateRollingBuildAnd404() = runBlocking {
        val checker = GitHubUpdateChecker(apiBaseUrl = server.url("/").toString().trimEnd('/'))

        // 1. Newer release with .apk asset
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "tag_name": "v1.1.0",
                  "name": "Amanah Circle v1.1.0",
                  "html_url": "https://github.com/assam/amanah/releases/tag/v1.1.0",
                  "published_at": "2026-12-02T12:00:00Z",
                  "body": "Added Google Drive backups",
                  "assets": [
                    {
                      "name": "amanah-circle-v1.1.0-release.apk",
                      "size": 12582912,
                      "browser_download_url": "https://github.com/assam/amanah/releases/download/v1.1.0/amanah-circle-v1.1.0-release.apk"
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        val newer = checker.checkLatestRelease("assam/amanah", currentVersionName = "1.0.0")
        assertTrue(newer.isSuccess)
        val info = newer.getOrThrow()
        assertTrue(info.isUpdateAvailable)
        assertFalse(info.isRollingLatestBuild)
        assertEquals("1.1.0", info.parsedVersion)
        assertEquals("amanah-circle-v1.1.0-release.apk", info.apkFileName)
        assertEquals(12582912L, info.apkSizeBytes)

        // Browser launch uses the APK download URL via ACTION_VIEW
        assertTrue(GitHubUpdateChecker.openDownloadUrlInBrowser(context, info))
        val launched = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(launched)
        assertEquals(Intent.ACTION_VIEW, launched.action)
        assertEquals(info.apkDownloadUrl, launched.data.toString())

        // 2. Same version -> not marked as update available
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "tag_name": "v1.0.0",
                  "name": "Amanah Circle v1.0.0",
                  "html_url": "https://github.com/assam/amanah/releases/tag/v1.0.0",
                  "assets": []
                }
                """.trimIndent()
            )
        )
        val current = checker.checkLatestRelease("assam/amanah", currentVersionName = "1.0.0").getOrThrow()
        assertFalse(current.isUpdateAvailable)

        // 3. Rolling 'latest' tag build from main branch
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "tag_name": "latest",
                  "name": "Amanah Circle v1.0.0 (abc1234)",
                  "html_url": "https://github.com/assam/amanah/releases/tag/latest",
                  "assets": [
                    {
                      "name": "amanah-circle-v1.0.0-debug.apk",
                      "size": 9500000,
                      "browser_download_url": "https://github.com/assam/amanah/releases/download/latest/amanah-circle-v1.0.0-debug.apk"
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        val rolling = checker.checkLatestRelease("assam/amanah", currentVersionName = "1.0.0").getOrThrow()
        assertTrue(rolling.isRollingLatestBuild)
        assertNotNull(rolling.apkDownloadUrl)

        // 4. 404 -> friendly error
        server.enqueue(MockResponse().setResponseCode(404))
        val missing = checker.checkLatestRelease("assam/amanah", currentVersionName = "1.0.0")
        assertTrue(missing.isFailure)
        assertTrue(missing.exceptionOrNull()!!.message!!.contains("No published GitHub Releases"))
    }

    @Test
    fun aboutDialog_validatesRepoInputAndShowsDownloadApkAction() {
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
                AboutDialog(viewModel = vm, onDismiss = {})
            }
        }

        composeRule.onNodeWithTag("about_updates_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("github_repo_input").performScrollTo().performTextReplacement("bad")
        composeRule.onNodeWithTag("check_updates_btn").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Enter a valid GitHub repository", substring = true)
            .performScrollTo()
            .assertIsDisplayed()

        // Simulate a found update -> shows version and Download APK button firing browser intent
        vm.setGithubUpdateStateForTesting(
            repoSlug = "assam/amanah-circle",
            releaseInfo = GitHubReleaseInfo(
                repoSlug = "assam/amanah-circle",
                tagName = "v1.2.0",
                parsedVersion = "1.2.0",
                releaseTitle = "Amanah Circle v1.2.0",
                htmlUrl = "https://github.com/assam/amanah-circle/releases/tag/v1.2.0",
                apkDownloadUrl = "https://github.com/assam/amanah-circle/releases/download/v1.2.0/amanah-circle.apk",
                apkFileName = "amanah-circle.apk",
                apkSizeBytes = 10_485_760L,
                releaseNotes = "Update",
                publishedAtMillis = System.currentTimeMillis(),
                isUpdateAvailable = true,
                isRollingLatestBuild = false
            )
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithText("New update available: v1.2.0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("download_github_apk_btn").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("download_github_apk_btn").performClick()

        val intent = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(intent)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(
            "https://github.com/assam/amanah-circle/releases/download/v1.2.0/amanah-circle.apk",
            intent.data.toString()
        )

        store.clear()
    }
}
