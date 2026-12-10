# Plan calendar, missed sessions and recovery weeks

Pure logic in `core-domain` (`PlanCalendar.kt`, `Training.kt`), method version `calendar/1`, with the adherence rules of `adherence/1`.

## Month grid

`PlanCalendar.month` builds whole weeks, Monday to Sunday, from the Monday on or before the first of the month to the Sunday on or after its last day (4 to 6 rows). Each day holds the activities that started on that local day (newest first) and the plan entries dated that day with their adherence status. Each week holds the moving minutes of its activities and the planned minutes of its entries that are not skipped. The week start is fixed to Monday and is not taken from the device locale (OI-141).

Statuses shown: done, partly done, missed, due today, upcoming, skipped. Every day cell has a content description with the date, whether it is today, how many activities were recorded and each planned session with its status, so the markers are not the only carrier of the information.

## Missed sessions

A planned session is missed when its date has passed and no activity of the workout's sport on that day reaches the threshold (`PlanAdherence`). The athlete can move it to another day (`PlanEdits.reschedule`, which also clears a skip) or skip it (`PlanEdits.setSkipped`). A skipped session has status SKIPPED, is kept for history, does not count as missed and is left out of the adherence percentage. An activity recorded on a skipped day still completes the session. Missed sessions of the last 7 days are offered on Today with "Move to today" and "Skip it", and in the day detail and the plan list. Nothing is moved or skipped automatically.

## Recovery weeks

A week is a recovery week when its Monday is in `TrainingPlan.recoveryWeekStarts`. The athlete marks and unmarks weeks in the day detail. Marks are stored on the plan named "My plan", created when needed, and are removed from every plan when unmarked. The calendar labels the week with its planned minutes.

`RecoveryWeeks.suggest` offers an easier week for the current week when each of the three weeks before it had at least 60 recorded minutes and none was a recovery week. The suggestion states the average of those weeks and a target of 70% of it. `RecoveryWeeks.warning` reports a marked recovery week that still plans more than 85% of the average of the three build weeks before it. Accepting a suggestion only marks the week. The athlete changes the plan.

The three-weeks-then-an-easier-week pattern, the 70% target and the 85% warning limit are conventions of coaching practice and are engineering defaults, not results of a study. The rule does not know the athlete's age, fitness, illness or stress, and a week with no recording counts as untrained, not as rest by choice. Both are suggestions to be judged by the athlete.

## Storage and sync

The plan document keeps its earlier shape. `skipped` is written on an entry only when true, and `recoveryWeeks` (a list of Monday dates) only when not empty, so plans written by older builds read unchanged and older builds ignore the new fields. They sync with the plan document (ADR 0014).

## Evidence

`PlanCalendarTest` (core-domain, 9 tests), `PlanCalendarComposeTest` (11 Robolectric tests with fixed dates), `PlanEditingViewModelTest` (real stores). No device run.
