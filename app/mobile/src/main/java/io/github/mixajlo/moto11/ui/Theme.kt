package io.github.mixajlo.moto11.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Okabe-Ito palette (colourblind-safe). The owner is colourblind, so colour is never the only
 * signal: every state also has a text label and a shape (filled / outlined / dashed tile).
 */
object OkabeIto {
    val Orange = Color(0xFFE69F00)
    val SkyBlue = Color(0xFF56B4E9)
    val BluishGreen = Color(0xFF009E73)
    val Yellow = Color(0xFFF0E442)
    val Blue = Color(0xFF0072B2)
    val Vermillion = Color(0xFFD55E00)
    val ReddishPurple = Color(0xFFCC79A7)
}

/** App colours. Dark by default: readable in sun glare and kind at night. */
object MotoColors {
    val Background = Color(0xFF111315)
    val Surface = Color(0xFF1C1F22)
    val SurfaceHigh = Color(0xFF262A2E)
    val Outline = Color(0xFF5A6066)
    val Text = Color(0xFFF2F2F2)
    val TextDim = Color(0xFFB4BAC0)

    val On = OkabeIto.BluishGreen     // output on: filled tile + "ON"
    val Waiting = OkabeIto.Yellow     // wanted but held: dashed outline + "WAITING"
    val Alert = OkabeIto.Vermillion   // alert: warning icon + text
    val Info = OkabeIto.SkyBlue       // links, accents
    val Demo = OkabeIto.ReddishPurple // demo-data badge
}

private val scheme = darkColorScheme(
    primary = MotoColors.Info,
    onPrimary = Color.Black,
    secondary = MotoColors.On,
    onSecondary = Color.Black,
    tertiary = MotoColors.Waiting,
    error = MotoColors.Alert,
    onError = Color.Black,
    background = MotoColors.Background,
    onBackground = MotoColors.Text,
    surface = MotoColors.Surface,
    onSurface = MotoColors.Text,
    surfaceVariant = MotoColors.SurfaceHigh,
    onSurfaceVariant = MotoColors.TextDim,
    surfaceContainer = MotoColors.Surface,
    surfaceContainerHigh = MotoColors.SurfaceHigh,
    outline = MotoColors.Outline,
)

@Composable
fun MotoTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
