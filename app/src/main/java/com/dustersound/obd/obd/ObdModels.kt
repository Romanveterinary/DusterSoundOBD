package com.dustersound.obd.obd

sealed class ObdConnectionState {
    data object Disconnected : ObdConnectionState()
    data class Connecting(val deviceName: String) : ObdConnectionState()
    data class Initializing(val deviceName: String) : ObdConnectionState()
    data class Connected(val deviceName: String) : ObdConnectionState()
    data class Error(val message: String) : ObdConnectionState()
}

enum class ShiftAdvice {
    NONE,
    UP,
    DOWN
}

data class ObdTelemetry(
    val rpm: Int = 0,
    val speedKmh: Int = 0,
    val engineLoadPct: Int = 20,
    val coolantTempC: Int? = null,
    val voltage: Float? = null,
    val pollingHz: Float = 0f,
    val gear: String = "N",
    val shiftAdvice: ShiftAdvice = ShiftAdvice.NONE,
    val isSimulated: Boolean = false
)

data class PairedBtDevice(
    val name: String,
    val address: String
)
