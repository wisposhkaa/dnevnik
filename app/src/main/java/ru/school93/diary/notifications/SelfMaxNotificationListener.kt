package ru.school93.diary.notifications

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import ru.school93.diary.board.SupabaseBoardPrefs
import ru.school93.diary.board.SupabaseBoardSync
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

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        isListenerBound = true
        lastBoundAtMs = System.currentTimeMillis()
        scope.launch {
            runCatching {
                activeNotifications?.forEach { processSbn(it) }
            }
        }
    }

    override fun onListenerDisconnected() {
        isListenerBound = false
        instance = null
        runCatching {
            requestRebind(ComponentName(this, SelfMaxNotificationListener::class.java))
        }
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        isListenerBound = false
        if (instance === this) instance = null
        scope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) {
            isListenerBound = true
            processSbn(sbn)
        }
    }

    private fun processSbn(sbn: StatusBarNotification) {
        val notification = sbn.notification ?: return
        if (sbn.packageName == applicationContext.packageName) return
        if (!NotificationSettingsPrefs.isListenerFeatureEnabled(this)) return

        val monitoredPackage = NotificationSettingsPrefs.getMonitoredPackage(this) ?: return
        if (sbn.packageName != monitoredPackage) return

        val isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val receivedAt = LocalDateTime.ofInstant(
            Instant.ofEpochMilli(sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()),
            ZoneId.systemDefault()
        )
        val timeStamp = receivedAt.format(DateTimeFormatter.ofPattern("HH:mm"))

        val candidates = extractCandidateTexts(notification)
        if (candidates.isEmpty()) {
            if (!isGroupSummary) {
                NotificationSettingsPrefs.setLastStatus(
                    applicationContext,
                    "[$timeStamp] Пуш от $monitoredPackage без читаемого текста (проверь Защиту приложений / показ текста на экране)"
                )
            }
            return
        }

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
                if (SupabaseBoardPrefs.isSharingEnabled(applicationContext)) {
                    SupabaseBoardSync.pushNow(applicationContext)
                }
            }
        }
    }

    private fun extractCandidateTexts(notification: Notification): List<String> {
        val result = mutableListOf<String>()

        fun extractFromBundle(extras: Bundle?) {
            if (extras == null) return
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            val bigTitle = extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()?.trim().orEmpty()
            val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
            val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
            val summaryText = extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()?.trim().orEmpty()

            if (bigText.isNotEmpty()) {
                result += bigText
                if (title.isNotEmpty()) result += "$title\n$bigText"
                if (bigTitle.isNotEmpty()) result += "$bigTitle\n$bigText"
            }
            if (text.isNotEmpty()) {
                result += text
                if (title.isNotEmpty()) result += "$title\n$text"
            }
            if (subText.isNotEmpty()) result += subText
            if (summaryText.isNotEmpty()) result += summaryText

            val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            if (!textLines.isNullOrEmpty()) {
                val joined = textLines.joinToString("\n") { it.toString() }
                result += joined
                if (title.isNotEmpty()) result += "$title\n$joined"
            }

            // Always use untyped getParcelableArray + safe Bundle cast for Android 13–15 MessagingStyle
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
        }

        extractFromBundle(notification.extras)
        extractFromBundle(notification.publicVersion?.extras)

        notification.tickerText?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            result += it
        }

        // Official AndroidX MessagingStyle extractor (handles Parcelable/Bundle quirks across OEMs)
        runCatching {
            val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
            if (style != null) {
                val conv = style.conversationTitle?.toString()?.trim().orEmpty()
                val styleMsgs = (style.historicMessages + style.messages)
                    .mapNotNull { it.text?.toString()?.trim() }
                    .filter { it.isNotEmpty() }
                result += styleMsgs
                if (styleMsgs.size > 1) {
                    result += styleMsgs.joinToString("\n")
                }
                if (conv.isNotEmpty()) {
                    styleMsgs.forEach { result += "$conv\n$it" }
                }
            }
        }

        return result.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    companion object {
        @Volatile
        var isListenerBound: Boolean = false
            private set

        @Volatile
        var lastBoundAtMs: Long = 0L
            private set

        @Volatile
        private var instance: SelfMaxNotificationListener? = null

        fun scanActiveNotificationsNow(): Boolean {
            val svc = instance ?: return false
            return runCatching {
                svc.activeNotifications?.forEach { svc.processSbn(it) }
            }.isSuccess
        }

        fun forceRebind(context: Context) {
            val appCtx = context.applicationContext
            val cn = ComponentName(appCtx, SelfMaxNotificationListener::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                runCatching { requestRebind(cn) }
            }
            runCatching {
                val pm = appCtx.packageManager
                pm.setComponentEnabledSetting(
                    cn,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
                pm.setComponentEnabledSetting(
                    cn,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                runCatching { requestRebind(cn) }
            }
        }
    }
}
