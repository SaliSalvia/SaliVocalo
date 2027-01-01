package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R

/** Exact hex palette mirroring SalviaVocalo's dark studio console theme. */
object StudioColors {
    val Background = Color(0xFF0A0A0A)
    val Foreground = Color(0xFFF4F4F5)
    val Card = Color(0xFF171717)
    val Primary = Color(0xFF0F766E)
    val PrimaryForeground = Color(0xFFFFFFFF)
    val Secondary = Color(0xFF262626)
    val Muted = Color(0xFF202020)
    val MutedForeground = Color(0xFFA8A8A8)
    val Destructive = Color(0xFFF87171)
    val DestructiveForeground = Color(0xFF0A0A0A)
    val Border = Color(0xFF2C2C2C)

    // The two sections of the 7-stage signal chain: cleanup (teal) and mix/master (indigo).
    val Clean = Color(0xFF0F766E)
    val CleanInk = Color(0xFF5EEAD4)
    val Mix = Color(0xFF4338CA)
    val MixInk = Color(0xFFA5B4FC)
}

object StudioRadius {
    val Control = 12.dp
    val Card = 22.dp
    val Hero = 28.dp
    val Pill = 30.dp
}

val VazirmatnFamily = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
)

private val SalviaColorScheme = darkColorScheme(
    primary = StudioColors.Primary,
    onPrimary = StudioColors.PrimaryForeground,
    secondary = StudioColors.Secondary,
    onSecondary = StudioColors.Foreground,
    tertiary = StudioColors.Mix,
    onTertiary = StudioColors.PrimaryForeground,
    background = StudioColors.Background,
    onBackground = StudioColors.Foreground,
    surface = StudioColors.Card,
    onSurface = StudioColors.Foreground,
    surfaceVariant = StudioColors.Muted,
    onSurfaceVariant = StudioColors.MutedForeground,
    outline = StudioColors.Border,
    outlineVariant = StudioColors.Border,
    error = StudioColors.Destructive,
    onError = StudioColors.DestructiveForeground,
)

private val SalviaTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = VazirmatnFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 56.sp,
        lineHeight = 72.sp,
        fontFeatureSettings = "tnum",
    ),
    headlineLarge = TextStyle(
        fontFamily = VazirmatnFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 50.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = VazirmatnFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 34.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = VazirmatnFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 17.sp,
        lineHeight = 28.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = VazirmatnFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 26.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = VazirmatnFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 24.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = VazirmatnFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 20.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = VazirmatnFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 17.sp,
        lineHeight = 28.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = VazirmatnFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 24.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = VazirmatnFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 20.sp,
    ),
)

private val SalviaShapes = Shapes(
    small = RoundedCornerShape(StudioRadius.Control),
    medium = RoundedCornerShape(StudioRadius.Card),
    large = RoundedCornerShape(StudioRadius.Hero),
)

@Composable
fun SalviaVocaloTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SalviaColorScheme,
        typography = SalviaTypography,
        shapes = SalviaShapes,
        content = content,
    )
}
