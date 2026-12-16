const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");
const firebase = require("firebase/compat/app");
require("firebase/compat/firestore");

const serverTimestamp = () => firebase.firestore.FieldValue.serverTimestamp();
const hoursFromNow = (h) => new Date(Date.now() + h * 60 * 60 * 1000);

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_cadence_123";
const BOB_UID = "bob_cadence_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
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

function pastDate(msAgo = 5000) {
  return new Date(Date.now() - msAgo);
}

function validProfileDoc(uid, syncUuid, created = pastDate(10000)) {
  return {
    userId: uid,
    syncUuid,
    name: "Personal",
    iconKey: "schedule",
    colorArgb: 4281031502,
    createdAtMillis: 1700000000000,
    updatedAtMillis: 1700000001000,
    createdAt: created,
    updatedAt: created,
  };
}

function validTagDoc(uid, syncUuid, profileSyncUuid, created = pastDate(10000)) {
  return {
    userId: uid,
    syncUuid,
    profileSyncUuid,
    name: "Hydration",
    colorArgb: 4281031502,
    iconKey: "label",
    updatedAtMillis: 1700000001000,
    createdAt: created,
    updatedAt: created,
  };
}

function validRoutineDoc(
  uid,
  syncUuid,
  profileSyncUuid,
  created = pastDate(10000)
) {
  return {
    userId: uid,
    syncUuid,
    profileSyncUuid,
    name: "Drink Water",
    notes: "250ml glass",
    iconKey: "water_drop",
    colorArgb: 4281031502,
    ruleType: "AFTER_COMPLETION",
    intervalMinutes: 120,
    loopWindowStartMinutes: 420,
    loopWindowEndMinutes: 1260,
    dependencyDelayMinutes: 0,
    reminderEnabled: true,
    alertQuality: "ALARM",
    reminderOffsetMinutes: 0,
    customReminderText: "Time for water",
    active: true,
    tagSyncUuids: ["tag-uuid-1"],
    createdAtMillis: 1700000000000,
    updatedAtMillis: 1700000005000,
    createdAt: created,
    updatedAt: created,
  };
}

function validEventLogDoc(
  uid,
  syncUuid,
  profileSyncUuid,
  routineSyncUuid,
  created = pastDate(10000)
) {
  return {
    userId: uid,
    syncUuid,
    profileSyncUuid,
    routineSyncUuid,
    routineNameSnapshot: "Drink Water",
    routineIconSnapshot: "water_drop",
    routineColorArgb: 4281031502,
    loggedAtMillis: 1700000005000,
    elapsedSincePreviousMillis: 7200000,
    triggeredDownstreamNames: "",
    tagSyncUuidsCsv: "tag-uuid-1",
    note: "Felt refreshed",
    updatedAtMillis: 1700000005000,
    createdAt: created,
    updatedAt: created,
  };
}

function validTombstoneDoc(
  uid,
  syncUuid,
  entityType = "ROUTINE",
  created = pastDate(10000)
) {
  return {
    userId: uid,
    syncUuid,
    entityType,
    deletedAtMillis: 1700000010000,
    createdAt: created,
    updatedAt: created,
  };
}

test("Unauthenticated user: denied all reads and writes across user collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceRoot = unauthDb.collection("users").doc(ALICE_UID);

  await assertFails(aliceRoot.collection("profiles").get());
  await assertFails(aliceRoot.collection("routines").get());
  await assertFails(aliceRoot.collection("tags").get());
  await assertFails(aliceRoot.collection("eventLogs").get());
  await assertFails(aliceRoot.collection("tombstones").get());

  await assertFails(
    aliceRoot
      .collection("profiles")
      .doc("prof-1")
      .set(validProfileDoc(ALICE_UID, "prof-1"))
  );
  await assertFails(
    aliceRoot
      .collection("routines")
      .doc("rout-1")
      .set(validRoutineDoc(ALICE_UID, "rout-1", "prof-1"))
  );
});

