package ru.school93.diary.widgets

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import ru.school93.diary.R
import ru.school93.diary.board.SupabaseBoardSync
import ru.school93.diary.sync.WifiSyncServer

object WidgetUpdateHelper {
    fun refreshAll(context: Context) {
        val appContext = context.applicationContext
        runCatching {
            val mgr = AppWidgetManager.getInstance(appContext)

            val dayIds = mgr.getAppWidgetIds(ComponentName(appContext, DayScheduleWidgetProvider::class.java))
            if (dayIds.isNotEmpty()) {
                mgr.notifyAppWidgetViewDataChanged(dayIds, R.id.widget_day_list)
                appContext.sendBroadcast(
                    Intent(appContext, DayScheduleWidgetProvider::class.java).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, dayIds)
                    }
                )
            }

            val nextIds = mgr.getAppWidgetIds(ComponentName(appContext, NextLessonWidgetProvider::class.java))
            if (nextIds.isNotEmpty()) {
                appContext.sendBroadcast(
                    Intent(appContext, NextLessonWidgetProvider::class.java).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, nextIds)
                    }
                )
            }

            val quickHwIds = mgr.getAppWidgetIds(ComponentName(appContext, QuickNextHwWidgetProvider::class.java))
            if (quickHwIds.isNotEmpty()) {
                appContext.sendBroadcast(
                    Intent(appContext, QuickNextHwWidgetProvider::class.java).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, quickHwIds)
                    }
                )
            }
        }

        WifiSyncServer.notifyPcDataChangedAsync(appContext)
        SupabaseBoardSync.scheduleAutoPushIfEnabled(appContext)
    }

    fun refreshWidgetsOnly(context: Context) {
        val appContext = context.applicationContext
        runCatching {
            val mgr = AppWidgetManager.getInstance(appContext)

            val dayIds = mgr.getAppWidgetIds(ComponentName(appContext, DayScheduleWidgetProvider::class.java))
            if (dayIds.isNotEmpty()) {
                mgr.notifyAppWidgetViewDataChanged(dayIds, R.id.widget_day_list)
                appContext.sendBroadcast(
                    Intent(appContext, DayScheduleWidgetProvider::class.java).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, dayIds)
                    }
                )
            }

            val nextIds = mgr.getAppWidgetIds(ComponentName(appContext, NextLessonWidgetProvider::class.java))
            if (nextIds.isNotEmpty()) {
                appContext.sendBroadcast(
                    Intent(appContext, NextLessonWidgetProvider::class.java).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, nextIds)
                    }
                )
            }

            val quickHwIds = mgr.getAppWidgetIds(ComponentName(appContext, QuickNextHwWidgetProvider::class.java))
            if (quickHwIds.isNotEmpty()) {
                appContext.sendBroadcast(
                    Intent(appContext, QuickNextHwWidgetProvider::class.java).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, quickHwIds)
                    }
                )
            }
        }
    }
}
