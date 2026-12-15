package id.imki.app.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import id.imki.app.FaceView
import id.imki.app.Imki

val ImkiPurple = Color(0xFF7B5CFF)
val ImkiPurpleLight = Color(0xFFA996FF)
val ImkiPink = Color(0xFFC04BFF)
val ImkiCyan = Color(0xFF2FD3FF)
val ImkiBg = Color(0xFF0B0B1A)
val ImkiSurface = Color(0xFF16152C)
val ImkiSurface2 = Color(0xFF201E3D)

val ImkiGradient = Brush.linearGradient(listOf(ImkiPurple, ImkiPink, ImkiCyan))
val BgGradient = Brush.verticalGradient(listOf(Color(0xFF14112E), ImkiBg, Color(0xFF07131F)))

private val scheme = darkColorScheme(
    primary = ImkiPurpleLight,
    primaryContainer = ImkiPurple,
    onPrimaryContainer = Color.White,
    secondaryContainer = Color(0xFF3A3470),
    onSecondaryContainer = Color.White,
    onSecondary = Color(0xFF00222C),
    onTertiary = Color.White,
    onBackground = Color(0xFFEDEBFF),
    onPrimary = Color.White,
    secondary = ImkiCyan,
    tertiary = ImkiPink,
    background = ImkiBg,
    surface = ImkiSurface,
    surfaceVariant = ImkiSurface2,
    surfaceContainer = ImkiSurface,
    surfaceContainerHigh = ImkiSurface2,
    surfaceContainerLow = ImkiSurface,
    onSurface = Color(0xFFEDEBFF),
    onSurfaceVariant = Color(0xFFB9B5DA),
    outline = Color(0x55FFFFFF),
)

@Composable
fun ImkiTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme) {
        // Teks & ikon di luar Surface defaultnya hitam (gak keliatan di latar gelap) -> paksa terang.
        CompositionLocalProvider(
            LocalContentColor provides scheme.onSurface,
            LocalTextStyle provides MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
            content = content
        )
    }
}

/** Wajah IMKI hidup (sama dengan bola melayang). */
@Composable
fun LiveFace(size: Dp, modifier: Modifier = Modifier) {
    val mood by Imki.mood.collectAsState()
    AndroidView(
        factory = { FaceView(it).apply { glow = 0.7f } },
        modifier = modifier.size(size),
        update = { it.mood = mood }
    )
}
