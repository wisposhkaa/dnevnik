package ru.school93.diary.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ru.school93.diary.board.SupabaseBoardPrefs
import ru.school93.diary.board.SupabaseBoardSync
import ru.school93.diary.data.DiaryDatabase
import ru.school93.diary.data.ScheduleOverrideManager
import ru.school93.diary.widgets.WidgetUpdateHelper

class UndoScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val undoId = intent.getStringExtra(EXTRA_UNDO_ID) ?: return
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = DiaryDatabase.getInstance(context).diaryDao()
                val restoredDate = ScheduleOverrideManager.undoOverride(dao, undoId)
                if (restoredDate != null) {
                    NotificationSettingsPrefs.setLastStatus(
                        context,
                        "Отменено обновление на $restoredDate"
                    )
                    WidgetUpdateHelper.refreshAll(context)
                    if (SupabaseBoardPrefs.isSharingEnabled(context)) {
                        SupabaseBoardSync.pushNow(context)
                    }
                }
                if (notifId != -1) {
                    NotificationManagerCompat.from(context).cancel(notifId)
                }
            } catch (_: Throwable) {
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val EXTRA_UNDO_ID = "extra_undo_id"
        const val EXTRA_NOTIF_ID = "extra_notif_id"
    }
}
