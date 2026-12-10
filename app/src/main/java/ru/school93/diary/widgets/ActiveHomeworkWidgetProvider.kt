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
import ru.school93.diary.data.DiaryDatabase
import ru.school93.diary.notifications.NotificationFeedbackHelper
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

class ActiveHomeworkWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val items = WidgetDataLoader.loadActiveHomework(context)
                for (widgetId in appWidgetIds) {
                    updateSingleWidget(context, appWidgetManager, widgetId, items.size)
                }
            } catch (_: Throwable) {
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_ROW_CLICK -> {
                val itemAction = intent.getStringExtra(EXTRA_ITEM_ACTION)
                if (itemAction == ITEM_ACTION_DONE) {
                    val hwId = intent.getLongExtra(EXTRA_HW_ID, -1L)
                    if (hwId != -1L) {
                        val pendingResult = goAsync()
                        CoroutineScope(Dispatchers.IO).launch {
                            try {
                                val dao = DiaryDatabase.getInstance(context).diaryDao()
                                dao.updateHomeworkDone(hwId, true)
                                WidgetUpdateHelper.refreshAll(context)
                            } catch (_: Throwable) {
                            } finally {
                                pendingResult.finish()
                            }
                        }
                    }
                } else {
                    val dateStr = intent.getStringExtra(NotificationFeedbackHelper.EXTRA_OPEN_DATE)
                    val openIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        if (!dateStr.isNullOrBlank()) {
                            putExtra(NotificationFeedbackHelper.EXTRA_OPEN_DATE, dateStr)
                        }
                    }
                    runCatching { context.startActivity(openIntent) }
                }
            }
        }
    }

    private fun updateSingleWidget(
        context: Context,
        mgr: AppWidgetManager,
        widgetId: Int,
        count: Int
    ) {
        val views = RemoteViews(context.packageName, R.layout.widget_active_homework)
        views.setTextViewText(
            R.id.widget_hw_title,
            if (count > 0) "Активное ДЗ ($count)" else "Активное ДЗ"
        )

        val addIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_NEXT_HW, true)
        }
        val addPending = PendingIntent.getActivity(
            context,
            widgetId + 6000,
            addIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_hw_add_btn, addPending)

        if (count == 0) {
            views.setViewVisibility(R.id.widget_hw_list, View.GONE)
            views.setViewVisibility(R.id.widget_hw_empty, View.VISIBLE)
        } else {
            views.setViewVisibility(R.id.widget_hw_list, View.VISIBLE)
            views.setViewVisibility(R.id.widget_hw_empty, View.GONE)
        }

        val serviceIntent = Intent(context, ActiveHomeworkRemoteService::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
        }
        views.setRemoteAdapter(R.id.widget_hw_list, serviceIntent)
        views.setEmptyView(R.id.widget_hw_list, R.id.widget_hw_empty)

        val rowClickTemplate = Intent(context, ActiveHomeworkWidgetProvider::class.java).apply {
            action = ACTION_ROW_CLICK
        }
        val rowTemplatePending = PendingIntent.getBroadcast(
            context,
            widgetId + 7000,
            rowClickTemplate,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        views.setPendingIntentTemplate(R.id.widget_hw_list, rowTemplatePending)

        mgr.updateAppWidget(widgetId, views)
    }

    companion object {
        const val ACTION_ROW_CLICK = "ru.school93.diary.ACTION_HW_WIDGET_ROW_CLICK"
        const val EXTRA_ITEM_ACTION = "extra_item_action"
        const val ITEM_ACTION_DONE = "done"
        const val ITEM_ACTION_OPEN = "open"
        const val EXTRA_HW_ID = "extra_hw_id"
        const val EXTRA_OPEN_NEXT_HW = "extra_open_next_hw"
    }
}

class ActiveHomeworkRemoteService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        ActiveHomeworkFactory(applicationContext)
}

private class ActiveHomeworkFactory(
    private val context: Context
) : RemoteViewsService.RemoteViewsFactory {
    private var items: List<WidgetHomeworkItem> = emptyList()

    override fun onCreate() {}

    override fun onDataSetChanged() {
        items = runCatching {
            runBlocking(Dispatchers.IO) {
                WidgetDataLoader.loadActiveHomework(context)
            }
        }.getOrElse { emptyList() }
    }

    override fun onDestroy() {
        items = emptyList()
    }

    override fun getCount(): Int = items.size

    override fun getViewAt(position: Int): RemoteViews {
        val item = items.getOrNull(position)
            ?: return RemoteViews(context.packageName, R.layout.widget_homework_row)

        val views = RemoteViews(context.packageName, R.layout.widget_homework_row)
        val today = LocalDate.now()
        val dateText = when (item.date) {
            today -> "Сегодня"
            today.plusDays(1) -> "Завтра"
            else -> item.date.format(DateTimeFormatter.ofPattern("EEE, d.MM", Locale("ru")))
        }
        views.setTextViewText(R.id.row_hw_subject, item.subjectName)
        views.setTextViewText(R.id.row_hw_date, dateText)
        views.setTextViewText(R.id.row_hw_body, item.text)

        val openFill = Intent().apply {
            putExtra(ActiveHomeworkWidgetProvider.EXTRA_ITEM_ACTION, ActiveHomeworkWidgetProvider.ITEM_ACTION_OPEN)
            putExtra(NotificationFeedbackHelper.EXTRA_OPEN_DATE, item.date.toString())
        }
        views.setOnClickFillInIntent(R.id.row_hw_text_area, openFill)

        val doneFill = Intent().apply {
            putExtra(ActiveHomeworkWidgetProvider.EXTRA_ITEM_ACTION, ActiveHomeworkWidgetProvider.ITEM_ACTION_DONE)
            putExtra(ActiveHomeworkWidgetProvider.EXTRA_HW_ID, item.id)
        }
        views.setOnClickFillInIntent(R.id.row_hw_done_btn, doneFill)
        return views
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = items.getOrNull(position)?.id ?: position.toLong()
    override fun hasStableIds(): Boolean = true
}
