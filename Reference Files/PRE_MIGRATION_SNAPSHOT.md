# Amanah Circle — Pre-Migration Snapshot (Phase 0)

**Snapshot Timestamp:** 2026-12-10  
**Working Source Directory:** `C:\Users\kahns\Downloads\amanah-circle (13)`  
**External Pre-Migration Backup Created:** `C:\Users\kahns\Downloads\amanah-circle-13-pre-migration-backup-20261210` (157 files, exact recursive copy of working directory prior to any Phase 2 changes)  
**Original Untouched Source Archive:** `C:\Users\kahns\Downloads\amanah-circle (13).zip` (3,871,433 bytes, SHA-256: `894A1AE39513DC19DF5CFB9FF032910BC822ACDA804C2050F28EDBFA2B58734D`)

---

## 1. Version Control & Uncommitted Change State
- **Git Repository Status:** `.git` directory does **not** exist in `C:\Users\kahns\Downloads\amanah-circle (13)` (extracted ZIP source tree).
- **Pre-existing Phase 1 Audit Files in Workspace:**
  - `PROJECT_AUDIT.md`
  - `SECURITY_AUDIT.md`
  - `BACKEND_MIGRATION_PLAN.md`
  - `MIGRATION_CHECKLIST.md`
- **Production Code & Firebase Config Status:** Completely unmodified relative to `amanah-circle (13).zip`.

---

## 2. Baseline Application Identity & Architecture
- **Application Name:** Amanah Circle
- **Android Application ID:** `com.amanahcircle.app` (`app/build.gradle.kts`)
- **Kotlin Namespace:** `com.example` (`app/build.gradle.kts`)
- **Version:** `1.0.0` (`versionCode = 1`)
- **SDK Levels:** `minSdk = 24`, `targetSdk = 36`, `compileSdk = 36.1`
- **Total Files in Working Directory (at snapshot time):** 157 files (including Phase 1 audit markdown files, `.aistudio` artifacts, `.github` workflow, `app/`, `gradle/`, `public/`, and root Firebase configs).

---

## 3. Baseline Firebase, Auth, Sync & Database File Checksums

| File | Size (bytes) | SHA-256 | Current Purpose / Reference |
|---|---:|---|---|
| `app/google-services.json` | 1,433 | `7F8D23B0637166473FA70BE965C73B9437048571F6AEFBEC1681CBD66BEBF46D` | Old Firebase project `community-fund-c5aa9` (`196115176909`) |
| `firebase-applet-config.json` | 454 | `306A901322C1B8AB729F92EF207835B8F5628D7BF7A4BDB167560BB43FC33DD4` | Old Firebase web/applet config (`community-fund-c5aa9`) |
| `firebase.json` | 290 | `EA63259E4FFACFDA52099005D5A6C4C021A409CDAF7B27F3FA279925D4A50B32` | Named Firestore DB `ai-studio-android-amanahci-9e8df341-d658-424c-9d46-d567a0071f1d`, emulator `127.0.0.1:8085` |
| `app/src/main/res/values/firebase_applet_config.xml` | 214 | `767D4914C407D4F836254C760371BF4F401C00D4BE13F57C6CECF2BE7DCAD58C` | Android string `firestore_database_id` |
| `firestore.rules` | 28,912 | `01CE7C75124D66245A7D0B48B5B520EB1FE9F39C7B6F4EA742B6D201F4193F1F` | Security rules referencing `kahnsam34@gmail.com` |
| `app/build.gradle.kts` | 5,735 | `8B0CE1E6384B32B2EF76D594C488F9ABEBA092669BBD11C087ABAE41` | Dependencies, signing configs, Secrets & Google Services plugins |
| `app/src/main/java/com/example/data/remote/FirestoreModels.kt` | 26,669 | `1B0A30AE24F9738FE91EB864C8AA6DC4583B0DD94003D8D541222275B9B46CD4` | `SUPER_ADMIN_EMAIL = "kahnsam34@gmail.com"` & mappers |
| `app/src/main/java/com/example/data/db/AppDatabase.kt` | 5,548 | `B41FE86A4D7C73D5EB9D86EEE72E0B575489BA0B6540F8EB7C5DFDDF945366D` | Room DB `amanah_circle.db` v5 & migrations `1->2->3->4->5` |

---

## 4. Key Architecture & Risk Baseline Confirmed in Phase 0
1. **Firestore Auto-Seed Risk (`FirestoreSyncRepository.kt` lines 146–150):** If `funds/main_committee` or `meta/treasury` does not exist when the Super Admin signs in, `seedLocalDatabaseToCloud()` uploads local Room data automatically. Phase 2 must add a persistent migration safety gate before connecting to a new backend.
2. **Co-Admin `authorizedEmails` Rule Gap (`firestore.rules` lines 388–535):** Subcollection `create`/`update` rules allow Co-Admins to pass arbitrary `authorizedEmails` lists (as long as the Super Admin is included), which must be locked down in Phase 2 / Phase 4.
3. **Google Drive Preference Persistence (`GoogleDriveBackupManager.kt`):** `amanah_prefs` caches `drive_backup_email` and `drive_backup_folder_id`; upgrading devices need safe account-switching without deleting old backups.
