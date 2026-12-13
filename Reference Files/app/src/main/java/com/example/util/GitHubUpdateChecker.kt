package com.example.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class GitHubReleaseInfo(
    val repoSlug: String,
    val tagName: String,
    val parsedVersion: String,
    val releaseTitle: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val apkFileName: String?,
    val apkSizeBytes: Long,
    val releaseNotes: String,
    val publishedAtMillis: Long,
    val isUpdateAvailable: Boolean,
    val isRollingLatestBuild: Boolean
)

class GitHubUpdateChecker(
    private val httpClient: OkHttpClient = defaultClient(),
    private val apiBaseUrl: String = DEFAULT_API_BASE_URL
) {
    companion object {
        const val PREFS_NAME = GoogleDriveBackupManager.PREFS_NAME
        private const val KEY_GITHUB_REPO = "github_repo_slug"
        private const val DEFAULT_API_BASE_URL = "https://api.github.com"

        private val SLUG_REGEX = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")
        private val EMBEDDED_VERSION_REGEX = Regex("v?(\\d+(?:\\.\\d+)+)", RegexOption.IGNORE_CASE)

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()

        fun readSavedRepo(prefs: SharedPreferences): String {
            return prefs.getString(KEY_GITHUB_REPO, "") ?: ""
        }

        fun saveRepoSlug(prefs: SharedPreferences, slug: String) {
            prefs.edit().putString(KEY_GITHUB_REPO, slug).apply()
        }

        fun clearSavedRepo(prefs: SharedPreferences) {
            prefs.edit().remove(KEY_GITHUB_REPO).apply()
        }

        /**
         * Accepts "owner/repo", "https://github.com/owner/repo", "github.com/owner/repo.git",
         * or URLs with trailing "/releases" and normalizes to "owner/repo". Returns null if invalid.
         */
        fun normalizeRepoSlug(rawInput: String): String? {
            var cleaned = rawInput.trim()
            if (cleaned.isEmpty()) return null
            cleaned = cleaned
                .removePrefix("https://")
                .removePrefix("http://")
                .removePrefix("www.")
            if (cleaned.startsWith("github.com/", ignoreCase = true)) {
                cleaned = cleaned.substring("github.com/".length)
            }
            cleaned = cleaned.trim('/')
            val parts = cleaned.split('/').filter { it.isNotBlank() }
            if (parts.size < 2) return null
            val owner = parts[0].trim()
            val repo = parts[1].trim().removeSuffix(".git")
            val candidate = "$owner/$repo"
            return if (SLUG_REGEX.matches(candidate)) candidate else null
        }

        /**
         * Compares two semantic version strings (e.g. "v1.2.0" vs "1.1.9").
         * Returns > 0 if remote > current, 0 if equal, < 0 if remote < current.
         */
        fun compareSemanticVersions(remoteVersion: String, currentVersion: String): Int {
            val remoteParts = parseNumericParts(remoteVersion)
            val currentParts = parseNumericParts(currentVersion)
            val maxLen = maxOf(remoteParts.size, currentParts.size)
            for (i in 0 until maxLen) {
                val r = remoteParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (r != c) return r.compareTo(c)
            }
            return 0
        }

        private fun parseNumericParts(version: String): List<Int> {
            val cleaned = version.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('-')
                .substringBefore('+')
            if (cleaned.isBlank()) return emptyList()
            return cleaned.split('.').mapNotNull { it.trim().toIntOrNull() }
        }

        internal fun extractVersionCandidate(tagName: String, releaseTitle: String): String {
            val tagParts = parseNumericParts(tagName)
            if (tagParts.isNotEmpty()) {
                return tagName.trim().removePrefix("v").removePrefix("V")
            }
            val match = EMBEDDED_VERSION_REGEX.find(releaseTitle)
            return match?.groupValues?.getOrNull(1) ?: tagName.trim()
        }

        fun openDownloadUrlInBrowser(context: Context, release: GitHubReleaseInfo): Boolean {
            val targetUrl = release.apkDownloadUrl?.takeIf { it.isNotBlank() } ?: release.htmlUrl
            if (targetUrl.isBlank()) return false
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return try {
                context.startActivity(intent)
                true
            } catch (_: ActivityNotFoundException) {
                false
            }
        }
    }

    suspend fun checkLatestRelease(
        repoInput: String,
        currentVersionName: String = BuildConfig.VERSION_NAME
    ): Result<GitHubReleaseInfo> = withContext(Dispatchers.IO) {
        val slug = normalizeRepoSlug(repoInput)
            ?: return@withContext Result.failure(
                IllegalArgumentException("Enter a valid GitHub repository (for example: owner/amanah-circle).")
            )

        val url = "${apiBaseUrl.trimEnd('/')}/repos/$slug/releases/latest"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "AmanahCircle-Android")
            .get()
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                when {
                    response.code == 404 -> {
                        return@withContext Result.failure(
                            IOException("No published GitHub Releases found for $slug (or the repository is private).")
                        )
                    }
                    response.code == 403 || response.code == 429 -> {
                        return@withContext Result.failure(
                            IOException("GitHub API rate limit reached. Please try again in a few minutes.")
                        )
                    }
                    !response.isSuccessful -> {
                        return@withContext Result.failure(
                            IOException("GitHub returned HTTP ${response.code} while checking updates.")
                        )
                    }
                }

                val raw = response.body?.string().orEmpty()
                if (raw.isBlank()) {
                    return@withContext Result.failure(IOException("Empty response from GitHub Releases."))
                }

                val json = JSONObject(raw)
                val tagName = json.optString("tag_name")
                val releaseTitle = json.optString("name").ifBlank { tagName }
                val htmlUrl = json.optString("html_url")
                val body = json.optString("body").trim()
                val publishedMillis = GoogleDriveBackupManager.parseIso8601Millis(json.optString("published_at"))

                var apkUrl: String? = null
                var apkName: String? = null
                var apkSize = 0L
                val assets = json.optJSONArray("assets") ?: JSONArray()
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val assetName = asset.optString("name")
                    if (assetName.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url").takeIf { it.isNotBlank() }
                        apkName = assetName
                        apkSize = asset.optLong("size", 0L)
                        break
                    }
                }

                val isRollingLatest = tagName.equals("latest", ignoreCase = true)
                val parsedVersion = extractVersionCandidate(tagName, releaseTitle)
                val hasNewerVersion = parseNumericParts(parsedVersion).isNotEmpty() &&
                    compareSemanticVersions(parsedVersion, currentVersionName) > 0

                Result.success(
                    GitHubReleaseInfo(
                        repoSlug = slug,
                        tagName = tagName,
                        parsedVersion = parsedVersion,
                        releaseTitle = releaseTitle,
                        htmlUrl = htmlUrl,
                        apkDownloadUrl = apkUrl,
                        apkFileName = apkName,
                        apkSizeBytes = apkSize,
                        releaseNotes = body,
                        publishedAtMillis = publishedMillis,
                        isUpdateAvailable = hasNewerVersion,
                        isRollingLatestBuild = isRollingLatest
                    )
                )
            }
        } catch (e: IOException) {
            Result.failure(IOException("Could not reach GitHub. Check your internet connection.", e))
        } catch (e: Exception) {
            Result.failure(IOException(e.message ?: "Failed to check GitHub updates.", e))
        }
    }
}
