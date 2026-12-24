package br.edu.deviceswitcher.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.edu.deviceswitcher.discovery.api.ScanConfig

/**
 * Ajustes da varredura.
 *
 * Cada controle traz, embaixo, a explicacao do que ele troca por que - "mais alcance
 * custa mais tempo", "sondar portas identifica melhor mas e mais barulhento na rede".
 * Sem isso, mexer nos valores vira tentativa e erro.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val config = uiState.config

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Ajustes de varredura") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SettingsSection(title = "Alcance e tempo") {
                SliderSetting(
                    label = "Raio de interesse",
                    value = config.radiusMeters.toFloat(),
                    valueRange = ScanConfig.MIN_RADIUS_METERS.toFloat()..
                        ScanConfig.MAX_RADIUS_METERS.toFloat(),
                    display = "${config.radiusMeters.toInt()} m",
                    explanation = "Vale para Bluetooth e BLE, onde existe RSSI. Dispositivos " +
                        "achados por rede nao tem distancia medivel e nunca sao cortados por " +
                        "este filtro.",
                    onValueChange = viewModel::setRadius,
                )

                SliderSetting(
                    label = "Duracao da varredura",
                    value = config.durationMillis / SettingsViewModel.MILLIS_PER_SECOND,
                    valueRange = MIN_DURATION_SECONDS..MAX_DURATION_SECONDS,
                    display = "${config.durationMillis / 1000} s",
                    explanation = "Um inquiry Bluetooth sozinho leva cerca de 12 s. Abaixo " +
                        "disso, aparelhos Bluetooth tendem a ficar de fora.",
                    onValueChange = viewModel::setDurationSeconds,
                )

                SliderSetting(
                    label = "Expoente de perda de propagacao",
                    value = config.pathLossExponent.toFloat(),
                    valueRange = MIN_PATH_LOSS..MAX_PATH_LOSS,
                    display = String.format("%.1f", config.pathLossExponent),
                    explanation = "2,0 = espaco livre; 2,7 = casa ou sala de aula; 4,0 = muitas " +
                        "paredes. Calibra a conversao de RSSI em metros.",
                    onValueChange = viewModel::setPathLossExponent,
                )
            }

            SettingsSection(title = "Varredura de rede") {
                SwitchSetting(
                    label = "Sondar portas TCP",
                    checked = config.probePorts,
                    explanation = "Desligado, a varredura fica mais rapida e discreta, mas o app " +
                        "perde a identificacao de sistema operacional e os endpoints de controle.",
                    onCheckedChange = viewModel::setProbePorts,
                )

                SliderSetting(
                    label = "Tempo limite por porta",
                    value = config.portConnectTimeoutMillis.toFloat(),
                    valueRange = MIN_PORT_TIMEOUT..MAX_PORT_TIMEOUT,
                    display = "${config.portConnectTimeoutMillis} ms",
                    explanation = "Valores altos acham mais portas em redes lentas; valores " +
                        "baixos terminam antes. 300 ms cobre bem uma rede domestica.",
                    onValueChange = viewModel::setPortTimeout,
                )

                SliderSetting(
                    label = "Maximo de hosts varridos",
                    value = config.maxHostsToSweep.toFloat(),
                    valueRange = MIN_HOSTS..MAX_HOSTS,
                    display = "${config.maxHostsToSweep} hosts",
                    explanation = "Protege contra redes grandes. Uma sub-rede /16 tem 65 534 " +
                        "enderecos - percorrer tudo levaria horas e pareceria um ataque.",
                    onValueChange = viewModel::setMaxHosts,
                )
            }

            SettingsSection(title = "Tecnicas de descoberta") {
                Text(
                    text = "Cada tecnica acha um conjunto diferente de aparelhos. Desligar uma " +
                        "reduz o tempo de varredura e tambem a cobertura.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                uiState.scanners.forEach { scanner ->
                    SwitchSetting(
                        label = scanner.displayName,
                        checked = config.isScannerEnabled(scanner.scannerId),
                        explanation = scanner.message,
                        onCheckedChange = { enabled ->
                            viewModel.setScannerEnabled(scanner.scannerId, enabled)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScopeAlias.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            HorizontalDivider()
            content()
        }
    }
}

private typealias ColumnScopeAlias = androidx.compose.foundation.layout.ColumnScope

@Composable
private fun SliderSetting(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    display: String,
    explanation: String,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(display, style = MaterialTheme.typography.bodyMedium)
        }
        Slider(
            value = value.coerceIn(valueRange),
            onValueChange = onValueChange,
            valueRange = valueRange,
        )
        Text(
            text = explanation,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SwitchSetting(
    label: String,
    checked: Boolean,
    explanation: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
        Text(
            text = explanation,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private const val MIN_DURATION_SECONDS = 4f
private const val MAX_DURATION_SECONDS = 40f
private const val MIN_PATH_LOSS = 2.0f
private const val MAX_PATH_LOSS = 4.0f
private const val MIN_PORT_TIMEOUT = 100f
private const val MAX_PORT_TIMEOUT = 1_500f
private const val MIN_HOSTS = 16f
private const val MAX_HOSTS = 1_024f
