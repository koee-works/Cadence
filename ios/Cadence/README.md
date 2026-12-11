# Cadence for iPhone (SwiftUI + SwiftData)

Companion iOS 17+ project for **Cadence**, sharing 1:1 domain logic, scheduling, and cross-platform sync protocols with the Android app.

## Opening & Running on macOS

1. Open `Cadence.xcodeproj` in **Xcode 15.4+** (or regenerate with `xcodegen generate` using `project.yml`).
2. Select your Apple Development team under **Signing & Capabilities** (bundle ID defaults to `com.aistudio.cadence.ios.mvrktq`, or update to your own reverse-DNS bundle ID).
3. Press **Cmd + R** to run on an iPhone Simulator or physical iPhone.

## Cross-Platform Sync & Backup Compatibility

- **Local Only (Default)**: Runs immediately out of the box using SwiftData and Keychain.
- **JSON Backup & Restore**: Import or export `.json` backups (`schemaVersion: 1`) seamlessly between Android and iPhone via the iOS Files app (`Merge — Latest Edit Wins` or `Replace All Local Data`).
- **WebDAV / Nextcloud & CalDAV**: Connect over HTTPS (with Keychain password storage and optional local-LAN HTTP opt-in) to sync with the same server or `VTODO` calendar used on Android.
- **Google Cloud Sync & Shared Profiles (Optional Setup)**:
  1. In Firebase Console for project `gen-lang-client-0071358815`, add an **iOS App** matching your Xcode Bundle Identifier (`com.aistudio.cadence.ios.mvrktq`).
  2. Download `GoogleService-Info.plist` and drag it into the `Cadence` target in Xcode.
  3. Add the `REVERSED_CLIENT_ID` from `GoogleService-Info.plist` as a URL Type under **Target -> Info -> URL Types** so Google Sign-In can redirect back to the app.
  4. The adapter automatically connects to the shared Firestore database `ai-studio-android-cadence-497afb5e-7bd2-4d5f-ad18-55dd6744702c`, syncs `/users/{uid}/...` for private profiles, and collaborates in real time on `/sharedProfiles/{profileSyncUuid}/...` using 8-character invite codes (`XXXX-XXXX`) with `Logged by <Name>` author attribution across Android and iPhone.

