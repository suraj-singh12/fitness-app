# Rules for the release build (R8). Libraries in use ship their own consumer rules (WorkManager, MapLibre, Health Connect, Compose, AndroidX).
# The app itself uses no Room, no kotlinx.serialization, no OkHttp/Ktor and no reflection-based JSON: persistence is SQLiteOpenHelper with
# explicit SQL, JSON is read and written with org.json, and the sync transport uses HttpURLConnection. So only the entry points that the
# system or WorkManager instantiate by class name from the manifest or from persisted work specs need to be kept.

# WorkManager stores the worker class name in its database and re-creates it by reflection, including after an app update.
-keep class com.recoveredfitness.app.recording.RecordingWorker { <init>(android.content.Context, androidx.work.WorkerParameters); }
-keep class * extends androidx.work.ListenableWorker { <init>(android.content.Context, androidx.work.WorkerParameters); }

# Readable stack traces from the mapping file kept with the release artefacts.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
