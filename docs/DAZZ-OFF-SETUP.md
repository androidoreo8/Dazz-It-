# Turn on online Dazz Off!

In v3.0.0, online Dazz Off! support is built into the app and Cloudflare Worker, but the online button starts hidden unless `DAZZ_OFF_ORIGIN` is configured at build time. Local practice and shared rules always work. Online Dazz Off! between two phones has **not** been checked by us on real hardware for v3.0.0.

## What players get

Both players see the same song clue and four titles. The game includes 20 original clues about familiar songs so even two empty libraries can play. No music, song addresses, library lists or fingerprints go to the server. These are reading rounds. The listening game stays local.

There are five rounds. Each ends when both players answer or 15 seconds pass. A correct answer earns 25 times the current streak. A miss resets it. The server checks the time and the first answer from each player. It sends both scores at the end. A person who knows the clues can still look up answers, so keep this a friendly game.

## 1. Prepare sign-in

Use the same Firebase project as Widdit. If Widdit already signs in on the signed build, skip to step 4 below.

1. In GitHub, open **Actions → CI**, open a successful build with the permanent signing key, then **Build APK → Show Android OAuth fingerprint**. Copy the SHA1 value.
2. In the [Firebase console](https://console.firebase.google.com/), open the project. Under **Project settings → General → Your apps**, select or add the Android app `app.dazzit.player`. Add the fingerprint and save. Under **Authentication → Sign-in method**, enable Google, choose the support email and save.
3. Download the updated `google-services.json` into Downloads. In Windows PowerShell, run the line below. It copies the file in the format GitHub needs. In the repository open **Settings → Secrets and variables → Actions → Secrets**. Add or update `GOOGLE_SERVICES_JSON_BASE64`, paste and save. Clear your clipboard. Keep this file out of Git. [Firebase sign-in instructions](https://firebase.google.com/docs/auth/android/google-signin).

   ```powershell
   Set-Clipboard -Value ([Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\Downloads\google-services.json")))
   ```

4. Find **Project ID** under **Project settings → General**. Keep it handy. In [Google Cloud credentials](https://console.cloud.google.com/apis/credentials), choose that same project. Create a separate API key for the server. Under **API restrictions**, choose **Restrict key**, select only **Identity Toolkit API** and save. Leave application restrictions at **None** for this server key. Keep it private. No service account file is needed. [Firebase API keys](https://firebase.google.com/docs/projects/api-keys).

## 2. Prepare the server

Use the Cloudflare account that owns the leaderboard. These commands update the same Worker that serves the existing leaderboard. Check the account, Worker name and database before proceeding. If the live Worker has changes missing from this checkout, stop and bring those changes in first.

1. Install the current [Node.js LTS](https://nodejs.org/). Open the project folder in Windows Explorer, right-click and choose **Open in Terminal**. In PowerShell run these lines, one at a time. Approve the Wrangler download and Cloudflare sign-in when prompted.

   ```powershell
   Set-Location leaderboard-worker
   npx.cmd wrangler@latest login
   npx.cmd wrangler@latest whoami
   npx.cmd wrangler@latest d1 list
   ```

2. Look for `dazzit-leaderboards`. Only if this is a new setup and the database is missing, run `npx.cmd wrangler@latest d1 create dazzit-leaderboards`. Open `wrangler.toml` in this folder. Check that `database_id` matches the ID shown by Cloudflare. Replace the quoted ID locally if needed. Keep the binding named `DB`. The two rate limits use namespace numbers 8201 and 8202. Change them to unused numbers if those are already taken on your account.
3. Run these commands. The first adds missing tables and indexes. The second publishes the Worker. Save the HTTPS address it prints. For each of the last two commands, paste the value only when prompted. First use the project ID, then the new server API key. Keep request logging off.

   ```powershell
   npx.cmd wrangler@latest d1 execute dazzit-leaderboards --remote --file=schema.sql
   npx.cmd wrangler@latest deploy
   npx.cmd wrangler@latest secret put FIREBASE_PROJECT_ID
   npx.cmd wrangler@latest secret put FIREBASE_API_KEY
   ```

Cloudflare [includes SQLite Durable Objects on Workers Free](https://developers.cloudflare.com/durable-objects/platform/pricing/). One object runs each room, with [alarms](https://developers.cloudflare.com/durable-objects/api/alarms/) for timeouts and cleanup. D1 holds the random queue and each player's latest completed random score, finish time and opaque ID. Private games never update skill. The free quotas are shared with other uses on your account. Frequent checks during play count toward them. If exhausted, games can fail until the limits reset. [D1 commands](https://developers.cloudflare.com/workers/wrangler/commands/d1/) and [rate limits](https://developers.cloudflare.com/workers/runtime-apis/bindings/rate-limit/).

## 3. Show the button in a new build

1. Under **Settings → Secrets and variables → Actions → Variables**, add `DAZZ_OFF_ORIGIN`. Paste only the address from your own deployment, for example `https://dazzit-leaderboards.YOUR-SUBDOMAIN.workers.dev`. Leave off paths and query text. This address receives Firebase ID tokens. Never use someone else's Worker or the editable leaderboard setting.
2. In **Actions → CI → Run workflow**, choose the branch with these changes and run it. Wait for all checks including Dazz Off and Kotlin tests. Install the resulting APK on two phones. Pull requests build without the Firebase secret, so use a trusted branch build for this check.
3. To hide online play again, remove the variable and build again. To stop already installed copies from starting or polling games, remove the Worker's `FIREBASE_API_KEY` secret in Cloudflare. The public leaderboard stays separate.

## 4. Check two phones

- Before setup, open **Home → account menu** (or the mode menu when signed out) **→ Dazz Me! → Dazz Off!**. Practice should work and there should be no online button.
- After setup, open the **Output & Widdit** sheet (**Widdit → Cloud Sync**) to sign in with different accounts. No listening room is needed. Go back to Dazz Off! and choose **Play online**.
- On one phone choose **Invite a friend**. On the other enter the eight characters and tap **Join** within two minutes. Check for identical clues, try tapping twice, let one round expire and compare both final scores.
- On two fresh accounts choose **Find a player**. Later attempts pair within three groups based on the last random score, under 75, 75 to 199, and 200 or higher. New players start in the middle.
- Turn off data and Wi-Fi for five seconds, then restore them. The game should catch up. Try **Leave** and a separate outage longer than 20 seconds. An unfinished game should close without a score. Results disappear from room storage after one minute. Process death loses the local session.
- If sign-in fails, compare the project ID, key restrictions, signing fingerprint and app package. The Worker [verifies Firebase tokens](https://firebase.google.com/docs/auth/admin/verify-id-tokens) on every call and [checks revocation](https://firebase.google.com/docs/reference/rest/auth#section-get-account-info) on entry. Never send tokens or sign-in details in a bug report.
