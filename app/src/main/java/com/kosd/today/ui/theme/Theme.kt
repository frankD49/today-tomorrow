package com.kosd.today.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF626D2F), onPrimary = Color.White,
    primaryContainer = Color(0xFFE4E8CA), onPrimaryContainer = Color(0xFF30351C),
    secondary = Color(0xFF626D2F), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE4E8CA), onSecondaryContainer = Color(0xFF30351C),
    background = Color(0xFFF8F7ED), surface = Color(0xFFF8F7ED), surfaceTint = Color(0xFF626D2F),
    surfaceContainerLowest = Color(0xFFFFFEF5), surfaceContainerLow = Color(0xFFF3F3E5),
    surfaceContainer = Color(0xFFEEEFDc), surfaceContainerHigh = Color(0xFFE8EBD5),
    surfaceContainerHighest = Color(0xFFE1E5CA), surfaceVariant = Color(0xFFE4E8CA),
    onBackground = Color(0xFF30351C), onSurface = Color(0xFF30351C),
    onSurfaceVariant = Color(0xFF5C6245), outline = Color(0xFF737B56), outlineVariant = Color(0xFFCBD2AD)
)
private val DarkColors = darkColorScheme(
    primary = Color(0xFFC4D18C), onPrimary = Color(0xFF252E10),
    primaryContainer = Color(0xFF353D23), onPrimaryContainer = Color(0xFFF2F3DF),
    secondary = Color(0xFFC4D18C), onSecondary = Color(0xFF252E10),
    secondaryContainer = Color(0xFF353D23), onSecondaryContainer = Color(0xFFF2F3DF),
    background = Color(0xFF202218), surface = Color(0xFF202218), surfaceTint = Color(0xFFC4D18C),
    surfaceContainerLowest = Color(0xFF15170F), surfaceContainerLow = Color(0xFF25291C),
    surfaceContainer = Color(0xFF2B3020), surfaceContainerHigh = Color(0xFF353D23),
    surfaceContainerHighest = Color(0xFF414A2C), surfaceVariant = Color(0xFF353D23),
    onBackground = Color(0xFFF2F3DF), onSurface = Color(0xFFF2F3DF),
    onSurfaceVariant = Color(0xFFBFC5A5), outline = Color(0xFF8F9971), outlineVariant = Color(0xFF515A37)
)

private val GrapeLightColors = LightColors.copy(
    primary = Color(0xFF713F8C), onPrimary = Color.White,
    primaryContainer = Color(0xFFEEDCF6), onPrimaryContainer = Color(0xFF321441),
    secondary = Color(0xFF79508B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFEADCF0), onSecondaryContainer = Color(0xFF382343),
    background = Color(0xFFFBF6FD), surface = Color(0xFFFBF6FD), surfaceTint = Color(0xFF713F8C),
    surfaceContainerLowest = Color(0xFFFFFBFF), surfaceContainerLow = Color(0xFFF6EDF9),
    surfaceContainer = Color(0xFFF0E5F5), surfaceContainerHigh = Color(0xFFEADCF0),
    surfaceContainerHighest = Color(0xFFE2D2EA), surfaceVariant = Color(0xFFEADCF0),
    onBackground = Color(0xFF302235), onSurface = Color(0xFF302235),
    onSurfaceVariant = Color(0xFF69576F), outline = Color(0xFF86718E), outlineVariant = Color(0xFFD5C2DD)
)
private val GrapeDarkColors = DarkColors.copy(
    primary = Color(0xFFDAB0EF), onPrimary = Color(0xFF402052),
    primaryContainer = Color(0xFF533064), onPrimaryContainer = Color(0xFFF4DEFF),
    secondary = Color(0xFFD5B8E1), onSecondary = Color(0xFF392444),
    secondaryContainer = Color(0xFF4C3658), onSecondaryContainer = Color(0xFFF1DCF8),
    background = Color(0xFF211825), surface = Color(0xFF211825), surfaceTint = Color(0xFFDAB0EF),
    surfaceContainerLowest = Color(0xFF180F1C), surfaceContainerLow = Color(0xFF291E2E),
    surfaceContainer = Color(0xFF302435), surfaceContainerHigh = Color(0xFF3C2D43),
    surfaceContainerHighest = Color(0xFF483750), surfaceVariant = Color(0xFF4C3658),
    onBackground = Color(0xFFF4EAF8), onSurface = Color(0xFFF4EAF8),
    onSurfaceVariant = Color(0xFFD0BBD9), outline = Color(0xFFA58BAF), outlineVariant = Color(0xFF634B6E)
)

@Composable
fun TodayTheme(darkTheme: Boolean = isSystemInDarkTheme(), timeManager: Boolean = false, content: @Composable () -> Unit) {
    val colors = if (timeManager) { if (darkTheme) GrapeDarkColors else GrapeLightColors }
        else { if (darkTheme) DarkColors else LightColors }
    MaterialTheme(colorScheme = colors, typography = Typography, content = content)
}
