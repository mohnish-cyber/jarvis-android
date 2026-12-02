package com.jarvis.assistant.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object JarvisColors {
    val DeepBlack = Color(0xFF050810)
    val DeepNavy = Color(0xFF0A1224)
    val HudSurface = Color(0xFF0F1B33)
    val HudSurfaceElevated = Color(0xFF152544)
    val ElectricBlue = Color(0xFF00A8FF)
    val NeonCyan = Color(0xFF00F0FF)
    val SoftCyan = Color(0xFF7BEBFF)
    val TextPrimary = Color(0xFFE6FAFF)
    val TextSecondary = Color(0xFF8FB4CC)
    val EmeraldOk = Color(0xFF00E676)
    val AmberWarn = Color(0xFFFFB300)
    val CrimsonDanger = Color(0xFFFF3355)
    val PurpleThink = Color(0xFF9C6BFF)
    val BorderCyan = Color(0x5500D8FF)
}

private val JarvisDarkScheme = darkColorScheme(
    primary = JarvisColors.NeonCyan,
    onPrimary = JarvisColors.DeepBlack,
    primaryContainer = JarvisColors.HudSurfaceElevated,
    onPrimaryContainer = JarvisColors.TextPrimary,
    secondary = JarvisColors.ElectricBlue,
    onSecondary = JarvisColors.DeepBlack,
    secondaryContainer = JarvisColors.DeepNavy,
    onSecondaryContainer = JarvisColors.SoftCyan,
    tertiary = JarvisColors.EmeraldOk,
    background = JarvisColors.DeepBlack,
    onBackground = JarvisColors.TextPrimary,
    surface = JarvisColors.DeepNavy,
    onSurface = JarvisColors.TextPrimary,
    surfaceVariant = JarvisColors.HudSurface,
    onSurfaceVariant = JarvisColors.TextSecondary,
    error = JarvisColors.CrimsonDanger,
    onError = Color.White,
    outline = JarvisColors.BorderCyan
)

private val JarvisTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        letterSpacing = 1.6.sp,
        color = JarvisColors.NeonCyan
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        letterSpacing = 1.2.sp,
        color = JarvisColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        letterSpacing = 0.6.sp,
        color = JarvisColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = JarvisColors.TextPrimary
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.8.sp,
        color = JarvisColors.SoftCyan
    )
)

@Composable
fun JarvisHudTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = JarvisDarkScheme,
        typography = JarvisTypography,
        content = content
    )
}
