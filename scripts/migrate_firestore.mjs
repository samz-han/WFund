#!/usr/bin/env node
/**
 * Amanah Circle / Welfare Fund — Firestore Migration & Verification CLI
 *
 * Migrates backend ownership & data safely from an existing Firestore project
 * (or an app-exported backup.json) into the new permanent backend owned by
 * wfund66@gmail.com while preserving document IDs, roomIds, financial totals,
 * timestamps, and historical attribution.
 *
 * Usage examples:
 *   node scripts/migrate_firestore.mjs --mode=backup \
 *     --source-service-account=./old-sa.json --source-project=community-fund-c5aa9 \
 *     --out=./backup-pre-migration.json
 *
 *   node scripts/migrate_firestore.mjs --mode=dry-run \
 *     --source-service-account=./old-sa.json --source-project=community-fund-c5aa9 \
 *     --target-service-account=./new-sa.json --target-project=amanah-circle-wfund66
 *
 *   node scripts/migrate_firestore.mjs --mode=migrate \
 *     --source-service-account=./old-sa.json --source-project=community-fund-c5aa9 \
 *     --target-service-account=./new-sa.json --target-project=amanah-circle-wfund66 \
 *     --checkpoint=./migration-checkpoint.json --report-out=./migration-report.json
 *
 *   node scripts/migrate_firestore.mjs --mode=migrate \
 *     --source-backup-json=./backup.json \
 *     --target-service-account=./new-sa.json --target-project=amanah-circle-wfund66
 *
 *   node scripts/migrate_firestore.mjs --mode=verify \
 *     --source-service-account=./old-sa.json --source-project=community-fund-c5aa9 \
 *     --target-service-account=./new-sa.json --target-project=amanah-circle-wfund66
 */

import fs from "node:fs";
import path from "node:path";
import { pathToFileURL } from "node:url";

export const NEW_SUPER_ADMIN_EMAIL = "wfund66@gmail.com";
export const DEFAULT_OLD_SUPER_ADMIN_EMAIL = "kahnsam34@gmail.com";
export const DEFAULT_DATABASE_ID =
  "ai-studio-android-amanahci-9e8df341-d658-424c-9d46-d567a0071f1d";
export const MAIN_FUND_ID = "main_committee";
export const MIGRATION_SCHEMA_VERSION = 1;
export const MAX_AUTHORIZED_EMAILS = 25;

export const FUND_SUBCOLLECTIONS = [
  "members",
  "contribution_rates",
  "contributions",
  "loans",
  "loan_repayments",
  "transactions",
  "scans",
];

export function normalizeEmail(email) {
  return typeof email === "string" ? email.trim().toLowerCase() : "";
}

export function normalizeAuthorizedEmails(
  emails,
  {
    newSuperAdminEmail = NEW_SUPER_ADMIN_EMAIL,
    oldSuperAdminEmail = DEFAULT_OLD_SUPER_ADMIN_EMAIL,
  } = {}
) {
  const newAdmin = normalizeEmail(newSuperAdminEmail);
  const oldAdmin = normalizeEmail(oldSuperAdminEmail);
  const out = [newAdmin];
  const seen = new Set([newAdmin]);
  for (const raw of Array.isArray(emails) ? emails : []) {
    const clean = normalizeEmail(raw);
    if (!clean || clean === oldAdmin || seen.has(clean)) continue;
    seen.add(clean);
    out.push(clean);
    if (out.length >= MAX_AUTHORIZED_EMAILS) break;
  }
  return out;
}

export function encodeTimestampValue(val) {
  if (val == null) return null;
  if (typeof val === "object" && typeof val.toDate === "function") {
    return { __type: "timestamp", iso: val.toDate().toISOString() };
  }
  if (val instanceof Date) {
    return { __type: "timestamp", iso: val.toISOString() };
  }
  if (
    typeof val === "object" &&
    val.__type === "timestamp" &&
    typeof val.iso === "string"
  ) {
    return { __type: "timestamp", iso: val.iso };
  }
  if (Array.isArray(val)) {
    return val.map(encodeTimestampValue);
  }
  if (typeof val === "object") {
    const copy = {};
    for (const [k, v] of Object.entries(val)) {
      copy[k] = encodeTimestampValue(v);
    }
    return copy;
  }
  return val;
}

export function decodeTimestampValue(val, TimestampCtor = Date) {
  if (val == null) return null;
  if (
    typeof val === "object" &&
    val.__type === "timestamp" &&
    typeof val.iso === "string"
  ) {
    const date = new Date(val.iso);
    return typeof TimestampCtor?.fromDate === "function"
      ? TimestampCtor.fromDate(date)
      : date;
  }
  if (Array.isArray(val)) {
    return val.map((item) => decodeTimestampValue(item, TimestampCtor));
  }
  if (typeof val === "object") {
    const copy = {};
    for (const [k, v] of Object.entries(val)) {
      copy[k] = decodeTimestampValue(v, TimestampCtor);
    }
    return copy;
  }
  return val;
}

