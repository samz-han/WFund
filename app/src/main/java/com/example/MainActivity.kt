package com.example

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import com.example.data.remote.CloudAuthState
import com.example.data.remote.configureAppCheck
import com.example.ui.auth.AboutDialog
import com.example.ui.auth.AccessRestrictedScreen
import com.example.ui.auth.ChangePasswordDialog
import com.example.ui.auth.ChangePinDialog
import com.example.ui.auth.CheckingCloudAccessScreen
import com.example.ui.auth.GoogleSignInScreen
import com.example.ui.auth.LoanReminderSettingsDialog
import com.example.ui.auth.ManageAdminsDialog
import com.example.ui.auth.OpeningBalanceDialog
import com.example.ui.auth.QuickPinUnlockScreen
import com.example.ui.auth.RecoveryCodeGateScreen
import com.example.ui.auth.ResetAllDataDialog
import com.example.ui.auth.SetQuickPinDialog
import com.example.ui.auth.SettingsBottomSheet
import com.example.ui.auth.ShowRecoveryCodeFlowDialog
import com.example.ui.backup.BackupRestoreDialog
import com.example.ui.dashboard.DashboardScreen
import com.example.ui.loans.DisburseLoanDialog
import com.example.ui.loans.LoansScreen
import com.example.ui.loans.RecordLoanRepaymentDialog
import com.example.ui.members.AddEditMemberDialog
import com.example.ui.members.MembersScreen
import com.example.ui.navigation.NavigationItem
import com.example.ui.reports.ReportsScreen
import com.example.ui.theme.AmanahTheme
import com.example.ui.transactions.TransactionsScreen
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.LoanNotificationHelper

class MainActivity : ComponentActivity() {
    private val viewModel: AmanahViewModel by viewModels {
        ViewModelProvider.AndroidViewModelFactory(application)
    }
    private val notificationNavigationTarget = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        notificationNavigationTarget.value = intent?.getStringExtra(LoanNotificationHelper.EXTRA_NAVIGATE_TO)

