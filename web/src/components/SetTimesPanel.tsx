import React, { useState } from 'react';
import { Check, RotateCcw } from 'lucide-react';
import {
  SetTimesConfig,
  SetTimesStatus,
  SlotState,
  slotsBetween,
} from '../engine/setTimesSchedule';
import { formatClockTime, formatDateTimeShort } from '../utils/timeFormatters';
import { ConfirmDialog } from './ConfirmDialog';

const STATE_STYLE: Record<SlotState, { label: string; bg: string; fg: string }> = {
  done: { label: 'Done', bg: 'var(--primary-container)', fg: 'var(--on-primary-container)' },
  missed: { label: 'Missed', bg: 'var(--overdue-bg)', fg: 'var(--overdue-fg)' },
  due: { label: 'Due', bg: 'var(--due-soon-bg)', fg: 'var(--due-soon-fg)' },
  upcoming: { label: 'Upcoming', bg: 'var(--surface-low)', fg: 'var(--on-surface-variant)' },
};

/** Today's slots, the next slot, and the missed tally for an At Set Times routine. */
export const SetTimesPanel: React.FC<{
  schedule: SetTimesConfig;
  status: SetTimesStatus;
  nowMillis: number;
  use24Hour: boolean;
  routineName: string;
  onResetTally: () => void;
}> = ({ schedule, status, nowMillis, use24Hour, routineName, onResetTally }) => {
  const [confirmReset, setConfirmReset] = useState(false);

  const dayStart = new Date(nowMillis);
  dayStart.setHours(0, 0, 0, 0);
  const dayEnd = new Date(dayStart);
  dayEnd.setDate(dayEnd.getDate() + 1);

  // Slots evaluated so far, plus the rest of today's (all upcoming).
  const evaluated = status.slots.filter((s) => s.atMillis >= dayStart.getTime() && s.atMillis < dayEnd.getTime());
  const lastEvaluated = status.slots[status.slots.length - 1]?.atMillis ?? -Infinity;
  const laterToday = slotsBetween(schedule, nowMillis, dayEnd.getTime() - 1).filter((t) => t > lastEvaluated);
  const today = [
    ...evaluated,
    ...laterToday.map((atMillis) => ({ atMillis, state: 'upcoming' as SlotState, loggedAtMillis: null })),
  ];

  const resetAt = schedule.tallyResetAtMillis;

  return (
    <div className="col-gap-12">
      <div className="col-gap-8">
        <span className="muted-text" style={{ fontSize: 14, fontWeight: 600 }}>
          Today
        </span>
        {today.length === 0 ? (
          <span style={{ fontSize: 14 }}>No slots today.</span>
        ) : (
          <div className="wrap-row">
            {today.map((slot) => {
              const st = STATE_STYLE[slot.state];
              return (
                <span
                  key={slot.atMillis}
                  className="row-gap-8"
                  title={
                    slot.loggedAtMillis != null
                      ? `Logged ${formatClockTime(slot.loggedAtMillis, use24Hour)}`
                      : st.label
                  }
                  style={{
                    padding: '8px 12px',
                    borderRadius: 'var(--r-sm)',
                    background: st.bg,
                    color: st.fg,
                    fontSize: 14,
                    fontWeight: 600,
                    gap: 8,
                  }}
                >
                  {slot.state === 'done' && <Check size={14} />}
                  <span className="font-mono">{formatClockTime(slot.atMillis, use24Hour)}</span>
                  <span style={{ fontWeight: 400 }}>{st.label}</span>
                </span>
              );
            })}
          </div>
        )}
      </div>

      <div className="row-between" style={{ fontSize: 14 }}>
        <span className="muted-text">Next slot</span>
        <span style={{ fontWeight: 600 }}>
          {status.current
            ? formatDateTimeShort(status.current.atMillis, use24Hour)
            : 'None. All dates are past'}
        </span>
      </div>

      <div className="row-between" style={{ fontSize: 14, alignItems: 'center' }}>
        <div>
          <span className="muted-text">Missed</span>
          <div className="muted-text" style={{ fontSize: 12 }}>
            {resetAt != null ? `Since reset ${formatDateTimeShort(resetAt, use24Hour)}` : 'Since the schedule was set'}
          </div>
        </div>
        <div className="row-gap-8">
          <span
            className="font-display"
            style={{
              fontSize: 20,
              fontWeight: 600,
              color: status.missedCount > 0 ? 'var(--overdue-fg)' : 'var(--on-surface)',
            }}
          >
            {status.missedCount}
          </span>
          {status.missedCount > 0 && (
            <button
              type="button"
              className="btn btn-sm btn-outlined choice-chip"
              style={{ whiteSpace: 'nowrap' }}
              onClick={() => setConfirmReset(true)}
            >
              <RotateCcw size={16} />
              Reset Tally
            </button>
          )}
        </div>
      </div>
      <div className="muted-text" style={{ fontSize: 12 }}>
        {status.doneCount} {status.doneCount === 1 ? 'slot' : 'slots'} done in the same period
        {status.extraLogCount > 0
          ? `, plus ${status.extraLogCount} extra ${status.extraLogCount === 1 ? 'log' : 'logs'}`
          : ''}
        .
      </div>
      {confirmReset && (
        <ConfirmDialog
          title={`Reset missed tally for ${routineName}?`}
          body={`The count of ${status.missedCount} goes back to 0. Your logs stay; slots missed from now on are counted again.`}
          confirmLabel="Reset Tally"
          onConfirm={() => {
            onResetTally();
            setConfirmReset(false);
          }}
          onCancel={() => setConfirmReset(false)}
        />
      )}
    </div>
  );
};
