import test from "node:test";
import assert from "node:assert/strict";
import { webcrypto } from "node:crypto";
import { readFileSync } from "node:fs";
import { registerHooks } from "node:module";
import { DatabaseSync } from "node:sqlite";

// Load the production entry point with only the Cloudflare host class stubbed.
const hooks = registerHooks({
  resolve(name, context, next) {
    if (name !== "cloudflare:workers") return next(name, context);
    return { shortCircuit: true, url: "data:text/javascript,export class DurableObject {" +
      "constructor(ctx, env) { this.ctx = ctx; this.env = env; }}" };
  },
});
const { default: worker, MatchRoom, canonicalSubmitPayload, normalizeHandle } = await import("./worker.js");
hooks.deregister();
const schema = readFileSync(new URL("./schema.sql", import.meta.url), "utf8");
const keyMigration = readFileSync(new URL("./migrations/0001_leaderboard_keys.sql", import.meta.url), "utf8");

const SHARED_VECTOR = {
  deviceId: "11111111-2222-4333-8444-555555555555",
  rawHandle: "  \tAlex\nListener\r\u0007ExtraNameHere  ",
  normalizedHandle: "Alex Listener ExtraN",
  timestamp: 1798881600000,
  totalMinutes: 125,
  streakDays: 7,
  losslessPct: 88,
  abxBestPct: 92,
  abxXp: 450,
  dazuHighScore: 98765,
  dazhuHighScore: 43210,
  canonical: "dazzit-lb-v1\n11111111-2222-4333-8444-555555555555\n1798881600000\nAlex Listener ExtraN\n125\n7\n88\n92\n450\n98765\n43210",
  publicKey: "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAElxuTpQ2wpmwJJQfb7RaBIaHqt67VgmSc5R8zl4AwaHVWeqUDgVKcBnjzNLBpirtWFoY3ykqdxWQMBJOnPKAWfg==",
  signature: "Mb0MGk1dfNRm2z0Xhix+FCiJgMBdoHQ3yIxuTIb75tkgV4eTGxr4WKpso+AZfInh3vCyg6wEIyBeqUV7kvDKgw==",
};

async function makeKeyPair() {
  const kp = await webcrypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]);
  const spki = new Uint8Array(await webcrypto.subtle.exportKey("spki", kp.publicKey));
  return {
    privateKey: kp.privateKey,
    publicKey: Buffer.from(spki).toString("base64"),
  };
}

async function signBody(kp, fields) {
  const payload = canonicalSubmitPayload(fields.deviceId, fields.timestamp, fields);
  const sig = new Uint8Array(
    await webcrypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, kp.privateKey, new TextEncoder().encode(payload)),
  );
  return {
    ...fields,
    publicKey: kp.publicKey,
    signature: Buffer.from(sig).toString("base64"),
  };
}

function postSubmit(DB, body) {
  return worker.fetch(new Request("https://example.org/submit", {
    method: "POST",
    headers: { "Content-Type": "application/json; charset=utf-8" },
    body: typeof body === "string" ? body : JSON.stringify(body),
  }), { DB });
}

function database(t) {
  const db = new DatabaseSync(":memory:");
  t.after(() => db.close());
  return {
    db,
    DB: {
      prepare(sql) {
        const stmt = db.prepare(sql);
        return { bind: (...args) => ({
          all: () => ({ results: stmt.all(...args) }),
          run: () => ({ meta: stmt.run(...args) }),
        }) };
      },
      batch: entries => entries.map(entry => entry.run()),
    },
  };
}

test("schema reruns preserve legacy rows, public board and personal best submissions", async t => {
  const { db, DB } = database(t);
  db.exec(schema.slice(0, schema.indexOf("CREATE TABLE IF NOT EXISTS match_skill")));
  db.exec("INSERT INTO leaderboard_entries (device_id, handle, total_minutes, updated_at) " +
    "VALUES ('device-01', 'Listener', 42, 1)");
  db.exec(schema);
  db.exec(schema);
  const call = (path, init) => worker.fetch(new Request("https://example.org" + path, init), { DB });
  assert.equal((await call("/match")).status, 404);
  assert.equal((await call("/submit", { method: "OPTIONS" })).status, 204);
  const result = await call("/submit", {
    method: "POST", headers: { "Content-Type": "application/json; charset=utf-8" },
    body: JSON.stringify({ deviceId: "device-01", handle: "Updated", totalMinutes: 2, abxXp: 23 }),
  });
  assert.equal((await result.json()).ok, true);
  const board = await call("/board?metric=abx_xp&limit=100");
  assert.equal(board.headers.get("Access-Control-Allow-Origin"), "*");
  assert.equal(board.headers.get("Cache-Control"), "public, max-age=30, s-maxage=30");
  const { metric, count, entries } = await board.json();
  assert.equal(metric, "abx_xp");
  assert.equal(count, 1);
  assert.equal(entries[0].handle, "Updated");
  assert.equal(entries[0].total_minutes, 42);
  assert.equal(entries[0].abx_xp, 23);
  assert.ok(!("device_id" in entries[0]));
});

