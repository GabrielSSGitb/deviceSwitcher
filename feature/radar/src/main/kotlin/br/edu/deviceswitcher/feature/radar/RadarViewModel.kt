package br.edu.deviceswitcher.feature.radar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import br.edu.deviceswitcher.core.data.DeviceRepository
import br.edu.deviceswitcher.core.data.ScanSettingsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel da tela de radar.
 *
 * Combina tres fontes do repositorio (dispositivos, estado da varredura, situacao dos
 * scanners) com o estado local de UI (filtro, busca, mensagem) num unico
 * [RadarUiState].
 *
 * Nao conhece Android: as dependencias chegam pelo construtor, e [factory] cuida da
 * amarracao. Isso mantem o ViewModel testavel com um repositorio falso.
 */
class RadarViewModel(
    private val deviceRepository: DeviceRepository,
    private val scanSettingsRepository: ScanSettingsRepository,
) : ViewModel() {

    private val localState = MutableStateFlow(LocalState())
    private var scanJob: Job? = null

    val uiState: StateFlow<RadarUiState> = combine(
        deviceRepository.devices,
        deviceRepository.scanState,
        deviceRepository.scannerStatuses,
        localState,
    ) { devices, scanState, statuses, local ->
        RadarUiState(
            devices = devices,
            scanState = scanState,
            scannerStatuses = statuses,
            activeFilter = local.filter,
            searchQuery = local.query,
            message = local.message,
        )
    }.stateIn(
        scope = viewModelScope,
        // 5 s de carencia: uma rotacao de tela nao deve descartar o estado nem
        // reiniciar a varredura.
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = RadarUiState(),
    )

    fun onScreenResumed() {
        deviceRepository.refreshScannerStatuses()
    }

    fun startScan() {
        if (scanJob?.isActive == true) return
        scanJob = viewModelScope.launch {
            val config = scanSettingsRepository.scanConfig.first()
            deviceRepository.scan(config)
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
    }

    fun clearResults() {
        deviceRepository.clear()
    }

    fun setFilter(filter: DeviceFilter) {
        localState.update { it.copy(filter = filter) }
    }

    fun setSearchQuery(query: String) {
        localState.update { it.copy(query = query) }
    }

    fun dismissMessage() {
        localState.update { it.copy(message = null) }
    }

    override fun onCleared() {
        stopScan()
        super.onCleared()
    }

    private data class LocalState(
        val filter: DeviceFilter = DeviceFilter.ALL,
        val query: String = "",
        val message: String? = null,
    )

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        fun factory(
            deviceRepository: DeviceRepository,
            scanSettingsRepository: ScanSettingsRepository,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { RadarViewModel(deviceRepository, scanSettingsRepository) }
        }
    }
}
