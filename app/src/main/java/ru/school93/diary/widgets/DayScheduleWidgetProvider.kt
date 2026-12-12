package ru.school93.diary.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import ru.school93.diary.MainActivity
import ru.school93.diary.R
import ru.school93.diary.data.ScheduleSeed
import ru.school93.diary.notifications.NotificationFeedbackHelper
import ru.school93.diary.ui.ThemePrefs
import ru.school93.diary.ui.WidgetThemeColors
import java.time.format.DateTimeFormatter
import java.util.Locale

class DayScheduleWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                for (widgetId in appWidgetIds) {
                    updateSingleWidget(context, appWidgetManager, widgetId)
                }
            } catch (_: Throwable) {
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TOGGLE_DAY) {
            val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            val currentlyTomorrow = intent.getBooleanExtra(EXTRA_CURRENT_TOMORROW, false)
            if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                WidgetDataLoader.toggleManualDayMode(context, widgetId, currentlyTomorrow)
                val mgr = AppWidgetManager.getInstance(context)
                mgr.notifyAppWidgetViewDataChanged(widgetId, R.id.widget_day_list)
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        updateSingleWidget(context, mgr, widgetId)
                    } catch (_: Throwable) {
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    private suspend fun updateSingleWidget(
        context: Context,
        mgr: AppWidgetManager,
        widgetId: Int
    ) {
        val colors = ThemePrefs.resolveWidgetColors(context)
        val snapshot = WidgetDataLoader.loadDaySnapshot(context, widgetId)
        val views = RemoteViews(context.packageName, R.layout.widget_day_schedule)

        views.setInt(R.id.widget_day_bg_fill, "setColorFilter", colors.background)
        views.setInt(R.id.widget_day_bg_stroke, "setColorFilter", colors.outlineVariant)
        views.setInt(R.id.widget_day_toggle_fill, "setColorFilter", colors.primaryContainer)
        views.setInt(R.id.widget_day_toggle_stroke, "setColorFilter", colors.primaryBorderTint)

        val ru = Locale("ru")
        val prefix = if (snapshot.isTomorrowMode) "Завтра" else "Сегодня"
        val dateLabel = snapshot.date.format(DateTimeFormatter.ofPattern("EEE, d MMM", ru))
        val warn = if (snapshot.isIncomplete) " (!)" else ""
        val titleText = "$prefix • $dateLabel$warn"
        val toggleText = if (snapshot.isTomorrowMode) "Сегодня" else "Завтра"

        views.setImageViewBitmap(
            R.id.widget_day_title,
            WidgetTextBitmapRenderer.renderTextBitmap(
                context = context,
                text = titleText,
                textSizeSp = 14.5f,
                color = colors.onSurface,
                fontResId = R.font.manrope_bold,
                maxWidthDp = 210
            )
        )
        views.setImageViewBitmap(
            R.id.widget_day_toggle,
            WidgetTextBitmapRenderer.renderTextBitmap(
                context = context,
                text = toggleText,
                textSizeSp = 11.5f,
                color = colors.onPrimaryContainer,
                fontResId = R.font.manrope_semibold,
                maxWidthDp = 90
            )
        )

        val toggleIntent = Intent(context, DayScheduleWidgetProvider::class.java).apply {
            action = ACTION_TOGGLE_DAY
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            putExtra(EXTRA_CURRENT_TOMORROW, snapshot.isTomorrowMode)
        }
        val togglePending = PendingIntent.getBroadcast(
            context,
            widgetId + 2000,
            toggleIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_day_toggle_wrap, togglePending)

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(NotificationFeedbackHelper.EXTRA_OPEN_DATE, snapshot.date.toString())
        }
        val openPending = PendingIntent.getActivity(
            context,
            widgetId + 3000,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_day_title, openPending)

        if (snapshot.lessons.isEmpty()) {
            views.setViewVisibility(R.id.widget_day_list, View.GONE)
            views.setViewVisibility(R.id.widget_day_empty, View.VISIBLE)
            views.setImageViewBitmap(
                R.id.widget_day_empty,
                WidgetTextBitmapRenderer.renderTextBitmap(
                    context = context,
                    text = "В расписании на этот день нет уроков",
                    textSizeSp = 13f,
                    color = colors.onSurfaceVariant,
                    fontResId = R.font.manrope_medium,
                    maxWidthDp = 250
                )
            )
        } else {
            views.setViewVisibility(R.id.widget_day_list, View.VISIBLE)
            views.setViewVisibility(R.id.widget_day_empty, View.GONE)
        }

        val serviceIntent = Intent(context, DayScheduleRemoteService::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
        }
        views.setRemoteAdapter(R.id.widget_day_list, serviceIntent)
        views.setEmptyView(R.id.widget_day_list, R.id.widget_day_empty)

        val rowTemplateIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val rowTemplatePending = PendingIntent.getActivity(
            context,
            widgetId + 4000,
            rowTemplateIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        views.setPendingIntentTemplate(R.id.widget_day_list, rowTemplatePending)

        mgr.updateAppWidget(widgetId, views)
    }

    companion object {
        const val ACTION_TOGGLE_DAY = "ru.school93.diary.ACTION_WIDGET_TOGGLE_DAY"
        const val EXTRA_CURRENT_TOMORROW = "extra_current_tomorrow"
    }
}

