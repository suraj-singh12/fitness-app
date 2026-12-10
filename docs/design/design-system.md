# Design system

The app UI is Jetpack Compose with Material 3 components and an original palette (`ui/theme/AppTheme.kt`). An interactive structure prototype with synthetic data is in `docs/design/prototype.html`. The prototype is not the app and was not run on a device.

## Principles

- One job per tab. Today answers "what should I do now". Activities is the searchable history. Record is the only place with recording controls. Training holds workouts, plans and goals. You holds profile, sync, data and privacy.
- A control exists only if it works. A capability that is not built is either absent or shown as a card titled "<feature>: unavailable" with the reason (`UnavailableNote`).
- A missing measurement is shown as an en dash or as "no readings recorded", never as zero. Chart lines break at gaps.
- State comes from one place. The Record tab reads `RecordingStateCenter`. The recording service stays authoritative. Screens send commands and show what the service publishes.
- Destructive actions (delete activity, discard recording, delete workout) ask first and say what is lost.

## Palette and contrast

The ratios below were calculated from the WCAG 2.x relative luminance formula for the colours in `Palette`. They were not measured on a display.

| Pair | Ratio |
|---|---|
| Light: text on background | 15.66 |
| Light: text on surface | 16.54 |
| Light: secondary text on surface | 9.14 |
| Light: button text on primary | 7.71 |
| Light: primary on background | 7.30 |
| Light: error on surface | 6.54 |
| Light: white on accent | 4.58 |
| Dark: text on background | 15.58 |
| Dark: text on surface | 13.80 |
| Dark: secondary text on surface | 9.26 |
| Dark: button text on primary | 7.76 |
| Dark: primary on background | 10.72 |
| Dark: error on surface | 9.52 |

All pairs are at or above 4.5:1. The accent is the lowest and is used for the chart cursor and small highlights, not for body text.

## Accessibility measures in code

- Every stat tile merges into one spoken phrase: label, value and unit.
- Section titles use heading semantics. Recording state and workout step text are polite live regions.
- Charts expose a content description and a state description with the selected value and distance. Two buttons ("Earlier point", "Later point") give the same control without touch.
- Touch targets use Material defaults (at least 48 dp for buttons, chips and navigation items).
- Text sizes use the Material type scale, so system font scaling applies.

Not checked: TalkBack on a device, font scale at 200 percent, rotation, tablets, switch access, colour-blind simulation. See OI-105.

## Components

`SectionTitle`, `AppCard`, `StatTile`, `EmptyState`, `UnavailableNote` (`ui/components/Components.kt`), `InteractiveChart` (`ui/components/Charts.kt`).

## Navigation

Five bottom-bar tabs: Today, Activities, Record, Training, You. Activity detail opens over the Activities tab and closes with the back gesture or the "Back to activities" button. Sensors, saved routes and file import open from You, under Devices and files, and replace the earlier View screens; Health Connect export is a section of the activity detail. The notification's Discard action opens the app on Record and asks first. Not run on a device.
