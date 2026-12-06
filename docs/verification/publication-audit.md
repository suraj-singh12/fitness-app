# Pre-publication audit

## Scope

The full private Git history and final tracked tree were inspected before publication for original application packages, extracted APKs, decompiled proprietary source, proprietary assets, credentials, API keys/tokens, signing keys, acquisition links, sensitive investigation evidence, machine-specific configuration, temporary build artifacts and personal information.

## Findings

- Earlier private Git history contained a copied reference-derived carousel implementation, proprietary image asset filenames and `com.strava` package paths. That history was therefore not published.
- The final tree contained detailed reference forensic inventories and stale forensic verification documents. They were removed from the publication tree and remain only in the owner's private archive.
- Raw runtime logs contained machine-specific paths. They were replaced by a sanitized runtime summary.
- No original XAPK, extracted APK, private signing key, cloud credential, production token or Google Drive acquisition URL was found in the publication tree.
- Test code contains local test passwords for the owner-controlled loopback reference server only; these are not production credentials.
- No open-source license was selected. Third-party dependency/license notes are documented in `docs/development/dependencies.md`.

## Sanitization decision

A sanitized GitHub history is required. The private source-content baseline is `b1a6bab61abea6d374978afe1d65cf958b5299f1`; the private unsanitized bundle/history must remain outside GitHub. The exact published sanitized commit SHA is recorded in the final publication report and GitHub tag `engineering-baseline-1`.
