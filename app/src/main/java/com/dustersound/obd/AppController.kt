package com.dustersound.obd

import android.bluetooth.BluetoothManager
import android.content.Context
import com.dustersound.obd.audio.EngineDspSynthesizer
import com.dustersound.obd.audio.EnginePreset
import com.dustersound.obd.audio.EnginePresets
import com.dustersound.obd.audio.SoundEngineService
import com.dustersound.obd.data.AppSettings
import com.dustersound.obd.data.SettingsStore
import com.dustersound.obd.obd.BluetoothObdManager
import com.dustersound.obd.obd.ObdConnectionState
import com.dustersound.obd.obd.ObdTelemetry
import com.dustersound.obd.obd.PairedBtDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Process-wide controller keeping OBD, Simulator, Settings, and DSP audio alive
 * across orientation changes (Portrait <-> Landscape) and background mode.
 */
object AppController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var initialized = false
    private lateinit var appContext: Context
    private lateinit var settingsStore: SettingsStore
    private lateinit var obdManager: BluetoothObdManager
    private val synthesizer = EngineDspSynthesizer()

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _activePreset = MutableStateFlow(EnginePresets.all.first())
    val activePreset: StateFlow<EnginePreset> = _activePreset.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _isTestMode = MutableStateFlow(true) // Start in Test mode so user can hear sound immediately
    val isTestMode: StateFlow<Boolean> = _isTestMode.asStateFlow()

    private val _simThrottle = MutableStateFlow(0f) // 0..1
    val simThrottle: StateFlow<Float> = _simThrottle.asStateFlow()

    private val _telemetry = MutableStateFlow(ObdTelemetry(rpm = 750, engineLoadPct = 18, isSimulated = true))
    val telemetry: StateFlow<ObdTelemetry> = _telemetry.asStateFlow()

    private val _connectionState = MutableStateFlow<ObdConnectionState>(ObdConnectionState.Disconnected)
    val connectionState: StateFlow<ObdConnectionState> = _connectionState.asStateFlow()

    private val _pairedDevices = MutableStateFlow<List<PairedBtDevice>>(emptyList())
    val pairedDevices: StateFlow<List<PairedBtDevice>> = _pairedDevices.asStateFlow()

    private var simJob: Job? = null
    private var blipBoost = 0f

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        appContext = context.applicationContext
        settingsStore = SettingsStore(appContext)

        val btManager = appContext.getSystemService(BluetoothManager::class.java)
        obdManager = BluetoothObdManager(btManager?.adapter)

        val loaded = settingsStore.load()
        _settings.value = loaded
        applySettingsToEngine(loaded)

        // Observe OBD connection & telemetry
        scope.launch {
            obdManager.connectionState.collect { state ->
                _connectionState.value = state
                if (state is ObdConnectionState.Connected) {
                    _isTestMode.value = false
                }
            }
        }
        scope.launch {
            obdManager.telemetry.collect { data ->
                if (!_isTestMode.value) {
                    _telemetry.value = data
                    synthesizer.targetPhysicalRpm = data.rpm.toFloat()
                    synthesizer.targetLoad = (data.engineLoadPct / 100f).coerceIn(0f, 1f)
                }
            }
        }

        startSimulatorLoop()
    }

    fun ensureAudioRunning() {
        synthesizer.start()
    }

    fun stopAudio() {
        synthesizer.stop()
    }

    fun shutdown(context: Context) {
        obdManager.disconnect()
        synthesizer.stop()
        try {
            SoundEngineService.stopService(context.applicationContext)
        } catch (_: Exception) {
        }
    }

    fun startForegroundIfNeeded() {
        if (_settings.value.backgroundMode) {
            SoundEngineService.startService(appContext)
        } else {
            synthesizer.start()
        }
    }

    fun refreshPairedDevices() {
        if (!initialized) return
        _pairedDevices.value = obdManager.getPairedDevices()
    }

    fun connectObd(device: PairedBtDevice? = null) {
        refreshPairedDevices()
        val currentSettings = _settings.value
        val target = device
            ?: currentSettings.selectedDeviceAddress?.let { addr ->
                PairedBtDevice(currentSettings.selectedDeviceName ?: "OBD2", addr)
            }
            ?: _pairedDevices.value.firstOrNull {
                it.name.contains("OBD", ignoreCase = true) ||
                    it.name.contains("ELM", ignoreCase = true) ||
                    it.name.contains("VLINK", ignoreCase = true) ||
                    it.name.contains("V-LINK", ignoreCase = true)
            }

        if (target == null) {
            _connectionState.value = ObdConnectionState.Error("Оберіть OBD2 адаптер у Налаштуваннях")
            return
        }

        updateSettings(
            currentSettings.copy(
                selectedDeviceAddress = target.address,
                selectedDeviceName = target.name
            )
        )
        _isTestMode.value = false
        startForegroundIfNeeded()
        obdManager.connect(target.address, target.name)
    }

    fun disconnectObd() {
        obdManager.disconnect()
    }

    fun setTestMode(enabled: Boolean) {
        _isTestMode.value = enabled
        if (enabled) {
            startForegroundIfNeeded()
        }
    }

    fun setSimThrottle(value: Float) {
        _simThrottle.value = value.coerceIn(0f, 1f)
    }

    fun triggerRevBlip() {
        blipBoost = 1f
    }

    fun selectPreset(preset: EnginePreset) {
        _activePreset.value = preset
        synthesizer.preset = preset
        updateSettings(_settings.value.copy(selectedPresetId = preset.id))
    }

    fun toggleMute() {
        val next = !_isMuted.value
        _isMuted.value = next
        synthesizer.isMuted = next
    }

    fun updateSettings(newSettings: AppSettings) {
        _settings.value = newSettings
        settingsStore.save(newSettings)
        applySettingsToEngine(newSettings)
    }

    private fun applySettingsToEngine(s: AppSettings) {
        val preset = EnginePresets.byId(s.selectedPresetId)
        _activePreset.value = preset
        synthesizer.preset = preset
        synthesizer.idleRpmCalibration = s.idleRpm.toFloat()
        synthesizer.maxRpmCalibration = s.maxRpm.toFloat()
        synthesizer.rpmSmoothing = s.rpmSmoothing
        synthesizer.masterVolume = s.volume
        synthesizer.turboGain = s.turboGain
        synthesizer.popsLevel = s.popsLevel
        synthesizer.speakerBassCut = s.speakerBassCut
        obdManager.readEngineLoad = s.readEngineLoad
    }

    fun getVirtualRpm(): Int = synthesizer.currentVirtualRpm.toInt()

    private fun startSimulatorLoop() {
        simJob?.cancel()
        simJob = scope.launch {
            var simRpm = _settings.value.idleRpm.toFloat()
            while (isActive) {
                if (_isTestMode.value) {
                    val s = _settings.value
                    val effectiveThrottle = (_simThrottle.value + blipBoost).coerceIn(0f, 1f)
                    if (blipBoost > 0f) {
                        blipBoost = (blipBoost - 0.08f).coerceAtLeast(0f)
                    }

                    val targetRpm = s.idleRpm + effectiveThrottle * (s.maxRpm - s.idleRpm)
                    // Natural inertia: revs up quickly, drops slightly slower
                    val accel = if (targetRpm > simRpm) 0.24f else 0.11f
                    simRpm += (targetRpm - simRpm) * accel

                    val loadPct = (15 + effectiveThrottle * 85).toInt().coerceIn(0, 100)
                    synthesizer.targetPhysicalRpm = simRpm
                    synthesizer.targetLoad = loadPct / 100f

                    _telemetry.value = ObdTelemetry(
                        rpm = simRpm.toInt(),
                        engineLoadPct = loadPct,
                        voltage = 14.2f,
                        pollingHz = 50f,
                        isSimulated = true
                    )
                }
                delay(20) // 50 Hz simulator tick
            }
        }
    }
}
