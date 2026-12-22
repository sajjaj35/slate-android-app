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

test("Unauthenticated users are denied all session, message, and note access", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(db.collection("users").doc(ALICE_UID).collection("sessions").get());
  await assertFails(db.collection("users").doc(ALICE_UID).collection("notes").get());
  await assertFails(
    db.collection("users").doc(ALICE_UID).collection("notes").doc("note_1").set({
      userId: ALICE_UID,
      title: "Nope",
      content: "Denied",
      source: "MANUAL",
      pinned: false,
      tags: [],
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Owner can create, update, list, and delete chat sessions and messages", async () => {
  const db = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);

  const sessionRef = db.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1");

  await assertSucceeds(
    sessionRef.set({
      userId: ALICE_UID,
      title: "Product brief draft",
      mode: "WRITER",
      lastMessagePreview: "Help me structure a launch brief",
      messageCount: 0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // List matches repository query
  await assertSucceeds(
    db.collection("users").doc(ALICE_UID).collection("sessions").orderBy("updatedAt", "desc").get()
  );

  // Update session metadata (immutable userId/createdAt preserved)
  await assertSucceeds(
    sessionRef.update({
      title: "Q1 Product brief",
      lastMessagePreview: "Here is a crisp outline...",
      messageCount: 2,
      updatedAt: updated,
    })
  );

  // Reject ghost field & immutable createdAt change
  await assertFails(
    sessionRef.update({
      createdAt: updated,
      updatedAt: updated,
    })
  );
  await assertFails(
    sessionRef.update({
      isAdmin: true,
      updatedAt: updated,
    })
  );

  // Messages subcollection create & list
  const msgRef = sessionRef.collection("messages").doc("msg_1");
  await assertSucceeds(
    msgRef.set({
      userId: ALICE_UID,
      role: "USER",
      text: "Help me structure a launch brief",
      hasAttachment: false,
      createdAt: updated,
    })
  );
  await assertSucceeds(sessionRef.collection("messages").orderBy("createdAt", "asc").get());

  // Messages are immutable on update
  await assertFails(msgRef.update({ text: "Tampered" }));

  // Future timestamp rejected
  await assertFails(
    sessionRef.collection("messages").doc("msg_future").set({
      userId: ALICE_UID,
      role: "USER",
      text: "Clock skew",
      hasAttachment: false,
      createdAt: new Date(Date.now() + 60000),
    })
  );

  await assertSucceeds(msgRef.delete());
  await assertSucceeds(sessionRef.delete());
});

test("Cross-user access is strictly blocked for sessions, messages, and notes", async () => {
  const now = new Date(Date.now() - 5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("users").doc(BOB_UID).collection("sessions").doc("bob_s").set({
      userId: BOB_UID,
      title: "Bob private",
      mode: "GENERAL",
      lastMessagePreview: "Secret",
      messageCount: 1,
      createdAt: now,
      updatedAt: now,
    });
    await adminDb.collection("users").doc(BOB_UID).collection("notes").doc("bob_n").set({
      userId: BOB_UID,
      title: "Bob note",
      content: "Private note",
      source: "CHAT",
      pinned: true,
      tags: ["work"],
      createdAt: now,
      updatedAt: now,
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("sessions").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("sessions").doc("bob_s").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("notes").doc("bob_n").get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("notes").doc("bob_n").update({
      title: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Vault notes enforce schema, @DocumentId exclusion, bounds, and ownership", async () => {
  const db = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 8000);
  const updated = new Date(Date.now() - 1000);
  const noteRef = db.collection("users").doc(ALICE_UID).collection("notes").doc("note_1");

  await assertSucceeds(
    noteRef.set({
      userId: ALICE_UID,
      title: "Meeting summary",
      content: "Key decisions: ship MVP Friday.",
      source: "SUMMARIZE",
      pinned: false,
      tags: ["summary", "mvp"],
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    noteRef.update({
      pinned: true,
      tags: ["summary", "mvp", "pinned"],
      updatedAt: updated,
    })
  );

  // Reject extra `id` field
  await assertFails(
    db.collection("users").doc(ALICE_UID).collection("notes").doc("note_2").set({
      id: "note_2",
      userId: ALICE_UID,
      title: "Bad ID key",
      content: "Should fail",
      source: "MANUAL",
      pinned: false,
      tags: [],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject invalid source enum
  await assertFails(
    db.collection("users").doc(ALICE_UID).collection("notes").doc("note_3").set({
      userId: ALICE_UID,
      title: "Bad source",
      content: "Should fail",
      source: "UNKNOWN",
      pinned: false,
      tags: [],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject oversized tag list (> 8)
  await assertFails(
    noteRef.update({
      tags: ["1", "2", "3", "4", "5", "6", "7", "8", "9"],
      updatedAt: updated,
    })
  );
});
