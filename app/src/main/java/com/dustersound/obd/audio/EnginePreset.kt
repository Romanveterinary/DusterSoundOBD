package com.dustersound.obd.audio

data class EnginePreset(
    val id: String,
    val name: String,
    val subtitle: String,
    val accentHex: Long,
    val cylinders: Float,
    val virtualIdleRpm: Float,
    val virtualRedlineRpm: Float,
    val harmonics: FloatArray, // Weights for 1x, 2x, 3x, 4x, 5x firing order
    val subRumbleAmount: Float, // Cross-plane / boxer uneven throb
    val subOrderRatio: Float,   // Ratio relative to firing freq (e.g. 0.5f or 0.25f)
    val grit: Float,            // Exhaust saturation / growl (0..3)
    val exhaustNoise: Float,    // Air / roar texture (0..1)
    val baseCutoffHz: Float,    // Low-pass filter base cutoff
    val hasTurbo: Boolean,
    val turboPitchScale: Float,
    val defaultPopsBias: Float, // 0..1 multiplier for pops & bangs
    val isEvMode: Boolean = false
)

object EnginePresets {
    val all: List<EnginePreset> = listOf(
        EnginePreset(
            id = "v8_muscle",
            name = "V8 Muscle",
            subtitle = "6.2L Cross-Plane • Басовий рик",
            accentHex = 0xFFFF5722,
            cylinders = 8f,
            virtualIdleRpm = 680f,
            virtualRedlineRpm = 6500f,
            harmonics = floatArrayOf(1.0f, 0.72f, 0.45f, 0.28f, 0.14f),
            subRumbleAmount = 0.65f,
            subOrderRatio = 0.25f,
            grit = 2.2f,
            exhaustNoise = 0.24f,
            baseCutoffHz = 420f,
            hasTurbo = false,
            turboPitchScale = 0f,
            defaultPopsBias = 0.7f
        ),
        EnginePreset(
            id = "v10_supercar",
            name = "V10 Supercar",
            subtitle = "5.2L Атмо • Високий крик",
            accentHex = 0xFFFFC107,
            cylinders = 10f,
            virtualIdleRpm = 900f,
            virtualRedlineRpm = 8700f,
            harmonics = floatArrayOf(0.85f, 1.0f, 0.78f, 0.55f, 0.32f),
            subRumbleAmount = 0.18f,
            subOrderRatio = 0.5f,
            grit = 1.9f,
            exhaustNoise = 0.20f,
            baseCutoffHz = 780f,
            hasTurbo = false,
            turboPitchScale = 0f,
            defaultPopsBias = 0.85f
        ),
        EnginePreset(
            id = "boxer_turbo",
            name = "Boxer Turbo",
            subtitle = "2.5L Subaru • Бу-бу-бу + Пшик",
            accentHex = 0xFF2979FF,
            cylinders = 4f,
            virtualIdleRpm = 780f,
            virtualRedlineRpm = 7000f,
            harmonics = floatArrayOf(0.95f, 0.65f, 0.35f, 0.22f, 0.12f),
            subRumbleAmount = 0.88f,
            subOrderRatio = 0.5f,
            grit = 1.75f,
            exhaustNoise = 0.26f,
            baseCutoffHz = 460f,
            hasTurbo = true,
            turboPitchScale = 1.0f,
            defaultPopsBias = 0.75f
        ),
        EnginePreset(
            id = "rally_r4",
            name = "Rally R4",
            subtitle = "2.0T WRC • Турбо + Відстріли",
            accentHex = 0xFF00E676,
            cylinders = 4f,
            virtualIdleRpm = 950f,
            virtualRedlineRpm = 7600f,
            harmonics = floatArrayOf(0.8f, 0.9f, 0.65f, 0.48f, 0.30f),
            subRumbleAmount = 0.30f,
            subOrderRatio = 0.5f,
            grit = 2.5f,
            exhaustNoise = 0.32f,
            baseCutoffHz = 620f,
            hasTurbo = true,
            turboPitchScale = 1.25f,
            defaultPopsBias = 1.0f
        ),
        EnginePreset(
            id = "sportbike_i4",
            name = "Sportbike I4",
            subtitle = "1000cc • 13 500 RPM",
            accentHex = 0xFFFF1744,
            cylinders = 4f,
            virtualIdleRpm = 1350f,
            virtualRedlineRpm = 13500f,
            harmonics = floatArrayOf(0.75f, 1.0f, 0.82f, 0.52f, 0.28f),
            subRumbleAmount = 0.10f,
            subOrderRatio = 0.5f,
            grit = 1.6f,
            exhaustNoise = 0.16f,
            baseCutoffHz = 1050f,
            hasTurbo = false,
            turboPitchScale = 0f,
            defaultPopsBias = 0.5f
        ),
        EnginePreset(
            id = "cyber_ev",
            name = "Cyber EV",
            subtitle = "Dual Motor • Турбінний інвертор",
            accentHex = 0xFF00E5FF,
            cylinders = 6f,
            virtualIdleRpm = 600f,
            virtualRedlineRpm = 12000f,
            harmonics = floatArrayOf(1.0f, 0.55f, 0.35f, 0.20f, 0.10f),
            subRumbleAmount = 0.05f,
            subOrderRatio = 0.5f,
            grit = 0.4f,
            exhaustNoise = 0.08f,
            baseCutoffHz = 1800f,
            hasTurbo = true,
            turboPitchScale = 1.4f,
            defaultPopsBias = 0f,
            isEvMode = true
        )
    )

    fun byId(id: String): EnginePreset = all.firstOrNull { it.id == id } ?: all.first()
}
