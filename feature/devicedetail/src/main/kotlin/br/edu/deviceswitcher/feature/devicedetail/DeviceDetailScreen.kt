package br.edu.deviceswitcher.feature.devicedetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.edu.deviceswitcher.core.designsystem.component.DeviceVisuals
import br.edu.deviceswitcher.core.designsystem.theme.DestructiveRed
import br.edu.deviceswitcher.core.designsystem.theme.MonoLabel
import br.edu.deviceswitcher.core.designsystem.theme.PairingAmber
import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.DiscoveredDevice
import br.edu.deviceswitcher.core.model.fingerprint.KnownPorts

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DeviceDetailScreen(
    viewModel: DeviceDetailViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.lastResult) {
        uiState.lastResult?.let {
            snackbarHostState.showSnackbar(it.message)
            viewModel.dismissResult()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(uiState.device?.displayName ?: "Dispositivo") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        val device = uiState.device
        if (device == null) {
            DeviceGoneMessage(modifier = Modifier.fillMaxSize().padding(padding))
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (uiState.isExecuting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            IdentityCard(device)
            ControlCard(
                device = device,
                onCapability = viewModel::requestCapability,
                onPair = viewModel::openPairingDialog,
            )
            NetworkCard(device = device, onEditMac = viewModel::openMacDialog)
            RationaleCard(device)
            TechnicalCard(device)
        }
    }

    uiState.pendingConfirmation?.let { capability ->
        ConfirmationDialog(
            capability = capability,
            deviceName = uiState.device?.displayName.orEmpty(),
            onConfirm = viewModel::confirmPending,
            onDismiss = viewModel::cancelPending,
        )
    }

    if (uiState.showPairingDialog) {
        PairingDialog(
            device = uiState.device,
            onConfirm = viewModel::pair,
            onDismiss = viewModel::dismissPairingDialog,
        )
    }

    if (uiState.showMacDialog) {
        MacAddressDialog(
            current = uiState.device?.macAddress.orEmpty(),
            onConfirm = viewModel::saveManualMacAddress,
            onDismiss = viewModel::dismissMacDialog,
        )
    }
}

@Composable
private fun IdentityCard(device: DiscoveredDevice) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = DeviceVisuals.iconFor(device.identity.kind),
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(device.displayName, style = MaterialTheme.typography.titleLarge)
                Text(
                    text = device.identity.kind.label + " · " + device.identity.osFamily.label,
                    style = MaterialTheme.typography.bodyMedium,
                )
                device.identity.model?.let {
                    Text("Modelo: $it", style = MaterialTheme.typography.bodySmall)
                }
                device.identity.manufacturer?.let {
                    Text("Fabricante: $it", style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    text = "Confianca da identificacao: ${(device.identity.confidence * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (device.identity.isConfident) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        PairingAmber
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ControlCard(
    device: DiscoveredDevice,
    onCapability: (ControlCapability) -> Unit,
    onPair: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Controle remoto", style = MaterialTheme.typography.titleMedium)

            if (!device.isControllable) {
                Text(
                    text = "Nenhum caminho de controle foi encontrado para este aparelho. " +
                        "Nao existe protocolo universal de desligamento: um computador precisa " +
                        "do agente DeviceSwitcher instalado, e uma TV precisa expor a API do " +
                        "fabricante na rede.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }

            val pending = device.endpoints.filter { it.requiresPairing }
            if (pending.isNotEmpty() && pending.size == device.endpoints.size) {
                Text(
                    text = "Este aparelho exige pareamento antes de aceitar comandos.",
                    style = MaterialTheme.typography.bodySmall,
                    color = PairingAmber,
                )
                Button(onClick = onPair) { Text("Parear") }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                device.capabilities.sortedBy { it.ordinal }.forEach { capability ->
                    val enabled = device.canExecuteNow(capability)
                    if (capability.destructive) {
                        OutlinedButton(onClick = { onCapability(capability) }, enabled = enabled) {
                            Text(
                                text = capability.label,
                                color = if (enabled) DestructiveRed else Color.Unspecified,
                            )
                        }
                    } else {
                        FilledTonalButton(
                            onClick = { onCapability(capability) },
                            enabled = enabled,
                        ) {
                            Text(capability.label)
                        }
                    }
                }
            }

            HorizontalDivider()
            device.endpoints.forEach { endpoint ->
                Text(
                    text = "${endpoint.controllerId} em ${endpoint.host}:${endpoint.port}" +
                        if (endpoint.requiresPairing) "  (pareamento pendente)" else "",
                    style = MonoLabel,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun NetworkCard(device: DiscoveredDevice, onEditMac: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Rede e proximidade", style = MaterialTheme.typography.titleMedium)

            device.ipAddress?.let { LabeledMono("Endereco IP", it) }
            device.bluetoothAddress?.let { LabeledMono("Endereco Bluetooth", it) }
            LabeledMono("Endereco MAC", device.macAddress ?: "nao disponivel")
            device.gateway?.let { LabeledMono("Gateway", it) }

            // Enderecos do ipconfig - so o agente consegue reportar todos. Mostra apenas
            // quando ha mais de um alem do IP ja exibido acima.
            val extraAddresses = device.networkAddresses.filter { it != device.ipAddress }
            if (extraAddresses.isNotEmpty()) {
                Text("Outros enderecos (ipconfig):", style = MaterialTheme.typography.labelLarge)
                extraAddresses.sorted().forEach { Text(it, style = MonoLabel) }
            }
            if (device.dnsServers.isNotEmpty()) {
                LabeledMono("DNS", device.dnsServers.sorted().joinToString(", "))
            }

            Text(
                text = "Proximidade: ${device.signal.proximity.label}" +
                    (device.signal.estimatedDistanceMeters
                        ?.let { String.format("  (~%.1f m)", it) } ?: ""),
                style = MaterialTheme.typography.bodySmall,
            )
            device.signal.rssiDbm?.let {
                Text("Sinal: $it dBm", style = MaterialTheme.typography.bodySmall)
            }
            device.signal.latencyMs?.let {
                Text("Latencia: $it ms", style = MaterialTheme.typography.bodySmall)
            }

            if (device.macAddress == null) {
                Text(
                    text = "O Android 10+ nao deixa um app ler o MAC dos vizinhos. Informe o " +
                        "endereco a mao para habilitar Wake-on-LAN.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onEditMac) { Text("Informar endereco MAC") }
        }
    }
}

@Composable
private fun RationaleCard(device: DiscoveredDevice) {
    if (device.identity.rationale.isEmpty()) return
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Como chegamos a essa conclusao", style = MaterialTheme.typography.titleMedium)
            device.identity.rationale.forEach { reason ->
                Text("· $reason", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TechnicalCard(device: DiscoveredDevice) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Dados tecnicos", style = MaterialTheme.typography.titleMedium)

            Text("Encontrado por:", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                device.sources.forEach { source ->
                    AssistChip(onClick = {}, label = { Text(source.label) })
                }
            }

            if (device.openPorts.isNotEmpty()) {
                Text("Portas abertas:", style = MaterialTheme.typography.labelLarge)
                device.openPorts.sorted().forEach { port ->
                    Text("$port - ${KnownPorts.describe(port)}", style = MonoLabel)
                }
            }

            if (device.services.isNotEmpty()) {
                Text("Servicos anunciados:", style = MaterialTheme.typography.labelLarge)
                device.services.sorted().forEach { service ->
                    Text(service, style = MonoLabel)
                }
            }
        }
    }
}

@Composable
private fun LabeledMono(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("$label:", style = MaterialTheme.typography.bodySmall)
        Text(value, style = MonoLabel)
    }
}

@Composable
private fun DeviceGoneMessage(modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CircularProgressIndicator()
            Text(
                text = "Este dispositivo saiu da lista.\nFaca uma nova varredura para encontra-lo.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun ConfirmationDialog(
    capability: ControlCapability,
    deviceName: String,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var graceSeconds by remember { mutableStateOf(DEFAULT_GRACE_SECONDS) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${capability.label} $deviceName?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Esta acao nao tem desfazer. Quem estiver usando o aparelho pode perder " +
                        "trabalho nao salvo.",
                )
                Text("Aviso previo: $graceSeconds segundos")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 10, 30, 60).forEach { seconds ->
                        TextButton(onClick = { graceSeconds = seconds }) { Text("${seconds}s") }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(graceSeconds) }) {
                Text(capability.label, color = DestructiveRed)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun PairingDialog(
    device: DiscoveredDevice?,
    onConfirm: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var code by remember { mutableStateOf("") }
    val needsCode = device?.endpoints?.any { it.controllerId == "companion-agent" } == true

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Parear com ${device?.displayName.orEmpty()}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (needsCode) {
                    Text(
                        "Rode o agente DeviceSwitcher no computador. Ele mostra um codigo de " +
                            "6 digitos no terminal - digite-o abaixo.",
                    )
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it.filter(Char::isDigit).take(CODE_LENGTH) },
                        label = { Text("Codigo de 6 digitos") },
                        singleLine = true,
                    )
                } else {
                    Text(
                        "A TV vai mostrar um pedido de autorizacao na tela. Aceite com o " +
                            "controle remoto e confirme aqui.",
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(code.takeIf { needsCode }) }) { Text("Parear") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun MacAddressDialog(
    current: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(current) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Endereco MAC") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Encontre o MAC nas configuracoes de rede do proprio aparelho. Ele habilita " +
                        "o Wake-on-LAN, que liga a maquina mesmo desligada.",
                )
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text("AA:BB:CC:DD:EE:FF") },
                    singleLine = true,
                )
            }
        },
        confirmButton = { Button(onClick = { onConfirm(value) }) { Text("Salvar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

private const val DEFAULT_GRACE_SECONDS = 10
private const val CODE_LENGTH = 6
