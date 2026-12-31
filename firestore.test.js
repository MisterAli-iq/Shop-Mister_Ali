const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const OWNER_UID = "owner_ali_uid";
const OTHER_UID = "visitor_bob_uid";
const OWNER_EMAIL = "AliAlariqi2019@gmail.com";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validAppPayload(ownerId = OWNER_UID, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    ownerId,
    name: "تطبيق مستر علي",
    category: "أدوات",
    packageName: "com.mrali.tools",
    shortDescription: "وصف قصير للتطبيق",
    fullDescription: "وصف كامل واحترافي للتطبيق",
    features: ["سريع وخفيف", "يدعم اللغة العربية"],
    iconUrl: "https://example.com/icon.png",
    latestVersionId: "v_1",
    latestVersionName: "1.0.0",
    latestVersionCode: 1,
    latestApkUrl: "https://example.com/app-v1.apk",
    latestApkStorageType: "url",
    latestApkFileName: "app-v1.apk",
    latestApkSizeBytes: 12500000,
    latestReleaseNotes: "الإصدار الأول",
    versionsCount: 1,
    downloadsCount: 0,
    published: true,
    storeSelfApp: false,
    createdAt: now,
    updatedAt: now,
    lastVersionAt: now,
    ...overrides,
  };
}

function validVersionPayload(ownerId = OWNER_UID, overrides = {}) {
  return {
    ownerId,
    appPublished: true,
    versionName: "1.0.0",
    versionCode: 1,
    releaseNotes: "الإصدار الأول",
    apkUrl: "https://example.com/app-v1.apk",
    storageType: "url",
    fileName: "app-v1.apk",
    fileSizeBytes: 12500000,
    chunksCount: 0,
    downloadsCount: 0,
    createdAt: new Date(Date.now() - 2000),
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

test("Owner with verified email can publish app, version, screenshot, and chunks", async () => {
  const ownerDb = testEnv
    .authenticatedContext(OWNER_UID, {
      email: OWNER_EMAIL,
      email_verified: true,
    })
    .firestore();

  await assertSucceeds(
    ownerDb.collection("apps").doc("app_1").set(validAppPayload())
  );
  await assertSucceeds(
    ownerDb
      .collection("apps")
      .doc("app_1")
      .collection("versions")
      .doc("v_1")
      .set(validVersionPayload(OWNER_UID, { storageType: "chunks", chunksCount: 150, fileSizeBytes: 67500000 }))
  );
  await assertSucceeds(
    ownerDb
      .collection("apps")
      .doc("app_1")
      .collection("screenshots")
      .doc("shot_1")
      .set({
        ownerId: OWNER_UID,
        appPublished: true,
        imageUrl: "data:image/jpeg;base64,/9j/4AAQ",
        sortOrder: 0,
        createdAt: new Date(Date.now() - 2000),
      })
  );
  await assertSucceeds(
    ownerDb
      .collection("apps")
      .doc("app_1")
      .collection("versions")
      .doc("v_1")
      .collection("chunks")
      .doc("chunk_149")
      .set({
        ownerId: OWNER_UID,
        appPublished: true,
        chunkIndex: 149,
        data: "UEsDBBQAAAAIA",
        createdAt: new Date(Date.now() - 2000),
      })
  );
});

test("Spoofed unverified owner email and other Google users cannot create, edit, or delete apps", async () => {
  const spoofedDb = testEnv
    .authenticatedContext(OWNER_UID, {
      email: OWNER_EMAIL,
      email_verified: false,
    })
    .firestore();
  const otherGoogleUserDb = testEnv
    .authenticatedContext(OTHER_UID, {
      email: "someoneelse@gmail.com",
      email_verified: true,
    })
    .firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  await assertFails(
    spoofedDb.collection("apps").doc("app_spoof").set(validAppPayload())
  );
  await assertFails(
    otherGoogleUserDb
      .collection("apps")
      .doc("app_other")
      .set(validAppPayload(OTHER_UID))
  );
  await assertFails(
    unauthDb.collection("apps").doc("app_unauth").set(validAppPayload())
  );
});

test("Visitors can query published apps and increment downloadsCount by +1 only", async () => {
  const ownerDb = testEnv
    .authenticatedContext(OWNER_UID, {
      email: OWNER_EMAIL,
      email_verified: true,
    })
    .firestore();

  await assertSucceeds(
    ownerDb.collection("apps").doc("pub_app").set(validAppPayload(OWNER_UID, { published: true }))
  );
  await assertSucceeds(
    ownerDb.collection("apps").doc("hidden_app").set(validAppPayload(OWNER_UID, { published: false }))
  );

  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const otherUserDb = testEnv
    .authenticatedContext(OTHER_UID, {
      email: "visitor@gmail.com",
      email_verified: true,
    })
    .firestore();

  // Filtered query for published apps succeeds for visitors
  await assertSucceeds(
    unauthDb.collection("apps").where("published", "==", true).get()
  );
  await assertSucceeds(
    otherUserDb.collection("apps").where("published", "==", true).get()
  );

  // Unfiltered query or direct read of hidden app fails for visitors
  await assertFails(unauthDb.collection("apps").get());
  await assertFails(unauthDb.collection("apps").doc("hidden_app").get());
  await assertFails(otherUserDb.collection("apps").doc("hidden_app").get());

  // Owner can list all apps (including hidden)
  await assertSucceeds(ownerDb.collection("apps").get());

  // Public download counter +1 succeeds
  await assertSucceeds(
    unauthDb.collection("apps").doc("pub_app").update({ downloadsCount: 1 })
  );
  // Jumping counter by +5 fails
  await assertFails(
    unauthDb.collection("apps").doc("pub_app").update({ downloadsCount: 6 })
  );
  // Visitor trying to modify name fails
  await assertFails(
    otherUserDb.collection("apps").doc("pub_app").update({ name: "Hacked" })
  );
});

test("Shadow fields, extra id field, immutable createdAt mutation, and future timestamps are rejected", async () => {
  const ownerDb = testEnv
    .authenticatedContext(OWNER_UID, {
      email: OWNER_EMAIL,
      email_verified: true,
    })
    .firestore();

  // Extra @DocumentId 'id' field rejected
  await assertFails(
    ownerDb
      .collection("apps")
      .doc("app_bad_id")
      .set(validAppPayload(OWNER_UID, { id: "app_bad_id" }))
  );

  // Ghost field rejected
  await assertFails(
    ownerDb
      .collection("apps")
      .doc("app_ghost")
      .set(validAppPayload(OWNER_UID, { isAdmin: true }))
  );

  // Future timestamp rejected
  await assertFails(
    ownerDb
      .collection("apps")
      .doc("app_future")
      .set(validAppPayload(OWNER_UID, { createdAt: new Date(Date.now() + 60000) }))
  );

  // Create valid app, then test partial update & createdAt immutability
  await assertSucceeds(
    ownerDb.collection("apps").doc("app_edit").set(validAppPayload())
  );
  await assertSucceeds(
    ownerDb.collection("apps").doc("app_edit").update({
      name: "تطبيق محدث",
      published: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    ownerDb.collection("apps").doc("app_edit").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Per-device download receipt allows strictly one create per device and denies duplicates or visitor listing", async () => {
  const ownerDb = testEnv
    .authenticatedContext(OWNER_UID, {
      email: OWNER_EMAIL,
      email_verified: true,
    })
    .firestore();

  await assertSucceeds(
    ownerDb.collection("apps").doc("app_unique").set(validAppPayload(OWNER_UID, { published: true }))
  );
  await assertSucceeds(
    ownerDb.collection("apps").doc("app_hidden").set(validAppPayload(OWNER_UID, { published: false }))
  );

  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const deviceHash = "a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4";

  // First download receipt succeeds for a published app
  await assertSucceeds(
    unauthDb
      .collection("apps")
      .doc("app_unique")
      .collection("deviceDownloads")
      .doc(deviceHash)
      .set({
        deviceHash,
        appPublished: true,
        firstVersionId: "v_1",
        createdAt: new Date(Date.now() - 1000),
      })
  );

  // Device can read its own receipt, but cannot update or duplicate it
  await assertSucceeds(
    unauthDb
      .collection("apps")
      .doc("app_unique")
      .collection("deviceDownloads")
      .doc(deviceHash)
      .get()
  );
  await assertFails(
    unauthDb
      .collection("apps")
      .doc("app_unique")
      .collection("deviceDownloads")
      .doc(deviceHash)
      .update({ firstVersionId: "v_2" })
  );

  // Visitor cannot list all device receipts (privacy) or create receipt on hidden app
  await assertFails(
    unauthDb
      .collection("apps")
      .doc("app_unique")
      .collection("deviceDownloads")
      .get()
  );
  await assertFails(
    unauthDb
      .collection("apps")
      .doc("app_hidden")
      .collection("deviceDownloads")
      .doc(deviceHash)
      .set({
        deviceHash,
        appPublished: true,
        firstVersionId: "v_1",
        createdAt: new Date(Date.now() - 1000),
      })
  );

  // Owner can list and clean up receipts when deleting an app
  await assertSucceeds(
    ownerDb
      .collection("apps")
      .doc("app_unique")
      .collection("deviceDownloads")
      .get()
  );
  await assertSucceeds(
    ownerDb
      .collection("apps")
      .doc("app_unique")
      .collection("deviceDownloads")
      .doc(deviceHash)
      .delete()
  );
});

test("Owner can add/remove moderators; approved moderator can publish apps but cannot manage moderators", async () => {
  const ownerDb = testEnv
    .authenticatedContext(OWNER_UID, {
      email: OWNER_EMAIL,
      email_verified: true,
    })
    .firestore();

  const modEmail = "helper.mod@gmail.com";
  const modUid = "mod_user_uid";
  const modDb = testEnv
    .authenticatedContext(modUid, {
      email: modEmail,
      email_verified: true,
    })
    .firestore();

  const strangerDb = testEnv
    .authenticatedContext(OTHER_UID, {
      email: "stranger@gmail.com",
      email_verified: true,
    })
    .firestore();

  // Before being added, helper.mod cannot publish
  await assertFails(
    modDb.collection("apps").doc("mod_app_early").set(validAppPayload(modUid))
  );

  // Stranger cannot add themselves as moderator
  await assertFails(
    strangerDb.collection("moderators").doc("stranger@gmail.com").set({
      email: "stranger@gmail.com",
      addedByUid: OTHER_UID,
      createdAt: new Date(Date.now() - 1000),
    })
  );

  // Primary owner adds helper.mod@gmail.com as moderator
  await assertSucceeds(
    ownerDb.collection("moderators").doc(modEmail).set({
      email: modEmail,
      addedByUid: OWNER_UID,
      createdAt: new Date(Date.now() - 1000),
    })
  );

  // Moderator can read ONLY their own moderator doc (cannot list all moderators or read others)
  await assertSucceeds(modDb.collection("moderators").doc(modEmail).get());
  await assertFails(modDb.collection("moderators").get());
  await assertFails(strangerDb.collection("moderators").doc(modEmail).get());

  // Approved moderator CAN publish & edit apps
  await assertSucceeds(
    modDb.collection("apps").doc("mod_app_1").set(validAppPayload(modUid))
  );
  await assertSucceeds(
    modDb.collection("apps").doc("mod_app_1").update({
      name: "تطبيق المشرف المحدث",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Moderator CANNOT add another moderator
  await assertFails(
    modDb.collection("moderators").doc("second@gmail.com").set({
      email: "second@gmail.com",
      addedByUid: modUid,
      createdAt: new Date(Date.now() - 1000),
    })
  );

  // Primary owner removes moderator -> moderator immediately loses publishing access
  await assertSucceeds(ownerDb.collection("moderators").doc(modEmail).delete());
  await assertFails(
    modDb.collection("apps").doc("mod_app_after_revoke").set(validAppPayload(modUid))
  );
});
