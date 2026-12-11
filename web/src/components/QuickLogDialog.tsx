import React, { useMemo, useState } from 'react';
import { Clock, X } from 'lucide-react';
import { Routine } from '../models/types';
import { formatClockTime, formatDurationMinutes } from '../utils/timeFormatters';

interface QuickLogDialogProps {
  routine: Routine;
  use24Hour: boolean;
  onDismiss: () => void;
  onConfirm: (note: string, loggedAtMillis: number) => void;
}

const PRESET_OFFSETS = [0, 10, 30, 45, 60];

export const QuickLogDialog: React.FC<QuickLogDialogProps> = ({
  routine,
  use24Hour,
  onDismiss,
  onConfirm,
}) => {
  const [nowRef] = useState(() => Date.now());
  const [selectedOffsetMins, setSelectedOffsetMins] = useState<number>(0);
  const [customTimeStr, setCustomTimeStr] = useState<string>(() => {
    const d = new Date();
    return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
  });
  const [useCustomClock, setUseCustomClock] = useState(false);
  const [note, setNote] = useState('');

  const effectiveMillis = useMemo(() => {
    if (!useCustomClock) {
      return nowRef - selectedOffsetMins * 60_000;
    }
    const [hh, mm] = customTimeStr.split(':').map((x) => Number.parseInt(x, 10));
    if (Number.isNaN(hh) || Number.isNaN(mm)) return nowRef;
    const candidate = new Date(nowRef);
    candidate.setHours(hh, mm, 0, 0);
    if (candidate.getTime() > nowRef + 60_000) {
      candidate.setDate(candidate.getDate() - 1);
    }
    return candidate.getTime();
  }, [customTimeStr, nowRef, selectedOffsetMins, useCustomClock]);

  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label={`Log ${routine.name}`}>
      <div className="modal-panel">
        <div className="row-between">
          <div>
            <h3 className="font-display" style={{ fontSize: 20 }}>
              Log {routine.name}
            </h3>
            <p className="muted-text" style={{ margin: '2px 0 0' }}>
              Record completion time &amp; add an optional note
            </p>
          </div>
          <button type="button" className="icon-btn" onClick={onDismiss} aria-label="Close">
            <X size={20} />
          </button>
        </div>

        <div className="surface-low" style={{ padding: 14 }}>
          <div className="row-between" style={{ marginBottom: 10 }}>
            <span className="muted-text" style={{ fontWeight: 700 }}>
              Completed at
            </span>
            <span className="font-mono" style={{ fontSize: 16, fontWeight: 700, color: 'var(--primary)' }}>
              {formatClockTime(effectiveMillis, use24Hour)}
            </span>
          </div>

          <div className="wrap-row">
            {PRESET_OFFSETS.map((mins) => {
              const active = !useCustomClock && selectedOffsetMins === mins;
              const label =
                mins === 0 ? 'Just now (0m)' : `${formatDurationMinutes(mins)} ago`;
              return (
                <button
                  key={mins}
                  type="button"
                  onClick={() => {
                    setUseCustomClock(false);
                    setSelectedOffsetMins(mins);
                  }}
                  className="btn btn-sm"
                  style={{
                    background: active ? 'var(--primary-container)' : 'var(--card-surface)',
                    color: active ? 'var(--on-primary-container)' : 'var(--on-surface)',
                    borderColor: active ? 'var(--primary)' : 'var(--outline-variant)',
                    minHeight: 36,
                  }}
                >
                  {label}
                </button>
              );
            })}
            <button
              type="button"
              onClick={() => setUseCustomClock((v) => !v)}
              className="btn btn-sm"
              style={{
                background: useCustomClock ? 'var(--primary-container)' : 'var(--card-surface)',
                color: useCustomClock ? 'var(--on-primary-container)' : 'var(--on-surface)',
                borderColor: useCustomClock ? 'var(--primary)' : 'var(--outline-variant)',
                minHeight: 36,
              }}
            >
              <Clock size={14} />
              Pick time
            </button>
          </div>

          {useCustomClock && (
            <div style={{ marginTop: 12 }}>
              <label className="field-label" htmlFor="quick-log-time">
                Exact time
              </label>
              <input
                id="quick-log-time"
                type="time"
                className="input-control font-mono"
                value={customTimeStr}
                onChange={(e) => setCustomTimeStr(e.target.value)}
              />
            </div>
          )}
        </div>

        <div>
          <label className="field-label" htmlFor="quick-log-note">
            Optional note (e.g., 4 oz, wet diaper)
          </label>
          <textarea
            id="quick-log-note"
            className="textarea-control"
            value={note}
            onChange={(e) => setNote(e.target.value)}
            placeholder="Add context for partners or future reference..."
          />
        </div>

        <div className="row-between" style={{ justifyContent: 'flex-end', gap: 10 }}>
          <button type="button" className="btn btn-text" onClick={onDismiss}>
            Cancel
          </button>
          <button
            type="button"
            className="btn btn-primary"
            onClick={() => onConfirm(note, effectiveMillis)}
          >
            Log Completion
          </button>
        </div>
      </div>
    </div>
  );
};
