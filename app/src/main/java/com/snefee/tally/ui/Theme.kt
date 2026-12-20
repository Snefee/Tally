package com.snefee.tally.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.snefee.tally.R
import com.snefee.tally.data.SettingsStore
import com.snefee.tally.data.ThemeMode

// Both fonts are variable fonts, one file each, the weight is picked from the file.
val Manrope = FontFamily(
    Font(R.font.manrope, FontWeight.Normal),
    Font(R.font.manrope, FontWeight.Medium),
    Font(R.font.manrope, FontWeight.SemiBold),
    Font(R.font.manrope, FontWeight.Bold),
)

// Used for every figure, so digits keep their width and do not jump while counting.
val Mono = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.SemiBold),
)

// The palette of the app. The Material color scheme is built from it, the extra colors
// (status, banners, tick bar) are read through Tally.colors.
@Immutable
class TallyColors(
    val dark: Boolean,
    val ground: Color,
    val surface: Color,
    val raised: Color,
    val line: Color,
    val outline: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val ok: Color,
    val warn: Color,
    val danger: Color,
    // The same three for text, darker in the light theme to stay readable.
    val okText: Color,
    val warnText: Color,
    val dangerText: Color,
    val tickOff: Color,
    val dangerBanner: Color,
    val dangerBannerText: Color,
    val dangerBannerIcon: Color,
    val warnBanner: Color,
    val warnBannerText: Color,
    val warnBannerIcon: Color,
) {
    // Green up to 75% of the limit, yellow up to 90%, red above.
    fun status(ratio: Double): Color = when {
        ratio < 0.75 -> ok
        ratio < 0.90 -> warn
        else -> danger
    }

    fun statusText(ratio: Double): Color = when {
        ratio < 0.75 -> okText
        ratio < 0.90 -> warnText
        else -> dangerText
    }
}

private val DarkColors = TallyColors(
    dark = true,
    ground = Color(0xFF0D1114),
    surface = Color(0xFF151B1F),
    raised = Color(0xFF1C2429),
    line = Color(0xFF28323A),
    outline = Color(0xFF3A4852),
    text = Color(0xFFE8EEF0),
    muted = Color(0xFF93A3AA),
    accent = Color(0xFF6FD0C2),
    ok = Color(0xFF5BC08C),
    warn = Color(0xFFF0B648),
    danger = Color(0xFFF0705F),
    okText = Color(0xFF5BC08C),
    warnText = Color(0xFFF0B648),
    dangerText = Color(0xFFF0705F),
    tickOff = Color(0xFF26313A),
    dangerBanner = Color(0xFF3A2A27),
    dangerBannerText = Color(0xFFFFD6CF),
    dangerBannerIcon = Color(0xFFFFB4A8),
    warnBanner = Color(0xFF2E2A1B),
    warnBannerText = Color(0xFFF5E2B0),
    warnBannerIcon = Color(0xFFF0B648),
)

private val LightColors = TallyColors(
    dark = false,
    ground = Color(0xFFF3F1EA),
    surface = Color(0xFFFFFFFF),
    raised = Color(0xFFE6E2D6),
    line = Color(0xFFE4E0D4),
    outline = Color(0xFFB8B3A4),
    text = Color(0xFF14201F),
    muted = Color(0xFF55666A),
    accent = Color(0xFF0F7C70),
    ok = Color(0xFF2E8B5A),
    warn = Color(0xFFC9861A),
    danger = Color(0xFFD14B3A),
    okText = Color(0xFF1F7A4B),
    warnText = Color(0xFF8F5E0F),
    dangerText = Color(0xFFB3362A),
    tickOff = Color(0xFFE2DED1),
    dangerBanner = Color(0xFFFBE4DF),
    dangerBannerText = Color(0xFF7A2A20),
    dangerBannerIcon = Color(0xFFB3362A),
    warnBanner = Color(0xFFF8EBCB),
    warnBannerText = Color(0xFF5E4308),
    warnBannerIcon = Color(0xFF8F5E0F),
)

private val LocalTallyColors = staticCompositionLocalOf { DarkColors }

object Tally {
    val colors: TallyColors
        @Composable
        @ReadOnlyComposable
        get() = LocalTallyColors.current
}

