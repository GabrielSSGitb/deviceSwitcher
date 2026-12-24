package br.edu.deviceswitcher.core.designsystem.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Radar animado mostrado enquanto a varredura roda.
 *
 * E decorativo de proposito: a posicao angular dos pontos **nao** representa direcao.
 * O app nao tem como saber de que lado esta um aparelho - nem BLE nem Wi-Fi dao
 * angulo, so intensidade de sinal. Desenhar pontos em direcoes especificas seria
 * inventar informacao.
 *
 * O que o radar comunica de verdade e: a varredura esta rodando, e os aneis
 * correspondem as faixas de distancia de [ProximityBand].
 */
@Composable
fun RadarSweep(
    isScanning: Boolean,
    modifier: Modifier = Modifier,
    diameter: androidx.compose.ui.unit.Dp = 220.dp,
) {
    val transition = rememberInfiniteTransition(label = "radar")
    val sweepAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = SWEEP_DURATION_MILLIS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sweep",
    )

    val ringColor = MaterialTheme.colorScheme.primary
    val sweepColor = MaterialTheme.colorScheme.primary

    Box(modifier = modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(diameter)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = size.minDimension / 2f

            repeat(RING_COUNT) { index ->
                drawCircle(
                    color = ringColor.copy(alpha = RING_ALPHA),
                    radius = maxRadius * (index + 1) / RING_COUNT,
                    center = center,
                    style = Stroke(width = RING_STROKE_PX),
                )
            }

            if (isScanning) {
                // Gradiente varrido: forte na borda de ataque, desaparecendo atras.
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            sweepColor.copy(alpha = 0f),
                            sweepColor.copy(alpha = SWEEP_ALPHA),
                        ),
                        center = center,
                    ),
                    startAngle = sweepAngle,
                    sweepAngle = SWEEP_ARC_DEGREES,
                    useCenter = true,
                )
            }
        }
    }
}

private const val SWEEP_DURATION_MILLIS = 2_600
private const val RING_COUNT = 3
private const val RING_ALPHA = 0.25f
private const val RING_STROKE_PX = 2f
private const val SWEEP_ALPHA = 0.30f
private const val SWEEP_ARC_DEGREES = 70f
