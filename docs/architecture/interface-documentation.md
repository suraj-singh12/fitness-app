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

GPX 1.1 export/import and Training Center XML v2 export are implemented. GPX import is namespace-aware and hardened against entity expansion. FIT is absent pending licensing/specification review.
