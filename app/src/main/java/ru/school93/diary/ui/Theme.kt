package ru.school93.diary.ui

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import ru.school93.diary.R

val ManropeFontFamily = FontFamily(
    Font(R.font.manrope_regular, FontWeight.Normal),
    Font(R.font.manrope_medium, FontWeight.Medium),
    Font(R.font.manrope_semibold, FontWeight.SemiBold),
    Font(R.font.manrope_bold, FontWeight.Bold)
)

enum class AppThemePalette(
    val key: String,
    val label: String,
    val swatchColor: Color,
    val swatchRingColor: Color
) {
    BLUE("blue", "Синяя", Color(0xFF567799), Color(0xFFE5EEF6)),
    RED("red", "Красная", Color(0xFFB55858), Color(0xFFF8DFDD)),
    PINK("pink", "Розовая", Color(0xFFB05F82), Color(0xFFF5DFEA)),
    GREEN("green", "Зелёная", Color(0xFF4B8468), Color(0xFFDCEFE4)),
    YELLOW("yellow", "Жёлтая", Color(0xFF8F6D26), Color(0xFFF5E8C2)),
    BLACK("black", "Чёрная", Color(0xFF1C1E24), Color(0xFF353945)),
    WHITE("white", "Белая", Color(0xFFF4F5F7), Color(0xFFD4D7DD));

    fun isDarkEffective(systemDark: Boolean): Boolean = when (this) {
        BLACK -> true
        WHITE -> false
        else -> systemDark
    }

    companion object {
        fun fromKey(key: String?): AppThemePalette =
            entries.firstOrNull { it.key == key } ?: BLUE
    }
}

object ThemePrefs {
    private const val PREFS = "dnevnik_theme_prefs"
    private const val KEY_PALETTE = "theme_palette"

    val currentTheme = MutableStateFlow(AppThemePalette.BLUE)

    fun init(context: Context) {
        val key = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PALETTE, null)
        currentTheme.value = AppThemePalette.fromKey(key)
    }

    fun setTheme(context: Context, palette: AppThemePalette) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PALETTE, palette.key)
            .apply()
        currentTheme.value = palette
    }

    fun resolveWidgetColors(context: Context): WidgetThemeColors {
        init(context)
        val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val scheme = resolveColorScheme(currentTheme.value, systemDark)
        return WidgetThemeColors(
            background = scheme.background.toArgb(),
            surface = scheme.surface.toArgb(),
            primary = scheme.primary.toArgb(),
            primaryContainer = scheme.primaryContainer.toArgb(),
            onPrimaryContainer = scheme.onPrimaryContainer.toArgb(),
            onSurface = scheme.onSurface.toArgb(),
            onSurfaceVariant = scheme.onSurfaceVariant.toArgb(),
            outlineVariant = scheme.outlineVariant.toArgb(),
            primaryBorderTint = scheme.primary.copy(alpha = 0.30f).toArgb()
        )
    }
}

data class WidgetThemeColors(
    val background: Int,
    val surface: Int,
    val primary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val onSurface: Int,
    val onSurfaceVariant: Int,
    val outlineVariant: Int,
    val primaryBorderTint: Int
)

// 1. Синяя (по умолчанию) — мягкий пастельный сине-серый и тёплый кремовый фон
private val BlueLightColors = lightColorScheme(
    primary = Color(0xFF567799),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE5EEF6),
    onPrimaryContainer = Color(0xFF22374A),
    secondary = Color(0xFF72688C),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEEEAF7),
    onSecondaryContainer = Color(0xFF302942),
    tertiary = Color(0xFF4D8A6B),
    tertiaryContainer = Color(0xFFE5F2EB),
    onTertiaryContainer = Color(0xFF1E4431),
    error = Color(0xFFC45C5C),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFAE8E8),
    onErrorContainer = Color(0xFF692525),
    background = Color(0xFFF7F6F2),
    onBackground = Color(0xFF23262E),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF23262E),
    surfaceVariant = Color(0xFFEFECE6),
    onSurfaceVariant = Color(0xFF5A606D),
    outline = Color(0xFFD5D2CA),
    outlineVariant = Color(0xFFE8E6E0)
)

