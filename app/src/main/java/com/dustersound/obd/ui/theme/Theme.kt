package com.dustersound.obd.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val AmoledBlack = Color(0xFF000000)
val SurfaceDark = Color(0xFF101217)
val SurfaceElevated = Color(0xFF1A1D24)
val BorderSubtle = Color(0xFF282D38)
val TextPrimary = Color(0xFFF5F7FA)
val TextSecondary = Color(0xFF949CA9)
val AccentOrange = Color(0xFFFF5722)
val StatusGreen = Color(0xFF00E676)
val StatusYellow = Color(0xFFFFC107)
val StatusRed = Color(0xFFFF1744)

private val DarkColors = darkColorScheme(
    primary = AccentOrange,
    onPrimary = Color.Black,
    secondary = Color(0xFF2979FF),
    background = AmoledBlack,
    surface = SurfaceDark,
    surfaceVariant = SurfaceElevated,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    onSurfaceVariant = TextSecondary,
    outline = BorderSubtle
)

@Composable
fun DusterSoundTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}
