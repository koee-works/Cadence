# Cadence

Cadence is maintained as two native apps with separate platform source and build
projects:

| Platform | Project | Main sources |
| --- | --- | --- |
| Android | Gradle project at the repository root (`:app`) | `app/src/main/java/com/example/` |
| iPhone | `ios/Cadence/Cadence.xcodeproj` | `ios/Cadence/Cadence/` |

## Android

Build the debug APK or run the unit tests from the repository root:

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

The Android app uses the Android SDK configured by Gradle (compile SDK 36,
extension level 1). Android Studio can open this repository directly.

## iPhone

Build on macOS with Xcode 15.4 or newer and the iOS 17 SDK:

```sh
xcodebuild \
  -project ios/Cadence/Cadence.xcodeproj \
  -scheme Cadence \
  -destination 'generic/platform=iOS Simulator' \
  build
```

Open `ios/Cadence/Cadence.xcodeproj` in Xcode to run on a simulator or device.
The project resolves Firebase and Google Sign-In through Swift Package Manager.
See [the iOS guide](ios/Cadence/README.md) for signing and optional Firebase
configuration.

The Android and iPhone apps are independent native implementations. They share
backup and sync formats rather than a cross-platform UI or a single build.
