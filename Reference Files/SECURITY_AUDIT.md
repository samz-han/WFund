# Amanah Circle — Security Audit (Phase 1 & Phase 7 Baseline)

**Audit Date:** 2026-12-10  
**Scope:** Static security review of `firestore.rules`, Firebase Auth, Google Sign-In, Google Drive OAuth, local persistence, backup/restore, and logging.

---

## Executive Summary

The existing codebase implements strong baseline security controls in Firestore rules (default-deny, verified email requirement, strict field allowlists, server timestamp checks, and immutable audit fields) and local authentication (PBKDF2-HMAC-SHA256 + 5-attempt/60s lockout). However, **7 security findings** were identified that must be addressed or verified during ownership transfer to `wfund66@gmail.com`.

---

## Findings & Severity Matrix

### [HIGH-1] Co-Admins Can Alter `authorizedEmails` on Subcollection Documents
- **Where:** `firestore.rules` lines 388–396 (`members`), 411–420 (`contribution_rates`), 434–443 (`contributions`), 457–466 (`loans`), 480–489 (`loan_repayments`), 503–512 (`transactions`), 526–535 (`scans`).
- **Detail:** Unlike `match /funds/{fundId}` (line 350: `(isSuperAdmin() || !incoming().diff(existing()).affectedKeys().hasAny(['authorizedEmails']))`), subcollection `create` and `update` rules allow any `isAuthorizedAdmin()` (including Co-Admins) to write any list to `authorizedEmails` as long as `isValidAuthorizedEmails()` passes (contains Super Admin email and size <= 25).
  - Additionally, `isValidAuthorizedEmails()` only validates that element `[0]` is a string `<= 128` chars, not all elements.
  - Because `FirestoreSyncRepository` queries subcollections with `.whereArrayContains("authorizedEmails", emailLower)`, a buggy or malicious Co-Admin client (or one with a stale `cachedAuthorizedEmails`) could remove another active Co-Admin from `authorizedEmails` on specific records, hiding those records from that Co-Admin.
- **Remediation:**
  1. Tighten `isValidAuthorizedEmails` or restrict `authorizedEmails` updates on subcollections (`isSuperAdmin() || incoming().authorizedEmails == existing().authorizedEmails` on update, and on create require `incoming().authorizedEmails == get(/databases/$(database)/documents/funds/$(fundId)).data.authorizedEmails` or Super Admin).
  2. Keep `FirestoreSyncRepository` refreshing `cachedAuthorizedEmails` from `funds/main_committee` metadata on snapshot updates for Co-Admins.

### [HIGH-2] Hardcoded Old Super Admin & Project Credentials Must Be Replaced Atomically
- **Where:** `firestore.rules`, `FirestoreModels.kt`, `SettingsSheet.kt`, `app/google-services.json`, `firebase-applet-config.json`, `firebase_applet_config.xml`, `firebase.json`.
- **Detail:** Client-side checks (`GoogleAuthRepository.isSuperAdminEmail`) are backed by `firestore.rules` (`isSuperAdmin()`). If client and backend rules are out of sync, or if migrated Firestore documents still carry `superAdminEmail: "kahnsam34@gmail.com"` or lack `wfund66@gmail.com` in `authorizedEmails`, all reads/writes in the new project will be rejected or fail validation.
- **Remediation:** Update `SUPER_ADMIN_EMAIL`, `supportEmail`, `firestore.rules`, `firebase-blueprint.json`, `firestore.test.js`, and transform all migrated documents (`superAdminEmail`, `authorizedEmails`, `addedByEmail`) during Phase 4 migration.

### [MEDIUM-1] Google Drive Cached Account / Folder State on Ownership Transfer
- **Where:** `GoogleDriveBackupManager.kt` (`PREFS_NAME = "amanah_prefs"`), `AmanahViewModel.kt` (`connectGoogleDrive`, `finalizeDriveConnection`, `runWithDriveToken`).
- **Detail:**
  - `runWithDriveToken` passes `emailHint = _driveConnectionState.value.accountEmail` to `AuthorizationRequest.Builder.setAccount(...)`. On an existing device upgrading to the new Super Admin version, if `amanah_prefs` still holds `drive_backup_email = "kahnsam34@gmail.com"`, the app will continue targeting the old account unless explicitly disconnected or switched.
  - `finalizeDriveConnection` passes `_driveConnectionState.value.folderId` when connecting; when switching accounts, a stale `folderId` from the prior account should not be reused.
- **Remediation:** Provide a clean account-switch / stale-account reset path (clearing `amanah_prefs` Drive keys and calling `revokeAccess` / `clearToken` for the old account only on the device, without deleting any files in Google Drive), and clear `folderId` whenever the authenticated Drive email changes.

