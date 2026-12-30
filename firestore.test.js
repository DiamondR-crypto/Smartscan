const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_enterprise_1";
const BOB_UID = "bob_enterprise_2";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validScanPayload(userId, overrides = {}) {
  const ts = new Date(Date.now() - 5000);
  return {
    userId,
    title: "Factura Proveedor ACME #1042",
    documentType: "INVOICE",
    scriptMode: "PRINTED",
    extractionMode: "CUSTOM",
    requestedFields: "RFC, Total, Fecha",
    summary: "Factura de servicios profesionales por 12,500 MXN.",
    fullText: "ACME S.A. de C.V. RFC: ACM010101ABC Total: $12,500.00 Fecha: 2026-12-20",
    extractedFields: {
      RFC: "ACM010101ABC",
      Total: "$12,500.00",
      Fecha: "2026-12-20",
    },
    confidenceLabel: "ALTA",
    sourceType: "CAMERA",
    pageCount: 1,
    createdAt: ts,
    updatedAt: ts,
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

test("Unauthenticated user: cannot read, list, or write scans", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/scans`).get());
  await assertFails(
    unauthDb.collection(`users/${ALICE_UID}/scans`).doc("scan_1").set(validScanPayload(ALICE_UID))
  );
});

test("Owner: valid create, list (including empty), partial update, and delete succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();

  // Empty subcollection list must succeed
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/scans`).get());

  // Create without @DocumentId `id` key
  const docRef = aliceDb.collection(`users/${ALICE_UID}/scans`).doc("scan_001");
  await assertSucceeds(docRef.set(validScanPayload(ALICE_UID)));

  // List non-empty subcollection
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/scans`).get());

  // Get single doc
  await assertSucceeds(docRef.get());

  // Partial update of mutable fields preserving createdAt & userId
  await assertSucceeds(
    docRef.update({
      title: "Factura ACME Corregida",
      extractedFields: {
        RFC: "ACM010101ABC",
        Total: "$12,800.00",
        Fecha: "2026-12-20",
      },
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Delete own scan
  await assertSucceeds(docRef.delete());
});

test("Cross-user isolation: Bob cannot read, list, update, or delete Alice scans", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx
      .firestore()
      .collection(`users/${ALICE_UID}/scans`)
      .doc("alice_scan")
      .set(validScanPayload(ALICE_UID));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection(`users/${ALICE_UID}/scans`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/scans`).doc("alice_scan").get());
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/scans`).doc("alice_scan").update({
      title: "Hack",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(bobDb.collection(`users/${ALICE_UID}/scans`).doc("alice_scan").delete());
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/scans`).doc("bob_inject").set(validScanPayload(BOB_UID))
  );
});

test("Schema & Red Team guards: reject extra id field, spoofed userId, invalid enum, future timestamp, and shadow update", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();

  // Reject @DocumentId `id` field inside body
  await assertFails(
    aliceDb
      .collection(`users/${ALICE_UID}/scans`)
      .doc("bad_id_field")
      .set(validScanPayload(ALICE_UID, { id: "bad_id_field" }))
  );

  // Reject spoofed userId
  await assertFails(
    aliceDb
      .collection(`users/${ALICE_UID}/scans`)
      .doc("spoof_uid")
      .set(validScanPayload(BOB_UID))
  );

  // Reject invalid documentType enum
  await assertFails(
    aliceDb
      .collection(`users/${ALICE_UID}/scans`)
      .doc("bad_enum")
      .set(validScanPayload(ALICE_UID, { documentType: "UNKNOWN_TYPE" }))
  );

  // Reject tampered future timestamp
  await assertFails(
    aliceDb
      .collection(`users/${ALICE_UID}/scans`)
      .doc("future_ts")
      .set(validScanPayload(ALICE_UID, { createdAt: new Date(Date.now() + 60000) }))
  );

  // Reject shadow ghost field on update & immutable createdAt overwrite
  const goodRef = aliceDb.collection(`users/${ALICE_UID}/scans`).doc("good_scan");
  await assertSucceeds(goodRef.set(validScanPayload(ALICE_UID)));

  await assertFails(
    goodRef.update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    goodRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    goodRef.update({
      title: "",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});
