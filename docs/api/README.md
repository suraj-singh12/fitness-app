# API documentation

The synchronization and account API is specified in `openapi.yaml` (OpenAPI 3). Example request and response bodies are in `examples/` and are checked by `ContractExamplesTest` in `core-sync`. `tools/validate_openapi.py` validates the specification itself.

Implemented by `backend/` (Ktor, PostgreSQL). Operating notes: `docs/operations/`. Design: ADR 0008 (sync protocol and conflict resolution), ADR 0009 (identifiers), ADR 0010 (backend stack), ADR 0014 (document sync). Data shapes: `docs/architecture/canonical-data-model.md`.

## Endpoint groups

| Group | Paths | Notes |
|---|---|---|
| Accounts and tokens | `/api/v1/auth/register`, `/login`, `/refresh`, `/logout`, `/revoke`, `/sessions`, `/api/v1/account` (delete) | bcrypt passwords, access token 15 minutes, refresh token 30 days with rotation and reuse detection |
| Activity sync | `/api/v1/sync/push`, `/api/v1/sync/changes` | idempotent by client activity id, versioned, tombstones, cursor based pull |
| Document sync | `/api/v1/sync/documents`, `/api/v1/profile`, `/api/v1/goals`, `/api/v1/workouts`, `/api/v1/plans` (and `/{id}`) | workouts, plans, goals and the profile, change feed with revisions and conditional profile writes |
| Activities REST | `/api/v1/activities`, `/api/v1/activities/{id}` | owner scoped listing and retrieval |
| Health | `/health/live`, `/health/ready` | readiness checks the database |
| Legacy reference contract | `/api/v1/register`, `/api/v1/auth/token` | used by `reference-server/` for contract tests only |

## Conventions

- Authentication: `Authorization: Bearer <access token>`.
- Errors: `{"error":{"code":"...","message":"..."}}`. Rate limit responses are 429 with `Retry-After`.
- Limits: default body 64 KiB, sync 20 MiB, 50 changes per push. See `docs/operations/security-and-limits.md`.
- Clients send client generated ids, so retries are safe.

The OpenAPI file is authoritative. When it changes, regenerate the golden examples or update them and run `:core-sync:test` and the backend tests.
