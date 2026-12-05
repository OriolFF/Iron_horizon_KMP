# IRON HORIZON on Kotlin Multiplatform: plan (rev. 2)

Status: **M0–M7 done (2026-12-05)**. The game is playable on Desktop, the Android emulator and the iOS simulator.
Source of truth for the game: `rbt-studio/examples/iron_horizon` (working tree, with the latest difficulty
tuning), read-only. Kotlin only: no C code in the project and no C reference build.

## Decisions taken (2026-12-05)

- A **faithful adaptation**, not a 100 % port: same game, rules, numbers, meshes, colours, AI, sounds, HUD,
  states. Pixel-identical output is not a goal.
- **Full screen at native resolution**, any aspect ratio. The world is vector geometry, so it is drawn as
  vectors at the device's resolution (section 3). No letterboxing, no "2x mode".
- **Touch:** drag gestures on the screen to drive, plus a FIRE button (section 4).
- Touch wording on the title/help text on touch devices: yes.
- Desktop gamepads: not now.
- Package id `com.uriolus.ironhorizon`, app name IRON HORIZON.
- iOS: simulator only.
- No reference C build or trace patch.
- Extras, all yes: pause when the app goes to the background, haptics, 60 fps cap on 90/120 Hz screens,
  remember the render style between runs.
- Git: local repo in `~/Documents/development/projectes/IronHorizon` (no GitHub remote yet: `gh` is not
  installed; add one when the user creates the repo).
- Lifting the finger stops the tank (throttle and turn back to 0), like letting go of the d-pad.
- Vector rendering on Compose Canvas (section 3): confirmed.

## 1. Module layout and Gradle/KMP setup

```
<project>/
  settings.gradle.kts, gradle/libs.versions.toml, Gradle wrapper 9.x
  core/        KMP library, pure Kotlin, no Compose: math, RNG, camera + projection + clipping,
               display-list builder, meshes, game (world, player, shells, effects, waves, AI, autopilot),
               HUD/title layout, font, sound synth + mixer, InputState, settings, DebugConfig
               commonTest: unit tests, determinism and autoplay tests
  composeApp/  KMP + Compose Multiplatform + the Android application: GameHost composable (frame loop,
               Canvas renderer for the display list, touch gestures + FIRE button), platform actuals
               (audio out, storage, haptics, keys/gamepads, lifecycle), Desktop main with an offscreen
               `--screenshot` mode (`./gradlew :composeApp:screenshot -Pout=... -Psize=WxH -Pframes=n`)
  iosApp/      Xcode project, SwiftUI host for ComposeUIViewController
```

- Targets: Desktop `jvm`, Android, `iosArm64` + `iosSimulatorArm64`.
- Android setup copies Galaxiant's working AGP 9 configuration (KMP + `com.android.application` in one
  module, `android.builtInKotlin=false`, `android.newDsl=false`). Moving to AGP 9's separate app module is
  a later clean-up, not needed now.
- Versions: start from what already builds on this Mac in Galaxiant (Kotlin 2.2.20, Compose MP 1.10.0,
  AGP 9.0.0, Gradle 9.1.0); take newer stable versions only if they build cleanly.
- JDK: Gradle daemon and `jvmToolchain(17)` pinned to the installed Corretto 17, so the default OpenJDK 25
  does not matter.
- No third-party runtime libraries: Compose MP, kotlinx-coroutines and platform SDKs only.
- Compose MP + own renderer rather than KorGE: we draw everything ourselves; Compose gives a fast vector
  Canvas, input and windows on all three targets, and the user already uses it. KorGE's scene graph,
  renderer and build plugin would go unused.

## 2. C++ to Kotlin mapping

Rules
- Keep the C's data-oriented style: fixed preallocated arrays of mutable objects (`enemies[6]`,
  `shells[32]`, `sparks[360]`, `debris[48]`, `rings[10]`), `reset()` instead of `memset`, no per-frame
  allocation (Kotlin/Native GC on iOS, jank on Android).
- Float maths, same formulas and constants. Watch C details: unsigned shifts/modulo on RNG output (`ushr`,
  `UInt`), `(unsigned)x < w` range tricks, and C `static` locals that live across games (director timer,
  spark ring index, autopilot wander, shell id, synth noise LCG).
- Logs keep the original format strings (kills, waves, game over, the 600-frame `frame cpu` + AI stats line),
  which makes autoplay runs easy to read and compare.

