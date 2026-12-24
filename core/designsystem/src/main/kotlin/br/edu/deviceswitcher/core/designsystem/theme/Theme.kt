package br.edu.deviceswitcher.core.designsystem.theme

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

private val BrandPrimary = Color(0xFF00677F)
private val BrandSecondary = Color(0xFF4B6269)
private val BrandTertiary = Color(0xFF5A5B7E)

private val LightScheme = lightColorScheme(
    primary = BrandPrimary,
    secondary = BrandSecondary,
    tertiary = BrandTertiary,
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF5FD4F4),
    secondary = Color(0xFFB2CBD3),
    tertiary = Color(0xFFC3C3EB),
)

val ControllableGreen = Color(0xFF2E7D32)

val PairingAmber = Color(0xFFB26A00)

val DestructiveRed = Color(0xFFB3261E)

@Composable
fun DeviceSwitcherTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),

    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

        darkTheme -> DarkScheme
        else -> LightScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = DeviceSwitcherTypography,
        content = content,
    )
}