function asInt(val, fallback = 0) {
  const n = Number(val);
  return Number.isFinite(n) ? Math.trunc(n) : fallback;
}

export function convertRoomBackupToSnapshot(
  rawBackup,
  {
    newSuperAdminEmail = NEW_SUPER_ADMIN_EMAIL,
    oldSuperAdminEmail = DEFAULT_OLD_SUPER_ADMIN_EMAIL,
    coAdminEmails = [],
    scansDir = null,
    nowIso = new Date().toISOString(),
  } = {}
) {
  const backup = typeof rawBackup === "string" ? JSON.parse(rawBackup) : rawBackup;
  if (!backup || typeof backup !== "object") {
    throw new Error("Invalid backup JSON payload.");
  }
  const ts = { __type: "timestamp", iso: nowIso };
  const newAdmin = normalizeEmail(newSuperAdminEmail);
  const authorizedEmails = normalizeAuthorizedEmails(coAdminEmails, {
    newSuperAdminEmail: newAdmin,
    oldSuperAdminEmail,
  });

  const admins = {};
  for (const email of authorizedEmails) {
    if (email === newAdmin) continue;
    admins[email] = {
      email,
      displayName: email.split("@")[0] || "Admin",
      role: "admin",
      active: true,
      addedByEmail: newAdmin,
      createdAt: ts,
      updatedAt: ts,
    };
  }

  const treasuryRaw = backup.treasury || {};
  const treasury = {
    cashBalance: Math.max(0, asInt(treasuryRaw.cashBalance, 0)),
    bankBalance: Math.max(0, asInt(treasuryRaw.bankBalance, 0)),
    initialized: Boolean(treasuryRaw.isInitialized ?? treasuryRaw.initialized ?? false),
    authorizedEmails,
    updatedByEmail: newAdmin,
    createdAt: ts,
    updatedAt: ts,
  };

  const scans = {};
  const tryLoadScan = (entityType, entityId, scanPath) => {
    if (!scansDir || !scanPath) return null;
    const baseName = path.basename(String(scanPath));
    const candidate = path.join(scansDir, baseName);
    if (!fs.existsSync(candidate) || !fs.statSync(candidate).isFile()) return null;
    const bytes = fs.readFileSync(candidate);
    if (bytes.length === 0 || bytes.length > 550000) return null;
    const jpegBase64 = bytes.toString("base64");
    if (jpegBase64.length > 750000) return null;
    const scanKey = `${entityType}_${entityId}`;
    scans[scanKey] = {
      scanKey,
      entityType,
      entityId,
      fileName: baseName.slice(0, 160),
      jpegBase64,
      byteSize: bytes.length,
      authorizedEmails,
      updatedByEmail: newAdmin,
      createdAt: ts,
      updatedAt: ts,
    };
    return scanKey;
  };

  const members = {};
  for (const m of Array.isArray(backup.members) ? backup.members : []) {
    const roomId = asInt(m.id);
    if (roomId <= 0) continue;
    const scanKey = tryLoadScan("member", roomId, m.documentScanUri);
    const doc = {
      roomId,
      fullName: String(m.fullName || "Member").trim().slice(0, 120) || "Member",
      phoneNumber: String(m.phoneNumber || "").trim().slice(0, 40),
      joiningDateMillis: asInt(m.joiningDate, 0),
      monthlyContribution: Math.max(0, asInt(m.monthlyContribution, 0)),
      active: Boolean(m.isActive ?? true),
      hasDocumentScan: Boolean(scanKey),
      authorizedEmails,
      updatedByEmail: newAdmin,
      createdAt: ts,
      updatedAt: ts,
    };
    if (m.cnic && String(m.cnic).trim()) doc.cnic = String(m.cnic).trim().slice(0, 40);
    if (scanKey) doc.scanKey = scanKey;
    if (m.remarks && String(m.remarks).trim()) doc.remarks = String(m.remarks).trim().slice(0, 500);
    if (asInt(m.exitDate, 0) > 0) doc.exitDateMillis = asInt(m.exitDate);
    if (m.dueFromMonth && String(m.dueFromMonth).trim()) {
      doc.dueFromMonth = String(m.dueFromMonth).trim().slice(0, 16);
    }
    members[String(roomId)] = doc;
  }

  const contribution_rates = {};
  for (const r of Array.isArray(backup.contribution_rates) ? backup.contribution_rates : []) {
    const roomId = asInt(r.id);
    if (roomId <= 0) continue;
    contribution_rates[String(roomId)] = {
      roomId,
      effectiveFromMonth: String(r.effectiveFromMonth || "").trim().slice(0, 16),
      amount: Math.max(0, asInt(r.amount, 0)),
      rateCreatedAtMillis: asInt(r.createdAt, 0),
      authorizedEmails,
      updatedByEmail: newAdmin,
      createdAt: ts,
      updatedAt: ts,
    };
  }

  const contributions = {};
  for (const c of Array.isArray(backup.contributions) ? backup.contributions : []) {
    const roomId = asInt(c.id);
    if (roomId <= 0) continue;
    const doc = {
      roomId,
      memberId: asInt(c.memberId),
      yearMonth: String(c.yearMonth || "").trim().slice(0, 16),
      amountDue: Math.max(0, asInt(c.amountDue, 0)),
      amountPaid: Math.max(0, asInt(c.amountPaid, 0)),
      paymentMethod: String(c.paymentMethod || "CASH").trim().slice(0, 32) || "CASH",
      status: String(c.status || "UNPAID").trim().slice(0, 32) || "UNPAID",
      settled: Boolean(c.isSettled ?? false),
      authorizedEmails,
      updatedByEmail: newAdmin,
      createdAt: ts,
      updatedAt: ts,
    };
    if (asInt(c.paymentDate, 0) > 0) doc.paymentDateMillis = asInt(c.paymentDate);
    if (c.remarks && String(c.remarks).trim()) doc.remarks = String(c.remarks).trim().slice(0, 500);
    contributions[String(roomId)] = doc;
  }

  const loans = {};
  for (const l of Array.isArray(backup.loans) ? backup.loans : []) {
    const roomId = asInt(l.id);
    if (roomId <= 0) continue;
    const scanKey = tryLoadScan("loan", roomId, l.documentScanUri);
    const doc = {
      roomId,
      memberId: asInt(l.memberId),
      loanAmount: Math.max(0, asInt(l.loanAmount, 0)),
      loanDateMillis: asInt(l.loanDate, 0),
      monthlyInstallment: Math.max(0, asInt(l.monthlyInstallment, 0)),
      repaymentDurationMonths: Math.max(0, asInt(l.durationMonths ?? l.repaymentDurationMonths, 1)),
      paymentMethod: String(l.paymentMethod || "CASH").trim().slice(0, 32) || "CASH",
      totalRepaid: Math.max(0, asInt(l.totalRepaid, 0)),
      status: String(l.status || "ACTIVE").trim().slice(0, 32) || "ACTIVE",
      settledOnExit: Boolean(l.isSettledOnExit ?? false),
      hasDocumentScan: Boolean(scanKey),
      authorizedEmails,
      updatedByEmail: newAdmin,
      createdAt: ts,
      updatedAt: ts,
    };
    if (l.loanReason && String(l.loanReason).trim()) {
      doc.loanReason = String(l.loanReason).trim().slice(0, 300);
    }
    if (l.remarks && String(l.remarks).trim()) doc.remarks = String(l.remarks).trim().slice(0, 500);
    if (scanKey) doc.scanKey = scanKey;
    loans[String(roomId)] = doc;
  }

  const loan_repayments = {};
  for (const rep of Array.isArray(backup.repayments) ? backup.repayments : []) {
    const roomId = asInt(rep.id);
    if (roomId <= 0) continue;
    const doc = {
      roomId,
      loanId: asInt(rep.loanId),
      memberId: asInt(rep.memberId),
      amount: Math.max(0, asInt(rep.amount, 0)),
      repaymentDateMillis: asInt(rep.repaymentDate, 0),
      paymentMethod: String(rep.paymentMethod || "CASH").trim().slice(0, 32) || "CASH",
      forYearMonth: String(rep.forYearMonth || "").trim().slice(0, 16),
      authorizedEmails,
      updatedByEmail: newAdmin,
      createdAt: ts,
      updatedAt: ts,
    };
    if (rep.remarks && String(rep.remarks).trim()) doc.remarks = String(rep.remarks).trim().slice(0, 500);
    loan_repayments[String(roomId)] = doc;
  }

  const transactions = {};
  for (const t of Array.isArray(backup.transactions) ? backup.transactions : []) {
    const roomId = asInt(t.id);
    if (roomId <= 0) continue;
    const doc = {
      roomId,
      type: String(t.type || "OTHER_INCOME").trim().slice(0, 48) || "OTHER_INCOME",
      amount: asInt(t.amount, 0),
      dateMillis: asInt(t.date, 0),
      paymentMethod: String(t.paymentMethod || "CASH").trim().slice(0, 32) || "CASH",
      description: String(t.description || "").slice(0, 500),
      authorizedEmails,
      updatedByEmail: newAdmin,
      createdAt: ts,
      updatedAt: ts,
    };
    if (asInt(t.memberId, 0) > 0) doc.memberId = asInt(t.memberId);
    if (t.remarks && String(t.remarks).trim()) doc.remarks = String(t.remarks).trim().slice(0, 500);
    if (asInt(t.referenceId, 0) > 0) doc.referenceId = asInt(t.referenceId);
    if (t.linkedContributionIds && String(t.linkedContributionIds).trim()) {
      doc.linkedContributionIds = String(t.linkedContributionIds).trim().slice(0, 1000);
    }
    transactions[String(roomId)] = doc;
  }

  return {
    schemaVersion: MIGRATION_SCHEMA_VERSION,
    sourceType: "room_backup_json",
    admins,
    users: {},
    fund: {
      name: "Amanah Circle",
      superAdminEmail: newAdmin,
      authorizedEmails,
      localSeedCompleted: true,
      updatedByEmail: newAdmin,
      createdAt: ts,
      updatedAt: ts,
    },
    meta: {
      treasury,
    },
    collections: {
      members,
      contribution_rates,
      contributions,
      loans,
      loan_repayments,
      transactions,
      scans,
    },
  };
}

