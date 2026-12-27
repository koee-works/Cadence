import React from 'react';
import {
  Sparkles,
  ArrowUpRight,
  Check,
  ChevronDown,
  ChevronUp,
  Clock,
  Edit3,
  Link2,
} from 'lucide-react';
import { describeSetTimes } from '../engine/setTimesSchedule';
import { RoutineItemUi } from '../models/types';
import { argbToCssHex, argbWithAlpha } from '../utils/colorCodec';
import {
  formatClockTime,
  formatCountdown,
  formatDurationMinutes,
  formatRelativeAgo,
} from '../utils/timeFormatters';
import { CadenceArcProgressRing } from './CadenceArcProgressRing';
import { TagChipPill } from './TagChipPill';
import { UrgencyPill } from './UrgencyPill';

interface RoutineTimerCardProps {
  item: RoutineItemUi;
  nowMillis: number;
  use24Hour: boolean;
  showSeconds: boolean;
  defaultSnoozeMinutes: number;
  expanded: boolean;
  onToggleExpand: () => void;
  onQuickLog: () => void;
  onQuickLogWithNote: () => void;
  onSnooze: () => void;
  onOpenDetail: () => void;
  onTagClick?: (tagId: number) => void;
  /** A Suggested Timing suggestion is ready in this routine's details. */
  suggestionReady?: boolean;
}

export const RoutineTimerCard: React.FC<RoutineTimerCardProps> = ({
  item,
  nowMillis,
  use24Hour,
  showSeconds,
  defaultSnoozeMinutes,
  expanded,
  onToggleExpand,
  onQuickLog,
  onQuickLogWithNote,
  onSnooze,
  onOpenDetail,
  onTagClick,
  suggestionReady = false,
}) => {
  const { routine, tags, dependsOnRoutine, downstreamRoutines, urgency, progressFraction, effectiveDueMillis, todayCount } =
    item;

  const isPaused = !routine.isActive;
  const isWaiting = urgency === 'WAITING_DEPENDENCY';
  const showSnooze = urgency === 'OVERDUE' || urgency === 'DUE_SOON';

  const ruleSubtitle = (() => {
    switch (routine.ruleType) {
      case 'AFTER_COMPLETION':
        return `Every ${formatDurationMinutes(routine.intervalMinutes)} after log`;
      case 'DAILY_LOOP':
        return `Daily loop • every ${formatDurationMinutes(routine.intervalMinutes)}`;
      case 'AFTER_DEPENDENCY':
        return dependsOnRoutine
          ? routine.dependencyDelayMinutes > 0
            ? `${formatDurationMinutes(routine.dependencyDelayMinutes)} after ${dependsOnRoutine.name}`
            : `Follows ${dependsOnRoutine.name}`
          : 'Dependent step';
      case 'MANUAL_ONLY':
        return 'Log anytime';
      case 'SET_TIMES':
        return routine.setTimes ? describeSetTimes(routine.setTimes, use24Hour) : 'At set times';
    }
  })();

  const borderTint =
    urgency === 'OVERDUE'
      ? 'var(--overdue-fg)'
      : urgency === 'DUE_SOON'
        ? 'var(--due-soon-fg)'
        : undefined;

  return (
    <div
      className="card"
      style={{
        padding: 16,
        borderColor: borderTint ? `${borderTint}44` : 'var(--card-border)',
        opacity: isPaused ? 0.72 : 1,
      }}
    >
      <div
        role="button"
        tabIndex={0}
        aria-expanded={expanded}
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
          gap: 12,
          cursor: 'pointer',
          textAlign: 'left',
        }}
      >
        <CadenceArcProgressRing
          progress={progressFraction}
          colorArgb={routine.colorArgb}
          iconKey={routine.iconKey}
          size={expanded ? 56 : 48}
          strokeWidth={expanded ? 5 : 4}
          isPaused={isPaused}
          isWaiting={isWaiting}
        />

        <div style={{ flex: 1, minWidth: 0 }}>
          <div className="row-gap-8" style={{ minWidth: 0 }}>
            <div
              className="font-display"
              style={{
                fontSize: 16,
                fontWeight: 600,
                color: 'var(--on-surface)',
                overflow: 'hidden',
                textOverflow: 'ellipsis',
                whiteSpace: 'nowrap',
                minWidth: 0,
              }}
            >
              {routine.name}
            </div>
            {suggestionReady && (
              <span className="suggestion-hint" title="Suggested timing ready in details" role="img" aria-label="Suggested timing ready">
                <Sparkles size={14} color={argbToCssHex(routine.colorArgb)} aria-hidden="true" />
              </span>
            )}
          </div>

          <div
            style={{
              display: 'flex',
              alignItems: 'baseline',
              gap: 8,
              flexWrap: 'wrap',
              marginTop: 4,
            }}
          >
            {effectiveDueMillis != null && routine.isActive ? (
              <>
                {(() => {
                  const overdue = effectiveDueMillis < nowMillis;
                  const span = formatCountdown(effectiveDueMillis, nowMillis, showSeconds).replace(/^Overdue /, '');
                  const color =
                    urgency === 'OVERDUE'
                      ? 'var(--overdue-fg)'
                      : urgency === 'DUE_SOON'
                        ? 'var(--due-soon-fg)'
                        : 'var(--primary)';
                  // Label and time are separate unbreakable pieces, so a narrow card wraps
                  // between them instead of through them.
                  return (
                    <span className="font-mono" style={{ fontSize: 14, fontWeight: 600, color, display: 'contents' }}>
                      <span style={{ whiteSpace: 'nowrap' }}>{overdue ? 'Overdue' : 'In'}</span>
                      <span style={{ whiteSpace: 'nowrap' }}>{span}</span>
                    </span>
                  );
                })()}
                <span className="muted-text" style={{ whiteSpace: 'nowrap' }}>
                  Due {formatClockTime(effectiveDueMillis, use24Hour)}
                </span>
              </>
            ) : (
              <>
                <UrgencyPill urgency={urgency} ruleType={routine.ruleType} />
                <span className="muted-text">{ruleSubtitle}</span>
              </>
            )}
            {todayCount > 0 && (
              <span
                className="count-badge"
                style={{
                  background: argbWithAlpha(routine.colorArgb, 0.14),
                  color: argbToCssHex(routine.colorArgb),
                  whiteSpace: 'nowrap',
                }}
              >
                {todayCount}× today
              </span>
            )}
            {(item.setTimesStatus?.missedCount ?? 0) > 0 && (
              <span
                className="count-badge"
                style={{ background: 'var(--overdue-bg)', color: 'var(--overdue-fg)', whiteSpace: 'nowrap' }}
                title="Missed slots since the tally was last reset"
              >
                {item.setTimesStatus!.missedCount} missed
              </span>
            )}
          </div>
        </div>

        <div className="row-gap-8" style={{ flexShrink: 0 }}>
          <button
            type="button"
            className="icon-btn icon-btn-tonal"
            onClick={(e) => {
              e.stopPropagation();
              onQuickLog();
            }}
            onKeyDown={(e) => e.stopPropagation()}
            aria-label={`Log ${routine.name}`}
            title={`Log ${routine.name}`}
          >
            <Check size={20} />
          </button>
