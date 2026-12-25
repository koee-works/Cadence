import React, { useMemo, useState } from 'react';
import {
  Calendar,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  ChevronUp,
  CalendarClock,
  Clock,
  List,
  Share2,
} from 'lucide-react';
import {
  CollapsibleTimelineEventCard,
  DayHourRow,
  DayRibbonPill,
} from '../components/DailyTimelineComponents';
import { EditCompletedLogDialog } from '../components/EditCompletedLogDialog';
import { ActiveProfileChip } from '../components/ProfileComponents';
import { TagChipPill } from '../components/TagChipPill';
import { EventLog, Tag } from '../models/types';
import { UpcomingRoutinesList } from '../components/UpcomingRoutinesList';
import { useCadenceStore } from '../store/useCadenceStore';
import { argbToCssHex } from '../utils/colorCodec';
import { RoutineIcon } from '../utils/routineIcons';
import {
  buildShareSummaryText,
  dayRangeMillis,
  formatClockTime,
  formatDayLabel,
  formatDurationMinutes,
  hourAndMinute,
  localDateKey,
} from '../utils/timeFormatters';

interface DailySummaryScreenProps {
  onOpenProfileManager: () => void;
  onOpenRoutineDetail: (id: number) => void;
  onOpenTagDetail: (id: number) => void;
}

type DailyViewMode = 'DAY_TIMELINE' | 'CHRONO_FEED' | 'UPCOMING';

