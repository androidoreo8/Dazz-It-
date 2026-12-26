# Dazz It! upgrade plan

This is a backlog. The only implementation currently in scope is the quiz upgrade. Each row can be assigned independently. Start with the first three because their results inform device testing and release readiness.

## Wave 1 — Make Surfans reports reproducible

| Owner | Assignment | Evidence required |
| --- | --- | --- |
| Helium High A | Add an opt-in, local Mixxit transition log. Record candidate availability, decoder readiness, first mixed frame, quiet-tail decision, underruns, handoff and fallback reason. Exclude file names, URIs and audio. | Tests distinguish actual overlap, silent advance and ordinary track change. A bounded log clears on request and stops collecting when off. |
| Helium High B | Compare requested and actual Android media routes in the output sheet. Show when firmware exposes only one logical wired port. Avoid guessing jack sizes. | Simulate one port, two ports, removal and reconnection. On a Surfans, check both sockets during playback. Record when the physical socket cannot be confirmed. |
| Helium High C | Make the release workflow attach both APKs directly from CI before publication. Validate the updater against fixture releases missing one or both architectures. | A dry run checks exact filenames, version ordering, ABI, signing identity and downloadable assets. No publishing, local APK downloads or signing changes. |

The audio and routing agents should agree on any shared engine changes before editing. Keep the first pass observational. No new decoder, output backend or fidelity claims.

## Wave 2 — Reduce everyday friction

| Owner | Assignment | Evidence required |
| --- | --- | --- |
| Helium High A | Audit artwork lookup and cache invalidation for removable media. Test embedded art, sibling covers, MediaStore and a missing image that appears after rescan. | Fixtures cover identical album names across folders, card removal and remount. No full-library rescan on a single cover miss. |
| Helium High B | Explain the selected lyric source and add a per-track timing adjustment with reset. Keep the existing global offset separate. | Test live, studio and alternate cuts, seek, pause, restart and two tracks with the same name. An adjustment never changes another track. |
| Helium High C | Audit Performance Mode. Measure idle work, artwork memory and tab-switch frames before changing effects. | Compare the same library, route and device with effects on and off. No continuous decorative animation or blur in Performance Mode. Report device and build type with measurements. |

## Wave 3 — Verify interfaces and release quality

- Helium High A checks Daxx, Obby and Pixel with default, bright and dark palettes. Cover hidden status bars, long titles, large text, keyboard input and solid surfaces at 480×640 and a regular phone size.
- Helium High B isolates the six Windows Clippy failures. Use platform-specific compilation where appropriate and preserve Android behavior. Run the full repository check and Android build without broad lint suppressions.
- Helium High C checks interrupted scans, permission loss, and removable storage recovery. Keep playlists and favorites intact when storage is temporarily unavailable. Test reconnection before deleting any stale references.

## Integration

Assign one writer per file. Keep build and release coordination with one owner. Run focused tests first, then one integrated Android suite and debug build per wave. Record device-only unknowns in STATUS.md. Stop after a verified slice if the next change requires hardware or a product decision. Never publish as part of an audit.
