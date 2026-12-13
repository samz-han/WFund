# Amanah Circle — Backend Migration Checklist

## Phase 1: Full Project Inspection (Completed)
- [x] Extract and inspect full project structure, Gradle, Compose, Room, Firebase, Drive, and tests
- [x] Locate every reference to `kahnsam34@gmail.com` and `community-fund-c5aa9`
- [x] Create `PROJECT_AUDIT.md`
- [x] Create `SECURITY_AUDIT.md`
- [x] Create `BACKEND_MIGRATION_PLAN.md`
- [x] Create `MIGRATION_CHECKLIST.md`
- [ ] User review and approval to proceed to Phases 2–8

## Phase 2: New Administrator Ownership (`wfund66@gmail.com`)
- [ ] Back up original Firebase/config files before editing
- [ ] Update `FirestoreConstants.SUPER_ADMIN_EMAIL` in `FirestoreModels.kt` to `wfund66@gmail.com`
- [ ] Update `supportEmail` in `SettingsSheet.kt` (`AboutDialog`) to `wfund66@gmail.com`
- [ ] Update `firestore.rules` Super Admin email & harden subcollection `authorizedEmails` rules
- [ ] Update `firebase-blueprint.json` descriptions
- [ ] Update `firestore.test.js` and `FinalRoundAndDestructiveUiTest.kt`
- [ ] Update `README.md`

## Phase 3: New Firebase Backend (`wfund66@gmail.com`)
- [ ] Create/select Firebase project under `wfund66@gmail.com` (Project ID provided by owner)
- [ ] Enable Firebase Authentication (Google provider, support email `wfund66@gmail.com`)
- [ ] Create Cloud Firestore database and record exact Database ID
- [ ] Enable Google Drive API & configure OAuth Consent Screen (`drive.file`, `userinfo.email`) in Google Cloud Console for the new project
- [ ] Register Android app `com.amanahcircle.app` with Debug SHA-1 and Release SHA-1
- [ ] Replace `app/google-services.json` with genuine Firebase-generated file
- [ ] Update `firebase.json` and `app/src/main/res/values/firebase_applet_config.xml` (and `firebase-applet-config.json`)
- [ ] Deploy `firestore.rules` to new Firebase project

## Phase 4: Database & Financial Data Migration
- [ ] Obtain export/access to `community-fund-c5aa9` (DB `ai-studio-android-amanahci-9e8df341-d658-424c-9d46-d567a0071f1d`) OR genuine app `.zip` backup
- [ ] Run pre-migration export & financial reconciliation checksums (members, rates, contributions, loans, repayments, treasury, transactions, scans, admins)
- [ ] Transform `superAdminEmail`, `authorizedEmails`, and `/admins/*/addedByEmail` to `wfund66@gmail.com`
- [ ] Run idempotent import script into new Firestore project (`--dry-run` first, then live)
- [ ] Verify post-migration record counts, document IDs, and financial balances match 100%
- [ ] Generate `MIGRATION_REPORT.md`

## Phase 5: Google Drive Backup (`wfund66@gmail.com`)
- [ ] Verify `GoogleDriveBackupManager.kt`, `DriveAutoBackupWorker.kt`, `DriveBackupScheduler.kt`, `ZipBackupHelper.kt`
- [ ] Handle Drive account switching safely (clear stale `folderId` / `emailHint`, preserve `drive.file` scope, separate from Firebase Auth, never delete old Drive backups)
- [ ] Test manual backup, 5-file pruning, auto-backup scheduling, and ZIP restore

## Phase 6 & 7: Feature Preservation & Security Hardening
- [ ] Redact/debug-gate PII in `FirestoreErrorHandler.kt`
- [ ] Fix misleading "encrypted" status text in `AmanahViewModel.kt`
- [ ] Verify all core financial & UI features remain intact

## Phase 8 & 9: Testing, Build & Final Deliverables
- [ ] Run `firestore.test.js` against Firestore Emulator
- [ ] Run `./gradlew :app:testDebugUnitTest` (or `gradle :app:testDebugUnitTest`)
- [ ] Run `:app:compileReleaseKotlin`, `:app:minifyReleaseWithR8`, and build APK (`assembleDebug` / `assembleRelease`)
- [ ] Verify physical device sign-in, Firestore sync, and Google Drive backup as `wfund66@gmail.com`
