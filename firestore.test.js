const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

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

test("Unauthenticated user cannot read or write user data", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("sessions").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("sessions").doc("s1").set({
      userId: ALICE_UID,
      title: "Unauth session",
      modeKey: "UNIVERSAL",
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Owner can create, read, update user profile preferences and rejects invalid values", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 5000);
  const newer = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      themePreference: "DARK",
      defaultMode: "UNIVERSAL",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      themePreference: "LIGHT",
      defaultMode: "CODE",
      updatedAt: newer,
    })
  );

  // Reject cross-user read and write
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      themePreference: "SYSTEM",
      updatedAt: newer,
    })
  );

  // Reject immutable createdAt modification
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: newer,
      updatedAt: newer,
    })
  );

  // Reject ghost field
  await assertFails(
    aliceDb.collection("users").doc("ghost_user").set({
      userId: "ghost_user",
      themePreference: "DARK",
      defaultMode: "UNIVERSAL",
      isAdmin: true,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Reject invalid enum
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      defaultMode: "INVALID_MODE",
      updatedAt: newer,
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      themePreference: "DARK",
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Owner can manage sessions and messages; cross-user and extra keys are denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);

  // Empty list query succeeds without undefined property error
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").orderBy("updatedAt", "desc").get()
  );

  // Create session without @DocumentId "id" key
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1").set({
      userId: ALICE_UID,
      title: "Квантовая запутанность",
      modeKey: "TUTOR",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Update session mode and timestamp
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1").update({
      modeKey: "CODE",
      updatedAt: updated,
    })
  );

  // Reject creating session with redundant id field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_2").set({
      id: "sess_2",
      userId: ALICE_UID,
      title: "Bad ID",
      modeKey: "UNIVERSAL",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Create user message
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("sess_1")
      .collection("messages")
      .doc("msg_1")
      .set({
        userId: ALICE_UID,
        role: "user",
        content: "Привет, univers AI!",
        hasImage: false,
        createdAt: created,
        updatedAt: created,
      })
  );

  // List messages ordered by createdAt succeeds for owner
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("sess_1")
      .collection("messages")
      .orderBy("createdAt", "asc")
      .get()
  );

  // Reject cross-user session/message reads & deletes
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("sess_1")
      .collection("messages")
      .get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1").delete()
  );

  // Reject role mutation on message update
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("sess_1")
      .collection("messages")
      .doc("msg_1")
      .update({
        role: "model",
        updatedAt: updated,
      })
  );

  // Reject empty content or invalid role
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("sess_1")
      .collection("messages")
      .doc("msg_2")
      .set({
        userId: ALICE_UID,
        role: "system",
        content: "Spoof",
        hasImage: false,
        createdAt: created,
        updatedAt: created,
      })
  );

  // Owner can delete message and session
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("sess_1")
      .collection("messages")
      .doc("msg_1")
      .delete()
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1").delete()
  );
});
