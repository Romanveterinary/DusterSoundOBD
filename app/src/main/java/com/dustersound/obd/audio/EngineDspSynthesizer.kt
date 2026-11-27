package com.dustersound.obd.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Low-latency real-time 48kHz PCM procedural engine & sci-fi/fun synthesizer.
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
        var phaseAux = 0.0
        var phaseLfo = 0.0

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
        val hpfAlpha = 0.9903f // ~75 Hz 1-pole HPF at 48kHz

        while (isRunning.get()) {
            val activePreset = preset
            val physTarget = max(0f, targetPhysicalRpm)
            val loadTarget = targetLoad.coerceIn(0f, 1f)
            val vol = masterVolume.coerceIn(0f, 1f)
            val muteTarget = if (isMuted || physTarget < 120f) 0f else 1f
            val bassCut = speakerBassCut
            val tGain = turboGain.coerceIn(0f, 1f)
            val pLevel = popsLevel

            val smoothFactor = (1f - rpmSmoothing.coerceIn(0.05f, 0.6f)).coerceIn(0.15f, 0.95f)
            val prevPhysRpm = smoothedPhysRpm
            val stepRate = if (physTarget > smoothedPhysRpm) smoothFactor * 0.45f else smoothFactor * 0.28f
            smoothedPhysRpm += (physTarget - smoothedPhysRpm) * stepRate
            smoothedLoad += (loadTarget - smoothedLoad) * 0.18f

            val rpmDeltaPerSec = (smoothedPhysRpm - prevPhysRpm) / (BLOCK_SIZE.toFloat() / SAMPLE_RATE)

            val idleCal = max(400f, idleRpmCalibration)
            val maxCal = max(idleCal + 1500f, maxRpmCalibration)
            val normRpm = ((smoothedPhysRpm - idleCal) / (maxCal - idleCal)).coerceIn(-0.15f, 1.15f)
            val normClamped = normRpm.coerceIn(0f, 1f)
            val virtualRpm = (activePreset.virtualIdleRpm +
                normRpm * (activePreset.virtualRedlineRpm - activePreset.virtualIdleRpm))
                .coerceIn(300f, activePreset.virtualRedlineRpm * 1.08f)
            currentVirtualRpm = virtualRpm

            // Boost & blow-off logic
            val targetBoost = if (activePreset.hasTurbo && activePreset.synthMode == SynthMode.COMBUSTION) {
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

            // Frequencies per synth mode
            val firingFreq = (virtualRpm / 60.0) * (activePreset.cylinders / 2.0)
            val subFreq = firingFreq * activePreset.subOrderRatio
            val turboFreq = 1700.0 + normClamped * 5200.0 * activePreset.turboPitchScale

            val phaseIncMain = TWO_PI * firingFreq / SAMPLE_RATE
            val phaseIncSub = TWO_PI * subFreq / SAMPLE_RATE
            val phaseIncTurbo = TWO_PI * turboFreq / SAMPLE_RATE
            val phaseIncAux = when (activePreset.synthMode) {
                SynthMode.EV -> TWO_PI * (firingFreq * 1.498) / SAMPLE_RATE
                SynthMode.UFO -> TWO_PI * (240.0 + normClamped * 680.0) / SAMPLE_RATE
                SynthMode.STAR_FIGHTER -> TWO_PI * (155.0 + normClamped * 540.0) * 1.035 / SAMPLE_RATE
                SynthMode.ARCADE_8BIT -> TWO_PI * (110.0 + normClamped * 440.0) / SAMPLE_RATE
                else -> TWO_PI * (firingFreq * 1.5) / SAMPLE_RATE
            }
            val phaseIncLfo = when (activePreset.synthMode) {
                SynthMode.UFO -> TWO_PI * (3.5 + normClamped * 14.0) / SAMPLE_RATE
                SynthMode.ARCADE_8BIT -> TWO_PI * (6.0 + normClamped * 18.0) / SAMPLE_RATE
                SynthMode.MOPED_2T -> TWO_PI * (8.0 + normClamped * 6.0) / SAMPLE_RATE
                else -> TWO_PI * (2.5 + normClamped * 8.0) / SAMPLE_RATE
            }

            val cutoffHz = (activePreset.baseCutoffHz +
                normClamped * 1900f +
                smoothedLoad * 1200f).coerceIn(220f, 4600f)
            val lpfAlpha = (1.0 - exp(-TWO_PI * cutoffHz / SAMPLE_RATE)).toFloat()

            val h = activePreset.harmonics
            val drive = 1f + activePreset.grit * (0.35f + 0.65f * smoothedLoad)

            for (i in 0 until BLOCK_SIZE) {
                smoothedMuteGain += (muteTarget - smoothedMuteGain) * 0.004f

                val sample = when (activePreset.synthMode) {
                    SynthMode.EV -> {
                        val s1 = sin(phaseMain).toFloat() * h[0]
                        val s2 = sin(phaseMain * 2.0).toFloat() * h[1]
                        val s3 = sin(phaseAux).toFloat() * 0.45f
                        val whine = sin(phaseTurbo).toFloat() * (0.15f + 0.25f * normClamped) * tGain
                        ((s1 + s2 + s3) * (0.45f + 0.55f * smoothedLoad) + whine) * 0.55f
                    }

                    SynthMode.UFO -> {
                        // Classic sci-fi alien saucer FM wobble ("wiu-wiu-wiu")
                        val lfo = sin(phaseLfo).toFloat()
                        val fmCarrier = sin(phaseAux + lfo * (2.2 + normClamped * 3.0)).toFloat()
                        val subHum = sin(phaseAux * 0.5).toFloat() * 0.42f
                        val shimmer = sin(phaseAux * 2.01 + lfo * 1.4).toFloat() * 0.25f
                        val raw = (fmCarrier * 0.62f + subHum + shimmer) * (0.65f + 0.35f * smoothedLoad)
                        lpfState += (raw - lpfState) * lpfAlpha
                        lpfState * 0.85f
                    }

                    SynthMode.STAR_FIGHTER -> {
                        // Detuned dual-sawtooth TIE-Fighter / Podracer cosmic roar
                        val saw1 = ((phaseMain / PI) - 1.0).toFloat()
                        val saw2 = ((phaseAux / PI) - 1.0).toFloat()
                        val scream = sin(phaseAux * 2.5 + sin(phaseLfo) * 1.2).toFloat() * (0.25f + 0.45f * normClamped)
                        val white = rng.nextFloat() * 2f - 1f
                        noiseLpf += (white - noiseLpf) * 0.18f
                        val raw = (saw1 * 0.45f + saw2 * 0.45f + scream + noiseLpf * 0.22f)
                        val sat = tanh((raw * (1.3f + smoothedLoad * 1.2f)).toDouble()).toFloat()
                        lpfState += (sat - lpfState) * lpfAlpha
                        lpfState * 0.8f
                    }

                    SynthMode.ARCADE_8BIT -> {
                        // Retro Dendy / NES square wave + stepped pitch arpeggio
                        val arpStep = if (sin(phaseLfo) > 0.35) 1.5 else if (sin(phaseLfo) < -0.35) 1.25 else 1.0
                        val sq1 = if (sin(phaseAux * arpStep) >= 0.0) 1f else -1f
                        val sq2 = if (sin(phaseAux * 0.5) >= 0.0) 0.5f else -0.5f
                        val raw = (sq1 * 0.45f + sq2 * 0.35f) * (0.6f + 0.4f * smoothedLoad)
                        lpfState += (raw - lpfState) * (lpfAlpha * 0.7f)
                        lpfState * 0.75f
                    }

                    SynthMode.MOPED_2T -> {
                        // Funny 50cc 2-stroke "dyn-dyn-dzzzz" buzz with uneven idle sputter
                        val sputter = if (normClamped < 0.2f) {
                            0.45f + 0.55f * (if (sin(phaseLfo) > -0.2) 1f else 0.15f)
                        } else {
                            1f
                        }
                        val buzz = ((phaseMain / PI) - 1.0).toFloat() * 0.65f +
                            sin(phaseMain * 2.0).toFloat() * 0.55f +
                            sin(phaseMain * 3.0).toFloat() * 0.4f
                        val sat = tanh((buzz * drive * sputter).toDouble()).toFloat()
                        lpfState += (sat - lpfState) * lpfAlpha
                        var out = lpfState * 0.75f
                        if (popCooldownSamples > 0) popCooldownSamples--
                        if (popEnv > 0.002f) {
                            out += (rng.nextFloat() * 2f - 1f) * popEnv * 0.55f
                            popEnv *= 0.9985f
                        }
                        out
                    }

                    SynthMode.TRACTOR -> {
                        // Heavy 1-2 cylinder old diesel "tra-ta-ta" pulse clatter
                        val pulse = max(0.0, sin(phaseMain)).toFloat()
                        val sharpPulse = pulse * pulse * pulse * pulse // sharp mechanical thump
                        val clatter = (rng.nextFloat() * 2f - 1f) * sharpPulse * 0.55f
                        val thump = sin(phaseSub).toFloat() * 0.65f + sin(phaseMain).toFloat() * 0.45f
                        val raw = (sharpPulse * 0.9f + thump * 0.55f + clatter) * (0.6f + 0.4f * smoothedLoad)
                        val sat = tanh((raw * 1.8).toDouble()).toFloat()
                        lpfState += (sat - lpfState) * lpfAlpha
                        lpfState * 0.9f
                    }

                    SynthMode.COMBUSTION -> {
                        val h1 = sin(phaseMain).toFloat() * h[0]
                        val h2 = sin(phaseMain * 2.0).toFloat() * h[1]
                        val h3 = sin(phaseMain * 3.0).toFloat() * h[2]
                        val h4 = sin(phaseMain * 4.0).toFloat() * h[3]
                        val h5 = sin(phaseMain * 5.0).toFloat() * h[4]

                        val subWave = sin(phaseSub).toFloat()
                        val lopeMod = 1f - activePreset.subRumbleAmount * 0.35f * (0.5f - 0.5f * subWave)
                        val subTone = subWave * activePreset.subRumbleAmount * 0.55f

                        val white = rng.nextFloat() * 2f - 1f
                        noiseLpf += (white - noiseLpf) * 0.14f
                        val exhaustAir = noiseLpf * activePreset.exhaustNoise * (0.35f + 0.65f * smoothedLoad)

                        val core = ((h1 + h2 + h3 + h4 + h5) * lopeMod + subTone + exhaustAir) * 0.48f
                        val saturated = tanh((core * drive).toDouble()).toFloat()

                        lpfState += (saturated - lpfState) * lpfAlpha
                        var out = lpfState

                        if (activePreset.hasTurbo && tGain > 0.01f) {
                            val turboSig = sin(phaseTurbo).toFloat() * boostPressure * 0.18f * tGain
                            out += turboSig
                        }

                        if (blowOffEnv > 0.002f) {
                            blowOffFlutterPhase += TWO_PI * 24.0 / SAMPLE_RATE
                            if (blowOffFlutterPhase > TWO_PI) blowOffFlutterPhase -= TWO_PI
                            val flutter = 0.55f + 0.45f * sin(blowOffFlutterPhase).toFloat()
                            val bNoise = (rng.nextFloat() * 2f - 1f) * 0.32f
                            out += bNoise * blowOffEnv * flutter
                            blowOffEnv *= 0.99978f
                        }

                        if (popCooldownSamples > 0) popCooldownSamples--
                        if (popEnv > 0.002f) {
                            val popNoise = (rng.nextFloat() * 2f - 1f) * 0.65f + sin(phaseSub * 1.5).toFloat() * 0.35f
                            out += popNoise * popEnv * 0.85f
                            popEnv *= 0.9986f
                        }

                        out
                    }
                }

                // Advance phases
                phaseMain += phaseIncMain
                if (phaseMain > TWO_PI) phaseMain -= TWO_PI
                phaseSub += phaseIncSub
                if (phaseSub > TWO_PI) phaseSub -= TWO_PI
                phaseTurbo += phaseIncTurbo
                if (phaseTurbo > TWO_PI) phaseTurbo -= TWO_PI
                phaseAux += phaseIncAux
                if (phaseAux > TWO_PI) phaseAux -= TWO_PI
                phaseLfo += phaseIncLfo
                if (phaseLfo > TWO_PI) phaseLfo -= TWO_PI

                val speakerFiltered = if (bassCut) {
                    val y = hpfAlpha * (hpfPrevOut + sample - hpfPrevIn)
                    hpfPrevIn = sample
                    hpfPrevOut = y
                    y
                } else {
                    sample
                }

                val finalSample = tanh((speakerFiltered * vol * smoothedMuteGain * 1.35f).toDouble()).toFloat()
                pcmBuffer[i] = (finalSample * 32760f).toInt().coerceIn(-32767, 32767).toShort()
            }

            track.write(pcmBuffer, 0, BLOCK_SIZE)
        }
    }
}
