# Folder sync: per-device format and adapters

Status: in progress. Done: the conflict resolver (web, Android, iOS), the sync engine on
web and Android, and folder sync end to end on Android (`DocumentTreeSyncFolder.kt`) and
on the web in Chrome and Edge (`fileSystemSyncFolder.ts`). Planned: the iOS engine,
adapter and UI.

## Goal

Let people sync Cadence through any folder they already sync: iCloud Drive, Dropbox,
OneDrive, Google Drive, Nextcloud, Syncthing, or a NAS share. Cadence reads and writes
plain files in a folder the user picks, and their sync client moves the files between
devices. Cadence needs no accounts, servers or API keys.

The hard part is that sync clients only move files. They don't merge them, they report
nothing back to the app, and when two devices write the same file before syncing they
keep both versions as "conflicted copies". The design avoids shared writes where it can,
and resolves conflicted copies where it can't.

## Folder layout

```
<picked folder>/                 e.g. iCloud Drive/Cadence
  cadence-folder.json            folder manifest
  devices/
    <deviceId>.json              one snapshot per device; only that device writes it
  archive/
    conflicts/<yyyy-mm-dd>/      conflicted copies already merged; pruned after 30 days
```

- **`cadence-folder.json`**: `{ "format": "cadence-folder", "formatVersion": 1, "createdAtMillis": … }`.
  It marks the folder as Cadence's. If `formatVersion` is newer than this app supports,
  Cadence reads nothing and writes nothing, and asks the user to update.
- **`devices/<deviceId>.json`**: a full `CadenceSyncSnapshot` (backup schema v1, the same
  JSON as backups and WebDAV). The file name is the device's lowercase UUID, so the
  resolver's `isSyncFileName` is `^[0-9a-f-]{36}\.json$`.
- Each device writes **only its own file** and reads everyone else's. Two devices never
  write the same file, so conflicted copies can only come from one device writing twice
  before an upload finished, or from two installs sharing a device ID (see below).
- Each device exports its **whole merged state**, not just its own edits. Any one file
  is enough to rebuild everything that device had seen. That makes it safe to remove a
  retired device's file.

## Sync cycle

Each platform runs the same steps on top of a small storage interface (below):

1. **Check the manifest.** Create it if the folder is empty. Stop if its version is unsupported.
2. **List `devices/`** and group entries with `groupSyncFiles(names, isDeviceFile)`.
   Skip files whose modified time and size haven't changed since the last cycle.
3. **Resolve conflicts in our own file.** Run `resolveSyncConflicts` on our group. If
   `merged` is null because our own file can't be read, skip writing this cycle.
4. **Read every other device's files, conflicted copies included.** Copies are merged but
   never archived by us. Only their owner cleans them up, so two devices never race to
   move the same file. Unreadable files and newer-schema files are skipped and shown in
   the sync status.
5. **Merge into the local database.** Merge all readable snapshots with `mergeSnapshots`,
   then apply the result once with the existing `mergeSnapshot` (same rules as WebDAV).
6. **Write our own file** atomically (see adapters), but only if its content changed.
   Compare a hash of the snapshot without `exportedAtMillis`, so unchanged devices don't
   rewrite their files and trigger needless uploads.
7. **Archive our absorbed copies** into `archive/conflicts/<date>/`, then prune archive
   folders older than 30 days.

**When it runs:** on launch, when the app returns to the foreground, after local edits
(debounced, about 30 s), and on a timer while open. In the background: WorkManager on
Android (15-minute minimum) and best-effort `BGAppRefreshTask` on iOS. The web app runs
only while open.

## Engine state

Each device keeps a small state object per folder (`FolderSyncState`):

- `deviceId`: lowercase UUID; the device's file is `devices/<deviceId>.json`.
- `recentWriteHashes`: hashes of the last 8 files this device wrote. If our file holds
  content that matches none of them (and no conflicted copy of ours does either), another
  install is using our ID.
- `lastContentFingerprint`: hash of the last write without `exportedAtMillis`, so an
  unchanged device doesn't rewrite its file.
- `mergedFiles`: modified time, size and export time of each other device's file. Unchanged
  files aren't read again, and the export time drives "Old devices".

## Edge cases

- **Duplicate device IDs.** Android Auto Backup (`allowBackup="true"`) and iOS
  backups restore the device ID, so a restored phone shares the old one's file. Fix: store
  the hash of the last content we wrote. If our file holds content we didn't write and
  isn't a conflicted copy, another install owns this ID. Generate a new device ID, merge
  the file, and write to the new name. Also exclude the device-ID key from backups
  (`data_extraction_rules.xml` on Android; a non-synced store on iOS).
- **Partially synced files.** These are empty or truncated JSON. The resolver skips them,
  and the next cycle picks them up once the client finishes.
- **Files from a newer app version.** These are skipped, never overwritten, and the UI
  asks the user to update Cadence on this device.
- **Retired devices.** Files not updated for 90 days are listed in settings under "Old
  devices", with a Remove button. Removing one is safe, because every active device's
  file already contains its data.
