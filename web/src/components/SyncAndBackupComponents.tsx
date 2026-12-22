import React, { useRef, useState } from 'react';
import {
  Calendar,
  Cloud,
  Download,
  FolderSync,
  HardDrive,
  KeyRound,
  LogOut,
  RefreshCw,
  Server,
  Upload,
  X,
} from 'lucide-react';
import { RestoreMode, SyncProvider, UserSettings } from '../models/types';
import {
  CADENCE_FIREBASE_PROJECT_ID,
  isFirebaseConfigured,
  loadFirebaseConfigOverride,
  saveFirebaseConfigOverride,
} from '../sync/googleCloudSyncAdapter';
import {
  BackupPreview,
  DavConnectionConfig,
  DavTestState,
  SYNC_PROVIDER_META,
  SyncOperationState,
} from '../sync/syncTypes';
import { formatDateTimeShort } from '../utils/timeFormatters';
import type { FolderAccess } from '../store/useCadenceStore';

export const BackupRestorePreviewModal: React.FC<{
  preview: BackupPreview;
  use24Hour: boolean;
  onDismiss: () => void;
  onConfirmRestore: (mode: RestoreMode) => void;
}> = ({ preview, use24Hour, onDismiss, onConfirmRestore }) => {
  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label="Restore JSON Backup">
      <div className="modal-panel">
        <div className="row-between">
          <div>
            <h3 className="font-display" style={{ fontSize: 20 }}>
              Restore Backup
            </h3>
            <p className="muted-text" style={{ margin: '2px 0 0' }}>
              {preview.displayName} • {formatDateTimeShort(preview.exportedAtMillis, use24Hour)}
            </p>
          </div>
          <button type="button" className="icon-btn" onClick={onDismiss} aria-label="Close">
            <X size={20} />
          </button>
        </div>

        <div
          className="surface-low"
          style={{
            display: 'grid',
            gridTemplateColumns: 'repeat(4, minmax(0, 1fr))',
            gap: 8,
            padding: 12,
            textAlign: 'center',
          }}
        >
          <div>
            <div className="font-display" style={{ fontSize: 18, fontWeight: 600 }}>
              {preview.profileCount}
            </div>
            <div className="muted-text" style={{ fontSize: 12 }}>Profiles</div>
          </div>
          <div>
            <div className="font-display" style={{ fontSize: 18, fontWeight: 600 }}>
              {preview.routineCount}
            </div>
            <div className="muted-text" style={{ fontSize: 12 }}>Routines</div>
          </div>
          <div>
            <div className="font-display" style={{ fontSize: 18, fontWeight: 600 }}>
              {preview.tagCount}
            </div>
            <div className="muted-text" style={{ fontSize: 12 }}>Tags</div>
          </div>
          <div>
            <div className="font-display" style={{ fontSize: 18, fontWeight: 600 }}>
              {preview.logCount}
            </div>
            <div className="muted-text" style={{ fontSize: 12 }}>Logs</div>
          </div>
        </div>

        <div className="col-gap-8">
          <button
            type="button"
            className="btn btn-primary"
            onClick={() => onConfirmRestore('MERGE_LATEST_WINS')}
          >
            Merge (Latest Edit Wins)
          </button>
          <button
            type="button"
            className="btn btn-danger"
            onClick={() => onConfirmRestore('REPLACE_ALL')}
          >
            Replace All Local Data
          </button>
          <button type="button" className="btn btn-text" onClick={onDismiss}>
            Cancel
          </button>
        </div>
      </div>
    </div>
  );
};

