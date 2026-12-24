package br.edu.deviceswitcher.app.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import br.edu.deviceswitcher.app.di.AppContainer
import br.edu.deviceswitcher.feature.devicedetail.DeviceDetailScreen
import br.edu.deviceswitcher.feature.devicedetail.DeviceDetailViewModel
import br.edu.deviceswitcher.feature.radar.RadarScreen
import br.edu.deviceswitcher.feature.radar.RadarViewModel
import br.edu.deviceswitcher.feature.settings.SettingsScreen
import br.edu.deviceswitcher.feature.settings.SettingsViewModel
import java.net.URLDecoder
import java.net.URLEncoder

/** Rotas do app. Centralizadas para evitar string solta espalhada pelo codigo. */
object Routes {
    const val RADAR = "radar"
    const val SETTINGS = "settings"
    const val DEVICE_DETAIL = "device/{deviceId}"

    /**
     * Ids de dispositivo sao coisas como `mac:a4:83:e7:11:22:33` - cheios de `:` e `/`,
     * que o Navigation interpreta como separadores de rota. Codificar para URL resolve.
     */
    fun deviceDetail(deviceId: String): String =
        "device/" + URLEncoder.encode(deviceId, Charsets.UTF_8.name())
}

@Composable
fun DeviceSwitcherNavHost(
    container: AppContainer,
    onRequestPermissions: (List<String>) -> Unit,
    navController: NavHostController = rememberNavController(),
) {
    NavHost(navController = navController, startDestination = Routes.RADAR) {

        composable(Routes.RADAR) {
            val viewModel: RadarViewModel = viewModel(
                factory = RadarViewModel.factory(
                    deviceRepository = container.deviceRepository,
                    scanSettingsRepository = container.scanSettingsRepository,
                ),
            )
            RadarScreen(
                viewModel = viewModel,
                onDeviceClick = { device ->
                    navController.navigate(Routes.deviceDetail(device.id))
                },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onRequestPermissions = onRequestPermissions,
            )
        }

        composable(
            route = Routes.DEVICE_DETAIL,
            arguments = listOf(navArgument("deviceId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val encoded = backStackEntry.arguments?.getString("deviceId").orEmpty()
            val deviceId = URLDecoder.decode(encoded, Charsets.UTF_8.name())

            val viewModel: DeviceDetailViewModel = viewModel(
                // A chave amarra o ViewModel ao dispositivo: abrir outro aparelho cria
                // uma instancia nova em vez de reaproveitar o estado do anterior.
                key = deviceId,
                factory = DeviceDetailViewModel.factory(
                    deviceId = deviceId,
                    deviceRepository = container.deviceRepository,
                ),
            )
            DeviceDetailScreen(viewModel = viewModel, onBack = navController::popBackStack)
        }

        composable(Routes.SETTINGS) {
            val viewModel: SettingsViewModel = viewModel(
                factory = SettingsViewModel.factory(
                    scanSettingsRepository = container.scanSettingsRepository,
                    deviceRepository = container.deviceRepository,
                ),
            )
            SettingsScreen(viewModel = viewModel, onBack = navController::popBackStack)
        }
    }
}
