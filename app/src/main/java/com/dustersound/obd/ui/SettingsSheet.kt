package com.dustersound.obd.ui

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dustersound.obd.AppController
import com.dustersound.obd.ui.theme.AccentOrange
import com.dustersound.obd.ui.theme.BorderSubtle
import com.dustersound.obd.ui.theme.StatusGreen
import com.dustersound.obd.ui.theme.StatusRed
import com.dustersound.obd.ui.theme.SurfaceDark
import com.dustersound.obd.ui.theme.SurfaceElevated
import com.dustersound.obd.ui.theme.TextPrimary
import com.dustersound.obd.ui.theme.TextSecondary
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    onDismiss: () -> Unit,
    onExitApp: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val settings by AppController.settings.collectAsState()
    val pairedDevices by AppController.pairedDevices.collectAsState()

    LaunchedEffect(Unit) {
        AppController.refreshPairedDevices()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceDark,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp)
        ) {
            Text(
                text = "Налаштування",
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                color = TextPrimary
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Bluetooth device picker
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionTitle("OBD-II АДАПТЕР (СПАРЕНІ BLUETOOTH)")
                IconButton(onClick = { AppController.refreshPairedDevices() }) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Оновити список",
                        tint = AccentOrange
                    )
                }
            }

            if (pairedDevices.isEmpty()) {
                Text(
                    text = "Спарених Bluetooth-пристроїв не знайдено. Увімкніть Bluetooth і спарте ELM327 у налаштуваннях Poco.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
            } else {
                pairedDevices.forEach { device ->
                    val isSelected = device.address == settings.selectedDeviceAddress
                    Surface(
                        color = if (isSelected) AccentOrange.copy(alpha = 0.16f) else SurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (isSelected) AccentOrange else BorderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .clickable {
                                AppController.connectObd(device)
                                onDismiss()
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bluetooth,
                                contentDescription = null,
                                tint = if (isSelected) AccentOrange else TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = device.name,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = device.address,
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            if (isSelected) {
                                Text(
                                    text = "ОБРАНО",
                                    color = AccentOrange,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = BorderSubtle)
            Spacer(modifier = Modifier.height(14.dp))

            // Duster 1.6 Calibration
            SectionTitle("КАЛІБРУВАННЯ DUSTER 1.6")

            SliderRow(
                title = "Холості оберти",
                valueLabel = "${settings.idleRpm} RPM",
                value = settings.idleRpm.toFloat(),
                range = 550f..1100f,
                onChange = {
                    AppController.updateSettings(settings.copy(idleRpm = (it / 50f).roundToInt() * 50))
                }
            )

            SliderRow(
                title = "Максимальні оберти (відсічка)",
                valueLabel = "${settings.maxRpm} RPM",
                value = settings.maxRpm.toFloat(),
                range = 4500f..7200f,
                onChange = {
                    AppController.updateSettings(settings.copy(maxRpm = (it / 100f).roundToInt() * 100))
                }
            )

            SliderRow(
                title = "Згладжування RPM (від сходинок OBD)",
                valueLabel = "${(settings.rpmSmoothing * 100).toInt()}%",
                value = settings.rpmSmoothing,
                range = 0.05f..0.55f,
                onChange = {
                    AppController.updateSettings(settings.copy(rpmSmoothing = it))
                }
            )

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = BorderSubtle)
            Spacer(modifier = Modifier.height(14.dp))

            // DSP Tuning
            SectionTitle("ТЮНІНГ ЗВУКУ (DSP)")

            SliderRow(
                title = "Турбіна та Blow-Off",
                valueLabel = "${(settings.turboGain * 100).toInt()}%",
                value = settings.turboGain,
                range = 0f..1f,
                onChange = {
                    AppController.updateSettings(settings.copy(turboGain = it))
                }
            )

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Відстріли на скиданні газу (Pops & Bangs)",
                color = TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(0 to "Вимк", 1 to "Помірно", 2 to "Агресивно").forEach { (lvl, label) ->
                    val active = settings.popsLevel == lvl
                    Surface(
                        color = if (active) AccentOrange.copy(alpha = 0.22f) else SurfaceElevated,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (active) AccentOrange else BorderSubtle),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { AppController.updateSettings(settings.copy(popsLevel = lvl)) }
                    ) {
                        Text(
                            text = label,
                            color = if (active) AccentOrange else TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            ToggleRow(
                title = "Фільтр під динамік Poco",
                subtitle = "Зрізає суб-бас (<75 Гц), щоб динамік не хрипів",
                checked = settings.speakerBassCut,
                onCheckedChange = { AppController.updateSettings(settings.copy(speakerBassCut = it)) }
            )

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = BorderSubtle)
            Spacer(modifier = Modifier.height(14.dp))

            // Speed, 6-speed 4x4 & LPG Guard
            SectionTitle("ШВИДКІСТЬ, КПП 6-СТ (4x4) ТА ГБО")

            SliderRow(
                title = "Підказка перемикання вгору (▲)",
                valueLabel = "${settings.shiftUpRpm} RPM",
                value = settings.shiftUpRpm.toFloat(),
                range = 2200f..4500f,
                onChange = {
                    AppController.updateSettings(settings.copy(shiftUpRpm = (it / 100f).roundToInt() * 100))
                }
            )

            SliderRow(
                title = "Корекція швидкості (під гуму)",
                valueLabel = "${if (settings.speedCorrectionPct > 0) "+" else ""}${settings.speedCorrectionPct}%",
                value = settings.speedCorrectionPct.toFloat(),
                range = -10f..10f,
                onChange = {
                    AppController.updateSettings(settings.copy(speedCorrectionPct = it.roundToInt()))
                }
            )

            ToggleRow(
                title = "ГБО-сторож (>4000 RPM)",
                subtitle = "Попередження захисту клапанів при високих обертах на газу",
                checked = settings.lpgGuardEnabled,
                onCheckedChange = { AppController.updateSettings(settings.copy(lpgGuardEnabled = it)) }
            )

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Блимання при перевищенні >110 км/год",
                color = TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(0 to "Одразу", 60 to "Через 1 хв", 300 to "Через 5 хв").forEach { (sec, label) ->
                    val active = settings.overSpeedBlinkDelaySec == sec
                    Surface(
                        color = if (active) AccentOrange.copy(alpha = 0.22f) else SurfaceElevated,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (active) AccentOrange else BorderSubtle),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { AppController.updateSettings(settings.copy(overSpeedBlinkDelaySec = sec)) }
                    ) {
                        Text(
                            text = label,
                            color = if (active) AccentOrange else TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = BorderSubtle)
            Spacer(modifier = Modifier.height(14.dp))

            // System & HyperOS
            SectionTitle("СИСТЕМА ТА POCO / HYPEROS")

            ToggleRow(
                title = "Турбо-відгук (тільки RPM на вкладці Звук)",
                subtitle = "Мінімальна затримка звуку — вимикає зайві PID-и на вкладці Звук",
                checked = settings.turboRpmOnly,
                onCheckedChange = { AppController.updateSettings(settings.copy(turboRpmOnly = it)) }
            )

            ToggleRow(
                title = "Читати навантаження двигуна (PID 0104)",
                subtitle = "Різніший звук під газом і накатом (трохи знижує Hz)",
                checked = settings.readEngineLoad,
                onCheckedChange = { AppController.updateSettings(settings.copy(readEngineLoad = it)) }
            )

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Фіксація орієнтації екрана (щоб не крутився на полиці)",
                color = TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(0 to "Авто", 1 to "Альбом ⟲", 2 to "Альбом ⟳", 3 to "Портрет").forEach { (mode, label) ->
                    val active = settings.orientationLock == mode
                    Surface(
                        color = if (active) AccentOrange.copy(alpha = 0.22f) else SurfaceElevated,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (active) AccentOrange else BorderSubtle),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { AppController.updateSettings(settings.copy(orientationLock = mode)) }
                    ) {
                        Text(
                            text = label,
                            color = if (active) AccentOrange else TextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))

            ToggleRow(
                title = "Не вимикати екран",
                subtitle = "Тримати дисплей активним під час їзди",
                checked = settings.keepScreenOn,
                onCheckedChange = { AppController.updateSettings(settings.copy(keepScreenOn = it)) }
            )

            ToggleRow(
                title = "Робота у фоні (поверх навігатора)",
                subtitle = "Foreground-сервіс, щоб HyperOS не глушила звук",
                checked = settings.backgroundMode,
                onCheckedChange = { AppController.updateSettings(settings.copy(backgroundMode = it)) }
            )

            ToggleRow(
                title = "Автовихід без OBD (10 хв)",
                subtitle = "Повне вимкнення додатку через 10 хв після втрати зв'язку (поза ТЕСТ)",
                checked = settings.autoExitNoObd,
                onCheckedChange = { AppController.updateSettings(settings.copy(autoExitNoObd = it)) }
            )

            Spacer(modifier = Modifier.height(8.dp))

            val powerManager = context.getSystemService(PowerManager::class.java)
            val isIgnoringBattery = powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true

            FilledTonalButton(
                onClick = {
                    try {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = if (isIgnoringBattery) StatusGreen.copy(alpha = 0.16f) else SurfaceElevated,
                    contentColor = if (isIgnoringBattery) StatusGreen else TextPrimary
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.BatteryChargingFull,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isIgnoringBattery) {
                        "Обмеження батареї HyperOS вимкнено"
                    } else {
                        "Вимкнути обмеження батареї HyperOS"
                    },
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            FilledTonalButton(
                onClick = onExitApp,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = StatusRed.copy(alpha = 0.2f),
                    contentColor = StatusRed
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.PowerSettingsNew,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "ВИЙТИ З ПРОГРАМИ",
                    fontWeight = FontWeight.Black,
                    fontSize = 13.sp
                )
            }

            Spacer(modifier = Modifier.height(26.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        color = AccentOrange,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.2.sp,
        modifier = Modifier.padding(bottom = 6.dp)
    )
}

@Composable
private fun SliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = title, color = TextPrimary, fontSize = 13.sp)
            Text(text = valueLabel, color = AccentOrange, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = AccentOrange,
                activeTrackColor = AccentOrange,
                inactiveTrackColor = BorderSubtle
            )
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(text = subtitle, color = TextSecondary, fontSize = 11.sp)
        }
        Spacer(modifier = Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
