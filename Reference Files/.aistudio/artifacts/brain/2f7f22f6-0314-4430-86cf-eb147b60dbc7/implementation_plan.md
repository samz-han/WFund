# Google Sign-In, Multi-Device Sync & Multi-Admin Access

Add Google Sign-In authentication, real-time multi-device cloud synchronization for both ledger data and compressed document scans, and role-based multi-admin management anchored to Super Admin `kahnsam34@gmail.com`, while preserving an optional local 4-digit quick PIN lock.

---

## User Review & Critical Decisions

> [!IMPORTANT] All core product and security decisions below reflect your confirmed choices and will guide the implementation.

- **Confirmed Decision 1 — Multi-Admin Permissions**: Additional admins invited by `kahnsam34@gmail.com` have full ledger access (members, monthly contributions, loans, repayments, ledger transactions, opening balances, reports, and document scans). Only Super Admin `kahnsam34@gmail.com` can invite, revoke, or view the admin roster, or wipe/reset cloud committee data.
- **Confirmed Decision 2 — Existing Data Migration**: When `kahnsam34@gmail.com` signs in with Google for the first time on this phone, existing local committee records and attached document scans will automatically upload to the cloud fund workspace if the cloud workspace is still empty.
- **Confirmed Decision 3 — Google Sign-In & Local PIN Lock**: Google Sign-In (via Jetpack Credential Manager) acts as the primary identity gate across devices, while admins can optionally enable a fast 4-digit on-device PIN lock for day-to-day unlocking on an already signed-in phone.
- **Confirmed Decision 4 — Document Scan Synchronization**: Both structured ledger records and compressed JPEG joining/loan document scans will sync automatically across authorized admin devices.

---

## 1. Overview & Core Concept

- **What It Does**: Transforms Amanah Circle from a single-phone offline ledger into a synchronized multi-admin committee fund platform. Authorized admins sign in with their Google Account to view and edit the exact same live committee treasury, member register, monthly contribution sheet, interest-free loans, general ledger, and scanned documents across multiple Android devices.
- **Target Audience / Persona**: Committee Super Admin (`kahnsam34@gmail.com`) and trusted co-administrators managing the fund together from separate phones.
- **Key Value**: Eliminates manual file transfers between committee officers, ensures instant consistency when multiple admins record payments or disburse loans, and strictly restricts database access to verified Gmail accounts approved by the Super Admin.

---

## 2. User Experience & Visual Design

- **Key User Flows**:
  1. **Google Sign-In Gate (Unauthenticated State)**:
     - On launch without an active Google session, the app shows the Emerald & Gold Amanah Circle sign-in screen featuring a prominent **"Sign in with Google"** button (Credential Manager interactive flow) plus silent automatic Google sign-in on returning launches.
  2. **Role & Authorization Verification**:
     - Immediately after Google Sign-In succeeds, the app verifies whether the verified Gmail address is `kahnsam34@gmail.com` (**Super Admin**) or an active invited **Co-Admin**.
     - Unauthorized Google accounts see a clear **"Access Restricted"** screen displaying their signed-in email, explaining that only `kahnsam34@gmail.com` or invited committee admins may access the fund, with a **"Switch Google Account / Sign Out"** button.
  3. **First-Launch Cloud Migration (Super Admin)**:
     - If `kahnsam34@gmail.com` signs in when the cloud fund workspace is empty and local device records exist, a live progress banner automatically seeds the cloud workspace with all existing members, rates, contributions, loans, repayments, transactions, treasury balances, and compressed scans.
  4. **Optional Quick PIN Unlock**:
     - Once signed into an authorized Google account, the admin can toggle **"Quick 4-Digit PIN Lock"** inside Settings. When enabled, reopening or locking the app shows the familiar 4-digit PIN keypad for instant local unlock, with a **"Switch Google Account"** option always accessible.
  5. **Manage Admins (Super Admin Only — Settings)**:
     - Only `kahnsam34@gmail.com` sees a **"Manage Committee Admins"** entry in the Settings sheet (with role badge `Super Admin`). Co-Admins see their `Co-Admin` badge and cannot access admin management or cloud data reset.
     - Inside **Manage Committee Admins**, the Super Admin can add a co-admin by Gmail address + optional display label, view active admins, or revoke an admin's access with a confirmation prompt (instantly locking that user out on their next request).
  6. **Live Multi-Device Sync Feedback**:
     - A compact sync status pill in the Dashboard header shows the active admin role (`Super Admin` / `Co-Admin`) and live state (`Synced`, `Syncing...`, or `Offline — Changes queued`).