function room(t) {
  const { db, DB } = database(t);
  db.exec(schema);
  let now = 1000;
  t.mock.method(Date, "now", () => now);
  const storage = {
    alarm: null, writes: 0, schedules: 0,
    get(key) { return structuredClone(this[key]); },
    put(key, value) { this[key] = structuredClone(value); this.writes++; },
    getAlarm() { return this.alarm; },
    setAlarm(time) { this.alarm = time; this.schedules++; },
    deleteAlarm() { this.alarm = null; },
    deleteAll() { delete this.game; },
  };
  const object = new MatchRoom({ storage, blockConcurrencyWhile: fn => fn() }, { DB });
  return {
    db, DB, storage,
    tick(ms) { now += ms; },
    async alarm() {
      now = storage.alarm;
      storage.alarm = null;
      await object.alarm();
    },
    send(uid, action, fields) {
      const msg = { code: "ABCDEFGH", action, ...fields };
      return object.fetch(new Request("https://room.internal", {
        method: "POST", body: JSON.stringify({ uid, msg }),
      }));
    },
  };
}

test("private join retry recovers only the guest, without resetting a locked answer or timer", async t => {
  const { send, tick, storage } = room(t);
  await send("host", "create", { band: null });
  const join = uid => send(uid, "join", { band: null });
  const { room: id, nonce, turn } = await (await join("guest")).json();
  await send("guest", "answer", { room: id, nonce, turn, choice: 1 });
  const schedules = storage.schedules;
  tick(5000);
  const recovered = await (await join("guest")).json();
  assert.equal(recovered.answered, true);
  assert.equal(recovered.nonce, nonce);
  assert.equal(recovered.remaining, 10000);
  assert.equal(storage.schedules, schedules);
  assert.equal((await join("host")).status, 409);
  assert.equal((await join("other")).status, 409);
  await send("guest", "leave", { room: id });
  const writes = storage.writes;
  assert.equal((await join("guest")).status, 409);
  await send("host", "status", { room: id });
  assert.equal(storage.writes, writes);
});

test("random find retry renews the host and a failed queue update cannot strand the guest", async t => {
  const { db, DB, send, storage, tick, alarm } = room(t);
  const band = 1;
  await send("host", "create", { band });
  tick(19000);
  const recovered = await (await send("host", "join", { band })).json();
  assert.equal(recovered.state, "waiting");
  assert.equal(recovered.remaining, 101000);
  tick(2000);
  const prepare = DB.prepare;
  DB.prepare = () => { throw new Error("D1 offline"); };
  const joined = await (await send("guest", "join", { band })).json();
  assert.equal(joined.state, "active");
  assert.equal(joined.room, recovered.room);
  DB.prepare = prepare;
  await alarm();
  assert.equal(db.prepare("SELECT * FROM match_queue").get(), undefined);
  assert.equal(storage.game.state, "active");
  await alarm(); // first round expires
  await alarm(); // absent host
  assert.equal(storage.game.state, "closed");
  await alarm();
  assert.equal(storage.game, undefined);
  assert.equal(storage.alarm, null);
});

test("D1 outage cannot keep expired room data and alarms alive", async t => {
  const { DB, send, storage, alarm } = room(t);
  await send("host", "create", { band: 0 });
  DB.prepare = () => { throw new Error("D1 offline"); };
  await alarm();
  assert.equal(storage.game.state, "closed");
  await alarm();
  assert.equal(storage.game, undefined);
  assert.equal(storage.alarm, null);
});

