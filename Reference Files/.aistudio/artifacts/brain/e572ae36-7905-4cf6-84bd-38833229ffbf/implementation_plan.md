# Amanah Circle — Final Round Hardening, Destructive Warnings & Release Plan

This updated plan combines all final-round bug fixes, developer attribution, terminology updates, scale/lifecycle hardening, and **v1.0.0** release preparation with a unified, two-level **destructive confirmation system** powered by non-mutating repository previews—keeping every existing screen layout intact and adding no new screens or tabs.

---

### User Review & Critical Decisions

> [!IMPORTANT] All confirmed preferences from Phase 1 and the revised warning rules are locked in below.

- **Confirmed Decision 1 — Terminology Replacement**: Every remaining mention of `"Qarz-e-Hassana"` (and shorthand `"Qarz"`) across UI, reports, PDFs, WhatsApp templates, and metadata will be replaced with **"Interest-Free Loans and Committee Fund"** phrasing tailored naturally to each screen.
- **Confirmed Decision 2 — Notification Permission Timing**: The notification runtime permission prompt will trigger automatically on the **Dashboard after login** (when reminders are enabled) and remain accessible inside **Reminder Settings**, with an inline status note when permission is denied.
- **Revised Confirmation Architecture — Unified Destructive Dialog & Real Previews**: One shared `DestructiveConfirmDialog` will gate every delete, clear, remove, overwrite, and permanent-change action using live database previews computed without mutating state, refusing invalid actions *inside* the dialog before confirmation.
- **Preservation Commitment**: Screen layouts, Material 3 styling, navigation structure, and project signing configurations remain unchanged.

---

### 1. Overview & Core Concept

- **What It Does**: Amanah Circle is an offline, single-device Android committee and interest-free loan register managing members, late joiners, monthly contributions, rate history, loan disbursements and repayments, exit settlements, rejoins, ledger adjustments, multi-report PDFs, and PIN/password/recovery-code-protected local backups.
- **Target Persona**: A single committee administrator handling community funds locally on one phone where accidental deletions, overwrites, or corrupt restores can permanently distort cash and member records.
- **Key Value of This Round**: Prevents accidental financial or file loss with clear two-level previews, fixes every subtle rate/ledger/backup/lifecycle edge case, prepares scale performance (100 members, 5,000 ledger rows, 1,000-row PDF), strips network permissions and unused/test-only hooks, and ships an R8-minified `1.0.0` release build.

---

### 2. User Experience & Destructive Warning Design

Existing screens keep their current layout and components; all destructive, clearing, removal, and overwrite flows route through a single cohesive confirmation dialog:

- **One Shared `DestructiveConfirmDialog`**:
  - Displays a prominent red warning icon and title, an item summary card identifying the exact target (**member name, amount, date, and action/entry type**), a concrete **"What will happen"** bulleted breakdown returned directly from the repository, and the explicit warning `"This cannot be undone."`
  - **Highlighted Default Cancel**: `"Cancel"` renders as the prominent filled default action button; the destructive confirm action renders with red error styling and action-specific text (e.g., `"Delete loan"`, `"Delete entry"`, `"Clear payment"`, `"Reactivate member"`, `"Apply new rate"`, `"Remove document"`, `"Restore backup"`).
  - **Dismiss & Anti-Double-Tap Safety**: Pressing system Back or tapping outside cancels cleanly with zero changes. Once confirmed, an internal busy flag immediately disables the confirm button so rapid double-taps cannot execute an action twice.
  - **Upfront Refusal Inside the Dialog**: When a repository preview determines an operation would fail (already settled on member exit, would make Cash or Bank negative, correction debit entries exist, loan has a repayment this month, or a backup comes from a newer database version/corrupt payload), the dialog renders the exact refusal reason inside an error banner and disables the confirm button immediately—never waiting until after the tap.
  - **Post-Action Confirmation Toast/Snackbar & Clean Cancel**: Successful actions display a concise confirmation message stating what was completed; cancelling changes zero database records or local files.

- **Two Confirmation Levels Across the App**:
  - **Level 1 — Confirm with Concrete Details**:
    - Deleting a single ledger entry that does not modify a loan or contribution (cash/bank deposits, standard withdrawals, transfers, other income).
    - Deleting an unused member (zero payments/loans; warns if their attached scan will also be deleted).
    - Clearing a month's payment.
    - Reactivating (rejoining) an exited member.
    - Changing the monthly contribution rate.
    - Removing a member's attached document scan (`"Remove the scanned joining form? The file will be deleted from this phone."`).
  - **Level 2 — Checkbox Gate (`"I understand this cannot be undone"`) Required**:
    - Deleting a loan along with its `N` repayments.
    - Deleting any ledger entry that changes a loan or a contribution (contribution receipts, loan repayments, loan disbursements, `"Contribution adjustment (debit)"` entries, plus exit settlement entries which display their refusal reason).
    - Member exit and settlement.
    - Restoring a backup (ZIP or JSON), which also provides an **"Export a backup of current data first"** button directly inside the confirmation dialog.
  - **Existing Reset Flow Preserved**: `"Reset All Data"` keeps its existing PIN verification, `"Export backup first"` button, `"RESET"` typed confirmation, and `"Also reset login"` checkbox.

