package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.db.AppDatabase
import com.example.data.model.CommitteeRulesData
import com.example.data.model.ContributionEntity
import com.example.data.model.ContributionRateEntity
import com.example.data.model.LoanEntity
import com.example.data.model.MemberEntity
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.model.TransactionEntity
import com.example.data.model.TransactionType
import com.example.data.model.TreasuryEntity
import com.example.data.remote.AdminEntryFs
import com.example.data.remote.AmanahFirebase
import com.example.data.remote.CloudAuthState
import com.example.data.remote.CloudSyncStatus
import com.example.data.remote.FirestoreConstants
import com.example.data.remote.FirestoreMappers
import com.example.data.remote.FirestoreSyncRepository
import com.example.data.remote.GoogleAuthRepository
import com.example.data.repository.AmanahRepository
import com.example.data.repository.DestructivePreview
import com.example.data.repository.MemberStatementData
import com.example.data.repository.RestoreResult
import com.example.data.repository.SettlementPreview
import com.example.util.AdminAuthManager
import com.example.util.CommitteeRulesPdfGenerator
import com.example.util.CurrencyFormatter
import com.example.util.DateUtils
import com.example.util.DocumentStorageHelper
import com.example.util.DriveAuthStep
import com.example.util.DriveBackupFile
import com.example.util.DriveBackupScheduler
import com.example.util.DriveConnectionState
import com.example.util.DriveUploadOutcome
import com.example.util.GitHubReleaseInfo
import com.example.util.GitHubUpdateChecker
import com.example.util.GoogleDriveBackupManager
import com.example.util.JoiningFormGenerator
import com.example.util.LoanDueAlert
import com.example.util.LoanDueCalculator
import com.example.util.LoanDueReminderScheduler
import com.example.util.LoanFormGenerator
import com.example.util.PdfReportGenerator
import com.example.util.ReportPdfSpecProvider
import com.example.util.WhatsAppShareHelper
import com.example.util.ZipBackupHelper
import android.content.Intent
import android.content.IntentSender
import com.example.util.DriveUnauthorizedException
import kotlinx.coroutines.Dispatchers
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class DashboardUiState(
    val activeMemberCount: Int = 0,
    val cashBalance: Long = 0,
    val bankBalance: Long = 0,
    val totalAvailableFunds: Long = 0,
    val totalOutstandingLoans: Long = 0,
    val currentMonthCollection: Long = 0,
    val currentMonthExpected: Long = 0,
    val paidMembersCount: Int = 0,
    val unpaidMembersCount: Int = 0,
    val partialMembersCount: Int = 0,
    val recentTransactions: List<TransactionEntity> = emptyList(),
    val isTreasuryInitialized: Boolean = true
)

data class MemberMonthlyRow(
    val member: MemberEntity,
    val contribution: ContributionEntity?,
    val activeLoanInstallment: Long,
    val loanOutstanding: Long = 0L,
    val totalPayable: Long,
    val amountPaid: Long,
    val remainingAmount: Long,
    val status: PaymentStatus,
    val contributionDue: Long = (totalPayable - activeLoanInstallment).coerceAtLeast(0L),
    val loanRepaidThisMonth: Long = 0L
)