test("a failed skill write still returns both final scores and retries before cleanup", async t => {
  const { DB, db, send, storage, alarm } = room(t);
  await send("host", "create", { band: 1 });
  await send("guest", "join", { band: 1 });
  const batch = DB.batch;
  DB.batch = () => { throw new Error("D1 offline"); };
  let result;
  for (let turn = 0; turn < 5; turn++) {
    const { room, deck } = storage.game;
    const { nonce, correct } = deck[turn];
    await send("host", "answer", { room, turn, nonce, choice: correct });
    result = await (await send("guest", "answer", { room, turn, nonce, choice: (correct + 1) % 4 })).json();
  }
  assert.equal(result.state, "finished");
  assert.equal(result.theirs, 375);
  assert.equal(result.mine, 0);
  DB.batch = batch;
  await alarm();
  assert.equal(db.prepare("SELECT score FROM match_skill WHERE player = 'host'").get().score, 375);
  assert.equal(db.prepare("SELECT score FROM match_skill WHERE player = 'guest'").get().score, 0);
  await alarm();
  assert.equal(storage.game, undefined);
});

test("board ignores inherited prototype property names as metric keys", async t => {
  const { db, DB } = database(t);
  db.exec(schema);
  db.exec("INSERT INTO leaderboard_entries (device_id, handle, total_minutes, updated_at) " +
    "VALUES ('device-01', 'Alpha', 10, 1), ('device-02', 'Beta', 90, 2)");
  for (const key of ["constructor", "__proto__", "toString", "hasOwnProperty"]) {
    const res = await worker.fetch(new Request(`https://example.org/board?metric=${key}&limit=10`), { DB });
    assert.equal(res.status, 200);
    const data = await res.json();
    assert.equal(data.metric, key.toLowerCase());
    assert.equal(data.count, 2);
    assert.equal(data.entries[0].handle, "Beta");
  }
});

test("submit caps body size before parsing and rejects non-object JSON", async t => {
  const { db, DB } = database(t);
  db.exec(schema);
  const submit = (body, headers = {}) => worker.fetch(new Request("https://example.org/submit", {
    method: "POST",
    headers: { "Content-Type": "application/json", ...headers },
    body,
  }), { DB });

  const huge = JSON.stringify({ deviceId: "device-01", handle: "A", pad: "x".repeat(3000) });
  assert.equal((await submit(huge)).status, 413);
  assert.equal((await submit('{"deviceId":"device-01"}', { "Content-Length": "9999" })).status, 413);
  const streamed = new ReadableStream({
    start(controller) {
      controller.enqueue(new TextEncoder().encode('{"deviceId":"device-01","pad":"'));
      controller.enqueue(new TextEncoder().encode("y".repeat(2500)));
      controller.enqueue(new TextEncoder().encode('"}'));
      controller.close();
    },
  });
  const streamedRes = await worker.fetch(new Request("https://example.org/submit", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: streamed,
    duplex: "half",
  }), { DB });
  assert.equal(streamedRes.status, 413);

  assert.equal((await submit("null")).status, 400);
  assert.equal((await submit("[]")).status, 400);
  assert.equal((await submit("42")).status, 400);
  assert.equal(db.prepare("SELECT COUNT(*) AS c FROM leaderboard_entries").get().c, 0);

  const ok = await submit(JSON.stringify({ deviceId: "device-valid-01", handle: "Listener", totalMinutes: 5 }));
  assert.equal(ok.status, 200);
  const json = await ok.json();
  assert.equal(json.ok, true);
  assert.equal(typeof json.updatedAt, "number");
});

test("submit enforces MATCH_RATE when configured and fails open when absent", async t => {
  const { db, DB } = database(t);
  db.exec(schema);
  const seenKeys = [];
  const makeReq = ip => new Request("https://example.org/submit", {
    method: "POST",
    headers: { "Content-Type": "application/json", "CF-Connecting-IP": ip },
    body: JSON.stringify({ deviceId: "device-rate-01", handle: "Tester", totalMinutes: 1 }),
  });

  // Fails open without MATCH_RATE.
  assert.equal((await worker.fetch(makeReq("203.0.113.1"), { DB })).status, 200);

  // Enforces MATCH_RATE per client address when configured.
  const MATCH_RATE = {
    async limit({ key }) {
      seenKeys.push(key);
      return { success: key !== seenKeys[0] || seenKeys.length === 1 };
    },
  };
  assert.equal((await worker.fetch(makeReq("203.0.113.1"), { DB, MATCH_RATE })).status, 200);
  assert.equal((await worker.fetch(makeReq("203.0.113.1"), { DB, MATCH_RATE })).status, 429);
  assert.equal((await worker.fetch(makeReq("203.0.113.2"), { DB, MATCH_RATE })).status, 200);
  assert.equal(seenKeys[0], seenKeys[1]);
  assert.notEqual(seenKeys[0], seenKeys[2]);
});

