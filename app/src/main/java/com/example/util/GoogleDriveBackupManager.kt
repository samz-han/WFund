package com.example.util

import android.accounts.Account
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentSender
import android.content.SharedPreferences
import android.util.Log
import com.google.android.gms.auth.api.identity.AuthorizationClient
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

data class DriveBackupFile(
    val id: String,
    val name: String,
    val createdTimeMillis: Long,
    val sizeBytes: Long
)

data class DriveConnectionState(
    val isConnected: Boolean = false,
    val accountEmail: String? = null,
    val folderId: String? = null,
    val lastBackupTimestamp: Long = 0L,
    val autoBackupEnabled: Boolean = false,
    val needsReauth: Boolean = false
)

sealed interface DriveAuthStep {
    data class Authorized(val accessToken: String) : DriveAuthStep
    data class NeedsResolution(val intentSender: IntentSender) : DriveAuthStep
    data class Error(val message: String, val isRecoverableAuthFailure: Boolean = false) : DriveAuthStep
}

data class DriveUploadOutcome(
    val folderId: String,
    val uploadedFile: DriveBackupFile,
    val prunedCount: Int,
    val latestFiles: List<DriveBackupFile>
)

class DriveUnauthorizedException(message: String) : IOException(message)

class GoogleDriveBackupManager(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val driveApiBaseUrl: String = DEFAULT_DRIVE_API_BASE_URL,
    private val driveUploadBaseUrl: String = DEFAULT_DRIVE_UPLOAD_BASE_URL,
    private val userInfoUrl: String = DEFAULT_USER_INFO_URL
) {

    companion object {
        const val PREFS_NAME = "amanah_prefs"
        const val DRIVE_FOLDER_NAME = "Welfare Fund Backups"
        const val MAX_CLOUD_BACKUPS = 5

        private const val TAG = "GoogleDriveBackup"
        const val SCOPE_DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
        const val SCOPE_USER_EMAIL = "https://www.googleapis.com/auth/userinfo.email"

        private const val DEFAULT_DRIVE_API_BASE_URL = "https://www.googleapis.com/drive/v3"
        private const val DEFAULT_DRIVE_UPLOAD_BASE_URL = "https://www.googleapis.com/upload/drive/v3"
        private const val DEFAULT_USER_INFO_URL = "https://www.googleapis.com/oauth2/v3/userinfo"
        private const val FOLDER_MIME_TYPE = "application/vnd.google-apps.folder"
        private const val ZIP_MIME_TYPE = "application/zip"

        private const val KEY_CONNECTED = "drive_backup_connected"
        private const val KEY_EMAIL = "drive_backup_email"
        private const val KEY_FOLDER_ID = "drive_backup_folder_id"
        private const val KEY_LAST_SYNC = "drive_last_backup_timestamp"
        private const val KEY_AUTO_ENABLED = "drive_auto_backup_enabled"
        private const val KEY_NEEDS_REAUTH = "drive_needs_reauth"

        private val REQUESTED_SCOPES: List<Scope> = listOf(
            Scope(SCOPE_DRIVE_FILE),
            Scope(SCOPE_USER_EMAIL)
        )

        private tailrec fun Context.findActivity(): Activity? = when (this) {
            is Activity -> this
            is ContextWrapper -> baseContext.findActivity()
            else -> null
        }

        private fun getAuthClient(context: Context): AuthorizationClient {
            return context.findActivity()?.let { Identity.getAuthorizationClient(it) }
                ?: Identity.getAuthorizationClient(context)
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .build()

        fun buildDatedBackupFileName(timestampMillis: Long = System.currentTimeMillis()): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US)
            return "welfare_fund_backup_${sdf.format(Date(timestampMillis))}.zip"
        }

        fun formatFileSize(bytes: Long): String {
            if (bytes <= 0L) return "0 KB"
            val kb = bytes / 1024.0
            return if (kb < 1024.0) {
                "${kb.toInt().coerceAtLeast(1)} KB"
            } else {
                String.format(Locale.US, "%.1f MB", kb / 1024.0)
            }
        }

        fun readState(prefs: SharedPreferences): DriveConnectionState {
            return DriveConnectionState(
                isConnected = prefs.getBoolean(KEY_CONNECTED, false),
                accountEmail = prefs.getString(KEY_EMAIL, null),
                folderId = prefs.getString(KEY_FOLDER_ID, null),
                lastBackupTimestamp = prefs.getLong(KEY_LAST_SYNC, 0L),
                autoBackupEnabled = prefs.getBoolean(KEY_AUTO_ENABLED, false),
                needsReauth = prefs.getBoolean(KEY_NEEDS_REAUTH, false)
            )
        }

        fun saveConnectedState(
            prefs: SharedPreferences,
            email: String?,
            folderId: String?,
            resetLastSync: Boolean = false
        ): DriveConnectionState {
            val editor = prefs.edit()
                .putBoolean(KEY_CONNECTED, true)
                .putString(KEY_EMAIL, email)
                .putString(KEY_FOLDER_ID, folderId)
                .putBoolean(KEY_NEEDS_REAUTH, false)
            if (resetLastSync) {
                editor.remove(KEY_LAST_SYNC)
                editor.putBoolean(KEY_AUTO_ENABLED, false)
            }
            editor.apply()
            return readState(prefs)
        }

        fun saveSyncSuccess(
            prefs: SharedPreferences,
            folderId: String,
            timestampMillis: Long = System.currentTimeMillis()
        ): DriveConnectionState {
            prefs.edit()
                .putBoolean(KEY_CONNECTED, true)
                .putString(KEY_FOLDER_ID, folderId)
                .putLong(KEY_LAST_SYNC, timestampMillis)
                .putBoolean(KEY_NEEDS_REAUTH, false)
                .apply()
            return readState(prefs)
        }

        fun setAutoBackupEnabled(prefs: SharedPreferences, enabled: Boolean): DriveConnectionState {
            prefs.edit().putBoolean(KEY_AUTO_ENABLED, enabled).apply()
            return readState(prefs)
        }

        fun setNeedsReauth(prefs: SharedPreferences, needsReauth: Boolean): DriveConnectionState {
            prefs.edit().putBoolean(KEY_NEEDS_REAUTH, needsReauth).apply()
            return readState(prefs)
        }

        fun clearSavedState(prefs: SharedPreferences): DriveConnectionState {
            prefs.edit()
                .remove(KEY_CONNECTED)
                .remove(KEY_EMAIL)
                .remove(KEY_FOLDER_ID)
                .remove(KEY_LAST_SYNC)
                .remove(KEY_AUTO_ENABLED)
                .remove(KEY_NEEDS_REAUTH)
                .apply()
            return readState(prefs)
        }

        internal fun parseIso8601Millis(raw: String?): Long {
            if (raw.isNullOrBlank()) return 0L
            val patterns = listOf(
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm:ss.SSSX",
                "yyyy-MM-dd'T'HH:mm:ssX"
            )
            for (pattern in patterns) {
                try {
                    val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }
                    val parsed = sdf.parse(raw)
                    if (parsed != null) return parsed.time
                } catch (_: Exception) {
                }
            }
            return 0L
        }

        private fun parseDriveApiError(code: Int, rawBody: String?, fallback: String): String {
            val apiMsg = runCatching {
                if (rawBody.isNullOrBlank()) null
                else JSONObject(rawBody).optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
            }.getOrNull()
            return if (apiMsg != null) "$fallback (HTTP $code: $apiMsg)" else "$fallback (HTTP $code)."
        }
    }

    suspend fun requestAuthorization(context: Context, emailHint: String? = null): DriveAuthStep {
        return suspendCancellableCoroutine { cont ->
            try {
                val builder = AuthorizationRequest.builder()
                    .setRequestedScopes(REQUESTED_SCOPES)
                if (!emailHint.isNullOrBlank()) {
                    builder.setAccount(Account(emailHint, "com.google"))
                }
                val request = builder.build()
                getAuthClient(context)
                    .authorize(request)
                    .addOnSuccessListener { result ->
                        if (!cont.isActive) return@addOnSuccessListener
                        if (result.hasResolution()) {
                            val pi = result.pendingIntent
                            if (pi != null) {
                                cont.resume(DriveAuthStep.NeedsResolution(pi.intentSender))
                            } else {
                                cont.resume(DriveAuthStep.Error("Google Drive consent prompt could not be opened."))
                            }
                        } else {
                            val token = result.accessToken
                            if (!token.isNullOrBlank()) {
                                cont.resume(DriveAuthStep.Authorized(token))
                            } else {
                                cont.resume(DriveAuthStep.Error("Google Drive did not return an access token."))
                            }
                        }
                    }
                    .addOnFailureListener { e ->
                        Log.e(TAG, "Drive authorization request failed", e)
                        if (!cont.isActive) return@addOnFailureListener
                        cont.resume(DriveAuthStep.Error(mapAuthExceptionMessage(e), isRecoverableAuthFailure = true))
                    }
            } catch (e: Exception) {
                Log.e(TAG, "Drive authorization threw exception", e)
                if (cont.isActive) {
                    cont.resume(DriveAuthStep.Error(mapAuthExceptionMessage(e)))
                }
            }
        }
    }

    fun parseAuthorizationResultFromIntent(context: Context, data: Intent?): DriveAuthStep {
        return try {
            val result = getAuthClient(context).getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (!token.isNullOrBlank()) {
                DriveAuthStep.Authorized(token)
            } else {
                DriveAuthStep.Error("Google Drive authorization was not completed.")
            }
        } catch (e: ApiException) {
            Log.e(TAG, "Drive authorization resolution failed (code=${e.statusCode})", e)
            if (e.statusCode == CommonStatusCodes.CANCELED) {
                DriveAuthStep.Error("Google Drive sign-in was cancelled.")
            } else {
                DriveAuthStep.Error(mapAuthExceptionMessage(e))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Drive authorization resolution error", e)
            DriveAuthStep.Error(e.message ?: "Google Drive authorization failed.")
        }
    }

    suspend fun clearToken(context: Context, token: String) {
        if (token.isBlank()) return
        suspendCancellableCoroutine { cont ->
            try {
                getAuthClient(context)
                    .clearToken(ClearTokenRequest.builder().setToken(token).build())
                    .addOnCompleteListener {
                        if (cont.isActive) cont.resume(Unit)
                    }
            } catch (_: Exception) {
                if (cont.isActive) cont.resume(Unit)
            }
        }
    }

    suspend fun revokeAccess(context: Context, email: String?) {
        if (email.isNullOrBlank()) return
        suspendCancellableCoroutine { cont ->
            try {
                val request = RevokeAccessRequest.builder()
                    .setAccount(Account(email, "com.google"))
                    .setScopes(REQUESTED_SCOPES)
                    .build()
                getAuthClient(context)
                    .revokeAccess(request)
                    .addOnCompleteListener {
                        if (cont.isActive) cont.resume(Unit)
                    }
            } catch (_: Exception) {
                if (cont.isActive) cont.resume(Unit)
            }
        }
    }

    suspend fun fetchAccountEmail(accessToken: String): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(userInfoUrl)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (response.code == 401) throw DriveUnauthorizedException("Google account session expired.")
            if (!response.isSuccessful) return@use null
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) return@use null
            JSONObject(body).optString("email").takeIf { it.isNotBlank() }
        }
    }

    suspend fun ensureBackupFolder(
        accessToken: String,
        cachedFolderId: String? = null
    ): String = withContext(Dispatchers.IO) {
        if (!cachedFolderId.isNullOrBlank()) {
            val verifyUrl = "$driveApiBaseUrl/files/$cachedFolderId".toHttpUrl().newBuilder()
                .addQueryParameter("fields", "id,name,trashed")
                .build()
            val verifyReq = Request.Builder()
                .url(verifyUrl)
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            httpClient.newCall(verifyReq).execute().use { resp ->
                if (resp.code == 401) throw DriveUnauthorizedException("Google Drive authorization expired.")
                if (resp.isSuccessful) {
                    val obj = JSONObject(resp.body?.string().orEmpty())
                    val trashed = obj.optBoolean("trashed", false)
                    val id = obj.optString("id")
                    if (!trashed && id.isNotBlank()) return@withContext id
                }
            }
        }

        val escapedName = DRIVE_FOLDER_NAME.replace("'", "\\'")
        val query = "name = '$escapedName' and mimeType = '$FOLDER_MIME_TYPE' and trashed = false"
        val searchUrl = "$driveApiBaseUrl/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("spaces", "drive")
            .addQueryParameter("fields", "files(id,name)")
            .addQueryParameter("pageSize", "10")
            .build()
        val searchReq = Request.Builder()
            .url(searchUrl)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        httpClient.newCall(searchReq).execute().use { resp ->
            if (resp.code == 401) throw DriveUnauthorizedException("Google Drive authorization expired.")
            if (!resp.isSuccessful) {
                throw IOException(parseDriveApiError(resp.code, resp.body?.string(), "Failed to search Google Drive folders"))
            }
            val body = resp.body?.string().orEmpty()
            val files = JSONObject(body).optJSONArray("files") ?: JSONArray()
            if (files.length() > 0) {
                val id = files.getJSONObject(0).optString("id")
                if (id.isNotBlank()) return@withContext id
            }
        }

        // Folder not found — create "Welfare Fund Backups"
        val createUrl = "$driveApiBaseUrl/files".toHttpUrl().newBuilder()
            .addQueryParameter("fields", "id,name")
            .build()
        val createJson = JSONObject()
            .put("name", DRIVE_FOLDER_NAME)
            .put("mimeType", FOLDER_MIME_TYPE)
            .toString()
        val createReq = Request.Builder()
            .url(createUrl)
            .header("Authorization", "Bearer $accessToken")
            .post(createJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        httpClient.newCall(createReq).execute().use { resp ->
            if (resp.code == 401) throw DriveUnauthorizedException("Google Drive authorization expired.")
            if (!resp.isSuccessful) {
                throw IOException(parseDriveApiError(resp.code, resp.body?.string(), "Failed to create '$DRIVE_FOLDER_NAME' folder"))
            }
            val obj = JSONObject(resp.body?.string().orEmpty())
            val id = obj.optString("id")
            if (id.isBlank()) throw IOException("Google Drive returned an empty folder ID.")
            id
        }
    }

    suspend fun listBackupFiles(
        accessToken: String,
        folderId: String
    ): List<DriveBackupFile> = withContext(Dispatchers.IO) {
        val query = "'$folderId' in parents and trashed = false"
        val listUrl = "$driveApiBaseUrl/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("orderBy", "createdTime desc")
            .addQueryParameter("pageSize", "50")
            .addQueryParameter("fields", "files(id,name,createdTime,size)")
            .build()
        val request = Request.Builder()
            .url(listUrl)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        httpClient.newCall(request).execute().use { resp ->
            if (resp.code == 401) throw DriveUnauthorizedException("Google Drive authorization expired.")
            if (!resp.isSuccessful) {
                throw IOException(parseDriveApiError(resp.code, resp.body?.string(), "Failed to list Google Drive backups"))
            }
            val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("files") ?: JSONArray()
            val out = mutableListOf<DriveBackupFile>()
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val id = item.optString("id")
                val name = item.optString("name")
                if (id.isBlank() || !name.endsWith(".zip", ignoreCase = true)) continue
                val createdMs = parseIso8601Millis(item.optString("createdTime"))
                val sizeBytes = item.optString("size").toLongOrNull() ?: item.optLong("size", 0L)
                out.add(
                    DriveBackupFile(
                        id = id,
                        name = name,
                        createdTimeMillis = createdMs,
                        sizeBytes = sizeBytes
                    )
                )
            }
            out.sortedByDescending { it.createdTimeMillis }
        }
    }

    suspend fun uploadBackupZip(
        accessToken: String,
        folderId: String,
        zipFile: File,
        fileName: String
    ): DriveBackupFile = withContext(Dispatchers.IO) {
        if (!zipFile.exists() || zipFile.length() <= 0L) {
            throw IOException("Backup zip archive is missing or empty.")
        }
        val metadataJson = JSONObject()
            .put("name", fileName)
            .put("parents", JSONArray().put(folderId))
            .toString()

        val multipartBody = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metadataJson.toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .addPart(zipFile.asRequestBody(ZIP_MIME_TYPE.toMediaType()))
            .build()

        val uploadUrl = "$driveUploadBaseUrl/files".toHttpUrl().newBuilder()
            .addQueryParameter("uploadType", "multipart")
            .addQueryParameter("fields", "id,name,createdTime,size")
            .build()

        val request = Request.Builder()
            .url(uploadUrl)
            .header("Authorization", "Bearer $accessToken")
            .post(multipartBody)
            .build()

        httpClient.newCall(request).execute().use { resp ->
            if (resp.code == 401) throw DriveUnauthorizedException("Google Drive authorization expired.")
            if (!resp.isSuccessful) {
                throw IOException(parseDriveApiError(resp.code, resp.body?.string(), "Failed to upload backup to Google Drive"))
            }
            val obj = JSONObject(resp.body?.string().orEmpty())
            val id = obj.optString("id")
            if (id.isBlank()) throw IOException("Google Drive did not return uploaded file ID.")
            val uploadedName = obj.optString("name").ifBlank { fileName }
            val createdMs = parseIso8601Millis(obj.optString("createdTime"))
                .let { if (it > 0L) it else System.currentTimeMillis() }
            val sizeBytes = obj.optString("size").toLongOrNull() ?: zipFile.length()
            DriveBackupFile(
                id = id,
                name = uploadedName,
                createdTimeMillis = createdMs,
                sizeBytes = sizeBytes
            )
        }
    }

    suspend fun pruneOldBackups(
        accessToken: String,
        folderId: String,
        maxKeep: Int = MAX_CLOUD_BACKUPS
    ): Int = withContext(Dispatchers.IO) {
        val currentFiles = listBackupFiles(accessToken, folderId)
        if (currentFiles.size <= maxKeep) return@withContext 0
        val toDelete = currentFiles.drop(maxKeep)
        var deleted = 0
        for (old in toDelete) {
            try {
                deleteBackupFile(accessToken, old.id)
                deleted++
            } catch (e: DriveUnauthorizedException) {
                throw e
            } catch (_: Exception) {
                // Best-effort pruning; do not fail an otherwise successful upload
            }
        }
        deleted
    }

    suspend fun deleteBackupFile(accessToken: String, fileId: String) = withContext(Dispatchers.IO) {
        val deleteUrl = "$driveApiBaseUrl/files/$fileId".toHttpUrl()
        val request = Request.Builder()
            .url(deleteUrl)
            .header("Authorization", "Bearer $accessToken")
            .delete()
            .build()
        httpClient.newCall(request).execute().use { resp ->
            if (resp.code == 401) throw DriveUnauthorizedException("Google Drive authorization expired.")
            if (!resp.isSuccessful && resp.code != 404) {
                throw IOException(parseDriveApiError(resp.code, resp.body?.string(), "Failed to delete old Drive backup"))
            }
        }
    }

    suspend fun downloadBackupFile(
        accessToken: String,
        fileId: String,
        destFile: File
    ): File = withContext(Dispatchers.IO) {
        val downloadUrl = "$driveApiBaseUrl/files/$fileId".toHttpUrl().newBuilder()
            .addQueryParameter("alt", "media")
            .build()
        val request = Request.Builder()
            .url(downloadUrl)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        httpClient.newCall(request).execute().use { resp ->
            if (resp.code == 401) throw DriveUnauthorizedException("Google Drive authorization expired.")
            if (!resp.isSuccessful) {
                throw IOException(parseDriveApiError(resp.code, resp.body?.string(), "Failed to download backup from Google Drive"))
            }
            val body = resp.body ?: throw IOException("Empty download response from Google Drive.")
            body.byteStream().use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            }
        }
        if (!destFile.exists() || destFile.length() == 0L) {
            throw IOException("Downloaded backup file was empty.")
        }
        destFile
    }

    suspend fun performZipBackupUpload(
        context: Context,
        backupJson: String,
        accessToken: String,
        cachedFolderId: String? = null,
        timestampMillis: Long = System.currentTimeMillis()
    ): DriveUploadOutcome = withContext(Dispatchers.IO) {
        val tempZip = File(context.cacheDir, "drive_upload_${timestampMillis}.zip")
        try {
            FileOutputStream(tempZip).use { out ->
                ZipBackupHelper.exportBackupToZip(context, backupJson, out)
            }
            val folderId = ensureBackupFolder(accessToken, cachedFolderId)
            val fileName = buildDatedBackupFileName(timestampMillis)
            val uploaded = uploadBackupZip(accessToken, folderId, tempZip, fileName)
            val pruned = pruneOldBackups(accessToken, folderId, MAX_CLOUD_BACKUPS)
            val latest = listBackupFiles(accessToken, folderId)
            DriveUploadOutcome(
                folderId = folderId,
                uploadedFile = uploaded,
                prunedCount = pruned,
                latestFiles = if (latest.isNotEmpty()) latest else listOf(uploaded)
            )
        } finally {
            if (tempZip.exists()) {
                tempZip.delete()
            }
        }
    }

    private fun mapAuthExceptionMessage(e: Exception): String {
        if (e is ApiException) {
            return when (e.statusCode) {
                CommonStatusCodes.CANCELED -> "Google Drive sign-in was cancelled."
                CommonStatusCodes.NETWORK_ERROR -> "No internet connection. Connect to the internet and try again."
                CommonStatusCodes.DEVELOPER_ERROR ->
                    "Google Drive OAuth client is not configured for this app signing key (code 10)."
                CommonStatusCodes.SIGN_IN_REQUIRED ->
                    "No Google Account is signed in on this device. Sign in to Google in device Settings and try again."
                CommonStatusCodes.API_NOT_CONNECTED ->
                    "Google Play Services is unavailable or out of date on this device."
                CommonStatusCodes.INTERNAL_ERROR ->
                    "Google Play Services returned an internal error. Check internet connection and try again."
                12500 ->
                    "Google Sign-In failed (12500). Please ensure Google Play Services is updated and a Google Account is signed in."
                else -> e.localizedMessage ?: "Google Drive authorization error (code ${e.statusCode})."
            }
        }
        return e.localizedMessage ?: "Could not connect to Google Drive."
    }
}
