package com.dustersound.obd.ui

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dustersound.obd.AppController
import com.dustersound.obd.audio.EnginePreset
import com.dustersound.obd.audio.EnginePresets
import com.dustersound.obd.audio.PresetCategory
import com.dustersound.obd.obd.ObdConnectionState
import com.dustersound.obd.ui.components.TachometerGauge
import com.dustersound.obd.ui.theme.BorderSubtle
import com.dustersound.obd.ui.theme.StatusGreen
import com.dustersound.obd.ui.theme.StatusRed
import com.dustersound.obd.ui.theme.StatusYellow
import com.dustersound.obd.ui.theme.SurfaceDark
import com.dustersound.obd.ui.theme.SurfaceElevated
import com.dustersound.obd.ui.theme.TextPrimary
import com.dustersound.obd.ui.theme.TextSecondary

@Composable
fun SoundScreen(
    onOpenSettings: () -> Unit,
    onRequestObdConnect: () -> Unit,
    onExitApp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val config = LocalConfiguration.current
    val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE

    val telemetry by AppController.telemetry.collectAsState()
    val connectionState by AppController.connectionState.collectAsState()
    val activePreset by AppController.activePreset.collectAsState()
    val settings by AppController.settings.collectAsState()
    val isMuted by AppController.isMuted.collectAsState()
    val isTestMode by AppController.isTestMode.collectAsState()
    val simThrottle by AppController.simThrottle.collectAsState()

    val accentColor = Color(activePreset.accentHex)
    val virtualRpm = AppController.getVirtualRpm()
    var selectedCategory by rememberSaveable { mutableStateOf(activePreset.category) }
    val visiblePresets = EnginePresets.byCategory(selectedCategory)

    if (isLandscape) {
        Row(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Left cockpit column: Status + Tachometer + Telemetry chips
            Column(
                modifier = Modifier
                    .weight(0.46f)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                TopStatusBar(
                    connectionState = connectionState,
                    pollingHz = telemetry.pollingHz,
                    isTestMode = isTestMode,
                    onConnectToggle = {
                        if (connectionState is ObdConnectionState.Connected ||
                            connectionState is ObdConnectionState.Connecting ||
                            connectionState is ObdConnectionState.Initializing
                        ) {
                            AppController.disconnectObd()
                        } else {
                            onRequestObdConnect()
                        }
                    },
                    onOpenSettings = onOpenSettings,
                    onExitApp = onExitApp
                )

                TachometerGauge(
                    physicalRpm = telemetry.rpm,
                    virtualRpm = virtualRpm,
                    maxPhysicalRpm = settings.maxRpm,
                    virtualRedlineRpm = activePreset.virtualRedlineRpm.toInt(),
                    accentColor = accentColor,
                    presetName = activePreset.name,
                    compact = true,
                    modifier = Modifier.weight(1f)
                )

                TelemetryChipsRow(
                    loadPct = telemetry.engineLoadPct,
                    voltage = telemetry.voltage,
                    isTestMode = isTestMode,
                    onModeChange = { AppController.setTestMode(it) },
                    accentColor = accentColor
                )
            }

            // Right cockpit column: Car selector + Test pedal + Mute & Volume
            Column(
                modifier = Modifier
                    .weight(0.54f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                CategoryTabsRow(
                    selected = selectedCategory,
                    accentColor = accentColor,
                    onSelect = { selectedCategory = it }
                )

                PresetCarousel(
                    presets = visiblePresets,
                    activePreset = activePreset,
                    onSelect = { AppController.selectPreset(it) },
                    compact = true
                )

                if (isTestMode) {
                    TestThrottlePanel(
                        throttle = simThrottle,
                        accentColor = accentColor,
                        onThrottleChange = { AppController.setSimThrottle(it) },
                        onBlip = { AppController.triggerRevBlip() }
                    )
                }

                BottomAudioControls(
                    isMuted = isMuted,
                    volume = settings.volume,
                    accentColor = accentColor,
                    onToggleMute = { AppController.toggleMute() },
                    onVolumeChange = { AppController.updateSettings(settings.copy(volume = it)) }
                )
            }
        }
    } else {
        // Portrait layout
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            TopStatusBar(
                connectionState = connectionState,
                pollingHz = telemetry.pollingHz,
                isTestMode = isTestMode,
                onConnectToggle = {
                    if (connectionState is ObdConnectionState.Connected ||
                        connectionState is ObdConnectionState.Connecting ||
                        connectionState is ObdConnectionState.Initializing
                    ) {
                        AppController.disconnectObd()
                    } else {
                        onRequestObdConnect()
                    }
                },
                onOpenSettings = onOpenSettings,
                onExitApp = onExitApp
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                TachometerGauge(
                    physicalRpm = telemetry.rpm,
                    virtualRpm = virtualRpm,
                    maxPhysicalRpm = settings.maxRpm,
                    virtualRedlineRpm = activePreset.virtualRedlineRpm.toInt(),
                    accentColor = accentColor,
                    presetName = activePreset.name,
                    compact = false,
                    modifier = Modifier.fillMaxWidth(0.86f)
                )
            }

            TelemetryChipsRow(
                loadPct = telemetry.engineLoadPct,
                voltage = telemetry.voltage,
                isTestMode = isTestMode,
                onModeChange = { AppController.setTestMode(it) },
                accentColor = accentColor
            )

            Spacer(modifier = Modifier.height(10.dp))

            if (isTestMode) {
                TestThrottlePanel(
                    throttle = simThrottle,
                    accentColor = accentColor,
                    onThrottleChange = { AppController.setSimThrottle(it) },
                    onBlip = { AppController.triggerRevBlip() }
                )
                Spacer(modifier = Modifier.height(10.dp))
            }

            CategoryTabsRow(
                selected = selectedCategory,
                accentColor = accentColor,
                onSelect = { selectedCategory = it }
            )

            Spacer(modifier = Modifier.height(6.dp))

            PresetCarousel(
                presets = visiblePresets,
                activePreset = activePreset,
                onSelect = { AppController.selectPreset(it) },
                compact = false
            )

            Spacer(modifier = Modifier.height(10.dp))

            BottomAudioControls(
                isMuted = isMuted,
                volume = settings.volume,
                accentColor = accentColor,
                onToggleMute = { AppController.toggleMute() },
                onVolumeChange = { AppController.updateSettings(settings.copy(volume = it)) }
            )
        }
    }
}