        setContent {
            AmanahTheme {
                val cloudAuthState by viewModel.cloudAuthState.collectAsState()
                val quickPinEnabled by viewModel.quickPinEnabled.collectAsState()
                val isQuickPinUnlocked by viewModel.isQuickPinUnlocked.collectAsState()
                val pendingRecoveryCode by viewModel.pendingRecoveryCode.collectAsState()

                LaunchedEffect(Unit) {
                    viewModel.attemptAutoSignIn()
                }

                when (val authState = cloudAuthState) {
                    CloudAuthState.Loading -> {
                        CheckingCloudAccessScreen()
                    }
                    is CloudAuthState.CheckingAccess -> {
                        CheckingCloudAccessScreen(email = authState.email)
                    }
                    CloudAuthState.SignedOut -> {
                        GoogleSignInScreen(viewModel = viewModel)
                    }
                    is CloudAuthState.Unauthorized -> {
                        AccessRestrictedScreen(
                            state = authState,
                            onSignOut = { viewModel.signOut() }
                        )
                    }
                    is CloudAuthState.Authorized -> {
                        when {
                            quickPinEnabled && !isQuickPinUnlocked -> {
                                QuickPinUnlockScreen(
                                    viewModel = viewModel,
                                    email = authState.email,
                                    isSuperAdmin = authState.isSuperAdmin
                                )
                            }
                            pendingRecoveryCode != null -> {
                                RecoveryCodeGateScreen(
                                    recoveryCode = pendingRecoveryCode!!,
                                    onConfirmedSaved = { viewModel.confirmRecoveryCodeSaved() }
                                )
                            }
                            else -> {
                                key(authState.uid) {
                                    MainAdminApp(
                                        viewModel = viewModel,
                                        requestedNavigationTarget = notificationNavigationTarget.value,
                                        onNavigationTargetConsumed = { notificationNavigationTarget.value = null }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        notificationNavigationTarget.value = intent.getStringExtra(LoanNotificationHelper.EXTRA_NAVIGATE_TO)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MainAdminApp(
    viewModel: AmanahViewModel,
    requestedNavigationTarget: String? = null,
    onNavigationTargetConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val dashboardState by viewModel.dashboardState.collectAsState()
    val allMembers by viewModel.allMembers.collectAsState()
    val activeLoans by viewModel.activeLoans.collectAsState()
    val openingPromptNonce by viewModel.openingPromptNonce.collectAsState()
    val remindersEnabled by viewModel.remindersEnabled.collectAsState()
    val reminderLeadDays by viewModel.reminderLeadDays.collectAsState()
    val driveState by viewModel.driveConnectionState.collectAsState()
    val cloudAuthState by viewModel.cloudAuthState.collectAsState()
    val quickPinEnabled by viewModel.quickPinEnabled.collectAsState()
    val authorizedUser = cloudAuthState as? CloudAuthState.Authorized
    val isSuperAdmin = authorizedUser?.isSuperAdmin == true

    var currentScreenName by rememberSaveable { mutableStateOf(NavigationItem.DASHBOARD.name) }
    val currentScreen = runCatching { NavigationItem.valueOf(currentScreenName) }.getOrDefault(NavigationItem.DASHBOARD)
    var membersInitialTab by rememberSaveable { mutableIntStateOf(0) } // 0: Directory, 1: Monthly

    // Dialog & sheet state controllers (rememberSaveable survives rotation)
    var showOpeningBalanceDialog by rememberSaveable { mutableStateOf(false) }
    var openingPromptDismissed by rememberSaveable { mutableStateOf(false) }
    var showAddMemberDialog by rememberSaveable { mutableStateOf(false) }
    var showGiveLoanDialog by rememberSaveable { mutableStateOf(false) }
    var showRepayLoanDialog by rememberSaveable { mutableStateOf(false) }
    var showBackupDialog by rememberSaveable { mutableStateOf(false) }

    // Settings sheet + sub-dialogs
    var showSettingsSheet by rememberSaveable { mutableStateOf(false) }
    var showManageAdminsDialog by rememberSaveable { mutableStateOf(false) }
    var showSetQuickPinDialog by rememberSaveable { mutableStateOf(false) }
    var showLoanReminderDialog by rememberSaveable { mutableStateOf(false) }
    var showChangePinDialog by rememberSaveable { mutableStateOf(false) }
    var showChangePasswordDialog by rememberSaveable { mutableStateOf(false) }
    var showRecoveryFlowDialog by rememberSaveable { mutableStateOf(false) }
    var showResetAllDataDialog by rememberSaveable { mutableStateOf(false) }
    var showAboutDialog by rememberSaveable { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.refreshAndCheckLoanReminders(forceNotify = false)
        }
    }

    LaunchedEffect(requestedNavigationTarget) {
        if (requestedNavigationTarget == LoanNotificationHelper.TARGET_LOANS) {
            currentScreenName = NavigationItem.LOANS.name
            onNavigationTargetConsumed()
        }
    }

    LaunchedEffect(currentScreen, remindersEnabled) {
        if (remindersEnabled && currentScreen == NavigationItem.DASHBOARD) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !LoanNotificationHelper.hasNotificationPermission(context) &&
                !viewModel.wasNotificationPermissionPrompted()
            ) {
                viewModel.markNotificationPermissionPrompted()
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                viewModel.refreshAndCheckLoanReminders(forceNotify = false)
            }
        }
    }

    // Reset opening prompt state whenever Reset All Data triggers a fresh start
    LaunchedEffect(openingPromptNonce) {
        if (openingPromptNonce > 0) {
            openingPromptDismissed = false
            showOpeningBalanceDialog = false
            currentScreenName = NavigationItem.DASHBOARD.name
        }
    }

    // Check if opening balance needs initialization on first launch or after reset
    val isInitialized = dashboardState.isTreasuryInitialized
    val shouldPromptOpening = !isInitialized && dashboardState.cashBalance == 0L && dashboardState.bankBalance == 0L && !openingPromptDismissed

    BackHandler(enabled = currentScreen != NavigationItem.DASHBOARD) {
        currentScreenName = NavigationItem.DASHBOARD.name
    }

    val isDark = isSystemInDarkTheme()
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            NavigationBar(
                modifier = Modifier.testTag("bottom_nav_bar"),
                windowInsets = NavigationBarDefaults.windowInsets,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary
            ) {
                NavigationItem.entries.forEach { item ->
                    val isSelected = currentScreen == item
                    NavigationBarItem(
                        selected = isSelected,
                        onClick = {
                            currentScreenName = item.name
                            if (item == NavigationItem.MEMBERS) {
                                membersInitialTab = 0
                            }
                        },
                        icon = {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.title,
                                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        label = {
                            Text(
                                text = item.title,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.35f else 0.5f)
                        ),
                        modifier = Modifier.testTag(item.testTag)
                    )
                }
            }
        },
        modifier = Modifier.fillMaxSize()
    ) { innerPadding ->
        AnimatedContent(
            targetState = currentScreen,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "ScreenTransition",
            modifier = Modifier
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) { screen ->
            when (screen) {
                NavigationItem.DASHBOARD -> {
                    DashboardScreen(
                        viewModel = viewModel,
                        onNavigateToMonthly = {
                            membersInitialTab = 1
                            currentScreenName = NavigationItem.MEMBERS.name
                        },
                        onNavigateToMembers = {
                            membersInitialTab = 0
                            currentScreenName = NavigationItem.MEMBERS.name
                        },
                        onNavigateToLoans = {
                            currentScreenName = NavigationItem.LOANS.name
                        },
                        onNavigateToLedger = {
                            currentScreenName = NavigationItem.TRANSACTIONS.name
                        },
                        onOpenAddMember = { showAddMemberDialog = true },
                        onOpenGiveLoan = { showGiveLoanDialog = true },
                        onOpenRepayment = {
                            if (activeLoans.isNotEmpty()) {
                                showRepayLoanDialog = true
                            } else {
                                currentScreenName = NavigationItem.LOANS.name
                            }
                        },
                        onOpenBackup = { showBackupDialog = true },
                        onOpenSecurity = { showSettingsSheet = true }
                    )
                }
                NavigationItem.MEMBERS -> {
                    MembersScreen(
                        viewModel = viewModel,
                        initialTab = membersInitialTab
                    )
                }
                NavigationItem.LOANS -> {
                    LoansScreen(viewModel = viewModel)
                }
                NavigationItem.TRANSACTIONS -> {
                    TransactionsScreen(viewModel = viewModel)
                }
                NavigationItem.REPORTS -> {
                    ReportsScreen(viewModel = viewModel)
                }
            }
        }
    }

    // Opening Balance Setup Wizard
    if (shouldPromptOpening || showOpeningBalanceDialog) {
        OpeningBalanceDialog(
            onConfirm = { cash, bank ->
                viewModel.initializeOpeningBalances(cash, bank)
                showOpeningBalanceDialog = false
                openingPromptDismissed = true
            },
            onDismiss = {
                showOpeningBalanceDialog = false
                openingPromptDismissed = true
            }
        )
    }

    // Add Member Dialog from Quick Action
    if (showAddMemberDialog) {
        AddEditMemberDialog(
            initialMember = null,
            viewModel = viewModel,
            onDismiss = { showAddMemberDialog = false },
            onSave = { name, phone, cnic, contribution, joiningDate, dueFromMonth, scanPath, remarks ->
                viewModel.addMember(
                    name = name,
                    phone = phone,
                    cnic = cnic,
                    monthlyContribution = contribution,
                    joiningDate = joiningDate,
                    dueFromMonth = dueFromMonth,
                    documentScanUri = scanPath,
                    remarks = remarks
                )
                showAddMemberDialog = false
            }
        )
    }

    // Give Loan Dialog from Quick Action
    if (showGiveLoanDialog) {
        DisburseLoanDialog(
            members = allMembers.filter { it.isActive },
            activeLoans = activeLoans,
            onDismiss = { showGiveLoanDialog = false },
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
                    onSuccess = { showGiveLoanDialog = false },
                    onError = onError
                )
            }
        )
    }

    // Record Repayment Dialog from Quick Action
    if (showRepayLoanDialog && activeLoans.isNotEmpty()) {
        RecordLoanRepaymentDialog(
            activeLoans = activeLoans,
            initialLoan = null,
            members = allMembers,
            onDismiss = { showRepayLoanDialog = false },
            onConfirm = { loanId, amount, paymentDate, method, remarks, onError ->
                viewModel.recordLoanRepayment(
                    loanId = loanId,
                    amount = amount,
                    paymentDate = paymentDate,
                    paymentMethod = method,
                    remarks = remarks,
                    onSuccess = { showRepayLoanDialog = false },
                    onError = onError
                )
            }
        )
    }

    // Backup & Restore Dialog
    if (showBackupDialog) {
        BackupRestoreDialog(
            viewModel = viewModel,
            onDismiss = { showBackupDialog = false }
        )
    }

    // Settings Sheet (Account, Manage Admins, Quick PIN, Backup & Restore, Loan Reminders, About, Reset All Data)
    if (showSettingsSheet) {
        SettingsBottomSheet(
            cloudEmail = authorizedUser?.email.orEmpty(),
            isSuperAdmin = isSuperAdmin,
            quickPinEnabled = quickPinEnabled,
            hasPinConfigured = viewModel.hasPinConfigured(),
            remindersEnabled = remindersEnabled,
            reminderLeadDays = reminderLeadDays,
            isDriveConnected = driveState.isConnected,
            driveAutoBackupEnabled = driveState.autoBackupEnabled,
            onDismiss = { showSettingsSheet = false },
            onManageAdmins = { showManageAdminsDialog = true },
            onToggleQuickPin = { enable ->
                if (enable) {
                    if (viewModel.hasPinConfigured()) {
                        viewModel.setQuickPinEnabled(true)
                    } else {
                        showSettingsSheet = false
                        showSetQuickPinDialog = true
                    }
                } else {
                    viewModel.setQuickPinEnabled(false)
                }
            },
            onSignOut = { viewModel.signOut() },
            onOpenLoanReminders = { showLoanReminderDialog = true },
            onChangePin = { showChangePinDialog = true },
            onChangePassword = { showChangePasswordDialog = true },
            onOpenBackupRestore = { showBackupDialog = true },
            onShowRecoveryCode = { showRecoveryFlowDialog = true },
            onOpenAbout = { showAboutDialog = true },
            onResetAllData = { showResetAllDataDialog = true }
        )
    }

    if (showManageAdminsDialog && isSuperAdmin) {
        ManageAdminsDialog(
            viewModel = viewModel,
            onDismiss = { showManageAdminsDialog = false }
        )
    }

    if (showSetQuickPinDialog) {
        SetQuickPinDialog(
            viewModel = viewModel,
            onDismiss = { showSetQuickPinDialog = false }
        )
    }

    if (showAboutDialog) {
        AboutDialog(
            viewModel = viewModel,
            onDismiss = { showAboutDialog = false }
        )
    }

    if (showLoanReminderDialog) {
        LoanReminderSettingsDialog(
            viewModel = viewModel,
            onDismiss = { showLoanReminderDialog = false }
        )
    }

    if (showChangePinDialog) {
        ChangePinDialog(
            viewModel = viewModel,
            onDismiss = { showChangePinDialog = false }
        )
    }

    if (showChangePasswordDialog) {
        ChangePasswordDialog(
            viewModel = viewModel,
            onDismiss = { showChangePasswordDialog = false }
        )
    }

    if (showRecoveryFlowDialog) {
        ShowRecoveryCodeFlowDialog(
            viewModel = viewModel,
            onDismiss = { showRecoveryFlowDialog = false }
        )
    }

    if (showResetAllDataDialog && isSuperAdmin) {
        ResetAllDataDialog(
            viewModel = viewModel,
            requirePin = viewModel.hasPinConfigured() && quickPinEnabled,
            forceResetLogin = false,
            onDismiss = { showResetAllDataDialog = false },
            onResetComplete = { showResetAllDataDialog = false }
        )
    }
}
