# Frontend audit

Status: static audit plus Robolectric Compose tests. **No control was exercised on a device or emulator** (no KVM, no usable system image; see `docs/verification/acceptance-status.md`). Nothing here is runtime, TalkBack or hardware evidence.

## Method

1. `tools/frontend_audit.py` lists every interactive Compose control under `app/src/main/java/com/recoveredfitness/app/ui` (buttons, chips, switches, text fields, navigation items, clickable rows, touch gestures) with file, line, label, test tag and the start of the handler. "Status" is lexical: UNWIRED means an empty `onClick`. The script found none.
2. Several screens take callbacks with no-op defaults (`ActivityDetailScreen`, `TrainingScreen`, `YouScreen` through `SyncActions`, `PrivacyActions`). A default is only a risk when production does not pass the real handler, so each production call site was read: `AppShell.kt` lines for `ActivityDetailScreen`, `TrainingScreen` and `YouScreen` pass a view model or host method for every parameter. Parameters left at their default in production: none.
3. A search for `TODO`, `placeholder`, `coming soon`, `not implemented` and `Lorem` in `ui/` found nothing. `UnavailableNote` is the only deliberate "cannot work yet" component and it states the reason.
4. Robolectric tests (`ShellComposeTest`, `InsightsComposeTest`, `PlanCalendarComposeTest`, `ToolsComposeTest`, `TrainingIntelligenceComposeTest`) click through the real `AppShell` with real stores, so removing a handler or a section makes them fail.

## Training capabilities against the master spec

Every row names the pure Kotlin implementation, the screen where the user sees it, and the test that fails if the wiring is removed.

| Capability | Implementation | Screen | Test | Gap |
|---|---|---|---|---|
| Session RPE | `TrainingLoad.sessionRpe`, `RpeScale` | Finish dialog, activity detail chips `detail-rpe-N`, manual entry | `ShellComposeTest`, `InsightsComposeTest` rated run | none |
| Heart-rate load | `TrainingLoad.edwardsTrimp`, `TrainingLoad.banisterTrimp` | Insights method chips and selected trend | `InsightsTest`, `InsightsComposeTest` | Requires valid profile inputs and sufficient samples |
| Heart rate zones | `ZoneModel`, `Insights.heartRateZones` | You (zone table), activity detail "Time in heart rate zones" (`hr-zones`) | `TrainingIntelligenceComposeTest` zone tests, `TrainingIntelligenceTest` | zone fractions are the Edwards scheme, not individualised |
| Power zones and normalized power | `Insights.powerZones`, `PowerMetrics.normalizedPower` | Activity detail (`power-zones`, `normalized-power`) | `TrainingIntelligenceComposeTest` power ride test | needs FTP for zones |
| Acute and chronic load, fitness and fatigue trend | `LoadTrends.ewma`, `Insights.trainingLoad` | Insights load cards and interactive chart (`load-chart`) | `InsightsComposeTest`, `TrainingIntelligenceComposeTest` | descriptive trend only, not a readiness score |
| Monotony and strain | `LoadTrends.monotonyStrain` | Insights (`load-monotony`) | `InsightsTest` | SD convention unverified (OI-124) |
| Best efforts and PRs | `BestEfforts`, `PersonalRecords` | Insights personal bests, detail "Best efforts" with record marks | `InsightsComposeTest` | running, walking, hiking only |
| Power bests | `Insights.powerBests` | Insights "Power" (`power-bests`) | `TrainingIntelligenceComposeTest` | needs a power meter |
| Aerobic efficiency, HR drift, decoupling | `Physiology` | Activity detail analysis | `InsightsComposeTest` | not terrain corrected, steady efforts only |
| Critical speed | `CriticalModels.criticalSpeed` | Insights (`critical-speed` with caveat) | `InsightsComposeTest` | efforts may not be maximal |
| Critical power | `Insights.criticalPower` | Insights (`critical-power` with caveat) | `TrainingIntelligenceComposeTest` | efforts may not be maximal |
| Race predictions | `Insights.racePredictions` (Riegel 1981) | Insights "Race estimates" (`race-predictions`) | `TrainingIntelligenceComposeTest`, `TrainingIntelligenceTest` | estimate only, optimistic for long extrapolation |
| Structured workouts | `Workout`, `WorkoutForm` | Training builder, Record workout guidance | `ShellComposeTest`, `ToolsComposeTest` | not run on a device |
| Plans and adherence | `PlanAdherence`, `PlanCalendar`, `PlanEdits` | Training list and month calendar | `PlanCalendarComposeTest`, `PlanEditingViewModelTest` | week start fixed to Monday, sessions matched by sport and day (OI-141) |
| Recovery week rules | `RecoveryWeeks`, `RecoveryThresholds` | Training month view "Recovery week rules" (`recovery-rules`) | `TrainingIntelligenceComposeTest`, `PlanCalendarTest` | defaults unreviewed, stated on screen |
| Goals | `GoalStore` | Training "Weekly distance goal" | `ShellComposeTest` | one goal type only |
| Historical comparison | `TrainingAnalytics.weekly/monthly`, `weekComparison` | Insights totals (`weekly-comparison`) | `TrainingIntelligenceComposeTest` | compares the two most recent weeks with activities, no custom ranges |
| Time in zones per activity | `Insights.heartRateZones/powerZones` | Activity detail zone bars | `TrainingIntelligenceComposeTest` | uses the profile's current maximum and FTP, not the values at the time |
| Grade-adjusted pace | `GradeAdjustedPace.estimate` | Outdoor run detail, Analysis | `GradeAdjustedPaceTest` | Terrain and elevation field calibration pending |

