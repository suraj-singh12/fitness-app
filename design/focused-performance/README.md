# Focused Performance R5 review

Design review for [issue #18](https://github.com/suraj-singh12/fitness-app/issues/18). The standalone browser prototype extends R1 from `d404db8cf97469413cf4f69f263d8c6087b418d5`.

1. Download [the offline review ZIP](focused-performance-r5-review.zip) and extract it.
2. Open `prototype.html` in a browser. It includes all scripts and styles and needs no server or connection. The review controls are outside the simulated phone.
3. Open `comparisons.html` for the five original/proposed pairs, plus selected R5 workflows.
4. Play [the captioned walkthrough](walkthrough.mp4) or follow the interactive scenarios below.

## Try the main journeys

- **Record.** Start an activity from Today. Wait a few seconds for usable locations, mark a lap, switch between Statistics and Map, pause and resume, then stop and save. The toolbar can reproduce a permission outage, absent fixes, offline maps, save failure and both pause recoveries.
- **Activities.** Set Sample data to Sample athlete. Search or filter the library, open Morning run, change a chart metric, and move the chart cursor while watching the map. Try the edit, effort, manual-entry and import paths.
- **Training.** Preview Intervals, send it to Record, create a workout, schedule it, and inspect the month and list. Move or skip a missed entry. Use Insights to switch between the three load methods.
- **You.** Review training inputs and zones, sensors, saved routes, map opt-in, backup and export/privacy controls. In Account and sync use a fictional HTTPS origin, email and password. Try declining local upload before explicitly consenting, retry a simulated failure, then test switching to a second account.

[Inventory](INVENTORY.md) · [Implementation mapping](IMPLEMENTATION.md) · [Verification and limits](VERIFICATION.md) · [SHA-256 checksums](SHA256SUMS.txt)

The owner design-approval gate remains open. This branch contains design artifacts only.
