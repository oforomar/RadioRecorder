package com.oforomar.radiorecorder.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

/** Fixed 4dp/8dp spacing rhythm used across the entire UI. */
@Immutable
data class AppSpacing(
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
)

/** Fixed corner radius scale. */
@Immutable
data class AppRadius(
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val pill: Dp = 999.dp,
) {
    val smShape = RoundedCornerShape(sm)
    val mdShape = RoundedCornerShape(md)
    val lgShape = RoundedCornerShape(lg)
    val xlShape = RoundedCornerShape(xl)
    val pillShape = RoundedCornerShape(pill)
}

/** Standard touch-target and control size tokens so screens never hardcode dp. */
@Immutable
data class AppSizes(
    val minTouchTarget: Dp = 48.dp,
    val buttonHeight: Dp = 52.dp,
    val primaryButtonHeight: Dp = 56.dp,
    val iconSm: Dp = 18.dp,
    val iconMd: Dp = 22.dp,
    val iconLg: Dp = 28.dp,
    val heroBadge: Dp = 64.dp,
    val hairline: Dp = 1.dp,
    val progressHeight: Dp = 4.dp,
    val fabBottomClearance: Dp = 104.dp,
)

/**
 * Subtle warm Cairo-radio neutrals (90% of every screen) paired with one single
 * Cairo Emerald accent and two semantic colors (error, success).
 *
 * Groups separate by tonal surface steps + whitespace — no card borders.
 */
@Immutable
data class AppColors(
    val isDark: Boolean,
    // 4 neutral surface levels (canvas -> recessed -> elevated card -> floating bar/sheet)
    val background: Color,
    val surfaceLow: Color,
    val surface: Color,
    val surfaceHigh: Color,
    // Neutral text & subtle divider
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val divider: Color,
    // Single accent: Cairo Emerald
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val onAccentSoft: Color,
    // Semantic 1: Error
    val error: Color,
    val onError: Color,
    val errorSoft: Color,
    val onErrorSoft: Color,
    // Semantic 2: Success
    val success: Color,
    val onSuccess: Color,
    val successSoft: Color,
    val onSuccessSoft: Color,
)

val LightAppColors = AppColors(
    isDark = false,
    background = Color(0xFFF6F3EB),    // Warm Cairo parchment canvas
    surfaceLow = Color(0xFFEEEAE0),    // Recessed inputs, chips, quiet wells
    surface = Color(0xFFFFFFFF),       // Crisp white cards lifted tonally off parchment
    surfaceHigh = Color(0xFFFCFBF7),   // Floating bars & bottom sheets
    textPrimary = Color(0xFF171A17),   // Warm charcoal ink (>= 15:1)
    textSecondary = Color(0xFF595F56), // Muted olive-slate (>= 6:1)
    textTertiary = Color(0xFF7D837A),  // Captions & placeholders
    divider = Color(0xFFE5E0D5),       // Hairline divider only where strictly needed
    accent = Color(0xFF0E5A49),        // Cairo Emerald
    onAccent = Color(0xFFFFFFFF),
    accentSoft = Color(0xFFDCEEE7),    // Selected chips / active rows
    onAccentSoft = Color(0xFF07362B),
    error = Color(0xFFB83227),
    onError = Color(0xFFFFFFFF),
    errorSoft = Color(0xFFFAE8E6),
    onErrorSoft = Color(0xFF5D150F),
    success = Color(0xFF1A6B47),
    onSuccess = Color(0xFFFFFFFF),
    successSoft = Color(0xFFDFEFE6),
    onSuccessSoft = Color(0xFF0B3B25),
)

val DarkAppColors = AppColors(
    isDark = true,
    background = Color(0xFF101311),    // Deep warm olive-charcoal canvas
    surfaceLow = Color(0xFF171B18),    // Recessed inputs & wells
    surface = Color(0xFF1D221E),       // Elevated cards (clean tonal step, zero borders)
    surfaceHigh = Color(0xFF252B26),   // Floating bars & bottom sheets
    textPrimary = Color(0xFFECEBE4),   // Warm paper white (>= 14:1)
    textSecondary = Color(0xFFA7AEA4), // Calm muted sage-gray (>= 7:1)
    textTertiary = Color(0xFF777E75),  // Captions & placeholders
    divider = Color(0xFF2B322C),
    accent = Color(0xFF76CEB5),        // Luminous soft Cairo Emerald
    onAccent = Color(0xFF043227),
    accentSoft = Color(0xFF173A30),
    onAccentSoft = Color(0xFFCDEEE4),
    error = Color(0xFFF08A82),
    onError = Color(0xFF4F110C),
    errorSoft = Color(0xFF3A1B19),
    onErrorSoft = Color(0xFFFCDAD7),
    success = Color(0xFF78D0A3),
    onSuccess = Color(0xFF06371E),
    successSoft = Color(0xFF163525),
    onSuccessSoft = Color(0xFFCFEFE0),
)

/** Shared physical spring animation specs. */
object AppMotion {
    fun <T> standardSpring() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )

    fun <T> snappySpring() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium,
    )

    fun slideSpring() = spring<IntOffset>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )
}

val LocalAppColors = staticCompositionLocalOf { LightAppColors }
val LocalAppSpacing = staticCompositionLocalOf { AppSpacing() }
val LocalAppRadius = staticCompositionLocalOf { AppRadius() }
val LocalAppSizes = staticCompositionLocalOf { AppSizes() }
