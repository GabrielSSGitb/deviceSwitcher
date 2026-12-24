package br.edu.deviceswitcher.core.designsystem.component

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.DeviceUnknown
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.TabletMac
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.ui.graphics.vector.ImageVector
import br.edu.deviceswitcher.core.model.DeviceKind
import br.edu.deviceswitcher.core.model.ProximityBand
import br.edu.deviceswitcher.core.model.Transport

object DeviceVisuals {
    fun iconFor(kind: DeviceKind): ImageVector = when (kind) {
        DeviceKind.COMPUTER -> Icons.Filled.Computer
        DeviceKind.PHONE -> Icons.Filled.Smartphone
        DeviceKind.TABLET -> Icons.Filled.TabletMac
        DeviceKind.TV -> Icons.Filled.Tv
        DeviceKind.STREAMING_STICK -> Icons.Filled.Cast
        DeviceKind.SPEAKER -> Icons.Filled.Speaker
        DeviceKind.WEARABLE -> Icons.Filled.Watch
        DeviceKind.PRINTER -> Icons.Filled.Print
        DeviceKind.ROUTER -> Icons.Filled.Router
        DeviceKind.IOT -> Icons.Filled.Memory
        DeviceKind.UNKNOWN -> Icons.Filled.DeviceUnknown
    }

    fun iconFor(transport: Transport): ImageVector = when (transport) {
        Transport.WIFI -> Icons.Filled.Wifi
        Transport.BLUETOOTH_CLASSIC, Transport.BLE -> Icons.Filled.Bluetooth
    }

    fun radarRingsFor(band: ProximityBand): Int = when (band) {
        ProximityBand.IMMEDIATE -> 3
        ProximityBand.NEAR -> 2
        ProximityBand.FAR -> 1
        ProximityBand.SAME_NETWORK, ProximityBand.UNKNOWN -> 0
    }
}