export function transformSnapshotForNewOwner(
  snapshot,
  {
    newSuperAdminEmail = NEW_SUPER_ADMIN_EMAIL,
    oldSuperAdminEmail = DEFAULT_OLD_SUPER_ADMIN_EMAIL,
    includeUsers = false,
  } = {}
) {
  const newAdmin = normalizeEmail(newSuperAdminEmail);
  const oldAdmin = normalizeEmail(oldSuperAdminEmail);

  // 1. Transform /admins allowlist (preserve co-admins & historical timestamps, exclude old/new super admin, update addedByEmail)
  const admins = {};
  const activeCoAdmins = [];
  for (const [docId, entry] of Object.entries(snapshot.admins || {})) {
    const email = normalizeEmail(entry?.email || docId);
    if (!email || email === oldAdmin || email === newAdmin) continue;
    const cloned = structuredClone(entry);
    cloned.email = email;
    cloned.role = "admin";
    cloned.active = Boolean(cloned.active);
    cloned.addedByEmail = newAdmin;
    admins[email] = cloned;
    if (cloned.active) {
      activeCoAdmins.push(email);
    }
  }

  const fundExistingAuth = Array.isArray(snapshot.fund?.authorizedEmails)
    ? snapshot.fund.authorizedEmails
    : [];
  const combinedEmails = normalizeAuthorizedEmails(
    [...activeCoAdmins, ...fundExistingAuth],
    { newSuperAdminEmail: newAdmin, oldSuperAdminEmail: oldAdmin }
  );

  // 2. Transform /funds/main_committee (preserve historical updatedByEmail if present)
  let fund = null;
  if (snapshot.fund) {
    fund = structuredClone(snapshot.fund);
    fund.superAdminEmail = newAdmin;
    fund.authorizedEmails = combinedEmails;
    if (!normalizeEmail(fund.updatedByEmail)) {
      fund.updatedByEmail = newAdmin;
    }
  }

  // 3. Transform /funds/main_committee/meta (do NOT copy old migration_state blindly — written only after verification)
  const meta = {};
  if (snapshot.meta?.treasury) {
    const treasury = structuredClone(snapshot.meta.treasury);
    treasury.authorizedEmails = combinedEmails;
    if (!normalizeEmail(treasury.updatedByEmail)) {
      treasury.updatedByEmail = newAdmin;
    }
    meta.treasury = treasury;
  }

  // 4. Transform all financial & scan subcollections while preserving roomIds, amounts, timestamps, and historical updatedByEmail attribution
  const collections = {};
  for (const colName of FUND_SUBCOLLECTIONS) {
    const srcCol = snapshot.collections?.[colName] || {};
    const destCol = {};
    for (const [docId, doc] of Object.entries(srcCol)) {
      const cloned = structuredClone(doc);
      // Preserve existing document's historical updatedByEmail attribution; only normalize authorizedEmails
      const docAuth = Array.isArray(cloned.authorizedEmails)
        ? cloned.authorizedEmails
        : [];
      cloned.authorizedEmails = normalizeAuthorizedEmails(
        [...combinedEmails, ...docAuth],
        { newSuperAdminEmail: newAdmin, oldSuperAdminEmail: oldAdmin }
      );
      if (!normalizeEmail(cloned.updatedByEmail)) {
        cloned.updatedByEmail = newAdmin;
      }
      destCol[docId] = cloned;
    }
    collections[colName] = destCol;
  }

  // Users collection belongs to Firebase Auth UIDs of the old project; omit by default unless requested
  const users = includeUsers ? structuredClone(snapshot.users || {}) : {};

  return {
    schemaVersion: snapshot.schemaVersion || MIGRATION_SCHEMA_VERSION,
    sourceType: snapshot.sourceType || "firestore",
    admins,
    users,
    fund,
    meta,
    collections,
    derivedAuthorizedEmails: combinedEmails,
  };
}

