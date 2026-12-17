const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const HOST_UID = "host_girl_123";
const GUEST_UID = "guest_boy_456";
const INTRUDER_UID = "intruder_999";
const ROOM_CODE = "ROSE74";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function makePlayerState(overrides = {}) {
  return {
    x: -1.5,
    y: 0.0,
    z: 0.0,
    vx: 0.0,
    vy: 0.0,
    vz: 0.0,
    anim: "idle",
    progress: 0.0,
    fallen: false,
    coop: "none",
    ts: 1000,
    ...overrides,
  };
}

function makeRoomPayload(ts, overrides = {}) {
  return {
    roomCode: ROOM_CODE,
    hostUid: HOST_UID,
    hostName: "Luna",
    memberUids: [HOST_UID],
    status: "waiting",
    courseSeed: 123456,
    teamLives: 6,
    hostReady: false,
    guestReady: false,
    hostFinished: false,
    guestFinished: false,
    hostState: makePlayerState(),
    createdAt: ts,
    updatedAt: ts,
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

test("Unauthenticated user: cannot read or write rooms or match history", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("rooms").doc(ROOM_CODE).get());
  await assertFails(unauthDb.collection("rooms").doc(ROOM_CODE).set(makeRoomPayload(ts)));
  await assertFails(unauthDb.collection("users").doc(HOST_UID).collection("matches").get());
});

