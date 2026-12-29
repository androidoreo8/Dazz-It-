# Dazz It! App Trailer — Production Crew & Colab Handoff

> **Status:** Ready-to-use crew playbook and Colab handoff contract for **t3**.
> This file does **not** connect to your live Colab server yet — the remote session that wrote it had no access to your offline PC or t3's existing Helium Colab config. Once your desktop is back online, fill in the **Colab Server Config** section below from the setup Helium already used twice so every model shares the same endpoint.

---

## 1. Recommended Model-to-Role Crew

| Role | Recommended Model | Reasoning Level | Backup | Responsibility & Deliverable |
|---|---|---|---|---|
| **Director** *(creative)* | **Gemini Neon** | **High** *(bump to Extra at final cut lock)* | Claude Opus 5.6 (`High`) | Owns overall creative vision, pacing, shot taste, and final cut sign-off. Keeps a clean context — never reads raw render logs. |
| **Orchestrator / Producer** *(logistics)* | **Claude Sonnet 5.6** | **Medium** *(High only for re-planning or conflict resolution)* | Gemini Helium (`High`) | Routes tasks across models, tracks phase gates and blockers, enforces `locks/gpu.lock`, verifies deliverables exist, and escalates only real decisions to the Director. |
| **Script, Hook & Copy Lead** | **Claude Opus 5.6** | **High** | Claude Opus 5.5 (`High`) | Writes the 45–60 s story arc, sharp opening hook, and short on-screen title cards. Enforces plain, audiophile-honest copy (no hype claims). |
| **Director of Photography (DOP)** | **Claude Opus 5.5** *(or 5.6)* | **Extra** *(taste-heavy camera work)* | GPT-6.3 Astra (`High`) | Designs camera angles, lenses, parallax moves, depth of field, deck hero framing (cassette, vinyl, CD, open reel, Dazzle), and match-cuts. |
| **Art Director — Lighting, Color & Look-Dev** | **GPT-6.3 Astra** | **High** | Claude Opus 5.5 (`High`) | Locks the dark obsidian OLED palette, glass/rim-light references, color-grade/LUT spec, typography scale, and visual unity across `Daxx`, `Obby`, and `Pixel`. |
| **Storyboard & Beat-Sheet Lead** | **GPT-6.3 Astra** | **High** | Gemini Neon (`Medium`) | Converts script + music BPM/markers into a frame-accurate shot sheet (timecode, duration, visual source, transition, SFX cue, backup shot). |
| **Motion Graphics & Kinetic-Type Lead** | **Claude Sonnet 5.6** | **High** | GPT-6.3 Astra (`High`) | Builds animated title cards, UI callout overlays, mask wipes, and compositing scripts (e.g., Remotion / Blender / Python / FFmpeg). |
| **Colab GPU Operator & Pipeline Lead** *(Master Workhorse)* | **Claude Sonnet 5.6** | **High** | Gemini Helium (`High`) | Owns the shared Colab bridge, render/upscale/encoding scripts, single-GPU job queue, retries, dependency pins, and versioned outputs. |
| **Sound Designer & Edit-Sync Lead** | **Claude Sonnet 5.6** | **Medium** *(High for dense multi-stem mixes)* | Claude Opus 5.6 (`Medium`) | Cuts strictly to the music track's transients/phrases, places subtle deck SFX (reel click, switch snap, tonearm drop), and balances final loudness. |
| **Asset, Capture & Proxy Workhorse(s)** | **Gemini Helium** | **Medium** *(High for tricky emulator scripts or source extraction)* | — *(run 2–4 parallel)* | Runs an emulator on the latest repo build, captures **new** screenshots and video recordings, pulls exact repo assets/source specs (colors, icons, springs, layouts), builds animatic proxies and contact sheets, and logs file manifests. |
| **Continuity, Brand & Fidelity QA** | **GPT-6.3 Astra** | **Extra** *(catches subtle frame & claim bugs)* | Claude Opus 5.5 (`High`) | Reviews contact sheets and draft cuts for aspect/crop bugs, unreadable text, mismatched color, awkward cuts, and **fidelity truth** violations. |
| **Mastering & Multi-Format Export** | **Gemini Helium** | **Low** *(Medium only to debug encode failures)* | Claude Sonnet 5.6 (`Low`) | Runs final verified FFmpeg exports (`16:9` 4K/1080p60, `9:16` Shorts/Reels, compressed loop, thumbnail frames, captions, SHA-256 manifest). |

### Why this split works
- **Neon (`High`)** stays focused on high-level direction and decisions instead of burning context on render logs.
- **Opus 5.5 / 5.6 (`High`–`Extra`)** handles taste-heavy storytelling, camera language, and restraint (knowing what to cut).
- **Astra 6.3 (`High`–`Extra`)** shines on structured specs, beat-sheet math, visual look-dev consistency, and ruthless QA.
- **Sonnet 5.6 (`Medium`–`High`)** is the reliable builder/integrator for motion code, sound-synced edits, and the Colab pipeline.
- **Helium (`Low`–`Medium`)** scales out fast, repetitive work (captures, proxies, contact sheets, multi-format encodes) without bottlenecking the creative leads.
- **Reasoning budget rule:** Use `Extra` only where one missed detail hurts the whole trailer (DOP and final QA). Use `Low`/`Medium` for deterministic FFmpeg, asset, and proxy tasks — bump up one step only if a job retries twice.

