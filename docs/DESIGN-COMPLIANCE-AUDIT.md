# Dazz It! design audit at 81e8e44

Partial compliance. The code matches nightly.8 (ff6507c). The latest documentation adds stricter glass requirements. This is a static review of 195 Kotlin files under the UI directory with targeted call-site checks and the prior Obby emulator observations. Counts are search leads, not defect totals. Paths below are relative to app/src/main/java/app/dazzit/player/ui.

## Follow-up implementation

- Shared menus and buttons, shelf actions and recap controls now reserve more touch space. The AB comparison animation respects reduced motion. Weak chips skip mesh blur.
- Live Liquid Glass uses a 14 dp lens, 4 dp dispersion band, directional light and drag response. Popup depth observes changes outside composition and captures the backdrop only while active. Pixel now shares the optional battery light.
- MixxIt! moved to Audio and Output. The transition pill distinguishes analysis, buffering, native-rate skips and actual mixing. Seek bars show the outgoing cue.
- Device acceptance remains open. Compare Pipeline and Output frame times on the same device and theme, check shader rendering against bright and dark art, and verify touch and wheel focus on a small DAP. No measured speedup is claimed.

## Original findings at 81e8e44

1. **Measure popup jank before adding more effects.** The handoff reports 15–30 fps. MainActivity.kt applies focusBehind and popupSource, HigSheet.kt:40–52 samples the parent window, and HigLiquidGlass.kt:730–790 blurs and refracts a second layer. These passes have different purposes. Measure opening Pipeline, Output and a nested menu with frame timing and GPU traces before attributing the slowdown. Compare warm and cold openings, with and without glass. Preserve background defocus and sharp text.
2. **Make every menu item reachable.** hig/HigMenu.kt:127–149 uses a clipped, non-scrolling column. screens/PlayerUiStudioScreen.kt:2595 lists all 23 player actions and screens/PlayerControlOptions.kt:411 adds None. Even at 44 dp each, 23 rows need 1,012 dp. Bound the menu to available space and scroll its contents. Follow screens/EarmaginationScreen.kt:407 for the existing scroll pattern. Verify Settings and Speed & Pitch can be reached by touch and wheel in portrait and landscape.
3. **Reserve adequate space for controls.** DESIGN §2 requires 44 dp. Examples include the scan-folder removal icon (18 dp, screens/SettingsDialogs.kt:589–597), Artist pin (28 dp, components/StanShelfRow.kt:141–147), playlist arrows (40 dp, screens/LibraryScreen.kt:2086–2105), fade and startup choices (42/40 dp, screens/SettingsScreen.kt:3333 and 3900), and recap choices (36/38 dp, screens/DazzWazzItScreen.kt:785 and 1119). hig/HigButton.kt:34–36,91–99 reserves only 28/34 dp for small/medium, including A/B guesses. Compose may expand hits outside bounds. Verify actual semantics bounds and adjacent hit conflicts before changing visual size.
4. **Honor reduced motion consistently.** components/AbCompareResultsCard.kt:130–160 runs a perpetual seesaw at 67% accuracy without checking motion or deep performance. Render static hands when disabled. components/AmbientMeshBackdrop.kt:135–137 applies a 34/44 dp blur without a local weak-device guard. Verify caller policy on a DAP before assigning a performance cost.
5. **Close the new §12 glass gap.** hig/HigLiquidGlass.kt implements real edge sampling on live plates, a 10 dp quadratic bevel, fixed white tint and static rim. The new spec requests 14 dp smooth falloff, red/blue separation in the outer 4 dp, directional velocity lighting, inner shadow, adaptive contrast and drag deformation. Modifier-only surfaces still lack refraction. Android 12 retains blur and saturation. Deep performance uses a solid fallback. Verify the new lightweight path with bright covers, dark artwork and reduced motion. Keep the stronger spring limited to the named interactions.
6. **Align shell behavior and styling.** components/StitchChrome.kt:1772 returns to PixelTaskbar before battery handling. Pixel lacks the optional charge light. Daxx and Obby share it. Check intended scope before changing Pixel. Settings alone contains 31 numeric RoundedCornerShape calls, including screens/SettingsScreen.kt:1735–1866. Prioritize common controls over protected player layouts. Direct Material typography use alone does not prove a font mismatch.

## What already works

The shared badge stack follows fidelity, codec, then points and play count (components/AudioCodecBadge.kt:419–460). HigMotion springs snap on reduced motion or deep performance. The shared switch reserves an interactive minimum. The previous build passed 485 Android tests and 153 Rust tests. Obby Home, Settings, feed menu, Pipeline and Output were inspected on a 4 GB API 37 emulator.

## Still unverified

Test Daxx and Pixel, populated Library, large text, light themes, tablet, the 480×640 DAP and wheel controls. Check partial-charge cutoff visually. No hardware frame timings or accessibility bounds were collected in this pass. Preserve the handoff order of MixxIt!, popup performance and glass, then lockscreen.
