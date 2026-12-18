package dev.splicer.josjis.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

enum class ThemeMode(val label: String) {
    SYSTEM("Auto"),
    DARK("Dark"),
    LIGHT("Light");

    fun next(): ThemeMode = when (this) {
        SYSTEM -> DARK
        DARK -> LIGHT
        LIGHT -> SYSTEM
    }
}

@Immutable
data class SplicerPalette(
    val chassis: Color,
    val surface: Color,
    val elevated: Color,
    val codeBg: Color,
    val border: Color,
    val cyan: Color,
    val brandUpper: Color,
    val amber: Color,
    val brandLower: Color,
    val green: Color,
    val crimson: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val onAccent: Color,
    val gridLine: Color,
    val isDark: Boolean
)

val DarkSplicerPalette = SplicerPalette(
    chassis = Color(0xFF0F1114),
    surface = Color(0xFF171A1F),
    elevated = Color(0xFF20242B),
    codeBg = Color(0xFF13161B),
    border = Color(0xFF2A2F38),
    cyan = Color(0xFF7CA7D9),
    brandUpper = Color(0xFF8BB3E0),
    amber = Color(0xFFD1A054),
    brandLower = Color(0xFF4F79AA),
    green = Color(0xFF54B27D),
    crimson = Color(0xFFE06C66),
    textPrimary = Color(0xFFF0F2F5),
    textMuted = Color(0xFF939BA8),
    onAccent = Color(0xFF0B1118),
    gridLine = Color(0x14FFFFFF),
    isDark = true
)

val LightSplicerPalette = SplicerPalette(
    chassis = Color(0xFFF8F9FB),
    surface = Color(0xFFFFFFFF),
    elevated = Color(0xFFF0F2F6),
    codeBg = Color(0xFFF3F5F8),
    border = Color(0xFFE2E6EE),
    cyan = Color(0xFF295D8A),
    brandUpper = Color(0xFF295D8A),
    amber = Color(0xFF965C18),
    brandLower = Color(0xFF5682A8),
    green = Color(0xFF1E7B4B),
    crimson = Color(0xFFB42318),
    textPrimary = Color(0xFF14171F),
    textMuted = Color(0xFF5F6876),
    onAccent = Color(0xFFFFFFFF),
    gridLine = Color(0x10141820),
    isDark = false
)

val LocalSplicerPalette = staticCompositionLocalOf { DarkSplicerPalette }

val SplicerColors: SplicerPalette
    @Composable
    @ReadOnlyComposable
    get() = LocalSplicerPalette.current

private val SplicerDarkColorScheme = darkColorScheme(
    primary = DarkSplicerPalette.cyan,
    onPrimary = DarkSplicerPalette.onAccent,
    primaryContainer = Color(0xFF1E3246),
    onPrimaryContainer = DarkSplicerPalette.textPrimary,
    secondary = DarkSplicerPalette.amber,
    onSecondary = DarkSplicerPalette.onAccent,
    secondaryContainer = Color(0xFF262B33),
    onSecondaryContainer = DarkSplicerPalette.textPrimary,
    tertiary = DarkSplicerPalette.green,
    background = DarkSplicerPalette.chassis,
    onBackground = DarkSplicerPalette.textPrimary,
    surface = DarkSplicerPalette.surface,
    onSurface = DarkSplicerPalette.textPrimary,
    surfaceVariant = DarkSplicerPalette.elevated,
    onSurfaceVariant = DarkSplicerPalette.textMuted,
    outline = DarkSplicerPalette.border,
    error = DarkSplicerPalette.crimson,
    onError = DarkSplicerPalette.onAccent
)

private val SplicerLightColorScheme = lightColorScheme(
    primary = LightSplicerPalette.cyan,
    onPrimary = LightSplicerPalette.onAccent,
    primaryContainer = Color(0xFFD8E6F4),
    onPrimaryContainer = LightSplicerPalette.textPrimary,
    secondary = LightSplicerPalette.amber,
    onSecondary = LightSplicerPalette.onAccent,
    secondaryContainer = Color(0xFFE7ECF2),
    onSecondaryContainer = LightSplicerPalette.textPrimary,
    tertiary = LightSplicerPalette.green,
    background = LightSplicerPalette.chassis,
    onBackground = LightSplicerPalette.textPrimary,
    surface = LightSplicerPalette.surface,
    onSurface = LightSplicerPalette.textPrimary,
    surfaceVariant = LightSplicerPalette.elevated,
    onSurfaceVariant = LightSplicerPalette.textMuted,
    outline = LightSplicerPalette.border,
    error = LightSplicerPalette.crimson,
    onError = LightSplicerPalette.onAccent
)

private fun paletteFromDynamic(scheme: ColorScheme, base: SplicerPalette): SplicerPalette = base.copy(
    chassis = scheme.background,
    surface = scheme.surfaceContainerLow,
    elevated = scheme.surfaceContainer,
    codeBg = scheme.surfaceContainerLowest,
    border = scheme.outlineVariant,
    cyan = scheme.primary,
    brandUpper = scheme.primary,
    brandLower = scheme.secondary,
    textPrimary = scheme.onSurface,
    textMuted = scheme.onSurfaceVariant,
    onAccent = scheme.onPrimary
)

private val SplicerTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        letterSpacing = 0.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

@Composable
fun SplicerTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val basePalette = if (useDark) DarkSplicerPalette else LightSplicerPalette
    val context = LocalContext.current
    val scheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (useDark) SplicerDarkColorScheme else SplicerLightColorScheme
    }
    val palette = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        paletteFromDynamic(scheme, basePalette)
    } else {
        basePalette
    }

    CompositionLocalProvider(LocalSplicerPalette provides palette) {
        MaterialTheme(
            colorScheme = scheme,
            typography = SplicerTypography,
            content = content
        )
    }
}