---

## 2. Production Pipeline (5 Gates)

1. **Pre-Production** — Neon approves brief → Opus writes script & copy → Astra locks beat sheet + look-dev palette/lighting spec.
2. **Animatic (no heavy GPU yet)** — Helium builds low-res storyboard proxy timed to the music track → Opus (DOP) & Neon approve pacing and cuts.
3. **Hero Renders & Captures** — Helium captures clean app clips; Sonnet (Pipeline) runs approved hero/3D/upscale jobs one at a time on Colab → logs output manifest.
4. **Assembly, Motion & Sound** — Sonnet integrates overlays, motion graphics, sound design, and color grade → produces draft master (`v1`, `v2`, …).
5. **QA & Mastering** — Astra runs frame/brand/fidelity QA → Neon signs off → Helium renders all final delivery formats + checksums.

---

## 3. Shared Colab Server Contract (Fill In on t3)

Paste the details from the Colab server that **Helium** already configured and ran twice on t3:

- **Server / tool name in t3:** `<fill in: MCP server name, CLI wrapper, or script path>`
- **Endpoint / tunnel URL:** `<read from env var $COLAB_SERVER_URL — never commit live URLs>`
- **Auth secret:** `<read from env var $COLAB_SERVER_TOKEN — never commit tokens>`
- **Shared workspace root:** `<fill in: e.g. G:/My Drive/DazzIt-Trailer or local synced dir>`

### Ground rules so multiple models don't collide
1. **Single GPU queue:** Only the **Colab GPU Operator (Sonnet 5.6)** submits heavy GPU jobs by default, or every caller checks/acquires `locks/gpu.lock` before starting a job.
2. **One folder per phase (never overwrite approved takes):**
   ```text
   trailer/
     00_brief/        # creative brief, references, palette, music license
     01_script/       # copy, title cards, beat sheet (CSV/JSON/MD)
     02_captures/     # raw app clips & screenshots (never modified in place)
     03_proxies/      # low-res animatic & contact sheets
     04_colab_jobs/   # job specs (JSON), render scripts, logs, checksums
     05_hero_renders/ # approved Colab outputs (v001, v002…)
     06_audio/        # music track, SFX stems, mixed master
     07_edits/        # draft cuts + QA notes per version
     08_masters/      # final 16:9, 9:16, loop, thumbnails, captions, SHA256SUMS
     locks/           # gpu.lock (PID/agent/start time/job id)
   ```
3. **Every Colab job writes a small JSON receipt** (`job_id`, `agent`, `model`, `input_files`, `command`, `output_files`, `duration_s`, `status`, `error`).
4. **Always test at 10% scale first** (low res / short clip / 1–3 frames) before committing a full render.
5. **Fallback:** If Colab disconnects or hits runtime limits, save completed chunks immediately in `05_hero_renders/` and mark resumable frames in `04_colab_jobs/`.

---

## 4. Non-Negotiable Dazz It! Brand, Real-Asset & Truth Rules

- **Use real app elements — never fake mockups:**
  - **Run an emulator with the latest repo build** (e.g., current `wip/152` or release APK) to inspect live behavior and transitions.
  - **Capture new, high-resolution screenshots and smooth video recordings** directly from the emulator (and hardware later if available) — clean status bar, crisp dark theme, no test junk or personal info.
  - **Reference actual repo assets and source code** (exact Compose colors, spacing, icons, `DazzitMotion` spring curves, shaders, deck layouts, widget renderers, and strings) so any motion graphics, overlays, or 3D/Colab hero renders match the real app pixel-for-pixel and feel-for-feel.
  - **Do not rely on stale or placeholder screenshots** from older builds or unrelated mockups.
- **Fidelity honesty:** Never show `"Bit-Perfect"` on YouTube Music, mixed, resampled, wireless/Bluetooth, or unverified clips. Show it only on authentic lossless local / verified direct-USB shots.
- **Real product identity:** Keep the dark OLED audiophile look and real decks (`Cassette`, `Open Reel`, `Vinyl`, `CD`, `Dazzle`, widgets, lyrics, shells). Do not invent features not shipped in the app.
- **Clean-room & audio licensing:** Only use original assets, genuine app captures, and licensed/royalty-free music and SFX (no proprietary app footage, fonts, or copyrighted tracks without rights).
- **Legible on small screens:** Check every title card and shot on a simulated phone viewport (`9:16` and small `16:9`) before approving.

---

## 5. Short Role Brief Template (Copy-Paste for t3)

```text
Role: <Role from table above>
Model: <Assigned model>
Reasoning level: <Low | Medium | High | Extra>
Input folder: trailer/<phase_in>/
Output folder: trailer/<phase_out>/
Done when: <exact deliverable + resolution/duration/format>
Constraints: Follow docs/TRAILER-PRODUCTION-CREW.md. Never overwrite approved takes.
Real assets: Run an emulator on the latest repo build for NEW screenshots/video, and reference real repo assets/source code (colors, motion springs, shaders, icons, layouts).
If using Colab: acquire locks/gpu.lock, test at proxy scale first, write job JSON receipt.
Report back to: Director (Gemini Neon High) with file paths, duration, and open blockers.
```
