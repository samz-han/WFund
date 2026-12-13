import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";

import {
  DEFAULT_OLD_SUPER_ADMIN_EMAIL,
  NEW_SUPER_ADMIN_EMAIL,
  approveMigrationStateOnTarget,
  computeSnapshotSummary,
  convertRoomBackupToSnapshot,
  executeIdempotentMigration,
  reconcileSnapshots,
  transformSnapshotForNewOwner,
} from "./migrate_firestore.mjs";

function createInMemoryFirestoreStore(seedDocs = {}) {
  const docs = new Map(Object.entries(seedDocs).map(([k, v]) => [k, structuredClone(v)]));
  return {
    docs,
    async exists(docPath) {
      return docs.has(docPath);
    },
    async getDoc(docPath) {
      return docs.has(docPath) ? structuredClone(docs.get(docPath)) : null;
    },
    async writeBatch(ops) {
      for (const op of ops) {
        docs.set(op.path, structuredClone(op.data));
      }
    },
    toSnapshot() {
      const admins = {};
      let fund = null;
      const meta = {};
      const collections = {
        members: {},
        contribution_rates: {},
        contributions: {},
        loans: {},
        loan_repayments: {},
        transactions: {},
        scans: {},
      };
      for (const [docPath, data] of docs.entries()) {
        if (docPath.startsWith("admins/")) {
          admins[docPath.slice("admins/".length)] = structuredClone(data);
        } else if (docPath === "funds/main_committee") {
          fund = structuredClone(data);
        } else if (docPath.startsWith("funds/main_committee/meta/")) {
          meta[docPath.slice("funds/main_committee/meta/".length)] = structuredClone(data);
        } else if (docPath.startsWith("funds/main_committee/")) {
          const rest = docPath.slice("funds/main_committee/".length);
          const [col, id] = rest.split("/");
          if (collections[col] && id) {
            collections[col][id] = structuredClone(data);
          }
        }
      }
      return {
        admins,
        users: {},
        fund,
        meta,
        collections,
      };
    },
  };
}

