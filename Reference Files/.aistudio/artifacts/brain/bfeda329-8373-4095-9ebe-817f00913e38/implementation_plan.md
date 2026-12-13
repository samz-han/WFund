# Amanah Circle — Official Forms & Committee Rules Update

Replace the existing Joining Form and Loan Form PDFs with the official multi-page **Amanah Circle** templates from the attached document, add a bilingual **Urdu / English Committee Rules** reader and shareable PDF in the **Reports** menu, and align monthly due date references to the **5th of every month**.

## User Review & Critical Decisions

> [!IMPORTANT]
> All four product decisions below were confirmed and govern this implementation.

- **Confirmed Decision 1 — Committee Rules Placement**: Accessible from the **Reports** menu (`View`, `Export PDF`, and `Share`) rather than cluttering the Dashboard.
- **Confirmed Decision 2 — Rules Language & Typography**: Displays the exact Urdu rules (`امانہ سرکل — اصول و ضوابط`) from the attached PDF with right-to-left (RTL) layout by default, paired with an instant **Urdu / English** toggle for both in-app reading and PDF export.
- **Confirmed Decision 3 — Joining & Loan Form Field Handling**: Replaces the single-page forms with the full multi-page official forms, pre-filling existing member and loan records (`Full Name`, `Membership ID`, `CNIC`, `Phone`, `Amount`, `Amount in Words`, `Purpose`, `Installment`, `Duration`, `Payment Method`, `Repaid`, `Outstanding`) while leaving new fields (`Father's Name`, `WhatsApp Number`, `Residential Address`, `Occupation`, `Referring Member`, `Emergency Contact`, `3 Committee Members`, `2 Witnesses`, `Thumb Impression`, `Transaction ID`) as clean printable write-in lines and checkboxes.
- **Confirmed Decision 4 — 5th-of-Month Due Date Rule**: Updates monthly payment due dates across the Registration Form, Loan Agreement, Repayment Schedule (5th of each month), Rules text, and WhatsApp reminder templates from the 10th to the **5th of every month**, while keeping rolling anniversary calendar alert math backwards-compatible for overdue notifications unless schedule-aligned.

---

## 1. Overview & Core Concept

