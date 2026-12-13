# Amanah Circle — Qarz-e-Hassana (Admin Management App)

A streamlined, private administrator-only financial register and ledger application for managing interest-free Qarz-e-Hassana mutual community funds: monthly contributions, loans, repayments, member joining documents, treasury balances, and instant WhatsApp reporting.

## User Review & Critical Decisions

> [!IMPORTANT]
> The architectural and access choices confirmed through your responses have been integrated into this plan:
> - **Authentication Flow**: Dual-mode administrator access with Email/Password login paired with a fast 4-digit PIN / Biometric unlock for session resumption.
> - **Data Storage & Sync**: Local-first Room SQLite architecture ensuring instant offline response time and guaranteed local data ownership, coupled with manual and automatic cloud backup and export to Firebase.
> - **Initial Setup**: Starts with a clean empty database and an interactive Opening Balance Setup Wizard to initialize Cash and Bank treasury funds.

- **Confirmed Decision 1**: Dual Admin Authentication (Email/Password + Quick PIN). Public member registration and member portals are completely removed.
- **Confirmed Decision 2**: Local-first Room database with structured JSON/SQLite backup & restore and Firebase Cloud Sync.
- **Confirmed Decision 3**: Clean state on launch with Opening Balance Setup Wizard (Cash in Hand & Bank Balances).
- **Confirmed Decision 4**: Emerald Green fintech theme (`#006C4C`) in high-contrast light mode with clear typography, accessible touch targets ($\ge 48\text{dp}$), and native WhatsApp text sharing.

---

## 1. Overview & Core Concept

### What It Does
**Amanah Circle** replaces complicated spreadsheets and multi-role administrative overhead with a clean, digital financial ledger. It tracks active community members, manages monthly Qarz-e-Hassana contributions, logs interest-free loans and repayments, maintains separate cash and bank treasury balances, archives scanned member joining agreements, and generates instant WhatsApp notices and formatted PDF reports.

### Target Audience & Persona
- **Fund Administrators**: Mosque, family, or community committee treasurers who collect contributions, disburse interest-free loans, monitor unpaid members, and report fund health transparently.
- **Usage Model**: Single-device or primary-admin management with secure PIN protection. Zero member-facing logins or confusing multi-step approval workflows.

### Key Value
- **Zero Calculation Errors**: Exact integer-based PKR math prevents floating-point rounding discrepancies across treasury balances, loans, and partial payments.
- **Rapid Operations**: High-speed payment recording with pre-filled monthly amounts, one-tap "Mark Paid", and zero-latency local queries.
- **Direct Transparency**: One-tap WhatsApp sharing of monthly payment reminders, unpaid member lists, financial summaries, and individual member statements without requiring paid API gateways.

---

## 2. User Experience & Visual Design

### Key User Flows

```
┌────────────────────────────────────────────────────────────────────────┐
│                        ADMINISTRATOR JOURNEY                           │
└────────────────────────────────────────────────────────────────────────┘
                                    │
                         [Admin Authentication]
                      (Email/Password or 4-digit PIN)
                                    │
                                    ▼
                      [First Launch Wizard (If Empty)]
                    Set Initial Cash & Bank Balances
                                    │
                                    ▼
       ┌────────────────────────────┴────────────────────────────┐
       │                 5-SECTION BOTTOM NAVIGATION             │
       ▼                            ▼                            ▼
 ┌───────────┐    ┌───────────┐    ┌───────────┐    ┌───────────┐    ┌───────────┐
 │ Dashboard │    │  Members  │    │   Loans   │    │Transactions│   │  Reports  │
 └─────┬─────┘    └─────┬─────┘    └─────┬─────┘    └─────┬─────┘    └─────┬─────┘
       │                │                │                │                │
       ▼                ▼                ▼                ▼                ▼
 - Cash/Bank Bal  - Member List    - Active Loans   - Unified Ledger - 10 Reports
 - Month Progress - Joining Scan   - Give Loan      - Cash/Bank Dep  - View In-App
 - Quick Actions  - Statement View - Repayments     - Inter-Transfers- PDF Export
 - Unpaid Count   - WhatsApp Share - Auto-Complete  - Edit/Delete    - WhatsApp Share
```

