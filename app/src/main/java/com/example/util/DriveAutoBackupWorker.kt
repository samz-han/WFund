package com.example.util

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.db.AppDatabase
import com.example.data.repository.AmanahRepository
import java.io.IOException

class DriveAutoBackupWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences(
            GoogleDriveBackupManager.PREFS_NAME,
            Context.MODE_PRIVATE
        )
        val state = GoogleDriveBackupManager.readState(prefs)
        if (!state.isConnected || !state.autoBackupEnabled) {
            return Result.success()
        }

        val driveManager = GoogleDriveBackupManager()
        val firstAuth = driveManager.requestAuthorization(applicationContext, state.accountEmail)
        val initialToken = when (firstAuth) {
            is DriveAuthStep.Authorized -> firstAuth.accessToken
            is DriveAuthStep.NeedsResolution -> {
                GoogleDriveBackupManager.setNeedsReauth(prefs, true)
                return Result.failure()
            }
            is DriveAuthStep.Error -> {
                return if (firstAuth.isRecoverableAuthFailure) Result.retry() else Result.failure()
            }
        }

        val db = AppDatabase.getDatabase(applicationContext)
        val repository = AmanahRepository(db)
        val backupJson = repository.exportDataAsJson()

        return try {
            val outcome = driveManager.performZipBackupUpload(
                context = applicationContext,
                backupJson = backupJson,
                accessToken = initialToken,
                cachedFolderId = state.folderId
            )
            val now = System.currentTimeMillis()
            GoogleDriveBackupManager.saveSyncSuccess(prefs, outcome.folderId, now)
            prefs.edit().putLong("last_export_timestamp", now).apply()
            Result.success()
        } catch (_: DriveUnauthorizedException) {
            driveManager.clearToken(applicationContext, initialToken)
            val refreshed = driveManager.requestAuthorization(applicationContext, state.accountEmail)
            if (refreshed !is DriveAuthStep.Authorized) {
                GoogleDriveBackupManager.setNeedsReauth(prefs, true)
                return Result.failure()
            }
            try {
                val outcome = driveManager.performZipBackupUpload(
                    context = applicationContext,
                    backupJson = backupJson,
                    accessToken = refreshed.accessToken,
                    cachedFolderId = state.folderId
                )
                val now = System.currentTimeMillis()
                GoogleDriveBackupManager.saveSyncSuccess(prefs, outcome.folderId, now)
                prefs.edit().putLong("last_export_timestamp", now).apply()
                Result.success()
            } catch (_: DriveUnauthorizedException) {
                GoogleDriveBackupManager.setNeedsReauth(prefs, true)
                Result.failure()
            } catch (_: IOException) {
                Result.retry()
            }
        } catch (_: IOException) {
            Result.retry()
        } catch (_: Exception) {
            Result.failure()
        }
    }
}
