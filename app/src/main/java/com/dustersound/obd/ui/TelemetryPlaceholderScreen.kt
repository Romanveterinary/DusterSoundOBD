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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dustersound.obd.AppController
import com.dustersound.obd.ui.theme.AccentOrange
import com.dustersound.obd.ui.theme.BorderSubtle
import com.dustersound.obd.ui.theme.SurfaceDark
import com.dustersound.obd.ui.theme.TextPrimary
import com.dustersound.obd.ui.theme.TextSecondary

@Composable
fun TelemetryPlaceholderScreen(modifier: Modifier = Modifier) {
    val telemetry by AppController.telemetry.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "ПРИБОРКА DUSTER • ЕТАП 2",
            color = AccentOrange,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Вкладка телеметрії авто",
            color = TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Black
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Після перевірки емулятора звуку тут з'являться швидкість, вольтаж, температура ОР, HUD-режим на лобове скло, замір 0–100 та G-метр.",
            color = TextSecondary,
            fontSize = 13.sp
        )

        Spacer(modifier = Modifier.height(20.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PreviewCard("ОБЕРТИ", "${telemetry.rpm} RPM", Modifier.weight(1f))
            PreviewCard("НАВАНТАЖЕННЯ", "${telemetry.engineLoadPct}%", Modifier.weight(1f))
            PreviewCard("ВОЛЬТАЖ", telemetry.voltage?.let { String.format("%.1f V", it) } ?: "-- V", Modifier.weight(1f))
        }
    }
}

@Composable
private fun PreviewCard(title: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = title, color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = value, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}