## Phone-only users (no strap, no power meter)

| Metric | Without sensors | Shown as |
|---|---|---|
| Load | session RPE times active minutes | Works. Insights says so (`phone-only-note`) and lists unrated activities as missing |
| Distance, pace, elevation, splits, laps | GPS | Works |
| Best efforts, race estimates, critical speed | GPS track | Works for runs, walks, hikes |
| Heart rate zones, drift, decoupling, efficiency | needs heart rate | "Not enough data" with the missing input named |
| Power bests, normalized power, critical power | needs power | "Not enough data" or "needs power meter data" |

## Accessibility and layout checks

| Check | Result | Evidence |
|---|---|---|
| Charts have a content description and a state description with the value under the cursor | yes (`InteractiveChart`, `LoadTrendChart`) | `TrainingIntelligenceComposeTest` reads the readout |
| Charts work without touch | yes, step buttons "Earlier/Later point" and "Earlier/Later day" | same |
| Zone bars carry numbers as text, colour is never the only carrier | yes (`ZoneBars` labels) | zone tests assert the text |
| Headings marked | `SectionTitle` and the recovery rules title use `heading()` | static |
| Large font | Insights renders at font scale 2 with chart, step buttons and race estimates reachable | `TrainingIntelligenceComposeTest` dark and 2x test |
| Dark theme | Insights renders in dark | same test. Contrast ratios are in `design-system.md`, not re-measured |
| Small screen (320 x 568 dp) | Insights and recovery rules reachable by scrolling | `TrainingIntelligenceSmallScreenTest` |
| Minimum touch target 48 dp | Material 3 buttons and chips enforce it; custom clickable rows (`pb-*`, `power-best-*`, calendar day cells at 52 dp) rely on row height | static, TalkBack and Accessibility Scanner not run (D-20) |
| Error and recovery states | every analytic returns an insufficiency reason; recording recovery and sync failure states are covered by earlier features | `InsightsComposeTest`, `ShellComposeTest` |

## Open gaps found by this audit

- Insights lets the athlete select one load model at a time. Banister needs resting and maximum heart rate and the profile coefficient choice.
- The week start is Monday everywhere (`PlanEdits.mondayOf`), and stored recovery weeks are keyed by Monday. A locale setting would need a migration of stored recovery weeks. Disclosed on screen, tracked in OI-141.
- Time in zones uses the current profile values, so changing the maximum heart rate changes past activities' zones.
- The personal best and power board read every track or power stream once per set of activities, in memory only.
- Everything above is unexecuted on a device. The cases to run are D-23 to D-28 in `docs/testing/physical-device-acceptance.md`.

