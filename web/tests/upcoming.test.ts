import { test } from 'node:test';
import assert from 'node:assert/strict';
import { UpcomingFields, groupUpcoming, upcomingGroupOf } from '../src/engine/upcoming';

// Same cases as UpcomingTest.kt. Local time: 2026-12-14 21:30.
const NOW = new Date(2026, 11, 14, 21, 30).getTime();
const at = (d: number, h: number, m = 0) => new Date(2026, 11, d, h, m).getTime();
const f = (over: Partial<UpcomingFields>): UpcomingFields => ({
  dueMillis: null,
  urgency: 'ON_TRACK',
  isActive: true,
  ruleType: 'AFTER_COMPLETION',
  name: 'x',
  ...over,
});

test('upcoming: one group per timing, excluded rules get none', () => {
  assert.equal(upcomingGroupOf(f({ dueMillis: at(14, 21, 0), urgency: 'OVERDUE' }), NOW), 'OVERDUE');
  assert.equal(upcomingGroupOf(f({ dueMillis: at(14, 22, 29) }), NOW), 'NEXT_HOUR');
  assert.equal(upcomingGroupOf(f({ dueMillis: at(14, 22, 30) }), NOW), 'LATER_TODAY');
  assert.equal(upcomingGroupOf(f({ dueMillis: at(14, 23, 59) }), NOW), 'LATER_TODAY');
  assert.equal(upcomingGroupOf(f({ dueMillis: at(15, 0, 0) }), NOW), 'TOMORROW');
  assert.equal(upcomingGroupOf(f({ dueMillis: at(16, 0, 0) }), NOW), 'LATER');
  assert.equal(upcomingGroupOf(f({ urgency: 'WAITING_DEPENDENCY' }), NOW), 'WAITING');
  assert.equal(upcomingGroupOf(f({ dueMillis: at(15, 9), isActive: false }), NOW), null);
  assert.equal(upcomingGroupOf(f({ ruleType: 'MANUAL_ONLY', urgency: 'ON_DEMAND' }), NOW), null);
  assert.equal(upcomingGroupOf(f({ urgency: 'PAUSED' }), NOW), null);
});

test('upcoming: groups in order, sorted by due time, waiting by name', () => {
  const items = [
    f({ name: 'c', dueMillis: at(15, 9) }),
    f({ name: 'a', dueMillis: at(14, 21, 50) }),
    f({ name: 'zz', urgency: 'WAITING_DEPENDENCY' }),
    f({ name: 'b', dueMillis: at(14, 21, 40) }),
    f({ name: 'aa', urgency: 'WAITING_DEPENDENCY' }),
    f({ name: 'old', dueMillis: at(14, 20), urgency: 'OVERDUE' }),
  ];
  const groups = groupUpcoming(items, (i) => i, NOW);
  assert.deepEqual(
    groups.map((g) => [g.group, g.items.map((i) => i.name)]),
    [
      ['OVERDUE', ['old']],
      ['NEXT_HOUR', ['b', 'a']],
      ['TOMORROW', ['c']],
      ['WAITING', ['aa', 'zz']],
    ],
  );
});