export function computeSnapshotSummary(snapshot) {
  const members = Object.values(snapshot.collections?.members || {});
  const rates = Object.values(snapshot.collections?.contribution_rates || {});
  const contributions = Object.values(snapshot.collections?.contributions || {});
  const loans = Object.values(snapshot.collections?.loans || {});
  const repayments = Object.values(snapshot.collections?.loan_repayments || {});
  const transactions = Object.values(snapshot.collections?.transactions || {});
  const scans = Object.values(snapshot.collections?.scans || {});
  const admins = Object.values(snapshot.admins || {});
  const treasury = snapshot.meta?.treasury || null;

  const cashBalance = treasury ? asInt(treasury.cashBalance, 0) : 0;
  const bankBalance = treasury ? asInt(treasury.bankBalance, 0) : 0;
  const totalContributionsDue = contributions.reduce(
    (sum, c) => sum + asInt(c.amountDue, 0),
    0
  );
  const totalContributionsPaid = contributions.reduce(
    (sum, c) => sum + asInt(c.amountPaid, 0),
    0
  );
  const totalLoanAmount = loans.reduce((sum, l) => sum + asInt(l.loanAmount, 0), 0);
  const totalLoanRepaid = loans.reduce((sum, l) => sum + asInt(l.totalRepaid, 0), 0);
  const totalOutstandingLoans = loans.reduce(
    (sum, l) => sum + Math.max(0, asInt(l.loanAmount, 0) - asInt(l.totalRepaid, 0)),
    0
  );
  const totalRepaymentEntriesAmount = repayments.reduce(
    (sum, r) => sum + asInt(r.amount, 0),
    0
  );
  const totalTransactionAmount = transactions.reduce(
    (sum, t) => sum + asInt(t.amount, 0),
    0
  );
  const totalScanBytes = scans.reduce((sum, s) => sum + asInt(s.byteSize, 0), 0);

  return {
    counts: {
      admins: admins.length,
      fundExists: Boolean(snapshot.fund),
      treasuryExists: Boolean(treasury),
      members: members.length,
      activeMembers: members.filter((m) => Boolean(m.active)).length,
      contribution_rates: rates.length,
      contributions: contributions.length,
      loans: loans.length,
      loan_repayments: repayments.length,
      transactions: transactions.length,
      scans: scans.length,
    },
    financialTotals: {
      cashBalance,
      bankBalance,
      totalAvailableFunds: cashBalance + bankBalance,
      totalContributionsDue,
      totalContributionsPaid,
      totalLoanAmount,
      totalLoanRepaid,
      totalOutstandingLoans,
      totalRepaymentEntriesAmount,
      totalTransactionAmount,
      totalScanBytes,
    },
  };
}

