import React, { useMemo, useState } from 'react';
import { Clock, Info, X } from 'lucide-react';
import {
  computeDependencyTriggeredDue,
  computeNextDueAfterLog,
} from '../engine/scheduleEngine';
import { EventLog, Routine } from '../models/types';
import { formatClockTime, formatRelativeAgo } from '../utils/timeFormatters';

interface EditCompletedLogDialogProps {
  log: EventLog;
  routine: Routine | null;
  downstreamRoutines: Routine[];
  isLatestForRoutine: boolean;
  nowMillis: number;
  use24Hour: boolean;
  onDismiss: () => void;
  onSave: (newLoggedAtMillis: number, newNote: string) => void;
}

const NUDGES = [-30, -15, -5, 5, 15];

function toTimeInputValue(millis: number): string {
  const d = new Date(millis);
  return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
}

export const EditCompletedLogDialog: React.FC<EditCompletedLogDialogProps> = ({
  log,
  routine,
  downstreamRoutines,
  isLatestForRoutine,
  nowMillis,
  use24Hour,
  onDismiss,
  onSave,
}) => {
  const [editedMillis, setEditedMillis] = useState<number>(log.loggedAtMillis);
  const [note, setNote] = useState<string>(log.note);

  const isInFuture = editedMillis > nowMillis + 30_000;

  const impactPreview = useMemo(() => {
    if (!isLatestForRoutine || !routine) return null;
    const impacts: string[] = [];
    if (
      routine.isActive &&
      routine.nextDueAtMillis != null &&
      (routine.ruleType === 'AFTER_COMPLETION' || routine.ruleType === 'DAILY_LOOP')
    ) {
      const nextDue = computeNextDueAfterLog(routine, editedMillis);
      if (nextDue != null) {
        impacts.push(`${routine.name} next due -> ${formatClockTime(nextDue, use24Hour)}`);
      }
    }
    for (const child of downstreamRoutines) {
      if (
        child.isActive &&
        child.ruleType === 'AFTER_DEPENDENCY' &&
        child.nextDueAtMillis != null
      ) {
        const childDue = computeDependencyTriggeredDue(child, editedMillis);
        if (childDue != null) {
          impacts.push(`${child.name} next due -> ${formatClockTime(childDue, use24Hour)}`);
        }
      }
    }
    return impacts.length > 0 ? impacts : null;
  }, [downstreamRoutines, editedMillis, isLatestForRoutine, routine, use24Hour]);

  const handleTimeChange = (value: string) => {
    const [hh, mm] = value.split(':').map((x) => Number.parseInt(x, 10));
    if (Number.isNaN(hh) || Number.isNaN(mm)) return;
    const updated = new Date(editedMillis);
    updated.setHours(hh, mm, 0, 0);
    setEditedMillis(updated.getTime());
  };

  return (
    <div
      className="modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-label={`Edit ${log.routineNameSnapshot} log`}
    >
      <div className="modal-panel">
        <div className="row-between">
          <div>
            <h3 className="font-display" style={{ fontSize: 20 }}>
              Edit Completion Log
            </h3>
            <p className="muted-text" style={{ margin: '2px 0 0' }}>
              {log.routineNameSnapshot}
              {log.loggedByName ? ` • by ${log.loggedByName}` : ''}
            </p>
          </div>
          <button type="button" className="icon-btn" onClick={onDismiss} aria-label="Close">
            <X size={20} />
          </button>
        </div>

        <div className="surface-low" style={{ padding: 14 }}>
          <div className="row-between">
            <div>
              <div className="font-mono" style={{ fontSize: 24, fontWeight: 700, color: 'var(--primary)' }}>
                {formatClockTime(editedMillis, use24Hour)}
              </div>
              <div className="muted-text">{formatRelativeAgo(editedMillis, nowMillis)}</div>
            </div>
            <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
              <Clock size={16} color="var(--on-surface-variant)" />
              <input
                type="time"
                aria-label="Set time"
                className="input-control font-mono"
                style={{ width: 'auto', padding: '7px 10px' }}
                value={toTimeInputValue(editedMillis)}
                onChange={(e) => handleTimeChange(e.target.value)}
              />
            </div>
          </div>

          <div className="wrap-row" style={{ marginTop: 12 }}>
            {NUDGES.map((delta) => (
              <button
                key={delta}
                type="button"
                className="btn btn-sm btn-outlined font-mono"
                style={{ minHeight: 34, padding: '0 11px' }}
                onClick={() => setEditedMillis((m) => m + delta * 60_000)}
              >
                {delta > 0 ? `+${delta}m` : `${delta}m`}
              </button>
            ))}
          </div>

          {isInFuture && (
            <p
              style={{
                margin: '10px 0 0',
                fontSize: 12,
                fontWeight: 700,
                color: 'var(--error)',
              }}
            >
              Completion time cannot be in the future.
            </p>
          )}
        </div>

        {impactPreview && (
          <div
            style={{
              background: 'var(--primary-container)',
              color: 'var(--on-primary-container)',
              borderRadius: 'var(--r-sm)',
              padding: 12,
              display: 'flex',
              gap: 10,
              alignItems: 'flex-start',
            }}
          >
            <Info size={18} style={{ flexShrink: 0, marginTop: 2 }} />
            <div style={{ fontSize: 13 }}>
              <div style={{ fontWeight: 700, marginBottom: 2 }}>Adjusts active timer</div>
              {impactPreview.map((line) => (
                <div key={line}>{line}</div>
              ))}
            </div>
          </div>
        )}

        <div>
          <label className="field-label" htmlFor="edit-log-note">
            Note
          </label>
          <textarea
            id="edit-log-note"
            className="textarea-control"
            value={note}
            onChange={(e) => setNote(e.target.value)}
            placeholder="Optional note..."
          />
        </div>

        <div className="row-between" style={{ justifyContent: 'flex-end', gap: 10 }}>
          <button type="button" className="btn btn-text" onClick={onDismiss}>
            Cancel
          </button>
          <button
            type="button"
            className="btn btn-primary"
            disabled={isInFuture}
            onClick={() => onSave(editedMillis, note)}
          >
            Save Changes
          </button>
        </div>
      </div>
    </div>
  );
};
