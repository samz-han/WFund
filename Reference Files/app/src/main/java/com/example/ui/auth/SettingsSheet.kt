package com.example.ui.auth

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SupervisorAccount
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.data.remote.AdminEntryFs
import com.example.data.remote.FirestoreConstants
import com.example.data.repository.ConfirmLevel
import com.example.data.repository.DestructivePreview
import com.example.ui.components.DestructiveConfirmDialog
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.DateUtils
import com.example.util.GitHubUpdateChecker
import com.example.util.GoogleDriveBackupManager
import com.example.util.ZipBackupHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsBottomSheet(
    cloudEmail: String = "",
    isSuperAdmin: Boolean = false,
    quickPinEnabled: Boolean = false,
    hasPinConfigured: Boolean = false,
    remindersEnabled: Boolean = true,
    reminderLeadDays: Int = 3,
    isDriveConnected: Boolean = false,
    driveAutoBackupEnabled: Boolean = false,
    onDismiss: () -> Unit,
    onManageAdmins: () -> Unit = {},
    onToggleQuickPin: (Boolean) -> Unit = {},
    onSignOut: () -> Unit = {},
    onOpenLoanReminders: () -> Unit = {},
    onChangePin: () -> Unit,
    onChangePassword: () -> Unit = {},
    onOpenBackupRestore: () -> Unit,
    onShowRecoveryCode: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    onResetAllData: () -> Unit
) {
    val sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "Security & Settings",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 8.dp)
            )

            if (cloudEmail.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .testTag("settings_account_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AdminPanelSettings,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = cloudEmail,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isSuperAdmin) "Super Admin (Full Control)" else "Committee Co-Admin (Full Ledger Access)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        TextButton(
                            onClick = {
                                onDismiss()
                                onSignOut()
                            },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("settings_sign_out_btn")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = "Sign out",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Sign Out", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (isSuperAdmin) {
                SettingsRowItem(
                    icon = Icons.Default.SupervisorAccount,
                    title = "Manage Committee Admins",
                    subtitle = "Invite co-admins by Google email, pause, or revoke access",
                    onClick = {
                        onDismiss()
                        onManageAdmins()
                    },
                    testTag = "settings_manage_admins"
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        onToggleQuickPin(!quickPinEnabled)
                    }
                    .padding(vertical = 8.dp, horizontal = 6.dp)
                    .testTag("settings_quick_pin_toggle_row"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Quick 4-Digit PIN Lock",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (quickPinEnabled) "Enabled • Require 4-digit PIN when opening or locking app" else "Off • Google Sign-In only",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = quickPinEnabled,
                    onCheckedChange = onToggleQuickPin,
                    modifier = Modifier.testTag("settings_quick_pin_toggle")
                )
            }

            if (hasPinConfigured) {
                SettingsRowItem(
                    icon = Icons.Default.Pin,
                    title = "Change Quick PIN",
                    subtitle = "Update your 4-digit quick unlock PIN",
                    onClick = {
                        onDismiss()
                        onChangePin()
                    },
                    testTag = "settings_change_pin"
                )
            }

            SettingsRowItem(
                icon = Icons.Default.Backup,
                title = "Backup & Restore",
                subtitle = when {
                    isDriveConnected && driveAutoBackupEnabled -> "Google Drive connected • Daily auto-backup on"
                    isDriveConnected -> "Google Drive connected • Manual & zip backups"
                    else -> "Export, restore, or connect Google Drive"
                },
                onClick = {
                    onDismiss()
                    onOpenBackupRestore()
                },
                testTag = "settings_backup_restore"
            )

            SettingsRowItem(
                icon = Icons.Default.NotificationsActive,
                title = "Loan Due Notifications",
                subtitle = if (remindersEnabled) {
                    "Active • Alert $reminderLeadDays ${if (reminderLeadDays == 1) "day" else "days"} before due date"
                } else {
                    "Paused — Tap to enable"
                },
                onClick = {
                    onDismiss()
                    onOpenLoanReminders()
                },
                testTag = "settings_loan_reminders"
            )

            SettingsRowItem(
                icon = Icons.Default.Info,
                title = "About & Updates",
                subtitle = "Amanah Circle v${BuildConfig.VERSION_NAME} • Check GitHub APK updates",
                onClick = {
                    onDismiss()
                    onOpenAbout()
                },
                testTag = "settings_about"
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

            if (isSuperAdmin) {
                SettingsRowItem(
                    icon = Icons.Default.DeleteForever,
                    title = "Reset All Data",
                    subtitle = "Erase local and cloud members, loans, contributions, and scans",
                    tint = MaterialTheme.colorScheme.error,
                    onClick = {
                        onDismiss()
                        onResetAllData()
                    },
                    testTag = "settings_reset_all_data"
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_co_admin_restriction_note")
                ) {
                    Text(
                        text = "Only Super Admin (${FirestoreConstants.SUPER_ADMIN_EMAIL}) can add/remove admins or reset all committee data.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun AboutDialog(
    viewModel: AmanahViewModel? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val supportEmail = "wfund66@gmail.com"
    val savedRepo by (viewModel?.savedGithubRepo?.collectAsState()
        ?: remember { mutableStateOf("") })
    val releaseInfo by (viewModel?.githubReleaseInfo?.collectAsState()
        ?: remember { mutableStateOf(null) })
    val isChecking by (viewModel?.githubUpdateChecking?.collectAsState()
        ?: remember { mutableStateOf(false) })
    val updateError by (viewModel?.githubUpdateError?.collectAsState()
        ?: remember { mutableStateOf(null) })
    var repoInput by rememberSaveable(savedRepo) { mutableStateOf(savedRepo) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "Amanah Circle",
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Version ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Developed by Assam Nasar",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            val mailIntent = Intent(Intent.ACTION_SENDTO).apply {
                                data = Uri.parse("mailto:$supportEmail")
                                putExtra(Intent.EXTRA_SUBJECT, "Amanah Circle (v${BuildConfig.VERSION_NAME})")
                            }
                            try {
                                context.startActivity(mailIntent)
                            } catch (_: ActivityNotFoundException) {
                                Toast.makeText(context, "No email app found.", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .testTag("about_email_btn")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Email,
                            contentDescription = "Send email to developer",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = supportEmail,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Synced securely to the private committee cloud for Super Admin (${FirestoreConstants.SUPER_ADMIN_EMAIL}) and invited admins only.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (viewModel != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("about_updates_card")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SystemUpdate,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "GitHub APK Updates",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            OutlinedTextField(
                                value = repoInput,
                                onValueChange = { repoInput = it },
                                label = { Text("GitHub Repository (owner/repo)") },
                                placeholder = { Text("e.g. assamnasar/amanah-circle") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("github_repo_input"),
                                shape = RoundedCornerShape(8.dp)
                            )

                            OutlinedButton(
                                onClick = { viewModel.checkForGitHubUpdate(repoInput) },
                                enabled = !isChecking,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("check_updates_btn")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (isChecking) "Checking GitHub..." else "Check for Updates", fontSize = 13.sp)
                            }

                            if (isChecking) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }

                            updateError?.takeIf { it.isNotBlank() }?.let { errMsg ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = errMsg,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(8.dp)
                                    )
                                }
                            }

                            releaseInfo?.let { info ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (info.isUpdateAvailable || info.isRollingLatestBuild)
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                    else
                                        MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        val headline = when {
                                            info.isUpdateAvailable -> "New update available: v${info.parsedVersion}"
                                            info.isRollingLatestBuild -> "Latest GitHub build: ${info.releaseTitle}"
                                            else -> "You are up to date (v${BuildConfig.VERSION_NAME})"
                                        }
                                        Text(
                                            text = headline,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        if (info.apkFileName != null) {
                                            Text(
                                                text = "${info.apkFileName} • ${GoogleDriveBackupManager.formatFileSize(info.apkSizeBytes)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (info.publishedAtMillis > 0L) {
                                            Text(
                                                text = "Published ${DateUtils.formatDateTime(info.publishedAtMillis)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Button(
                                            onClick = {
                                                val opened = GitHubUpdateChecker.openDownloadUrlInBrowser(context, info)
                                                if (!opened) {
                                                    Toast.makeText(context, "No browser app found to open link.", Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 4.dp)
                                                .heightIn(min = 48.dp)
                                                .testTag("download_github_apk_btn")
                                        ) {
                                            Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = if (info.apkDownloadUrl != null) "Download APK on GitHub" else "Open GitHub Release",
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp).testTag("about_close_btn")
            ) {
                Text("Close")
            }
        },
        shape = RoundedCornerShape(16.dp)
    )
}

@Composable
private fun SettingsRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color = MaterialTheme.colorScheme.primary,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 6.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = if (tint == MaterialTheme.colorScheme.error) tint else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun rememberPinLockoutState(viewModel: AmanahViewModel): Pair<Boolean, Int> {
    val lockoutUntil by viewModel.lockoutUntil.collectAsState()
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lockoutUntil) {
        nowMillis = System.currentTimeMillis()
        while (nowMillis < lockoutUntil) {
            delay(500L)
            nowMillis = System.currentTimeMillis()
        }
    }
    val isLockedOut = nowMillis < lockoutUntil
    val lockoutSeconds = if (isLockedOut) ((lockoutUntil - nowMillis + 999L) / 1000L).toInt() else 0
    return isLockedOut to lockoutSeconds
}

@Composable
private fun PinLockoutBanner(lockoutSeconds: Int) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth().testTag("pin_lockout_banner")
    ) {
        Text(
            text = "Too many wrong PIN attempts. Try again in ${lockoutSeconds}s.",
            color = MaterialTheme.colorScheme.onErrorContainer,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(10.dp)
        )
    }
}

@Composable
fun ChangePinDialog(
    viewModel: AmanahViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val (isLockedOut, lockoutSeconds) = rememberPinLockoutState(viewModel)
    var currentPin by rememberSaveable { mutableStateOf("") }
    var newPin by rememberSaveable { mutableStateOf("") }
    var confirmPin by rememberSaveable { mutableStateOf("") }
    var errorMessage by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change 4-Digit PIN", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isLockedOut) {
                    PinLockoutBanner(lockoutSeconds)
                }

                OutlinedTextField(
                    value = currentPin,
                    onValueChange = { if (it.length <= 4 && it.all { c -> c.isDigit() }) currentPin = it; errorMessage = "" },
                    label = { Text("Current 4-Digit PIN *") },
                    enabled = !isLockedOut,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("change_pin_current"),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = newPin,
                    onValueChange = { if (it.length <= 4 && it.all { c -> c.isDigit() }) newPin = it; errorMessage = "" },
                    label = { Text("New 4-Digit PIN *") },
                    enabled = !isLockedOut,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("change_pin_new"),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { if (it.length <= 4 && it.all { c -> c.isDigit() }) confirmPin = it; errorMessage = "" },
                    label = { Text("Confirm New PIN *") },
                    enabled = !isLockedOut,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("change_pin_confirm"),
                    shape = RoundedCornerShape(12.dp)
                )

                if (errorMessage.isNotEmpty() && !isLockedOut) {
                    Text(text = errorMessage, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (newPin != confirmPin) {
                        errorMessage = "New PINs do not match."
                        return@Button
                    }
                    viewModel.changePinWithCurrentPin(currentPin, newPin)
                        .onSuccess {
                            Toast.makeText(context, "PIN updated successfully.", Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }
                        .onFailure {
                            errorMessage = it.message ?: "Failed to update PIN."
                            currentPin = ""
                        }
                },
                enabled = !isLockedOut,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Update PIN")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
        },
        shape = RoundedCornerShape(16.dp)
    )
}

@Composable
fun ChangePasswordDialog(
    viewModel: AmanahViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val (isLockedOut, lockoutSeconds) = rememberPinLockoutState(viewModel)
    var currentPin by rememberSaveable { mutableStateOf("") }
    var newEmail by rememberSaveable { mutableStateOf("") }
    var newPassword by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var errorMessage by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change Password", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isLockedOut) {
                    PinLockoutBanner(lockoutSeconds)
                }

                OutlinedTextField(
                    value = currentPin,
                    onValueChange = { if (it.length <= 4 && it.all { c -> c.isDigit() }) currentPin = it; errorMessage = "" },
                    label = { Text("Current 4-Digit PIN *") },
                    enabled = !isLockedOut,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("change_pass_current_pin"),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = newEmail,
                    onValueChange = { newEmail = it; errorMessage = "" },
                    label = { Text("New Admin Email (Optional)") },
                    enabled = !isLockedOut,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = newPassword,
                    onValueChange = { newPassword = it; errorMessage = "" },
                    label = { Text("New Password *") },
                    enabled = !isLockedOut,
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("change_pass_new"),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it; errorMessage = "" },
                    label = { Text("Confirm New Password *") },
                    enabled = !isLockedOut,
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("change_pass_confirm"),
                    shape = RoundedCornerShape(12.dp)
                )

                if (errorMessage.isNotEmpty() && !isLockedOut) {
                    Text(text = errorMessage, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (newPassword != confirmPassword) {
                        errorMessage = "Passwords do not match."
                        return@Button
                    }
                    viewModel.changePasswordWithCurrentPin(currentPin, newPassword, newEmail.ifBlank { null })
                        .onSuccess {
                            Toast.makeText(context, "Password updated successfully.", Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }
                        .onFailure {
                            errorMessage = it.message ?: "Failed to update password."
                            currentPin = ""
                        }
                },
                enabled = !isLockedOut,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Update Password")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
        },
        shape = RoundedCornerShape(16.dp)
    )
}

@Composable
fun ShowRecoveryCodeFlowDialog(
    viewModel: AmanahViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val (isLockedOut, lockoutSeconds) = rememberPinLockoutState(viewModel)
    var pinInput by rememberSaveable { mutableStateOf("") }
    var errorMessage by rememberSaveable { mutableStateOf("") }
    var generatedCode by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmOverwrite by rememberSaveable { mutableStateOf(false) }

    if (generatedCode != null) {
        OneTimeRecoveryCodeDialog(
            recoveryCode = generatedCode!!,
            onConfirmedSaved = { viewModel.confirmRecoveryCodeSaved() },
            onDismiss = onDismiss
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Verify PIN", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .imePadding(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isLockedOut) {
                        PinLockoutBanner(lockoutSeconds)
                    }

                    Text(
                        text = "Enter your current 4-digit PIN to generate and view a new 12-character recovery code. Your previous recovery code will stop working.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { if (it.length <= 4 && it.all { c -> c.isDigit() }) pinInput = it; errorMessage = "" },
                        label = { Text("Current 4-Digit PIN *") },
                        enabled = !isLockedOut,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("verify_pin_recovery_input"),
                        shape = RoundedCornerShape(12.dp)
                    )
                    if (errorMessage.isNotEmpty() && !isLockedOut) {
                        Text(text = errorMessage, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.authManager.verifyPinWithResult(pinInput)
                            .onSuccess { confirmOverwrite = true }
                            .onFailure {
                                errorMessage = it.message ?: "Incorrect PIN."
                                pinInput = ""
                            }
                    },
                    enabled = !isLockedOut,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Generate Code")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            },
            shape = RoundedCornerShape(16.dp)
        )

        if (confirmOverwrite) {
            DestructiveConfirmDialog(
                preview = DestructivePreview(
                    level = ConfirmLevel.LEVEL_1,
                    title = "Replace Recovery Code",
                    confirmLabel = "Generate new code",
                    targetSummary = "Administrator Recovery Code",
                    effects = listOf(
                        "Your previous recovery code will immediately stop working",
                        "A new 12-character recovery code will be generated"
                    )
                ),
                onDismiss = { confirmOverwrite = false },
                onConfirm = {
                    confirmOverwrite = false
                    viewModel.regenerateRecoveryCodeWithPin(pinInput)
                        .onSuccess { code ->
                            generatedCode = code
                            Toast.makeText(context, "New recovery code generated.", Toast.LENGTH_SHORT).show()
                        }
                        .onFailure {
                            errorMessage = it.message ?: "Incorrect PIN."
                            pinInput = ""
                        }
                },
                confirmButtonTag = "confirm_generate_recovery_btn"
            )
        }
    }
}

@Composable
fun ResetAllDataDialog(
    viewModel: AmanahViewModel,
    requirePin: Boolean = true,
    forceResetLogin: Boolean = false,
    onDismiss: () -> Unit,
    onResetComplete: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (isLockedOut, lockoutSeconds) = rememberPinLockoutState(viewModel)

    var pinInput by rememberSaveable { mutableStateOf("") }
    var confirmationText by rememberSaveable { mutableStateOf("") }
    var alsoResetLogin by rememberSaveable { mutableStateOf(forceResetLogin) }
    var statusMessage by rememberSaveable { mutableStateOf("") }
    var errorMessage by rememberSaveable { mutableStateOf("") }

    val exportZipLauncher = rememberLauncherForActivityResult(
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
                    viewModel.recordExportDone()
                    statusMessage = "Backup .zip exported safely."
                } catch (e: Exception) {
                    errorMessage = "Backup export failed: ${e.message}"
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Reset All Data", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Text(
                        text = "WARNING: This permanently deletes ALL members, contributions, loans, repayments, ledger transactions, treasury balances, rate history, and saved document photos. This action cannot be undone!",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.padding(12.dp)
                    )
                }

                if (requirePin && isLockedOut) {
                    PinLockoutBanner(lockoutSeconds)
                }

                OutlinedButton(
                    onClick = {
                        exportZipLauncher.launch("amanah_circle_backup_${System.currentTimeMillis()}.zip")
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("reset_export_backup_btn"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Export backup first (.zip)")
                }

                if (statusMessage.isNotEmpty()) {
                    Text(text = statusMessage, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }

                if (requirePin) {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { if (it.length <= 4 && it.all { c -> c.isDigit() }) pinInput = it; errorMessage = "" },
                        label = { Text("Administrator PIN *") },
                        enabled = !isLockedOut,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("reset_pin_input"),
                        shape = RoundedCornerShape(12.dp)
                    )
                }

                OutlinedTextField(
                    value = confirmationText,
                    onValueChange = { confirmationText = it; errorMessage = "" },
                    label = { Text("Type RESET to confirm *") },
                    enabled = !requirePin || !isLockedOut,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("reset_confirm_word_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                if (!forceResetLogin) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { alsoResetLogin = !alsoResetLogin },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = alsoResetLogin,
                            onCheckedChange = { alsoResetLogin = it },
                            colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.error)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Also reset login", style = MaterialTheme.typography.bodyMedium)
                    }
                }

                if (errorMessage.isNotEmpty() && (!requirePin || !isLockedOut)) {
                    Text(text = errorMessage, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (confirmationText.trim() != "RESET") {
                        errorMessage = "Please type RESET in all caps to confirm."
                        return@Button
                    }
                    viewModel.resetAllData(
                        context = context,
                        pin = if (requirePin) pinInput else null,
                        requirePinCheck = requirePin,
                        alsoResetLogin = alsoResetLogin,
                        onSuccess = {
                            Toast.makeText(context, "All data has been reset.", Toast.LENGTH_SHORT).show()
                            onResetComplete()
                        },
                        onError = { err ->
                            errorMessage = err
                            pinInput = ""
                        }
                    )
                },
                enabled = (!requirePin || !isLockedOut) && confirmationText.trim() == "RESET" && (!requirePin || pinInput.length == 4),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_reset_all_btn")
            ) {
                Text("Delete Everything")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
        },
        shape = RoundedCornerShape(16.dp)
    )
}

@Composable
fun SetQuickPinDialog(
    viewModel: AmanahViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var pin by rememberSaveable { mutableStateOf("") }
    var confirmPin by rememberSaveable { mutableStateOf("") }
    var errorMessage by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Pin,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = { Text("Enable 4-Digit Quick PIN", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Set an optional 4-digit Quick PIN to lock the register on this phone between sessions. You can always reset it via Google Sign-In.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 4 && it.all { c -> c.isDigit() }) pin = it; errorMessage = "" },
                    label = { Text("4-Digit Quick PIN *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("set_quick_pin_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { if (it.length <= 4 && it.all { c -> c.isDigit() }) confirmPin = it; errorMessage = "" },
                    label = { Text("Confirm 4-Digit PIN *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("set_quick_pin_confirm_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                if (errorMessage.isNotEmpty()) {
                    Text(
                        text = errorMessage,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (pin != confirmPin) {
                        errorMessage = "PINs do not match."
                        return@Button
                    }
                    viewModel.enableQuickPin(pin)
                        .onSuccess {
                            Toast.makeText(context, "Quick PIN enabled.", Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }
                        .onFailure { err ->
                            errorMessage = err.message ?: "Failed to save Quick PIN."
                        }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.heightIn(min = 48.dp).testTag("set_quick_pin_save_btn")
            ) {
                Text("Enable Quick PIN")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
        },
        shape = RoundedCornerShape(16.dp)
    )
}

@Composable
fun ManageAdminsDialog(
    viewModel: AmanahViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coAdmins by viewModel.coAdmins.collectAsState()
    val coAdminsError by viewModel.coAdminsError.collectAsState()

    var emailInput by rememberSaveable { mutableStateOf("") }
    var nameInput by rememberSaveable { mutableStateOf("") }
    var isBusy by rememberSaveable { mutableStateOf(false) }
    var statusMessage by rememberSaveable { mutableStateOf("") }
    var errorMessage by rememberSaveable { mutableStateOf("") }
    var adminToRemove by remember { mutableStateOf<AdminEntryFs?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.SupervisorAccount,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = { Text("Manage Committee Admins", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "Permanent Super Admin",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = FirestoreConstants.SUPER_ADMIN_EMAIL,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                OutlinedTextField(
                    value = emailInput,
                    onValueChange = { emailInput = it; errorMessage = ""; statusMessage = "" },
                    label = { Text("Co-Admin Google Email *") },
                    placeholder = { Text("coadmin@gmail.com") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth().testTag("invite_admin_email_input"),
                    shape = RoundedCornerShape(10.dp)
                )

                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it; errorMessage = ""; statusMessage = "" },
                    label = { Text("Admin Display Name (Optional)") },
                    placeholder = { Text("e.g. Treasurer") },
                    singleLine = true,
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth().testTag("invite_admin_name_input"),
                    shape = RoundedCornerShape(10.dp)
                )

                Button(
                    onClick = {
                        isBusy = true
                        errorMessage = ""
                        statusMessage = ""
                        viewModel.inviteCoAdmin(
                            email = emailInput,
                            displayName = nameInput,
                            onSuccess = {
                                isBusy = false
                                statusMessage = "Co-admin ${emailInput.trim().lowercase()} added & synced."
                                emailInput = ""
                                nameInput = ""
                            },
                            onError = { err ->
                                isBusy = false
                                errorMessage = err
                            }
                        )
                    },
                    enabled = !isBusy && emailInput.isNotBlank(),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("invite_admin_submit_btn")
                ) {
                    Icon(Icons.Default.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isBusy) "Updating Permissions..." else "Invite / Activate Co-Admin", fontWeight = FontWeight.SemiBold)
                }

                if (!coAdminsError.isNullOrBlank()) {
                    Text(text = coAdminsError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (errorMessage.isNotEmpty()) {
                    Text(text = errorMessage, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (statusMessage.isNotEmpty()) {
                    Text(
                        text = statusMessage,
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.testTag("manage_admins_status")
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Text(
                    text = "Invited Co-Admins (${coAdmins.size})",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (coAdmins.isEmpty()) {
                    Text(
                        text = "No additional committee admins invited yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    coAdmins.forEach { admin ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_row_${admin.email}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = admin.displayName.ifBlank { admin.email.substringBefore("@") },
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = admin.email,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (admin.active) "Active • Full Ledger Access" else "Paused • Access Blocked",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (admin.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                    )
                                }
                                Switch(
                                    checked = admin.active,
                                    enabled = !isBusy,
                                    onCheckedChange = { newActive ->
                                        isBusy = true
                                        errorMessage = ""
                                        viewModel.setCoAdminActive(
                                            email = admin.email,
                                            active = newActive,
                                            onSuccess = {
                                                isBusy = false
                                                statusMessage = if (newActive) {
                                                    "Reactivated ${admin.email}"
                                                } else {
                                                    "Paused access for ${admin.email}"
                                                }
                                            },
                                            onError = { err ->
                                                isBusy = false
                                                errorMessage = err
                                            }
                                        )
                                    },
                                    modifier = Modifier.testTag("toggle_admin_active_${admin.email}")
                                )
                                androidx.compose.material3.IconButton(
                                    onClick = { adminToRemove = admin },
                                    enabled = !isBusy,
                                    modifier = Modifier.size(48.dp).testTag("remove_admin_btn_${admin.email}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Remove co-admin ${admin.email}",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp).testTag("manage_admins_close_btn")
            ) {
                Text("Done")
            }
        },
        shape = RoundedCornerShape(16.dp)
    )

    adminToRemove?.let { target ->
        DestructiveConfirmDialog(
            preview = DestructivePreview(
                level = ConfirmLevel.LEVEL_1,
                title = "Remove Co-Admin",
                confirmLabel = "Remove Admin",
                targetSummary = "${target.displayName.ifBlank { target.email }} (${target.email})",
                effects = listOf(
                    "${target.email} will immediately lose access to the committee ledger and cloud scans",
                    "Existing ledger records remain intact"
                )
            ),
            onDismiss = { adminToRemove = null },
            onConfirm = {
                adminToRemove = null
                isBusy = true
                viewModel.removeCoAdmin(
                    email = target.email,
                    onSuccess = {
                        isBusy = false
                        statusMessage = "Removed ${target.email}"
                        Toast.makeText(context, "Co-admin removed.", Toast.LENGTH_SHORT).show()
                    },
                    onError = { err ->
                        isBusy = false
                        errorMessage = err
                    }
                )
            },
            confirmButtonTag = "confirm_remove_admin_btn"
        )
    }
}
