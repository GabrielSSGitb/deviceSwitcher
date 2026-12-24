package br.edu.deviceswitcher.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.edu.deviceswitcher.core.designsystem.theme.ControllableGreen
import br.edu.deviceswitcher.core.designsystem.theme.MonoLabel
import br.edu.deviceswitcher.core.designsystem.theme.PairingAmber
import br.edu.deviceswitcher.core.model.DiscoveredDevice
import br.edu.deviceswitcher.core.model.ProximityBand

/**
 * Cartao de um dispositivo na lista.
 *
 * ## O que o cartao precisa responder de relance
 * 1. **O que e isto?** - icone + nome + "Windows 11 - Dell OptiPlex"
 * 2. **Onde esta?** - faixa de proximidade, em metros quando houver medida
 * 3. **Da para controlar?** - o ponto colorido a direita
 *
 * O selo de confianca aparece **apenas** quando a identificacao e fraca. Mostrar
 * "92% de certeza" em tudo transformaria a informacao em ruido; mostrar "pode estar
 * errado" so quando esta mesmo incerto preserva o significado do aviso.
 */
@Composable
fun DeviceCard(
    device: DiscoveredDevice,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = accessibilityLabel(device) },
        colors = CardDefaults.cardColors(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(
                imageVector = DeviceVisuals.iconFor(device.identity.kind),
                contentDescription = null,
                modifier = Modifier.size(32.dp),
                tint = MaterialTheme.colorScheme.primary,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = device.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = device.identity.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = proximityLabel(device),
                    style = MonoLabel,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!device.identity.isConfident && device.identity.osFamily.name != "UNKNOWN") {
                    Text(
                        text = "Identificacao provavel",
                        style = MaterialTheme.typography.labelSmall,
                        color = PairingAmber,
                    )
                }
            }

            ControlIndicator(device)
        }
    }
}

@Composable
private fun ControlIndicator(device: DiscoveredDevice) {
    val (color, description) = when {
        device.endpoints.any { !it.requiresPairing } ->
            ControllableGreen to "Controlavel agora"

        device.isControllable -> PairingAmber to "Precisa de pareamento"

        else -> MaterialTheme.colorScheme.surfaceVariant to "Sem controle disponivel"
    }

    Box(
        modifier = Modifier
            .size(12.dp)
            .background(color, CircleShape)
            .semantics { contentDescription = description },
    )
}

private fun proximityLabel(device: DiscoveredDevice): String {
    val distance = device.signal.estimatedDistanceMeters
    val band = device.signal.proximity.label
    return when {
        distance != null -> "$band  ~${formatMeters(distance)}"
        device.ipAddress != null -> "$band  ${device.ipAddress}"
        else -> band
    }
}

/** Abaixo de 10 m uma casa decimal ajuda; acima disso o erro do RSSI torna isso teatro. */
private fun formatMeters(meters: Double): String =
    if (meters < 10.0) String.format("%.1f m", meters) else "${meters.toInt()} m"

private fun accessibilityLabel(device: DiscoveredDevice): String = buildString {
    append(device.displayName)
    append(", ").append(device.identity.summary)
    if (device.signal.proximity != ProximityBand.UNKNOWN) {
        append(", ").append(device.signal.proximity.label)
    }
    append(
        if (device.isControllable) ", pode ser controlado" else ", sem opcoes de controle",
    )
}
