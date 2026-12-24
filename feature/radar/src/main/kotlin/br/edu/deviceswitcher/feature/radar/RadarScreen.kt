package br.edu.deviceswitcher.feature.radar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.edu.deviceswitcher.core.data.ScanState
import br.edu.deviceswitcher.core.designsystem.component.DeviceCard
import br.edu.deviceswitcher.core.designsystem.component.RadarSweep
import br.edu.deviceswitcher.core.model.DiscoveredDevice

/**
 * Tela principal: radar, filtros e lista de dispositivos encontrados.
 *
 * ## Decisoes de interface
 * - **Varredura comeca por acao do usuario, nao sozinha.** Varrer a rede e mexer no
 *   radio sao operacoes visiveis para quem esta em volta; disparar isso ao abrir o app
 *   seria agir sem que o usuario tenha pedido.
 * - **A lista aparece durante a varredura**, nao so no fim. Os primeiros dispositivos
 *   surgem em menos de um segundo, enquanto a varredura completa leva doze.
 * - **Problemas de permissao viram um cartao acionavel** no topo, em vez de um alerta
 *   que some.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadarScreen(
    viewModel: RadarViewModel,
    onDeviceClick: (DiscoveredDevice) -> Unit,
    onOpenSettings: () -> Unit,
    onRequestPermissions: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) { viewModel.onScreenResumed() }

    LaunchedEffect(uiState.message) {
        uiState.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissMessage()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Dispositivos proximos") },
                actions = {
                    IconButton(onClick = viewModel::clearResults) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Limpar resultados")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "Ajustes de varredura")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            ScanButton(
                isScanning = uiState.isScanning,
                onStart = viewModel::startScan,
                onStop = viewModel::stopScan,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (uiState.hasBlockingIssue) {
                ScannerIssuesCard(
                    statuses = uiState.scannerStatuses,
                    missingPermissions = uiState.missingPermissions,
                    onRequestPermissions = { onRequestPermissions(uiState.missingPermissions) },
                    modifier = Modifier.padding(16.dp),
                )
            }

            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = viewModel::setSearchQuery,
                label = { Text("Buscar por nome, IP ou sistema") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )

            FilterChips(
                selected = uiState.activeFilter,
                onSelect = viewModel::setFilter,
                modifier = Modifier.padding(vertical = 8.dp),
            )

            ScanProgressLine(uiState.scanState, uiState.devices.size)

            DeviceList(
                devices = uiState.visibleDevices,
                isScanning = uiState.isScanning,
                onDeviceClick = onDeviceClick,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ScanButton(isScanning: Boolean, onStart: () -> Unit, onStop: () -> Unit) {
    ExtendedFloatingActionButton(
        onClick = { if (isScanning) onStop() else onStart() },
        icon = {
            if (isScanning) {
                Icon(Icons.Filled.Stop, contentDescription = null)
            } else {
                Icon(Icons.Filled.Refresh, contentDescription = null)
            }
        },
        text = { Text(if (isScanning) "Parar" else "Procurar") },
    )
}

@Composable
private fun FilterChips(
    selected: DeviceFilter,
    onSelect: (DeviceFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DeviceFilter.entries.forEach { filter ->
            FilterChip(
                selected = filter == selected,
                onClick = { onSelect(filter) },
                label = { Text(filter.label) },
                colors = FilterChipDefaults.filterChipColors(),
            )
        }
    }
}

@Composable
private fun ScanProgressLine(scanState: ScanState, deviceCount: Int) {
    val text = when (scanState) {
        is ScanState.Idle -> "Toque em Procurar para varrer a rede e o Bluetooth."
        is ScanState.Running ->
            "Procurando com ${scanState.activeScanners.size} tecnicas... $deviceCount encontrados"
        is ScanState.Finished -> "Varredura concluida: ${scanState.deviceCount} dispositivos."
        is ScanState.Blocked -> "Nenhuma tecnica de busca esta disponivel agora."
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (scanState is ScanState.Running) {
            CircularProgressIndicator(modifier = Modifier.padding(2.dp), strokeWidth = 2.dp)
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DeviceList(
    devices: List<DiscoveredDevice>,
    isScanning: Boolean,
    onDeviceClick: (DiscoveredDevice) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (devices.isEmpty()) {
        EmptyState(isScanning = isScanning, modifier = modifier)
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 8.dp,
            bottom = 96.dp, // espaco para o botao flutuante nao cobrir o ultimo item
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(items = devices, key = { it.id }) { device ->
            DeviceCard(device = device, onClick = { onDeviceClick(device) })
        }
    }
}

@Composable
private fun EmptyState(isScanning: Boolean, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            RadarSweep(isScanning = isScanning)
            Text(
                text = if (isScanning) {
                    "Procurando dispositivos..."
                } else {
                    "Nenhum dispositivo na lista.\nToque em Procurar para comecar."
                },
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ScannerIssuesCard(
    statuses: List<br.edu.deviceswitcher.core.data.ScannerStatus>,
    missingPermissions: List<String>,
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    androidx.compose.material3.Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Nada pode ser procurado agora", style = MaterialTheme.typography.titleSmall)
            statuses.forEach { status ->
                Text(
                    text = "${status.displayName}: ${status.message}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (missingPermissions.isNotEmpty()) {
                Button(onClick = onRequestPermissions) { Text("Conceder permissoes") }
            }
        }
    }
}
