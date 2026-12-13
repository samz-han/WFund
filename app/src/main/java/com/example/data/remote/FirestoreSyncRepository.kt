package com.example.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.room.withTransaction
import com.example.data.db.AppDatabase
import com.example.data.model.ContributionEntity
import com.example.data.model.ContributionRateEntity
import com.example.data.model.LoanEntity
import com.example.data.model.LoanRepaymentEntity
import com.example.data.model.MemberEntity
import com.example.data.model.TransactionEntity
import com.example.data.model.TreasuryEntity
import com.example.util.DocumentStorageHelper
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

sealed class CloudSyncStatus {
    data object Idle : CloudSyncStatus()
    data class Syncing(val message: String = "Syncing with committee cloud...") : CloudSyncStatus()
    data class Synced(val lastSyncedAtMillis: Long = System.currentTimeMillis()) : CloudSyncStatus()
    data class Offline(val message: String = "Offline — changes will sync automatically") : CloudSyncStatus()
    data class MigrationPending(
        val message: String = "Cloud sync locked until Super Admin verifies migration.",
        val cloudHasData: Boolean = false,
        val canSuperAdminApprove: Boolean = false
    ) : CloudSyncStatus()
    data class Error(val message: String) : CloudSyncStatus()
}

private data class RemoteWorkspaceSnapshot(
    val treasury: FundTreasuryFs?,
    val treasuryExists: Boolean,
    val members: List<FundMemberFs>,
    val rates: List<FundContributionRateFs>,
    val contributions: List<FundContributionFs>,
    val loans: List<FundLoanFs>,
    val repayments: List<FundLoanRepaymentFs>,
    val transactions: List<FundTransactionFs>,
    val scans: List<FundScanFs>,
    val hasPendingWrites: Boolean,
    val isFromCache: Boolean
)

