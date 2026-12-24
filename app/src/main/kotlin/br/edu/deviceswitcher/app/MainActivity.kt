package br.edu.deviceswitcher.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.remember
import br.edu.deviceswitcher.app.navigation.DeviceSwitcherNavHost
import br.edu.deviceswitcher.core.designsystem.theme.DeviceSwitcherTheme

class MainActivity : ComponentActivity() {
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        container().deviceRepository.refreshScannerStatuses()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            DeviceSwitcherTheme {
                val appContainer = remember { container() }
                DeviceSwitcherNavHost(
                    container = appContainer,
                    onRequestPermissions = { permissions ->
                        val requested = permissions.ifEmpty { appContainer.allScanPermissions }
                        if (requested.isNotEmpty()) {
                            permissionLauncher.launch(requested.toTypedArray())
                        }
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        container().deviceRepository.refreshScannerStatuses()
    }

    private fun container() = (application as DeviceSwitcherApplication).container
}
