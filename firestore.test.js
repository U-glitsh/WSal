const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "aliceUid123";
const BOB_UID = "bobUid456";
const CHARLIE_UID = "charlieUid789";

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

const pastTime = () => new Date(Date.now() - 5000);
const futureTime = () => new Date(Date.now() + 60000);

// --- 1. Unauthenticated access denied everywhere ---
test("Unauthenticated users cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(ALICE_UID).get());
  await assertFails(unauth.collection("public_profiles").doc(ALICE_UID).get());
  await assertFails(
    unauth.collection("public_profiles").where("discoverable", "==", true).get()
  );
  await assertFails(
    unauth.collection("conversations").where("memberUids", "array-contains", ALICE_UID).get()
  );
});

// --- 2. Private users PII isolation ---
test("Private users collection enforces strict owner-only PII isolation", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const t = pastTime();

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "أحمد",
      email: "ahmed@example.com",
      bio: "",
      createdAt: t,
      updatedAt: t,
    })
  );

  // Owner can read and partially update
  await assertSucceeds(alice.collection("users").doc(ALICE_UID).get());
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).update({
      displayName: "أحمد علي",
      bio: "مرحباً",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Bob cannot read or modify Alice's private PII doc
  await assertFails(bob.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bob.collection("users").doc(ALICE_UID).update({ displayName: "Hacked" })
  );

  // Reject future timestamp & shadow ghost field
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      displayName: "Future",
      updatedAt: futureTime(),
    })
  );
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

// --- 3. Public profiles directory ---
test("Public profiles allow discoverable query and forbid unfiltered list or spoofing", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const t = pastTime();

  await assertSucceeds(
    alice.collection("public_profiles").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "سارة",
      handle: "sara_123",
      bio: "متاحة",
      avatarColorIndex: 2,
      status: "online",
      discoverable: true,
      lastSeenAt: t,
      createdAt: t,
      updatedAt: t,
    })
  );

  // Aligned filtered query succeeds
  await assertSucceeds(
    bob.collection("public_profiles").where("discoverable", "==", true).get()
  );

  // Unfiltered list query fails
  await assertFails(bob.collection("public_profiles").get());

  // Cannot include PII email or ghost field
  await assertFails(
    bob.collection("public_profiles").doc(BOB_UID).set({
      uid: BOB_UID,
      displayName: "بوب",
      handle: "bob_456",
      email: "bob@example.com",
      avatarColorIndex: 1,
      status: "online",
      discoverable: true,
      lastSeenAt: t,
      createdAt: t,
      updatedAt: t,
    })
  );
});

