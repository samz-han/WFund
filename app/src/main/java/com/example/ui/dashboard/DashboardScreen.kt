package com.example.ui.dashboard

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MonetizationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Payment
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.TransactionEntity
import com.example.data.model.TransactionType
import com.example.data.remote.CloudAuthState
import com.example.data.remote.CloudSyncStatus
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.AmanahThemeColors
import com.example.ui.theme.EmeraldHeroDeep
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.CurrencyFormatter
import com.example.util.DateUtils
import com.example.util.LoanDueCalculator

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: AmanahViewModel,
    onNavigateToMonthly: () -> Unit,
    onNavigateToMembers: () -> Unit,
    onNavigateToLoans: () -> Unit,
    onNavigateToLedger: () -> Unit = onNavigateToLoans,
    onOpenAddMember: () -> Unit,
    onOpenGiveLoan: () -> Unit,
    onOpenRepayment: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenSecurity: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val dashboardState by viewModel.dashboardState.collectAsState()
    val selectedMonth by viewModel.selectedMonth.collectAsState()
    val upcomingLoanAlerts by viewModel.upcomingLoanAlerts.collectAsState()
    val cloudAuthState by viewModel.cloudAuthState.collectAsState()
    val syncStatus by viewModel.syncStatus.collectAsState()
    val quickPinEnabled by viewModel.quickPinEnabled.collectAsState()

    var showLockPromptDialog by rememberSaveable { mutableStateOf(false) }
    var showMigrationGateDialog by rememberSaveable { mutableStateOf(false) }
    var migrationApprovalBusy by rememberSaveable { mutableStateOf(false) }
    var migrationApprovalError by rememberSaveable { mutableStateOf("") }

    val extendedColors = AmanahThemeColors.current

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.amanah_logo_mark_1795429998434),
                            contentDescription = "Welfare Fund logo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                        )
                        Column {
                            Text(
                                text = "Welfare Fund",
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 20.sp,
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
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenSecurity,
                        modifier = Modifier.size(48.dp).testTag("dashboard_security_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Security & Settings",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = onOpenBackup,
                        modifier = Modifier.size(48.dp).testTag("dashboard_backup_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Backup,
                            contentDescription = "Database Backup & Restore",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = {
                            if (quickPinEnabled) {
                                viewModel.lockQuickPin()
                            } else {
                                showLockPromptDialog = true
                            }
                        },
                        modifier = Modifier.size(48.dp).testTag("dashboard_lock_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = if (quickPinEnabled) "Lock App with Quick PIN" else "Lock or Sign Out",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        modifier = modifier
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize()
                .testTag("dashboard_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val authorizedUser = cloudAuthState as? CloudAuthState.Authorized
            if (authorizedUser != null) {
                item(key = "cloud_sync_pill") {
                    val (syncLabel, syncIcon, syncBg, syncFg) = when (val st = syncStatus) {
                        is CloudSyncStatus.Syncing -> QuadSyncStyle(
                            st.message.take(24),
                            Icons.Default.CloudSync,
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            MaterialTheme.colorScheme.primary
                        )
                        is CloudSyncStatus.Synced -> QuadSyncStyle(
                            "Synced",
                            Icons.Default.CloudDone,
                            extendedColors.paid.copy(alpha = 0.14f),
                            extendedColors.paid
                        )
                        is CloudSyncStatus.Offline -> QuadSyncStyle(
                            if (st.message.contains("queued", ignoreCase = true)) "Offline (Queued)" else "Offline",
                            Icons.Default.CloudOff,
                            MaterialTheme.colorScheme.surfaceVariant,
                            MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        is CloudSyncStatus.MigrationPending -> QuadSyncStyle(
                            "Sync Locked",
                            Icons.Default.Lock,
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                            MaterialTheme.colorScheme.error
                        )
                        is CloudSyncStatus.Error -> QuadSyncStyle(
                            "Retry Sync",
                            Icons.Default.ErrorOutline,
                            MaterialTheme.colorScheme.errorContainer,
                            MaterialTheme.colorScheme.error
                        )
                        CloudSyncStatus.Idle -> QuadSyncStyle(
                            "Cloud Ready",
                            Icons.Default.CloudDone,
                            MaterialTheme.colorScheme.surfaceVariant,
                            MaterialTheme.colorScheme.primary
                        )
                    }

                    Surface(
                        onClick = {
                            if (syncStatus is CloudSyncStatus.MigrationPending && authorizedUser.isSuperAdmin) {
                                migrationApprovalError = ""
                                showMigrationGateDialog = true
                            } else {
                                viewModel.triggerManualCloudSync()
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("dashboard_sync_pill")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AdminPanelSettings,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column {
                                    Text(
                                        text = if (authorizedUser.isSuperAdmin) "Super Admin" else "Committee Co-Admin",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = authorizedUser.email,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Surface(
                                shape = CircleShape,
                                color = syncBg
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = syncIcon,
                                        contentDescription = syncLabel,
                                        tint = syncFg,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = syncLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = syncFg,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                val pendingGate = syncStatus as? CloudSyncStatus.MigrationPending
                if (pendingGate != null) {
                    item(key = "migration_gate_banner") {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("migration_gate_banner"),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Cloud Sync Locked — Migration Verification Required",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = pendingGate.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "All local ledger records, reports, and backups continue working normally on this device. Automatic local-to-cloud seeding is disabled.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (authorizedUser.isSuperAdmin && pendingGate.canSuperAdminApprove) {
                                    TextButton(
                                        onClick = {
                                            migrationApprovalError = ""
                                            showMigrationGateDialog = true
                                        },
                                        modifier = Modifier.testTag("migration_gate_review_btn")
                                    ) {
                                        Text("Super Admin: Review Migration Gate", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ── Primary Treasury Hero Card ──
            item(key = "hero") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.Transparent)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                brush = Brush.linearGradient(
                                    colors = listOf(EmeraldPrimary, EmeraldHeroDeep)
                                )
                            )
                            .padding(20.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "TOTAL AVAILABLE FUNDS",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    letterSpacing = 1.2.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = Color.White.copy(alpha = 0.88f)
                            )
                            Surface(
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.2f)
                            ) {
                                Text(
                                    text = "PKR",
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = CurrencyFormatter.formatPkr(dashboardState.totalAvailableFunds),
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        // Cash & Bank Split
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "Cash in Hand",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.78f)
                                )
                                Text(
                                    text = CurrencyFormatter.formatPkr(dashboardState.cashBalance),
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    fontSize = 15.sp
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "Bank Account",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.78f)
                                )
                                Text(
                                    text = CurrencyFormatter.formatPkr(dashboardState.bankBalance),
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    fontSize = 15.sp
                                )
                            }
                        }
                    }
                }
            }

            // ── Grid Metrics (2 Columns) ──
            item(key = "metrics") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    MetricCard(
                        title = "Active Members",
                        value = "${dashboardState.activeMemberCount}",
                        icon = Icons.Default.People,
                        color = MaterialTheme.colorScheme.primary,
                        onClick = onNavigateToMembers,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCard(
                        title = "Outstanding Loans",
                        value = CurrencyFormatter.formatPkr(dashboardState.totalOutstandingLoans),
                        icon = Icons.Default.AccountBalance,
                        color = extendedColors.gold,
                        onClick = onNavigateToLoans,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // ── Upcoming / Overdue Loan Repayment Alerts Banner ──
            if (upcomingLoanAlerts.isNotEmpty()) {
                item(key = "due_alerts") {
                    val urgent = upcomingLoanAlerts.first()
                    val hasOverdue = upcomingLoanAlerts.any { it.daysUntilDue < 0 }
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
                        onClick = onNavigateToLoans,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dashboard_due_alerts_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = containerColor)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(contentColor.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.NotificationsActive,
                                    contentDescription = "Loan Repayment Due Alert",
                                    tint = contentColor,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (upcomingLoanAlerts.size == 1) {
                                        "1 Loan Repayment Due Soon"
                                    } else {
                                        "${upcomingLoanAlerts.size} Loan Repayments Due Soon"
                                    },
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = contentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${urgent.memberName}: ${CurrencyFormatter.formatPkr(urgent.installmentAmount)} (${LoanDueCalculator.formatDueStatusLabel(urgent.daysUntilDue)})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = contentColor.copy(alpha = 0.9f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "Review",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = contentColor
                            )
                        }
                    }
                }
            }

            // ── Monthly Collection Progress Card ──
            item(key = "collection_progress") {
                Card(
                    onClick = onNavigateToMonthly,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Collection — ${DateUtils.formatYearMonth(selectedMonth)}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Monthly Committee Fund Contributions",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = CurrencyFormatter.formatPkr(dashboardState.currentMonthCollection),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 16.sp,
                                maxLines = 1
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        val progress = if (dashboardState.currentMonthExpected > 0) {
                            (dashboardState.currentMonthCollection.toFloat() / dashboardState.currentMonthExpected.toFloat()).coerceIn(0f, 1f)
                        } else 0f

                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        // Status counts row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            StatusChip(label = "Paid: ${dashboardState.paidMembersCount}", color = extendedColors.paid)
                            StatusChip(label = "Partial: ${dashboardState.partialMembersCount}", color = extendedColors.partial)
                            StatusChip(label = "Unpaid: ${dashboardState.unpaidMembersCount}", color = extendedColors.unpaid)
                        }
                    }
                }
            }

            // ── Quick Actions Bar ──
            item(key = "quick_actions") {
                Text(
                    text = "Quick Actions",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item(key = "add") {
                        QuickActionButton(
                            icon = Icons.Default.Add,
                            label = "Add Member",
                            onClick = onOpenAddMember,
                            testTag = "quick_add_member"
                        )
                    }
                    item(key = "payment") {
                        QuickActionButton(
                            icon = Icons.Default.Payment,
                            label = "Record Payment",
                            onClick = onNavigateToMonthly,
                            testTag = "quick_record_payment"
                        )
                    }
                    item(key = "loan") {
                        QuickActionButton(
                            icon = Icons.Default.MonetizationOn,
                            label = "Give Loan",
                            onClick = onOpenGiveLoan,
                            testTag = "quick_give_loan"
                        )
                    }
                    item(key = "repay") {
                        QuickActionButton(
                            icon = Icons.Default.CheckCircle,
                            label = "Record Repayment",
                            onClick = onOpenRepayment,
                            testTag = "quick_repayment"
                        )
                    }
                    item(key = "share") {
                        QuickActionButton(
                            icon = Icons.Default.Share,
                            label = "Share Summary",
                            onClick = { viewModel.shareMonthlySummary(context) },
                            testTag = "quick_share_summary"
                        )
                    }
                }
            }

            // ── Recent Transactions Header ──
            item(key = "recent_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Recent Transactions",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    TextButton(
                        onClick = onNavigateToLedger,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = "View Ledger",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // ── Recent Transactions List ──
            if (dashboardState.recentTransactions.isEmpty()) {
                item(key = "recent_empty") {
                    EmptyStateCard(
                        icon = Icons.AutoMirrored.Filled.ReceiptLong,
                        title = "No Transactions Yet",
                        subtitle = "Use Quick Actions above to add members, record monthly contributions, or disburse a loan."
                    )
                }
            } else {
                items(
                    items = dashboardState.recentTransactions.take(5),
                    key = { it.id }
                ) { tx ->
                    TransactionItemRow(tx = tx)
                }
            }
        }
        }
    }

    if (showLockPromptDialog) {
        AlertDialog(
            onDismissRequest = { showLockPromptDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text("Lock or Sign Out", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Quick 4-digit PIN lock is currently turned off. You can enable Quick PIN in Settings or sign out of Google.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLockPromptDialog = false
                        viewModel.signOut()
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("dashboard_confirm_sign_out_btn")
                ) {
                    Text("Sign Out")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = {
                            showLockPromptDialog = false
                            onOpenSecurity()
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("dashboard_open_settings_pin_btn")
                    ) {
                        Text("Settings")
                    }
                    TextButton(
                        onClick = { showLockPromptDialog = false },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Cancel")
                    }
                }
            },
            shape = RoundedCornerShape(16.dp)
        )
    }

    val currentAuthUser = cloudAuthState as? CloudAuthState.Authorized
    val pendingGateState = syncStatus as? CloudSyncStatus.MigrationPending
    if (showMigrationGateDialog && currentAuthUser?.isSuperAdmin == true && pendingGateState != null) {
        AlertDialog(
            onDismissRequest = { if (!migrationApprovalBusy) showMigrationGateDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text("Migration Safety Gate", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (pendingGateState.cloudHasData) {
                            "Cloud workspace records already exist, but the server migration verification record (meta/migration_state) is not approved yet."
                        } else {
                            "This Firebase backend appears empty. Automatic seeding is disabled to prevent overwriting or bypassing migration of your historical financial records."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (pendingGateState.cloudHasData) {
                            "Only approve after verifying record counts and treasury balances match your migration reconciliation report."
                        } else {
                            "If you are migrating records from an existing backup/project, run the verified Phase 5 migration FIRST instead of approving here. Only approve an empty backend if you intentionally want a fresh start."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (migrationApprovalError.isNotBlank()) {
                        Text(
                            text = migrationApprovalError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !migrationApprovalBusy,
                    onClick = {
                        migrationApprovalBusy = true
                        migrationApprovalError = ""
                        viewModel.approveCloudMigrationGate(
                            approvalSource = if (pendingGateState.cloudHasData) {
                                "SUPER_ADMIN_VERIFIED_EXISTING_CLOUD"
                            } else {
                                "SUPER_ADMIN_EXPLICIT_FRESH_APPROVAL"
                            },
                            seedLocalIfCloudEmpty = false,
                            onSuccess = {
                                migrationApprovalBusy = false
                                showMigrationGateDialog = false
                            },
                            onError = { err ->
                                migrationApprovalBusy = false
                                migrationApprovalError = err
                            }
                        )
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_migration_gate_btn")
                ) {
                    Text(if (migrationApprovalBusy) "Verifying..." else "Approve Sync Only")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        enabled = !migrationApprovalBusy,
                        onClick = {
                            viewModel.triggerManualCloudSync()
                            showMigrationGateDialog = false
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Re-Check Server")
                    }
                    TextButton(
                        enabled = !migrationApprovalBusy,
                        onClick = { showMigrationGateDialog = false },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Keep Locked")
                    }
                }
            },
            shape = RoundedCornerShape(16.dp)
        )
    }
}

private data class QuadSyncStyle(
    val label: String,
    val icon: ImageVector,
    val bg: Color,
    val fg: Color
)

@Composable
fun MetricCard(
    title: String,
    value: String,
    icon: ImageVector,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun StatusChip(label: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.12f)
    ) {
        Text(
            text = label,
            color = color,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun QuickActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    testTag: String
) {
    FilledTonalButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.heightIn(min = 48.dp).testTag(testTag),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun TransactionItemRow(tx: TransactionEntity) {
    val extendedColors = AmanahThemeColors.current
    val isNonCashSettlement = tx.type == TransactionType.LOAN_SETTLED.name
    val isCredit = when (tx.type) {
        TransactionType.CONTRIBUTION.name,
        TransactionType.LOAN_REPAYMENT.name,
        TransactionType.CASH_DEPOSIT.name,
        TransactionType.BANK_DEPOSIT.name,
        TransactionType.OTHER_INCOME.name -> true
        else -> false
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = tx.description,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${DateUtils.formatDate(tx.date)}  •  ${tx.paymentMethod}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = if (isNonCashSettlement) {
                    CurrencyFormatter.formatPkr(tx.amount)
                } else {
                    "${if (isCredit) "+" else "-"} ${CurrencyFormatter.formatPkr(tx.amount)}"
                },
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = when {
                    isNonCashSettlement -> MaterialTheme.colorScheme.primary
                    isCredit -> extendedColors.paid
                    else -> MaterialTheme.colorScheme.onSurface
                }
            )
        }
    }
}