function buildSampleOldFirestoreSnapshot() {
  const tsOld = { __type: "timestamp", iso: "2025-11-01T10:00:00.000Z" };
  return {
    schemaVersion: 1,
    sourceType: "firestore",
    admins: {
      [DEFAULT_OLD_SUPER_ADMIN_EMAIL]: {
        email: DEFAULT_OLD_SUPER_ADMIN_EMAIL,
        displayName: "Old Owner",
        role: "admin",
        active: true,
        addedByEmail: DEFAULT_OLD_SUPER_ADMIN_EMAIL,
        createdAt: tsOld,
        updatedAt: tsOld,
      },
      "treasurer@gmail.com": {
        email: "treasurer@gmail.com",
        displayName: "Treasurer",
        role: "admin",
        active: true,
        addedByEmail: DEFAULT_OLD_SUPER_ADMIN_EMAIL,
        createdAt: tsOld,
        updatedAt: tsOld,
      },
      "revoked@gmail.com": {
        email: "revoked@gmail.com",
        displayName: "Revoked",
        role: "admin",
        active: false,
        addedByEmail: DEFAULT_OLD_SUPER_ADMIN_EMAIL,
        createdAt: tsOld,
        updatedAt: tsOld,
      },
    },
    users: {
      old_uid_1: { uid: "old_uid_1", email: DEFAULT_OLD_SUPER_ADMIN_EMAIL },
    },
    fund: {
      name: "Amanah Circle",
      superAdminEmail: DEFAULT_OLD_SUPER_ADMIN_EMAIL,
      authorizedEmails: [DEFAULT_OLD_SUPER_ADMIN_EMAIL, "treasurer@gmail.com"],
      localSeedCompleted: true,
      updatedByEmail: DEFAULT_OLD_SUPER_ADMIN_EMAIL,
      createdAt: tsOld,
      updatedAt: tsOld,
    },
    meta: {
      treasury: {
        cashBalance: 50000,
        bankBalance: 25000,
        initialized: true,
        authorizedEmails: [DEFAULT_OLD_SUPER_ADMIN_EMAIL, "treasurer@gmail.com"],
        updatedByEmail: "treasurer@gmail.com",
        createdAt: tsOld,
        updatedAt: tsOld,
      },
    },
    collections: {
      members: {
        "1": {
          roomId: 1,
          fullName: "Bilal Ahmed",
          phoneNumber: "03001234567",
          joiningDateMillis: 1730000000000,
          monthlyContribution: 2000,
          active: true,
          hasDocumentScan: true,
          scanKey: "member_1",
          authorizedEmails: [DEFAULT_OLD_SUPER_ADMIN_EMAIL, "treasurer@gmail.com"],
          updatedByEmail: DEFAULT_OLD_SUPER_ADMIN_EMAIL,
          createdAt: tsOld,
          updatedAt: tsOld,
        },
      },
      contribution_rates: {
        "1": {
          roomId: 1,
          effectiveFromMonth: "2026-01",
          amount: 2000,
          rateCreatedAtMillis: 1730000000000,
          authorizedEmails: [DEFAULT_OLD_SUPER_ADMIN_EMAIL, "treasurer@gmail.com"],
          updatedByEmail: DEFAULT_OLD_SUPER_ADMIN_EMAIL,
          createdAt: tsOld,
          updatedAt: tsOld,
        },
      },
      contributions: {
        "1": {
          roomId: 1,
          memberId: 1,
          yearMonth: "2026-12",
          amountDue: 2000,
          amountPaid: 2000,
          paymentDateMillis: 1733000000000,
          paymentMethod: "CASH",
          status: "PAID",
          settled: false,
          authorizedEmails: [DEFAULT_OLD_SUPER_ADMIN_EMAIL, "treasurer@gmail.com"],
          updatedByEmail: "treasurer@gmail.com",
          createdAt: tsOld,
          updatedAt: tsOld,
        },
      },
      loans: {
        "1": {
          roomId: 1,
          memberId: 1,
          loanAmount: 10000,
          loanDateMillis: 1733000000000,
          monthlyInstallment: 2000,
          repaymentDurationMonths: 5,
          paymentMethod: "CASH",
          totalRepaid: 2000,
          status: "ACTIVE",
          settledOnExit: false,
          hasDocumentScan: false,
          authorizedEmails: [DEFAULT_OLD_SUPER_ADMIN_EMAIL, "treasurer@gmail.com"],
          updatedByEmail: DEFAULT_OLD_SUPER_ADMIN_EMAIL,
          createdAt: tsOld,
          updatedAt: tsOld,
        },
      },
      loan_repayments: {
        "1": {
          roomId: 1,
          loanId: 1,
          memberId: 1,
          amount: 2000,
          repaymentDateMillis: 1733000000000,
          paymentMethod: "CASH",
          forYearMonth: "2026-12",
          authorizedEmails: [DEFAULT_OLD_SUPER_ADMIN_EMAIL, "treasurer@gmail.com"],
          updatedByEmail: "treasurer@gmail.com",
          createdAt: tsOld,
          updatedAt: tsOld,
        },
      },
      transactions: {
        "1": {
          roomId: 1,
          type: "LOAN_DISBURSEMENT",
          amount: 10000,
          dateMillis: 1733000000000,
          memberId: 1,
          paymentMethod: "CASH",
          description: "Loan disbursed to Bilal Ahmed",
          authorizedEmails: [DEFAULT_OLD_SUPER_ADMIN_EMAIL, "treasurer@gmail.com"],
          updatedByEmail: DEFAULT_OLD_SUPER_ADMIN_EMAIL,
          createdAt: tsOld,
          updatedAt: tsOld,
        },
      },
      scans: {
        member_1: {
          scanKey: "member_1",
          entityType: "member",
          entityId: 1,
          fileName: "doc_member_1.jpg",
          jpegBase64: "AAAA",
          byteSize: 3,
          authorizedEmails: [DEFAULT_OLD_SUPER_ADMIN_EMAIL, "treasurer@gmail.com"],
          updatedByEmail: DEFAULT_OLD_SUPER_ADMIN_EMAIL,
          createdAt: tsOld,
          updatedAt: tsOld,
        },
      },
    },
  };
}

test("transformSnapshotForNewOwner transfers ownership to wfund66@gmail.com while preserving historical attribution", () => {
  const source = buildSampleOldFirestoreSnapshot();
  const transformed = transformSnapshotForNewOwner(source);

  assert.equal(transformed.fund.superAdminEmail, NEW_SUPER_ADMIN_EMAIL);
  assert.deepEqual(transformed.fund.authorizedEmails, [
    NEW_SUPER_ADMIN_EMAIL,
    "treasurer@gmail.com",
  ]);
  assert.ok(!transformed.admins[DEFAULT_OLD_SUPER_ADMIN_EMAIL]);
  assert.equal(transformed.admins["treasurer@gmail.com"].addedByEmail, NEW_SUPER_ADMIN_EMAIL);
  assert.equal(transformed.admins["revoked@gmail.com"].active, false);

  // Historical audit attribution and timestamps on financial documents MUST remain intact
  assert.equal(
    transformed.collections.members["1"].updatedByEmail,
    DEFAULT_OLD_SUPER_ADMIN_EMAIL
  );
  assert.equal(
    transformed.collections.contributions["1"].updatedByEmail,
    "treasurer@gmail.com"
  );
  assert.equal(
    transformed.collections.transactions["1"].createdAt.iso,
    "2025-11-01T10:00:00.000Z"
  );
  // Old UIDs are NOT copied blindly to new Auth project
  assert.deepEqual(transformed.users, {});
  // migration_state is NOT copied prematurely
  assert.equal(transformed.meta.migration_state, undefined);
});