test("additive migration preserves legacy rows and supports claiming without breaking older submits", async t => {
  const { db, DB } = database(t);
  db.exec(`
    CREATE TABLE leaderboard_entries (
      device_id TEXT PRIMARY KEY,
      handle TEXT NOT NULL,
      total_minutes INTEGER NOT NULL DEFAULT 0,
      streak_days INTEGER NOT NULL DEFAULT 0,
      lossless_pct INTEGER NOT NULL DEFAULT 0,
      abx_best_pct INTEGER NOT NULL DEFAULT 0,
      abx_xp INTEGER NOT NULL DEFAULT 0,
      dazu_high_score INTEGER NOT NULL DEFAULT 0,
      dazhu_high_score INTEGER NOT NULL DEFAULT 0,
      updated_at INTEGER NOT NULL
    );
    INSERT INTO leaderboard_entries (device_id, handle, total_minutes, updated_at)
    VALUES ('legacy-device-1', 'OldListener', 500, 1000);
  `);
  db.exec(keyMigration);
  const migrated = db.prepare("SELECT * FROM leaderboard_entries WHERE device_id = ?").get("legacy-device-1");
  assert.equal(migrated.total_minutes, 500);
  assert.equal(migrated.public_key, null);
  assert.equal(migrated.last_sig_ts, null);

  // Legacy unsigned insert & update still work for unclaimed rows.
  assert.equal((await postSubmit(DB, {
    deviceId: "legacy-device-1", handle: "OldListener", totalMinutes: 520,
  })).status, 200);
  assert.equal((await postSubmit(DB, {
    deviceId: "legacy-device-2", handle: "UnclaimedTwo", totalMinutes: 10,
  })).status, 200);

  let now = SHARED_VECTOR.timestamp;
  t.mock.method(Date, "now", () => now);
  const owner = await makeKeyPair();
  const other = await makeKeyPair();

  // First signed submit claims the existing row (no jump rejection on claim).
  const claim = await postSubmit(DB, await signBody(owner, {
    deviceId: "legacy-device-1",
    handle: "ClaimedOne",
    timestamp: now,
    totalMinutes: 900,
    streakDays: 3,
    losslessPct: 75,
    abxBestPct: 80,
    abxXp: 100,
    dazuHighScore: 500,
    dazhuHighScore: 600,
  }));
  assert.equal(claim.status, 200);

  // Claimed rows reject unsigned updates and other keys, while unclaimed rows remain writable.
  now += 10_000;
  assert.equal((await postSubmit(DB, {
    deviceId: "legacy-device-1", handle: "OldClient", totalMinutes: 901,
  })).status, 403);
  assert.equal((await postSubmit(DB, await signBody(other, {
    deviceId: "legacy-device-1",
    handle: "OtherKey",
    timestamp: now,
    totalMinutes: 901,
    streakDays: 3,
    losslessPct: 75,
    abxBestPct: 80,
    abxXp: 100,
    dazuHighScore: 500,
    dazhuHighScore: 600,
  }))).status, 403);
  assert.equal((await postSubmit(DB, {
    deviceId: "legacy-device-2", handle: "UnclaimedTwo", totalMinutes: 12,
  })).status, 200);

  // Public board omits key and timestamp metadata.
  const board = await (await worker.fetch(new Request("https://example.org/board?metric=minutes"), { DB })).json();
  assert.ok(!("public_key" in board.entries[0]));
  assert.ok(!("last_sig_ts" in board.entries[0]));
  assert.ok(!("device_id" in board.entries[0]));
});

