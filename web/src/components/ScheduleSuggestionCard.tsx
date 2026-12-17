import React, { useMemo } from 'react';
import { Sparkles } from 'lucide-react';
import { TimeSuggestion, suggestForRoutine } from '../engine/scheduleSuggestions';
import { EventLog, Routine } from '../models/types';
import { formatDurationMinutes, formatMinuteOfDay } from '../utils/timeFormatters';

/** The new value, formatted: a time of day or a duration. */
export function suggestionTarget(s: TimeSuggestion, use24Hour: boolean): string {
  return s.kind === 'SET_TIME' || s.kind === 'LOOP_START'
    ? formatMinuteOfDay(s.toMinutes, use24Hour)
    : formatDurationMinutes(s.toMinutes);
}

/** What the card says and its button: the evidence first, then the change. */
export function suggestionText(
  s: TimeSuggestion,
  use24Hour: boolean,
  parentName: string | null,
): { lead: string; value: string; rest: string; button: string; note: string } {
  const to = suggestionTarget(s, use24Hour);
  const time = (m: number) => formatMinuteOfDay(m, use24Hour);
  const dur = (m: number) => (m === 0 ? 'no delay' : formatDurationMinutes(m));
  const base = `Based on ${s.matched} ${s.kind === 'LOOP_START' ? 'days' : s.kind === 'INTERVAL' ? 'gaps between logs' : 'logs'} over ${s.spanDays} days.`;
  switch (s.kind) {
    case 'SET_TIME':
      return {
        lead: "You've logged this around ",
        value: to,
        rest: ` on ${s.around} of the last ${s.matched} times. Move the ${time(s.fromMinutes)} time to ${to}?`,
        button: `Move to ${to}`,
        note: `${base} The missed tally starts again from the change.`,
      };
    case 'INTERVAL':
      return {
        lead: 'Your logs are typically ',
        value: `${to} apart`,
        rest: ` (${s.around} of the last ${s.matched}). Change the interval from ${dur(s.fromMinutes)} to ${to}?`,
        button: `Set to ${to}`,
        note: base,
      };
    case 'LOOP_START':
      return {
        lead: 'Your first log of the day is usually around ',
        value: to,
        rest: ` (${s.around} of the last ${s.matched} days). Start the loop at ${to} instead of ${time(s.fromMinutes)}?`,
        button: `Start at ${to}`,
        note: base,
      };
    case 'DELAY':
      return {
        lead: "You've usually logged this ",
        value: `${to} after ${parentName ?? 'its prerequisite'}`,
        rest: ` (${s.around} of the last ${s.matched}). Change the delay from ${dur(s.fromMinutes)} to ${to}?`,
        button: `Set to ${to}`,
        note: base,
      };
  }
}

/** Smart schedule suggestions for a routine, with their evidence. */
export const ScheduleSuggestionCards: React.FC<{
  routine: Routine;
  logs: EventLog[];
  parentLogs: EventLog[];
  parentName: string | null;
  dismissed: Record<string, number>;
  scheduleEditedAtMillis: number | null;
  nowMillis: number;
  use24Hour: boolean;
  onApply: (s: TimeSuggestion) => void;
  onDismiss: (s: TimeSuggestion) => void;
}> = ({ routine, logs, parentLogs, parentName, dismissed, scheduleEditedAtMillis, nowMillis, use24Hour, onApply, onDismiss }) => {
  const minute = Math.floor(nowMillis / 60_000);
  const suggestions = useMemo(
    () =>
      routine.isActive
        ? suggestForRoutine({
            routine,
            logMillis: logs.map((l) => l.loggedAtMillis),
            parentLogMillis: parentLogs.map((l) => l.loggedAtMillis),
            nowMillis: minute * 60_000,
            dismissed,
            scheduleEditedAtMillis,
          })
        : [],
    [routine, logs, parentLogs, dismissed, scheduleEditedAtMillis, minute],
  );
  if (suggestions.length === 0) return null;

  return (
    <>
      {suggestions.map((s) => {
        const t = suggestionText(s, use24Hour, parentName);
        return (
          <div
            key={s.key}
            className="card col-gap-12"
            style={{ padding: 16, borderColor: 'var(--primary)' }}
            role="region"
            aria-label="Schedule suggestion"
          >
            <div className="row-gap-8" style={{ alignItems: 'flex-start' }}>
              <Sparkles size={18} color="var(--primary)" style={{ flex: 'none', marginTop: 2 }} />
              <div className="col-gap-8">
                <span style={{ fontSize: 14 }}>
                  {t.lead}
                  <strong style={{ fontWeight: 600 }}>{t.value}</strong>
                  {t.rest}
                </span>
                <span className="muted-text" style={{ fontSize: 12 }}>
                  {t.note}
                </span>
              </div>
            </div>
            <div className="row-gap-8" style={{ justifyContent: 'flex-end' }}>
              <button type="button" className="btn btn-sm btn-text choice-chip" onClick={() => onDismiss(s)}>
                Hide for 30 Days
              </button>
              <button type="button" className="btn btn-sm btn-primary choice-chip" onClick={() => onApply(s)}>
                {t.button}
              </button>
            </div>
          </div>
        );
      })}
    </>
  );
};