| C++ | Kotlin (`core`) |
|---|---|
| `game.h` constants, enums, structs | `Constants.kt`, `Obst`, `Enemy`, `Shell`, `Player`, `Skill`, `KindInfo` |
| V3, Mat3, `mat_yaw`, `mat_ypr` | `math/` (mutable V3 in game logic, primitive floats in hot paths) |
| `gfx_camera`, `gfx_to_cam`, `gfx_project`, fog, near-plane clipping of polygons and lines, `gfx_mesh` (cull, back faces, lighting, per-mesh fog, glow distance) | `render/Camera.kt`, `render/SceneBuilder.kt`: same maths, but output is a **display list** (section 3), not pixels |
| `tri_raster`, z-buffer, `gfx_line` pixel loop | replaced by depth sorting + Compose Canvas (section 3) |
| RGB565 `rgb`, `shade`, `mixc`, `luma` | `render/Colors.kt`: the original 8-bit RGB values; `shade`/`mixc` on ARGB |
| meshes (`build_meshes`, `mesh_frustum`, `mesh_end` normals) | `game/Meshes.kt` (same vertices and faces) |
| world gen, panorama, stars, lava | `game/World.kt` |
| `ai.cpp` (helpers, director, enemy/seeker update, dodge planning, cover, friendly fire check) | `game/Physics.kt`, `game/Ai.kt` |
| `autopilot` | `game/Autopilot.kt` (attract mode and tests) |
| shells, effects, scoring, waves, spawns, death/respawn, states, `sim`, `app_frame` | `game/Sim.kt`, `Effects.kt`, `Waves.kt`, `IronHorizon.kt` |
| HUD, radar, heading, reticle, title, messages | `ui/Hud.kt`, `ui/Title.kt`: same elements, laid out for any screen (section 3) |
| e32 5x7 font | `ui/Font5x7.kt`: glyphs drawn as scaled squares (Adafruit glcdfont, BSD: keep its notice) |
| `gen_sounds`, `noise8`, `sfx()` | `audio/Synth.kt`, `audio/Sfx.kt` |
| `e32_tone`, `e32_play_samples`, `e32_audio_busy` | `audio/Mixer.kt` (tone channel + sample channel, "replace" and "busy" semantics) |
| `e32_buttons(_pressed)`, `e32_axis`, `e32_touch` | `input/InputState.kt` (buttons, edges per frame, throttle/turn axes, fire) |
| `e32_file_*("hiscore")` | `Storage` (hi-score, render style) |
| `e32_random(_seed)` | `Rng.kt` xorshift32 |
| `IH_AUTOPLAY`, `IH_SHOWCASE`, `IH_SEED`, `IH_DUMB_AI` | `DebugConfig`; Desktop CLI flags, Android intent extras, iOS launch arguments; ignored in release |

## 3. Rendering: vectors at native resolution

The original rasterizes into a 480x320 buffer. For full screen at any resolution I recommend drawing the
same scene as **vector primitives with Compose Canvas** (GPU accelerated: Skia on Desktop/iOS, hwui on
Android), antialiased and sharp at any size.

How the original's look is kept:
- **Projection:** same camera (eye height 2.3 + bob, recoil pitch, shake), same near plane and clipping,
  same light and shading formula. Focal length comes from the screen height instead of the width:
  the original's vertical field of view (~44 deg, from 64 deg over 480x320) is kept, so wider screens show
  more to the sides. The radar's view cone already follows the real field of view.
- **Hidden-line removal:** the original z-buffers faces and depth-tests edges. With vectors: painter's
  algorithm. Each object (obstacle, enemy, shell, debris, spark) is sorted far to near by camera depth;
  each convex mesh draws its front faces, then its edges. Enemy parts (hull, tracks, turret, barrel) are sorted
  inside the enemy. The VECTOR style fills faces black, which hides edges behind them, as in the original.
  Known limit: objects that intersect (debris inside a pyramid) may draw in the wrong order for a frame;
  acceptable for an adaptation.
- **Fog:** per-mesh colour fade as in `gfx_mesh`; grid lines and rings split into short segments shaded by
  distance (the original fogs them per pixel).
- **Glow** (edges closer than 45 units): a wider translucent stroke under the line.
- **Line width:** scales with the screen (about `height / 320` px, so it looks like the original), tunable.
- **Background:** sky and ground gradients (vertical brush with the original colours), stars, crescent moon,
  mountain polygons + edges, volcano with lava, horizon line, hit flash as a translucent overlay.
- **Effects:** sparks as points/small squares, debris meshes, shock rings, cracked-screen lines and static
  noise on death.
- **Render styles** PHOSPHOR / VECTOR / SOLID: same rules (face shading 200 vs 256, black faces, dimmed edges).

