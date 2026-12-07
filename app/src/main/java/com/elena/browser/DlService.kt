package com.elena.browser

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Keeps the process alive while downloads are running, with a notification. Stops itself when idle. */
class DlService : Service() {
    companion object {
        const val NID = 7
        const val ACTION_PAUSE_ALL = "com.elena.browser.PAUSE_ALL"
    }

    private var job: Job? = null
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PAUSE_ALL) Engine.pauseAll()
        try {
            val n = Notif.summary(this)
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NID, n)
            }
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        acquireLocks()
        if (job == null) {
            job = appScope.launch(Dispatchers.Main) {
                Downloads.items.collect { items ->
                    if (items.none { it.active }) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        try {
                            NotificationManagerCompat.from(this@DlService).notify(NID, Notif.summary(this@DlService))
                        } catch (e: SecurityException) {
                        }
                    }
                }
            }
        }
        return START_STICKY
    }

    private fun acquireLocks() {
        try {
            if (wake == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "elenabrowser:dl").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
            if (wifi == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                @Suppress("DEPRECATION")
                wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "elenabrowser:wifi").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        } catch (e: Exception) {
        }
    }

    override fun onDestroy() {
        job?.cancel()
        job = null
        try {
            wake?.release()
            wifi?.release()
        } catch (e: Exception) {
        }
        wake = null
        wifi = null
        super.onDestroy()
    }
}
