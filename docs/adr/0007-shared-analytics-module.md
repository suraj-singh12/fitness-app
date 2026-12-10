# ADR 0007: Shared pure-Kotlin analytics module

## Status

Accepted

## Context

Training metrics (load, trends, best efforts, critical speed) must give identical numbers in the app and on a backend. Two options were considered: extend `core-recording`, or define a language-neutral calculation contract and implement it twice.

## Decision

Create the module `core-analytics`. It depends only on `core-domain` and `core-recording` (for the gated distance accumulator and geodesy) and has no Android dependency, so a JVM backend can depend on it directly. Every function is pure, takes explicit parameters and returns `Metric<T>`: either `Value` with `Quality` (coverage, confidence, method version, notes) or `Insufficient(reason, missing)`. No function invents heart rate, power, calories or readiness.

Correctness is anchored by golden fixtures produced by an independent Python generator (`tools/golden/generate_analytics_fixtures.py`) that shares no code with the Kotlin implementation. Method versions (`best-effort/1`, `load/1`, ...) are stored in provenance so numbers can be recomputed or audited.

## Consequences

- A backend written in another language would have to re-implement from `docs/algorithms/training-analytics.md` and pass the same golden file. The golden JSON is language neutral and lives in `core-analytics/src/test/resources/golden`.
- Reusing `core-recording` keeps one definition of "accepted fix" and pause breaks. The cost is a transitive dependency on `kotlinx-collections-immutable`.
- Changing any rule requires bumping the method version, regenerating fixtures and updating the algorithm document.
