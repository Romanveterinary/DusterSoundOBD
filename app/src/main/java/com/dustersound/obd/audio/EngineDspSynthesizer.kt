package com.dustersound.obd.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Low-latency real-time 48kHz PCM procedural engine synthesizer.
 * Tuned for smartphone speakers (Poco 8 Pro) with optional sub-bass cut and soft limiter.
 */
class EngineDspSynthesizer {
    companion object {
        private const val SAMPLE_RATE = 48000
        private const val TWO_PI = 2.0 * PI
        private const val BLOCK_SIZE = 512 // ~10.6ms per block
    }

    private val isRunning = AtomicBoolean(false)
    private var audioThread: Thread? = null
    private var audioTrack: AudioTrack? = null

    @Volatile
    var preset: EnginePreset = EnginePresets.all.first()

    @Volatile
    var targetPhysicalRpm: Float = 750f

    @Volatile
    var targetLoad: Float = 0.2f // 0..1

    @Volatile
    var idleRpmCalibration: Float = 750f

    @Volatile
    var maxRpmCalibration: Float = 6200f

    @Volatile
    var rpmSmoothing: Float = 0.22f // 0.05 (fast) .. 0.5 (smooth)

    @Volatile
    var masterVolume: Float = 0.85f

    @Volatile
    var turboGain: Float = 0.65f

    @Volatile
    var popsLevel: Int = 1 // 0=off, 1=medium, 2=aggressive

    @Volatile
    var speakerBassCut: Boolean = true

    @Volatile
    var isMuted: Boolean = false

    @Volatile
    var currentVirtualRpm: Float = 680f
        private set