export function reconcileSnapshots(
  expectedTransformed,
  actualTarget,
  {
    newSuperAdminEmail = NEW_SUPER_ADMIN_EMAIL,
    oldSuperAdminEmail = DEFAULT_OLD_SUPER_ADMIN_EMAIL,
  } = {}
) {
  const newAdmin = normalizeEmail(newSuperAdminEmail);
  const oldAdmin = normalizeEmail(oldSuperAdminEmail);
  const expectedSummary = computeSnapshotSummary(expectedTransformed);
  const actualSummary = computeSnapshotSummary(actualTarget);
  const errors = [];

  for (const [k, expectedVal] of Object.entries(expectedSummary.counts)) {
    const actualVal = actualSummary.counts[k];
    if (actualVal !== expectedVal) {
      errors.push(`Count mismatch for ${k}: expected ${expectedVal}, got ${actualVal}`);
    }
  }

  for (const [k, expectedVal] of Object.entries(expectedSummary.financialTotals)) {
    const actualVal = actualSummary.financialTotals[k];
    if (actualVal !== expectedVal) {
      errors.push(
        `Financial mismatch for ${k}: expected ${expectedVal}, got ${actualVal}`
      );
    }
  }

  // Ownership & security-rule integrity checks
  if (expectedTransformed.fund && !actualTarget.fund) {
    errors.push("Target funds/main_committee document is missing.");
  } else if (actualTarget.fund) {
    if (normalizeEmail(actualTarget.fund.superAdminEmail) !== newAdmin) {
      errors.push(
        `Target fund superAdminEmail mismatch: expected ${newAdmin}, got ${actualTarget.fund.superAdminEmail}`
      );
    }
    const fundEmails = (actualTarget.fund.authorizedEmails || []).map(normalizeEmail);
    if (!fundEmails.includes(newAdmin)) {
      errors.push(`Target fund authorizedEmails missing ${newAdmin}`);
    }
    if (fundEmails.includes(oldAdmin)) {
      errors.push(`Target fund authorizedEmails still contains old owner ${oldAdmin}`);
    }
  }

  for (const [id, adminDoc] of Object.entries(actualTarget.admins || {})) {
    const email = normalizeEmail(adminDoc.email || id);
    if (email === oldAdmin || email === newAdmin) {
      errors.push(`Forbidden admin allowlist entry present: ${email}`);
    }
    if (normalizeEmail(adminDoc.addedByEmail) !== newAdmin) {
      errors.push(
        `Admin ${email} has addedByEmail='${adminDoc.addedByEmail}' instead of '${newAdmin}'`
      );
    }
  }

  // Verify all expected doc IDs exist in target and preserve key IDs/attribution
  for (const colName of FUND_SUBCOLLECTIONS) {
    const expDocs = expectedTransformed.collections?.[colName] || {};
    const actDocs = actualTarget.collections?.[colName] || {};
    for (const [docId, expDoc] of Object.entries(expDocs)) {
      const actDoc = actDocs[docId];
      if (!actDoc) {
        errors.push(`Missing document ${colName}/${docId} in target`);
        continue;
      }
      if (expDoc.roomId != null && actDoc.roomId !== expDoc.roomId) {
        errors.push(
          `roomId mismatch at ${colName}/${docId}: expected ${expDoc.roomId}, got ${actDoc.roomId}`
        );
      }
      const actEmails = (actDoc.authorizedEmails || []).map(normalizeEmail);
      if (!actEmails.includes(newAdmin) || actEmails.includes(oldAdmin)) {
        errors.push(`Invalid authorizedEmails at ${colName}/${docId}`);
      }
    }
  }

  return {
    passed: errors.length === 0,
    errors,
    expectedSummary,
    actualSummary,
  };
}

