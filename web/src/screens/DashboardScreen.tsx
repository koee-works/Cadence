import { assetUrl } from '../utils/assetUrl';
import React, { useMemo, useState } from 'react';
import {
  BellRing,
  Check,
  ChevronRight,
  Clock,
  Edit3,
  Plus,
} from 'lucide-react';
import { ActiveProfileChip, ProfileQuickSwitcherStrip } from '../components/ProfileComponents';
import { QuickLogDialog } from '../components/QuickLogDialog';
import { EditCompletedLogDialog } from '../components/EditCompletedLogDialog';
import { RoutineTimerCard } from '../components/RoutineTimerCard';
import { TagChipPill } from '../components/TagChipPill';
import { EventLog, Routine } from '../models/types';
import { getNotificationPermissionState } from '../notifications/browserAlerts';
import { useCadenceStore } from '../store/useCadenceStore';
import { suggestedTimingFor } from '../utils/suggestedTiming';
import { argbToCssHex, argbWithAlpha } from '../utils/colorCodec';
import { RoutineIcon } from '../utils/routineIcons';
import {
  formatClockTime,
  formatCountdown,
  formatElapsedMillis,
  formatRelativeAgo,
} from '../utils/timeFormatters';

interface DashboardScreenProps {
  onSelectProfile: (id: number) => void;
  onOpenProfileManager: () => void;
  onOpenRoutineDetail: (id: number) => void;
  onOpenTagDetail: (id: number) => void;
  onOpenRoutineEditor: () => void;
  onOpenSummaryTab: () => void;
}