class DayScheduleRemoteService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val widgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        )
        return DayScheduleFactory(applicationContext, widgetId)
    }
}

private class DayScheduleFactory(
    private val context: Context,
    private val widgetId: Int
) : RemoteViewsService.RemoteViewsFactory {
    private var snapshot: WidgetDaySnapshot? = null
    private var themeColors: WidgetThemeColors? = null

    override fun onCreate() {}

    override fun onDataSetChanged() {
        themeColors = ThemePrefs.resolveWidgetColors(context)
        snapshot = runCatching {
            runBlocking(Dispatchers.IO) {
                WidgetDataLoader.loadDaySnapshot(context, widgetId)
            }
        }.getOrNull()
    }

    override fun onDestroy() {
        snapshot = null
        themeColors = null
    }

    override fun getCount(): Int = snapshot?.lessons?.size ?: 0

    override fun getViewAt(position: Int): RemoteViews {
        val snap = snapshot ?: return RemoteViews(context.packageName, R.layout.widget_day_lesson_row)
        val item = snap.lessons.getOrNull(position)
            ?: return RemoteViews(context.packageName, R.layout.widget_day_lesson_row)
        val colors = themeColors ?: ThemePrefs.resolveWidgetColors(context)

        val views = RemoteViews(context.packageName, R.layout.widget_day_lesson_row)
        views.setInt(R.id.row_card_fill, "setColorFilter", colors.surface)
        views.setInt(R.id.row_card_stroke, "setColorFilter", colors.outlineVariant)

        views.setImageViewBitmap(
            R.id.row_lesson_num,
            WidgetTextBitmapRenderer.renderTextBitmap(
                context = context,
                text = "${item.lessonNumber}.",
                textSizeSp = 13.5f,
                color = colors.primary,
                fontResId = R.font.manrope_bold,
                maxWidthDp = 28
            )
        )
        views.setImageViewBitmap(
            R.id.row_lesson_subject,
            WidgetTextBitmapRenderer.renderTextBitmap(
                context = context,
                text = item.subjectName,
                textSizeSp = 13.5f,
                color = colors.onSurface,
                fontResId = R.font.manrope_semibold,
                maxWidthDp = 220
            )
        )
        views.setImageViewBitmap(
            R.id.row_lesson_meta,
            WidgetTextBitmapRenderer.renderTextBitmap(
                context = context,
                text = "${item.startTime} – ${item.endTime} • ${ScheduleSeed.formatRoom(item.room)}",
                textSizeSp = 11.5f,
                color = colors.onSurfaceVariant,
                fontResId = R.font.manrope_regular,
                maxWidthDp = 220
            )
        )

        val fillIn = Intent().apply {
            putExtra(NotificationFeedbackHelper.EXTRA_OPEN_DATE, snap.date.toString())
        }
        views.setOnClickFillInIntent(R.id.widget_lesson_row_root, fillIn)
        return views
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = false
}
