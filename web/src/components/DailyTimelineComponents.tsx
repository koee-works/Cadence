import React from 'react';
import { Edit3, Link2, Trash2, User } from 'lucide-react';
import { EventLog, Tag } from '../models/types';
import { argbToCssHex, argbWithAlpha } from '../utils/colorCodec';
import { RoutineIcon } from '../utils/routineIcons';
import {
  formatClockTime,
  formatDayRibbonParts,
  formatElapsedMillis,
  formatHourLabel,
} from '../utils/timeFormatters';
import { TagChipPill } from './TagChipPill';

interface DayRibbonPillProps {
  dayOffset: number;
  selected: boolean;
  eventDotColors: number[];
  onClick: () => void;
}

export const DayRibbonPill: React.FC<DayRibbonPillProps> = ({
  dayOffset,
  selected,
  eventDotColors,
  onClick,
}) => {
  const { top, bottom } = formatDayRibbonParts(dayOffset);
  return (
    <button
      type="button"
      onClick={onClick}
      style={{
        minWidth: 56,
        minHeight: 68,
        padding: '8px 6px',
        borderRadius: 'var(--r-md)',
        border: `1.5px solid ${selected ? 'var(--primary)' : 'var(--card-border)'}`,
        background: selected ? 'var(--primary-container)' : 'var(--card-surface)',
        color: selected ? 'var(--on-primary-container)' : 'var(--on-surface)',
        display: 'flex',
        flexDirection: 'column',
        alignItems: 'center',
        justifyContent: 'space-between',
        gap: 4,
        flexShrink: 0,
      }}
    >
      <span style={{ fontSize: 11, fontWeight: 700, opacity: 0.85 }}>{top}</span>
      <span className="font-display" style={{ fontSize: 17, fontWeight: 700 }}>
        {bottom}
      </span>
      <div style={{ display: 'flex', gap: 3, minHeight: 6, alignItems: 'center' }}>
        {eventDotColors.slice(0, 3).map((argb, i) => (
          <span
            key={i}
            style={{
              width: 6,
              height: 6,
              borderRadius: '50%',
              background: argbToCssHex(argb),
            }}
          />
        ))}
      </div>
    </button>
  );
};

interface CollapsibleTimelineEventCardProps {
  log: EventLog;
  tags: Tag[];
  use24Hour: boolean;
  expanded: boolean;
  onToggleExpand: () => void;
  onEdit: () => void;
  onDelete: () => void;
  onOpenRoutine?: (routineId: number) => void;
  onTagClick?: (tagId: number) => void;
}

export const CollapsibleTimelineEventCard: React.FC<CollapsibleTimelineEventCardProps> = ({
  log,
  tags,
  use24Hour,
  expanded,
  onToggleExpand,
  onEdit,
  onDelete,
  onOpenRoutine,
  onTagClick,
}) => {
  const accentHex = argbToCssHex(log.routineColorArgb);

  return (
    <div
      className="card"
      style={{
        padding: '10px 12px',
        borderLeft: `4px solid ${accentHex}`,
      }}
    >
      <div
        role="button"
        tabIndex={0}
        onClick={onToggleExpand}
        onKeyDown={(e) => {
          if (e.key === 'Enter' || e.key === ' ') {
            e.preventDefault();
            onToggleExpand();
          }
        }}
        style={{
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          gap: 10,
          cursor: 'pointer',
        }}
      >
        <div className="row-gap-12" style={{ minWidth: 0, flex: 1 }}>
          <div
            style={{
              width: 34,
              height: 34,
              borderRadius: 'var(--r-sm)',
              background: argbWithAlpha(log.routineColorArgb, 0.14),
              color: accentHex,
              display: 'inline-flex',
              alignItems: 'center',
              justifyContent: 'center',
              flexShrink: 0,
            }}
          >
            <RoutineIcon iconKey={log.routineIconSnapshot} size={18} />
          </div>
          <div style={{ minWidth: 0, flex: 1 }}>
            <div style={{ fontWeight: 700, fontSize: 14, color: 'var(--on-surface)' }}>
              {log.routineNameSnapshot}
            </div>
            <div className="row-gap-8" style={{ flexWrap: 'wrap', marginTop: 2 }}>
              <span className="font-mono muted-text" style={{ fontSize: 12 }}>
                {formatClockTime(log.loggedAtMillis, use24Hour)}
              </span>
              {log.elapsedSincePreviousMillis != null && (
                <span className="muted-text" style={{ fontSize: 12 }}>
                  • +{formatElapsedMillis(log.elapsedSincePreviousMillis)} gap
                </span>
              )}
              {log.loggedByName && (
                <span
                  className="muted-text"
                  style={{ fontSize: 12, display: 'inline-flex', alignItems: 'center', gap: 3 }}
                >
                  <User size={11} />
                  {log.loggedByName}
                </span>
              )}
            </div>
          </div>
        </div>

        <button
          type="button"
          className="icon-btn"
          style={{ minWidth: 36, minHeight: 36 }}
          onClick={(e) => {
            e.stopPropagation();
            onEdit();
          }}
          aria-label={`Edit ${log.routineNameSnapshot}`}
          title="Edit time or note"
        >
          <Edit3 size={15} />
        </button>
      </div>

      {!expanded && log.note.trim().length > 0 && (
        <p className="muted-text" style={{ margin: '6px 0 0', fontSize: 12 }}>
          {log.note}
        </p>
      )}

      {expanded && (
        <div
          className="col-gap-8"
          style={{
            marginTop: 10,
            paddingTop: 10,
            borderTop: '1px solid var(--card-border)',
          }}
        >
          {log.note.trim().length > 0 && (
            <p style={{ margin: 0, fontSize: 13 }}>{log.note}</p>
          )}
          {log.triggeredByRoutineName && (
            <div className="muted-text row-gap-8" style={{ fontSize: 12 }}>
              <Link2 size={13} />
              <span>Triggered after {log.triggeredByRoutineName}</span>
            </div>
          )}
          {log.triggeredDownstreamNames.trim().length > 0 && (
            <div className="muted-text row-gap-8" style={{ fontSize: 12 }}>
              <Link2 size={13} />
              <span>Started: {log.triggeredDownstreamNames}</span>
            </div>
          )}
          {tags.length > 0 && (
            <div className="wrap-row">
              {tags.map((tag) => (
                <TagChipPill
                  key={tag.id}
                  tag={tag}
                  onClick={onTagClick ? () => onTagClick(tag.id) : undefined}
                />
              ))}
            </div>
          )}
          <div className="row-between" style={{ marginTop: 2 }}>
            <div className="row-gap-8">
              <button type="button" className="btn btn-sm btn-outlined" onClick={onEdit}>
                <Edit3 size={14} />
                Edit Time / Note
              </button>
              {log.routineId != null && onOpenRoutine && (
                <button
                  type="button"
                  className="btn btn-sm btn-text"
                  onClick={() => onOpenRoutine(log.routineId!)}
                >
                  Open Routine
                </button>
              )}
            </div>
            <button
              type="button"
              className="icon-btn"
              style={{ color: 'var(--error)' }}
              onClick={onDelete}
              aria-label="Delete log"
              title="Delete log"
            >
              <Trash2 size={16} />
            </button>
          </div>
        </div>
      )}
    </div>
  );
};