export function buildMigrationPlanOperations(transformed) {
  const ops = [];
  for (const [emailKey, data] of Object.entries(transformed.admins || {})) {
    ops.push({ path: `admins/${emailKey}`, data });
  }
  if (transformed.fund) {
    ops.push({ path: `funds/${MAIN_FUND_ID}`, data: transformed.fund });
  }
  if (transformed.meta?.treasury) {
    ops.push({
      path: `funds/${MAIN_FUND_ID}/meta/treasury`,
      data: transformed.meta.treasury,
    });
  }
  for (const colName of FUND_SUBCOLLECTIONS) {
    const docs = transformed.collections?.[colName] || {};
    for (const [docId, data] of Object.entries(docs)) {
      ops.push({ path: `funds/${MAIN_FUND_ID}/${colName}/${docId}`, data });
    }
  }
  return ops;
}

export function loadCheckpoint(checkpointPath) {
  if (!checkpointPath || !fs.existsSync(checkpointPath)) {
    return { completedPaths: [] };
  }
  const parsed = JSON.parse(fs.readFileSync(checkpointPath, "utf8"));
  return {
    completedPaths: Array.isArray(parsed.completedPaths) ? parsed.completedPaths : [],
    updatedAt: parsed.updatedAt || null,
  };
}

export function saveCheckpoint(checkpointPath, completedSet) {
  if (!checkpointPath) return;
  fs.mkdirSync(path.dirname(path.resolve(checkpointPath)), { recursive: true });
  fs.writeFileSync(
    checkpointPath,
    JSON.stringify(
      {
        completedPaths: Array.from(completedSet).sort(),
        updatedAt: new Date().toISOString(),
      },
      null,
      2
    )
  );
}

/**
 * Executes an idempotent, checkpoint-resumable migration against a Firestore-like store
 * (either real firebase-admin Firestore wrapper or an in-memory test double).
 */
export async function executeIdempotentMigration(
  store,
  transformed,
  {
    checkpointPath = null,
    force = false,
    batchSize = 400,
    onProgress = () => {},
  } = {}
) {
  const ops = buildMigrationPlanOperations(transformed);
  const checkpoint = loadCheckpoint(checkpointPath);
  const completed = new Set(force ? [] : checkpoint.completedPaths);

  let written = 0;
  let skippedExisting = 0;
  let skippedCheckpoint = 0;

  const pendingOps = [];
  for (const op of ops) {
    if (completed.has(op.path)) {
      skippedCheckpoint++;
      continue;
    }
    pendingOps.push(op);
  }

  // Check existence in chunks and write missing docs in batches
  for (let i = 0; i < pendingOps.length; i += batchSize) {
    const chunk = pendingOps.slice(i, i + batchSize);
    const toWrite = [];
    for (const op of chunk) {
      if (!force) {
        const exists = await store.exists(op.path);
        if (exists) {
          skippedExisting++;
          completed.add(op.path);
          continue;
        }
      }
      toWrite.push(op);
    }
    if (toWrite.length > 0) {
      await store.writeBatch(toWrite);
      written += toWrite.length;
      for (const op of toWrite) {
        completed.add(op.path);
      }
    }
    saveCheckpoint(checkpointPath, completed);
    onProgress({ processed: i + chunk.length, total: pendingOps.length, written });
  }

  return {
    totalPlanned: ops.length,
    written,
    skippedExisting,
    skippedCheckpoint,
  };
}

export async function approveMigrationStateOnTarget(
  store,
  {
    newSuperAdminEmail = NEW_SUPER_ADMIN_EMAIL,
    approvalSource = "CLI_VERIFIED_MIGRATION",
    reconciledAtMillis = Date.now(),
    nowIso = new Date().toISOString(),
  } = {}
) {
  const ts = { __type: "timestamp", iso: nowIso };
  const docPath = `funds/${MAIN_FUND_ID}/meta/migration_state`;
  const existing = await store.getDoc(docPath);
  const payload = {
    migrationApproved: true,
    approvedByEmail: normalizeEmail(newSuperAdminEmail),
    approvalSource: String(approvalSource).slice(0, 64),
    expectedSuperAdminEmail: normalizeEmail(newSuperAdminEmail),
    schemaVersion: MIGRATION_SCHEMA_VERSION,
    reconciledAtMillis,
    createdAt: existing?.createdAt || ts,
    updatedAt: ts,
  };
  await store.writeBatch([{ path: docPath, data: payload }]);
  return payload;
}