class FirestoreSyncRepository(
    private val context: Context,
    private val localDb: AppDatabase,
    private val auth: FirebaseAuth?,
    private val firestore: FirebaseFirestore?,
    private val authRepository: GoogleAuthRepository
) {
    private val appContext = context.applicationContext
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private val prefs by lazy { appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    private val _syncStatus = MutableStateFlow<CloudSyncStatus>(CloudSyncStatus.Idle)
    val syncStatus: StateFlow<CloudSyncStatus> = _syncStatus.asStateFlow()

    private var syncJob: Job? = null
    private var activeAuthorizedUser: CloudAuthState.Authorized? = null
    private var cachedAuthorizedEmails: List<String> = listOf(FirestoreConstants.SUPER_ADMIN_EMAIL)
    private val knownRemoteIds = mutableMapOf<String, MutableSet<String>>()
    @Volatile
    private var activeLocalPushes = 0
    @Volatile
    private var migrationGateApproved = false

    internal fun hasPendingOfflineSync(): Boolean =
        prefs.getBoolean(KEY_PENDING_OFFLINE_SYNC, false)

    private fun setPendingOfflineSync(pending: Boolean) {
        prefs.edit().putBoolean(KEY_PENDING_OFFLINE_SYNC, pending).apply()
    }

    private fun fundRef(db: FirebaseFirestore): DocumentReference =
        db.collection("funds").document(FirestoreConstants.MAIN_FUND_ID)

    private fun migrationStateRef(db: FirebaseFirestore): DocumentReference =
        fundRef(db).collection("meta").document(FirestoreConstants.MIGRATION_STATE_DOC_ID)

    private fun treasuryRef(db: FirebaseFirestore): DocumentReference =
        fundRef(db).collection("meta").document("treasury")

    private fun subCollection(db: FirebaseFirestore, name: String): CollectionReference =
        fundRef(db).collection(name)

    private fun isNetworkConnected(): Boolean {
        return try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            true
        }
    }

    fun startSyncForUser(authorized: CloudAuthState.Authorized) {
        val db = firestore ?: return
        if (activeAuthorizedUser?.uid == authorized.uid &&
            activeAuthorizedUser?.email == authorized.email &&
            syncJob?.isActive == true
        ) {
            return
        }
        stopSync()
        activeAuthorizedUser = authorized
        migrationGateApproved = false

        syncJob = syncScope.launch {
            try {
                _syncStatus.value = CloudSyncStatus.Syncing("Verifying migration safety gate...")
                val emailLower = authorized.email.trim().lowercase()

                // 1. Fail-closed server check for migration approval before any seeding or write sync
                val gateSource = if (isNetworkConnected()) Source.SERVER else Source.DEFAULT
                val migrationSnap = try {
                    migrationStateRef(db).get(gateSource).await()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleFirestoreError(e, OperationType.GET, migrationStateRef(db).path)
                    null
                }
                val migrationState = migrationSnap?.takeIf { it.exists() }?.toObject(
                    MigrationStateFs::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                val gateDecision = MigrationSafetyGate.evaluateServerState(migrationState)

                val fundSnap = try {
                    fundRef(db).get(gateSource).await()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleFirestoreError(e, OperationType.GET, fundRef(db).path)
                    null
                }
                val treasurySnap = try {
                    treasuryRef(db).get(gateSource).await()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleFirestoreError(e, OperationType.GET, treasuryRef(db).path)
                    null
                }
                val cloudExists = fundSnap?.exists() == true || treasurySnap?.exists() == true

                if (!gateDecision.isApproved) {
                    migrationGateApproved = false
                    _syncStatus.value = CloudSyncStatus.MigrationPending(
                        message = gateDecision.reason,
                        cloudHasData = cloudExists,
                        canSuperAdminApprove = authorized.isSuperAdmin
                    )
                    return@launch
                }

                // 2. Refresh authorizedEmails list and attach live sync (never auto-seed on sign-in)
                migrationGateApproved = true
                cachedAuthorizedEmails = loadAuthorizedEmails(db, authorized)
                observeAndReconcileCloudWorkspace(db, emailLower, authorized.isSuperAdmin)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                migrationGateApproved = false
                val root = unwrapFirestoreError(e)
                Log.e("FirestoreSync", "Sync startup failed: ${root.javaClass.simpleName}")
                _syncStatus.value = if (!isNetworkConnected()) {
                    CloudSyncStatus.Offline()
                } else {
                    CloudSyncStatus.Error(root.localizedMessage ?: "Cloud sync error")
                }
            }
        }
    }

    fun stopSync() {
        syncJob?.cancel()
        syncJob = null
        activeAuthorizedUser = null
        migrationGateApproved = false
        knownRemoteIds.clear()
        _syncStatus.value = CloudSyncStatus.Idle
    }

    fun isMigrationGateApproved(): Boolean = migrationGateApproved

    fun triggerManualRefresh() {
        val user = activeAuthorizedUser ?: return
        if (!migrationGateApproved) {
            startSyncForUser(user)
            return
        }
        syncScope.launch {
            val db = firestore ?: return@launch
            if (!isNetworkConnected()) {
                _syncStatus.value = if (hasPendingOfflineSync()) {
                    CloudSyncStatus.Offline(OFFLINE_QUEUED_MESSAGE)
                } else {
                    CloudSyncStatus.Offline()
                }
                return@launch
            }
            _syncStatus.value = CloudSyncStatus.Syncing("Refreshing committee cloud...")
            runCatching {
                cachedAuthorizedEmails = loadAuthorizedEmails(db, user)
                pushAllLocalEntitiesToCloud().getOrThrow()
            }.onSuccess {
                _syncStatus.value = if (hasPendingOfflineSync()) {
                    CloudSyncStatus.Offline(OFFLINE_QUEUED_MESSAGE)
                } else {
                    CloudSyncStatus.Synced()
                }
            }.onFailure { err ->
                _syncStatus.value = if (!isNetworkConnected()) {
                    CloudSyncStatus.Offline(OFFLINE_QUEUED_MESSAGE)
                } else {
                    CloudSyncStatus.Error(err.localizedMessage ?: "Sync refresh failed")
                }
            }
        }
    }

    suspend fun approveMigrationGate(
        approvalSource: String,
        seedLocalIfCloudEmpty: Boolean = false
    ): Result<Unit> {
        val db = firestore ?: return Result.failure(IllegalStateException("Firestore unavailable"))
        val user = activeAuthorizedUser
        if (user == null || !user.isSuperAdmin || !authRepository.isSuperAdminEmail(user.email)) {
            return Result.failure(SecurityException("Only Super Admin ${FirestoreConstants.SUPER_ADMIN_EMAIL} can approve cloud migration."))
        }
        val emailLower = user.email.trim().lowercase()
        return try {
            val existingGate = migrationStateRef(db).get(Source.SERVER).await()
            val fundSnap = fundRef(db).get(Source.SERVER).await()
            val treasurySnap = treasuryRef(db).get(Source.SERVER).await()
            val cloudExists = fundSnap.exists() || treasurySnap.exists()

            if (seedLocalIfCloudEmpty && cloudExists) {
                return Result.failure(IllegalStateException("Cloud workspace already contains data; refusing to overwrite with local Room data."))
            }

            val payload = FirestoreMappers.migrationStateToMap(
                approvedByEmail = emailLower,
                approvalSource = approvalSource,
                reconciledAtMillis = System.currentTimeMillis(),
                includeCreatedAt = !existingGate.exists()
            )
            if (existingGate.exists()) {
                migrationStateRef(db).update(payload).await()
            } else {
                migrationStateRef(db).set(payload).await()
            }

            migrationGateApproved = true
            cachedAuthorizedEmails = loadAuthorizedEmails(db, user)
            if (seedLocalIfCloudEmpty && !cloudExists) {
                _syncStatus.value = CloudSyncStatus.Syncing("Uploading verified local ledger & scans...")
                seedLocalDatabaseToCloud(db, emailLower, cachedAuthorizedEmails)
            }
            stopSync()
            startSyncForUser(user)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, migrationStateRef(db).path)
            Result.failure(e)
        }
    }

    private suspend fun loadAuthorizedEmails(
        db: FirebaseFirestore,
        user: CloudAuthState.Authorized
    ): List<String> {
        if (user.isSuperAdmin) {
            val fromAdmins = authRepository.fetchActiveCoAdminEmails().getOrNull()
            if (fromAdmins != null) return fromAdmins
        }
        val metaEmails = runCatching {
            fundRef(db).get().await().toObject(
                FundMetadataFs::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )?.authorizedEmails
        }.getOrNull()
        return FirestoreMappers.normalizeAuthorizedEmails(
            (metaEmails ?: emptyList()) + user.email
        )
    }

    private suspend fun observeAndReconcileCloudWorkspace(
        db: FirebaseFirestore,
        emailLower: String,
        isSuperAdmin: Boolean
    ) {
        val migrationFlow = migrationStateRef(db).snapshots()
        val fundFlow = fundRef(db).snapshots()
        val treasuryFlow = treasuryRef(db).snapshots()
        val membersFlow = subCollection(db, "members")
            .whereArrayContains("authorizedEmails", emailLower).snapshots()
        val ratesFlow = subCollection(db, "contribution_rates")
            .whereArrayContains("authorizedEmails", emailLower).snapshots()
        val contribsFlow = subCollection(db, "contributions")
            .whereArrayContains("authorizedEmails", emailLower).snapshots()
        val loansFlow = subCollection(db, "loans")
            .whereArrayContains("authorizedEmails", emailLower).snapshots()
        val repaymentsFlow = subCollection(db, "loan_repayments")
            .whereArrayContains("authorizedEmails", emailLower).snapshots()
        val txFlow = subCollection(db, "transactions")
            .whereArrayContains("authorizedEmails", emailLower).snapshots()
        val scansFlow = subCollection(db, "scans")
            .whereArrayContains("authorizedEmails", emailLower).snapshots()

        val firstGroup = combine(treasuryFlow, membersFlow, ratesFlow, contribsFlow) { t, m, r, c ->
            Quadruple(t, m, r, c)
        }
        val secondGroup = combine(loansFlow, repaymentsFlow, txFlow, scansFlow) { l, rep, tx, s ->
            Quadruple(l, rep, tx, s)
        }
        val gateAndFundGroup = combine(migrationFlow, fundFlow) { mg, fd -> mg to fd }

        combine(gateAndFundGroup, firstGroup, secondGroup) { (mgSnap, fundSnap), g1, g2 ->
            val gateObj = mgSnap.takeIf { it.exists() }?.toObject(
                MigrationStateFs::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            val gateDecision = MigrationSafetyGate.evaluateServerState(gateObj)
            if (!gateDecision.isApproved) {
                migrationGateApproved = false
                return@combine Pair(gateDecision, null as RemoteWorkspaceSnapshot?)
            }
            migrationGateApproved = true
            val fundMeta = fundSnap.takeIf { it.exists() }?.toObject(
                FundMetadataFs::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            if (fundMeta != null && !isSuperAdmin) {
                cachedAuthorizedEmails = FirestoreMappers.normalizeAuthorizedEmails(fundMeta.authorizedEmails)
            }

            val (tSnap, mSnap, rSnap, cSnap) = g1
            val (lSnap, repSnap, txSnap, sSnap) = g2

            val treasuryObj = tSnap.toObject(
                FundTreasuryFs::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            val hasPending = tSnap.metadata.hasPendingWrites() ||
                mSnap.metadata.hasPendingWrites() ||
                rSnap.metadata.hasPendingWrites() ||
                cSnap.metadata.hasPendingWrites() ||
                lSnap.metadata.hasPendingWrites() ||
                repSnap.metadata.hasPendingWrites() ||
                txSnap.metadata.hasPendingWrites() ||
                sSnap.metadata.hasPendingWrites()

            val fromCache = tSnap.metadata.isFromCache ||
                mSnap.metadata.isFromCache ||
                !isNetworkConnected()

            Pair(
                gateDecision,
                RemoteWorkspaceSnapshot(
                    treasury = treasuryObj,
                    treasuryExists = tSnap.exists(),
                    members = mSnap.toObjects(FundMemberFs::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                    rates = rSnap.toObjects(FundContributionRateFs::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                    contributions = cSnap.toObjects(FundContributionFs::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                    loans = lSnap.toObjects(FundLoanFs::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                    repayments = repSnap.toObjects(FundLoanRepaymentFs::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                    transactions = txSnap.toObjects(FundTransactionFs::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                    scans = sSnap.toObjects(FundScanFs::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                    hasPendingWrites = hasPending,
                    isFromCache = fromCache
                )
            )
        }.catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: (error as? Exception) ?: RuntimeException(error.message)
            if (auth?.currentUser?.uid == activeAuthorizedUser?.uid) {
                handleFirestoreError(root, OperationType.LIST, "funds/${FirestoreConstants.MAIN_FUND_ID}")
            }
            _syncStatus.value = if (!isNetworkConnected()) {
                if (hasPendingOfflineSync()) CloudSyncStatus.Offline(OFFLINE_QUEUED_MESSAGE) else CloudSyncStatus.Offline()
            } else {
                CloudSyncStatus.Error(root.localizedMessage ?: "Live sync interrupted")
            }
        }.collectLatest { (gateDecision, remote) ->
            if (!gateDecision.isApproved || remote == null) {
                _syncStatus.value = CloudSyncStatus.MigrationPending(
                    message = gateDecision.reason,
                    cloudHasData = false,
                    canSuperAdminApprove = isSuperAdmin
                )
                return@collectLatest
            }
            if (activeLocalPushes > 0 || remote.hasPendingWrites) {
                // Local push in flight; update known IDs without clobbering local Room
                recordKnownIds(remote)
                _syncStatus.value = if (remote.isFromCache || hasPendingOfflineSync()) {
                    CloudSyncStatus.Offline(OFFLINE_QUEUED_MESSAGE)
                } else {
                    CloudSyncStatus.Synced()
                }
                return@collectLatest
            }
            if (hasPendingOfflineSync()) {
                if (!isNetworkConnected() || remote.isFromCache) {
                    recordKnownIds(remote)
                    _syncStatus.value = CloudSyncStatus.Offline(OFFLINE_QUEUED_MESSAGE)
                    return@collectLatest
                }
                // Network restored & server snapshot arrived: flush queued local changes before reconciling
                val flushResult = pushLocalChangesToCloud()
                if (flushResult.isFailure || hasPendingOfflineSync()) {
                    _syncStatus.value = if (!isNetworkConnected()) {
                        CloudSyncStatus.Offline(OFFLINE_QUEUED_MESSAGE)
                    } else {
                        CloudSyncStatus.Error(flushResult.exceptionOrNull()?.localizedMessage ?: "Failed to sync queued changes")
                    }
                }
                return@collectLatest
            }
            if (!canApplyRemoteSnapshot(
                    remoteIsFromCache = remote.isFromCache,
                    remoteHasPendingWrites = remote.hasPendingWrites,
                    hasPendingOfflineSync = hasPendingOfflineSync(),
                    networkConnected = isNetworkConnected()
                )
            ) {
                recordKnownIds(remote)
                _syncStatus.value = CloudSyncStatus.Offline()
                return@collectLatest
            }
            applyRemoteSnapshotToRoom(remote)
            _syncStatus.value = CloudSyncStatus.Synced()
        }
    }

    private fun recordKnownIds(remote: RemoteWorkspaceSnapshot) {
        if (remote.treasuryExists) {
            knownRemoteIds["treasury"] = mutableSetOf("treasury")
        } else {
            knownRemoteIds.remove("treasury")
        }
        knownRemoteIds["members"] = remote.members.map { it.id }.filter { it.isNotBlank() }.toMutableSet()
        knownRemoteIds["contribution_rates"] = remote.rates.map { it.id }.filter { it.isNotBlank() }.toMutableSet()
        knownRemoteIds["contributions"] = remote.contributions.map { it.id }.filter { it.isNotBlank() }.toMutableSet()
        knownRemoteIds["loans"] = remote.loans.map { it.id }.filter { it.isNotBlank() }.toMutableSet()
        knownRemoteIds["loan_repayments"] = remote.repayments.map { it.id }.filter { it.isNotBlank() }.toMutableSet()
        knownRemoteIds["transactions"] = remote.transactions.map { it.id }.filter { it.isNotBlank() }.toMutableSet()
        knownRemoteIds["scans"] = remote.scans.map { it.scanKey.ifBlank { it.id } }.filter { it.isNotBlank() }.toMutableSet()
    }

    private suspend fun applyRemoteSnapshotToRoom(remote: RemoteWorkspaceSnapshot) {
        syncMutex.withLock {
            recordKnownIds(remote)
            if (!remote.treasuryExists &&
                remote.members.isEmpty() &&
                remote.rates.isEmpty() &&
                remote.contributions.isEmpty() &&
                remote.loans.isEmpty() &&
                remote.transactions.isEmpty()
            ) {
                // Workspace completely empty / reset on cloud
                val localTreasury = localDb.treasuryDao().getTreasurySync()
                val localHasData = (localTreasury?.isInitialized == true) ||
                    localDb.memberDao().getAllMembers().first().isNotEmpty() ||
                    localDb.transactionDao().getAllTransactions().first().isNotEmpty()
                if (localHasData && canClearLocalOnEmptyRemote(
                        remoteIsFromCache = remote.isFromCache,
                        remoteHasPendingWrites = remote.hasPendingWrites,
                        hasPendingOfflineSync = hasPendingOfflineSync(),
                        networkConnected = isNetworkConnected(),
                        isSuperAdmin = activeAuthorizedUser?.isSuperAdmin == true
                    )
                ) {
                    // Only wipe local when authoritative server snapshot confirms remote was wiped
                    clearLocalRoomAndScans()
                }
                return@withLock
            }

            // Materialize any missing scan images to disk before mapping entities
            val existingMembersById = localDb.memberDao().getAllMembers().first().associateBy { it.id }
            val existingLoansById = localDb.loanDao().getAllLoans().first().associateBy { it.id }
            val scanPathsByKey = mutableMapOf<String, String>()
            remote.scans.forEach { scan ->
                val key = scan.scanKey.ifBlank { scan.id }
                val existingLocal = when (scan.entityType) {
                    "member" -> existingMembersById[scan.entityId]?.documentScanUri
                    "loan" -> existingLoansById[scan.entityId]?.documentScanUri
                    else -> null
                }?.takeIf { File(it).exists() && File(it).length() > 0L }

                val resolved = existingLocal ?: DocumentStorageHelper.materializeCloudScanToDisk(
                    context = appContext,
                    entityType = scan.entityType,
                    scanKey = key,
                    fileName = scan.fileName,
                    jpegBase64 = scan.jpegBase64
                )
                if (resolved != null) {
                    scanPathsByKey[key] = resolved
                }
            }

            val remoteMembers = remote.members.mapNotNull { fs ->
                val key = fs.scanKey?.takeIf { it.isNotBlank() }
                    ?: FirestoreMappers.memberScanKey(fs.roomId.takeIf { it > 0L } ?: fs.id.toLongOrNull() ?: 0L)
                val existingFile = existingMembersById[fs.roomId]?.documentScanUri
                    ?.takeIf { File(it).exists() && File(it).length() > 0L }
                val scanPath = if (fs.hasDocumentScan) scanPathsByKey[key] ?: existingFile else null
                with(FirestoreMappers) { fs.toRoomEntity(scanPath) }
            }
            val remoteRates = remote.rates.mapNotNull { with(FirestoreMappers) { it.toRoomEntity() } }
            val remoteContribs = remote.contributions.mapNotNull { with(FirestoreMappers) { it.toRoomEntity() } }
            val remoteLoans = remote.loans.mapNotNull { fs ->
                val key = fs.scanKey?.takeIf { it.isNotBlank() }
                    ?: FirestoreMappers.loanScanKey(fs.roomId.takeIf { it > 0L } ?: fs.id.toLongOrNull() ?: 0L)
                val existingFile = existingLoansById[fs.roomId]?.documentScanUri
                    ?.takeIf { File(it).exists() && File(it).length() > 0L }
                val scanPath = if (fs.hasDocumentScan) scanPathsByKey[key] ?: existingFile else null
                with(FirestoreMappers) { fs.toRoomEntity(scanPath) }
            }
            val remoteRepayments = remote.repayments.mapNotNull { with(FirestoreMappers) { it.toRoomEntity() } }
            val remoteTxs = remote.transactions.mapNotNull { with(FirestoreMappers) { it.toRoomEntity() } }
            val remoteTreasury = remote.treasury?.let { with(FirestoreMappers) { it.toRoomEntity() } }

            localDb.withTransaction {
                localDb.loanRepaymentDao().deleteAll()
                localDb.loanDao().deleteAll()
                localDb.contributionDao().deleteAll()
                localDb.memberDao().deleteAll()
                localDb.contributionRateDao().deleteAll()
                localDb.transactionDao().deleteAll()
                localDb.treasuryDao().deleteAll()

                if (remoteMembers.isNotEmpty()) localDb.memberDao().insertAll(remoteMembers)
                if (remoteRates.isNotEmpty()) remoteRates.forEach { localDb.contributionRateDao().insertRate(it) }
                if (remoteContribs.isNotEmpty()) localDb.contributionDao().insertAll(remoteContribs)
                if (remoteLoans.isNotEmpty()) localDb.loanDao().insertAll(remoteLoans)
                if (remoteRepayments.isNotEmpty()) localDb.loanRepaymentDao().insertAll(remoteRepayments)
                if (remoteTxs.isNotEmpty()) localDb.transactionDao().insertAll(remoteTxs)
                if (remoteTreasury != null) localDb.treasuryDao().insertOrUpdate(remoteTreasury)
            }
        }
    }

    private suspend fun clearLocalRoomAndScans() {
        localDb.withTransaction {
            localDb.loanRepaymentDao().deleteAll()
            localDb.loanDao().deleteAll()
            localDb.contributionDao().deleteAll()
            localDb.memberDao().deleteAll()
            localDb.contributionRateDao().deleteAll()
            localDb.transactionDao().deleteAll()
            localDb.treasuryDao().deleteAll()
        }
        withContext(Dispatchers.IO) {
            DocumentStorageHelper.deleteAllDocuments(appContext)
        }
    }

    private suspend fun seedLocalDatabaseToCloud(
        db: FirebaseFirestore,
        emailLower: String,
        authorizedEmails: List<String>
    ) {
        syncMutex.withLock {
            val writeOps = mutableListOf<BatchWriteOp>()

            // Fund metadata
            val fundMetaMap = mapOf(
                "name" to FirestoreConstants.MAIN_FUND_NAME,
                "superAdminEmail" to FirestoreConstants.SUPER_ADMIN_EMAIL,
                "authorizedEmails" to FirestoreMappers.normalizeAuthorizedEmails(authorizedEmails),
                "localSeedCompleted" to true,
                "updatedByEmail" to emailLower,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            writeOps.add(BatchWriteOp.Set(fundRef(db), fundMetaMap))

            val treasury = localDb.treasuryDao().getTreasurySync() ?: TreasuryEntity()
            writeOps.add(
                BatchWriteOp.Set(
                    treasuryRef(db),
                    FirestoreMappers.treasuryToCreateMap(treasury, authorizedEmails, emailLower)
                )
            )

            collectAllLocalWrites(
                db = db,
                emailLower = emailLower,
                authorizedEmails = authorizedEmails,
                isInitialSeed = true,
                isSuperAdmin = true,
                outOps = writeOps
            )
            commitChunked(db, writeOps)
        }
    }

    fun enqueueLocalMutationSync(
        deletedMemberIds: List<Long> = emptyList(),
        deletedLoanIds: List<Long> = emptyList(),
        deletedRepaymentIds: List<Long> = emptyList(),
        deletedContributionIds: List<Long> = emptyList(),
        deletedTransactionIds: List<Long> = emptyList(),
        deletedScanKeys: List<String> = emptyList()
    ) {
        if (activeAuthorizedUser == null || firestore == null || !migrationGateApproved) return
        setPendingOfflineSync(true)
        activeLocalPushes += 1
        syncScope.launch {
            try {
                pushLocalChangesToCloud(
                    deletedMemberIds = deletedMemberIds,
                    deletedLoanIds = deletedLoanIds,
                    deletedRepaymentIds = deletedRepaymentIds,
                    deletedContributionIds = deletedContributionIds,
                    deletedTransactionIds = deletedTransactionIds,
                    deletedScanKeys = deletedScanKeys
                )
            } finally {
                activeLocalPushes = (activeLocalPushes - 1).coerceAtLeast(0)
            }
        }
    }

    suspend fun pushAllLocalEntitiesToCloud(): Result<Unit> =
        pushLocalChangesToCloud()

    private suspend fun pushLocalChangesToCloud(
        deletedMemberIds: List<Long> = emptyList(),
        deletedLoanIds: List<Long> = emptyList(),
        deletedRepaymentIds: List<Long> = emptyList(),
        deletedContributionIds: List<Long> = emptyList(),
        deletedTransactionIds: List<Long> = emptyList(),
        deletedScanKeys: List<String> = emptyList()
    ): Result<Unit> {
        val db = firestore ?: return Result.success(Unit)
        val user = activeAuthorizedUser ?: return Result.success(Unit)
        if (!migrationGateApproved) {
            return Result.failure(IllegalStateException("Cloud sync locked until migration is verified and approved by Super Admin."))
        }
        val emailLower = user.email.trim().lowercase()

        return try {
            syncMutex.withLock {
                _syncStatus.value = if (isNetworkConnected()) {
                    CloudSyncStatus.Syncing("Syncing changes...")
                } else {
                    CloudSyncStatus.Offline(OFFLINE_QUEUED_MESSAGE)
                }
                val authEmails = FirestoreMappers.normalizeAuthorizedEmails(cachedAuthorizedEmails + emailLower)
                val ops = mutableListOf<BatchWriteOp>()

                // Ensure fund metadata doc exists (Super Admin only)
                val fundDoc = withTimeoutOrNull(4_000L) {
                    runCatching { fundRef(db).get().await() }.getOrNull()
                }
                if (fundDoc != null && !fundDoc.exists() && user.isSuperAdmin) {
                    ops.add(
                        BatchWriteOp.Set(
                            fundRef(db),
                            mapOf(
                                "name" to FirestoreConstants.MAIN_FUND_NAME,
                                "superAdminEmail" to FirestoreConstants.SUPER_ADMIN_EMAIL,
                                "authorizedEmails" to authEmails,
                                "localSeedCompleted" to true,
                                "updatedByEmail" to emailLower,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    )
                }

                // Treasury
                val treasury = localDb.treasuryDao().getTreasurySync() ?: TreasuryEntity()
                val treasuryRemoteExists = runCatching {
                    withTimeoutOrNull(3_000L) { treasuryRef(db).get().await().exists() }
                }.getOrNull() ?: knownRemoteIds["treasury"]?.contains("treasury") == true

                ops.add(
                    if (treasuryRemoteExists) {
                        BatchWriteOp.Update(
                            treasuryRef(db),
                            FirestoreMappers.treasuryToUpdateMap(
                                treasury = treasury,
                                authorizedEmails = authEmails,
                                updatedByEmail = emailLower,
                                includeAuthorizedEmails = user.isSuperAdmin
                            )
                        )
                    } else {
                        BatchWriteOp.Set(
                            treasuryRef(db),
                            FirestoreMappers.treasuryToCreateMap(treasury, authEmails, emailLower)
                        )
                    }
                )

                // Explicit deletes
                deletedMemberIds.forEach { id ->
                    ops.add(BatchWriteOp.Delete(subCollection(db, "members").document(id.toString())))
                    val sKey = FirestoreMappers.memberScanKey(id)
                    if (sKey in knownRemoteIds["scans"].orEmpty()) {
                        ops.add(BatchWriteOp.Delete(subCollection(db, "scans").document(sKey)))
                        knownRemoteIds["scans"]?.remove(sKey)
                    }
                    knownRemoteIds["members"]?.remove(id.toString())
                }
                deletedLoanIds.forEach { id ->
                    ops.add(BatchWriteOp.Delete(subCollection(db, "loans").document(id.toString())))
                    val sKey = FirestoreMappers.loanScanKey(id)
                    if (sKey in knownRemoteIds["scans"].orEmpty()) {
                        ops.add(BatchWriteOp.Delete(subCollection(db, "scans").document(sKey)))
                        knownRemoteIds["scans"]?.remove(sKey)
                    }
                    knownRemoteIds["loans"]?.remove(id.toString())
                }
                deletedRepaymentIds.forEach { id ->
                    ops.add(BatchWriteOp.Delete(subCollection(db, "loan_repayments").document(id.toString())))
                    knownRemoteIds["loan_repayments"]?.remove(id.toString())
                }
                deletedContributionIds.forEach { id ->
                    ops.add(BatchWriteOp.Delete(subCollection(db, "contributions").document(id.toString())))
                    knownRemoteIds["contributions"]?.remove(id.toString())
                }
                deletedTransactionIds.forEach { id ->
                    ops.add(BatchWriteOp.Delete(subCollection(db, "transactions").document(id.toString())))
                    knownRemoteIds["transactions"]?.remove(id.toString())
                }
                deletedScanKeys.forEach { key ->
                    ops.add(BatchWriteOp.Delete(subCollection(db, "scans").document(key)))
                    knownRemoteIds["scans"]?.remove(key)
                }

                // Also detect any deleted rows compared to knownRemoteIds
                val localMemberIds = localDb.memberDao().getAllMembers().first().map { it.id.toString() }.toSet()
                knownRemoteIds["members"]?.filter { it !in localMemberIds }?.forEach { staleId ->
                    ops.add(BatchWriteOp.Delete(subCollection(db, "members").document(staleId)))
                }
                val localRateIds = localDb.contributionRateDao().getAllRates().first().map { it.id.toString() }.toSet()
                knownRemoteIds["contribution_rates"]?.filter { it !in localRateIds }?.forEach { staleId ->
                    ops.add(BatchWriteOp.Delete(subCollection(db, "contribution_rates").document(staleId)))
                }
                val localLoanIds = localDb.loanDao().getAllLoans().first().map { it.id.toString() }.toSet()
                knownRemoteIds["loans"]?.filter { it !in localLoanIds }?.forEach { staleId ->
                    ops.add(BatchWriteOp.Delete(subCollection(db, "loans").document(staleId)))
                }
                val localRepIds = localDb.loanRepaymentDao().getAllRepayments().first().map { it.id.toString() }.toSet()
                knownRemoteIds["loan_repayments"]?.filter { it !in localRepIds }?.forEach { staleId ->
                    ops.add(BatchWriteOp.Delete(subCollection(db, "loan_repayments").document(staleId)))
                }
                val localContribIds = localDb.contributionDao().getAllContributions().first().map { it.id.toString() }.toSet()
                knownRemoteIds["contributions"]?.filter { it !in localContribIds }?.forEach { staleId ->
                    ops.add(BatchWriteOp.Delete(subCollection(db, "contributions").document(staleId)))
                }
                val localTxIds = localDb.transactionDao().getAllTransactions().first().map { it.id.toString() }.toSet()
                knownRemoteIds["transactions"]?.filter { it !in localTxIds }?.forEach { staleId ->
                    ops.add(BatchWriteOp.Delete(subCollection(db, "transactions").document(staleId)))
                }

                collectAllLocalWrites(
                    db = db,
                    emailLower = emailLower,
                    authorizedEmails = authEmails,
                    isInitialSeed = false,
                    isSuperAdmin = user.isSuperAdmin,
                    outOps = ops
                )
                val committedOnServer = commitChunked(db, ops)
                if (committedOnServer) {
                    setPendingOfflineSync(false)
                    _syncStatus.value = CloudSyncStatus.Synced()
                } else {
                    setPendingOfflineSync(true)
                    _syncStatus.value = CloudSyncStatus.Offline(OFFLINE_QUEUED_MESSAGE)
                }
                Result.success(Unit)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, fundRef(db).path)
            _syncStatus.value = if (!isNetworkConnected()) {
                setPendingOfflineSync(true)
                CloudSyncStatus.Offline(OFFLINE_QUEUED_MESSAGE)
            } else {
                CloudSyncStatus.Error(e.localizedMessage ?: "Failed to sync changes")
            }
            Result.failure(e)
        }
    }

    private suspend fun collectAllLocalWrites(
        db: FirebaseFirestore,
        emailLower: String,
        authorizedEmails: List<String>,
        isInitialSeed: Boolean,
        isSuperAdmin: Boolean,
        outOps: MutableList<BatchWriteOp>
    ) {
        val knownMembers = if (isInitialSeed) emptySet() else knownRemoteIds["members"].orEmpty()
        val knownRates = if (isInitialSeed) emptySet() else knownRemoteIds["contribution_rates"].orEmpty()
        val knownContribs = if (isInitialSeed) emptySet() else knownRemoteIds["contributions"].orEmpty()
        val knownLoans = if (isInitialSeed) emptySet() else knownRemoteIds["loans"].orEmpty()
        val knownReps = if (isInitialSeed) emptySet() else knownRemoteIds["loan_repayments"].orEmpty()
        val knownTxs = if (isInitialSeed) emptySet() else knownRemoteIds["transactions"].orEmpty()
        val knownScans = if (isInitialSeed) emptySet() else knownRemoteIds["scans"].orEmpty()

        val members = localDb.memberDao().getAllMembers().first()
        members.forEach { member ->
            val docId = member.id.toString()
            val scanKey = FirestoreMappers.memberScanKey(member.id)
            val scanPayload = DocumentStorageHelper.compressFileForCloudSync(member.documentScanUri)
            val hasScan = scanPayload != null
            val ref = subCollection(db, "members").document(docId)
            val op = if (docId in knownMembers) {
                BatchWriteOp.Update(
                    ref,
                    FirestoreMappers.memberToUpdateMap(
                        member,
                        hasScan = hasScan,
                        scanKey = if (hasScan) scanKey else null,
                        authorizedEmails = authorizedEmails,
                        updatedByEmail = emailLower,
                        includeAuthorizedEmails = isSuperAdmin
                    )
                )
            } else {
                BatchWriteOp.Set(
                    ref,
                    FirestoreMappers.memberToCreateMap(
                        member,
                        hasScan = hasScan,
                        scanKey = if (hasScan) scanKey else null,
                        authorizedEmails = authorizedEmails,
                        updatedByEmail = emailLower
                    )
                )
            }
            outOps.add(op)
            if (scanPayload != null && scanPayload.jpegBase64.length <= FirestoreConstants.MAX_SCAN_BASE64_LENGTH) {
                val scanRef = subCollection(db, "scans").document(scanKey)
                outOps.add(
                    if (scanKey in knownScans) {
                        BatchWriteOp.Update(
                            scanRef,
                            FirestoreMappers.scanToUpdateMap(
                                entityType = "member",
                                entityId = member.id,
                                fileName = scanPayload.fileName,
                                jpegBase64 = scanPayload.jpegBase64,
                                byteSize = scanPayload.byteSize,
                                authorizedEmails = authorizedEmails,
                                updatedByEmail = emailLower,
                                includeAuthorizedEmails = isSuperAdmin
                            )
                        )
                    } else {
                        BatchWriteOp.Set(
                            scanRef,
                            FirestoreMappers.scanToCreateMap(
                                scanKey = scanKey,
                                entityType = "member",
                                entityId = member.id,
                                fileName = scanPayload.fileName,
                                jpegBase64 = scanPayload.jpegBase64,
                                byteSize = scanPayload.byteSize,
                                authorizedEmails = authorizedEmails,
                                updatedByEmail = emailLower
                            )
                        )
                    }
                )
            } else if (scanKey in knownScans) {
                outOps.add(BatchWriteOp.Delete(subCollection(db, "scans").document(scanKey)))
            }
        }

        localDb.contributionRateDao().getAllRates().first().forEach { rate ->
            val docId = rate.id.toString()
            val ref = subCollection(db, "contribution_rates").document(docId)
            outOps.add(
                if (docId in knownRates) {
                    BatchWriteOp.Update(ref, FirestoreMappers.rateToUpdateMap(rate, authorizedEmails, emailLower, includeAuthorizedEmails = isSuperAdmin))
                } else {
                    BatchWriteOp.Set(ref, FirestoreMappers.rateToCreateMap(rate, authorizedEmails, emailLower))
                }
            )
        }

        localDb.contributionDao().getAllContributions().first().forEach { contrib ->
            val docId = contrib.id.toString()
            val ref = subCollection(db, "contributions").document(docId)
            outOps.add(
                if (docId in knownContribs) {
                    BatchWriteOp.Update(ref, FirestoreMappers.contributionToUpdateMap(contrib, authorizedEmails, emailLower, includeAuthorizedEmails = isSuperAdmin))
                } else {
                    BatchWriteOp.Set(ref, FirestoreMappers.contributionToCreateMap(contrib, authorizedEmails, emailLower))
                }
            )
        }

        localDb.loanDao().getAllLoans().first().forEach { loan ->
            val docId = loan.id.toString()
            val scanKey = FirestoreMappers.loanScanKey(loan.id)
            val scanPayload = DocumentStorageHelper.compressFileForCloudSync(loan.documentScanUri)
            val hasScan = scanPayload != null
            val ref = subCollection(db, "loans").document(docId)
            outOps.add(
                if (docId in knownLoans) {
                    BatchWriteOp.Update(
                        ref,
                        FirestoreMappers.loanToUpdateMap(
                            loan,
                            hasScan = hasScan,
                            scanKey = if (hasScan) scanKey else null,
                            authorizedEmails = authorizedEmails,
                            updatedByEmail = emailLower,
                            includeAuthorizedEmails = isSuperAdmin
                        )
                    )
                } else {
                    BatchWriteOp.Set(
                        ref,
                        FirestoreMappers.loanToCreateMap(
                            loan,
                            hasScan = hasScan,
                            scanKey = if (hasScan) scanKey else null,
                            authorizedEmails = authorizedEmails,
                            updatedByEmail = emailLower
                        )
                    )
                }
            )
            if (scanPayload != null && scanPayload.jpegBase64.length <= FirestoreConstants.MAX_SCAN_BASE64_LENGTH) {
                val scanRef = subCollection(db, "scans").document(scanKey)
                outOps.add(
                    if (scanKey in knownScans) {
                        BatchWriteOp.Update(
                            scanRef,
                            FirestoreMappers.scanToUpdateMap(
                                entityType = "loan",
                                entityId = loan.id,
                                fileName = scanPayload.fileName,
                                jpegBase64 = scanPayload.jpegBase64,
                                byteSize = scanPayload.byteSize,
                                authorizedEmails = authorizedEmails,
                                updatedByEmail = emailLower,
                                includeAuthorizedEmails = isSuperAdmin
                            )
                        )
                    } else {
                        BatchWriteOp.Set(
                            scanRef,
                            FirestoreMappers.scanToCreateMap(
                                scanKey = scanKey,
                                entityType = "loan",
                                entityId = loan.id,
                                fileName = scanPayload.fileName,
                                jpegBase64 = scanPayload.jpegBase64,
                                byteSize = scanPayload.byteSize,
                                authorizedEmails = authorizedEmails,
                                updatedByEmail = emailLower
                            )
                        )
                    }
                )
            } else if (scanKey in knownScans) {
                outOps.add(BatchWriteOp.Delete(subCollection(db, "scans").document(scanKey)))
            }
        }

        localDb.loanRepaymentDao().getAllRepayments().first().forEach { rep ->
            val docId = rep.id.toString()
            val ref = subCollection(db, "loan_repayments").document(docId)
            outOps.add(
                if (docId in knownReps) {
                    BatchWriteOp.Update(ref, FirestoreMappers.repaymentToUpdateMap(rep, authorizedEmails, emailLower, includeAuthorizedEmails = isSuperAdmin))
                } else {
                    BatchWriteOp.Set(ref, FirestoreMappers.repaymentToCreateMap(rep, authorizedEmails, emailLower))
                }
            )
        }

        localDb.transactionDao().getAllTransactions().first().forEach { tx ->
            val docId = tx.id.toString()
            val ref = subCollection(db, "transactions").document(docId)
            outOps.add(
                if (docId in knownTxs) {
                    BatchWriteOp.Update(ref, FirestoreMappers.transactionToUpdateMap(tx, authorizedEmails, emailLower, includeAuthorizedEmails = isSuperAdmin))
                } else {
                    BatchWriteOp.Set(ref, FirestoreMappers.transactionToCreateMap(tx, authorizedEmails, emailLower))
                }
            )
        }
    }

    suspend fun propagateAuthorizedEmailsAcrossFund(): Result<Unit> {
        val db = firestore ?: return Result.success(Unit)
        val user = activeAuthorizedUser ?: return Result.failure(IllegalStateException("Not authenticated"))
        if (!user.isSuperAdmin) {
            return Result.failure(SecurityException("Only Super Admin can update authorized committee admins."))
        }
        val emailLower = user.email.trim().lowercase()
        val updatedEmails = authRepository.fetchActiveCoAdminEmails()
            .getOrElse { return Result.failure(it) }
        cachedAuthorizedEmails = updatedEmails

        return try {
            syncMutex.withLock {
                val ops = mutableListOf<BatchWriteOp>()
                val fundDoc = fundRef(db).get().await()
                if (fundDoc.exists()) {
                    ops.add(
                        BatchWriteOp.Update(
                            fundRef(db),
                            mapOf(
                                "authorizedEmails" to updatedEmails,
                                "updatedByEmail" to emailLower,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    )
                }
                val tDoc = treasuryRef(db).get().await()
                if (tDoc.exists()) {
                    ops.add(
                        BatchWriteOp.Update(
                            treasuryRef(db),
                            mapOf(
                                "authorizedEmails" to updatedEmails,
                                "updatedByEmail" to emailLower,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    )
                }

                val collections = listOf(
                    "members",
                    "contribution_rates",
                    "contributions",
                    "loans",
                    "loan_repayments",
                    "transactions",
                    "scans"
                )
                for (colName in collections) {
                    val docs = subCollection(db, colName).get().await().documents
                    for (doc in docs) {
                        ops.add(
                            BatchWriteOp.Update(
                                doc.reference,
                                mapOf(
                                    "authorizedEmails" to updatedEmails,
                                    "updatedByEmail" to emailLower,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        )
                    }
                }
                commitChunked(db, ops)
                Result.success(Unit)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, fundRef(db).path)
            Result.failure(e)
        }
    }

    suspend fun wipeCloudWorkspace(): Result<Unit> {
        val db = firestore ?: return Result.success(Unit)
        val user = activeAuthorizedUser
        if (user == null || !user.isSuperAdmin) {
            return Result.failure(SecurityException("Only Super Admin ${FirestoreConstants.SUPER_ADMIN_EMAIL} can wipe cloud committee data."))
        }
        if (!migrationGateApproved) {
            return Result.success(Unit)
        }
        return try {
            syncMutex.withLock {
                val ops = mutableListOf<BatchWriteOp>()
                val collections = listOf(
                    "loan_repayments",
                    "loans",
                    "contributions",
                    "members",
                    "contribution_rates",
                    "transactions",
                    "scans"
                )
                for (colName in collections) {
                    val docs = subCollection(db, colName).get().await().documents
                    for (doc in docs) {
                        ops.add(BatchWriteOp.Delete(doc.reference))
                    }
                }
                if (treasuryRef(db).get().await().exists()) {
                    ops.add(BatchWriteOp.Delete(treasuryRef(db)))
                }
                if (fundRef(db).get().await().exists()) {
                    ops.add(BatchWriteOp.Delete(fundRef(db)))
                }
                commitChunked(db, ops)
                knownRemoteIds.clear()
                Result.success(Unit)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, fundRef(db).path)
            Result.failure(e)
        }
    }

    private suspend fun commitChunked(db: FirebaseFirestore, ops: List<BatchWriteOp>): Boolean {
        if (ops.isEmpty()) return isNetworkConnected()
        var allCommittedOnServer = true
        ops.chunked(FirestoreConstants.MAX_BATCH_WRITES).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { op ->
                when (op) {
                    is BatchWriteOp.Set -> batch.set(op.ref, op.data)
                    is BatchWriteOp.Update -> batch.update(op.ref, op.data)
                    is BatchWriteOp.Delete -> batch.delete(op.ref)
                }
            }
            if (isNetworkConnected()) {
                // Allow quick offline return if network stalls, Firestore SDK keeps write queued locally
                val completed = withTimeoutOrNull(8_000L) {
                    batch.commit().await()
                    true
                } ?: false
                if (!completed) {
                    allCommittedOnServer = false
                }
            } else {
                batch.commit()
                allCommittedOnServer = false
            }
        }
        return allCommittedOnServer
    }

    private fun unwrapFirestoreError(error: Throwable): Throwable {
        return generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull() ?: error
    }

    private sealed class BatchWriteOp {
        data class Set(val ref: DocumentReference, val data: Map<String, Any>) : BatchWriteOp()
        data class Update(val ref: DocumentReference, val data: Map<String, Any>) : BatchWriteOp()
        data class Delete(val ref: DocumentReference) : BatchWriteOp()
    }

    private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    companion object {
        internal const val PREFS_NAME = "amanah_prefs"
        internal const val KEY_PENDING_OFFLINE_SYNC = "has_pending_offline_sync"
        internal const val OFFLINE_QUEUED_MESSAGE = "Offline — local changes queued to sync"

        internal fun canApplyRemoteSnapshot(
            remoteIsFromCache: Boolean,
            remoteHasPendingWrites: Boolean,
            hasPendingOfflineSync: Boolean,
            networkConnected: Boolean
        ): Boolean {
            return networkConnected &&
                !remoteIsFromCache &&
                !remoteHasPendingWrites &&
                !hasPendingOfflineSync
        }

        internal fun canClearLocalOnEmptyRemote(
            remoteIsFromCache: Boolean,
            remoteHasPendingWrites: Boolean,
            hasPendingOfflineSync: Boolean,
            networkConnected: Boolean,
            isSuperAdmin: Boolean
        ): Boolean {
            if (isSuperAdmin) return false
            return canApplyRemoteSnapshot(
                remoteIsFromCache = remoteIsFromCache,
                remoteHasPendingWrites = remoteHasPendingWrites,
                hasPendingOfflineSync = hasPendingOfflineSync,
                networkConnected = networkConnected
            )
        }
    }
}
