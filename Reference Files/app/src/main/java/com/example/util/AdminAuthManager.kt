package com.example.util

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AdminAuthManager(private val prefs: SharedPreferences) {

    private val _isAuthenticated = MutableStateFlow(false)
    val isAuthenticated: StateFlow<Boolean> = _isAuthenticated.asStateFlow()

    private val _isCredentialsConfigured = MutableStateFlow(prefs.getBoolean(KEY_CREDENTIALS_SET, false))
    val isCredentialsConfigured: StateFlow<Boolean> = _isCredentialsConfigured.asStateFlow()

    private val _failedAttempts = MutableStateFlow(prefs.getInt(KEY_FAILED_ATTEMPTS, 0))
    val failedAttempts: StateFlow<Int> = _failedAttempts.asStateFlow()

    private val _lockoutUntil = MutableStateFlow(prefs.getLong(KEY_LOCKOUT_UNTIL, 0L))
    val lockoutUntil: StateFlow<Long> = _lockoutUntil.asStateFlow()

    private val _pendingRecoveryCode = MutableStateFlow<String?>(null)
    val pendingRecoveryCode: StateFlow<String?> = _pendingRecoveryCode.asStateFlow()

    private val _quickPinEnabled = MutableStateFlow(prefs.getBoolean(KEY_QUICK_PIN_ENABLED, false))
    val quickPinEnabled: StateFlow<Boolean> = _quickPinEnabled.asStateFlow()

    private val _isQuickPinUnlocked = MutableStateFlow(!prefs.getBoolean(KEY_QUICK_PIN_ENABLED, false))
    val isQuickPinUnlocked: StateFlow<Boolean> = _isQuickPinUnlocked.asStateFlow()

    fun hasPinConfigured(): Boolean = !prefs.getString(KEY_PIN_HASH, null).isNullOrBlank()

    fun isCurrentlyLockedOut(now: Long = System.currentTimeMillis()): Boolean {
        return now < _lockoutUntil.value
    }

    fun getRemainingLockoutSeconds(now: Long = System.currentTimeMillis()): Int {
        val diff = _lockoutUntil.value - now
        return if (diff > 0) ((diff + 999) / 1000).toInt() else 0
    }

    private fun getLegacySaltOrNull(): String? = prefs.getString(KEY_LEGACY_SALT, null)

    private fun handleFailedAttempt(now: Long = System.currentTimeMillis()) {
        val current = _failedAttempts.value + 1
        _failedAttempts.value = current
        prefs.edit().putInt(KEY_FAILED_ATTEMPTS, current).apply()

        if (current >= MAX_ATTEMPTS) {
            val lockUntil = now + LOCKOUT_DURATION_MS
            _lockoutUntil.value = lockUntil
            prefs.edit().putLong(KEY_LOCKOUT_UNTIL, lockUntil).apply()
        }
    }

    private fun handleSuccessfulAuth() {
        _failedAttempts.value = 0
        _lockoutUntil.value = 0L
        prefs.edit()
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL, 0L)
            .apply()
        _isAuthenticated.value = true
    }

    private fun ensureRecoveryCodeExistsForExistingInstall(): String? {
        val existingRecoveryHash = prefs.getString(KEY_RECOVERY_HASH, null)
        val isConfirmed = prefs.getBoolean(KEY_RECOVERY_CONFIRMED, false)
        return if (existingRecoveryHash.isNullOrBlank() || !isConfirmed) {
            val code = SecurityCryptoHelper.generateRecoveryCode()
            val hash = SecurityCryptoHelper.hashPbkdf2(code)
            prefs.edit()
                .putString(KEY_RECOVERY_HASH, hash)
                .putBoolean(KEY_RECOVERY_CONFIRMED, false)
                .apply()
            _pendingRecoveryCode.value = code
            code
        } else {
            null
        }
    }

    fun setupInitialCredentials(email: String, pass: String, pin: String): Result<String> {
        val trimmedEmail = email.trim()
        val trimmedPass = pass.trim()
        val trimmedPin = pin.trim()

        if (trimmedEmail.isEmpty() || !trimmedEmail.contains("@")) {
            return Result.failure(IllegalArgumentException("Please enter a valid administrator email."))
        }
        if (trimmedPass.length < 4) {
            return Result.failure(IllegalArgumentException("Password must be at least 4 characters."))
        }
        if (trimmedPin.length != 4 || !trimmedPin.all { it.isDigit() }) {
            return Result.failure(IllegalArgumentException("PIN must be exactly 4 digits."))
        }

        val passHash = SecurityCryptoHelper.hashPbkdf2(trimmedPass)
        val pinHash = SecurityCryptoHelper.hashPbkdf2(trimmedPin)
        val recoveryCode = SecurityCryptoHelper.generateRecoveryCode()
        val recoveryHash = SecurityCryptoHelper.hashPbkdf2(recoveryCode)

        prefs.edit()
            .putString(KEY_EMAIL, trimmedEmail)
            .putString(KEY_PASSWORD_HASH, passHash)
            .putString(KEY_PIN_HASH, pinHash)
            .putString(KEY_RECOVERY_HASH, recoveryHash)
            .putBoolean(KEY_RECOVERY_CONFIRMED, false)
            .putBoolean(KEY_CREDENTIALS_SET, true)
            .apply()

        _isCredentialsConfigured.value = true
        _pendingRecoveryCode.value = recoveryCode
        handleSuccessfulAuth()
        return Result.success(recoveryCode)
    }

    fun unlockWithPin(pin: String): Result<Unit> {
        if (isCurrentlyLockedOut()) {
            return Result.failure(IllegalStateException("Locked out. Please wait ${getRemainingLockoutSeconds()}s."))
        }

        val savedPinHash = prefs.getString(KEY_PIN_HASH, null)
        val (matched, needsUpgrade) = SecurityCryptoHelper.verifySecret(
            input = pin,
            storedHash = savedPinHash,
            legacySalt = getLegacySaltOrNull()
        )

        return if (matched) {
            if (needsUpgrade) {
                prefs.edit()
                    .putString(KEY_PIN_HASH, SecurityCryptoHelper.hashPbkdf2(pin))
                    .apply()
            }
            ensureRecoveryCodeExistsForExistingInstall()
            handleSuccessfulAuth()
            Result.success(Unit)
        } else {
            handleFailedAttempt()
            val remaining = (MAX_ATTEMPTS - _failedAttempts.value).coerceAtLeast(0)
            if (remaining == 0) {
                Result.failure(IllegalStateException("Incorrect PIN. Account locked for 60 seconds."))
            } else {
                Result.failure(IllegalArgumentException("Incorrect PIN. $remaining attempt(s) remaining."))
            }
        }
    }

    fun loginWithEmailPassword(email: String, pass: String): Result<Unit> {
        if (isCurrentlyLockedOut()) {
            return Result.failure(IllegalStateException("Locked out. Please wait ${getRemainingLockoutSeconds()}s."))
        }

        val savedEmail = prefs.getString(KEY_EMAIL, "") ?: ""
        val savedPassHash = prefs.getString(KEY_PASSWORD_HASH, null)
        val (matched, needsUpgrade) = SecurityCryptoHelper.verifySecret(
            input = pass,
            storedHash = savedPassHash,
            legacySalt = getLegacySaltOrNull()
        )

        return if (email.trim().equals(savedEmail, ignoreCase = true) && matched) {
            if (needsUpgrade) {
                prefs.edit()
                    .putString(KEY_PASSWORD_HASH, SecurityCryptoHelper.hashPbkdf2(pass))
                    .apply()
            }
            ensureRecoveryCodeExistsForExistingInstall()
            handleSuccessfulAuth()
            Result.success(Unit)
        } else {
            handleFailedAttempt()
            val remaining = (MAX_ATTEMPTS - _failedAttempts.value).coerceAtLeast(0)
            if (remaining == 0) {
                Result.failure(IllegalStateException("Invalid credentials. Account locked for 60 seconds."))
            } else {
                Result.failure(IllegalArgumentException("Invalid email or password. $remaining attempt(s) remaining."))
            }
        }
    }

    fun verifyPinWithResult(pin: String): Result<Unit> {
        if (isCurrentlyLockedOut()) {
            return Result.failure(IllegalStateException("Locked out. Please wait ${getRemainingLockoutSeconds()}s."))
        }

        val savedPinHash = prefs.getString(KEY_PIN_HASH, null)
        val (matched, needsUpgrade) = SecurityCryptoHelper.verifySecret(
            input = pin.trim(),
            storedHash = savedPinHash,
            legacySalt = getLegacySaltOrNull()
        )
        return if (matched) {
            val editor = prefs.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_UNTIL, 0L)
            if (needsUpgrade) {
                editor.putString(KEY_PIN_HASH, SecurityCryptoHelper.hashPbkdf2(pin.trim()))
            }
            editor.apply()
            _failedAttempts.value = 0
            _lockoutUntil.value = 0L
            Result.success(Unit)
        } else {
            handleFailedAttempt()
            val remaining = (MAX_ATTEMPTS - _failedAttempts.value).coerceAtLeast(0)
            if (remaining == 0) {
                Result.failure(IllegalStateException("Incorrect PIN. Account locked for 60 seconds."))
            } else {
                Result.failure(IllegalArgumentException("Incorrect PIN. $remaining attempt(s) remaining."))
            }
        }
    }

    fun verifyPin(pin: String): Boolean = verifyPinWithResult(pin).isSuccess

    fun changePinWithCurrentPin(currentPin: String, newPin: String): Result<Unit> {
        val pinCheck = verifyPinWithResult(currentPin)
        if (pinCheck.isFailure) {
            return pinCheck
        }
        val trimmedPin = newPin.trim()
        if (trimmedPin.length != 4 || !trimmedPin.all { it.isDigit() }) {
            return Result.failure(IllegalArgumentException("New PIN must be exactly 4 digits."))
        }
        prefs.edit()
            .putString(KEY_PIN_HASH, SecurityCryptoHelper.hashPbkdf2(trimmedPin))
            .apply()
        return Result.success(Unit)
    }

    fun changePasswordWithCurrentPin(currentPin: String, newPassword: String, newEmail: String? = null): Result<Unit> {
        val pinCheck = verifyPinWithResult(currentPin)
        if (pinCheck.isFailure) {
            return pinCheck
        }
        val trimmedPass = newPassword.trim()
        if (trimmedPass.length < 4) {
            return Result.failure(IllegalArgumentException("New password must be at least 4 characters."))
        }
        val editor = prefs.edit()
            .putString(KEY_PASSWORD_HASH, SecurityCryptoHelper.hashPbkdf2(trimmedPass))
        if (!newEmail.isNullOrBlank()) {
            if (!newEmail.contains("@")) {
                return Result.failure(IllegalArgumentException("Invalid email format."))
            }
            editor.putString(KEY_EMAIL, newEmail.trim())
        }
        editor.apply()
        return Result.success(Unit)
    }

    fun regenerateRecoveryCodeWithPin(currentPin: String): Result<String> {
        val pinCheck = verifyPinWithResult(currentPin)
        if (pinCheck.isFailure) {
            return Result.failure(pinCheck.exceptionOrNull()!!)
        }
        val code = SecurityCryptoHelper.generateRecoveryCode()
        val hash = SecurityCryptoHelper.hashPbkdf2(code)
        prefs.edit()
            .putString(KEY_RECOVERY_HASH, hash)
            .putBoolean(KEY_RECOVERY_CONFIRMED, false)
            .apply()
        return Result.success(code)
    }

    fun resetCredentialsWithRecoveryCode(
        recoveryCodeInput: String,
        newPin: String,
        newPassword: String
    ): Result<String> {
        if (isCurrentlyLockedOut()) {
            return Result.failure(IllegalStateException("Locked out. Please wait ${getRemainingLockoutSeconds()}s."))
        }

        val savedRecoveryHash = prefs.getString(KEY_RECOVERY_HASH, null)
        val normalized = SecurityCryptoHelper.normalizeRecoveryCode(recoveryCodeInput)
        if (savedRecoveryHash.isNullOrBlank() || !SecurityCryptoHelper.verifyPbkdf2(normalized, savedRecoveryHash)) {
            handleFailedAttempt()
            val remaining = (MAX_ATTEMPTS - _failedAttempts.value).coerceAtLeast(0)
            return if (remaining == 0) {
                Result.failure(IllegalStateException("Incorrect recovery code. Account locked for 60 seconds."))
            } else {
                Result.failure(IllegalArgumentException("Incorrect recovery code. $remaining attempt(s) remaining."))
            }
        }

        val trimmedPin = newPin.trim()
        val trimmedPass = newPassword.trim()
        if (trimmedPin.length != 4 || !trimmedPin.all { it.isDigit() }) {
            return Result.failure(IllegalArgumentException("New PIN must be exactly 4 digits."))
        }
        if (trimmedPass.length < 4) {
            return Result.failure(IllegalArgumentException("New password must be at least 4 characters."))
        }

        val newRecoveryCode = SecurityCryptoHelper.generateRecoveryCode()
        prefs.edit()
            .putString(KEY_PIN_HASH, SecurityCryptoHelper.hashPbkdf2(trimmedPin))
            .putString(KEY_PASSWORD_HASH, SecurityCryptoHelper.hashPbkdf2(trimmedPass))
            .putString(KEY_RECOVERY_HASH, SecurityCryptoHelper.hashPbkdf2(newRecoveryCode))
            .putBoolean(KEY_RECOVERY_CONFIRMED, false)
            .apply()

        _pendingRecoveryCode.value = newRecoveryCode
        handleSuccessfulAuth()
        return Result.success(newRecoveryCode)
    }

    fun confirmRecoveryCodeSaved() {
        prefs.edit().putBoolean(KEY_RECOVERY_CONFIRMED, true).apply()
        _pendingRecoveryCode.value = null
    }

    fun isRecoveryCodeConfirmed(): Boolean = prefs.getBoolean(KEY_RECOVERY_CONFIRMED, false)

    fun lockApp() {
        _isAuthenticated.value = false
        if (_quickPinEnabled.value) {
            _isQuickPinUnlocked.value = false
        }
    }

    fun enableQuickPin(pin: String): Result<Unit> {
        val trimmed = pin.trim()
        if (trimmed.length != 4 || !trimmed.all { it.isDigit() }) {
            return Result.failure(IllegalArgumentException("Quick PIN must be exactly 4 digits."))
        }
        val hash = SecurityCryptoHelper.hashPbkdf2(trimmed)
        prefs.edit()
            .putString(KEY_PIN_HASH, hash)
            .putBoolean(KEY_QUICK_PIN_ENABLED, true)
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL, 0L)
            .apply()
        _failedAttempts.value = 0
        _lockoutUntil.value = 0L
        _quickPinEnabled.value = true
        _isQuickPinUnlocked.value = true
        return Result.success(Unit)
    }

    fun setQuickPinEnabled(enabled: Boolean): Result<Unit> {
        if (enabled && !hasPinConfigured()) {
            return Result.failure(IllegalStateException("Set a 4-digit PIN before enabling Quick PIN lock."))
        }
        prefs.edit().putBoolean(KEY_QUICK_PIN_ENABLED, enabled).apply()
        _quickPinEnabled.value = enabled
        _isQuickPinUnlocked.value = !enabled || _isQuickPinUnlocked.value
        return Result.success(Unit)
    }

    fun unlockQuickPin(pin: String): Result<Unit> {
        val check = verifyPinWithResult(pin)
        if (check.isSuccess) {
            _isQuickPinUnlocked.value = true
        }
        return check
    }

    fun lockQuickPin() {
        if (_quickPinEnabled.value) {
            _isQuickPinUnlocked.value = false
        }
    }

    fun resetQuickPinStateOnSignOut() {
        _isQuickPinUnlocked.value = !_quickPinEnabled.value
    }

    fun clearQuickPinAfterGoogleReauth() {
        prefs.edit()
            .remove(KEY_PIN_HASH)
            .putBoolean(KEY_QUICK_PIN_ENABLED, false)
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL, 0L)
            .apply()
        _failedAttempts.value = 0
        _lockoutUntil.value = 0L
        _quickPinEnabled.value = false
        _isQuickPinUnlocked.value = true
    }

    fun clearLoginCredentials() {
        prefs.edit()
            .remove(KEY_CREDENTIALS_SET)
            .remove(KEY_EMAIL)
            .remove(KEY_PASSWORD_HASH)
            .remove(KEY_PIN_HASH)
            .remove(KEY_RECOVERY_HASH)
            .remove(KEY_RECOVERY_CONFIRMED)
            .remove(KEY_LEGACY_SALT)
            .remove(KEY_FAILED_ATTEMPTS)
            .remove(KEY_LOCKOUT_UNTIL)
            .remove(KEY_QUICK_PIN_ENABLED)
            .apply()
        _failedAttempts.value = 0
        _lockoutUntil.value = 0L
        _pendingRecoveryCode.value = null
        _isCredentialsConfigured.value = false
        _isAuthenticated.value = false
        _quickPinEnabled.value = false
        _isQuickPinUnlocked.value = true
    }

    fun hasRecoveryCodeConfigured(): Boolean = !prefs.getString(KEY_RECOVERY_HASH, null).isNullOrBlank()

    companion object {
        const val KEY_CREDENTIALS_SET = "admin_credentials_set"
        const val KEY_EMAIL = "admin_email"
        const val KEY_PASSWORD_HASH = "admin_password_hash"
        const val KEY_PIN_HASH = "admin_pin_hash"
        const val KEY_RECOVERY_HASH = "admin_recovery_hash"
        const val KEY_RECOVERY_CONFIRMED = "admin_recovery_confirmed"
        const val KEY_LEGACY_SALT = "admin_salt"
        const val KEY_FAILED_ATTEMPTS = "admin_failed_attempts"
        const val KEY_LOCKOUT_UNTIL = "admin_lockout_until"
        const val KEY_QUICK_PIN_ENABLED = "admin_quick_pin_enabled"
        const val MAX_ATTEMPTS = 5
        const val LOCKOUT_DURATION_MS = 60_000L
    }
}
