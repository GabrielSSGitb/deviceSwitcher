package br.edu.deviceswitcher.feature.devicedetail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import br.edu.deviceswitcher.core.data.DeviceRepository
import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.ControlCommand
import br.edu.deviceswitcher.core.model.ControlResult
import br.edu.deviceswitcher.core.model.DiscoveredDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel da tela de detalhe e de controle de um dispositivo.
 *
 * O dispositivo nao e passado por argumento de navegacao: a tela recebe so o
 * [deviceId] e **observa** o repositorio. Assim, se uma nova varredura enriquecer o
 * mesmo aparelho - descobrir o modelo, abrir um endpoint novo - a tela aberta se
 * atualiza sozinha, em vez de mostrar um retrato velho.
 */
class DeviceDetailViewModel(
    private val deviceId: String,
    private val deviceRepository: DeviceRepository,
) : ViewModel() {

    private val localState = MutableStateFlow(LocalState())

    val uiState: StateFlow<DeviceDetailUiState> = combine(
        deviceRepository.devices,
        localState,
    ) { devices, local ->
        DeviceDetailUiState(
            device = devices.firstOrNull { it.id == deviceId },
            isExecuting = local.isExecuting,
            pendingConfirmation = local.pendingConfirmation,
            lastResult = local.lastResult,
            showPairingDialog = local.showPairingDialog,
            showMacDialog = local.showMacDialog,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = DeviceDetailUiState(),
    )

    /**
     * Acoes destrutivas nunca executam direto: entram em [LocalState.pendingConfirmation]
     * e so saem de la por [confirmPending]. Desligar a maquina de outra pessoa por um
     * toque acidental nao tem desfazer.
     */
    fun requestCapability(capability: ControlCapability) {
        if (capability.destructive) {
            localState.update { it.copy(pendingConfirmation = capability) }
        } else {
            execute(capability)
        }
    }

    fun cancelPending() {
        localState.update { it.copy(pendingConfirmation = null) }
    }

    fun confirmPending(graceSeconds: Int) {
        val capability = localState.value.pendingConfirmation ?: return
        localState.update { it.copy(pendingConfirmation = null) }
        execute(capability, graceSeconds)
    }

    fun openPairingDialog() = localState.update { it.copy(showPairingDialog = true) }

    fun dismissPairingDialog() = localState.update { it.copy(showPairingDialog = false) }

    fun openMacDialog() = localState.update { it.copy(showMacDialog = true) }

    fun dismissMacDialog() = localState.update { it.copy(showMacDialog = false) }

    fun dismissResult() = localState.update { it.copy(lastResult = null) }

    fun pair(secret: String?) {
        val device = uiState.value.device ?: return
        viewModelScope.launch {
            localState.update { it.copy(isExecuting = true, showPairingDialog = false) }
            val outcome = deviceRepository.pair(device, secret)
            localState.update {
                it.copy(
                    isExecuting = false,
                    lastResult = ActionFeedback(
                        success = outcome.success,
                        message = outcome.message,
                    ),
                )
            }
        }
    }

    fun saveManualMacAddress(macAddress: String) {
        viewModelScope.launch {
            localState.update { it.copy(showMacDialog = false) }
            deviceRepository.setManualMacAddress(deviceId, macAddress.ifBlank { null })
            localState.update {
                it.copy(
                    lastResult = ActionFeedback(
                        success = true,
                        message = if (macAddress.isBlank()) {
                            "Endereco MAC removido."
                        } else {
                            "Endereco MAC salvo. Wake-on-LAN liberado para este aparelho."
                        },
                    ),
                )
            }
        }
    }

    private fun execute(capability: ControlCapability, graceSeconds: Int = 0) {
        val device = uiState.value.device ?: return
        viewModelScope.launch {
            localState.update { it.copy(isExecuting = true) }
            val result = deviceRepository.execute(
                device,
                ControlCommand(capability = capability, graceSeconds = graceSeconds),
            )
            localState.update {
                it.copy(
                    isExecuting = false,
                    lastResult = result.toFeedback(),
                    // Um resultado "precisa parear" ja abre o dialogo certo, em vez de
                    // so informar o erro e deixar o usuario procurar o que fazer.
                    showPairingDialog = result is ControlResult.PairingRequired,
                )
            }
        }
    }

    private fun ControlResult.toFeedback(): ActionFeedback = when (this) {
        is ControlResult.Accepted -> ActionFeedback(true, message)
        is ControlResult.Rejected -> ActionFeedback(false, reason)
        is ControlResult.Failed -> ActionFeedback(false, reason)
        is ControlResult.Unsupported -> ActionFeedback(false, reason)
        is ControlResult.PairingRequired -> ActionFeedback(false, instructions)
    }

    private data class LocalState(
        val isExecuting: Boolean = false,
        val pendingConfirmation: ControlCapability? = null,
        val lastResult: ActionFeedback? = null,
        val showPairingDialog: Boolean = false,
        val showMacDialog: Boolean = false,
    )

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        fun factory(
            deviceId: String,
            deviceRepository: DeviceRepository,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { DeviceDetailViewModel(deviceId, deviceRepository) }
        }
    }
}

data class DeviceDetailUiState(
    val device: DiscoveredDevice? = null,
    val isExecuting: Boolean = false,
    val pendingConfirmation: ControlCapability? = null,
    val lastResult: ActionFeedback? = null,
    val showPairingDialog: Boolean = false,
    val showMacDialog: Boolean = false,
)

data class ActionFeedback(val success: Boolean, val message: String)
