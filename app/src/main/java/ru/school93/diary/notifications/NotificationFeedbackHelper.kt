package ru.school93.diary.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import ru.school93.diary.MainActivity
import ru.school93.diary.data.OverrideApplyResult
import java.time.format.DateTimeFormatter
import java.util.Locale

object NotificationFeedbackHelper {
    const val CHANNEL_ID = "schedule_updates"
    const val EXTRA_OPEN_DATE = "extra_open_date"

    fun ensureChannel(context: Context) {
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Обновления расписания",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Уведомления об автоматическом обновлении расписания из мессенджера"
        }
        mgr.createNotificationChannel(channel)
    }

    fun hasPostNotificationPermission(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    fun showScheduleUpdated(context: Context, result: OverrideApplyResult) {
        if (!hasPostNotificationPermission(context)) return
        ensureChannel(context)

        val ru = Locale("ru")
        val dateText = result.targetDate.format(DateTimeFormatter.ofPattern("d MMMM", ru))
        val notifId = result.targetDate.toEpochDay().toInt()

        val title = if (result.isIncomplete) {
            "Расписание на $dateText обновлено частично"
        } else {
            "Расписание на $dateText обновлено"
        }

        val sb = StringBuilder()
        if (result.isIncomplete) {
            sb.append("Распознано уроков: ${result.lessonCount}. Сообщение обрезалось — допиши остальные уроки вручную.")
        } else {
            sb.append("Загружено уроков: ${result.lessonCount}.")
        }
        if (result.movedNotices.isNotEmpty()) {
            val shortFmt = DateTimeFormatter.ofPattern("d.MM", ru)
            val movedStr = result.movedNotices.joinToString(", ") { notice ->
                "${notice.subjectName} (${notice.fromDate.format(shortFmt)} → ${notice.toDate.format(shortFmt)})"
            }
            sb.append("\nПеренесено ДЗ: $movedStr")
        }
        val bodyText = sb.toString()

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_DATE, result.targetDate.toString())
        }
        val openPending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val undoIntent = Intent(context, UndoScheduleReceiver::class.java).apply {
            putExtra(UndoScheduleReceiver.EXTRA_UNDO_ID, result.undoId)
            putExtra(UndoScheduleReceiver.EXTRA_NOTIF_ID, notifId)
        }
        val undoPending = PendingIntent.getBroadcast(
            context,
            notifId + 10_000,
            undoIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_my_calendar)
            .setContentTitle(title)
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .addAction(0, "Отменить", undoPending)
            .build()

        NotificationManagerCompat.from(context).notify(notifId, notification)
    }
}
