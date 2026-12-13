# New Firebase Backend & Migration Guide (`wfund66@gmail.com`)

This guide documents the **Welfare Fund** Firebase & Google Drive backend configuration under **`wfund66@gmail.com`**, the provisioned named Cloud Firestore database ID, and safe record migration verification.

> **Provisioned Configuration:** `app/google-services.json`, `app/src/main/res/values/firebase_applet_config.xml`, `firebase-applet-config.json`, and `firebase.json` are configured for project **`gen-lang-client-0214443720`** (project number `909190882401`) and named Firestore database **`ai-studio-android-amanahci-fe324317-cadc-44b4-b01b-8d44c18c7437`**.

---

## 1. Firebase Project (`gen-lang-client-0214443720`)

1. Open [Firebase Console](https://console.firebase.google.com/) signed in as **`wfund66@gmail.com`**.
2. Select the provisioned project **`gen-lang-client-0214443720`** (Project Number: `909190882401`).

---

## 2. Verify Firebase Authentication (Google Sign-In) & App Check

1. In Firebase Console (`gen-lang-client-0214443720`), open **Build -> Authentication -> Sign-in method**.
2. Ensure **Google** Sign-In is enabled with **Project support email** set to **`wfund66@gmail.com`**.
3. If **App Check** is enforced on Authentication or Firestore, register Android Play Integrity / Debug App Check tokens for package `com.amanahcircle.app` so debug/emulator test devices are authorized.

---

## 3. Named Cloud Firestore Database (CRITICAL)

The Android app is configured in `app/src/main/res/values/firebase_applet_config.xml`, `firebase-applet-config.json`, and `firebase.json` to connect to this exact named Firestore database ID:

```text
ai-studio-android-amanahci-fe324317-cadc-44b4-b01b-8d44c18c7437
```

**Do NOT use only the `(default)` database**, or the Android app will fail to locate your records.

---

## 4. Android App & SHA Fingerprints (`app/google-services.json`)

1. In **Project Settings -> General -> Your apps**, verify Android app **`com.amanahcircle.app`** (`1:909190882401:android:75e4cfc882afdc82f7b620`) has your Debug and Release SHA-1 / SHA-256 fingerprints registered:
   - **Debug Keystore (`debug.keystore`):**
     - SHA-1: `74:9B:E6:FA:8A:92:AF:53:AE:4A:93:11:D7:3B:F2:CD:B4:79:A4:33`
     - SHA-256: `AA:76:E4:78:38:1D:14:19:35:9F:3A:D6:75:49:E0:CC:EB:E2:61:28:22:E6:50:B5:CC:6B:8E:87:76:C5:63:60`
   - **Release Upload Keystore (`my-upload-key.jks`):**
     Run on your signing machine and add its SHA-1 & SHA-256 in Firebase Console if distributing signed release APKs:
     ```bash
     keytool -list -v -keystore my-upload-key.jks -alias upload
     ```
2. Verify `app/google-services.json` retains a `client_type: 3` Web OAuth client for `R.string.default_web_client_id`.

---

## 5. Google Drive API & OAuth Consent Screen (Drive Backups)

1. Open [Google Cloud Console](https://console.cloud.google.com/) for project **`gen-lang-client-0214443720`** as **`wfund66@gmail.com`**.
2. Ensure **Google Drive API** is enabled under **APIs & Services -> Library**.
3. Under **APIs & Services -> OAuth consent screen**:
   - Support email & Developer contact email: **`wfund66@gmail.com`**
   - Scopes: `https://www.googleapis.com/auth/drive.file`, `https://www.googleapis.com/auth/userinfo.email`
   - If the OAuth consent screen is in **Testing** mode, add `wfund66@gmail.com` and any Co-Admin Gmail addresses under **Test users**, or publish the app to **Production**.
4. Under **APIs & Services -> Credentials**, verify an **Android OAuth 2.0 Client ID** exists for `com.amanahcircle.app` matching your Debug and Release SHA-1 fingerprints.

---

## 6. Deploy Firestore Security Rules & Indexes

From the project root:

```bash
firebase use gen-lang-client-0214443720
firebase deploy --only firestore
```

This deploys:
- `firestore.rules` (enforcing `wfund66@gmail.com` as Super Admin, fail-closed `meta/migration_state` gate, `/admins` allowlist control, and full bounded `authorizedEmails` validation)
- `firestore.indexes.json`
- Bound strictly to database `ai-studio-android-amanahci-fe324317-cadc-44b4-b01b-8d44c18c7437` via `firebase.json`.

*(To run the Firestore rules unit tests locally with Node.js and Firebase Emulator installed: `firebase emulators:exec --only firestore "node --test firestore.test.js"`.)*

---

## 7. Run Verified Data Migration BEFORE Signing Into the Android App

If migrating historical records from a prior project or `.zip` backup:

```bash
cd scripts && npm install && cd ..
```

### Option A: Migrate From an Older Firebase Project

```bash
node scripts/migrate_firestore.mjs --mode=migrate \
  --source-service-account=./tmp-old-sa.json \
  --source-project=<old-project-id> \
  --target-service-account=./tmp-new-sa.json \
  --target-project=gen-lang-client-0214443720 \
  --checkpoint=./migration-checkpoint.json \
  --report-out=./migration-report.json
```

### Option B: Migrate From a Local App Backup (`.zip` / `backup.json`)

```bash
node scripts/migrate_firestore.mjs --mode=migrate \
  --source-backup-json=./extracted-backup/backup.json \
  --scans-dir=./extracted-backup/documents \
  --co-admins=coadmin1@gmail.com \
  --target-service-account=./tmp-new-sa.json \
  --target-project=gen-lang-client-0214443720 \
  --report-out=./migration-report.json
```

**Never commit service-account JSON files.** Delete temporary service account files after verification.

---

## 8. Post-Migration Device Verification & Drive Switching

1. Build and install the APK (`./gradlew :app:assembleDebug` or `:app:assembleRelease`).
2. Sign in as **`wfund66@gmail.com`**.
3. If data was migrated via Step 7, `meta/migration_state` is already approved and all members, loans, contributions, transactions, treasury balances, and scans sync automatically.
   - If starting an intentionally fresh committee, the Dashboard displays **Cloud Sync Locked — Migration Verification Required**, allowing `wfund66@gmail.com` to tap **Super Admin: Review Migration Gate**.
4. In **Backup & Restore -> Google Drive Backup**, tap **Connect Google Drive** (or **Switch Account**) and select **`wfund66@gmail.com`** so new `.zip` backups upload to `wfund66@gmail.com`'s `"Welfare Fund Backups"` folder. Existing backups on any previous account remain untouched.
