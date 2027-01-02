# Dazz It! Leaderboards Setup

Global leaderboards cover:
- **Dazz Wazzit!** (`minutes`, `streak`, `lossless %`)
- **A/B & ABX** (`abx_best_pct`, `abx_xp`)
- **dazu!** (`dazu_high_score`)
- **dazhu** (`dazhu_high_score`)

## 1. Cloudflare Workers + D1 Deploy
```bash
cd leaderboard-worker
npx wrangler d1 create dazzit-leaderboards
# Paste the returned database_id into leaderboard-worker/wrangler.toml
npx wrangler d1 execute dazzit-leaderboards --remote --file=schema.sql
npx wrangler deploy
```

`CloudflareLeaderboardClient` ships with a default endpoint URL and also allows overriding it via `CloudflareLeaderboardClient.setEndpointUrl(context, url)`. In v3.0.0, the Worker enforces a 2 KiB submission cap, strict key checks (`Object.hasOwn`), and an optional rate limit. Keep your own Worker URL private if self-hosting, and never send Firebase ID tokens to an editable leaderboard URL (online Dazz Off! uses its separate build-time `DAZZ_OFF_ORIGIN` variable — see [DAZZ-OFF-SETUP.md](DAZZ-OFF-SETUP.md)).

## 2. Offline / Serverless Fallback
- **`DAZZC1:`** — compact CSV + deflate for a **single QR code** (~80–100 friends).
- **`DAZZL1:`** — `.dazzl` file / pasteable text share (**up to 5,000 friends**).
- Both merge via order-independent CRDT `MAX` per handle in `LeaderboardPackCodec.kt`.
