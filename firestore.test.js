const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_patient_123";
const BOB_UID = "bob_patient_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validRecordPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    category: "LAB_TEST",
    source: "WHATSAPP",
    recordDateMillis: Date.now() - 86400000,
    encryptedPayload: "QUVTLTI1Ni1HQ00tZW5jcnlwdGVkLXBhdGllbnQtcGF5bG9hZC1leGFtcGxl",
    iv: "MTIzNDU2Nzg5MDEy",
    keyVersion: 1,
    hasAttachment: true,
    pinned: false,
    attachmentSha256: "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validVaultConfigPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    keyAlgorithm: "AES-256-GCM",
    kdfAlgorithm: "PBKDF2WithHmacSHA256",
    saltBase64: "c2FsdF8xNl9ieXRlc19hYmNkZWY=",
    verifierCiphertext: "dmVyaWZpZXJfY2lwaGVydGV4dF9hYmNkZWZnaGlqa2xtbm9w",
    verifierIv: "MTIzNDU2Nzg5MDEy",
    keyFingerprint: "A1B2C3D4E5F60718",
    passphraseProtected: true,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validImportSourcePayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    sourceType: "WHATSAPP",
    label: "WhatsApp Documents",
    permissionGranted: true,
    recordsImportedCount: 3,
    lastSyncedAtMillis: Date.now() - 1000,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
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

test("Unauthenticated user cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("records").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("records")
      .doc("rec_1")
      .set(validRecordPayload(ALICE_UID))
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("vaultConfig")
      .doc("primary")
      .set(validVaultConfigPayload(ALICE_UID))
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("importSources")
      .doc("src_whatsapp")
      .set(validImportSourcePayload(ALICE_UID))
  );
});

test("Owner can create, list, partial-update, and delete encrypted health records", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const recordsCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("records");

  // Empty list query matches Kotlin repository observeRecords(userId)
  await assertSucceeds(recordsCol.orderBy("recordDateMillis", "desc").get());

  // Create with optional attachmentSha256
  await assertSucceeds(recordsCol.doc("rec_lab_01").set(validRecordPayload(ALICE_UID)));

  // Create without optional attachmentSha256 (mirrors .filterValues { it != null })
  const payloadNoAttach = validRecordPayload(ALICE_UID, { hasAttachment: false });
  delete payloadNoAttach.attachmentSha256;
  await assertSucceeds(recordsCol.doc("rec_rx_02").set(payloadNoAttach));

  // Partial update: pin toggle
  await assertSucceeds(
    recordsCol.doc("rec_lab_01").update({
      pinned: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Partial update: edit encrypted payload & category
  await assertSucceeds(
    recordsCol.doc("rec_lab_01").update({
      category: "DIAGNOSTIC_REPORT",
      encryptedPayload: "bmV3X2VuY3J5cHRlZF9wYXlsb2FkX3dpdGhfdXBkYXRlZF9ub3Rlcw==",
      iv: "OTg3NjU0MzIxMDk4",
      updatedAt: new Date(Date.now() - 250),
    })
  );

  // List query succeeds
  await assertSucceeds(recordsCol.orderBy("recordDateMillis", "desc").get());

  // Delete succeeds
  await assertSucceeds(recordsCol.doc("rec_rx_02").delete());
});

test("Security bounds reject shadow fields, @DocumentId id field, immutable mutations, and future timestamps", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const recordsCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("records");

  await assertSucceeds(recordsCol.doc("rec_01").set(validRecordPayload(ALICE_UID)));

  // Reject ghost/shadow field
  await assertFails(
    recordsCol
      .doc("rec_shadow")
      .set(validRecordPayload(ALICE_UID, { isAdminVerified: true }))
  );

  // Reject @DocumentId 'id' inside written document body
  await assertFails(
    recordsCol
      .doc("rec_with_id")
      .set(validRecordPayload(ALICE_UID, { id: "rec_with_id" }))
  );

  // Reject invalid category enum
  await assertFails(
    recordsCol
      .doc("rec_bad_cat")
      .set(validRecordPayload(ALICE_UID, { category: "invalid_cat" }))
  );

  // Reject future timestamp
  await assertFails(
    recordsCol
      .doc("rec_future")
      .set(
        validRecordPayload(ALICE_UID, {
          createdAt: new Date(Date.now() + 60000),
          updatedAt: new Date(Date.now() + 60000),
        })
      )
  );

  // Reject immutable createdAt mutation
  await assertFails(
    recordsCol.doc("rec_01").update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Reject immutable userId hijacking
  await assertFails(
    recordsCol.doc("rec_01").update({
      userId: BOB_UID,
      updatedAt: new Date(Date.now() - 100),
    })
  );
});

test("Cross-user isolation blocks Bob from reading or modifying Alice's vault and records", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db
      .collection("users")
      .doc(ALICE_UID)
      .collection("records")
      .doc("alice_rec")
      .set(validRecordPayload(ALICE_UID));
    await db
      .collection("users")
      .doc(ALICE_UID)
      .collection("vaultConfig")
      .doc("primary")
      .set(validVaultConfigPayload(ALICE_UID));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("records").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("records")
      .doc("alice_rec")
      .get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("records")
      .doc("alice_rec")
      .update({ pinned: true, updatedAt: new Date(Date.now() - 500) })
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("vaultConfig")
      .doc("primary")
      .get()
  );
});

test("Owner can manage vaultConfig and importSources cleanly", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const vaultDoc = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("vaultConfig")
    .doc("primary");

  await assertSucceeds(vaultDoc.set(validVaultConfigPayload(ALICE_UID)));
  await assertSucceeds(
    vaultDoc.update({
      passphraseProtected: true,
      keyFingerprint: "FF00AA11BB22CC33",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  const sourceDoc = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("importSources")
    .doc("whatsapp_docs");
  await assertSucceeds(sourceDoc.set(validImportSourcePayload(ALICE_UID)));
  await assertSucceeds(
    sourceDoc.update({
      recordsImportedCount: 12,
      lastSyncedAtMillis: Date.now() - 500,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("importSources").get()
  );
});
