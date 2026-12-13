const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const SUPER_ADMIN_UID = "uid_super_admin";
const SUPER_ADMIN_EMAIL = "wfund66@gmail.com";
const CO_ADMIN_UID = "uid_co_admin";
const CO_ADMIN_EMAIL = "coadmin@gmail.com";
const REVOKED_ADMIN_UID = "uid_revoked_admin";
const REVOKED_ADMIN_EMAIL = "revoked@gmail.com";
const STRANGER_UID = "uid_stranger";
const STRANGER_EMAIL = "stranger@gmail.com";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function dbFor(uid, email, emailVerified = true) {
  return testEnv
    .authenticatedContext(uid, {
      email,
      email_verified: emailVerified,
    })
    .firestore();
}

function pastDate(offsetMs = 5000) {
  return new Date(Date.now() - offsetMs);
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

async function seedAdmins() {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    const t = pastDate(20000);
    await db.collection("admins").doc(CO_ADMIN_EMAIL).set({
      email: CO_ADMIN_EMAIL,
      displayName: "Co Admin",
      role: "admin",
      active: true,
      addedByEmail: SUPER_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    });
    await db.collection("admins").doc(REVOKED_ADMIN_EMAIL).set({
      email: REVOKED_ADMIN_EMAIL,
      displayName: "Revoked Admin",
      role: "admin",
      active: false,
      addedByEmail: SUPER_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    });
  });
}

test("Unauthenticated users and unverified emails are denied everywhere", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("admins").get());
  await assertFails(unauthDb.doc("funds/main_committee").get());
  await assertFails(unauthDb.collection("funds/main_committee/members").get());
  await assertFails(
    unauthDb.doc(`users/${SUPER_ADMIN_UID}`).set({
      uid: SUPER_ADMIN_UID,
      email: SUPER_ADMIN_EMAIL,
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );

  // Spoofed unverified super admin email must be rejected
  const unverifiedDb = dbFor(SUPER_ADMIN_UID, SUPER_ADMIN_EMAIL, false);
  await assertFails(unverifiedDb.collection("admins").get());
  await assertFails(unverifiedDb.doc("funds/main_committee").get());
});

