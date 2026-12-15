package com.android.wave.ui.theme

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.android.wave.data.Settings

// Fallback palette for devices without dynamic color: sea teal on near black
private val DarkColors = darkColorScheme(
    primary = Color(0xFF4DD8E6),
    onPrimary = Color(0xFF00363D),
    primaryContainer = Color(0xFF004F58),
    onPrimaryContainer = Color(0xFF97F0FF),
    secondary = Color(0xFFB1CBD0),
    onSecondary = Color(0xFF1C3438),
    secondaryContainer = Color(0xFF334B4F),
    onSecondaryContainer = Color(0xFFCDE7EC),
    tertiary = Color(0xFFB9C6EA),
    background = Color(0xFF121212),
    onBackground = Color(0xFFDEE3E5),
    surface = Color(0xFF121212),
    onSurface = Color(0xFFDEE3E5),
    surfaceVariant = Color(0xFF232A2C),
    onSurfaceVariant = Color(0xFFBFC8CA),
    surfaceContainerLowest = Color(0xFF0C0C0C),
    surfaceContainerLow = Color(0xFF181818),
    surfaceContainer = Color(0xFF1E1E1E),
    surfaceContainerHigh = Color(0xFF282828),
    surfaceContainerHighest = Color(0xFF333333),
    outline = Color(0xFF899294),
    outlineVariant = Color(0xFF3F484A),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF006874),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF97F0FF),
    onPrimaryContainer = Color(0xFF001F24),
    secondary = Color(0xFF4A6267),
    secondaryContainer = Color(0xFFCDE7EC),
    background = Color(0xFFFAFDFD),
    surface = Color(0xFFFAFDFD),
)

private val WaveTypography = Typography().let { base ->
    base.copy(
        headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.Bold),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = TextStyle(
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp,
        ),
    )
}

/**
 * Whether the app should be dark with these settings.
 */
@Composable
fun Settings.Values.isDark(): Boolean = when (themeMode) {
    Settings.ThemeMode.SYSTEM -> isSystemInDarkTheme()
    Settings.ThemeMode.DARK -> true
    Settings.ThemeMode.LIGHT -> false
}

@Composable
fun WaveTheme(
    settings: Settings.Values,
    content: @Composable () -> Unit,
) {
    val dark = settings.isDark()
    val context = LocalContext.current

    val base: ColorScheme = when {
        settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> when (dark) {
            true -> dynamicDarkColorScheme(context)
            false -> dynamicLightColorScheme(context)
        }

        dark -> DarkColors
        else -> LightColors
    }

    val colorScheme = when (dark && settings.pureBlack) {
        true -> base.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF0A0A0A),
        )

        false -> base
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = WaveTypography,
        content = content,
    )
}
