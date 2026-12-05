package com.oforomar.radiorecorder.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import com.oforomar.radiorecorder.ui.theme.AppTheme
import com.oforomar.radiorecorder.ui.theme.RadioMinimalTheme
import com.oforomar.radiorecorder.ui.theme.semibold

/**
 * Minimal recessed tonal input field (`surfaceLow` fill, zero heavy outline box).
 * Supports optional LTR direction for URLs/tokens, leading icon, clear button, and inline error state.
 */
@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    supportingText: String? = null,
    isError: Boolean = false,
    singleLine: Boolean = true,
    ltr: Boolean = false,
    leadingIcon: ImageVector? = null,
    showClearButton: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val r = AppTheme.radius
    val sz = AppTheme.sizes
    val t = AppTheme.type

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(s.sm),
    ) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                style = t.secondary.semibold(),
                color = if (isError) c.error else c.textSecondary,
            )
        }

        val fieldContent: @Composable () -> Unit = {
            TextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = placeholder?.let {
                    { Text(it, style = t.body, color = c.textTertiary) }
                },
                leadingIcon = leadingIcon?.let { icon ->
                    {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (isError) c.error else c.textSecondary,
                            modifier = Modifier.size(sz.iconMd),
                        )
                    }
                },
                trailingIcon = when {
                    trailing != null -> trailing
                    showClearButton && value.isNotEmpty() -> {
                        {
                            IconButton(
                                onClick = { onValueChange("") },
                                modifier = Modifier.size(sz.minTouchTarget),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "مسح النص",
                                    tint = c.textSecondary,
                                )
                            }
                        }
                    }
                    else -> null
                },
                singleLine = singleLine,
                isError = isError,
                textStyle = t.body.copy(color = c.textPrimary),
                shape = r.mdShape,
                visualTransformation = visualTransformation,
                keyboardOptions = keyboardOptions,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = if (isError) c.errorSoft else c.surfaceLow,
                    unfocusedContainerColor = if (isError) c.errorSoft else c.surfaceLow,
                    errorContainerColor = c.errorSoft,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    errorIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    cursorColor = c.accent,
                    errorCursorColor = c.error,
                    focusedTextColor = c.textPrimary,
                    unfocusedTextColor = c.textPrimary,
                    errorTextColor = c.onErrorSoft,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (ltr) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                fieldContent()
            }
        } else {
            fieldContent()
        }

        if (!supportingText.isNullOrBlank()) {
            Text(
                text = supportingText,
                style = t.caption,
                color = if (isError) c.error else c.textSecondary,
            )
        }
    }
}

@Preview(name = "AppTextField — Light", showBackground = true, widthDp = 390)
@Composable
private fun AppTextFieldLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        Column(
            modifier = Modifier.background(AppTheme.colors.background).padding(AppTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(AppTheme.spacing.lg),
        ) {
            AppTextField(
                value = "قرآن الفجر",
                onValueChange = {},
                placeholder = "ابحث عن برنامج…",
                leadingIcon = Icons.Default.Search,
                showClearButton = true,
            )
            AppTextField(
                value = "",
                onValueChange = {},
                label = "اسم البرنامج",
                placeholder = "مثال: قرآن الفجر",
                supportingText = "اكتب اسماً للبرنامج",
                isError = true,
            )
        }
    }
}

@Preview(
    name = "AppTextField — Dark",
    showBackground = true,
    widthDp = 390,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun AppTextFieldDarkPreview() {
    RadioMinimalTheme(darkTheme = true) {
        Column(
            modifier = Modifier.background(AppTheme.colors.background).padding(AppTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(AppTheme.spacing.lg),
        ) {
            AppTextField(
                value = "https://radio.omarhomelab.uk",
                onValueChange = {},
                label = "رابط الخادم",
                ltr = true,
            )
            AppTextField(
                value = "",
                onValueChange = {},
                label = "اسم البرنامج",
                supportingText = "اكتب اسماً للبرنامج",
                isError = true,
            )
        }
    }
}

@Preview(name = "AppTextField — 1.3x", showBackground = true, widthDp = 390, fontScale = 1.3f)
@Composable
private fun AppTextFieldLargeFontPreview() {
    RadioMinimalTheme(darkTheme = false) {
        Column(
            modifier = Modifier.background(AppTheme.colors.background).padding(AppTheme.spacing.lg),
        ) {
            AppTextField(
                value = "قرآن الفجر",
                onValueChange = {},
                label = "اسم البرنامج",
                supportingText = "يُحفظ التسجيل بهذا الاسم",
            )
        }
    }
}