test("Cross-user isolation: Bob cannot read, list, create, update, or delete Alice data", async () => {
  const created = pastDate(15000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const aliceRoot = ctx.firestore().collection("users").doc(ALICE_UID);
    await aliceRoot
      .collection("profiles")
      .doc("prof-alice")
      .set(validProfileDoc(ALICE_UID, "prof-alice", created));
    await aliceRoot
      .collection("routines")
      .doc("rout-alice")
      .set(validRoutineDoc(ALICE_UID, "rout-alice", "prof-alice", created));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceFromBob = bobDb.collection("users").doc(ALICE_UID);

  await assertFails(aliceFromBob.collection("profiles").get());
  await assertFails(aliceFromBob.collection("routines").doc("rout-alice").get());
  await assertFails(
    aliceFromBob
      .collection("routines")
      .doc("rout-alice")
      .update({ name: "Hijacked", updatedAt: pastDate(1000) })
  );
  await assertFails(
    aliceFromBob.collection("routines").doc("rout-alice").delete()
  );
  await assertFails(
    aliceFromBob
      .collection("tags")
      .doc("tag-bob")
      .set(validTagDoc(BOB_UID, "tag-bob", "prof-alice"))
  );
});

test("Authenticated owner: valid Kotlin create, partial update, list, and delete succeed across all collections", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const aliceRoot = aliceDb.collection("users").doc(ALICE_UID);
  const created = pastDate(20000);

  // Profiles create + partial update (mirrors GoogleCloudSyncAdapter)
  await assertSucceeds(
    aliceRoot
      .collection("profiles")
      .doc("prof-1")
      .set(validProfileDoc(ALICE_UID, "prof-1", created))
  );
  await assertSucceeds(
    aliceRoot.collection("profiles").doc("prof-1").update({
      name: "Work",
      iconKey: "work",
      colorArgb: 4281031502,
      updatedAtMillis: 1700000009000,
      updatedAt: pastDate(1000),
    })
  );

  // Tags create + partial update
  await assertSucceeds(
    aliceRoot
      .collection("tags")
      .doc("tag-uuid-1")
      .set(validTagDoc(ALICE_UID, "tag-uuid-1", "prof-1", created))
  );
  await assertSucceeds(
    aliceRoot.collection("tags").doc("tag-uuid-1").update({
      name: "Daily Hydration",
      updatedAtMillis: 1700000009500,
      updatedAt: pastDate(1000),
    })
  );

  // Routines create + partial update
  await assertSucceeds(
    aliceRoot
      .collection("routines")
      .doc("rout-1")
      .set(validRoutineDoc(ALICE_UID, "rout-1", "prof-1", created))
  );
  await assertSucceeds(
    aliceRoot.collection("routines").doc("rout-1").update({
      active: false,
      lastLoggedAtMillis: 1700000010000,
      nextDueAtMillis: 1700007210000,
      updatedAtMillis: 1700000010000,
      updatedAt: pastDate(1000),
    })
  );

  // EventLogs create + partial update
  await assertSucceeds(
    aliceRoot
      .collection("eventLogs")
      .doc("log-1")
      .set(validEventLogDoc(ALICE_UID, "log-1", "prof-1", "rout-1", created))
  );
  await assertSucceeds(
    aliceRoot.collection("eventLogs").doc("log-1").update({
      note: "Updated completion time",
      loggedAtMillis: 1700000003000,
      updatedAtMillis: 1700000011000,
      updatedAt: pastDate(1000),
    })
  );

  // Tombstones create + delete target routine
  await assertSucceeds(
    aliceRoot
      .collection("tombstones")
      .doc("rout-1")
      .set(validTombstoneDoc(ALICE_UID, "rout-1", "ROUTINE", created))
  );
  await assertSucceeds(aliceRoot.collection("routines").doc("rout-1").delete());

  // List queries succeed for empty and non-empty subcollections
  await assertSucceeds(aliceRoot.collection("profiles").get());
  await assertSucceeds(aliceRoot.collection("tags").get());
  await assertSucceeds(aliceRoot.collection("routines").get());
  await assertSucceeds(aliceRoot.collection("eventLogs").get());
  await assertSucceeds(aliceRoot.collection("tombstones").get());
});

