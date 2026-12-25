import { RoutineUrgency, ScheduleRuleType } from '../models/types';

/**
 * The Summary page's Upcoming view: active routines grouped by when they're next due,
 * always counted from now. Keep in step with Upcoming.kt.
 */
export type UpcomingGroup = 'OVERDUE' | 'NEXT_HOUR' | 'LATER_TODAY' | 'TOMORROW' | 'LATER' | 'WAITING';

export const UPCOMING_GROUP_LABELS: Record<UpcomingGroup, string> = {
  OVERDUE: 'Overdue',
  NEXT_HOUR: 'Next Hour',
  LATER_TODAY: 'Later Today',
  TOMORROW: 'Tomorrow',
  LATER: 'Later',
  WAITING: 'Waiting',
};

const ORDER: UpcomingGroup[] = ['OVERDUE', 'NEXT_HOUR', 'LATER_TODAY', 'TOMORROW', 'LATER', 'WAITING'];

export interface UpcomingFields {
  dueMillis: number | null;
  urgency: RoutineUrgency;
  isActive: boolean;
  ruleType: ScheduleRuleType;
  name: string;
}

const HOUR = 3_600_000;

function startOfLocalDay(millis: number, plusDays = 0): number {
  const d = new Date(millis);
  return new Date(d.getFullYear(), d.getMonth(), d.getDate() + plusDays).getTime();
}

/** Which group one routine falls in, or null when it doesn't belong in Upcoming at all. */
export function upcomingGroupOf(f: UpcomingFields, nowMillis: number): UpcomingGroup | null {
  if (!f.isActive || f.ruleType === 'MANUAL_ONLY' || f.urgency === 'ON_DEMAND' || f.urgency === 'PAUSED') return null;
  if (f.dueMillis == null || f.urgency === 'WAITING_DEPENDENCY') return 'WAITING';
  if (f.dueMillis < nowMillis) return 'OVERDUE';
  if (f.dueMillis < nowMillis + HOUR) return 'NEXT_HOUR';
  if (f.dueMillis < startOfLocalDay(nowMillis, 1)) return 'LATER_TODAY';
  if (f.dueMillis < startOfLocalDay(nowMillis, 2)) return 'TOMORROW';
  return 'LATER';
}

/** Non-empty groups in display order; each sorted by due time (Waiting by name). */
export function groupUpcoming<T>(
  items: T[],
  fields: (item: T) => UpcomingFields,
  nowMillis: number,
): { group: UpcomingGroup; items: T[] }[] {
  const buckets = new Map<UpcomingGroup, { item: T; f: UpcomingFields }[]>();
  for (const item of items) {
    const f = fields(item);
    const g = upcomingGroupOf(f, nowMillis);
    if (!g) continue;
    if (!buckets.has(g)) buckets.set(g, []);
    buckets.get(g)!.push({ item, f });
  }
  return ORDER.filter((g) => buckets.has(g)).map((g) => ({
    group: g,
    items: buckets
      .get(g)!
      .sort((a, b) =>
        g === 'WAITING' ? a.f.name.localeCompare(b.f.name) : (a.f.dueMillis ?? 0) - (b.f.dueMillis ?? 0),
      )
      .map((e) => e.item),
  }));
}
