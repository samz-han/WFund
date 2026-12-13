# Amanah Circle

**Interest-Free Loans and Committee Fund** — offline-only single-device administrator ledger for Android built with Kotlin, Jetpack Compose (Material 3), and Room.

> All data stays on this phone. Nothing is sent online.

---

## Features

- **Administrator Security**: 4-digit quick PIN and email/password login, PBKDF2-HMAC-SHA256 password/PIN hashing, 5-attempt / 60-second lockout on login and sensitive settings actions, and a one-time recovery code flow.
- **Dashboard & Treasury**: Live Cash in Hand, Bank Account, Total Available Funds, monthly collection progress bar, and upcoming/overdue installment alerts.
- **Member Register & Joining Forms**: Add, edit, exit/settle, rejoin with rate-history back-payments for missed months, and delete unused members; select custom joining dates and contribution start months (including same-month start with automatic past-month unpaid rows); default monthly contribution of Rs. 2,000 for new committees; attach, zoom, download (JPEG), replace, or share (Combined PDF or Image + Details) high-resolution color camera/gallery joining form scans; generate printable PDF joining forms; handle multi-month late-joiner lump sums using historical monthly rates.
- **Monthly Contributions & Auto-Split Payments**: Record full, partial, or extra payments per month; automatic split between monthly contribution dues and active loan installments; safe edit, correction debits, and month payment clearing with preview confirmation.
- **Interest-Free Loans & Loan Forms**: Disburse, repay, edit, and delete loans with due-date tracking and full repayment history; generate one-page printable Loan Form PDFs (with amount in figures and English words, terms, and borrower/administrator/witness signature lines); attach, zoom, download (JPEG), replace, remove, or share (Combined PDF or Image + Details) high-resolution signed loan form scans.
- **General Ledger**: Filterable Cash, Bank, Contribution, Loan, and Transfer ledger entries with safe edit previews, non-mutating destructive previews, and balance/settlement safeguards.
- **Exit & Settlement**: Automatic reconciliation of unsettled paid contributions against outstanding loans (refund or shortfall collection) with locked settled history.
- **PDF Reports & WhatsApp Summaries**: 10 structured financial reports, individual running-balance member statements, and paginated PDF generation with zero overlapping columns.
- **Due-Date Notifications**: Daily 9:00 AM scheduled checks, configurable lead days (1–7 days), deep-link navigation to Loans, permission status guidance, and automatic rescheduling after device reboot (`BOOT_COMPLETED`).
- **Offline & Google Drive Backup & Restore**: Export and restore `.zip` archives (database JSON + attached member & loan document scans) or raw JSON locally, or connect Google Drive (`drive.file` scope) to upload, browse, and restore up to 5 dated `.zip` snapshots in the visible `"Amanah Circle Backups"` folder with optional daily WorkManager auto-backup, staging protection, and Level 2 overwrite confirmation.
- **Destructive Action Safeguards**: Unified confirmation dialogs showing exact target details, live calculated repository impact previews, upfront refusal reasons, and extra acknowledgement checkboxes for irreversible actions.
- **GitHub Automated APK Releases & Update Checker**: GitHub Actions automatically tests, builds, and updates the downloadable `.apk` in GitHub Releases on every push to `main` (updating the `latest` release) and on version tags (`v*`). In **Settings -> About & Updates**, enter your `owner/repo` slug to check GitHub Releases for newer versions and open the APK download link in your browser.

---

## Build & Test Instructions

- **Package / Application ID**: `com.amanahcircle.app`
- **Version**: `1.0.0` (`versionCode = 1`)
- **Min / Target / Compile SDK**: `24` / `36` / `36`

### GitHub Auto-Update APK Setup

1. Push this project to a GitHub repository with `main` as your default branch.
2. On every push to `main` or `v*` tag (e.g. `v1.0.1`), `.github/workflows/build-release-apk.yml` automatically runs unit tests, builds an APK, and updates the GitHub Release asset.
3. By default, the workflow falls back to building a signed Debug APK (`amanah-circle-v<version>-debug.apk`). To publish signed Release APKs automatically, add these three Repository Secrets under **Settings -> Secrets and variables -> Actions** on GitHub:
   - `KEYSTORE_BASE64`: Base64-encoded `.jks` keystore (`base64 -w0 my-upload-key.jks`)
   - `STORE_PASSWORD`: Keystore password
   - `KEY_PASSWORD`: Upload key (`upload` alias) password

### Local Commands

Run the full JVM / Robolectric test suite:

```bash
gradle :app:testDebugUnitTest
```

Build the installable debug APK (`app/build/outputs/apk/debug/app-debug.apk`):

```bash
gradle :app:assembleDebug
```

Run release Kotlin compilation & R8 shrinking verification:

```bash
gradle :app:compileReleaseKotlin :app:minifyReleaseWithR8
```

Build release APK (requires release keystore environment variables `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`):

```bash
gradle :app:assembleRelease
```

---

## Developer

- **Name**: Assam Nasar
- **Email**: Kahnsam34@gmail.com
- **Privacy**: All ledger data stays on this phone unless you connect Google Drive backups or check GitHub Releases.