- **Additional Delete / Clear / Remove / Overwrite Actions Found App-Wide**:
  A codebase-wide audit identified these extra destructive or overwriting actions that currently lack unified two-level warnings or upfront refusal banners:
  1. **Replacing an Existing Document Scan** (gallery or camera replacement on a member who already has a saved joining form): Upgraded to **Level 1** confirmation before deleting the previous scan file and overwriting the URI (newly picked replacement photo is staged and discarded if cancelled).
  2. **Editing / Overwriting a Past Monthly Payment** (from the Monthly Register edit dialog): Upgraded from a plain text alert to **`DestructiveConfirmDialog` (Level 1)** backed by live preview deltas and upfront refusal checks (e.g., settled on exit or negative treasury).
  3. **Editing / Overwriting a Ledger Transaction** (from the Ledger edit dialog): Upgraded to **`DestructiveConfirmDialog`** (Level 1 for deposits/withdrawals/transfers/income; Level 2 for contribution/loan-altering edits or unified preview with upfront refusal inside the dialog) showing exact treasury and member/loan balance changes.
  4. **Regenerating a New Recovery Code** (invalidates the previously written-down recovery code): Added an explicit **Level 1** overwrite warning (`"Your previous recovery code will permanently stop working"`) after PIN verification so an admin cannot accidentally invalidate a stored backup code.

- **Developer Attribution, Footer, Permission Note & README**:
  - **About Dialog in Settings**: Adds an **About** item in the Settings sheet displaying `"Amanah Circle"`, `"Version ${BuildConfig.VERSION_NAME}"`, `"Developed by Assam Nasar"`, tappable email `Kahnsam34@gmail.com` (`mailto:` intent), and `"All data stays on this phone. Nothing is sent online."`
  - **Login & First-Setup Footer**: Subtle `"Developed by Assam Nasar"` footer at the bottom of the authentication screen (never added to PDFs, reports, or joining forms).
  - **Reminder Settings Permission Status**: Live lifecycle check displays a clear note whenever notification permission is denied, with a button to grant permission or open app settings; boot receiver reschedules reminders automatically after device reboot.

---

### 3. Key Product Decisions & Trade-Offs

- **Decision 1 — Pure Non-Mutating Preview Layer**:
  - *Chosen Approach*: Add read-only repository preview functions (`previewDeleteTransaction`, `previewDeleteLoanWithRepayments`, `previewDeleteMember`, `previewClearMonthlyContribution`, `previewMonthlyPaymentUpdate`, `previewReactivateMember`, `previewChangeMonthlyAmount`, `previewSettleMemberExit`, `previewRestoreBackup`, `previewRemoveMemberDocument`, and enhanced `previewEditTransaction`) returning a unified `DestructivePreview` model (`itemDetails`, `effects`, `level`, `confirmLabel`, `refusalReason`).
  - *Why*: Guarantees the preview shown to the user is computed from the exact same balance, contribution-cap, exit-settlement, and schema-version rules that govern execution, ensuring warnings match real mutations and refusals appear immediately.
  - *Alternatives Considered*: Putting calculation logic in Compose UI strings; rejected because UI duplication drifts from transaction validation rules.

- **Decision 2 — Rate History Baseline Seeding**:
  - *Chosen Approach*: When `changeMonthlyAmount` runs while `contribution_rates` is empty, first insert a baseline row (`"0000-01"`, current effective rate or default `1,000`), then insert the new future rate row. Also ensure late-joiner missed months default to historical per-month rates from `contribution_rates`.
  - *Why*: Prevents a scheduled future rate increase (e.g., `1,000 -> 1,500` two months ahead) from retroactively inflating past and current months via earliest-row fallback.

- **Decision 3 — Staged ZIP/JSON Backup Validation & Strict Version Check**:
  - *Chosen Approach*: Parse/validate backup JSON (`"app": "Amanah Circle"`, version `1..4`, valid structural types) and extract ZIP document images into a temporary staging folder *before* presenting the confirmation dialog or touching live files. Refuse newer DB versions (`> 4`), prevent binary ZIP bytes from falling back to UTF-8 text parsing, remap restored document file paths to the local directory after DB restore commits, and delete staging files on cancel or completion.
  - *Why*: Ensures a corrupt, empty, or incompatible backup file can never corrupt existing records or overwrite member document scans.