test("Validation guards: reject unexpected fields, immutable mutations, bad enums, future timestamps, and out-of-range numbers", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const aliceRoot = aliceDb.collection("users").doc(ALICE_UID);
  const created = pastDate(20000);

  // Reject extra @DocumentId 'id' field on create
  await assertFails(
    aliceRoot
      .collection("profiles")
      .doc("prof-bad-id")
      .set({
        id: "prof-bad-id",
        ...validProfileDoc(ALICE_UID, "prof-bad-id", created),
      })
  );

  // Reject 'isActive' instead of 'active' on routine
  const badBoolRoutine = validRoutineDoc(ALICE_UID, "rout-bad-bool", "prof-1", created);
  delete badBoolRoutine.active;
  badBoolRoutine.isActive = true;
  await assertFails(
    aliceRoot.collection("routines").doc("rout-bad-bool").set(badBoolRoutine)
  );

  // Reject invalid enum
  await assertFails(
    aliceRoot
      .collection("routines")
      .doc("rout-bad-enum")
      .set({
        ...validRoutineDoc(ALICE_UID, "rout-bad-enum", "prof-1", created),
        ruleType: "UNKNOWN_RULE",
      })
  );

  // Reject invalid intervalMinutes (0)
  await assertFails(
    aliceRoot
      .collection("routines")
      .doc("rout-bad-int")
      .set({
        ...validRoutineDoc(ALICE_UID, "rout-bad-int", "prof-1", created),
        intervalMinutes: 0,
      })
  );

  // Reject future updatedAt timestamp
  await assertFails(
    aliceRoot
      .collection("profiles")
      .doc("prof-future")
      .set(
        validProfileDoc(
          ALICE_UID,
          "prof-future",
          new Date(Date.now() + 60000)
        )
      )
  );

  // Create valid routine, then reject immutable createdAt mutation on update
  await assertSucceeds(
    aliceRoot
      .collection("routines")
      .doc("rout-immut")
      .set(validRoutineDoc(ALICE_UID, "rout-immut", "prof-1", created))
  );
  await assertFails(
    aliceRoot.collection("routines").doc("rout-immut").update({
      createdAt: pastDate(1000),
      updatedAt: pastDate(500),
    })
  );
});

function validProfileInviteDoc(
  ownerUid,
  code,
  profileSyncUuid,
  created = pastDate(10000),
  expiresAt = hoursFromNow(24)
) {
  return {
    inviteCode: code,
    profileSyncUuid,
    profileName: "Baby Leo",
    ownerUid,
    ownerName: "Alice",
    expiresAt,
    createdAt: created,
    updatedAt: created,
  };
}

/** Joins a shared profile the way the apps do: add yourself and use the invite up, together. */
function joinWithCode(db, uid, profileSyncUuid, code, memberUids, memberNames) {
  const batch = db.batch();
  batch.update(db.collection("sharedProfiles").doc(profileSyncUuid), {
    memberUids,
    memberNames,
    inviteCode: "",
    updatedAt: serverTimestamp(),
  });
  batch.update(db.collection("profileInvites").doc(code), {
    usedByUid: uid,
    usedAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });
  return batch.commit();
}

function validSharedProfileDoc(
  ownerUid,
  syncUuid,
  inviteCode = "H7K9-M2PQ",
  memberUids = [ownerUid],
  memberNames = { [ownerUid]: "Alice" },
  created = pastDate(10000)
) {
  return {
    syncUuid,
    ownerUid,
    inviteCode,
    memberUids,
    memberNames,
    name: "Baby Leo",
    iconKey: "favorite",
    colorArgb: 4281031502,
    createdAtMillis: 1700000000000,
    updatedAtMillis: 1700000001000,
    createdAt: created,
    updatedAt: created,
  };
}

function validSharedRoutineDoc(
  updatedByUid,
  syncUuid,
  profileSyncUuid,
  memberUids,
  created = pastDate(10000)
) {
  return {
    syncUuid,
    profileSyncUuid,
    updatedByUid,
    memberUids,
    name: "Bottle Feed",
    notes: "120ml warm formula",
    iconKey: "water_drop",
    colorArgb: 4281031502,
    ruleType: "AFTER_COMPLETION",
    intervalMinutes: 180,
    loopWindowStartMinutes: 420,
    loopWindowEndMinutes: 1260,
    dependencyDelayMinutes: 0,
    reminderEnabled: true,
    alertQuality: "STANDARD_NOTIFICATION",
    reminderOffsetMinutes: 0,
    customReminderText: "Time for bottle",
    active: true,
    tagSyncUuids: ["tag-shared-1"],
    createdAtMillis: 1700000000000,
    updatedAtMillis: 1700000005000,
    createdAt: created,
    updatedAt: created,
  };
}

