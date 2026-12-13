# Amanah Circle — Project Audit (Phase 1)

**Audit Date:** 2026-12-10  
**Scope:** Complete read-only inspection of the existing Amanah Circle Android codebase prior to transferring backend ownership and Super Admin authority from `kahnsam34@gmail.com` (`community-fund-c5aa9`) to `wfund66@gmail.com`.  
**Constraint Verified:** No existing backend configurations, source files, or data were modified during this audit.

---

## 1. Android Application Structure & Build Configuration

| Property | Observed Value | Source |
|---|---|---|
| **Application ID** | `com.amanahcircle.app` | `app/build.gradle.kts` |
| **Namespace** | `com.example` | `app/build.gradle.kts` |
| **Version** | `1.0.0` (`versionCode = 1`) | `app/build.gradle.kts` |
| **SDK Targets** | `minSdk = 24`, `targetSdk = 36`, `compileSdk = 36.1` | `app/build.gradle.kts` |
| **Java / Kotlin / AGP** | Java `11`, AGP `9.1.1`, Kotlin `2.4.21`, KSP `2.3.5` | `app/build.gradle.kts`, `gradle/libs.versions.toml` |
| **UI Framework** | Jetpack Compose (BOM `2024.09.00`), Material 3, single-activity (`MainActivity`) | `app/src/main/java/com/example/MainActivity.kt` |
| **State & Architecture** | `AndroidViewModel` (`AmanahViewModel`) + Repository (`AmanahRepository`) + Room (`AppDatabase`) + Firebase Sync (`FirestoreSyncRepository`) | `app/src/main/java/com/example/...` |
| **Signing Configs** | `release` (`KEYSTORE_PATH` / `my-upload-key.jks`, alias `upload`) and `debugConfig` (`debug.keystore`) | `app/build.gradle.kts` |
| **CI/CD Workflow** | `.github/workflows/build-release-apk.yml` (JDK 17, Gradle 9.3.1, runs `:app:testDebugUnitTest`, builds release or debug APK) | `.github/workflows/build-release-apk.yml` |
| **Package / App Screens** | Dashboard, Members (Directory + Monthly Contributions), Loans, Transactions, Reports, Settings, Backup & Restore, Auth/PIN gates | `app/src/main/java/com/example/ui/` |

### Key Dependencies (`gradle/libs.versions.toml` & `app/build.gradle.kts`)
- **Firebase:** `firebase-bom:35.1.0`, `firebase-auth`, `firebase-firestore`, `com.google.gms.google-services:4.5.0`
- **Google Identity & Drive Auth:** `androidx.credentials:1.5.0`, `androidx.credentials:credentials-play-services-auth:1.5.0`, `com.google.android.libraries.identity.googleid:googleid:1.1.1`, `com.google.android.gms:play-services-auth:22.0.0`
- **Local Persistence & Background Work:** `androidx.room:2.7.0` (`room-runtime`, `room-ktx`, `room-compiler` via KSP), `androidx.work:work-runtime-ktx:2.12.0`
- **Networking & Images:** `okhttp:4.10.0`, `coil-compose:2.7.0`
- **Testing:** `junit:4.13.2`, `robolectric:4.16.1`, `kotlinx-coroutines-test:1.10.2`, `androidx.work:work-testing:2.12.0`, `okhttp-mockwebserver:4.10.0`, `androidx.compose.ui:ui-test-junit4`, Node `firestore.test.js` (`@firebase/rules-unit-testing`)

---

## 2. Authentication, Authorization & Admin Model

### 2.1 Firebase & Google Sign-In (`GoogleAuthRepository.kt`, `AmanahFirebase.kt`, `MainActivity.kt`)
- **Authentication Flow:** Uses Android Credential Manager (`GetGoogleIdOption` for auto-sign-in, `GetSignInWithGoogleOption` for interactive sign-in) exchanging a Google ID token via `GoogleAuthProvider.getCredential(token, null)` with `FirebaseAuth`.
- **Cloud Authorization States (`CloudAuthState`):** `Loading`, `SignedOut`, `CheckingAccess`, `Unauthorized`, `Authorized(uid, email, displayName, isSuperAdmin)`.
- **Access Enforcement:**
  - Client requires `user.email` non-blank and `user.isEmailVerified == true`.
  - Super Admin is matched against `FirestoreConstants.SUPER_ADMIN_EMAIL`.
  - Co-Admins are verified via real-time snapshot listener on `admins/{emailLower}` requiring `exists && active == true`.
  - On sign-in, `upsertUserProfile()` writes/updates `users/{uid}`.