test("Host creates room, Guest joins by code, both ready up and sync live positions", async () => {
  const hostDb = testEnv.authenticatedContext(HOST_UID).firestore();
  const guestDb = testEnv.authenticatedContext(GUEST_UID).firestore();
  const created = new Date(Date.now() - 10000);

  // 1. Host creates room
  await assertSucceeds(hostDb.collection("rooms").doc(ROOM_CODE).set(makeRoomPayload(created)));

  // 2. Guest reads by exact code and joins
  await assertSucceeds(guestDb.collection("rooms").doc(ROOM_CODE).get());
  await assertSucceeds(
    guestDb.collection("rooms").doc(ROOM_CODE).update({
      guestUid: GUEST_UID,
      guestName: "Leo",
      memberUids: [HOST_UID, GUEST_UID],
      guestReady: false,
      guestFinished: false,
      guestState: makePlayerState({ x: 1.5 }),
      updatedAt: new Date(Date.now() - 5000),
    })
  );

  // 3. Host readies up, Guest readies up and starts playing
  await assertSucceeds(
    hostDb.collection("rooms").doc(ROOM_CODE).update({
      hostReady: true,
      updatedAt: new Date(Date.now() - 4000),
    })
  );
  await assertSucceeds(
    guestDb.collection("rooms").doc(ROOM_CODE).update({
      guestReady: true,
      status: "playing",
      startedAt: new Date(Date.now() - 3000),
      updatedAt: new Date(Date.now() - 3000),
    })
  );

  // 4. Both sync live movement independently without overwriting each other
  await assertSucceeds(
    hostDb.collection("rooms").doc(ROOM_CODE).update({
      hostState: makePlayerState({ x: -1.8, y: 1.4, z: 24.5, vy: 5.2, vz: 8.5, anim: "jump", progress: 0.14, ts: 2500 }),
      updatedAt: new Date(Date.now() - 2000),
    })
  );
  await assertSucceeds(
    guestDb.collection("rooms").doc(ROOM_CODE).update({
      guestState: makePlayerState({ x: 1.9, y: 0.0, z: 26.0, vz: 8.5, anim: "run", progress: 0.15, ts: 2550 }),
      updatedAt: new Date(Date.now() - 1500),
    })
  );

  // 5. Host finishes and team wins, then restarts
  await assertSucceeds(
    hostDb.collection("rooms").doc(ROOM_CODE).update({
      hostFinished: true,
      status: "won",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Stale movement sync blocked once terminal state "won" is reached
  await assertFails(
    guestDb.collection("rooms").doc(ROOM_CODE).update({
      guestState: makePlayerState({ z: 180.0, anim: "celebrate", progress: 1.0, ts: 3000 }),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Restart action resets cleanly to waiting
  await assertSucceeds(
    hostDb.collection("rooms").doc(ROOM_CODE).update({
      status: "waiting",
      courseSeed: 654321,
      teamLives: 6,
      hostReady: false,
      guestReady: false,
      hostFinished: false,
      guestFinished: false,
      hostState: makePlayerState({ x: -1.5, ts: 4000 }),
      guestState: makePlayerState({ x: 1.5, ts: 4000 }),
      updatedAt: new Date(Date.now() - 200),
    })
  );
});

test("Security boundaries: intruder blocked, ghost fields rejected, unfiltered list rejected, future timestamps rejected", async () => {
  const hostDb = testEnv.authenticatedContext(HOST_UID).firestore();
  const guestDb = testEnv.authenticatedContext(GUEST_UID).firestore();
  const intruderDb = testEnv.authenticatedContext(INTRUDER_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(hostDb.collection("rooms").doc(ROOM_CODE).set(makeRoomPayload(created)));
  await assertSucceeds(
    guestDb.collection("rooms").doc(ROOM_CODE).update({
      guestUid: GUEST_UID,
      guestName: "Leo",
      memberUids: [HOST_UID, GUEST_UID],
      guestReady: false,
      guestFinished: false,
      guestState: makePlayerState({ x: 1.5 }),
      updatedAt: new Date(Date.now() - 5000),
    })
  );

  // Third player cannot join an already full room
  await assertFails(
    intruderDb.collection("rooms").doc(ROOM_CODE).update({
      guestUid: INTRUDER_UID,
      guestName: "Eve",
      memberUids: [HOST_UID, INTRUDER_UID],
      guestReady: false,
      guestFinished: false,
      guestState: makePlayerState(),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Intruder cannot delete room or list all rooms unfiltered
  await assertFails(intruderDb.collection("rooms").doc(ROOM_CODE).delete());
  await assertFails(intruderDb.collection("rooms").get());

  // Filtered memberUids query succeeds for host, fails if querying someone else's UID
  await assertSucceeds(hostDb.collection("rooms").where("memberUids", "array-contains", HOST_UID).get());
  await assertFails(intruderDb.collection("rooms").where("memberUids", "array-contains", HOST_UID).get());

  // Guest cannot overwrite hostState
  await assertFails(
    guestDb.collection("rooms").doc(ROOM_CODE).update({
      hostState: makePlayerState({ z: 99.0 }),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Ghost field & future timestamp rejected
  await assertFails(
    hostDb.collection("rooms").doc("BAD999").set({
      ...makeRoomPayload(created),
      roomCode: "BAD999",
      isAdmin: true,
    })
  );
  await assertFails(
    hostDb.collection("rooms").doc("FUT999").set({
      ...makeRoomPayload(new Date(Date.now() + 60000)),
      roomCode: "FUT999",
    })
  );
});

test("User match history: owner creates and lists own matches, cross-user denied", async () => {
  const hostDb = testEnv.authenticatedContext(HOST_UID).firestore();
  const guestDb = testEnv.authenticatedContext(GUEST_UID).firestore();
  const ts = new Date(Date.now() - 1000);

  await assertSucceeds(
    hostDb.collection("users").doc(HOST_UID).collection("matches").doc("match_1").set({
      userId: HOST_UID,
      roomCode: ROOM_CODE,
      partnerName: "Leo",
      role: "girl",
      outcome: "won",
      elapsedSeconds: 58,
      livesRemaining: 5,
      createdAt: ts,
    })
  );

  await assertSucceeds(hostDb.collection("users").doc(HOST_UID).collection("matches").get());
  await assertFails(guestDb.collection("users").doc(HOST_UID).collection("matches").get());
  await assertFails(
    guestDb.collection("users").doc(HOST_UID).collection("matches").doc("match_2").set({
      userId: HOST_UID,
      roomCode: ROOM_CODE,
      partnerName: "Hacker",
      role: "boy",
      outcome: "won",
      elapsedSeconds: 10,
      livesRemaining: 6,
      createdAt: ts,
    })
  );
});
