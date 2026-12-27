import React from 'react';
import {
  AlarmClock,
  BellOff,
  BellRing,
  Clock,
  Laptop,
  Minus,
  Moon,
  Plus,
  RotateCcw,
  Sun,
  Users,
} from 'lucide-react';
import {
  BackupRestorePreviewModal,
  SyncAndBackupCard,
} from '../components/SyncAndBackupComponents';
import { FOCUS_PACKS } from '../models/focusPacks';
import { AnimationStyle, ThemePreference } from '../models/types';
import { getNotificationPermissionState } from '../notifications/browserAlerts';
import { useCadenceStore } from '../store/useCadenceStore';
import { formatMinuteOfDay } from '../utils/timeFormatters';

interface SettingsScreenProps {
  onOpenProfileManager: () => void;
}

const LEAD_TIMES: Array<[number, string]> = [
  [0, 'At due time'],
  [5, '5m before'],
  [10, '10m before'],
  [15, '15m before'],
  [30, '30m before'],
];

const SNOOZE_DURATIONS: Array<[number, string]> = [
  [5, '5m'],
  [10, '10m'],
  [15, '15m'],
  [30, '30m'],
];

export const SettingsScreen: React.FC<SettingsScreenProps> = ({ onOpenProfileManager }) => {
  const { uiState, actions } = useCadenceStore();
  const { settings } = uiState;
  const notifPerm = getNotificationPermissionState();

  return (
    <div className="page-column">
      <div>
        <span
          style={{
            fontSize: 12,
            fontWeight: 600,
            color: 'var(--primary)',
            textTransform: 'uppercase',
            letterSpacing: '0.04em',
          }}
        >
          Preferences
        </span>
        <h1 className="font-display" style={{ fontSize: 28, fontWeight: 600 }}>
          Settings
        </h1>
      </div>

      {/* Appearance & Display */}
      <div className="card col-gap-12" style={{ padding: 16 }}>
        <div className="row-gap-8">
          <Moon size={18} color="var(--primary)" />
          <h3 className="font-display" style={{ fontSize: 18 }}>
            Appearance &amp; Theme
          </h3>
        </div>

        <div className="segmented-bar" role="tablist" aria-label="Theme">
          {(
            [
              ['SYSTEM', 'System', <Laptop key="s" size={14} />],
              ['LIGHT', 'Light', <Sun key="l" size={14} />],
              ['DARK', 'Dark', <Moon key="d" size={14} />],
            ] as Array<[ThemePreference, string, React.ReactNode]>
          ).map(([pref, label, icon]) => (
            <button
              key={pref}
              type="button"
              role="tab"
              aria-selected={settings.themePreference === pref}
              className={`segmented-btn ${settings.themePreference === pref ? 'active' : ''}`}
              onClick={() => actions.setThemePreference(pref)}
            >
              {icon}
              {label}
            </button>
          ))}
        </div>

        <div className="row-between" style={{ paddingTop: 4 }}>
          <div>
            <div style={{ fontWeight: 600, fontSize: 14 }}>24-Hour Clock</div>
            <div className="muted-text" style={{ fontSize: 12 }}>
              Display timestamps as 18:30 instead of 6:30 PM
            </div>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={settings.use24HourFormat}
            aria-label="Toggle 24-hour clock"
            className={`switch-toggle ${settings.use24HourFormat ? 'on' : ''}`}
            onClick={() => actions.setUse24HourFormat(!settings.use24HourFormat)}
          >
            <span className="switch-thumb" />
          </button>
        </div>

        <div className="row-between">
          <div>
            <div style={{ fontWeight: 600, fontSize: 14 }}>Show Seconds in Timers</div>
            <div className="muted-text" style={{ fontSize: 12 }}>
              Live second-by-second countdown on routine cards
            </div>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={settings.showSecondsInTimers}
            aria-label="Toggle seconds in timers"
            className={`switch-toggle ${settings.showSecondsInTimers ? 'on' : ''}`}
            onClick={() => actions.setShowSecondsInTimers(!settings.showSecondsInTimers)}
          >
            <span className="switch-thumb" />
          </button>
        </div>

        <div className="col-gap-8" style={{ paddingTop: 4 }}>
          <div>
            <div style={{ fontWeight: 600, fontSize: 14 }}>Animations</div>
            <div className="muted-text" style={{ fontSize: 12 }}>
              {
                {
                  AUTO: 'Snappy, or none when your device asks to reduce motion',
                  NONE: 'Changes happen instantly',
                  SNAPPY: 'Quick and crisp',
                  GRACEFUL: 'Slower and softer',
                }[settings.animationStyle ?? 'AUTO']
              }
            </div>
          </div>
          <div className="segmented-bar" role="radiogroup" aria-label="Animations">
            {(
              [
                ['AUTO', 'Auto'],
                ['NONE', 'None'],
                ['SNAPPY', 'Snappy'],
                ['GRACEFUL', 'Graceful'],
              ] as Array<[AnimationStyle, string]>
            ).map(([style, label]) => (
              <button
                key={style}
                type="button"
                role="radio"
                aria-checked={(settings.animationStyle ?? 'AUTO') === style}
                className={`segmented-btn ${(settings.animationStyle ?? 'AUTO') === style ? 'active' : ''}`}
                onClick={() => actions.setAnimationStyle(style)}
              >
                {label}
              </button>
            ))}
          </div>
        </div>
      </div>

      {/* Notifications & Reminders */}
      <div className="card col-gap-12" style={{ padding: 16 }}>
        <div className="row-gap-8">
          <BellRing size={18} color="var(--primary)" />
          <h3 className="font-display" style={{ fontSize: 18 }}>
            Notifications &amp; Reminders
          </h3>
        </div>

        <div className="row-between">
          <div>
            <div style={{ fontWeight: 600, fontSize: 14 }}>Enable Routine Reminders</div>
            <div className="muted-text" style={{ fontSize: 12 }}>
              {notifPerm === 'granted'
                ? 'Browser notifications allowed'
                : notifPerm === 'denied'
                  ? 'Blocked in browser site settings'
                  : notifPerm === 'unsupported'
                    ? 'In-app reminders & Web Audio chimes active'
                    : 'Allow browser notifications to receive alerts'}
            </div>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={settings.notificationsEnabled}
            aria-label="Toggle routine reminders"
            className={`switch-toggle ${settings.notificationsEnabled ? 'on' : ''}`}
            onClick={() => {
              if (!settings.notificationsEnabled && notifPerm === 'default') {
                void actions.requestNotificationAccess();
              } else {
                actions.setNotificationsEnabled(!settings.notificationsEnabled);
              }
            }}
          >
            <span className="switch-thumb" />
          </button>
        </div>

        {notifPerm !== 'granted' && notifPerm !== 'unsupported' && (
          <div className="surface-low row-between" style={{ padding: 12, flexWrap: 'wrap', gap: 8 }}>
            <div style={{ fontSize: 14 }}>
              <div style={{ fontWeight: 600 }}>Browser Notification Permission</div>
              <div className="muted-text" style={{ fontSize: 12 }}>
                {notifPerm === 'denied'
                  ? 'Permission was denied — allow notifications in your browser bar.'
                  : 'Grant permission so reminders pop up when timers reach due.'}
              </div>
            </div>
            {notifPerm === 'default' && (
              <button
                type="button"
                className="btn btn-sm btn-outlined"
                onClick={() => void actions.requestNotificationAccess()}
              >
                Allow
              </button>
            )}
          </div>
        )}

        <div>
          <span className="field-label">Lead Time for New Routines</span>
          <div className="wrap-row">
            {LEAD_TIMES.map(([mins, label]) => {
              const selected = settings.defaultLeadMinutes === mins;
              return (
                <button
                  key={mins}
                  type="button"
                  onClick={() => actions.setDefaultLeadMinutes(mins)}
                  className="btn btn-sm"
                  style={{
                    minHeight: 34,
                    background: selected ? 'var(--primary-container)' : 'var(--surface-low)',
                    color: selected ? 'var(--on-primary-container)' : 'var(--on-surface)',
                    borderColor: selected ? 'var(--primary)' : 'var(--card-border)',
                  }}
                >
                  {label}
                </button>
              );
            })}
          </div>
        </div>

        <div>
          <span className="field-label">Default Snooze Duration</span>
          <div className="wrap-row">
            {SNOOZE_DURATIONS.map(([mins, label]) => {
              const selected = settings.defaultSnoozeMinutes === mins;
              return (
                <button
                  key={mins}
                  type="button"
                  onClick={() => actions.setDefaultSnoozeMinutes(mins)}
                  className="btn btn-sm"
                  style={{
                    minHeight: 34,
                    background: selected ? 'var(--primary-container)' : 'var(--surface-low)',
                    color: selected ? 'var(--on-primary-container)' : 'var(--on-surface)',
                    borderColor: selected ? 'var(--primary)' : 'var(--card-border)',
                  }}
                >
                  {label}
                </button>
              );
            })}
          </div>
        </div>

        <div style={{ paddingTop: 6, borderTop: '1px solid var(--card-border)' }} className="col-gap-12">
          <div className="row-between">
            <div>
              <div style={{ fontWeight: 600, fontSize: 14 }}>Quiet Hours</div>
              <div className="muted-text" style={{ fontSize: 12 }}>
                Holds reminders until the quiet window ends. Alarms still ring.
              </div>
            </div>
            <button
              type="button"
              role="switch"
              aria-checked={settings.quietHoursEnabled}
              aria-label="Toggle quiet hours"
              className={`switch-toggle ${settings.quietHoursEnabled ? 'on' : ''}`}
              onClick={() => actions.setQuietHoursEnabled(!settings.quietHoursEnabled)}
            >
              <span className="switch-thumb" />
            </button>
          </div>

          {settings.quietHoursEnabled && (
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(2, minmax(0, 1fr))', gap: 10 }}>
              <QuietWindowStepper
                label="Quiet Start"
                minutesOfDay={settings.quietStartMinutes}
                use24Hour={settings.use24HourFormat}
                onAdjust={actions.setQuietStartMinutes}
              />
              <QuietWindowStepper
                label="Quiet End"
                minutesOfDay={settings.quietEndMinutes}
                use24Hour={settings.use24HourFormat}
                onAdjust={actions.setQuietEndMinutes}
              />
            </div>
          )}
        </div>

        <div>
          <span className="field-label">Test Alert Qualities</span>
          <div className="wrap-row">
            <button
              type="button"
              className="btn btn-sm btn-tonal"
              onClick={() => actions.triggerTestAlert('SILENT_NOTIFICATION')}
            >
              <BellOff size={15} />
              Silent
            </button>
            <button
              type="button"
              className="btn btn-sm btn-tonal"
              onClick={() => actions.triggerTestAlert('STANDARD_NOTIFICATION')}
            >
              <BellRing size={15} />
              Standard
            </button>
            <button
              type="button"
              className="btn btn-sm btn-secondary-tonal"
              onClick={() => actions.triggerTestAlert('ALARM')}
            >
              <AlarmClock size={15} />
              Alarm
            </button>
          </div>
        </div>
      </div>

      {/* Profiles, Focus Packs & Onboarding */}
      <div className="card col-gap-12" style={{ padding: 16 }}>
        <div className="row-gap-8">
          <Clock size={18} color="var(--primary)" />
          <h3 className="font-display" style={{ fontSize: 18 }}>
            Profiles &amp; Focus Packs
          </h3>
        </div>
        <p className="muted-text" style={{ margin: 0 }}>
          You have {uiState.profiles.length} profile{uiState.profiles.length === 1 ? '' : 's'} (active:{' '}
          {uiState.activeProfile?.name ?? 'Personal'}). Add a pack below to create a new profile with
          starter routines.
        </p>

        <button
          type="button"
          className="btn btn-primary"
          onClick={onOpenProfileManager}
        >
          <Users size={16} />
          Manage &amp; Switch Profiles ({uiState.profiles.length})
        </button>

        <div className="wrap-row">
          {FOCUS_PACKS.map((pack) => (
            <button
              key={pack.key}
              type="button"
              className="btn btn-sm btn-outlined"
              onClick={() => actions.addFocusPackAsProfile(pack.key)}
            >
              + {pack.title}
            </button>
          ))}
        </div>

        <button
          type="button"
          className="btn btn-tonal"
          onClick={() => actions.reopenOnboarding()}
        >
          <RotateCcw size={16} />
          Reopen Welcome Setup
        </button>
      </div>

      {/* Server Sync & JSON Backup */}
      <SyncAndBackupCard
        settings={settings}
        syncOperationState={uiState.syncOperationState}
        davTestState={uiState.davTestState}
        isGoogleSignedIn={uiState.isGoogleSignedIn}
        googleAccountEmail={uiState.googleAccountEmail}
        onSelectProvider={actions.selectSyncProvider}
        onSetAutoSyncEnabled={actions.setAutoSyncEnabled}
        onSyncNow={() => void actions.syncNow(false)}
        onSignInGoogle={() => void actions.signInGoogle()}
        onSignOutGoogle={() => void actions.signOutGoogle()}
        onTestDavConnection={(provider, cfg) => void actions.testDavConnection(provider, cfg)}
        onClearDavTestState={actions.clearDavTestState}
        onSaveDavConfigAndEnable={actions.saveDavConfigAndEnable}
        onExportBackupDownload={actions.exportBackupDownload}
        onLoadBackupFile={(file) => void actions.loadBackupPreviewFile(file)}
        onBanner={actions.showBanner}
        folderAccess={uiState.folderAccess}
        onChooseSyncFolder={() => void actions.chooseSyncFolder()}
        onReconnectSyncFolder={() => void actions.reconnectSyncFolder()}
      />

      {uiState.backupPreview && (
        <BackupRestorePreviewModal
          preview={uiState.backupPreview}
          use24Hour={settings.use24HourFormat}
          onDismiss={actions.dismissBackupPreview}
          onConfirmRestore={actions.confirmRestoreBackup}
        />
      )}
    </div>
  );
};

