package com.dustersound.obd.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dustersound.obd.ui.theme.BorderSubtle
import com.dustersound.obd.ui.theme.StatusRed
import com.dustersound.obd.ui.theme.TextPrimary
import com.dustersound.obd.ui.theme.TextSecondary
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun TachometerGauge(
    physicalRpm: Int,
    virtualRpm: Int,
    maxPhysicalRpm: Int,
    virtualRedlineRpm: Int,
    accentColor: Color,
    presetName: String,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val targetFraction = (physicalRpm.toFloat() / maxPhysicalRpm.coerceAtLeast(1000)).coerceIn(0f, 1.05f)
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = tween(durationMillis = 70),
        label = "rpmGauge"
    )

    Box(
        modifier = modifier.aspectRatio(1.15f),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(if (compact) 10.dp else 16.dp)
        ) {
            val strokeWidth = if (compact) 16.dp.toPx() else 22.dp.toPx()
            val diameter = size.minDimension - strokeWidth
            val topLeft = Offset(
                (size.width - diameter) / 2f,
                (size.height - diameter) / 2f + strokeWidth * 0.35f
            )
            val arcSize = Size(diameter, diameter)

            val startAngle = 140f
            val totalSweep = 260f
            val redlineStartFraction = 0.84f

            // Background track
            drawArc(
                color = BorderSubtle,
                startAngle = startAngle,
                sweepAngle = totalSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )

            // Redline zone indicator
            drawArc(
                color = StatusRed.copy(alpha = 0.35f),
                startAngle = startAngle + totalSweep * redlineStartFraction,
                sweepAngle = totalSweep * (1f - redlineStartFraction),
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )

            // Active RPM arc
            val activeSweep = (animatedFraction.coerceIn(0f, 1f)) * totalSweep
            val activeColor = if (animatedFraction >= redlineStartFraction) StatusRed else accentColor
            if (activeSweep > 1f) {
                drawArc(
                    color = activeColor.copy(alpha = 0.25f),
                    startAngle = startAngle,
                    sweepAngle = activeSweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth * 1.45f, cap = StrokeCap.Round)
                )
                drawArc(
                    color = activeColor,
                    startAngle = startAngle,
                    sweepAngle = activeSweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )
            }

            // Tick marks around the inner edge
            val center = Offset(topLeft.x + diameter / 2f, topLeft.y + diameter / 2f)
            val outerR = diameter / 2f - strokeWidth * 0.72f
            val innerR = outerR - (if (compact) 8.dp.toPx() else 12.dp.toPx())
            val tickCount = 12
            for (i in 0..tickCount) {
                val frac = i.toFloat() / tickCount
                val angleDeg = startAngle + frac * totalSweep
                val rad = angleDeg * PI / 180.0
                val p1 = Offset(
                    center.x + (innerR * cos(rad)).toFloat(),
                    center.y + (innerR * sin(rad)).toFloat()
                )
                val p2 = Offset(
                    center.x + (outerR * cos(rad)).toFloat(),
                    center.y + (outerR * sin(rad)).toFloat()
                )
                drawLine(
                    color = if (frac >= redlineStartFraction) StatusRed else TextSecondary.copy(alpha = 0.5f),
                    start = p1,
                    end = p2,
                    strokeWidth = if (i % 2 == 0) 2.5.dp.toPx() else 1.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = presetName.uppercase(),
                color = accentColor,
                fontSize = if (compact) 11.sp else 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.4.sp
            )
            Text(
                text = virtualRpm.toString(),
                color = TextPrimary,
                fontSize = if (compact) 40.sp else 54.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = (-1).sp
            )
            Text(
                text = "RPM (Duster: $physicalRpm / ${virtualRedlineRpm} max)",
                color = TextSecondary,
                fontSize = if (compact) 10.sp else 12.sp
            )
        }
    }
}
