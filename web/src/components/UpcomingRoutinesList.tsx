import React, { useMemo } from 'react';
import { ChevronRight } from 'lucide-react';
import { UPCOMING_GROUP_LABELS, UpcomingGroup, groupUpcoming } from '../engine/upcoming';
import { RoutineItemUi } from '../models/types';
import { argbToCssHex, argbWithAlpha } from '../utils/colorCodec';
import { RoutineIcon } from '../utils/routineIcons';
import { formatClockTime, formatCountdown } from '../utils/timeFormatters';

/** When the routine is next due, in words that fit its group. */
function whenText(item: RoutineItemUi, group: UpcomingGroup, nowMillis: number, use24Hour: boolean): string {
  const due = item.effectiveDueMillis;
  if (group === 'WAITING' || due == null) {
    return item.dependsOnRoutine ? `After ${item.dependsOnRoutine.name}` : 'Starts after its next log';
  }
  const clock = formatClockTime(due, use24Hour);
  const span = formatCountdown(due, nowMillis, false).replace(/^Overdue /, '');
  switch (group) {
    case 'OVERDUE':
      return `Due ${clock} · ${span} overdue`;
    case 'NEXT_HOUR':
    case 'LATER_TODAY':
      return `Due ${clock} · in ${span}`;
    case 'TOMORROW':
      return `Tomorrow · ${clock}`;
    default:
      return `${new Date(due).toLocaleDateString(undefined, { weekday: 'short', month: 'short', day: 'numeric' })} · ${clock}`;
  }
}

/**
 * Summary's Upcoming view: active routines grouped by when they're next due, counted from
 * now. On-Demand and paused routines aren't listed.
 */
export const UpcomingRoutinesList: React.FC<{
  routines: RoutineItemUi[];
  nowMillis: number;
  use24Hour: boolean;
  isToday: boolean;
  onOpenRoutine: (id: number) => void;
}> = ({ routines, nowMillis, use24Hour, isToday, onOpenRoutine }) => {
  const minute = Math.floor(nowMillis / 60_000);
  const groups = useMemo(
    () =>
      groupUpcoming(
        routines,
        (r) => ({
          dueMillis: r.effectiveDueMillis,
          urgency: r.urgency,
          isActive: r.routine.isActive,
          ruleType: r.routine.ruleType,
          name: r.routine.name,
        }),
        minute * 60_000,
      ),
    [routines, minute],
  );

  return (
    <div className="col-gap-16">
      {!isToday && (
        <p className="muted-text" style={{ margin: 0, fontSize: 14 }}>
          Upcoming always counts from now, whichever day is selected.
        </p>
      )}
      {groups.length === 0 ? (
        <div className="card col-gap-8" style={{ padding: 16 }}>
          <span style={{ fontSize: 16, fontWeight: 600 }}>Nothing coming up</span>
          <span className="muted-text" style={{ fontSize: 14, maxWidth: '70ch' }}>
            Routines with a schedule show here with their next due time. On-Demand and paused routines aren’t listed.
          </span>
        </div>
      ) : (
        groups.map(({ group, items }) => (
          <section key={group} className="col-gap-8" aria-labelledby={`upcoming-${group}`}>
            <h3
              id={`upcoming-${group}`}
              style={{
                fontSize: 14,
                color: group === 'OVERDUE' ? 'var(--overdue-fg)' : 'var(--on-surface-variant)',
              }}
            >
              {UPCOMING_GROUP_LABELS[group]} · {items.length}
            </h3>
            <div className="card" style={{ padding: 4 }}>
              {items.map((item) => {
                const accent = argbToCssHex(item.routine.colorArgb);
                return (
                  <button
                    key={item.routine.id}
                    type="button"
                    className="upcoming-row"
                    onClick={() => onOpenRoutine(item.routine.id)}
                    aria-label={`${item.routine.name}, ${whenText(item, group, nowMillis, use24Hour)}. Open details`}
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
                      <span
                        style={{
                          fontSize: 14,
                          color: group === 'OVERDUE' ? 'var(--overdue-fg)' : 'var(--on-surface-variant)',
                        }}
                      >
                        {whenText(item, group, nowMillis, use24Hour)}
                      </span>
                    </span>
                    <ChevronRight size={18} aria-hidden="true" color="var(--on-surface-variant)" />
                  </button>
                );
              })}
            </div>
          </section>
        ))
      )}
    </div>
  );
};