- **Decision 4 — End-to-End Financial Guards & Scale Performance**:
  - *Chosen Approach*:
    - Block deleting earlier loan repayments or disbursements on any exit-settled loan (preventing a settled loan from reopening as `ACTIVE`); apply backing-entry cap checks on adjustment debit edits; guard against double-exiting an already exited member and negative opening balances or invalid loan duration/installments.
    - Align Report 7 & 8 in-app previews (excluding `LOAN_SETTLED`) and WhatsApp member statements (using settled figures from `getMemberStatement`) with PDF exports.
    - Add `key` parameters to all `LazyColumn`/`LazyRow` item lists, memoize filtered lists, batch-check existing month rows during monthly initialization, and move all PDF generation and backup/restore I/O onto background IO dispatchers.
    - Persist dynamic late-joiner map state and dialog states via `rememberSaveable`, while keeping authentication strictly in-memory so process kill always locks back to the login screen.

- **Decision 5 — Clean Audit, Zero Network Permissions & R8 Release Build**:
  - *Chosen Approach*: Remove test-only credential seeding hooks from production auth classes, delete dead UI/credential methods, remove `printStackTrace` calls, strip `INTERNET` and `ACCESS_NETWORK_STATE` permissions plus unused Firebase/network client dependencies, set `exportSchema = true` with committed Room v4 schema JSON, set `versionCode = 1` and `versionName = "1.0.0"`, and enable release `isMinifyEnabled = true` and `isShrinkResources = true` with Room keep rules.

---

### 4. Technical Architecture & Data Strategy

```
┌─────────────────────────────────────────────────────────────────────────┐
│                   Auth Gate (Locked Always on Kill)                     │
│  Login / Setup Footer: "Developed by Assam Nasar"                       │
└────────────────────────────────────┬────────────────────────────────────┘
                                     │ Unlocked
                                     ▼
┌─────────────────────────────────────────────────────────────────────────┐
│                Compose Screens & Settings (Unchanged UI)                │
│  - Dashboard -> Notification Permission Prompt after Login              │
│  - Settings Sheet -> Reminder Settings (live denied note) + About       │
│  - Any Destructive / Overwrite Trigger                                  │
│        └──► Non-Mutating Repo Preview (with Refusal Check)              │
│                 └──► Shared DestructiveConfirmDialog                    │
│                       • Highlighted Cancel | Back/Outside Cancels       │
│                       • Level 1: Real Effects + Single-Tap Guard       │
│                       • Level 2: + "I understand..." Checkbox Gate      │
│                       • Restore adds: "Export backup first" Button      │
└──────────────────┬───────────────────────────────────┬──────────────────┘
                   │ Confirmed                         │ Cancelled
                   ▼                                   ▼
┌──────────────────────────────────────┐   ┌──────────────────────────────┐
│ Atomic Room DB & IO Execution Layer  │   │ Zero DB/File Mutation        │
│  - Single Transaction Mutations      │   │ Staged temp files discarded  │
│  - Staged Zip Restore Swap           │   └──────────────────────────────┘
│  - Base "0000-01" Rate Seeding       │
│  - Dispatchers.IO PDF & JSON Export  │
│  - Confirmation Toast / Snackbar     │
└──────────────────────────────────────┘
```

#### Concrete Verification & Test Plan

All existing tests will remain passing, plus dedicated unit and Robolectric Compose tests covering every fix and safeguard:
1. **Destructive Warnings & Previews**:
   - Triggering every Level 1 & Level 2 destructive action (ledger delete, loan + N repayments delete, unused member delete, clear month payment, reactivate member, change rate, exit settlement, backup restore, document scan removal/replacement, ledger/payment edit, recovery code regeneration) opens `DestructiveConfirmDialog` without changing data upfront.
   - Cancelling (Cancel button, Back, outside dismiss) leaves DB, balances, and files completely untouched; confirming executes once (double-tap blocked) and shows a completion message.
   - Each repository preview's bulleted consequences (`Cash/Bank` deltas, deleted repayment counts, contribution status, loan reopen balance) match the actual resulting DB state.
   - Refused actions (settled on exit, negative treasury balance, adjustment entries present, loan repayment in month, newer backup version) surface the refusal reason immediately inside the dialog with Confirm disabled.
2. **Rate History, Flow Fixes, Performance & Lifecycle**:
   - Fresh DB rate test (`1,000 -> 1,500` two months ahead preserves `1,000` for past, current, and late-joiner months).
   - Corrupt/empty/newer-version (`v5`) backup restore refusal without altering live DB or `member_documents`.
   - Rotation/process-death persistence of form inputs and guaranteed lock-on-kill (`!isAuthenticated`).
   - 100-member, 5,000-ledger-row, and 1,000-row PDF margin & performance verification.
   - Zero `"Qarz-e-Hassana"` occurrences, notification denied note + `BOOT_COMPLETED` alarm reschedule, About details & version `1.0.0`, exported Room schema, release R8 build, and full `testDebugUnitTest` pass.
