package com.oforomar.radiorecorder.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.oforomar.radiorecorder.R

/** Single clean Arabic sans-serif family across the entire app. */
val AppFontFamily = FontFamily(
    Font(R.font.ibm_plex_sans_arabic_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_arabic_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_sans_arabic_semibold, FontWeight.SemiBold),
    Font(R.font.ibm_plex_sans_arabic_bold, FontWeight.Bold),
)

/**
 * Disciplined 5-level typography scale tuned for Arabic legibility and diacritic clearance.
 *
 * Levels:
 * 1. [screenTitle]  — Screen headings, empty-state titles, and tabular broadcast times
 * 2. [sectionTitle] — Section headers and card titles
 * 3. [body]         — Primary readable copy and button labels
 * 4. [secondary]    — Metadata, dates, subtitles, helper copy
 * 5. [caption]      — Compact pills, chips, and fine status labels
 */
@Immutable
data class AppTypography(
    val screenTitle: TextStyle = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 36.sp,
    ),
    val sectionTitle: TextStyle = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 26.sp,
    ),
    val body: TextStyle = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 25.sp,
    ),
    val secondary: TextStyle = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
    ),
    val caption: TextStyle = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 18.sp,
    ),
) {
    /** Maps our 5-level scale onto Material 3 typography slots for consistent defaults. */
    fun toMaterialTypography(): Typography = Typography(
        displaySmall = screenTitle.tabular(),
        headlineMedium = screenTitle,
        headlineSmall = screenTitle,
        titleLarge = sectionTitle.copy(fontWeight = FontWeight.Bold),
        titleMedium = sectionTitle,
        titleSmall = body.semibold(),
        bodyLarge = body,
        bodyMedium = secondary,
        bodySmall = caption,
        labelLarge = body.semibold(),
        labelMedium = secondary.medium(),
        labelSmall = caption,
    )
}

/** Enables tabular numerals (`tnum`) so timers, broadcast times, counts, and dates never jitter. */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

/** Emphasized medium weight variant without breaking the 5-level size hierarchy. */
fun TextStyle.medium(): TextStyle = copy(fontWeight = FontWeight.Medium)

/** Emphasized semibold weight variant (e.g. button labels and highlighted metadata). */
fun TextStyle.semibold(): TextStyle = copy(fontWeight = FontWeight.SemiBold)

val LocalAppTypography = staticCompositionLocalOf { AppTypography() }