// --- 4. Conversations & Messages (Kotlin-mirrored payloads) ---
test("Conversations and messages enforce membership, immutability, and query alignment", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlie = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const t = pastTime();
  const convId = "dm_aliceUid123_bobUid456";

  // Create direct conversation (mirror ChatRepository.openOrCreateDirectConversation)
  await assertSucceeds(
    alice.collection("conversations").doc(convId).set({
      type: "direct",
      title: "",
      directKey: "aliceUid123_bobUid456",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "سارة", [BOB_UID]: "عمر" },
      memberColors: { [ALICE_UID]: 0, [BOB_UID]: 3 },
      lastMessageText: "",
      lastMessageSenderId: "",
      lastMessageSenderName: "",
      lastMessageAt: t,
      unreadCounts: { [ALICE_UID]: 0, [BOB_UID]: 0 },
      createdAt: t,
      updatedAt: t,
    })
  );

  // Aligned list query succeeds for members, fails unfiltered
  await assertSucceeds(
    alice.collection("conversations").where("memberUids", "array-contains", ALICE_UID).get()
  );
  await assertSucceeds(
    bob.collection("conversations").where("memberUids", "array-contains", BOB_UID).get()
  );
  await assertFails(alice.collection("conversations").get());

  // Outsider Charlie cannot read or update conversation
  await assertFails(charlie.collection("conversations").doc(convId).get());
  await assertFails(
    charlie.collection("conversations").doc(convId).update({
      unreadCounts: { [CHARLIE_UID]: 0 },
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Member Alice sends a message (mirror ChatRepository.sendMessage batch)
  const msgRef = alice
    .collection("conversations")
    .doc(convId)
    .collection("messages")
    .doc("msg_001");
  await assertSucceeds(
    msgRef.set({
      conversationId: convId,
      senderId: ALICE_UID,
      senderName: "سارة",
      text: "السلام عليكم!",
      messageType: "text",
      memberUids: [ALICE_UID, BOB_UID],
      edited: false,
      createdAt: t,
      updatedAt: t,
    })
  );

  // Update conversation preview metadata
  await assertSucceeds(
    alice.collection("conversations").doc(convId).update({
      lastMessageText: "السلام عليكم!",
      lastMessageSenderId: ALICE_UID,
      lastMessageSenderName: "سارة",
      lastMessageAt: new Date(Date.now() - 1000),
      unreadCounts: { [ALICE_UID]: 0, [BOB_UID]: 1 },
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Aligned message list query succeeds for members
  await assertSucceeds(
    bob
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );
  // Outsider Charlie cannot read message directly, list unfiltered, or query Alice's membership
  await assertFails(
    charlie
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .doc("msg_001")
      .get()
  );
  await assertFails(
    charlie
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .get()
  );
  await assertFails(
    charlie
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .where("memberUids", "array-contains", ALICE_UID)
      .get()
  );
  // Scoped query for Charlie's own UID returns zero documents
  const charlieSnap = await assertSucceeds(
    charlie
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .where("memberUids", "array-contains", CHARLIE_UID)
      .get()
  );
  if (!charlieSnap.empty) {
    throw new Error("Outsider unexpectedly received messages");
  }

  // Sender Alice can edit her message; Bob cannot edit or delete it
  await assertSucceeds(
    msgRef.update({
      text: "السلام عليكم ورحمة الله!",
      edited: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    bob
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .doc("msg_001")
      .update({
        text: "تعديل غير مصرح",
        edited: true,
        updatedAt: new Date(Date.now() - 500),
      })
  );
  await assertFails(
    bob
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .doc("msg_001")
      .delete()
  );

  // Mark conversation read
  await assertSucceeds(
    bob.collection("conversations").doc(convId).update({
      unreadCounts: { [ALICE_UID]: 0, [BOB_UID]: 0 },
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Sender can delete her own message
  await assertSucceeds(msgRef.delete());
});

// --- 5. Saved messages & Group creation ---
test("Saved messages and group chats validate membership constraints", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const t = pastTime();

  await assertSucceeds(
    alice.collection("conversations").doc(`saved_${ALICE_UID}`).set({
      type: "saved",
      title: "رسائلي المحفوظة",
      description: "ملاحظات خاصة",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID],
      memberNames: { [ALICE_UID]: "سارة" },
      memberColors: { [ALICE_UID]: 0 },
      lastMessageText: "",
      lastMessageSenderId: ALICE_UID,
      lastMessageSenderName: "سارة",
      lastMessageAt: t,
      unreadCounts: { [ALICE_UID]: 0 },
      createdAt: t,
      updatedAt: t,
    })
  );

  // Group without title must fail
  await assertFails(
    alice.collection("conversations").doc("grp_bad").set({
      type: "group",
      title: "",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID],
      memberNames: { [ALICE_UID]: "سارة" },
      memberColors: { [ALICE_UID]: 0 },
      lastMessageText: "",
      lastMessageSenderId: ALICE_UID,
      lastMessageSenderName: "سارة",
      lastMessageAt: t,
      unreadCounts: { [ALICE_UID]: 0 },
      createdAt: t,
      updatedAt: t,
    })
  );

  // Valid group creation succeeds
  await assertSucceeds(
    alice.collection("conversations").doc("grp_valid").set({
      type: "group",
      title: "فريق وصال",
      description: "مجموعة عمل",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "سارة", [BOB_UID]: "عمر" },
      memberColors: { [ALICE_UID]: 0, [BOB_UID]: 2 },
      lastMessageText: "تم إنشاء المجموعة",
      lastMessageSenderId: ALICE_UID,
      lastMessageSenderName: "سارة",
      lastMessageAt: t,
      unreadCounts: { [ALICE_UID]: 0, [BOB_UID]: 0 },
      createdAt: t,
      updatedAt: t,
    })
  );
});
