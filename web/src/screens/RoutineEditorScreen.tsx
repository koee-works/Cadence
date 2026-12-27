import React, { useMemo, useState } from 'react';
import {
  AlarmClock,
  ArrowLeft,
  Bell,
  BellOff,
  BellRing,
  Check,
  Minus,
  Plus,
} from 'lucide-react';
import { CategorizedIconPicker } from '../components/CategorizedIconPicker';
import { TagChipPill } from '../components/TagChipPill';
import { TagEditorDialog } from '../components/TagEditorDialog';
import { SetTimesEditor, setTimesProblem } from '../components/SetTimesEditor';
import { SetTimesSchedule, defaultSetTimesSchedule } from '../engine/setTimesSchedule';
import { AlertQuality, ScheduleRuleType } from '../models/types';
import { useCadenceStore } from '../store/useCadenceStore';
import { TAG_PALETTE } from '../utils/colorCodec';
import { formatDurationMinutes, formatMinuteOfDay } from '../utils/timeFormatters';

interface RoutineEditorScreenProps {
  routineId: number | null;
  onBack: () => void;
  onSaved?: (savedId: number) => void;
}

const RULE_OPTIONS: Array<{ type: ScheduleRuleType; title: string; desc: string }> = [
  {
    type: 'AFTER_COMPLETION',
    title: 'From Logged Event',
    desc: 'Flexible timer starts from whenever you log now (e.g., +3h)',
  },
  {
    type: 'SET_TIMES',
    title: 'At Set Times',
    desc: 'Due at chosen times on chosen days (e.g., 8 AM and 8 PM on weekdays)',
  },
  {
    type: 'DAILY_LOOP',
    title: 'Loop in Day',
    desc: 'Repeats across a daily active window (e.g., 8 AM – 8 PM)',
  },
  {
    type: 'AFTER_DEPENDENCY',
    title: 'Dependent Chain',
    desc: 'Starts automatically once a prerequisite activity is completed',
  },
  {
    type: 'MANUAL_ONLY',
    title: 'On-Demand',
    desc: 'Log whenever needed without automatic countdowns',
  },
];

const INTERVAL_PRESETS: Array<[number, string]> = [
  [60, '1h'],
  [120, '2h'],
  [150, '2h 30m'],
  [180, '3h'],
  [240, '4h'],
  [360, '6h'],
];

const DEPENDENCY_DELAYS: Array<[number, string]> = [
  [0, 'Immediate'],
  [5, '5m'],
  [15, '15m'],
  [30, '30m'],
  [60, '1h'],
];

const LEAD_OPTIONS: Array<[number, string]> = [
  [0, 'At due'],
  [5, '5m early'],
  [10, '10m early'],
  [15, '15m early'],
  [30, '30m early'],
];

