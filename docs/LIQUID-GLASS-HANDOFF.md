# Liquid Glass Handoff (v1.0.13-nightly.4)

This document keeps the Liquid Glass implementation clean and easy for Astra 6.3 (or any follow-up pass) to upgrade.

## Single Source of Truth

- **`app/src/main/java/app/dazzit/player/ui/hig/HigLiquidGlass.kt`**
  - `LiquidGlassStyle` (`NavPill`, `MiniPlayer`, `Overlay`) defines blur radius, light/dark tint alphas, diagonal specular rim alphas, and inner sheen intensity.
  - `Modifier.higLiquidGlass(style, shape, hazeState?, tintOverride?, glintBoost?)` applies:
    1. Frosted `Haze` backdrop blur via `LocalHigHazeState` (or explicit `hazeState`).
    2. Vertical + radial inner luminance sheen simulating light pooling inside a curved lens.
    3. Diagonal Fresnel specular rim hairline (top-left bright → bottom-right soft).
  - `LiquidGlassAgsl` (API 33+ `@RequiresApi(TIRAMISU)`) holds the standalone SDF rounded-box Snell refraction + RGB dispersion shader (`SHADER_SRC`, `createShader()`), ready to wire in without rewriting the callers.

## Wired Across Both Shells

- **`Obby` (`app/src/main/java/app/dazzit/player/ui/components/ObbyShellChrome.kt`):**
  - Floating bottom nav pill (`LiquidGlassStyle.NavPill`)
  - First-launch shell picker dialog (`LiquidGlassStyle.Overlay`)
  - Miniplayer bar when `PlayerBarTheme.MATCH_SHELL` (`LiquidGlassStyle.MiniPlayer`)
- **`Daxx` (`app/src/main/java/app/dazzit/player/ui/components/StitchChrome.kt`):**
  - `StitchMiniplayerCard` (`LiquidGlassStyle.MiniPlayer`)
  - `StitchPrimaryNavBar` (`LiquidGlassStyle.NavPill`)

## Safety & Performance Gates

- Respects `LocalDeepPerformanceMode.current` (drops Haze blur & inner sheen cleanly).
- Respects `LowEndChipsetProfile.detect(ctx).disableHeavyBlur` (low-end DAP / Surfans safe fallback to translucent tint + hairline rim).

## Upgrade Path for Astra 6.3

1. **API 33+ Real-Time Refraction:** Chain `LiquidGlassAgsl.createShader()` with `RenderEffect.createRuntimeShaderEffect(..., "inputShader")` inside `Modifier.higLiquidGlass` behind a feature flag / chipset benchmark check.
2. **Dynamic `glintBoost`:** Pass live press/drag progress (`0f..1f`) into `glintBoost` on floating nav pills and miniplayer scrub gestures.
3. **Gyroscope / Scroll Specular Tilt:** Rotate the rim `Brush.linearGradient` light vector subtly on scroll velocity or optional device tilt sensor.
4. **Backdrop Luminance Adaptation:** Sample average backdrop luminance from `HazeState` or artwork accent cache to modulate `darkTintAlpha` / `lightTintAlpha` dynamically.
5. **Visual & Frame-Pacing Benchmarks:** Measure release-build `dumpsys gfxinfo` on physical phone + Surfans DAP before enabling `LiquidGlassAgsl` by default.
