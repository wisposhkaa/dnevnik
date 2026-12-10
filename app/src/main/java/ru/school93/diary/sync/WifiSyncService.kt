package ru.school93.diary.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import ru.school93.diary.MainActivity

class WifiSyncService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            WifiSyncPrefs.setBackgroundSyncEnabled(this, false)
            stopSelf()
            return START_NOT_STICKY
        }

        ensureChannel(this)
        val notification = buildNotification(this, connected = false)

        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        }.isSuccess
        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }

        WifiSyncServer.ensureStarted(applicationContext)
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
        super.onTimeout(startId, fgsType)
    }

    override fun onDestroy() {
        // Only stop server if sync master switch was turned off; otherwise in-app keeps running
        if (!WifiSyncPrefs.isSyncEnabled(applicationContext)) {
            WifiSyncServer.stopAll()
        }
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "wifi_sync_service"
        const val NOTIF_ID = 9500
        const val ACTION_STOP = "ru.school93.diary.ACTION_STOP_WIFI_SYNC"

        private fun ensureChannel(context: Context) {
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Wi-Fi синхронизация с ПК",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Локальный сервер синхронизации расписания и ДЗ с виджетом на ПК"
            }
            mgr.createNotificationChannel(channel)
        }

        private fun buildNotification(context: Context, connected: Boolean): Notification {
            val pin = WifiSyncPrefs.getOrCreatePin(context)
            val openPending = PendingIntent.getActivity(
                context,
                9501,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val stopPending = PendingIntent.getService(
                context,
                9502,
                Intent(context, WifiSyncService::class.java).apply { action = ACTION_STOP },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val text = if (connected) {
                "Синхронизировано с ПК • Код: $pin"
            } else {
                "Подключение к ПК • Код: $pin"
            }
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("dnevnik • Wi-Fi синхронизация")
                .setContentText(text)
                .setOngoing(true)
                .setSilent(true)
                .setContentIntent(openPending)
                .addAction(0, "Скрыть фон", stopPending)
                .build()
        }

        fun onPcConnected(context: Context, @Suppress("UNUSED_PARAMETER") pcIp: String) {
            if (!WifiSyncPrefs.isSyncEnabled(context) || !WifiSyncPrefs.isBackgroundSyncEnabled(context)) return
            runCatching {
                ensureChannel(context)
                val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                mgr.notify(NOTIF_ID, buildNotification(context, connected = true))
            }
        }

        fun applySyncMode(context: Context) {
            if (!WifiSyncPrefs.isSyncEnabled(context)) {
                stop(context)
                WifiSyncServer.stopAll()
                return
            }
            if (WifiSyncPrefs.isBackgroundSyncEnabled(context)) {
                start(context)
            } else {
                stop(context)
                WifiSyncServer.ensureStarted(context)
            }
        }

        fun start(context: Context) {
            runCatching {
                val intent = Intent(context, WifiSyncService::class.java)
                context.startForegroundService(intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, WifiSyncService::class.java))
            }
        }
    }
}
