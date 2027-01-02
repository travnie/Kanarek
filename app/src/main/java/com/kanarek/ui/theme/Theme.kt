package com.kanarek.ui.theme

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
import com.kanarek.data.AppThemeMode

private val LightColors =
    lightColorScheme(
        primary = Accent,
        onPrimary = Color.White,
        primaryContainer = AccentContainer,
        onPrimaryContainer = LightText,
        secondary = Accent,
        onSecondary = Color.White,
        secondaryContainer = AccentContainer,
        onSecondaryContainer = LightText,
        tertiary = Signal,
        onTertiary = Color(0xFF3D2900),
        background = LightBg,
        onBackground = LightText,
        surface = LightSurface,
        onSurface = LightText,
        surfaceVariant = LightSurfaceMuted,
        onSurfaceVariant = LightTextMuted,
        outline = LightBorder,
        outlineVariant = LightBorder,
        // The roles Material would otherwise fill with its own purple.
        surfaceContainerLowest = LightSurface,
        surfaceContainerLow = LightSurface,
        surfaceContainer = LightSurfaceMuted,
        surfaceContainerHigh = LightSurfaceMuted,
        surfaceContainerHighest = LightSurfaceMuted,
        tertiaryContainer = Color(0xFFFFF0C7),
        onTertiaryContainer = Color(0xFF6B4A00),
        errorContainer = Color(0xFFFBE5E3),
        onErrorContainer = Color(0xFF9E1F18),
        inverseSurface = DarkSurfaceMuted,
        inverseOnSurface = DarkText,
        inversePrimary = AccentDark,
    )

private val DarkColors =
    darkColorScheme(
        primary = AccentDark,
        onPrimary = Color(0xFF00315C),
        primaryContainer = AccentContainerDark,
        onPrimaryContainer = DarkText,
        secondary = AccentDark,
        onSecondary = Color(0xFF00315C),
        secondaryContainer = AccentContainerDark,
        onSecondaryContainer = DarkText,
        tertiary = SignalDark,
        onTertiary = Color(0xFF422D00),
        background = DarkBg,
        onBackground = DarkText,
        surface = DarkSurface,
        onSurface = DarkText,
        surfaceVariant = DarkSurfaceMuted,
        onSurfaceVariant = DarkTextMuted,
        outline = DarkBorder,
        outlineVariant = DarkBorder,
        surfaceContainerLowest = DarkBg,
        surfaceContainerLow = DarkSurface,
        surfaceContainer = DarkSurfaceMuted,
        surfaceContainerHigh = DarkSurfaceMuted,
        surfaceContainerHighest = DarkSurfaceMuted,
        tertiaryContainer = Color(0xFF4A3800),
        onTertiaryContainer = Color(0xFFFFDEA6),
        errorContainer = Color(0xFF6E1B16),
        onErrorContainer = Color(0xFFFFDAD6),
        inverseSurface = LightSurfaceMuted,
        inverseOnSurface = LightText,
        inversePrimary = Accent,
    )

@Composable
fun KanarekTheme(
    mode: AppThemeMode = AppThemeMode.SYSTEM,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme =
        when (mode) {
            AppThemeMode.SYSTEM -> systemDark
            AppThemeMode.LIGHT -> false
            AppThemeMode.DARK -> true
        }
    val context = LocalContext.current
    val colorScheme =
        when {
            dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }

            darkTheme -> DarkColors
            else -> LightColors
        }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = KanarekTypography,
        shapes = KanarekShapes,
        content = content,
    )
}