export const DashboardScreen: React.FC<DashboardScreenProps> = ({
  onSelectProfile,
  onOpenProfileManager,
  onOpenRoutineDetail,
  onOpenTagDetail,
  onOpenRoutineEditor,
  onOpenSummaryTab,
}) => {
  const { uiState, actions } = useCadenceStore();
  const [quickLogTarget, setQuickLogTarget] = useState<Routine | null>(null);
  const [editingLog, setEditingLog] = useState<EventLog | null>(null);

  // Routines with a Suggested Timing suggestion ready, for the sparkle on their card.
  const suggestionMinute = Math.floor(uiState.nowMillis / 60_000);
  const suggestionReady = useMemo(
    () =>
      new Set(
        uiState.routines
          .filter((r) => suggestedTimingFor(uiState, r.routine, suggestionMinute * 60_000).kind === 'suggestions')
          .map((r) => r.routine.id),
      ),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [uiState.routines, uiState.allLogs, uiState.settings, uiState.activeProfile, uiState.currentUserUid, suggestionMinute],
  );

  const filteredRoutines = useMemo(() => {
    if (uiState.selectedDashboardTagId == null) return uiState.routines;
    return uiState.routines.filter((item) =>
      item.tags.some((t) => t.id === uiState.selectedDashboardTagId),
    );
  }, [uiState.routines, uiState.selectedDashboardTagId]);

  const activeTimers = useMemo(
    () => filteredRoutines.filter((item) => item.isActiveTimer),
    [filteredRoutines],
  );
  const standByRoutines = useMemo(
    () => filteredRoutines.filter((item) => !item.isActiveTimer && item.routine.isActive),
    [filteredRoutines],
  );

  const defaultExpandedIds = useMemo(() => {
    const urgent = activeTimers
      .filter((r) => r.urgency === 'OVERDUE' || r.urgency === 'DUE_SOON')
      .map((r) => r.routine.id);
    if (urgent.length > 0) return urgent;
    return activeTimers[0] ? [activeTimers[0].routine.id] : [];
  }, [activeTimers]);

  const [expandedIds, setExpandedIds] = useState<Set<number>>(() => new Set(defaultExpandedIds));

  const toggleExpand = (id: number) => {
    setExpandedIds((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  };

  const todayCount = useMemo(
    () => uiState.routines.reduce((sum, r) => sum + r.todayCount, 0),
    [uiState.routines],
  );
  const dueNowCount = useMemo(
    () =>
      uiState.routines.filter(
        (r) => r.isActiveTimer && (r.urgency === 'OVERDUE' || r.urgency === 'DUE_SOON'),
      ).length,
    [uiState.routines],
  );
  const nextUp = activeTimers[0] ?? null;

  const recentTodayLogs = useMemo(() => {
    const midnight = new Date(uiState.nowMillis);
    midnight.setHours(0, 0, 0, 0);
    const startOfToday = midnight.getTime();
    return uiState.allLogs.filter((l) => l.loggedAtMillis >= startOfToday).slice(0, 3);
  }, [uiState.allLogs, uiState.nowMillis]);

  const notifPerm = getNotificationPermissionState();
  const showNotifBanner =
    uiState.settings.notificationsEnabled && notifPerm === 'default';

  const editTargetRoutine = editingLog?.routineId != null
    ? uiState.routines.find((r) => r.routine.id === editingLog.routineId)
    : undefined;

  const isEditingLatestForRoutine = useMemo(() => {
    if (!editingLog?.routineId) return false;
    const routineLogs = uiState.allLogs.filter((l) => l.routineId === editingLog.routineId);
    if (routineLogs.length === 0) return false;
    const latest = routineLogs.reduce((a, b) =>
      b.loggedAtMillis > a.loggedAtMillis ? b : a,
    );
    return latest.id === editingLog.id;
  }, [editingLog, uiState.allLogs]);

  return (
    <div className="page-column">
      <div className="top-header">
        <div>
          <h1 className="font-display" style={{ fontSize: 28, fontWeight: 600 }}>
            Cadence
          </h1>
          <p className="muted-text" style={{ margin: '2px 0 0' }}>
            {uiState.activeProfile?.name ?? 'Personal'} • Flexible daily rhythm
          </p>
        </div>
        <ActiveProfileChip
          activeProfile={uiState.activeProfile}
          onClick={onOpenProfileManager}
        />
      </div>

      <ProfileQuickSwitcherStrip
        profiles={uiState.profiles}
        activeProfileId={uiState.activeProfile?.id ?? null}
        onSelectProfile={onSelectProfile}
        onOpenManager={onOpenProfileManager}
      />

      {showNotifBanner && (
        <div
          className="card row-between"
          style={{
            padding: '12px 14px',
            background: 'var(--primary-container)',
            color: 'var(--on-primary-container)',
            borderColor: 'transparent',
            flexWrap: 'wrap',
          }}
        >
          <div className="row-gap-12">
            <BellRing size={18} />
            <div style={{ fontSize: 14, fontWeight: 600 }}>
              Enable browser notifications so alerts fire when timers come due.
            </div>
          </div>
          <button
            type="button"
            className="btn btn-sm btn-primary"
            onClick={() => void actions.requestNotificationAccess()}
          >
            Allow Alerts
          </button>
        </div>
      )}

      {/* Hero Status Card */}
      <div className="hero-card">
        <img src={assetUrl('calm-routine-art.jpg')} alt="" className="hero-art-bg" />
        <div className="hero-content col-gap-12">
          <div className="row-between" style={{ alignItems: 'flex-start', flexWrap: 'wrap' }}>
            <div>
              <span className="hero-pill">
                <Clock size={13} />
                {uiState.activeProfile?.name ?? 'Personal'}
              </span>
              <h2 className="font-display" style={{ fontSize: 23, marginTop: 10 }}>
                {dueNowCount > 0
                  ? `${dueNowCount} routine${dueNowCount === 1 ? '' : 's'} ready for care`
                  : activeTimers.length === 0
                    ? 'Ready to begin'
                    : 'Rhythm is on track'}
              </h2>
              <p style={{ margin: '4px 0 0', opacity: 0.9, fontSize: 14 }}>
                {nextUp?.effectiveDueMillis != null
                  ? `Next: ${nextUp.routine.name} • ${formatCountdown(nextUp.effectiveDueMillis, uiState.nowMillis, uiState.settings.showSecondsInTimers)}`
                  : `${standByRoutines.length} routines ready • Tap Log Now to start`}
              </p>
            </div>
          </div>

          <div className="row-gap-8" style={{ flexWrap: 'wrap' }}>
            <div className="hero-metric">
              <div style={{ fontSize: 12, opacity: 0.85, fontWeight: 600 }}>Active Timers</div>
              <div className="font-display" style={{ fontSize: 22, fontWeight: 600 }}>
                {activeTimers.length}
              </div>
            </div>
            <div className="hero-metric">
              <div style={{ fontSize: 12, opacity: 0.85, fontWeight: 600 }}>Due / Soon</div>
              <div className="font-display" style={{ fontSize: 22, fontWeight: 600 }}>
                {dueNowCount}
              </div>
            </div>
            <div className="hero-metric">
              <div style={{ fontSize: 12, opacity: 0.85, fontWeight: 600 }}>Logged Today</div>
              <div className="font-display" style={{ fontSize: 22, fontWeight: 600 }}>
                {todayCount}
              </div>
            </div>
          </div>
        </div>
      </div>

      {/* Tag Filter Strip */}
      {uiState.tags.length > 0 && (
        <div className="filter-strip" aria-label="Filter by tag">
          <button
            type="button"
            className="tag-chip"
            onClick={() => actions.selectDashboardTag(null)}
            style={{
              background:
                uiState.selectedDashboardTagId == null
                  ? 'var(--primary-container)'
                  : 'var(--card-surface)',
              borderColor:
                uiState.selectedDashboardTagId == null
                  ? 'var(--primary)'
                  : 'var(--card-border)',
              color:
                uiState.selectedDashboardTagId == null
                  ? 'var(--on-primary-container)'
                  : 'var(--on-surface)',
              flexShrink: 0,
            }}
          >
            All ({uiState.routines.length})
          </button>
          {uiState.tags.map((tag) => (
            <TagChipPill
              key={tag.id}
              tag={tag}
              selected={uiState.selectedDashboardTagId === tag.id}
              onClick={() => actions.selectDashboardTag(tag.id)}
            />
          ))}
        </div>
      )}

      {/* Active Timers */}
      <div className="section-header-row">
        <h3 className="section-title">Active Timers</h3>
        <span className="count-badge">{activeTimers.length}</span>
      </div>

      {activeTimers.length === 0 ? (
        <div className="section-card" style={{ padding: 18, textAlign: 'center' }}>
          <p className="muted-text" style={{ margin: 0 }}>
            No running countdowns right now. Log any ready routine below to begin its timer.
          </p>
        </div>
      ) : (
        <div className="col-gap-12">
          {activeTimers.map((item) => (
            <RoutineTimerCard
              key={item.routine.id}
              item={item}
              nowMillis={uiState.nowMillis}
              use24Hour={uiState.settings.use24HourFormat}
              showSeconds={uiState.settings.showSecondsInTimers}
              defaultSnoozeMinutes={uiState.settings.defaultSnoozeMinutes}
              expanded={expandedIds.has(item.routine.id)}
              onToggleExpand={() => toggleExpand(item.routine.id)}
              onQuickLog={() => actions.logRoutine(item.routine.id)}
              onQuickLogWithNote={() => setQuickLogTarget(item.routine)}
              onSnooze={() => actions.snoozeRoutine(item.routine.id)}
              onOpenDetail={() => onOpenRoutineDetail(item.routine.id)}
              onTagClick={onOpenTagDetail}
              suggestionReady={suggestionReady.has(item.routine.id)}
            />
          ))}
        </div>
      )}

      {/* Ready / Standby Routines */}
      {standByRoutines.length > 0 && (
        <>
          <div className="section-header-row">
            <h3 className="section-title">Ready &amp; Chained</h3>
            <span className="count-badge">{standByRoutines.length}</span>
          </div>
          <div className="col-gap-12">
            {standByRoutines.map((item) => (
              <RoutineTimerCard
                key={item.routine.id}
                item={item}
                nowMillis={uiState.nowMillis}
                use24Hour={uiState.settings.use24HourFormat}
                showSeconds={uiState.settings.showSecondsInTimers}
                defaultSnoozeMinutes={uiState.settings.defaultSnoozeMinutes}
                expanded={expandedIds.has(item.routine.id)}
                onToggleExpand={() => toggleExpand(item.routine.id)}
                onQuickLog={() => actions.logRoutine(item.routine.id)}
                onQuickLogWithNote={() => setQuickLogTarget(item.routine)}
                onSnooze={() => actions.snoozeRoutine(item.routine.id)}
                onOpenDetail={() => onOpenRoutineDetail(item.routine.id)}
                onTagClick={onOpenTagDetail}
                suggestionReady={suggestionReady.has(item.routine.id)}
              />
            ))}
          </div>
        </>
      )}

      {filteredRoutines.length === 0 && (
        <div className="section-card col-gap-12" style={{ padding: 20, alignItems: 'center' }}>
          <p className="muted-text" style={{ margin: 0 }}>
            No routines match this view yet.
          </p>
          <button type="button" className="btn btn-primary" onClick={onOpenRoutineEditor}>
            <Plus size={17} />
            Add Routine
          </button>
        </div>
      )}

      {/* Recent Today Logs */}
      {recentTodayLogs.length > 0 && (
        <>
          <div className="section-header-row">
            <h3 className="section-title">Recent Today</h3>
            <button type="button" className="btn btn-sm btn-text" onClick={onOpenSummaryTab}>
              Full Summary
              <ChevronRight size={15} />
            </button>
          </div>
          <div className="col-gap-8">
            {recentTodayLogs.map((log) => (
              <div key={log.id} className="card row-between" style={{ padding: '10px 14px' }}>
                <div className="row-gap-12" style={{ minWidth: 0 }}>
                  <span
                    style={{
                      width: 34,
                      height: 34,
                      borderRadius: 'var(--r-sm)',
                      background: argbWithAlpha(log.routineColorArgb, 0.14),
                      color: argbToCssHex(log.routineColorArgb),
                      display: 'inline-flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      flexShrink: 0,
                    }}
                  >
                    <RoutineIcon iconKey={log.routineIconSnapshot} size={18} />
                  </span>
                  <div style={{ minWidth: 0 }}>
                    <div style={{ fontWeight: 600, fontSize: 14 }}>{log.routineNameSnapshot}</div>
                    <div className="muted-text" style={{ fontSize: 12 }}>
                      {formatClockTime(log.loggedAtMillis, uiState.settings.use24HourFormat)} •{' '}
                      {formatRelativeAgo(log.loggedAtMillis, uiState.nowMillis)}
                      {log.elapsedSincePreviousMillis != null
                        ? ` • +${formatElapsedMillis(log.elapsedSincePreviousMillis)}`
                        : ''}
                      {log.loggedByName ? ` • ${log.loggedByName}` : ''}
                    </div>
                  </div>
                </div>
                <div className="row-gap-8">
                  <button
                    type="button"
                    className="icon-btn"
                    onClick={() => setEditingLog(log)}
                    aria-label={`Edit ${log.routineNameSnapshot}`}
                    title="Edit completion time"
                  >
                    <Edit3 size={16} />
                  </button>
                  {log.routineId != null && (
                    <button
                      type="button"
                      className="icon-btn icon-btn-tonal"
                      onClick={() => actions.logRoutine(log.routineId!)}
                      aria-label={`Log ${log.routineNameSnapshot} again`}
                      title="Log again"
                    >
                      <Check size={16} />
                    </button>
                  )}
                </div>
              </div>
            ))}
          </div>
        </>
      )}

      {quickLogTarget && (
        <QuickLogDialog
          routine={quickLogTarget}
          use24Hour={uiState.settings.use24HourFormat}
          onDismiss={() => setQuickLogTarget(null)}
          onConfirm={(note, loggedAtMillis) => {
            actions.logRoutine(quickLogTarget.id, note, loggedAtMillis);
            setQuickLogTarget(null);
          }}
        />
      )}

      {editingLog && (
        <EditCompletedLogDialog
          log={editingLog}
          routine={editTargetRoutine?.routine ?? null}
          downstreamRoutines={editTargetRoutine?.downstreamRoutines ?? []}
          isLatestForRoutine={isEditingLatestForRoutine}
          nowMillis={uiState.nowMillis}
          use24Hour={uiState.settings.use24HourFormat}
          onDismiss={() => setEditingLog(null)}
          onSave={(newMillis, newNote) => {
            actions.updateLogEntry(editingLog.id, newMillis, newNote);
            setEditingLog(null);
          }}
        />
      )}
    </div>
  );
};
