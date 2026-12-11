import { EventLog, Tag } from '../models/types';

function pad2(n: number): string {
  return String(Math.floor(Math.abs(n))).padStart(2, '0');
}

export function formatCountdown(
  dueAtMillis: number,
  nowMillis: number,
  showSeconds: boolean,
): string {
  const diff = dueAtMillis - nowMillis;
  const absSeconds = Math.floor(Math.abs(diff) / 1000);
  const hours = Math.floor(absSeconds / 3600);
  const minutes = Math.floor((absSeconds % 3600) / 60);
  const seconds = absSeconds % 60;

  let span: string;
  if (hours > 0 && showSeconds) {
    span = `${hours}h ${pad2(minutes)}m ${pad2(seconds)}s`;
  } else if (hours > 0) {
    span = `${hours}h ${pad2(minutes)}m`;
  } else if (minutes > 0 && showSeconds) {
    span = `${minutes}m ${pad2(seconds)}s`;
  } else if (minutes > 0) {
    span = `${minutes}m`;
  } else if (showSeconds) {
    span = `${seconds}s`;
  } else {
    span = '<1m';
  }

  return diff < 0 ? `Overdue ${span}` : span;
}

export function formatCompactMonoTimer(
  dueAtMillis: number,
  nowMillis: number,
  showSeconds: boolean,
): string {
  const diff = dueAtMillis - nowMillis;
  const absSeconds = Math.floor(Math.abs(diff) / 1000);
  const hours = Math.floor(absSeconds / 3600);
  const minutes = Math.floor((absSeconds % 3600) / 60);
  const seconds = absSeconds % 60;
  const prefix = diff < 0 ? '+' : '';
  return showSeconds
    ? `${prefix}${pad2(hours)}:${pad2(minutes)}:${pad2(seconds)}`
    : `${prefix}${pad2(hours)}:${pad2(minutes)}`;
}

export function formatDurationMinutes(totalMinutes: number): string {
  const safe = Math.max(0, Math.floor(totalMinutes));
  const h = Math.floor(safe / 60);
  const m = safe % 60;
  if (h > 0 && m > 0) return `${h}h ${m}m`;
  if (h > 0) return `${h}h`;
  return `${m}m`;
}

export function formatElapsedMillis(elapsedMillis: number): string {
  const mins = Math.max(0, Math.floor(elapsedMillis / 60_000));
  return formatDurationMinutes(mins);
}

export function formatRelativeAgo(pastMillis: number, nowMillis: number): string {
  const diffMins = Math.floor((nowMillis - pastMillis) / 60_000);
  if (diffMins < 1) return 'Just now';
  if (diffMins < 60) return `${diffMins}m ago`;
  return `${formatDurationMinutes(diffMins)} ago`;
}

export function formatClockTime(millis: number, use24Hour: boolean): string {
  const d = new Date(millis);
  const hours = d.getHours();
  const minutes = d.getMinutes();
  if (use24Hour) {
    return `${pad2(hours)}:${pad2(minutes)}`;
  }
  const period = hours >= 12 ? 'PM' : 'AM';
  const h12 = hours % 12 === 0 ? 12 : hours % 12;
  return `${h12}:${pad2(minutes)} ${period}`;
}

export function formatMinuteOfDay(minuteOfDay: number, use24Hour: boolean): string {
  const clampedH = Math.max(0, Math.min(23, Math.floor(minuteOfDay / 60)));
  const clampedM = Math.max(0, Math.min(59, minuteOfDay % 60));
  const d = new Date();
  d.setHours(clampedH, clampedM, 0, 0);
  return formatClockTime(d.getTime(), use24Hour);
}

export function dayRangeMillis(dayOffset: number, anchorMillis = Date.now()): [number, number] {
  const d = new Date(anchorMillis);
  d.setDate(d.getDate() + dayOffset);
  d.setHours(0, 0, 0, 0);
  const start = d.getTime();
  d.setDate(d.getDate() + 1);
  const end = d.getTime();
  return [start, end];
}

