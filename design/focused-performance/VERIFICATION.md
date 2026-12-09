# R5 verification and limits

Design source extends `design/focused-performance` at `d404db8cf97469413cf4f69f263d8c6087b418d5`. Capability mapping is against the issue’s Android candidate `1b5e912e2e7679e674f2821ba65175969d208f7b`. See [checksums](SHA256SUMS.txt) for the exact review bytes.

## Passed in Chromium

| Area | Evidence |
| --- | --- |
| R1.1 first launch, navigation and Start | No seeded identity, plan, goal or history before choosing sample data. Start is outside the ready screen’s scroll region. All five tabs fit in both layouts, with two rows where needed. Ordinary tabs are absent during recording and restored on minimize. |
| Recording | Keyboard and pointer actions through start, map/statistics switching, lap, pause, elapsed time while paused, explicit resume, safe minimize and return. Manual recovery retains repetition 2, 2:20 remaining, 12:40 active and 2.05 km. Auto-paused recovery supports both explicit Resume and the accepted-movement simulation. Manual pause does not resume from movement. |
| Recording exceptions | Denied and permanently denied permission, location off, missing signal and geometry-only offline view. No fabricated distance or pace while fixes are unavailable. Insufficient locations warn before discard. Pending save disables submission, failure preserves the recording, and one successful retry opens details. The fixed finish shows 5.00 km, 30:20 active, 31:40 elapsed, 6:04/km and 42 m elevation gain. |
| R2 activities | Filtered by sport and notes and applied longest-first order. Checked run and ride summaries, chart metric selection, keyboard cursor and route marker, return to the selected location, splits, laps, analysis, clear effort, metadata, saved track, export redaction handoff, manual entry and rejected/accepted sample import. |
| R3 training | Previewed Intervals, carried it to Record, created a workout with a pace target, scheduled it, selected day/month/list, skipped, restored and moved a missed entry, adjusted and marked a recovery week. Checked separate Session RPE, Edwards and Banister outputs and the missing-input state before setting the coefficient. |
| R4 You | Edited optional profile inputs, connected a demo sensor, opted into tiles, opened a saved route, added and removed a privacy zone and changed route trimming. Exercised the encrypted backup handoff, confirmed local deletion and restored without overwriting. Checked Health Connect permission and repeat-export prevention, demo account creation/deletion, upload refusal and explicit consent, failed sync and retry, failed switch retaining the first account, successful second account with its own queue, offline server deletion refusal, and sign-out retaining local history. |
| Accessibility and layout | Ran the main-tab, ready/live and keyboard focus checks in 12 combinations of 320/390 dp-equivalent widths, 100%/150%/200% text and light/dark. Checked a 320 × 640 outer browser viewport, no body horizontal overflow, Start and navigation touch placement, enlarged-dialog containment and Escape dismissal. Representative normal text/background color pairs measured at least 5.91:1 light and 6.89:1 dark. |
| Offline | Browser context disconnected after loading the standalone document, all external requests rejected, no attempted external fetch or JavaScript error during the validated journeys. All prototype assets and all comparison images are embedded. The ZIP contents are tested after packaging and the MP4 is a recorded Chromium interaction with on-screen captions. |

## Consolidated review and refinements

Reused the five original emulator screenshots as the visual baseline. Confirmed that the proposed hierarchy holds in empty and populated states. Centered dialogs over the simulated phone, kept Start visible outside scrollable content, changed enlarged navigation to two rows, and added a direct return from the chart cursor to its route point. Removed the R1 onboarding image from the R5 flow.

## Known limits and owner gates

- This is an in-memory simulated application with a fixed fictional review date. Reload or Reset prototype resets the review. The sample overlay, hardware, account request results, backup and file handoffs stand in for Android mechanisms, and real credentials should not be entered.
- Sensor/route/chart fixtures model selected readings and explicitly show missing coverage. The illustrative analysis does not establish validity of the production analytics. No new training, recovery or readiness model is proposed.
- The running browser verifies prototype behavior and representative accessibility. Native TalkBack/device settings, Android visual acceptance, outdoor readability, real GPS/BLE, Health Connect, notification return, service restart/reboot, database durability, platform file pickers and server operation were not tested in this assignment.
- No production code, CI, integration or application branch changes. Issues #19–#21 remain blocked. Owner approval of the exact R5 design is pending.
