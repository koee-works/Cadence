import React from 'react';
import { Plus, X } from 'lucide-react';
import {
  GRACE_OPTIONS_MINUTES,
  MAX_TIMES_PER_DAY,
  SchedulePattern,
  SetTimesSchedule,
  formatIsoDate,
  nextSlotAfter,
} from '../engine/setTimesSchedule';
import { formatDateTimeShort, formatDurationMinutes, formatMinuteOfDay } from '../utils/timeFormatters';
import { TooltipIconButton } from './TooltipIconButton';

const PATTERNS: Array<[SchedulePattern, string]> = [
  ['DAILY', 'Every day'],
  ['DAYS_OF_WEEK', 'Days of the week'],
  ['DAYS_OF_MONTH', 'Days of the month'],
  ['EVERY_N_DAYS', 'Every few days'],
];

const WEEKDAYS = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];

const today = () => {
  const d = new Date();
  return formatIsoDate({ y: d.getFullYear(), m: d.getMonth(), d: d.getDate() });
};

const toTimeInput = (m: number) =>
  `${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`;

const fromTimeInput = (v: string): number | null => {
  const match = /^(\d{2}):(\d{2})/.exec(v);
  if (!match) return null;
  return Number(match[1]) * 60 + Number(match[2]);
};

/** What's still missing before the schedule can be saved, or null when it's complete. */
export function setTimesProblem(s: SetTimesSchedule): string | null {
  if (s.timesMinutes.length === 0) return 'Add at least one time.';
  if (!s.repeats) return s.dates.length === 0 ? 'Add at least one date.' : null;
  if (s.pattern === 'DAYS_OF_WEEK' && s.daysOfWeek === 0) return 'Pick at least one day.';
  if (s.pattern === 'DAYS_OF_MONTH' && s.daysOfMonth.length === 0) return 'Pick at least one day.';
  return null;
}

const Chip: React.FC<{
  selected: boolean;
  onClick: () => void;
  children: React.ReactNode;
  label?: string;
  square?: boolean;
}> = ({ selected, onClick, children, label, square }) => (
  <button
    type="button"
    onClick={onClick}
    aria-pressed={selected}
    aria-label={label}
    className={`btn btn-sm choice-chip${square ? ' choice-chip-square' : ''}`}
    style={{
      background: selected ? 'var(--primary-container)' : 'var(--surface-low)',
      color: selected ? 'var(--on-primary-container)' : 'var(--on-surface)',
      borderColor: selected ? 'var(--primary)' : 'var(--card-border)',
    }}
  >
    {children}
  </button>
);

