package ru.school93.diary.widgets

import android.content.Context
import android.os.SystemClock
import ru.school93.diary.data.BellSchedulePrefs
import ru.school93.diary.data.DiaryDatabase
import ru.school93.diary.data.HomeworkEntryEntity
import ru.school93.diary.data.ScheduleSeed
import ru.school93.diary.notifications.SubjectNormalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class WidgetLessonRow(
    val lessonNumber: Int,
    val subjectName: String,
    val startTime: String,
    val endTime: String,
    val room: String,
    val homeworkPreview: String,
    val isDone: Boolean
)

data class WidgetDaySnapshot(
    val date: LocalDate,
    val isTomorrowMode: Boolean,
    val isIncomplete: Boolean,
    val lessons: List<WidgetLessonRow>
)

data class WidgetNextLessonSnapshot(
    val statusText: String,
    val subjectName: String,
    val metaText: String,
    val homeworkText: String?,
    val targetDate: LocalDate,
    val nextTransitionMillis: Long?,
    val countdownBaseElapsedRealtime: Long? = null
)

object WidgetDataLoader {
    private const val PREFS = "dnevnik_widgets"
    private const val KEY_DAY_MODE_PREFIX = "day_mode_"
    private const val KEY_NEXT_LESSON_OFFSET_SEC = "next_lesson_bell_offset_sec"

