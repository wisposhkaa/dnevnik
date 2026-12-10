package ru.school93.diary.widgets

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ru.school93.diary.MainActivity
import ru.school93.diary.R
import ru.school93.diary.notifications.NotificationFeedbackHelper

class NextLessonWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val act = intent.action
        if (act == Intent.ACTION_TIME_CHANGED || act == Intent.ACTION_TIMEZONE_CHANGED || act == Intent.ACTION_BOOT_COMPLETED) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(android.content.ComponentName(context, NextLessonWidgetProvider::class.java))
            if (ids.isNotEmpty()) onUpdate(context, mgr, ids)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val snap = runCatching { WidgetDataLoader.loadNextLesson(context) }.getOrElse {
                    WidgetNextLessonSnapshot(
                        statusText = "Расписание",
                        subjectName = "Открой дневник",
                        metaText = "Нажми для обновления",
                        homeworkText = null,
                        targetDate = java.time.LocalDate.now().plusDays(1),
                        nextTransitionMillis = null
                    )
                }
                for (widgetId in appWidgetIds) {
                    val views = RemoteViews(context.packageName, R.layout.widget_next_lesson)
                    views.setTextViewText(R.id.widget_next_status, snap.statusText)
                    views.setTextViewText(R.id.widget_next_subject, snap.subjectName)
                    views.setTextViewText(R.id.widget_next_meta, snap.metaText)

                    if (snap.countdownBaseElapsedRealtime != null) {
                        views.setViewVisibility(R.id.widget_next_timer, View.VISIBLE)
                        views.setChronometerCountDown(R.id.widget_next_timer, true)
                        views.setChronometer(
                            R.id.widget_next_timer,
                            snap.countdownBaseElapsedRealtime,
                            null,
                            true
                        )
                    } else {
                        views.setChronometer(R.id.widget_next_timer, android.os.SystemClock.elapsedRealtime(), null, false)
                        views.setViewVisibility(R.id.widget_next_timer, View.GONE)
                    }

                    if (!snap.homeworkText.isNullOrBlank()) {
                        views.setViewVisibility(R.id.widget_next_hw, View.VISIBLE)
                        views.setTextViewText(R.id.widget_next_hw, "ДЗ: ${snap.homeworkText}")
                    } else {
                        views.setViewVisibility(R.id.widget_next_hw, View.GONE)
                    }

                    val openIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(NotificationFeedbackHelper.EXTRA_OPEN_DATE, snap.targetDate.toString())
                    }
                    val openPending = PendingIntent.getActivity(
                        context,
                        widgetId + 5000,
                        openIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.widget_next_root, openPending)
                    appWidgetManager.updateAppWidget(widgetId, views)
                }

                scheduleNextTransition(context, appWidgetIds, snap.nextTransitionMillis)
            } catch (_: Throwable) {
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun scheduleNextTransition(context: Context, widgetIds: IntArray, triggerAtMillis: Long?) {
        if (triggerAtMillis == null || widgetIds.isEmpty()) return
        val alarmMgr = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, NextLessonWidgetProvider::class.java).apply {
            action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, widgetIds)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            9102,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val at = triggerAtMillis + 1_500L
        runCatching {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S && !alarmMgr.canScheduleExactAlarms()) {
                alarmMgr.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            } else {
                alarmMgr.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            }
        }.onFailure {
            runCatching { alarmMgr.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending) }
        }
    }
}