export const DavConfigModal: React.FC<{
  provider: 'WEBDAV' | 'CALDAV';
  settings: UserSettings;
  testState: DavTestState;
  onDismiss: () => void;
  onTest: (config: DavConnectionConfig) => void;
  onSave: (config: DavConnectionConfig) => void;
}> = ({ provider, settings, testState, onDismiss, onTest, onSave }) => {
  const [serverUrl, setServerUrl] = useState(settings.davServerUrl);
  const [username, setUsername] = useState(settings.davUsername);
  const [password, setPassword] = useState('');
  const [remotePath, setRemotePath] = useState(
    settings.davRemotePath || '/cadence/cadence-sync.json',
  );
  const [calDavUrl, setCalDavUrl] = useState(settings.calDavCollectionUrl);
  const [allowHttp, setAllowHttp] = useState(settings.davAllowInsecureHttp);

  const buildConfig = (): DavConnectionConfig => ({
    serverUrl,
    username,
    password,
    webDavRemotePath: remotePath,
    calDavCollectionUrl: calDavUrl,
    allowInsecureHttp: allowHttp,
  });

  return (
    <div
      className="modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-label={provider === 'WEBDAV' ? 'Configure WebDAV / Nextcloud' : 'Configure CalDAV'}
    >
      <div className="modal-panel">
        <div className="row-between">
          <h3 className="font-display" style={{ fontSize: 20 }}>
            {provider === 'WEBDAV' ? 'WebDAV / Nextcloud Setup' : 'CalDAV Task Server Setup'}
          </h3>
          <button type="button" className="icon-btn" onClick={onDismiss} aria-label="Close">
            <X size={20} />
          </button>
        </div>

        <div className="col-gap-12">
          {provider === 'WEBDAV' ? (
            <>
              <div>
                <label className="field-label" htmlFor="dav-server-url">
                  Server Base URL
                </label>
                <input
                  id="dav-server-url"
                  type="url"
                  className="input-control"
                  value={serverUrl}
                  onChange={(e) => setServerUrl(e.target.value)}
                  placeholder="https://cloud.example.com/remote.php/dav/files/user"
                />
              </div>
              <div>
                <label className="field-label" htmlFor="dav-remote-path">
                  Snapshot File Path
                </label>
                <input
                  id="dav-remote-path"
                  type="text"
                  className="input-control font-mono"
                  value={remotePath}
                  onChange={(e) => setRemotePath(e.target.value)}
                  placeholder="/cadence/cadence-sync.json"
                />
              </div>
            </>
          ) : (
            <div>
              <label className="field-label" htmlFor="caldav-collection-url">
                CalDAV Task Collection URL
              </label>
              <input
                id="caldav-collection-url"
                type="url"
                className="input-control"
                value={calDavUrl}
                onChange={(e) => setCalDavUrl(e.target.value)}
                placeholder="https://cloud.example.com/remote.php/dav/calendars/user/tasks"
              />
            </div>
          )}

          <div>
            <label className="field-label" htmlFor="dav-username">
              Username
            </label>
            <input
              id="dav-username"
              type="text"
              className="input-control"
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              placeholder="Username or email"
            />
          </div>

          <div>
            <label className="field-label" htmlFor="dav-password">
              Password / App Password
            </label>
            <input
              id="dav-password"
              type="password"
              className="input-control"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              placeholder={settings.davPassword ? 'Leave blank to keep saved password' : 'App password'}
            />
          </div>

          <label className="row-between" style={{ cursor: 'pointer' }}>
            <span style={{ fontSize: 14, fontWeight: 600 }}>
              Allow local HTTP (for LAN testing only)
            </span>
            <input
              type="checkbox"
              checked={allowHttp}
              onChange={(e) => setAllowHttp(e.target.checked)}
            />
          </label>

          {testState.kind === 'success' && (
            <div
              style={{
                background: 'var(--on-track-bg)',
                color: 'var(--on-track-fg)',
                padding: 10,
                borderRadius: 'var(--r-sm)',
                fontSize: 14,
                fontWeight: 600,
              }}
            >
              {testState.message}
            </div>
          )}
          {testState.kind === 'failure' && (
            <div
              style={{
                background: 'var(--overdue-bg)',
                color: 'var(--overdue-fg)',
                padding: 10,
                borderRadius: 'var(--r-sm)',
                fontSize: 14,
                fontWeight: 600,
              }}
            >
              {testState.message}
            </div>
          )}
        </div>

        <div className="row-between" style={{ flexWrap: 'wrap', gap: 10 }}>
          <button
            type="button"
            className="btn btn-outlined"
            disabled={testState.kind === 'testing'}
            onClick={() => onTest(buildConfig())}
          >
            {testState.kind === 'testing' ? 'Testing...' : 'Test Connection'}
          </button>
          <div className="row-gap-8">
            <button type="button" className="btn btn-text" onClick={onDismiss}>
              Cancel
            </button>
            <button
              type="button"
              className="btn btn-primary"
              onClick={() => onSave(buildConfig())}
            >
              Save &amp; Sync
            </button>
          </div>
        </div>
      </div>
    </div>
  );
};