export const RoutineEditorScreen: React.FC<RoutineEditorScreenProps> = ({
  routineId,
  onBack,
  onSaved,
}) => {
  const { uiState, actions } = useCadenceStore();
  const existing = useMemo(
    () => (routineId != null ? uiState.routines.find((r) => r.routine.id === routineId) ?? null : null),
    [routineId, uiState.routines],
  );

  const [name, setName] = useState(existing?.routine.name ?? '');
  const [notes, setNotes] = useState(existing?.routine.notes ?? '');
  const [iconKey, setIconKey] = useState(existing?.routine.iconKey ?? 'child_care');
  const [colorArgb, setColorArgb] = useState(
    existing?.routine.colorArgb ?? TAG_PALETTE[0].colorArgb,
  );
  const [ruleType, setRuleType] = useState<ScheduleRuleType>(
    existing?.routine.ruleType ?? 'AFTER_COMPLETION',
  );
  const [intervalMinutes, setIntervalMinutes] = useState(
    existing?.routine.intervalMinutes ?? 180,
  );
  const [loopStartMinutes, setLoopStartMinutes] = useState(
    existing?.routine.loopWindowStartMinutes ?? 7 * 60,
  );
  const [loopEndMinutes, setLoopEndMinutes] = useState(
    existing?.routine.loopWindowEndMinutes ?? 21 * 60,
  );
  const [dependsOnRoutineId, setDependsOnRoutineId] = useState<number | null>(
    existing?.routine.dependsOnRoutineId ?? null,
  );
  const [dependencyDelayMinutes, setDependencyDelayMinutes] = useState(
    existing?.routine.dependencyDelayMinutes ?? 0,
  );
  const [reminderEnabled, setReminderEnabled] = useState(
    existing?.routine.reminderEnabled ?? true,
  );
  const [alertQuality, setAlertQuality] = useState<AlertQuality>(
    existing?.routine.alertQuality ?? 'STANDARD_NOTIFICATION',
  );
  // New routines start from the Settings default; after that the routine's own lead is used as-is.
  const [reminderOffsetMinutes, setReminderOffsetMinutes] = useState(
    existing?.routine.reminderOffsetMinutes ?? uiState.settings.defaultLeadMinutes,
  );
  const [customReminderText, setCustomReminderText] = useState(
    existing?.routine.customReminderText ?? '',
  );
  const [selectedTagIds, setSelectedTagIds] = useState<number[]>(
    () => existing?.tags.map((t) => t.id) ?? [],
  );
  const [startTimerImmediately, setStartTimerImmediately] = useState(true);
  const [setTimes, setSetTimes] = useState<SetTimesSchedule>(() => {
    const stored = existing?.routine.setTimes;
    if (!stored) return defaultSetTimesSchedule();
    const { editedAtMillis: _e, tallyResetAtMillis: _t, ...schedule } = stored;
    return schedule;
  });
  const [showCreateTag, setShowCreateTag] = useState(false);

  const availablePrerequisites = useMemo(
    () => uiState.routines.map((r) => r.routine).filter((r) => r.id !== routineId),
    [uiState.routines, routineId],
  );

  // Save stays clickable; a click with something missing shows what's missing and goes there.
  const [showErrors, setShowErrors] = useState(false);
  const nameError = name.trim().length === 0 ? 'Enter a name for this routine.' : null;
  const prerequisiteError =
    ruleType === 'AFTER_DEPENDENCY' && dependsOnRoutineId == null ? 'Choose the routine this one follows.' : null;
  const scheduleError = ruleType === 'SET_TIMES' ? setTimesProblem(setTimes) : null;
  const canSave = !nameError && !prerequisiteError && !scheduleError;

  const handleSave = () => {
    if (!canSave) {
      setShowErrors(true);
      const firstId = nameError
        ? 'routine-name-input'
        : prerequisiteError
          ? 'routine-prerequisite'
          : 'set-times-status';
      const el = document.getElementById(firstId);
      el?.scrollIntoView({ block: 'center' });
      if (el instanceof HTMLInputElement) el.focus();
      return;
    }
    const savedId = actions.saveRoutine({
      existingId: routineId,
      name,
      notes,
      iconKey,
      colorArgb,
      ruleType,
      intervalMinutes,
      loopWindowStartMinutes: loopStartMinutes,
      loopWindowEndMinutes: loopEndMinutes,
      dependsOnRoutineId,
      dependencyDelayMinutes,
      reminderEnabled,
      alertQuality,
      reminderOffsetMinutes,
      customReminderText,
      tagIds: selectedTagIds,
      startTimerImmediately,
      setTimes: ruleType === 'SET_TIMES' ? setTimes : null,
    });
    if (onSaved) {
      onSaved(savedId);
    } else {
      onBack();
    }
  };

  return (
    <div className="page-column">
      <div className="sub-top-bar row-between">
        <div className="row-gap-8">
          <button type="button" className="icon-btn" onClick={onBack} aria-label="Back">
            <ArrowLeft size={20} />
          </button>
          <h1 className="font-display" style={{ fontSize: 21, fontWeight: 600 }}>
            {existing ? 'Edit Routine' : 'New Routine'}
          </h1>
        </div>
        <button
          type="button"
          className="btn btn-primary btn-sm"
          onClick={handleSave}
        >
          <Check size={16} />
          Save
        </button>
      </div>

      {/* Activity Identity */}
      <div className="card col-gap-12" style={{ padding: 16 }}>
        <h3 className="font-display" style={{ fontSize: 18 }}>
          Activity Identity
        </h3>
        <div>
          <label className="field-label" htmlFor="routine-name-input">
            Routine name
          </label>
          <input
            id="routine-name-input"
            type="text"
            className="input-control"
            value={name}
            onChange={(e) => setName(e.target.value)}
            placeholder="Feeding"
            maxLength={120}
            aria-invalid={showErrors && nameError ? true : undefined}
            aria-describedby={showErrors && nameError ? 'routine-name-error' : undefined}
          />
          {showErrors && nameError && (
            <p id="routine-name-error" className="field-error" role="alert">
              {nameError}
            </p>
          )}
        </div>

        <div>
          <label className="field-label" htmlFor="routine-notes-input">
            Care notes / checklist (optional)
          </label>
          <textarea
            id="routine-notes-input"
            className="textarea-control"
            value={notes}
            onChange={(e) => setNotes(e.target.value)}
            placeholder="Add reminder notes, quantities, or checklist items..."
          />
        </div>

        <div>
          <span className="field-label">Accent Color</span>
          <div className="wrap-row">
            {TAG_PALETTE.map((swatch) => {
              const selected = swatch.colorArgb === colorArgb;
              return (
                <button
                  key={swatch.name}
                  type="button"
                  onClick={() => setColorArgb(swatch.colorArgb)}
                  title={swatch.name}
                  aria-label={`${swatch.name} accent color`}
                  style={{
                    width: 34,
                    height: 34,
                    borderRadius: '50%',
                    background: swatch.hex,
                    border: selected ? '3px solid var(--on-surface)' : '2px solid transparent',
                    display: 'inline-flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    color: '#fff',
                  }}
                >
                  {selected && <Check size={16} />}
                </button>
              );
            })}
          </div>
        </div>

        <CategorizedIconPicker
          selectedIconKey={iconKey}
          accentColorArgb={colorArgb}
          onSelectIcon={setIconKey}
        />
      </div>

      {/* Timing & Rule */}
      <div className="card col-gap-12" style={{ padding: 16 }}>
        <h3 className="font-display" style={{ fontSize: 18 }}>
          Timing &amp; Rule
        </h3>

        <div className="col-gap-8">
          {RULE_OPTIONS.map((opt) => {
            const selected = ruleType === opt.type;
            return (
              <button
                key={opt.type}
                type="button"
                onClick={() => setRuleType(opt.type)}
                style={{
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'space-between',
                  gap: 12,
                  padding: '12px 14px',
                  borderRadius: 'var(--r-sm)',
                  border: `1.5px solid ${selected ? 'var(--primary)' : 'var(--card-border)'}`,
                  background: selected ? 'var(--primary-container)' : 'var(--section-surface)',
                  color: selected ? 'var(--on-primary-container)' : 'var(--on-surface)',
                  textAlign: 'left',
                }}
              >
                <div style={{ flex: 1 }}>
                  <div style={{ fontWeight: 600, fontSize: 14 }}>{opt.title}</div>
                  <div style={{ fontSize: 12, opacity: 0.85 }}>{opt.desc}</div>
                </div>
                {selected && <Check size={18} color="var(--primary)" />}
              </button>
            );
          })}
        </div>

        {ruleType === 'AFTER_COMPLETION' && (
          <div className="col-gap-12">
            <IntervalPickerBlock
              label="Timer duration after logging"
              minutes={intervalMinutes}
              onChange={(m) => setIntervalMinutes(m)}
            />
            {existing == null && (
              <div className="row-between">
                <span style={{ fontSize: 14, fontWeight: 600 }}>
                  Start first countdown immediately
                </span>
                <button
                  type="button"
                  role="switch"
                  aria-checked={startTimerImmediately}
                  aria-label="Start first countdown immediately"
                  className={`switch-toggle ${startTimerImmediately ? 'on' : ''}`}
                  onClick={() => setStartTimerImmediately((v) => !v)}
                >
                  <span className="switch-thumb" />
                </button>
              </div>
            )}
          </div>
        )}

        {ruleType === 'SET_TIMES' && (
          <SetTimesEditor
            value={setTimes}
            showProblem={showErrors}
            onChange={setSetTimes}
            use24Hour={uiState.settings.use24HourFormat}
          />
        )}

        {ruleType === 'DAILY_LOOP' && (
          <div className="col-gap-12">
            <IntervalPickerBlock
              label="Repeat interval"
              minutes={intervalMinutes}
              onChange={(m) => setIntervalMinutes(Math.max(15, m))}
            />
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(2, minmax(0, 1fr))', gap: 10 }}>
              <HourWindowStepper
                label="Window Start"
                minutesOfDay={loopStartMinutes}
                use24Hour={uiState.settings.use24HourFormat}
                onChange={setLoopStartMinutes}
              />
              <HourWindowStepper
                label="Window End"
                minutesOfDay={loopEndMinutes}
                use24Hour={uiState.settings.use24HourFormat}
                onChange={setLoopEndMinutes}
              />
            </div>
          </div>
        )}

        {ruleType === 'AFTER_DEPENDENCY' && (
          <div className="col-gap-12">
            <div>
              <span className="field-label" id="routine-prerequisite">
                Prerequisite Routine (A -&gt; B)
              </span>
              {showErrors && prerequisiteError && availablePrerequisites.length > 0 && (
                <p className="field-error" role="alert">
                  {prerequisiteError}
                </p>
              )}
              {availablePrerequisites.length === 0 ? (
                <p style={{ margin: 0, fontSize: 14, color: 'var(--error)', fontWeight: 600 }}>
                  Create another routine first so this one can depend on it.
                </p>
              ) : (
                <div className="wrap-row">
                  {availablePrerequisites.map((candidate) => {
                    const selected = dependsOnRoutineId === candidate.id;
                    return (
                      <button
                        key={candidate.id}
                        type="button"
                        onClick={() => setDependsOnRoutineId(candidate.id)}
                        className="btn btn-sm"
                        style={{
                          minHeight: 36,
                          background: selected ? 'var(--primary-container)' : 'var(--surface-low)',
                          color: selected ? 'var(--on-primary-container)' : 'var(--on-surface)',
                          borderColor: selected ? 'var(--primary)' : 'var(--card-border)',
                        }}
                      >
                        {candidate.name}
                      </button>
                    );
                  })}
                </div>
              )}
            </div>

            <div>
              <span className="field-label">Delay after prerequisite completes</span>
              <div className="wrap-row">
                {DEPENDENCY_DELAYS.map(([mins, lbl]) => {
                  const selected = dependencyDelayMinutes === mins;
                  return (
                    <button
                      key={mins}
                      type="button"
                      onClick={() => setDependencyDelayMinutes(mins)}
                      className="btn btn-sm"
                      style={{
                        minHeight: 36,
                        background: selected ? 'var(--primary-container)' : 'var(--surface-low)',
                        color: selected ? 'var(--on-primary-container)' : 'var(--on-surface)',
                        borderColor: selected ? 'var(--primary)' : 'var(--card-border)',
                      }}
                    >
                      {lbl}
                    </button>
                  );
                })}
              </div>
            </div>
          </div>
        )}
      </div>

      {/* Tags */}
      <div className="card col-gap-12" style={{ padding: 16 }}>
        <div className="row-between">
          <h3 className="font-display" style={{ fontSize: 18 }}>
            Tags
          </h3>
          <button
            type="button"
            className="btn btn-sm btn-text"
            onClick={() => setShowCreateTag(true)}
          >
            <Plus size={15} />
            New Tag
          </button>
        </div>

        {uiState.tags.length === 0 ? (
          <p className="muted-text" style={{ margin: 0 }}>
            No tags yet. Create a tag to organize related routines.
          </p>
        ) : (
          <div className="wrap-row">
            {uiState.tags.map((tag) => {
              const selected = selectedTagIds.includes(tag.id);
              return (
                <TagChipPill
                  key={tag.id}
                  tag={tag}
                  selected={selected}
                  onClick={() => {
                    setSelectedTagIds((prev) =>
                      selected ? prev.filter((id) => id !== tag.id) : [...prev, tag.id],
                    );
                  }}
                />
              );
            })}
          </div>
        )}
      </div>

      {/* Alert & Reminder */}
      <div className="card col-gap-12" style={{ padding: 16 }}>
        <div className="row-between">
          <div>
            <h3 className="font-display" style={{ fontSize: 18 }}>
              Alert &amp; Reminder
            </h3>
            <p className="muted-text" style={{ margin: '2px 0 0' }}>
              {reminderEnabled
                ? 'Choose silent, standard, or alarm alert'
                : 'Alerts muted for this routine'}
            </p>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={reminderEnabled}
            aria-label="Enable alerts for this routine"
            className={`switch-toggle ${reminderEnabled ? 'on' : ''}`}
            onClick={() => setReminderEnabled((v) => !v)}
          >
            <span className="switch-thumb" />
          </button>
        </div>

        {reminderEnabled && (
          <div className="col-gap-12">
            <div>
              <span className="field-label">Alert Quality</span>
              <div className="col-gap-8">
                {[
                  {
                    quality: 'SILENT_NOTIFICATION' as AlertQuality,
                    title: 'Silent',
                    desc: 'Quiet notification banner with no chime sound',
                    icon: <BellOff size={18} />,
                  },
                  {
                    quality: 'STANDARD_NOTIFICATION' as AlertQuality,
                    title: 'Standard',
                    desc: 'Gentle reminder chime & browser alert',
                    icon: <BellRing size={18} />,
                  },
                  {
                    quality: 'ALARM' as AlertQuality,
                    title: 'Alarm',
                    desc: 'Urgent high-priority chime & persistent due banner',
                    icon: <AlarmClock size={18} />,
                  },
                ].map((opt) => {
                  const selected = alertQuality === opt.quality;
                  const bg = selected
                    ? opt.quality === 'ALARM'
                      ? 'var(--secondary-container)'
                      : 'var(--primary-container)'
                    : 'var(--section-surface)';
                  const fg = selected
                    ? opt.quality === 'ALARM'
                      ? 'var(--on-secondary-container)'
                      : 'var(--on-primary-container)'
                    : 'var(--on-surface)';
                  return (
                    <button
                      key={opt.quality}
                      type="button"
                      onClick={() => setAlertQuality(opt.quality)}
                      style={{
                        display: 'flex',
                        alignItems: 'center',
                        gap: 12,
                        padding: '12px 14px',
                        borderRadius: 'var(--r-sm)',
                        border: `1.5px solid ${
                          selected
                            ? opt.quality === 'ALARM'
                              ? 'var(--secondary)'
                              : 'var(--primary)'
                            : 'var(--card-border)'
                        }`,
                        background: bg,
                        color: fg,
                        textAlign: 'left',
                      }}
                    >
                      <span style={{ flexShrink: 0 }}>{opt.icon}</span>
                      <div style={{ flex: 1 }}>
                        <div style={{ fontWeight: 600, fontSize: 14 }}>{opt.title}</div>
                        <div style={{ fontSize: 12, opacity: 0.85 }}>{opt.desc}</div>
                      </div>
                      {selected && <Check size={18} />}
                    </button>
                  );
                })}
              </div>
            </div>

            <div>
              <span className="field-label">Lead time</span>
              <div className="wrap-row">
                {LEAD_OPTIONS.map(([mins, lbl]) => {
                  const selected = reminderOffsetMinutes === mins;
                  return (
                    <button
                      key={mins}
                      type="button"
                      onClick={() => setReminderOffsetMinutes(mins)}
                      className="btn btn-sm"
                      style={{
                        minHeight: 36,
                        background: selected ? 'var(--primary-container)' : 'var(--surface-low)',
                        color: selected ? 'var(--on-primary-container)' : 'var(--on-surface)',
                        borderColor: selected ? 'var(--primary)' : 'var(--card-border)',
                      }}
                    >
                      <Bell size={13} />
                      {lbl}
                    </button>
                  );
                })}
              </div>
            </div>

            <div>
              <label className="field-label" htmlFor="custom-reminder-text">
                Custom alert message (optional)
              </label>
              <input
                id="custom-reminder-text"
                type="text"
                className="input-control"
                value={customReminderText}
                onChange={(e) => setCustomReminderText(e.target.value)}
                placeholder="e.g., Check diaper & prep warm bottle"
                maxLength={240}
              />
            </div>
          </div>
        )}
      </div>

      {showCreateTag && (
        <TagEditorDialog
          existing={null}
          onDismiss={() => setShowCreateTag(false)}
          onSave={(tagName, tagColor, tagIcon) => {
            actions.saveTag(null, tagName, tagColor, tagIcon);
            setShowCreateTag(false);
          }}
        />
      )}
    </div>
  );
};

