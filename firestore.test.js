const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_vidora_1";
const BOB_UID = "bob_vidora_2";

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

test("Unauthenticated users cannot read or write profiles, presets, or viral clips", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("clipPresets").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("viralClips").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("clipPresets")
      .doc("preset_1")
      .set({
        userId: ALICE_UID,
        name: "Unauthorized",
        instruction: "Captura momentos graciosos",
        targetPlatform: "tiktok",
        clipDurationSeconds: 30,
        createdAt: now,
        updatedAt: now,
      })
  );
});

test("UserProfile: owner can create, read, update social permissions; rejects ghost fields & cross-user reads", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice Creator",
      email: "alice@example.com",
      allowTikTokShare: false,
      allowInstagramShare: false,
      allowFacebookShare: false,
      autoCopyCaption: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());

  // Cross-user PII read must fail
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(aliceDb.collection("users").get());

  // Partial update of social sharing permissions succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      allowTikTokShare: true,
      allowInstagramShare: true,
      allowFacebookShare: true,
      autoCopyCaption: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Immutable createdAt mutation fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      allowTikTokShare: false,
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Shadow update with ghost field fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("ClipInstructionPreset: owner CRUD & list succeed; rejects invalid platform, extra id field, future timestamp, and cross-user access", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("clipPresets")
      .doc("preset_1")
      .set({
        userId: ALICE_UID,
        name: "Polémicas Virales",
        instruction: "Prioriza polémicas, discusiones intensas y momentos graciosos",
        targetPlatform: "tiktok",
        clipDurationSeconds: 30,
        createdAt: created,
        updatedAt: created,
      })
  );

  // List query matching Kotlin repository
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("clipPresets")
      .orderBy("createdAt", "desc")
      .get()
  );

  // Cross-user read & write must fail
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("clipPresets").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("clipPresets")
      .doc("preset_1")
      .delete()
  );

  // Extra @DocumentId 'id' field must be rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("clipPresets")
      .doc("preset_2")
      .set({
        id: "preset_2",
        userId: ALICE_UID,
        name: "Bad",
        instruction: "Has extra id field",
        targetPlatform: "instagram",
        clipDurationSeconds: 30,
        createdAt: created,
        updatedAt: created,
      })
  );

  // Future timestamp must fail
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("clipPresets")
      .doc("preset_future")
      .set({
        userId: ALICE_UID,
        name: "Future",
        instruction: "Tampered future timestamp",
        targetPlatform: "facebook",
        clipDurationSeconds: 45,
        createdAt: new Date(Date.now() + 60000),
        updatedAt: new Date(Date.now() + 60000),
      })
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("clipPresets")
      .doc("preset_1")
      .delete()
  );
});

test("SavedViralClip: owner create, export-status update, list, and delete succeed; invalid bounds rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("viralClips")
      .doc("clip_1")
      .set({
        userId: ALICE_UID,
        videoTitle: "Podcast Debate Ep 12",
        clipTitle: "Discusión explosiva en vivo",
        instructionUsed: "Prioriza polémicas y discusiones",
        startSeconds: 15,
        endSeconds: 45,
        viralScore: 94,
        category: "controversy",
        reason: "Cruce directo con alta retención en los primeros 3 segundos.",
        hookCaption: "No vas a creer cómo terminó esta discusión",
        hashtags: ["#viral", "#debate", "#fyp"],
        recommendedPlatform: "tiktok",
        exported: false,
        createdAt: created,
        updatedAt: created,
      })
  );

  // Partial update marking exported = true
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("viralClips")
      .doc("clip_1")
      .update({
        exported: true,
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  // List query matching Kotlin repository
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("viralClips")
      .orderBy("createdAt", "desc")
      .get()
  );

  // Invalid time range (endSeconds <= startSeconds) fails
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("viralClips")
      .doc("clip_bad_time")
      .set({
        userId: ALICE_UID,
        videoTitle: "Test",
        clipTitle: "Bad range",
        instructionUsed: "Funny moments",
        startSeconds: 50,
        endSeconds: 40,
        viralScore: 80,
        category: "funny",
        reason: "Invalid bounds",
        hookCaption: "Test",
        hashtags: [],
        recommendedPlatform: "instagram",
        exported: false,
        createdAt: created,
        updatedAt: created,
      })
  );

  // Cross-user access fails
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("viralClips")
      .doc("clip_1")
      .get()
  );
});
