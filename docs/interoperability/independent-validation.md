# Independent validation of GPX, TCX and FIT

The codecs in `core-export` are our own (ADR 0011 for FIT). Round trips through our own code prove only that the reader and writer agree with each other, so the files were also checked with independent software and with files written by real devices and other programs. Nothing from these projects is part of the app or the repository, except the SHA-256 list of the files used.

## What was run

Run in the development sandbox with Python 3.11.15, in a virtualenv with `fitdecode 0.11.0`, `fitparse 1.2.0`, `gpxpy 1.6.2`, `lxml 6.2.1`. The harness is `tools/interop_validate.py`.

### 1. Third-party files decoded by `FitExchange`, `GpxExchange`, `TcxExchange`

`ExchangeRobustnessTest."third party fit gpx and tcx files decode when provided"` runs when `INTEROP_FIXTURES_DIR` points at a directory of files (skipped otherwise, so CI does not need them) and writes `core-export/build/interop-fixtures-report.txt`. `tools/interop_validate.py fixtures <report> <dir>` then decodes the same FIT files with fitdecode and compares record count, records with position, lap count, heart rate count and sum, cadence count, power count and sum.

| Source (cloned at commit) | Licence | Files used |
|---|---|---|
| [polyvertex/fitdecode](https://github.com/polyvertex/fitdecode) `130028b01974605e33f7d3bb59ce69dd5ef74412`, `tests/files` | MIT | 36 `.fit` files from Garmin Edge, Fenix, Forerunner, Wahoo Elemnt, Coros and others (activity, settings, monitoring, workout, weight files) |
| [dtcooper/python-fitparse](https://github.com/dtcooper/python-fitparse) `d88bb6997138c38d0c578aeaaf4108df0711d1f6`, `tests/files` | MIT | `nick.fit`, `sample_mulitple_header.fit`, `activity-unexpected-eof.fit`, `activity-settings-corruptheader.fit`, `activity-filecrc.fit`, `coros-pace-2-cycling-misaligned-fields.fit` |
| [tkrajina/gpxpy](https://github.com/tkrajina/gpxpy) `120b03988024816a789458383eb9e2fea3b4b3b1`, `test_files` | Apache-2.0 | 8 `.gpx` files |
| [vkurup/python-tcxparser](https://github.com/vkurup/python-tcxparser), `tests/files` | BSD-style (see its LICENSE) | 4 `.tcx` files |

The SHA-256 of every file used is in `independent-fixtures.sha256`. The files are not committed: their provenance (some are Garmin SDK style samples) is not ours to redistribute, and the point is to test against files we did not write.

Result for the 38 FIT files: **35 decoded with the same record count, positions, laps, heart rate and power values as fitdecode** (every compared field matched), and 3 were refused by both (`activity-filecrc.fit` wrong file CRC, `activity-unexpected-eof.fit` and `nick.fit` truncated). The 35 include files with big endian definitions, compressed timestamp headers, developer data, multiple sessions and a file with trailing bytes. Sport mapping agreed with fitdecode's `sport` and `sub_sport` for the files with records (running, cycling, walking, fitness equipment rowing as Workout; swimming has no app sport and reads as Other).

For the GPX and TCX files: positions and counts match gpxpy and a plain lxml count for the files with usable times (for example `cerknicko-jezero.gpx` 296 points, `korita-zbevnica.gpx` 513 timed of 871, `test2.tcx` 11588 trackpoints, 1 lap, heart rate, cadence and watts). TCX lap counts match. This run found three defects that internal fixtures had not: times without a zone (`2013-01-01T12:00:04`) were rejected, a year 1901 time threw an exception instead of a warning, and TCX/GPX files with routes only produce no activity (routes are not imported by the exchange codec).

### 2. Files written by our exporters, read by independent software

`ExchangeRobustnessTest."write generated files for independent validation"` writes five sports in three formats to `core-export/build/interop-out`. `tools/interop_validate.py generated <dir> <xsd dir>`:

- FIT: decoded by fitdecode with header and file CRC checking set to raise, and by fitparse. Record counts agree (90 and 90), laps are found, and `sport` and `sub_sport` read as `running/generic`, `running/trail`, `cycling/gravel_cycling`, `hiking/generic`, `training/generic`.
- GPX: validated against the topografix GPX 1.1 XSD (`gpx.xsd`, SHA-256 `9e4d1988...34d6`) and parsed by gpxpy. The first run **failed**: `<power>` directly inside `<extensions>` is not valid GPX. Power is now written as `gpxpx:PowerExtension/gpxpx:PowerInWatts` (Garmin PowerExtension v1) and a bare `power` element is still read. After the change all five files validate.
- TCX: validated against Garmin `TrainingCenterDatabasev2.xsd` (SHA-256 `ec392e16...a0dd`). All five validate.

Total: 15 of 15 generated files accepted.

## What this does not show

- No file was produced by a real device in our own export direction, and no device or other app (Garmin Connect, Strava, Training Peaks) was asked to import our files. FIT acceptance by Garmin Connect, which is stricter than fitdecode, is not verified.
- fitdecode and fitparse are decoders written by third parties from the public profile. They are independent of our code but not a certification.
- The Garmin FIT SDK was not used (ADR 0011).
- TrackPointExtension and PowerExtension XSDs were downloaded (`TrackPointExtensionv1.xsd` `c4e7e61d...2102`) but the GPX XSD only checks that extensions are well formed XML from another namespace, not their content.

## Reproducing

```
python3 -m venv v && v/bin/pip install fitdecode fitparse gpxpy lxml
git clone --depth 1 https://github.com/polyvertex/fitdecode.git        # copy tests/files/*.fit into FIX
INTEROP_FIXTURES_DIR=FIX ./gradlew :core-export:test --tests '*ExchangeRobustnessTest'
v/bin/python tools/interop_validate.py fixtures core-export/build/interop-fixtures-report.txt FIX
v/bin/python tools/interop_validate.py generated core-export/build/interop-out XSD_DIR
```