const IntervalPickerBlock: React.FC<{
  label: string;
  minutes: number;
  onChange: (nextMinutes: number) => void;
}> = ({ label, minutes, onChange }) => {
  return (
    <div className="col-gap-8">
      <span className="field-label" style={{ marginBottom: 0 }}>
        {label}
      </span>
      <div className="row-between surface-low" style={{ padding: '10px 14px' }}>
        <button
          type="button"
          className="icon-btn icon-btn-tonal"
          onClick={() => onChange(Math.max(15, minutes - 15))}
          aria-label="Decrease 15 minutes"
        >
          <Minus size={18} />
        </button>
        <span className="font-display" style={{ fontSize: 22, fontWeight: 600 }}>
          {formatDurationMinutes(minutes)}
        </span>
        <button
          type="button"
          className="icon-btn icon-btn-tonal"
          onClick={() => onChange(Math.min(24 * 60, minutes + 15))}
          aria-label="Increase 15 minutes"
        >
          <Plus size={18} />
        </button>
      </div>
      <div className="wrap-row">
        {INTERVAL_PRESETS.map(([preset, text]) => {
          const active = minutes === preset;
          return (
            <button
              key={preset}
              type="button"
              onClick={() => onChange(preset)}
              className="btn btn-sm"
              style={{
                minHeight: 34,
                background: active ? 'var(--primary-container)' : 'var(--surface-low)',
                color: active ? 'var(--on-primary-container)' : 'var(--on-surface)',
                borderColor: active ? 'var(--primary)' : 'var(--card-border)',
              }}
            >
              {text}
            </button>
          );
        })}
      </div>
    </div>
  );
};

