package ru.school93.diary.sync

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
    private var server: WifiSyncServer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            WifiSyncPrefs.setSyncEnabled(this, false)
            stopSelf()
            return START_NOT_STICKY
        }

        ensureChannel()
        val pin = WifiSyncPrefs.getOrCreatePin(this)
        val openPending = PendingIntent.getActivity(
            this,
            9501,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPending = PendingIntent.getService(
            this,
            9502,
            Intent(this, WifiSyncService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("dnevnik • Wi-Fi синхронизация")
            .setContentText("Ожидает ПК в Wi-Fi • Код: $pin")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openPending)
            .addAction(0, "Остановить", stopPending)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }

        if (server == null) {
            server = WifiSyncServer(applicationContext).also { it.start() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        server?.stop()
        server = null
        super.onDestroy()
    }

    private fun ensureChannel() {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Wi-Fi синхронизация с ПК",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Локальный сервер синхронизации расписания и ДЗ с виджетом на ПК"
        }
        mgr.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "wifi_sync_service"
        const val NOTIF_ID = 9500
        const val ACTION_STOP = "ru.school93.diary.ACTION_STOP_WIFI_SYNC"

        fun start(context: Context) {
            runCatching {
                val intent = Intent(context, WifiSyncService::class.java)
                context.startForegroundService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WifiSyncService::class.java))
        }
    }
}
