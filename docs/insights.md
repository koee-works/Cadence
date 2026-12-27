# Insights: routine stats and smart scheduling

Status: agreed; builds after the At Set Times rule. Builds on the "At Set Times" rule (docs/scheduled-times.md) for slot-based
stats and suggestions.

Today the routine detail shows the average, shortest, and longest gap between logs. This plan
adds three layers, each useful on its own:

1. **Richer routine stats** on the routine detail screen.
2. **Smart schedule suggestions** from logging history, also on the routine detail screen.
3. Later, if wanted: **an overview** across routines.

Everything is computed on the device from the event logs already stored. Nothing new is sent
anywhere, and it works with every sync option, including Local Only.

## 1. Routine stats (detail screen)

A **Stats** section with a range picker (7 days · 30 days · 90 days · All).

| Stat | Shown as | For |
| --- | --- | --- |
| Logs per day, and the trend | Small bar chart by day; "↑ 12% vs previous period" | All |
| Gap between logs | Median, typical range (middle 50%), shortest and longest; histogram | All |
| Time of day | Hour-by-weekday heat map | All |
| On time | % logged by the due time, average lateness when late | From Logged Event, Loop in Day, Dependent Chain, At Set Times |
| Missed | Tally and % of slots; which slots get missed most (e.g. "8 PM, weekends") | At Set Times |
| Streak | Current and best run of days with at least one completed log | All |
| Who logged | Count per member | Shared profiles |

Medians and ranges are used instead of averages, so one forgotten log doesn't skew the numbers.

## Later: an overview across routines

Not in the first version: Insights live in each routine's own summary. A cross-routine view
(consistency ranking, busiest hours, drift) can be added later if it's wanted.

## 2. Smart schedule suggestions

Suggestions are explained, never applied silently: "You've logged this around **7:40 AM** on
18 of the last 21 weekdays. Move the 8:00 AM time to 7:40 AM?" with **Apply** and **Not now**.

| Rule | What's suggested | From |
| --- | --- | --- |
| At Set Times | Move a time to when it's actually done | Median log time per slot, and its spread |
| From Logged Event | A new interval | Median gap between logs (gaps over 2.5× your typical gap, like nights, left out) |
| Loop in Day | A new start time, and a new interval | Typical first log of the day; median gap within a day |
| Dependent Chain | A new delay | Median time from each prerequisite log to the first log after it |
| On-Demand | Nothing: there's no schedule | |

Splitting At Set Times into weekday and weekend times waits for schedules that can hold both.
Loop in Day's end time isn't suggested: the last log of the day depends on the interval as much
as on the end.

When a suggestion appears:
- **Enough data:** at least 10 samples (logs, gaps, days or chains) over at least 14 days, in the
  last 60 days.
- **Long gaps:** a gap counts unless it's over 2.5× your *typical* (median) gap. It used to be
  2.5× the current setting, which meant a badly set interval (set 1h, really 3h) threw out every
  real gap and could never be corrected.
- **Recent weeks count most:** the median and spread are weighted so a sample's weight halves every
  21 days. A routine that's changing (a baby's feeds stretching) is followed sooner. The counts
  (10 samples, "around N of M") stay plain.
- **A real difference:** median at least 15 minutes from the current setting (and at least 10%
  of an interval), rounded to 5 minutes (15 for intervals of 2 hours or more).
- **Consistency:** the middle 50% of samples fall within 45 minutes (or half the typical interval,
  if longer), so scattered logs don't trigger it.
- **Not nagging:** "Hide for 30 Days" hides that suggestion for 30 days on that device. A routine whose
  schedule was changed in the last 14 days gets none: At Set Times knows when on every device;
  other rules know only on the device that made the change. Applying a suggestion doesn't start
  this wait, so a routine's other suggestions stay.

**Suggested Timing section.** One section in the routine's details, tinted with the routine's
own colour, on every platform. Each suggestion shows what it changes ("Interval"), the change
("1h → 3h", new value large), the evidence, then **Apply** (filled in the routine colour) and
**Hide for 30 Days**. Applying adds a line saying what changed, with **Undo** (which applies the
reverse change) for as long as you stay on the page. When there's nothing to apply it says why,
so the feature is never invisible: paused; owner only (shared profiles); schedule changed recently
(and when checking resumes); hidden (with **Show Again**); still collecting (progress towards 10
samples over 14 days); timing varies too much; or the schedule already matches. On-Demand
routines show no section. The engines' `timingStatus` returns this, with the same cases on each
platform.

Applying an At Set Times suggestion restarts the missed tally (`tallyResetAtMillis`) rather than
marking the schedule edited, so it doesn't start the 14-day wait and the routine's other times
keep their suggestions.

**Hint on Today.** A routine with a suggestion ready shows a small sparkle in its colour beside
its name on the Today page. It uses the same check as the section.

These are plain statistics (medians and percentiles), so every suggestion can show its
evidence. Learned models can come later if the simple version proves too blunt.

## How it's built

- An **analytics module** on each platform (Kotlin, TypeScript, Swift), pure functions over
  logs and routine settings, with the same test cases on each, like the sync conflict resolver.
- **Charts:** Compose Canvas on Android, Swift Charts on iPhone, SVG on web, following the
  existing colours and the Animations setting.
- **Speed:** stats are computed when a screen opens, over at most a year of logs, and cached
  until a log changes.

## Build order

1. At Set Times rule (docs/scheduled-times.md).
2. Analytics module and the routine detail Stats section.
3. Smart suggestions on the routine detail: At Set Times first, then every rule with a schedule.

## Decisions

- **Where:** in each routine's summary (the routine detail screen), not a separate tab.
- **Streaks:** days with at least one completed log.
- **Shared profiles:** suggestions show to the profile's owner only.
