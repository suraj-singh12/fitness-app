# Project state

## Canonical state

`main` is the sanitized publication baseline (`engineering-baseline-1`). Product development continues on `product/integration`, which adds the Compose UI, training features, analytics, persistent backend, sync, interoperability and the documentation set. The exact revisions and verification status are in `MASTER_PROJECT_HANDOFF.md` and `docs/verification/final-verification.md`.

The private pre-publication implementation baseline was `b1a6bab61abea6d374978afe1d65cf958b5299f1`. Publication sanitation removed private reference-forensic material, copied proprietary history, and machine-specific raw runtime logs.

## Runtime status

No app runtime video exists and no physical device or accelerated emulator has run the app. Automated tests pass. Device acceptance is outstanding for every hardware-dependent item (`docs/verification/acceptance-status.md`).

## Continuation

Use GitHub issues and focused branches or pull requests. Do not restart completed implementation or reintroduce reference forensic material. Update this file when the canonical baseline materially changes.