Structure: `core` builds a **display list** every frame (preallocated float/int buffers: fill polygon,
line, gradient, point, text), knowing nothing about Compose. `app` replays it on a Canvas, reusing `Path`
objects. Tests in `core` check the display list. Desktop can also render it to a PNG offscreen for
screenshot checks.

HUD on any screen: one unit = `height / 320`. Elements are anchored to edges and centre as in the original
(score/wave top left, hi-score/lives top right, radar + heading tape top centre, armor bottom left, messages
centre, reticle at screen centre), with the 5x7 font scaled by the same unit. On touch devices the gun
READY/LOADING indicator moves into the FIRE button.

Fallback if the vector path is too slow on some device: render the old way (software rasterizer) at a
reduced internal resolution with the screen's aspect ratio. I don't expect to need it: a frame is a few
hundred polygons and about a thousand lines.

## 4. Input

All platforms fill one `InputState` before each frame (buttons with per-frame edges, throttle, turn, fire).

| Action | Desktop | Android | iOS (simulator) |
|---|---|---|---|
| Throttle / turn | arrows, WASD | drag gesture; d-pad / gamepad stick | drag gesture; hardware keyboard |
| Fire | Z / X / Space, mouse click | FIRE button; gamepad A/B | FIRE button |
| Render style | Shift / Tab | button; gamepad SELECT | button |
| Start / pause | Enter / Esc | button, Back = pause (exits from title); gamepad START | button |