1. **Authentication & First Launch**:
   - Secure login screen with Email/Password or quick 4-digit PIN keypad with biometric option.
   - If database is uninitialized, the **Opening Balance Wizard** prompts for Cash on Hand and Bank Account starting balances.
2. **Dashboard Overview**:
   - High-level metric cards: Total Active Members, Cash Balance, Bank Balance, Total Available Funds, Outstanding Loans, and Current Month Collection Progress.
   - Quick Action bar: *Add Member*, *Record Payment*, *Give Loan*, *Record Repayment*, *Share Monthly Report*.
   - Breakdown chips: Paid, Partial, and Unpaid counts with direct drill-down.
3. **Member Directory & Profile**:
   - Searchable member list by name or phone number.
   - Member profile displaying contribution history, active loans, and total contributed.
   - **Joining Form / Documents**: Upload document scan/photo from phone gallery or camera via zero-permission Photo Picker, with full-screen image viewer and replace option.
   - One-tap WhatsApp financial statement generator.
4. **Monthly Contribution Matrix**:
   - Month picker (e.g., November 2026) showing all active members with contribution status badges (Paid / Partial / Unpaid).
   - Instant "Mark Paid" button and "Record Partial" dialog with payment method selector (Cash, Bank Transfer, Easypaisa, JazzCash, Other).
5. **Loan Management & Repayments**:
   - Tabbed view: *Active Loans* and *Completed Loans*.
   - New loan disbursement form with monthly installment calculation and duration.
   - Repayment logging modal that automatically decrements outstanding balance, credits treasury, and marks loan completed when balance hits zero (with strictly 0% interest).
6. **Unified Transaction Register**:
   - Chronological financial ledger covering contributions, loan disbursements, repayments, cash/bank deposits, withdrawals, and inter-account transfers.
   - Search by member and filter by type and payment method.
7. **Reporting & WhatsApp Sharing**:
   - Dedicated report hub for 10 standardized financial summaries.
   - In-app preview, formatted text WhatsApp sharing, and native Android PDF generation.

### Visual Identity & Theme

- **Aesthetic Direction**: Clean, authoritative modern fintech. Calm, trustworthy, and ultra-readable.
- **Color Palette**:
  - Primary: Emerald Green (`#006C4C`) — represents trust, prosperity, and Islamic mutual finance.
  - Primary Container: Soft Emerald Tint (`#D2F8E0`) — for status badges and selected navigation items.
  - On Primary: Pure White (`#FFFFFF`).
  - Background & Surface: Off-White / Pure White (`#FBFDF9` / `#FFFFFF`) for crisp contrast and low glare.
  - Surface Variant & Outlines: Subtle cool gray (`#E1E4DF` / `#717971`).
  - Status Indicators: Paid Green (`#1B873F`), Partial Amber (`#C07800`), Unpaid Crimson (`#BA1A1A`).
- **Typography & Hierarchy**:
  - Display & Key Numbers: Bold tabular numerals for monetary values (e.g. `Rs. 85,000`) to guarantee aligned columns.
  - Body & Labels: Clean, legible sans-serif with accessible line-heights and touch targets $\ge 48\text{dp}$.
- **Layout Density**:
  - Compact, high-information-density cards with 8dp grid spacing to allow administrators to scan 10–15 members per screen without fatigue.

---

## 3. Key Product Decisions & Trade-Offs

### Decision 1: Local-First Room Architecture with Automated Firebase Sync
- **Chosen Approach**: Store all records in a local Room SQLite database with full offline capability, paired with automated and manual JSON/Firebase cloud synchronization and backup/restore.
- **Why**: Community administrators frequently record contributions in areas with patchy internet or during in-person mosque meetings. Local-first ensures zero latency, instantaneous data entry, and zero risk of data loss. Cloud synchronization provides peace of mind against device loss.
- **Alternatives Considered**: Direct Firestore-only was rejected to eliminate network round-trips and loading spinners during rapid data entry.

