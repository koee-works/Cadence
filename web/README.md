# Cadence Web

React + TypeScript + Vite web application mirroring the Cadence Android and iOS routine & parenting tracker.

## Commands

```bash
npm install
npm run dev      # Start local Vite dev server
npm test         # Run unit tests for scheduling, color codec, backup, merge, and CalDAV
npm run build    # Type-check and bundle for production
```

## Google Cloud Sync & Shared Profiles

To connect to the shared Firebase project (`gen-lang-client-0071358815`, Firestore database `ai-studio-android-cadence-497afb5e-7bd2-4d5f-ad18-55dd6744702c`):

1. Add your Firebase Web App credentials to `/web/.env` (see `/web/.env.example`), **or**
2. Paste your Firebase Web API Key and Web App ID directly in **Settings -> Sync & Backup -> Google Cloud -> Web App Setup**.

## WebDAV / Nextcloud & CalDAV Sync

WebDAV (`cadence-sync.json`) and CalDAV (`VTODO`) sync run directly from the browser using `fetch`. Your Nextcloud or DAV server must allow CORS requests (`Access-Control-Allow-Origin` and `PROPFIND`/`PUT`/`REPORT`/`DELETE` methods + `Authorization` header) when accessed directly from another origin.

## Portable Backups

JSON backups use Cadence schema `v1` (`BackupJsonCodec`), preserving 64-bit signed Compose `colorArgb` values, sync UUIDs, tombstones, profiles, routines, tags, and completion logs across Android, iOS, and Web.