private val BlueDarkColors = darkColorScheme(
    primary = Color(0xFFA3C1E0),
    onPrimary = Color(0xFF142638),
    primaryContainer = Color(0xFF253445),
    onPrimaryContainer = Color(0xFFD7E6F5),
    secondary = Color(0xFFC4BBE0),
    onSecondary = Color(0xFF251E36),
    secondaryContainer = Color(0xFF2E2A3D),
    onSecondaryContainer = Color(0xFFE8E3F7),
    tertiary = Color(0xFF99D1B3),
    tertiaryContainer = Color(0xFF1F362B),
    onTertiaryContainer = Color(0xFFD3EFE0),
    error = Color(0xFFECA1A1),
    onError = Color(0xFF451919),
    errorContainer = Color(0xFF3D2224),
    onErrorContainer = Color(0xFFFADADA),
    background = Color(0xFF141519),
    onBackground = Color(0xFFECEEF2),
    surface = Color(0xFF1C1E24),
    onSurface = Color(0xFFECEEF2),
    surfaceVariant = Color(0xFF252830),
    onSurfaceVariant = Color(0xFFA7ADB9),
    outline = Color(0xFF353945),
    outlineVariant = Color(0xFF2A2D37)
)

// 2. Красная — приглушённый пастельный кораллово-терракотовый
private val RedLightColors = lightColorScheme(
    primary = Color(0xFFB55858),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF8DFDD),
    onPrimaryContainer = Color(0xFF4B1E1E),
    secondary = Color(0xFF966B62),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF3E7E4),
    onSecondaryContainer = Color(0xFF3E2621),
    tertiary = Color(0xFF4D8A6B),
    tertiaryContainer = Color(0xFFE5F2EB),
    onTertiaryContainer = Color(0xFF1E4431),
    error = Color(0xFFC24B4B),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFAE6E6),
    onErrorContainer = Color(0xFF692020),
    background = Color(0xFFFBF4F3),
    onBackground = Color(0xFF292222),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF292222),
    surfaceVariant = Color(0xFFF3E7E5),
    onSurfaceVariant = Color(0xFF6B5C5B),
    outline = Color(0xFFDDCAC7),
    outlineVariant = Color(0xFFEEE1DF)
)

private val RedDarkColors = darkColorScheme(
    primary = Color(0xFFE49D9D),
    onPrimary = Color(0xFF3D1616),
    primaryContainer = Color(0xFF3D2325),
    onPrimaryContainer = Color(0xFFFADCDC),
    secondary = Color(0xFFD6B2AA),
    onSecondary = Color(0xFF36211D),
    secondaryContainer = Color(0xFF332624),
    onSecondaryContainer = Color(0xFFF3E2DE),
    tertiary = Color(0xFF99D1B3),
    tertiaryContainer = Color(0xFF1F362B),
    onTertiaryContainer = Color(0xFFD3EFE0),
    error = Color(0xFFF2A7A7),
    onError = Color(0xFF451919),
    errorContainer = Color(0xFF452224),
    onErrorContainer = Color(0xFFFADADA),
    background = Color(0xFF181314),
    onBackground = Color(0xFFF2EBEB),
    surface = Color(0xFF221A1B),
    onSurface = Color(0xFFF2EBEB),
    surfaceVariant = Color(0xFF2D2325),
    onSurfaceVariant = Color(0xFFBBA8A8),
    outline = Color(0xFF453537),
    outlineVariant = Color(0xFF34282A)
)

// 3. Розовая — мягкая пастельная сакура и пудровый фон
private val PinkLightColors = lightColorScheme(
    primary = Color(0xFFB05F82),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF5DFEA),
    onPrimaryContainer = Color(0xFF481F32),
    secondary = Color(0xFF8C6B8E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF0E6F2),
    onSecondaryContainer = Color(0xFF38243A),
    tertiary = Color(0xFF4D8A6B),
    tertiaryContainer = Color(0xFFE5F2EB),
    onTertiaryContainer = Color(0xFF1E4431),
    error = Color(0xFFC45C5C),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFAE8E8),
    onErrorContainer = Color(0xFF692525),
    background = Color(0xFFFBF5F8),
    onBackground = Color(0xFF2A2227),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF2A2227),
    surfaceVariant = Color(0xFFF3E7EE),
    onSurfaceVariant = Color(0xFF6B5C65),
    outline = Color(0xFFDDC8D4),
    outlineVariant = Color(0xFFEEE1E8)
)