<span aria-hidden="true" style={{ display: 'inline-flex', color: 'var(--on-surface-variant)' }}>
            {expanded ? <ChevronUp size={20} /> : <ChevronDown size={20} />}
          </span>
        </div>
      </div>

      {expanded && (
        <div
          className="col-gap-12"
          style={{
            marginTop: 14,
            paddingTop: 14,
            borderTop: '1px solid var(--card-border)',
          }}
        >
          <div className="row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
            <div className="row-gap-8">
              <UrgencyPill urgency={urgency} ruleType={routine.ruleType} />
              <span className="muted-text">{ruleSubtitle}</span>
            </div>
            {routine.lastLoggedAtMillis != null && (
              <span className="muted-text">
                Last: {formatRelativeAgo(routine.lastLoggedAtMillis, nowMillis)} (
                {formatClockTime(routine.lastLoggedAtMillis, use24Hour)})
              </span>
            )}
          </div>

          {routine.ruleType === 'AFTER_DEPENDENCY' && dependsOnRoutine && (
            <div
              style={{
                background: 'var(--waiting-bg)',
                color: 'var(--waiting-fg)',
                borderRadius: 'var(--r-sm)',
                padding: '9px 12px',
                display: 'flex',
                alignItems: 'center',
                gap: 8,
                fontSize: 14,
                fontWeight: 600,
              }}
            >
              <Link2 size={16} />
              <span>
                {effectiveDueMillis != null
                  ? `Triggered by ${dependsOnRoutine.name} — ready at ${formatClockTime(effectiveDueMillis, use24Hour)}`
                  : `Starts automatically ${routine.dependencyDelayMinutes > 0 ? `${formatDurationMinutes(routine.dependencyDelayMinutes)} after` : 'when'} ${dependsOnRoutine.name} is logged`}
              </span>
            </div>
          )}

          {downstreamRoutines.length > 0 && (
            <div
              className="row-gap-8"
              style={{
                fontSize: 12,
                color: 'var(--primary)',
                fontWeight: 600,
              }}
            >
              <Link2 size={14} />
              <span>Starts {downstreamRoutines.map((d) => d.name).join(', ')}</span>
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

          {routine.notes.trim().length > 0 && (
            <p className="muted-text" style={{ margin: 0 }}>
              {routine.notes}
            </p>
          )}

          <div className="wrap-row" style={{ alignItems: 'center', justifyContent: 'space-between' }}>
            <div className="wrap-row">
              <button type="button" className="btn btn-primary btn-sm" onClick={onQuickLog}>
                <Check size={16} />
                {downstreamRoutines.length > 0
                  ? `Log & Start ${downstreamRoutines.length}`
                  : 'Log Now'}
              </button>
              <button
                type="button"
                className="btn btn-tonal btn-sm"
                onClick={onQuickLogWithNote}
              >
                <Edit3 size={15} />
                Log w/ Note &amp; Time
              </button>
              {showSnooze && (
                <button type="button" className="btn btn-outlined btn-sm" onClick={onSnooze}>
                  <Clock size={15} />
                  Snooze {defaultSnoozeMinutes}m
                </button>
              )}
            </div>

            <button type="button" className="btn btn-text btn-sm" onClick={onOpenDetail}>
              Open details
              <ArrowUpRight size={15} />
            </button>
          </div>
        </div>
      )}
    </div>
  );
};