- **Optional Local Quick PIN & Legacy Auth (`AdminAuthManager.kt`, `SecurityCryptoHelper.kt`, `AdminAuthScreen.kt`):**
  - `MainActivity` gates on `CloudAuthState.Authorized` first, then checks optional 4-digit Quick PIN (`quickPinEnabled` / `isQuickPinUnlocked`) and `pendingRecoveryCode`.
  - `AdminAuthManager` hashes PIN/passwords/recovery codes with PBKDF2-HMAC-SHA256 (`10_000` iterations, 16-byte random salt) and enforces 5-attempt / 60-second lockout.
  - Legacy local email/password UI (`AdminAuthScreen` -> `FirstLaunchSetupScreen` / `StandardLoginScreen`) still exists in code though `MainActivity` routes through `GoogleSignInScreen`.

### 2.2 Super Admin vs Co-Admin Capabilities
- **Super Admin:** Full ledger CRUD, Co-Admin roster management (`ManageAdminsDialog`: invite/activate/pause/remove co-admins), propagation of `authorizedEmails` across all Firestore fund documents, and `Reset All Data` (wipes cloud workspace + local Room + local scans).
- **Co-Admin:** Full ledger CRUD (members, rates, contributions, loans, repayments, transactions, scans), local/Drive backups. Blocked in UI, ViewModel, and `firestore.rules` from managing `/admins`, modifying `authorizedEmails` on `/funds/main_committee`, or deleting `/funds/main_committee` and `/funds/main_committee/meta/treasury`.

---

## 3. Cloud Firestore & Room Database Architecture

### 3.1 Firebase Configuration & Named Database
- **Current Project ID:** `community-fund-c5aa9` (`project_number: 196115176909`)
- **Firestore Database ID:** `ai-studio-android-amanahci-9e8df341-d658-424c-9d46-d567a0071f1d` (configured in `firebase.json` and `app/src/main/res/values/firebase_applet_config.xml`, loaded by `AmanahFirebase.getFirestore()`).

### 3.2 Firestore Collection Structure (`firestore.rules`, `firebase-blueprint.json`, `FirestoreModels.kt`)
| Path | Purpose | Key Fields / Notes |
|---|---|---|
| `/users/{uid}` | User profiles | `uid`, `email`, `displayName`, `createdAt`, `updatedAt` |
| `/admins/{emailLower}` | Co-Admin allowlist | `email`, `displayName`, `role` (`"admin"`), `active`, `addedByEmail`, `createdAt`, `updatedAt` |
| `/funds/main_committee` | Fund root metadata | `name`, `superAdminEmail`, `authorizedEmails` (max 25), `localSeedCompleted`, `updatedByEmail`, `createdAt`, `updatedAt` |
| `/funds/main_committee/meta/treasury` | Treasury balances | `cashBalance`, `bankBalance`, `initialized`, `authorizedEmails`, audit timestamps |
| `/funds/main_committee/members/{roomId}` | Member profiles | Mirrors `MemberEntity`; `hasDocumentScan`, `scanKey` (`member_<id>`), `authorizedEmails` |
| `/funds/main_committee/contribution_rates/{roomId}` | Historical contribution rates | Mirrors `ContributionRateEntity` |
| `/funds/main_committee/contributions/{roomId}` | Monthly contributions | Mirrors `ContributionEntity` |
| `/funds/main_committee/loans/{roomId}` | Interest-free loans | Mirrors `LoanEntity`; `hasDocumentScan`, `scanKey` (`loan_<id>`) |
| `/funds/main_committee/loan_repayments/{roomId}` | Loan repayments | Mirrors `LoanRepaymentEntity` |
| `/funds/main_committee/transactions/{roomId}` | Cash/bank/ledger transactions | Mirrors `TransactionEntity` |
| `/funds/main_committee/scans/{scanKey}` | Compressed JPEG scans | `scanKey`, `entityType` (`member`/`loan`), `entityId`, `fileName`, `jpegBase64` (<=750,000 chars), `byteSize` (<=550,000 bytes) |

