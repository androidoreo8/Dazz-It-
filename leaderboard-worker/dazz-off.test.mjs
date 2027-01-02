import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { command, createRoom } from "./dazz-off.mjs";

function claims(uid) {
  return { uid, firebase: { sign_in_provider: "google.com" } };
}

async function fixture(overrides = {}) {
  let time = 10;
  const deck = [0, 1, 2, 3, 8].map((tier, i) => ({ correct: i % 4, tier }));
  const room = await createRoom({
    verifyIdToken: async c => ({ h: claims("host"), g: claims("guest"), x: claims("other") })[c],
    now: () => time, hostCredential: "h", invitee: "guest", approved: true,
    mode: "intro", deck, ...overrides,
  });
  const send = (credential, ...args) => room.receive(credential, command(room.room, ...args));
  async function start() {
    await send("g", "preview");
    await send("g", "accept");
  }
  return { ...room, send, start, deck, setTime: n => time = n };
}

test("client IDs, anonymous users, self-invite and absent consent cannot open a room", async () => {
  for (const change of [
    { approved: false }, { invitee: "host" }, { hostCredential: "deviceId" },
    { verifyIdToken: async () => ({ uid: "host" }) }, { mode: "unknown" }, { deck: [] },
  ]) await assert.rejects(fixture(change));
});

test("only the invited account can preview and explicitly accept once", async () => {
  const { send } = await fixture();
  await assert.rejects(send("h", "answer", 0, 0));
  await assert.rejects(send("x", "status"));
  assert.equal((await send("g", "status")).state, "invited");
  await assert.rejects(send("g", "accept"));
  await assert.rejects(send("x", "preview"));
  await assert.rejects(send("bad", "preview"));
  assert.deepEqual(await send("g", "preview"), {
    state: "invited", mode: "intro", rounds: 5, expires: 120010, tiers: [0, 1, 2, 3, 8],
  });
  await assert.rejects(send("h", "accept"));
  const race = await Promise.allSettled([send("g", "accept"), send("g", "accept")]);
  assert.equal(race.filter(r => r.status === "fulfilled").length, 1);
  await assert.rejects(send("g", "preview"));
});

test("strict bounded v1, no scores or opponent IDs, no cross-room replay", async () => {
  const { start, receive, room } = await fixture();
  await start();
  const answer = command(room, "answer", 0, 0);
  for (const body of [
    command((await fixture()).room, "answer", 0, 0),
    answer.replace('"v":1', '"v":2'), answer.replace('"turn":0', '"turn":0,"turn":1'),
    answer.replace('"choice":0', '"choice":4'), answer.replace('"choice":0', '"choice":false'),
    answer.replace("}", ',"score":999}'), answer.replace("}", ',"uid":"host"}'),
    "x".repeat(257), "{}", "null", "{",
  ]) await assert.rejects(receive("g", body));
  assert.deepEqual(await receive("g", answer), { state: "active", turn: 0 });
});

test("expiry, rollback, decline, disconnect and host cancellation never yield a result", async () => {
  for (const action of ["expiry", "clock", "decline", "offline", "cancel", "timeout"]) {
    const { send, setTime, disconnect } = await fixture();
    await send("g", "preview");
    if (action === "expiry") setTime(120010);
    if (action === "clock") setTime(9);
    if (action === "decline") await send("g", "cancel");
    if (action === "offline") disconnect("host");
    if (action === "cancel") await send("h", "cancel");
    if (action === "timeout") {
      await send("g", "accept");
      setTime(900010);
    }
    await assert.rejects(send("g", "accept"));
    await assert.rejects(send("h", "answer", 0, 0));
    await assert.rejects(send("g", "result"));
  }
});

test("in-flight authorization cannot outlive a disconnect", async () => {
  let complete;
  const { send, start, disconnect } = await fixture({
    verifyIdToken: token => token === "pending" ? new Promise(resolve => complete = resolve)
      : claims(token === "h" ? "host" : "guest"),
  });
  await start();
  const pending = send("pending", "answer", 0, 0);
  disconnect("guest");
  complete(claims("host"));
  await assert.rejects(pending);
});

test("Iz streak scores come only from the hidden server deck and completed paired turns", async () => {
  const { send, start, deck, room, disconnect } = await fixture();
  deck[0].correct = 3;
  await start();
  await assert.rejects(send("g", "answer", 1, 0));
  for (let i = 0; i < 5; i++) {
    await assert.rejects(send("h", "result"));
    const calls = await Promise.allSettled([send("h", "answer", i, i % 4), send("h", "answer", i, i % 4)]);
    assert.equal(calls.filter(r => r.status === "fulfilled").length, 1);
    assert.equal((await send("h", "status")).turn, i);
    await send("g", "answer", i, i === 2 ? 0 : i % 4);
    assert.equal((await send("h", "status")).turn, i + 1);
    await assert.rejects(send("h", "answer", i, i % 4));
  }
  const expected = { v: 1, room, mode: "intro", scores: [168, 81] };
  await assert.rejects(send("x", "result"));
  await assert.rejects(send("g", "cancel"));
  assert.deepEqual(await send("g", "result"), expected);
  disconnect("host");
  assert.deepEqual(await send("h", "result"), expected);
});

