package br.edu.deviceswitcher.core.common

import android.util.Log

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