// ──────────────── Firebase Admin Runtime Adapters ────────────────
async function loadFirebaseAdmin() {
  const [{ initializeApp, cert }, { getFirestore, Timestamp }] = await Promise.all([
    import("firebase-admin/app"),
    import("firebase-admin/firestore"),
  ]);
  return { initializeApp, cert, getFirestore, Timestamp };
}

async function connectNamedFirestore(appName, serviceAccountPath, projectId, databaseId) {
  if (!serviceAccountPath) {
    throw new Error(`Missing service account JSON path for ${appName}`);
  }
  const absPath = path.resolve(serviceAccountPath);
  if (!fs.existsSync(absPath)) {
    throw new Error(`Service account file not found: ${absPath}`);
  }
  const sa = JSON.parse(fs.readFileSync(absPath, "utf8"));
  const resolvedProjectId = projectId || sa.project_id;
  if (!resolvedProjectId) {
    throw new Error(`Missing projectId for ${appName}`);
  }
  const { initializeApp, cert, getFirestore, Timestamp } = await loadFirebaseAdmin();
  const app = initializeApp(
    {
      credential: cert(sa),
      projectId: resolvedProjectId,
    },
    appName
  );
  const db = getFirestore(app, databaseId);
  return { db, Timestamp, projectId: resolvedProjectId, databaseId };
}

function createFirestoreStoreAdapter(db, TimestampCtor) {
  return {
    async exists(docPath) {
      const snap = await db.doc(docPath).get();
      return snap.exists;
    },
    async getDoc(docPath) {
      const snap = await db.doc(docPath).get();
      return snap.exists ? encodeTimestampValue(snap.data()) : null;
    },
    async writeBatch(ops) {
      const batch = db.batch();
      for (const op of ops) {
        batch.set(db.doc(op.path), decodeTimestampValue(op.data, TimestampCtor));
      }
      await batch.commit();
    },
  };
}

async function readFirestoreSnapshot(db) {
  const readCollectionMap = async (colRef) => {
    const snap = await colRef.get();
    const out = {};
    for (const doc of snap.docs) {
      out[doc.id] = encodeTimestampValue(doc.data());
    }
    return out;
  };

  const admins = await readCollectionMap(db.collection("admins"));
  const users = await readCollectionMap(db.collection("users"));
  const fundRef = db.collection("funds").doc(MAIN_FUND_ID);
  const fundSnap = await fundRef.get();
  const fund = fundSnap.exists ? encodeTimestampValue(fundSnap.data()) : null;
  const meta = await readCollectionMap(fundRef.collection("meta"));
  const collections = {};
  for (const colName of FUND_SUBCOLLECTIONS) {
    collections[colName] = await readCollectionMap(fundRef.collection(colName));
  }

  return {
    schemaVersion: MIGRATION_SCHEMA_VERSION,
    exportedAt: new Date().toISOString(),
    sourceType: "firestore",
    admins,
    users,
    fund,
    meta,
    collections,
  };
}

export function parseArgs(argv) {
  const args = {};
  for (const raw of argv) {
    if (!raw.startsWith("--")) continue;
    const eq = raw.indexOf("=");
    if (eq === -1) {
      args[raw.slice(2)] = true;
    } else {
      args[raw.slice(2, eq)] = raw.slice(eq + 1);
    }
  }
  return args;
}

