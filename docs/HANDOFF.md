# Handoff: port IRON HORIZON to Kotlin Multiplatform ("AndPort")

## Your task right now: the plan only
Write `PLAN.md` in this folder: a step-by-step plan to rebuild IRON HORIZON as a Kotlin Multiplatform
game for **Android, iOS and Desktop (JVM)**. Do **not** write project code or run a Gradle scaffold yet.
When the plan is ready, tell the user in plain language what you propose and what you need them to decide.
The user is the author of the original game. Use they/them if you refer to them.

The plan should cover at least:
1. Module layout (shared `commonMain` game core vs. platform shells) and the Gradle/KMP setup.
2. How each part of the C++ game maps to Kotlin (table below is a starting point).
3. Rendering choice (see "Rendering"), with a recommendation.
4. Input on each platform, including a **new touch control scheme** for phones (the original has no
   real touch controls: touch only means "fire").
5. Audio on each platform.
6. Persistence (high score), RNG, the fixed-timestep/`dt` loop.
7. How you will test that the port behaves like the original (determinism, autopilot, screenshots).
8. Milestones with a check at each one (e.g. M1: desktop window shows the 3D world from a fixed camera,
   compared with the reference screenshot; M2: player drives; ...).
9. Risks and open questions for the user.

## The game (reference implementation)
Source, read all of it before planning (about 2,400 lines of C++):

```
/Users/oriol/Documents/development/hardware/rbt-studio/examples/iron_horizon/
  main.cpp  1220 lines  states, world gen, waves, player, shells, effects, sound synthesis, HUD, title
  ai.cpp     585 lines  movement/collision helpers + enemy squad AI + the autopilot
  gfx.cpp    362 lines  software 3D renderer (z-buffer, flat shaded tris, depth-tested lines, meshes)
  gfx.h      105 lines  renderer API, V3/Mat3 math, RGB565 colour helpers, Mesh struct
  game.h     108 lines  shared state structs and constants
  e32.json             {"name":"iron_horizon","board":"uno-q"}
```
`ai.cpp` and `main.cpp` have **uncommitted changes** in the rbt-studio repo (the latest difficulty
tuning: the user said "the difficulty is too high already in the beginning"). The working-tree version is
the one to port. **Do not edit anything in rbt-studio**; it is read-only reference for you.

IRON HORIZON is the user's own original game (committed as "Add IRON HORIZON 3D tank game for the
UNO Q", 6d9f22e). Keep the port faithful to *it*: its name, meshes, colours and rules. Do not pull in
art, names or assets from other commercial tank games.

### What it is
A first-person, vector-style 3D tank battle. You drive a tank on a circular plain (radius 330 units)
with pyramids, blocks and obelisks, ringed by 40 boundary pylons, under a panorama of mountains (one is a
volcano spitting lava), with stars. Waves of enemies attack as a squad.

- **Enemies** (`g_kind` in ai.cpp): HAMMER heavy tank (1000 pts), STINGER fast raider (2000 pts),
  SEEKER guided missile that weaves in and explodes near you (1500 pts).
- **Squad AI** (header comment of ai.cpp explains it): a director every 1.2 s picks an ANCHOR (nearest,
  fights head on) and FLANKERS; per-enemy states ENGAGE / FLANK / EVADE / COVER / UNSTICK; turret turns
  separately from the hull with lead targeting; holds fire without line of sight or when a friend is in
  the way. Difficulty comes from `skill_for_wave(w)` (reaction, aim error, turret rate, reload, dodge
  and cover chances; flanking from wave 3; full strength at wave 10).
- **Waves:** `start_wave`: `2 + w + w/2` enemies, `w/3 + 1` at once (max 4). Wave clear bonus 500 x wave.
- **Player:** armor 100, regenerates 6/s after 3 s without hits; max 2 own shells in flight; reload 0.75 s;
  shell speed 150 (enemy 95), range 260. Bonus tank every 25,000 points (max 6 lives). Death: cracked
  screen overlay, respawn after 3.2 s with the field cleared.
- **States:** TITLE (attract mode: the autopilot plays a demo, restarts every 60 s), PLAY, PAUSE, GAMEOVER.
- **HUD** (`draw_hud`, `draw_radar`, `draw_heading`, `draw_reticle`): score, wave, hi-score, lives icons,
  armor bar, GUN READY / LOADING, radar with a sweep and blips (ping sound), compass heading tape,
  reticle that locks on, messages (WAVE n, WAVE CLEARED, BONUS TANK, MOVEMENT BLOCKED, READY), red
  border warning.
- **Render styles** (SELECT cycles): 0 PHOSPHOR, 1 VECTOR (classic wireframe), 2 SOLID.
- **Camera:** at tank (x, 2.3 + bob, z), FOV 64, pitch kick on recoil, shake on hits/explosions.
- **Effects:** up to 360 sparks, 48 tumbling debris meshes (tanks break into turret/barrel/tracks),
  10 shock rings, screen flash.

