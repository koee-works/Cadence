"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
const node_test_1 = require("node:test");
const strict_1 = __importDefault(require("node:assert/strict"));
const upcoming_1 = require("../src/engine/upcoming");
// Same cases as UpcomingTest.kt. Local time: 2026-12-14 21:30.
const NOW = new Date(2026, 11, 14, 21, 30).getTime();
const at = (d, h, m = 0) => new Date(2026, 11, d, h, m).getTime();
const f = (over) => ({
    dueMillis: null,
    urgency: 'ON_TRACK',
    isActive: true,
    ruleType: 'AFTER_COMPLETION',
    name: 'x',
    ...over,
});
(0, node_test_1.test)('upcoming: one group per timing, excluded rules get none', () => {
    strict_1.default.equal((0, upcoming_1.upcomingGroupOf)(f({ dueMillis: at(14, 21, 0), urgency: 'OVERDUE' }), NOW), 'OVERDUE');
    strict_1.default.equal((0, upcoming_1.upcomingGroupOf)(f({ dueMillis: at(14, 22, 29) }), NOW), 'NEXT_HOUR');
    strict_1.default.equal((0, upcoming_1.upcomingGroupOf)(f({ dueMillis: at(14, 22, 30) }), NOW), 'LATER_TODAY');
    strict_1.default.equal((0, upcoming_1.upcomingGroupOf)(f({ dueMillis: at(14, 23, 59) }), NOW), 'LATER_TODAY');
    strict_1.default.equal((0, upcoming_1.upcomingGroupOf)(f({ dueMillis: at(15, 0, 0) }), NOW), 'TOMORROW');
    strict_1.default.equal((0, upcoming_1.upcomingGroupOf)(f({ dueMillis: at(16, 0, 0) }), NOW), 'LATER');
    strict_1.default.equal((0, upcoming_1.upcomingGroupOf)(f({ urgency: 'WAITING_DEPENDENCY' }), NOW), 'WAITING');
    strict_1.default.equal((0, upcoming_1.upcomingGroupOf)(f({ dueMillis: at(15, 9), isActive: false }), NOW), null);
    strict_1.default.equal((0, upcoming_1.upcomingGroupOf)(f({ ruleType: 'MANUAL_ONLY', urgency: 'ON_DEMAND' }), NOW), null);
    strict_1.default.equal((0, upcoming_1.upcomingGroupOf)(f({ urgency: 'PAUSED' }), NOW), null);
});
(0, node_test_1.test)('upcoming: groups in order, sorted by due time, waiting by name', () => {
    const items = [
        f({ name: 'c', dueMillis: at(15, 9) }),
        f({ name: 'a', dueMillis: at(14, 21, 50) }),
        f({ name: 'zz', urgency: 'WAITING_DEPENDENCY' }),
        f({ name: 'b', dueMillis: at(14, 21, 40) }),
        f({ name: 'aa', urgency: 'WAITING_DEPENDENCY' }),
        f({ name: 'old', dueMillis: at(14, 20), urgency: 'OVERDUE' }),
    ];
    const groups = (0, upcoming_1.groupUpcoming)(items, (i) => i, NOW);
    strict_1.default.deepEqual(groups.map((g) => [g.group, g.items.map((i) => i.name)]), [
        ['OVERDUE', ['old']],
        ['NEXT_HOUR', ['b', 'a']],
        ['TOMORROW', ['c']],
        ['WAITING', ['aa', 'zz']],
    ]);
});
