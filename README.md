# IRON HORIZON (Kotlin Multiplatform)

A Kotlin Multiplatform adaptation of IRON HORIZON, a first-person vector tank battle originally
written in C++ for the e32 HAL (rbt-studio). Android, iOS and Desktop. See [PLAN.md](PLAN.md).

## Build and run
- Desktop: `./gradlew :composeApp:run`
- Desktop screenshot: `./gradlew :composeApp:screenshot -Pout=screenshots/x.png -Psize=2400x1080 -Pframes=60`
- Android: `./gradlew :composeApp:assembleDebug`, then `adb install -r composeApp/build/outputs/apk/debug/composeApp-debug.apk`
- iOS simulator: open `iosApp/iosApp.xcodeproj` in Xcode, or
  `xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -destination 'platform=iOS Simulator,name=iPhone 17 Pro' -derivedDataPath build/xcode CODE_SIGNING_ALLOWED=NO build`
- Tests: `./gradlew :core:jvmTest :core:iosSimulatorArm64Test`

The Gradle daemon runs on JDK 17 (`gradle/gradle-daemon-jvm.properties`).

## Controls
- Touch (Android, iOS): drag anywhere on the left/middle to drive and turn (up = forward, sideways = turn),
  lift to stop; FIRE button bottom right; S = render style, II = pause. Tap to start. Back (Android) pauses.
- Keyboard (Desktop): arrows/WASD drive and turn, Space/Z fire, Shift/Tab render style, Enter start/pause,
  Esc/P pause, F11 or Alt+Enter full screen. Android gamepads: stick/d-pad, A fire, Start, Select.

## Debug flags
- Desktop: `--autoplay --seed N --showcase 0..2 --dumb-ai --touch --icon`
  (e.g. `./gradlew :composeApp:run --args="--autoplay --seed 5"`)
- Android: `adb shell am start -n com.uriolus.ironhorizon/.MainActivity --ez autoplay true --ei seed 5`
- iOS: `xcrun simctl launch booted com.uriolus.ironhorizon -autoplay -seed 5`
- Offscreen screenshot of any of them: add `"-Pflags=--autoplay --seed 9 --touch"` to the screenshot task.

## Release builds
- Android: `./gradlew :composeApp:assembleRelease` (unsigned APK; sign with your own key).
- macOS: `./gradlew :composeApp:packageDmg` (`composeApp/build/compose/binaries/main/dmg/`).
- iOS: archive from Xcode with your team set in `iosApp/Configuration/Config.xcconfig`.

## Icon
`branding/icon-1024.png` is a frame of the game itself (`--icon` scene). Regenerate with
`./gradlew :composeApp:screenshot -Pout=branding/icon-1024.png -Psize=1024x1024 -Pframes=150 "-Pflags=--icon --seed 11"`,
then resize into the Android mipmaps, the iOS AppIcon and `branding/IronHorizon.icns`.