- **Visual Identity & Theme**:
  - *Aesthetic Direction*: Authoritative Islamic Community Finance — clean Material 3 surfaces with high-contrast numerical hierarchy and clear trust indicators.
  - *Color Palette & Mood*: Preserves the app's centralized Material 3 tokens (`EmeraldPrimary`, `EmeraldPrimaryContainer`, `GoldTertiary`, `LightBackground`, `DarkBackground`, and semantic status colors for Synced / Warning / Error states).
  - *Typography & Hierarchy*: Uses the existing `Typography` scale (`headlineMedium`, `titleMedium`, `bodyMedium`, `labelSmall`) with tabular clarity on financial figures and role chips.
  - *Component Styling & Layout*: Material 3 `ModalBottomSheet`, `AlertDialog`, `ElevatedCard`, `AssistChip` role badges, and 48dp+ touch targets across all sign-in, admin management, and PIN controls.
- **Interactive Feedback & Motion**:
  - Loading spinners inside the Google Sign-In button during Credential Manager resolution, smooth animated state transitions between Sign-In / PIN Lock / Main Register, non-blocking cloud sync progress indicator, and Snackbar/Toast feedback when admins are added/removed or data finishes syncing.

---

## 3. Key Product Decisions & Trade-Offs

- **Decision 1 — Real-Time Cloud Database + Local Cache Mirroring**:
  - *Chosen Approach*: Keep the existing local database as a fast reactive read cache and PDF/reminder engine, paired with a real-time Firestore synchronization engine using the provisioned named Firestore database.
  - *Why*: All existing screens, 10 financial reports, WhatsApp summaries, WorkManager loan-due reminders, and offline reads continue working reliably without rewriting every local UI query, while live snapshot listeners propagate changes across admin phones within seconds.
  - *Alternatives Considered*: Replacing all local queries with direct Firestore UI streams (higher latency offline and major disruption to existing PDF/report calculations).
- **Decision 2 — Email-Keyed Admin Allowlist & Verified Email Rules**:
  - *Chosen Approach*: Store invited co-admins in an email-indexed collection (`/admins/{normalizedEmail}`) managed exclusively by `kahnsam34@gmail.com`, and maintain a bounded `authorizedEmails` allowlist on synced fund documents alongside `request.auth.token.email_verified == true`.
  - *Why*: The Super Admin can pre-authorize a co-admin simply by entering their Gmail address before that person ever installs the app, while security rules enforce verified email identity without expensive cross-document reads on list queries.
  - *Alternatives Considered*: Requiring co-admins to send back a Firebase UID first (adds friction when onboarding non-technical committee treasurers).
- **Decision 3 — Compressed In-Database Scan Sync**:
  - *Chosen Approach*: Downscale/compress synced JPEG scans (up to ~1600px / target <= 600 KB base64) into a dedicated `/funds/{fundId}/scans/{scanId}` Firestore collection and hydrate local scan files on each device automatically.
  - *Why*: Delivers zero-cost automatic scan sync between devices using the provisioned Firestore backend without requiring separate external bucket setup, while keeping documents safely below Firestore's 1 MB document ceiling.
  - *Alternatives Considered*: Syncing scans only via manual Google Drive backups (would leave co-admins without immediate access to joining/loan scan previews).

---

## 4. Technical Architecture & Data Strategy *(Technical Reference)*

- **Architecture & Component Diagram**:

```
┌────────────────────────────────────────────────────────────────────────────┐
│                        MainActivity (Auth Gate Root)                       │
│  ┌──────────────────────┐   ┌───────────────────────┐   ┌───────────────┐  │
│  │  Google Auth Gate    │   │  Role & Access Check  │   │ Optional PIN  │  │
│  │ Credential Manager   │──▶│ Super Admin / Roster  │──▶│  Quick Unlock │  │
│  │ (Sign in w/ Google)  │   │  or Access Restricted │   │   (On-Device) │  │
│  └──────────────────────┘   └───────────────────────┘   └───────┬───────┘  │
└─────────────────────────────────────────────────────────────────┼──────────┘
                                                                  ▼
┌────────────────────────────────────────────────────────────────────────────┐
│                   AmanahViewModel (Keyed / Auth-Scoped)                    │
│  ┌─────────────────────────────┐      ┌─────────────────────────────────┐  │
│  │ Local Ledger & Reports Repo │◀────▶│    Firestore Sync Repository    │  │
│  │ (SQLite/Room Cache + PDF)   │      │ (Named Enterprise Database ID)  │  │
│  └─────────────────────────────┘      └────────────────┬────────────────┘  │
└────────────────────────────────────────────────────────┼───────────────────┘
                                                         ▼
┌────────────────────────────────────────────────────────────────────────────┐
│                Cloud Firestore (Provisioned Named Database)                │
│  /admins/{email}   /users/{uid}   /funds/{fundId}/meta/treasury            │
│  /funds/{fundId}/{members, contributions, rates, loans, repayments, txns}  │
│  /funds/{fundId}/scans/{scanId}  (Compressed JPEG Base64 + Metadata)       │
└────────────────────────────────────────────────────────────────────────────┘
```

- **Data Model & State**:
  - **`AdminEntry` (`/admins/{emailLower}`)**: `email`, `displayName`, `role` (`"admin"`), `active` (`Boolean`), `addedByEmail`, `createdAt`, `updatedAt`. Only readable by authorized admins and writable only by `kahnsam34@gmail.com`.
  - **`UserProfile` (`/users/{uid}`)**: `uid`, `email`, `displayName`, `lastLoginAt`, `updatedAt`. Strictly owner-scoped (`request.auth.uid == uid`), with no self-assigned privilege fields.
  - **`FundRoot` (`/funds/main_committee`) & Subcollections**:
    - `meta/treasury`: Opening/current cash & bank balances, initialization state, `authorizedEmails` (bounded list), `updatedAt`, `updatedByEmail`.
    - `members/{memberId}`, `contribution_rates/{rateId}`, `contributions/{contributionId}`, `loans/{loanId}`, `loan_repayments/{repaymentId}`, `transactions/{transactionId}`: Exact mirror of local entities using deterministic numeric IDs as document IDs, server timestamps (`FieldValue.serverTimestamp()`), and `authorizedEmails` for rule-aligned list queries.
    - `scans/{scanId}`: `scanKey` (`member_<id>` or `loan_<id>`), `entityType`, `entityId`, `fileName`, `jpegBase64` (size-capped), `authorizedEmails`, `updatedAt`.
- **Interactive Component & State Mapping**:
  - **Sign-In Screen (`GoogleSignInButton` / Silent Auto Sign-In)**: Uses `GetSignInWithGoogleOption` with `R.string.default_web_client_id` for interactive login and `GetGoogleIdOption` for silent startup sign-in; handles `GetCredentialCancellationException` cleanly without hanging loading spinners.
  - **Authorization Resolver**: Listens to `FirebaseAuth.AuthStateListener` + verified admin lookup; gates all Firestore collection snapshot listeners behind an authenticated, verified admin state (`key(uid)`) and tears down listeners cleanly inside `NonCancellable` on sign-out.
  - **Bidirectional Mutation & Snapshot Pipeline**: Local repository mutations persist locally and enqueue/commit atomic Firestore updates returning `Result<Unit>` with structured error logging (`handleFirestoreError`). Incoming Firestore snapshots reconcile into the local cache cleanly without feedback loops, updating sync state (`Synced`, `Syncing`, `Error`) in `ViewModel`.
  - **Super Admin Management Sheet**: Validates normalized Gmail inputs, updates `/admins/{emailLower}`, synchronizes `authorizedEmails` across active fund documents in batched writes, and enforces client + rule-level restrictions so Co-Admins never trigger unauthorized admin edits.
  - **Security Safeguards**:
    - All Firestore rules require `request.auth != null` and `request.auth.token.email_verified == true` so unverified email accounts cannot spoof `kahnsam34@gmail.com` or invited admin emails.
    - Super Admin privileges (`kahnsam34@gmail.com`) and Co-Admin privileges (`/admins/{emailLower}`) are enforced on the backend by hardened `firestore.rules` with schema validation, strict field allowlists, size limits, and immutable creation fields—and verified against a local Firestore emulator test suite before deployment.
    - Signing out clears Jetpack Credential Manager state, cancels active Firestore snapshot listeners before auth sign-out, and preserves optional device-local quick PIN settings without leaking admin privileges across accounts.