### Decision 2: Native Android Intent Sharing for WhatsApp
- **Chosen Approach**: Use Android's native `Intent.ACTION_SEND` with formatted plain-text and PDF attachments.
- **Why**: Zero subscription costs, zero third-party messaging API dependencies, and complete privacy. The administrator maintains personal control over which WhatsApp chat or broadcast group receives the notice.
- **Alternatives Considered**: Paid WhatsApp Business API or automated SMS gateways were rejected due to costs, complexity, and unnecessary verification hurdles.

### Decision 3: Document Storage via App-Private Storage & File URI
- **Chosen Approach**: Store member joining form photos and scans in encrypted app-private internal storage (`context.filesDir/documents/`) with local path references stored in the member entity.
- **Why**: Instant image loading without consuming cloud bandwidth, full privacy protection against device gallery indexers, and compliance with zero-permission Google Play photo picking policies.

### Decision 4: Safe Long-Integer Financial Mathematics
- **Chosen Approach**: All monetary amounts are represented and calculated as 64-bit integer values in Pakistani Rupees (PKR).
- **Why**: Completely eliminates IEEE 754 floating-point rounding errors (e.g., `0.1 + 0.2 = 0.30000000000000004`) across rolling ledger balances and partial payment subtractions.

---

## 4. Technical Architecture & Data Strategy

### System Architecture & Data Flow

```
┌────────────────────────────────────────────────────────────────────────┐
│                          PRESENTATION LAYER                            │
│  MainActivity ── Scaffold ── Custom M3 Bottom Navigation               │
├──────────────┬──────────────┬──────────────┬──────────────┬────────────┤
│  Dashboard   │   Members    │    Loans     │ Transactions │  Reports   │
│    Screen    │    Screen    │    Screen    │    Screen    │   Screen   │
└──────┬───────┴──────┬───────┴──────┬───────┴──────┬───────┴─────┬──────┘
       │              │              │              │             │
       ▼              ▼              ▼              ▼             ▼
┌────────────────────────────────────────────────────────────────────────┐
│                           VIEWMODEL LAYER                              │
│  MainViewModel / FinanceViewModel                                     │
│  - StateFlow<DashboardUiState>   - StateFlow<MembersUiState>           │
│  - StateFlow<LoansUiState>       - StateFlow<TransactionsUiState>      │
└──────────────────────────────────┬─────────────────────────────────────┘
                                   │
                                   ▼
┌────────────────────────────────────────────────────────────────────────┐
│                          REPOSITORY LAYER                              │
│  FinanceRepository                                                     │
│  - Handles ACID transactions (e.g., Repay loan -> update balance)     │
│  - Backup & Restore Serializer (JSON export/import)                    │
│  - WhatsApp Text Formatters                                            │
│  - Document File Manager (Member Joining Scan I/O)                    │
└──────────────┬───────────────────────────────────┬─────────────────────┘
               │                                   │
               ▼                                   ▼
┌───────────────────────────────┐   ┌────────────────────────────────────┐
│      LOCAL PERSISTENCE        │   │        CLOUD BACKUP & AUTH         │
│  AppDatabase (Room SQLite)    │   │  Firebase Backup / JSON Export     │
│  - MemberDao                  │   │  - Auth / Admin PIN State          │
│  - LoanDao & RepaymentDao     │   │  - Cloud Backup Document           │
│  - ContributionDao            │   │  - Local JSON Export / Import      │
│  - TransactionDao             │   └────────────────────────────────────┘
│  - TreasuryBalanceDao         │
└───────────────────────────────┘
```

### Data Model & Entity Specifications

