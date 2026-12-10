package ru.school93.diary.notifications

import android.app.Notification
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import ru.school93.diary.data.BellSchedulePrefs
import ru.school93.diary.data.DiaryDatabase
import ru.school93.diary.data.ScheduleOverrideManager
import ru.school93.diary.widgets.WidgetUpdateHelper
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class SelfMaxNotificationListener : NotificationListenerService() {

    private val exceptionHandler = CoroutineExceptionHandler { _, _ -> }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        if (sbn.packageName == applicationContext.packageName) return

        val monitoredPackage = NotificationSettingsPrefs.getMonitoredPackage(this) ?: return
        if (sbn.packageName != monitoredPackage) return

        val isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val candidates = extractCandidateTexts(notification.extras)
        if (candidates.isEmpty()) return

        val receivedAt = LocalDateTime.ofInstant(
            Instant.ofEpochMilli(sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()),
            ZoneId.systemDefault()
        )
        val timeStamp = receivedAt.format(DateTimeFormatter.ofPattern("HH:mm"))

        scope.launch {
            runCatching {
                BellSchedulePrefs.init(applicationContext)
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
                    )

                if (bestParsed == null) {
                    if (!isGroupSummary) {
                        val preview = candidates.maxByOrNull { it.length }.orEmpty().replace('\n', ' ').take(70)
                        NotificationSettingsPrefs.setLastStatus(
                            applicationContext,
                            "[$timeStamp] Пуш получен, но это не список уроков: «$preview»"
                        )
                    }
                    return@runCatching
                }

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
                    return@runCatching
                }
                NotificationSettingsPrefs.recordSignature(applicationContext, signature)

                val result = ScheduleOverrideManager.applyParsedSchedule(dao, bestParsed)
                val statusSuffix = if (result.isIncomplete) " (неполное)" else ""
                NotificationSettingsPrefs.setLastStatus(
                    applicationContext,
                    "[$timeStamp] Обновлено ${result.targetDate}: ${result.lessonCount} ур.$statusSuffix"
                )

                WidgetUpdateHelper.refreshAll(applicationContext)
                NotificationFeedbackHelper.showScheduleUpdated(applicationContext, result)
            }
        }
    }

    private fun extractCandidateTexts(extras: Bundle?): List<String> {
        if (extras == null) return emptyList()
        val result = mutableListOf<String>()

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val bigTitle = extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()

        if (bigText.isNotEmpty()) {
            result += bigText
            if (title.isNotEmpty()) result += "$title\n$bigText"
            if (bigTitle.isNotEmpty()) result += "$bigTitle\n$bigText"
        }
        if (text.isNotEmpty()) {
            result += text
            if (title.isNotEmpty()) result += "$title\n$text"
        }

        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        if (!textLines.isNullOrEmpty()) {
            val joined = textLines.joinToString("\n") { it.toString() }
            result += joined
            if (title.isNotEmpty()) result += "$title\n$joined"
        }

        // Always use untyped getParcelableArray + safe Bundle cast: on Android 13+, typed Bundle::class.java
        // returns null when the sender stored Parcelable[] (e.g. NotificationCompat.MessagingStyle)
        @Suppress("DEPRECATION")
        val msgBundles = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            ?.mapNotNull { it as? Bundle }
            .orEmpty()
        if (msgBundles.isNotEmpty()) {
            val msgTexts = msgBundles.mapNotNull { it.getCharSequence("text")?.toString()?.trim() }.filter { it.isNotEmpty() }
            result += msgTexts
            if (msgTexts.size > 1) {
                result += msgTexts.joinToString("\n")
            }
            if (title.isNotEmpty()) {
                msgTexts.forEach { result += "$title\n$it" }
            }
        }

        @Suppress("DEPRECATION")
        val histBundles = extras.getParcelableArray(Notification.EXTRA_HISTORIC_MESSAGES)
            ?.mapNotNull { it as? Bundle }
            .orEmpty()
        if (histBundles.isNotEmpty()) {
            val histTexts = histBundles.mapNotNull { it.getCharSequence("text")?.toString()?.trim() }.filter { it.isNotEmpty() }
            result += histTexts
        }

        return result.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }
}
