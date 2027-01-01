# Wait-time audit (source review)

> Owner approved Library search alone. Candidate 200 debounces typed queries for 150 ms, computes them off the main thread and keeps old results until replacement. Initial loads and source changes still rebuild immediately. Two cancellation tests passed locally. Measure on hardware before claiming a speedup. All other suggestions remain proposals.
>
> Principles live in [DESIGN.md §14](../DESIGN.md). This file maps the owner's 20-pattern wait checklist to real Dazz It! code.

## Recommended first (highest payoff, lowest risk)

### 1. Library search: stop rebuilding the whole list on every keystroke
- **Where:** [LibraryScreen.kt](../app/src/main/java/app/dazzit/player/ui/screens/LibraryScreen.kt) lines ~305–341 and again ~1018–1045 call `buildCategoryItems` ([StitchChrome.kt:137](../app/src/main/java/app/dazzit/player/ui/components/StitchChrome.kt)) inside `remember(..., searchQuery)`.
- **Why:** each typed letter re-filters, re-lowercases and re-sorts the whole library during composition on the main thread, at least twice (top level and inside the category content). With 5,000 tracks on a Surfans F20 Pro+ this is the most likely cause of typing lag. *Assumed from code; measure on hardware first.*
- **Proposal:** wait for a short pause in typing (about 150 ms), build results off the main thread, drop results from older queries, and keep the previous list visible meanwhile. Share one result between both call sites. Long term, search and sort belong in `rust-core` per `AGENTS.md`; this step keeps the current rules and output identical.
- **Protect:** same matching rules, sort order, A–Z rail letters, wheel focus and drill-down state. No Library layout change. Coordinate with the cloud lead, who owns the wheel Library theme.

### 2. Library scan: show the real count and a safe Stop
- **Where:** `LibraryScanner.scanSources` already reports `discoveredCount` and `processedCount` ([LibraryScanner.kt:44](../app/src/main/java/app/dazzit/player/hardware/LibraryScanner.kt), ~412). [DazzitLibraryScan.kt](../app/src/main/java/app/dazzit/player/ui/DazzitLibraryScan.kt) ~280 keeps only the text label, and [LibraryScreen.kt](../app/src/main/java/app/dazzit/player/ui/screens/LibraryScreen.kt) ~902 shows the indeterminate `QuestLoadingIndicator`.
- **Why:** the counts exist but the bar never fills, and TalkBack hears only "Scanning library". `scanJob` can already be cancelled internally, but there is no visible Stop.
- **Proposal:** a thin `HigProgressBar` fed by the real fraction once the total is known, with the same text. Add Stop only if a cancelled scan provably keeps the previous library index intact. No time estimate: scan speed varies too much by storage.
- **Protect:** silent background scans stay silent. Reduced motion and Deep Performance Mode keep the bar static. Both shells.

### 3. Playlist delete: say exactly what goes, or offer a real Undo
- **Where:** `LibraryDeletePlaylistSheet` ([LibraryPlaylistModals.kt:223](../app/src/main/java/app/dazzit/player/ui/screens/LibraryPlaylistModals.kt)) then `deletePlaylistImpl` ([DazzitQueueOps.kt:156](../app/src/main/java/app/dazzit/player/ui/DazzitQueueOps.kt)) → `PlaylistEdits.deletePlaylist`. Also `removeTrackFromPlaylist` ([PlaylistEdits.kt:97](../app/src/main/java/app/dazzit/player/ui/PlaylistEdits.kt)) with no undo.
- **Why:** deletion is local and could be restored, but it also clears the Speed Dial slot. The confirm sheet asks "Remove playlist only?" and also shows an unrelated *Filters & Saved Views* button inside a destructive prompt.
- **Proposal (pick one, owner decision):** (a) keep the confirm, remove the unrelated button, and name the playlist and track count; or (b) delete at once with an Undo in the existing status pill that restores the playlist, its order and its Speed Dial slot. Only (b) if every linked item restores.
- **Protect:** songs on disk are never touched. No account or cloud change.

## Full checklist

| Pattern | Status in Dazz It! | Evidence or reason |
| :--- | :--- | :--- |
| Optimistic reversible actions | Partial coverage for likes | `toggleTrackLiked` updates state first, saves after ([DazzitQueueOps.kt](../app/src/main/java/app/dazzit/player/ui/DazzitQueueOps.kt) ~150) |
| Private file upload on select | Not applicable | No uploads; zero automatic transfers |
| Undo for reversible deletes | Partly | Library Health keeps a saved Undo across restarts ([LibraryHealthSession.kt](../app/src/main/java/app/dazzit/player/ui/LibraryHealthSession.kt)); playlists have none → **#3** |
| Layout-matched skeletons | Partial coverage for artwork | `artworkLoadingShimmer` ([ArtworkShimmer.kt](../app/src/main/java/app/dazzit/player/ui/components/ArtworkShimmer.kt)) keeps the cover size, motion-gated |
| Account-isolated stale-while-refresh | Out of scope | Online and Mixed are excluded from this lane |
| Safe read-only prefetch | Partial coverage for audio | Next-track preload in `LocalAudioEngine` (protected; do not touch) |
| Quick press feedback, deduped saves | Partial coverage | `higPressable`; Up Next saves are de-duplicated and throttled ([DazzitStartupInit.kt](../app/src/main/java/app/dazzit/player/ui/DazzitStartupInit.kt) `keepUpNext`) |
| Streaming AI answers | Not applicable | No interactive AI answer stream in this flow |
| Real progress | Partly | Tag editor says "Saving N of M" in the button ([TagEditorSheet.kt](../app/src/main/java/app/dazzit/player/ui/components/TagEditorSheet.kt) ~207); scan bar is indeterminate → **#2** |
| Budget-aware prefetch | Out of scope | Network work |
| Artwork placeholder | Partial coverage | Missing art shows a note icon; Deep Performance freezes the sweep |
| Debounced search, late results rejected | Candidate 200 | → **#1** |
| Pending navigation | Not needed | No local navigation wait measured |
| List virtualization | Not audited in depth | Library themes are protected custom renderers; check keys only when touched |
| Lazy loading | Partial coverage for artwork | Coil `AsyncImage` ([StitchArtwork.kt](../app/src/main/java/app/dazzit/player/ui/components/StitchArtwork.kt)) |
| Meaningful ETA | Not recommended | Scan and tag speeds vary; counts are honest |
| Visible, cancellable background tasks | Partly | Library Health has Stop; downloads can be cancelled ([DownloadingQueueCard.kt](../app/src/main/java/app/dazzit/player/ui/components/DownloadingQueueCard.kt)); scan has none → **#2** |
| Reserved layouts | Partial coverage | Empty Library waits for the scan to end ([LibraryScreen.kt](../app/src/main/java/app/dazzit/player/ui/screens/LibraryScreen.kt) ~1075); startup waits for `isStartupReady` |
| Command palette | Not recommended | Settings search exists; a palette adds little on a wheel DAP |
| Reduced-motion transitions | Partial coverage | `QuestLoadingIndicator` and shimmer stop under reduced motion and Deep Performance Mode |

## Gaps for other P2.5 lanes
- Measure Library search typing on the Surfans F20 Pro+ with a large library before and after #1.