test("executeIdempotentMigration writes cleanly, avoids duplicates on rerun, resumes from checkpoint, and passes reconciliation", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "amanah-mig-"));
  const checkpointPath = path.join(tmpDir, "checkpoint.json");
  try {
    const source = buildSampleOldFirestoreSnapshot();
    const transformed = transformSnapshotForNewOwner(source);
    const store = createInMemoryFirestoreStore();

    // First run migrates all 11 records (2 admins, 1 fund, 1 treasury, 7 subcollection docs)
    const run1 = await executeIdempotentMigration(store, transformed, {
      checkpointPath,
    });
    assert.equal(run1.totalPlanned, 11);
    assert.equal(run1.written, 11);
    assert.equal(run1.skippedExisting, 0);

    // Re-running without checkpoint skips existing docs idempotently without overwriting
    const run2 = await executeIdempotentMigration(store, transformed);
    assert.equal(run2.written, 0);
    assert.equal(run2.skippedExisting, 11);

    // Re-running with checkpoint skips via checkpoint immediately
    const run3 = await executeIdempotentMigration(store, transformed, {
      checkpointPath,
    });
    assert.equal(run3.written, 0);
    assert.equal(run3.skippedCheckpoint, 11);

    // Reconciliation must verify exact counts & financial totals BEFORE approving migration_state
    const targetSnapshot = store.toSnapshot();
    const reconciliation = reconcileSnapshots(transformed, targetSnapshot);
    assert.equal(reconciliation.passed, true, reconciliation.errors.join("; "));
    assert.equal(reconciliation.actualSummary.financialTotals.totalAvailableFunds, 75000);
    assert.equal(reconciliation.actualSummary.financialTotals.totalOutstandingLoans, 8000);
    assert.equal(reconciliation.actualSummary.financialTotals.totalScanBytes, 3);

    // Approve migration_state only after reconciliation passes
    const state = await approveMigrationStateOnTarget(store);
    assert.equal(state.migrationApproved, true);
    assert.equal(state.approvedByEmail, NEW_SUPER_ADMIN_EMAIL);
    assert.equal(state.expectedSuperAdminEmail, NEW_SUPER_ADMIN_EMAIL);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("reconcileSnapshots detects balance mismatch or unauthorized old owner residue", () => {
  const transformed = transformSnapshotForNewOwner(buildSampleOldFirestoreSnapshot());
  const badTarget = structuredClone(transformed);
  badTarget.meta.treasury.cashBalance = 49999; // Rs. 1 discrepancy
  badTarget.fund.authorizedEmails.push(DEFAULT_OLD_SUPER_ADMIN_EMAIL);

  const report = reconcileSnapshots(transformed, badTarget);
  assert.equal(report.passed, false);
  assert.ok(report.errors.some((e) => e.includes("cashBalance")));
  assert.ok(report.errors.some((e) => e.includes(DEFAULT_OLD_SUPER_ADMIN_EMAIL)));
});

test("convertRoomBackupToSnapshot converts Room backup JSON + scans dir into valid target snapshot", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "amanah-room-"));
  try {
    const scanFile = path.join(tmpDir, "doc_member_5.jpg");
    fs.writeFileSync(scanFile, Buffer.from([1, 2, 3, 4]));

    const roomJson = {
      version: 5,
      app: "Amanah Circle",
      treasury: { cashBalance: 12000, bankBalance: 8000, isInitialized: true },
      members: [
        {
          id: 5,
          fullName: "Tariq Mahmood",
          phoneNumber: "03110001122",
          joiningDate: 1731000000000,
          monthlyContribution: 2000,
          isActive: true,
          documentScanUri: "/data/user/0/com.amanahcircle.app/files/documents/doc_member_5.jpg",
        },
      ],
      contribution_rates: [
        { id: 1, effectiveFromMonth: "2026-01", amount: 2000, createdAt: 1730000000000 },
      ],
      contributions: [
        {
          id: 2,
          memberId: 5,
          yearMonth: "2026-12",
          amountDue: 2000,
          amountPaid: 2000,
          paymentDate: 1733000000000,
          paymentMethod: "BANK_TRANSFER",
          status: "PAID",
          isSettled: false,
        },
      ],
      loans: [],
      repayments: [],
      transactions: [],
    };

    const converted = convertRoomBackupToSnapshot(roomJson, {
      coAdminEmails: ["treasurer@gmail.com"],
      scansDir: tmpDir,
    });
    const summary = computeSnapshotSummary(converted);
    assert.equal(summary.counts.members, 1);
    assert.equal(summary.counts.scans, 1);
    assert.equal(summary.financialTotals.totalAvailableFunds, 20000);
    assert.equal(converted.collections.members["5"].hasDocumentScan, true);
    assert.equal(converted.collections.members["5"].scanKey, "member_5");
    assert.equal(converted.fund.superAdminEmail, NEW_SUPER_ADMIN_EMAIL);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});
