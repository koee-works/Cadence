import React, { useMemo, useState } from 'react';
import { ArrowLeft, Edit3 } from 'lucide-react';
import { EditCompletedLogDialog } from '../components/EditCompletedLogDialog';
import { QuickLogDialog } from '../components/QuickLogDialog';
import { RoutineTimerCard } from '../components/RoutineTimerCard';
import { EventLog, Routine } from '../models/types';
import { useCadenceStore } from '../store/useCadenceStore';
import { argbToCssHex, argbWithAlpha } from '../utils/colorCodec';
import { RoutineIcon } from '../utils/routineIcons';
import { formatClockTime } from '../utils/timeFormatters';

interface TagDetailScreenProps {
  tagId: number;
  onBack: () => void;
  onOpenRoutineDetail: (id: number) => void;
}

export const TagDetailScreen: React.FC<TagDetailScreenProps> = ({
  tagId,
  onBack,
  onOpenRoutineDetail,
}) => {
  const { uiState, actions } = useCadenceStore();
  const [expandedRoutineIds, setExpandedRoutineIds] = useState<Set<number>>(() => new Set());
  const [quickLogRoutine, setQuickLogRoutine] = useState<Routine | null>(null);
  const [editingLog, setEditingLog] = useState<EventLog | null>(null);

  const tag = uiState.tags.find((t) => t.id === tagId) ?? null;
  const tagStats = uiState.tagsWithStats.find((s) => s.tag.id === tagId) ?? null;

  const taggedRoutines = useMemo(
    () => uiState.routines.filter((item) => item.tags.some((t) => t.id === tagId)),
    [tagId, uiState.routines],
  );

  const taggedLogs = useMemo(() => {
    const target = String(tagId);
    return uiState.allLogs
      .filter((log) => log.tagIdsCsv.split(',').some((s) => s.trim() === target))
      .slice(0, 30);
  }, [tagId, uiState.allLogs]);

  const editTargetRoutine =
    editingLog?.routineId != null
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
      <div className="sub-top-bar">
        <button type="button" className="icon-btn" onClick={onBack} aria-label="Back">
          <ArrowLeft size={20} />
        </button>
        <h1 className="font-display" style={{ fontSize: 21, fontWeight: 700 }}>
          {tag ? `#${tag.name}` : 'Tag Details'}
        </h1>
      </div>

      {!tag ? (
        <div className="section-card" style={{ padding: 20 }}>
          <p className="muted-text" style={{ margin: 0 }}>
            Tag not found.
          </p>
        </div>
      ) : (
        <>
          <div
            className="card row-gap-12"
            style={{
              padding: 18,
              borderColor: argbWithAlpha(tag.colorArgb, 0.35),
            }}
          >
            <div
              style={{
                width: 54,
                height: 54,
                borderRadius: '50%',
                background: argbToCssHex(tag.colorArgb),
                color: '#FFFFFF',
                display: 'inline-flex',
                alignItems: 'center',
                justifyContent: 'center',
                flexShrink: 0,
              }}
            >
              <RoutineIcon iconKey={tag.iconKey} size={26} />
            </div>
            <div>
              <h2 className="font-display" style={{ fontSize: 22 }}>
                #{tag.name}
              </h2>
              <p className="muted-text" style={{ margin: '2px 0 0' }}>
                {taggedRoutines.length} routines • {tagStats?.todayLogCount ?? 0} logged today •{' '}
                {tagStats?.totalLogCount ?? 0} all-time
                {tagStats && tagStats.activeTimerCount > 0
                  ? ` • ${tagStats.activeTimerCount} active timers`
                  : ''}
              </p>
            </div>
          </div>

          <div className="section-header-row">
            <h3 className="section-title">Routines in #{tag.name}</h3>
            <span className="count-badge">{taggedRoutines.length}</span>
          </div>

          {taggedRoutines.length === 0 ? (
            <div className="section-card" style={{ padding: 18 }}>
              <p className="muted-text" style={{ margin: 0 }}>
                No routines are currently linked to this tag.
              </p>
            </div>
          ) : (
            <div className="col-gap-12">
              {taggedRoutines.map((item) => {
                const isExpanded = expandedRoutineIds.has(item.routine.id);
                return (
                  <RoutineTimerCard
                    key={item.routine.id}
                    item={item}
                    nowMillis={uiState.nowMillis}
                    use24Hour={uiState.settings.use24HourFormat}
                    showSeconds={uiState.settings.showSecondsInTimers}
                    defaultSnoozeMinutes={uiState.settings.defaultSnoozeMinutes}
                    expanded={isExpanded}
                    onToggleExpand={() =>
                      setExpandedRoutineIds((prev) => {
                        const next = new Set(prev);
                        if (next.has(item.routine.id)) next.delete(item.routine.id);
                        else next.add(item.routine.id);
                        return next;
                      })
                    }
                    onQuickLog={() => actions.logRoutine(item.routine.id)}
                    onQuickLogWithNote={() => setQuickLogRoutine(item.routine)}
                    onSnooze={() => actions.snoozeRoutine(item.routine.id)}
                    onOpenDetail={() => onOpenRoutineDetail(item.routine.id)}
                  />
                );
              })}
            </div>
          )}

          <div className="section-header-row">
            <h3 className="section-title">Recent Tagged Logs</h3>
            <span className="count-badge">{taggedLogs.length}</span>
          </div>

          {taggedLogs.length === 0 ? (
            <div className="section-card" style={{ padding: 18 }}>
              <p className="muted-text" style={{ margin: 0 }}>
                No logged events with this tag yet.
              </p>
            </div>
          ) : (
            <div className="col-gap-8">
              {taggedLogs.map((log) => (
                <div key={log.id} className="card row-between" style={{ padding: '12px 14px' }}>
                  <div className="row-gap-12" style={{ minWidth: 0, flex: 1 }}>
                    <RoutineIcon
                      iconKey={log.routineIconSnapshot}
                      size={20}
                      color={argbToCssHex(log.routineColorArgb)}
                    />
                    <div style={{ minWidth: 0 }}>
                      <div style={{ fontWeight: 700, fontSize: 14 }}>{log.routineNameSnapshot}</div>
                      {log.note.trim().length > 0 && (
                        <div className="muted-text" style={{ fontSize: 12 }}>
                          {log.note}
                        </div>
                      )}
                    </div>
                  </div>
                  <div className="row-gap-8">
                    <span className="font-mono muted-text" style={{ fontSize: 12 }}>
                      {formatClockTime(log.loggedAtMillis, uiState.settings.use24HourFormat)}
                    </span>
                    <button
                      type="button"
                      className="icon-btn"
                      onClick={() => setEditingLog(log)}
                      aria-label={`Edit ${log.routineNameSnapshot}`}
                    >
                      <Edit3 size={16} />
                    </button>
                  </div>
                </div>
              ))}
            </div>
          )}
        </>
      )}

      {quickLogRoutine && (
        <QuickLogDialog
          routine={quickLogRoutine}
          use24Hour={uiState.settings.use24HourFormat}
          onDismiss={() => setQuickLogRoutine(null)}
          onConfirm={(note, loggedAtMillis) => {
            actions.logRoutine(quickLogRoutine.id, note, loggedAtMillis);
            setQuickLogRoutine(null);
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