## Control inventory

Generated by `python3 tools/frontend_audit.py`. Regenerate it after changing screens.

| File:line | Control | Label | Test tag | Handler | Status |
|---|---|---|---|---|---|
| AppShell.kt:100 | NavigationBarItem | (see source) |  | `{ tab = t; openActivity = null; manualEntry = false; insight` | wired |
| components/Charts.kt:47 | detectTapGestures | (see source) |  | `see source` | wired |
| components/Charts.kt:48 | detectHorizontalDragGestures | (see source) |  | `see source` | wired |
| components/Charts.kt:64 | OutlinedButton | Earlier point |  | `{ onCursor(((cursor ?: 0) - 1).coerceAtLeast(0)) }` | wired |
| components/Charts.kt:66 | OutlinedButton | Later point |  | `{ onCursor(((cursor ?: -1) + 1).coerceAtMost(n - 1)) }` | wired |
| screens/InsightsScreen.kt:112 | detectTapGestures | (see source) |  | `see source` | wired |
| screens/InsightsScreen.kt:113 | detectHorizontalDragGestures | (see source) |  | `see source` | wired |
| screens/InsightsScreen.kt:132 | OutlinedButton | Earlier day | load-earlier | `{ cursor = ((cursor ?: n) - 1).coerceIn(0, n - 1) }` | wired |
| screens/InsightsScreen.kt:134 | OutlinedButton | Later day | load-later | `{ cursor = ((cursor ?: -1) + 1).coerceIn(0, n - 1) }` | wired |
| screens/InsightsScreen.kt:162 | TextButton | Back to training |  | `onBack` | wired |
| screens/InsightsScreen.kt:200 | TextButton | (see source) | load-item-${l.activityId} | `{ onOpenActivity(l.activityId) }` | wired |
| screens/InsightsScreen.kt:212 | TextButton | (a.name ?: a.type.label |  | `{ onOpenActivity(a.id) }` | wired |
| screens/InsightsScreen.kt:222 | clickable | (see source) | pb-${b.targetMeters.toInt()} | `see source` | wired |
| screens/InsightsScreen.kt:255 | clickable | (see source) | power-best-${b.durationSec.toInt()} | `see source` | wired |
| screens/ManualEntryScreen.kt:47 | TextButton | Back to activities |  | `onClose` | wired |
| screens/ManualEntryScreen.kt:51 | FilterChip | t.label | manual-sport-${t.name} | `see source` | wired |
| screens/ManualEntryScreen.kt:54 | OutlinedTextField | Date (yyyy-mm-dd) | manual-date | `see source` | wired |
| screens/ManualEntryScreen.kt:55 | OutlinedTextField | Start (hh:mm) | manual-time | `see source` | wired |
| screens/ManualEntryScreen.kt:58 | OutlinedTextField | Hours | manual-hours | `see source` | wired |
| screens/ManualEntryScreen.kt:59 | OutlinedTextField | Minutes | manual-minutes | `see source` | wired |
| screens/ManualEntryScreen.kt:62 | OutlinedTextField | Distance (km), optional | manual-distance | `see source` | wired |
| screens/ManualEntryScreen.kt:63 | OutlinedTextField | Climb (m), optional | manual-climb | `see source` | wired |
| screens/ManualEntryScreen.kt:65 | OutlinedTextField | Name, optional | manual-name | `see source` | wired |
| screens/ManualEntryScreen.kt:66 | OutlinedTextField | Notes, optional |  | `see source` | wired |
| screens/ManualEntryScreen.kt:69 | FilterChip | $n | manual-rpe-$n | `see source` | wired |
| screens/ManualEntryScreen.kt:72 | Button | Save activity | manual-save | `{ onSave(ManualEntryForm(type, date, time, hours, minutes, k` | wired |
| screens/PlanCalendarScreen.kt:78 | TextButton | Previous | calendar-prev | `{ offset--; selected = null }` | wired |
| screens/PlanCalendarScreen.kt:80 | TextButton | Next | calendar-next | `{ offset++; selected = null }` | wired |
| screens/PlanCalendarScreen.kt:82 | TextButton | Back to this month |  | `{ offset = 0; selected = null }` | wired |
| screens/PlanCalendarScreen.kt:101 | OutlinedButton | Mark this week as a recovery week | recovery-accept | `{ onRecoveryWeek(s.weekStart, true) }` | wired |
| screens/PlanCalendarScreen.kt:115 | TextButton | (a.name ?: a.type.label | day-activity-${a.id} | `{ onOpenActivity(a.id) }` | wired |
| screens/PlanCalendarScreen.kt:122 | OutlinedButton | Move | move-${e.entry.id} | `{ moving = plan.id to e.entry.id }` | wired |
| screens/PlanCalendarScreen.kt:124 | OutlinedButton | Skip | skip-${e.entry.id} | `{ onSkip(plan.id, e.entry.id, true) }` | wired |
| screens/PlanCalendarScreen.kt:125 | OutlinedButton | Restore | unskip-${e.entry.id} | `{ onSkip(plan.id, e.entry.id, false) }` | wired |
| screens/PlanCalendarScreen.kt:128 | OutlinedButton | Schedule a workout here | schedule-here | `{ picking = day.date }` | wired |
| screens/PlanCalendarScreen.kt:129 | OutlinedButton | if (recovery | toggle-recovery | `{ onRecoveryWeek(weekStart, !recovery) }` | wired |
| screens/PlanCalendarScreen.kt:134 | Button | Move to | move-dialog | `see source` | wired |
| screens/PlanCalendarScreen.kt:135 | Button | Cancel |  | `{ moving = null }` | wired |
| screens/PlanCalendarScreen.kt:136 | TextButton | if (d == 0 | move-to-$date | `{ moving = null; onReschedule(planId, entryId, date) }` | wired |
| screens/PlanCalendarScreen.kt:139 | Button | Schedule on $date |  | `see source` | wired |
| screens/PlanCalendarScreen.kt:140 | Button | Cancel |  | `{ picking = null }` | wired |
| screens/PlanCalendarScreen.kt:141 | TextButton | w.name | pick-${w.id} | `{ picking = null; onSchedule(w.id, date) }` | wired |
| screens/PlanCalendarScreen.kt:153 | clickable | (see source) | day-${day.date} | `onClick` | wired |
| screens/PlanCalendarScreen.kt:173 | OutlinedButton | Fewer build weeks | rules-weeks-minus | `{ tryChange { t.copy(buildWeeks = t.buildWeeks - 1) }` | wired |
| screens/PlanCalendarScreen.kt:174 | OutlinedButton | More build weeks | rules-weeks-plus | `{ tryChange { t.copy(buildWeeks = t.buildWeeks + 1) }` | wired |
| screens/PlanCalendarScreen.kt:177 | OutlinedButton | Easier target | rules-target-minus | `{ tryChange { t.copy(targetFraction = Math.round((t.targetFr` | wired |
| screens/PlanCalendarScreen.kt:178 | OutlinedButton | Harder target | rules-target-plus | `{ tryChange { t.copy(targetFraction = Math.round((t.targetFr` | wired |
| screens/PlanCalendarScreen.kt:180 | TextButton | Reset to defaults | rules-reset | `{ onChange(RecoveryWeeks.DEFAULTS) }` | wired |
| screens/RecordScreen.kt:116 | FilterChip | Fmt.sportLabel(t.name |  | `see source` | wired |
| screens/RecordScreen.kt:122 | FilterChip | Free recording |  | `see source` | wired |
| screens/RecordScreen.kt:123 | FilterChip | w.name |  | `see source` | wired |
| screens/RecordScreen.kt:171 | Button | Start |  | `{ actions.start(type, workoutId) }` | wired |
| screens/RecordScreen.kt:172 | OutlinedButton | Pause |  | `actions::pause` | wired |
| screens/RecordScreen.kt:173 | Button | Resume |  | `actions::resume` | wired |
| screens/RecordScreen.kt:174 | Button | Stop and save |  | `actions::stop` | wired |
| screens/RecordScreen.kt:176 | OutlinedButton | Lap | lap-button | `{ vm.markLap(snapshot.sessionId, activeMs, live.metrics.dist` | wired |
| screens/RecordScreen.kt:181 | OutlinedButton | Discard recording |  | `{ vm.discardPrompt.value = true }` | wired |
| screens/RecordScreen.kt:188 | Button | Discard |  | `{ vm.discardPrompt.value = false; actions.discardConfirmed()` | wired |
| screens/RecordScreen.kt:189 | Button | Keep recording |  | `{ vm.discardPrompt.value = false }` | wired |
| screens/RecordScreen.kt:195 | Switch | label |  | `see source` | wired |
| screens/RecordScreen.kt:225 | FilterChip | $n | rpe-$n | `see source` | wired |
| screens/RecordScreen.kt:230 | Button | Save effort | rpe-save | `{ chosen?.let(onPick) }` | wired |
| screens/RecordScreen.kt:231 | Button | Skip | rpe-skip | `onSkip` | wired |
| screens/TodayAndActivities.kt:66 | Button | Open recording |  | `onRecord` | wired |
| screens/TodayAndActivities.kt:76 | Button | Go to Record |  | `onRecord` | wired |
| screens/TodayAndActivities.kt:85 | Button | Move to today | missed-move-${m.entryId} | `{ onMoveMissed(m.planId, m.entryId, java.time.LocalDate.now(` | wired |
| screens/TodayAndActivities.kt:86 | OutlinedButton | Skip it | missed-skip-${m.entryId} | `{ onSkipMissed(m.planId, m.entryId) }` | wired |
| screens/TodayAndActivities.kt:103 | TextButton | %.0f%% of due sessions completed |  | `onOpenTraining` | wired |
| screens/TodayAndActivities.kt:116 | clickable | (see source) | activity-${a.id} | `onClick` | wired |
| screens/TodayAndActivities.kt:131 | OutlinedButton | Add manually | add-manual | `onAddManual` | wired |
| screens/TodayAndActivities.kt:133 | OutlinedTextField | Search name or notes |  | `see source` | wired |
| screens/TodayAndActivities.kt:135 | FilterChip | All |  | `see source` | wired |
| screens/TodayAndActivities.kt:136 | FilterChip | Fmt.sportLabel(t.name |  | `see source` | wired |
| screens/TodayAndActivities.kt:139 | FilterChip | when (s |  | `see source` | wired |
| screens/TodayAndActivities.kt:154 | TextButton | Back to activities |  | `onBack` | wired |
| screens/TodayAndActivities.kt:173 | FilterChip | $n | detail-rpe-$n | `see source` | wired |
| screens/TodayAndActivities.kt:174 | TextButton | Clear |  | `{ onRpe(null) }` | wired |
| screens/TodayAndActivities.kt:196 | OutlinedTextField | Name |  | `see source` | wired |
| screens/TodayAndActivities.kt:197 | OutlinedTextField | Notes |  | `see source` | wired |
| screens/TodayAndActivities.kt:198 | Button | Save details |  | `{ onSave(name, notes) }` | wired |
| screens/TodayAndActivities.kt:200 | OutlinedButton | Save track as route | save-route | `onSaveRoute` | wired |
| screens/TodayAndActivities.kt:205 | Checkbox | (see source) | hide-ends | `see source` | wired |
| screens/TodayAndActivities.kt:210 | OutlinedButton | Export GPX, TCX and FIT | export-all | `{ onExport(hideEnds) }` | wired |
| screens/TodayAndActivities.kt:212 | OutlinedButton | Share GPX | share-gpx | `{ onShare(ExportFormat.GPX, hideEnds) }` | wired |
| screens/TodayAndActivities.kt:213 | OutlinedButton | Share FIT | share-fit | `{ onShare(ExportFormat.FIT, hideEnds) }` | wired |
| screens/TodayAndActivities.kt:222 | OutlinedButton | Grant permissions | health-permissions | `onHealthPermissions` | wired |
| screens/TodayAndActivities.kt:223 | Button | Export | health-export | `onHealthExport` | wired |
| screens/TodayAndActivities.kt:227 | OutlinedButton | Delete activity |  | `{ confirmDelete = true }` | wired |
| screens/TodayAndActivities.kt:231 | Button | Delete |  | `{ confirmDelete = false; onDelete() }` | wired |
| screens/TodayAndActivities.kt:232 | Button | Cancel |  | `{ confirmDelete = false }` | wired |
| screens/ToolsScreens.kt:43 | TextButton | Back to You |  | `onBack` | wired |
| screens/ToolsScreens.kt:69 | Button | Scan for sensors | sensor-scan | `access::scan` | wired |
| screens/ToolsScreens.kt:70 | OutlinedButton | Disconnect | sensor-disconnect | `access::disconnect` | wired |
| screens/ToolsScreens.kt:74 | clickable | ${c.address}  ${c.rssi} dBm | sensor-${c.address} | `see source` | wired |
| screens/ToolsScreens.kt:87 | TextButton | Back to routes |  | `onClose` | wired |
| screens/ToolsScreens.kt:93 | OutlinedButton | Delete route | route-delete | `{ confirming = true }` | wired |
| screens/ToolsScreens.kt:95 | TextButton | Back to You |  | `onBack` | wired |
| screens/ToolsScreens.kt:99 | clickable | name | route-$id | `see source` | wired |
| screens/ToolsScreens.kt:105 | Button | Delete | route-delete-confirm | `{ confirming = false; onDelete(selected.id) }` | wired |
| screens/ToolsScreens.kt:106 | Button | Cancel |  | `{ confirming = false }` | wired |
| screens/ToolsScreens.kt:112 | TextButton | Back to You |  | `onBack` | wired |
| screens/ToolsScreens.kt:115 | Button | Choose a file | import-pick | `onPick` | wired |
| screens/ToolsScreens.kt:116 | OutlinedButton | Cancel import | import-cancel | `onCancel` | wired |
| screens/ToolsScreens.kt:118 | Button | Open the activity | import-open | `{ onOpenImported(id) }` | wired |
| screens/TrainingScreen.kt:83 | OutlinedButton | Insights: load, personal bests, critical | open-insights | `onInsights` | wired |
| screens/TrainingScreen.kt:91 | OutlinedTextField | Goal in kilometres |  | `see source` | wired |
| screens/TrainingScreen.kt:92 | Button | Save goal |  | `{ onGoal(km.toDoubleOrNull()) }` | wired |
| screens/TrainingScreen.kt:97 | FilterChip | List | plan-list-toggle | `{ monthView = false }` | wired |
| screens/TrainingScreen.kt:98 | FilterChip | Month | plan-month-toggle | `{ monthView = true }` | wired |
| screens/TrainingScreen.kt:111 | OutlinedButton | Move to today | list-move-${e.entry.id} | `{ onReschedule(plan.id, e.entry.id, today) }` | wired |
| screens/TrainingScreen.kt:112 | OutlinedButton | Skip | list-skip-${e.entry.id} | `{ onSkip(plan.id, e.entry.id, true) }` | wired |
| screens/TrainingScreen.kt:114 | OutlinedButton | Restore |  | `{ onSkip(plan.id, e.entry.id, false) }` | wired |
| screens/TrainingScreen.kt:115 | TextButton | Remove from plan |  | `{ onUnschedule(plan.id, e.entry.id) }` | wired |
| screens/TrainingScreen.kt:128 | Button | Record this |  | `{ onStartWorkout(w) }` | wired |
| screens/TrainingScreen.kt:129 | OutlinedButton | Schedule |  | `{ scheduling = w }` | wired |
| screens/TrainingScreen.kt:130 | TextButton | Delete |  | `{ deleting = w }` | wired |
| screens/TrainingScreen.kt:134 | Button | New workout |  | `{ building = true }` | wired |
| screens/TrainingScreen.kt:137 | Button | Schedule ${w.name} |  | `see source` | wired |
| screens/TrainingScreen.kt:138 | Button | Cancel |  | `{ scheduling = null }` | wired |
| screens/TrainingScreen.kt:139 | TextButton | if (d == 0 |  | `{ scheduling = null; onSchedule(w.id, date) }` | wired |
| screens/TrainingScreen.kt:143 | Button | Delete |  | `{ deleting = null; onDeleteWorkout(w.id) }` | wired |
| screens/TrainingScreen.kt:157 | OutlinedTextField | Name |  | `see source` | wired |
| screens/TrainingScreen.kt:158 | FilterChip | Fmt.sportLabel(t.name |  | `see source` | wired |
| screens/TrainingScreen.kt:159 | OutlinedTextField | Warm-up minutes |  | `see source` | wired |
| screens/TrainingScreen.kt:160 | OutlinedTextField | Repeats |  | `see source` | wired |
| screens/TrainingScreen.kt:161 | OutlinedTextField | Work minutes |  | `see source` | wired |
| screens/TrainingScreen.kt:162 | OutlinedTextField | Recovery minutes |  | `see source` | wired |
| screens/TrainingScreen.kt:163 | OutlinedTextField | Cool-down minutes |  | `see source` | wired |
| screens/TrainingScreen.kt:166 | FilterChip | when (k |  | `see source` | wired |
| screens/TrainingScreen.kt:169 | OutlinedTextField | Target low |  | `see source` | wired |
| screens/TrainingScreen.kt:170 | OutlinedTextField | Target high |  | `see source` | wired |
| screens/TrainingScreen.kt:174 | Button | Save workout |  | `{ val (w, e) = WorkoutForm.build(name, sport, warm, reps, wo` | wired |
| screens/TrainingScreen.kt:175 | OutlinedButton | Cancel |  | `onCancel` | wired |
| screens/YouScreen.kt:66 | OutlinedButton | Sensors | tool-sensors | `{ onOpenTool(Tool.SENSORS) }` | wired |
| screens/YouScreen.kt:67 | OutlinedButton | Saved routes | tool-routes | `{ onOpenTool(Tool.ROUTES) }` | wired |
| screens/YouScreen.kt:68 | OutlinedButton | Import a GPX, TCX or FIT file | tool-import | `{ onOpenTool(Tool.IMPORT) }` | wired |
| screens/YouScreen.kt:75 | Switch | (see source) |  | `see source` | wired |
| screens/YouScreen.kt:97 | OutlinedTextField | Maximum heart rate (bpm) |  | `see source` | wired |
| screens/YouScreen.kt:98 | OutlinedTextField | Resting heart rate (bpm) |  | `see source` | wired |
| screens/YouScreen.kt:99 | OutlinedTextField | Cycling FTP (W) |  | `see source` | wired |
| screens/YouScreen.kt:100 | OutlinedTextField | Running threshold pace (seconds per km) |  | `see source` | wired |
| screens/YouScreen.kt:101 | OutlinedTextField | Birth year |  | `see source` | wired |
| screens/YouScreen.kt:104 | FilterChip | label |  | `see source` | wired |
| screens/YouScreen.kt:107 | Button | Save profile |  | `{ onSave(AthleteProfile(maxHr.toIntOrNull(), restHr.toIntOrN` | wired |
| screens/YouScreen.kt:131 | Switch | Switch account or server. Your current s |  | `see source` | wired |
| screens/YouScreen.kt:132 | OutlinedTextField | Server address (https) |  | `see source` | wired |
| screens/YouScreen.kt:133 | OutlinedTextField | Email |  | `see source` | wired |
| screens/YouScreen.kt:134 | OutlinedTextField | Password |  | `see source` | wired |
| screens/YouScreen.kt:136 | Button | Sign in |  | `{ actions.signIn(url, email, password, false); password = ""` | wired |
| screens/YouScreen.kt:137 | OutlinedButton | Create account |  | `{ actions.signIn(url, email, password, true); password = "";` | wired |
| screens/YouScreen.kt:138 | TextButton | Cancel |  | `{ switching = false; password = "" }` | wired |
| screens/YouScreen.kt:143 | Button | Sync now |  | `actions` | wired |
| screens/YouScreen.kt:144 | OutlinedButton | Switch account or server |  | `{ switching = true }` | wired |
| screens/YouScreen.kt:146 | OutlinedButton | Sign out and turn sync off |  | `{ confirmSignOut = true }` | wired |
| screens/YouScreen.kt:147 | OutlinedButton | Upload ${s.localOnly} local activities t | sync-offer | `actions` | wired |
| screens/YouScreen.kt:148 | OutlinedButton | Delete my synchronized data on the serve |  | `{ confirmDelete = "data" }` | wired |
| screens/YouScreen.kt:149 | OutlinedButton | Delete my account |  | `{ confirmDelete = "account" }` | wired |
| screens/YouScreen.kt:156 | Button | Retry failed | sync-retry | `actions` | wired |
| screens/YouScreen.kt:157 | OutlinedButton | Discard failed |  | `actions` | wired |
| screens/YouScreen.kt:170 | Checkbox | Also upload ${o.workouts} workouts, ${o. |  | `see source` | wired |
| screens/YouScreen.kt:174 | Button | Upload | migrate-confirm | `{ actions.confirmMigration(withDocs) }` | wired |
| screens/YouScreen.kt:175 | Button | Not now | migrate-decline | `actions` | wired |
| screens/YouScreen.kt:178 | Checkbox | Sync turns off. By default your activiti |  | `see source` | wired |
| screens/YouScreen.kt:179 | Button | Sign out |  | `{ confirmSignOut = false; actions.signOut(removeData); remov` | wired |
| screens/YouScreen.kt:180 | Button | Cancel |  | `{ confirmSignOut = false }` | wired |
| screens/YouScreen.kt:186 | OutlinedTextField | Password to confirm |  | `see source` | wired |
| screens/YouScreen.kt:187 | Checkbox | Also remove this account's activities fr |  | `see source` | wired |
| screens/YouScreen.kt:190 | Button | Delete |  | `{ if (kind == "account") actions.deleteAccount(deletePasswor` | wired |
| screens/YouScreen.kt:191 | Button | Cancel |  | `{ confirmDelete = null; deletePassword = "" }` | wired |
| screens/YouScreen.kt:202 | OutlinedButton | Export all data as JSON |  | `host::exportJson` | wired |
| screens/YouScreen.kt:204 | OutlinedTextField | Backup passphrase (8 or more characters) |  | `see source` | wired |
| screens/YouScreen.kt:206 | Button | Create encrypted backup |  | `{ host.backup(passphrase.toCharArray()) }` | wired |
| screens/YouScreen.kt:207 | OutlinedButton | Restore backup |  | `{ host.restore(passphrase.toCharArray()) }` | wired |
| screens/YouScreen.kt:211 | OutlinedButton | Delete all activities on this device | delete-all | `{ confirmDeleteAll = true }` | wired |
| screens/YouScreen.kt:215 | Button | Delete all | delete-all-confirm | `{ confirmDeleteAll = false; onDeleteAll() }` | wired |
| screens/YouScreen.kt:216 | Button | Cancel |  | `{ confirmDeleteAll = false }` | wired |
| screens/YouScreen.kt:230 | OutlinedButton | Remove | zone-remove-$i | `{ actions.removeZone(i) }` | wired |
| screens/YouScreen.kt:238 | OutlinedTextField | Zone name (for you only) |  | `see source` | wired |
| screens/YouScreen.kt:239 | OutlinedTextField | Latitude | zone-lat | `see source` | wired |
| screens/YouScreen.kt:240 | OutlinedTextField | Longitude | zone-lon | `see source` | wired |
| screens/YouScreen.kt:241 | OutlinedTextField | Radius in metres (50 to 5000) | zone-radius | `see source` | wired |
| screens/YouScreen.kt:242 | OutlinedButton | Add zone | zone-add | `{ actions.addZone(label, lat, lon, radius) }` | wired |
| screens/YouScreen.kt:244 | OutlinedTextField | Distance hidden at start and end when yo | trim-meters | `see source` | wired |

Total controls listed: 183
