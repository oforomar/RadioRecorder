package com.oforomar.radiorecorder.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oforomar.radiorecorder.R

val RecordRed = Color(0xFFC62828)

/** Semantic broadcast/live color roles kept distinct from destructive error colors. */
@Immutable
data class RadioColors(
    val liveRed: Color,
    val onLiveRed: Color,
    val liveSurface: Color,
    val onLiveSurface: Color,
    val liveBorder: Color,
    val liveTrack: Color,
)

private val LightRadioColors = RadioColors(
    liveRed = Color(0xFFC62828),
    onLiveRed = Color.White,
    liveSurface = Color(0xFFFDF2F1),
    onLiveSurface = Color(0xFF4E1212),
    liveBorder = Color(0xFFE5A49E),
    liveTrack = Color(0xFFF3CFCB),
)

private val DarkRadioColors = RadioColors(
    liveRed = Color(0xFFEF5350),
    onLiveRed = Color.White,
    liveSurface = Color(0xFF2B1818),
    onLiveSurface = Color(0xFFFCDADA),
    liveBorder = Color(0xFF7A3533),
    liveTrack = Color(0xFF4A2525),
)

val LocalRadioColors = staticCompositionLocalOf { LightRadioColors }

private val Light = lightColorScheme(
    primary = Color(0xFF0F5B4A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD4EDE4),
    onPrimaryContainer = Color(0xFF04261E),
    secondary = Color(0xFF8A6D1F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF6E9C4),
    onSecondaryContainer = Color(0xFF2D2100),
    background = Color(0xFFFBF8F1),
    onBackground = Color(0xFF1A1D19),
    surface = Color(0xFFFBF8F1),
    onSurface = Color(0xFF1A1D19),
    surfaceVariant = Color(0xFFEAE5D9),
    onSurfaceVariant = Color(0xFF4A4F46),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F2E8),
    surfaceContainer = Color(0xFFEFEAE0),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFE6E0D3),
    outline = Color(0xFF7A7F74),
    outlineVariant = Color(0xFFD8D3C5),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFDE8E6),
    onErrorContainer = Color(0xFF410E0B),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF7FD4BC),
    onPrimary = Color(0xFF00382C),
    primaryContainer = Color(0xFF12483B),
    onPrimaryContainer = Color(0xFFD4EDE4),
    secondary = Color(0xFFE5C97B),
    onSecondary = Color(0xFF3B2D00),
    secondaryContainer = Color(0xFF4A3A10),
    onSecondaryContainer = Color(0xFFF6E9C4),
    background = Color(0xFF111412),
    onBackground = Color(0xFFE6E6DF),
    surface = Color(0xFF111412),
    onSurface = Color(0xFFE6E6DF),
    surfaceVariant = Color(0xFF282E29),
    onSurfaceVariant = Color(0xFFB4B8AE),
    surfaceContainerLowest = Color(0xFF0C0F0D),
    surfaceContainerLow = Color(0xFF171B18),
    surfaceContainer = Color(0xFF1D221E),
    surfaceContainerHigh = Color(0xFF232925),
    surfaceContainerHighest = Color(0xFF2D342F),
    outline = Color(0xFF848A80),
    outlineVariant = Color(0xFF333A34),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF4A1A18),
    onErrorContainer = Color(0xFFF9DEDC),
)

val UiFontFamily = FontFamily(
    Font(R.font.ibm_plex_sans_arabic_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_arabic_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_sans_arabic_semibold, FontWeight.SemiBold),
    Font(R.font.ibm_plex_sans_arabic_bold, FontWeight.Bold),
)

/** Editorial Arabic serif used sparingly for the app masthead and empty-state hero. */
val DisplayFontFamily = FontFamily(
    Font(R.font.amiri_bold, FontWeight.Bold),
)

/**
 * Arabic-first type scale with clear hierarchy contrast, generous line heights for
 * diacritics, and tabular numerals on clock displays.
 */
private val BigType = Typography(
    displaySmall = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        fontFeatureSettings = "tnum",
    ),
    headlineSmall = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 34.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 32.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 26.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 17.sp,
        lineHeight = 26.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 23.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)

private val RadioShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun RadioTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val radioColors = if (darkTheme) DarkRadioColors else LightRadioColors
    MaterialTheme(
        colorScheme = if (darkTheme) Dark else Light,
        typography = BigType,
        shapes = RadioShapes,
    ) {
        // The whole app is Arabic, whatever the phone's language is.
        CompositionLocalProvider(
            LocalLayoutDirection provides LayoutDirection.Rtl,
            LocalRadioColors provides radioColors,
            content = content,
        )
    }
}
