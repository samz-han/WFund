# Welfare Fund

**Interest-Free Loans and Committee Fund** — multi-admin administrator ledger for Android built with Kotlin, Jetpack Compose (Material 3), Room, Firebase Authentication, Cloud Firestore, and Google Drive `.zip` backups.

> Authorized access only: Super Admin (`wfund66@gmail.com`) and active invited committee co-admins.

---

## Features

- **Google Sign-In & Role-Based Multi-Admin Cloud Sync**:
  - Super Admin (`wfund66@gmail.com`) manages invited committee co-admins (`/admins/{email}`), fund allowlists (`authorizedEmails`), and destructive restores/resets.
  - Real-time bidirectional sync with Cloud Firestore custom database `ai-studio-android-amanahci-fe324317-cadc-44b4-b01b-8d44c18c7437` across approved admin devices, including compressed member & loan document scans.
  - **Fail-Closed Migration Safety Gate**: Automatic local-to-cloud seeding is disabled until `/funds/main_committee/meta/migration_state` is verified (`migrationApproved == true` by `wfund66@gmail.com`).
  - Optional 4-digit **Quick PIN** screen lock (PBKDF2-HMAC-SHA256) with 5-attempt lockout and Google Re-Authentication PIN reset.
- **Dashboard & Treasury**: Live Cash in Hand, Bank Account, Total Available Funds, monthly collection progress bar, and upcoming/overdue installment alerts.
- **Member Register & Joining Forms**: Add, edit, exit/settle, rejoin with rate-history back-payments for missed months, and delete unused members; custom joining dates and contribution start months; high-resolution camera/gallery joining form scans; printable PDF joining forms.
- **Monthly Contributions & Auto-Split Payments**: Full, partial, or extra payments per month (due on or before the 5th of every month) with automatic split between monthly contributions and active loan installments.
- **Interest-Free Loans & Loan Forms**: Disburse, record 3-member committee approval, repay, edit, and delete loans with due-date tracking, printable Loan Form PDFs, and attached signed document scans.
- **General Ledger & PDF Reports**: Filterable Cash, Bank, Contribution, Loan, and Transfer ledger entries with actor audit attribution, 10 structured financial reports, and paginated individual member statements.
- **Due-Date Notifications**: Daily scheduled checks (configurable 1–7 days lead), deep-link navigation to Loans, and reboot rescheduling (`BOOT_COMPLETED`).
- **Local & Google Drive Backup & Restore**: Export and restore `.zip` archives (database JSON + document scans) locally or connect Google Drive (`drive.file` scope) to manage up to 5 snapshots in `"Welfare Fund Backups"` with daily WorkManager auto-backup, **Switch Account** support (preserving existing Drive files), and Super-Admin-gated Level 2 overwrite confirmation.
- **GitHub Automated APK Releases & Update Checker**: GitHub Actions tests and builds APKs in `.github/workflows/build-release-apk.yml`.

---

## Firebase Backend & Migration Setup

The Android project is provisioned against Firebase project `gen-lang-client-0214443720` (project number `909190882401`) and named Firestore database `ai-studio-android-amanahci-fe324317-cadc-44b4-b01b-8d44c18c7437`. See **`NEW_FIREBASE_SETUP_GUIDE.md`** for configuration and migration verification steps:

1. Verify **Google Sign-In**, the named Firestore database `ai-studio-android-amanahci-fe324317-cadc-44b4-b01b-8d44c18c7437`, and Android package `com.amanahcircle.app` in `app/google-services.json`.
2. Deploy `firestore.rules` and `firestore.indexes.json` (`firebase deploy --only firestore`).
3. If migrating records from a prior project or `.zip` backup, use `scripts/migrate_firestore.mjs` (`backup` -> `dry-run` -> `migrate` -> `verify`) before signing in on the mobile app.

---

## Build & Test Instructions

- **Package / Application ID**: `com.amanahcircle.app`
- **Version**: `1.0.0` (`versionCode = 1`)
- **Min / Target / Compile SDK**: `24` / `36` / `36`

### Local Commands

Run the full JVM / Robolectric test suite:

```bash
./gradlew :app:testDebugUnitTest
```

Run the migration CLI unit tests:

```bash
node --test scripts/migrate_firestore.test.mjs
```

Build the installable debug APK (`app/build/outputs/apk/debug/app-debug.apk`):

```bash
./gradlew :app:assembleDebug
```

Run release Kotlin compilation & R8 shrinking verification:

```bash
./gradlew :app:compileReleaseKotlin :app:minifyReleaseWithR8
```

Build release APK (requires release keystore environment variables `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`):

```bash
./gradlew :app:assembleRelease
```

---

## Ownership & Support

- **Primary Super Admin / Support Email**: `wfund66@gmail.com`
- **Firebase Project ID**: `gen-lang-client-0214443720`
- **Custom Firestore Database ID**: `ai-studio-android-amanahci-fe324317-cadc-44b4-b01b-8d44c18c7437`
- **Developer Credit**: Assam Nasar
