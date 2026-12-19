const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const HOST_UID = "host_alice_123";
const GUEST_UID = "guest_bob_456";
const STRANGER_UID = "stranger_eve_789";
const ROOM_CODE = "DZ42AB";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validRoomPayload(hostUid, ts) {
  return {
    hostUid,
    hostName: "Alice",
    roomStatus: "active",
    allowGuestControl: false,
    memberUids: [hostUid],
    memberNames: { [hostUid]: "Alice" },
    trackId: "",
    trackTitle: "",
    trackArtist: "",
    trackAlbum: "",
    trackArtworkUrl: "",
    trackDurationMs: 0,
    trackSource: "none",
    playing: false,
    positionMs: 0,
    playbackEpochMs: Date.now(),
    sharedQueue: [],
    createdAt: ts,
    updatedAt: ts,
  };
}

function validDirectoryPayload(hostUid, ts) {
  return {
    hostUid,
    hostName: "Alice",
    roomStatus: "active",
    createdAt: ts,
    updatedAt: ts,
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

test("Unauthenticated users cannot read or write Widdit rooms, directory, or join requests", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("widdit_rooms").doc(ROOM_CODE).get());
  await assertFails(unauthDb.collection("widdit_directory").doc(ROOM_CODE).get());
  await assertFails(
    unauthDb.collection("widdit_rooms").doc(ROOM_CODE).set(validRoomPayload(HOST_UID, ts))
  );
  await assertFails(unauthDb.collection("widdit_rooms").get());
});

test("Host creates directory + room, non-member cannot read room until approved, join request lifecycle works", async () => {
  const hostDb = testEnv.authenticatedContext(HOST_UID).firestore();
  const guestDb = testEnv.authenticatedContext(GUEST_UID).firestore();
  const strangerDb = testEnv.authenticatedContext(STRANGER_UID).firestore();
  const ts = new Date(Date.now() - 5000);

  // Host creates directory and room
  await assertSucceeds(
    hostDb.collection("widdit_directory").doc(ROOM_CODE).set(validDirectoryPayload(HOST_UID, ts))
  );
  await assertSucceeds(
    hostDb.collection("widdit_rooms").doc(ROOM_CODE).set(validRoomPayload(HOST_UID, ts))
  );

  // Guest can look up directory entry by exact 6-char roomCode, but CANNOT read full room before approval
  await assertSucceeds(guestDb.collection("widdit_directory").doc(ROOM_CODE).get());
  await assertFails(guestDb.collection("widdit_rooms").doc(ROOM_CODE).get());

  // Guest submits join request
  await assertSucceeds(
    guestDb
      .collection("widdit_rooms")
      .doc(ROOM_CODE)
      .collection("join_requests")
      .doc(GUEST_UID)
      .set({
        requesterUid: GUEST_UID,
        requesterName: "Bob",
        hostUid: HOST_UID,
        requestStatus: "pending",
        createdAt: ts,
        updatedAt: ts,
      })
  );

  // Stranger cannot read Bob's join request
  await assertFails(
    strangerDb
      .collection("widdit_rooms")
      .doc(ROOM_CODE)
      .collection("join_requests")
      .doc(GUEST_UID)
      .get()
  );

  // Host lists join requests using exact Kotlin query filter
  await assertSucceeds(
    hostDb
      .collection("widdit_rooms")
      .doc(ROOM_CODE)
      .collection("join_requests")
      .where("hostUid", "==", HOST_UID)
      .get()
  );

  // Guest cannot self-approve their own join request
  await assertFails(
    guestDb
      .collection("widdit_rooms")
      .doc(ROOM_CODE)
      .collection("join_requests")
      .doc(GUEST_UID)
      .update({
        requestStatus: "approved",
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  // Host approves guest and adds guest to memberUids
  const nowTs = new Date(Date.now() - 1000);
  await assertSucceeds(
    hostDb
      .collection("widdit_rooms")
      .doc(ROOM_CODE)
      .collection("join_requests")
      .doc(GUEST_UID)
      .update({
        requestStatus: "approved",
        updatedAt: nowTs,
      })
  );
  await assertSucceeds(
    hostDb.collection("widdit_rooms").doc(ROOM_CODE).update({
      memberUids: [HOST_UID, GUEST_UID],
      memberNames: { [HOST_UID]: "Alice", [GUEST_UID]: "Bob" },
      updatedAt: nowTs,
    })
  );

  // Now approved guest can read room and query their joined rooms
  await assertSucceeds(guestDb.collection("widdit_rooms").doc(ROOM_CODE).get());
  await assertSucceeds(
    guestDb.collection("widdit_rooms").where("memberUids", "array-contains", GUEST_UID).get()
  );
  // Unfiltered list still denied
  await assertFails(guestDb.collection("widdit_rooms").get());
});

test("Guest control toggle, guest self-leave, shadow field denial, and terminal closed lock", async () => {
  const hostDb = testEnv.authenticatedContext(HOST_UID).firestore();
  const guestDb = testEnv.authenticatedContext(GUEST_UID).firestore();
  const ts = new Date(Date.now() - 8000);

  await assertSucceeds(
    hostDb.collection("widdit_rooms").doc(ROOM_CODE).set(validRoomPayload(HOST_UID, ts))
  );
  await assertSucceeds(
    hostDb.collection("widdit_rooms").doc(ROOM_CODE).update({
      memberUids: [HOST_UID, GUEST_UID],
      memberNames: { [HOST_UID]: "Alice", [GUEST_UID]: "Bob" },
      updatedAt: new Date(Date.now() - 4000),
    })
  );

  // Guest cannot control playback when allowGuestControl == false
  await assertFails(
    guestDb.collection("widdit_rooms").doc(ROOM_CODE).update({
      playing: true,
      positionMs: 12000,
      playbackEpochMs: Date.now(),
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Host enables guest control
  await assertSucceeds(
    hostDb.collection("widdit_rooms").doc(ROOM_CODE).update({
      allowGuestControl: true,
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Guest can now update playback & sharedQueue, but NOT hijack hostUid or inject ghost fields
  await assertSucceeds(
    guestDb.collection("widdit_rooms").doc(ROOM_CODE).update({
      trackId: "vid_123",
      trackTitle: "Midnight City",
      trackArtist: "M83",
      trackAlbum: "Hurry Up",
      trackArtworkUrl: "https://example.com/art.jpg",
      trackDurationMs: 243000,
      trackSource: "stream",
      playing: true,
      positionMs: 15000,
      playbackEpochMs: Date.now(),
      sharedQueue: [{ id: "vid_456", title: "Wait", artist: "M83" }],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    guestDb.collection("widdit_rooms").doc(ROOM_CODE).update({
      isVerified: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject future timestamp tampering
  await assertFails(
    hostDb.collection("widdit_rooms").doc(ROOM_CODE).update({
      playing: false,
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Guest can leave the room cleanly
  await assertSucceeds(
    guestDb.collection("widdit_rooms").doc(ROOM_CODE).update({
      memberUids: [HOST_UID],
      memberNames: { [HOST_UID]: "Alice" },
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Host closes room -> terminal state prevents further edits
  await assertSucceeds(
    hostDb.collection("widdit_rooms").doc(ROOM_CODE).update({
      roomStatus: "closed",
      playing: false,
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertFails(
    hostDb.collection("widdit_rooms").doc(ROOM_CODE).update({
      roomStatus: "active",
      updatedAt: new Date(Date.now() - 100),
    })
  );
});
