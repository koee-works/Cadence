import React from 'react';
import {
  AlertCircle,
  CheckCircle2,
  Clock,
  Hourglass,
  Link2,
  PauseCircle,
} from 'lucide-react';
import { RoutineUrgency, ScheduleRuleType } from '../models/types';

export const UrgencyPill: React.FC<{ urgency: RoutineUrgency; ruleType?: ScheduleRuleType }> = ({
  urgency,
  ruleType,
}) => {
  let label = 'On Track';
  let bg = 'var(--on-track-bg)';
  let fg = 'var(--on-track-fg)';
  let Icon = CheckCircle2;

  switch (urgency) {
    case 'OVERDUE':
      label = 'Overdue';
      bg = 'var(--overdue-bg)';
      fg = 'var(--overdue-fg)';
      Icon = AlertCircle;
      break;
    case 'DUE_SOON':
      label = 'Due Soon';
      bg = 'var(--due-soon-bg)';
      fg = 'var(--due-soon-fg)';
      Icon = Clock;
      break;
    case 'ON_TRACK':
      label = 'On Track';
      bg = 'var(--on-track-bg)';
      fg = 'var(--on-track-fg)';
      Icon = CheckCircle2;
      break;
    case 'WAITING_DEPENDENCY':
      label = 'Waiting Chain';
      bg = 'var(--waiting-bg)';
      fg = 'var(--waiting-fg)';
      Icon = Link2;
      break;
    case 'ON_DEMAND':
      // Same as Android: manual-only routines are "On-Demand"; scheduled ones not started yet are "Ready".
      label = ruleType === 'MANUAL_ONLY' ? 'On-Demand' : 'Ready';
      bg = 'var(--surface-container)';
      fg = 'var(--on-surface-variant)';
      Icon = Hourglass;
      break;
    case 'PAUSED':
      label = 'Paused';
      bg = 'var(--surface-variant)';
      fg = 'var(--on-surface-variant)';
      Icon = PauseCircle;
      break;
  }

  return (
    <span className="urgency-pill" style={{ background: bg, color: fg }}>
      <Icon size={13} aria-hidden="true" />
      <span>{label}</span>
    </span>
  );
};
