const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_101";
const BOB_UID = "bob_uid_202";
const VALID_SHA256 = "a".repeat(64);

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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

test("Unauthenticated requests are denied across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("savedCases").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("caseNotes").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("auditLogs").get());
});

test("Owner can create, update, list, and delete SavedCase with HTTPS URLs and respects ARCHIVED terminal lock", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 5000);
  const caseRef = aliceDb.collection("users").doc(ALICE_UID).collection("savedCases").doc("case_fbi_1");

  await assertSucceeds(
    caseRef.set({
      userId: ALICE_UID,
      source: "FBI_WANTED",
      externalRef: "fbi_12345",
      title: "Public Cyber Advisory Notice",
      subtitle: "Cyber Division",
      jurisdiction: "Washington Field Office",
      officialUrl: "https://www.fbi.gov/wanted/cyber/example",
      thumbnailUrl: "https://www.fbi.gov/wanted/cyber/example/image.jpg",
      summary: "Official public notice text.",
      status: "ACTIVE",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("savedCases").get());

  // Reject non-HTTPS officialUrl (XSS / cleartext defense)
  await assertFails(
    caseRef.update({
      officialUrl: "javascript:alert(1)",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject Ghost Field (Shadow Update test)
  await assertFails(
    caseRef.update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Transition to ARCHIVED
  await assertSucceeds(
    caseRef.update({
      status: "ARCHIVED",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Terminal lock prevents modification after ARCHIVED
  await assertFails(
    caseRef.update({
      status: "ACTIVE",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(caseRef.delete());
});

test("Cross-user isolation blocks Bob from reading or writing Alice's workspace", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("caseNotes").doc("note_1").set({
      userId: ALICE_UID,
      caseRef: "GENERAL",
      title: "Landmark Note",
      content: "Verified coastline signage.",
      classification: "LANDMARK_CUE",
      integrityDigest: VALID_SHA256,
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("caseNotes").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("caseNotes").doc("note_1").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("caseNotes").doc("note_1").update({
      title: "Tampered",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Audit logs are strictly append-only and reject tampered timestamps or mutations", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const logRef = aliceDb.collection("users").doc(ALICE_UID).collection("auditLogs").doc("log_1");

  // Reject future timestamp
  await assertFails(
    logRef.set({
      userId: ALICE_UID,
      actionType: "REGISTRY_SEARCH",
      detail: "Searched FBI Wanted public feed",
      complianceVerified: true,
      sha256Chain: VALID_SHA256,
      createdAt: new Date(Date.now() + 60000),
    })
  );

  // Valid creation succeeds
  await assertSucceeds(
    logRef.set({
      userId: ALICE_UID,
      actionType: "REGISTRY_SEARCH",
      detail: "Searched FBI Wanted public feed",
      complianceVerified: true,
      sha256Chain: VALID_SHA256,
      createdAt: new Date(Date.now() - 1000),
    })
  );

  // Immutable: update and delete must fail
  await assertFails(logRef.update({ detail: "Erased" }));
  await assertFails(logRef.delete());
});
