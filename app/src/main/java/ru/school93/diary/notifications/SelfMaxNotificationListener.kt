package ru.school93.diary.notifications

import android.app.Notification
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import ru.school93.diary.data.DiaryDatabase
import ru.school93.diary.data.ScheduleOverrideManager
import ru.school93.diary.widgets.WidgetUpdateHelper
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class SelfMaxNotificationListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        if (sbn.packageName == applicationContext.packageName) return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val monitoredPackage = NotificationSettingsPrefs.getMonitoredPackage(this) ?: return
        if (sbn.packageName != monitoredPackage) return

        val candidates = extractCandidateTexts(notification.extras)
        if (candidates.isEmpty()) return

        val receivedAt = LocalDateTime.ofInstant(
            Instant.ofEpochMilli(sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()),
            ZoneId.systemDefault()
        )

        scope.launch {
            val db = DiaryDatabase.getInstance(applicationContext)
            db.ensureSeeded()
            val dao = db.diaryDao()
            val baseSlots = dao.getAllScheduleSlotsSync()
            val knownSubjects = dao.getAllSubjectsSync().map { it.name }

            val bestParsed = candidates
                .mapNotNull { candidate ->
                    ScheduleMessageParser.parse(candidate, receivedAt, baseSlots, knownSubjects)
                }
                .maxWithOrNull(
                    compareBy<ParsedScheduleMessage>(
                        { if (!it.isIncomplete) 1 else 0 },
                        { it.lessons.size }
                    )
                ) ?: return@launch

            val signature = buildString {
                append(bestParsed.targetDate)
                append('|')
                append(bestParsed.isIncomplete)
                append('|')
                bestParsed.lessons.forEach {
                    append("${it.lessonNumber}:${it.subjectName}:${it.room};")
                }
            }

            if (NotificationSettingsPrefs.isDuplicateRecently(applicationContext, signature)) {
                return@launch
            }
            NotificationSettingsPrefs.recordSignature(applicationContext, signature)

            val result = ScheduleOverrideManager.applyParsedSchedule(dao, bestParsed)
            val timeStamp = receivedAt.format(DateTimeFormatter.ofPattern("HH:mm"))
            val statusSuffix = if (result.isIncomplete) " (неполное)" else ""
            NotificationSettingsPrefs.setLastStatus(
                applicationContext,
                "[$timeStamp] Обновлено ${result.targetDate}: ${result.lessonCount} ур.$statusSuffix"
            )

            WidgetUpdateHelper.refreshAll(applicationContext)
            NotificationFeedbackHelper.showScheduleUpdated(applicationContext, result)
        }
    }

    private fun extractCandidateTexts(extras: Bundle?): List<String> {
        if (extras == null) return emptyList()
        val result = mutableListOf<String>()

        extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.let { result += it }
        extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.let { result += it }

        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        if (!textLines.isNullOrEmpty()) {
            result += textLines.joinToString("\n") { it.toString() }
        }

        val messages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelableArray(Notification.EXTRA_MESSAGES, Bundle::class.java)
        } else {
            @Suppress("DEPRECATION")
            extras.getParcelableArray(Notification.EXTRA_MESSAGES)
                ?.mapNotNull { it as? Bundle }
                ?.toTypedArray()
        }

        if (!messages.isNullOrEmpty()) {
            messages.mapNotNull { it.getCharSequence("text")?.toString() }.forEach { result += it }
        }

        return result.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }
}
