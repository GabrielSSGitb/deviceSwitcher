package br.edu.deviceswitcher.discovery.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import br.edu.deviceswitcher.core.common.Logger
import br.edu.deviceswitcher.core.common.PermissionChecker
import br.edu.deviceswitcher.core.model.DeviceEvidence
import br.edu.deviceswitcher.core.model.DeviceSource
import br.edu.deviceswitcher.core.model.Transport
import br.edu.deviceswitcher.core.model.fingerprint.DistanceEstimator
import br.edu.deviceswitcher.discovery.api.DeviceScanner
import br.edu.deviceswitcher.discovery.api.ScanConfig
import br.edu.deviceswitcher.discovery.api.ScannerAvailability
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Descoberta por Bluetooth classico (BR/EDR), o "inquiry" de sempre.
 *
 * ## Por que manter isto junto com o BLE
 * Sao redes diferentes no mesmo chip. Caixas de som, fones, carros, impressoras e
 * notebooks mais antigos respondem inquiry classico e **nao** emitem advertising BLE.
 * Varrer so BLE perderia essa faixa inteira de aparelhos.
 *
 * O classico tambem entrega algo que o BLE nao entrega de graca: o
 * [BluetoothClass.getMajorDeviceClass], um campo padronizado em que o proprio aparelho
 * declara se e computador, telefone, audio ou vestivel.
 *
 * ## Custo
 * Um inquiry leva cerca de 12 segundos e satura o radio - enquanto roda, a varredura
 * BLE fica mais lenta. Por isso os dois rodam na mesma janela de tempo, uma vez so,
 * em vez de ficarem repetindo.
 */
class BluetoothClassicScanner(
    private val context: Context,
    private val permissionChecker: PermissionChecker,
) : DeviceScanner {

    override val id: String = SCANNER_ID
    override val displayName: String = "Bluetooth classico"
    override val transport: Transport = Transport.BLUETOOTH_CLASSIC

    private val adapter: BluetoothAdapter?
        get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    override fun availability(): ScannerAvailability {
        val missing = permissionChecker.missingFrom(permissionChecker.bluetoothScanPermissions())
        if (missing.isNotEmpty()) return ScannerAvailability.MissingPermission(missing)

        val bluetoothAdapter = adapter
            ?: return ScannerAvailability.Unsupported("Este aparelho nao tem Bluetooth.")
        if (!bluetoothAdapter.isEnabled) {
            return ScannerAvailability.HardwareDisabled("Ligue o Bluetooth para achar aparelhos proximos.")
        }
        return ScannerAvailability.Ready
    }

    @SuppressLint("MissingPermission") // availability() ja garantiu a permissao
    override fun scan(config: ScanConfig): Flow<DeviceEvidence> = callbackFlow {
        if (!availability().isReady) {
            close()
            return@callbackFlow
        }
        val bluetoothAdapter = adapter ?: run {
            close()
            return@callbackFlow
        }

        val estimator = DistanceEstimator(pathLossExponent = config.pathLossExponent)

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                when (intent?.action) {
                    BluetoothDevice.ACTION_FOUND -> {
                        val device = intent.bluetoothDevice() ?: return
                        val rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, RSSI_ABSENT)
                            .toInt()
                            .takeIf { it != RSSI_ABSENT.toInt() }

                        if (!estimator.isWithin(config.radiusMeters, rssi)) return

                        trySend(
                            DeviceEvidence(
                                source = DeviceSource.BLUETOOTH_CLASSIC,
                                transport = Transport.BLUETOOTH_CLASSIC,
                                observedAtEpochMs = System.currentTimeMillis(),
                                bluetoothAddress = device.address,
                                hostname = runCatching { device.name }.getOrNull(),
                                bluetoothMajorClass = device.bluetoothClass
                                    ?.majorDeviceClass
                                    ?.let { it shr MAJOR_CLASS_SHIFT },
                                rssiDbm = rssi,
                            ),
                        )
                    }

                    BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> close()
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        }
        // RECEIVER_NOT_EXPORTED e obrigatorio a partir do Android 14 (API 34).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }

        // Um inquiry ja em andamento precisa ser cancelado, senao startDiscovery e ignorado.
        if (bluetoothAdapter.isDiscovering) bluetoothAdapter.cancelDiscovery()
        if (!bluetoothAdapter.startDiscovery()) {
            Logger.w(SCANNER_ID, "startDiscovery() recusado pelo sistema.")
            close()
        }

        awaitClose {
            runCatching { bluetoothAdapter.cancelDiscovery() }
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    @Suppress("DEPRECATION")
    private fun Intent.bluetoothDevice(): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }

    companion object {
        const val SCANNER_ID = "bluetooth-classic"

        private const val RSSI_ABSENT: Short = Short.MIN_VALUE

        /**
         * O Class of Device empacota a classe maior nos bits 8..12.
         * `BluetoothClass.getMajorDeviceClass()` ja devolve o campo mascarado, mas ainda
         * deslocado; o shift traz para os valores 0x01 (computador), 0x02 (telefone)...
         */
        private const val MAJOR_CLASS_SHIFT = 8
    }
}
