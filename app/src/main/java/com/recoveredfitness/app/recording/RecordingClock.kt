package com.recoveredfitness.app.recording

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

/** Time source for recording. Tests supply a synthetic clock. */
interface RecordingClock {
    fun wallMillis(): Long
    /** Monotonic, comparable only within one boot. */
    fun monotonicMillis(): Long
    /** Identifies the boot, null when unknown (then recovery falls back to wall time). */
    fun bootId(): String?
}

class SystemRecordingClock(private val context: Context) : RecordingClock {
    override fun wallMillis(): Long = System.currentTimeMillis()
    override fun monotonicMillis(): Long = SystemClock.elapsedRealtime()
    override fun bootId(): String? = runCatching { Settings.Global.getInt(context.contentResolver, "boot_count").toString() }.getOrNull()
}
