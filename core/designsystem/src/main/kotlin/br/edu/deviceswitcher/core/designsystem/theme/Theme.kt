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

/**
 * Tema do app.
 *
 * A paleta gira em torno de azul-petroleo para a identidade e de tres cores semanticas
 * fixas - verde, ambar e vermelho - que indicam, respectivamente, "controlavel agora",
 * "precisa de pareamento" e "acao destrutiva". Essas tres nao entram no Material You:
 * se a cor de "desligar" mudasse conforme o papel de parede do usuario, o aviso
 * perderia o sentido.
 */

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

/** Verde: o app consegue executar a acao agora, sem passo extra. */
val ControllableGreen = Color(0xFF2E7D32)

/** Ambar: existe um caminho, mas falta parear ou autorizar. */
val PairingAmber = Color(0xFFB26A00)

/** Vermelho: acao destrutiva - desligar, reiniciar. */
val DestructiveRed = Color(0xFFB3261E)

@Composable
fun DeviceSwitcherTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    /**
     * Material You usa as cores do papel de parede (Android 12+). Fica ligado por
     * padrao porque a maior parte da interface e neutra; so os estados semanticos
     * acima ficam de fora.
     */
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
