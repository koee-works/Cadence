# Cadence

Cadence is a routine tracker for things that repeat on a rhythm rather than a fixed
clock: feeds, naps, medication, watering, stretching breaks. Log something when it
happens, and Cadence works out when it's next due, reminds you, and keeps a daily log.

It runs on **Android**, **iPhone**, and the **web**, works fully offline, and keeps your
data on your device unless you choose a way to sync it.

## Features

- **Flexible schedules.** Each routine follows one rule:
  - *After completion*: due a set time after you last logged it (for example every 3 hours).
  - *Daily loop*: repeats on an interval within a daily window (for example 7 am to 9 pm).
  - *After another routine*: due a set delay after a different routine is logged, so you can chain activities.
  - *Manual only*: no due time, just a log.
- **Reminders that fit the task.** Silent notification, standard notification, or a
  full alarm, with lead time, snooze, custom text, and quiet hours.
- **Tags and colours** to group routines, with a dashboard filter per tag.
- **Daily summaries** of everything logged, with history per routine.
- **Profiles** for each person or household, which you can share with others through Google Cloud.
- **Starter packs** during setup, so you don't begin from an empty screen.

## Get Cadence

| Platform | How |
| --- | --- |
| Android | Download the `.apk` from the [latest release](https://github.com/koee-works/Cadence/releases/latest). Allow installs from your browser or file manager when Android asks. |
| Web | Open [koee-works.github.io/Cadence](https://koee-works.github.io/Cadence/), or install it as an app (below). |
| Self-hosted web | `docker run -d -p 8080:8080 ghcr.io/koee-works/cadence:latest`, then open http://localhost:8080. |
| iPhone | Not distributed yet. Use the web app (Safari → Share → **Add to Home Screen**), or build it yourself (below). |

### Installing the web app

- **Install it as an app.** Open the hosted site and choose **Install** in Chrome or Edge, or **Add to Dock** / **Add to Home Screen** in Safari. It opens in its own window, works offline, and updates itself. Data stays in that browser's storage, as with the hosted site.
- **Docker.** `docker run -d -p 8080:8080 ghcr.io/koee-works/cadence:latest`, then open http://localhost:8080. Or run `docker compose up -d` with the `docker-compose.yml` at the repository root. To build from source: `docker build -t cadence-web web`, optionally with `--build-arg VITE_FIREBASE_API_KEY=...` and the other `VITE_FIREBASE_*` values.
- **Static files.** Unzip `Cadence-web-<version>.zip` from a GitHub Release onto any web server.

Installing as an app needs HTTPS, or `localhost`. Google sign-in on a self-hosted copy also needs its domain added under **Firebase Console → Authentication → Settings → Authorized domains**.

## Sync and backup

Cadence is local-first. Pick one way to sync, or none:

| Option | Where | What it does |
| --- | --- | --- |
| Local only | All | Nothing leaves the device. The default. |
| Backups | All | Export and restore a JSON file. Backups move between Android, iPhone, and web. |
| Google Cloud | All | Syncs through Firebase with Google sign-in, and lets you share a profile with others. |
| WebDAV / Nextcloud | All | Syncs one snapshot file on your own server. |
| CalDAV | All | Publishes due routines as tasks in a CalDAV calendar. |
| Synced folder | Android, web (Chrome and Edge on a computer) | Syncs through any folder another app keeps in sync (Dropbox, OneDrive, iCloud Drive, Syncthing, Nextcloud, ...). Each device writes its own file, so sync clients rarely create conflicts, and Cadence merges any conflicted copies they make. See [the design](docs/folder-sync.md). |

Whatever you choose, the latest edit wins when two devices change the same thing, and
deletions spread to every device.

## Building from source

Cadence is three apps in one repository. They share backup and sync formats rather
than a cross-platform UI:

| Platform | Project | Main sources |
| --- | --- | --- |
| Android | Gradle project at the repository root (`:app`) | `app/src/main/java/com/example/` |
| iPhone | `ios/Cadence/Cadence.xcodeproj` | `ios/Cadence/Cadence/` |
| Web | Vite + React + TypeScript in `web/` | `web/src/` |

### Android

Build the debug APK or run the unit tests from the repository root:

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

The Android app uses the Android SDK configured by Gradle (compile SDK 36,
extension level 1). Android Studio can open this repository directly.

### iPhone

Build on macOS with Xcode 16 or newer and the iOS 17 SDK:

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

### Web

```sh
cd web
npm install
npm run dev     # local dev server
npm test        # unit tests
npm run build   # production build in web/dist
```

See [the web README](web/README.md) for Firebase, WebDAV, and CalDAV setup, and
`docker build -t cadence-web web` to build the Docker image.

Pull requests run the web and Android tests, and the iPhone build when `ios/` changes.

## Releases

Pushing a version tag publishes a release. The workflow in `.github/workflows/release.yml` runs the web and Android unit tests, then builds every platform that has credentials configured:

| Output | Destination | Needs |
| --- | --- | --- |
| Web app | GitHub Pages (`https://koee-works.github.io/Cadence/`) for stable versions; a zip of static files on the GitHub Release | Pages source set to **GitHub Actions** and the `VITE_FIREBASE_*` variables |
| Web Docker image | `ghcr.io/koee-works/cadence` (`:6.1.0`, `:6.1`, `:latest`), amd64 + arm64 | Nothing extra |
| Android APK + AAB | GitHub Release; AAB to Google Play **internal** track | Android and Play secrets |
| iPhone IPA | GitHub Release; uploaded to **TestFlight** | iOS secrets |

Then the workflow creates the GitHub Release with every artifact attached. Tags with a `-` suffix (for example `v6.1.0-beta.1`) become pre-releases and are not deployed to GitHub Pages.

```sh
git tag v6.1.0
git push origin v6.1.0
```

You can also start the workflow manually from **Actions → Release → Run workflow** and enter the version (for example `6.1.0`). The version must use `MAJOR.MINOR.PATCH`. Android `versionCode` and the iOS build number come from the workflow run number, offset so they keep increasing.

### Repository variables (Settings → Secrets and variables → Actions → Variables)

Firebase web config is public, so these are variables, not secrets: `VITE_FIREBASE_API_KEY`, `VITE_FIREBASE_APP_ID`, `VITE_FIREBASE_AUTH_DOMAIN`, `VITE_FIREBASE_PROJECT_ID`, `VITE_FIREBASE_STORAGE_BUCKET`, `VITE_FIREBASE_MESSAGING_SENDER_ID`. Values are in `web/.env.example`.

### Secrets

Each platform is skipped until all of its secrets are set. Nothing else needs changing.

**Android** (all three required):
- `ANDROID_KEYSTORE_BASE64`: the upload keystore, base64-encoded (`base64 -w0 my-upload-key.jks`). Its key alias must be `upload`.
- `ANDROID_STORE_PASSWORD`, `ANDROID_KEY_PASSWORD`

**Google sign-in in Android builds** (optional):
- `GOOGLE_SERVICES_JSON`: the contents of `google-services.json` from Firebase Console → Project settings → Your apps → Android app. Without it, the Android release works but Google Cloud Sync reports that sign-in isn't configured.

**Google Play** (needs the Android secrets plus):
- `PLAY_SERVICE_ACCOUNT_JSON`: a Play Console service account JSON key with release permission for `com.aistudio.cadence.mvrktq`

**iOS** (all required):
- `IOS_DIST_CERT_P12_BASE64`, `IOS_DIST_CERT_PASSWORD`: an Apple Distribution certificate exported as `.p12`
- `IOS_PROVISIONING_PROFILE_BASE64`: an App Store provisioning profile for `com.aistudio.cadence.ios.mvrktq`, base64-encoded
- `IOS_TEAM_ID`: the Apple Developer team ID
- `APP_STORE_CONNECT_KEY_ID`, `APP_STORE_CONNECT_ISSUER_ID`, `APP_STORE_CONNECT_KEY_P8_BASE64`: an App Store Connect API key (the `.p8` file, base64-encoded)
