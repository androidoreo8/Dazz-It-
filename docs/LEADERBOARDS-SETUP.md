# Dazz It! Leaderboards Setup

Global leaderboards cover:
- **Dazz Wazzit!** (`minutes`, `streak`, `lossless %`)
- **A/B & ABX** (`abx_best_pct`, `abx_xp`)
- **dazu!** (`dazu_high_score`)
- **dazhu** (`dazhu_high_score`)

## 1. Cloudflare Workers + D1 Deploy
For a **brand-new empty database**:
```bash
cd leaderboard-worker
npx wrangler d1 create dazzit-leaderboards
# Paste the returned database_id into leaderboard-worker/wrangler.toml
npx wrangler d1 execute dazzit-leaderboards --remote --file=schema.sql
npx wrangler deploy
```

For an **existing live database** (run in this exact order; do not run `migrations/0001_leaderboard_keys.sql` on a brand-new database created with the updated `schema.sql`):
1. Confirm `database_id` in `leaderboard-worker/wrangler.toml` matches `dazzit-leaderboards`, and check the live Worker has no unmerged changes.
2. Run the additive D1 migration once (safe while the current Worker is still serving; both new columns are nullable):
   ```bash
   cd leaderboard-worker
   npx wrangler d1 execute dazzit-leaderboards --remote --file=migrations/0001_leaderboard_keys.sql
   ```
3. Deploy the updated Worker:
   ```bash
   npx wrangler deploy
   ```
4. Publish `firestore.rules` to the named Firestore database (`ai-studio-android-dazzit-734d7ebb-92f0-48f9-bd1e-ca9a5a375cac` in `firebase.json`), from the repo root:
   ```bash
   npx firebase-tools deploy --only firestore:rules
   ```
   (Or paste `firestore.rules` into Firebase Console -> Firestore Database -> select `ai-studio-android-dazzit-734d7ebb-92f0-48f9-bd1e-ca9a5a375cac` -> Rules -> Publish. `firebase.json` configures the local Firestore emulator on port `8085` if you want to validate rules locally first.)
5. Ship the updated Android app. Upgrading installs keep their existing `deviceId` and register their Android Keystore P-256 public key on their first signed submit. Earlier app versions continue updating unclaimed rows only.

Then copy your deployed `https://dazzit-leaderboards.<your-subdomain>.workers.dev` URL into `CloudflareLeaderboardClient.setEndpointUrl(context, url)` (or a future Settings field).
`CloudflareLeaderboardClient` ships with a default endpoint URL and also allows overriding it via `CloudflareLeaderboardClient.setEndpointUrl(context, url)`. In v3.0.0, the Worker enforces a 2 KiB submission cap, strict key checks (`Object.hasOwn`), and an optional rate limit. Keep your own Worker URL private if self-hosting, and never send Firebase ID tokens to an editable leaderboard URL (online Dazz Off! uses its separate build-time `DAZZ_OFF_ORIGIN` variable — see [DAZZ-OFF-SETUP.md](DAZZ-OFF-SETUP.md)).

## 2. Offline / Serverless Fallback
- **`DAZZC1:`** — compact CSV + deflate for a **single QR code** (~80–100 friends).
- **`DAZZL1:`** — `.dazzl` file / pasteable text share (**up to 5,000 friends**).
- Both merge via order-independent CRDT `MAX` per handle in `LeaderboardPackCodec.kt`.