private fun TallyColors.toScheme(): ColorScheme =
    if (dark) {
        darkColorScheme(
            primary = accent,
            onPrimary = ground,
            primaryContainer = raised,
            onPrimaryContainer = text,
            secondary = accent,
            onSecondary = ground,
            secondaryContainer = raised,
            onSecondaryContainer = text,
            tertiary = warn,
            onTertiary = ground,
            tertiaryContainer = warnBanner,
            onTertiaryContainer = warnBannerText,
            background = ground,
            onBackground = text,
            surface = surface,
            onSurface = text,
            surfaceVariant = raised,
            onSurfaceVariant = muted,
            error = danger,
            onError = ground,
            errorContainer = dangerBanner,
            onErrorContainer = dangerBannerText,
            outline = outline,
            outlineVariant = line,
            surfaceContainerLowest = ground,
            surfaceContainerLow = surface,
            surfaceContainer = surface,
            surfaceContainerHigh = raised,
            surfaceContainerHighest = raised,
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = Color.White,
            primaryContainer = raised,
            onPrimaryContainer = text,
            secondary = accent,
            onSecondary = Color.White,
            secondaryContainer = raised,
            onSecondaryContainer = text,
            tertiary = warn,
            onTertiary = Color.White,
            tertiaryContainer = warnBanner,
            onTertiaryContainer = warnBannerText,
            background = ground,
            onBackground = text,
            surface = surface,
            onSurface = text,
            surfaceVariant = raised,
            onSurfaceVariant = muted,
            error = danger,
            onError = Color.White,
            errorContainer = dangerBanner,
            onErrorContainer = dangerBannerText,
            outline = outline,
            outlineVariant = line,
            surfaceContainerLowest = ground,
            surfaceContainerLow = surface,
            surfaceContainer = surface,
            surfaceContainerHigh = raised,
            surfaceContainerHighest = raised,
        )
    }

private val BaseTypography = Typography()

private val TallyTypography = Typography(
    displayLarge = BaseTypography.displayLarge.copy(fontFamily = Manrope),
    displayMedium = BaseTypography.displayMedium.copy(fontFamily = Manrope),
    displaySmall = BaseTypography.displaySmall.copy(fontFamily = Manrope),
    headlineLarge = BaseTypography.headlineLarge.copy(fontFamily = Manrope),
    headlineMedium = BaseTypography.headlineMedium.copy(
        fontFamily = Manrope,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineSmall = BaseTypography.headlineSmall.copy(fontFamily = Manrope),
    titleLarge = BaseTypography.titleLarge.copy(fontFamily = Manrope),
    titleMedium = BaseTypography.titleMedium.copy(fontFamily = Manrope, fontWeight = FontWeight.SemiBold),
    titleSmall = BaseTypography.titleSmall.copy(fontFamily = Manrope, fontWeight = FontWeight.SemiBold),
    bodyLarge = BaseTypography.bodyLarge.copy(fontFamily = Manrope, fontWeight = FontWeight.Medium),
    bodyMedium = BaseTypography.bodyMedium.copy(fontFamily = Manrope, fontWeight = FontWeight.Medium),
    bodySmall = BaseTypography.bodySmall.copy(fontFamily = Manrope),
    labelLarge = BaseTypography.labelLarge.copy(fontFamily = Manrope, fontWeight = FontWeight.SemiBold),
    labelMedium = BaseTypography.labelMedium.copy(fontFamily = Manrope),
    labelSmall = BaseTypography.labelSmall.copy(fontFamily = Manrope),
)

// Light or dark, from the setting. Also read by the activity to color the system bars.
@Composable
fun rememberDarkTheme(): Boolean {
    val context = LocalContext.current
    val settings by remember { SettingsStore.get(context).settings }.collectAsStateWithLifecycle()
    val system = isSystemInDarkTheme()

    return when (settings.themeMode) {
        ThemeMode.SYSTEM -> system
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
}

@Composable
fun TallyTheme(content: @Composable () -> Unit) {
    val colors = if (rememberDarkTheme()) DarkColors else LightColors

    CompositionLocalProvider(LocalTallyColors provides colors) {
        MaterialTheme(
            colorScheme = colors.toScheme(),
            typography = TallyTypography,
            content = content,
        )
    }
}