const HourWindowStepper: React.FC<{
  label: string;
  minutesOfDay: number;
  use24Hour: boolean;
  onChange: (nextMinutesOfDay: number) => void;
}> = ({ label, minutesOfDay, use24Hour, onChange }) => {
  return (
    <div
      className="section-card"
      style={{
        padding: 12,
        display: 'flex',
        flexDirection: 'column',
        alignItems: 'center',
        gap: 6,
      }}
    >
      <span className="muted-text" style={{ fontSize: 12, fontWeight: 600 }}>
        {label}
      </span>
      <span className="font-mono" style={{ fontSize: 18, fontWeight: 600 }}>
        {formatMinuteOfDay(minutesOfDay, use24Hour)}
      </span>
      <div className="row-gap-8">
        <button
          type="button"
          className="icon-btn"
          style={{ minWidth: 38, minHeight: 38 }}
          onClick={() => onChange((minutesOfDay - 60 + 1440) % 1440)}
          aria-label={`${label} earlier`}
        >
          <Minus size={16} />
        </button>
        <button
          type="button"
          className="icon-btn"
          style={{ minWidth: 38, minHeight: 38 }}
          onClick={() => onChange((minutesOfDay + 60) % 1440)}
          aria-label={`${label} later`}
        >
          <Plus size={16} />
        </button>
      </div>
    </div>
  );
};
