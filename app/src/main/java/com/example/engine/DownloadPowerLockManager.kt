package com.example.engine

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager

/**
 * Prevents Android OS radio power-save (DTIM beacon sleep) and CPU throttling
 * during active multi-thread downloads so sustained throughput does not collapse.
 * Automatically released when downloads pause, complete, or stop.
 */
class DownloadPowerLockManager(context: Context) {
    private val appContext = context.applicationContext
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private val lockGuard = Any()
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    fun acquire() {
        synchronized(lockGuard) {
            if (wakeLock == null) {
                wakeLock = runCatching {
                    powerManager?.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK,
                        "AeroDL::DownloadCpuLock"
                    )?.apply {
                        setReferenceCounted(false)
                    }
                }.getOrNull()
            }
            if (wakeLock?.isHeld == false) {
                // Safe 30-minute cap prevents permanent battery drain if process crashes
                runCatching { wakeLock?.acquire(30L * 60L * 1000L) }
            }

            if (wifiLock == null) {
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = runCatching {
                    wifiManager?.createWifiLock(mode, "AeroDL::DownloadWifiLock")?.apply {
                        setReferenceCounted(false)
                    }
                }.getOrNull()
            }
            if (wifiLock?.isHeld == false) {
                runCatching { wifiLock?.acquire() }
            }
        }
    }

    fun release() {
        synchronized(lockGuard) {
            runCatching {
                if (wakeLock?.isHeld == true) wakeLock?.release()
            }
            runCatching {
                if (wifiLock?.isHeld == true) wifiLock?.release()
            }
        }
    }
}