export const SetTimesEditor: React.FC<{
  value: SetTimesSchedule;
  onChange: (next: SetTimesSchedule) => void;
  use24Hour: boolean;
  /** Show what's missing as an error (after a Save attempt). */
  showProblem?: boolean;
}> = ({ value: s, onChange, use24Hour, showProblem = false }) => {
  const set = (patch: Partial<SetTimesSchedule>) => onChange({ ...s, ...patch });
  const times = [...s.timesMinutes].sort((a, b) => a - b);
  const problem = setTimesProblem(s);
  const next = problem ? null : nextSlotAfter(s, Date.now());

  const addTime = () => {
    // Suggest an hour after the latest time, or 8:00 for the first.
    const last = times[times.length - 1];
    let t = last == null ? 8 * 60 : (last + 60) % 1440;
    while (times.includes(t)) t = (t + 15) % 1440;
    set({ timesMinutes: [...times, t] });
  };

  return (
    <div className="col-gap-12">
      {/* Times */}
      <div className="col-gap-8">
        <span className="field-label" id="set-times-times-label" style={{ marginBottom: 0 }}>
          Times
        </span>
        <div className="wrap-row">
          {times.map((t, i) => (
            <div
              key={`${t}-${i}`}
              className="row-gap-8 surface-low"
              style={{ padding: '0 0 0 12px', borderRadius: 'var(--r-sm)', gap: 4 }}
            >
              <input
                type="time"
                className="input-control"
                id={`set-times-time-${i}`}
                aria-labelledby={`set-times-times-label set-times-time-${i}`}
                value={toTimeInput(t)}
                style={{ border: 'none', background: 'transparent', padding: 0, minHeight: 44, width: 'auto' }}
                onChange={(e) => {
                  const m = fromTimeInput(e.target.value);
                  if (m == null) return;
                  set({ timesMinutes: times.map((x, j) => (j === i ? m : x)).filter((x, j, a) => a.indexOf(x) === j) });
                }}
              />
              <TooltipIconButton
                label={`Remove ${formatMinuteOfDay(t, use24Hour)}`}
                onClick={() => set({ timesMinutes: times.filter((_, j) => j !== i) })}
              >
                <X size={16} />
              </TooltipIconButton>
            </div>
          ))}
          {times.length < MAX_TIMES_PER_DAY && (
            <button type="button" className="btn btn-sm btn-text choice-chip" onClick={addTime}>
              <Plus size={16} />
              Add Time
            </button>
          )}
        </div>
      </div>

      {/* Repeat */}
      <div className="row-between">
        <div>
          <div style={{ fontSize: 14, fontWeight: 600 }}>Repeat</div>
          <div className="muted-text" style={{ fontSize: 12 }}>
            {s.repeats ? 'Runs on a pattern of days' : 'Runs only on the dates you pick'}
          </div>
        </div>
        <button
          type="button"
          role="switch"
          aria-checked={s.repeats}
          aria-label="Repeat"
          className={`switch-toggle ${s.repeats ? 'on' : ''}`}
          onClick={() => set({ repeats: !s.repeats })}
        >
          <span className="switch-thumb" />
        </button>
      </div>

      {s.repeats ? (
        <div className="col-gap-8">
          <span className="field-label" style={{ marginBottom: 0 }}>
            Days
          </span>
          <div className="wrap-row">
            {PATTERNS.map(([p, label]) => (
              <Chip
                key={p}
                selected={s.pattern === p}
                onClick={() =>
                  set({ pattern: p, startDate: p === 'EVERY_N_DAYS' && !s.startDate ? today() : s.startDate })
                }
              >
                {label}
              </Chip>
            ))}
          </div>

          {s.pattern === 'DAYS_OF_WEEK' && (
            <div className="wrap-row">
              {WEEKDAYS.map((name, i) => {
                const bit = 1 << i;
                return (
                  <Chip
                    key={name}
                    square
                    selected={(s.daysOfWeek & bit) !== 0}
                    onClick={() => set({ daysOfWeek: s.daysOfWeek ^ bit })}
                  >
                    {name}
                  </Chip>
                );
              })}
            </div>
          )}

          {s.pattern === 'DAYS_OF_MONTH' && (
            <div className="col-gap-8">
              <div style={{ display: 'grid', gridTemplateColumns: 'repeat(7, minmax(0, 1fr))', gap: 4 }}>
                {Array.from({ length: 31 }, (_, i) => i + 1).map((day) => (
                  <Chip
                    key={day}
                    square
                    selected={s.daysOfMonth.includes(day)}
                    onClick={() =>
                      set({
                        daysOfMonth: s.daysOfMonth.includes(day)
                          ? s.daysOfMonth.filter((d) => d !== day)
                          : [...s.daysOfMonth, day].sort((a, b) => a - b),
                      })
                    }
                  >
                    {day}
                  </Chip>
                ))}
                <div style={{ gridColumn: 'span 4', display: 'grid' }}>
                  <Chip
                    selected={s.daysOfMonth.includes(0)}
                    onClick={() =>
                      set({
                        daysOfMonth: s.daysOfMonth.includes(0)
                          ? s.daysOfMonth.filter((d) => d !== 0)
                          : [0, ...s.daysOfMonth],
                      })
                    }
                  >
                    Last day
                  </Chip>
                </div>
              </div>
              {s.daysOfMonth.some((d) => d > 28) && (
                <span className="muted-text" style={{ fontSize: 12 }}>
                  In shorter months, days that don&apos;t exist fall on the last day.
                </span>
              )}
            </div>
          )}

          {s.pattern === 'EVERY_N_DAYS' && (
            <div className="row-gap-8" style={{ flexWrap: 'wrap' }}>
              <label className="row-gap-8" style={{ fontSize: 14, fontWeight: 600 }}>
                Every
                <input
                  type="number"
                  className="input-control"
                  min={2}
                  max={365}
                  value={s.everyNDays}
                  aria-label="Number of days"
                  style={{ width: 80 }}
                  onChange={(e) => {
                    const n = Math.round(Number(e.target.value));
                    if (Number.isFinite(n)) set({ everyNDays: Math.min(365, Math.max(2, n)) });
                  }}
                />
                days, starting
              </label>
              <input
                type="date"
                className="input-control"
                aria-label="Starting date, every few days"
                value={s.startDate ?? today()}
                style={{ width: 'auto' }}
                onChange={(e) => e.target.value && set({ startDate: e.target.value })}
              />
            </div>
          )}
        </div>
      ) : (
        <div className="col-gap-8">
          <span className="field-label" id="set-times-dates-label" style={{ marginBottom: 0 }}>
            Dates
          </span>
          <div className="wrap-row">
            {[...s.dates].sort().map((d) => (
              <div
                key={d}
                className="row-gap-8 surface-low"
                style={{ padding: '0 0 0 12px', borderRadius: 'var(--r-sm)', fontSize: 14, gap: 4 }}
              >
                {new Date(`${d}T00:00`).toLocaleDateString(undefined, {
                  weekday: 'short',
                  month: 'short',
                  day: 'numeric',
                })}
                <TooltipIconButton
                  label={`Remove ${new Date(`${d}T00:00`).toLocaleDateString(undefined, { month: 'short', day: 'numeric' })}`}
                  onClick={() => set({ dates: s.dates.filter((x) => x !== d) })}
                >
                  <X size={16} />
                </TooltipIconButton>
              </div>
            ))}
            <input
              type="date"
              className="input-control"
              aria-labelledby="set-times-dates-label"
              value=""
              min={today()}
              style={{ width: 'auto' }}
              onChange={(e) => {
                const d = e.target.value;
                if (d && !s.dates.includes(d) && s.dates.length < 31) set({ dates: [...s.dates, d].sort() });
              }}
            />
          </div>
        </div>
      )}

      {/* Grace period */}
      <div className="col-gap-8">
        <span className="field-label" style={{ marginBottom: 0 }}>
          Counts as missed
        </span>
        <div className="wrap-row">
          {GRACE_OPTIONS_MINUTES.map((m) => (
            <Chip key={m} selected={s.graceMinutes === m} onClick={() => set({ graceMinutes: m })}>
              {m === 0 ? 'At next slot' : `${formatDurationMinutes(m)} late`}
            </Chip>
          ))}
        </div>
        <span className="muted-text" style={{ fontSize: 12 }}>
          Missed slots go on a tally and the routine moves on. Logging early completes the next
          slot only.
        </span>
      </div>

      <div
        id="set-times-status"
        className="surface-low"
        style={{
          padding: '12px 16px',
          borderRadius: 'var(--r-sm)',
          fontSize: 14,
          fontWeight: 600,
          color: problem && showProblem ? 'var(--error)' : undefined,
        }}
        role={problem && showProblem ? 'alert' : 'status'}
      >
        {problem
          ? showProblem
            ? problem
            : 'Finish the schedule to see the next slot.'
          : next != null
            ? `Next: ${formatDateTimeShort(next, use24Hour)}`
            : 'No upcoming slots.'}
      </div>
    </div>
  );
};
