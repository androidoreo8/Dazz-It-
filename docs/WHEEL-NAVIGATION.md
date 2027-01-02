# Wheel navigation (Surfans F20 Pro+)

Shipped in v3.0.0 (**not yet checked on a real scroll-wheel player** for v3.0.0). Also available as a **Wheel** style inside **Settings → Library → Library UI Studio** (Default library).

Screen: 480×640 px at density 200 = 384×512 dp. Weak chip. Foreground key events only:
no accessibility service, Shizuku, key injection or new permission.

## What the keys send
| Control | Key codes | Notes |
|---|---|---|
| Wheel | Volume Up/Down (SurFi preset) or D-pad Up/Down | One fresh press per detent, in bursts. No hold. |
| Volume buttons | Volume Up/Down | Same codes as a volume-key wheel, so they cannot be told apart then. |
| Previous / Next | Media previous/next (also D-pad left/right) | |
| Play | Play/pause | |
| Back | Back | |
| Center (if any) | D-pad center, Enter, Camera | |

Not confirmed on the player. If the wheel turns out to send D-pad keys, the first turn is
remembered and the volume keys become plain volume again in the wheel layout.

## Mapping (wheel layout, Nav mode)
| Press | Short | Hold |
|---|---|---|
| Wheel | Move focus; faster turns move further; very fast in a long A-Z list jumps by letter | |
| Play | Select / open. In the player: play/pause until the wheel has moved focus | Item actions menu |
| Back | Back | Now Playing; again: wheel root |
| Previous / Next | Previous / next song. Grabbed slider: big step. Letter picker: delete / space | Back 10 s / Ahead 10 s |
| Center | Select | Quick menu |

- Media mode and the classic layout keep the old F20 mapping (`resolveAction`).
- Media mode: wheel is volume, hold Play returns to Nav. Nav to Media: item menu or hold Center.
- A button given its own action in DAP controls keeps that action; its hold stays as above.

## Layout on or off
**DAP controls → Wheel layout**: Auto / On / Off. Auto = F20 navigation enabled and a portrait screen
no wider than 420 dp and no taller than 600 dp. The root menu also has **Leave wheel layout**.

## Screen map
- Root list: Now Playing, Music, Albums, Artists, Genres, Playlists, Liked, Saved, Folders, Search,
  Queue, Shuffle all, Home & streaming, Full library, EQ & sound, Output, DAC It!, Recap, Settings,
  Apps, Buttons, Leave wheel layout.
- Category > group > tracks. Queue. Search (letter picker, results, online search).
- Item actions and Details are lists too.
- Home, full library, Settings, EQ, DAC It!, Recap, studios: the normal screens, moved through
  with the same keys.
- Player: the chosen Now Playing design, unchanged.

## Focus rules
1. Exactly one row is highlighted (theme accent). One wheel step moves it one row.
2. Lists stop at both ends; no wrap.
3. Each page keeps its own row and scroll. Back returns to them.
4. After a reload or sort the highlight follows the same item; if it is gone, the same position.
5. A wheel step only changes the index and scroll. No animation; old key events are dropped.
6. Other screens use Compose focus with the accent/white ring. Sliders and reorder handles:
   select to grab, wheel to change, select or Back to let go.

## Still needs touch
Web sign-in pages; Android's own windows (folder and file pickers, permission and install prompts),
where an in-app wheel mapping cannot reach; EQ graph, mixer and deck drag gestures; games.

## What reuses what
- Keys: `dap/DapControls`, `DapNavigation` (mapping), `DapWindow` (focus on ordinary screens).
- Pure rules: `dap/WheelLogic` (acceleration, focus restore, scroll, letter picker, layout rule).
- Layout: `ui/wheel/WheelShell`. Look: theme colours and accent, `NavigationGlass` (surface
  finish), the shell's own backdrop (Daxx wallpaper held still, Obby grey, Pixel window).
- Data: `buildCategoryItems`, the same grouping and sorting the library uses.
- Text fields anywhere: `ui/wheel/WheelTextDialog` writes through the field's own text action.
