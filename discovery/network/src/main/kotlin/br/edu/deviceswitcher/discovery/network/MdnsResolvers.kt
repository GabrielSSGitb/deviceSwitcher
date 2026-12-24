package br.edu.deviceswitcher.discovery.network

import android.annotation.SuppressLint
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.annotation.RequiresApi
import br.edu.deviceswitcher.core.common.Logger
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Adapta as duas APIs de resolucao mDNS do Android para uma unica funcao suspensa.
 *
 * O Android 14 substituiu `resolveService` por `registerServiceInfoCallback`. As duas
 * sao baseadas em callback e nenhuma e cancelavel do jeito que uma corrotina espera -
 * por isso o uso de [suspendCancellableCoroutine] com `invokeOnCancellation` para nao
 * vazar listener quando a varredura e interrompida.
 */
internal object MdnsResolvers {

    private val callbackExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "mdns-resolver").apply { isDaemon = true }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    suspend fun resolveWithCallback(
        nsdManager: NsdManager,
        serviceInfo: NsdServiceInfo,
    ): NsdServiceInfo? = suspendCancellableCoroutine { continuation ->
        var callback: NsdManager.ServiceInfoCallback? = null

        val created = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                if (continuation.isActive) continuation.resume(null)
            }

            override fun onServiceUpdated(info: NsdServiceInfo) {
                if (continuation.isActive) continuation.resume(info)
                callback?.let { safeUnregister(nsdManager, it) }
            }

            override fun onServiceLost() {
                if (continuation.isActive) continuation.resume(null)
            }

            override fun onServiceInfoCallbackUnregistered() = Unit
        }
        callback = created

        runCatching {
            nsdManager.registerServiceInfoCallback(serviceInfo, callbackExecutor, created)
        }.onFailure {
            Logger.w("mdns", "registerServiceInfoCallback falhou", it)
            if (continuation.isActive) continuation.resume(null)
        }

        continuation.invokeOnCancellation { safeUnregister(nsdManager, created) }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun safeUnregister(nsdManager: NsdManager, callback: NsdManager.ServiceInfoCallback) {
        runCatching { nsdManager.unregisterServiceInfoCallback(callback) }
    }

    @SuppressLint("NewApi")
    @Suppress("DEPRECATION")
    suspend fun resolveLegacy(
        nsdManager: NsdManager,
        serviceInfo: NsdServiceInfo,
    ): NsdServiceInfo? = suspendCancellableCoroutine { continuation ->
        val listener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                Logger.d("mdns", "Resolucao falhou para ${info.serviceName} (codigo $errorCode)")
                if (continuation.isActive) continuation.resume(null)
            }

            override fun onServiceResolved(info: NsdServiceInfo) {
                if (continuation.isActive) continuation.resume(info)
            }
        }
        runCatching { nsdManager.resolveService(serviceInfo, listener) }
            .onFailure { if (continuation.isActive) continuation.resume(null) }
    }
}