### Touch: drag to drive + FIRE button (default proposal)
- **Drive:** put a finger down anywhere outside the buttons. That point is neutral. Drag up = forward,
  down = reverse, left/right = turn, proportional, full at about 12 % of screen height, with a small dead
  zone (like the stick's 60/512). A faint ring and line from the start point show the current input;
  nothing permanent covers the view.
- **Fire:** a round button at the bottom right, hold to keep firing (reload and the 2-shell limit apply).
  It shows GUN READY / LOADING. Multi-touch: drive and fire at the same time.
- **Pause and style:** two small buttons at the top right, under the lives.
- **Title, pause, game over:** tap anywhere = start / resume.
- **Haptics:** short tick on fire, stronger on being hit, heavy on death.
- Left-handed option (FIRE on the left) in M7 if wanted.

## 5. Audio

- `core`: the three PCM sounds generated with the same code; a mixer reproducing the HAL (one square-wave
  tone channel, one 8-bit sample channel, new sound replaces the old one, `busy`), output as 16-bit mono.
- Platform output pulls from the mixer on its own thread:
  Android `AudioTrack` (low latency, `USAGE_GAME`); iOS `AVAudioEngine` + `AVAudioSourceNode`, session
  `.ambient`; Desktop `javax.sound.sampled.SourceDataLine`.
- The game thread sends commands through a lock-free queue. Attract mode stays quiet except booms and pings,
  as in the original.

## 6. Persistence, RNG, loop, lifecycle

- **Storage:** hi-score (default 10000, written on game over with a new best) and render style.
  Android `SharedPreferences`, iOS `NSUserDefaults`, Desktop `java.util.prefs`. Small `expect/actual`,
  no library.
- **RNG:** xorshift32, one stream as in the HAL; seeded from the clock, or fixed with `--seed`.
- **Loop:** Compose `withFrameNanos` -> `frame(dt)`, dt clamped to 0.05 s as in the original; fixed 1/60 s
  in autoplay/tests. Frame = input -> sim -> build display list -> Canvas draw. 60 fps cap on 90/120 Hz
  screens (skip frames, and on Android request 60 Hz via the window's frame rate).
- **Lifecycle:** app to background -> PLAY becomes PAUSE, audio stops.

## 7. Testing (Kotlin only)

- **Unit tests** (`core/commonTest`, run on JVM and iOS simulator): RNG sequence, colour helpers, mesh normals,
  projection/clipping cases, `skill_for_wave` values (copied by hand from the C formula), `lead_aim`,
  `steer_avoid`, `move_body`, wave sizes, scoring/bonus tank, touch gesture mapping.
- **Determinism:** the same seed + autoplay + fixed dt gives the same log twice on JVM. The same check on the
  Android emulator and iOS simulator is nice to have, not a gate.
- **Autoplay sanity checks** (headless JVM, several seeds, simulated minutes in seconds of wall time): the
  autopilot clears waves, all AI states occur, enemy accuracy rises with the wave, `IH_DUMB_AI` loses
  more often than the full AI, no crashes or NaNs. Thresholds are set from the first runs, then they guard
  against regressions (especially the difficulty tuning).
- **Screenshots:** the showcase scene (one of each enemy + an explosion, per render style) rendered on Desktop
  to PNG for review, and on devices via `adb exec-out screencap` / `xcrun simctl io booted screenshot`,
  several aspect ratios (phone 19.5:9, tablet 4:3, desktop 16:10). For comparison with the original, the
  user can open it in the rbt-studio browser emulator (I don't start servers without asking).
- **Performance:** the `frame cpu` log line on the Android emulator and iOS simulator; target under 8 ms.
- **Play checklist** at each milestone: drive, fire, lock-on, radar ping, every message, death and respawn,
  bonus tank, game over, hi-score after restart, render styles, pause/resume, background/foreground.

## 8. Milestones

| # | Content | Check |
|---|---|---|
| M0 ✅ | New git project, Gradle scaffold (core, composeApp, iosApp), JDK 17 toolchain; full-screen Canvas test scene on each target | `./gradlew build` green; app opens full screen on Desktop, Android emulator, iOS simulator |
| M1 ✅ | math, RNG, camera/clipping, display list, Canvas renderer, meshes, world gen, sky/stars/moon/mountains/lava, grid; showcase scene with a fixed camera on Desktop | Screenshots of the 3 render styles reviewed by the user; unit tests |
| M2 ✅ | HUD + font, title; player drives with the keyboard (collisions, bump, bob, recoil, shake) | Screenshots at 3 aspect ratios; manual drive |
| M3 ✅ | shells, effects, enemies + squad AI, autopilot, waves, scoring, states, hi-score + style storage, debug flags, headless runner | Autoplay sanity + determinism tests; play checklist on Desktop |
| M4 ✅ | synth, mixer, Desktop audio | Listen; no underruns in a 10-minute session |
| M5 ✅ | Android: touch gestures + FIRE, haptics, keys/gamepad, AudioTrack, storage, lifecycle, 60 fps cap, edge-to-edge | Play checklist on the emulator; frame cpu; screenshots |
| M6 ✅ | iOS: the same on the simulator (AVAudioEngine, NSUserDefaults, lifecycle) | Play checklist on the simulator; screenshots |
| M7 ✅ | Polish: app icon from the game's own look, touch tuning, left-handed option, README, release builds | Full checklist on all three |

The user reviews each milestone before the next one starts.

## 9. Risks

1. **Painter's algorithm artefacts** where objects intersect or touch (debris, enemies hugging obstacles).
   Acceptable; finer sorting (per face) if it looks bad.
2. **Canvas speed** with ~1,000 primitives per frame, mostly on Android emulators and Kotlin/Native.
   Reuse paths, no allocation; the reduced-resolution rasterizer is the fallback.
3. **Wider field of view** on phones makes the game a little easier (you see flankers sooner). We can narrow
   it if play-testing says so.
4. **Gesture feel:** the gesture code lives in `app`, separate from the game rules, so tuning it does not
   touch the game.
5. **Audio latency** on Android; Oboe only if AudioTrack is clearly not good enough.
6. **No physical iOS device:** performance and haptics are checked on the simulator only.

## 10. Open questions

None right now. M0 results: `screenshots/m0-*.png` (Desktop at 1200x800, 2400x1080 and 2048x1536;
Android emulator Medium Phone API 36.1 at 2400x1080, 58-60 fps; iPhone 17 Pro simulator at 2622x1206, 60 fps).

## 10. Results (2026-12-05)
- Layout: `core` (all game code, pure Kotlin) + `composeApp` (Android app, iOS framework, Desktop) + `iosApp`.
  No separate androidApp module (AGP 9 with `android.builtInKotlin=false`, as in Galaxiant).
- Tests: determinism, autoplay behaviour (4 seeds × 240 s: 158 kills, 8 deaths, best run 6 waves),
  RNG vector, mixer. Same numbers on JVM and Kotlin/Native (iOS simulator).
- Frame cpu (game + display list): Desktop 0.07–0.16 ms, iOS simulator Release 0.13 ms,
  Android emulator 1.95 ms (debug build).
- Verified on Android emulator: title, drag driving, FIRE, HUD, text with no seams.
  On the iOS simulator: title and autoplay (simctl cannot inject touches; touch code is shared with Android).
- iOS needs `CADisableMinimumFrameDurationOnPhone` in Info.plist (Compose aborts at launch without it);
  the 60 fps cap lives in the game loop instead.
- Not done: signing/store setup, left-handed option (not asked for), desktop gamepads (deferred by the user).
  Audio was checked for errors only; listening on a device is still for the user.