function validSharedEventLogDoc(
  loggedByUid,
  loggedByName,
  syncUuid,
  profileSyncUuid,
  routineSyncUuid,
  memberUids,
  created = pastDate(10000)
) {
  return {
    syncUuid,
    profileSyncUuid,
    memberUids,
    routineSyncUuid,
    routineNameSnapshot: "Bottle Feed",
    routineIconSnapshot: "water_drop",
    routineColorArgb: 4281031502,
    loggedAtMillis: 1700000005000,
    elapsedSincePreviousMillis: 10800000,
    triggeredDownstreamNames: "",
    tagSyncUuidsCsv: "tag-shared-1",
    note: "Finished 120ml",
    loggedByUid,
    loggedByName,
    updatedAtMillis: 1700000005000,
    createdAt: created,
    updatedAt: created,
  };
}

test("Shared profiles & invites: unauthenticated denied and non-member isolation enforced", async () => {
  const created = pastDate(20000);
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const assert = require("node:assert/strict");

  await assertSucceeds(
    aliceDb
      .collection("sharedProfiles")
      .doc("sp-leo")
      .set(validSharedProfileDoc(ALICE_UID, "sp-leo", "H7K9-M2PQ", [ALICE_UID], { [ALICE_UID]: "Alice" }, created))
  );
  await assertSucceeds(
    aliceDb
      .collection("profileInvites")
      .doc("H7K9-M2PQ")
      .set(validProfileInviteDoc(ALICE_UID, "H7K9-M2PQ", "sp-leo", created))
  );
  await assertSucceeds(
    aliceDb
      .collection("sharedProfiles")
      .doc("sp-leo")
      .collection("routines")
      .doc("rout-feed")
      .set(validSharedRoutineDoc(ALICE_UID, "rout-feed", "sp-leo", [ALICE_UID], created))
  );

  // Unauthenticated cannot read invites or shared profiles
  await assertFails(unauthDb.collection("profileInvites").doc("H7K9-M2PQ").get());
  await assertFails(unauthDb.collection("sharedProfiles").doc("sp-leo").get());
  await assertFails(unauthDb.collection("sharedProfiles").get());

  // Signed-in non-member Bob: unfiltered list & direct get fail, filtered list returns 0 docs
  await assertFails(bobDb.collection("sharedProfiles").get());
  await assertFails(bobDb.collection("sharedProfiles").doc("sp-leo").get());
  await assertFails(bobDb.collection("sharedProfiles").doc("sp-leo").collection("routines").get());
  await assertFails(bobDb.collection("profileInvites").get());

  const preJoinQuery = await assertSucceeds(
    bobDb.collection("sharedProfiles").where("memberUids", "array-contains", BOB_UID).get()
  );
  assert.equal(preJoinQuery.size, 0);

  // Signed-in Bob CAN look up the single invite code by ID, but cannot modify or delete Alice's invite
  const inviteSnap = await assertSucceeds(bobDb.collection("profileInvites").doc("H7K9-M2PQ").get());
  assert.equal(inviteSnap.data().profileSyncUuid, "sp-leo");
  await assertFails(
    bobDb.collection("profileInvites").doc("H7K9-M2PQ").update({
      profileName: "Hijacked",
      updatedAt: pastDate(500),
    })
  );
  await assertFails(bobDb.collection("profileInvites").doc("H7K9-M2PQ").delete());
});

