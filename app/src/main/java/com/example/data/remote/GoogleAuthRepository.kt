package com.example.data.remote

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import com.example.R
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

sealed class CloudAuthState {
    data object Loading : CloudAuthState()
    data object SignedOut : CloudAuthState()
    data class CheckingAccess(
        val uid: String,
        val email: String,
        val displayName: String
    ) : CloudAuthState()
    data class Unauthorized(
        val uid: String,
        val email: String,
        val displayName: String,
        val reason: String
    ) : CloudAuthState()
    data class Authorized(
        val uid: String,
        val email: String,
        val displayName: String,
        val isSuperAdmin: Boolean
    ) : CloudAuthState()
}

class GoogleAuthRepository(
    private val context: Context,
    private val auth: FirebaseAuth?,
    private val firestore: FirebaseFirestore?
) {
    private val appContext = context.applicationContext

    fun isSuperAdminEmail(email: String?): Boolean =
        email?.trim()?.lowercase() == FirestoreConstants.SUPER_ADMIN_EMAIL

    fun observeAuthUser(): Flow<FirebaseUser?> {
        val firebaseAuth = auth ?: return flowOf(null)
        return callbackFlow {
            trySend(firebaseAuth.currentUser)
            val listener = FirebaseAuth.AuthStateListener { state ->
                trySend(state.currentUser)
            }
            firebaseAuth.addAuthStateListener(listener)
            awaitClose { firebaseAuth.removeAuthStateListener(listener) }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeCloudAuthState(): Flow<CloudAuthState> {
        return observeAuthUser().flatMapLatest { user ->
            if (user == null) {
                flowOf(CloudAuthState.SignedOut)
            } else {
                val emailLower = user.email?.trim()?.lowercase().orEmpty()
                val displayName = user.displayName?.trim().orEmpty().ifEmpty {
                    emailLower.substringBefore("@")
                }
                if (emailLower.isBlank() || !user.isEmailVerified) {
                    flowOf(
                        CloudAuthState.Unauthorized(
                            uid = user.uid,
                            email = emailLower.ifBlank { "Unknown" },
                            displayName = displayName,
                            reason = "Your Google account email is missing or unverified."
                        )
                    )
                } else {
                    flow {
                        emit(CloudAuthState.CheckingAccess(user.uid, emailLower, displayName))
                        upsertUserProfile(user.uid, emailLower, displayName)
                        if (isSuperAdminEmail(emailLower)) {
                            emit(
                                CloudAuthState.Authorized(
                                    uid = user.uid,
                                    email = emailLower,
                                    displayName = displayName,
                                    isSuperAdmin = true
                                )
                            )
                        } else {
                            val db = firestore
                            if (db == null) {
                                emit(
                                    CloudAuthState.Unauthorized(
                                        uid = user.uid,
                                        email = emailLower,
                                        displayName = displayName,
                                        reason = "Cloud database is unavailable on this device."
                                    )
                                )
                            } else {
                                val docPath = "admins/$emailLower"
                                emitAll(
                                    db.collection("admins").document(emailLower)
                                        .snapshots()
                                        .map { snapshot ->
                                            val entry = snapshot.toObject(
                                                AdminEntryFs::class.java,
                                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                                            )
                                            if (snapshot.exists() && entry != null && entry.active) {
                                                CloudAuthState.Authorized(
                                                    uid = user.uid,
                                                    email = emailLower,
                                                    displayName = displayName,
                                                    isSuperAdmin = false
                                                )
                                            } else {
                                                CloudAuthState.Unauthorized(
                                                    uid = user.uid,
                                                    email = emailLower,
                                                    displayName = displayName,
                                                    reason = "Access restricted. Only Super Admin ${FirestoreConstants.SUPER_ADMIN_EMAIL} or invited committee admins can access this ledger."
                                                )
                                            }
                                        }
                                        .catch { error ->
                                            val firestoreError = generateSequence(error) { it.cause }
                                                .filterIsInstance<FirebaseFirestoreException>()
                                                .firstOrNull()
                                            if (firestoreError == null && error is CancellationException) {
                                                throw error
                                            }
                                            val exceptionToLog = firestoreError ?: (error as? Exception)
                                            if (exceptionToLog != null && auth?.currentUser?.uid == user.uid) {
                                                handleFirestoreError(exceptionToLog, OperationType.GET, docPath)
                                            }
                                            emit(
                                                CloudAuthState.Unauthorized(
                                                    uid = user.uid,
                                                    email = emailLower,
                                                    displayName = displayName,
                                                    reason = firestoreError?.localizedMessage
                                                        ?: "Access restricted. Contact Super Admin ${FirestoreConstants.SUPER_ADMIN_EMAIL} for committee access."
                                                )
                                            )
                                        }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun upsertUserProfile(uid: String, emailLower: String, displayName: String) {
        val db = firestore ?: return
        val docRef = db.collection("users").document(uid)
        val docPath = docRef.path
        try {
            val safeName = displayName.trim().take(120)
            val snap = docRef.get().await()
            if (snap.exists()) {
                val updates = buildMap<String, Any> {
                    put("email", emailLower)
                    if (safeName.isNotEmpty()) put("displayName", safeName)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.update(updates).await()
            } else {
                val payload = buildMap<String, Any> {
                    put("uid", uid)
                    put("email", emailLower)
                    if (safeName.isNotEmpty()) put("displayName", safeName)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(payload).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
        }
    }

    private tailrec fun Context?.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    private fun resolveDefaultWebClientId(): String? {
        val resourceId = appContext.resources.getIdentifier(
            "default_web_client_id",
            "string",
            appContext.packageName
        )
        if (resourceId == 0) return null

        return runCatching { appContext.getString(resourceId) }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    fun attemptAutoSignIn(
        scope: CoroutineScope,
        onAuthSuccess: () -> Unit,
        onUnauthenticated: () -> Unit
    ) {
        val firebaseAuth = auth
        if (firebaseAuth == null) {
            onUnauthenticated()
            return
        }
        if (firebaseAuth.currentUser != null) {
            onAuthSuccess()
            return
        }
        val clientId = resolveDefaultWebClientId()
        if (clientId.isNullOrBlank()) {
            onUnauthenticated()
            return
        }
        val credentialManager = CredentialManager.create(appContext)
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        scope.launch {
            try {
                val result = credentialManager.getCredential(appContext, request)
                val cred = result.credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    firebaseAuth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                    onAuthSuccess()
                } else {
                    onUnauthenticated()
                }
            } catch (_: Exception) {
                onUnauthenticated()
            }
        }
    }

    fun signInWithGoogle(
        activityContext: Context,
        scope: CoroutineScope,
        onAuthSuccess: () -> Unit,
        onAuthError: (String) -> Unit,
        onAuthCancelled: () -> Unit
    ) {
        val firebaseAuth = auth
        if (firebaseAuth == null) {
            onAuthError("Firebase Authentication is not configured in this build. Download google-services.json from the new Firebase project and rebuild.")
            return
        }
        val clientId = resolveDefaultWebClientId()
        if (clientId.isNullOrBlank()) {
            onAuthError("Google Sign-In configuration missing: add genuine google-services.json (with Web OAuth client) in app/ and rebuild.")
            return
        }
        val activity = activityContext.findActivity()
        if (activity == null) {
            onAuthError("Google Sign-In requires an active screen context.")
            return
        }

        val credentialManager = CredentialManager.create(activity)
        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        scope.launch {
            try {
                val cred = credentialManager.getCredential(activity, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    firebaseAuth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                    onAuthSuccess()
                } else {
                    onAuthError("Unexpected credential type returned from Google.")
                }
            } catch (e: GetCredentialCancellationException) {
                Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
                onAuthCancelled()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Auth", "Google Sign-In failed", e)
                onAuthError(e.localizedMessage ?: "Google Sign-In failed.")
            }
        }
    }

    suspend fun signOut(beforeSignOutCleanup: suspend () -> Unit = {}) {
        withContext(NonCancellable) {
            runCatching { beforeSignOutCleanup() }
            val credentialManager = runCatching { CredentialManager.create(appContext) }.getOrNull()
            try {
                credentialManager?.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                auth?.signOut()
            }
        }
    }

    fun observeCoAdmins(): Flow<Result<List<AdminEntryFs>>> = flow {
        val db = firestore
        val uid = auth?.currentUser?.uid
        val email = auth?.currentUser?.email?.trim()?.lowercase()
        if (db == null || uid.isNullOrBlank() || !isSuperAdminEmail(email)) {
            emit(Result.success(emptyList()))
            return@flow
        }
        val path = "admins"
        emitAll(
            db.collection(path)
                .snapshots()
                .map { snapshot ->
                    val list = snapshot.toObjects(
                        AdminEntryFs::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.email }
                    Result.success(list)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) {
                        throw error
                    }
                    val ex = firestoreError ?: (error as? Exception) ?: RuntimeException(error.message)
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    emit(Result.failure(ex))
                }
        )
    }

    suspend fun fetchActiveCoAdminEmails(): Result<List<String>> {
        val db = firestore ?: return Result.failure(IllegalStateException("Firestore unavailable"))
        val path = "admins"
        return try {
            val snap = db.collection(path).get().await()
            val activeEmails = snap.toObjects(
                AdminEntryFs::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ).filter { it.active && it.email.isNotBlank() }
                .map { it.email.trim().lowercase() }
            Result.success(FirestoreMappers.normalizeAuthorizedEmails(activeEmails))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun addOrUpdateCoAdmin(emailInput: String, displayNameInput: String): Result<Unit> {
        val currentEmail = auth?.currentUser?.email?.trim()?.lowercase()
        if (!isSuperAdminEmail(currentEmail)) {
            return Result.failure(SecurityException("Only Super Admin ${FirestoreConstants.SUPER_ADMIN_EMAIL} can manage committee admins."))
        }
        val normalizedEmail = emailInput.trim().lowercase()
        if (!EMAIL_REGEX.matches(normalizedEmail)) {
            return Result.failure(IllegalArgumentException("Enter a valid Gmail / Google email address."))
        }
        if (normalizedEmail == FirestoreConstants.SUPER_ADMIN_EMAIL) {
            return Result.failure(IllegalArgumentException("${FirestoreConstants.SUPER_ADMIN_EMAIL} is already the permanent Super Admin."))
        }
        val db = firestore ?: return Result.failure(IllegalStateException("Firestore is not initialized."))
        val safeName = displayNameInput.trim().take(100).ifEmpty { normalizedEmail.substringBefore("@") }
        val docRef = db.collection("admins").document(normalizedEmail)
        val docPath = docRef.path
        return try {
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "displayName" to safeName,
                        "role" to "admin",
                        "active" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "email" to normalizedEmail,
                        "displayName" to safeName,
                        "role" to "admin",
                        "active" to true,
                        "addedByEmail" to FirestoreConstants.SUPER_ADMIN_EMAIL,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun setCoAdminActive(emailInput: String, active: Boolean): Result<Unit> {
        val currentEmail = auth?.currentUser?.email?.trim()?.lowercase()
        if (!isSuperAdminEmail(currentEmail)) {
            return Result.failure(SecurityException("Only Super Admin can change admin access."))
        }
        val normalizedEmail = emailInput.trim().lowercase()
        if (!EMAIL_REGEX.matches(normalizedEmail) || normalizedEmail == FirestoreConstants.SUPER_ADMIN_EMAIL) {
            return Result.failure(IllegalArgumentException("Invalid co-admin email."))
        }
        val db = firestore ?: return Result.failure(IllegalStateException("Firestore unavailable"))
        val docRef = db.collection("admins").document(normalizedEmail)
        return try {
            docRef.update(
                mapOf(
                    "active" to active,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun removeCoAdmin(emailInput: String): Result<Unit> {
        val currentEmail = auth?.currentUser?.email?.trim()?.lowercase()
        if (!isSuperAdminEmail(currentEmail)) {
            return Result.failure(SecurityException("Only Super Admin can remove committee admins."))
        }
        val normalizedEmail = emailInput.trim().lowercase()
        if (!EMAIL_REGEX.matches(normalizedEmail) || normalizedEmail == FirestoreConstants.SUPER_ADMIN_EMAIL) {
            return Result.failure(IllegalArgumentException("Invalid co-admin email."))
        }
        val db = firestore ?: return Result.failure(IllegalStateException("Firestore unavailable"))
        val docRef = db.collection("admins").document(normalizedEmail)
        return try {
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            Result.failure(e)
        }
    }

    companion object {
        private val EMAIL_REGEX = Regex("^[a-z0-9._%+\\-]+@[a-z0-9.\\-]+\\.[a-z]{2,}$")
    }
}
