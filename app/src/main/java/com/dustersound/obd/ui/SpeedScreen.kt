package com.dustersound.obd.ui

import android.content.res.Configuration
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dustersound.obd.AppController
import com.dustersound.obd.data.WeatherInfo
import com.dustersound.obd.obd.ShiftAdvice
import com.dustersound.obd.ui.theme.AmoledBlack
import com.dustersound.obd.ui.theme.BorderSubtle
import com.dustersound.obd.ui.theme.StatusGreen
import com.dustersound.obd.ui.theme.StatusRed
import com.dustersound.obd.ui.theme.StatusYellow
import com.dustersound.obd.ui.theme.SurfaceDark
import com.dustersound.obd.ui.theme.TextPrimary
import com.dustersound.obd.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val SpeedGreen = Color(0xFF00E676)   // 0 - 60
private val SpeedBlue = Color(0xFF2979FF)    // 61 - 70
private val SpeedPurple = Color(0xFFD500F9)  // 71 - 90
private val SpeedYellow = Color(0xFFFFEA00)  // 91 - 110
private val SpeedRed = Color(0xFFFF1744)     // > 110
private val EcoCyan = Color(0xFF00E5FF)

@Composable
fun SpeedScreen(
    onHudModeChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val config = LocalConfiguration.current
    val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE

    val telemetry by AppController.telemetry.collectAsState()
    val settings by AppController.settings.collectAsState()
    val weather by AppController.weather.collectAsState()
    val isOverSpeedBlinking by AppController.isOverSpeedBlinking.collectAsState()

    var isHudMirror by rememberSaveable { mutableStateOf(false) }

    // Live clock HH:mm
    var currentTime by remember { mutableStateOf(formatNow()) }
    LaunchedEffect(Unit) {
        while (true) {
            currentTime = formatNow()
            delay(5000L)
        }
    }

    DisposableEffect(isHudMirror) {
        onHudModeChanged(isHudMirror)
        onDispose {
            onHudModeChanged(false)
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "alerts")
    val blinkAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 420),
            repeatMode = RepeatMode.Reverse
        ),
        label = "blinkAlpha"
    )

    val speedColorTarget = when {
        telemetry.speedKmh <= 60 -> SpeedGreen
        telemetry.speedKmh <= 70 -> SpeedBlue
        telemetry.speedKmh <= 90 -> SpeedPurple
        telemetry.speedKmh <= 110 -> SpeedYellow
        else -> SpeedRed
    }
    val speedColor by animateColorAsState(
        targetValue = speedColorTarget,
        animationSpec = tween(durationMillis = 180),
        label = "speedColor"
    )

    val lpgHighRpm = settings.lpgGuardEnabled && telemetry.rpm >= 4000
    val overheat = (telemetry.coolantTempC ?: 0) >= 103

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .then(
                if (isOverSpeedBlinking) {
                    Modifier.border(
                        width = 6.dp,
                        color = SpeedRed.copy(alpha = blinkAlpha),
                        shape = RoundedCornerShape(12.dp)
                    )
                } else {
                    Modifier
                }
            )
            .graphicsLayer {
                scaleY = if (isHudMirror) -1f else 1f
            }
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // TOP: LPG / Engine Load Eco Bar
            EcoLoadTopBar(
                loadPct = telemetry.engineLoadPct,
                rpm = telemetry.rpm,
                speedKmh = telemetry.speedKmh,
                lpgWarning = lpgHighRpm,
                blinkAlpha = blinkAlpha
            )

            // CENTER: Clock+Weather | Giant Speed | 6-speed Gear (Double-tap center = HUD)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                isHudMirror = !isHudMirror
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                if (isLandscape) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        ClockWeatherBadge(
                            timeText = currentTime,
                            weather = weather,
                            compact = false
                        )

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = telemetry.speedKmh.toString(),
                                color = speedColor,
                                fontSize = 185.sp,
                                fontWeight = FontWeight.Black,
                                lineHeight = 175.sp,
                                letterSpacing = (-6).sp,
                                modifier = Modifier.alpha(if (isOverSpeedBlinking) blinkAlpha else 1f)
                            )
                            if (isOverSpeedBlinking) {
                                Text(
                                    text = "ПЕРЕВИЩЕННЯ > 110 КМ/ГОД",
                                    color = SpeedRed,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 1.2.sp,
                                    modifier = Modifier.alpha(blinkAlpha)
                                )
                            } else if (isHudMirror) {
                                Text(
                                    text = "HUD ДЗЕРКАЛО (2× тап — назад)",
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        GearShiftBadge(
                            gear = telemetry.gear,
                            shiftAdvice = telemetry.shiftAdvice,
                            rpm = telemetry.rpm,
                            compact = false
                        )
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Text(
                            text = telemetry.speedKmh.toString(),
                            color = speedColor,
                            fontSize = 165.sp,
                            fontWeight = FontWeight.Black,
                            lineHeight = 158.sp,
                            letterSpacing = (-5).sp,
                            modifier = Modifier.alpha(if (isOverSpeedBlinking) blinkAlpha else 1f)
                        )

                        Text(
                            text = if (isOverSpeedBlinking) {
                                "ПЕРЕВИЩЕННЯ > 110 КМ/ГОД"
                            } else if (isHudMirror) {
                                "HUD ДЗЕРКАЛО (2× тап — назад)"
                            } else {
                                "км/год • 2× тап по центру = HUD"
                            },
                            color = if (isOverSpeedBlinking) SpeedRed else TextSecondary,
                            fontSize = if (isOverSpeedBlinking) 14.sp else 12.sp,
                            fontWeight = if (isOverSpeedBlinking) FontWeight.Black else FontWeight.Normal,
                            modifier = Modifier.alpha(if (isOverSpeedBlinking) blinkAlpha else 1f)
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ClockWeatherBadge(
                                timeText = currentTime,
                                weather = weather,
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                            GearShiftBadge(
                                gear = telemetry.gear,
                                shiftAdvice = telemetry.shiftAdvice,
                                rpm = telemetry.rpm,
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // BOTTOM: Duster Coolant Temperature Bar + Voltage + Orientation Lock
            CoolantTempBottomBar(
                tempC = telemetry.coolantTempC,
                voltage = telemetry.voltage,
                overheat = overheat,
                blinkAlpha = blinkAlpha,
                orientationLock = settings.orientationLock,
                onCycleOrientation = { AppController.cycleOrientationLock() }
            )
        }
    }
}

private fun formatNow(): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

@Composable
private fun ClockWeatherBadge(
    timeText: String,
    weather: WeatherInfo?,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val borderColor = if (weather?.isIceRisk == true) EcoCyan else BorderSubtle

    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(if (weather?.isIceRisk == true) 1.5.dp else 1.dp, borderColor),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = if (compact) 14.dp else 20.dp,
                vertical = if (compact) 10.dp else 14.dp
            ),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "ЧАС",
                color = TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Text(
                text = timeText,
                color = TextPrimary,
                fontSize = if (compact) 28.sp else 36.sp,
                fontWeight = FontWeight.Black
            )
            if (weather != null) {
                val sign = if (weather.tempC > 0) "+" else ""
                val text = if (weather.isIceRisk) {
                    "❄ $sign${weather.tempC}°C Ожеледиця"
                } else {
                    "$sign${weather.tempC}°C ${weather.description}"
                }
                Text(
                    text = text.trim(),
                    color = if (weather.isIceRisk) EcoCyan else TextSecondary,
                    fontSize = if (compact) 11.sp else 12.sp,
                    fontWeight = if (weather.isIceRisk) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun EcoLoadTopBar(
    loadPct: Int,
    rpm: Int,
    speedKmh: Int,
    lpgWarning: Boolean,
    blinkAlpha: Float
) {
    val isCoasting = speedKmh >= 15 && rpm >= 1300 && loadPct <= 12
    val (barColor, statusLabel) = when {
        lpgWarning -> SpeedRed to "ГБО >4000 RPM!"
        isCoasting -> EcoCyan to "НАКАТ • 0"
        loadPct <= 55 && rpm < 3100 -> SpeedGreen to "ЕКО ГБО"
        loadPct <= 78 -> SpeedYellow to "РОЗГІН"
        else -> SpeedRed to "ВИСОКА ВИТРАТА"
    }
    val fraction = (loadPct / 100f).coerceIn(0.04f, 1f)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "ЕКО / ГАЗ: $statusLabel",
                color = barColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.8.sp,
                modifier = Modifier.alpha(if (lpgWarning) blinkAlpha else 1f)
            )
            Text(
                text = "Навантаження $loadPct% • $rpm RPM",
                color = TextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(modifier = Modifier.height(5.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(SurfaceDark)
                .border(1.dp, BorderSubtle, RoundedCornerShape(6.dp))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .background(barColor)
            )
        }
    }
}

@Composable
private fun GearShiftBadge(
    gear: String,
    shiftAdvice: ShiftAdvice,
    rpm: Int,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val borderColor = when (shiftAdvice) {
        ShiftAdvice.UP -> StatusGreen
        ShiftAdvice.DOWN -> StatusYellow
        ShiftAdvice.NONE -> BorderSubtle
    }

    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(if (shiftAdvice != ShiftAdvice.NONE) 2.dp else 1.dp, borderColor),
        modifier = modifier
    ) {
        if (compact) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "ПЕРЕДАЧА",
                    color = TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = gear,
                        color = TextPrimary,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Black
                    )
                    when (shiftAdvice) {
                        ShiftAdvice.UP -> Text(
                            text = "▲ ВГОРУ",
                            color = StatusGreen,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Black
                        )
                        ShiftAdvice.DOWN -> Text(
                            text = "▼ ВНИЗ",
                            color = StatusYellow,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Black
                        )
                        ShiftAdvice.NONE -> Text(
                            text = "$rpm",
                            color = TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Text(
                    text = if (shiftAdvice == ShiftAdvice.NONE) "об/хв" else "$rpm об/хв",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
        } else {
            Column(
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "ПЕРЕДАЧА",
                    color = TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                if (shiftAdvice == ShiftAdvice.UP) {
                    Text(
                        text = "▲",
                        color = StatusGreen,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Black
                    )
                }
                Text(
                    text = gear,
                    color = TextPrimary,
                    fontSize = 52.sp,
                    fontWeight = FontWeight.Black
                )
                if (shiftAdvice == ShiftAdvice.DOWN) {
                    Text(
                        text = "▼",
                        color = StatusYellow,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Black
                    )
                } else {
                    Text(
                        text = "$rpm RPM",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun CoolantTempBottomBar(
    tempC: Int?,
    voltage: Float?,
    overheat: Boolean,
    blinkAlpha: Float,
    orientationLock: Int,
    onCycleOrientation: () -> Unit
) {
    val (barColor, label) = when {
        tempC == null -> TextSecondary to "ОЧІКУВАННЯ OBD"
        tempC < 45 -> SpeedBlue to "ХОЛОДНИЙ (ПРОГРІВ)"
        tempC < 75 -> EcoCyan to "ГБО ГОТОВО"
        tempC <= 97 -> SpeedGreen to "НОРМА"
        tempC <= 102 -> SpeedYellow to "ГАРЯЧЕ"
        else -> StatusRed to "ПЕРЕГРІВ!"
    }

    val orientLabel = when (orientationLock) {
        1 -> "⟲ ФІКС"
        2 -> "⟳ ФІКС"
        3 -> "▯ ФІКС"
        else -> "↻ АВТО"
    }

    val fraction = if (tempC == null) {
        0f
    } else {
        ((tempC - 30f) / 80f).coerceIn(0.06f, 1f)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(SurfaceDark)
                .border(1.dp, BorderSubtle, RoundedCornerShape(6.dp))
        ) {
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(6.dp))
                        .background(barColor)
                        .alpha(if (overheat) blinkAlpha else 1f)
                )
            }
        }
        Spacer(modifier = Modifier.height(5.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "ДВИГУН: ${tempC?.let { "$it°C" } ?: "--°C"} • $label",
                color = barColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.alpha(if (overheat) blinkAlpha else 1f)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = voltage?.let { String.format("%.1f V", it) } ?: "--.- V",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Surface(
                    color = if (orientationLock != 0) StatusYellow.copy(alpha = 0.2f) else SurfaceDark,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, if (orientationLock != 0) StatusYellow else BorderSubtle),
                    modifier = Modifier.pointerInput(Unit) {
                        detectTapGestures(onTap = { onCycleOrientation() })
                    }
                ) {
                    Text(
                        text = orientLabel,
                        color = if (orientationLock != 0) StatusYellow else TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}
