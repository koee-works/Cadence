import React, { useMemo, useState } from 'react';
import {
  ArrowLeft,
  Bell,
  Check,
  Clock,
  Edit3,
  Link2,
  Pause,
  Play,
  Trash2,
} from 'lucide-react';
import { CadenceArcProgressRing } from '../components/CadenceArcProgressRing';
import { EditCompletedLogDialog } from '../components/EditCompletedLogDialog';
import { QuickLogDialog } from '../components/QuickLogDialog';
import { TagChipPill } from '../components/TagChipPill';
import { UrgencyPill } from '../components/UrgencyPill';
import { SetTimesPanel } from '../components/SetTimesPanel';
import { RoutineStatsSection } from '../components/RoutineStatsSection';
import { ScheduleSuggestionCards } from '../components/ScheduleSuggestionCard';
import { describeSetTimes } from '../engine/setTimesSchedule';
import { EventLog } from '../models/types';
import { useCadenceStore } from '../store/useCadenceStore';
import { argbToCssHex, argbWithAlpha } from '../utils/colorCodec';
import { RoutineIcon } from '../utils/routineIcons';
import {
  formatClockTime,
  formatCountdown,
  formatDateTimeShort,
  formatDurationMinutes,
  formatElapsedMillis,
  formatMinuteOfDay,
  formatRelativeAgo,
} from '../utils/timeFormatters';

interface RoutineDetailScreenProps {
  routineId: number;
  onBack: () => void;
  onEditRoutine: (id: number) => void;
  onOpenRoutineDetail: (id: number) => void;
  onOpenTagDetail: (id: number) => void;
}