### 3.3 Room Local Database (`AppDatabase.kt`, Version 5)
- Database file: `amanah_circle.db`, schema exports at `app/schemas/com.example.data.db.AppDatabase/{4,5}.json`.
- Tables: `members`, `contributions`, `loans`, `loan_repayments`, `transactions`, `treasury`, `contribution_rates`.
- Migrations `1->2`, `2->3`, `3->4`, `4->5` are defined without destructive fallback.

### 3.4 Offline & Multi-Device Sync Logic (`FirestoreSyncRepository.kt`)
- **Initial Seeding:** When `Super Admin` signs in and `funds/main_committee` or `meta/treasury` does not exist in Firestore, `seedLocalDatabaseToCloud()` uploads all local Room records and compressed scans.
- **Live Reconciliation:** Attaches `snapshots()` listeners to `meta/treasury` and `.whereArrayContains("authorizedEmails", emailLower)` on all 7 subcollections.
- **Sync Behavior:** When remote snapshots arrive without pending local writes (`activeLocalPushes == 0 && !remote.hasPendingWrites`), `applyRemoteSnapshotToRoom()` materializes missing scan files to `filesDir` and **replaces** all local Room tables inside a transaction.
- **Local Mutations:** `AmanahViewModel` calls `firestoreSyncRepository.enqueueLocalMutationSync(...)` after Room mutations. Batch writes are chunked at `MAX_BATCH_WRITES = 450`.

---

## 4. Document Storage, Scanning & Google Drive Backup

### 4.1 Document Storage & Scanning (`DocumentStorageHelper.kt`)
- Stores local full-color EXIF-oriented JPEGs (up to 2400px, quality 95) in `filesDir/member_documents` and `filesDir/loan_documents` (with `cacheDir` staging dirs `staged_member_documents`, `staged_loan_documents`, `camera_captures` via `FileProvider` authority `com.amanahcircle.app.fileprovider`).
- For Firestore sync, `compressFileForCloudSync()` downscales (1600/1200/900px, quality 82..36) to `<= 480 KB` raw (`<= 750,000` Base64 chars) and stores in `/funds/main_committee/scans/{scanKey}`.

### 4.2 Google Drive Backup (`GoogleDriveBackupManager.kt`, `DriveAutoBackupWorker.kt`, `DriveBackupScheduler.kt`, `ZipBackupHelper.kt`)
- **OAuth Implementation:** Uses Google Play Services Identity `AuthorizationClient` (`Identity.getAuthorizationClient(...)`) with scopes `https://www.googleapis.com/auth/drive.file` (least privilege) and `https://www.googleapis.com/auth/userinfo.email`. Separate from `FirebaseAuth`.
- **Backup Format & Retention:** `ZipBackupHelper` packages `backup.json` (exported by `AmanahRepository.exportDataAsJson()`) + `documents/*` + `loan_documents/*` into `amanah_circle_backup_yyyy-MM-dd_HHmmss.zip`. Uploaded via OkHttp to Drive v3 folder `"Amanah Circle Backups"`, retaining newest `MAX_CLOUD_BACKUPS = 5` and pruning older files.
- **Auto Backup:** `DriveBackupScheduler` schedules a 24-hour `PeriodicWorkRequest` (`amanah_drive_auto_backup`) requiring `NetworkType.CONNECTED`.
- **Restore Safety:** `ZipBackupHelper.stageBackupFromZip()` extracts to `cacheDir` staging first, runs `AmanahRepository.previewRestoreBackup()` (Level 2 confirmation + `supportsBackupFirst`), commits Room transaction, then moves staged scans into `filesDir`.
- **State Persistence:** Saved in `SharedPreferences("amanah_prefs")` (`drive_backup_connected`, `drive_backup_email`, `drive_backup_folder_id`, `drive_last_backup_timestamp`, `drive_auto_backup_enabled`, `drive_needs_reauth`).

---

## 5. Complete Inventory of Old Admin & Old Firebase References

### 5.1 References to Previous Super Admin (`kahnsam34@gmail.com` / `Kahnsam34@gmail.com`)

