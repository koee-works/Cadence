import React, { useMemo } from 'react';
import { OccurrenceStatus, projectUpcoming, upcomingHours } from '../engine/upcoming';
import { RoutineItemUi } from '../models/types';
import { argbToCssHex, argbWithAlpha } from '../utils/colorCodec';
import { RoutineIcon } from '../utils/routineIcons';
import { formatClockTime, formatCountdown, formatHourLabel } from '../utils/timeFormatters';

const STATUS_LABEL: Record<OccurrenceStatus, string> = { OVERDUE: 'Overdue', NEXT: 'Next', PROJECTED: 'Projected' };

/**
 * Summary's Upcoming view: the next 24 hours laid out like 24h Day, with every expected
 * occurrence if each is logged on time. Overdue ones sit in their own row at the top.
 */
export const UpcomingTimeline: React.FC<{
  routines: RoutineItemUi[];
  nowMillis: number;
  use24Hour: boolean;
  isToday: boolean;
  onOpenRoutine: (id: number) => void;
}> = ({ routines, nowMillis, use24Hour, isToday, onOpenRoutine }) => {
  const minute = Math.floor(nowMillis / 60_000);
  const byId = useMemo(() => new Map(routines.map((r) => [r.routine.id, r])), [routines]);
  const rows = useMemo(() => {
    const now = minute * 60_000;
    const occurrences = projectUpcoming(
      routines.map((r) => ({
        id: r.routine.id,
        ruleType: r.routine.ruleType,
        isActive: r.routine.isActive,
        urgency: r.urgency,
        dueMillis: r.effectiveDueMillis,
        intervalMinutes: r.routine.intervalMinutes,
        loopWindowStartMinutes: r.routine.loopWindowStartMinutes,
        loopWindowEndMinutes: r.routine.loopWindowEndMinutes,
        setTimes: r.routine.setTimes ?? null,
        dependsOnId: r.routine.dependsOnRoutineId,
        dependencyDelayMinutes: r.routine.dependencyDelayMinutes,
      })),
      now,
    );
    return upcomingHours(occurrences, now);
  }, [routines, minute]);
  const nothing = rows.every((r) => r.occurrences.length === 0);

  return (
    <div>
      {!isToday && (
        <p className="muted-text" style={{ margin: '0 0 16px', fontSize: 14 }}>
          Upcoming always shows the next 24 hours from now, whichever day is selected.
        </p>
      )}
      {rows.map((row) => {
        const overdueRow = row.hourStartMillis == null;
        const hour = overdueRow ? -1 : new Date(row.hourStartMillis!).getHours();
        const isNowHour = !overdueRow && row.hourStartMillis! <= nowMillis && nowMillis < row.hourStartMillis! + 3_600_000;
        const has = row.occurrences.length > 0;
        const first = has ? byId.get(row.occurrences[0].routineId) : undefined;
        const dot = overdueRow
          ? 'var(--overdue-fg)'
          : isNowHour
            ? 'var(--primary)'
            : first
              ? argbToCssHex(first.routine.colorArgb)
              : 'var(--outline-variant)';
        return (
          <React.Fragment key={row.hourStartMillis ?? 'overdue'}>
            {row.startsNewDay && (
              <div className="upcoming-day-divider" role="separator">
                Tomorrow · {new Date(row.hourStartMillis!).toLocaleDateString(undefined, { weekday: 'short', month: 'short', day: 'numeric' })}
              </div>
            )}
            <section className="day-hour-row" aria-label={overdueRow ? 'Overdue' : formatHourLabel(hour, use24Hour)}>
              <div
                className="font-mono"
                style={{
                  fontSize: 12,
                  fontWeight: 600,
                  color: overdueRow ? 'var(--overdue-fg)' : isNowHour ? 'var(--primary)' : 'var(--on-surface)',
                  paddingTop: 8,
                  paddingRight: 8,
                  textAlign: 'right',
                }}
              >
                {overdueRow ? 'Overdue' : formatHourLabel(hour, use24Hour)}
              </div>
              <div className="hour-rail-col">
                <div className="hour-rail-dot" style={{ background: dot, width: 10, height: 10, marginTop: 12 }} />
                <div className="hour-rail-line" />
              </div>
              <div className="col-gap-8" style={{ padding: '4px 0 16px 8px', minWidth: 0 }}>
                {isNowHour && (
                  <div className="row-gap-8">
                    <span className="upcoming-now font-mono">Now · {formatClockTime(nowMillis, use24Hour)}</span>
                    <div style={{ flex: 1, height: 2, background: 'var(--primary)', opacity: 0.45 }} />
                  </div>
                )}
                {row.occurrences.map((o) => {
                  const item = byId.get(o.routineId);
                  if (!item) return null;
                  const accent = argbToCssHex(item.routine.colorArgb);
                  const clock = formatClockTime(o.atMillis, use24Hour);
                  const detail =
                    o.status === 'OVERDUE'
                      ? `Due ${clock} · ${formatCountdown(o.atMillis, nowMillis, false).replace(/^Overdue /, '')} overdue`
                      : clock;
                  return (
                    <button
                      key={`${o.routineId}-${o.atMillis}`}
                      type="button"
                      className={`upcoming-event upcoming-${o.status.toLowerCase()}`}
                      onClick={() => onOpenRoutine(o.routineId)}
                      aria-label={`${item.routine.name}, ${STATUS_LABEL[o.status]}, ${detail}. Open details`}
                    >
                      <span
                        aria-hidden="true"
                        className="upcoming-icon"
                        style={{ background: argbWithAlpha(item.routine.colorArgb, 0.16), color: accent }}
                      >
                        <RoutineIcon iconKey={item.routine.iconKey} size={16} color={accent} />
                      </span>
                      <span className="col-gap-4" style={{ flex: 1, minWidth: 0, textAlign: 'left' }}>
                        <span className="upcoming-name">{item.routine.name}</span>
                        {/* Status sits beside the time so the name keeps the whole line. */}
                        <span className="upcoming-meta">
                          <span className="upcoming-detail">{detail}</span>
                          <span className="upcoming-status">{STATUS_LABEL[o.status]}</span>
                        </span>
                      </span>
                    </button>
                  );
                })}
              </div>
            </section>
          </React.Fragment>
        );
      })}
      <p className="muted-text" style={{ margin: '8px 0 0', fontSize: 12, maxWidth: '70ch' }}>
        {nothing
          ? 'Nothing due in the next 24 hours. On-Demand and paused routines aren’t shown.'
          : 'Projected times assume each one is logged on time. On-Demand and paused routines aren’t shown.'}
      </p>
    </div>
  );
};