```kotlin
// 1. Member Entity
@Entity(tableName = "members")
data class MemberEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fullName: String,
    val phoneNumber: String,
    val cnic: String? = null,
    val joiningDate: Long, // timestamp
    val monthlyContribution: Long, // PKR integer
    val isActive: Boolean = true,
    val documentScanUri: String? = null, // local internal path
    val remarks: String? = null
)

// 2. Monthly Contribution Entity
@Entity(tableName = "contributions")
data class ContributionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val memberId: Long,
    val yearMonth: String, // "YYYY-MM" e.g. "2026-11"
    val amountDue: Long,
    val amountPaid: Long,
    val paymentDate: Long?,
    val paymentMethod: String, // CASH, BANK_TRANSFER, EASYPAISA, JAZZCASH, OTHER
    val status: String, // PAID, UNPAID, PARTIAL
    val remarks: String? = null
)

// 3. Loan Entity
@Entity(tableName = "loans")
data class LoanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val memberId: Long,
    val loanAmount: Long,
    val disbursementDate: Long,
    val loanReason: String? = null,
    val monthlyInstallment: Long,
    val durationMonths: Int,
    val paymentMethod: String, // CASH, BANK
    val totalRepaid: Long = 0,
    val status: String = "ACTIVE", // ACTIVE, COMPLETED
    val remarks: String? = null
)

// 4. Loan Repayment Entity
@Entity(tableName = "loan_repayments")
data class LoanRepaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val loanId: Long,
    val memberId: Long,
    val amount: Long,
    val repaymentDate: Long,
    val paymentMethod: String,
    val remarks: String? = null
)

// 5. Transaction Ledger Entity
@Entity(tableName = "transactions")
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String, // CONTRIBUTION, LOAN_DISBURSEMENT, LOAN_REPAYMENT, CASH_DEPOSIT, BANK_DEPOSIT, CASH_WITHDRAWAL, BANK_WITHDRAWAL, TRANSFER_CASH_TO_BANK, TRANSFER_BANK_TO_CASH, OTHER_INCOME
    val amount: Long,
    val transactionDate: Long,
    val memberId: Long? = null,
    val paymentMethod: String,
    val description: String,
    val remarks: String? = null
)

// 6. Treasury State
@Entity(tableName = "treasury_balances")
data class TreasuryEntity(
    @PrimaryKey val id: Int = 1,
    val cashBalance: Long = 0,
    val bankBalance: Long = 0,
    val isInitialized: Boolean = false
)
```

### Business Logic & Integrity Safeguards

1. **Treasury Invariant Enforcement**:
   - Monthly contribution $\rightarrow$ increases selected account (Cash or Bank).
   - Loan disbursement $\rightarrow$ decreases selected account. Disallowed if insufficient treasury balance.
   - Loan repayment $\rightarrow$ increases selected account; decrements outstanding loan amount.
   - Cash $\leftrightarrow$ Bank transfer $\rightarrow$ atomic swap between balances; net treasury balance remains unchanged.
2. **Contribution Rule Adherence**:
   - Contribution amount modifications apply exclusively to future months (`yearMonth > currentMonth`). Historical records remain intact.
   - New members begin payments on the month after joining date. No prorating for the joining month.
3. **Safe Deletion & Editing**:
   - Deleting or editing any financial transaction triggers an atomic balance reversal and recalculation.
   - Explicit confirmation dialogs before modifying or removing financial entries.

---

## 5. Verification Plan

### Automated & Compilation Checks
- **Build & Compilation**: Run `compile_applet` to verify clean build with KSP, Room 2.7.0, and Jetpack Compose BOM.
- **Unit & Logic Tests**: Verify `FinanceRepository` calculation logic:
  - Exact balance reconciliation across simulated contribution receipts and loan disbursements.
  - Verification that Cash-to-Bank transfers do not inflate total available funds.
  - Loan completion trigger when `totalRepaid == loanAmount`.

### Manual & Interactive Verification Steps
1. **First Launch**: Verify Opening Balance dialog initializes Cash & Bank amounts correctly.
2. **Member Flow**: Add a new member, capture/pick a document photo, inspect profile document viewer, and trigger WhatsApp statement export.
3. **Monthly Contribution**: Cycle months, mark payments as Paid or Partial, observe instant status badge updates, and share Monthly Unpaid WhatsApp reminder.
4. **Loan Lifecycle**: Disburse a Qarz-e-Hassana loan, record multiple installments, verify auto-completion status, and verify treasury balance updates.
5. **Reports & Exports**: Open all 10 reports, test in-app tables, generate PDF via Android Print Manager, and test backup JSON export.
