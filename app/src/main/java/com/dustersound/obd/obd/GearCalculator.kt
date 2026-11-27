package com.dustersound.obd.obd

/**
 * Gear & shift-light calculator calibrated for Renault/Dacia Duster 2017 1.6 4x4
 * with 6-speed TL8 manual gearbox (very short 1st crawler gear).
 *
 * Typical RPM / km/h ratios on TL8 4x4 (215/65 R16):
 *   1st: ~172
 *   2nd: ~104
 *   3rd: ~69
 *   4th: ~49
 *   5th: ~38
 *   6th: ~30.5
 */
object GearCalculator {

    fun detectGear(rpm: Int, speedKmh: Int): Int {
        if (speedKmh < 3 || rpm < 450) return 0 // Neutral / stopped
        val ratio = rpm.toFloat() / speedKmh.toFloat()
        return when {
            ratio > 135f -> 1
            ratio > 84f -> 2
            ratio > 58f -> 3
            ratio > 43f -> 4
            ratio > 34f -> 5
            ratio > 20f -> 6
            else -> 0
        }
    }

    fun gearLabel(gear: Int): String = if (gear in 1..6) gear.toString() else "N"

    fun computeShiftAdvice(
        gear: Int,
        rpm: Int,
        engineLoadPct: Int,
        shiftUpRpm: Int
    ): ShiftAdvice {
        if (gear !in 1..6) return ShiftAdvice.NONE

        // Short 1st gear on 4x4 shifts up earlier (~2300 RPM)
        val effectiveUpRpm = if (gear == 1) {
            (shiftUpRpm - 550).coerceAtLeast(2100)
        } else {
            shiftUpRpm
        }

        if (gear < 6 && rpm >= effectiveUpRpm) {
            return ShiftAdvice.UP
        }

        // Downshift advice when lugging the 1.6 engine under high load
        if (gear >= 3 && rpm in 650..1450 && engineLoadPct >= 65) {
            return ShiftAdvice.DOWN
        }

        return ShiftAdvice.NONE
    }
}
