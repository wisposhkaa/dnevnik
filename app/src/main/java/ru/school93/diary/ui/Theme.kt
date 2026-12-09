package ru.school93.diary.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val LightColors = lightColorScheme(
    primary = Color(0xFF2B59C3),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE5FF),
    onPrimaryContainer = Color(0xFF0A2463),
    secondary = Color(0xFF535E78),
    secondaryContainer = Color(0xFFE7ECF8),
    tertiary = Color(0xFF2E7D32),
    tertiaryContainer = Color(0xFFDDF3DF),
    background = Color(0xFFF6F7FB),
    surface = Color.White,
    surfaceVariant = Color(0xFFEEF1F7),
    outline = Color(0xFFC6CDD9)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFAEC6FF),
    onPrimary = Color(0xFF002D70),
    primaryContainer = Color(0xFF1D4191),
    onPrimaryContainer = Color(0xFFDCE5FF),
    secondary = Color(0xFFBBC5DF),
    secondaryContainer = Color(0xFF3B465E),
    tertiary = Color(0xFF81C784),
    tertiaryContainer = Color(0xFF1B4D20),
    background = Color(0xFF12141A),
    surface = Color(0xFF1A1D26),
    surfaceVariant = Color(0xFF252A36),
    outline = Color(0xFF424959)
)

@Composable
fun DiaryTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
