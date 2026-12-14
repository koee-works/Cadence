# "At Set Times" schedule rule

Status: agreed; in progress.

A fifth schedule rule for routines due at fixed clock times: "8:00 AM and 8:00 PM on
weekdays", "9:00 PM every 3 days", "the 1st and 15th at noon", or a one-off "Dec 20 at 3 PM".
It sits next to From Logged Event, Loop in Day, Dependent Chain, and On-Demand.

## What the user sets

| Setting | Options |
| --- | --- |
| **Times** | One or more times of day (up to 12), e.g. 8:00 AM, 12:30 PM, 8:00 PM |
| **Repeat** | Toggle, on by default. Off means it runs only on the chosen dates |
| **Pattern** (when repeating) | Every day · Days of the week (any of Mon–Sun) · Days of the month (any of 1–31, plus "last day") · Every N days, starting on a date |
| **Dates** (when not repeating) | One or more specific dates |
| **Grace period** | How long after a slot's time it can still be logged before it counts as missed: Until next slot (default) · 15 min · 30 min · 1 hour · 2 hours · 4 hours |

Days of the month that don't exist in a month (the 31st in April) fall on the month's last day,
unless "last day" is also chosen, in which case they're skipped.

## Slots

Each time on each scheduled day is a **slot**. At any moment, a routine has:
- the **current slot**: the earliest slot that isn't done or missed yet;
- its **status**: upcoming (in the future), due (its time has passed), or done.

### Logging
- A log completes the **current slot**, whether it's late (the slot's time has passed) or early
  (the slot is still upcoming, even hours ahead). The card then shows the next slot.
- Early logging only reaches **one slot ahead**: once the upcoming slot is done, more logs are
  kept as extra logs (they still count in stats) but don't complete further slots.

### Missed slots
- A slot that's still not done when its **grace period** ends is **missed**: it's added to the
  routine's missed tally, and the routine moves on to the next slot. The grace period never
  reaches past the next slot's time; "Until next slot" ends exactly there.
- The last slot of a non-repeating schedule uses its grace period, or the end of its day for
  "Until next slot".
- The tally shows on the card and in stats, with a **Reset tally** action. Resetting is manual only.

### Why missed slots are worked out, not stored
Slots and logs decide everything: a slot is done if a log matched it and missed if not. Every
device works out the same tally from the same logs, so there's no counter to get out of step
between devices (two phones counting the same miss), and editing or deleting a log corrects the
tally on its own. The only stored values are `missedTallyResetAtMillis` and, as today,
`nextDueAtMillis` (the current slot, for reminders and sorting).

Matching logs to slots: walk slots in order from the reset point (or the routine's creation);
each slot takes the first unused log between the previous slot's time and the next slot's time,
or, for early logs, the window before its own time that follows the previous slot.

## Data (routine fields)

All optional, so existing routines and older backups read as before.

`ruleType` gains `SET_TIMES`. A routine with that rule carries one `setTimes` object (Android stores it as JSON in the
`setTimesJson` column):

| Field | Type | Notes |
|---|---|---|
| `timesMinutes` | list of int (0–1439) | sorted, 1–12 entries |
| `repeats` | bool | default true |
| `pattern` | `DAILY` · `DAYS_OF_WEEK` · `DAYS_OF_MONTH` · `EVERY_N_DAYS` | when repeating |
| `daysOfWeek` | int bitmask, Mon = 1 … Sun = 64 | |
| `daysOfMonth` | list of int, 1–31, 0 = last day | |
| `everyNDays` | int, 2–365 | with `startDate` |
| `startDate` | `yyyy-MM-dd` (local) | anchor for every N days |
| `dates` | list of `yyyy-MM-dd` | when not repeating, up to 31 |
| `graceMinutes` | int, 0 = until next slot | 15, 30, 60, 120, or 240 |
| `editedAtMillis` | long | last change to the schedule; the tally starts again from here |
| `tallyResetAtMillis` | long or null | "Reset tally" |

Slots are counted from the latest of the routine's creation, `editedAtMillis` and
`tallyResetAtMillis`. A routine whose schedule is missing or unreadable is treated as On-Demand.

Times are local wall-clock times, so "8:00 AM" stays 8:00 AM across daylight-saving changes and
when travelling.

## Changes by area

- **Schedule engine** (all three apps): slot generation, current slot, matching, missed tally.
  Pure functions with shared test cases (DST changes, month ends, leap days, every-N across
  months, early and late logs, logging twice).
- **Editor**: the new rule with a time list, repeat toggle, pattern picker, and dates.
- **Card and detail**: next slot ("Next: 8:00 PM"), today's slots as done / missed / upcoming,
  and the missed tally.
- **Reminders**: scheduled for the current slot, as today.
- **Sync, backups, folder sync**: the new fields. Backups and folder files say schema version 2
  only once a routine uses this rule; older apps then skip those files instead of dropping the
  schedule ("Update Cadence"). Firestore documents carry `setTimes` only for this rule.
- **Firestore rules**: the new rule type and fields for private and shared routines, with tests.
- **Room** (Android v7) and **SwiftData** (iOS): new columns and properties.

## Rollout
The new Firestore rules accept everything the old ones did, so they can be deployed any time;
they're needed before a routine with this rule can sync through Google. Update every device
before using the rule: an older app doesn't understand it.

## Decisions
- **Missed:** after the routine's grace period, chosen by the user (default "Until next slot").
- **Reset tally:** manual only.
