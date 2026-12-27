import React, { useState } from 'react';
import { Sparkles } from 'lucide-react';
import {
  MIN_MATCHED_LOGS,
  MIN_SPAN_DAYS,
  SUGGESTION_LOOKBACK_DAYS,
  TimeSuggestion,
  TimingStatus,
} from '../engine/scheduleSuggestions';
import { Routine } from '../models/types';
import { argbToCssHex, argbWithAlpha } from '../utils/colorCodec';
import { readableOn } from '../utils/suggestedTiming';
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

const shortDate = (millis: number) =>
  new Date(millis).toLocaleDateString(undefined, { month: 'short', day: 'numeric' });

/** What the Suggested Timing row says when there's no suggestion to show. */
export function timingStatusText(status: TimingStatus): string | null {
  switch (status.kind) {
    case 'suggestions':
    case 'noSchedule':
      return null;
    case 'paused':
      return 'Resume this routine to get suggested timing.';
    case 'ownerOnly':
      return "On a shared profile, suggested timing shows to the profile's owner only.";
    case 'cooldown':
      return `You changed the schedule recently. Cadence will look at your logs again from ${shortDate(status.untilMillis)}.`;
    case 'hidden':
      return `You hid the suggestion until ${shortDate(status.untilMillis)}.`;
    case 'collecting': {
      const what = { logs: 'logs', gaps: 'gaps between logs', days: 'days logged', chains: 'logs after its prerequisite' }[status.unit];
      const days = status.spanDays === 1 ? 'day' : 'days';
      const gapNote = status.unit === 'gaps' ? ' Gaps much longer than usual, like overnight, don’t count.' : '';
      return `Cadence needs ${MIN_MATCHED_LOGS} ${what} over ${MIN_SPAN_DAYS} days to suggest a better time. So far: ${status.samples}, over ${status.spanDays} ${days}.${gapNote}`;
    }
    case 'varies':
      return 'Your timing varies too much to suggest one time yet. Cadence keeps checking as you log.';
    case 'matches':
      return 'Your schedule already matches when you log this. Nothing to change.';
  }
}

/** What a suggestion changes, as a short label: "Interval", "8:00 AM time", … */
export function suggestionSubject(s: TimeSuggestion, use24Hour: boolean, parentName: string | null): string {
  switch (s.kind) {
    case 'SET_TIME':
      return `${formatMinuteOfDay(s.fromMinutes, use24Hour)} time`;
    case 'INTERVAL':
      return 'Interval';
    case 'LOOP_START':
      return 'Loop start';
    case 'DELAY':
      return `Delay after ${parentName ?? 'its prerequisite'}`;
  }
}

/** The current value, formatted like suggestionTarget. */
function suggestionCurrent(s: TimeSuggestion, use24Hour: boolean): string {
  if (s.kind === 'SET_TIME' || s.kind === 'LOOP_START') return formatMinuteOfDay(s.fromMinutes, use24Hour);
  return s.kind === 'DELAY' && s.fromMinutes === 0 ? 'No delay' : formatDurationMinutes(s.fromMinutes);
}

/** The same change, reversed: what Undo applies. */
export function reverseSuggestion(s: TimeSuggestion): TimeSuggestion {
  return { ...s, fromMinutes: s.toMinutes, toMinutes: s.fromMinutes };
}

/**
 * Suggested Timing in a routine's details: one section, tinted with the routine's colour.
 * Shows each suggestion (before → after, evidence, Apply / Hide), or why there's none, and
 * an Undo line for anything applied while you're here. On-Demand routines show nothing.
 */
export const SuggestedTimingSection: React.FC<{
  routine: Routine;
  status: TimingStatus;
  parentName: string | null;
  use24Hour: boolean;
  onApply: (s: TimeSuggestion) => void;
  onDismiss: (s: TimeSuggestion) => void;
  onShowAgain: (keys: string[]) => void;
}> = ({ routine, status, parentName, use24Hour, onApply, onDismiss, onShowAgain }) => {
  // Changes applied on this visit, newest first, so each can be undone.
  const [applied, setApplied] = useState<TimeSuggestion[]>([]);
  if (status.kind === 'noSchedule') return null;

  const accent = argbToCssHex(routine.colorArgb);
  const onAccent = readableOn(accent);
  const statusText = status.kind === 'suggestions' ? null : timingStatusText(status);

  return (
    <section
      className="timing-section"
      aria-labelledby="suggested-timing-title"
      style={{
        background: argbWithAlpha(routine.colorArgb, 0.14),
        borderColor: argbWithAlpha(routine.colorArgb, 0.4),
      }}
    >
      <div className="timing-header">
        <Sparkles size={18} color={accent} aria-hidden="true" />
        <h3 id="suggested-timing-title">Suggested Timing</h3>
      </div>

      {applied.map((s) => (
        <div key={`applied-${s.key}-${s.toMinutes}`} className="timing-applied" role="status">
          <span>
            {suggestionSubject(s, use24Hour, parentName)} changed to <strong>{suggestionTarget(s, use24Hour)}</strong>.
          </span>
          <button
            type="button"
            className="btn btn-sm btn-text choice-chip"
            onClick={() => {
              onApply(reverseSuggestion(s));
              setApplied((list) => list.filter((x) => x !== s));
            }}
          >
            Undo
          </button>
        </div>
      ))}

      {status.kind === 'suggestions' &&
        status.suggestions.map((s) => {
          const t = suggestionText(s, use24Hour, parentName);
          return (
            <div key={s.key} className="timing-item">
              <span className="timing-subject">{suggestionSubject(s, use24Hour, parentName)}</span>
              <div className="timing-change" aria-label={`From ${suggestionCurrent(s, use24Hour)} to ${suggestionTarget(s, use24Hour)}`}>
                <span className="timing-from">{suggestionCurrent(s, use24Hour)}</span>
                <span aria-hidden="true" className="timing-arrow">→</span>
                <span className="timing-to">{suggestionTarget(s, use24Hour)}</span>
              </div>
              <p className="timing-body">
                {t.lead}
                <strong>{t.value}</strong>
                {t.rest}
              </p>
              <div className="timing-actions">
                <button
                  type="button"
                  className="btn btn-sm choice-chip timing-apply"
                  style={{ background: accent, color: onAccent }}
                  onClick={() => {
                    onApply(s);
                    setApplied((list) => [s, ...list]);
                  }}
                >
                  {t.button}
                </button>
                <button type="button" className="btn btn-sm btn-text choice-chip" onClick={() => onDismiss(s)}>
                  Hide for 30 Days
                </button>
              </div>
            </div>
          );
        })}

      {statusText && (
        <div className="timing-item">
          <p className="timing-body">{statusText}</p>
          {status.kind === 'hidden' && (
            <div className="timing-actions">
              <button type="button" className="btn btn-sm btn-tonal choice-chip" onClick={() => onShowAgain(status.keys)}>
                Show Again
              </button>
            </div>
          )}
        </div>
      )}

      <p className="timing-footer">
        Based on your logs from the last {SUGGESTION_LOOKBACK_DAYS} days. Recent weeks count most.
      </p>
    </section>
  );
};