@OptIn(ExperimentalCoroutinesApi::class)
class AmanahViewModel(application: Application) : AndroidViewModel(application) {
    private val db = AppDatabase.getDatabase(application)
    val repository = AmanahRepository(db)
    private val prefs = application.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE)

    val authManager = AdminAuthManager(prefs)

    private val firebaseAuth = AmanahFirebase.getAuth(application)
    private val firestore = AmanahFirebase.getFirestore(application)
    val googleAuthRepository = GoogleAuthRepository(application, firebaseAuth, firestore)
    val firestoreSyncRepository = FirestoreSyncRepository(
        context = application,
        localDb = db,
        auth = firebaseAuth,
        firestore = firestore,
        authRepository = googleAuthRepository
    )

    // ──────────────── Admin Authentication & Security ────────────────
    val isAuthenticated: StateFlow<Boolean> = authManager.isAuthenticated
    val isCredentialsConfigured: StateFlow<Boolean> = authManager.isCredentialsConfigured
    val failedAttempts: StateFlow<Int> = authManager.failedAttempts
    val lockoutUntil: StateFlow<Long> = authManager.lockoutUntil
    val pendingRecoveryCode: StateFlow<String?> = authManager.pendingRecoveryCode

    val quickPinEnabled: StateFlow<Boolean> = authManager.quickPinEnabled
    val isQuickPinUnlocked: StateFlow<Boolean> = authManager.isQuickPinUnlocked

    private var testingAuthOverrideActive = false
    private var autoSignInAttempted = false

    private val _cloudAuthState = MutableStateFlow<CloudAuthState>(CloudAuthState.Loading)
    val cloudAuthState: StateFlow<CloudAuthState> = _cloudAuthState.asStateFlow()

    private val _isSignInInProgress = MutableStateFlow(false)
    val isSignInInProgress: StateFlow<Boolean> = _isSignInInProgress.asStateFlow()

    private val _authErrorMessage = MutableStateFlow<String?>(null)
    val authErrorMessage: StateFlow<String?> = _authErrorMessage.asStateFlow()

    private val _syncStatusOverride = MutableStateFlow<CloudSyncStatus?>(null)
    val syncStatus: StateFlow<CloudSyncStatus> = combine(
        firestoreSyncRepository.syncStatus,
        _syncStatusOverride
    ) { live, override ->
        override ?: live
    }.stateIn(viewModelScope, SharingStarted.Eagerly, CloudSyncStatus.Idle)

    private val _coAdmins = MutableStateFlow<List<AdminEntryFs>>(emptyList())
    val coAdmins: StateFlow<List<AdminEntryFs>> = _coAdmins.asStateFlow()

    private val _coAdminsError = MutableStateFlow<String?>(null)
    val coAdminsError: StateFlow<String?> = _coAdminsError.asStateFlow()

    private val _lastExportTimestamp = MutableStateFlow(prefs.getLong("last_export_timestamp", 0L))
    val lastExportTimestamp: StateFlow<Long> = _lastExportTimestamp.asStateFlow()

    private val driveManager = GoogleDriveBackupManager()
    private val _driveConnectionState = MutableStateFlow(GoogleDriveBackupManager.readState(prefs))
    val driveConnectionState: StateFlow<DriveConnectionState> = _driveConnectionState.asStateFlow()

    private val _driveBackupFiles = MutableStateFlow<List<DriveBackupFile>>(emptyList())
    val driveBackupFiles: StateFlow<List<DriveBackupFile>> = _driveBackupFiles.asStateFlow()

    private val _driveBusyMessage = MutableStateFlow<String?>(null)
    val driveBusyMessage: StateFlow<String?> = _driveBusyMessage.asStateFlow()

    private val githubUpdateChecker = GitHubUpdateChecker()
    private val _savedGithubRepo = MutableStateFlow(GitHubUpdateChecker.readSavedRepo(prefs))
    val savedGithubRepo: StateFlow<String> = _savedGithubRepo.asStateFlow()

    private val _githubReleaseInfo = MutableStateFlow<GitHubReleaseInfo?>(null)
    val githubReleaseInfo: StateFlow<GitHubReleaseInfo?> = _githubReleaseInfo.asStateFlow()

    private val _githubUpdateChecking = MutableStateFlow(false)
    val githubUpdateChecking: StateFlow<Boolean> = _githubUpdateChecking.asStateFlow()

    private val _githubUpdateError = MutableStateFlow<String?>(null)
    val githubUpdateError: StateFlow<String?> = _githubUpdateError.asStateFlow()

    private val _lastPaymentMethod = MutableStateFlow(
        runCatching {
            PaymentMethod.valueOf(prefs.getString("last_payment_method", PaymentMethod.CASH.name) ?: PaymentMethod.CASH.name)
        }.getOrDefault(PaymentMethod.CASH)
    )
    val lastPaymentMethod: StateFlow<PaymentMethod> = _lastPaymentMethod.asStateFlow()

    private val _openingPromptNonce = MutableStateFlow(0)
    val openingPromptNonce: StateFlow<Int> = _openingPromptNonce.asStateFlow()

    fun setLastPaymentMethod(method: PaymentMethod) {
        prefs.edit().putString("last_payment_method", method.name).apply()
        _lastPaymentMethod.value = method
    }

    fun isCurrentlyLockedOut(): Boolean = authManager.isCurrentlyLockedOut()

    fun getRemainingLockoutSeconds(): Int = authManager.getRemainingLockoutSeconds()

    fun setupInitialCredentials(email: String, pass: String, pin: String): Result<String> =
        authManager.setupInitialCredentials(email, pass, pin)

    fun unlockWithPin(pin: String): Result<Unit> = authManager.unlockWithPin(pin)

    fun loginWithEmailPassword(email: String, pass: String): Result<Unit> =
        authManager.loginWithEmailPassword(email, pass)

    fun changePinWithCurrentPin(currentPin: String, newPin: String): Result<Unit> =
        authManager.changePinWithCurrentPin(currentPin, newPin)

    fun changePasswordWithCurrentPin(currentPin: String, newPassword: String, newEmail: String? = null): Result<Unit> =
        authManager.changePasswordWithCurrentPin(currentPin, newPassword, newEmail)

    fun regenerateRecoveryCodeWithPin(currentPin: String): Result<String> =
        authManager.regenerateRecoveryCodeWithPin(currentPin)

    fun resetCredentialsWithRecoveryCode(recoveryCode: String, newPin: String, newPassword: String): Result<String> =
        authManager.resetCredentialsWithRecoveryCode(recoveryCode, newPin, newPassword)

    fun confirmRecoveryCodeSaved() = authManager.confirmRecoveryCodeSaved()

    fun verifyCurrentPin(pin: String): Boolean = authManager.verifyPin(pin)

    fun lockApp() = authManager.lockApp()

    fun hasPinConfigured(): Boolean = authManager.hasPinConfigured()

    fun enableQuickPin(pin: String): Result<Unit> = authManager.enableQuickPin(pin)

    fun setQuickPinEnabled(enabled: Boolean): Result<Unit> = authManager.setQuickPinEnabled(enabled)

    fun unlockQuickPin(pin: String): Result<Unit> = authManager.unlockQuickPin(pin)

    fun lockQuickPin() = authManager.lockQuickPin()

    fun resetQuickPinViaGoogle(
        activityContext: Context,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (_isSignInInProgress.value) return
        val expectedEmail = (_cloudAuthState.value as? CloudAuthState.Authorized)?.email
        _isSignInInProgress.value = true
        googleAuthRepository.signInWithGoogle(
            activityContext = activityContext,
            scope = viewModelScope,
            onAuthSuccess = {
                _isSignInInProgress.value = false
                val currentEmail = firebaseAuth?.currentUser?.email?.trim()?.lowercase()
                if (expectedEmail != null && currentEmail != null && currentEmail != expectedEmail) {
                    onError("Please sign in with your authorized Google account ($expectedEmail) to reset Quick PIN.")
                } else {
                    authManager.clearQuickPinAfterGoogleReauth()
                    onSuccess()
                }
            },
            onAuthError = { msg ->
                _isSignInInProgress.value = false
                onError(msg)
            },
            onAuthCancelled = {
                _isSignInInProgress.value = false
            }
        )
    }

    fun attemptAutoSignIn() {
        if (autoSignInAttempted || testingAuthOverrideActive) return
        autoSignInAttempted = true
        if (firebaseAuth?.currentUser != null) return
        googleAuthRepository.attemptAutoSignIn(
            scope = viewModelScope,
            onAuthSuccess = {
                _authErrorMessage.value = null
            },
            onUnauthenticated = {
                if (!testingAuthOverrideActive && _cloudAuthState.value is CloudAuthState.Loading) {
                    _cloudAuthState.value = CloudAuthState.SignedOut
                }
            }
        )
    }

    fun signInWithGoogle(activityContext: Context) {
        if (_isSignInInProgress.value) return
        _isSignInInProgress.value = true
        _authErrorMessage.value = null
        googleAuthRepository.signInWithGoogle(
            activityContext = activityContext,
            scope = viewModelScope,
            onAuthSuccess = {
                _isSignInInProgress.value = false
                _authErrorMessage.value = null
            },
            onAuthError = { msg ->
                _isSignInInProgress.value = false
                _authErrorMessage.value = msg
            },
            onAuthCancelled = {
                _isSignInInProgress.value = false
            }
        )
    }

    fun clearAuthError() {
        _authErrorMessage.value = null
    }

    fun signOut() {
        viewModelScope.launch {
            testingAuthOverrideActive = false
            autoSignInAttempted = false
            _isSignInInProgress.value = false
            _authErrorMessage.value = null
            _coAdmins.value = emptyList()
            authManager.resetQuickPinStateOnSignOut()
            googleAuthRepository.signOut {
                firestoreSyncRepository.stopSync()
            }
            _cloudAuthState.value = CloudAuthState.SignedOut
        }
    }

    fun inviteCoAdmin(
        email: String,
        displayName: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val res = googleAuthRepository.addOrUpdateCoAdmin(email, displayName)
            res.onFailure { err ->
                onError(err.localizedMessage ?: "Failed to add co-admin.")
                return@launch
            }
            val prop = firestoreSyncRepository.propagateAuthorizedEmailsAcrossFund()
            prop.onSuccess { onSuccess() }
                .onFailure { err ->
                    onError(err.localizedMessage ?: "Co-admin saved, but failed to update fund access.")
                }
        }
    }

    fun setCoAdminActive(
        email: String,
        active: Boolean,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val res = googleAuthRepository.setCoAdminActive(email, active)
            res.onFailure { err ->
                onError(err.localizedMessage ?: "Failed to update co-admin status.")
                return@launch
            }
            val prop = firestoreSyncRepository.propagateAuthorizedEmailsAcrossFund()
            prop.onSuccess { onSuccess() }
                .onFailure { err ->
                    onError(err.localizedMessage ?: "Status updated, but failed to sync fund permissions.")
                }
        }
    }

    fun removeCoAdmin(
        email: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val res = googleAuthRepository.removeCoAdmin(email)
            res.onFailure { err ->
                onError(err.localizedMessage ?: "Failed to remove co-admin.")
                return@launch
            }
            val prop = firestoreSyncRepository.propagateAuthorizedEmailsAcrossFund()
            prop.onSuccess { onSuccess() }
                .onFailure { err ->
                    onError(err.localizedMessage ?: "Removed admin, but failed to revoke fund permissions.")
                }
        }
    }

    fun triggerManualCloudSync() {
        firestoreSyncRepository.triggerManualRefresh()
    }

    fun approveCloudMigrationGate(
        approvalSource: String = "SUPER_ADMIN_EXPLICIT_APPROVAL",
        seedLocalIfCloudEmpty: Boolean = false,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val currentAuth = _cloudAuthState.value
        if (currentAuth !is CloudAuthState.Authorized ||
            !currentAuth.isSuperAdmin ||
            !googleAuthRepository.isSuperAdminEmail(currentAuth.email)
        ) {
            onError("Only Super Admin (${FirestoreConstants.SUPER_ADMIN_EMAIL}) can approve cloud migration.")
            return
        }
        viewModelScope.launch {
            val res = firestoreSyncRepository.approveMigrationGate(
                approvalSource = approvalSource,
                seedLocalIfCloudEmpty = seedLocalIfCloudEmpty
            )
            res.onSuccess { onSuccess() }
                .onFailure { err ->
                    onError(err.localizedMessage ?: "Failed to approve cloud migration gate.")
                }
        }
    }

    internal fun setCloudAuthStateForTesting(state: CloudAuthState) {
        testingAuthOverrideActive = true
        _cloudAuthState.value = state
        repository.setCurrentActorEmail((state as? CloudAuthState.Authorized)?.email)
    }

    internal fun setSyncStatusForTesting(status: CloudSyncStatus) {
        _syncStatusOverride.value = status
    }

    internal fun setCoAdminsForTesting(admins: List<AdminEntryFs>) {
        testingAuthOverrideActive = true
        _coAdmins.value = admins
    }

    fun recordExportDone() {
        val now = System.currentTimeMillis()
        prefs.edit().putLong("last_export_timestamp", now).apply()
        _lastExportTimestamp.value = now
    }

    fun resetAllData(
        context: Context,
        pin: String?,
        requirePinCheck: Boolean = true,
        alsoResetLogin: Boolean,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val currentAuth = _cloudAuthState.value
        if (currentAuth is CloudAuthState.Authorized && !currentAuth.isSuperAdmin) {
            onError("Only Super Admin (${com.example.data.remote.FirestoreConstants.SUPER_ADMIN_EMAIL}) can reset all committee data.")
            return
        }
        if (requirePinCheck) {
            val pinCheck = authManager.verifyPinWithResult(pin ?: "")
            if (pinCheck.isFailure) {
                onError(pinCheck.exceptionOrNull()?.message ?: "Current PIN is incorrect.")
                return
            }
        }
        viewModelScope.launch {
            try {
                if (currentAuth is CloudAuthState.Authorized && currentAuth.isSuperAdmin) {
                    firestoreSyncRepository.wipeCloudWorkspace().getOrThrow()
                }
                repository.resetAllData()
                DocumentStorageHelper.deleteAllDocuments(context)
                LoanDueReminderScheduler.clearNotifiedHistory(context)
                DriveBackupScheduler.cancelDailyAutoBackup(context)
                _driveConnectionState.value = GoogleDriveBackupManager.clearSavedState(prefs)
                _driveBackupFiles.value = emptyList()
                GitHubUpdateChecker.clearSavedRepo(prefs)
                _savedGithubRepo.value = ""
                _githubReleaseInfo.value = null
                _githubUpdateError.value = null
                _selectedMonth.value = DateUtils.getCurrentYearMonth()
                _openingPromptNonce.value += 1
                if (alsoResetLogin) {
                    authManager.clearLoginCredentials()
                }
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Failed to reset data")
            }
        }
    }

    // ──────────────── Data Observables ────────────────
    val allMembers: StateFlow<List<MemberEntity>> = repository.allMembers.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val activeMembers: StateFlow<List<MemberEntity>> = repository.activeMembers.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val activeLoans: StateFlow<List<LoanEntity>> = repository.activeLoans.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val completedLoans: StateFlow<List<LoanEntity>> = repository.completedLoans.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val totalOutstandingLoans: StateFlow<Long?> = repository.totalOutstandingLoans.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), 0L
    )

    val treasury: StateFlow<TreasuryEntity?> = repository.treasury.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), null
    )

    val recentTransactions: StateFlow<List<TransactionEntity>> = repository.getRecentTransactions(10).stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val allTransactions: StateFlow<List<TransactionEntity>> = repository.allTransactions.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    // ──────────────── Loan Due Notifications & Alerts ────────────────
    private val _remindersEnabled = MutableStateFlow(LoanDueReminderScheduler.isRemindersEnabled(application))
    val remindersEnabled: StateFlow<Boolean> = _remindersEnabled.asStateFlow()

    private val _reminderLeadDays = MutableStateFlow(LoanDueReminderScheduler.getLeadDays(application))
    val reminderLeadDays: StateFlow<Int> = _reminderLeadDays.asStateFlow()

    val upcomingLoanAlerts: StateFlow<List<LoanDueAlert>> = combine(
        repository.activeLoans,
        repository.allMembers,
        _reminderLeadDays,
        _remindersEnabled
    ) { loans, members, leadDays, enabled ->
        if (!enabled) {
            emptyList()
        } else {
            LoanDueCalculator.computeUpcomingAlerts(
                loans = loans,
                members = members,
                nowMillis = System.currentTimeMillis(),
                leadDays = leadDays
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setLoanRemindersEnabled(enabled: Boolean) {
        LoanDueReminderScheduler.setRemindersEnabled(getApplication(), enabled)
        _remindersEnabled.value = enabled
        if (enabled) {
            refreshAndCheckLoanReminders(forceNotify = false)
        }
    }

    fun setLoanReminderLeadDays(days: Int) {
        val clamped = days.coerceIn(1, 30)
        LoanDueReminderScheduler.setLeadDays(getApplication(), clamped)
        _reminderLeadDays.value = clamped
    }

    fun wasNotificationPermissionPrompted(): Boolean =
        prefs.getBoolean("notification_permission_prompted", false)

    fun markNotificationPermissionPrompted() {
        prefs.edit().putBoolean("notification_permission_prompted", true).apply()
    }

    fun refreshAndCheckLoanReminders(
        forceNotify: Boolean = false,
        onComplete: (Int) -> Unit = {}
    ) {
        viewModelScope.launch {
            val sentCount = withContext(Dispatchers.IO) {
                val appContext = getApplication<Application>()
                if (LoanDueReminderScheduler.isRemindersEnabled(appContext)) {
                    LoanDueReminderScheduler.scheduleDailyCheck(appContext)
                }
                LoanDueReminderScheduler.checkAndNotify(
                    context = appContext,
                    db = db,
                    forceNotify = forceNotify
                ).size
            }
            onComplete(sentCount)
        }
    }

    // ──────────────── Selected Contribution Month ────────────────
    private val _selectedMonth = MutableStateFlow(DateUtils.getCurrentYearMonth())
    val selectedMonth: StateFlow<String> = _selectedMonth.asStateFlow()

    fun selectMonth(yearMonth: String) {
        _selectedMonth.value = yearMonth
        viewModelScope.launch {
            repository.ensureMonthlyContributionsExist(yearMonth)
        }
    }

    fun selectPreviousMonth() {
        selectMonth(DateUtils.getPreviousMonth(_selectedMonth.value))
    }

    fun selectNextMonth() {
        selectMonth(DateUtils.getNextMonth(_selectedMonth.value))
    }

    fun resolveRateForMonth(rates: List<ContributionRateEntity>, month: String): Long {
        val effectiveRate = rates
            .filter { it.effectiveFromMonth <= month }
            .maxWithOrNull(compareBy({ it.effectiveFromMonth }, { it.id }))
            ?: rates.minWithOrNull(compareBy<ContributionRateEntity> { it.effectiveFromMonth }.thenByDescending { it.id })
        return effectiveRate?.amount ?: AmanahRepository.DEFAULT_MONTHLY_CONTRIBUTION
    }

    fun getHistoricalRateForMonth(yearMonth: String): Long =
        resolveRateForMonth(allRates.value, yearMonth)

    // Current committee contribution rate for the active calendar month
    val currentRate: StateFlow<Long> = repository.allRates.map { rates ->
        resolveRateForMonth(rates, DateUtils.getCurrentYearMonth())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AmanahRepository.DEFAULT_MONTHLY_CONTRIBUTION)

    // A.1, A.3, Item 1, Item 2, Item 3: monthlyRows paid = contribution + loan repayments with forYearMonth == month;
    // amountDue comes from rate history; members skipped if month < dueFromMonth and no existing row
    @OptIn(ExperimentalCoroutinesApi::class)
    val monthlyRows: StateFlow<List<MemberMonthlyRow>> = _selectedMonth.flatMapLatest { month ->
        combine(
            repository.activeMembers,
            repository.getContributionsForMonth(month),
            repository.activeLoans,
            repository.allRepayments,
            repository.allRates
        ) { members, monthContributions, loans, repayments, rates ->
            val rateForMonth = resolveRateForMonth(rates, month)

            members.filter { member ->
                val contribution = monthContributions.find { it.memberId == member.id }
                if (contribution != null) {
                    true
                } else {
                    val effectiveDueFrom = member.dueFromMonth
                        ?: DateUtils.getNextMonth(DateUtils.toYearMonth(member.joiningDate))
                    month >= effectiveDueFrom
                }
            }.map { member ->
                val contribution = monthContributions.find { it.memberId == member.id }
                val memberLoans = loans.filter { it.memberId == member.id }
                val totalLoanInstallment = memberLoans.sumOf { it.monthlyInstallment.coerceAtMost(it.outstandingBalance) }
                val totalLoanOutstanding = memberLoans.sumOf { it.outstandingBalance }

                val amountDue = contribution?.amountDue ?: rateForMonth
                val contribPaid = contribution?.amountPaid ?: 0L

                val memberRepaymentsThisMonth = repayments.filter { rep ->
                    rep.memberId == member.id &&
                        (rep.forYearMonth.ifBlank { DateUtils.toYearMonth(rep.repaymentDate) }) == month
                }.sumOf { it.amount }

                val totalPaid = contribPaid + memberRepaymentsThisMonth
                val totalPayable = amountDue + totalLoanInstallment
                val remainingAmount = (totalPayable - totalPaid).coerceAtLeast(0)

                val status = when {
                    totalPaid >= totalPayable -> PaymentStatus.PAID
                    totalPaid > 0 -> PaymentStatus.PARTIAL
                    else -> PaymentStatus.UNPAID
                }

                MemberMonthlyRow(
                    member = member,
                    contribution = contribution,
                    activeLoanInstallment = totalLoanInstallment,
                    loanOutstanding = totalLoanOutstanding,
                    totalPayable = totalPayable,
                    amountPaid = totalPaid,
                    remainingAmount = remainingAmount,
                    status = status,
                    contributionDue = amountDue,
                    loanRepaidThisMonth = memberRepaymentsThisMonth
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ──────────────── Dashboard UI State ────────────────
    val dashboardState: StateFlow<DashboardUiState> = combine(
        repository.activeMemberCount,
        repository.treasury,
        repository.totalOutstandingLoans,
        monthlyRows,
        recentTransactions
    ) { memberCount, treasury, outstandingLoans, rows, txs ->
        val cash = treasury?.cashBalance ?: 0L
        val bank = treasury?.bankBalance ?: 0L
        val isInitialized = treasury?.isInitialized ?: false

        val monthCollection = rows.sumOf { it.amountPaid }
        val monthExpected = rows.sumOf { it.totalPayable }
        val paidCount = rows.count { it.status == PaymentStatus.PAID }
        val unpaidCount = rows.count { it.status == PaymentStatus.UNPAID }
        val partialCount = rows.count { it.status == PaymentStatus.PARTIAL }

        DashboardUiState(
            activeMemberCount = memberCount,
            cashBalance = cash,
            bankBalance = bank,
            totalAvailableFunds = cash + bank,
            totalOutstandingLoans = outstandingLoans ?: 0L,
            currentMonthCollection = monthCollection,
            currentMonthExpected = monthExpected,
            paidMembersCount = paidCount,
            unpaidMembersCount = unpaidCount,
            partialMembersCount = partialCount,
            recentTransactions = txs,
            isTreasuryInitialized = isInitialized
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardUiState())

    init {
        selectMonth(_selectedMonth.value)
        viewModelScope.launch {
            googleAuthRepository.observeCloudAuthState().collectLatest { state ->
                if (testingAuthOverrideActive) return@collectLatest
                _cloudAuthState.value = state
                repository.setCurrentActorEmail((state as? CloudAuthState.Authorized)?.email)
                when (state) {
                    is CloudAuthState.Authorized -> {
                        firestoreSyncRepository.startSyncForUser(state)
                    }
                    is CloudAuthState.SignedOut,
                    is CloudAuthState.Unauthorized -> {
                        firestoreSyncRepository.stopSync()
                        _coAdmins.value = emptyList()
                    }
                    is CloudAuthState.Loading,
                    is CloudAuthState.CheckingAccess -> Unit
                }
            }
        }
        viewModelScope.launch {
            _cloudAuthState
                .map { (it as? CloudAuthState.Authorized)?.takeIf { auth -> auth.isSuperAdmin } }
                .distinctUntilChanged()
                .flatMapLatest { superAdmin ->
                    if (superAdmin == null || testingAuthOverrideActive) {
                        flowOf(Result.success(emptyList()))
                    } else {
                        googleAuthRepository.observeCoAdmins()
                    }
                }
                .collect { result ->
                    if (testingAuthOverrideActive) return@collect
                    result.onSuccess { list ->
                        _coAdmins.value = list
                        _coAdminsError.value = null
                    }.onFailure { err ->
                        _coAdminsError.value = err.localizedMessage ?: "Failed to load committee admins."
                    }
                }
        }
    }

    override fun onCleared() {
        super.onCleared()
        firestoreSyncRepository.stopSync()
    }

    // ──────────────── Opening Balance Setup ────────────────
    fun initializeOpeningBalances(cash: Long, bank: Long) {
        viewModelScope.launch {
            repository.setOpeningBalances(cash, bank)
            firestoreSyncRepository.enqueueLocalMutationSync()
        }
    }

    // ──────────────── Member Operations ────────────────
    fun addMember(
        name: String,
        phone: String,
        cnic: String?,
        monthlyContribution: Long,
        joiningDate: Long = System.currentTimeMillis(),
        dueFromMonth: String? = null,
        documentScanUri: String? = null,
        remarks: String? = null,
        onComplete: (Long) -> Unit = {}
    ) {
        viewModelScope.launch {
            val id = repository.addMember(
                name = name,
                phone = phone,
                cnic = cnic,
                monthlyContribution = monthlyContribution,
                joiningDate = joiningDate,
                dueFromMonth = dueFromMonth,
                documentScanUri = documentScanUri,
                remarks = remarks
            )
            repository.ensureMonthlyContributionsExist(_selectedMonth.value)
            firestoreSyncRepository.enqueueLocalMutationSync()
            onComplete(id)
        }
    }

    fun addLateJoinerMember(
        name: String,
        phone: String,
        cnic: String?,
        monthlyContribution: Long,
        joiningDate: Long = System.currentTimeMillis(),
        dueFromMonth: String? = null,
        documentScanUri: String? = null,
        remarks: String? = null,
        missedMonthAmounts: Map<String, Long>,
        paymentDate: Long = System.currentTimeMillis(),
        paymentMethod: PaymentMethod = PaymentMethod.CASH,
        onSuccess: (Long) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                val id = repository.addLateJoinerMember(
                    name = name,
                    phone = phone,
                    cnic = cnic,
                    monthlyContribution = monthlyContribution,
                    joiningDate = joiningDate,
                    dueFromMonth = dueFromMonth,
                    documentScanUri = documentScanUri,
                    remarks = remarks,
                    missedMonthAmounts = missedMonthAmounts,
                    paymentDate = paymentDate,
                    paymentMethod = paymentMethod
                )
                repository.ensureMonthlyContributionsExist(_selectedMonth.value)
                firestoreSyncRepository.enqueueLocalMutationSync()
                onSuccess(id)
            } catch (e: Exception) {
                onError(e.message ?: "Failed to add late joiner member")
            }
        }
    }

    fun updateMember(member: MemberEntity) {
        viewModelScope.launch {
            repository.updateMemberDetails(member)
            repository.ensureMonthlyContributionsExist(_selectedMonth.value)
            firestoreSyncRepository.enqueueLocalMutationSync()
        }
    }

    fun updateMemberDocument(memberId: Long, path: String?) {
        viewModelScope.launch {
            repository.updateMemberDocumentScan(memberId, path)
            firestoreSyncRepository.enqueueLocalMutationSync()
        }
    }

    fun removeMemberDocument(
        memberId: Long,
        currentScanPath: String?,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                repository.updateMemberDocumentScan(memberId, null)
                withContext(Dispatchers.IO) {
                    DocumentStorageHelper.deleteDocument(currentScanPath)
                }
                firestoreSyncRepository.enqueueLocalMutationSync(
                    deletedScanKeys = listOf(FirestoreMappers.memberScanKey(memberId))
                )
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Failed to remove document scan.")
            }
        }
    }

    fun replaceMemberDocument(
        context: Context,
        memberId: Long,
        stagedPath: String,
        oldScanPath: String?,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                val newSavedPath = withContext(Dispatchers.IO) {
                    DocumentStorageHelper.promoteStagedDocument(context, stagedPath, memberId)
                }
                if (newSavedPath != null) {
                    try {
                        repository.updateMemberDocumentScan(memberId, newSavedPath)
                    } catch (dbErr: Exception) {
                        withContext(Dispatchers.IO) {
                            DocumentStorageHelper.deleteDocument(newSavedPath)
                        }
                        throw dbErr
                    }
                    withContext(Dispatchers.IO) {
                        DocumentStorageHelper.deleteDocument(oldScanPath)
                    }
                    firestoreSyncRepository.enqueueLocalMutationSync()
                    onSuccess()
                } else {
                    onError("Could not replace document scan.")
                }
            } catch (e: Exception) {
                onError(e.message ?: "Could not replace document scan.")
            }
        }
    }

    fun checkCanDeleteMember(memberId: Long, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            onResult(repository.canDeleteMember(memberId))
        }
    }

    fun deleteMemberIfUnused(
        memberId: Long,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                val docPath = repository.deleteMemberIfUnused(memberId)
                DocumentStorageHelper.deleteDocument(docPath)
                firestoreSyncRepository.enqueueLocalMutationSync(
                    deletedMemberIds = listOf(memberId),
                    deletedScanKeys = listOf(FirestoreMappers.memberScanKey(memberId))
                )
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Cannot delete member")
            }
        }
    }

    // ──────────────── Rate Operations ────────────────
    val allRates: StateFlow<List<ContributionRateEntity>> = repository.allRates.stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList()
    )

    fun changeMonthlyRate(
        newAmount: Long,
        effectiveFromMonth: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                repository.changeMonthlyAmount(newAmount, effectiveFromMonth)
                repository.ensureMonthlyContributionsExist(_selectedMonth.value)
                firestoreSyncRepository.enqueueLocalMutationSync()
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Failed to update monthly rate")
            }
        }
    }

    // ──────────────── Exit & Settlement ────────────────
    fun getMemberSettlementPreview(
        memberId: Long,
        onResult: (SettlementPreview) -> Unit,
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                val preview = repository.getMemberSettlementPreview(memberId)
                onResult(preview)
            } catch (e: Exception) {
                onError(e.message ?: "Failed to calculate settlement")
            }
        }
    }

    fun settleMemberExit(
        memberId: Long,
        settlementDate: Long = System.currentTimeMillis(),
        paymentMethod: PaymentMethod = PaymentMethod.CASH,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                repository.settleMemberExit(memberId, settlementDate, paymentMethod)
                firestoreSyncRepository.enqueueLocalMutationSync()
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Settlement failed")
            }
        }
    }

    suspend fun loadRejoinBackPaymentMonths(
        memberId: Long,
        rejoinDateMillis: Long = System.currentTimeMillis()
    ): List<Pair<String, Long>> = repository.getRejoinBackPaymentMonths(memberId, rejoinDateMillis)

    fun reactivateMember(
        memberId: Long,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                repository.reactivateMember(memberId)
                firestoreSyncRepository.enqueueLocalMutationSync()
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Failed to reactivate member")
            }
        }
    }

    fun reactivateMemberWithBackPayment(
        memberId: Long,
        missedMonthAmounts: Map<String, Long>,
        paymentDate: Long,
        paymentMethod: PaymentMethod,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                repository.reactivateMemberWithBackPayment(
                    memberId = memberId,
                    missedMonthAmounts = missedMonthAmounts,
                    paymentDate = paymentDate,
                    paymentMethod = paymentMethod
                )
                firestoreSyncRepository.enqueueLocalMutationSync()
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Failed to reactivate member")
            }
        }
    }

    // ──────────────── Member Statement ────────────────
    fun loadMemberStatement(
        memberId: Long,
        onResult: (MemberStatementData) -> Unit,
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                val statement = repository.getMemberStatement(memberId)
                onResult(statement)
            } catch (e: Exception) {
                onError(e.message ?: "Failed to load statement")
            }
        }
    }

    fun shareMemberStatementWhatsApp(context: Context, statement: MemberStatementData) {
        val message = WhatsAppShareHelper.buildFullMemberStatementMessage(statement)
        WhatsAppShareHelper.shareText(context, message, "Share Member Statement")
    }

    fun exportMemberStatementPdf(context: Context, statement: MemberStatementData) {
        viewModelScope.launch {
            val member = statement.member
            val file = withContext(Dispatchers.IO) {
                val headers = listOf("Date", "Type", "Description", "Method", "Amount", "Balance")
                val rows = statement.items.map { item ->
                    val sign = if (item.isCredit) "+" else "-"
                    listOf(
                        DateUtils.formatDate(item.date),
                        item.type,
                        item.description,
                        item.paymentMethod,
                        "$sign ${CurrencyFormatter.formatPkr(item.amount)}",
                        "Contrib: ${CurrencyFormatter.formatPkr(item.runningContribution)}\nLoan: ${CurrencyFormatter.formatPkr(item.runningOutstandingLoan)}"
                    )
                }
                val totals = listOf(
                    Pair("Total Contributions Paid", CurrencyFormatter.formatPkr(statement.totalContributionsPaid)),
                    Pair("Total Loans Received", CurrencyFormatter.formatPkr(statement.totalLoanTaken)),
                    Pair("Total Loans Repaid", CurrencyFormatter.formatPkr(statement.totalLoanRepaid)),
                    Pair("Current Outstanding Loan", CurrencyFormatter.formatPkr(statement.currentOutstandingLoan)),
                    Pair("Net Settlement Balance", CurrencyFormatter.formatPkr(statement.totalContributionsPaid - statement.currentOutstandingLoan))
                )
                PdfReportGenerator.generateReportPdfFile(
                    context = context,
                    reportTitle = "Member Statement — ${member.fullName}",
                    subTitle = "Phone: ${member.phoneNumber} | CNIC: ${member.cnic ?: "N/A"} | Status: ${if (member.isActive) "Active" else "Exited"}",
                    headers = headers,
                    rows = rows,
                    totalsSummary = totals,
                    columns = ReportPdfSpecProvider.memberStatementColumns
                ).file
            }
            if (file != null) {
                PdfReportGenerator.sharePdfFile(context, file, "Member Statement — ${member.fullName}", "Share PDF Report")
            }
        }
    }

    fun downloadJoiningFormPdf(
        context: Context,
        name: String = "",
        phone: String = "",
        cnic: String? = null,
        joiningDate: Long = System.currentTimeMillis(),
        monthlyContribution: Long = 0L,
        memberId: Long? = null,
        preferredPaymentMethod: PaymentMethod? = null
    ) {
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) {
                JoiningFormGenerator.generateJoiningFormPdfFile(
                    context = context,
                    name = name,
                    phone = phone,
                    cnic = cnic,
                    joiningDate = joiningDate,
                    monthlyContribution = monthlyContribution,
                    memberId = memberId,
                    preferredPaymentMethod = preferredPaymentMethod
                ).file
            }
            if (file != null) {
                PdfReportGenerator.sharePdfFile(
                    context = context,
                    file = file,
                    subject = "Welfare Fund - Membership Registration Form (${name.ifBlank { "New Member" }})",
                    chooserTitle = "Share Membership Registration Form PDF"
                )
            }
        }
    }

    fun downloadLoanFormPdf(
        context: Context,
        loan: LoanEntity,
        member: MemberEntity?
    ) {
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) {
                LoanFormGenerator.generateLoanFormPdfFile(
                    context = context,
                    loan = loan,
                    member = member
                ).file
            }
            if (file != null) {
                val memberName = member?.fullName ?: "Member #${loan.memberId}"
                PdfReportGenerator.sharePdfFile(
                    context = context,
                    file = file,
                    subject = "Welfare Fund - Loan Agreement #${loan.id} ($memberName)",
                    chooserTitle = "Share Loan Application & Agreement PDF"
                )
            }
        }
    }

    fun exportRulesPdf(context: Context, isUrdu: Boolean) {
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) {
                CommitteeRulesPdfGenerator.generateRulesPdfFile(
                    context = context,
                    isUrdu = isUrdu
                ).file
            }
            if (file != null) {
                val subject = if (isUrdu) {
                    "Welfare Fund - Committee Rules (Urdu)"
                } else {
                    "Welfare Fund - Committee Rules & Regulations"
                }
                PdfReportGenerator.sharePdfFile(
                    context = context,
                    file = file,
                    subject = subject,
                    chooserTitle = "Share Committee Rules PDF"
                )
            }
        }
    }

    fun shareRulesSummary(context: Context, isUrdu: Boolean) {
        val text = CommitteeRulesData.buildShareableRulesText(isUrdu)
        val title = if (isUrdu) "Share Urdu Rules" else "Share Committee Rules"
        WhatsAppShareHelper.shareText(context, text, title)
    }

    fun saveScanToDownloads(
        context: Context,
        scanPath: String,
        displayName: String,
        onSaved: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                com.example.util.ScanShareAndExportHelper.saveScanToDownloads(context, scanPath, displayName)
            }
            result.onSuccess(onSaved).onFailure { err ->
                onError(err.message ?: "Failed to save scan.")
            }
        }
    }

    fun writeScanToUri(
        context: Context,
        scanPath: String,
        destUri: android.net.Uri,
        onSaved: () -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                com.example.util.ScanShareAndExportHelper.writeScanToUri(context, scanPath, destUri)
            }
            result.onSuccess { onSaved() }.onFailure { err ->
                onError(err.message ?: "Failed to save scan.")
            }
        }
    }

    fun shareMemberScanPdf(
        context: Context,
        member: MemberEntity,
        totalContributions: Long,
        outstandingLoan: Long,
        scanPath: String
    ) {
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) {
                com.example.util.ScanShareAndExportHelper.generateMemberScanPdfFile(
                    context = context,
                    member = member,
                    currentRate = currentRate.value,
                    totalContributions = totalContributions,
                    outstandingLoan = outstandingLoan,
                    scanPath = scanPath
                ).file
            }
            if (file != null) {
                PdfReportGenerator.sharePdfFile(
                    context = context,
                    file = file,
                    subject = "Welfare Fund - ${member.fullName} (Joining Form & Details)",
                    chooserTitle = "Share Member Details & Scan PDF"
                )
            }
        }
    }

    fun shareMemberScanImageWithDetails(
        context: Context,
        member: MemberEntity,
        totalContributions: Long,
        outstandingLoan: Long,
        scanPath: String
    ) {
        val caption = com.example.util.ScanShareAndExportHelper.buildMemberDetailsCaption(
            member = member,
            currentRate = currentRate.value,
            totalContributions = totalContributions,
            outstandingLoan = outstandingLoan
        )
        com.example.util.ScanShareAndExportHelper.shareScanImageWithDetails(
            context = context,
            scanPath = scanPath,
            subject = "Welfare Fund - ${member.fullName} Joining Form",
            caption = caption,
            chooserTitle = "Share Scan & Member Details"
        )
    }

    fun shareLoanScanPdf(
        context: Context,
        loan: LoanEntity,
        member: MemberEntity?,
        scanPath: String
    ) {
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) {
                com.example.util.ScanShareAndExportHelper.generateLoanScanPdfFile(
                    context = context,
                    loan = loan,
                    member = member,
                    scanPath = scanPath
                ).file
            }
            if (file != null) {
                val memberName = member?.fullName ?: "Member #${loan.memberId}"
                PdfReportGenerator.sharePdfFile(
                    context = context,
                    file = file,
                    subject = "Welfare Fund - Loan #${loan.id} ($memberName)",
                    chooserTitle = "Share Loan Details & Scan PDF"
                )
            }
        }
    }

    fun shareLoanScanImageWithDetails(
        context: Context,
        loan: LoanEntity,
        member: MemberEntity?,
        scanPath: String
    ) {
        val memberName = member?.fullName ?: "Member #${loan.memberId}"
        val caption = com.example.util.ScanShareAndExportHelper.buildLoanDetailsCaption(loan, member)
        com.example.util.ScanShareAndExportHelper.shareScanImageWithDetails(
            context = context,
            scanPath = scanPath,
            subject = "Welfare Fund - Loan Form #${loan.id} ($memberName)",
            caption = caption,
            chooserTitle = "Share Scan & Loan Details"
        )
    }

    // ──────────────── Monthly Payment ────────────────
    fun markPaymentPaid(
        memberId: Long,
        totalAmount: Long,
        paymentMethod: PaymentMethod,
        paymentDate: Long = System.currentTimeMillis(),
        remarks: String? = null,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                setLastPaymentMethod(paymentMethod)
                repository.recordSplitMonthlyPayment(
                    memberId = memberId,
                    yearMonth = _selectedMonth.value,
                    totalPaid = totalAmount,
                    paymentMethod = paymentMethod,
                    paymentDate = paymentDate,
                    remarks = remarks
                )
                firestoreSyncRepository.enqueueLocalMutationSync()
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Failed to record payment")
            }
        }
    }

    fun clearMonthlyPayment(
        memberId: Long,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                repository.clearMonthlyContributionPayment(
                    memberId = memberId,
                    yearMonth = _selectedMonth.value
                )
                firestoreSyncRepository.enqueueLocalMutationSync()
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Failed to clear payment")
            }
        }
    }

    // Item 2 & 3: Loan Operations with validation & error callbacks
    fun disburseLoan(
        memberId: Long,
        amount: Long,
        loanDate: Long = System.currentTimeMillis(),
        reason: String?,
        monthlyInstallment: Long,
        durationMonths: Int,
        paymentMethod: PaymentMethod,
        remarks: String?,
        committeeApprovalStatus: String = com.example.data.model.LoanEntity.APPROVAL_APPROVED,
        approvedByCommittee: String? = null,
        onSuccess: () -> Unit = {},
        onDisbursed: (Long) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                val loanId = repository.disburseLoan(
                    memberId = memberId,
                    loanAmount = amount,
                    loanDate = loanDate,
                    loanReason = reason,
                    monthlyInstallment = monthlyInstallment,
                    durationMonths = durationMonths,
                    paymentMethod = paymentMethod,
                    remarks = remarks,
                    committeeApprovalStatus = committeeApprovalStatus,
                    approvedByCommittee = approvedByCommittee
                )
                refreshAndCheckLoanReminders(forceNotify = false)
                firestoreSyncRepository.enqueueLocalMutationSync()
                onSuccess()
                onDisbursed(loanId)
            } catch (e: Exception) {
                onError(e.message ?: "Failed to disburse loan")
            }
        }
    }

    fun recordLoanRepayment(
        loanId: Long,
        amount: Long,
        paymentDate: Long = System.currentTimeMillis(),
        paymentMethod: PaymentMethod,
        remarks: String?,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                repository.recordLoanRepayment(
                    loanId = loanId,
                    amount = amount,
                    paymentDate = paymentDate,
                    paymentMethod = paymentMethod,
                    remarks = remarks
                )
                firestoreSyncRepository.enqueueLocalMutationSync()
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Failed to record loan repayment")
            }
        }
    }

    // ──────────────── Treasury Adjustment ────────────────
    fun recordTreasuryAdjustment(
        type: TransactionType,
        amount: Long,
        paymentMethod: PaymentMethod,
        description: String,
        remarks: String?,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                repository.recordTreasuryAdjustment(
                    type = type,
                    amount = amount,
                    paymentMethod = paymentMethod,
                    date = System.currentTimeMillis(),
                    description = description,
                    remarks = remarks
                )
                firestoreSyncRepository.enqueueLocalMutationSync()
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Failed to record transaction")
            }
        }
    }

    fun updateLoanDetails(
        loanId: Long,
        newLoanAmount: Long,
        newReason: String?,
        newInstallment: Long,
        newDurationMonths: Int,
        newRemarks: String?,
        committeeApprovalStatus: String? = null,
        approvedByCommittee: String? = null,
        updateCommitteeApproval: Boolean = false,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                repository.updateLoanDetails(
                    loanId = loanId,
                    newLoanAmount = newLoanAmount,
                    newReason = newReason,
                    newInstallment = newInstallment,
                    newDurationMonths = newDurationMonths,
                    newRemarks = newRemarks,
                    committeeApprovalStatus = committeeApprovalStatus,
                    approvedByCommittee = approvedByCommittee,
                    updateCommitteeApproval = updateCommitteeApproval
                )
                refreshAndCheckLoanReminders(forceNotify = false)
                firestoreSyncRepository.enqueueLocalMutationSync()
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Failed to update loan")
            }
        }
    }

    fun updateLoanDocument(loanId: Long, path: String?) {
        viewModelScope.launch {
            repository.updateLoanDocumentScan(loanId, path)
            firestoreSyncRepository.enqueueLocalMutationSync()
        }
    }

    fun removeLoanDocument(
        loanId: Long,
        currentScanPath: String?,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                repository.updateLoanDocumentScan(loanId, null)
                withContext(Dispatchers.IO) {
                    DocumentStorageHelper.deleteDocument(currentScanPath)
                }
                firestoreSyncRepository.enqueueLocalMutationSync(
                    deletedScanKeys = listOf(FirestoreMappers.loanScanKey(loanId))
                )
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Failed to remove signed loan form scan.")
            }
        }
    }

    fun replaceLoanDocument(
        context: Context,
        loanId: Long,
        stagedPath: String,
        oldScanPath: String?,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                val newSavedPath = withContext(Dispatchers.IO) {
                    DocumentStorageHelper.promoteStagedLoanDocument(context, stagedPath, loanId)
                }
                if (newSavedPath != null) {
                    try {
                        repository.updateLoanDocumentScan(loanId, newSavedPath)
                    } catch (dbErr: Exception) {
                        withContext(Dispatchers.IO) {
                            DocumentStorageHelper.deleteDocument(newSavedPath)
                        }
                        throw dbErr
                    }
                    withContext(Dispatchers.IO) {
                        DocumentStorageHelper.deleteDocument(oldScanPath)
                    }
                    firestoreSyncRepository.enqueueLocalMutationSync()
                    onSuccess()
                } else {
                    onError("Could not replace signed loan form scan.")
                }
            } catch (e: Exception) {
                onError(e.message ?: "Could not replace signed loan form scan.")
            }
        }
    }

    fun deleteLoanWithRepayments(
        loanId: Long,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                val scanPath = repository.deleteLoanWithRepayments(loanId)
                withContext(Dispatchers.IO) {
                    DocumentStorageHelper.deleteDocument(scanPath)
                }
                firestoreSyncRepository.enqueueLocalMutationSync(
                    deletedLoanIds = listOf(loanId),
                    deletedScanKeys = listOf(FirestoreMappers.loanScanKey(loanId))
                )
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Cannot delete loan")
            }
        }
    }

    fun loadDestructivePreview(
        loader: suspend () -> DestructivePreview,
        onResult: (DestructivePreview) -> Unit,
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                onResult(loader())
            } catch (e: Exception) {
                onError(e.message ?: "Failed to load action preview.")
            }
        }
    }

    fun deleteTransaction(
        txId: Long,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                repository.deleteTransaction(txId)
                firestoreSyncRepository.enqueueLocalMutationSync(
                    deletedTransactionIds = listOf(txId)
                )
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Cannot delete transaction")
            }
        }
    }

    fun previewEditTransaction(
        txId: Long,
        newAmount: Long,
        newDate: Long,
        newMethod: PaymentMethod,
        newRemarks: String?,
        onPreview: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                val summary = repository.previewEditTransaction(txId, newAmount, newDate, newMethod, newRemarks)
                onPreview(summary)
            } catch (e: Exception) {
                onError(e.message ?: "Invalid edit")
            }
        }
    }

    fun editTransaction(
        txId: Long,
        newAmount: Long,
        newDate: Long,
        newMethod: PaymentMethod,
        newRemarks: String?,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                repository.editTransaction(txId, newAmount, newDate, newMethod, newRemarks)
                firestoreSyncRepository.enqueueLocalMutationSync()
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Failed to update transaction")
            }
        }
    }

    fun isAuthorizedCoAdmin(): Boolean =
        (_cloudAuthState.value as? CloudAuthState.Authorized)?.isSuperAdmin == false

    fun canRestoreBackup(): Boolean = !isAuthorizedCoAdmin()

    fun restoreBackupWithResult(
        context: Context,
        jsonString: String,
        stagedDocsDir: File? = null,
        onResult: (RestoreResult) -> Unit
    ) {
        if (!canRestoreBackup()) {
            ZipBackupHelper.cleanupStagedDocuments(stagedDocsDir)
            onResult(
                RestoreResult.Error(
                    "Only Super Admin (${FirestoreConstants.SUPER_ADMIN_EMAIL}) can restore full committee backups."
                )
            )
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val res = repository.restoreDataWithResult(jsonString, context = context)
                if (res is RestoreResult.Success) {
                    if (stagedDocsDir != null) {
                        ZipBackupHelper.commitStagedDocuments(context, stagedDocsDir)
                    }
                    _selectedMonth.value = DateUtils.getCurrentYearMonth()
                } else {
                    ZipBackupHelper.cleanupStagedDocuments(stagedDocsDir)
                }
                res
            }
            if (result is RestoreResult.Success) {
                firestoreSyncRepository.enqueueLocalMutationSync()
            }
            onResult(result)
        }
    }

    // ──────────────── Google Drive Cloud Backups ────────────────
    fun refreshDriveStateFromPrefs() {
        _driveConnectionState.value = GoogleDriveBackupManager.readState(prefs)
    }

    fun connectGoogleDrive(
        context: Context,
        onNeedsResolution: (IntentSender) -> Unit,
        onSuccess: (String?) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            _driveBusyMessage.value = "Connecting to Google Drive..."
            when (val step = driveManager.requestAuthorization(context)) {
                is DriveAuthStep.NeedsResolution -> {
                    _driveBusyMessage.value = null
                    onNeedsResolution(step.intentSender)
                }
                is DriveAuthStep.Authorized -> {
                    finalizeDriveConnection(context, step.accessToken, onSuccess, onError)
                }
                is DriveAuthStep.Error -> {
                    _driveBusyMessage.value = null
                    onError(step.message)
                }
            }
        }
    }

    fun switchGoogleDriveAccount(
        context: Context,
        onNeedsResolution: (IntentSender) -> Unit,
        onSuccess: (String?) -> Unit,
        onError: (String) -> Unit
    ) {
        val previousEmail = _driveConnectionState.value.accountEmail
        DriveBackupScheduler.cancelDailyAutoBackup(context)
        _driveConnectionState.value = GoogleDriveBackupManager.clearSavedState(prefs)
        _driveBackupFiles.value = emptyList()
        viewModelScope.launch {
            _driveBusyMessage.value = "Switching Google Drive account..."
            withTimeoutOrNull(2_000L) {
                runCatching { driveManager.revokeAccess(context, previousEmail) }
            }
            when (val step = driveManager.requestAuthorization(context, emailHint = null)) {
                is DriveAuthStep.NeedsResolution -> {
                    _driveBusyMessage.value = null
                    onNeedsResolution(step.intentSender)
                }
                is DriveAuthStep.Authorized -> {
                    finalizeDriveConnection(context, step.accessToken, onSuccess, onError)
                }
                is DriveAuthStep.Error -> {
                    _driveBusyMessage.value = null
                    onError(step.message)
                }
            }
        }
    }

    fun completeGoogleDriveResolution(
        context: Context,
        resultData: Intent?,
        onSuccess: (String?) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            when (val step = driveManager.parseAuthorizationResultFromIntent(context, resultData)) {
                is DriveAuthStep.Authorized -> {
                    _driveBusyMessage.value = "Setting up Welfare Fund Backups folder..."
                    finalizeDriveConnection(context, step.accessToken, onSuccess, onError)
                }
                is DriveAuthStep.Error -> {
                    _driveBusyMessage.value = null
                    onError(step.message)
                }
                is DriveAuthStep.NeedsResolution -> {
                    _driveBusyMessage.value = null
                    onError("Additional Google Drive authorization is required.")
                }
            }
        }
    }

    private suspend fun finalizeDriveConnection(
        context: Context,
        accessToken: String,
        onSuccess: (String?) -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            val previousEmail = _driveConnectionState.value.accountEmail
            val fetchedEmail = withContext(Dispatchers.IO) {
                runCatching { driveManager.fetchAccountEmail(accessToken) }.getOrNull()
            }
            val effectiveEmail = fetchedEmail ?: previousEmail
            val accountChanged = !fetchedEmail.isNullOrBlank() &&
                !previousEmail.isNullOrBlank() &&
                !fetchedEmail.equals(previousEmail, ignoreCase = true)
            val candidateFolderId = if (accountChanged) null else _driveConnectionState.value.folderId
            val folderId = withContext(Dispatchers.IO) {
                driveManager.ensureBackupFolder(accessToken, candidateFolderId)
            }
            _driveConnectionState.value = GoogleDriveBackupManager.saveConnectedState(
                prefs = prefs,
                email = effectiveEmail,
                folderId = folderId,
                resetLastSync = accountChanged
            )
            val files = withContext(Dispatchers.IO) {
                runCatching { driveManager.listBackupFiles(accessToken, folderId) }.getOrDefault(emptyList())
            }
            _driveBackupFiles.value = files
            _driveBusyMessage.value = null
            onSuccess(effectiveEmail)
        } catch (e: DriveUnauthorizedException) {
            driveManager.clearToken(context, accessToken)
            _driveConnectionState.value = GoogleDriveBackupManager.setNeedsReauth(prefs, true)
            _driveBusyMessage.value = null
            onError(e.message ?: "Google Drive session expired. Please reconnect.")
        } catch (e: Exception) {
            _driveBusyMessage.value = null
            onError(e.message ?: "Could not initialize Google Drive backups.")
        }
    }

    private suspend fun <T> runWithDriveToken(
        context: Context,
        onNeedsResolution: (IntentSender) -> Unit,
        block: suspend (accessToken: String) -> T
    ): Result<T?> {
        val emailHint = _driveConnectionState.value.accountEmail
        val firstStep = driveManager.requestAuthorization(context, emailHint)
        val firstToken = when (firstStep) {
            is DriveAuthStep.NeedsResolution -> {
                _driveConnectionState.value = GoogleDriveBackupManager.setNeedsReauth(prefs, true)
                onNeedsResolution(firstStep.intentSender)
                return Result.success(null)
            }
            is DriveAuthStep.Error -> {
                return Result.failure(IllegalStateException(firstStep.message))
            }
            is DriveAuthStep.Authorized -> firstStep.accessToken
        }

        return try {
            Result.success(block(firstToken))
        } catch (unauth: DriveUnauthorizedException) {
            driveManager.clearToken(context, firstToken)
            val retryStep = driveManager.requestAuthorization(context, emailHint)
            when (retryStep) {
                is DriveAuthStep.NeedsResolution -> {
                    _driveConnectionState.value = GoogleDriveBackupManager.setNeedsReauth(prefs, true)
                    onNeedsResolution(retryStep.intentSender)
                    Result.success(null)
                }
                is DriveAuthStep.Error -> Result.failure(IllegalStateException(retryStep.message))
                is DriveAuthStep.Authorized -> {
                    try {
                        Result.success(block(retryStep.accessToken))
                    } catch (e: Exception) {
                        if (e is DriveUnauthorizedException) {
                            _driveConnectionState.value = GoogleDriveBackupManager.setNeedsReauth(prefs, true)
                        }
                        Result.failure(e)
                    }
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun backupToGoogleDrive(
        context: Context,
        onNeedsResolution: (IntentSender) -> Unit,
        onSuccess: (DriveUploadOutcome) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            _driveBusyMessage.value = "Uploading database & scans (.zip) to Google Drive..."
            val outcomeResult = runWithDriveToken(context, onNeedsResolution) { token ->
                val json = withContext(Dispatchers.IO) { repository.exportDataAsJson() }
                val now = System.currentTimeMillis()
                val outcome = driveManager.performZipBackupUpload(
                    context = context,
                    backupJson = json,
                    accessToken = token,
                    cachedFolderId = _driveConnectionState.value.folderId,
                    timestampMillis = now
                )
                _driveConnectionState.value = GoogleDriveBackupManager.saveSyncSuccess(prefs, outcome.folderId, now)
                _driveBackupFiles.value = outcome.latestFiles
                recordExportDone()
                outcome
            }
            _driveBusyMessage.value = null
            outcomeResult.onSuccess { outcome ->
                if (outcome != null) onSuccess(outcome)
            }.onFailure { err ->
                onError(err.message ?: "Google Drive upload failed.")
            }
        }
    }

    fun refreshDriveBackups(
        context: Context,
        onNeedsResolution: (IntentSender) -> Unit,
        onLoaded: (List<DriveBackupFile>) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            _driveBusyMessage.value = "Loading Google Drive backups..."
            val res = runWithDriveToken(context, onNeedsResolution) { token ->
                val folderId = driveManager.ensureBackupFolder(token, _driveConnectionState.value.folderId)
                val files = driveManager.listBackupFiles(token, folderId)
                _driveConnectionState.value = GoogleDriveBackupManager.saveConnectedState(
                    prefs,
                    _driveConnectionState.value.accountEmail,
                    folderId
                )
                _driveBackupFiles.value = files
                files
            }
            _driveBusyMessage.value = null
            res.onSuccess { files ->
                if (files != null) onLoaded(files)
            }.onFailure { err ->
                onError(err.message ?: "Could not load Google Drive backups.")
            }
        }
    }

    fun prepareDriveBackupRestore(
        context: Context,
        driveFile: DriveBackupFile,
        onNeedsResolution: (IntentSender) -> Unit,
        onReadyForConfirm: (jsonContent: String, stagedDir: File?, preview: DestructivePreview) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!canRestoreBackup()) {
            onError("Only Super Admin (${FirestoreConstants.SUPER_ADMIN_EMAIL}) can restore full committee backups.")
            return
        }
        viewModelScope.launch {
            _driveBusyMessage.value = "Downloading ${driveFile.name}..."
            val res = runWithDriveToken(context, onNeedsResolution) { token ->
                val tempZip = File(context.cacheDir, "drive_dl_${System.currentTimeMillis()}.zip")
                try {
                    driveManager.downloadBackupFile(token, driveFile.id, tempZip)
                    val staged = withContext(Dispatchers.IO) {
                        tempZip.inputStream().use { stream ->
                            ZipBackupHelper.stageBackupFromZip(context, stream)
                        }
                    } ?: throw IllegalStateException("Downloaded Google Drive backup is corrupted or missing data.")
                    val preview = repository.previewRestoreBackup(staged.jsonContent, staged.documentCount)
                    if (preview.refusalReason != null) {
                        ZipBackupHelper.cleanupStagedDocuments(staged.stagingDir)
                    }
                    Triple(staged.jsonContent, if (preview.refusalReason == null) staged.stagingDir else null, preview)
                } finally {
                    if (tempZip.exists()) tempZip.delete()
                }
            }
            _driveBusyMessage.value = null
            res.onSuccess { triple ->
                if (triple != null) {
                    onReadyForConfirm(triple.first, triple.second, triple.third)
                }
            }.onFailure { err ->
                onError(err.message ?: "Failed to download backup from Google Drive.")
            }
        }
    }

    fun setDriveAutoBackupEnabled(context: Context, enabled: Boolean) {
        if (!_driveConnectionState.value.isConnected && enabled) return
        _driveConnectionState.value = GoogleDriveBackupManager.setAutoBackupEnabled(prefs, enabled)
        if (enabled) {
            DriveBackupScheduler.scheduleDailyAutoBackup(context)
        } else {
            DriveBackupScheduler.cancelDailyAutoBackup(context)
        }
    }

    fun disconnectGoogleDrive(context: Context, onComplete: () -> Unit = {}) {
        val email = _driveConnectionState.value.accountEmail
        DriveBackupScheduler.cancelDailyAutoBackup(context)
        _driveConnectionState.value = GoogleDriveBackupManager.clearSavedState(prefs)
        _driveBackupFiles.value = emptyList()
        viewModelScope.launch {
            withTimeoutOrNull(2_000L) {
                runCatching { driveManager.revokeAccess(context, email) }
            }
            _driveBusyMessage.value = null
            onComplete()
        }
    }

    // ──────────────── GitHub APK Release Updates ────────────────
    fun checkForGitHubUpdate(
        repoInput: String,
        checker: GitHubUpdateChecker = githubUpdateChecker
    ) {
        val normalized = GitHubUpdateChecker.normalizeRepoSlug(repoInput)
        if (normalized == null) {
            _githubUpdateError.value = "Enter a valid GitHub repository (for example: owner/welfare-fund)."
            _githubReleaseInfo.value = null
            return
        }
        GitHubUpdateChecker.saveRepoSlug(prefs, normalized)
        _savedGithubRepo.value = normalized
        _githubUpdateError.value = null
        _githubUpdateChecking.value = true
        viewModelScope.launch {
            val res = checker.checkLatestRelease(normalized)
            _githubUpdateChecking.value = false
            res.onSuccess { info ->
                _githubReleaseInfo.value = info
                _githubUpdateError.value = null
            }.onFailure { err ->
                _githubReleaseInfo.value = null
                _githubUpdateError.value = err.message ?: "Failed to check GitHub releases."
            }
        }
    }

    internal fun setGithubUpdateStateForTesting(
        repoSlug: String,
        releaseInfo: GitHubReleaseInfo?,
        error: String? = null
    ) {
        _savedGithubRepo.value = repoSlug
        _githubReleaseInfo.value = releaseInfo
        _githubUpdateError.value = error
        _githubUpdateChecking.value = false
    }

    // ──────────────── WhatsApp Sharing Actions ────────────────
    fun shareMonthlyUnpaidList(context: Context) {
        val rows = monthlyRows.value
        val unpaidList = rows.filter { it.status != PaymentStatus.PAID }.map {
            Pair(it.member.fullName, it.remainingAmount)
        }
        val totalOutstanding = unpaidList.sumOf { it.second }
        val message = WhatsAppShareHelper.buildMonthlyUnpaidMessage(
            monthName = DateUtils.formatYearMonth(_selectedMonth.value),
            unpaidMembers = unpaidList,
            totalOutstanding = totalOutstanding
        )
        WhatsAppShareHelper.shareText(context, message, "Share Unpaid Reminder")
    }

    fun shareMonthlySummary(context: Context) {
        val dash = dashboardState.value
        val message = WhatsAppShareHelper.buildMonthlySummaryMessage(
            monthName = DateUtils.formatYearMonth(_selectedMonth.value),
            totalMembers = dash.activeMemberCount,
            paidCount = dash.paidMembersCount,
            unpaidCount = dash.unpaidMembersCount,
            partialCount = dash.partialMembersCount,
            totalCollection = dash.currentMonthCollection,
            outstandingCollection = (dash.currentMonthExpected - dash.currentMonthCollection).coerceAtLeast(0),
            cashBalance = dash.cashBalance,
            bankBalance = dash.bankBalance,
            outstandingLoans = dash.totalOutstandingLoans
        )
        WhatsAppShareHelper.shareText(context, message, "Share Monthly Summary")
    }

    fun shareMemberStatement(context: Context, memberId: Long) {
        viewModelScope.launch {
            val statement = runCatching { repository.getMemberStatement(memberId) }.getOrNull() ?: return@launch
            val member = statement.member
            val message = WhatsAppShareHelper.buildMemberStatementMessage(
                memberName = member.fullName,
                phoneNumber = member.phoneNumber,
                cnic = member.cnic,
                joiningDate = DateUtils.formatDate(member.joiningDate),
                monthlyContribution = currentRate.value,
                totalContributions = statement.totalContributionsPaid,
                totalLoansReceived = statement.totalLoanTaken,
                totalLoanRepaid = statement.totalLoanRepaid,
                outstandingLoan = statement.currentOutstandingLoan,
                status = if (member.isActive) "Active" else "Inactive"
            )
            WhatsAppShareHelper.shareText(context, message, "Share Member Statement")
        }
    }

    // Item 16: Reports 6, 7 and 8 include ALL rows, not just first 30 or 40!
    fun exportReportPdf(context: Context, reportId: Int) {
        viewModelScope.launch {
            val monthName = DateUtils.formatYearMonth(_selectedMonth.value)
            val dash = dashboardState.value
            val rows = monthlyRows.value

            val (title, generatedFile) = withContext(Dispatchers.IO) {
                when (reportId) {
                    1 -> {
                        val headers = listOf("Member Name", "Phone", "Monthly Due", "Amount Paid", "Status")
                        val tableRows = rows.map {
                            listOf(
                                it.member.fullName,
                                it.member.phoneNumber,
                                CurrencyFormatter.formatPkr(it.totalPayable),
                                CurrencyFormatter.formatPkr(it.amountPaid),
                                it.status.displayName
                            )
                        }
                        val totals = listOf(
                            "Total Collection" to CurrencyFormatter.formatPkr(dash.currentMonthCollection),
                            "Total Expected" to CurrencyFormatter.formatPkr(dash.currentMonthExpected)
                        )
                        val t = "Monthly Collection Report"
                        t to PdfReportGenerator.generateReportPdfFile(context, t, "Month: $monthName", headers, tableRows, totals, ReportPdfSpecProvider.columnsForReport(1)).file
                    }
                    2 -> {
                        val headers = listOf("Member Name", "Status", "Amount Paid", "Remaining", "Phone")
                        val tableRows = rows.map {
                            listOf(
                                it.member.fullName,
                                it.status.displayName,
                                CurrencyFormatter.formatPkr(it.amountPaid),
                                CurrencyFormatter.formatPkr(it.remainingAmount),
                                it.member.phoneNumber
                            )
                        }
                        val totals = listOf(
                            "Paid Count" to "${dash.paidMembersCount}",
                            "Unpaid Count" to "${dash.unpaidMembersCount}",
                            "Partial Count" to "${dash.partialMembersCount}"
                        )
                        val t = "Paid & Unpaid Members Report"
                        t to PdfReportGenerator.generateReportPdfFile(context, t, "Month: $monthName", headers, tableRows, totals, ReportPdfSpecProvider.columnsForReport(2)).file
                    }
                    3 -> {
                        val loans = repository.activeLoans.first()
                        val members = repository.allMembers.first().associateBy { it.id }
                        val headers = listOf("Member", "Loan Amount", "Repaid", "Balance", "Installment")
                        val tableRows = loans.map {
                            val mName = members[it.memberId]?.fullName ?: "Unknown"
                            listOf(
                                mName,
                                CurrencyFormatter.formatPkr(it.loanAmount),
                                CurrencyFormatter.formatPkr(it.totalRepaid),
                                CurrencyFormatter.formatPkr(it.outstandingBalance),
                                CurrencyFormatter.formatPkr(it.monthlyInstallment)
                            )
                        }
                        val totals = listOf("Total Outstanding" to CurrencyFormatter.formatPkr(dash.totalOutstandingLoans))
                        val t = "Active Loans Report"
                        t to PdfReportGenerator.generateReportPdfFile(context, t, "Status: Active Loans", headers, tableRows, totals, ReportPdfSpecProvider.columnsForReport(3)).file
                    }
                    4 -> {
                        val loans = repository.completedLoans.first()
                        val members = repository.allMembers.first().associateBy { it.id }
                        val headers = listOf("Member", "Loan Amount", "Disbursed Date", "Payment Method", "Status")
                        val tableRows = loans.map {
                            val mName = members[it.memberId]?.fullName ?: "Unknown"
                            listOf(
                                mName,
                                CurrencyFormatter.formatPkr(it.loanAmount),
                                DateUtils.formatDate(it.loanDate),
                                it.paymentMethod,
                                "Completed"
                            )
                        }
                        val totals = listOf("Total Completed" to "${loans.size} loans")
                        val t = "Completed Loans Report"
                        t to PdfReportGenerator.generateReportPdfFile(context, t, "Fully Repaid Loans", headers, tableRows, totals, ReportPdfSpecProvider.columnsForReport(4)).file
                    }
                    5 -> {
                        val loans = repository.activeLoans.first()
                        val members = repository.allMembers.first().associateBy { it.id }
                        val headers = listOf("Member", "Outstanding", "Duration", "Reason", "Phone")
                        val tableRows = loans.map {
                            val m = members[it.memberId]
                            listOf(
                                m?.fullName ?: "Unknown",
                                CurrencyFormatter.formatPkr(it.outstandingBalance),
                                "${it.repaymentDurationMonths} mo",
                                it.loanReason ?: "—",
                                m?.phoneNumber ?: "—"
                            )
                        }
                        val totals = listOf("Total Outstanding" to CurrencyFormatter.formatPkr(dash.totalOutstandingLoans))
                        val t = "Outstanding Loans Report"
                        t to PdfReportGenerator.generateReportPdfFile(context, t, "All Outstanding Balances", headers, tableRows, totals, ReportPdfSpecProvider.columnsForReport(5)).file
                    }
                    6 -> {
                        val txs = repository.allTransactions.first()
                        val headers = listOf("Date", "Type", "Amount", "Method", "Description")
                        val tableRows = txs.map {
                            listOf(
                                DateUtils.formatDate(it.date),
                                it.type,
                                CurrencyFormatter.formatPkr(it.amount),
                                it.paymentMethod,
                                it.description
                            )
                        }
                        val t = "Transaction Ledger"
                        t to PdfReportGenerator.generateReportPdfFile(context, t, "Complete Financial Register", headers, tableRows, columns = ReportPdfSpecProvider.columnsForReport(6)).file
                    }
                    7 -> {
                        val cashTxs = repository.allTransactions.first().filter {
                            it.type != TransactionType.LOAN_SETTLED.name && it.paymentMethod == PaymentMethod.CASH.name
                        }
                        val headers = listOf("Date", "Type", "Amount", "Description")
                        val tableRows = cashTxs.map {
                            listOf(DateUtils.formatDate(it.date), it.type, CurrencyFormatter.formatPkr(it.amount), it.description)
                        }
                        val totals = listOf("Current Cash on Hand" to CurrencyFormatter.formatPkr(dash.cashBalance))
                        val t = "Cash Balance Report"
                        t to PdfReportGenerator.generateReportPdfFile(context, t, "Cash in Hand Transactions", headers, tableRows, totals, ReportPdfSpecProvider.columnsForReport(7)).file
                    }
                    8 -> {
                        val bankTxs = repository.allTransactions.first().filter {
                            it.type != TransactionType.LOAN_SETTLED.name && it.paymentMethod != PaymentMethod.CASH.name
                        }
                        val headers = listOf("Date", "Type", "Amount", "Method", "Description")
                        val tableRows = bankTxs.map {
                            listOf(DateUtils.formatDate(it.date), it.type, CurrencyFormatter.formatPkr(it.amount), it.paymentMethod, it.description)
                        }
                        val totals = listOf("Current Bank Balance" to CurrencyFormatter.formatPkr(dash.bankBalance))
                        val t = "Bank Balance Report"
                        t to PdfReportGenerator.generateReportPdfFile(context, t, "Bank Account Transactions", headers, tableRows, totals, ReportPdfSpecProvider.columnsForReport(8)).file
                    }
                    9 -> {
                        val headers = listOf("Metric / Account", "Value / Count")
                        val tableRows = listOf(
                            listOf("Month", monthName),
                            listOf("Active Members", "${dash.activeMemberCount}"),
                            listOf("Paid Members", "${dash.paidMembersCount}"),
                            listOf("Unpaid Members", "${dash.unpaidMembersCount}"),
                            listOf("Partial Members", "${dash.partialMembersCount}"),
                            listOf("Total Month Collection", CurrencyFormatter.formatPkr(dash.currentMonthCollection)),
                            listOf("Current Cash Balance", CurrencyFormatter.formatPkr(dash.cashBalance)),
                            listOf("Current Bank Balance", CurrencyFormatter.formatPkr(dash.bankBalance)),
                            listOf("Total Available Funds", CurrencyFormatter.formatPkr(dash.totalAvailableFunds)),
                            listOf("Total Outstanding Loans", CurrencyFormatter.formatPkr(dash.totalOutstandingLoans))
                        )
                        val t = "Monthly Financial Summary"
                        t to PdfReportGenerator.generateReportPdfFile(context, t, "Month: $monthName", headers, tableRows, columns = ReportPdfSpecProvider.columnsForReport(9)).file
                    }
                    10 -> {
                        val members = repository.allMembers.first()
                        val rateNow = currentRate.value
                        val headers = listOf("Name", "Phone", "CNIC", "Monthly", "Status", "Joining")
                        val tableRows = members.map {
                            listOf(
                                it.fullName,
                                it.phoneNumber,
                                it.cnic ?: "—",
                                CurrencyFormatter.formatPkr(rateNow),
                                if (it.isActive) "Active" else "Inactive",
                                DateUtils.formatDate(it.joiningDate)
                            )
                        }
                        val totals = listOf("Total Registered Members" to "${members.size}")
                        val t = "Member Register Report"
                        t to PdfReportGenerator.generateReportPdfFile(context, t, "All Registered Members", headers, tableRows, totals, ReportPdfSpecProvider.columnsForReport(10)).file
                    }
                    else -> "" to null
                }
            }
            if (generatedFile != null) {
                PdfReportGenerator.sharePdfFile(context, generatedFile, title, "Share PDF Report")
            }
        }
    }
}
