package br.edu.deviceswitcher.discovery.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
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
 * Varredura Bluetooth Low Energy.
 *
 * ## O que o BLE acrescenta
 * E o unico transporte do app que entrega **distancia**: o RSSI de cada advertising,
 * combinado com a potencia calibrada, vira metros em [DistanceEstimator]. Rede local
 * nao tem equivalente - saber que um aparelho esta no mesmo Wi-Fi nao diz se ele esta
 * nesta sala ou dois andares acima.
 *
 * ## Duas limitacoes que a UI precisa comunicar
 * 1. **Endereco aleatorio**: iPhones e Androids modernos trocam o endereco BLE a cada
 *    poucos minutos justamente para nao serem rastreados. O mesmo aparelho pode
 *    aparecer com identidades diferentes entre varreduras - e o sistema funcionando
 *    como deveria, nao um bug.
 * 2. **Nome vazio**: a maioria dos advertisings nao inclui nome. Sem nome, resta o
 *    company ID do fabricante para a inferencia.
 *
 * ## Por que SCAN_MODE_LOW_LATENCY
 * O radio fica ligado o tempo todo durante a varredura, gastando mais bateria, em
 * troca de achar praticamente tudo nos primeiros segundos. Como a varredura e curta e
 * disparada pelo usuario, trocar bateria por cobertura e o acerto aqui.
 */
class BleScanner(
    private val context: Context,
    private val permissionChecker: PermissionChecker,
) : DeviceScanner {

    override val id: String = SCANNER_ID
    override val displayName: String = "Bluetooth LE"
    override val transport: Transport = Transport.BLE

    private val bluetoothManager: BluetoothManager?
        get() = context.getSystemService(BluetoothManager::class.java)

    override fun availability(): ScannerAvailability {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) {
            return ScannerAvailability.Unsupported("Este aparelho nao tem Bluetooth LE.")
        }
        val missing = permissionChecker.missingFrom(permissionChecker.bluetoothScanPermissions())
        if (missing.isNotEmpty()) return ScannerAvailability.MissingPermission(missing)

        val adapter = bluetoothManager?.adapter
            ?: return ScannerAvailability.Unsupported("Adaptador Bluetooth indisponivel.")
        if (!adapter.isEnabled) {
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
        val scanner = bluetoothManager?.adapter?.bluetoothLeScanner
        if (scanner == null) {
            close()
            return@callbackFlow
        }

        val estimator = DistanceEstimator(pathLossExponent = config.pathLossExponent)

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                emitResult(result, estimator, config)?.let { trySend(it) }
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { result ->
                    emitResult(result, estimator, config)?.let { trySend(it) }
                }
            }

            override fun onScanFailed(errorCode: Int) {
                Logger.w(SCANNER_ID, "Varredura BLE falhou com codigo $errorCode")
                close()
            }
        }

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .build()

        runCatching { scanner.startScan(emptyList(), settings, callback) }
            .onFailure {
                Logger.e(SCANNER_ID, "Nao foi possivel iniciar a varredura BLE", it)
                close()
            }

        awaitClose {
            runCatching { scanner.stopScan(callback) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun emitResult(
        result: ScanResult,
        estimator: DistanceEstimator,
        config: ScanConfig,
    ): DeviceEvidence? {
        val record = result.scanRecord
        val txPower = record?.txPowerLevel?.takeIf { it != TX_POWER_UNAVAILABLE }

        // Filtro de raio: o usuario pediu "aparelhos ate X metros" e o BLE e o unico
        // transporte capaz de respeitar isso de fato.
        if (!estimator.isWithin(config.radiusMeters, result.rssi, txPower)) return null

        val companyId = record?.manufacturerSpecificData?.let { data ->
            if (data.size() > 0) data.keyAt(0) else null
        }

        return DeviceEvidence(
            source = DeviceSource.BLE_ADVERTISING,
            transport = Transport.BLE,
            observedAtEpochMs = System.currentTimeMillis(),
            bluetoothAddress = result.device.address,
            hostname = record?.deviceName?.takeIf { it.isNotBlank() },
            bleCompanyId = companyId,
            rssiDbm = result.rssi,
            txPowerDbm = txPower,
        )
    }

    companion object {
        const val SCANNER_ID = "ble"

        /** Valor que o Android usa quando o advertising nao publica a potencia. */
        private const val TX_POWER_UNAVAILABLE = Int.MIN_VALUE
    }
}
