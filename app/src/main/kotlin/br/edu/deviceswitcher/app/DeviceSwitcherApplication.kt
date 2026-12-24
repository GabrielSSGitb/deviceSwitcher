package br.edu.deviceswitcher.app

import android.app.Application
import br.edu.deviceswitcher.app.di.AppContainer

/**
 * Dono do [AppContainer]. Nenhuma outra classe cria dependencias.
 */
class DeviceSwitcherApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
    }
}
