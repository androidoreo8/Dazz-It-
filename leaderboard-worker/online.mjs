import { DurableObject } from "cloudflare:workers";
import { authenticate, opaque } from "./match-auth.mjs";
import { advance, alphabet, apply, openMatch, parseCommand, snapshot, wakeAt } from "./match.mjs";

function reply(status, data = {}) {
  return Response.json(data, { status, headers: { "Cache-Control": "no-store" } });
}

function randomCode() {
  return Array.from(crypto.getRandomValues(new Uint8Array(8)), b => alphabet[b % alphabet.length]).join("");
}

function send(env, uid, msg) {
  const rooms = env.MATCHES;
  // Only this internal request crosses the object boundary. No external headers or claims.
  return rooms.get(rooms.idFromName(msg.code)).fetch("https://room.internal/", {
    method: "POST", body: JSON.stringify({ uid, msg }),
  });
}

async function find(env, uid) {
  const skill = await env.DB.prepare("SELECT score FROM match_skill WHERE player = ?").bind(uid).first();
  const score = skill?.score ?? 100;
  const band = score < 75 ? 0 : score < 200 ? 1 : 2;
  // At most one advertised seat per band. A simultaneous creator losing the
  // unique insert retries as a joiner. Only the room can actually grant a seat.
  for (let i = 0; i < 3; i++) {
    const slot = await env.DB.prepare("SELECT code FROM match_queue WHERE band = ?").bind(band).first();
    if (slot) {
      const result = await send(env, uid, { action: "join", code: slot.code, band });
      if (result.status !== 410) return result;
      await unlist(env, band, slot.code);
    } else {
      const result = await send(env, uid, { action: "create", code: randomCode(), band });
      if (result.status !== 409) return result;
    }
  }
  return reply(503);
}

function unlist(env, band, code) {
  return env.DB.prepare("DELETE FROM match_queue WHERE band = ? AND code = ?").bind(band, code).run();
}

export async function online(request, env) {
  if (!env.FIREBASE_PROJECT_ID || !env.FIREBASE_API_KEY) return reply(404);
  if (request.method !== "POST" || new URL(request.url).search ||
      request.headers.get("content-type") !== "application/json" ||
      request.headers.has("content-encoding") || !request.body) return reply(400);
  try {
    const key = await opaque("edge:" + request.headers.get("CF-Connecting-IP"));
    if (!(await env.MATCH_RATE.limit({ key })).success) return reply(429);
    const reader = request.body.getReader();
    let body = "";
    for (;;) {
      const { value, done } = await reader.read();
      if (done) break;
      if (body.length + value.length > 256 || value.some(b => b > 127)) {
        await reader.cancel();
        return reply(400);
      }
      body += String.fromCharCode(...value);
    }
    const msg = parseCommand(body);
    if (!msg) return reply(400);
    const entering = !msg.room;
    if (entering && !(await env.MATCH_ENTRY.limit({ key })).success) return reply(429);
    let uid;
    try {
      uid = await authenticate(request, env, entering);
    } catch {
      return reply(401);
    }
    if (!uid) return reply(429);
    if (msg.action === "find") return await find(env, uid);
    if (msg.action === "create") msg.code = randomCode();
    if (entering) msg.band = null; // Private invites cannot enter the random pool.
    return await send(env, uid, msg);
  } catch {
    return reply(503);
  }
}

export class MatchRoom extends DurableObject {
  async fetch(request) {
    const { uid, msg } = await request.json();
    return this.ctx.blockConcurrencyWhile(async () => {
      const storage = this.ctx.storage;
      const game = await storage.get("game");
      const now = Date.now();
      if (msg.action === "create") {
        if (game) return reply(409);
        const fresh = openMatch(msg.code, msg.band, uid, now);
        await this.save(fresh);
        if (msg.band !== null) {
          const insert = await this.env.DB.prepare(
            "INSERT OR IGNORE INTO match_queue (band, code) VALUES (?, ?)"
          ).bind(msg.band, msg.code).run();
          if (!insert.meta.changes) {
            await storage.deleteAll();
            await storage.deleteAlarm();
            return reply(409);
          }
        }
        return reply(200, snapshot(fresh, uid, now));
      }
      if (!game) return reply(410);
      const ended = game.state === "closed" || game.state === "finished";
      if (!advance(game, now)) {
        await this.remove(game);
        return reply(410);
      }
      if (msg.action === "join" && game.band === msg.band) {
        if (game.band !== null && game.state !== "waiting") return reply(410);
        // Recover a lost find or private join response and renew the same seat.
        const retry = game.band !== null
          ? uid === game.players[0].uid
          : game.state === "active" && uid === game.players[1].uid;
        if (retry) Object.assign(msg, { action: "status", room: game.room });
      }
      if (!apply(game, uid, msg, now)) return reply(409);
      if (!ended) await this.save(game);
      return reply(200, snapshot(game, uid, now));
    });
  }

  async alarm() {
    await this.ctx.blockConcurrencyWhile(async () => {
      const game = await this.ctx.storage.get("game");
      if (!game) return;
      try {
        if (advance(game, Date.now())) await this.save(game);
        else await this.remove(game);
      } catch {
        await this.ctx.storage.setAlarm(Date.now() + 30_000);
      }
    });
  }

  async remove(game) {
    if (game.band !== null && !game.unlisted) {
      // A stale slot is also pruned by find(). Never retain expired rooms during a D1 outage.
      try { await unlist(this.env, game.band, game.code); } catch {}
    }
    await this.ctx.storage.deleteAll();
    await this.ctx.storage.deleteAlarm();
  }

  async save(game) {
    const storage = this.ctx.storage;
    const wake = wakeAt(game);
    if (await storage.getAlarm() !== wake) await storage.setAlarm(wake);
    await storage.put("game", game);
    if (game.band === null || game.state === "waiting") return;
    if (game.unlisted && (game.state !== "finished" || game.rated)) return;
    try {
      if (!game.unlisted) {
        await unlist(this.env, game.band, game.code);
        game.unlisted = true;
      }
      if (game.state === "finished" && !game.rated) {
        // A retry is harmless. Older rooms cannot replace a newer skill estimate.
        const sql = `INSERT INTO match_skill (player, score, finished) VALUES (?, ?, ?)
          ON CONFLICT(player) DO UPDATE SET score = excluded.score, finished = excluded.finished
          WHERE excluded.finished > match_skill.finished`;
        await this.env.DB.batch(game.players.map(p =>
          this.env.DB.prepare(sql).bind(p.uid, p.score, game.deadline - 60_000)));
        game.rated = true;
      }
    } catch {
      // The move is already committed. Retry bookkeeping without hiding a seat or result.
      const retry = Date.now() + 10_000;
      if (game.state !== "closed" && retry < wake) await storage.setAlarm(retry);
      return;
    }
    await storage.put("game", game);
  }
}
