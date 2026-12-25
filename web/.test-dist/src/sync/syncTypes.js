"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.SYNC_PROVIDER_META = exports.CURRENT_BACKUP_SCHEMA_VERSION = void 0;
// 2: routines can use the SET_TIMES rule and carry a `setTimes` schedule. Exports say 2 only
// when a routine uses it; older apps skip those files instead of dropping the schedule.
exports.CURRENT_BACKUP_SCHEMA_VERSION = 2;
exports.SYNC_PROVIDER_META = {
    LOCAL: {
        label: 'Local Only',
        subtitle: 'Default — all routines & history stay in this browser',
    },
    GOOGLE_CLOUD: {
        label: 'Google Cloud',
        subtitle: 'Sync across devices using Google Sign-In',
    },
    WEBDAV: {
        label: 'WebDAV / Nextcloud',
        subtitle: 'Sync JSON snapshots to your DAV server',
    },
    CALDAV: {
        label: 'CalDAV Server',
        subtitle: 'Sync due routines as iCalendar tasks (VTODO)',
    },
    FOLDER: {
        label: 'Synced Folder',
        subtitle: 'Use a folder kept in sync by Dropbox, OneDrive, iCloud Drive, or similar',
    },
};
