package com.myanim.kondi.data.download

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.myanim.kondi.R
import timber.log.Timber

class VideoDownloadService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        promoteToForeground()
        acquireLocks()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        promoteToForeground()

        if (intent?.action == ACTION_STOP) {
            releaseLocks()
            try {
                if (Build.VERSION.SDK_INT >= 24) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } else {
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                }
            } catch (_: Exception) {}
            stopSelf()
            return START_NOT_STICKY
        }

        acquireLocks()
        try {
            VideoDownloadManager.getInstance(applicationContext).triggerQueueProcessing()
        } catch (_: Exception) {}
        return START_NOT_STICKY
    }

    private fun acquireLocks() {
        try {
            if (wakeLock == null) {
                val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = powerManager?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "kondi:VideoDownloadWakeLock"
                )?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld != true) {
                // Safety timeout: 6 hours max
                wakeLock?.acquire(6 * 60 * 60 * 1000L)
                Timber.d("VideoDownloadService: Partial WakeLock acquired")
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to acquire WakeLock")
        }

        try {
            if (wifiLock == null) {
                val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL
                }
                wifiLock = wifiManager?.createWifiLock(lockMode, "kondi:VideoDownloadWifiLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld != true) {
                wifiLock?.acquire()
                Timber.d("VideoDownloadService: High-Perf WifiLock acquired")
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to acquire WifiLock")
        }
    }

    private fun releaseLocks() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
                Timber.d("VideoDownloadService: WakeLock released")
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to release WakeLock")
        }
        try {
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
                Timber.d("VideoDownloadService: WifiLock released")
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to release WifiLock")
        }
    }

    override fun onDestroy() {
        releaseLocks()
        super.onDestroy()
    }

    private fun promoteToForeground() {
        // Ensure channel exists
        DownloadNotificationManager.getInstance(this)

        val notification = NotificationCompat.Builder(this, "downloads")
            .setContentTitle(getString(R.string.app_name))
            .setContentText("İndirmeler arka planda kesintisiz devam ediyor")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(FOREGROUND_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(FOREGROUND_NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Timber.w(e, "Foreground start with DATA_SYNC type failed, trying fallback without type")
            try {
                startForeground(FOREGROUND_NOTIFICATION_ID, notification)
            } catch (e2: Exception) {
                Timber.e(e2, "startForeground fallback failed")
            }
        }
    }

    companion object {
        const val ACTION_START = "com.myanim.kondi.action.START_DOWNLOAD_SERVICE"
        const val ACTION_STOP = "com.myanim.kondi.action.STOP_DOWNLOAD_SERVICE"

        /**
         * Foreground bildiriminin ID'si. Diğer indirme bildirimleriyle çakışmaması için
         * ayrı bir değer kullanılır.
         */
        const val FOREGROUND_NOTIFICATION_ID = 9999
    }
}
