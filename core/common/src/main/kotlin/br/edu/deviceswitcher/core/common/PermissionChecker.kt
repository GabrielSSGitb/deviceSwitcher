package br.edu.deviceswitcher.core.common

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Concentra a verificacao de permissoes em um lugar so.
 *
 * As permissoes de Bluetooth mudaram de forma em tres versoes diferentes do Android, e
 * espalhar esses `if (SDK_INT >= ...)` pelos scanners seria convite a bug. Aqui cada
 * conjunto e calculado uma vez.
 */
class PermissionChecker(private val context: Context) {

    fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun missingFrom(permissions: List<String>): List<String> = permissions.filterNot(::isGranted)

    /**
     * Permissoes necessarias para varrer Bluetooth/BLE.
     *
     * - Ate o Android 11 (API 30): a descoberta BLE podia revelar a localizacao fisica
     *   do usuario, entao o sistema exigia ACCESS_FINE_LOCATION.
     * - Do Android 12 (API 31) em diante: existe BLUETOOTH_SCAN, e com a flag
     *   `neverForLocation` no manifesto a permissao de localizacao deixa de ser exigida.
     */
    fun bluetoothScanPermissions(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    /**
     * Do Android 13 (API 33) em diante, varrer a rede local pede NEARBY_WIFI_DEVICES.
     * Antes disso, nenhuma permissao em tempo de execucao era necessaria.
     */
    fun localNetworkPermissions(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            listOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            emptyList()
        }

    fun allScanPermissions(): List<String> =
        (bluetoothScanPermissions() + localNetworkPermissions()).distinct()
}