test("shared P-256 test vector verifies and enforces handle normalization", async t => {
  const { db, DB } = database(t);
  db.exec(schema);
  t.mock.method(Date, "now", () => SHARED_VECTOR.timestamp);
  assert.equal(normalizeHandle(SHARED_VECTOR.rawHandle), SHARED_VECTOR.normalizedHandle);
  assert.equal(normalizeHandle("\n\t  "), "Listener");
  assert.equal(
    canonicalSubmitPayload(SHARED_VECTOR.deviceId, SHARED_VECTOR.timestamp, {
      ...SHARED_VECTOR,
      handle: SHARED_VECTOR.rawHandle,
    }),
    SHARED_VECTOR.canonical,
  );

  const res = await postSubmit(DB, {
    deviceId: SHARED_VECTOR.deviceId,
    handle: SHARED_VECTOR.rawHandle,
    timestamp: SHARED_VECTOR.timestamp,
    totalMinutes: SHARED_VECTOR.totalMinutes,
    streakDays: SHARED_VECTOR.streakDays,
    losslessPct: SHARED_VECTOR.losslessPct,
    abxBestPct: SHARED_VECTOR.abxBestPct,
    abxXp: SHARED_VECTOR.abxXp,
    dazuHighScore: SHARED_VECTOR.dazuHighScore,
    dazhuHighScore: SHARED_VECTOR.dazhuHighScore,
    publicKey: SHARED_VECTOR.publicKey,
    signature: SHARED_VECTOR.signature,
  });
  assert.equal(res.status, 200);
  const row = db.prepare("SELECT * FROM leaderboard_entries WHERE device_id = ?").get(SHARED_VECTOR.deviceId);
  assert.equal(row.handle, SHARED_VECTOR.normalizedHandle);
  assert.equal(row.public_key, SHARED_VECTOR.publicKey);
  assert.equal(row.last_sig_ts, SHARED_VECTOR.timestamp);
});

test("signed submits reject stale, future, repeated, malformed, and implausible listening jumps", async t => {
  const { db, DB } = database(t);
  db.exec(schema);
  let now = SHARED_VECTOR.timestamp;
  t.mock.method(Date, "now", () => now);
  const kp = await makeKeyPair();
  const base = {
    deviceId: "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
    handle: "Listener",
    totalMinutes: 100,
    streakDays: 2,
    losslessPct: 50,
    abxBestPct: 60,
    abxXp: 10,
    dazuHighScore: 20,
    dazhuHighScore: 30,
  };

  // Partial or malformed signing fields are rejected without downgrading to unsigned.
  assert.equal((await postSubmit(DB, { ...base, publicKey: kp.publicKey })).status, 400);
  assert.equal((await postSubmit(DB, { ...base, timestamp: now, publicKey: kp.publicKey, signature: "bad" })).status, 400);
  assert.equal((await postSubmit(DB, "x".repeat(9000))).status, 413);
  assert.equal((await postSubmit(DB, await signBody(kp, { ...base, timestamp: now - 6 * 60_000 }))).status, 400);
  assert.equal((await postSubmit(DB, await signBody(kp, { ...base, timestamp: now + 6 * 60_000 }))).status, 400);
  const badSig = await signBody(kp, { ...base, timestamp: now });
  assert.equal((await postSubmit(DB, { ...badSig, totalMinutes: 101 })).status, 401);
  assert.equal((await postSubmit(DB, { ...badSig, totalMinutes: 100.5 })).status, 400);

  // Initial valid submit succeeds.
  const first = await signBody(kp, { ...base, timestamp: now });
  assert.equal((await postSubmit(DB, first)).status, 200);

  // Repeated timestamp and older timestamp within skew window are rejected.
  assert.equal((await postSubmit(DB, first)).status, 409);
  assert.equal((await postSubmit(DB, await signBody(kp, { ...base, timestamp: now - 1000 }))).status, 409);

  // 30s later: elapsed ceiling is 1 min + 5 min slack = 6 min.
  now += 30_000;
  assert.equal((await postSubmit(DB, await signBody(kp, { ...base, timestamp: now, totalMinutes: 107 }))).status, 422);
  assert.equal((await postSubmit(DB, await signBody(kp, { ...base, timestamp: now, totalMinutes: 106 }))).status, 200);

  // Lower totalMinutes still succeeds and preserves the personal best.
  now += 10_000;
  assert.equal((await postSubmit(DB, await signBody(kp, { ...base, timestamp: now, totalMinutes: 50, abxXp: 25 }))).status, 200);
  const row = db.prepare("SELECT total_minutes, abx_xp FROM leaderboard_entries WHERE device_id = ?").get(base.deviceId);
  assert.equal(row.total_minutes, 106);
  assert.equal(row.abx_xp, 25);

  // After 10 minutes elapsed, a 15-minute jump (<= 10 + 5) succeeds.
  now += 10 * 60_000;
  assert.equal((await postSubmit(DB, await signBody(kp, { ...base, timestamp: now, totalMinutes: 121 }))).status, 200);
});
