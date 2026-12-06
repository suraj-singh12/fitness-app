# ADR 0003: Pure Kotlin core modules

## Status

Accepted

## Decision

Keep recording state, calculations, codecs, sensor parsing and synchronization policy in pure Kotlin modules. Android APIs belong in adapters under `app/`.

## Consequences

Most business rules are deterministic and testable without an emulator. Android lifecycle and hardware behavior still require device acceptance tests.