### Controls in the original
d-pad / left stick: up/down = throttle, left/right = turn (stick dead zone 60 of +-512).
A or B = fire. SELECT = render style. START (or MENU) = start / pause. Touch anywhere = fire / start.
Keyboard (browser emulator): arrows, Z/X fire, Shift = style, Enter = start.

### Runtime contract it was written against (the "e32" HAL)
`/Users/oriol/Documents/development/hardware/rbt-studio/hal/include/e32.h`. The game implements
`app_init()` and `app_frame(uint32_t dt_ms)`; `dt` is clamped to 0.05 s (and fixed at 1/60 in the
autoplay test build). Screen is 480x320 logical (UNO Q profile). What it uses, and the Kotlin idea:

| e32 call | Used for | KMP replacement idea |
|---|---|---|
| `e32_blit` of an RGB565 framebuffer | whole 3D view, once per frame | IntArray ARGB framebuffer -> ImageBitmap / Bitmap, scaled to the window |
| `e32_draw_text/line/rect/circle/pixel` | HUD over the 3D view | draw into the same framebuffer (port the e32 5x7 font from `hal/common/`) or Compose Canvas overlay |
| `e32_buttons`, `e32_buttons_pressed`, `e32_axis`, `e32_touch` | input | an `InputState` filled per platform (keys, gamepad, touch overlay) |
| `e32_play_samples(pcm u8, len, 22050)`, `e32_tone`, `e32_audio_busy` | 3 synthesized PCM sounds + beeps | common synth code -> PCM; AudioTrack (Android), AVAudioEngine (iOS), javax.sound (Desktop) |
| `e32_file_read/write("hiscore")` | high score (default 10000) | multiplatform-settings or expect/actual small file |
| `e32_random`, `e32_random_seed` | xorshift RNG | same xorshift in Kotlin so seeded runs match |
| `e32_log` | test logs (kills, waves, accuracy, frame cpu) | a logger; keep the same lines for comparing runs |
| `e32_micros` | profiling | `TimeSource.Monotonic` |

Build flags in the C++: `IH_AUTOPLAY` (start straight into a game driven by `autopilot()`, fixed dt,
restarts after game over), `IH_SHOWCASE` (fixed scene with one of each enemy and an explosion, for
screenshots, value = render mode), `IH_SEED` (fixed RNG seed), `IH_DUMB_AI` (AI baseline). Keep these
as debug options in the port: they are how you test it.

### Rendering
`gfx.cpp` is a CPU software rasterizer: 1/z depth buffer, filled flat-shaded convex polygons, 3D lines
depth-tested against faces (hidden-line vector look, with glow and fog flags), fog from 80 to 320,
one directional light. It needs about 900 KB (480x320 colour + float z). Options to weigh:
- **Port the rasterizer to Kotlin as-is** into an IntArray, upload as a bitmap each frame. Pixel-identical
  look, simplest to verify against the original, same code on all 3 targets. Check the CPU cost on
  Kotlin/Native (iOS) and on a mid-range Android phone; 480x320 is small, so it should be fine.
- **GPU** (Compose Canvas drawPath/drawLine, or a real 3D API). Sharper at high resolution but the
  hidden-line removal and fog must be redone, and it will not match the original exactly.
Give a recommendation. Note the original is 3:2 landscape; plan letterboxing / safe areas on phones.

### See the reference running
rbt-studio is a web IDE with an emulator of the e32 HAL (`/Users/oriol/Documents/development/hardware/rbt-studio/README.md`):
`cd /Users/oriol/Documents/development/hardware/rbt-studio && npm run dev`, then open
http://127.0.0.1:5178 and pick `iron_horizon`. A native SDL build for macOS:
`node hal/linux/build_app.mjs --project examples/iron_horizon --board uno-q --build-dir /tmp/ih`
(needs SDL2; check the README for flags such as the autoplay/showcase defines). Use these for
reference screenshots and logs to compare the port against. Ask the user before starting long-running
servers in their terminals.

## Machine and tools (checked 2026-12-05)
- macOS (Apple Silicon), Xcode 26.2, Android SDK at `~/Library/Android/sdk` (adb in platform-tools),
  `gradle` from Homebrew, `android` CLI at /usr/local/bin. No standalone `kotlin` compiler (Gradle brings it).
- Default `java` is **OpenJDK 25**. Check that the Kotlin/AGP versions you pick support it, or plan a
  JDK 17/21 toolchain via Gradle toolchains.
- There is a KorGE folder at `~/Documents/development/korge` (Kotlin game engine samples). You may
  consider KorGE vs. Compose Multiplatform + own renderer, but justify it.
- Other Android projects of the user live in `~/Documents/development/projectes/`.

## Where things go
- This project: `/Users/oriol/Documents/development/projectes/IronHorizonKMP/` (empty except this file).
  Put the plan in `PLAN.md`. Initialise git only when implementation starts and the user agrees.
- You run in herdr tab "AndPort" (workspace "hardware").

## Working style the user expects
- Plan first, then wait for their OK before building.
- Short, plain answers; say what you verified and what you did not.
- When blocked on a decision that is theirs, ask once and stop.
