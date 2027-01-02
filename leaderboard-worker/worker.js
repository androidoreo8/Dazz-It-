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

const CANONICAL_VERSION = "dazzit-lb-v1";
const DEVICE_ID_RE = /^[A-Za-z0-9._-]{8,64}$/;
const MAX_SUBMIT_BYTES = 2048;
const MAX_CLOCK_SKEW_MS = 5 * 60 * 1000;
const TIME_JUMP_SLACK_MINUTES = 5;
const ECDSA_P256 = { name: "ECDSA", namedCurve: "P-256" };
const ECDSA_SIGN = { name: "ECDSA", hash: "SHA-256" };
const encoder = new TextEncoder();

const METRIC_SPECS = [
  ["totalMinutes", 0, 5_000_000],
  ["streakDays", 0, 3_650],
  ["losslessPct", 0, 100],
  ["abxBestPct", 0, 100],
  ["abxXp", 0, 10_000_000],
  ["dazuHighScore", 0, 100_000_000],
  ["dazhuHighScore", 0, 100_000_000],
];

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

export function normalizeHandle(raw) {
  return String(raw ?? "").replace(/[\u0000-\u001f\u007f]+/g, " ").trim().slice(0, 20) || "Listener";
}

export function canonicalSubmitPayload(deviceId, timestamp, fields) {
  return [
    CANONICAL_VERSION,
    deviceId,
    String(timestamp),
    normalizeHandle(fields.handle),
    String(fields.totalMinutes),
    String(fields.streakDays),
    String(fields.losslessPct),
    String(fields.abxBestPct),
    String(fields.abxXp),
    String(fields.dazuHighScore),
    String(fields.dazhuHighScore),
  ].join("\n");
}

function decodeStrictBase64(value, minBytes, maxBytes) {
  if (typeof value !== "string" || value.length === 0 || value.length > Math.ceil(maxBytes / 3) * 4) {
    return null;
  }
  if (!/^[A-Za-z0-9+/]+={0,2}$/.test(value) || value.length % 4 !== 0) return null;
  let raw;
  try {
    raw = atob(value);
  } catch {
    return null;
  }
  if (raw.length < minBytes || raw.length > maxBytes || btoa(raw) !== value) return null;
  const out = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i++) out[i] = raw.charCodeAt(i);
  return out;
}

