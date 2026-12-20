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

function validFixSessionPayload(userId, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId,
    name: "Morning Sun Run",
    runningFix: true,
    speedKnots: 6.5,
    trueCourseDeg: 245.0,
    assumedLatDeg: 37.7749,
    assumedLonDeg: -122.4194,
    notes: "Trade winds 15 kt",
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validSightPayload(userId, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId,
    fixId: "",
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

test("Unauthenticated user cannot read or write fixes or sights", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("fixes").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("fixes")
      .doc("fix_1")
      .set(validFixSessionPayload(ALICE_UID))
  );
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

test("Owner can store 12+ Fix Sessions with 6+ sights each (72 sights total) and legacy sights without fixId", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const fixesCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("fixes");
  const sightsCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("sights");

  // Empty subcollections list cleanly
  await assertSucceeds(fixesCol.orderBy("createdAt", "desc").get());
  await assertSucceeds(sightsCol.orderBy("observedAtEpochMs", "desc").get());

  // Legacy sight without fixId key remains accepted
  const legacyPayload = validSightPayload(ALICE_UID);
  delete legacyPayload.fixId;
  await assertSucceeds(sightsCol.doc("legacy_sight").set(legacyPayload));

  // Create 12 named fixes, each with 6 sights (72 linked sights)
  for (let f = 1; f <= 12; f++) {
    const fixId = `fix_${f}`;
    await assertSucceeds(
      fixesCol.doc(fixId).set(
        validFixSessionPayload(ALICE_UID, {
          name: `Fix #${f}`,
          runningFix: f % 2 === 0,
          speedKnots: f % 2 === 0 ? 7.2 : 0.0,
          trueCourseDeg: (f * 30) % 360,
        })
      )
    );
    for (let s = 1; s <= 6; s++) {
      await assertSucceeds(
        sightsCol.doc(`sight_${f}_${s}`).set(
          validSightPayload(ALICE_UID, {
            fixId,
            bodyId: s % 2 === 0 ? "POLARIS" : "SUN",
            bodyName: s % 2 === 0 ? "Polaris" : "Sun",
            limb: s % 2 === 0 ? "CENTER" : "LOWER",
            observedAtEpochMs: Date.now() - (f * 10 + s) * 60000,
            azimuthDeg: (s * 55) % 360,
          })
        )
      );
    }
  }

  const fixSnap = await assertSucceeds(fixesCol.get());
  const sightSnap = await assertSucceeds(sightsCol.get());
  if (fixSnap.size !== 12) {
    throw new Error(`Expected 12 fixes, got ${fixSnap.size}`);
  }
  if (sightSnap.size !== 73) {
    throw new Error(`Expected 73 sights (72 + 1 legacy), got ${sightSnap.size}`);
  }
});

test("Owner can update Fix Session motion/DR parameters, reassign sight fixId, and delete", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const fixRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("fixes")
    .doc("fix_active");
  const sightRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("sights")
    .doc("sight_edit");

  await assertSucceeds(fixRef.set(validFixSessionPayload(ALICE_UID)));
  await assertSucceeds(sightRef.set(validSightPayload(ALICE_UID)));

  // Partial update on Fix Session: switch stationary -> running, update speed/course/DR
  await assertSucceeds(
    fixRef.update({
      name: "Afternoon Running Fix",
      runningFix: true,
      speedKnots: 8.4,
      trueCourseDeg: 112.5,
      assumedLatDeg: 34.12,
      assumedLonDeg: -119.55,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject mutating immutable createdAt on Fix Session
  await assertFails(
    fixRef.update({
      createdAt: new Date(Date.now() - 300),
      updatedAt: new Date(Date.now() - 300),
    })
  );

  // Reassign sight to fix_active + toggle includedInFix + update notes
  await assertSucceeds(
    sightRef.update({
      fixId: "fix_active",
      includedInFix: false,
      notes: "Assigned to Afternoon Running Fix",
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Save manual almanac worksheet values onto sight
  await assertSucceeds(
    sightRef.update({
      limb: "LOWER",
      sextantAltDeg: 42.33,
      observedAltDeg: 42.56,
      azimuthDeg: 185.4,
      ghaDeg: 312.5,
      decDeg: -23.1,
      manualAlmanac: "v1|LOWER|2026|12|20|18|15|30|37.7749|-122.4194|0.0|0.0|42|20.0|0.0|14.0|0|0|0.0|0|0.0|308|37.5|0.00|S|23|6.0|0.00|3|52.5|0.00|0.00",
      updatedAt: new Date(Date.now() - 350),
    })
  );

  // Reject mutating immutable observedAtEpochMs
  await assertFails(
    sightRef.update({
      observedAtEpochMs: Date.now() - 99999,
      updatedAt: new Date(Date.now() - 300),
    })
  );

  // Reject oversized manualAlmanac (> 600 chars)
  await assertFails(
    sightRef.update({
      manualAlmanac: "x".repeat(601),
      updatedAt: new Date(Date.now() - 250),
    })
  );

  await assertSucceeds(sightRef.delete());
  await assertSucceeds(fixRef.delete());
});

test("Rejects shadow fields, id key, invalid speed/course, future timestamps, and bad coordinates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const fixesCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("fixes");
  const sightsCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("sights");

  // Fix Session validations
  await assertFails(
    fixesCol.doc("fix_ghost").set(validFixSessionPayload(ALICE_UID, { isAdmin: true }))
  );
  await assertFails(
    fixesCol.doc("fix_id_key").set(validFixSessionPayload(ALICE_UID, { id: "fix_id_key" }))
  );
  await assertFails(
    fixesCol.doc("fix_bad_speed").set(validFixSessionPayload(ALICE_UID, { speedKnots: 99.0 }))
  );
  await assertFails(
    fixesCol.doc("fix_bad_course").set(validFixSessionPayload(ALICE_UID, { trueCourseDeg: 380.0 }))
  );
  await assertFails(
    fixesCol.doc("fix_empty_name").set(validFixSessionPayload(ALICE_UID, { name: "" }))
  );

  // Sight validations
  await assertFails(
    sightsCol.doc("sight_ghost").set(validSightPayload(ALICE_UID, { isAdmin: true }))
  );
  await assertFails(
    sightsCol.doc("sight_id_key").set(validSightPayload(ALICE_UID, { id: "sight_id_key" }))
  );
  await assertFails(
    sightsCol
      .doc("sight_future")
      .set(validSightPayload(ALICE_UID, { createdAt: new Date(Date.now() + 60000) }))
  );
  await assertFails(
    sightsCol.doc("sight_bad_lat").set(validSightPayload(ALICE_UID, { phoneLat: 95.5 }))
  );
  await assertFails(
    sightsCol.doc("sight_bad_fixid").set(validSightPayload(ALICE_UID, { fixId: "bad/id!" }))
  );
});

test("Cross-user isolation: Bob cannot read, create, update, or delete Alice's fixes or sights", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const aliceDoc = context.firestore().collection("users").doc(ALICE_UID);
    await aliceDoc.collection("fixes").doc("alice_fix").set(validFixSessionPayload(ALICE_UID));
    await aliceDoc.collection("sights").doc("alice_sight").set(validSightPayload(ALICE_UID, { fixId: "alice_fix" }));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceFixesAsBob = bobDb.collection("users").doc(ALICE_UID).collection("fixes");
  const aliceSightsAsBob = bobDb.collection("users").doc(ALICE_UID).collection("sights");

  await assertFails(aliceFixesAsBob.get());
  await assertFails(aliceFixesAsBob.doc("alice_fix").get());
  await assertFails(aliceFixesAsBob.doc("bob_spoof").set(validFixSessionPayload(BOB_UID)));
  await assertFails(
    aliceFixesAsBob.doc("alice_fix").update({
      name: "Hijacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(aliceFixesAsBob.doc("alice_fix").delete());

  await assertFails(aliceSightsAsBob.get());
  await assertFails(aliceSightsAsBob.doc("alice_sight").get());
  await assertFails(aliceSightsAsBob.doc("bob_spoof").set(validSightPayload(BOB_UID)));
  await assertFails(
    aliceSightsAsBob.doc("alice_sight").update({
      notes: "Tampered",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(aliceSightsAsBob.doc("alice_sight").delete());
});
