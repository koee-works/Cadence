"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.generateUuid = generateUuid;
exports.defaultUserSettings = defaultUserSettings;
function generateUuid() {
    if (typeof globalThis.crypto !== 'undefined' && typeof globalThis.crypto.randomUUID === 'function') {
        return globalThis.crypto.randomUUID();
    }
    const s4 = () => Math.floor((1 + Math.random()) * 0x10000).toString(16).substring(1);
    return `${s4()}${s4()}-${s4()}-4${s4().slice(1)}-${((8 + Math.floor(Math.random() * 4)).toString(16))}${s4().slice(1)}-${s4()}${s4()}${s4()}`;
}
function defaultUserSettings() {
    return {
        themePreference: 'SYSTEM',
        useDynamicColor: false,
        notificationsEnabled: true,
        defaultLeadMinutes: 0,
        defaultSnoozeMinutes: 15,
        quietHoursEnabled: false,
        quietStartMinutes: 22 * 60,
        quietEndMinutes: 7 * 60,
        use24HourFormat: false,
        animationStyle: 'AUTO',
        showSecondsInTimers: true,
        hasCompletedOnboarding: false,
        selectedFocusPacks: [],
        activeProfileId: 0,
        syncProvider: 'LOCAL',
        autoSyncEnabled: true,
        deviceId: generateUuid(),
        lastSyncMillis: null,
        lastSyncStatus: 'Not synced yet',
        lastSyncError: null,
        lastBackupMillis: null,
        davServerUrl: '',
        davUsername: '',
        davPassword: '',
        davRemotePath: '/cadence/cadence-sync.json',
        calDavCollectionUrl: '',
        davAllowInsecureHttp: false,
        davLastEtag: null,
        syncFolderName: '',
        folderSyncState: null,
        dismissedSuggestions: {},
        scheduleEditedAt: {},
    };
}
