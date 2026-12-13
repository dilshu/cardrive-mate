package org.mdchub.cardrivemate.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object BrandColors {
    val Obsidian = Color(0xFF0F171A)
    val Slate = Color(0xFF1E2B2E)
    val SlateElevated = Color(0xFF26363A)
    val Mint = Color(0xFF4ED1A5)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextMuted = Color(0xFF94A3B8)
    val Amber = Color(0xFFF59E0B)
    val CoralRed = Color(0xFFEF4444)
    val BorderSubtle = Color(0xFF33474D)
}

private val CarDriveColorScheme = darkColorScheme(
    primary = BrandColors.Mint,
    onPrimary = BrandColors.Obsidian,
    secondary = BrandColors.SlateElevated,
    onSecondary = BrandColors.TextPrimary,
    background = BrandColors.Obsidian,
    onBackground = BrandColors.TextPrimary,
    surface = BrandColors.Slate,
    onSurface = BrandColors.TextPrimary,
    surfaceVariant = BrandColors.SlateElevated,
    onSurfaceVariant = BrandColors.TextMuted,
    error = BrandColors.CoralRed,
    onError = BrandColors.TextPrimary
)

private val CarDriveTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        color = BrandColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 22.sp,
        color = BrandColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = BrandColors.TextMuted
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = BrandColors.Mint
    )
)

@Composable
fun CarDriveMateTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CarDriveColorScheme,
        typography = CarDriveTypography,
        content = content
    )
}
