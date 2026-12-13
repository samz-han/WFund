package com.example.ui.backup

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.repository.ConfirmLevel
import com.example.data.repository.DestructivePreview
import com.example.data.repository.RestoreResult
import com.example.ui.components.DestructiveConfirmDialog
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.DateUtils
import com.example.util.DriveBackupFile
import com.example.util.GoogleDriveBackupManager
import com.example.util.ZipBackupHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private sealed interface PendingDriveAction {
    data object Connect : PendingDriveAction
    data object SwitchAccount : PendingDriveAction
    data object BackupNow : PendingDriveAction
    data object RefreshList : PendingDriveAction
    data class RestoreFile(val file: DriveBackupFile) : PendingDriveAction
}

@Composable
fun BackupRestoreDialog(
    viewModel: AmanahViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lastExportTimestamp by viewModel.lastExportTimestamp.collectAsState()
    val cloudAuthState by viewModel.cloudAuthState.collectAsState()
    val isAuthorizedCoAdmin = (cloudAuthState as? com.example.data.remote.CloudAuthState.Authorized)?.isSuperAdmin == false
    val driveState by viewModel.driveConnectionState.collectAsState()
    val driveBackupFiles by viewModel.driveBackupFiles.collectAsState()
    val driveBusyMessage by viewModel.driveBusyMessage.collectAsState()

    var jsonOutput by rememberSaveable { mutableStateOf("") }
    var restoreInput by rememberSaveable { mutableStateOf("") }
    var statusMessage by rememberSaveable { mutableStateOf("") }
    var driveErrorMessage by rememberSaveable { mutableStateOf("") }
    var restorePreview by remember { mutableStateOf<DestructivePreview?>(null) }
    var pendingRestoreJson by remember { mutableStateOf<String?>(null) }
    var pendingStagedDocsDir by remember { mutableStateOf<File?>(null) }
    var pendingDriveAction by remember { mutableStateOf<PendingDriveAction?>(null) }
    var showDisconnectConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshDriveStateFromPrefs()
    }

    DisposableEffect(Unit) {
        onDispose {
            ZipBackupHelper.cleanupStagedDocuments(pendingStagedDocsDir)
        }
    }

    lateinit var launchResolution: (android.content.IntentSender) -> Unit

    fun handleDriveUpload() {
        driveErrorMessage = ""
        pendingDriveAction = PendingDriveAction.BackupNow
        viewModel.backupToGoogleDrive(
            context = context,
            onNeedsResolution = { sender -> launchResolution(sender) },
            onSuccess = { outcome ->
                pendingDriveAction = null
                driveErrorMessage = ""
                val prunedNote = if (outcome.prunedCount > 0) " (${outcome.prunedCount} older removed)" else ""
                statusMessage = "Uploaded ${outcome.uploadedFile.name} to Google Drive$prunedNote."
                Toast.makeText(context, "Google Drive backup complete!", Toast.LENGTH_SHORT).show()
            },
            onError = { err ->
                pendingDriveAction = null
                driveErrorMessage = err
                statusMessage = err
            }
        )
    }

    fun handleDriveRestoreSelect(file: DriveBackupFile) {
        driveErrorMessage = ""
        pendingDriveAction = PendingDriveAction.RestoreFile(file)
        viewModel.prepareDriveBackupRestore(
            context = context,
            driveFile = file,
            onNeedsResolution = { sender -> launchResolution(sender) },
            onReadyForConfirm = { jsonContent, stagedDir, preview ->
                pendingDriveAction = null
                driveErrorMessage = ""
                ZipBackupHelper.cleanupStagedDocuments(pendingStagedDocsDir)
                pendingStagedDocsDir = stagedDir
                pendingRestoreJson = if (preview.refusalReason == null) jsonContent else null
                restorePreview = preview
            },
            onError = { err ->
                pendingDriveAction = null
                driveErrorMessage = err
                statusMessage = err
            }
        )
    }

    val driveResolutionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        val actionToResume = pendingDriveAction
        pendingDriveAction = null
        viewModel.completeGoogleDriveResolution(
            context = context,
            resultData = activityResult.data,
            onSuccess = { email ->
                driveErrorMessage = ""
                val accountLabel = email ?: "Google Account"
                when (actionToResume) {
                    is PendingDriveAction.BackupNow -> handleDriveUpload()
                    is PendingDriveAction.RestoreFile -> handleDriveRestoreSelect(actionToResume.file)
                    is PendingDriveAction.SwitchAccount -> {
                        statusMessage = "Switched Google Drive to $accountLabel • Folder: ${GoogleDriveBackupManager.DRIVE_FOLDER_NAME} (previous Drive files untouched)"
                        Toast.makeText(context, "Google Drive switched!", Toast.LENGTH_SHORT).show()
                    }
                    else -> {
                        statusMessage = "Connected Google Drive ($accountLabel) • Folder: ${GoogleDriveBackupManager.DRIVE_FOLDER_NAME}"
                        Toast.makeText(context, "Google Drive connected!", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onError = { err ->
                driveErrorMessage = err
                statusMessage = err
            }
        )
    }

    launchResolution = { sender ->
        driveResolutionLauncher.launch(IntentSenderRequest.Builder(sender).build())
    }

    // File Export Launcher (Storage Access Framework - Zip containing backup.json & document scans)
    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val json = viewModel.repository.exportDataAsJson()
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            ZipBackupHelper.exportBackupToZip(context, json, out)
                        }
                    }
                    withContext(Dispatchers.Main) {
                        viewModel.recordExportDone()
                        statusMessage = "Backup zip (database + documents) exported successfully."
                        Toast.makeText(context, "Exported backup.zip successfully!", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        statusMessage = "Export failed: ${e.message}"
                    }
                }
            }
        }
    }

    // File Import Launcher (accepts .zip or .json)
    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    val outcome = withContext(Dispatchers.IO) {
                        val headerBytes = ByteArray(4)
                        val bytesRead = context.contentResolver.openInputStream(uri)?.use { s ->
                            s.read(headerBytes)
                        } ?: -1
                        val isZipMagic = bytesRead >= 2 &&
                            headerBytes[0] == 'P'.code.toByte() &&
                            headerBytes[1] == 'K'.code.toByte()
                        val isZipName = (uri.lastPathSegment ?: "").endsWith(".zip", ignoreCase = true) ||
                            (context.contentResolver.getType(uri)?.contains("zip", ignoreCase = true) == true)

                        if (isZipMagic || isZipName) {
                            val staged = context.contentResolver.openInputStream(uri)?.use { stream ->
                                ZipBackupHelper.stageBackupFromZip(context, stream)
                            }
                            if (staged == null) {
                                Triple<String?, File?, String?>(null, null, "Selected ZIP archive is empty, corrupted, or missing backup data.")
                            } else {
                                Triple<String?, File?, String?>(staged.jsonContent, staged.stagingDir, null)
                            }
                        } else {
                            val text = context.contentResolver.openInputStream(uri)?.use { stream ->
                                stream.reader(Charsets.UTF_8).readText()
                            }
                            if (text.isNullOrBlank()) {
                                Triple<String?, File?, String?>(null, null, "Selected file is empty.")
                            } else {
                                Triple<String?, File?, String?>(text, null, null)
                            }
                        }
                    }

                    val jsonContent = outcome.first
                    val stagedDir = outcome.second
                    val readError = outcome.third
                    if (readError != null || jsonContent.isNullOrBlank()) {
                        ZipBackupHelper.cleanupStagedDocuments(stagedDir)
                        statusMessage = readError ?: "Selected file was empty or not a valid Welfare Fund backup."
                    } else {
                        val docCount = stagedDir?.listFiles()?.count { it.isFile } ?: 0
                        val preview = viewModel.repository.previewRestoreBackup(jsonContent, docCount)
                        if (preview.refusalReason != null) {
                            ZipBackupHelper.cleanupStagedDocuments(stagedDir)
                            pendingStagedDocsDir = null
                            pendingRestoreJson = null
                        } else {
                            ZipBackupHelper.cleanupStagedDocuments(pendingStagedDocsDir)
                            pendingStagedDocsDir = stagedDir
                            pendingRestoreJson = jsonContent
                            restoreInput = jsonContent
                        }
                        restorePreview = preview
                    }
                } catch (e: Exception) {
                    statusMessage = "Failed to read backup file: ${e.message}"
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Database Backup & Restore", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Local Storage Status Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(text = "Local-First Storage Active", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(
                                text = if (lastExportTimestamp > 0L)
                                    "Last export: ${DateUtils.formatDateTime(lastExportTimestamp)}"
                                else
                                    "No export created yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Google Drive Cloud Backup Card
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("drive_backup_card"),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (driveState.isConnected)
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                        else
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = when {
                                    driveState.needsReauth -> Icons.Default.Warning
                                    driveState.isConnected -> Icons.Default.CloudDone
                                    else -> Icons.Default.CloudOff
                                },
                                contentDescription = null,
                                tint = if (driveState.needsReauth) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Google Drive Backup",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = "Folder: ${GoogleDriveBackupManager.DRIVE_FOLDER_NAME} • Keeps last 5",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (!driveBusyMessage.isNullOrBlank()) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = driveBusyMessage ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        if (!driveState.isConnected) {
                            Text(
                                text = "Save full .zip backups (database + document scans) to your Google Drive for safe recovery across devices. Recommended account: ${com.example.data.remote.FirestoreConstants.SUPER_ADMIN_EMAIL}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = {
                                    driveErrorMessage = ""
                                    pendingDriveAction = PendingDriveAction.Connect
                                    viewModel.connectGoogleDrive(
                                        context = context,
                                        onNeedsResolution = { sender -> launchResolution(sender) },
                                        onSuccess = { email ->
                                            pendingDriveAction = null
                                            driveErrorMessage = ""
                                            val label = email ?: "Google Account"
                                            statusMessage = "Connected Google Drive ($label) • Folder: ${GoogleDriveBackupManager.DRIVE_FOLDER_NAME}"
                                            Toast.makeText(context, "Google Drive connected!", Toast.LENGTH_SHORT).show()
                                        },
                                        onError = { err ->
                                            pendingDriveAction = null
                                            driveErrorMessage = err
                                            statusMessage = err
                                        }
                                    )
                                },
                                enabled = driveBusyMessage == null,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("drive_connect_btn")
                            ) {
                                Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Connect Google Drive", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = driveState.accountEmail ?: "Connected Google Account",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (driveState.lastBackupTimestamp > 0L)
                                            "Last cloud backup: ${DateUtils.formatDateTime(driveState.lastBackupTimestamp)}"
                                        else
                                            "No cloud backup uploaded yet.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (driveState.needsReauth) {
                                        Text(
                                            text = "Drive permission needs renewal — tap Back Up Now or Refresh to reconnect.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { handleDriveUpload() },
                                    enabled = driveBusyMessage == null,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("drive_backup_now_btn")
                                ) {
                                    Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Back Up Now", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }

                                OutlinedButton(
                                    onClick = {
                                        driveErrorMessage = ""
                                        pendingDriveAction = PendingDriveAction.RefreshList
                                        viewModel.refreshDriveBackups(
                                            context = context,
                                            onNeedsResolution = { sender -> launchResolution(sender) },
                                            onLoaded = { files ->
                                                pendingDriveAction = null
                                                driveErrorMessage = ""
                                                statusMessage = if (files.isEmpty())
                                                    "No backup files in '${GoogleDriveBackupManager.DRIVE_FOLDER_NAME}' yet."
                                                else
                                                    "Found ${files.size} backup(s) in Google Drive."
                                            },
                                            onError = { err ->
                                                pendingDriveAction = null
                                                driveErrorMessage = err
                                                statusMessage = err
                                            }
                                        )
                                    },
                                    enabled = driveBusyMessage == null,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("drive_refresh_btn")
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Snapshots (${driveBackupFiles.size})", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }

                            // Daily Auto-Backup Switch
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = "Daily Auto-Backup",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                                    )
                                    Text(
                                        text = "Uploads automatically once a day when online",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = driveState.autoBackupEnabled,
                                    onCheckedChange = { enabled ->
                                        viewModel.setDriveAutoBackupEnabled(context, enabled)
                                        statusMessage = if (enabled)
                                            "Daily automatic Google Drive backup enabled."
                                        else
                                            "Daily automatic Google Drive backup paused."
                                    },
                                    modifier = Modifier.testTag("drive_auto_backup_switch")
                                )
                            }

                            // Cloud Snapshots List (up to 5)
                            if (driveBackupFiles.isNotEmpty()) {
                                HorizontalDivider()
                                Text(
                                    text = "Drive Snapshots (Newest ${GoogleDriveBackupManager.MAX_CLOUD_BACKUPS})",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                driveBackupFiles.take(GoogleDriveBackupManager.MAX_CLOUD_BACKUPS).forEach { driveFile ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                Text(
                                                    text = if (driveFile.createdTimeMillis > 0L)
                                                        DateUtils.formatDateTime(driveFile.createdTimeMillis)
                                                    else
                                                        driveFile.name,
                                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${driveFile.name} • ${GoogleDriveBackupManager.formatFileSize(driveFile.sizeBytes)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            OutlinedButton(
                                                onClick = { handleDriveRestoreSelect(driveFile) },
                                                enabled = !isAuthorizedCoAdmin && driveBusyMessage == null,
                                                shape = RoundedCornerShape(8.dp),
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("drive_restore_file_${driveFile.id}")
                                            ) {
                                                Text("Restore", fontSize = 12.sp, maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        driveErrorMessage = ""
                                        pendingDriveAction = PendingDriveAction.SwitchAccount
                                        viewModel.switchGoogleDriveAccount(
                                            context = context,
                                            onNeedsResolution = { sender -> launchResolution(sender) },
                                            onSuccess = { email ->
                                                pendingDriveAction = null
                                                driveErrorMessage = ""
                                                val label = email ?: "Google Account"
                                                statusMessage = "Switched Google Drive to $label • Folder: ${GoogleDriveBackupManager.DRIVE_FOLDER_NAME} (previous Drive files untouched)"
                                                Toast.makeText(context, "Google Drive switched!", Toast.LENGTH_SHORT).show()
                                            },
                                            onError = { err ->
                                                pendingDriveAction = null
                                                driveErrorMessage = err
                                                statusMessage = err
                                            }
                                        )
                                    },
                                    enabled = driveBusyMessage == null,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("drive_switch_account_btn")
                                ) {
                                    Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Switch Account", fontSize = 12.sp)
                                }

                                TextButton(
                                    onClick = { showDisconnectConfirm = true },
                                    enabled = driveBusyMessage == null,
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("drive_disconnect_btn")
                                ) {
                                    Icon(Icons.Default.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Disconnect Drive", fontSize = 12.sp)
                                }
                            }
                        }

                        if (driveErrorMessage.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("drive_error_banner")
                            ) {
                                Text(
                                    text = driveErrorMessage,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }

                // Local Export Section
                Text(text = "1. Local Export Backup", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val defaultFileName = "welfare_fund_backup_${System.currentTimeMillis()}.zip"
                            createDocumentLauncher.launch(defaultFileName)
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("export_file_btn")
                    ) {
                        Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Export Zip", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val json = withContext(Dispatchers.IO) {
                                    viewModel.repository.exportDataAsJson()
                                }
                                withContext(Dispatchers.Main) {
                                    jsonOutput = json
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val clip = ClipData.newPlainText("Welfare Fund Backup", json)
                                    clipboard.setPrimaryClip(clip)
                                    statusMessage = "JSON copied to clipboard (last export timestamp updates only after saving a .zip file)."
                                    Toast.makeText(context, "Copied to clipboard!", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("copy_json_btn")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Copy JSON", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                if (jsonOutput.isNotEmpty()) {
                    OutlinedTextField(
                        value = jsonOutput,
                        onValueChange = {},
                        readOnly = true,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Backup Payload") },
                        shape = RoundedCornerShape(8.dp)
                    )
                }

                // Local Restore Section
                Text(text = "2. Local Restore from File", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                if (isAuthorizedCoAdmin) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("restore_co_admin_restricted_note")
                    ) {
                        Text(
                            text = "Only Super Admin (${com.example.data.remote.FirestoreConstants.SUPER_ADMIN_EMAIL}) can restore full database backups. You can still export and upload backups.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            openDocumentLauncher.launch(arrayOf("application/zip", "application/octet-stream", "application/json", "text/*", "*/*"))
                        },
                        enabled = !isAuthorizedCoAdmin,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("import_file_btn")
                    ) {
                        Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Import (.zip / .json)", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                OutlinedTextField(
                    value = restoreInput,
                    onValueChange = { restoreInput = it },
                    enabled = !isAuthorizedCoAdmin,
                    placeholder = { Text("Or paste exported JSON data here...") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("restore_json_input"),
                    shape = RoundedCornerShape(8.dp)
                )

                Button(
                    onClick = {
                        if (restoreInput.isNotBlank()) {
                            scope.launch {
                                val preview = viewModel.repository.previewRestoreBackup(restoreInput, 0)
                                ZipBackupHelper.cleanupStagedDocuments(pendingStagedDocsDir)
                                pendingStagedDocsDir = null
                                pendingRestoreJson = if (preview.refusalReason == null) restoreInput else null
                                restorePreview = preview
                            }
                        } else {
                            statusMessage = "Please import a backup file or paste backup JSON first."
                        }
                    },
                    enabled = !isAuthorizedCoAdmin,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("restore_data_btn")
                ) {
                    Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Restore Database", fontSize = 13.sp)
                }

                if (statusMessage.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = statusMessage,
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Close") }
        },
        shape = RoundedCornerShape(16.dp)
    )

    // Level 1 Confirm Disconnect Google Drive Dialog
    if (showDisconnectConfirm) {
        val accountLabel = driveState.accountEmail ?: "Connected Google Account"
        DestructiveConfirmDialog(
            preview = DestructivePreview(
                level = ConfirmLevel.LEVEL_1,
                title = "Disconnect Google Drive?",
                confirmLabel = "Disconnect",
                targetSummary = "$accountLabel • Folder: ${GoogleDriveBackupManager.DRIVE_FOLDER_NAME}",
                effects = listOf(
                    "Daily automatic Google Drive backups will stop",
                    "Your Google Account will be unlinked from Welfare Fund",
                    "Existing backup files already saved in Google Drive will not be deleted"
                )
            ),
            onDismiss = { showDisconnectConfirm = false },
            onConfirm = {
                showDisconnectConfirm = false
                viewModel.disconnectGoogleDrive(context) {
                    statusMessage = "Google Drive disconnected. Existing files in Drive remain untouched."
                    Toast.makeText(context, "Google Drive disconnected.", Toast.LENGTH_SHORT).show()
                }
            },
            confirmButtonTag = "confirm_disconnect_drive_btn"
        )
    }

    // Level 2 Confirm Restore Dialog (shared for both Google Drive & Local backups)
    restorePreview?.let { preview ->
        DestructiveConfirmDialog(
            preview = preview,
            onDismiss = {
                ZipBackupHelper.cleanupStagedDocuments(pendingStagedDocsDir)
                pendingStagedDocsDir = null
                pendingRestoreJson = null
                restorePreview = null
            },
            onExportBackupFirst = {
                createDocumentLauncher.launch("welfare_fund_backup_${System.currentTimeMillis()}.zip")
            },
            onConfirm = {
                val payload = pendingRestoreJson ?: restoreInput
                val staged = pendingStagedDocsDir
                pendingStagedDocsDir = null
                viewModel.restoreBackupWithResult(
                    context = context,
                    jsonString = payload,
                    stagedDocsDir = staged
                ) { res ->
                    restorePreview = null
                    pendingRestoreJson = null
                    when (res) {
                        is RestoreResult.Success -> {
                            statusMessage = "Database restored successfully (${res.memberCount} members, ${res.transactionCount} transactions)."
                            restoreInput = ""
                            Toast.makeText(context, "Database restored successfully!", Toast.LENGTH_SHORT).show()
                        }
                        is RestoreResult.Error -> {
                            statusMessage = res.message
                        }
                    }
                }
            },
            confirmButtonTag = "confirm_restore_backup_btn"
        )
    }
}
