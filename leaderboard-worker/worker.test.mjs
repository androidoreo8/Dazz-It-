import test from "node:test";
import assert from "node:assert/strict";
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
const { default: worker, MatchRoom } = await import("./worker.js");
hooks.deregister();
const schema = readFileSync(new URL("./schema.sql", import.meta.url), "utf8");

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
