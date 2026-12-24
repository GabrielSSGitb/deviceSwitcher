package br.edu.deviceswitcher.core.common

import android.util.Log

/**
 * Log centralizado com uma tag unica.
 *
 * Durante uma varredura dezenas de corrotinas escrevem ao mesmo tempo; uma tag comum
 * deixa `adb logcat -s DeviceSwitcher` legivel.
 */
object Logger {

    private const val TAG = "DeviceSwitcher"

    var verbose: Boolean = true

    fun d(scope: String, message: String) {
        if (verbose) Log.d(TAG, "[$scope] $message")
    }

    fun w(scope: String, message: String, error: Throwable? = null) {
        Log.w(TAG, "[$scope] $message", error)
    }

    fun e(scope: String, message: String, error: Throwable? = null) {
        Log.e(TAG, "[$scope] $message", error)
    }
}