- **What It Does**:
  1. Replaces the **Membership Registration Form** PDF with the 3-section/6-part official template (Personal Information, Reference Information, Financial Information with `5th of Every Month` due date & payment checkboxes, Emergency Contact, 10-clause Member's Declaration & Acceptance with Signature/Thumb Impression, and Committee Approval + Required Documents checklist).
  2. Replaces the **Loan Application & Agreement** PDF with the full 8-part official template (`A. Member Information`, `B. Loan Application`, `C. Committee Approval` with 3 committee member signature blocks, `D. Loan Repayment Agreement` clauses 1–9, `E. Installment Repayment Schedule` table pre-populated with 5th-of-month due dates, `F. Loan Disbursement Acknowledgment` with checkboxes and thumb impression, `G. Witnesses` 1 & 2, and `H. Final Loan Record & Loan Clearance Confirmation`).
  3. Adds **Committee Rules & Regulations (امانہ سرکل کے اصول و ضوابط)** to the **Reports** tab, featuring an interactive bilingual (Urdu RTL / English) reader and a printable/shareable Rules PDF covering the Introduction, all 12 numbered sections, and the closing vision statement.
- **Target Audience**: Committee administrators onboarding members, printing or sharing loan agreements for physical signatures/thumbprints, and sharing official Urdu/English rules with members.
- **Key Value**: Brings the app's generated paperwork and in-app rules 100% into alignment with Amanah Circle's official printed constitution without forcing admins to re-type extra offline fields inside the app.

---

## 2. User Experience & Visual Design

- **Key User Flows**:
  - **Reports Menu -> Committee Rules**: Tapping **Reports** reveals a highlighted **Committee Rules & Regulations** card pinned at the top above the financial reports. Users can tap **View** to open a clean reader modal with an **اردو (Urdu)** / **English** segmented toggle, readable section cards (Intro, Rules 1–12, Closing Pledge), **PDF** to export the formatted Rules PDF in the active language, or **Share** to send a formatted summary via Android Share / WhatsApp.
  - **Members -> Profile -> Generate Joining Form**: Exports the upgraded multi-page **Membership Registration Form** PDF with the member's saved name, ID, CNIC, phone, monthly contribution, start date, and pre-checked payment method filled in, plus clean lines for manual handwriting of Father's Name, Address, Reference, Emergency Contact, Signatures, Thumbprint, and Committee Approval.
  - **Loans -> Loan Card / Detail -> Loan Form PDF**: Exports the upgraded multi-page **Loan Application & Agreement** PDF with borrower details, loan figures and English words, monthly installment, 5th-of-month schedule rows (`1..duration`), payment method checkbox checked, and live totals (`Total Approved`, `Total Repaid`, `Outstanding Balance`, `Loan Status`) pre-filled alongside witness and committee approval blocks.
- **Visual Identity & Theme**:
  - Preserves Amanah Circle's **Emerald Green (`#006C4C`)** & soft sage surface palette across both Compose UI and PDF headers/table accents.
  - Uses local bundled **Noto Naskh Arabic** / **Noto Nastaliq** typography for crisp, offline Urdu RTL rendering in Compose alongside the clean geometric Latin sans-serif UI font, with proper `LayoutDirection.Rtl` wrapping inside the Urdu pane so numbers, bullet markers, and English parenthetical terms (`Interest-Free Loan`, `WhatsApp`, `EasyPaisa`, `JazzCash`) flow naturally.
- **Interactive Feedback**:
  - Instant animated switch (`AnimatedContent`) between Urdu RTL and English LTR rules.
  - Export/Share buttons launch the Android system share sheet with toast/error handling if PDF generation fails.

---

## 3. Key Product Decisions & Trade-Offs

- **Decision 1 — Bilingual Rules Data Model (`Urdu` Verbatim + `English` Translation)**:
  - *Chosen Approach*: Store structured rule sections (Intro, Sections 1–12, Closing) as typed domain entries containing both the exact Urdu text from pages 9–13 of the PDF and an accurate English version, plus localized due-date clauses (`5th of every month`).
  - *Why*: Guarantees fast, zero-network offline viewing, instant toggling, and consistent PDF generation without external translation dependencies.
  - *Alternatives Considered*: Embedding raw PDF bitmaps (non-searchable, poor scaling on phones, cannot toggle English).
- **Decision 2 — Pre-Fill Saved Records + Clean Write-In Lines (No Database Schema Churn)**:
  - *Chosen Approach*: Populate every PDF field available in the current Member and Loan models (plus computed 5th-of-month installment dates and live repayment status) and render crisp dotted/solid signature and input lines for paper-only fields (`Father's Name`, `Witnesses`, `Committee Member 1–3`, `Thumb Impression`).
  - *Why*: Avoids adding 15+ mandatory form fields to quick mobile member/loan creation dialogs while producing an authentic, court- and committee-ready paper/PDF agreement.
  - *Alternatives Considered*: Migrating Room & Firestore schemas for witness/father/address fields (heavy friction during fast admin data entry).
- **Decision 3 — Android `StaticLayout` Support for Urdu & Multi-Page PDFs**:
  - *Chosen Approach*: Use `StaticLayout` on Android `Canvas` for RTL Urdu paragraphs inside the Rules PDF generator while keeping exact A4 (`595 x 842`) margin safety, header branding, and footer pagination.
  - *Why*: Standard single-line `Canvas.drawText` does not automatically shape bidirectional Arabic/Urdu script + mixed English words cleanly across line wraps; `StaticLayout` handles Arabic/Urdu ligatures, RTL alignment, and bidirectional numbers natively.

---

## 4. Technical Architecture & Data Strategy *(Technical Reference)*

```
┌─────────────────────────────────────────────────────────────────────────┐
│                             Reports Screen                              │
│  ┌───────────────────────────────────────────────────────────────────┐  │
│  │  Committee Rules Card  ──[View]──► CommitteeRulesDialog           │  │
│  │   • View / PDF / Share              ├─ Toggle: [ اردو | English ] │  │
│  │                                     ├─ RTL Urdu Sections (1..12)  │  │
│  │                                     └─ Export Rules PDF Action    │  │
│  └───────────────────────────────────────────────────────────────────┘  │
└──────────────┬──────────────────────────────────┬───────────────────────┘
               │                                  │
               ▼                                  ▼
┌──────────────────────────────┐   ┌──────────────────────────────────────┐
│    JoiningFormGenerator      │   │        LoanFormGenerator             │
│  • Sections A–F (Pages 6–8)  │   │  • Sections A–H + Clearance (Pgs 1–5)│
│  • Pre-fills Member record   │   │  • Pre-fills Loan + Repaid + Balance │
│  • 10 Declaration clauses    │   │  • 9 Agreement clauses (5th of month)│
│  • 5th of Month due date     │   │  • Dynamic Installment Schedule rows │
│  • Checkboxes & 3 Approvers  │   │  • 2 Witnesses + Thumb Impression    │
└──────────────┬───────────────┘   └──────────────────┬───────────────────┘
               │                                      │
               └──────────────────┬───────────────────┘
                                  ▼
                 ┌─────────────────────────────────┐
                 │    PdfReportGenerator &         │
                 │    CommitteeRulesPdfGenerator   │
                 │  • A4 Pagination & Footers      │
                 │  • Bidi RTL StaticLayout (Urdu) │
                 │  • FileProvider Share Intent    │
                 └─────────────────────────────────┘
```

- **State & Persistence**:
  - No breaking Room or Firestore schema changes required; all existing synced member and loan fields map directly into the updated forms.
  - **5th-of-Month Schedule & Reminder Alignment**:
    - Joining Form & Loan Agreement strictly state `5th of Every Month` across all rules, schedules, and WhatsApp unpaid reminders.
    - Loan Repayment Schedule computes `First Installment Due Date` and each subsequent row (`1..N`) as the **5th** of consecutive months following disbursement.
    - Core notification lead-day calculator preserves existing rolling-date alert contracts while adding helper formatting for 5th-of-month schedule labels.
- **Verification Strategy**:
  - Update existing PDF and repository unit tests for the new multi-page Joining Form and Loan Form structure, 5th-of-month due dates, and full signature/witness/clearance assertions.
  - Add unit and Compose UI tests verifying the Reports menu Committee Rules card, Urdu/English toggle, RTL content rendering, and Urdu/English Rules PDF generation with zero truncation or margin overflow.