- **Deletions.** Tombstones live in each device's file, so a deletion spreads to every
  device. For now tombstones are never pruned. Pruning them safely needs every active
  device to have exported after the deletion. That's a follow-up.
- **Growth.** Every file holds the full event log. That's fine at current sizes, but
  if logs grow large, add log compaction or split logs into monthly files.
- **Clock skew.** Last-edit-wins uses device clocks, as WebDAV and Google Cloud sync
  already do. No change here.

## Storage interface

Each platform implements one small interface. The folder sync engine and its tests run
against it, and an in-memory fake can simulate sync clients (conflicted copies, partial
files, duplicate IDs).

```ts
interface SyncFolder {
  list(dir: string): Promise<{ name: string; modifiedMillis: number; size: number }[]>;
  read(path: string): Promise<string>;
  writeAtomic(path: string, content: string): Promise<void>;
  move(from: string, to: string): Promise<void>;
  remove(path: string): Promise<void>;
  ensureDir(path: string): Promise<void>;
}
```

WebDAV can implement the same interface (PROPFIND, GET, PUT, MOVE, DELETE, MKCOL), so
WebDAV could later move from one shared `cadence-sync.json` to this per-device format.

## Platform adapters

### Android
- **Picking the folder:** `ACTION_OPEN_DOCUMENT_TREE`, then `takePersistableUriPermission`.
  The tree URI is stored in settings.
- **I/O:** `DocumentsContract` / `DocumentFile`. For `writeAtomic`, write
  `.<deviceId>.json.tmp`, then `DocumentsContract.renameDocument`. Providers that can't
  rename fall back to truncating and rewriting the file.
- **Caveat:** some cloud apps expose files but not folder trees. Google Drive's support
  has historically been limited. Syncthing, FolderSync, Nextcloud and local storage
  folders work. The picker screen should say this.

### iOS
- **Picking the folder:** `UIDocumentPickerViewController(forOpeningContentTypes: [.folder])`.
  The app stores a security-scoped bookmark and calls `startAccessingSecurityScopedResource`
  around each cycle.
- **I/O:** read and write through `NSFileCoordinator`. `Data.write(options: .atomic)`
  handles the temp file and rename.
- **iCloud placeholders:** files that aren't downloaded yet need
  `FileManager.startDownloadingUbiquitousItem(at:)`. Count them as skipped this cycle.
  `NSMetadataQuery` can trigger a cycle when files arrive.
- **Caveat:** little background time, so syncing mostly happens while the app is open.

### Web
- **Picking the folder:** `window.showDirectoryPicker({ mode: 'readwrite' })`. The handle is
  stored in IndexedDB. On each visit, `queryPermission`, and if access isn't granted,
  show a "Reconnect folder" button (`requestPermission` needs a user click).
- **I/O:** `FileSystemWritableFileStream` already writes to a swap file and commits it
  atomically.
- **Caveat:** only Chromium desktop browsers (Chrome, Edge) support this. Hide the option
  elsewhere. Safari, Firefox and mobile browsers keep Google Cloud, WebDAV and backups.

## Settings and UI

- **Settings:** a new `FOLDER` value for `SyncProvider` on all three platforms, plus per-platform
  folder access (tree URI, bookmark, or IndexedDB handle) and `folderLastWrittenHash`.
- **Sync status:** last sync time, the number of devices seen, and any skipped files with
  their reasons ("still syncing", "update Cadence").
- **First run:** picking an empty folder creates the layout. The engine refuses a
  folder with unrelated files, so people don't scatter Cadence files through an existing
  folder. A folder that holds an old `cadence-sync.json` (for example from WebDAV) should be
  offered as a one-time import before the user picks an empty folder.

## Build order

1. ~~Conflict resolver on web, Android and iOS~~ (done, with tests on web and Android).
2. A folder sync engine on each platform, built against `SyncFolder`, with in-memory fake tests:
   two devices, conflicted copies, partial files, duplicate IDs, and newer-schema files.
   Web: done (`folderSyncEngine.ts`, 11 tests). Android: done (`FolderSyncEngine.kt`, 12 tests). iOS: next.
3. ~~Android adapter and UI~~ (done). Android syncs on launch, when the app returns to the
   foreground, and shortly after local edits. There's no background schedule yet.
4. iOS adapter and UI, plus an iOS unit-test target so the Swift resolver and engine have tests.
5. ~~Web adapter and UI (Chromium only)~~ (done). The handle is kept in IndexedDB
   (`syncFolderHandleStore.ts`). The web app syncs when the tab regains focus, every
   minute while visible, and shortly after edits. When the browser drops permission, the
   settings panel shows an **Allow access** button.
6. Optional: move WebDAV to the per-device format via a WebDAV `SyncFolder`.

## Open questions

- Should a removed device's file go to `archive/` instead of being deleted?
- What's the threshold for "Old devices", and should their files be pruned automatically?
- Event log compaction: when, and should it be per profile?
