package com.dustersound.obd

import android.bluetooth.BluetoothManager
import android.content.Context
import com.dustersound.obd.audio.EngineDspSynthesizer
import com.dustersound.obd.audio.EnginePreset
import com.dustersound.obd.audio.EnginePresets
import com.dustersound.obd.audio.SoundEngineService
import com.dustersound.obd.data.AppSettings
import com.dustersound.obd.data.SettingsStore
import com.dustersound.obd.data.WeatherInfo
import com.dustersound.obd.data.WeatherManager
import com.dustersound.obd.net.Box26State
import com.dustersound.obd.net.Box26Streamer
import com.dustersound.obd.obd.BluetoothObdManager
import com.dustersound.obd.obd.DtcScanState
import com.dustersound.obd.obd.GearCalculator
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
import kotlin.math.roundToInt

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
    private lateinit var weatherManager: WeatherManager
    private val synthesizer = EngineDspSynthesizer()
    private val box26Streamer = Box26Streamer()
    private var speedTabActive = false

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _activePreset = MutableStateFlow(EnginePresets.all.first())
    val activePreset: StateFlow<EnginePreset> = _activePreset.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _isTestMode = MutableStateFlow(true)
    val isTestMode: StateFlow<Boolean> = _isTestMode.asStateFlow()

    private val _simThrottle = MutableStateFlow(0f) // 0..1
    val simThrottle: StateFlow<Float> = _simThrottle.asStateFlow()

    private val _telemetry = MutableStateFlow(
        ObdTelemetry(rpm = 750, speedKmh = 0, engineLoadPct = 18, coolantTempC = 86, voltage = 14.2f, isSimulated = true)
    )
    val telemetry: StateFlow<ObdTelemetry> = _telemetry.asStateFlow()

    private val _isOverSpeedBlinking = MutableStateFlow(false)
    val isOverSpeedBlinking: StateFlow<Boolean> = _isOverSpeedBlinking.asStateFlow()

    private val _connectionState = MutableStateFlow<ObdConnectionState>(ObdConnectionState.Disconnected)
    val connectionState: StateFlow<ObdConnectionState> = _connectionState.asStateFlow()

    private val _pairedDevices = MutableStateFlow<List<PairedBtDevice>>(emptyList())
    val pairedDevices: StateFlow<List<PairedBtDevice>> = _pairedDevices.asStateFlow()

    private val _weather = MutableStateFlow<WeatherInfo?>(null)
    val weather: StateFlow<WeatherInfo?> = _weather.asStateFlow()

    private val _dtcState = MutableStateFlow<DtcScanState>(DtcScanState.Idle)
    val dtcState: StateFlow<DtcScanState> = _dtcState.asStateFlow()

    val box26State: StateFlow<Box26State> = box26Streamer.state

    private val _autoExitTriggered = MutableStateFlow(false)
    val autoExitTriggered: StateFlow<Boolean> = _autoExitTriggered.asStateFlow()

    private var simJob: Job? = null
    private var watchdogJob: Job? = null
    private var blipBoost = 0f
    private var over110StartTimeMs: Long? = null

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        appContext = context.applicationContext
        settingsStore = SettingsStore(appContext)

        val btManager = appContext.getSystemService(BluetoothManager::class.java)
        obdManager = BluetoothObdManager(btManager?.adapter)
        weatherManager = WeatherManager(appContext)
        weatherManager.startPeriodicUpdates()

        val loaded = settingsStore.load()
        _settings.value = loaded
        applySettingsToEngine(loaded)

        scope.launch {
            weatherManager.weather.collect { _weather.value = it }
        }
        scope.launch {
            obdManager.dtcState.collect { _dtcState.value = it }
        }

        scope.launch {
            obdManager.connectionState.collect { state ->
                _connectionState.value = state
                if (state is ObdConnectionState.Connected) {
                    _isTestMode.value = false
                }
            }
        }
        scope.launch {
            obdManager.telemetry.collect { raw ->
                if (!_isTestMode.value) {
                    val enriched = enrichTelemetry(raw)
                    _telemetry.value = enriched
                    updateOverSpeedState(enriched.speedKmh)
                    synthesizer.targetPhysicalRpm = enriched.rpm.toFloat()
                    synthesizer.targetLoad = (enriched.engineLoadPct / 100f).coerceIn(0f, 1f)
                }
            }
        }

        startSimulatorLoop()
        startAutoExitWatchdog()
    }

    fun consumeAutoExit() {
        _autoExitTriggered.value = false
    }

    private fun startAutoExitWatchdog() {
        watchdogJob?.cancel()
        watchdogJob = scope.launch {
            var disconnectedSinceMs: Long? = null
            while (isActive) {
                val enabled = _settings.value.autoExitNoObd
                val inTest = _isTestMode.value
                val connected = _connectionState.value is ObdConnectionState.Connected

                if (enabled && !inTest && !connected) {
                    val now = System.currentTimeMillis()
                    val start = disconnectedSinceMs ?: now.also { disconnectedSinceMs = it }
                    if (now - start >= 10L * 60L * 1000L) { // 10 minutes
                        disconnectedSinceMs = null
                        shutdown(appContext)
                        _autoExitTriggered.value = true
                    }
                } else {
                    disconnectedSinceMs = null
                }
                delay(5000L)
            }
        }
    }

    private fun enrichTelemetry(raw: ObdTelemetry): ObdTelemetry {
        val s = _settings.value
        val correctedSpeed = (raw.speedKmh * (1f + s.speedCorrectionPct / 100f))
            .roundToInt()
            .coerceAtLeast(0)
        val gearInt = GearCalculator.detectGear(raw.rpm, correctedSpeed)
        val advice = GearCalculator.computeShiftAdvice(
            gear = gearInt,
            rpm = raw.rpm,
            engineLoadPct = raw.engineLoadPct,
            shiftUpRpm = s.shiftUpRpm
        )
        return raw.copy(
            speedKmh = correctedSpeed,
            gear = GearCalculator.gearLabel(gearInt),
            shiftAdvice = advice
        )
    }

    private fun updateOverSpeedState(speedKmh: Int) {
        if (speedKmh > 110) {
            val now = System.currentTimeMillis()
            val start = over110StartTimeMs ?: now.also { over110StartTimeMs = it }
            val delayMs = _settings.value.overSpeedBlinkDelaySec * 1000L
            _isOverSpeedBlinking.value = (now - start) >= delayMs
        } else {
            over110StartTimeMs = null
            _isOverSpeedBlinking.value = false
        }
    }

    fun setSpeedPriorityMode(enabled: Boolean) {
        speedTabActive = enabled
        updateObdPriority()
    }

    private fun updateObdPriority() {
        if (initialized) {
            obdManager.speedPriorityMode = speedTabActive || box26Streamer.isActive
        }
    }

    fun toggleBox26Streaming() {
        if (!initialized) return
        if (box26Streamer.isActive) {
            box26Streamer.stop()
        } else {
            startForegroundIfNeeded()
            box26Streamer.start {
                val t = _telemetry.value
                val temp = t.coolantTempC ?: -99
                val ovr = if (_isOverSpeedBlinking.value) 1 else 0
                """{"spd":${t.speedKmh},"load":${t.engineLoadPct},"temp":$temp,"ovr":$ovr}"""
            }
        }
        updateObdPriority()
    }

    fun setDiagnosticsMode(enabled: Boolean) {
        if (initialized) {
            obdManager.diagnosticsMode = enabled
        }
    }

    fun scanDtc() {
        if (initialized) obdManager.requestScanDtc()
    }

    fun clearDtc() {
        if (initialized) obdManager.requestClearDtc()
    }

    fun refreshWeather() {
        if (initialized) weatherManager.refreshNow()
    }

    fun ensureAudioRunning() {
        if (!_isMuted.value) {
            synthesizer.start()
        }
    }

    fun stopAudio() {
        synthesizer.stop()
    }

    fun shutdown(context: Context) {
        box26Streamer.stop()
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

    fun triggerHorn() {
        synthesizer.triggerHorn()
    }

    fun cycleOrientationLock() {
        val current = _settings.value
        val next = (current.orientationLock + 1) % 4
        updateSettings(current.copy(orientationLock = next))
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
        // Pause DSP completely when muted to save CPU/battery in background BOX26 mode
        if (next) {
            synthesizer.stop()
        } else {
            synthesizer.start()
        }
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
        obdManager.turboRpmOnly = s.turboRpmOnly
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
                    val accel = if (targetRpm > simRpm) 0.24f else 0.11f
                    simRpm += (targetRpm - simRpm) * accel

                    val loadPct = (15 + effectiveThrottle * 85).toInt().coerceIn(0, 100)
                    // Simulated speed proportional to throttle for previewing colors if needed
                    val simSpeed = (effectiveThrottle * 135f).roundToInt()

                    synthesizer.targetPhysicalRpm = simRpm
                    synthesizer.targetLoad = loadPct / 100f

                    val raw = ObdTelemetry(
                        rpm = simRpm.toInt(),
                        speedKmh = simSpeed,
                        engineLoadPct = loadPct,
                        coolantTempC = 86,
                        voltage = 14.2f,
                        pollingHz = 50f,
                        isSimulated = true
                    )
                    val enriched = enrichTelemetry(raw)
                    _telemetry.value = enriched
                    updateOverSpeedState(enriched.speedKmh)
                }
                delay(20)
            }
        }
    }
}
