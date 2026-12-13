package com.example.ui.members

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.os.Build
import android.widget.Toast
import androidx.compose.runtime.rememberCoroutineScope
import coil.compose.AsyncImage
import com.example.data.model.MemberEntity
import com.example.data.repository.ConfirmLevel
import com.example.data.repository.DestructivePreview
import com.example.ui.components.DestructiveConfirmDialog
import com.example.ui.components.ShareScanOptionsDialog
import com.example.ui.components.ZoomableDocumentViewerDialog
import com.example.ui.theme.AmanahThemeColors
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.CurrencyFormatter
import com.example.util.DateUtils
import com.example.util.DocumentStorageHelper
import com.example.util.ScanShareAndExportHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private sealed interface MemberDetailPendingAction {
    data object DeleteMember : MemberDetailPendingAction
    data object RemoveDocument : MemberDetailPendingAction
    data class ReplaceDocument(val stagedPath: String) : MemberDetailPendingAction
}

@Composable
fun MemberDetailDialog(
    member: MemberEntity,
    viewModel: AmanahViewModel,
    onDismiss: () -> Unit,
    onEdit: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val extendedColors = AmanahThemeColors.current
    val currentRate by viewModel.currentRate.collectAsState()
    val totalContributions by viewModel.repository.getTotalContributionsForMember(member.id).collectAsState(initial = 0L)
    val outstandingLoan by viewModel.repository.getMemberOutstandingLoan(member.id).collectAsState(initial = 0L)

    var showFullDoc by rememberSaveable(member.id) { mutableStateOf(false) }
    var showShareScanOptions by rememberSaveable(member.id) { mutableStateOf(false) }
    var showSettlementDialog by rememberSaveable(member.id) { mutableStateOf(false) }
    var showRejoinDialog by rememberSaveable(member.id) { mutableStateOf(false) }
    var showStatementDialog by rememberSaveable(member.id) { mutableStateOf(false) }
    var pendingCameraPath by rememberSaveable(member.id) { mutableStateOf<String?>(null) }
    var canDeleteMember by remember { mutableStateOf<Boolean?>(null) }
    var deleteError by rememberSaveable(member.id) { mutableStateOf<String?>(null) }
    var pendingPreview by remember { mutableStateOf<DestructivePreview?>(null) }
    var pendingAction by remember { mutableStateOf<MemberDetailPendingAction?>(null) }
    var pendingConfirmTag by remember { mutableStateOf("destructive_confirm_btn") }

    val createMemberScanJpegLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/jpeg")
    ) { destUri ->
        val scanPath = member.documentScanUri
        if (destUri != null && scanPath != null) {
            viewModel.writeScanToUri(
                context = context,
                scanPath = scanPath,
                destUri = destUri,
                onSaved = {
                    Toast.makeText(context, "Joining form scan saved.", Toast.LENGTH_SHORT).show()
                },
                onError = { deleteError = it }
            )
        }
    }

    fun triggerDownloadMemberScan(scanPath: String) {
        val displayName = ScanShareAndExportHelper.buildMemberScanExportFileName(member)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            viewModel.saveScanToDownloads(
                context = context,
                scanPath = scanPath,
                displayName = displayName,
                onSaved = { savedLabel ->
                    Toast.makeText(context, "Saved to $savedLabel", Toast.LENGTH_LONG).show()
                },
                onError = { deleteError = it }
            )
        } else {
            createMemberScanJpegLauncher.launch(displayName)
        }
    }

    LaunchedEffect(member.id, totalContributions, outstandingLoan) {
        viewModel.checkCanDeleteMember(member.id) { eligible ->
            canDeleteMember = eligible
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                if (member.documentScanUri != null) {
                    val staged = withContext(Dispatchers.IO) {
                        DocumentStorageHelper.stageDocumentFromUri(context, uri, member.id)
                    }
                    if (staged != null) {
                        pendingAction = MemberDetailPendingAction.ReplaceDocument(staged)
                        pendingConfirmTag = "confirm_replace_document_btn"
                        pendingPreview = DestructivePreview(
                            level = ConfirmLevel.LEVEL_1,
                            title = "Replace Scanned Joining Form",
                            confirmLabel = "Replace document",
                            targetSummary = "Joining Form Scan • ${member.fullName}",
                            effects = listOf(
                                "The current scanned joining form will be deleted from this phone",
                                "The newly selected image will replace ${member.fullName}'s joining form scan"
                            )
                        )
                    } else {
                        deleteError = "Could not load the selected image."
                    }
                } else {
                    val saved = withContext(Dispatchers.IO) {
                        DocumentStorageHelper.saveDocumentFromUri(context, uri, member.id)
                    }
                    if (saved != null) {
                        viewModel.updateMemberDocument(member.id, saved)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Joining form scan attached.", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        deleteError = "Could not load the selected image."
                    }
                }
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val capturedPath = pendingCameraPath
        pendingCameraPath = null
        val capturedFile = capturedPath?.let { File(it) }
        if (success && capturedFile != null && capturedFile.exists()) {
            scope.launch {
                if (member.documentScanUri != null) {
                    val staged = withContext(Dispatchers.IO) {
                        DocumentStorageHelper.stageDocumentFromFile(context, capturedFile, member.id)
                            .also { DocumentStorageHelper.deleteDocument(capturedPath) }
                    }
                    if (staged != null) {
                        pendingAction = MemberDetailPendingAction.ReplaceDocument(staged)
                        pendingConfirmTag = "confirm_replace_document_btn"
                        pendingPreview = DestructivePreview(
                            level = ConfirmLevel.LEVEL_1,
                            title = "Replace Scanned Joining Form",
                            confirmLabel = "Replace document",
                            targetSummary = "Joining Form Scan • ${member.fullName}",
                            effects = listOf(
                                "The current scanned joining form will be deleted from this phone",
                                "The captured photo will replace ${member.fullName}'s joining form scan"
                            )
                        )
                    } else {
                        deleteError = "Could not save captured photo."
                    }
                } else {
                    val saved = withContext(Dispatchers.IO) {
                        DocumentStorageHelper.saveDocumentFromFile(context, capturedFile, member.id)
                            .also { DocumentStorageHelper.deleteDocument(capturedPath) }
                    }
                    if (saved != null) {
                        viewModel.updateMemberDocument(member.id, saved)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Joining form scan attached.", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        deleteError = "Could not save captured photo."
                    }
                }
            }
        } else {
            DocumentStorageHelper.deleteDocument(capturedPath)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                    Text(
                        text = member.fullName,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val startMonthLabel = member.dueFromMonth
                        ?.takeIf { it.isNotBlank() }
                        ?.let { DateUtils.formatYearMonth(it) }
                        ?: DateUtils.formatYearMonth(DateUtils.getNextMonth(DateUtils.toYearMonth(member.joiningDate)))
                    Text(
                        text = "Joined ${DateUtils.formatDate(member.joiningDate)} • Starts $startMonthLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit Member", tint = MaterialTheme.colorScheme.primary)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (deleteError != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Text(
                            text = deleteError!!,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                // Member contact & status card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Phone, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = member.phoneNumber, fontWeight = FontWeight.SemiBold)
                        }
                        if (!member.cnic.isNullOrBlank()) {
                            Text(
                                text = "CNIC: ${member.cnic}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (member.isActive) extendedColors.paid.copy(alpha = 0.12f) else extendedColors.unpaid.copy(alpha = 0.12f),
                                modifier = Modifier.weight(1f, fill = false).padding(end = 6.dp)
                            ) {
                                Text(
                                    text = if (member.isActive) "Status: Active" else "Exited on ${DateUtils.formatDate(member.exitDate ?: member.joiningDate)}",
                                    color = if (member.isActive) extendedColors.paid else extendedColors.unpaid,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }

                            if (member.isActive) {
                                OutlinedButton(
                                    onClick = { showSettlementDialog = true },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("exit_member_btn"),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Exit", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                                }
                            } else {
                                Button(
                                    onClick = { showRejoinDialog = true },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("reactivate_member_btn"),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Reactivate", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // Financial Overview
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(text = "Financial Overview", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(text = "Monthly Contribution:", style = MaterialTheme.typography.bodyMedium)
                            Text(text = CurrencyFormatter.formatPkr(currentRate), fontWeight = FontWeight.SemiBold)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(text = "Total Paid Contributions:", style = MaterialTheme.typography.bodyMedium)
                            Text(text = CurrencyFormatter.formatPkr(totalContributions ?: 0L), fontWeight = FontWeight.Bold, color = extendedColors.paid)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(text = "Outstanding Loan Balance:", style = MaterialTheme.typography.bodyMedium)
                            Text(text = CurrencyFormatter.formatPkr(outstandingLoan ?: 0L), fontWeight = FontWeight.Bold, color = extendedColors.gold)
                        }
                    }
                }

                // Action Buttons: Statement & Joining Form PDF
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { showStatementDialog = true },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("member_statement_btn"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Statement", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    OutlinedButton(
                        onClick = {
                            viewModel.downloadJoiningFormPdf(
                                context = context,
                                name = member.fullName,
                                phone = member.phoneNumber,
                                cnic = member.cnic,
                                joiningDate = member.joiningDate,
                                monthlyContribution = currentRate,
                                memberId = member.id
                            )
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("member_joining_form_pdf_btn"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Joining Form", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                // Joining Form Scan / Document
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Attached Document Scan",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (member.documentScanUri != null) {
                                IconButton(
                                    onClick = {
                                        viewModel.loadDestructivePreview(
                                            loader = { viewModel.repository.previewRemoveMemberDocument(member.id) },
                                            onResult = { preview ->
                                                pendingAction = MemberDetailPendingAction.RemoveDocument
                                                pendingConfirmTag = "confirm_remove_document_btn"
                                                pendingPreview = preview
                                            },
                                            onError = { deleteError = it }
                                        )
                                    },
                                    modifier = Modifier.size(48.dp).testTag("remove_document_btn")
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete Document", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        if (member.documentScanUri != null && File(member.documentScanUri).exists()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(140.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { showFullDoc = true }
                                    .testTag("member_scan_thumbnail")
                            ) {
                                AsyncImage(
                                    model = File(member.documentScanUri),
                                    contentDescription = "Member Joining Form Scan",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp),
                                    shape = RoundedCornerShape(4.dp),
                                    color = Color.Black.copy(alpha = 0.6f)
                                ) {
                                    Text(
                                        text = "Tap to zoom",
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { triggerDownloadMemberScan(member.documentScanUri) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("member_download_scan_btn"),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Download", fontSize = 12.sp, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { showShareScanOptions = true },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("member_share_scan_btn"),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Share Scan", fontSize = 12.sp, maxLines = 1)
                                }
                            }
                        } else {
                            Text(
                                text = "No signed form scan uploaded.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    photoPickerLauncher.launch(
                                        androidx.activity.result.PickVisualMediaRequest(
                                            ActivityResultContracts.PickVisualMedia.ImageOnly
                                        )
                                    )
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (member.documentScanUri == null) "Gallery" else "Replace", fontSize = 12.sp, maxLines = 1)
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = {
                                    val pair = DocumentStorageHelper.createTempCameraCaptureUri(context)
                                    if (pair != null) {
                                        pendingCameraPath = pair.second.absolutePath
                                        cameraLauncher.launch(pair.first)
                                    } else {
                                        deleteError = "Could not open camera capture file."
                                    }
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("member_detail_camera_btn"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Camera", fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }

                // Delete Member (only when member has NO payments or loans; otherwise explain Use Exit instead)
                when (canDeleteMember) {
                    true -> {
                        OutlinedButton(
                            onClick = {
                                viewModel.loadDestructivePreview(
                                    loader = { viewModel.repository.previewDeleteMember(member.id) },
                                    onResult = { preview ->
                                        pendingAction = MemberDetailPendingAction.DeleteMember
                                        pendingConfirmTag = "confirm_delete_member_btn"
                                        pendingPreview = preview
                                    },
                                    onError = { deleteError = it }
                                )
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("delete_member_btn"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Delete member", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    false -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth().testTag("use_exit_instead_notice"),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        ) {
                            Text(
                                text = "Member has payment or loan records — Use Exit instead.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    null -> Unit
                }

                // WhatsApp Sharing Button
                Button(
                    onClick = { viewModel.shareMemberStatement(context, member.id) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("member_share_statement_btn"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Share Statement on WhatsApp")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Close")
            }
        },
        shape = RoundedCornerShape(16.dp)
    )

    pendingPreview?.let { preview ->
        val action = pendingAction
        DestructiveConfirmDialog(
            preview = preview,
            onDismiss = {
                if (action is MemberDetailPendingAction.ReplaceDocument) {
                    DocumentStorageHelper.deleteDocument(action.stagedPath)
                }
                pendingPreview = null
                pendingAction = null
            },
            onConfirm = {
                when (action) {
                    MemberDetailPendingAction.DeleteMember -> {
                        viewModel.deleteMemberIfUnused(
                            memberId = member.id,
                            onSuccess = {
                                pendingPreview = null
                                pendingAction = null
                                Toast.makeText(context, "${member.fullName} deleted.", Toast.LENGTH_SHORT).show()
                                onDismiss()
                            },
                            onError = { err ->
                                pendingPreview = null
                                pendingAction = null
                                deleteError = err
                            }
                        )
                    }
                    MemberDetailPendingAction.RemoveDocument -> {
                        viewModel.removeMemberDocument(
                            memberId = member.id,
                            currentScanPath = member.documentScanUri,
                            onSuccess = {
                                pendingPreview = null
                                pendingAction = null
                                Toast.makeText(context, "Scanned joining form removed.", Toast.LENGTH_SHORT).show()
                            },
                            onError = { err ->
                                pendingPreview = null
                                pendingAction = null
                                deleteError = err
                            }
                        )
                    }
                    is MemberDetailPendingAction.ReplaceDocument -> {
                        viewModel.replaceMemberDocument(
                            context = context,
                            memberId = member.id,
                            stagedPath = action.stagedPath,
                            oldScanPath = member.documentScanUri,
                            onSuccess = {
                                pendingPreview = null
                                pendingAction = null
                                Toast.makeText(context, "Joining form scan replaced.", Toast.LENGTH_SHORT).show()
                            },
                            onError = { err ->
                                pendingPreview = null
                                pendingAction = null
                                deleteError = err
                            }
                        )
                    }
                    null -> {
                        pendingPreview = null
                    }
                }
            },
            confirmButtonTag = pendingConfirmTag
        )
    }

    if (showFullDoc && member.documentScanUri != null) {
        ZoomableDocumentViewerDialog(
            title = "Joining Form • ${member.fullName}",
            filePath = member.documentScanUri,
            onDismiss = { showFullDoc = false },
            onDownloadJpeg = { triggerDownloadMemberScan(member.documentScanUri) },
            onShare = { showShareScanOptions = true }
        )
    }

    if (showShareScanOptions && member.documentScanUri != null) {
        val scanPath = member.documentScanUri
        ShareScanOptionsDialog(
            targetTitle = "${member.fullName}'s joining form scan",
            onDismiss = { showShareScanOptions = false },
            onShareCombinedPdf = {
                viewModel.shareMemberScanPdf(
                    context = context,
                    member = member,
                    totalContributions = totalContributions ?: 0L,
                    outstandingLoan = outstandingLoan ?: 0L,
                    scanPath = scanPath
                )
            },
            onShareImageWithDetails = {
                viewModel.shareMemberScanImageWithDetails(
                    context = context,
                    member = member,
                    totalContributions = totalContributions ?: 0L,
                    outstandingLoan = outstandingLoan ?: 0L,
                    scanPath = scanPath
                )
            }
        )
    }

    if (showSettlementDialog) {
        MemberSettlementDialog(
            memberId = member.id,
            viewModel = viewModel,
            onDismiss = { showSettlementDialog = false },
            onSettlementComplete = {
                showSettlementDialog = false
                onDismiss()
            }
        )
    }

    if (showStatementDialog) {
        MemberStatementDialog(
            memberId = member.id,
            viewModel = viewModel,
            onDismiss = { showStatementDialog = false }
        )
    }

    if (showRejoinDialog) {
        RejoinMemberDialog(
            member = member,
            viewModel = viewModel,
            onDismiss = { showRejoinDialog = false },
            onReactivated = {
                showRejoinDialog = false
                onDismiss()
            }
        )
    }
}