test("Shared profiles & invites: join via invite code, shared collaboration, author attribution, and leave flow", async () => {
  const created = pastDate(20000);
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const assert = require("node:assert/strict");

  await assertSucceeds(
    aliceDb
      .collection("sharedProfiles")
      .doc("sp-leo")
      .set(validSharedProfileDoc(ALICE_UID, "sp-leo", "H7K9-M2PQ", [ALICE_UID], { [ALICE_UID]: "Alice" }, created))
  );
  await assertSucceeds(
    aliceDb
      .collection("profileInvites")
      .doc("H7K9-M2PQ")
      .set(validProfileInviteDoc(ALICE_UID, "H7K9-M2PQ", "sp-leo", created))
  );
  await assertSucceeds(
    aliceDb
      .collection("sharedProfiles")
      .doc("sp-leo")
      .collection("routines")
      .doc("rout-feed")
      .set(validSharedRoutineDoc(ALICE_UID, "rout-feed", "sp-leo", [ALICE_UID], created))
  );

  // Bob spoofing a third UID or mutating inviteCode during join MUST fail
  await assertFails(
    bobDb.collection("sharedProfiles").doc("sp-leo").update({
      memberUids: [ALICE_UID, BOB_UID, "charlie_999"],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    bobDb.collection("sharedProfiles").doc("sp-leo").update({
      inviteCode: "ZZZZ-9999",
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      updatedAt: pastDate(500),
    })
  );

  // Knowing the profile's ID is not enough: joining without using the invite fails
  await assertFails(
    bobDb.collection("sharedProfiles").doc("sp-leo").update({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      updatedAt: pastDate(500),
    })
  );

  // Bob joins with the invite code (Action 3), which uses the code up
  await assertSucceeds(
    joinWithCode(bobDb, BOB_UID, "sp-leo", "H7K9-M2PQ", [ALICE_UID, BOB_UID], {
      [ALICE_UID]: "Alice",
      [BOB_UID]: "Bob",
    })
  );

  // Now Bob can query & read /sharedProfiles/sp-leo and list existing subcollections immediately
  const bobSharedQuery = await assertSucceeds(
    bobDb.collection("sharedProfiles").where("memberUids", "array-contains", BOB_UID).get()
  );
  assert.equal(bobSharedQuery.size, 1);
  const bobRoutines = await assertSucceeds(
    bobDb.collection("sharedProfiles").doc("sp-leo").collection("routines").get()
  );
  assert.equal(bobRoutines.size, 1);

  // Bob cannot spoof Alice's UID when creating an event log
  await assertFails(
    bobDb
      .collection("sharedProfiles")
      .doc("sp-leo")
      .collection("eventLogs")
      .doc("log-spoof")
      .set(
        validSharedEventLogDoc(
          ALICE_UID,
          "Alice",
          "log-spoof",
          "sp-leo",
          "rout-feed",
          [ALICE_UID, BOB_UID],
          created
        )
      )
  );

  // Bob creates a log attributed to himself
  await assertSucceeds(
    bobDb
      .collection("sharedProfiles")
      .doc("sp-leo")
      .collection("eventLogs")
      .doc("log-bob-1")
      .set(
        validSharedEventLogDoc(
          BOB_UID,
          "Bob",
          "log-bob-1",
          "sp-leo",
          "rout-feed",
          [ALICE_UID, BOB_UID],
          created
        )
      )
  );

  // Alice can edit the note on Bob's log, preserving loggedByUid == BOB_UID
  await assertSucceeds(
    aliceDb
      .collection("sharedProfiles")
      .doc("sp-leo")
      .collection("eventLogs")
      .doc("log-bob-1")
      .update({
        note: "120ml + burped",
        updatedAtMillis: 1700000010000,
        updatedAt: pastDate(400),
      })
  );

  // Alice CANNOT overwrite Bob's loggedByUid on Bob's log
  await assertFails(
    aliceDb
      .collection("sharedProfiles")
      .doc("sp-leo")
      .collection("eventLogs")
      .doc("log-bob-1")
      .update({
        loggedByUid: ALICE_UID,
        updatedAtMillis: 1700000012000,
        updatedAt: pastDate(300),
      })
  );

  // Non-owner Bob cannot delete shared profile or rotate invite code
  await assertFails(bobDb.collection("sharedProfiles").doc("sp-leo").delete());
  await assertFails(
    bobDb.collection("sharedProfiles").doc("sp-leo").update({
      inviteCode: "AAAA-2222",
      updatedAtMillis: 1700000015000,
      updatedAt: pastDate(200),
    })
  );

  // Non-owner Bob can leave via Action 4
  await assertSucceeds(
    bobDb.collection("sharedProfiles").doc("sp-leo").update({
      memberUids: [ALICE_UID],
      memberNames: { [ALICE_UID]: "Alice" },
      updatedAt: pastDate(100),
    })
  );

  // After leaving, Bob loses access again
  await assertFails(bobDb.collection("sharedProfiles").doc("sp-leo").get());
  await assertFails(
    bobDb.collection("sharedProfiles").doc("sp-leo").collection("routines").get()
  );

  // Owner Alice cannot mutate immutable invite fields, and owner CAN delete profile + invite
  await assertFails(
    aliceDb.collection("profileInvites").doc("H7K9-M2PQ").update({
      profileSyncUuid: "sp-other",
      updatedAt: pastDate(50),
    })
  );
  await assertSucceeds(aliceDb.collection("profileInvites").doc("H7K9-M2PQ").delete());
  await assertSucceeds(aliceDb.collection("sharedProfiles").doc("sp-leo").delete());
});


test("Invite keycards: owner-only, expiring, single-use, and retired when a member is removed", async () => {
  const created = pastDate(20000);
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const carolDb = testEnv.authenticatedContext("carol_cadence_789").firestore();
  const CAROL_UID = "carol_cadence_789";
  const assert = require("node:assert/strict");

  // Before sharing, the app checks whether the shared profile already exists
  const before = await assertSucceeds(aliceDb.collection("sharedProfiles").doc("sp-leo").get());
  assert.equal(before.exists, false);

  await assertSucceeds(
    aliceDb
      .collection("sharedProfiles")
      .doc("sp-leo")
      .set(validSharedProfileDoc(ALICE_UID, "sp-leo", "H7K9-M2PQ", [ALICE_UID], { [ALICE_UID]: "Alice" }, created))
  );

  // Once it exists, non-members still can't read it
  await assertFails(bobDb.collection("sharedProfiles").doc("sp-leo").get());

  // Invites must expire within 24 hours (plus an hour of clock slack), and not in the past
  await assertFails(
    aliceDb.collection("profileInvites").doc("H7K9-M2PQ")
      .set(validProfileInviteDoc(ALICE_UID, "H7K9-M2PQ", "sp-leo", created, hoursFromNow(48)))
  );
  await assertFails(
    aliceDb.collection("profileInvites").doc("H7K9-M2PQ")
      .set(validProfileInviteDoc(ALICE_UID, "H7K9-M2PQ", "sp-leo", created, pastDate(1000)))
  );
  const { expiresAt: _omitted, ...noExpiry } = validProfileInviteDoc(ALICE_UID, "H7K9-M2PQ", "sp-leo", created);
  await assertFails(aliceDb.collection("profileInvites").doc("H7K9-M2PQ").set(noExpiry));

  // Only the owner can issue a code, and only the profile's current code
  await assertFails(
    bobDb.collection("profileInvites").doc("H7K9-M2PQ")
      .set(validProfileInviteDoc(BOB_UID, "H7K9-M2PQ", "sp-leo", created))
  );
  await assertFails(
    aliceDb.collection("profileInvites").doc("AAAA-2222")
      .set(validProfileInviteDoc(ALICE_UID, "AAAA-2222", "sp-leo", created))
  );
  await assertSucceeds(
    aliceDb.collection("profileInvites").doc("H7K9-M2PQ")
      .set(validProfileInviteDoc(ALICE_UID, "H7K9-M2PQ", "sp-leo", created))
  );

  // The expiry can't be extended later
  await assertFails(
    aliceDb.collection("profileInvites").doc("H7K9-M2PQ").update({
      expiresAt: hoursFromNow(20),
      updatedAt: pastDate(100),
    })
  );

  // Bob can't mark the invite used without joining, or join without marking it used
  await assertFails(
    bobDb.collection("profileInvites").doc("H7K9-M2PQ").update({
      usedByUid: BOB_UID,
      usedAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    })
  );
  await assertFails(
    bobDb.collection("sharedProfiles").doc("sp-leo").update({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      inviteCode: "",
      updatedAt: serverTimestamp(),
    })
  );

  // Bob joins with the code; the profile's code is cleared and the invite records who used it
  await assertSucceeds(
    joinWithCode(bobDb, BOB_UID, "sp-leo", "H7K9-M2PQ", [ALICE_UID, BOB_UID], {
      [ALICE_UID]: "Alice",
      [BOB_UID]: "Bob",
    })
  );
  const afterJoin = await assertSucceeds(bobDb.collection("sharedProfiles").doc("sp-leo").get());
  assert.equal(afterJoin.data().inviteCode, "");
  const usedInvite = await assertSucceeds(bobDb.collection("profileInvites").doc("H7K9-M2PQ").get());
  assert.equal(usedInvite.data().usedByUid, BOB_UID);

  // Single use: Carol can't join with the same code
  await assertFails(
    joinWithCode(carolDb, CAROL_UID, "sp-leo", "H7K9-M2PQ", [ALICE_UID, BOB_UID, CAROL_UID], {
      [ALICE_UID]: "Alice",
      [BOB_UID]: "Bob",
      [CAROL_UID]: "Carol",
    })
  );

  // Expired codes don't work, even if the invite still exists
  await assertSucceeds(
    aliceDb.collection("sharedProfiles").doc("sp-leo").update({
      inviteCode: "PQRS-2345",
      updatedAt: pastDate(50),
    })
  );
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("profileInvites").doc("PQRS-2345")
      .set(validProfileInviteDoc(ALICE_UID, "PQRS-2345", "sp-leo", created, pastDate(60000)));
  });
  await assertFails(
    joinWithCode(carolDb, CAROL_UID, "sp-leo", "PQRS-2345", [ALICE_UID, BOB_UID, CAROL_UID], {
      [ALICE_UID]: "Alice",
      [BOB_UID]: "Bob",
      [CAROL_UID]: "Carol",
    })
  );

  // A fresh code lets Carol join
  await assertSucceeds(
    aliceDb.collection("sharedProfiles").doc("sp-leo").update({
      inviteCode: "TUVW-6789",
      updatedAt: pastDate(40),
    })
  );
  await assertSucceeds(
    aliceDb.collection("profileInvites").doc("TUVW-6789")
      .set(validProfileInviteDoc(ALICE_UID, "TUVW-6789", "sp-leo", created))
  );
  await assertSucceeds(
    joinWithCode(carolDb, CAROL_UID, "sp-leo", "TUVW-6789", [ALICE_UID, BOB_UID, CAROL_UID], {
      [ALICE_UID]: "Alice",
      [BOB_UID]: "Bob",
      [CAROL_UID]: "Carol",
    })
  );

  // The owner issues another code, then removes Bob
  await assertSucceeds(
    aliceDb.collection("sharedProfiles").doc("sp-leo").update({
      inviteCode: "XYZA-2345",
      updatedAt: pastDate(30),
    })
  );
  await assertSucceeds(
    aliceDb.collection("profileInvites").doc("XYZA-2345")
      .set(validProfileInviteDoc(ALICE_UID, "XYZA-2345", "sp-leo", created))
  );

  // Removing a member must retire the current code
  await assertFails(
    aliceDb.collection("sharedProfiles").doc("sp-leo").update({
      memberUids: [ALICE_UID, CAROL_UID],
      memberNames: { [ALICE_UID]: "Alice", [CAROL_UID]: "Carol" },
      updatedAt: pastDate(20),
    })
  );
  await assertSucceeds(
    aliceDb.collection("sharedProfiles").doc("sp-leo").update({
      memberUids: [ALICE_UID, CAROL_UID],
      memberNames: { [ALICE_UID]: "Alice", [CAROL_UID]: "Carol" },
      inviteCode: "",
      updatedAt: pastDate(10),
    })
  );

  // The removed member can't get back in with the profile's ID or the retired code
  await assertFails(bobDb.collection("sharedProfiles").doc("sp-leo").get());
  await assertFails(
    bobDb.collection("sharedProfiles").doc("sp-leo").update({
      memberUids: [ALICE_UID, CAROL_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [CAROL_UID]: "Carol", [BOB_UID]: "Bob" },
      updatedAt: serverTimestamp(),
    })
  );
  await assertFails(
    joinWithCode(bobDb, BOB_UID, "sp-leo", "XYZA-2345", [ALICE_UID, CAROL_UID, BOB_UID], {
      [ALICE_UID]: "Alice",
      [CAROL_UID]: "Carol",
      [BOB_UID]: "Bob",
    })
  );
});

