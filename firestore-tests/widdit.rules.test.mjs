import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { after, before, beforeEach, describe, it } from "node:test";
import { fileURLToPath } from "node:url";
import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment,
} from "@firebase/rules-unit-testing";
import {
  Timestamp,
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  query,
  runTransaction,
  serverTimestamp,
  setDoc,
  updateDoc,
  where,
} from "firebase/firestore";

const here = dirname(fileURLToPath(import.meta.url));
const rules = readFileSync(resolve(here, "../firestore.rules"), "utf8");
const emulatorHost = process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085";
const sep = emulatorHost.lastIndexOf(":");
const host = emulatorHost.slice(0, sep);
const port = Number(emulatorHost.slice(sep + 1));

const PROJECT_ID = "demo-dazzit";
const ROOM_CODE = "AB23CD";
const HOST = "host-uid-1";
const HOST_NAME = "HostListener";
const GUEST_1 = "guest-uid-1";
const GUEST_1_NAME = "Alice";
const GUEST_2 = "guest-uid-2";
const GUEST_2_NAME = "Bob";
const STRANGER = "stranger-uid-9";

function directoryData(overrides = {}) {
  return {
    hostUid: HOST,
    hostName: HOST_NAME,
    roomStatus: "active",
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
    ...overrides,
  };
}

function roomData(overrides = {}) {
  return {
    hostUid: HOST,
    hostName: HOST_NAME,
    roomStatus: "active",
    allowGuestControl: false,
    memberUids: [HOST],
    memberNames: { [HOST]: HOST_NAME },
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
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
    ...overrides,
  };
}

function joinRequestData(uid = GUEST_1, name = GUEST_1_NAME, overrides = {}) {
  return {
    requesterUid: uid,
    requesterName: name,
    hostUid: HOST,
    requestStatus: "pending",
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
    ...overrides,
  };
}

function queueItem(overrides = {}) {
  return {
    id: "vid-q1",
    title: "Queue Track",
    artist: "Queue Artist",
    album: "Queue Album",
    artworkUrl: "https://example.com/q1.jpg",
    durationMs: 180000,
    source: "stream",
    addedByUid: "",
    addedByName: GUEST_1_NAME,
    ...overrides,
  };
}

function playbackUpdate(overrides = {}) {
  return {
    trackId: "vid-abc123",
    trackTitle: "Night Drive",
    trackArtist: "Dazz Artist",
    trackAlbum: "Lossless EP",
    trackArtworkUrl: "https://example.com/cover.jpg",
    trackDurationMs: 215000,
    trackSource: "stream",
    playing: true,
    positionMs: 12000,
    playbackEpochMs: Date.now(),
    updatedAt: serverTimestamp(),
    ...overrides,
  };
}

let testEnv;

function dbFor(uid) {
  return uid
    ? testEnv.authenticatedContext(uid).firestore()
    : testEnv.unauthenticatedContext().firestore();
}

async function seedRoom({
  roomCode = ROOM_CODE,
  roomOverrides = {},
  dirOverrides = {},
  requests = [],
} = {}) {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, "widdit_directory", roomCode), directoryData(dirOverrides));
    await setDoc(doc(db, "widdit_rooms", roomCode), roomData(roomOverrides));
    for (const req of requests) {
      await setDoc(
        doc(db, "widdit_rooms", roomCode, "join_requests", req.requesterUid),
        joinRequestData(req.requesterUid, req.requesterName, req.overrides),
      );
    }
  });
}

