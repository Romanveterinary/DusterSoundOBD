package com.dustersound.obd.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dustersound.obd.AppController
import com.dustersound.obd.obd.DtcScanState
import com.dustersound.obd.ui.theme.AccentOrange
import com.dustersound.obd.ui.theme.BorderSubtle
import com.dustersound.obd.ui.theme.StatusGreen
import com.dustersound.obd.ui.theme.StatusRed
import com.dustersound.obd.ui.theme.StatusYellow
import com.dustersound.obd.ui.theme.SurfaceDark
import com.dustersound.obd.ui.theme.SurfaceElevated
import com.dustersound.obd.ui.theme.TextPrimary
import com.dustersound.obd.ui.theme.TextSecondary
import kotlin.math.abs

@Composable
fun DiagnosticsScreen(modifier: Modifier = Modifier) {
    val telemetry by AppController.telemetry.collectAsState()
    val dtcState by AppController.dtcState.collectAsState()
    var showClearConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "ДІАГНОСТИКА DUSTER 1.6 (OBD-II)",
            color = AccentOrange,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.4.sp
        )

        // 1. LPG Fuel Trim Block (STFT + LTFT via stock lambda sensor)
        LpgFuelTrimCard(
            stft = telemetry.stftPct,
            ltft = telemetry.ltftPct
        )

        // 2. Live Sensors Grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SensorTile(
                title = "ТЕМП. ДВИГУНА",
                value = telemetry.coolantTempC?.let { "$it °C" } ?: "-- °C",
                hint = when {
                    telemetry.coolantTempC == null -> "PID 0105"
                    telemetry.coolantTempC!! < 50 -> "Прогрів"
                    telemetry.coolantTempC!! <= 98 -> "Норма"
                    else -> "Перегрів!"
                },
                valueColor = when {
                    telemetry.coolantTempC == null -> TextPrimary
                    telemetry.coolantTempC!! < 50 -> Color(0xFF2979FF)
                    telemetry.coolantTempC!! <= 98 -> StatusGreen
                    else -> StatusRed
                },
                modifier = Modifier.weight(1f)
            )
            SensorTile(
                title = "ТЕМП. ВПУСКУ",
                value = telemetry.intakeTempC?.let { "$it °C" } ?: "-- °C",
                hint = "PID 010F",
                modifier = Modifier.weight(1f)
            )
            SensorTile(
                title = "БОРТМЕРЕЖА",
                value = telemetry.voltage?.let { String.format("%.1f V", it) } ?: "--.- V",
                hint = when {
                    telemetry.voltage == null -> "АКБ / Генер."
                    telemetry.voltage!! < 12.2f -> "Низька!"
                    telemetry.voltage!! <= 14.7f -> "Норма"
                    else -> "Перезаряд!"
                },
                valueColor = when {
                    telemetry.voltage == null -> TextPrimary
                    telemetry.voltage!! < 12.2f || telemetry.voltage!! > 14.7f -> StatusRed
                    else -> StatusGreen
                },
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SensorTile(
                title = "ТИСК MAP",
                value = telemetry.mapKpa?.let { "$it кПа" } ?: "-- кПа",
                hint = "ХХ: 28–36 кПа",
                modifier = Modifier.weight(1f)
            )
            SensorTile(
                title = "ДРОСЕЛЬ",
                value = telemetry.throttlePct?.let { "$it%" } ?: "--%",
                hint = "PID 0111",
                modifier = Modifier.weight(1f)
            )
            SensorTile(
                title = "НАВАНТАЖЕННЯ",
                value = "${telemetry.engineLoadPct}%",
                hint = "${telemetry.rpm} RPM",
                modifier = Modifier.weight(1f)
            )
        }

        // 3. Check Engine Scanner & Reset (Standard OBD-II Mode 03 / 04)
        Surface(
            color = SurfaceDark,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "CHECK ENGINE (ПОМИЛКИ ЕБУ)",
                    color = AccentOrange,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.1.sp
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { AppController.scanDtc() },
                        enabled = dtcState !is DtcScanState.Scanning && dtcState !is DtcScanState.Clearing,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentOrange,
                            contentColor = Color.Black
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("СКАНУВАТИ", fontWeight = FontWeight.Black, fontSize = 12.sp)
                    }

                    FilledTonalButton(
                        onClick = { showClearConfirm = true },
                        enabled = dtcState !is DtcScanState.Scanning && dtcState !is DtcScanState.Clearing,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = StatusRed.copy(alpha = 0.2f),
                            contentColor = StatusRed
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteForever,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("СКИНУТИ", fontWeight = FontWeight.Black, fontSize = 12.sp)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                when (val s = dtcState) {
                    DtcScanState.Idle -> {
                        Text(
                            text = "Натисніть «СКАНУВАТИ», щоб перевірити активні помилки двигуна (Mode 03).",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    DtcScanState.Scanning -> {
                        Text(
                            text = "Опитування ЕБУ...",
                            color = StatusYellow,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    DtcScanState.Clearing -> {
                        Text(
                            text = "Надсилання команди скидання (Mode 04)...",
                            color = StatusYellow,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    is DtcScanState.Error -> {
                        Text(
                            text = s.message,
                            color = StatusRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    is DtcScanState.Result -> {
                        if (s.message != null) {
                            Text(
                                text = s.message,
                                color = StatusGreen,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        s.codes.forEach { item ->
                            Spacer(modifier = Modifier.height(6.dp))
                            Surface(
                                color = SurfaceElevated,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, StatusRed.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Warning,
                                        contentDescription = null,
                                        tint = StatusRed,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            text = item.code,
                                            color = StatusRed,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 14.sp
                                        )
                                        Text(
                                            text = item.description,
                                            color = TextPrimary,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = SurfaceDark,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Скинути Check Engine?") },
            text = {
                Text("Буде надіслано стандартну команду OBD-II Mode 04 для очищення помилок ЕБУ двигуна. Продовжити?")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        AppController.clearDtc()
                    }
                ) {
                    Text("СКИНУТИ", color = StatusRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("СКАСУВАТИ", color = TextPrimary)
                }
            }
        )
    }
}

@Composable
private fun LpgFuelTrimCard(
    stft: Float?,
    ltft: Float?
) {
    val (statusText, statusColor) = when {
        ltft == null -> "Очікування OBD (PID 0106 / 0107)" to TextSecondary
        abs(ltft) <= 8f -> "СУМІШ ГБО: НОРМА" to StatusGreen
        ltft > 12f -> "БІДНА СУМІШ! Перевірте ГБО / підсмоктування" to StatusRed
        ltft > 8f -> "Злегка бідна суміш" to StatusYellow
        ltft < -12f -> "БАГАТА СУМІШ! Перевитрата газу" to StatusRed
        else -> "Злегка багата суміш" to StatusYellow
    }

    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, if (ltft != null && abs(ltft) > 12f) StatusRed else BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "КОНТРОЛЬ СУМІШІ ГБО (ЛЯМБДА)",
                    color = AccentOrange,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = statusText,
                color = statusColor,
                fontSize = 15.sp,
                fontWeight = FontWeight.Black
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TrimMiniBox(
                    label = "STFT (Миттєва)",
                    value = stft?.let { String.format("%+.1f%%", it) } ?: "--%",
                    modifier = Modifier.weight(1f)
                )
                TrimMiniBox(
                    label = "LTFT (Довгострокова)",
                    value = ltft?.let { String.format("%+.1f%%", it) } ?: "--%",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun TrimMiniBox(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        color = SurfaceElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = label, color = TextSecondary, fontSize = 10.sp)
            Text(text = value, color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Black)
        }
    }
}

@Composable
private fun SensorTile(
    title: String,
    value: String,
    hint: String,
    valueColor: Color = TextPrimary,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                color = TextSecondary,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                color = valueColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1
            )
            Text(
                text = hint,
                color = TextSecondary,
                fontSize = 10.sp,
                maxLines = 1
            )
        }
    }
}