@Composable
private fun TopStatusBar(
    connectionState: ObdConnectionState,
    pollingHz: Float,
    isTestMode: Boolean,
    onConnectToggle: () -> Unit,
    onOpenSettings: () -> Unit,
    onExitApp: () -> Unit
) {
    val (dotColor, statusText) = when (connectionState) {
        is ObdConnectionState.Connected -> StatusGreen to "OBD • ${pollingHz.toInt()} Hz"
        is ObdConnectionState.Connecting -> StatusYellow to "З'єднання..."
        is ObdConnectionState.Initializing -> StatusYellow to "ELM327 init..."
        is ObdConnectionState.Error -> StatusRed to connectionState.message
        ObdConnectionState.Disconnected ->
            (if (isTestMode) StatusYellow else TextSecondary) to
                (if (isTestMode) "ТЕСТ (Симулятор)" else "OBD відключено")
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Surface(
            color = SurfaceElevated,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier
                .weight(1f)
                .clickable { onConnectToggle() }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = if (connectionState is ObdConnectionState.Connected) {
                        Icons.Rounded.BluetoothConnected
                    } else {
                        Icons.Rounded.Bluetooth
                    },
                    contentDescription = null,
                    tint = TextPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = statusText,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        IconButton(
            onClick = onOpenSettings,
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(SurfaceElevated)
        ) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = "Налаштування",
                tint = TextPrimary
            )
        }

        Spacer(modifier = Modifier.width(6.dp))

        IconButton(
            onClick = onExitApp,
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(StatusRed.copy(alpha = 0.2f))
        ) {
            Icon(
                imageVector = Icons.Rounded.PowerSettingsNew,
                contentDescription = "Вийти з програми",
                tint = StatusRed
            )
        }
    }
}