private val PinkDarkColors = darkColorScheme(
    primary = Color(0xFFDF9FBC),
    onPrimary = Color(0xFF3A1828),
    primaryContainer = Color(0xFF3A2430),
    onPrimaryContainer = Color(0xFFF9DEEA),
    secondary = Color(0xFFD0B2D4),
    onSecondary = Color(0xFF2F1F33),
    secondaryContainer = Color(0xFF312536),
    onSecondaryContainer = Color(0xFFF0E3F3),
    tertiary = Color(0xFF99D1B3),
    tertiaryContainer = Color(0xFF1F362B),
    onTertiaryContainer = Color(0xFFD3EFE0),
    error = Color(0xFFECA1A1),
    onError = Color(0xFF451919),
    errorContainer = Color(0xFF3D2224),
    onErrorContainer = Color(0xFFFADADA),
    background = Color(0xFF181316),
    onBackground = Color(0xFFF2ECEF),
    surface = Color(0xFF211A1E),
    onSurface = Color(0xFFF2ECEF),
    surfaceVariant = Color(0xFF2C2328),
    onSurfaceVariant = Color(0xFFBBA7B3),
    outline = Color(0xFF43343D),
    outlineVariant = Color(0xFF33282E)
)

// 4. Зелёная — пастельный шалфей и нежная мята
private val GreenLightColors = lightColorScheme(
    primary = Color(0xFF4B8468),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCEFE4),
    onPrimaryContainer = Color(0xFF1C3D2C),
    secondary = Color(0xFF5D7F87),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE3EEF0),
    onSecondaryContainer = Color(0xFF22373C),
    tertiary = Color(0xFF4E867B),
    tertiaryContainer = Color(0xFFE0F1EE),
    onTertiaryContainer = Color(0xFF1B3F38),
    error = Color(0xFFC45C5C),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFAE8E8),
    onErrorContainer = Color(0xFF692525),
    background = Color(0xFFF4F8F5),
    onBackground = Color(0xFF212824),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF212824),
    surfaceVariant = Color(0xFFE6EFE9),
    onSurfaceVariant = Color(0xFF58665E),
    outline = Color(0xFFC8D7CE),
    outlineVariant = Color(0xFFE1EAE4)
)

private val GreenDarkColors = darkColorScheme(
    primary = Color(0xFF9AD0B3),
    onPrimary = Color(0xFF123021),
    primaryContainer = Color(0xFF20362B),
    onPrimaryContainer = Color(0xFFD5EFE0),
    secondary = Color(0xFFA7C9D1),
    onSecondary = Color(0xFF192E33),
    secondaryContainer = Color(0xFF223135),
    onSecondaryContainer = Color(0xFFDDECF0),
    tertiary = Color(0xFF98CFC4),
    tertiaryContainer = Color(0xFF1E3531),
    onTertiaryContainer = Color(0xFFD3EFE9),
    error = Color(0xFFECA1A1),
    onError = Color(0xFF451919),
    errorContainer = Color(0xFF3D2224),
    onErrorContainer = Color(0xFFFADADA),
    background = Color(0xFF121714),
    onBackground = Color(0xFFEBF0ED),
    surface = Color(0xFF1A211D),
    onSurface = Color(0xFFEBF0ED),
    surfaceVariant = Color(0xFF232C27),
    onSurfaceVariant = Color(0xFFA5B5AC),
    outline = Color(0xFF334039),
    outlineVariant = Color(0xFF28332D)
)

// 5. Жёлтая — тёплый пастельный мёд и сливочный пергамент
private val YellowLightColors = lightColorScheme(
    primary = Color(0xFF8F6D26),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF5E8C2),
    onPrimaryContainer = Color(0xFF3D2B08),
    secondary = Color(0xFF8C7355),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF2EADF),
    onSecondaryContainer = Color(0xFF392B1B),
    tertiary = Color(0xFF4D8A6B),
    tertiaryContainer = Color(0xFFE5F2EB),
    onTertiaryContainer = Color(0xFF1E4431),
    error = Color(0xFFC45C5C),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFAE8E8),
    onErrorContainer = Color(0xFF692525),
    background = Color(0xFFFAF7EE),
    onBackground = Color(0xFF2A261D),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF2A261D),
    surfaceVariant = Color(0xFFF2ECDA),
    onSurfaceVariant = Color(0xFF686050),
    outline = Color(0xFFDCD3BA),
    outlineVariant = Color(0xFFECE6D4)
)

