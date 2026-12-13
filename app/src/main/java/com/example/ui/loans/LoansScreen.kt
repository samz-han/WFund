package com.example.ui.loans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Payment
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.example.data.model.LoanEntity
import com.example.data.model.LoanRepaymentEntity
import com.example.data.model.MemberEntity
import com.example.data.model.PaymentMethod
import com.example.data.repository.ConfirmLevel
import com.example.data.repository.DestructivePreview
import com.example.ui.components.DatePickerOutlinedField
import com.example.ui.components.DestructiveConfirmDialog
import com.example.ui.components.EmptyStateView
import com.example.ui.components.ShareScanOptionsDialog
import com.example.ui.components.ZoomableDocumentViewerDialog
import com.example.ui.theme.AmanahThemeColors
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.CurrencyFormatter
import com.example.util.DateUtils
import com.example.util.DocumentStorageHelper
import com.example.util.LoanDueAlert
import com.example.util.LoanDueCalculator
import com.example.util.ScanShareAndExportHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private sealed interface LoanScanPendingAction {
    data class RemoveScan(val loanId: Long, val currentPath: String?) : LoanScanPendingAction
    data class ReplaceScan(val loanId: Long, val stagedPath: String, val oldPath: String?) : LoanScanPendingAction
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoansScreen(
    viewModel: AmanahViewModel,
    modifier: Modifier = Modifier
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0: Active, 1: Completed
    val activeLoans by viewModel.activeLoans.collectAsState()
    val completedLoans by viewModel.completedLoans.collectAsState()
    val allMembers by viewModel.allMembers.collectAsState()
    val upcomingAlerts by viewModel.upcomingLoanAlerts.collectAsState()
    val alertsByLoanId = remember(upcomingAlerts) { upcomingAlerts.associateBy { it.loanId } }
    val memberMap = remember(allMembers) { allMembers.associateBy { it.id } }
    val totalOutstanding by viewModel.totalOutstandingLoans.collectAsState()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showDisburseDialog by rememberSaveable { mutableStateOf(false) }
    var newlyDisbursedLoanId by rememberSaveable { mutableStateOf<Long?>(null) }
    var repayLoanId by rememberSaveable { mutableStateOf<Long?>(null) }
    var historyLoanId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editLoanId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deleteLoanId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deleteLoanPreview by remember { mutableStateOf<DestructivePreview?>(null) }
    var deleteError by rememberSaveable { mutableStateOf<String?>(null) }

    var pendingScanLoanId by rememberSaveable { mutableStateOf<Long?>(null) }
    var pendingCameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    var attachSourceLoanId by rememberSaveable { mutableStateOf<Long?>(null) }
    var fullScanLoanId by rememberSaveable { mutableStateOf<Long?>(null) }
    var shareScanLoanId by rememberSaveable { mutableStateOf<Long?>(null) }
    var downloadPendingLoanId by rememberSaveable { mutableStateOf<Long?>(null) }
    var pendingScanPreview by remember { mutableStateOf<DestructivePreview?>(null) }
    var pendingScanAction by remember { mutableStateOf<LoanScanPendingAction?>(null) }
    var pendingScanConfirmTag by remember { mutableStateOf("confirm_loan_scan_btn") }

    val allLoansCombined = remember(activeLoans, completedLoans) { activeLoans + completedLoans }
    val loanForRepayment = repayLoanId?.let { id -> allLoansCombined.find { it.id == id } }
    val loanForHistory = historyLoanId?.let { id -> allLoansCombined.find { it.id == id } }
    val loanToEdit = editLoanId?.let { id -> allLoansCombined.find { it.id == id } }
    val newlyDisbursedLoan = newlyDisbursedLoanId?.let { id -> allLoansCombined.find { it.id == id } }
    val loanForFullScan = fullScanLoanId?.let { id -> allLoansCombined.find { it.id == id } }
    val loanForShareScan = shareScanLoanId?.let { id -> allLoansCombined.find { it.id == id } }

    val createLoanScanJpegLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/jpeg")
    ) { destUri ->
        val targetLoan = downloadPendingLoanId?.let { id -> allLoansCombined.find { it.id == id } }
        downloadPendingLoanId = null
        val scanPath = targetLoan?.documentScanUri
        if (destUri != null && scanPath != null) {
            viewModel.writeScanToUri(
                context = context,
                scanPath = scanPath,
                destUri = destUri,
                onSaved = {
                    Toast.makeText(context, "Signed loan form scan saved.", Toast.LENGTH_SHORT).show()
                },
                onError = { deleteError = it }
            )
        }
    }

    fun triggerDownloadLoanScan(loan: LoanEntity) {
        val scanPath = loan.documentScanUri ?: return
        val displayName = ScanShareAndExportHelper.buildLoanScanExportFileName(loan, memberMap[loan.memberId])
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
            downloadPendingLoanId = loan.id
            createLoanScanJpegLauncher.launch(displayName)
        }
    }

    fun handlePickedLoanImageUri(uri: Uri) {
        val targetLoan = pendingScanLoanId?.let { id -> allLoansCombined.find { it.id == id } } ?: return
        val memberLabel = memberMap[targetLoan.memberId]?.fullName ?: "Member #${targetLoan.memberId}"
        scope.launch {
            if (!targetLoan.documentScanUri.isNullOrBlank()) {
                val staged = withContext(Dispatchers.IO) {
                    DocumentStorageHelper.stageLoanDocumentFromUri(context, uri, targetLoan.id)
                }
                if (staged != null) {
                    pendingScanAction = LoanScanPendingAction.ReplaceScan(targetLoan.id, staged, targetLoan.documentScanUri)
                    pendingScanConfirmTag = "confirm_replace_loan_scan_btn"
                    pendingScanPreview = DestructivePreview(
                        level = ConfirmLevel.LEVEL_1,
                        title = "Replace Signed Loan Form",
                        confirmLabel = "Replace document",
                        targetSummary = "Signed Loan Form #${targetLoan.id} • $memberLabel",
                        effects = listOf(
                            "The current signed loan form scan will be deleted from this phone",
                            "The newly selected image will replace Loan #${targetLoan.id}'s signed form scan"
                        )
                    )
                } else {
                    deleteError = "Could not load the selected image."
                }
            } else {
                val saved = withContext(Dispatchers.IO) {
                    DocumentStorageHelper.saveLoanDocumentFromUri(context, uri, targetLoan.id)
                }
                if (saved != null) {
                    viewModel.updateLoanDocument(targetLoan.id, saved)
                    Toast.makeText(context, "Signed loan form attached.", Toast.LENGTH_SHORT).show()
                } else {
                    deleteError = "Could not load the selected image."
                }
            }
        }
    }

    fun handleCapturedLoanFile(capturedFile: File) {
        val targetLoan = pendingScanLoanId?.let { id -> allLoansCombined.find { it.id == id } }
        if (targetLoan == null) {
            DocumentStorageHelper.deleteDocument(capturedFile.absolutePath)
            return
        }
        val memberLabel = memberMap[targetLoan.memberId]?.fullName ?: "Member #${targetLoan.memberId}"
        scope.launch {
            if (!targetLoan.documentScanUri.isNullOrBlank()) {
                val staged = withContext(Dispatchers.IO) {
                    DocumentStorageHelper.stageLoanDocumentFromFile(context, capturedFile, targetLoan.id)
                        .also { DocumentStorageHelper.deleteDocument(capturedFile.absolutePath) }
                }
                if (staged != null) {
                    pendingScanAction = LoanScanPendingAction.ReplaceScan(targetLoan.id, staged, targetLoan.documentScanUri)
                    pendingScanConfirmTag = "confirm_replace_loan_scan_btn"
                    pendingScanPreview = DestructivePreview(
                        level = ConfirmLevel.LEVEL_1,
                        title = "Replace Signed Loan Form",
                        confirmLabel = "Replace document",
                        targetSummary = "Signed Loan Form #${targetLoan.id} • $memberLabel",
                        effects = listOf(
                            "The current signed loan form scan will be deleted from this phone",
                            "The captured photo will replace Loan #${targetLoan.id}'s signed form scan"
                        )
                    )
                } else {
                    deleteError = "Could not save captured photo."
                }
            } else {
                val saved = withContext(Dispatchers.IO) {
                    DocumentStorageHelper.saveLoanDocumentFromFile(context, capturedFile, targetLoan.id)
                        .also { DocumentStorageHelper.deleteDocument(capturedFile.absolutePath) }
                }
                if (saved != null) {
                    viewModel.updateLoanDocument(targetLoan.id, saved)
                    Toast.makeText(context, "Signed loan form attached.", Toast.LENGTH_SHORT).show()
                } else {
                    deleteError = "Could not save captured photo."
                }
            }
        }
    }

    val loanPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            handlePickedLoanImageUri(uri)
        }
    }

    val loanCameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val capturedPath = pendingCameraPath
        pendingCameraPath = null
        val capturedFile = capturedPath?.let { File(it) }
        if (success && capturedFile != null && capturedFile.exists()) {
            handleCapturedLoanFile(capturedFile)
        } else {
            DocumentStorageHelper.deleteDocument(capturedPath)
        }
    }

    val statusColors = AmanahThemeColors.current

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Loan Register",
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Interest-Free Loans and Committee Fund",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showDisburseDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("disburse_loan_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Disburse Loan")
            }
        },
        modifier = modifier
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxSize()
            ) {
                // Outstanding Loans Summary Banner
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Total Outstanding Loans",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = CurrencyFormatter.formatPkr(totalOutstanding ?: 0L),
                                fontWeight = FontWeight.Bold,
                                fontSize = 22.sp,
                                color = statusColors.gold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = statusColors.gold.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = "${activeLoans.size} Active Loans",
                                color = statusColors.gold,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // Tabs: Active vs Completed
                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.primary
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Active Loans (${activeLoans.size})", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Completed (${completedLoans.size})", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }

                val currentLoans = if (selectedTab == 0) activeLoans else completedLoans

                if (currentLoans.isEmpty()) {
                    EmptyStateView(
                        icon = Icons.Default.AccountBalance,
                        title = if (selectedTab == 0) "No Active Loans" else "No Completed Loans Yet",
                        subtitle = if (selectedTab == 0) {
                            "Tap '+' to disburse a new interest-free loan."
                        } else {
                            "Fully repaid loans will appear in this archive."
                        }
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 88.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (selectedTab == 0 && upcomingAlerts.isNotEmpty()) {
                            item(key = "upcoming_loan_alerts_banner") {
                                UpcomingLoanAlertsCard(
                                    alerts = upcomingAlerts,
                                    onRepayLoan = { loanId -> repayLoanId = loanId }
                                )
                            }
                        }

                        items(currentLoans, key = { it.id }) { loan ->
                            val member = memberMap[loan.memberId]
                            LoanCardItem(
                                loan = loan,
                                member = member,
                                dueAlert = if (selectedTab == 0) alertsByLoanId[loan.id] else null,
                                onRepay = { repayLoanId = loan.id },
                                onViewHistory = { historyLoanId = loan.id },
                                onEdit = { editLoanId = loan.id },
                                onDelete = {
                                    val targetId = loan.id
                                    deleteLoanId = targetId
                                    viewModel.loadDestructivePreview(
                                        loader = { viewModel.repository.previewDeleteLoanWithRepayments(targetId) },
                                        onResult = { deleteLoanPreview = it },
                                        onError = { err ->
                                            deleteLoanId = null
                                            deleteError = err
                                        }
                                    )
                                },
                                onDownloadLoanForm = {
                                    viewModel.downloadLoanFormPdf(context, loan, member)
                                },
                                onAttachOrReplaceScan = {
                                    pendingScanLoanId = loan.id
                                    attachSourceLoanId = loan.id
                                },
                                onViewScan = {
                                    fullScanLoanId = loan.id
                                },
                                onRemoveScan = {
                                    val targetId = loan.id
                                    val oldPath = loan.documentScanUri
                                    viewModel.loadDestructivePreview(
                                        loader = { viewModel.repository.previewRemoveLoanDocument(targetId) },
                                        onResult = { preview ->
                                            pendingScanAction = LoanScanPendingAction.RemoveScan(targetId, oldPath)
                                            pendingScanConfirmTag = "confirm_remove_loan_scan_btn"
                                            pendingScanPreview = preview
                                        },
                                        onError = { err -> deleteError = err }
                                    )
                                },
                                onDownloadScan = { triggerDownloadLoanScan(loan) },
                                onShareScan = { shareScanLoanId = loan.id }
                            )
                        }
                    }
                }
            }
        }
    }

    // Disburse Loan Dialog
    if (showDisburseDialog) {
        DisburseLoanDialog(
            members = allMembers.filter { it.isActive },
            activeLoans = activeLoans,
            onDismiss = { showDisburseDialog = false },
            onConfirm = { memberId, amount, loanDate, reason, installment, duration, method, remarks, approvalStatus, approvers, onError ->
                viewModel.disburseLoan(
                    memberId = memberId,
                    amount = amount,
                    loanDate = loanDate,
                    reason = reason,
                    monthlyInstallment = installment,
                    durationMonths = duration,
                    paymentMethod = method,
                    remarks = remarks,
                    committeeApprovalStatus = approvalStatus,
                    approvedByCommittee = approvers,
                    onSuccess = { showDisburseDialog = false },
                    onDisbursed = { newLoanId -> newlyDisbursedLoanId = newLoanId },
                    onError = onError
                )
            }
        )
    }

    // Prompt after disbursing a new loan
    newlyDisbursedLoan?.let { newLoan ->
        val newLoanMember = memberMap[newLoan.memberId]
        AlertDialog(
            onDismissRequest = { newlyDisbursedLoanId = null },
            title = { Text("Loan Saved", fontWeight = FontWeight.Bold) },
            text = { Text("Download loan form for signature now?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.downloadLoanFormPdf(context, newLoan, newLoanMember)
                        newlyDisbursedLoanId = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("download_new_loan_form_btn")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Download PDF")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { newlyDisbursedLoanId = null },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("later_loan_form_btn")
                ) {
                    Text("Later")
                }
            },
            shape = RoundedCornerShape(16.dp)
        )
    }

    // Record Repayment Dialog
    loanForRepayment?.let { loan ->
        RecordLoanRepaymentDialog(
            activeLoans = activeLoans,
            initialLoan = loan,
            members = allMembers,
            onDismiss = { repayLoanId = null },
            onConfirm = { targetLoanId, amount, paymentDate, method, remarks, onError ->
                viewModel.recordLoanRepayment(
                    loanId = targetLoanId,
                    amount = amount,
                    paymentDate = paymentDate,
                    paymentMethod = method,
                    remarks = remarks,
                    onSuccess = { repayLoanId = null },
                    onError = onError
                )
            }
        )
    }

    // Edit Loan Dialog
    loanToEdit?.let { loan ->
        val repayments by viewModel.repository.getRepaymentsForLoan(loan.id).collectAsState(initial = emptyList())
        EditLoanDialog(
            loan = loan,
            memberName = memberMap[loan.memberId]?.fullName ?: "Member #${loan.memberId}",
            hasRepayments = loan.totalRepaid > 0L || repayments.isNotEmpty(),
            onDismiss = { editLoanId = null },
            onConfirm = { newAmount, newReason, newInstallment, newDuration, newRemarks, approvalStatus, approvers, onError ->
                viewModel.updateLoanDetails(
                    loanId = loan.id,
                    newLoanAmount = newAmount,
                    newReason = newReason,
                    newInstallment = newInstallment,
                    newDurationMonths = newDuration,
                    newRemarks = newRemarks,
                    committeeApprovalStatus = approvalStatus,
                    approvedByCommittee = approvers,
                    updateCommitteeApproval = true,
                    onSuccess = { editLoanId = null },
                    onError = onError
                )
            }
        )
    }

    // Delete Loan & N Repayments Confirmation (Level 2 with upfront refusal)
    val activeDeleteLoanId = deleteLoanId
    val activeDeleteLoanPreview = deleteLoanPreview
    if (activeDeleteLoanId != null && activeDeleteLoanPreview != null) {
        DestructiveConfirmDialog(
            preview = activeDeleteLoanPreview,
            onDismiss = {
                deleteLoanId = null
                deleteLoanPreview = null
            },
            onConfirm = {
                viewModel.deleteLoanWithRepayments(
                    loanId = activeDeleteLoanId,
                    onSuccess = {
                        deleteLoanId = null
                        deleteLoanPreview = null
                        Toast.makeText(context, "Loan and repayments deleted.", Toast.LENGTH_SHORT).show()
                    },
                    onError = { err ->
                        deleteLoanId = null
                        deleteLoanPreview = null
                        deleteError = err
                    }
                )
            },
            confirmButtonTag = "confirm_delete_loan_btn"
        )
    }

    deleteError?.let { err ->
        AlertDialog(
            onDismissRequest = { deleteError = null },
            title = { Text("Cannot Delete Loan", color = MaterialTheme.colorScheme.error) },
            text = { Text(err) },
            confirmButton = {
                TextButton(onClick = { deleteError = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("OK") }
            }
        )
    }

    // Repayment History Dialog
    loanForHistory?.let { loan ->
        val member = memberMap[loan.memberId]
        val repayments by viewModel.repository.getRepaymentsForLoan(loan.id).collectAsState(initial = emptyList())
        RepaymentHistoryDialog(
            loan = loan,
            member = member,
            repayments = repayments,
            onDismiss = { historyLoanId = null }
        )
    }

    // Source chooser for attaching / replacing signed loan form
    if (attachSourceLoanId != null) {
        val targetLoanId = attachSourceLoanId!!
        val targetLoan = allLoansCombined.find { it.id == targetLoanId }
        val isReplacing = !targetLoan?.documentScanUri.isNullOrBlank()
        AlertDialog(
            onDismissRequest = { attachSourceLoanId = null },
            title = {
                Text(
                    if (isReplacing) "Replace Signed Loan Form" else "Attach Signed Loan Form",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Choose a photo source for Loan #$targetLoanId:")
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                pendingScanLoanId = targetLoanId
                                attachSourceLoanId = null
                                loanPhotoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("loan_scan_gallery_btn"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Gallery")
                        }
                        OutlinedButton(
                            onClick = {
                                val pair = DocumentStorageHelper.createTempCameraCaptureUri(context)
                                if (pair != null) {
                                    pendingScanLoanId = targetLoanId
                                    pendingCameraPath = pair.second.absolutePath
                                    attachSourceLoanId = null
                                    loanCameraLauncher.launch(pair.first)
                                } else {
                                    attachSourceLoanId = null
                                    deleteError = "Could not open camera capture file."
                                }
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("loan_scan_camera_btn"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Camera")
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = { attachSourceLoanId = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            },
            shape = RoundedCornerShape(16.dp)
        )
    }

    // Full-screen Zoomable Loan Scan Viewer
    loanForFullScan?.let { loan ->
        if (!loan.documentScanUri.isNullOrBlank()) {
            val borrowerName = memberMap[loan.memberId]?.fullName ?: "Member #${loan.memberId}"
            ZoomableDocumentViewerDialog(
                title = "Signed Loan Form #${loan.id} • $borrowerName",
                filePath = loan.documentScanUri,
                onDismiss = { fullScanLoanId = null },
                onDownloadJpeg = { triggerDownloadLoanScan(loan) },
                onShare = { shareScanLoanId = loan.id }
            )
        }
    }

    loanForShareScan?.let { loan ->
        val scanPath = loan.documentScanUri
        if (!scanPath.isNullOrBlank()) {
            val member = memberMap[loan.memberId]
            val borrowerName = member?.fullName ?: "Member #${loan.memberId}"
            ShareScanOptionsDialog(
                targetTitle = "Loan #${loan.id} signed form ($borrowerName)",
                onDismiss = { shareScanLoanId = null },
                onShareCombinedPdf = {
                    viewModel.shareLoanScanPdf(
                        context = context,
                        loan = loan,
                        member = member,
                        scanPath = scanPath
                    )
                },
                onShareImageWithDetails = {
                    viewModel.shareLoanScanImageWithDetails(
                        context = context,
                        loan = loan,
                        member = member,
                        scanPath = scanPath
                    )
                }
            )
        }
    }

    // Confirm Remove or Replace Signed Loan Form Scan
    pendingScanPreview?.let { preview ->
        val action = pendingScanAction
        DestructiveConfirmDialog(
            preview = preview,
            onDismiss = {
                if (action is LoanScanPendingAction.ReplaceScan) {
                    DocumentStorageHelper.deleteDocument(action.stagedPath)
                }
                pendingScanPreview = null
                pendingScanAction = null
            },
            onConfirm = {
                when (action) {
                    is LoanScanPendingAction.RemoveScan -> {
                        viewModel.removeLoanDocument(
                            loanId = action.loanId,
                            currentScanPath = action.currentPath,
                            onSuccess = {
                                pendingScanPreview = null
                                pendingScanAction = null
                                Toast.makeText(context, "Signed loan form scan removed.", Toast.LENGTH_SHORT).show()
                            },
                            onError = { err ->
                                pendingScanPreview = null
                                pendingScanAction = null
                                deleteError = err
                            }
                        )
                    }
                    is LoanScanPendingAction.ReplaceScan -> {
                        viewModel.replaceLoanDocument(
                            context = context,
                            loanId = action.loanId,
                            stagedPath = action.stagedPath,
                            oldScanPath = action.oldPath,
                            onSuccess = {
                                pendingScanPreview = null
                                pendingScanAction = null
                                Toast.makeText(context, "Signed loan form scan replaced.", Toast.LENGTH_SHORT).show()
                            },
                            onError = { err ->
                                pendingScanPreview = null
                                pendingScanAction = null
                                deleteError = err
                            }
                        )
                    }
                    null -> {
                        pendingScanPreview = null
                    }
                }
            },
            confirmButtonTag = pendingScanConfirmTag
        )
    }
}

@Composable
private fun UpcomingLoanAlertsCard(
    alerts: List<LoanDueAlert>,
    onRepayLoan: (Long) -> Unit
) {
    val hasOverdue = alerts.any { it.daysUntilDue < 0 }
    val containerColor = if (hasOverdue) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.tertiaryContainer
    }
    val contentColor = if (hasOverdue) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("loans_upcoming_alerts_card"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.NotificationsActive,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Approaching & Overdue Repayments (${alerts.size})",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = contentColor
                )
            }

            alerts.forEach { alert ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "${alert.memberName} • ${LoanDueCalculator.formatDueStatusLabel(alert.daysUntilDue)}",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = contentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Installment #${alert.installmentNumber}: ${CurrencyFormatter.formatPkr(alert.installmentAmount)} (Due ${DateUtils.formatDate(alert.dueDateMillis)})",
                            style = MaterialTheme.typography.bodySmall,
                            color = contentColor.copy(alpha = 0.88f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = { onRepayLoan(alert.loanId) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("alert_repay_btn_${alert.loanId}")
                    ) {
                        Text("Repay", fontWeight = FontWeight.Bold, color = contentColor)
                    }
                }
            }
        }
    }
}

@Composable
fun LoanCardItem(
    loan: LoanEntity,
    member: MemberEntity?,
    dueAlert: LoanDueAlert? = null,
    onRepay: () -> Unit,
    onViewHistory: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onDownloadLoanForm: () -> Unit = {},
    onAttachOrReplaceScan: () -> Unit = {},
    onViewScan: () -> Unit = {},
    onRemoveScan: () -> Unit = {},
    onDownloadScan: () -> Unit = {},
    onShareScan: () -> Unit = {}
) {
    val statusColors = AmanahThemeColors.current
    val progress = if (loan.loanAmount > 0) {
        (loan.totalRepaid.toFloat() / loan.loanAmount.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("loan_card_${loan.id}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = member?.fullName ?: "Unknown Member",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Disbursed: ${DateUtils.formatDate(loan.loanDate)}  •  ${loan.repaymentDurationMonths} Months",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (loan.status == "ACTIVE") statusColors.gold.copy(alpha = 0.14f) else statusColors.paid.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = loan.status,
                        color = if (loan.status == "ACTIVE") statusColors.gold else statusColors.paid,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            if (dueAlert != null) {
                Spacer(modifier = Modifier.height(6.dp))
                val isOverdue = dueAlert.daysUntilDue < 0
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (isOverdue) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer
                    }
                ) {
                    Text(
                        text = "${LoanDueCalculator.formatDueStatusLabel(dueAlert.daysUntilDue)} • Due ${DateUtils.formatDate(dueAlert.dueDateMillis)} (${CurrencyFormatter.formatPkr(dueAlert.installmentAmount)})",
                        color = if (isOverdue) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        },
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (loan.status == "ACTIVE" && loan.outstandingBalance > 0L) {
                val totalInstallments = loan.repaymentDurationMonths.coerceAtLeast(1)
                val coveredInstallments = if (loan.monthlyInstallment > 0L) {
                    (loan.totalRepaid / loan.monthlyInstallment).toInt()
                } else 0
                val nextInstallment = (coveredInstallments + 1).coerceAtMost(totalInstallments)
                val fifthDueMillis = DateUtils.getFifthOfMonthMillis(loan.loanDate, nextInstallment)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Installment #$nextInstallment/$totalInstallments • 5th-of-Month Schedule: ${DateUtils.formatDate(fifthDueMillis)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("loan_due_schedule_${loan.id}")
                )
            }

            if (!loan.loanReason.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Reason: ${loan.loanReason}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!loan.committeeApprovalStatus.isNullOrBlank() || !loan.approvedByCommittee.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                val isRejected = loan.committeeApprovalStatus.equals(LoanEntity.APPROVAL_REJECTED, ignoreCase = true)
                val statusLabel = if (isRejected) "Rejected" else "Approved"
                val approvers = LoanEntity.parseCommitteeApprovers(loan.approvedByCommittee)
                val approversText = if (approvers.isNotEmpty()) " (${approvers.joinToString(", ")})" else ""
                Text(
                    text = "Committee: $statusLabel$approversText",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isRejected) MaterialTheme.colorScheme.error else statusColors.paid,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("loan_committee_approval_${loan.id}")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = if (progress >= 1f) statusColors.paid else MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(text = "Loan Amount", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(text = CurrencyFormatter.formatPkr(loan.loanAmount), fontWeight = FontWeight.Bold)
                }
                Column {
                    Text(text = "Repaid", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(text = CurrencyFormatter.formatPkr(loan.totalRepaid), fontWeight = FontWeight.Bold, color = statusColors.paid)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(text = "Outstanding", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(text = CurrencyFormatter.formatPkr(loan.outstandingBalance), fontWeight = FontWeight.Bold, color = statusColors.gold)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Action Buttons (>= 48dp height/touch targets)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onViewHistory,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("History", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                if (loan.status == "ACTIVE") {
                    Button(
                        onClick = onRepay,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("loan_repay_btn_${loan.id}")
                    ) {
                        Icon(Icons.Default.Payment, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Repay", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.size(48.dp).testTag("loan_edit_btn_${loan.id}")
                ) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit loan", tint = MaterialTheme.colorScheme.primary)
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(48.dp).testTag("loan_delete_btn_${loan.id}")
                ) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete loan", tint = MaterialTheme.colorScheme.error)
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Loan Form PDF & Signed Scan section
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onDownloadLoanForm,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("loan_form_pdf_btn_${loan.id}")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Loan Form", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                if (loan.documentScanUri.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = onAttachOrReplaceScan,
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("loan_attach_scan_btn_${loan.id}")
                    ) {
                        Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Attach signed form", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            if (!loan.documentScanUri.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Signed Loan Form Scan",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )

                        if (File(loan.documentScanUri).exists()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(110.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onViewScan() }
                                    .testTag("loan_scan_thumbnail_${loan.id}")
                            ) {
                                AsyncImage(
                                    model = File(loan.documentScanUri),
                                    contentDescription = "Signed Loan Form Scan",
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
                                        text = "Tap to view",
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "Signed scan attached (preview file missing on phone).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                onClick = onViewScan,
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("loan_view_scan_btn_${loan.id}")
                            ) {
                                Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("View", fontSize = 12.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onAttachOrReplaceScan,
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("loan_replace_scan_btn_${loan.id}")
                            ) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Replace", fontSize = 12.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onRemoveScan,
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("loan_remove_scan_btn_${loan.id}")
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Remove", fontSize = 12.sp, color = MaterialTheme.colorScheme.error, maxLines = 1)
                            }
                        }

                        if (File(loan.documentScanUri).exists()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onDownloadScan,
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("loan_download_scan_btn_${loan.id}")
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Download", fontSize = 12.sp, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onShareScan,
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("loan_share_scan_btn_${loan.id}")
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Share Scan", fontSize = 12.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EditLoanDialog(
    loan: LoanEntity,
    memberName: String,
    hasRepayments: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (
        amount: Long,
        reason: String?,
        installment: Long,
        duration: Int,
        remarks: String?,
        committeeApprovalStatus: String,
        approvedByCommittee: String?,
        onError: (String) -> Unit
    ) -> Unit
) {
    val existingApprovers = remember(loan.id, loan.approvedByCommittee) {
        LoanEntity.parseCommitteeApprovers(loan.approvedByCommittee)
    }
    var amountText by rememberSaveable(loan.id) { mutableStateOf(loan.loanAmount.toString()) }
    var durationText by rememberSaveable(loan.id) { mutableStateOf(loan.repaymentDurationMonths.toString()) }
    var installmentText by rememberSaveable(loan.id) { mutableStateOf(loan.monthlyInstallment.toString()) }
    var reason by rememberSaveable(loan.id) { mutableStateOf(loan.loanReason ?: "") }
    var remarks by rememberSaveable(loan.id) { mutableStateOf(loan.remarks ?: "") }
    var committeeApproved by rememberSaveable(loan.id) {
        mutableStateOf(!loan.committeeApprovalStatus.equals(LoanEntity.APPROVAL_REJECTED, ignoreCase = true))
    }
    var approver1 by rememberSaveable(loan.id) { mutableStateOf(existingApprovers.getOrElse(0) { "" }) }
    var approver2 by rememberSaveable(loan.id) { mutableStateOf(existingApprovers.getOrElse(1) { "" }) }
    var approver3 by rememberSaveable(loan.id) { mutableStateOf(existingApprovers.getOrElse(2) { "" }) }
    var dialogError by rememberSaveable(loan.id) { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Edit Loan Details", fontWeight = FontWeight.Bold)
                Text(
                    text = memberName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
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
                if (dialogError.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Text(
                            text = dialogError,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it; dialogError = "" },
                    label = { Text("Loan Amount (PKR)") },
                    enabled = !hasRepayments,
                    supportingText = if (hasRepayments) {
                        { Text("Amount cannot be edited once repayments exist.") }
                    } else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("edit_loan_amount_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = installmentText,
                        onValueChange = { installmentText = it; dialogError = "" },
                        label = { Text("Installment (PKR)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("edit_loan_installment_input"),
                        shape = RoundedCornerShape(12.dp)
                    )
                    OutlinedTextField(
                        value = durationText,
                        onValueChange = { durationText = it; dialogError = "" },
                        label = { Text("Months") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("edit_loan_duration_input"),
                        shape = RoundedCornerShape(12.dp)
                    )
                }

                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Loan Reason") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("edit_loan_reason_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("Remarks (Optional)") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("edit_loan_remarks_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Committee Approval",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { committeeApproved = !committeeApproved },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = committeeApproved,
                                onCheckedChange = { committeeApproved = it },
                                modifier = Modifier.testTag("edit_committee_approved_checkbox")
                            )
                            Text(
                                text = "3-member committee approval confirmed",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        OutlinedTextField(
                            value = approver1,
                            onValueChange = { approver1 = it },
                            label = { Text("Committee Member 1 (Optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("edit_approver_1_input"),
                            shape = RoundedCornerShape(10.dp)
                        )
                        OutlinedTextField(
                            value = approver2,
                            onValueChange = { approver2 = it },
                            label = { Text("Committee Member 2 (Optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("edit_approver_2_input"),
                            shape = RoundedCornerShape(10.dp)
                        )
                        OutlinedTextField(
                            value = approver3,
                            onValueChange = { approver3 = it },
                            label = { Text("Committee Member 3 (Optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("edit_approver_3_input"),
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amount = if (hasRepayments) loan.loanAmount else CurrencyFormatter.parsePkr(amountText)
                    val installment = CurrencyFormatter.parsePkr(installmentText)
                    val duration = durationText.toIntOrNull() ?: 0
                    if (amount <= 0 || installment <= 0 || duration <= 0) {
                        dialogError = "Amount, installment, and duration must be greater than 0."
                        return@Button
                    }
                    val approvalStatus = if (committeeApproved) LoanEntity.APPROVAL_APPROVED else LoanEntity.APPROVAL_REJECTED
                    val approvers = LoanEntity.formatCommitteeApprovers(approver1, approver2, approver3)
                    onConfirm(
                        amount,
                        reason.trim().ifBlank { null },
                        installment,
                        duration,
                        remarks.trim().ifBlank { null },
                        approvalStatus,
                        approvers
                    ) { err -> dialogError = err }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.heightIn(min = 48.dp).testTag("save_edit_loan_btn")
            ) {
                Text("Save Loan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
        },
        shape = RoundedCornerShape(16.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DisburseLoanDialog(
    members: List<MemberEntity>,
    activeLoans: List<LoanEntity> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (
        memberId: Long,
        amount: Long,
        loanDate: Long,
        reason: String?,
        installment: Long,
        duration: Int,
        method: PaymentMethod,
        remarks: String?,
        committeeApprovalStatus: String,
        approvedByCommittee: String?,
        onError: (String) -> Unit
    ) -> Unit
) {
    val context = LocalContext.current
    var selectedMemberId by rememberSaveable { mutableStateOf(members.firstOrNull()?.id) }
    val selectedMember = selectedMemberId?.let { id -> members.find { it.id == id } } ?: members.firstOrNull()
    var memberExpanded by remember { mutableStateOf(false) }

    var amountText by rememberSaveable { mutableStateOf("50000") }
    var durationText by rememberSaveable { mutableStateOf("10") }
    var disbursementDate by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    var reason by rememberSaveable { mutableStateOf("") }
    var remarks by rememberSaveable { mutableStateOf("") }
    var committeeApproved by rememberSaveable { mutableStateOf(true) }
    var approver1 by rememberSaveable { mutableStateOf("") }
    var approver2 by rememberSaveable { mutableStateOf("") }
    var approver3 by rememberSaveable { mutableStateOf("") }
    var selectedMethodName by rememberSaveable { mutableStateOf(PaymentMethod.BANK_TRANSFER.name) }
    val selectedMethod = runCatching { PaymentMethod.valueOf(selectedMethodName) }.getOrDefault(PaymentMethod.BANK_TRANSFER)
    var methodExpanded by remember { mutableStateOf(false) }
    var dialogError by rememberSaveable { mutableStateOf("") }

    val hasActiveLoan = selectedMember != null && activeLoans.any { it.memberId == selectedMember.id }

    val cal = java.util.Calendar.getInstance().apply { timeInMillis = disbursementDate }
    val datePickerDialog = android.app.DatePickerDialog(
        context,
        { _, year, month, dayOfMonth ->
            val newCal = java.util.Calendar.getInstance().apply {
                set(year, month, dayOfMonth, 12, 0, 0)
            }
            disbursementDate = newCal.timeInMillis
        },
        cal.get(java.util.Calendar.YEAR),
        cal.get(java.util.Calendar.MONTH),
        cal.get(java.util.Calendar.DAY_OF_MONTH)
    )

    val amount = CurrencyFormatter.parsePkr(amountText)
    val duration = durationText.toIntOrNull()?.coerceAtLeast(1) ?: 1
    val calculatedInstallment = if (duration > 0 && amount > 0) (amount + duration - 1) / duration else amount

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Disburse Interest-Free Loan", fontWeight = FontWeight.Bold, fontSize = 18.sp) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (dialogError.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Text(
                            text = dialogError,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (hasActiveLoan) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Text(
                            text = "Selected member already has an active loan. Only one active loan per member is permitted.",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = memberExpanded,
                    onExpandedChange = { memberExpanded = !memberExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedMember?.fullName ?: "Select Member",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Recipient Member *") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = memberExpanded) },
                        modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable, true).testTag("disburse_member_field"),
                        shape = RoundedCornerShape(12.dp)
                    )
                    ExposedDropdownMenu(
                        expanded = memberExpanded,
                        onDismissRequest = { memberExpanded = false }
                    ) {
                        members.forEach { m ->
                            val memberActiveLoan = activeLoans.find { it.memberId == m.id }
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text("${m.fullName} (${m.phoneNumber})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (memberActiveLoan != null) {
                                            Text(
                                                "Active Loan: ${CurrencyFormatter.formatPkr(memberActiveLoan.outstandingBalance)}",
                                                color = MaterialTheme.colorScheme.error,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                },
                                onClick = {
                                    selectedMemberId = m.id
                                    memberExpanded = false
                                    dialogError = ""
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it; dialogError = "" },
                    label = { Text("Loan Amount (PKR) *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("disburse_amount_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = durationText,
                        onValueChange = { durationText = it; dialogError = "" },
                        label = { Text("Duration (Mo)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    )

                    OutlinedTextField(
                        value = CurrencyFormatter.formatPkr(calculatedInstallment),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Installment/mo") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    )
                }

                DatePickerOutlinedField(
                    value = DateUtils.formatDate(disbursementDate),
                    label = "Disbursement Date",
                    onPickDate = { datePickerDialog.show() }
                )

                ExposedDropdownMenuBox(
                    expanded = methodExpanded,
                    onExpandedChange = { methodExpanded = !methodExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedMethod.displayName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Disbursement Method") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = methodExpanded) },
                        modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable, true),
                        shape = RoundedCornerShape(12.dp)
                    )
                    ExposedDropdownMenu(
                        expanded = methodExpanded,
                        onDismissRequest = { methodExpanded = false }
                    ) {
                        PaymentMethod.values().forEach { method ->
                            DropdownMenuItem(
                                text = { Text(method.displayName) },
                                onClick = {
                                    selectedMethodName = method.name
                                    methodExpanded = false
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Loan Reason (e.g. Medical, Education)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("Remarks (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Committee Approval (Rules 3 & 6)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { committeeApproved = !committeeApproved; dialogError = "" },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = committeeApproved,
                                onCheckedChange = { committeeApproved = it; dialogError = "" },
                                modifier = Modifier.testTag("disburse_committee_approved_checkbox")
                            )
                            Text(
                                text = "3-member committee approval confirmed",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        OutlinedTextField(
                            value = approver1,
                            onValueChange = { approver1 = it },
                            label = { Text("Committee Member 1 (Optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("disburse_approver_1_input"),
                            shape = RoundedCornerShape(10.dp)
                        )
                        OutlinedTextField(
                            value = approver2,
                            onValueChange = { approver2 = it },
                            label = { Text("Committee Member 2 (Optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("disburse_approver_2_input"),
                            shape = RoundedCornerShape(10.dp)
                        )
                        OutlinedTextField(
                            value = approver3,
                            onValueChange = { approver3 = it },
                            label = { Text("Committee Member 3 (Optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("disburse_approver_3_input"),
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val m = selectedMember ?: return@Button
                    if (hasActiveLoan) {
                        dialogError = "Member already has an active loan. Only one active loan per member is allowed."
                        return@Button
                    }
                    if (!committeeApproved) {
                        dialogError = "3-member committee approval is required before disbursing a loan."
                        return@Button
                    }
                    if (amount <= 0) {
                        dialogError = "Loan amount must be greater than 0."
                        return@Button
                    }
                    val approvers = LoanEntity.formatCommitteeApprovers(approver1, approver2, approver3)
                    onConfirm(
                        m.id,
                        amount,
                        disbursementDate,
                        reason.trim().ifBlank { null },
                        calculatedInstallment,
                        duration,
                        selectedMethod,
                        remarks.trim().ifBlank { null },
                        LoanEntity.APPROVAL_APPROVED,
                        approvers
                    ) { err ->
                        dialogError = err
                    }
                },
                enabled = !hasActiveLoan && selectedMember != null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_disburse_btn")
            ) {
                Text("Disburse Loan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
        },
        shape = RoundedCornerShape(16.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordLoanRepaymentDialog(
    activeLoans: List<LoanEntity>,
    initialLoan: LoanEntity? = null,
    members: List<MemberEntity>,
    onDismiss: () -> Unit,
    onConfirm: (targetLoanId: Long, amount: Long, paymentDate: Long, method: PaymentMethod, remarks: String?, onError: (String) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val memberMap = remember(members) { members.associateBy { it.id } }
    var selectedLoanId by rememberSaveable { mutableStateOf((initialLoan ?: activeLoans.firstOrNull())?.id) }
    val selectedLoan = selectedLoanId?.let { id -> activeLoans.find { it.id == id } } ?: activeLoans.firstOrNull()
    var loanSelectorExpanded by remember { mutableStateOf(false) }

    var amountInput by rememberSaveable(selectedLoan?.id) {
        mutableStateOf(selectedLoan?.let { it.monthlyInstallment.coerceAtMost(it.outstandingBalance).toString() } ?: "0")
    }
    var paymentDate by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    var selectedMethodName by rememberSaveable { mutableStateOf(PaymentMethod.CASH.name) }
    val selectedMethod = runCatching { PaymentMethod.valueOf(selectedMethodName) }.getOrDefault(PaymentMethod.CASH)
    var methodExpanded by remember { mutableStateOf(false) }
    var remarks by rememberSaveable { mutableStateOf("") }
    var dialogError by rememberSaveable { mutableStateOf("") }

    val currentLoan = selectedLoan

    val cal = java.util.Calendar.getInstance().apply { timeInMillis = paymentDate }
    val datePickerDialog = android.app.DatePickerDialog(
        context,
        { _, year, month, dayOfMonth ->
            val newCal = java.util.Calendar.getInstance().apply {
                set(year, month, dayOfMonth, 12, 0, 0)
            }
            paymentDate = newCal.timeInMillis
        },
        cal.get(java.util.Calendar.YEAR),
        cal.get(java.util.Calendar.MONTH),
        cal.get(java.util.Calendar.DAY_OF_MONTH)
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Record Loan Repayment", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (dialogError.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Text(
                            text = dialogError,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (activeLoans.isNotEmpty()) {
                    ExposedDropdownMenuBox(
                        expanded = loanSelectorExpanded,
                        onExpandedChange = { loanSelectorExpanded = !loanSelectorExpanded }
                    ) {
                        OutlinedTextField(
                            value = currentLoan?.let {
                                "${memberMap[it.memberId]?.fullName ?: "Member #${it.memberId}"} (Bal: ${CurrencyFormatter.formatPkr(it.outstandingBalance)})"
                            } ?: "Select Active Loan",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Select Loan / Member *") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = loanSelectorExpanded) },
                            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable, true),
                            shape = RoundedCornerShape(12.dp)
                        )
                        ExposedDropdownMenu(
                            expanded = loanSelectorExpanded,
                            onDismissRequest = { loanSelectorExpanded = false }
                        ) {
                            activeLoans.forEach { l ->
                                val mName = memberMap[l.memberId]?.fullName ?: "Member #${l.memberId}"
                                DropdownMenuItem(
                                    text = {
                                        Text("$mName — Outstanding: ${CurrencyFormatter.formatPkr(l.outstandingBalance)}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    },
                                    onClick = {
                                        selectedLoanId = l.id
                                        loanSelectorExpanded = false
                                        dialogError = ""
                                    }
                                )
                            }
                        }
                    }
                }

                if (currentLoan != null) {
                    Text(
                        text = "Outstanding: ${CurrencyFormatter.formatPkr(currentLoan.outstandingBalance)}  •  Installment: ${CurrencyFormatter.formatPkr(currentLoan.monthlyInstallment)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )

                    OutlinedTextField(
                        value = amountInput,
                        onValueChange = { amountInput = it; dialogError = "" },
                        label = { Text("Repayment Amount (PKR) *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("repayment_amount_input"),
                        shape = RoundedCornerShape(12.dp)
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { amountInput = currentLoan.monthlyInstallment.coerceAtMost(currentLoan.outstandingBalance).toString(); dialogError = "" },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("1 Installment", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { amountInput = currentLoan.outstandingBalance.toString(); dialogError = "" },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("Full Balance", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    DatePickerOutlinedField(
                        value = DateUtils.formatDate(paymentDate),
                        label = "Repayment Date",
                        onPickDate = { datePickerDialog.show() }
                    )

                    ExposedDropdownMenuBox(
                        expanded = methodExpanded,
                        onExpandedChange = { methodExpanded = !methodExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedMethod.displayName,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Payment Method") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = methodExpanded) },
                            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable, true),
                            shape = RoundedCornerShape(12.dp)
                        )
                        ExposedDropdownMenu(
                            expanded = methodExpanded,
                            onDismissRequest = { methodExpanded = false }
                        ) {
                            PaymentMethod.values().forEach { method ->
                                DropdownMenuItem(
                                    text = { Text(method.displayName) },
                                    onClick = {
                                        selectedMethodName = method.name
                                        methodExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = remarks,
                        onValueChange = { remarks = it },
                        label = { Text("Remarks (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                } else {
                    Text("No active loan available to repay.", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            if (currentLoan != null) {
                Button(
                    onClick = {
                        val amount = CurrencyFormatter.parsePkr(amountInput)
                        if (amount <= 0) {
                            dialogError = "Repayment amount must be greater than 0."
                            return@Button
                        }
                        if (amount > currentLoan.outstandingBalance) {
                            dialogError = "Repayment amount (${CurrencyFormatter.formatPkr(amount)}) cannot exceed outstanding balance of ${CurrencyFormatter.formatPkr(currentLoan.outstandingBalance)}."
                            return@Button
                        }
                        onConfirm(currentLoan.id, amount, paymentDate, selectedMethod, remarks.trim().ifBlank { null }) { err ->
                            dialogError = err
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_loan_repayment_btn")
                ) {
                    Text("Save Repayment")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
        },
        shape = RoundedCornerShape(16.dp)
    )
}

@Composable
fun RepaymentHistoryDialog(
    loan: LoanEntity,
    member: MemberEntity?,
    repayments: List<LoanRepaymentEntity>,
    onDismiss: () -> Unit
) {
    val statusColors = AmanahThemeColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Repayment History", fontWeight = FontWeight.Bold)
                Text(
                    text = "${member?.fullName ?: "Member"}  •  Loan: ${CurrencyFormatter.formatPkr(loan.loanAmount)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            if (repayments.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    Text("No repayments recorded yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(repayments, key = { it.id }) { rep ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(text = DateUtils.formatDate(rep.repaymentDate), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text(text = rep.paymentMethod, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(
                                    text = "+ ${CurrencyFormatter.formatPkr(rep.amount)}",
                                    fontWeight = FontWeight.Bold,
                                    color = statusColors.paid
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Close") }
        },
        shape = RoundedCornerShape(16.dp)
    )
}
