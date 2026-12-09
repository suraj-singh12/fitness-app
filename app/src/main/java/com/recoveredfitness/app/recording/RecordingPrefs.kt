package com.recoveredfitness.app.recording

import android.content.Context

/** User choices for recording behaviour. Defaults: screen stays on while recording, cues on, auto-pause off (it can hide real effort if GPS speed is poor). */
class RecordingPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("recording_prefs", Context.MODE_PRIVATE)
    var autoPause: Boolean
        get() = prefs.getBoolean("auto_pause", false)
        set(v) { prefs.edit().putBoolean("auto_pause", v).apply() }
    var keepScreenOn: Boolean
        get() = prefs.getBoolean("keep_screen_on", true)
        set(v) { prefs.edit().putBoolean("keep_screen_on", v).apply() }
    var cues: Boolean
        get() = prefs.getBoolean("cues", true)
        set(v) { prefs.edit().putBoolean("cues", v).apply() }
    var spokenCues: Boolean
        get() = prefs.getBoolean("spoken_cues", false)
        set(v) { prefs.edit().putBoolean("spoken_cues", v).apply() }
}