export const DailySummaryScreen: React.FC<DailySummaryScreenProps> = ({
  onOpenProfileManager,
  onOpenRoutineDetail,
  onOpenTagDetail,
}) => {
  const { uiState, actions } = useCadenceStore();
  const [viewMode, setViewMode] = useState<DailyViewMode>('DAY_TIMELINE');
  const [insightsExpanded, setInsightsExpanded] = useState(false);
  const [showAllHours, setShowAllHours] = useState(true);
  const [expandedLogId, setExpandedLogId] = useState<number | null>(null);
  const [editingLog, setEditingLog] = useState<EventLog | null>(null);

  const dayLabel = formatDayLabel(uiState.selectedDayOffset);
  const isToday = uiState.selectedDayOffset === 0;
  const { hour: currentHour } = hourAndMinute(uiState.nowMillis);
  const currentMinuteLabel = formatClockTime(
    uiState.nowMillis,
    uiState.settings.use24HourFormat,
  );

  const tagsById = useMemo(
    () => new Map<number, Tag>(uiState.tags.map((t) => [t.id, t])),
    [uiState.tags],
  );

  const dotColorsByDateKey = useMemo(() => {
    const map = new Map<number, number[]>();
    for (const log of uiState.allLogs) {
      const key = localDateKey(log.loggedAtMillis);
      const list = map.get(key) ?? [];
      if (!list.includes(log.routineColorArgb) && list.length < 3) {
        list.push(log.routineColorArgb);
      }
      map.set(key, list);
    }
    return map;
  }, [uiState.allLogs]);

  const ribbonOffsets = useMemo(() => {
    const minOffset = Math.min(-13, uiState.selectedDayOffset - 3);
    const arr: number[] = [];
    for (let o = minOffset; o <= 0; o++) arr.push(o);
    return arr;
  }, [uiState.selectedDayOffset]);

  const logsByHour = useMemo(() => {
    const map = new Map<number, EventLog[]>();
    const sorted = [...uiState.dayLogs].sort((a, b) => a.loggedAtMillis - b.loggedAtMillis);
    for (const log of sorted) {
      const { hour } = hourAndMinute(log.loggedAtMillis);
      const list = map.get(hour) ?? [];
      list.push(log);
      map.set(hour, list);
    }
    return map;
  }, [uiState.dayLogs]);

  const displayedHours = useMemo(() => {
    const hours: number[] = [];
    for (let h = 0; h < 24; h++) {
      if (showAllHours || (logsByHour.get(h)?.length ?? 0) > 0 || (isToday && h === currentHour)) {
        hours.push(h);
      }
    }
    return hours;
  }, [currentHour, isToday, logsByHour, showAllHours]);

  const jumpToHour = (targetHour: number) => {
    setViewMode('DAY_TIMELINE');
    setShowAllHours(true);
    const clamped = Math.max(0, Math.min(23, targetHour));
    window.setTimeout(() => {
      document
        .getElementById(`timeline-hour-${clamped}`)
        ?.scrollIntoView({ behavior: 'smooth', block: 'start' });
    }, 40);
  };

  const handleShareSummary = async () => {
    const text = buildShareSummaryText(
      dayLabel,
      uiState.dayLogs,
      tagsById,
      uiState.settings.use24HourFormat,
    );
    if (typeof navigator !== 'undefined' && typeof navigator.share === 'function') {
      try {
        await navigator.share({
          title: `Cadence Summary — ${dayLabel}`,
          text,
        });
        return;
      } catch {
        // User canceled or Web Share unsupported -> fallback to clipboard
      }
    }
    try {
      await navigator.clipboard.writeText(text);
      actions.showBanner('Summary copied to clipboard');
    } catch {
      actions.showBanner('Unable to copy summary');
    }
  };

  const totalSummaryCount = Math.max(
    1,
    uiState.dayRoutineSummary.reduce((sum, r) => sum + r.count, 0),
  );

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
      {/* Header */}
      <div className="top-header">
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
            Daily View
          </span>
          <h1 className="font-display" style={{ fontSize: 28, fontWeight: 600 }}>
            {dayLabel}
          </h1>
        </div>
        <div className="row-gap-8" style={{ flexWrap: 'wrap' }}>
          <ActiveProfileChip
            activeProfile={uiState.activeProfile}
            onClick={onOpenProfileManager}
          />
          {!isToday && (
            <button
              type="button"
              className="btn btn-sm btn-outlined"
              onClick={() => actions.setSelectedDayOffset(0)}
            >
              <Calendar size={14} />
              Today
            </button>
          )}
          <button
            type="button"
            className="icon-btn icon-btn-tonal"
            onClick={() => void handleShareSummary()}
            aria-label="Share daily summary"
            title="Share or copy daily summary"
          >
            <Share2 size={18} />
          </button>
        </div>
      </div>

      {/* Multi-Day Scrollable Ribbon */}
      <div className="section-card" style={{ padding: '8px 6px' }}>
        <div className="row-gap-8">
          <button
            type="button"
            className="icon-btn"
            style={{ minWidth: 36, minHeight: 36 }}
            onClick={() => actions.setSelectedDayOffset(uiState.selectedDayOffset - 1)}
            aria-label="Previous day"
          >
            <ChevronLeft size={18} />
          </button>
          <div className="filter-strip" style={{ flex: 1, paddingBottom: 0 }}>
            {ribbonOffsets.map((offset) => {
              const [dayStart] = dayRangeMillis(offset, uiState.nowMillis);
              const dateKey = localDateKey(dayStart);
              return (
                <DayRibbonPill
                  key={offset}
                  dayOffset={offset}
                  selected={offset === uiState.selectedDayOffset}
                  eventDotColors={dotColorsByDateKey.get(dateKey) ?? []}
                  onClick={() => actions.setSelectedDayOffset(offset)}
                />
              );
            })}
          </div>
          <button
            type="button"
            className="icon-btn"
            style={{ minWidth: 36, minHeight: 36 }}
            disabled={uiState.selectedDayOffset >= 0}
            onClick={() => actions.setSelectedDayOffset(uiState.selectedDayOffset + 1)}
            aria-label="Next day"
          >
            <ChevronRight size={18} />
          </button>
        </div>
      </div>

      {/* Collapsible Day Insights */}
      <div className="card col-gap-12" style={{ padding: 16 }}>
        <div
          role="button"
          tabIndex={0}
          onClick={() => setInsightsExpanded((v) => !v)}
          onKeyDown={(e) => {
            if (e.key === 'Enter' || e.key === ' ') {
              e.preventDefault();
              setInsightsExpanded((v) => !v);
            }
          }}
          className="row-between"
          style={{ cursor: 'pointer' }}
        >
          <div>
            <div style={{ fontWeight: 600, fontSize: 16 }}>
              {uiState.dayLogs.length} events • {uiState.dayRoutineSummary.length} routines
            </div>
            <div className="muted-text">
              {insightsExpanded
                ? 'Routine averages & tag breakdown'
                : 'Tap for breakdown, routine averages & tags'}
            </div>
          </div>
          <span className="icon-btn" style={{ minWidth: 36, minHeight: 36 }}>
            {insightsExpanded ? <ChevronUp size={18} /> : <ChevronDown size={18} />}
          </span>
        </div>

        {uiState.dayRoutineSummary.length > 0 && (
          <div
            style={{
              display: 'flex',
              height: 10,
              borderRadius: 'var(--r-pill)',
              overflow: 'hidden',
              gap: 2,
              background: 'var(--surface-container)',
            }}
          >
            {uiState.dayRoutineSummary.map((row) => (
              <div
                key={row.name}
                title={`${row.name}: ${row.count}x`}
                style={{
                  flex: row.count / totalSummaryCount,
                  minWidth: 6,
                  background: argbToCssHex(row.colorArgb),
                  borderRadius: 4,
                }}
              />
            ))}
          </div>
        )}

        {insightsExpanded && (
          <div className="col-gap-12">
            {uiState.dayTagSummary.length > 0 && (
              <div className="wrap-row">
                {uiState.dayTagSummary.map((row) => (
                  <TagChipPill
                    key={row.tag.id}
                    tag={row.tag}
                    trailingLabel={`(${row.count})`}
                    onClick={() => onOpenTagDetail(row.tag.id)}
                  />
                ))}
              </div>
            )}

            {uiState.dayRoutineSummary.length > 0 ? (
              <div className="filter-strip">
                {uiState.dayRoutineSummary.map((summary) => {
                  const accent = argbToCssHex(summary.colorArgb);
                  return (
                    <button
                      key={summary.name}
                      type="button"
                      className="section-card"
                      onClick={() => {
                        if (summary.routineId != null) {
                          onOpenRoutineDetail(summary.routineId);
                        }
                      }}
                      style={{
                        padding: 12,
                        textAlign: 'left',
                        minWidth: 145,
                        flexShrink: 0,
                        display: 'flex',
                        flexDirection: 'column',
                        gap: 4,
                      }}
                    >
                      <div className="row-gap-8">
                        <RoutineIcon iconKey={summary.iconKey} size={16} color={accent} />
                        <span style={{ fontWeight: 600, fontSize: 14 }}>{summary.name}</span>
                      </div>
                      <div style={{ fontWeight: 600, fontSize: 16 }}>{summary.count}x logged</div>
                      <div className="muted-text" style={{ fontSize: 12 }}>
                        {summary.avgIntervalMinutes != null
                          ? `Avg gap ${formatDurationMinutes(summary.avgIntervalMinutes)}`
                          : 'First / single log'}
                      </div>
                    </button>
                  );
                })}
              </div>
            ) : (
              <p className="muted-text" style={{ margin: 0 }}>
                No events logged for this day yet.
              </p>
            )}
          </div>
        )}
      </div>

      {/* Mode Switch + Quick Hour Jumps */}
      <div className="section-card col-gap-8" style={{ padding: 12 }}>
        <div className="segmented-bar" role="tablist">
          <button
            type="button"
            role="tab"
            aria-selected={viewMode === 'DAY_TIMELINE'}
            className={`segmented-btn ${viewMode === 'DAY_TIMELINE' ? 'active' : ''}`}
            onClick={() => setViewMode('DAY_TIMELINE')}
          >
            <Clock size={15} />
            24h Day
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={viewMode === 'CHRONO_FEED'}
            className={`segmented-btn ${viewMode === 'CHRONO_FEED' ? 'active' : ''}`}
            onClick={() => setViewMode('CHRONO_FEED')}
          >
            <List size={15} />
            Event Feed
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={viewMode === 'UPCOMING'}
            className={`segmented-btn ${viewMode === 'UPCOMING' ? 'active' : ''}`}
            onClick={() => setViewMode('UPCOMING')}
          >
            <CalendarClock size={15} />
            Upcoming
          </button>
        </div>

        {viewMode === 'DAY_TIMELINE' && (
          <div className="filter-strip" style={{ paddingBottom: 0 }}>
            {isToday && (
              <button
                type="button"
                className="btn btn-sm btn-tonal"
                style={{ minHeight: 34, flexShrink: 0 }}
                onClick={() => jumpToHour(Math.max(0, currentHour - 1))}
              >
                Now
              </button>
            )}
            {[
              [6, 'Morning'],
              [12, 'Midday'],
              [18, 'Evening'],
              [21, 'Night'],
            ].map(([hour, label]) => (
              <button
                key={hour}
                type="button"
                className="btn btn-sm btn-outlined"
                style={{ minHeight: 34, flexShrink: 0 }}
                onClick={() => jumpToHour(hour as number)}
              >
                {label}
              </button>
            ))}
            <button
              type="button"
              className={`btn btn-sm ${!showAllHours ? 'btn-tonal' : 'btn-outlined'}`}
              style={{ minHeight: 34, flexShrink: 0 }}
              onClick={() => setShowAllHours((v) => !v)}
            >
              {showAllHours ? 'Hide quiet hours' : 'Show all 24h'}
            </button>
          </div>
        )}
      </div>

      {/* Main Content */}
      {viewMode === 'UPCOMING' ? (
        <UpcomingRoutinesList
          routines={uiState.routines}
          nowMillis={uiState.nowMillis}
          use24Hour={uiState.settings.use24HourFormat}
          isToday={isToday}
          onOpenRoutine={onOpenRoutineDetail}
        />
      ) : viewMode === 'DAY_TIMELINE' ? (
        displayedHours.length === 0 ? (
          <EmptyDayCard dayLabel={dayLabel} />
        ) : (
          <div className="card" style={{ padding: '12px 14px' }}>
            {displayedHours.map((hour) => (
              <DayHourRow
                key={hour}
                hour={hour}
                logs={logsByHour.get(hour) ?? []}
                isCurrentHour={isToday && hour === currentHour}
                currentMinuteLabel={currentMinuteLabel}
                use24Hour={uiState.settings.use24HourFormat}
                tagsById={tagsById}
                expandedLogId={expandedLogId}
                onToggleExpandLog={(logId) =>
                  setExpandedLogId((cur) => (cur === logId ? null : logId))
                }
                onEditLog={(log) => setEditingLog(log)}
                onDeleteLog={(logId) => actions.deleteLog(logId)}
                onOpenRoutine={onOpenRoutineDetail}
                onTagClick={onOpenTagDetail}
              />
            ))}
          </div>
        )
      ) : uiState.dayLogs.length === 0 ? (
        <EmptyDayCard dayLabel={dayLabel} />
      ) : (
        <div className="col-gap-8">
          {uiState.dayLogs.map((log) => {
            const logTags = log.tagIdsCsv
              .split(',')
              .map((s) => Number.parseInt(s.trim(), 10))
              .map((tid) => (Number.isNaN(tid) ? undefined : tagsById.get(tid)))
              .filter((t): t is Tag => Boolean(t));
            return (
              <CollapsibleTimelineEventCard
                key={log.id}
                log={log}
                tags={logTags}
                use24Hour={uiState.settings.use24HourFormat}
                expanded={expandedLogId === log.id}
                onToggleExpand={() =>
                  setExpandedLogId((cur) => (cur === log.id ? null : log.id))
                }
                onEdit={() => setEditingLog(log)}
                onDelete={() => actions.deleteLog(log.id)}
                onOpenRoutine={onOpenRoutineDetail}
                onTagClick={onOpenTagDetail}
              />
            );
          })}
        </div>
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

const EmptyDayCard: React.FC<{ dayLabel: string }> = ({ dayLabel }) => (
  <div className="card col-gap-8" style={{ padding: 24, textAlign: 'center' }}>
    <h3 className="font-display" style={{ fontSize: 18 }}>
      No events logged for {dayLabel}
    </h3>
    <p className="muted-text" style={{ margin: 0 }}>
      Tap Log Now on any routine to record your day, or switch to Show all 24h to browse the full
      day schedule.
    </p>
  </div>
);
