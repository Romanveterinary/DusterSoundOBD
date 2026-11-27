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
 * Ultra-low-latency 48kHz PCM procedural synthesizer (256-sample blocks ≈ 5.3ms).
 * Supports V8 Muscle, Tractor MTZ, Steam Train, Cartoon Car, Helicopter, UFO + themed horns.
 */
class EngineDspSynthesizer {
    companion object {
        private const val SAMPLE_RATE = 48000
        private const val TWO_PI = 2.0 * PI
        private const val BLOCK_SIZE = 256 // ~5.3ms per block for minimal latency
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
    var rpmSmoothing: Float = 0.10f // 0.05 (instant) .. 0.5 (smooth)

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
    private var hornTriggerPending = false

    @Volatile
    var currentVirtualRpm: Float = 680f
        private set

    fun triggerHorn() {
        hornTriggerPending = true
    }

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
        var prevTargetPhysRpm = idleRpmCalibration
        var smoothedLoad = 0.2f
        var smoothedMuteGain = if (isMuted) 0f else 1f

        var phaseMain = 0.0
        var phaseSub = 0.0
        var phaseTurbo = 0.0
        var phaseAux = 0.0
        var phaseLfo = 0.0

        // Horn synthesis state
        var hornSamplesLeft = 0
        var hornTotalSamples = 1
        var hornPhase1 = 0.0
        var hornPhase2 = 0.0
        var hornPhase3 = 0.0

        var steamReleaseEnv = 0f
        var popEnv = 0f
        var popCooldownSamples = 0

        // Filter states
        var lpfState = 0f
        var noiseLpf = 0f
        var noiseLpf2 = 0f
        var hpfPrevIn = 0f
        var hpfPrevOut = 0f
        val hpfAlpha = 0.9903f // ~75 Hz HPF for Poco speaker

        while (isRunning.get()) {
            val activePreset = preset
            val rawTarget = max(0f, targetPhysicalRpm)
            val loadTarget = targetLoad.coerceIn(0f, 1f)
            val vol = masterVolume.coerceIn(0f, 1f)
            val muteTarget = if (isMuted || rawTarget < 120f) 0f else 1f
            val bassCut = speakerBassCut
            val tGain = turboGain.coerceIn(0f, 1f)
            val pLevel = popsLevel

            if (hornTriggerPending) {
                hornTriggerPending = false
                hornTotalSamples = when (activePreset.synthMode) {
                    SynthMode.STEAM_TRAIN -> (SAMPLE_RATE * 1.15f).toInt()
                    SynthMode.CARTOON_CAR -> (SAMPLE_RATE * 0.55f).toInt()
                    SynthMode.UFO -> (SAMPLE_RATE * 0.45f).toInt()
                    else -> (SAMPLE_RATE * 0.55f).toInt()
                }
                hornSamplesLeft = hornTotalSamples
            }

            // Gentle predictive lookahead on rev-up to compensate OBD polling lag
            val targetDelta = rawTarget - prevTargetPhysRpm
            prevTargetPhysRpm = rawTarget
            val predictedTarget = if (targetDelta > 20f) {
                (rawTarget + targetDelta * 0.35f).coerceAtMost(maxRpmCalibration * 1.05f)
            } else {
                rawTarget
            }

            // Snappier smoothing for 256-sample blocks (~5.3ms)
            val smoothFactor = (1f - rpmSmoothing.coerceIn(0.02f, 0.55f)).coerceIn(0.25f, 0.98f)
            val prevPhysRpm = smoothedPhysRpm
            val stepRate = if (predictedTarget > smoothedPhysRpm) smoothFactor * 0.55f else smoothFactor * 0.34f
            smoothedPhysRpm += (predictedTarget - smoothedPhysRpm) * stepRate
            smoothedLoad += (loadTarget - smoothedLoad) * 0.22f

            val rpmDeltaPerSec = (smoothedPhysRpm - prevPhysRpm) / (BLOCK_SIZE.toFloat() / SAMPLE_RATE)

            val idleCal = max(400f, idleRpmCalibration)
            val maxCal = max(idleCal + 1500f, maxRpmCalibration)
            val normRpm = ((smoothedPhysRpm - idleCal) / (maxCal - idleCal)).coerceIn(-0.15f, 1.15f)
            val normClamped = normRpm.coerceIn(0f, 1f)
            val virtualRpm = (activePreset.virtualIdleRpm +
                normRpm * (activePreset.virtualRedlineRpm - activePreset.virtualIdleRpm))
                .coerceIn(300f, activePreset.virtualRedlineRpm * 1.08f)
            currentVirtualRpm = virtualRpm

            // Steam release hiss on lift-off
            if (activePreset.synthMode == SynthMode.STEAM_TRAIN && rpmDeltaPerSec < -650f && steamReleaseEnv < 0.2f) {
                steamReleaseEnv = 0.85f
            }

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

            val firingFreq = (virtualRpm / 60.0) * (activePreset.cylinders / 2.0)
            val subFreq = firingFreq * activePreset.subOrderRatio
            val turboFreq = 1500.0 + normClamped * 3200.0

            val phaseIncMain = when (activePreset.synthMode) {
                SynthMode.STEAM_TRAIN -> TWO_PI * (1.8 + normClamped * 11.5) / SAMPLE_RATE // chuff rate
                SynthMode.HELICOPTER -> TWO_PI * (5.5 + normClamped * 14.0) / SAMPLE_RATE  // rotor chop rate
                SynthMode.CARTOON_CAR -> TWO_PI * (18.0 + normClamped * 75.0) / SAMPLE_RATE
                else -> TWO_PI * firingFreq / SAMPLE_RATE
            }
            val phaseIncSub = when (activePreset.synthMode) {
                SynthMode.STEAM_TRAIN -> TWO_PI * (48.0 + normClamped * 35.0) / SAMPLE_RATE
                SynthMode.HELICOPTER -> TWO_PI * (52.0 + normClamped * 30.0) / SAMPLE_RATE
                else -> TWO_PI * subFreq / SAMPLE_RATE
            }
            val phaseIncTurbo = TWO_PI * turboFreq / SAMPLE_RATE
            val phaseIncAux = when (activePreset.synthMode) {
                SynthMode.UFO -> TWO_PI * (240.0 + normClamped * 680.0) / SAMPLE_RATE
                SynthMode.CARTOON_CAR -> TWO_PI * (140.0 + normClamped * 320.0) / SAMPLE_RATE
                else -> TWO_PI * (firingFreq * 1.5) / SAMPLE_RATE
            }
            val phaseIncLfo = when (activePreset.synthMode) {
                SynthMode.UFO -> TWO_PI * (3.5 + normClamped * 14.0) / SAMPLE_RATE
                SynthMode.CARTOON_CAR -> TWO_PI * (9.0 + normClamped * 18.0) / SAMPLE_RATE
                else -> TWO_PI * (3.0 + normClamped * 8.0) / SAMPLE_RATE
            }

            val cutoffHz = (activePreset.baseCutoffHz +
                normClamped * 1800f +
                smoothedLoad * 1100f).coerceIn(220f, 4500f)
            val lpfAlpha = (1.0 - exp(-TWO_PI * cutoffHz / SAMPLE_RATE)).toFloat()

            val h = activePreset.harmonics
            val drive = 1f + activePreset.grit * (0.35f + 0.65f * smoothedLoad)

            for (i in 0 until BLOCK_SIZE) {
                smoothedMuteGain += (muteTarget - smoothedMuteGain) * 0.005f

                var sample = when (activePreset.synthMode) {
                    SynthMode.STEAM_TRAIN -> {
                        // Rhythmic 4-chuff steam puffs ("чух-чух-чух-чух") + piston thump + boiler hiss
                        val rawPulse = max(0.0, sin(phaseMain)).toFloat()
                        val chuffEnv = rawPulse * rawPulse * rawPulse // crisp puff
                        val white = rng.nextFloat() * 2f - 1f
                        noiseLpf += (white - noiseLpf) * 0.22f
                        noiseLpf2 += (noiseLpf - noiseLpf2) * 0.35f
                        val steamBand = noiseLpf - noiseLpf2 * 0.45f

                        val chuffSteam = steamBand * chuffEnv * (0.85f + 0.5f * smoothedLoad)
                        val pistonThump = sin(phaseSub).toFloat() * chuffEnv * 0.42f
                        val boilerHiss = steamBand * 0.11f

                        var out = chuffSteam + pistonThump + boilerHiss
                        if (steamReleaseEnv > 0.003f) {
                            out += steamBand * steamReleaseEnv * 0.7f
                            steamReleaseEnv *= 0.99992f
                        }
                        tanh((out * 1.45).toDouble()).toFloat() * 0.85f
                    }

                    SynthMode.CARTOON_CAR -> {
                        // Playful kids' cartoon car putt-putt ("бррр-пук-пук")
                        val bounce = 0.55f + 0.45f * sin(phaseLfo).toFloat()
                        val putt = max(0.0, sin(phaseMain)).toFloat()
                        val puttSharp = putt * putt
                        val cartoonTone = sin(phaseAux + sin(phaseMain) * 1.1).toFloat() * 0.55f
                        val bubblySub = sin(phaseMain * 2.0).toFloat() * puttSharp * 0.55f
                        val raw = (cartoonTone * bounce + bubblySub) * (0.65f + 0.35f * smoothedLoad)
                        lpfState += (raw - lpfState) * lpfAlpha
                        tanh((lpfState * 1.5).toDouble()).toFloat() * 0.82f
                    }

                    SynthMode.HELICOPTER -> {
                        // Heavy rotor blade chopping ("туп-туп-туп") + jet turbine whine
                        val blade = max(0.0, sin(phaseMain)).toFloat()
                        val bladeChop = blade * blade * blade * blade * blade // sharp blade slap
                        val white = rng.nextFloat() * 2f - 1f
                        noiseLpf += (white - noiseLpf) * 0.16f
                        val rotorWhoosh = noiseLpf * (0.18f + 0.95f * bladeChop)
                        val rotorThump = sin(phaseSub).toFloat() * bladeChop * 0.72f
                        val turbineWhine = sin(phaseTurbo).toFloat() * (0.08f + 0.16f * normClamped) * tGain
                        val raw = (rotorWhoosh + rotorThump) * (0.65f + 0.35f * smoothedLoad) + turbineWhine
                        lpfState += (raw - lpfState) * lpfAlpha
                        tanh((lpfState * 1.65).toDouble()).toFloat() * 0.88f
                    }

                    SynthMode.UFO -> {
                        val lfo = sin(phaseLfo).toFloat()
                        val fmCarrier = sin(phaseAux + lfo * (2.2 + normClamped * 3.0)).toFloat()
                        val subHum = sin(phaseAux * 0.5).toFloat() * 0.42f
                        val shimmer = sin(phaseAux * 2.01 + lfo * 1.4).toFloat() * 0.25f
                        val raw = (fmCarrier * 0.62f + subHum + shimmer) * (0.65f + 0.35f * smoothedLoad)
                        lpfState += (raw - lpfState) * lpfAlpha
                        lpfState * 0.85f
                    }

                    SynthMode.TRACTOR -> {
                        val pulse = max(0.0, sin(phaseMain)).toFloat()
                        val sharpPulse = pulse * pulse * pulse * pulse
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

                        if (popCooldownSamples > 0) popCooldownSamples--
                        if (popEnv > 0.002f) {
                            val popNoise = (rng.nextFloat() * 2f - 1f) * 0.65f + sin(phaseSub * 1.5).toFloat() * 0.35f
                            out += popNoise * popEnv * 0.85f
                            popEnv *= 0.9986f
                        }

                        out
                    }
                }

                // Mix themed Horn / SFX if triggered
                if (hornSamplesLeft > 0) {
                    val progress = 1f - (hornSamplesLeft.toFloat() / hornTotalSamples.toFloat())
                    val hornSig = when (activePreset.synthMode) {
                        SynthMode.STEAM_TRAIN -> {
                            // Classic 3-tone locomotive steam whistle ("ТУ-ТУ!")
                            val env = if (progress < 0.08f) progress / 0.08f
                            else if (progress > 0.82f) (1f - progress) / 0.18f
                            else 1f
                            hornPhase1 += TWO_PI * 311.1 / SAMPLE_RATE
                            hornPhase2 += TWO_PI * 392.0 / SAMPLE_RATE
                            hornPhase3 += TWO_PI * 466.2 / SAMPLE_RATE
                            val chord = (sin(hornPhase1) + sin(hornPhase2) * 0.85 + sin(hornPhase3) * 0.7).toFloat()
                            (chord * 0.28f + (rng.nextFloat() * 2f - 1f) * 0.05f) * env
                        }
                        SynthMode.CARTOON_CAR -> {
                            // Double "БІП-БІП!"
                            val inBeep = (progress < 0.34f) || (progress in 0.48f..0.86f)
                            if (inBeep) {
                                hornPhase1 += TWO_PI * 587.3 / SAMPLE_RATE
                                hornPhase2 += TWO_PI * 740.0 / SAMPLE_RATE
                                tanh(((sin(hornPhase1) + sin(hornPhase2)) * 0.65).toDouble()).toFloat() * 0.45f
                            } else 0f
                        }
                        SynthMode.UFO -> {
                            // Sci-fi downward laser zap
                            val f = 1800.0 - progress * 1550.0
                            hornPhase1 += TWO_PI * f / SAMPLE_RATE
                            sin(hornPhase1).toFloat() * (1f - progress * 0.5f) * 0.5f
                        }
                        SynthMode.TRACTOR -> {
                            // Deep tractor horn
                            val env = if (progress > 0.85f) (1f - progress) / 0.15f else 1f
                            hornPhase1 += TWO_PI * 255.0 / SAMPLE_RATE
                            hornPhase2 += TWO_PI * 318.0 / SAMPLE_RATE
                            tanh(((sin(hornPhase1) + sin(hornPhase2)) * 1.1).toDouble()).toFloat() * 0.45f * env
                        }
                        else -> {
                            // Classic dual-tone car horn
                            val env = if (progress > 0.85f) (1f - progress) / 0.15f else 1f
                            hornPhase1 += TWO_PI * 415.0 / SAMPLE_RATE
                            hornPhase2 += TWO_PI * 523.0 / SAMPLE_RATE
                            tanh(((sin(hornPhase1) + sin(hornPhase2)) * 0.9).toDouble()).toFloat() * 0.42f * env
                        }
                    }
                    sample += hornSig
                    hornSamplesLeft--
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
