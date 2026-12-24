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
import br.edu.deviceswitcher.control.protocols.LanGatewayController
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

    private val deviceId: String by lazy {
        @Suppress("HardwareIds")
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?: "deviceswitcher-desconhecido"
    }

    private val deviceName: String by lazy { "${Build.MANUFACTURER} ${Build.MODEL}" }

    private val scanners: List<DeviceScanner> by lazy {
        listOf(
            AgentBeaconScanner(networkEnvironment, permissionChecker, dispatchers.io),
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
                LanGatewayController(
                    id = LanGatewayController.CONTROLLER_WINDOWS,
                    method = "windows",
                    ioDispatcher = dispatchers.io,
                ),
                LanGatewayController(
                    id = LanGatewayController.CONTROLLER_ANDROID,
                    method = "android",
                    ioDispatcher = dispatchers.io,
                ),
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
