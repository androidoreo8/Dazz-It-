# Dazz It! Leaderboards Setup Note (Sidecar)

Quick morning checklist for enabling **global leaderboards** across:
- **Dazz Wazzit!** (`minutes`, `streak`, `lossless %`)
- **A/B & ABX** (`abx_best_pct`, `abx_xp`)
- **dazu!** (`dazu_high_score`)
- **dazhu** (`dazhu_high_score`)

## 1. Free Cloudflare Workers + D1 Deploy (4 commands)
```bash
cd leaderboard-worker
npx wrangler d1 create dazzit-leaderboards
# Paste the returned database_id into leaderboard-worker/wrangler.toml
npx wrangler d1 execute dazzit-leaderboards --remote --file=schema.sql
npx wrangler deploy
```

Then copy your deployed `https://dazzit-leaderboards.<your-subdomain>.workers.dev` URL into `CloudflareLeaderboardClient.setEndpointUrl(context, url)` (or a future Settings field).

## 2. Offline / Serverless Fallback (Already Ready)
- **`DAZZC1:`** — compact CSV + deflate for a **single QR code** (~80–100 friends).
- **`DAZZL1:`** — `.dazzl` file / pasteable text share (**up to 5,000 friends**).
- Both merge via order-independent CRDT `MAX` per handle in `LeaderboardPackCodec.kt`.
