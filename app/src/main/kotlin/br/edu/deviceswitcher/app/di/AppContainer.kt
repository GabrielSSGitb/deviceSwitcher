package br.edu.deviceswitcher.app.di

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import br.edu.deviceswitcher.control.api.ControllerRegistry
import br.edu.deviceswitcher.control.api.PairingSecretStore
import br.edu.deviceswitcher.control.protocols.CompanionAgentController
import br.edu.deviceswitcher.control.protocols.RokuEcpController
import br.edu.deviceswitcher.control.protocols.SamsungTizenController
import br.edu.deviceswitcher.control.protocols.WakeOnLanController
import br.edu.deviceswitcher.control.protocols.WebOsController
import br.edu.deviceswitcher.core.common.AppDispatchers
import br.edu.deviceswitcher.core.common.NetworkEnvironment
import br.edu.deviceswitcher.core.common.PermissionChecker
import br.edu.deviceswitcher.core.data.DataStoreDeviceOverridesStore
import br.edu.deviceswitcher.core.data.DataStorePairingSecretStore
import br.edu.deviceswitcher.core.data.DefaultDeviceRepository
import br.edu.deviceswitcher.core.data.DeviceOverridesStore
import br.edu.deviceswitcher.core.data.DeviceRepository
import br.edu.deviceswitcher.core.data.ScanSettingsRepository
import br.edu.deviceswitcher.discovery.api.DeviceScanner
import br.edu.deviceswitcher.discovery.bluetooth.BleScanner
import br.edu.deviceswitcher.discovery.bluetooth.BluetoothClassicScanner
import br.edu.deviceswitcher.discovery.network.AgentBeaconScanner
import br.edu.deviceswitcher.discovery.network.MdnsScanner
import br.edu.deviceswitcher.discovery.network.SsdpScanner
import br.edu.deviceswitcher.discovery.network.SubnetSweepScanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

/**
 * Composition root: o unico lugar do app onde objetos concretos sao criados e ligados.
 *
 * ## Por que injecao manual e nao Hilt
 * O grafo deste app e pequeno e tem um unico escopo - tudo vive enquanto o processo
 * vive. Hilt traria processamento de anotacoes, tempo de build maior e uma camada de
 * geracao de codigo para resolver um problema que cinco `by lazy` ja resolvem.
 *
 * O que importa para a arquitetura e que **nenhuma tela constroi as proprias
 * dependencias**: ViewModels recebem interfaces pelo construtor, e trocar
 * [DefaultDeviceRepository] por uma implementacao falsa e questao de mudar uma linha
 * aqui. Esse e o ganho que Hilt traria; o resto seria cerimonia.
 *
 * `by lazy` garante criacao unica e sob demanda: quem nunca abrir a tela de ajustes
 * nunca instancia [ScanSettingsRepository].
 */
class AppContainer(private val context: Context) {

    private val applicationScope = CoroutineScope(SupervisorJob())

    val dispatchers = AppDispatchers()

    private val dataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.create(
            scope = applicationScope,
            produceFile = { context.preferencesDataStoreFile(PREFERENCES_NAME) },
        )
    }

    private val permissionChecker: PermissionChecker by lazy { PermissionChecker(context) }

    private val networkEnvironment: NetworkEnvironment by lazy { NetworkEnvironment(context) }

    private val pairingSecretStore: PairingSecretStore by lazy {
        DataStorePairingSecretStore(dataStore)
    }

    private val overridesStore: DeviceOverridesStore by lazy {
        DataStoreDeviceOverridesStore(dataStore)
    }

    /**
     * Identificador deste celular perante os agentes.
     *
     * ANDROID_ID e estavel por instalacao e por aparelho, e nao exige permissao. O
     * agente usa esse valor para saber qual celular ja foi pareado - sem ele, cada
     * reinstalacao pediria pareamento de novo, e o agente nao teria como revogar o
     * acesso de um aparelho especifico.
     */
    private val deviceId: String by lazy {
        @Suppress("HardwareIds")
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?: "deviceswitcher-desconhecido"
    }

    private val deviceName: String by lazy { "${Build.MANUFACTURER} ${Build.MODEL}" }

    /**
     * Ordem importa pouco para o resultado, mas muito para a leitura: do mais exato
     * ([AgentBeaconScanner], que recebe o SO de bandeja) ao mais generico
     * ([SubnetSweepScanner], que so sabe que ha algo naquele IP).
     */
    private val scanners: List<DeviceScanner> by lazy {
        listOf(
            AgentBeaconScanner(networkEnvironment, dispatchers.io),
            MdnsScanner(context, networkEnvironment, permissionChecker),
            SsdpScanner(networkEnvironment, permissionChecker, dispatchers.io),
            SubnetSweepScanner(networkEnvironment, permissionChecker, dispatchers.io),
            BleScanner(context, permissionChecker),
            BluetoothClassicScanner(context, permissionChecker),
        )
    }

    private val controllerRegistry: ControllerRegistry by lazy {
        ControllerRegistry(
            listOf(
                CompanionAgentController(
                    secretStore = pairingSecretStore,
                    deviceId = deviceId,
                    deviceName = deviceName,
                    ioDispatcher = dispatchers.io,
                ),
                RokuEcpController(ioDispatcher = dispatchers.io),
                WebOsController(
                    secretStore = pairingSecretStore,
                    ioDispatcher = dispatchers.io,
                ),
                SamsungTizenController(
                    secretStore = pairingSecretStore,
                    deviceName = deviceName,
                    ioDispatcher = dispatchers.io,
                ),
                WakeOnLanController(ioDispatcher = dispatchers.io),
            ),
        )
    }

    val deviceRepository: DeviceRepository by lazy {
        DefaultDeviceRepository(
            scanners = scanners,
            controllerRegistry = controllerRegistry,
            overridesStore = overridesStore,
            dispatchers = dispatchers,
            scope = applicationScope,
        )
    }

    val scanSettingsRepository: ScanSettingsRepository by lazy {
        ScanSettingsRepository(dataStore)
    }

    val allScanPermissions: List<String> get() = permissionChecker.allScanPermissions()

    private companion object {
        const val PREFERENCES_NAME = "device_switcher"
    }
}
