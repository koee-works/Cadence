package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Immutable
data class CadenceExtendedColors(
    val onTrackContainer: Color,
    val onTrackContent: Color,
    val dueSoonContainer: Color,
    val dueSoonContent: Color,
    val overdueContainer: Color,
    val overdueContent: Color,
    val waitingContainer: Color,
    val waitingContent: Color,
    val heroCardStart: Color,
    val heroCardEnd: Color,
    val heroContent: Color,
    val heroRingAccent: Color,
    val cardSurface: Color,
    val sectionSurface: Color,
    val cardBorder: Color,
)

private val LightExtendedColors = CadenceExtendedColors(
    onTrackContainer = Color(0xFFD5F0E6),
    onTrackContent = Color(0xFF0E4537),
    dueSoonContainer = Color(0xFFFFEAC4),
    dueSoonContent = Color(0xFF6B4200),
    overdueContainer = Color(0xFFFFDAD4),
    overdueContent = Color(0xFF8F2212),
    waitingContainer = Color(0xFFE4E2FF),
    waitingContent = Color(0xFF2D2F5E),
    heroCardStart = Color(0xFF234D42),
    heroCardEnd = Color(0xFF397062),
    heroContent = Color(0xFFFFFFFF),
    heroRingAccent = Color(0xFFBCECE0),
    cardSurface = Color(0xFFFFFFFF),
    sectionSurface = Color(0xFFFAF7F1),
    cardBorder = Color(0xFFE3DDD0),
)

private val DarkExtendedColors = CadenceExtendedColors(
    onTrackContainer = Color(0xFF144236),
    onTrackContent = Color(0xFF9BE3CE),
    dueSoonContainer = Color(0xFF4F3200),
    dueSoonContent = Color(0xFFFFD68A),
    overdueContainer = Color(0xFF5C1910),
    overdueContent = Color(0xFFFFB4A8),
    waitingContainer = Color(0xFF2D3059),
    waitingContent = Color(0xFFC8CAFF),
    heroCardStart = Color(0xFF17362E),
    heroCardEnd = Color(0xFF245245),
    heroContent = Color(0xFFFFFFFF),
    heroRingAccent = Color(0xFF9BE3CE),
    cardSurface = Color(0xFF212624),
    sectionSurface = Color(0xFF181C1A),
    cardBorder = Color(0xFF2F3633),
)

val LocalCadenceColors = staticCompositionLocalOf { LightExtendedColors }

internal val DarkColorScheme = darkColorScheme(
    primary = MintPrimaryDark,
    onPrimary = MintOnPrimaryDark,
    primaryContainer = MintPrimaryContainerDark,
    onPrimaryContainer = MintOnPrimaryContainerDark,
    secondary = ApricotSecondaryDark,
    onSecondary = ApricotOnSecondaryDark,
    secondaryContainer = ApricotSecondaryContainerDark,
    onSecondaryContainer = ApricotOnSecondaryContainerDark,
    tertiary = MoonTertiaryDark,
    onTertiary = MoonOnTertiaryDark,
    tertiaryContainer = MoonTertiaryContainerDark,
    onTertiaryContainer = MoonOnTertiaryContainerDark,
    background = CharcoalBackgroundDark,
    onBackground = CharcoalOnBackgroundDark,
    surface = CharcoalSurfaceDark,
    onSurface = CharcoalOnSurfaceDark,
    surfaceVariant = CharcoalSurfaceVariantDark,
    onSurfaceVariant = CharcoalOnSurfaceVariantDark,
    surfaceContainerLowest = CharcoalSurfaceContainerLowestDark,
    surfaceContainerLow = CharcoalSurfaceContainerLowDark,
    surfaceContainer = CharcoalSurfaceContainerDark,
    surfaceContainerHigh = CharcoalSurfaceContainerHighDark,
    surfaceContainerHighest = CharcoalSurfaceContainerHighestDark,
    outline = CharcoalOutlineDark,
    outlineVariant = CharcoalOutlineVariantDark,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
)

internal val LightColorScheme = lightColorScheme(
    primary = SagePrimaryLight,
    onPrimary = SageOnPrimaryLight,
    primaryContainer = SagePrimaryContainerLight,
    onPrimaryContainer = SageOnPrimaryContainerLight,
    secondary = TerracottaSecondaryLight,
    onSecondary = TerracottaOnSecondaryLight,
    secondaryContainer = TerracottaSecondaryContainerLight,
    onSecondaryContainer = TerracottaOnSecondaryContainerLight,
    tertiary = DuskTertiaryLight,
    onTertiary = DuskOnTertiaryLight,
    tertiaryContainer = DuskTertiaryContainerLight,
    onTertiaryContainer = DuskOnTertiaryContainerLight,
    background = LinenBackgroundLight,
    onBackground = LinenOnBackgroundLight,
    surface = LinenSurfaceLight,
    onSurface = LinenOnSurfaceLight,
    surfaceVariant = LinenSurfaceVariantLight,
    onSurfaceVariant = LinenOnSurfaceVariantLight,
    surfaceContainerLowest = LinenSurfaceContainerLowestLight,
    surfaceContainerLow = LinenSurfaceContainerLowLight,
    surfaceContainer = LinenSurfaceContainerLight,
    surfaceContainerHigh = LinenSurfaceContainerHighLight,
    surfaceContainerHighest = LinenSurfaceContainerHighestLight,
    outline = LinenOutlineLight,
    outlineVariant = LinenOutlineVariantLight,
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
)

val CadenceShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

enum class ThemePreference {
    SYSTEM,
    LIGHT,
    DARK,
}

@Composable
fun CadenceTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    dynamicColor: Boolean = false,
    animationStyle: AnimationStyle = AnimationStyle.AUTO,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themePreference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val baseExtended = if (darkTheme) DarkExtendedColors else LightExtendedColors
    val extendedColors = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        baseExtended.copy(
            cardSurface = if (darkTheme) colorScheme.surfaceContainerHigh else colorScheme.surfaceContainerLowest,
            sectionSurface = if (darkTheme) colorScheme.surfaceContainerLow else colorScheme.surfaceContainer,
            cardBorder = colorScheme.outlineVariant.copy(alpha = 0.45f),
        )
    } else {
        baseExtended
    }

    val motion = CadenceMotion.of(animationStyle, rememberSystemAnimationsOff())

    CompositionLocalProvider(
        LocalCadenceColors provides extendedColors,
        LocalCadenceMotion provides motion,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CadenceTypography,
            shapes = CadenceShapes,
            content = content,
        )
    }
}
