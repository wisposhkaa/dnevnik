package ru.school93.diary.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import ru.school93.diary.R

val ManropeFontFamily = FontFamily(
    Font(R.font.manrope_regular, FontWeight.Normal),
    Font(R.font.manrope_medium, FontWeight.Medium),
    Font(R.font.manrope_semibold, FontWeight.SemiBold),
    Font(R.font.manrope_bold, FontWeight.Bold)
)

// Calm pastel palette with verified text contrast
private val LightColors = lightColorScheme(
    primary = Color(0xFF567799),           // Soft dusty blue
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE5EEF6),  // Pastel sky mist
    onPrimaryContainer = Color(0xFF22374A),
    secondary = Color(0xFF72688C),         // Soft pastel lavender
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEEEAF7),
    onSecondaryContainer = Color(0xFF302942),
    tertiary = Color(0xFF4D8A6B),          // Pastel sage mint
    tertiaryContainer = Color(0xFFE5F2EB),
    onTertiaryContainer = Color(0xFF1E4431),
    error = Color(0xFFC45C5C),             // Soft rose
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFAE8E8),
    onErrorContainer = Color(0xFF692525),
    background = Color(0xFFF7F6F2),        // Warm cream linen
    onBackground = Color(0xFF23262E),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF23262E),
    surfaceVariant = Color(0xFFEFECE6),    // Soft oat
    onSurfaceVariant = Color(0xFF5A606D),
    outline = Color(0xFFD5D2CA),
    outlineVariant = Color(0xFFE8E6E0)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA3C1E0),           // Pastel sky blue
    onPrimary = Color(0xFF142638),
    primaryContainer = Color(0xFF253445),
    onPrimaryContainer = Color(0xFFD7E6F5),
    secondary = Color(0xFFC4BBE0),         // Pastel lavender
    onSecondary = Color(0xFF251E36),
    secondaryContainer = Color(0xFF2E2A3D),
    onSecondaryContainer = Color(0xFFE8E3F7),
    tertiary = Color(0xFF99D1B3),          // Pastel sage mint
    tertiaryContainer = Color(0xFF1F362B),
    onTertiaryContainer = Color(0xFFD3EFE0),
    error = Color(0xFFECA1A1),             // Pastel rose
    onError = Color(0xFF451919),
    errorContainer = Color(0xFF3D2224),
    onErrorContainer = Color(0xFFFADADA),
    background = Color(0xFF141519),        // Soft charcoal
    onBackground = Color(0xFFECEEF2),
    surface = Color(0xFF1C1E24),
    onSurface = Color(0xFFECEEF2),
    surfaceVariant = Color(0xFF252830),
    onSurfaceVariant = Color(0xFFA7ADB9),
    outline = Color(0xFF353945),
    outlineVariant = Color(0xFF2A2D37)
)

private val DiaryTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = ManropeFontFamily,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = ManropeFontFamily,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleSmall = TextStyle(
        fontFamily = ManropeFontFamily,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyLarge = TextStyle(
        fontFamily = ManropeFontFamily,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal
    ),
    bodyMedium = TextStyle(
        fontFamily = ManropeFontFamily,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    ),
    bodySmall = TextStyle(
        fontFamily = ManropeFontFamily,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal
    ),
    labelLarge = TextStyle(
        fontFamily = ManropeFontFamily,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium
    ),
    labelSmall = TextStyle(
        fontFamily = ManropeFontFamily,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium
    )
)

@Composable
fun DiaryTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = DiaryTypography,
        content = content
    )
}
