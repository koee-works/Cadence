"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.UPCOMING_GROUP_LABELS = void 0;
exports.upcomingGroupOf = upcomingGroupOf;
exports.groupUpcoming = groupUpcoming;
exports.UPCOMING_GROUP_LABELS = {
    OVERDUE: 'Overdue',
    NEXT_HOUR: 'Next Hour',
    LATER_TODAY: 'Later Today',
    TOMORROW: 'Tomorrow',
    LATER: 'Later',
    WAITING: 'Waiting',
};
const ORDER = ['OVERDUE', 'NEXT_HOUR', 'LATER_TODAY', 'TOMORROW', 'LATER', 'WAITING'];
const HOUR = 3_600_000;
function startOfLocalDay(millis, plusDays = 0) {
    const d = new Date(millis);
    return new Date(d.getFullYear(), d.getMonth(), d.getDate() + plusDays).getTime();
}
/** Which group one routine falls in, or null when it doesn't belong in Upcoming at all. */
function upcomingGroupOf(f, nowMillis) {
    if (!f.isActive || f.ruleType === 'MANUAL_ONLY' || f.urgency === 'ON_DEMAND' || f.urgency === 'PAUSED')
        return null;
    if (f.dueMillis == null || f.urgency === 'WAITING_DEPENDENCY')
        return 'WAITING';
    if (f.dueMillis < nowMillis)
        return 'OVERDUE';
    if (f.dueMillis < nowMillis + HOUR)
        return 'NEXT_HOUR';
    if (f.dueMillis < startOfLocalDay(nowMillis, 1))
        return 'LATER_TODAY';
    if (f.dueMillis < startOfLocalDay(nowMillis, 2))
        return 'TOMORROW';
    return 'LATER';
}
/** Non-empty groups in display order; each sorted by due time (Waiting by name). */
function groupUpcoming(items, fields, nowMillis) {
    const buckets = new Map();
    for (const item of items) {
        const f = fields(item);
        const g = upcomingGroupOf(f, nowMillis);
        if (!g)
            continue;
        if (!buckets.has(g))
            buckets.set(g, []);
        buckets.get(g).push({ item, f });
    }
    return ORDER.filter((g) => buckets.has(g)).map((g) => ({
        group: g,
        items: buckets
            .get(g)
            .sort((a, b) => g === 'WAITING' ? a.f.name.localeCompare(b.f.name) : (a.f.dueMillis ?? 0) - (b.f.dueMillis ?? 0))
            .map((e) => e.item),
    }));
}
