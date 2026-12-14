package com.example.app.push

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.example.app.MainActivity
import com.example.app.data.DownloadCenter
import com.example.app.data.DownloadState
import com.example.app.i18n.strings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Keeps the process alive while [DownloadCenter] works, and shows how far it got. The downloads
 * themselves run in the center, not here: this service only holds the foreground notification, which
 * is what stops Android from freezing the app a few seconds after it is closed or minimised.
 *
 * Started when the queue gets work (`DownloadCenter.keepAlive(true)`), stopped when it is empty.
 * It cannot outlive the process being killed by the user's «Force stop» — nothing can.
 */
class DownloadService : Service() {
    private var scope: CoroutineScope? = null
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createNotificationChannels(this)
        val first = build(0, DownloadCenter.jobs.value.size.coerceAtLeast(1))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, first)
        }
        if (watcher == null) {
            val s = CoroutineScope(SupervisorJob() + Dispatchers.Main)
            scope = s
            watcher = s.launch {
                DownloadCenter.jobs.collect { jobs ->
                    val total = jobs.size
                    val done = jobs.count { it.state == DownloadState.DONE }
                    getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, build(done, total))
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope?.cancel()
        super.onDestroy()
    }

    private fun build(done: Int, total: Int): Notification {
        val open = android.app.PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, DOWNLOADS_CHANNEL_ID)
            .setContentTitle(strings.downloadingNotification(done, total))
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setProgress(total, done, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 7421

        /** Wired to [DownloadCenter.keepAlive] at app start. */
        fun install(context: Context) {
            val app = context.applicationContext
            DownloadCenter.keepAlive = { busy ->
                runCatching {
                    val intent = Intent(app, DownloadService::class.java)
                    if (busy) app.startForegroundService(intent) else app.stopService(intent)
                }
            }
        }
    }
}
