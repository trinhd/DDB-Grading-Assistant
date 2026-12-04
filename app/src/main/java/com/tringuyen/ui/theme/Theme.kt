package com.tringuyen.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.tringuyen.model.ThemeMode

private val DarkColorScheme = darkColorScheme(
    primary = PastelPinkPrimaryDark,
    onPrimary = Color(0xFF29071A),
    primaryContainer = PastelPinkContainerDark,
    onPrimaryContainer = Color(0xFFFCE7F3),
    secondary = PastelPurpleSecondaryDark,
    onSecondary = Color(0xFF1E0A38),
    secondaryContainer = PastelPurpleContainerDark,
    onSecondaryContainer = Color(0xFFF3E8FF),
    tertiary = Color(0xFFF0ABFC),
    onTertiary = Color(0xFF2B0938),
    tertiaryContainer = Color(0xFF3E154D),
    onTertiaryContainer = Color(0xFFFAE8FF),
    background = ObsidianBlack950,
    onBackground = LavenderText100,
    surface = ObsidianSurface900,
    onSurface = LavenderText100,
    surfaceVariant = ObsidianVariant800,
    onSurfaceVariant = LavenderText200,
    surfaceContainerLowest = Color(0xFF020104),
    surfaceContainerLow = ObsidianSurface900,
    surfaceContainer = ObsidianSurface850,
    surfaceContainerHigh = ObsidianVariant800,
    surfaceContainerHighest = Color(0xFF251D38),
    error = GradeRedWrong,
    onError = Color.White,
    errorContainer = GradeRedContainerDark,
    onErrorContainer = Color(0xFFFEE2E2),
    outline = ObsidianOutline700,
    outlineVariant = Color(0xFF261E38)
)

private val LightColorScheme = lightColorScheme(
    primary = PastelPinkPrimaryLight,
    onPrimary = Color.White,
    primaryContainer = PastelPinkContainerLight,
    onPrimaryContainer = Color(0xFF591237),
    secondary = PastelPurpleSecondaryLight,
    onSecondary = Color.White,
    secondaryContainer = PastelPurpleContainerLight,
    onSecondaryContainer = Color(0xFF3B1863),
    tertiary = Color(0xFFB366D9),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF8E8FF),
    onTertiaryContainer = Color(0xFF4A156B),
    background = PastelPinkBg50,
    onBackground = PlumText900,
    surface = PastelPinkSurface100,
    onSurface = PlumText900,
    surfaceVariant = PastelLavenderVariant100,
    onSurfaceVariant = PlumText700,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFF9FC),
    surfaceContainer = Color(0xFFFBF2F8),
    surfaceContainerHigh = PastelLavenderVariant100,
    surfaceContainerHighest = PastelLavenderContainer150,
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = GradeRedContainerLight,
    onErrorContainer = Color(0xFF991B1B),
    outline = PastelOutline300,
    outlineVariant = Color(0xFFEADCF2)
)

@Composable
fun DDBGradingTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
