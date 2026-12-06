package com.qingyue.reader.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.qingyue.reader.data.model.AppThemeMode
import com.qingyue.reader.data.model.ReaderTheme

@Immutable
data class AppleColors(
    val background: Color,
    val card: Color,
    val secondaryCard: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val tertiaryText: Color,
    val separator: Color,
    val accent: Color,
    val accentBlue: Color,
    val pillFill: Color,
    val navBarGlass: Color,
    val isDark: Boolean
)

private val AppleLightColors = AppleColors(
    background = Color(0xFFF2F2F7),
    card = Color(0xFFFFFFFF),
    secondaryCard = Color(0xFFF9F9FB),
    primaryText = Color(0xFF1C1C1E),
    secondaryText = Color(0xFF6E6E73),
    tertiaryText = Color(0xFFAEAEB2),
    separator = Color(0xFFE5E5EA),
    accent = Color(0xFFB84A44),
    accentBlue = Color(0xFF007AFF),
    pillFill = Color(0xFFE9E9EE),
    navBarGlass = Color(0xFFFFFFFF),
    isDark = false
)

private val AppleDarkColors = AppleColors(
    background = Color(0xFF000000),
    card = Color(0xFF1C1C1E),
    secondaryCard = Color(0xFF2C2C2E),
    primaryText = Color(0xFFF2F2F7),
    secondaryText = Color(0xFF98989F),
    tertiaryText = Color(0xFF636366),
    separator = Color(0xFF2C2C2E),
    accent = Color(0xFFD66A63),
    accentBlue = Color(0xFF0A84FF),
    pillFill = Color(0xFF2C2C2E),
    navBarGlass = Color(0xFF18181A),
    isDark = true
)

val LocalAppleColors = staticCompositionLocalOf { AppleLightColors }

@Immutable
data class ReaderPalette(
    val theme: ReaderTheme,
    val background: Color,
    val text: Color,
    val secondaryText: Color,
    val divider: Color,
    val barBackground: Color,
    val controlPill: Color,
    val isDark: Boolean
)

fun readerPaletteFor(theme: ReaderTheme): ReaderPalette = when (theme) {
    ReaderTheme.WHITE -> ReaderPalette(
        theme = ReaderTheme.WHITE,
        background = Color(0xFFFFFFFF),
        text = Color(0xFF1D1D1F),
        secondaryText = Color(0xFF6E6E73),
        divider = Color(0xFFECECEF),
        barBackground = Color(0xFFF8F8FA),
        controlPill = Color(0xFFEEEEF0),
        isDark = false
    )
    ReaderTheme.GREEN -> ReaderPalette(
        theme = ReaderTheme.GREEN,
        background = Color(0xFFE5EFE3),
        text = Color(0xFF1E2E22),
        secondaryText = Color(0xFF526856),
        divider = Color(0xFFCFE0CC),
        barBackground = Color(0xFFDCEAD9),
        controlPill = Color(0xFFD0E1CD),
        isDark = false
    )
    ReaderTheme.BLACK -> ReaderPalette(
        theme = ReaderTheme.BLACK,
        background = Color(0xFF000000),
        text = Color(0xFFC8C8CC),
        secondaryText = Color(0xFF6E6E73),
        divider = Color(0xFF1C1C1E),
        barBackground = Color(0xFF141416),
        controlPill = Color(0xFF242428),
        isDark = true
    )
}

private val QingYueTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 32.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp
    ),
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontSize = 17.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    )
)

@Composable
fun QingYueTheme(
    appThemeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val isDark = when (appThemeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    val appleColors = if (isDark) AppleDarkColors else AppleLightColors
    val m3Scheme = if (isDark) {
        darkColorScheme(
            primary = appleColors.accent,
            secondary = appleColors.accentBlue,
            background = appleColors.background,
            surface = appleColors.card,
            surfaceVariant = appleColors.secondaryCard,
            onPrimary = Color.White,
            onBackground = appleColors.primaryText,
            onSurface = appleColors.primaryText,
            onSurfaceVariant = appleColors.secondaryText,
            outline = appleColors.separator
        )
    } else {
        lightColorScheme(
            primary = appleColors.accent,
            secondary = appleColors.accentBlue,
            background = appleColors.background,
            surface = appleColors.card,
            surfaceVariant = appleColors.secondaryCard,
            onPrimary = Color.White,
            onBackground = appleColors.primaryText,
            onSurface = appleColors.primaryText,
            onSurfaceVariant = appleColors.secondaryText,
            outline = appleColors.separator
        )
    }

    androidx.compose.runtime.CompositionLocalProvider(LocalAppleColors provides appleColors) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = QingYueTypography,
            content = content
        )
    }
}