private val YellowDarkColors = darkColorScheme(
    primary = Color(0xFFDEC27E),
    onPrimary = Color(0xFF322508),
    primaryContainer = Color(0xFF38311C),
    onPrimaryContainer = Color(0xFFF6E9C3),
    secondary = Color(0xFFD2BEA6),
    onSecondary = Color(0xFF2D2318),
    secondaryContainer = Color(0xFF312A21),
    onSecondaryContainer = Color(0xFFF0E6DA),
    tertiary = Color(0xFF99D1B3),
    tertiaryContainer = Color(0xFF1F362B),
    onTertiaryContainer = Color(0xFFD3EFE0),
    error = Color(0xFFECA1A1),
    onError = Color(0xFF451919),
    errorContainer = Color(0xFF3D2224),
    onErrorContainer = Color(0xFFFADADA),
    background = Color(0xFF171611),
    onBackground = Color(0xFFF1EEE6),
    surface = Color(0xFF211F18),
    onSurface = Color(0xFFF1EEE6),
    surfaceVariant = Color(0xFF2C2920),
    onSurfaceVariant = Color(0xFFB7B09E),
    outline = Color(0xFF423E30),
    outlineVariant = Color(0xFF322F24)
)

// 6. Чёрная — мягкий матовый графитовый монохром
private val BlackObsidianColors = darkColorScheme(
    primary = Color(0xFFD6D9E0),
    onPrimary = Color(0xFF121316),
    primaryContainer = Color(0xFF292D36),
    onPrimaryContainer = Color(0xFFECEEF2),
    secondary = Color(0xFFB0B6C2),
    onSecondary = Color(0xFF181A1F),
    secondaryContainer = Color(0xFF24272F),
    onSecondaryContainer = Color(0xFFDDE0E7),
    tertiary = Color(0xFF99D1B3),
    tertiaryContainer = Color(0xFF1F362B),
    onTertiaryContainer = Color(0xFFD3EFE0),
    error = Color(0xFFECA1A1),
    onError = Color(0xFF451919),
    errorContainer = Color(0xFF3D2224),
    onErrorContainer = Color(0xFFFADADA),
    background = Color(0xFF101114),
    onBackground = Color(0xFFECEEF2),
    surface = Color(0xFF181A1F),
    onSurface = Color(0xFFECEEF2),
    surfaceVariant = Color(0xFF22252C),
    onSurfaceVariant = Color(0xFFA2A7B3),
    outline = Color(0xFF343844),
    outlineVariant = Color(0xFF262932)
)

// 7. Белая — чистый светлый бумажный пастельный монохром
private val WhitePaperColors = lightColorScheme(
    primary = Color(0xFF363A42),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE6E9EE),
    onPrimaryContainer = Color(0xFF1E2024),
    secondary = Color(0xFF606672),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFECEEF2),
    onSecondaryContainer = Color(0xFF2B2E34),
    tertiary = Color(0xFF4D8A6B),
    tertiaryContainer = Color(0xFFE5F2EB),
    onTertiaryContainer = Color(0xFF1E4431),
    error = Color(0xFFC45C5C),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFAE8E8),
    onErrorContainer = Color(0xFF692525),
    background = Color(0xFFF8F9FA),
    onBackground = Color(0xFF1E2024),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1E2024),
    surfaceVariant = Color(0xFFEEF0F3),
    onSurfaceVariant = Color(0xFF5D626D),
    outline = Color(0xFFD4D7DD),
    outlineVariant = Color(0xFFE6E8EC)
)

private fun resolveColorScheme(palette: AppThemePalette, systemDark: Boolean): ColorScheme =
    when (palette) {
        AppThemePalette.BLUE -> if (systemDark) BlueDarkColors else BlueLightColors
        AppThemePalette.RED -> if (systemDark) RedDarkColors else RedLightColors
        AppThemePalette.PINK -> if (systemDark) PinkDarkColors else PinkLightColors
        AppThemePalette.GREEN -> if (systemDark) GreenDarkColors else GreenLightColors
        AppThemePalette.YELLOW -> if (systemDark) YellowDarkColors else YellowLightColors
        AppThemePalette.BLACK -> BlackObsidianColors
        AppThemePalette.WHITE -> WhitePaperColors
    }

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
    palette: AppThemePalette = AppThemePalette.BLUE,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = resolveColorScheme(palette, darkTheme),
        typography = DiaryTypography,
        content = content
    )
}