export function formatDayLabel(dayOffset: number): string {
  if (dayOffset === 0) return 'Today';
  if (dayOffset === -1) return 'Yesterday';
  const [start] = dayRangeMillis(dayOffset);
  return new Intl.DateTimeFormat(undefined, {
    weekday: 'short',
    month: 'short',
    day: 'numeric',
  }).format(new Date(start));
}

export function formatDayRibbonParts(dayOffset: number): { top: string; bottom: string } {
  const [start] = dayRangeMillis(dayOffset);
  const date = new Date(start);
  const top =
    dayOffset === 0
      ? 'Today'
      : dayOffset === -1
        ? 'Yest'
        : new Intl.DateTimeFormat(undefined, { weekday: 'short' }).format(date);
  const bottom = String(date.getDate());
  return { top, bottom };
}

export function formatHourLabel(hourOfDay: number, use24Hour: boolean): string {
  const safeHour = Math.max(0, Math.min(23, hourOfDay));
  if (use24Hour) {
    return `${pad2(safeHour)}:00`;
  }
  if (safeHour === 0) return '12 AM';
  if (safeHour < 12) return `${safeHour} AM`;
  if (safeHour === 12) return '12 PM';
  return `${safeHour - 12} PM`;
}

export function hourAndMinute(millis: number): { hour: number; minute: number } {
  const d = new Date(millis);
  return { hour: d.getHours(), minute: d.getMinutes() };
}

export function localDateKey(millis: number): number {
  const d = new Date(millis);
  const startOfYear = new Date(d.getFullYear(), 0, 0);
  const dayOfYear = Math.floor((d.getTime() - startOfYear.getTime()) / 86_400_000);
  return d.getFullYear() * 1000 + dayOfYear;
}

export function formatDateTimeShort(millis: number, use24Hour: boolean): string {
  const d = new Date(millis);
  const datePart = new Intl.DateTimeFormat(undefined, {
    month: 'short',
    day: 'numeric',
  }).format(d);
  return `${datePart}, ${formatClockTime(millis, use24Hour)}`;
}

export function buildShareSummaryText(
  dayLabel: string,
  logs: EventLog[],
  tagsById: Map<number, Tag>,
  use24Hour: boolean,
): string {
  if (logs.length === 0) {
    return `Cadence Daily Summary (${dayLabel}): No events logged.`;
  }
  const lines: string[] = [];
  lines.push(`Cadence Daily Summary — ${dayLabel}`);
  lines.push(`Total events logged: ${logs.length}`);
  lines.push('');

  const byRoutine = new Map<string, EventLog[]>();
  logs.forEach((l) => {
    const arr = byRoutine.get(l.routineNameSnapshot) ?? [];
    arr.push(l);
    byRoutine.set(l.routineNameSnapshot, arr);
  });
  lines.push('By Routine:');
  byRoutine.forEach((items, name) => {
    lines.push(`• ${name}: ${items.length}x`);
  });

  const tagCounts = new Map<string, number>();
  logs.forEach((log) => {
    log.tagIdsCsv
      .split(',')
      .map((s) => Number.parseInt(s.trim(), 10))
      .filter((id) => !Number.isNaN(id))
      .forEach((tid) => {
        const tag = tagsById.get(tid);
        if (tag) {
          tagCounts.set(tag.name, (tagCounts.get(tag.name) ?? 0) + 1);
        }
      });
  });
  if (tagCounts.size > 0) {
    lines.push('');
    lines.push('By Tag:');
    tagCounts.forEach((count, tagName) => {
      lines.push(`• #${tagName}: ${count}`);
    });
  }

  lines.push('');
  lines.push('Timeline:');
  [...logs]
    .sort((a, b) => a.loggedAtMillis - b.loggedAtMillis)
    .forEach((log) => {
      const time = formatClockTime(log.loggedAtMillis, use24Hour);
      const gap =
        log.elapsedSincePreviousMillis != null
          ? ` (+${formatElapsedMillis(log.elapsedSincePreviousMillis)})`
          : '';
      const notePart = log.note.trim().length > 0 ? ` — ${log.note}` : '';
      lines.push(`[${time}] ${log.routineNameSnapshot}${gap}${notePart}`);
    });

  return lines.join('\n').trim();
}