export const RoutineDetailScreen: React.FC<RoutineDetailScreenProps> = ({
  routineId,
  onBack,
  onEditRoutine,
  onOpenRoutineDetail,
  onOpenTagDetail,
}) => {
  const { uiState, actions } = useCadenceStore();
  const [showQuickLog, setShowQuickLog] = useState(false);
  const [editingLog, setEditingLog] = useState<EventLog | null>(null);
  const [confirmDelete, setConfirmDelete] = useState(false);

  const item = uiState.routines.find((r) => r.routine.id === routineId) ?? null;
  const parentId = item?.routine.dependsOnRoutineId ?? null;
  const parentLogs = useMemo(
    () => (parentId == null ? [] : uiState.allLogs.filter((l) => l.routineId === parentId)),
    [parentId, uiState.allLogs],
  );

  const routineLogs = useMemo(
    () =>
      uiState.allLogs
        .filter((l) => l.routineId === routineId)
        .sort((a, b) => b.loggedAtMillis - a.loggedAtMillis),
    [routineId, uiState.allLogs],
  );

  if (!item) {
    return (
      <div className="page-column">
        <div className="sub-top-bar">
          <button type="button" className="icon-btn" onClick={onBack} aria-label="Back">
            <ArrowLeft size={20} />
          </button>
          <h2 className="font-display">Routine not found</h2>
        </div>
      </div>
    );
  }

  const { routine, tags, dependsOnRoutine, downstreamRoutines, urgency, progressFraction, effectiveDueMillis } =
    item;
  const showSnooze = urgency === 'OVERDUE' || urgency === 'DUE_SOON';

  return (
    <div className="page-column">
      <div className="sub-top-bar row-between">
        <div className="row-gap-8">
          <button type="button" className="icon-btn" onClick={onBack} aria-label="Back">
            <ArrowLeft size={20} />
          </button>
          <h1 className="font-display" style={{ fontSize: 21, fontWeight: 700 }}>
            {routine.name}
          </h1>
        </div>
        <div className="row-gap-8">
          <button
            type="button"
            className="btn btn-sm btn-outlined"
            onClick={() => onEditRoutine(routine.id)}
          >
            <Edit3 size={15} />
            Edit
          </button>
          <button
            type="button"
            className="icon-btn"
            style={{ color: 'var(--error)' }}
            onClick={() => setConfirmDelete(true)}
            aria-label="Delete routine"
          >
            <Trash2 size={18} />
          </button>
        </div>
      </div>

      {/* Timer Hero Summary */}
      <div className="card col-gap-12" style={{ padding: 18 }}>
        <div className="row-gap-12">
          <CadenceArcProgressRing
            progress={progressFraction}
            colorArgb={routine.colorArgb}
            iconKey={routine.iconKey}
            size={68}
            strokeWidth={6}
            isPaused={!routine.isActive}
            isWaiting={urgency === 'WAITING_DEPENDENCY'}
          />
          <div style={{ flex: 1 }}>
            <div className="row-gap-8" style={{ flexWrap: 'wrap' }}>
              <UrgencyPill urgency={urgency} ruleType={routine.ruleType} />
              <span className="count-badge">{item.todayCount} logged today</span>
            </div>
            {effectiveDueMillis != null && routine.isActive ? (
              <div style={{ marginTop: 6 }}>
                <div className="font-mono" style={{ fontSize: 22, fontWeight: 700, color: 'var(--primary)' }}>
                  {formatCountdown(effectiveDueMillis, uiState.nowMillis, uiState.settings.showSecondsInTimers)}
                </div>
                <div className="muted-text">
                  Due at {formatClockTime(effectiveDueMillis, uiState.settings.use24HourFormat)}
                </div>
              </div>
            ) : (
              <div className="muted-text" style={{ marginTop: 6 }}>
                {routine.lastLoggedAtMillis != null
                  ? `Last logged ${formatRelativeAgo(routine.lastLoggedAtMillis, uiState.nowMillis)}`
                  : 'Not logged yet'}
              </div>
            )}
          </div>
        </div>

        <div className="wrap-row">
          <button
            type="button"
            className="btn btn-primary"
            onClick={() => actions.logRoutine(routine.id)}
          >
            <Check size={17} />
            Log Now
          </button>
          <button
            type="button"
            className="btn btn-tonal"
            onClick={() => setShowQuickLog(true)}
          >
            <Edit3 size={16} />
            Log w/ Note &amp; Time
          </button>
          {showSnooze && (
            <button
              type="button"
              className="btn btn-outlined"
              onClick={() => actions.snoozeRoutine(routine.id)}
            >
              <Clock size={16} />
              Snooze {uiState.settings.defaultSnoozeMinutes}m
            </button>
          )}
          <button
            type="button"
            className="btn btn-outlined"
            onClick={() => actions.toggleRoutineActive(routine.id, !routine.isActive)}
          >
            {routine.isActive ? <Pause size={16} /> : <Play size={16} />}
            {routine.isActive ? 'Pause' : 'Resume'}
          </button>
        </div>
      </div>

      {/* Schedule & Dependencies Card */}
      <div className="card col-gap-12" style={{ padding: 16 }}>
        <h3 className="font-display" style={{ fontSize: 16 }}>
          Schedule &amp; Reminders
        </h3>
        <div className="col-gap-8" style={{ fontSize: 14 }}>
          <div className="row-between">
            <span className="muted-text">Schedule Rule</span>
            <span style={{ fontWeight: 700 }}>
              {routine.ruleType === 'AFTER_COMPLETION'
                ? `Every ${formatDurationMinutes(routine.intervalMinutes)} after completion`
                : routine.ruleType === 'DAILY_LOOP'
                  ? `Daily loop every ${formatDurationMinutes(routine.intervalMinutes)} (${formatMinuteOfDay(routine.loopWindowStartMinutes, uiState.settings.use24HourFormat)} – ${formatMinuteOfDay(routine.loopWindowEndMinutes, uiState.settings.use24HourFormat)})`
                  : routine.ruleType === 'AFTER_DEPENDENCY'
                    ? `${formatDurationMinutes(routine.dependencyDelayMinutes)} after prerequisite`
                    : routine.ruleType === 'SET_TIMES' && routine.setTimes
                      ? describeSetTimes(routine.setTimes, uiState.settings.use24HourFormat)
                      : 'Manual log anytime'}
            </span>
          </div>
          <div className="row-between">
            <span className="muted-text">Alerts</span>
            <span className="row-gap-8" style={{ fontWeight: 600 }}>
              <Bell size={14} />
              {routine.reminderEnabled
                ? `${routine.alertQuality.replace(/_/g, ' ').toLowerCase()}${routine.reminderOffsetMinutes > 0 ? ` (${routine.reminderOffsetMinutes}m early)` : ''}`
                : 'Off'}
            </span>
          </div>
        </div>

        {routine.ruleType === 'SET_TIMES' && routine.setTimes && item.setTimesStatus && (
          <SetTimesPanel
            schedule={routine.setTimes}
            status={item.setTimesStatus}
            nowMillis={uiState.nowMillis}
            use24Hour={uiState.settings.use24HourFormat}
            routineName={routine.name}
            onResetTally={() => actions.resetSetTimesTally(routine.id)}
          />
        )}

        {routine.notes.trim().length > 0 && (
          <div className="surface-low" style={{ padding: 12, fontSize: 13 }}>
            {routine.notes}
          </div>
        )}

        {dependsOnRoutine && (
          <button
            type="button"
            className="btn btn-sm btn-outlined"
            style={{ alignSelf: 'flex-start' }}
            onClick={() => onOpenRoutineDetail(dependsOnRoutine.id)}
          >
            <Link2 size={14} />
            Depends on: {dependsOnRoutine.name}
          </button>
        )}

        {downstreamRoutines.length > 0 && (
          <div className="wrap-row" style={{ alignItems: 'center' }}>
            <span className="muted-text" style={{ fontWeight: 700 }}>Triggers next:</span>
            {downstreamRoutines.map((child) => (
              <button
                key={child.id}
                type="button"
                className="btn btn-sm btn-tonal"
                onClick={() => onOpenRoutineDetail(child.id)}
              >
                <RoutineIcon iconKey={child.iconKey} size={14} />
                {child.name}
              </button>
            ))}
          </div>
        )}

        {tags.length > 0 && (
          <div className="wrap-row">
            {tags.map((tag) => (
              <TagChipPill key={tag.id} tag={tag} onClick={() => onOpenTagDetail(tag.id)} />
            ))}
          </div>
        )}
      </div>

      {/* Suggestions show to the profile's owner only (docs/insights.md); others see why. */}
      {(() => {
        const profile = uiState.activeProfile;
        const shared = (profile?.memberUids.length ?? 0) > 1;
        const isOwner = !shared || (profile?.ownerUid != null && profile.ownerUid === uiState.currentUserUid);
        return (
          <ScheduleSuggestionCards
            routine={routine}
            logs={routineLogs}
            parentLogs={parentLogs}
            parentName={uiState.routines.find((r) => r.routine.id === routine.dependsOnRoutineId)?.routine.name ?? null}
            dismissed={uiState.settings.dismissedSuggestions ?? {}}
            scheduleEditedAtMillis={uiState.settings.scheduleEditedAt?.[routine.syncUuid] ?? null}
            nowMillis={uiState.nowMillis}
            use24Hour={uiState.settings.use24HourFormat}
            isOwner={isOwner}
            onApply={(s) => actions.applySuggestion(routine.id, s)}
            onDismiss={(s) => actions.dismissSuggestion(s.key)}
            onShowAgain={(keys) => actions.showSuggestionsAgain(keys)}
          />
        );
      })()}

      <RoutineStatsSection
        routine={routine}
        logs={routineLogs}
        parentLogs={parentLogs}
        shared={(uiState.activeProfile?.memberUids.length ?? 0) > 1}
        nowMillis={uiState.nowMillis}
        use24Hour={uiState.settings.use24HourFormat}
        onLogNow={() => actions.logRoutine(routine.id)}
      />

      {/* History */}
      <div className="section-header-row">
        <h3 className="section-title">History</h3>
        <span className="count-badge">{routineLogs.length}</span>
      </div>

      {routineLogs.length === 0 ? (
        <div className="section-card" style={{ padding: 18, textAlign: 'center' }}>
          <p className="muted-text" style={{ margin: 0 }}>
            No completion logs yet for {routine.name}.
          </p>
        </div>
      ) : (
        <div className="col-gap-8">
          {routineLogs.map((log) => (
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
                  <div style={{ fontWeight: 700, fontSize: 14 }}>
                    {formatDateTimeShort(log.loggedAtMillis, uiState.settings.use24HourFormat)}
                  </div>
                  <div className="muted-text" style={{ fontSize: 12 }}>
                    {formatRelativeAgo(log.loggedAtMillis, uiState.nowMillis)}
                    {log.elapsedSincePreviousMillis != null
                      ? ` • +${formatElapsedMillis(log.elapsedSincePreviousMillis)} gap`
                      : ''}
                    {log.loggedByName ? ` • by ${log.loggedByName}` : ''}
                  </div>
                  {log.note.trim().length > 0 && (
                    <div style={{ fontSize: 13, marginTop: 4 }}>{log.note}</div>
                  )}
                </div>
              </div>
              <div className="row-gap-8">
                <button
                  type="button"
                  className="icon-btn"
                  onClick={() => setEditingLog(log)}
                  aria-label="Edit log"
                >
                  <Edit3 size={16} />
                </button>
                <button
                  type="button"
                  className="icon-btn"
                  style={{ color: 'var(--error)' }}
                  onClick={() => actions.deleteLog(log.id)}
                  aria-label="Delete log"
                >
                  <Trash2 size={16} />
                </button>
              </div>
            </div>
          ))}
        </div>
      )}

      {showQuickLog && (
        <QuickLogDialog
          routine={routine}
          use24Hour={uiState.settings.use24HourFormat}
          onDismiss={() => setShowQuickLog(false)}
          onConfirm={(note, loggedAtMillis) => {
            actions.logRoutine(routine.id, note, loggedAtMillis);
            setShowQuickLog(false);
          }}
        />
      )}

      {editingLog && (
        <EditCompletedLogDialog
          log={editingLog}
          routine={routine}
          downstreamRoutines={downstreamRoutines}
          isLatestForRoutine={routineLogs[0]?.id === editingLog.id}
          nowMillis={uiState.nowMillis}
          use24Hour={uiState.settings.use24HourFormat}
          onDismiss={() => setEditingLog(null)}
          onSave={(newMillis, newNote) => {
            actions.updateLogEntry(editingLog.id, newMillis, newNote);
            setEditingLog(null);
          }}
        />
      )}

      {confirmDelete && (
        <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label="Delete Routine">
          <div className="modal-panel">
            <h3 className="font-display" style={{ fontSize: 20 }}>
              Delete {routine.name}?
            </h3>
            <p className="muted-text" style={{ margin: 0 }}>
              Existing completion logs stay in your Daily Summary, and any synced devices will receive
              a deletion tombstone.
            </p>
            <div className="row-between" style={{ justifyContent: 'flex-end', gap: 10 }}>
              <button
                type="button"
                className="btn btn-text"
                onClick={() => setConfirmDelete(false)}
              >
                Cancel
              </button>
              <button
                type="button"
                className="btn btn-danger"
                onClick={() => {
                  actions.deleteRoutine(routine.id);
                  setConfirmDelete(false);
                  onBack();
                }}
              >
                Delete Routine
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