async function verifySubmissionSignature(publicKeyB64, signatureB64, payload) {
  const spkiBytes = decodeStrictBase64(publicKeyB64, 50, 128);
  const sigBytes = decodeStrictBase64(signatureB64, 64, 64);
  if (!spkiBytes || !sigBytes) return { ok: false, status: 400, error: "Invalid signing fields" };
  let key;
  try {
    key = await crypto.subtle.importKey("spki", spkiBytes, ECDSA_P256, false, ["verify"]);
  } catch {
    return { ok: false, status: 400, error: "Invalid public key" };
  }
  const valid = await crypto.subtle.verify(ECDSA_SIGN, key, sigBytes, encoder.encode(payload));
  return valid ? { ok: true } : { ok: false, status: 401, error: "Invalid signature" };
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

      const now = Date.now();
      const isSigned =
        body.publicKey !== undefined ||
        body.timestamp !== undefined ||
        body.signature !== undefined;

      if (!isSigned) {
        const deviceId = String(body.deviceId || "").trim().slice(0, 64);
        const handle = normalizeHandle(body.handle);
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

        // Older app builds may create entries or update unclaimed rows only.
        const result = await env.DB.prepare(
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
            updated_at = excluded.updated_at
          WHERE leaderboard_entries.public_key IS NULL`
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

        if (!result.meta?.changes) {
          return json({ error: "Signed submission required for this entry" }, 403);
        }
        return json({ ok: true, updatedAt: now });
      }

      if (typeof body.deviceId !== "string" || !DEVICE_ID_RE.test(body.deviceId)) {
        return json({ error: "Missing or invalid deviceId" }, 400);
      }
      if (typeof body.handle !== "string") {
        return json({ error: "Invalid handle" }, 400);
      }
      if (typeof body.timestamp !== "number" || !Number.isSafeInteger(body.timestamp) || body.timestamp <= 0) {
        return json({ error: "Invalid timestamp" }, 400);
      }
      if (Math.abs(now - body.timestamp) > MAX_CLOCK_SKEW_MS) {
        return json({ error: "Stale or invalid timestamp" }, 400);
      }
      for (const [key, min, max] of METRIC_SPECS) {
        const value = body[key];
        if (typeof value !== "number" || !Number.isSafeInteger(value) || value < min || value > max) {
          return json({ error: "Invalid metric value" }, 400);
        }
      }

      const deviceId = body.deviceId;
      const handle = normalizeHandle(body.handle);
      const timestamp = body.timestamp;
      const fields = {
        handle,
        totalMinutes: body.totalMinutes,
        streakDays: body.streakDays,
        losslessPct: body.losslessPct,
        abxBestPct: body.abxBestPct,
        abxXp: body.abxXp,
        dazuHighScore: body.dazuHighScore,
        dazhuHighScore: body.dazhuHighScore,
      };
      const payload = canonicalSubmitPayload(deviceId, timestamp, fields);
      const verified = await verifySubmissionSignature(body.publicKey, body.signature, payload);
      if (!verified.ok) {
        return json({ error: verified.error }, verified.status);
      }

      const publicKey = body.publicKey;
      const { results } = await env.DB.prepare(
        `SELECT public_key, last_sig_ts, total_minutes, updated_at
         FROM leaderboard_entries
         WHERE device_id = ?`
      ).bind(deviceId).all();
      const existing = results[0] || null;

      if (!existing || existing.public_key === null) {
        const claim = await env.DB.prepare(
          `INSERT INTO leaderboard_entries (
            device_id, handle, total_minutes, streak_days, lossless_pct,
            abx_best_pct, abx_xp, dazu_high_score, dazhu_high_score, updated_at,
            public_key, last_sig_ts
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          ON CONFLICT(device_id) DO UPDATE SET
            handle = excluded.handle,
            total_minutes = MAX(total_minutes, excluded.total_minutes),
            streak_days = MAX(streak_days, excluded.streak_days),
            lossless_pct = MAX(lossless_pct, excluded.lossless_pct),
            abx_best_pct = MAX(abx_best_pct, excluded.abx_best_pct),
            abx_xp = MAX(abx_xp, excluded.abx_xp),
            dazu_high_score = MAX(dazu_high_score, excluded.dazu_high_score),
            dazhu_high_score = MAX(dazhu_high_score, excluded.dazhu_high_score),
            updated_at = excluded.updated_at,
            public_key = excluded.public_key,
            last_sig_ts = excluded.last_sig_ts
          WHERE leaderboard_entries.public_key IS NULL`
        ).bind(
          deviceId,
          handle,
          fields.totalMinutes,
          fields.streakDays,
          fields.losslessPct,
          fields.abxBestPct,
          fields.abxXp,
          fields.dazuHighScore,
          fields.dazhuHighScore,
          now,
          publicKey,
          timestamp,
        ).run();

        if (!claim.meta?.changes) {
          return json({ error: "Entry key mismatch" }, 403);
        }
        return json({ ok: true, updatedAt: now });
      }

      if (existing.public_key !== publicKey) {
        return json({ error: "Entry key mismatch" }, 403);
      }
      if (existing.last_sig_ts !== null && timestamp <= existing.last_sig_ts) {
        return json({ error: "Timestamp already used" }, 409);
      }
      const elapsedMs = Math.max(0, now - existing.updated_at);
      const maxDeltaMinutes = Math.ceil(elapsedMs / 60_000) + TIME_JUMP_SLACK_MINUTES;
      if (fields.totalMinutes > existing.total_minutes + maxDeltaMinutes) {
        return json({ error: "Listening time jump exceeds elapsed window" }, 422);
      }

      const updated = await env.DB.prepare(
        `UPDATE leaderboard_entries SET
          handle = ?,
          total_minutes = MAX(total_minutes, ?),
          streak_days = MAX(streak_days, ?),
          lossless_pct = MAX(lossless_pct, ?),
          abx_best_pct = MAX(abx_best_pct, ?),
          abx_xp = MAX(abx_xp, ?),
          dazu_high_score = MAX(dazu_high_score, ?),
          dazhu_high_score = MAX(dazhu_high_score, ?),
          updated_at = ?,
          last_sig_ts = ?
        WHERE device_id = ?
          AND public_key = ?
          AND (last_sig_ts IS NULL OR last_sig_ts < ?)
          AND ? <= total_minutes + ?`
      ).bind(
        handle,
        fields.totalMinutes,
        fields.streakDays,
        fields.losslessPct,
        fields.abxBestPct,
        fields.abxXp,
        fields.dazuHighScore,
        fields.dazhuHighScore,
        now,
        timestamp,
        deviceId,
        publicKey,
        timestamp,
        fields.totalMinutes,
        maxDeltaMinutes,
      ).run();

      if (!updated.meta?.changes) {
        return json({ error: "Submission rejected" }, 409);
      }
      return json({ ok: true, updatedAt: now });
    }

    return json({ error: "Not found" }, 404);
  },
};