### [MEDIUM-2] Missing Release Keystore SHA-1 & Unverified API Key Restrictions in Firebase Config
- **Where:** `app/google-services.json`, `firebase-applet-config.json`.
- **Detail:**
  - `app/google-services.json` currently registers only one Android OAuth SHA-1 (`963b398326529d3b92f4960cad208f0877b9b9c4`). Release builds signed with `my-upload-key.jks` (or CI `KEYSTORE_BASE64`) will fail Google Sign-In and Drive OAuth (`ApiException` code 10 / 12500) unless the release SHA-1 is registered in the new Firebase project.
  - Both `app/google-services.json` and `firebase-applet-config.json` are tracked in Git. While Android `google-services.json` API keys are expected in APKs, they must be restricted in Google Cloud Console (Android app restriction by package name `com.amanahcircle.app` + SHA-1, and API restrictions to only needed Firebase/Identity APIs). Unused `firebase-applet-config.json` web credentials should not be left unrestricted.
- **Remediation:** Register both Debug and Release SHA-1 fingerprints in the new Firebase project (`wfund66@gmail.com`), apply Google Cloud API key restrictions, and never commit `.jks`, `.env`, or Firebase Admin SDK service-account JSONs.

### [MEDIUM-3] Sensitive PII Logged in `FirestoreErrorHandler.kt`
- **Where:** `app/src/main/java/com/example/data/remote/FirestoreErrorHandler.kt` lines 24–51.
- **Detail:** `handleFirestoreError()` serializes `uid`, `email`, `displayName`, `photoUrl`, and `providerInfo` into `Log.e("FirestoreError", ...)` unconditionally, including in release builds.
- **Remediation:** Gate verbose error payload logging behind `BuildConfig.DEBUG` or redact PII (`email`, `uid`, `photoUrl`) in release builds.

### [MEDIUM-4] Misleading "Encrypted" Label for Unencrypted Backup ZIPs & Plaintext Local Storage
- **Where:** `AmanahViewModel.kt` line 1771 (`"Uploading encrypted database & scans to Google Drive..."`), `ZipBackupHelper.kt`, `AdminAuthManager.kt`.
- **Detail:**
  - `ZipBackupHelper` generates a standard ZIP archive containing plaintext `backup.json` and JPEG scans (protected in transit by HTTPS and in Drive by Google account access, not archive-level encryption).
  - `AdminAuthManager` stores PBKDF2 hashes, lockout timestamps, and `drive_backup_*` metadata in standard unencrypted `SharedPreferences("amanah_prefs")`. (`android:allowBackup="false"` in `AndroidManifest.xml` mitigates ADB/cloud backup extraction on non-rooted devices.)
- **Remediation:** Update the UI message in `AmanahViewModel.kt` to accurately say `"Uploading database & scans to Google Drive..."` (or add optional encryption only if explicitly approved). Do not change `AdminAuthManager` storage format without preserving existing PIN compatibility.

### [LOW-1] Legacy Local Auth Code Still Present
- **Where:** `AdminAuthScreen.kt` (`AdminAuthScreen`, `FirstLaunchSetupScreen`, `StandardLoginScreen`), `AdminAuthManager.kt` (`setupInitialCredentials`, `loginWithEmailPassword`).
- **Detail:** `MainActivity` no longer routes to `AdminAuthScreen`; it uses Firebase Google Sign-In + optional Quick PIN. Keeping unused password auth helpers increases maintenance surface.
- **Remediation:** Keep existing tests green; optionally deprecate/clean up only if verified unused by any test suite.

---

## Verified Security Controls (Already Strong)
- **Default Deny:** `match /{document=**} { allow read, write: if false; }` at top of `firestore.rules`.
- **Verified Google Email Required:** `isSignedInAndVerified()` checks `request.auth != null && request.auth.token.email is string && request.auth.token.email_verified == true`.
- **No Self-Promotion:** Ordinary users and Co-Admins cannot write `/admins/{email}` (`allow create, update, delete: if isSuperAdmin()`), cannot change `superAdminEmail`, and cannot modify `authorizedEmails` on `/funds/main_committee`.
- **Schema & Timestamp Enforcement:** `hasValidAuditTimestampsForCreate/Update` enforces `createdAt` immutability, `updatedAt <= request.time`, and `updatedByEmail.lower() == authEmailLower()`.
- **Path Traversal Protection:** `DocumentStorageHelper.materializeCloudScanToDisk()` and `ZipBackupHelper.stageBackupFromZip()` canonicalize paths and block `..` traversal.
- **Android Manifest Hardening:** `android:allowBackup="false"`, `FileProvider` `exported="false"`, `LoanDueReminderReceiver` `exported="false"`.
