# Insights: routine stats and smart scheduling

Status: proposal. Builds on the "At Set Times" rule (docs/scheduled-times.md) for slot-based
stats and suggestions.

Today the routine detail shows the average, shortest, and longest gap between logs. This plan
adds three layers, each useful on its own:

1. **Richer routine stats** on the routine detail screen.
2. **An Insights overview** across routines.
3. **Smart schedule suggestions** from logging history.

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
| Streak | Current and best run of days with every slot done (or at least one log) | All |
| Who logged | Count per member | Shared profiles |

Medians and ranges are used instead of averages, so one forgotten log doesn't skew the numbers.

## 2. Insights overview

A screen reached from Summary (or a fifth tab, see open questions) that compares routines:

- **Consistency ranking:** routines by on-time %, with the change from the previous period.
- **Busiest hours:** a combined heat map of all logs.
- **Drift:** routines whose typical log time has moved more than 30 minutes over the period.
- **Missed this week:** At Set Times routines with missed slots.

Tapping any row opens that routine's stats.

## 3. Smart schedule suggestions

Suggestions are explained, never applied silently: "You've logged this around **7:40 AM** on
18 of the last 21 weekdays. Move the 8:00 AM time to 7:40 AM?" with **Apply** and **Not now**.

| Rule | What's suggested | From |
| --- | --- | --- |
| At Set Times | Move a time to when it's actually done; split weekday and weekend times when they differ by 45+ min | Median log time per slot, and its spread |
| From Logged Event | A new interval | Median gap between logs |
| Loop in Day | A new window start and end | Typical first and last log of the day |

When a suggestion appears:
- **Enough data:** at least 10 matched logs over at least 14 days.
- **A real difference:** median at least 15 minutes from the current setting, rounded to 5 minutes.
- **Consistency:** the middle 50% of logs fall within 45 minutes, so scattered logs don't trigger it.
- **Not nagging:** "Not now" hides that suggestion for 30 days, and a routine edited in the last
  14 days gets none.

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
3. Insights overview.
4. Smart suggestions, starting with At Set Times.

## Open questions

1. **Where Insights lives:** inside the Summary tab (proposed, keeps four tabs), or a fifth tab?
2. **Streaks:** count days with every slot done, or any day with at least one log?
3. **Suggestions for shared profiles:** shown to the owner only, or to every member?