test("keep all nine server tiers aligned with IzSession.kt", async () => {
  const kotlin = readFileSync(new URL("../app/src/main/java/app/dazzit/player/ui/screens/IzSession.kt", import.meta.url), "utf8");
  const tiers = kotlin.match(/IZ_TIER_BASE_POINTS = listOf\(([^)]+)\)/)[1].split(",").map(Number);
  assert.equal(tiers.length, 9);
  for (const [tier, points] of tiers.entries()) {
    const { start, send } = await fixture({ deck: Array(5).fill({ tier, correct: 0 }) });
    await start();
    for (let i = 0; i < 5; i++) {
      await send("h", "answer", i, 0);
      await send("g", "answer", i, 1);
    }
    assert.deepEqual((await send("g", "result")).scores, [15 * points, 0]);
  }
});

test("slow verification cannot admit premature consent, future answers or early results", async () => {
  let finish;
  const { send } = await fixture({
    verifyIdToken: token => token === "delayed" ? new Promise(resolve => finish = resolve)
      : claims(token === "h" ? "host" : "guest"),
  });
  const earlyAccept = send("delayed", "accept");
  await send("g", "preview");
  finish(claims("guest"));
  await assert.rejects(earlyAccept);

  const earlyAnswer = send("delayed", "answer", 0, 3);
  await send("g", "accept");
  finish(claims("host"));
  await assert.rejects(earlyAnswer);

  for (let i = 0; i < 5; i++) {
    const next = i < 4 ? send("delayed", "answer", i + 1, 3) : send("delayed", "result");
    await send("h", "answer", i, i % 4);
    await send("g", "answer", i, i % 4);
    finish(claims("host"));
    await assert.rejects(next);
  }
  assert.deepEqual((await send("h", "result")).scores, [168, 168]);
});

test("a delayed final answer cannot undo withdrawal or expiry", async () => {
  for (const cause of ["cancel", "disconnect", "expiry"]) {
    let finish;
    const { send, start, disconnect, setTime } = await fixture({
      verifyIdToken: token => token === "delayed" ? new Promise(resolve => finish = resolve)
        : claims(token === "h" ? "host" : "guest"),
    });
    await start();
    for (let i = 0; i < 4; i++) {
      await send("h", "answer", i, 0);
      await send("g", "answer", i, 0);
    }
    await send("g", "answer", 4, 0);
    const pending = send("delayed", "answer", 4, 0);
    if (cause === "disconnect") disconnect("guest");
    if (cause === "expiry") setTime(900010);
    if (cause === "cancel") await send("g", "cancel");
    finish(claims("host"));
    await assert.rejects(pending);
    await assert.rejects(send("h", "result"));
  }
});
test("room creation fails closed on a broken clock or failed verification", async () => {
  for (const change of [
    { now: () => -1 }, { now: () => 1.5 }, { now: () => Number.NaN },
    { verifyIdToken: async () => { throw new Error("revoked"); } },
    { verifyIdToken: async () => claims("") }, { invitee: "" }, { invitee: "g".repeat(129) },
    { deck: [null, null, null, null, null] }, { deck: Array(5).fill({ tier: 9, correct: 0 }) },
    { deck: Array(5).fill({ tier: 0, correct: 4 }) }, { deck: Array(6).fill({ tier: 0, correct: 0 }) },
  ]) await assert.rejects(fixture(change));
});

test("mid-game cancel or disconnect after a half-answered turn discards the match", async () => {
  for (const [who, how] of [["h", "cancel"], ["g", "cancel"], ["host", "drop"], ["guest", "drop"]]) {
    const { send, start, disconnect } = await fixture();
    await start();
    await send("h", "answer", 0, 0);
    await send("g", "answer", 0, 0);
    await send("h", "answer", 1, 1);
    if (how === "cancel") assert.deepEqual(await send(who, "cancel"), { state: "closed" });
    else disconnect(who);
    await assert.rejects(send("g", "answer", 1, 1));
    await assert.rejects(send("h", "status"));
    await assert.rejects(send("g", "result"));
    await assert.rejects(send("g", "cancel"));
  }
});

test("only participants can signal disconnect", async () => {
  const { start, send, disconnect } = await fixture();
  await start();
  assert.throws(() => disconnect("other"));
  assert.throws(() => disconnect(undefined));
  assert.equal((await send("g", "status")).state, "active");
});

test("an answer verified after cancel, expiry or turn advance is rejected", async () => {
  for (const race of ["cancel", "expiry", "advance"]) {
    let complete;
    const { send, start, setTime } = await fixture({
      verifyIdToken: async token => token === "pending" ? new Promise(resolve => complete = resolve)
        : claims(token === "h" ? "host" : "guest"),
    });
    await start();
    if (race === "advance") await send("g", "answer", 0, 0);
    const pending = send("pending", "answer", 0, 0);
    if (race === "cancel") await send("g", "cancel");
    if (race === "expiry") setTime(900010);
    if (race === "advance") await send("h", "answer", 0, 0);
    complete(claims("host"));
    await assert.rejects(pending);
    if (race === "advance") assert.equal((await send("g", "status")).turn, 1);
  }
});

test("server modes and round count match the local Iz challenge presets", () => {
  const read = path => readFileSync(new URL(path, import.meta.url), "utf8");
  const challenge = read("../app/src/main/java/app/dazzit/player/share/MatchChallenge.kt");
  const session = read("../app/src/main/java/app/dazzit/player/ui/screens/IzSession.kt");
  const wires = [...challenge.matchAll(/\(\s*(?:true|false)\s*,\s*"[^"]*"\s*,\s*"([a-z]+)"\s*\)/g)].map(m => m[1]);
  assert.deepEqual(wires.sort(), ["hook", "intro"]);
  assert.equal(Number(session.match(/IZ_ROUNDS_PER_GAME = (\d+)/)[1]), 5);
});
