# Reference-derived understanding

This document records what a bounded, static study of the owner-supplied reference package taught us about how a mature fitness app is organised, and how our own design responds. It is written in original prose. It contains no code, no string text, no colours, no assets and no brand material from the reference, and nothing in the repository was derived by copying any of those.

## Evidence classes

Every statement below carries one of these labels.

| Label | Meaning |
|---|---|
| Directly observed | A fact read by the study from the package metadata (manifest, resource table names, archive listing) in this session. |
| Static reference evidence | A conclusion drawn from those names and counts without running the app. It says what the structure suggests, not how it behaves. |
| Public documentation | Taken from Android documentation, public standards or published research, not from the reference. |
| Engineering inference | Our own reasoning. It may be wrong and has not been checked against the reference's behaviour. |
| Independent implementation | What this repository does, built from our own requirements. |

## Scope and method

- Directly observed: the package is an XAPK archive whose SHA-256 matches the value the owner supplied (`ed9211266b9969bd407ab3ed6345057c4ea2213633515ef68b425cb9978226c3`). It holds one base APK and split APKs for screen density, CPU architecture and about 20 languages.
- Directly observed: one split (`armeabi-v7a`) fails its CRC check on extraction. The base APK passes its integrity test. The split was not needed and was ignored.
- Method: the archive was unpacked outside the repository. The Android SDK tool `aapt2` listed the manifest and the resource table. Only identifiers (component names, permission names, resource names) were read.
- Not done: no decompilation, no disassembly, no execution, no network contact with any reference service, no bypass of any protection. `apktool` and `jadx` were not installed at the time of this first study. They were obtained later from their public releases (see `reference-tool-availability.md` and `reference-reconciliation.md`). That first study preceded the Codex Cloud REA and Craft Anything setup. The owner's earlier investigation package was not available either.
- The unpacked files of this first study were deleted. Nothing from the archive is in this repository.
- Later study (task-pr14-completion, FEAT-001): the XAPK was decoded with apktool 3.0.3 and decompiled with jadx 1.5.7 for orientation only. The output stays outside the repository in `/projects/sandbox/.tc/ref/work`. Only structure was used: manifest, resource names and package names. No code, strings or assets were copied, the app was not run, and no endpoint shapes were recovered (`reference-reconciliation.md`). The "Not done" line above describes the first study only.
- In Codex Cloud the supplied Drive endpoint returned proxy HTTP 403. Product work used the 17 published investigation documents and earlier bounded static findings.

## Findings

### Feature organisation

- Directly observed: the manifest declares about 500 components (activities, services, receivers, providers). Some belong to platform libraries, billing and support tooling. Most are grouped under feature-named packages.
- Directly observed: the largest feature-named groups are settings (about 47 components), clubs, recording UI, gear, chats, challenges, activity detail, segments, profile, photos and competitions. Smaller groups cover goals, routes, insights, fitness trends, onboarding, sharing, widgets, strength training, athlete workouts, health data integration, subscriptions and an assistant.
- Static reference evidence: the product is organised around a core of record, view and analyse, with a much larger social and commercial layer around it (clubs, chats, challenges, competitions, subscriptions).
- Engineering inference: for a private, independent app the core is what matters. Social features, subscriptions and advertising are outside our scope and are not built.
- Independent implementation: our modules follow the core only: recording, activity detail and analysis, training (workouts, plans, goals), profile and zones, sensors, import and export, sync.

### Navigation structure

- Directly observed: the main navigation menu has five destinations, named in the resource ids as home, maps, record, groups and you. A separate menu exists for the "you" area. A single navigation graph resource is used for the newer navigation.
- Static reference evidence: a bottom bar with the record action in the middle, and a personal area that collects profile, history and settings.
- Public documentation: Material Design guidance recommends a bottom navigation bar for three to five top-level destinations of equal importance.
- Independent implementation: five tabs named Today, Activities, Record, Training and You. We did not copy the reference destinations. "Maps" and "Groups" are replaced by Activities (a searchable history) and Training (workouts, plans, goals), because those match our scope. Record sits in the middle position.

### Recording screen

