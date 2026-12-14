const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_navigator_1";
const BOB_UID = "bob_navigator_2";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validSightPayload(userId, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId,
    bodyId: "SUN",
    bodyName: "Sun (LL)",
    limb: "LOWER",
    almanacStandard: "USNO",
    observedAtEpochMs: Date.now() - 2000,
    sextantAltDeg: 42.35,
    observedAltDeg: 42.58,
    azimuthDeg: 184.2,
    phoneLat: 37.7749,
    phoneLon: -122.4194,
    phoneLocationAvailable: true,
    ghaDeg: 312.45,
    decDeg: -23.12,
    dampingTauSec: 1.2,
    jitterArcMin: 1.8,
    includedInFix: true,
    notes: "Clear horizon",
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

test("Unauthenticated user cannot read or write sights", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("sights").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sights")
      .doc("sight_1")
      .set(validSightPayload(ALICE_UID))
  );
});

test("Owner can list empty sights collection and create 20+ sights", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const sightsCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("sights");

  // Empty subcollection list must succeed
  await assertSucceeds(sightsCol.orderBy("observedAtEpochMs", "desc").get());

  // Create 22 sights matching Kotlin payload (no @DocumentId 'id' field)
  for (let i = 1; i <= 22; i++) {
    await assertSucceeds(
      sightsCol.doc(`sight_${i}`).set(
        validSightPayload(ALICE_UID, {
          bodyId: i % 2 === 0 ? "POLARIS" : "SUN",
          bodyName: i % 2 === 0 ? "Polaris" : "Sun",
          limb: i % 2 === 0 ? "CENTER" : "LOWER",
          almanacStandard: i % 3 === 0 ? "IMCCE" : "USNO",
          observedAtEpochMs: Date.now() - i * 60000,
          sextantAltDeg: 20 + i,
          observedAltDeg: 20.1 + i,
          azimuthDeg: (i * 15) % 360,
        })
      )
    );
  }

  const snap = await assertSucceeds(
    sightsCol.orderBy("observedAtEpochMs", "desc").get()
  );
  if (snap.size !== 22) {
    throw new Error(`Expected 22 sights, got ${snap.size}`);
  }
});

test("Owner can partially update includedInFix and notes, and delete sights", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const docRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("sights")
    .doc("sight_edit");

  await assertSucceeds(docRef.set(validSightPayload(ALICE_UID)));

  // Partial update: toggle includedInFix
  await assertSucceeds(
    docRef.update({
      includedInFix: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Partial update: edit notes
  await assertSucceeds(
    docRef.update({
      notes: "Verified against IMCCE Éphémérides",
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Reject mutating immutable createdAt or observedAltDeg
  await assertFails(
    docRef.update({
      createdAt: new Date(Date.now() - 300),
      updatedAt: new Date(Date.now() - 300),
    })
  );
  await assertFails(
    docRef.update({
      observedAltDeg: 89.0,
      updatedAt: new Date(Date.now() - 300),
    })
  );

  await assertSucceeds(docRef.delete());
});

test("Rejects shadow fields, @DocumentId id key, future timestamps, and out-of-range coordinates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const sightsCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("sights");

  // Shadow / Ghost field rejected
  await assertFails(
    sightsCol
      .doc("sight_ghost")
      .set(validSightPayload(ALICE_UID, { isAdmin: true }))
  );

  // Document body 'id' key rejected (conflicts with @DocumentId)
  await assertFails(
    sightsCol
      .doc("sight_id_key")
      .set(validSightPayload(ALICE_UID, { id: "sight_id_key" }))
  );

  // Future timestamp rejected
  await assertFails(
    sightsCol
      .doc("sight_future")
      .set(validSightPayload(ALICE_UID, { createdAt: new Date(Date.now() + 60000) }))
  );

  // Invalid phone latitude (> 90) rejected
  await assertFails(
    sightsCol
      .doc("sight_bad_lat")
      .set(validSightPayload(ALICE_UID, { phoneLat: 95.5 }))
  );

  // Invalid almanac standard rejected
  await assertFails(
    sightsCol
      .doc("sight_bad_almanac")
      .set(validSightPayload(ALICE_UID, { almanacStandard: "UNKNOWN" }))
  );
});

test("Cross-user isolation: Bob cannot read, create, update, or delete Alice's sights", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context
      .firestore()
      .collection("users")
      .doc(ALICE_UID)
      .collection("sights")
      .doc("alice_sight")
      .set(validSightPayload(ALICE_UID));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceColAsBob = bobDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("sights");

  await assertFails(aliceColAsBob.get());
  await assertFails(aliceColAsBob.doc("alice_sight").get());
  await assertFails(
    aliceColAsBob.doc("bob_spoof").set(validSightPayload(BOB_UID))
  );
  await assertFails(
    aliceColAsBob.doc("alice_sight").update({
      notes: "Tampered",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(aliceColAsBob.doc("alice_sight").delete());
});
