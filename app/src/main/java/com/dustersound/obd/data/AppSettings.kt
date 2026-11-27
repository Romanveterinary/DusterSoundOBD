package com.dustersound.obd.data

import android.content.Context
import android.content.SharedPreferences

data class AppSettings(
    val selectedDeviceAddress: String? = null,
    val selectedDeviceName: String? = null,
    val autoConnect: Boolean = false,
    val selectedPresetId: String = "v8_muscle",
    val idleRpm: Int = 750,
    val maxRpm: Int = 6200,
    val rpmSmoothing: Float = 0.10f, // Lower default for snappier response
    val volume: Float = 0.85f,
    val turboGain: Float = 0.65f,
    val popsLevel: Int = 1, // 0 = off, 1 = medium, 2 = aggressive
    val speakerBassCut: Boolean = true,
    val readEngineLoad: Boolean = true,
    val turboRpmOnly: Boolean = false, // Poll ONLY 010C1 on Sound tab for min latency
    val keepScreenOn: Boolean = true,
    val backgroundMode: Boolean = true,
    val autoExitNoObd: Boolean = true, // Auto-shutdown after 10 min without OBD (outside Test mode)
    val orientationLock: Int = 0, // 0=Auto, 1=Landscape, 2=ReverseLandscape, 3=Portrait
    // Phase 2: Speed, 6-speed 4x4 shift indicator & LPG guard
    val shiftUpRpm: Int = 2900,
    val lpgGuardEnabled: Boolean = true,
    val speedCorrectionPct: Int = 0,
    val overSpeedBlinkDelaySec: Int = 300
)

class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("duster_sound_obd_prefs", Context.MODE_PRIVATE)

    fun load(): AppSettings = AppSettings(
        selectedDeviceAddress = prefs.getString("bt_address", null),
        selectedDeviceName = prefs.getString("bt_name", null),
        autoConnect = prefs.getBoolean("auto_connect", false),
        selectedPresetId = prefs.getString("preset_id", "v8_muscle") ?: "v8_muscle",
        idleRpm = prefs.getInt("idle_rpm", 750),
        maxRpm = prefs.getInt("max_rpm", 6200),
        rpmSmoothing = prefs.getFloat("rpm_smoothing", 0.10f),
        volume = prefs.getFloat("volume", 0.85f),
        turboGain = prefs.getFloat("turbo_gain", 0.65f),
        popsLevel = prefs.getInt("pops_level", 1),
        speakerBassCut = prefs.getBoolean("speaker_bass_cut", true),
        readEngineLoad = prefs.getBoolean("read_engine_load", true),
        turboRpmOnly = prefs.getBoolean("turbo_rpm_only", false),
        keepScreenOn = prefs.getBoolean("keep_screen_on", true),
        backgroundMode = prefs.getBoolean("background_mode", true),
        autoExitNoObd = prefs.getBoolean("auto_exit_no_obd", true),
        orientationLock = prefs.getInt("orientation_lock", 0),
        shiftUpRpm = prefs.getInt("shift_up_rpm", 2900),
        lpgGuardEnabled = prefs.getBoolean("lpg_guard_enabled", true),
        speedCorrectionPct = prefs.getInt("speed_correction_pct", 0),
        overSpeedBlinkDelaySec = prefs.getInt("overspeed_blink_delay_sec", 300)
    )

    fun save(settings: AppSettings) {
        prefs.edit()
            .putString("bt_address", settings.selectedDeviceAddress)
            .putString("bt_name", settings.selectedDeviceName)
            .putBoolean("auto_connect", settings.autoConnect)
            .putString("preset_id", settings.selectedPresetId)
            .putInt("idle_rpm", settings.idleRpm)
            .putInt("max_rpm", settings.maxRpm)
            .putFloat("rpm_smoothing", settings.rpmSmoothing)
            .putFloat("volume", settings.volume)
            .putFloat("turbo_gain", settings.turboGain)
            .putInt("pops_level", settings.popsLevel)
            .putBoolean("speaker_bass_cut", settings.speakerBassCut)
            .putBoolean("read_engine_load", settings.readEngineLoad)
            .putBoolean("turbo_rpm_only", settings.turboRpmOnly)
            .putBoolean("keep_screen_on", settings.keepScreenOn)
            .putBoolean("background_mode", settings.backgroundMode)
            .putBoolean("auto_exit_no_obd", settings.autoExitNoObd)
            .putInt("orientation_lock", settings.orientationLock)
            .putInt("shift_up_rpm", settings.shiftUpRpm)
            .putBoolean("lpg_guard_enabled", settings.lpgGuardEnabled)
            .putInt("speed_correction_pct", settings.speedCorrectionPct)
            .putInt("overspeed_blink_delay_sec", settings.overSpeedBlinkDelaySec)
            .apply()
    }
}
