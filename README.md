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