interface DayHourRowProps {
  hour: number;
  logs: EventLog[];
  isCurrentHour: boolean;
  currentMinuteLabel: string;
  use24Hour: boolean;
  tagsById: Map<number, Tag>;
  expandedLogId: number | null;
  onToggleExpandLog: (logId: number) => void;
  onEditLog: (log: EventLog) => void;
  onDeleteLog: (logId: number) => void;
  onOpenRoutine: (routineId: number) => void;
  onTagClick: (tagId: number) => void;
}

export const DayHourRow: React.FC<DayHourRowProps> = ({
  hour,
  logs,
  isCurrentHour,
  currentMinuteLabel,
  use24Hour,
  tagsById,
  expandedLogId,
  onToggleExpandLog,
  onEditLog,
  onDeleteLog,
  onOpenRoutine,
  onTagClick,
}) => {
  const hasLogs = logs.length > 0;
  const dotColor = hasLogs
    ? argbToCssHex(logs[0].routineColorArgb)
    : isCurrentHour
      ? 'var(--primary)'
      : 'var(--outline-variant)';

  return (
    <div id={`timeline-hour-${hour}`} className="day-hour-row">
      <div
        className="font-mono"
        style={{
          fontSize: 12,
          fontWeight: isCurrentHour || hasLogs ? 700 : 500,
          color: isCurrentHour
            ? 'var(--primary)'
            : hasLogs
              ? 'var(--on-surface)'
              : 'var(--on-surface-variant)',
          paddingTop: 6,
          paddingRight: 8,
          textAlign: 'right',
        }}
      >
        {formatHourLabel(hour, use24Hour)}
      </div>

      <div className="hour-rail-col">
        <div
          className="hour-rail-dot"
          style={{
            background: dotColor,
            width: isCurrentHour || hasLogs ? 10 : 6,
            height: isCurrentHour || hasLogs ? 10 : 6,
            marginTop: 10,
          }}
        />
        <div className="hour-rail-line" />
      </div>

      <div style={{ padding: '4px 0 12px 10px', minWidth: 0 }}>
        {isCurrentHour && (
          <div
            style={{
              display: 'flex',
              alignItems: 'center',
              gap: 8,
              marginBottom: hasLogs ? 8 : 0,
            }}
          >
            <span
              className="font-mono"
              style={{
                fontSize: 11,
                fontWeight: 700,
                color: 'var(--primary)',
                background: 'var(--primary-container)',
                padding: '2px 8px',
                borderRadius: 'var(--r-pill)',
              }}
            >
              Now • {currentMinuteLabel}
            </span>
            <div style={{ flex: 1, height: 1.5, background: 'var(--primary)', opacity: 0.45 }} />
          </div>
        )}

        {hasLogs ? (
          <div className="col-gap-8">
            {logs.map((log) => {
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
                  use24Hour={use24Hour}
                  expanded={expandedLogId === log.id}
                  onToggleExpand={() => onToggleExpandLog(log.id)}
                  onEdit={() => onEditLog(log)}
                  onDelete={() => onDeleteLog(log.id)}
                  onOpenRoutine={onOpenRoutine}
                  onTagClick={onTagClick}
                />
              );
            })}
          </div>
        ) : (
          !isCurrentHour && (
            <div style={{ height: 22 }} />
          )
        )}
      </div>
    </div>
  );
};
