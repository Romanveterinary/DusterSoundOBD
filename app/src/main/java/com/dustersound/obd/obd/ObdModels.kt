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

data class DtcItem(
    val code: String,
    val description: String
)

sealed class DtcScanState {
    data object Idle : DtcScanState()
    data object Scanning : DtcScanState()
    data object Clearing : DtcScanState()
    data class Result(val codes: List<DtcItem>, val message: String? = null) : DtcScanState()
    data class Error(val message: String) : DtcScanState()
}

data class ObdTelemetry(
    val rpm: Int = 0,
    val speedKmh: Int = 0,
    val engineLoadPct: Int = 20,
    val coolantTempC: Int? = null,
    val intakeTempC: Int? = null,
    val mapKpa: Int? = null,
    val throttlePct: Int? = null,
    val stftPct: Float? = null, // Short-term fuel trim (0106)
    val ltftPct: Float? = null, // Long-term fuel trim (0107)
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