test("User profile rules enforce owner-only access and field validation", async () => {
  const superDb = dbFor(SUPER_ADMIN_UID, SUPER_ADMIN_EMAIL);
  const strangerDb = dbFor(STRANGER_UID, STRANGER_EMAIL);
  const created = pastDate(10000);

  await assertSucceeds(
    superDb.doc(`users/${SUPER_ADMIN_UID}`).set({
      uid: SUPER_ADMIN_UID,
      email: SUPER_ADMIN_EMAIL,
      displayName: "Welfare Fund Super Admin",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    superDb.doc(`users/${SUPER_ADMIN_UID}`).update({
      displayName: "Super Admin",
      updatedAt: pastDate(1000),
    })
  );

  // Stranger cannot read or write another user's profile
  await assertFails(strangerDb.doc(`users/${SUPER_ADMIN_UID}`).get());
  await assertFails(
    strangerDb.doc(`users/${SUPER_ADMIN_UID}`).update({
      displayName: "Hijacked",
      updatedAt: pastDate(1000),
    })
  );

  // Future timestamp rejected
  await assertFails(
    strangerDb.doc(`users/${STRANGER_UID}`).set({
      uid: STRANGER_UID,
      email: STRANGER_EMAIL,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: pastDate(1000),
    })
  );
});

test("Only Super Admin wfund66@gmail.com manages /admins allowlist", async () => {
  const superDb = dbFor(SUPER_ADMIN_UID, SUPER_ADMIN_EMAIL);
  const coDb = dbFor(CO_ADMIN_UID, CO_ADMIN_EMAIL);
  const strangerDb = dbFor(STRANGER_UID, STRANGER_EMAIL);
  const t = pastDate(10000);

  // Super admin creates co-admin
  await assertSucceeds(
    superDb.doc(`admins/${CO_ADMIN_EMAIL}`).set({
      email: CO_ADMIN_EMAIL,
      displayName: "Treasurer",
      role: "admin",
      active: true,
      addedByEmail: SUPER_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );

  // Co-admin can read own doc, cannot list all admins or add/delete/update admins
  await assertSucceeds(coDb.doc(`admins/${CO_ADMIN_EMAIL}`).get());
  await assertFails(coDb.collection("admins").get());
  await assertFails(
    coDb.doc("admins/friend@gmail.com").set({
      email: "friend@gmail.com",
      displayName: "Friend",
      role: "admin",
      active: true,
      addedByEmail: SUPER_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );
  await assertFails(
    coDb.doc(`admins/${CO_ADMIN_EMAIL}`).update({
      displayName: "Tampered",
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(coDb.doc(`admins/${CO_ADMIN_EMAIL}`).delete());

  // Stranger cannot list or create admin entries
  await assertFails(strangerDb.collection("admins").get());
  await assertFails(
    strangerDb.doc(`admins/${STRANGER_EMAIL}`).set({
      email: STRANGER_EMAIL,
      displayName: "Self",
      role: "admin",
      active: true,
      addedByEmail: SUPER_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );

  // Super admin cannot add self to /admins
  await assertFails(
    superDb.doc(`admins/${SUPER_ADMIN_EMAIL}`).set({
      email: SUPER_ADMIN_EMAIL,
      displayName: "Self",
      role: "admin",
      active: true,
      addedByEmail: SUPER_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );

  // Super admin can list, deactivate, and delete co-admin
  await assertSucceeds(superDb.collection("admins").get());
  await assertSucceeds(
    superDb.doc(`admins/${CO_ADMIN_EMAIL}`).update({
      active: false,
      updatedAt: pastDate(1000),
    })
  );
  await assertSucceeds(superDb.doc(`admins/${CO_ADMIN_EMAIL}`).delete());
});

test("Migration safety gate blocks fund writes until wfund66@gmail.com approves meta/migration_state", async () => {
  await seedAdmins();
  const superDb = dbFor(SUPER_ADMIN_UID, SUPER_ADMIN_EMAIL);
  const coDb = dbFor(CO_ADMIN_UID, CO_ADMIN_EMAIL);
  const strangerDb = dbFor(STRANGER_UID, STRANGER_EMAIL);
  const authEmails = [SUPER_ADMIN_EMAIL, CO_ADMIN_EMAIL];
  const t = pastDate(10000);

  // Before migration_state is approved, fund/treasury/member writes fail even for admins
  await assertFails(
    superDb.doc("funds/main_committee").set({
      name: "Welfare Fund",
      superAdminEmail: SUPER_ADMIN_EMAIL,
      authorizedEmails: authEmails,
      localSeedCompleted: true,
      updatedByEmail: SUPER_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );
  await assertFails(
    coDb.doc("funds/main_committee/members/1").set({
      roomId: 1,
      fullName: "Blocked Before Gate",
      phoneNumber: "0300",
      joiningDateMillis: 1730000000000,
      monthlyContribution: 2000,
      active: true,
      hasDocumentScan: false,
      authorizedEmails: authEmails,
      updatedByEmail: CO_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );

  // Co-admin & stranger cannot approve migration_state
  await assertFails(
    coDb.doc("funds/main_committee/meta/migration_state").set({
      migrationApproved: true,
      approvedByEmail: CO_ADMIN_EMAIL,
      approvalSource: "CO_ADMIN_ATTEMPT",
      expectedSuperAdminEmail: SUPER_ADMIN_EMAIL,
      schemaVersion: 1,
      reconciledAtMillis: Date.now(),
      createdAt: t,
      updatedAt: t,
    })
  );
  await assertFails(
    strangerDb.doc("funds/main_committee/meta/migration_state").set({
      migrationApproved: true,
      approvedByEmail: SUPER_ADMIN_EMAIL,
      approvalSource: "STRANGER_ATTEMPT",
      expectedSuperAdminEmail: SUPER_ADMIN_EMAIL,
      schemaVersion: 1,
      reconciledAtMillis: Date.now(),
      createdAt: t,
      updatedAt: t,
    })
  );

  // Super Admin cannot forge wrong approvedByEmail in migration_state
  await assertFails(
    superDb.doc("funds/main_committee/meta/migration_state").set({
      migrationApproved: true,
      approvedByEmail: "kahnsam34@gmail.com",
      approvalSource: "WRONG_OWNER",
      expectedSuperAdminEmail: SUPER_ADMIN_EMAIL,
      schemaVersion: 1,
      reconciledAtMillis: Date.now(),
      createdAt: t,
      updatedAt: t,
    })
  );

  // Super Admin records valid migration_state approval
  await assertSucceeds(
    superDb.doc("funds/main_committee/meta/migration_state").set({
      migrationApproved: true,
      approvedByEmail: SUPER_ADMIN_EMAIL,
      approvalSource: "CLI_VERIFIED_MIGRATION",
      expectedSuperAdminEmail: SUPER_ADMIN_EMAIL,
      schemaVersion: 1,
      reconciledAtMillis: Date.now(),
      createdAt: t,
      updatedAt: t,
    })
  );

  // Now fund creation succeeds
  await assertSucceeds(
    superDb.doc("funds/main_committee").set({
      name: "Welfare Fund",
      superAdminEmail: SUPER_ADMIN_EMAIL,
      authorizedEmails: authEmails,
      localSeedCompleted: true,
      updatedByEmail: SUPER_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );
});

test("Super Admin and Active Co-Admin share full ledger CRUD and filtered list queries", async () => {
  await seedAdmins();
  const superDb = dbFor(SUPER_ADMIN_UID, SUPER_ADMIN_EMAIL);
  const coDb = dbFor(CO_ADMIN_UID, CO_ADMIN_EMAIL);
  const revokedDb = dbFor(REVOKED_ADMIN_UID, REVOKED_ADMIN_EMAIL);
  const strangerDb = dbFor(STRANGER_UID, STRANGER_EMAIL);

  const authEmails = [SUPER_ADMIN_EMAIL, CO_ADMIN_EMAIL];
  const t = pastDate(10000);

  // Approve migration safety gate first as Super Admin
  await assertSucceeds(
    superDb.doc("funds/main_committee/meta/migration_state").set({
      migrationApproved: true,
      approvedByEmail: SUPER_ADMIN_EMAIL,
      approvalSource: "SUPER_ADMIN_EXPLICIT_APPROVAL",
      expectedSuperAdminEmail: SUPER_ADMIN_EMAIL,
      schemaVersion: 1,
      reconciledAtMillis: Date.now(),
      createdAt: t,
      updatedAt: t,
    })
  );

  // Fund metadata & treasury created by Super Admin
  await assertSucceeds(
    superDb.doc("funds/main_committee").set({
      name: "Welfare Fund",
      superAdminEmail: SUPER_ADMIN_EMAIL,
      authorizedEmails: authEmails,
      localSeedCompleted: true,
      updatedByEmail: SUPER_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );

  await assertSucceeds(
    superDb.doc("funds/main_committee/meta/treasury").set({
      cashBalance: 50000,
      bankBalance: 25000,
      initialized: true,
      authorizedEmails: authEmails,
      updatedByEmail: SUPER_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );

  // Co-admin can create member, contribution rate, contribution, loan, repayment, transaction, and compressed scan
  await assertSucceeds(
    coDb.doc("funds/main_committee/members/1").set({
      roomId: 1,
      fullName: "Bilal Ahmed",
      phoneNumber: "03001234567",
      cnic: "35201-1234567-1",
      joiningDateMillis: 1730000000000,
      monthlyContribution: 2000,
      active: true,
      hasDocumentScan: true,
      scanKey: "member_1",
      dueFromMonth: "2026-12",
      authorizedEmails: authEmails,
      updatedByEmail: CO_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );

  // Co-admin cannot tamper with authorizedEmails on create or update
  await assertFails(
    coDb.doc("funds/main_committee/members/2").set({
      roomId: 2,
      fullName: "Tampered Allowlist",
      phoneNumber: "0300",
      joiningDateMillis: 1730000000000,
      monthlyContribution: 2000,
      active: true,
      hasDocumentScan: false,
      authorizedEmails: [CO_ADMIN_EMAIL],
      updatedByEmail: CO_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );
  await assertFails(
    coDb.doc("funds/main_committee/members/1").update({
      authorizedEmails: [SUPER_ADMIN_EMAIL, CO_ADMIN_EMAIL, STRANGER_EMAIL],
      updatedByEmail: CO_ADMIN_EMAIL,
      updatedAt: pastDate(1000),
    })
  );

  await assertSucceeds(
    coDb.doc("funds/main_committee/contribution_rates/1").set({
      roomId: 1,
      effectiveFromMonth: "2026-01",
      amount: 2000,
      rateCreatedAtMillis: 1730000000000,
      authorizedEmails: authEmails,
      updatedByEmail: CO_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );

  await assertSucceeds(
    coDb.doc("funds/main_committee/contributions/1").set({
      roomId: 1,
      memberId: 1,
      yearMonth: "2026-12",
      amountDue: 2000,
      amountPaid: 2000,
      paymentDateMillis: 1733000000000,
      paymentMethod: "CASH",
      status: "PAID",
      settled: false,
      authorizedEmails: authEmails,
      updatedByEmail: CO_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );

  await assertSucceeds(
    coDb.doc("funds/main_committee/loans/1").set({
      roomId: 1,
      memberId: 1,
      loanAmount: 10000,
      loanDateMillis: 1733000000000,
      loanReason: "Medical",
      monthlyInstallment: 2000,
      repaymentDurationMonths: 5,
      paymentMethod: "CASH",
      totalRepaid: 2000,
      status: "ACTIVE",
      settledOnExit: false,
      hasDocumentScan: true,
      scanKey: "loan_1",
      committeeApprovalStatus: "APPROVED",
      approvedByCommittee: "Tariq | Bilal | Usman",
      authorizedEmails: authEmails,
      updatedByEmail: CO_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );

  // Invalid authorizedEmails elements beyond index 0 must be rejected
  await assertFails(
    superDb.doc("funds/main_committee/loans/2").set({
      roomId: 2,
      memberId: 1,
      loanAmount: 5000,
      loanDateMillis: 1733000000000,
      monthlyInstallment: 1000,
      repaymentDurationMonths: 5,
      paymentMethod: "CASH",
      totalRepaid: 0,
      status: "ACTIVE",
      settledOnExit: false,
      hasDocumentScan: false,
      authorizedEmails: [SUPER_ADMIN_EMAIL, "not-an-email"],
      updatedByEmail: SUPER_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );

  await assertSucceeds(
    coDb.doc("funds/main_committee/loan_repayments/1").set({
      roomId: 1,
      loanId: 1,
      memberId: 1,
      amount: 2000,
      repaymentDateMillis: 1733000000000,
      paymentMethod: "CASH",
      forYearMonth: "2026-12",
      authorizedEmails: authEmails,
      updatedByEmail: CO_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );

  await assertSucceeds(
    coDb.doc("funds/main_committee/transactions/1").set({
      roomId: 1,
      type: "LOAN_DISBURSEMENT",
      amount: 10000,
      dateMillis: 1733000000000,
      memberId: 1,
      paymentMethod: "CASH",
      description: "Loan disbursed to Bilal Ahmed",
      referenceId: 1,
      createdByEmail: CO_ADMIN_EMAIL,
      updatedAtMillis: 1733000000000,
      authorizedEmails: authEmails,
      updatedByEmail: CO_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );

  // Cannot overwrite historical createdByEmail on transaction update
  await assertFails(
    superDb.doc("funds/main_committee/transactions/1").update({
      createdByEmail: SUPER_ADMIN_EMAIL,
      updatedByEmail: SUPER_ADMIN_EMAIL,
      updatedAt: pastDate(1000),
    })
  );

  await assertSucceeds(
    coDb.doc("funds/main_committee/scans/member_1").set({
      scanKey: "member_1",
      entityType: "member",
      entityId: 1,
      fileName: "doc_member_1.jpg",
      jpegBase64: "AAAA",
      byteSize: 3,
      authorizedEmails: authEmails,
      updatedByEmail: CO_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );

  // Co-admin list queries MUST include array-contains authorizedEmails filter across all subcollections
  await assertSucceeds(
    coDb
      .collection("funds/main_committee/meta")
      .where("authorizedEmails", "array-contains", CO_ADMIN_EMAIL)
      .get()
  );
  await assertSucceeds(
    coDb
      .collection("funds/main_committee/members")
      .where("authorizedEmails", "array-contains", CO_ADMIN_EMAIL)
      .get()
  );
  await assertSucceeds(
    coDb
      .collection("funds/main_committee/contribution_rates")
      .where("authorizedEmails", "array-contains", CO_ADMIN_EMAIL)
      .get()
  );
  await assertSucceeds(
    coDb
      .collection("funds/main_committee/contributions")
      .where("authorizedEmails", "array-contains", CO_ADMIN_EMAIL)
      .get()
  );
  await assertSucceeds(
    coDb
      .collection("funds/main_committee/loans")
      .where("authorizedEmails", "array-contains", CO_ADMIN_EMAIL)
      .get()
  );
  await assertSucceeds(
    coDb
      .collection("funds/main_committee/loan_repayments")
      .where("authorizedEmails", "array-contains", CO_ADMIN_EMAIL)
      .get()
  );
  await assertSucceeds(
    coDb
      .collection("funds/main_committee/transactions")
      .where("authorizedEmails", "array-contains", CO_ADMIN_EMAIL)
      .get()
  );
  await assertSucceeds(
    coDb
      .collection("funds/main_committee/scans")
      .where("authorizedEmails", "array-contains", CO_ADMIN_EMAIL)
      .get()
  );
  // Unfiltered list queries by co-admin fail
  await assertFails(coDb.collection("funds/main_committee/members").get());
  await assertFails(coDb.collection("funds/main_committee/loans").get());
  await assertFails(coDb.collection("funds/main_committee/transactions").get());
  await assertFails(coDb.collection("funds/main_committee/scans").get());

  // Super admin can update fund authorizedEmails and delete workspace; co-admin cannot
  await assertFails(
    coDb.doc("funds/main_committee").update({
      authorizedEmails: [SUPER_ADMIN_EMAIL, CO_ADMIN_EMAIL, STRANGER_EMAIL],
      updatedByEmail: CO_ADMIN_EMAIL,
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(coDb.doc("funds/main_committee").delete());
  await assertFails(coDb.doc("funds/main_committee/meta/treasury").delete());

  // Revoked admin & stranger are denied get, list, and write
  await assertFails(revokedDb.doc("funds/main_committee/members/1").get());
  await assertFails(
    revokedDb
      .collection("funds/main_committee/members")
      .where("authorizedEmails", "array-contains", REVOKED_ADMIN_EMAIL)
      .get()
  );
  await assertFails(strangerDb.doc("funds/main_committee/members/1").get());
  await assertFails(
    strangerDb
      .collection("funds/main_committee/members")
      .where("authorizedEmails", "array-contains", STRANGER_EMAIL)
      .get()
  );

  // Co-admin update preserves createdAt and roomId
  await assertSucceeds(
    coDb.doc("funds/main_committee/members/1").update({
      fullName: "Bilal Ahmed Khan",
      updatedByEmail: CO_ADMIN_EMAIL,
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(
    coDb.doc("funds/main_committee/members/1").update({
      roomId: 99,
      updatedByEmail: CO_ADMIN_EMAIL,
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(
    coDb.doc("funds/main_committee/members/1").update({
      createdAt: pastDate(100),
      updatedByEmail: CO_ADMIN_EMAIL,
      updatedAt: pastDate(1000),
    })
  );

  // Oversized scan payload or @DocumentId 'id' field rejected
  await assertFails(
    superDb.doc("funds/main_committee/scans/member_2").set({
      scanKey: "member_2",
      entityType: "member",
      entityId: 2,
      fileName: "huge.jpg",
      jpegBase64: "A".repeat(750001),
      byteSize: 600000,
      authorizedEmails: authEmails,
      updatedByEmail: SUPER_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );
  await assertFails(
    superDb.doc("funds/main_committee/members/2").set({
      id: "2",
      roomId: 2,
      fullName: "Extra Id",
      phoneNumber: "0300",
      joiningDateMillis: 1730000000000,
      monthlyContribution: 2000,
      active: true,
      hasDocumentScan: false,
      authorizedEmails: authEmails,
      updatedByEmail: SUPER_ADMIN_EMAIL,
      createdAt: t,
      updatedAt: t,
    })
  );

  // Super Admin can delete fund, treasury, & migration_state
  await assertSucceeds(superDb.doc("funds/main_committee/meta/treasury").delete());
  await assertSucceeds(superDb.doc("funds/main_committee/meta/migration_state").delete());
  await assertSucceeds(superDb.doc("funds/main_committee").delete());
});
