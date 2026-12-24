package br.edu.deviceswitcher.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import br.edu.deviceswitcher.core.data.DeviceRepository
import br.edu.deviceswitcher.core.data.ScanSettingsRepository
import br.edu.deviceswitcher.core.data.ScannerStatus
import br.edu.deviceswitcher.discovery.api.ScanConfig
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val scanSettingsRepository: ScanSettingsRepository,
    private val deviceRepository: DeviceRepository,
) : ViewModel() {

    val uiState: StateFlow<SettingsUiState> = combine(
        scanSettingsRepository.scanConfig,
        deviceRepository.scannerStatuses,
    ) { config, statuses ->
        SettingsUiState(config = config, scanners = statuses)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = SettingsUiState(),
    )

    fun setRadius(meters: Float) = launchEdit { setRadius(meters.toDouble()) }

    fun setDurationSeconds(seconds: Float) =
        launchEdit { setDuration((seconds * MILLIS_PER_SECOND).toLong()) }

    fun setPathLossExponent(exponent: Float) = launchEdit { setPathLossExponent(exponent.toDouble()) }

    fun setProbePorts(enabled: Boolean) = launchEdit { setProbePorts(enabled) }

    fun setPortTimeout(millis: Float) = launchEdit { setPortTimeout(millis.toInt()) }

    fun setMaxHosts(hosts: Float) = launchEdit { setMaxHosts(hosts.toInt()) }

    fun setScannerEnabled(scannerId: String, enabled: Boolean) {
        val all = uiState.value.scanners.mapTo(mutableSetOf()) { it.scannerId }
        launchEdit { setScannerEnabled(scannerId, enabled, all) }
    }

    private fun launchEdit(block: suspend ScanSettingsRepository.() -> Unit) {
        viewModelScope.launch { scanSettingsRepository.block() }
    }

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L
        const val MILLIS_PER_SECOND = 1_000f

        fun factory(
            scanSettingsRepository: ScanSettingsRepository,
            deviceRepository: DeviceRepository,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { SettingsViewModel(scanSettingsRepository, deviceRepository) }
        }
    }
}

data class SettingsUiState(
    val config: ScanConfig = ScanConfig(),
    val scanners: List<ScannerStatus> = emptyList(),
)
