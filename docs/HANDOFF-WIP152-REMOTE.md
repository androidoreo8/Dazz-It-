# Remote Bandage Handoff — `wip/152`

Written while the owner's desktop tunnel was offline so returning agents can see exactly what changed after the last desktop CI push (`7b03aa7`).

## Baseline
- **Last desktop push on `wip/152`:** `7b03aa7` ("Merge widget polish into build 152")
- **Failed CI run on `7b03aa7`:** `52446524371` (failed compiling `WidgetRenderer.kt:204`)

## Changes made in this remote session
1. **`1ab9ac0` — `app/src/main/java/app/dazzit/player/widget/WidgetRenderer.kt:204`**
   - Changed `widgetShape(size.width, size.height)` → `widgetShape(wide.toInt(), high.toInt())`
   - Reason: `widgetShape(widthDp: Int, heightDp: Int)` expects dp `Int`s, not pixel `Float`s.
   - CI run `52450776648` then passed Rust checks and compiled both APKs, failing only 1/845 unit tests (`WidgetLayoutRulesTest.ellipsizeTextAlwaysFitsMeasuredWidth`).
2. **`f7d10e4` — `app/src/test/java/app/dazzit/player/widget/WidgetLayoutRulesTest.kt:132`**
   - Changed `val emoji = "\uD83C\uDFB5\uD83C\uDFB5\uD83C\uDFB5"` (3 emoji, width `30f`) → 4 emoji (width `40f`)
   - Reason: width `30f` already fit in `maxWidth = 30f`, so `ellipsizeText` correctly returned all 3 emoji without truncating. With 4 emoji, it truncates to 2 emoji + `…` (`30f`), matching the assertion on line 134.
   - Triggered CI run `52454696227` on `f7d10e4`.

## Release note
- `v1.0.17-nightly.1` was published as a pre-release titled **`v1.0.17-nightly.1 Alpha`** (tag unchanged for SemVer updater sorting).
- Plan: once CI run `52454696227` passes, replace the attached 151 APKs on `v1.0.17-nightly.1` with the 152 APKs from `52454696227`.

## When desktop agents return
- Compare your latest local `wip/152` against `f7d10e4` (plus this doc commit).
- Only two lines of code/test changed (`WidgetRenderer.kt:204` and `WidgetLayoutRulesTest.kt:132`).
