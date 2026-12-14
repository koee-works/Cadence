import React, { useMemo } from 'react';
import { Sparkles } from 'lucide-react';
import { TimeSuggestion, suggestSetTimes } from '../engine/scheduleSuggestions';
import { EventLog, Routine } from '../models/types';
import { formatMinuteOfDay } from '../utils/timeFormatters';

/** Smart schedule suggestions for an At Set Times routine, with their evidence. */
export const ScheduleSuggestionCards: React.FC<{
  routine: Routine;
  logs: EventLog[];
  dismissed: Record<string, number>;
  nowMillis: number;
  use24Hour: boolean;
  onApply: (s: TimeSuggestion) => void;
  onDismiss: (s: TimeSuggestion) => void;
}> = ({ routine, logs, dismissed, nowMillis, use24Hour, onApply, onDismiss }) => {
  const minute = Math.floor(nowMillis / 60_000);
  const suggestions = useMemo(
    () =>
      routine.ruleType === 'SET_TIMES' && routine.setTimes
        ? suggestSetTimes(
            routine.syncUuid,
            routine.setTimes,
            routine.createdAtMillis,
            logs.map((l) => l.loggedAtMillis),
            minute * 60_000,
            dismissed,
          )
        : [],
    [routine, logs, dismissed, minute],
  );
  if (suggestions.length === 0) return null;

  return (
    <>
      {suggestions.map((s) => {
        const to = formatMinuteOfDay(s.toMinutes, use24Hour);
        const from = formatMinuteOfDay(s.fromMinutes, use24Hour);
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
                  You&apos;ve logged this around <strong>{to}</strong> on {s.around} of the last {s.matched}{' '}
                  times. Move the {from} time to {to}?
                </span>
                <span className="muted-text" style={{ fontSize: 12 }}>
                  Based on {s.matched} logs over {s.spanDays} days. The missed tally starts again from the change.
                </span>
              </div>
            </div>
            <div className="row-gap-8" style={{ justifyContent: 'flex-end' }}>
              <button type="button" className="btn btn-sm btn-text" onClick={() => onDismiss(s)}>
                Not Now
              </button>
              <button type="button" className="btn btn-sm btn-primary" onClick={() => onApply(s)}>
                Move to {to}
              </button>
            </div>
          </div>
        );
      })}
    </>
  );
};