test("At Set Times: schedules are validated and required for the rule", async () => {
  const aliceRoot = testEnv.authenticatedContext(ALICE_UID).firestore().collection("users").doc(ALICE_UID);
  const created = pastDate(20000);
  const schedule = {
    timesMinutes: [480, 1200],
    repeats: true,
    pattern: "DAYS_OF_WEEK",
    daysOfWeek: 31,
    daysOfMonth: [1],
    everyNDays: 2,
    startDate: null,
    dates: [],
    graceMinutes: 60,
    editedAtMillis: 1700000000000,
    tallyResetAtMillis: null,
  };
  const doc = (id, extra) => ({ ...validRoutineDoc(ALICE_UID, id, "prof-1", created), ruleType: "SET_TIMES", ...extra });
  const routines = aliceRoot.collection("routines");

  await assertSucceeds(routines.doc("rout-set").set(doc("rout-set", { setTimes: schedule })));
  // Editing the schedule and resetting the tally
  await assertSucceeds(
    routines.doc("rout-set").update({
      setTimes: { ...schedule, timesMinutes: [540], tallyResetAtMillis: 1700000100000 },
      updatedAtMillis: 1700000100000,
      updatedAt: pastDate(1000),
    })
  );
  // The rule needs a schedule
  await assertFails(routines.doc("rout-none").set(doc("rout-none", {})));
  // Bad schedules
  const bad = [
    { timesMinutes: [] },
    { timesMinutes: Array.from({ length: 13 }, (_, i) => i * 60) },
    { pattern: "HOURLY" },
    { daysOfWeek: 128 },
    { everyNDays: 1 },
    { graceMinutes: 45 },
    { startDate: "tomorrow" },
    { extra: true },
  ];
  for (const [i, patch] of bad.entries()) {
    await assertFails(routines.doc(`rout-bad-${i}`).set(doc(`rout-bad-${i}`, { setTimes: { ...schedule, ...patch } })));
  }
  // Other rules may carry a schedule left from before (it's ignored), but not a broken one
  await assertSucceeds(
    routines.doc("rout-old").set({ ...validRoutineDoc(ALICE_UID, "rout-old", "prof-1", created), setTimes: schedule })
  );
  await assertFails(
    routines.doc("rout-old2").set({ ...validRoutineDoc(ALICE_UID, "rout-old2", "prof-1", created), setTimes: "daily" })
  );
});

