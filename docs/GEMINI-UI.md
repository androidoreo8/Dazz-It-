# Dazz It UI handoff

Use the root app on PR #26, based on main 24abfbf. Keep Gemini's player, library and navigation. Rebase ongoing UI edits on this branch before integrating. The older PR #15 uses a different player and should not be overlaid on this branch.

## Fixed Squig studio contract

Restyle colors, surfaces, icons and typography only. Preserve the location, order, gestures and callbacks of these controls.

- The PEQ header opens Squig · GEQ. Back, Bypass and Apply stay at the top.
- Preserve Graphic EQ and the live switch, graph dragging, bottom-right reviewer credit and the model, scale, colors and sources row.
- Preserve target, Auto EQ and the advanced gear. Keep target import, saved copies and AIME attribution. Keep channel switching, long-press linking, band count, add, remove, sort, reset, filters and preamp.
- Keep graphic count, parametric return, scale, colors, sliders and tap-to-zero. The 1–64 band editor commits into the PEQ slot. The separate 10-band rack can stack with it.
- Preserve MainActivity.targetFiles registration, process-owned player and service transport. Do not create a second player on task reopen.

## Acceptance

Start two same-format local files. Swipe away only Dazz It from Recents. Verify continuous playback, notification controls, the track boundary and the same playhead on reopen. Stop should release USB. Repeat with a format change and check rate negotiation. Force-stop and OS process death are separate cases.