    fun getNextLessonOffsetSeconds(context: Context): Int =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_NEXT_LESSON_OFFSET_SEC, 0)
            .coerceIn(-300, 300)

    fun setNextLessonOffsetSeconds(context: Context, seconds: Int) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_NEXT_LESSON_OFFSET_SEC, seconds.coerceIn(-300, 300))
            .apply()
    }

    fun getManualDayMode(context: Context, appWidgetId: Int): Boolean? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "$KEY_DAY_MODE_PREFIX$appWidgetId"
        return if (prefs.contains(key)) prefs.getBoolean(key, false) else null
    }

    fun toggleManualDayMode(context: Context, appWidgetId: Int, currentIsTomorrow: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("$KEY_DAY_MODE_PREFIX$appWidgetId", !currentIsTomorrow)
            .apply()
    }

    suspend fun loadDaySnapshot(context: Context, appWidgetId: Int): WidgetDaySnapshot {
        BellSchedulePrefs.init(context)
        val db = DiaryDatabase.getInstance(context)
        db.ensureSeeded()
        val dao = db.diaryDao()
        val today = LocalDate.now()

        val manual = getManualDayMode(context, appWidgetId)
        val useTomorrow = manual ?: true

        val targetDate = resolveDayDate(today, useTomorrow)
        val knownSubjects = dao.getAllScheduleSlotsSync().map { it.subjectName }.distinct()
        val lessons = loadEffectiveLessonsForDate(dao, targetDate, knownSubjects, includeHomework = false)
        val meta = dao.getOverrideMetaForDateSync(targetDate.toString())

        return WidgetDaySnapshot(
            date = targetDate,
            isTomorrowMode = targetDate != today,
            isIncomplete = meta?.isIncomplete == true,
            lessons = lessons
        )
    }

    suspend fun loadNextLesson(context: Context): WidgetNextLessonSnapshot {
        BellSchedulePrefs.init(context)
        val db = DiaryDatabase.getInstance(context)
        db.ensureSeeded()
        val dao = db.diaryDao()
        val today = LocalDate.now()
        val now = LocalTime.now()
        val offsetSec = getNextLessonOffsetSeconds(context).toLong()
        val knownSubjects = dao.getAllScheduleSlotsSync().map { it.subjectName }.distinct()

        if (today.dayOfWeek != DayOfWeek.SUNDAY) {
            val todayLessons = loadEffectiveLessonsForDate(dao, today, knownSubjects, includeHomework = true)
            for (lesson in todayLessons) {
                val baseStart = parseTimeOrNull(lesson.startTime) ?: continue
                val baseEnd = parseTimeOrNull(lesson.endTime) ?: continue
                val shiftedStart = baseStart.plusSeconds(offsetSec)
                val shiftedEnd = baseEnd.plusSeconds(offsetSec)

                if (!now.isBefore(shiftedStart) && now.isBefore(shiftedEnd)) {
                    val remMs = ChronoUnit.MILLIS.between(now, shiftedEnd).coerceAtLeast(1_000L)
                    val trigger = today.atTime(shiftedEnd).atZone(ZoneId.systemDefault())
                        .toInstant().toEpochMilli()
                    return WidgetNextLessonSnapshot(
                        statusText = "Идёт ${lesson.lessonNumber} урок • до конца",
                        subjectName = lesson.subjectName,
                        metaText = "${lesson.startTime} – ${lesson.endTime} • ${ScheduleSeed.formatRoom(lesson.room)}",
                        homeworkText = lesson.homeworkPreview.takeIf { it.isNotBlank() },
                        targetDate = today,
                        nextTransitionMillis = trigger,
                        countdownBaseElapsedRealtime = SystemClock.elapsedRealtime() + remMs
                    )
                }
                if (now.isBefore(shiftedStart)) {
                    val remMs = ChronoUnit.MILLIS.between(now, shiftedStart).coerceAtLeast(1_000L)
                    val trigger = today.atTime(shiftedStart).atZone(ZoneId.systemDefault())
                        .toInstant().toEpochMilli()
                    return WidgetNextLessonSnapshot(
                        statusText = "${lesson.lessonNumber} урок • через",
                        subjectName = lesson.subjectName,
                        metaText = "${lesson.startTime} – ${lesson.endTime} • ${ScheduleSeed.formatRoom(lesson.room)}",
                        homeworkText = lesson.homeworkPreview.takeIf { it.isNotBlank() },
                        targetDate = today,
                        nextTransitionMillis = trigger,
                        countdownBaseElapsedRealtime = SystemClock.elapsedRealtime() + remMs
                    )
                }
            }
        }

        // Lessons finished for today -> show first lesson of next school day and schedule midnight refresh
        var nextDay = today.plusDays(1)
        while (nextDay.dayOfWeek == DayOfWeek.SUNDAY) nextDay = nextDay.plusDays(1)
        val midnightMillis = today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val nextLessons = loadEffectiveLessonsForDate(dao, nextDay, knownSubjects, includeHomework = true)
        val first = nextLessons.firstOrNull()
        return if (first != null) {
            WidgetNextLessonSnapshot(
                statusText = if (nextDay == today.plusDays(1)) "Завтра • ${first.lessonNumber} урок" else "След. день • ${first.lessonNumber} урок",
                subjectName = first.subjectName,
                metaText = "${first.startTime} – ${first.endTime} • ${ScheduleSeed.formatRoom(first.room)}",
                homeworkText = first.homeworkPreview.takeIf { it.isNotBlank() },
                targetDate = nextDay,
                nextTransitionMillis = midnightMillis
            )
        } else {
            WidgetNextLessonSnapshot(
                statusText = "Уроки на сегодня закончились",
                subjectName = "Свободно",
                metaText = "Нажми, чтобы открыть дневник",
                homeworkText = null,
                targetDate = nextDay,
                nextTransitionMillis = midnightMillis
            )
        }
    }

    private fun resolveDayDate(today: LocalDate, useTomorrow: Boolean): LocalDate {
        var d = if (useTomorrow) today.plusDays(1) else today
        while (d.dayOfWeek == DayOfWeek.SUNDAY) d = d.plusDays(1)
        return d
    }

    private suspend fun loadEffectiveLessonsForDate(
        dao: ru.school93.diary.data.DiaryDao,
        date: LocalDate,
        knownSubjects: List<String>,
        includeHomework: Boolean
    ): List<WidgetLessonRow> {
        val dateStr = date.toString()
        val ov = dao.getOverridesForDateSync(dateStr)
        val meta = dao.getOverrideMetaForDateSync(dateStr)
        val hwList = if (includeHomework) dao.getHomeworkForDateSync(dateStr).toMutableList() else mutableListOf()

        val slots = if (meta != null || ov.isNotEmpty()) {
            ov.map {
                Triple(it.lessonNumber, it.subjectName, Triple(it.startTime, it.endTime, it.room)) to null as Long?
            }
        } else {
            dao.getScheduleSlotsForDaySync(date.dayOfWeek.value).map {
                Triple(it.lessonNumber, it.subjectName, Triple(it.startTime, it.endTime, it.room)) to it.id
            }
        }

        return slots.map { (info, slotId) ->
            val (num, subj, metaTriple) = info
            val (start, end, room) = metaTriple
            val hw = if (includeHomework) popHw(hwList, slotId, subj, knownSubjects) else null
            val preview = when {
                hw == null -> ""
                hw.text.isNotBlank() -> hw.text
                hw.photoPaths().isNotEmpty() -> "[Фото: ${hw.photoPaths().size}]"
                else -> ""
            }
            WidgetLessonRow(
                lessonNumber = num,
                subjectName = subj,
                startTime = start,
                endTime = end,
                room = room,
                homeworkPreview = preview,
                isDone = hw?.isDone == true
            )
        }
    }

    private fun popHw(
        remaining: MutableList<HomeworkEntryEntity>,
        slotId: Long?,
        subjectName: String,
        knownSubjects: List<String>
    ): HomeworkEntryEntity? {
        if (slotId != null) {
            val idx = remaining.indexOfFirst { it.scheduleSlotId == slotId }
            if (idx >= 0) return remaining.removeAt(idx)
        }
        val subjIdx = remaining.indexOfFirst {
            SubjectNormalizer.areEquivalent(it.subjectName, subjectName, knownSubjects)
        }
        if (subjIdx >= 0) return remaining.removeAt(subjIdx)
        return null
    }

    private fun parseTimeOrNull(str: String): LocalTime? =
        runCatching {
            val parts = str.trim().replace('.', ':').split(':')
            LocalTime.of(parts[0].toInt(), parts[1].toInt())
        }.getOrNull()
}