| File | Line(s) | Exact Content / Symbol | Classification |
|---|---|---|---|
| `app/src/main/java/com/example/data/remote/FirestoreModels.kt` | 20 | `const val SUPER_ADMIN_EMAIL = "kahnsam34@gmail.com"` | **Active Code** (single source of truth for Kotlin code; referenced by lines 47, 57-58, 72, 94, 108, 128, 152, 170, 190, 206, 218, 221, `FirestoreSyncRepository`, `GoogleAuthRepository`, `AdminAuthScreen`, `SettingsSheet`, `AmanahViewModel`) |
| `app/src/main/java/com/example/ui/auth/SettingsSheet.kt` | 346 | `val supportEmail = "Kahnsam34@gmail.com"` | **Active Code** (AboutDialog display & `mailto:` intent) |
| `firestore.rules` | 41, 58, 132, 137, 173 | `'kahnsam34@gmail.com'` | **Backend Security Rules** |
| `firebase-blueprint.json` | 35, 57, 83, 281 | `kahnsam34@gmail.com` | **Schema / Documentation** |
| `firestore.test.js` | 12, 149 | `const SUPER_ADMIN_EMAIL = "kahnsam34@gmail.com";` and test title | **Test Data / Rules Tests** |
| `app/src/test/java/com/example/FinalRoundAndDestructiveUiTest.kt` | 419, 420, 427 | `"Kahnsam34@gmail.com"`, `"kahnsam34@gmail.com"`, `"mailto:Kahnsam34@gmail.com"` | **Test Data / Unit Tests** |
| `README.md` | 72 | `- **Email**: Kahnsam34@gmail.com` | **Documentation** |
| `.aistudio/artifacts/brain/.../implementation_plan.md` (+ `.metadata.json`) | Multiple | Historical AI Studio build plans | **Historical Artifacts** (non-runtime) |

### 5.2 References to Previous Firebase Project (`community-fund-c5aa9` / `196115176909` / Named DB)

| File | Exact Content | Classification |
|---|---|---|
| `app/google-services.json` | `project_id`: `community-fund-c5aa9`, `project_number`: `196115176909`, `firebase_url`, `storage_bucket`, `mobilesdk_app_id`, OAuth clients (`196115176909-*`), SHA-1 `963b398326529d3b92f4960cad208f0877b9b9c4`, `current_key` | **Firebase Android Config** |
| `firebase-applet-config.json` | `projectId`: `community-fund-c5aa9`, `appId`, `apiKey`, `authDomain`, `storageBucket`, `messagingSenderId`: `196115176909`, `oAuthClientId` | **Firebase Applet Config** |
| `firebase.json` | `firestore[0].database`: `ai-studio-android-amanahci-9e8df341-d658-424c-9d46-d567a0071f1d`, `rules`: `firestore.rules`, emulator port `8085` | **Firebase CLI Config** |
| `app/src/main/res/values/firebase_applet_config.xml` | `firestore_database_id`: `ai-studio-android-amanahci-9e8df341-d658-424c-9d46-d567a0071f1d` | **Android Firebase Resource Config** |

---

## 6. Existing Test Suite & Build Environment Status

### 6.1 Test Inventory
- **JVM / Robolectric Tests (`app/src/test/java/com/example/`):** 19 test classes covering repository accounting (`AmanahRepositoryTest`, `CommitteeRulesTest`, `RejoinAndLoanFormTest`, `StartDatesDefaultRateAndScanExportTest`, `FinalRoundAndDestructiveRepoTest`), UI & lifecycle (`UiLayoutAndThemeTest`, `SettingsPinLockoutUiTest`, `ScanAndStartDateUiTest`, `RejoinAndLoanFormUiTest`, `FinalRoundAndDestructiveUiTest`, `MainActivityLaunchTest`, `MainActivityUpgradeLaunchTest`, `RotationAndProcessKillTest`), security & PDF (`SecurityAndPdfTest`), notifications (`LoanNotificationTest`), Drive backup (`GoogleDriveBackupTest`), GitHub updates (`GitHubUpdateCheckerTest`), and multi-admin sync (`MultiAdminCloudSyncTest`).
- **Instrumented Tests (`app/src/androidTest/java/com/example/`):** `ExampleInstrumentedTest.kt`.
- **Firestore Security Rules Tests:** `firestore.test.js` (requires Node + `@firebase/rules-unit-testing` + Firestore Emulator).

### 6.2 Local Tooling Availability (Observed)
- `node` (`C:\Program Files\nodejs\node.exe`) and `npm` are installed.
- `java`, `javac`, `gradle`, `adb`, `firebase` CLI, `gcloud` CLI, Android SDK, and `gradlew.bat` are **not present** in the current environment (`gradlew` shell script exists without `gradlew.bat` or local JDK/SDK).
