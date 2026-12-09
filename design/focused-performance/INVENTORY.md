# Focused Performance screen and workflow inventory

Issue [#18](https://github.com/suraj-singh12/fitness-app/issues/18) defines the design. [R1 at d404db8](r1-reference.html) supplies the shell, record journey, design tokens and first review. The engineering baseline for mapping is [candidate 1b5e912](https://github.com/suraj-singh12/fitness-app/tree/1b5e912e2e7679e674f2821ba65175969d208f7b). The baseline feature matrix, handoff, workflow catalogue and relevant Compose surfaces establish capability coverage. The prototype uses fictional data and a fixed review date.

| Home | Principal journeys | Secondary operations and states |
| --- | --- | --- |
| Today | Empty → Record or Import. Sample athlete → View workout → Record. Latest activity → Detail. | Weekly distance goal and moving time only with data. Missed session → Move to today or Skip. Active recording → Return. |
| Record | Ready → Start → live Statistics or Map → Pause or Resume → Stop & save → Detail. Workout timeline feeds the same recorder. | Outdoor sport variants, permissions, GPS absent, offline geometry; manual and auto pause, recovery, laps, screen and cue preferences, sensor entry, wait/save/retry/confirmed discard. |
| Activities | Library → search name/notes, filter sport and sort → route-first Detail → chart cursor and map → splits/laps/sensors/analysis. Add manually or import → detail. | Edit title and notes; rate/clear effort; save track as route; GPX/TCX/FIT export and share with privacy options; Health Connect handoff; confirmed delete. Totals and personal bests cross-link to Training Insights. |
| Training | Next workout → timeline → Record; workout library → create/edit target → schedule; plan → list/month → inspect day, move/skip/restore → adherence. | Workout and plan library management, distance goal, per-plan recovery weeks and adjustable rules, Insights and load models, recent trends, best efforts, race estimates, critical speed/power and missing evidence. |
| You | Local profile and optional zones → settings; account/server sign-in → review local upload → consent or decline → sync/status/retry → switch or sign out. | Recording/sensor preferences, saved routes, map opt-in, GPX/TCX/FIT import, JSON export, Health Connect entry, encrypted backup/restore, export privacy zones and trimming, older data recovery, delete synchronized data/account/all local activities. |

Principal routes run end-to-end in the browser. Applications, file pickers, hardware, servers, background workers and actual file encryption are represented by explicit simulated boundaries. Unsupported social features, route navigation, offline map packages, readiness scoring and new analytics stay outside the design. Device-only training documents and account/server-owned training documents remain distinct. Device-visible activity history does not change activity sync membership.

See [implementation mapping](IMPLEMENTATION.md), [verification](VERIFICATION.md) and [comparisons](comparisons.html).