async function main() {
  const args = parseArgs(process.argv.slice(2));
  const mode = String(args.mode || "dry-run").toLowerCase();
  const databaseId = String(args.database || DEFAULT_DATABASE_ID);
  const newSuperAdmin = normalizeEmail(args["new-super-admin"] || NEW_SUPER_ADMIN_EMAIL);
  const oldSuperAdmin = normalizeEmail(
    args["old-super-admin"] || DEFAULT_OLD_SUPER_ADMIN_EMAIL
  );

  if (!["backup", "dry-run", "migrate", "verify"].includes(mode)) {
    throw new Error(
      `Unsupported --mode=${mode}. Expected one of: backup, dry-run, migrate, verify`
    );
  }

  // Load source snapshot (from Firestore, exported Firestore snapshot JSON, or Room backup.json)
  let sourceSnapshot;
  if (args["source-backup-json"]) {
    const raw = fs.readFileSync(path.resolve(args["source-backup-json"]), "utf8");
    const coAdmins = args["co-admins"]
      ? String(args["co-admins"])
          .split(",")
          .map(normalizeEmail)
          .filter(Boolean)
      : [];
    sourceSnapshot = convertRoomBackupToSnapshot(raw, {
      newSuperAdminEmail: newSuperAdmin,
      oldSuperAdminEmail: oldSuperAdmin,
      coAdminEmails: coAdmins,
      scansDir: args["scans-dir"] ? path.resolve(args["scans-dir"]) : null,
    });
  } else if (args["source-snapshot"]) {
    sourceSnapshot = JSON.parse(
      fs.readFileSync(path.resolve(args["source-snapshot"]), "utf8")
    );
  } else if (args["source-service-account"]) {
    const srcConn = await connectNamedFirestore(
      "source-app",
      args["source-service-account"],
      args["source-project"],
      databaseId
    );
    sourceSnapshot = await readFirestoreSnapshot(srcConn.db);
  } else {
    throw new Error(
      "Provide a source via --source-service-account, --source-snapshot, or --source-backup-json."
    );
  }

  if (mode === "backup") {
    const outPath = path.resolve(
      args.out || `amanah-firestore-backup-${Date.now()}.json`
    );
    fs.mkdirSync(path.dirname(outPath), { recursive: true });
    fs.writeFileSync(outPath, JSON.stringify(sourceSnapshot, null, 2));
    const summary = computeSnapshotSummary(sourceSnapshot);
    console.log(JSON.stringify({ mode, outPath, summary }, null, 2));
    return;
  }

  const transformed = transformSnapshotForNewOwner(sourceSnapshot, {
    newSuperAdminEmail: newSuperAdmin,
    oldSuperAdminEmail: oldSuperAdmin,
  });

  if (mode === "dry-run") {
    const summary = computeSnapshotSummary(transformed);
    let targetCheck = null;
    if (args["target-service-account"]) {
      const dstConn = await connectNamedFirestore(
        "target-app",
        args["target-service-account"],
        args["target-project"],
        databaseId
      );
      const targetSnapshot = await readFirestoreSnapshot(dstConn.db);
      targetCheck = {
        targetExistingSummary: computeSnapshotSummary(targetSnapshot),
        targetMigrationState: targetSnapshot.meta?.migration_state || null,
      };
    }
    const report = {
      mode: "dry-run",
      databaseId,
      newSuperAdminEmail: newSuperAdmin,
      oldSuperAdminRemoved: oldSuperAdmin,
      derivedAuthorizedEmails: transformed.derivedAuthorizedEmails,
      plannedOperations: buildMigrationPlanOperations(transformed).length,
      transformedSummary: summary,
      targetCheck,
    };
    if (args["report-out"]) {
      fs.writeFileSync(
        path.resolve(args["report-out"]),
        JSON.stringify(report, null, 2)
      );
    }
    console.log(JSON.stringify(report, null, 2));
    return;
  }

  // Target Firestore connection required for migrate / verify
  const dstConn = await connectNamedFirestore(
    "target-app",
    args["target-service-account"],
    args["target-project"],
    databaseId
  );
  const dstStore = createFirestoreStoreAdapter(dstConn.db, dstConn.Timestamp);

  if (mode === "migrate") {
    const execStats = await executeIdempotentMigration(dstStore, transformed, {
      checkpointPath: args.checkpoint ? path.resolve(args.checkpoint) : null,
      force: Boolean(args.force),
    });

    const targetAfter = await readFirestoreSnapshot(dstConn.db);
    const reconciliation = reconcileSnapshots(transformed, targetAfter, {
      newSuperAdminEmail: newSuperAdmin,
      oldSuperAdminEmail: oldSuperAdmin,
    });

    let migrationState = null;
    if (reconciliation.passed) {
      migrationState = await approveMigrationStateOnTarget(dstStore, {
        newSuperAdminEmail: newSuperAdmin,
      });
    }

    const report = {
      mode: "migrate",
      databaseId,
      targetProject: dstConn.projectId,
      execution: execStats,
      reconciliation,
      migrationStateRecorded: Boolean(migrationState),
      migrationState,
    };
    if (args["report-out"]) {
      fs.writeFileSync(
        path.resolve(args["report-out"]),
        JSON.stringify(report, null, 2)
      );
    }
    console.log(JSON.stringify(report, null, 2));
    if (!reconciliation.passed) {
      process.exitCode = 2;
    }
    return;
  }

  if (mode === "verify") {
    const targetSnapshot = await readFirestoreSnapshot(dstConn.db);
    const reconciliation = reconcileSnapshots(transformed, targetSnapshot, {
      newSuperAdminEmail: newSuperAdmin,
      oldSuperAdminEmail: oldSuperAdmin,
    });
    const gate = targetSnapshot.meta?.migration_state || null;
    const gateValid =
      Boolean(gate) &&
      gate.migrationApproved === true &&
      normalizeEmail(gate.approvedByEmail) === newSuperAdmin &&
      normalizeEmail(gate.expectedSuperAdminEmail) === newSuperAdmin;

    const report = {
      mode: "verify",
      databaseId,
      targetProject: dstConn.projectId,
      reconciliation,
      migrationGateValid: gateValid,
      migrationState: gate,
    };
    if (args["report-out"]) {
      fs.writeFileSync(
        path.resolve(args["report-out"]),
        JSON.stringify(report, null, 2)
      );
    }
    console.log(JSON.stringify(report, null, 2));
    if (!reconciliation.passed || !gateValid) {
      process.exitCode = 2;
    }
  }
}

if (
  process.argv[1] &&
  import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href
) {
  main().catch((err) => {
    console.error("Migration CLI failed:", err?.message || err);
    process.exit(1);
  });
}