test("colours: the web app's whole-number doubles are accepted, fractions aren't", async () => {
  const aliceRoot = testEnv.authenticatedContext(ALICE_UID).firestore().collection("users").doc(ALICE_UID);
  // Sage as a Compose colour long: 0xFF2B5B4E << 32, signed. Past 2^53, so the JS SDK sends a double.
  const sage = -59853779473793024;
  await assertSucceeds(
    aliceRoot.collection("profiles").doc("prof-web").set({ ...validProfileDoc(ALICE_UID, "prof-web"), colorArgb: sage })
  );
  await assertSucceeds(
    aliceRoot.collection("tags").doc("tag-web").set({ ...validTagDoc(ALICE_UID, "tag-web", "prof-web"), colorArgb: sage })
  );
  await assertSucceeds(
    aliceRoot.collection("routines").doc("rout-web").set({ ...validRoutineDoc(ALICE_UID, "rout-web", "prof-web"), colorArgb: sage })
  );
  await assertFails(
    aliceRoot.collection("profiles").doc("prof-frac").set({ ...validProfileDoc(ALICE_UID, "prof-frac"), colorArgb: 1.5 })
  );
  await assertFails(
    aliceRoot.collection("profiles").doc("prof-str").set({ ...validProfileDoc(ALICE_UID, "prof-str"), colorArgb: "sage" })
  );
});
