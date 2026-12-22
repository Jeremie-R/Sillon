package com.roberrini.sillon.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object Ink {
    val Black = Color(0xFF000000)
    val Night = Color(0xFF0B0C14)
    val Surface = Color(0xFF14151E)
    val Raised = Color(0xFF1E202C)
    val Indigo = Color(0xFF343A70)
    val Text = Color(0xFFFFFFFF)
    val Soft = Color(0xA8FFFFFF)
    val Faint = Color(0x70FFFFFF)
    val Line = Color(0x1FFFFFFF)
    /** The light beam in the design: blue for progress, rose for hearts. */
    val Ice = Color(0xFF8FC1FF)
    val IcePale = Color(0xFFD3E6FF)
    val Rose = Color(0xFFF0A3AE)
}

private val type = Typography(
    displaySmall = TextStyle(fontWeight = FontWeight.Light, fontSize = 38.sp, lineHeight = 44.sp, letterSpacing = (-0.6).sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.Light, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Normal, fontSize = 21.sp, lineHeight = 27.sp, letterSpacing = (-0.1).sp),
    titleMedium = TextStyle(fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 21.sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.4.sp),
)

private val colors = darkColorScheme(
    primary = Ink.Text, onPrimary = Ink.Black, secondary = Ink.Ice, onSecondary = Ink.Black,
    background = Ink.Black, onBackground = Ink.Text, surface = Ink.Surface, onSurface = Ink.Text,
    surfaceVariant = Ink.Raised, onSurfaceVariant = Ink.Soft, surfaceContainerLow = Ink.Surface,
    surfaceContainer = Ink.Raised, surfaceContainerHigh = Ink.Raised, outline = Ink.Line, outlineVariant = Ink.Line,
)

@Composable
fun SillonTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = colors, typography = type, content = content)

/** Black, with light coming in from the top right and rising from the bottom, as in the design. */
fun Modifier.nightSky(glow: Color = Ink.Indigo, strength: Float = 1f) = background(Ink.Black).drawBehind {
    drawRect(
        Brush.radialGradient(
            listOf(glow.copy(alpha = 0.62f * strength), Color.Transparent),
            center = Offset(size.width * 1.02f, size.height * 0.03f), radius = size.width * 0.85f,
        ),
    )
    drawRect(
        Brush.verticalGradient(
            0.45f to Color.Transparent, 0.8f to glow.copy(alpha = 0.28f * strength), 1f to glow.copy(alpha = 0.5f * strength),
        ),
    )
}

@Composable
fun NightSky(modifier: Modifier = Modifier, glow: Color = Ink.Indigo, strength: Float = 1f) =
    Box(modifier.fillMaxSize().nightSky(glow, strength))
