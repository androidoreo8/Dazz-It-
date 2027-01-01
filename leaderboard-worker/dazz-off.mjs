// Offline protocol model only. No route in worker.js. One authoritative instance
// per room is required: production must serialize transitions in durable storage.
// Never accept an identity, answer key, round tier or score in a client message.
const points = [25, 20, 15, 12, 9, 7, 5, 3, 2];
const rounds = 5;
const inviteMs = 120_000;
const gameMs = 900_000;

function requireValid(condition) {
  if (!condition) throw new Error("Match request rejected");
}

// Strict V1 JSON wire shape. Reject unknown fields, non-canonical JSON (including
// duplicate keys), and oversized bodies. Credentials travel separately.
export function command(room, action, turn, choice) {
  const message = { v: 1, room, action };
  if (action === "answer") {
    requireValid(Number.isInteger(turn) && turn >= 0 && turn < rounds);
    requireValid(Number.isInteger(choice) && choice >= 0 && choice <= 3);
    Object.assign(message, { turn, choice });
  } else {
    requireValid(["preview", "accept", "cancel", "status", "result"].includes(action));
    requireValid(turn === undefined && choice === undefined);
  }
  return JSON.stringify(message);
}

// Trusted server dependencies only. verifyIdToken must verify Firebase signature,
// issuer, project audience, expiry and revocation. No default or deviceId fallback.
// Invitee is resolved by the server from the host's explicit selection. A room ID
// is just a routing handle, never a bearer credential or a self-verifying QR.
export async function createRoom({ verifyIdToken, now, hostCredential, invitee, approved, mode, deck }) {
  requireValid(approved === true && ["intro", "hook"].includes(mode));
  requireValid(typeof invitee === "string" && invitee.length > 0 && invitee.length <= 128);
  requireValid(Array.isArray(deck) && deck.length === rounds);
  // One agreed tier per round for both sides. No client timing or media fields.
  const key = Array.from(deck, ({ tier, correct }) => {
    requireValid(Number.isInteger(tier) && tier >= 0 && tier < points.length);
    requireValid(Number.isInteger(correct) && correct >= 0 && correct <= 3);
    return { tier, correct };
  });

  async function authenticate(credential) {
    requireValid(typeof credential === "string" && credential.length > 0 && credential.length <= 8192);
    const claims = await verifyIdToken(credential);
    requireValid(claims?.firebase?.sign_in_provider === "google.com");
    requireValid(typeof claims.uid === "string" && claims.uid.length > 0 && claims.uid.length <= 128);
    return claims.uid;
  }

  const host = await authenticate(hostCredential);
  requireValid(host !== invitee);
  const room = crypto.randomUUID();
  let last = now();
  requireValid(Number.isSafeInteger(last) && last >= 0);
  let expires = last + inviteMs;
  let state = "invited";
  let reviewed = false;
  let turn = 0;
  const players = [host, invitee].map(() => ({ choice: null, score: 0, streak: 0 }));

  function close() {
    state = "closed";
    players.forEach(p => { p.choice = null; });
  }

  // No awaits between the final authority/expiry check and commit. In particular,
  // cancellation or disconnect during token verification cannot revive a room.
  async function receive(credential, body) {
    requireValid(typeof body === "string" && body.length <= 256);
    const msg = JSON.parse(body);
    requireValid(msg?.room === room && command(room, msg.action, msg.turn, msg.choice) === body);
    // A delayed credential check cannot authorize an action sent before its
    // prerequisite. Keep the admission decision private until authentication.
    const admitted = msg.action === "accept" ? state === "invited" && reviewed
      : msg.action === "answer" ? state === "active" && msg.turn === turn
      : msg.action === "result" ? state === "finished"
      : true;
    const uid = await authenticate(credential);
    requireValid(uid === host || uid === invitee);
    const time = now();
    if (!Number.isSafeInteger(time) || time < last || time >= expires) close();
    requireValid(admitted && state !== "closed");
    last = time;
    if (msg.action === "status") {
      return { state, turn, expires };
    }
    if (msg.action === "result") {
      requireValid(state === "finished");
      return { v: 1, room, mode, scores: players.map(p => p.score) };
    }
    requireValid(state !== "finished");
    if (msg.action === "cancel") {
      close();
      return { state };
    }
    if (state === "invited") {
      requireValid(uid === invitee);
      if (msg.action === "preview") {
        reviewed = true;
        return { state, mode, rounds, expires, tiers: key.map(k => k.tier) };
      }
      requireValid(reviewed && msg.action === "accept");
      state = "active";
      expires = time + gameMs;
      return { state, turn };
    }
    requireValid(msg.action === "answer" && msg.turn === turn);
    const player = players[uid === host ? 0 : 1];
    requireValid(player.choice === null);
    player.choice = msg.choice;
    if (players.every(p => p.choice !== null)) {
      const { correct, tier } = key[turn];
      for (const p of players) {
        p.streak = p.choice === correct ? p.streak + 1 : 0;
        p.score += points[tier] * p.streak;
        p.choice = null;
      }
      if (++turn === rounds) state = "finished";
    }
    return { state, turn };
  }

  // Only the server's authenticated connection owner may signal disconnect.
  function disconnect(uid) {
    requireValid(uid === host || uid === invitee);
    if (state !== "finished") close();
  }
  return Object.freeze({ room, receive, disconnect });
}
