# Amanah Circle — Backup & Data Storage Inventory (Phase 0)

**Inspection Date:** 2026-12-10  
**Purpose:** Identify all places where application source archives, configurations, financial records, scans, and backups may reside before touching any data or backend configuration.

---

## 1. Source & Configuration Backups (Verified on Disk)

| Item | Location | Status | Notes |
|---|---|---|---|
| **Original Project ZIP** | `C:\Users\kahns\Downloads\amanah-circle (13).zip` | **Verified Present** (3,871,433 bytes) | Untouched original export; SHA-256 recorded in `PRE_MIGRATION_SNAPSHOT.md` |
| **External Pre-Migration Snapshot Copy** | `C:\Users\kahns\Downloads\amanah-circle-13-pre-migration-backup-20261210` | **Created in Phase 0** (157 files) | Complete recursive copy of working directory prior to Phase 2 |
| **Prior Project ZIPs in Downloads** | `C:\Users\kahns\Downloads\amanah-circle.zip` .. `amanah-circle (12).zip`, `amanah-circle-dec-2-2026-7-40-07-pm.zip` | **Observed (Read-Only)** | Earlier exports; preserved untouched |
| **Prior Extracted Folder in Downloads** | `C:\Users\kahns\Downloads\amanah circle` | **Observed (Read-Only)** | Earlier folder; preserved untouched |

---

## 2. Application Financial Data & Scan Storage Locations (5 Potential Sources)

| Data Location | Expected Contents | Status in Current Workspace / Environment | Action Required for Phase 5 |
|---|---|---|---|
| **1. Local Room Database (`amanah_circle.db`)** | `members`, `contributions`, `loans`, `loan_repayments`, `transactions`, `treasury`, `contribution_rates` (Room v5) | **Not on PC** (lives on Android device `/data/data/com.amanahcircle.app/databases/amanah_circle.db`; only schema JSONs `4.json`, `5.json` exist in `app/schemas/`) | Export from live phone via app `.zip` backup or `adb` if needed |
| **2. Existing Firebase Authentication (`community-fund-c5aa9`)** | Authenticated Google accounts (`kahnsam34@gmail.com` and any invited Co-Admins) | **Not Accessible from PC** (no Firebase/Google credentials in workspace) | Owner confirmation / admin sign-in check in Firebase Console |
| **3. Existing Cloud Firestore (`community-fund-c5aa9`)** | Database `ai-studio-android-amanahci-9e8df341-d658-424c-9d46-d567a0071f1d`: `/users`, `/admins`, `/funds/main_committee` (+ `meta/treasury`, `members`, `contribution_rates`, `contributions`, `loans`, `loan_repayments`, `transactions`, `scans`) | **Not Accessible from PC** (no Firebase CLI login or service account JSON present) | Requires GCS/CLI export or service-account read access under `kahnsam34@gmail.com`, OR an up-to-date app `.zip` backup |
| **4. Existing Google Drive Backups** | Folder `"Amanah Circle Backups"` (`amanah_circle_backup_yyyy-MM-dd_HHmmss.zip`, max 5 snapshots containing `backup.json` + scans) | **Not Accessible from PC** (stored in `kahnsam34@gmail.com` or previously connected Drive account) | Preserve untouched; optionally download latest `.zip` as secondary verification |
| **5. Local App `.zip` / `.json` Backups** | User-exported `amanah_circle_backup_*.zip` (`backup.json` + `documents/*` + `loan_documents/*`) | **None Found on PC** (searched `C:\Users\kahns\Downloads` and workspace for `*backup*`, `*.db`, `*.sqlite`) | Ask owner whether a `.zip` backup exported from the app exists on phone/Drive |

---

## 3. Signing Keystores Inventory

| Keystore | Expected Path (`app/build.gradle.kts`) | Status on Disk |
|---|---|---|
| **Debug Keystore** | `${rootDir}/debug.keystore` | **Not Present** in workspace (`False`) |
| **Debug Keystore Base64** | `${rootDir}/debug.keystore.base64` | **Not Present** in workspace (`False`) |
| **Release Upload Keystore** | `KEYSTORE_PATH` env var or `${rootDir}/my-upload-key.jks` (alias `upload`) | **Not Present** in workspace (`False`) |