const QuietWindowStepper: React.FC<{
  label: string;
  minutesOfDay: number;
  use24Hour: boolean;
  onAdjust: (nextMinutesOfDay: number) => void;
}> = ({ label, minutesOfDay, use24Hour, onAdjust }) => (
  <div
    className="section-card"
    style={{
      padding: 10,
      display: 'flex',
      flexDirection: 'column',
      alignItems: 'center',
      gap: 4,
    }}
  >
    <span className="muted-text" style={{ fontSize: 12, fontWeight: 600 }}>
      {label}
    </span>
    <span className="font-mono" style={{ fontSize: 16, fontWeight: 600 }}>
      {formatMinuteOfDay(minutesOfDay, use24Hour)}
    </span>
    <div className="row-gap-8">
      <button
        type="button"
        className="icon-btn"
        style={{ minWidth: 36, minHeight: 36 }}
        onClick={() => onAdjust((minutesOfDay - 30 + 1440) % 1440)}
        aria-label={`${label} minus 30 minutes`}
      >
        <Minus size={15} />
      </button>
      <button
        type="button"
        className="icon-btn"
        style={{ minWidth: 36, minHeight: 36 }}
        onClick={() => onAdjust((minutesOfDay + 30) % 1440)}
        aria-label={`${label} plus 30 minutes`}
      >
        <Plus size={15} />
      </button>
    </div>
  </div>
);
