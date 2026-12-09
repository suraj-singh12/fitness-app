# Plan calendar, missed sessions and recovery weeks

Pure logic in `core-domain` (`PlanCalendar.kt`, `Training.kt`), method version `calendar/1`, with the adherence rules of `adherence/1`.

## Month grid

`PlanCalendar.month` builds whole weeks, Monday to Sunday, from the Monday on or before the first of the month to the Sunday on or after its last day (4 to 6 rows). Each day holds the activities that started on that local day (newest first) and the plan entries dated that day with their adherence status. Each week holds the moving minutes of its activities and the planned minutes of its entries that are not skipped. The week start is fixed to Monday and is not taken from the device locale (OI-141).

Statuses shown: done, partly done, missed, due today, upcoming, skipped. Every day cell has a content description with the date, whether it is today, how many activities were recorded and each planned session with its status, so the markers are not the only carrier of the information.

## Missed sessions

A planned session is missed when its date has passed and no activity of the workout's sport on that day reaches the threshold (`PlanAdherence`). The athlete can move it to another day (`PlanEdits.reschedule`, which also clears a skip) or skip it (`PlanEdits.setSkipped`). A skipped session has status SKIPPED, is kept for history, does not count as missed and is left out of the adherence percentage. An activity recorded on a skipped day still completes the session. Missed sessions of the last 7 days are offered on Today with "Move to today" and "Skip it", and in the day detail and the plan list. Nothing is moved or skipped automatically.

## Recovery weeks

Choose a plan in the month calendar. Its marks use Monday dates, and all four rule settings are saved on that plan. Existing plans without saved rules use the earlier device settings or the documented defaults. The calendar shows the selected plan’s sessions alongside all recorded activities.

The default suggestion uses the three consecutive prior weeks, each with at least 60 recorded moving minutes, and excludes marked recovery weeks. It suggests considering 70% of their average. The warning compares time planned on this plan with recent recorded moving time, using an 85% threshold. Workouts defined only by distance and activities tracked elsewhere can make the comparison incomplete. A blank history week supplies no evidence of training volume. Marking a recovery week does not rewrite the sessions.

A meta-analysis of competitive tapering found that reducing training volume before a competition can improve performance while maintaining intensity and frequency. It does not validate a three-plus-one schedule, the 70% and 85% defaults, or moving minutes as an individualized measure of readiness. The defaults are editable planning heuristics. Independent coach review remains open. [Bosquet et al., 2007, PMID 17762369](https://pubmed.ncbi.nlm.nih.gov/17762369/)

## Storage and sync

The plan document keeps its earlier shape. `skipped` is written on an entry only when true, and `recoveryWeeks` (a list of Monday dates) only when not empty, so plans written by older builds read unchanged and older builds ignore the new fields. Optional `recoveryRules` carries the four thresholds. All three additions travel with the plan document (ADR 0014).

## Evidence

`PlanCalendarTest` (core-domain, 9 tests), `PlanCalendarComposeTest` (11 Robolectric tests with fixed dates), `PlanEditingViewModelTest` (real stores). No device run.