export const SyncAndBackupCard: React.FC<{
  settings: UserSettings;
  syncOperationState: SyncOperationState;
  davTestState: DavTestState;
  isGoogleSignedIn: boolean;
  googleAccountEmail: string | null;
  onSelectProvider: (provider: SyncProvider) => void;
  onSetAutoSyncEnabled: (enabled: boolean) => void;
  onSyncNow: () => void;
  onSignInGoogle: () => void;
  onSignOutGoogle: () => void;
  onTestDavConnection: (provider: 'WEBDAV' | 'CALDAV', cfg: DavConnectionConfig) => void;
  onClearDavTestState: () => void;
  onSaveDavConfigAndEnable: (provider: 'WEBDAV' | 'CALDAV', cfg: DavConnectionConfig) => void;
  onExportBackupDownload: () => void;
  onLoadBackupFile: (file: File) => void;
  onBanner: (msg: string) => void;
  folderAccess?: FolderAccess;
  onChooseSyncFolder?: () => void;
  onReconnectSyncFolder?: () => void;
}> = ({
  settings,
  syncOperationState,
  davTestState,
  isGoogleSignedIn,
  googleAccountEmail,
  onSelectProvider,
  onSetAutoSyncEnabled,
  onSyncNow,
  onSignInGoogle,
  onSignOutGoogle,
  onTestDavConnection,
  onClearDavTestState,
  onSaveDavConfigAndEnable,
  onExportBackupDownload,
  onLoadBackupFile,
  onBanner,
  folderAccess = 'unsupported',
  onChooseSyncFolder = () => undefined,
  onReconnectSyncFolder = () => undefined,
}) => {
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const [davModalProvider, setDavModalProvider] = useState<'WEBDAV' | 'CALDAV' | null>(null);
  const [showFirebaseConfig, setShowFirebaseConfig] = useState(false);
  const [fbCfg, setFbCfg] = useState(() => loadFirebaseConfigOverride());

  const providers: Array<{
    key: SyncProvider;
    icon: React.ReactNode;
  }> = [
    { key: 'LOCAL', icon: <HardDrive size={18} /> },
    { key: 'GOOGLE_CLOUD', icon: <Cloud size={18} /> },
    { key: 'WEBDAV', icon: <Server size={18} /> },
    { key: 'CALDAV', icon: <Calendar size={18} /> },
    { key: 'FOLDER', icon: <FolderSync size={18} /> },
  ];

  const isSyncing = syncOperationState.kind === 'syncing';
  const firebaseReady = isFirebaseConfigured();

  return (
    <div className="card col-gap-12" style={{ padding: 16 }}>
      <div className="row-between">
        <div>
          <h4 className="font-display" style={{ fontSize: 18 }}>
            Sync &amp; Backup
          </h4>
          <p className="muted-text" style={{ margin: '2px 0 0' }}>
            Latest edit wins across Android, iOS, and Web
          </p>
        </div>
        {settings.syncProvider !== 'LOCAL' && (
          <button
            type="button"
            className="btn btn-sm btn-tonal"
            disabled={isSyncing}
            onClick={onSyncNow}
          >
            <RefreshCw size={15} />
            {isSyncing ? 'Syncing...' : 'Sync Now'}
          </button>
        )}
      </div>

      <div className="col-gap-8">
        {providers.map(({ key, icon }) => {
          const selected = settings.syncProvider === key;
          const meta = SYNC_PROVIDER_META[key];
          const unavailable = key === 'FOLDER' && folderAccess === 'unsupported';
          const subtitle = unavailable ? 'Needs Chrome or Edge on a computer' : meta.subtitle;
          return (
            <button
              key={key}
              type="button"
              disabled={unavailable}
              aria-disabled={unavailable}
              onClick={() => {
                // The folder picker must open straight from this click.
                if (key === 'FOLDER' && folderAccess === 'none') onChooseSyncFolder();
                else onSelectProvider(key);
              }}
              style={{
                display: 'flex',
                alignItems: 'center',
                gap: 12,
                padding: '10px 12px',
                borderRadius: 'var(--r-sm)',
                border: `1.5px solid ${selected ? 'var(--primary)' : 'var(--card-border)'}`,
                background: selected ? 'var(--primary-container)' : 'var(--surface-low)',
                color: selected ? 'var(--on-primary-container)' : 'var(--on-surface)',
                textAlign: 'left',
                opacity: unavailable ? 0.55 : 1,
                cursor: unavailable ? 'not-allowed' : undefined,
              }}
            >
              <span style={{ flexShrink: 0 }}>{icon}</span>
              <div style={{ flex: 1 }}>
                <div style={{ fontWeight: 600, fontSize: 14 }}>{meta.label}</div>
                <div style={{ fontSize: 12, opacity: 0.85 }}>{subtitle}</div>
              </div>
              {selected && <span className="count-badge">Active</span>}
            </button>
          );
        })}
      </div>

      {settings.syncProvider === 'GOOGLE_CLOUD' && (
        <div className="surface-low col-gap-8" style={{ padding: 12 }}>
          <div className="row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
            <div>
              <div style={{ fontWeight: 600, fontSize: 14 }}>
                {isGoogleSignedIn ? 'Connected to Google Cloud' : 'Google Account'}
              </div>
              <div className="muted-text" style={{ fontSize: 12 }}>
                {isGoogleSignedIn
                  ? googleAccountEmail ?? 'Signed in'
                  : 'Sign in with Google to sync routines & shared profiles'}
              </div>
            </div>
            {isGoogleSignedIn ? (
              <button type="button" className="btn btn-sm btn-outlined" onClick={onSignOutGoogle}>
                <LogOut size={14} />
                Sign Out
              </button>
            ) : (
              <button type="button" className="btn btn-sm btn-primary" onClick={onSignInGoogle}>
                Sign in with Google
              </button>
            )}
          </div>

          <div className="row-between" style={{ marginTop: 4 }}>
            <span className="muted-text" style={{ fontSize: 12 }}>
              Project: <span className="font-mono">{fbCfg.projectId || CADENCE_FIREBASE_PROJECT_ID}</span>{' '}
              ({firebaseReady ? 'Web app ready' : 'Needs Web App apiKey & appId'})
            </span>
            <button
              type="button"
              className="btn btn-sm btn-text"
              onClick={() => setShowFirebaseConfig((v) => !v)}
            >
              <KeyRound size={14} />
              Web App Setup
            </button>
          </div>

          {showFirebaseConfig && (
            <div className="col-gap-8" style={{ marginTop: 6, paddingTop: 10, borderTop: '1px solid var(--card-border)' }}>
              <div>
                <label className="field-label" htmlFor="fb-api-key">
                  Firebase Web API Key (from Project Settings -&gt; Web App)
                </label>
                <input
                  id="fb-api-key"
                  type="text"
                  className="input-control font-mono"
                  value={fbCfg.apiKey}
                  onChange={(e) => setFbCfg({ ...fbCfg, apiKey: e.target.value })}
                  placeholder="AIza..."
                />
              </div>
              <div>
                <label className="field-label" htmlFor="fb-app-id">
                  Firebase Web App ID
                </label>
                <input
                  id="fb-app-id"
                  type="text"
                  className="input-control font-mono"
                  value={fbCfg.appId}
                  onChange={(e) => setFbCfg({ ...fbCfg, appId: e.target.value })}
                  placeholder="1:...:web:..."
                />
              </div>
              <div className="row-between">
                <button
                  type="button"
                  className="btn btn-sm btn-text"
                  onClick={() => setShowFirebaseConfig(false)}
                >
                  Close
                </button>
                <button
                  type="button"
                  className="btn btn-sm btn-primary"
                  onClick={() => {
                    saveFirebaseConfigOverride(fbCfg);
                    setShowFirebaseConfig(false);
                    onBanner('Saved Firebase Web App configuration');
                  }}
                >
                  Save Web Config
                </button>
              </div>
            </div>
          )}
        </div>
      )}

      {(settings.syncProvider === 'WEBDAV' || settings.syncProvider === 'CALDAV') && (
        <div className="surface-low row-between" style={{ padding: 12, flexWrap: 'wrap', gap: 8 }}>
          <div>
            <div style={{ fontWeight: 600, fontSize: 14 }}>
              {settings.syncProvider === 'WEBDAV' ? 'WebDAV / Nextcloud Server' : 'CalDAV Server'}
            </div>
            <div className="muted-text" style={{ fontSize: 12 }}>
              {(settings.syncProvider === 'WEBDAV'
                ? settings.davServerUrl
                : settings.calDavCollectionUrl || settings.davServerUrl) || 'Not configured yet'}
            </div>
          </div>
          <button
            type="button"
            className="btn btn-sm btn-outlined"
            onClick={() => {
              onClearDavTestState();
              setDavModalProvider(settings.syncProvider as 'WEBDAV' | 'CALDAV');
            }}
          >
            Configure Server
          </button>
        </div>
      )}

      {settings.syncProvider === 'FOLDER' && (
        <div className="surface-low col-gap-8" style={{ padding: 12 }}>
          <div className="row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
            <div>
              <div style={{ fontWeight: 600, fontSize: 14 }}>Sync Folder</div>
              <div className="muted-text" style={{ fontSize: 12 }}>
                {folderAccess === 'none'
                  ? 'No folder chosen yet'
                  : folderAccess === 'needs-permission'
                    ? `Cadence needs permission to open “${settings.syncFolderName || 'your folder'}” again`
                    : settings.syncFolderName || 'Chosen folder'}
              </div>
            </div>
            <div className="row-gap-8" style={{ display: 'flex', gap: 8 }}>
              {folderAccess === 'needs-permission' && (
                <button type="button" className="btn btn-sm btn-tonal" onClick={onReconnectSyncFolder}>
                  Allow Access
                </button>
              )}
              <button type="button" className="btn btn-sm btn-outlined" onClick={onChooseSyncFolder}>
                {folderAccess === 'none' ? 'Choose Folder' : 'Change Folder'}
              </button>
            </div>
          </div>
          <div className="muted-text" style={{ fontSize: 12 }}>
            Pick an empty folder inside Dropbox, OneDrive, iCloud Drive, Google Drive, or any folder
            another app keeps in sync, and choose the same folder on your other devices. Each device
            writes its own file, and Cadence merges them. The browser may ask for permission again on
            later visits.
          </div>
        </div>
      )}

      {settings.syncProvider !== 'LOCAL' && (
        <div className="row-between">
          <div>
            <div style={{ fontWeight: 600, fontSize: 14 }}>Auto-Sync Changes</div>
            <div className="muted-text" style={{ fontSize: 12 }}>
              {settings.lastSyncStatus}
              {settings.lastSyncMillis
                ? ` • ${formatDateTimeShort(settings.lastSyncMillis, settings.use24HourFormat)}`
                : ''}
            </div>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={settings.autoSyncEnabled}
            aria-label="Toggle auto sync"
            className={`switch-toggle ${settings.autoSyncEnabled ? 'on' : ''}`}
            onClick={() => onSetAutoSyncEnabled(!settings.autoSyncEnabled)}
          >
            <span className="switch-thumb" />
          </button>
        </div>
      )}

      {settings.lastSyncError && (
        <div
          role="alert"
          className="col-gap-8"
          style={{
            background: 'var(--overdue-bg)',
            color: 'var(--overdue-fg)',
            padding: 12,
            borderRadius: 'var(--r-sm)',
            fontSize: 14,
            fontWeight: 600,
          }}
        >
          {settings.lastSyncError}
          {settings.lastSyncErrorDetails && (
            <div>
              <button
                type="button"
                className="btn btn-sm btn-outlined choice-chip"
                onClick={() => {
                  void navigator.clipboard?.writeText(settings.lastSyncErrorDetails ?? '');
                }}
              >
                Copy Error Details
              </button>
            </div>
          )}
        </div>
      )}

      <div style={{ paddingTop: 10, borderTop: '1px solid var(--card-border)' }} className="col-gap-8">
        <div className="row-between">
          <div>
            <div style={{ fontWeight: 600, fontSize: 14 }}>JSON File Backup</div>
            <div className="muted-text" style={{ fontSize: 12 }}>
              {settings.lastBackupMillis
                ? `Last backup: ${formatDateTimeShort(settings.lastBackupMillis, settings.use24HourFormat)}`
                : 'Portable across Android, iOS & Web'}
            </div>
          </div>
        </div>
        <div className="wrap-row">
          <button type="button" className="btn btn-sm btn-tonal" onClick={onExportBackupDownload}>
            <Download size={15} />
            Export JSON Backup
          </button>
          <button
            type="button"
            className="btn btn-sm btn-outlined"
            onClick={() => fileInputRef.current?.click()}
          >
            <Upload size={15} />
            Restore from JSON File
          </button>
          <input
            ref={fileInputRef}
            type="file"
            accept=".json,application/json"
            style={{ display: 'none' }}
            onChange={(e) => {
              const file = e.target.files?.[0];
              if (file) onLoadBackupFile(file);
              e.target.value = '';
            }}
          />
        </div>
      </div>

      {davModalProvider && (
        <DavConfigModal
          provider={davModalProvider}
          settings={settings}
          testState={davTestState}
          onDismiss={() => {
            onClearDavTestState();
            setDavModalProvider(null);
          }}
          onTest={(cfg) => onTestDavConnection(davModalProvider, cfg)}
          onSave={(cfg) => {
            onSaveDavConfigAndEnable(davModalProvider, cfg);
            setDavModalProvider(null);
          }}
        />
      )}
    </div>
  );
};
