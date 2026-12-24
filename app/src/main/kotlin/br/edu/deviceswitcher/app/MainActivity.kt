package br.edu.deviceswitcher.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.remember
import br.edu.deviceswitcher.app.navigation.DeviceSwitcherNavHost
import br.edu.deviceswitcher.core.designsystem.theme.DeviceSwitcherTheme

/**
 * Unica Activity do app: a navegacao inteira acontece em Compose.
 *
 * O pedido de permissoes mora aqui porque `registerForActivityResult` precisa ser
 * registrado antes de `onStart`, o que ViewModel e Composable nao conseguem garantir.
 * A tela so declara *quais* permissoes quer; a Activity executa o pedido.
 */
class MainActivity : ComponentActivity() {

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        // Qualquer que seja a resposta, o repositorio reavalia o que da para rodar e a
        // UI se ajusta sozinha. Negar uma permissao nao quebra o app: os scanners que
        // dependem dela ficam indisponiveis, com o motivo escrito na tela.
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
        // O usuario pode ter ligado o Bluetooth ou trocado de rede fora do app.
        container().deviceRepository.refreshScannerStatuses()
    }

    private fun container() = (application as DeviceSwitcherApplication).container
}