- Directly observed: resource names show the recording screen distinguishes five GPS states (acquiring, good, weak, no signal, off), offers to add a sensor, shows an auto-paused indicator, has an expanded statistics view, supports a lap action alongside start, pause, resume and finish, and has spoken announcements for pause and resume. Display options keep the screen on and show recording while locked. There is a safety feature that shares a live link with chosen contacts. There is turn-by-turn direction text for route following and "ahead of pace / behind pace" wording.
- Directly observed: a message about recovering an interrupted activity exists, so recovery is a first-class case.
- Static reference evidence: recording is a foreground service with a rich live display, and recovery after interruption is an explicit user-visible flow.
- Engineering inference: users need the GPS state stated in words before they press start, a clear paused state, and a visible way back after interruption.
- Independent implementation: our Record tab states GPS readiness before start, shows time, distance, pace, heart rate (hidden when stale), climb and sample count from `RecordingStateCenter`, shows the paused and interrupted states, and asks for confirmation before discard. Workout step guidance (current step, time or distance left, next step) is our own feature. Not built, and shown nowhere: lap button, audio announcements, live link sharing, turn-by-turn, auto-pause indicator, an add-sensor shortcut on the screen (sensors are reached through the classic tools screen).

### Activity-type taxonomy

- Directly observed: about 55 activity types have display names, from running, riding and walking variants (trail run, gravel ride, mountain bike ride, e-bike, handcycle, virtual versions) to water, winter, racket, gym and studio sports.
- Static reference evidence: types are a flat list with specialised variants of the core sports, and a few sports have their own naming hints and share wording.
- Engineering inference: a small core with a way to add sports later is enough for our scope.
- Independent implementation: twelve sports today in `core-domain` (run, trail run, indoor run, ride, gravel ride, mountain bike, e-bike, indoor ride, walk, hike, workout, other), added by FEAT-008 with a schema v12 migration (`docs/algorithms/sport-taxonomy.md`). Water, winter, racket and gym sports from the reference list are not built.

### Permissions and health data

- Directly observed: the manifest requests fine and coarse location, foreground service location, activity recognition, Bluetooth scan and connect, notifications, camera, microphone, contacts, media access, billing and advertising identifiers. It reads many Health Connect record types (steps, sleep, resting heart rate, heart-rate variability, respiratory rate, skin temperature, VO2 max, weight, active calories) and writes exercise, distance and calories.
- Engineering inference: much of this serves social, media and commercial features we do not have.
- Independent implementation: we request only location, foreground service location, notifications, Bluetooth scan and connect, and Health Connect write permissions for exercise, distance and heart rate. We do not request contacts, camera, microphone, media or advertising identifiers.

### Progress and training intelligence

- Directly observed: resource names show a fitness trend view with selectable time ranges (one, two, three and six months, one year, two years), fitness level headings, personal records on the profile, best-effort detail screens and goal screens.
- Static reference evidence: trend views over time ranges and best efforts are central to the analysis area.
- Public documentation: the models we use are published: Banister impulse-response, exponentially weighted training load, Edwards zone-weighted TRIMP, session RPE, critical power and speed. See `docs/algorithms/`.
- Independent implementation: `core-analytics` implements those models with golden tests. The Today and Training tabs show weekly totals, goal progress and plan adherence. The Training tab opens Insights with acute and chronic load, balance, monotony, strain, personal bests and critical speed as numbers with explicit insufficiency states. A load history chart and a time-in-zone chart are not built (OI-137).

## What this study did not establish

- How any screen looks or feels, how fast it is, or how reliable recovery is in practice. Those need a running app and were out of reach.
- Any server behaviour, data model or algorithm of the reference. None were observed and none were assumed.
- Whether the reference's behaviour is better than ours on any measure.

## Provenance

- The reference was used for orientation (what areas exist, how many top-level destinations, what a recording screen needs to say). No source text was used. Every design choice above is recorded as our own.
- If the owner supplies further reference material, add findings here with an evidence label and a date, and keep unpacked files outside the repository.

## Saved-workout persistence

Static REA MCP evidence from the owner’s SHA-verified XAPK identified separate saved-workout repository, local storage and synchronization-state roles. This observation informed the decision to keep the independent app’s pending document retry state separate from its document content. The actual scope keys, retry policy and SQLite migration come from this app’s requirements and tests. See `reference-tool-availability.md` for the tool call and digest.
