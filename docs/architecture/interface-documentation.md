# Interface documentation

## Internal interfaces

- `ActivitySyncService.upload(RecordedActivity): SyncResult`: owner-controlled synchronization boundary. Implementations must not be production third-party services without authorization.
- `Clock.nowMillis()`: deterministic time injection for retry tests.
- `ActivityImportService.importGpx(xml,type)`: validates XML, monotonic timestamps, point count and quality policy before creating a calculated activity.

## Android platform interfaces

- `LocationManager.GPS_PROVIDER`: current location source. It is simple and independent but may underperform fused providers in urban/indoor conditions.
- Foreground service type `location`: declares recording behavior to the platform.
- SQLiteOpenHelper: local persistence boundary.

## External file interfaces

GPX 1.1 and TCX import and export, and a FIT import and writer (independent subset, ADR 0011), are implemented in `core-export`. XML import is namespace-aware and hardened against entity expansion. The app exposes GPX and TCX export and GPX, TCX and FIT import. The synchronization interface is the OpenAPI contract in `docs/api/openapi.yaml`, implemented by `backend/`.