    fun start() {
        if (!isRunning.compareAndSet(false, true)) return

        val minBufBytes = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferBytes = max(minBufBytes, BLOCK_SIZE * 4)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()

        audioTrack = track
        track.play()

        audioThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            renderLoop(track)
        }, "EngineDspThread").apply {
            start()
        }
    }

    fun stop() {
        if (!isRunning.compareAndSet(true, false)) return
        try {
            audioThread?.join(500)
        } catch (_: InterruptedException) {
        }
        audioThread = null
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.release()
        } catch (_: Exception) {
        }
        audioTrack = null
    }

    private fun renderLoop(track: AudioTrack) {
        val pcmBuffer = ShortArray(BLOCK_SIZE)
        val rng = Random(System.nanoTime())

        var smoothedPhysRpm = idleRpmCalibration
        var smoothedLoad = 0.2f
        var smoothedMuteGain = if (isMuted) 0f else 1f

        var phaseMain = 0.0
        var phaseSub = 0.0
        var phaseTurbo = 0.0
        var phaseEv2 = 0.0

        var boostPressure = 0f
        var blowOffEnv = 0f
        var blowOffFlutterPhase = 0.0
        var popEnv = 0f
        var popCooldownSamples = 0

        // Filter states
        var lpfState = 0f
        var noiseLpf = 0f
        var hpfPrevIn = 0f
        var hpfPrevOut = 0f
        // ~75 Hz 1-pole high-pass alpha at 48kHz
        val hpfAlpha = 0.9903f

        while (isRunning.get()) {
            val activePreset = preset
            val physTarget = max(0f, targetPhysicalRpm)
            val loadTarget = targetLoad.coerceIn(0f, 1f)
            val vol = masterVolume.coerceIn(0f, 1f)
            val muteTarget = if (isMuted || physTarget < 120f) 0f else 1f
            val bassCut = speakerBassCut
            val tGain = turboGain.coerceIn(0f, 1f)
            val pLevel = popsLevel

            // Smoothing coefficient per block (~10.6ms)
            val smoothFactor = (1f - rpmSmoothing.coerceIn(0.05f, 0.6f)).coerceIn(0.15f, 0.95f)
            val prevPhysRpm = smoothedPhysRpm
            // Faster response when revving up, slightly gentler on rev down
            val stepRate = if (physTarget > smoothedPhysRpm) smoothFactor * 0.45f else smoothFactor * 0.28f
            smoothedPhysRpm += (physTarget - smoothedPhysRpm) * stepRate
            smoothedLoad += (loadTarget - smoothedLoad) * 0.18f

            val rpmDeltaPerSec = (smoothedPhysRpm - prevPhysRpm) / (BLOCK_SIZE.toFloat() / SAMPLE_RATE)

            // Map physical Duster RPM -> virtual engine RPM
            val idleCal = max(400f, idleRpmCalibration)
            val maxCal = max(idleCal + 1500f, maxRpmCalibration)
            val normRpm = ((smoothedPhysRpm - idleCal) / (maxCal - idleCal)).coerceIn(-0.15f, 1.15f)
            val virtualRpm = (activePreset.virtualIdleRpm +
                normRpm * (activePreset.virtualRedlineRpm - activePreset.virtualIdleRpm))
                .coerceIn(300f, activePreset.virtualRedlineRpm * 1.08f)
            currentVirtualRpm = virtualRpm

            // Boost & blow-off logic
            val targetBoost = if (activePreset.hasTurbo && !activePreset.isEvMode) {
                val rpmBoost = ((normRpm - 0.15f) / 0.75f).coerceIn(0f, 1f)
                (rpmBoost * (0.35f + 0.65f * smoothedLoad)).coerceIn(0f, 1f)
            } else {
                0f
            }

            if (activePreset.hasTurbo && boostPressure > 0.35f && rpmDeltaPerSec < -850f && blowOffEnv < 0.15f) {
                blowOffEnv = (boostPressure * tGain).coerceIn(0f, 1f)
            }
            boostPressure += (targetBoost - boostPressure) * if (targetBoost > boostPressure) 0.12f else 0.24f

            // Exhaust pops & bangs trigger on sharp deceleration
            if (pLevel > 0 && activePreset.defaultPopsBias > 0.05f && normRpm > 0.24f && rpmDeltaPerSec < -650f) {
                if (popCooldownSamples <= 0) {
                    val chance = (if (pLevel == 2) 0.55f else 0.28f) * activePreset.defaultPopsBias
                    if (rng.nextFloat() < chance) {
                        popEnv = (0.55f + rng.nextFloat() * 0.45f) * (if (pLevel == 2) 1.0f else 0.7f)
                        popCooldownSamples = rng.nextInt(SAMPLE_RATE / 14, SAMPLE_RATE / 5)
                    }
                }
            }

            // Firing fundamental frequency (4-stroke)
            val firingFreq = (virtualRpm / 60.0) * (activePreset.cylinders / 2.0)
            val subFreq = firingFreq * activePreset.subOrderRatio
            val turboFreq = (1700.0 + normRpm.coerceIn(0f, 1f) * 5200.0 * activePreset.turboPitchScale)

            val phaseIncMain = TWO_PI * firingFreq / SAMPLE_RATE
            val phaseIncSub = TWO_PI * subFreq / SAMPLE_RATE
            val phaseIncTurbo = TWO_PI * turboFreq / SAMPLE_RATE
            val phaseIncEv2 = TWO_PI * (firingFreq * 1.498) / SAMPLE_RATE // fifth interval for futuristic hum

            // Dynamic exhaust low-pass cutoff (opens with RPM + Load)
            val cutoffHz = (activePreset.baseCutoffHz +
                normRpm.coerceIn(0f, 1f) * 1900f +
                smoothedLoad * 1200f).coerceIn(220f, 9500f)
            val lpfAlpha = (1.0 - exp(-TWO_PI * cutoffHz / SAMPLE_RATE)).toFloat()

            val h = activePreset.harmonics
            val drive = 1f + activePreset.grit * (0.35f + 0.65f * smoothedLoad)

            for (i in 0 until BLOCK_SIZE) {
                smoothedMuteGain += (muteTarget - smoothedMuteGain) * 0.004f

                val sample = if (activePreset.isEvMode) {
                    // Futuristic EV inverter + turbine sweep
                    val s1 = sin(phaseMain).toFloat() * h[0]
                    val s2 = sin(phaseMain * 2.0).toFloat() * h[1]
                    val s3 = sin(phaseEv2).toFloat() * 0.45f
                    val whine = sin(phaseTurbo).toFloat() * (0.15f + 0.25f * normRpm.coerceIn(0f, 1f)) * tGain
                    val rawEv = (s1 + s2 + s3) * (0.45f + 0.55f * smoothedLoad) + whine
                    rawEv * 0.55f
                } else {
                    // Multi-harmonic combustion core
                    val h1 = sin(phaseMain).toFloat() * h[0]
                    val h2 = sin(phaseMain * 2.0).toFloat() * h[1]
                    val h3 = sin(phaseMain * 3.0).toFloat() * h[2]
                    val h4 = sin(phaseMain * 4.0).toFloat() * h[3]
                    val h5 = sin(phaseMain * 5.0).toFloat() * h[4]

                    // Uneven firing / boxer / V8 cross-plane amplitude & sub-rumble modulation
                    val subWave = sin(phaseSub).toFloat()
                    val lopeMod = 1f - activePreset.subRumbleAmount * 0.35f * (0.5f - 0.5f * subWave)
                    val subTone = subWave * activePreset.subRumbleAmount * 0.55f

                    // Filtered noise for exhaust air rush
                    val white = rng.nextFloat() * 2f - 1f
                    noiseLpf += (white - noiseLpf) * 0.14f
                    val exhaustAir = noiseLpf * activePreset.exhaustNoise * (0.35f + 0.65f * smoothedLoad)

                    val core = ((h1 + h2 + h3 + h4 + h5) * lopeMod + subTone + exhaustAir) * 0.48f

                    // Waveshaping / exhaust growl
                    val saturated = tanh((core * drive).toDouble()).toFloat()

                    // Dynamic exhaust low-pass filter
                    lpfState += (saturated - lpfState) * lpfAlpha
                    var out = lpfState

                    // Turbo spool whine
                    if (activePreset.hasTurbo && tGain > 0.01f) {
                        val turboSig = sin(phaseTurbo).toFloat() * boostPressure * 0.18f * tGain
                        out += turboSig
                    }

                    // Blow-off valve flutter ("psshhh-tu-tu")
                    if (blowOffEnv > 0.002f) {
                        blowOffFlutterPhase += TWO_PI * 24.0 / SAMPLE_RATE
                        if (blowOffFlutterPhase > TWO_PI) blowOffFlutterPhase -= TWO_PI
                        val flutter = 0.55f + 0.45f * sin(blowOffFlutterPhase).toFloat()
                        val bNoise = (rng.nextFloat() * 2f - 1f) * 0.32f
                        out += bNoise * blowOffEnv * flutter
                        blowOffEnv *= 0.99978f
                    }

                    // Exhaust pops & bangs
                    if (popCooldownSamples > 0) popCooldownSamples--
                    if (popEnv > 0.002f) {
                        val popNoise = (rng.nextFloat() * 2f - 1f) * 0.65f + sin(phaseSub * 1.5).toFloat() * 0.35f
                        out += popNoise * popEnv * 0.85f
                        popEnv *= 0.9986f
                    }

                    out
                }

                // Advance phases
                phaseMain += phaseIncMain
                if (phaseMain > TWO_PI) phaseMain -= TWO_PI
                phaseSub += phaseIncSub
                if (phaseSub > TWO_PI) phaseSub -= TWO_PI
                phaseTurbo += phaseIncTurbo
                if (phaseTurbo > TWO_PI) phaseTurbo -= TWO_PI
                phaseEv2 += phaseIncEv2
                if (phaseEv2 > TWO_PI) phaseEv2 -= TWO_PI

                // High-pass filter for smartphone speaker protection
                val speakerFiltered = if (bassCut) {
                    val y = hpfAlpha * (hpfPrevOut + sample - hpfPrevIn)
                    hpfPrevIn = sample
                    hpfPrevOut = y
                    y
                } else {
                    sample
                }

                // Final master gain + soft limiter
                val finalSample = tanh((speakerFiltered * vol * smoothedMuteGain * 1.35f).toDouble()).toFloat()
                pcmBuffer[i] = (finalSample * 32760f).toInt().coerceIn(-32767, 32767).toShort()
            }

            track.write(pcmBuffer, 0, BLOCK_SIZE)
        }
    }
}
