# Proposed UI/UX architecture and navigation

All designs here are independently proposed wireframes, not reference screenshots and not working application evidence.

## Information architecture

```mermaid
flowchart TD
  Home[Home / Today] --> Record[Record]
  Home --> Activities[Activities]
  Home --> Progress[Progress]
  Home --> Profile[Profile & Settings]
  Record --> Active[Active Recording]
  Active --> Finish[Finish Review]
  Finish --> Detail[Activity Detail]
  Activities --> Detail
  Detail --> Analysis[Workout Analysis]
  Detail --> Edit[Edit Activity]
  Progress --> TrainingLoad[Training Load]
  Progress --> BestEfforts[Best Efforts]
  Progress --> TrainingLog[Training Log]
  Profile --> Sensors[Sensors]
  Profile --> Zones[Training Zones]
  Profile --> Data[Privacy / Export / Backup]
```

## Primary navigation proposal

Bottom navigation with four destinations: **Home**, **Record**, **Activities**, **Progress**. Profile/settings accessible from Home. Record is central but does not obscure destructive or finish actions.

## Screen inventory — proposed independent product

| ID | Screen | Purpose | Primary data/actions | Empty/error states |
|---|---|---|---|---|
| S01 | Home/Today | current week summary, quick start, sensor/data status | start recording, resume unfinished, latest activity, weekly load | no activities → explain first recording; sensor absent → optional setup |
| S02 | Record setup | sport, GPS readiness, sensor status, recording settings | sport selector, start, settings | permission denied/provider disabled; no GPS yet |
| S03 | Active recording | glanceable live activity | elapsed/moving, distance, pace/speed, HR, map toggle, pause/lap/finish | GPS lost, sensor disconnected, auto/manual pause visible |
| S04 | Finish review | validate and metadata | title, sport, notes, RPE, save/discard | missing GPS or too-short activity warning |
| S05 | Activities | searchable/filterable local history | sport/date/metric filters, import, export | empty history/import errors |
| S06 | Activity detail | summary + map + key metrics + actions | share/export/edit/delete, open analysis | missing sensors/GPS explained |
| S07 | Workout analysis | synchronized charts/splits/zones/best efforts | axis/metric selectors, point inspection | insufficient stream/quality |
| S08 | Progress | trend dashboard | weekly/monthly distance/time/elevation/load, consistency | insufficient history |
| S09 | Training load | transparent load chart/range | weekly load, acute/chronic trend, input provenance | insufficient HR/RPE baseline |
| S10 | Best efforts | canonical records/history | sport/distance/year filters, confidence | no qualifying efforts |
| S11 | Sensors | scan/pair/manage BLE | connect/disconnect, battery/identity, test data | no devices/permission unavailable |
| S12 | Training zones | athlete physiology and zone config | resting/max HR, zone boundaries, sport overrides | missing/invalid parameters |
| S13 | Data/privacy | export/backup/delete/import controls | full export, Health Connect, privacy redaction | export failure/space unavailable |
| S14 | Settings | units, map, recording, accessibility | online map opt-in, auto-pause, audio | clear persistence |
| S15 | Onboarding/permissions | value-proposition and granular consent | location/notification/BLE/health explanations | denied permissions with recovery path |

## UX requirements

### Recording glance hierarchy

1. state: recording/paused/GPS lost;
2. elapsed or moving time with explicit label;
3. distance;
4. current pace/speed or HR depending sport preference;
5. small trend/map context;
6. pause/resume and finish controls.

Controls must be reachable one-handed, high contrast and protected against accidental stop/discard. Haptic/audio feedback can reinforce state transitions.

### Premium interaction requirements

- chart/map crosshair synchronization;
- metric/axis switching without losing activity context;
- persistent calculation explanation panels;
- pull-out data-quality panel rather than hidden assumptions;
- sensible defaults but transparent advanced controls;
- full offline behavior demonstrable in airplane mode;
- accessible labels, dynamic type and sufficient contrast.

## Text wireframes

These are conceptual ASCII wireframes only.

### S03 Active recording

```text
┌─────────────────────────────────────┐
│ RUNNING · RECORDING        GPS ±8m  │
│                                     │
│             42:18                   │
│          moving time                │
│                                     │
│   8.42 km        5:01 /km           │
│   HR 154 bpm     ↑ 86 m             │
│                                     │
│ ┌─────────────────────────────────┐ │
│ │ map / compact pace chart        │ │
│ └─────────────────────────────────┘ │
│                                     │
│ [ PAUSE ]      [ LAP ]   [ FINISH ] │
└─────────────────────────────────────┘
```

### S04 Finish review

```text
┌─────────────────────────────────────┐
│ Finish activity?                    │
│ 8.42 km · 42:18 moving · Run        │
│ [map thumbnail]                     │
│ Title        Morning run            │
│ Workout tag  [Easy ▾]               │
│ RPE          [1 2 3 4 5 6 7 8 9 10] │
│ Notes        optional               │
│                                     │
│ [Discard…]              [Save]      │
└─────────────────────────────────────┘
```

### S07 Workout analysis

```text
┌─────────────────────────────────────┐
│ Morning run                         │
│ [map with synchronized position]    │
│ Metric: Pace ▾   Axis: Distance ▾   │
│ ┌─────────────────────────────────┐ │
│ │ chart, pauses shaded, GPS flags │ │
│ └─────────────────────────────────┘ │
│ 4.20 km · 21:03 · 5:01/km · HR 154  │
│ Splits | Zones | Best efforts       │
└─────────────────────────────────────┘
```

## Navigation and state ownership

- Active recording is process-wide service state, not screen-local state.
- Navigation can leave recording without stopping it.
- Record tab shows active state/resume affordance whenever recording exists.
- Finish review requires the latest authoritative snapshot and blocks duplicate save commands idempotently.
- Deep links/opening an activity never create or mutate recording state.