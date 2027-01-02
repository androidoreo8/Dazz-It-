import test from "node:test";
import assert from "node:assert/strict";
import { advance, apply, openMatch, parseCommand, snapshot, wakeAt } from "./match.mjs";
import { authenticate, opaque, verify } from "./match-auth.mjs";

const code = "ABCDEF23";
const join = { action: "join", code, band: null };
function start() {
  const game = openMatch(code, null, "one", 0);
  assert.ok(apply(game, "two", join, 0));
  return game;
}

function answer(game, choice) {
  const { room, turn, nonce } = snapshot(game, "one", game.last);
  return { v: 2, action: "answer", code, room, turn, nonce, choice };
}

function send(game, who, msg, now = 1) {
  const parsed = parseCommand(JSON.stringify(msg));
  return !!parsed && advance(game, now) && apply(game, who, parsed, now);
}

test("only the two seats see the same clue, never the deck, account or other choice", () => {
  const g = start();
  const view = snapshot(g, "one", 0);
  assert.deepEqual(view, snapshot(g, "two", 0));
  assert.deepEqual(Object.keys(view), [
    "v", "code", "room", "state", "turn", "remaining", "nonce", "clue", "choices", "answered",
  ]);
  assert.equal(new Set(view.choices).size, 4);
  assert.equal(new Set(g.deck.map(q => q.clue)).size, 5);
  assert.throws(() => snapshot(g, "three", 0));
  assert.ok(!apply(g, "three", join, 0));
  assert.ok(!send(g, "three", answer(g, 1)));
  assert.ok(send(g, "one", answer(g, 1)));
  assert.deepEqual(snapshot(g, "two", 1), { ...view, remaining: 14999 });
});

test("reject forged score, duplicate keys, bogus choice, future turn and wrong room", () => {
  const g = start();
  const msg = answer(g, 1);
  for (const change of [
    { v: 1 }, { score: 375 }, { choice: true }, { choice: 4 }, { choice: -1 }, { choice: 1.5 },
    { turn: 1 }, { room: start().room }, { code: "ABCDEF24" }, { nonce: crypto.randomUUID() },
    { uid: "two" }, { elapsed: 0 }, { band: 1 },
  ]) assert.ok(!send(g, "one", { ...msg, ...change }));
  assert.equal(parseCommand(JSON.stringify(msg).replace('"choice":1', '"choice":2,"choice":1')), null);
  assert.ok(send(g, "one", msg));
  assert.ok(!send(g, "one", answer(g, 3)));
  assert.ok(send(g, "two", msg));
  assert.ok(!send(g, "one", msg));
  assert.ok(!send(g, "one", { ...msg, turn: 1 }));
});

test("an answer at the server deadline is late even before the alarm runs", () => {
  const g = start();
  const msg = answer(g, g.deck[0].correct);
  assert.ok(send(g, "one", msg, 14999));
  assert.ok(!send(g, "two", msg, 15000));
  assert.equal(g.turn, 1);
  assert.deepEqual(g.players.map(p => p.score), [25, 0]);
  assert.equal(wakeAt(g), 20000);
  assert.ok(advance(g, 20000));
  assert.equal(g.state, "closed");
  assert.ok(!send(g, "two", answer(g, 0), 20001));
  assert.ok(!advance(g, 80000));
});

test("five paired answers earn a server streak and a temporary result", () => {
  const g = start();
  for (let i = 0; i < 5; i++) {
    const right = g.deck[i].correct;
    assert.ok(send(g, "one", answer(g, right)));
    assert.ok(send(g, "two", answer(g, (right + 1) % 4)));
  }
  const view = snapshot(g, "two", 1);
  assert.equal(view.state, "finished");
  assert.equal(view.mine, 0);
  assert.equal(view.theirs, 375);
  assert.ok(!advance(g, 60001));
});

test("leave is final, reconnection is bounded and invites cannot join a skill queue", () => {
  const g = openMatch(code, 1, "one", 0);
  assert.ok(!apply(g, "two", join, 0));
  assert.ok(!apply(g, "one", { ...join, band: 1 }, 0));
  assert.ok(apply(g, "two", { ...join, band: 1 }, 0));
  const status = { v: 2, action: "status", code, room: g.room };
  assert.ok(send(g, "one", status, 19000));
  assert.ok(send(g, "two", status, 19000));
  assert.equal(g.state, "active");
  assert.ok(send(g, "two", { ...status, action: "leave" }, 19001));
  assert.equal(g.state, "closed");
  assert.equal(snapshot(g, "one", 19001).mine, undefined);
});

test("reject invalid signature, issuer, audience, expiry and anonymous sign-in", async t => {
  const algorithm = { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" };
  const pair = await crypto.subtle.generateKey({
    ...algorithm, modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]),
  }, true, ["sign", "verify"]);
  const key = await crypto.subtle.exportKey("jwk", pair.publicKey);
  const getKeys = async () => [{ ...key, kid: "test" }];
  const encode = x => Buffer.from(JSON.stringify(x)).toString("base64url");
  const now = Math.floor(Date.now() / 1000);
  const claims = {
    sub: "user", auth_time: now - 10, iat: now - 5, exp: now + 100, aud: "example",
    iss: "https://securetoken.google.com/example", firebase: { sign_in_provider: "google.com" },
  };
  async function token(overrides) {
    const input = encode({ alg: "RS256", kid: "test" }) + "." + encode({ ...claims, ...overrides });
    const sig = await crypto.subtle.sign(algorithm, pair.privateKey, Buffer.from(input));
    return input + "." + Buffer.from(sig).toString("base64url");
  }
  const valid = await token({});
  assert.deepEqual(await verify(valid, "example", getKeys), claims);
  await assert.rejects(verify(valid.replace(encode(claims), encode({ ...claims, sub: "other" })), "example", getKeys));
  for (const bad of [{ exp: now }, { iss: "other" }, { aud: "other" }, { firebase: {} }, { sub: "" }]) {
    await assert.rejects(verify(await token(bad), "example", getKeys));
  }

  await t.test("limit the verified account before lookup and require a valid revocation time", async t => {
    const request = new Request("https://example.org/match", { headers: { Authorization: "Bearer " + valid } });
    let allowed = false;
    const env = {
      FIREBASE_PROJECT_ID: "example", FIREBASE_API_KEY: "test-key",
      MATCH_ENTRY: { limit: () => ({ success: allowed }) },
    };
    let lookups = 0;
    let account;
    t.mock.method(globalThis, "fetch", async (url, options) => {
      assert.ok(!String(url).includes(valid));
      if (new URL(url).hostname === "www.googleapis.com") {
        return Response.json({ keys: await getKeys() }, { headers: { "cache-control": "max-age=60" } });
      }
      assert.equal(new URL(url).hostname, "identitytoolkit.googleapis.com");
      assert.equal(options.redirect, "error");
      assert.equal(JSON.parse(options.body).idToken, valid);
      lookups++;
      return Response.json({ users: [account] });
    });
    assert.equal(await authenticate(request, env, true), null);
    assert.equal(lookups, 0);
    allowed = true;
    for (const validSince of [null, "", String(now)]) {
      account = { localId: claims.sub, validSince };
      await assert.rejects(authenticate(request, env, true), /^Error: Authentication failed$/);
    }
    account.validSince = String(claims.auth_time);
    assert.equal(await authenticate(request, env, true), await opaque("dazz-off:example:user"));
    assert.equal(lookups, 4);
  });
});