@Composable
private fun TelemetryChipsRow(
    loadPct: Int,
    voltage: Float?,
    isTestMode: Boolean,
    onModeChange: (Boolean) -> Unit,
    accentColor: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MetricChip(
            label = "ГАЗ / НАВАНТ.",
            value = "$loadPct%",
            modifier = Modifier.weight(1f)
        )
        MetricChip(
            label = "БОРТМЕРЕЖА",
            value = voltage?.let { String.format("%.1f V", it) } ?: "--.- V",
            modifier = Modifier.weight(1f)
        )
        Surface(
            color = if (isTestMode) accentColor.copy(alpha = 0.2f) else SurfaceElevated,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, if (isTestMode) accentColor else BorderSubtle),
            modifier = Modifier
                .weight(1f)
                .clickable { onModeChange(!isTestMode) }
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "РЕЖИМ",
                    color = TextSecondary,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (isTestMode) "ТЕСТ" else "OBD-II",
                    color = if (isTestMode) accentColor else TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun MetricChip(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                color = TextSecondary,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                text = value,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun TestThrottlePanel(
    throttle: Float,
    accentColor: Color,
    onThrottleChange: (Float) -> Unit,
    onBlip: () -> Unit
) {
    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "ПЕДАЛЬ ГАЗУ (ТЕСТ): ${(throttle * 100).toInt()}%",
                    color = TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                Slider(
                    value = throttle,
                    onValueChange = onThrottleChange,
                    colors = SliderDefaults.colors(
                        thumbColor = accentColor,
                        activeTrackColor = accentColor,
                        inactiveTrackColor = BorderSubtle
                    )
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            FilledTonalButton(
                onClick = onBlip,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = accentColor.copy(alpha = 0.22f),
                    contentColor = accentColor
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("ГАЗ!", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun CategoryTabsRow(
    selected: PresetCategory,
    accentColor: Color,
    onSelect: (PresetCategory) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PresetCategory.entries.forEach { cat ->
            val active = cat == selected
            Surface(
                color = if (active) accentColor.copy(alpha = 0.2f) else SurfaceDark,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, if (active) accentColor else BorderSubtle),
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelect(cat) }
            ) {
                Box(
                    modifier = Modifier.padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = cat.label,
                        color = if (active) accentColor else TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetCarousel(
    presets: List<EnginePreset>,
    activePreset: EnginePreset,
    onSelect: (EnginePreset) -> Unit,
    compact: Boolean
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(presets, key = { it.id }) { preset ->
            val selected = preset.id == activePreset.id
            val cardAccent = Color(preset.accentHex)
            Card(
                onClick = { onSelect(preset) },
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) cardAccent.copy(alpha = 0.16f) else SurfaceDark
                ),
                border = BorderStroke(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) cardAccent else BorderSubtle
                ),
                modifier = Modifier.width(if (compact) 148.dp else 160.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = if (compact) 10.dp else 12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(cardAccent)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = preset.name,
                            color = TextPrimary,
                            fontSize = if (compact) 14.sp else 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = preset.subtitle,
                        color = TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomAudioControls(
    isMuted: Boolean,
    volume: Float,
    accentColor: Color,
    onToggleMute: () -> Unit,
    onVolumeChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Button(
            onClick = onToggleMute,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isMuted) SurfaceElevated else accentColor,
                contentColor = if (isMuted) TextPrimary else Color.Black
            ),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp)
        ) {
            Icon(
                imageVector = if (isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                contentDescription = null,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (isMuted) "MUTE" else "ЗВУК",
                fontWeight = FontWeight.Black,
                fontSize = 14.sp
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "ГУЧНІСТЬ: ${(volume * 100).toInt()}%",
                color = TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            Slider(
                value = volume,
                onValueChange = onVolumeChange,
                colors = SliderDefaults.colors(
                    thumbColor = TextPrimary,
                    activeTrackColor = accentColor,
                    inactiveTrackColor = BorderSubtle
                )
            )
        }
    }
}
