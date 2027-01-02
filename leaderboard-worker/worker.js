/**
 * Dazz It! Serverless Global Leaderboard Worker (Cloudflare Workers + D1 SQLite).
 * Covers: Dazz Wazzit! (minutes, streak, lossless %), A/B & ABX (abx_best_pct, abx_xp),
 * dazu! (dazu_high_score), and dazhu (dazhu_high_score).
 *
 * Deploy (free tier: 100k req/day, 5M reads/day, 5 GB D1):
 *   1. npx wrangler d1 create dazzit-leaderboards
 *   2. Put the returned database_id into wrangler.toml
 *   3. npx wrangler d1 execute dazzit-leaderboards --remote --file=schema.sql
 *   4. npx wrangler deploy
 */
import { online } from "./online.mjs";
import { opaque } from "./match-auth.mjs";
export { MatchRoom } from "./online.mjs";

const MAX_SUBMIT_BYTES = 2048;

const METRIC_COLUMNS = {
  minutes: "total_minutes",
  streak: "streak_days",
  lossless: "lossless_pct",
  abx: "abx_best_pct",
  abx_xp: "abx_xp",
  dazu: "dazu_high_score",
  dazhu: "dazhu_high_score",
};

function json(data, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Access-Control-Allow-Origin": "*",
      ...extraHeaders,
    },
  });
}

function clampInt(v, min, max) {
  const n = Math.floor(Number(v) || 0);
  return Math.max(min, Math.min(max, n));
}

async function readLimitedJson(request, maxBytes) {
  const declared = Number(request.headers.get("content-length"));
  if (Number.isFinite(declared) && declared > maxBytes) {
    return { error: "Payload too large", status: 413 };
  }
  if (!request.body) {
    return { error: "Invalid JSON", status: 400 };
  }
  const reader = request.body.getReader();
  const chunks = [];
  let total = 0;
  try {
    for (;;) {
      const { value, done } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > maxBytes) {
        await reader.cancel();
        return { error: "Payload too large", status: 413 };
      }
      chunks.push(value);
    }
  } catch {
    return { error: "Invalid JSON", status: 400 };
  }
  const bytes = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    bytes.set(chunk, offset);
    offset += chunk.byteLength;
  }
  try {
    return { body: JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(bytes)) };
  } catch {
    return { error: "Invalid JSON", status: 400 };
  }
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === "/match") return online(request, env);
    if (request.method === "OPTIONS") {
      return new Response(null, {
        status: 204,
        headers: {
          "Access-Control-Allow-Origin": "*",
          "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
          "Access-Control-Allow-Headers": "Content-Type",
        },
      });
    }

    // GET /board?metric=abx&limit=100
    if (request.method === "GET" && url.pathname === "/board") {
      const metricKey = (url.searchParams.get("metric") || "minutes").toLowerCase();
      const orderCol = Object.hasOwn(METRIC_COLUMNS, metricKey)
        ? METRIC_COLUMNS[metricKey]
        : METRIC_COLUMNS.minutes;
      const limit = clampInt(url.searchParams.get("limit") || 100, 1, 200);

      const { results } = await env.DB.prepare(
        `SELECT handle, total_minutes, streak_days, lossless_pct, abx_best_pct, abx_xp, dazu_high_score, dazhu_high_score, updated_at
         FROM leaderboard_entries
         ORDER BY ${orderCol} DESC, updated_at ASC
         LIMIT ?`
      ).bind(limit).all();

      return json({ metric: metricKey, count: results.length, entries: results }, 200, {
        "Cache-Control": "public, max-age=30, s-maxage=30",
      });
    }

    // POST /submit
    if (request.method === "POST" && url.pathname === "/submit") {
      if (env?.MATCH_RATE?.limit) {
        const clientIp = request.headers.get("CF-Connecting-IP") || "";
        const key = await opaque("submit:" + clientIp);
        if (!(await env.MATCH_RATE.limit({ key })).success) {
          return json({ error: "Too many requests" }, 429);
        }
      }

      const parsed = await readLimitedJson(request, MAX_SUBMIT_BYTES);
      if (parsed.error) {
        return json({ error: parsed.error }, parsed.status);
      }
      const body = parsed.body;
      if (!body || typeof body !== "object" || Array.isArray(body)) {
        return json({ error: "Invalid JSON" }, 400);
      }

      const deviceId = String(body.deviceId || "").trim().slice(0, 64);
      const handle = String(body.handle || "").trim().slice(0, 20) || "Listener";
      if (deviceId.length < 8) {
        return json({ error: "Missing or invalid deviceId" }, 400);
      }

      const totalMinutes = clampInt(body.totalMinutes, 0, 5_000_000);
      const streakDays = clampInt(body.streakDays, 0, 3_650);
      const losslessPct = clampInt(body.losslessPct, 0, 100);
      const abxBestPct = clampInt(body.abxBestPct, 0, 100);
      const abxXp = clampInt(body.abxXp, 0, 10_000_000);
      const dazuHighScore = clampInt(body.dazuHighScore, 0, 100_000_000);
      const dazhuHighScore = clampInt(body.dazhuHighScore, 0, 100_000_000);
      const now = Date.now();

      // Monotonic upsert (keeps personal bests so stale devices never overwrite higher scores)
      await env.DB.prepare(
        `INSERT INTO leaderboard_entries (
          device_id, handle, total_minutes, streak_days, lossless_pct,
          abx_best_pct, abx_xp, dazu_high_score, dazhu_high_score, updated_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT(device_id) DO UPDATE SET
          handle = excluded.handle,
          total_minutes = MAX(total_minutes, excluded.total_minutes),
          streak_days = MAX(streak_days, excluded.streak_days),
          lossless_pct = MAX(lossless_pct, excluded.lossless_pct),
          abx_best_pct = MAX(abx_best_pct, excluded.abx_best_pct),
          abx_xp = MAX(abx_xp, excluded.abx_xp),
          dazu_high_score = MAX(dazu_high_score, excluded.dazu_high_score),
          dazhu_high_score = MAX(dazhu_high_score, excluded.dazhu_high_score),
          updated_at = excluded.updated_at`
      ).bind(
        deviceId,
        handle,
        totalMinutes,
        streakDays,
        losslessPct,
        abxBestPct,
        abxXp,
        dazuHighScore,
        dazhuHighScore,
        now,
      ).run();

      return json({ ok: true, updatedAt: now });
    }

    return json({ error: "Not found" }, 404);
  },
};
