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
        alarmMgr.set(AlarmManager.RTC, triggerAtMillis + 2_000L, pending)
    }
}