describe("Widdit firestore.rules", () => {
  before(async () => {
    testEnv = await initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: { rules, host, port },
    });
  });

  beforeEach(async () => {
    await testEnv.clearFirestore();
  });

  after(async () => {
    await testEnv.cleanup();
  });

  describe("allowed app flows (WidditRepository.kt)", () => {
    it("creates directory entry and room with empty or active track", async () => {
      const hostDb = dbFor(HOST);
      await assertSucceeds(
        setDoc(doc(hostDb, "widdit_directory", ROOM_CODE), directoryData()),
      );
      await assertSucceeds(setDoc(doc(hostDb, "widdit_rooms", ROOM_CODE), roomData()));

      const code2 = "ZY98WX";
      await assertSucceeds(
        setDoc(doc(hostDb, "widdit_directory", code2), directoryData()),
      );
      await assertSucceeds(
        setDoc(
          doc(hostDb, "widdit_rooms", code2),
          roomData({
            trackId: "song:1234",
            trackTitle: "FLAC Test",
            trackArtist: "Artist",
            trackAlbum: "Album",
            trackArtworkUrl: "https://example.com/a.png",
            trackDurationMs: 240000,
            trackSource: "local",
            playing: true,
            positionMs: 5000,
          }),
        ),
      );
    });

    it("lets a signed-in user look up directory and request/re-request to join", async () => {
      await seedRoom();
      const guestDb = dbFor(GUEST_1);
      const dirSnap = await assertSucceeds(getDoc(doc(guestDb, "widdit_directory", ROOM_CODE)));
      assert.equal(dirSnap.data().hostUid, HOST);

      const reqRef = doc(guestDb, "widdit_rooms", ROOM_CODE, "join_requests", GUEST_1);
      // Matches WidditRepository.requestJoinRoom: delete then set.
      await assertSucceeds(deleteDoc(reqRef));
      await assertSucceeds(setDoc(reqRef, joinRequestData(GUEST_1, GUEST_1_NAME)));

      // Host declines; guest deletes and re-requests.
      const hostDb = dbFor(HOST);
      await assertSucceeds(
        updateDoc(doc(hostDb, "widdit_rooms", ROOM_CODE, "join_requests", GUEST_1), {
          requestStatus: "declined",
          updatedAt: serverTimestamp(),
        }),
      );
      await assertSucceeds(deleteDoc(reqRef));
      await assertSucceeds(setDoc(reqRef, joinRequestData(GUEST_1, GUEST_1_NAME)));
    });

    it("lets a guest cancel a pending join request and also cancel after concurrent approval", async () => {
      await seedRoom({
        requests: [{ requesterUid: GUEST_1, requesterName: GUEST_1_NAME }],
      });
      const guestDb = dbFor(GUEST_1);
      const roomRef = doc(guestDb, "widdit_rooms", ROOM_CODE);
      const reqRef = doc(guestDb, "widdit_rooms", ROOM_CODE, "join_requests", GUEST_1);

      await assertSucceeds(
        runTransaction(guestDb, async (tx) => {
          const snap = await tx.get(reqRef);
          assert.equal(snap.exists(), true);
          tx.delete(reqRef);
        }),
      );

      // Re-seed as already approved (race condition handled by cancelJoinRequest).
      await testEnv.clearFirestore();
      await seedRoom({
        roomOverrides: {
          memberUids: [HOST, GUEST_1],
          memberNames: { [HOST]: HOST_NAME, [GUEST_1]: GUEST_1_NAME },
        },
        requests: [
          {
            requesterUid: GUEST_1,
            requesterName: GUEST_1_NAME,
            overrides: { requestStatus: "approved" },
          },
        ],
      });

      await assertSucceeds(
        runTransaction(guestDb, async (tx) => {
          const req = await tx.get(reqRef);
          assert.equal(req.data().requestStatus, "approved");
          const room = await tx.get(roomRef);
          const members = room.data().memberUids;
          const names = room.data().memberNames;
          tx.update(roomRef, {
            memberUids: members.filter((u) => u !== GUEST_1),
            memberNames: Object.fromEntries(
              Object.entries(names).filter(([k]) => k !== GUEST_1),
            ),
            updatedAt: serverTimestamp(),
          });
          tx.delete(reqRef);
        }),
      );
    });

    it("lets host list, approve (transaction), and decline join requests", async () => {
      await seedRoom({
        requests: [
          { requesterUid: GUEST_1, requesterName: GUEST_1_NAME },
          { requesterUid: GUEST_2, requesterName: GUEST_2_NAME },
        ],
      });
      const hostDb = dbFor(HOST);
      const listSnap = await assertSucceeds(
        getDocs(
          query(
            collection(hostDb, "widdit_rooms", ROOM_CODE, "join_requests"),
            where("hostUid", "==", HOST),
          ),
        ),
      );
      assert.equal(listSnap.size, 2);

      const roomRef = doc(hostDb, "widdit_rooms", ROOM_CODE);
      const req1Ref = doc(hostDb, "widdit_rooms", ROOM_CODE, "join_requests", GUEST_1);
      await assertSucceeds(
        runTransaction(hostDb, async (tx) => {
          const live = await tx.get(roomRef);
          const members = live.data().memberUids;
          const names = {
            ...live.data().memberNames,
            [GUEST_1]: GUEST_1_NAME,
          };
          tx.update(roomRef, {
            memberUids: [...new Set([...members, GUEST_1])],
            memberNames: names,
            updatedAt: serverTimestamp(),
          });
          tx.update(req1Ref, {
            requestStatus: "approved",
            updatedAt: serverTimestamp(),
          });
        }),
      );

      await assertSucceeds(
        updateDoc(doc(hostDb, "widdit_rooms", ROOM_CODE, "join_requests", GUEST_2), {
          requestStatus: "declined",
          updatedAt: serverTimestamp(),
        }),
      );

      // Approved member and requester can read their respective docs.
      await assertSucceeds(getDoc(doc(dbFor(GUEST_1), "widdit_rooms", ROOM_CODE)));
      await assertSucceeds(
        getDoc(doc(dbFor(GUEST_1), "widdit_rooms", ROOM_CODE, "join_requests", GUEST_1)),
      );
      await assertSucceeds(
        getDoc(doc(dbFor(GUEST_2), "widdit_rooms", ROOM_CODE, "join_requests", GUEST_2)),
      );
    });

    it("lets host list own directory entries and member list joined rooms", async () => {
      await seedRoom({
        roomOverrides: {
          memberUids: [HOST, GUEST_1],
          memberNames: { [HOST]: HOST_NAME, [GUEST_1]: GUEST_1_NAME },
        },
      });
      const dirList = await assertSucceeds(
        getDocs(query(collection(dbFor(HOST), "widdit_directory"), where("hostUid", "==", HOST))),
      );
      assert.equal(dirList.size, 1);

      const roomList = await assertSucceeds(
        getDocs(
          query(collection(dbFor(GUEST_1), "widdit_rooms"), where("memberUids", "array-contains", GUEST_1)),
        ),
      );
      assert.equal(roomList.size, 1);
    });

    it("lets host update playback, switch guest control, and lets allowed guest update playback", async () => {
      await seedRoom({
        roomOverrides: {
          memberUids: [HOST, GUEST_1],
          memberNames: { [HOST]: HOST_NAME, [GUEST_1]: GUEST_1_NAME },
        },
      });
      const hostDb = dbFor(HOST);
      const guestDb = dbFor(GUEST_1);

      await assertSucceeds(updateDoc(doc(hostDb, "widdit_rooms", ROOM_CODE), playbackUpdate()));
      await assertSucceeds(
        updateDoc(doc(hostDb, "widdit_rooms", ROOM_CODE), {
          allowGuestControl: true,
          updatedAt: serverTimestamp(),
        }),
      );
      await assertSucceeds(
        updateDoc(
          doc(guestDb, "widdit_rooms", ROOM_CODE),
          playbackUpdate({ trackSource: "local", playing: false, positionMs: 45000 }),
        ),
      );
      await assertSucceeds(
        updateDoc(doc(hostDb, "widdit_rooms", ROOM_CODE), {
          allowGuestControl: false,
          updatedAt: serverTimestamp(),
        }),
      );
    });

    it("lets host and allowed guest append and remove queue items", async () => {
      await seedRoom({
        roomOverrides: {
          allowGuestControl: true,
          memberUids: [HOST, GUEST_1],
          memberNames: { [HOST]: HOST_NAME, [GUEST_1]: GUEST_1_NAME },
        },
      });
      const hostDb = dbFor(HOST);
      const guestDb = dbFor(GUEST_1);
      const item1 = queueItem({ id: "vid-1", title: "One" });
      const item2 = queueItem({ id: "vid-2", title: "Two", source: "local" });
      const item3 = queueItem({ id: "vid-3", title: "Three", addedByUid: HOST, addedByName: HOST_NAME });

      await assertSucceeds(
        updateDoc(doc(hostDb, "widdit_rooms", ROOM_CODE), {
          sharedQueue: [item1],
          updatedAt: serverTimestamp(),
        }),
      );
      await assertSucceeds(
        updateDoc(doc(guestDb, "widdit_rooms", ROOM_CODE), {
          sharedQueue: [item1, item2],
          updatedAt: serverTimestamp(),
        }),
      );
      await assertSucceeds(
        updateDoc(doc(hostDb, "widdit_rooms", ROOM_CODE), {
          sharedQueue: [item1, item2, item3],
          updatedAt: serverTimestamp(),
        }),
      );
      // Single removal by allowed guest.
      await assertSucceeds(
        updateDoc(doc(guestDb, "widdit_rooms", ROOM_CODE), {
          sharedQueue: [item1, item3],
          updatedAt: serverTimestamp(),
        }),
      );
      // Multi-item prefix removal (consumeSharedPrefix) by host.
      await assertSucceeds(
        updateDoc(doc(hostDb, "widdit_rooms", ROOM_CODE), {
          sharedQueue: [],
          updatedAt: serverTimestamp(),
        }),
      );
    });

    it("allows up to 5 members total and rejects a 6th", async () => {
      await seedRoom({
        roomOverrides: {
          memberUids: [HOST, "g1", "g2", "g3"],
          memberNames: {
            [HOST]: HOST_NAME,
            g1: "One",
            g2: "Two",
            g3: "Three",
          },
        },
        requests: [
          { requesterUid: "g4", requesterName: "Four" },
          { requesterUid: "g5", requesterName: "Five" },
        ],
      });
      await assertSucceeds(
        updateDoc(doc(dbFor(HOST), "widdit_rooms", ROOM_CODE), {
          memberUids: [HOST, "g1", "g2", "g3", "g4"],
          memberNames: {
            [HOST]: HOST_NAME,
            g1: "One",
            g2: "Two",
            g3: "Three",
            g4: "Four",
          },
          updatedAt: serverTimestamp(),
        }),
      );
      await assertFails(
        updateDoc(doc(dbFor(HOST), "widdit_rooms", ROOM_CODE), {
          memberUids: [HOST, "g1", "g2", "g3", "g4", "g5"],
          memberNames: {
            [HOST]: HOST_NAME,
            g1: "One",
            g2: "Two",
            g3: "Three",
            g4: "Four",
            g5: "Five",
          },
          updatedAt: serverTimestamp(),
        }),
      );
    });

    it("lets guest leave and host close room and directory entry", async () => {
      await seedRoom({
        roomOverrides: {
          memberUids: [HOST, GUEST_1, GUEST_2],
          memberNames: {
            [HOST]: HOST_NAME,
            [GUEST_1]: GUEST_1_NAME,
            [GUEST_2]: GUEST_2_NAME,
          },
        },
      });
      await assertSucceeds(
        updateDoc(doc(dbFor(GUEST_1), "widdit_rooms", ROOM_CODE), {
          memberUids: [HOST, GUEST_2],
          memberNames: { [HOST]: HOST_NAME, [GUEST_2]: GUEST_2_NAME },
          updatedAt: serverTimestamp(),
        }),
      );
      const hostDb = dbFor(HOST);
      await assertSucceeds(
        updateDoc(doc(hostDb, "widdit_rooms", ROOM_CODE), {
          roomStatus: "closed",
          playing: false,
          updatedAt: serverTimestamp(),
        }),
      );
      await assertSucceeds(
        updateDoc(doc(hostDb, "widdit_directory", ROOM_CODE), {
          roomStatus: "closed",
          updatedAt: serverTimestamp(),
        }),
      );
    });
  });

  describe("forbidden accesses and tampering", () => {
    it("blocks unauthenticated access everywhere", async () => {
      await seedRoom({
        requests: [{ requesterUid: GUEST_1, requesterName: GUEST_1_NAME }],
      });
      const anonDb = dbFor(null);
      await assertFails(getDoc(doc(anonDb, "widdit_directory", ROOM_CODE)));
      await assertFails(setDoc(doc(anonDb, "widdit_directory", "NEW123"), directoryData()));
      await assertFails(getDoc(doc(anonDb, "widdit_rooms", ROOM_CODE)));
      await assertFails(setDoc(doc(anonDb, "widdit_rooms", "NEW123"), roomData()));
      await assertFails(updateDoc(doc(anonDb, "widdit_rooms", ROOM_CODE), playbackUpdate()));
      await assertFails(deleteDoc(doc(anonDb, "widdit_rooms", ROOM_CODE)));
      await assertFails(
        getDoc(doc(anonDb, "widdit_rooms", ROOM_CODE, "join_requests", GUEST_1)),
      );
      await assertFails(
        setDoc(
          doc(anonDb, "widdit_rooms", ROOM_CODE, "join_requests", "anon-uid"),
          joinRequestData("anon-uid", "Anon"),
        ),
      );
      await assertFails(getDoc(doc(anonDb, "other_collection", "doc1")));
      await assertFails(setDoc(doc(anonDb, "other_collection", "doc1"), { a: 1 }));
    });

    it("blocks strangers from reading, listing, or modifying a room or its requests", async () => {
      await seedRoom({
        roomOverrides: {
          allowGuestControl: true,
          memberUids: [HOST, GUEST_1],
          memberNames: { [HOST]: HOST_NAME, [GUEST_1]: GUEST_1_NAME },
        },
        requests: [{ requesterUid: GUEST_2, requesterName: GUEST_2_NAME }],
      });
      const strangerDb = dbFor(STRANGER);
      await assertFails(getDoc(doc(strangerDb, "widdit_rooms", ROOM_CODE)));
      await assertFails(
        getDocs(
          query(
            collection(strangerDb, "widdit_rooms"),
            where("memberUids", "array-contains", GUEST_1),
          ),
        ),
      );
      await assertFails(
        getDocs(
          query(collection(strangerDb, "widdit_directory"), where("hostUid", "==", HOST)),
        ),
      );
      await assertFails(updateDoc(doc(strangerDb, "widdit_rooms", ROOM_CODE), playbackUpdate()));
      await assertFails(deleteDoc(doc(strangerDb, "widdit_rooms", ROOM_CODE)));
      await assertFails(deleteDoc(doc(strangerDb, "widdit_directory", ROOM_CODE)));
      await assertFails(
        getDoc(doc(strangerDb, "widdit_rooms", ROOM_CODE, "join_requests", GUEST_2)),
      );
      await assertFails(
        getDocs(
          query(
            collection(strangerDb, "widdit_rooms", ROOM_CODE, "join_requests"),
            where("hostUid", "==", HOST),
          ),
        ),
      );
      await assertFails(
        updateDoc(doc(strangerDb, "widdit_rooms", ROOM_CODE, "join_requests", GUEST_2), {
          requestStatus: "approved",
          updatedAt: serverTimestamp(),
        }),
      );
      await assertFails(
        deleteDoc(doc(strangerDb, "widdit_rooms", ROOM_CODE, "join_requests", GUEST_2)),
      );
    });

    it("blocks a leaving guest from touching other names, UIDs, or room fields", async () => {
      await seedRoom({
        roomOverrides: {
          memberUids: [HOST, GUEST_1, GUEST_2],
          memberNames: {
            [HOST]: HOST_NAME,
            [GUEST_1]: GUEST_1_NAME,
            [GUEST_2]: GUEST_2_NAME,
          },
        },
      });
      const guestDb = dbFor(GUEST_1);
      const roomRef = doc(guestDb, "widdit_rooms", ROOM_CODE);

      // Removing another guest's UID.
      await assertFails(
        updateDoc(roomRef, {
          memberUids: [HOST, GUEST_1],
          memberNames: { [HOST]: HOST_NAME, [GUEST_1]: GUEST_1_NAME },
          updatedAt: serverTimestamp(),
        }),
      );
      // Removing another guest's name entry while removing self UID.
      await assertFails(
        updateDoc(roomRef, {
          memberUids: [HOST, GUEST_2],
          memberNames: { [HOST]: HOST_NAME },
          updatedAt: serverTimestamp(),
        }),
      );
      // Renaming another member while leaving.
      await assertFails(
        updateDoc(roomRef, {
          memberUids: [HOST, GUEST_2],
          memberNames: { [HOST]: HOST_NAME, [GUEST_2]: "Hacked" },
          updatedAt: serverTimestamp(),
        }),
      );
      // Adding a bogus memberNames key while leaving.
      await assertFails(
        updateDoc(roomRef, {
          memberUids: [HOST, GUEST_2],
          memberNames: { [HOST]: HOST_NAME, [GUEST_2]: GUEST_2_NAME, extra: "X" },
          updatedAt: serverTimestamp(),
        }),
      );
      // Leaving own name behind in memberNames.
      await assertFails(
        updateDoc(roomRef, {
          memberUids: [HOST, GUEST_2],
          memberNames: {
            [HOST]: HOST_NAME,
            [GUEST_1]: GUEST_1_NAME,
            [GUEST_2]: GUEST_2_NAME,
          },
          updatedAt: serverTimestamp(),
        }),
      );
      // Changing playback or allowGuestControl while leaving.
      await assertFails(
        updateDoc(roomRef, {
          memberUids: [HOST, GUEST_2],
          memberNames: { [HOST]: HOST_NAME, [GUEST_2]: GUEST_2_NAME },
          allowGuestControl: true,
          updatedAt: serverTimestamp(),
        }),
      );
      await assertFails(
        updateDoc(roomRef, {
          memberUids: [HOST, GUEST_2],
          memberNames: { [HOST]: HOST_NAME, [GUEST_2]: GUEST_2_NAME },
          playing: true,
          updatedAt: serverTimestamp(),
        }),
      );
    });

    it("blocks a guest without control from changing playback, queue, or room settings", async () => {
      await seedRoom({
        roomOverrides: {
          allowGuestControl: false,
          memberUids: [HOST, GUEST_1],
          memberNames: { [HOST]: HOST_NAME, [GUEST_1]: GUEST_1_NAME },
          sharedQueue: [queueItem()],
        },
      });
      const guestDb = dbFor(GUEST_1);
      const roomRef = doc(guestDb, "widdit_rooms", ROOM_CODE);

      await assertFails(updateDoc(roomRef, playbackUpdate()));
      await assertFails(
        updateDoc(roomRef, {
          sharedQueue: [queueItem(), queueItem({ id: "vid-2" })],
          updatedAt: serverTimestamp(),
        }),
      );
      await assertFails(
        updateDoc(roomRef, { sharedQueue: [], updatedAt: serverTimestamp() }),
      );
      await assertFails(
        updateDoc(roomRef, { allowGuestControl: true, updatedAt: serverTimestamp() }),
      );
      await assertFails(
        updateDoc(roomRef, { roomStatus: "closed", playing: false, updatedAt: serverTimestamp() }),
      );
    });

    it("blocks an allowed guest from changing moderation settings or closing the room", async () => {
      await seedRoom({
        roomOverrides: {
          allowGuestControl: true,
          memberUids: [HOST, GUEST_1],
          memberNames: { [HOST]: HOST_NAME, [GUEST_1]: GUEST_1_NAME },
        },
      });
      const guestDb = dbFor(GUEST_1);
      const roomRef = doc(guestDb, "widdit_rooms", ROOM_CODE);

      await assertFails(
        updateDoc(roomRef, { allowGuestControl: false, updatedAt: serverTimestamp() }),
      );
      await assertFails(
        updateDoc(roomRef, { hostName: "Impostor", updatedAt: serverTimestamp() }),
      );
      await assertFails(
        updateDoc(roomRef, { roomStatus: "closed", updatedAt: serverTimestamp() }),
      );
      await assertFails(
        updateDoc(roomRef, {
          memberUids: [HOST, GUEST_1, GUEST_2],
          memberNames: {
            [HOST]: HOST_NAME,
            [GUEST_1]: GUEST_1_NAME,
            [GUEST_2]: GUEST_2_NAME,
          },
          updatedAt: serverTimestamp(),
        }),
      );
    });

    it("blocks taking over the host role or self-approving join requests", async () => {
      await seedRoom({
        roomOverrides: {
          allowGuestControl: true,
          memberUids: [HOST, GUEST_1],
          memberNames: { [HOST]: HOST_NAME, [GUEST_1]: GUEST_1_NAME },
        },
        requests: [{ requesterUid: GUEST_2, requesterName: GUEST_2_NAME }],
      });
      const guestDb = dbFor(GUEST_1);
      await assertFails(
        updateDoc(doc(guestDb, "widdit_rooms", ROOM_CODE), {
          hostUid: GUEST_1,
          updatedAt: serverTimestamp(),
        }),
      );
      await assertFails(
        updateDoc(doc(guestDb, "widdit_directory", ROOM_CODE), {
          hostUid: GUEST_1,
          updatedAt: serverTimestamp(),
        }),
      );
      await assertFails(
        setDoc(doc(guestDb, "widdit_rooms", "SP00FD"), roomData({ hostUid: HOST })),
      );
      await assertFails(
        setDoc(doc(guestDb, "widdit_directory", "SP00FD"), directoryData({ hostUid: HOST })),
      );
      // Host cannot abandon hostUid on update either.
      await assertFails(
        updateDoc(doc(dbFor(HOST), "widdit_rooms", ROOM_CODE), {
          memberUids: [GUEST_1],
          memberNames: { [GUEST_1]: GUEST_1_NAME },
          updatedAt: serverTimestamp(),
        }),
      );
      // Requester cannot self-approve.
      await assertFails(
        updateDoc(doc(dbFor(GUEST_2), "widdit_rooms", ROOM_CODE, "join_requests", GUEST_2), {
          requestStatus: "approved",
          updatedAt: serverTimestamp(),
        }),
      );
      // Cannot create a join request pre-approved or with wrong hostUid.
      await assertFails(
        setDoc(
          doc(dbFor(STRANGER), "widdit_rooms", ROOM_CODE, "join_requests", STRANGER),
          joinRequestData(STRANGER, "Eve", { requestStatus: "approved" }),
        ),
      );
      await assertFails(
        setDoc(
          doc(dbFor(STRANGER), "widdit_rooms", ROOM_CODE, "join_requests", STRANGER),
          joinRequestData(STRANGER, "Eve", { hostUid: GUEST_1 }),
        ),
      );
    });

    it("blocks oversized, malformed, and wrongly shaped queue and room entries", async () => {
      const hostDb = dbFor(HOST);
      // New room must start with empty sharedQueue.
      await assertFails(
        setDoc(doc(hostDb, "widdit_rooms", "NONEMP"), roomData({ sharedQueue: [queueItem()] })),
      );
      // Invalid room code.
      await assertFails(setDoc(doc(hostDb, "widdit_rooms", "ab23cd"), roomData()));
      await assertFails(setDoc(doc(hostDb, "widdit_rooms", "SHORT"), roomData()));
      // Extra field on room / directory.
      await assertFails(
        setDoc(doc(hostDb, "widdit_directory", "EXTRA1"), directoryData({ evil: true })),
      );
      await assertFails(setDoc(doc(hostDb, "widdit_rooms", "EXTRA1"), roomData({ evil: true })));
      // Oversized or non-string memberNames value.
      await assertFails(
        setDoc(
          doc(hostDb, "widdit_rooms", "BIGNA1"),
          roomData({ memberNames: { [HOST]: "x".repeat(81) } }),
        ),
      );
      await assertFails(
        setDoc(
          doc(hostDb, "widdit_rooms", "BADNA1"),
          roomData({ memberNames: { [HOST]: 12345 } }),
        ),
      );
      // Future timestamp rejected.
      await assertFails(
        setDoc(
          doc(hostDb, "widdit_directory", "FUTUR1"),
          directoryData({ updatedAt: Timestamp.fromMillis(Date.now() + 3600_000) }),
        ),
      );

      await seedRoom({
        roomOverrides: { sharedQueue: [queueItem({ id: "q0" })] },
      });
      const roomRef = doc(hostDb, "widdit_rooms", ROOM_CODE);
      const q0 = queueItem({ id: "q0" });

      // Missing field, extra field, oversized title, bad source, negative/huge/float durationMs.
      const badItems = [
        (() => {
          const copy = queueItem();
          delete copy.album;
          return copy;
        })(),
        queueItem({ extra: "nope" }),
        queueItem({ id: "i".repeat(161) }),
        queueItem({ title: "t".repeat(201) }),
        queueItem({ artworkUrl: "https://example.com/" + "a".repeat(500) }),
        queueItem({ addedByName: "n".repeat(81) }),
        queueItem({ source: "youtube" }),
        queueItem({ durationMs: -1 }),
        queueItem({ durationMs: 86_400_001 }),
        queueItem({ durationMs: 123.5 }),
      ];
      for (const bad of badItems) {
        await assertFails(
          updateDoc(roomRef, { sharedQueue: [q0, bad], updatedAt: serverTimestamp() }),
        );
      }

      // Replacing existing item, mutating prefix while appending, or sneaking a new item while shrinking.
      await assertFails(
        updateDoc(roomRef, {
          sharedQueue: [queueItem({ id: "replaced" })],
          updatedAt: serverTimestamp(),
        }),
      );
      await assertFails(
        updateDoc(roomRef, {
          sharedQueue: [queueItem({ id: "mutated" }), queueItem({ id: "q1" })],
          updatedAt: serverTimestamp(),
        }),
      );
      // Shrinking with an unknown item rejected.
      await testEnv.withSecurityRulesDisabled(async (ctx) => {
        await setDoc(
          doc(ctx.firestore(), "widdit_rooms", "SHRK12"),
          roomData({ sharedQueue: [queueItem({ id: "a" }), queueItem({ id: "b" })] }),
        );
      });
      await assertFails(
        updateDoc(doc(hostDb, "widdit_rooms", "SHRK12"), {
          sharedQueue: [queueItem({ id: "sneaky" })],
          updatedAt: serverTimestamp(),
        }),
      );
      // Modifying createdAt rejected.
      await assertFails(
        updateDoc(roomRef, {
          createdAt: Timestamp.fromMillis(1000),
          updatedAt: serverTimestamp(),
        }),
      );

      // Queue size > 50 rejected.
      const full50 = Array.from({ length: 50 }, (_, i) => queueItem({ id: `q-${i}` }));
      await testEnv.withSecurityRulesDisabled(async (ctx) => {
        await setDoc(
          doc(ctx.firestore(), "widdit_rooms", "FULL50"),
          roomData({ sharedQueue: full50 }),
        );
      });
      await assertFails(
        updateDoc(doc(hostDb, "widdit_rooms", "FULL50"), {
          sharedQueue: [...full50, queueItem({ id: "q-50" })],
          updatedAt: serverTimestamp(),
        }),
      );

      // Cannot update closed room or request joining a closed room.
      await testEnv.withSecurityRulesDisabled(async (ctx) => {
        await setDoc(
          doc(ctx.firestore(), "widdit_rooms", "CLSD12"),
          roomData({ roomStatus: "closed" }),
        );
      });
      await assertFails(
        updateDoc(doc(hostDb, "widdit_rooms", "CLSD12"), playbackUpdate()),
      );
      await assertFails(
        setDoc(
          doc(dbFor(GUEST_1), "widdit_rooms", "CLSD12", "join_requests", GUEST_1),
          joinRequestData(GUEST_1, GUEST_1_NAME),
        ),
      );
    });
  });
});
