package ru.school93.diary.widgets

import android.content.Context
import ru.school93.diary.data.DiaryDatabase
import ru.school93.diary.data.HomeworkEntryEntity
import ru.school93.diary.data.ScheduleSeed
import ru.school93.diary.notifications.SubjectNormalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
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
    val nextTransitionMillis: Long?
)

data class WidgetHomeworkItem(
    val id: Long,
    val date: LocalDate,
    val subjectName: String,
    val text: String,
    val photoCount: Int
)

object WidgetDataLoader {
    private const val PREFS = "dnevnik_widgets"
    private const val KEY_DAY_MODE_PREFIX = "day_mode_"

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
        val db = DiaryDatabase.getInstance(context)
        db.ensureSeeded()
        val dao = db.diaryDao()
        val today = LocalDate.now()
        val now = LocalTime.now()

        val manual = getManualDayMode(context, appWidgetId)
        val autoTomorrow = shouldAutoShowTomorrow(dao, today, now)
        val useTomorrow = manual ?: autoTomorrow

        val targetDate = resolveDayDate(today, useTomorrow)
        val knownSubjects = dao.getAllSubjectsSync().map { it.name }
        val lessons = loadEffectiveLessonsForDate(dao, targetDate, knownSubjects)
        val meta = dao.getOverrideMetaForDateSync(targetDate.toString())

        return WidgetDaySnapshot(
            date = targetDate,
            isTomorrowMode = targetDate != today,
            isIncomplete = meta?.isIncomplete == true,
            lessons = lessons
        )
    }

    suspend fun loadNextLesson(context: Context): WidgetNextLessonSnapshot {
        val db = DiaryDatabase.getInstance(context)
        db.ensureSeeded()
        val dao = db.diaryDao()
        val today = LocalDate.now()
        val now = LocalTime.now()
        val knownSubjects = dao.getAllSubjectsSync().map { it.name }

        if (today.dayOfWeek != DayOfWeek.SUNDAY) {
            val todayLessons = loadEffectiveLessonsForDate(dao, today, knownSubjects)
            for (lesson in todayLessons) {
                val start = parseTimeOrNull(lesson.startTime) ?: continue
                val end = parseTimeOrNull(lesson.endTime) ?: continue
                if (!now.isBefore(start) && now.isBefore(end)) {
                    val minsLeft = ChronoUnit.MINUTES.between(now, end).coerceAtLeast(1)
                    val trigger = today.atTime(end).atZone(java.time.ZoneId.systemDefault())
                        .toInstant().toEpochMilli()
                    return WidgetNextLessonSnapshot(
                        statusText = "Идёт ${lesson.lessonNumber} урок • до конца $minsLeft мин",
                        subjectName = lesson.subjectName,
                        metaText = "${lesson.startTime} – ${lesson.endTime} • ${ScheduleSeed.formatRoom(lesson.room)}",
                        homeworkText = lesson.homeworkPreview.takeIf { it.isNotBlank() },
                        targetDate = today,
                        nextTransitionMillis = trigger
                    )
                }
                if (now.isBefore(start)) {
                    val minsUntil = ChronoUnit.MINUTES.between(now, start).coerceAtLeast(1)
                    val waitLabel = if (minsUntil >= 60) {
                        "Через ${minsUntil / 60} ч ${minsUntil % 60} мин"
                    } else {
                        "Через $minsUntil мин"
                    }
                    val trigger = today.atTime(start).atZone(java.time.ZoneId.systemDefault())
                        .toInstant().toEpochMilli()
                    return WidgetNextLessonSnapshot(
                        statusText = "$waitLabel • ${lesson.lessonNumber} урок",
                        subjectName = lesson.subjectName,
                        metaText = "${lesson.startTime} – ${lesson.endTime} • ${ScheduleSeed.formatRoom(lesson.room)}",
                        homeworkText = lesson.homeworkPreview.takeIf { it.isNotBlank() },
                        targetDate = today,
                        nextTransitionMillis = trigger
                    )
                }
            }
        }

        // Lessons finished for today -> show first lesson of next school day
        var nextDay = today.plusDays(1)
        while (nextDay.dayOfWeek == DayOfWeek.SUNDAY) nextDay = nextDay.plusDays(1)
        val nextLessons = loadEffectiveLessonsForDate(dao, nextDay, knownSubjects)
        val first = nextLessons.firstOrNull()
        return if (first != null) {
            WidgetNextLessonSnapshot(
                statusText = if (nextDay == today.plusDays(1)) "Завтра • ${first.lessonNumber} урок" else "След. день • ${first.lessonNumber} урок",
                subjectName = first.subjectName,
                metaText = "${first.startTime} – ${first.endTime} • ${ScheduleSeed.formatRoom(first.room)}",
                homeworkText = first.homeworkPreview.takeIf { it.isNotBlank() },
                targetDate = nextDay,
                nextTransitionMillis = null
            )
        } else {
            WidgetNextLessonSnapshot(
                statusText = "На сегодня уроки закончились",
                subjectName = "Свободно",
                metaText = "Нажми, чтобы открыть дневник",
                homeworkText = null,
                targetDate = nextDay,
                nextTransitionMillis = null
            )
        }
    }

    suspend fun loadActiveHomework(context: Context): List<WidgetHomeworkItem> {
        val db = DiaryDatabase.getInstance(context)
        db.ensureSeeded()
        val dao = db.diaryDao()
        val today = LocalDate.now()
        val entries = dao.getHomeworkInRangeSync(today.toString(), today.plusDays(30).toString())
        return entries
            .filter { !it.isDone && (it.text.isNotBlank() || it.photoPaths().isNotEmpty()) }
            .map {
                WidgetHomeworkItem(
                    id = it.id,
                    date = LocalDate.parse(it.date),
                    subjectName = it.subjectName,
                    text = it.text.ifBlank { "[Фото: ${it.photoPaths().size}]" },
                    photoCount = it.photoPaths().size
                )
            }
    }

    private suspend fun shouldAutoShowTomorrow(
        dao: ru.school93.diary.data.DiaryDao,
        today: LocalDate,
        now: LocalTime
    ): Boolean {
        if (today.dayOfWeek == DayOfWeek.SUNDAY) return true
        val ov = dao.getOverridesForDateSync(today.toString())
        val lastEndStr = if (ov.isNotEmpty()) {
            ov.maxByOrNull { it.lessonNumber }?.endTime
        } else {
            dao.getScheduleSlotsForDaySync(today.dayOfWeek.value).maxByOrNull { it.lessonNumber }?.endTime
        }
        val lastEnd = lastEndStr?.let(::parseTimeOrNull) ?: LocalTime.of(14, 30)
        return now.isAfter(lastEnd)
    }

    private fun resolveDayDate(today: LocalDate, useTomorrow: Boolean): LocalDate {
        var d = if (useTomorrow) today.plusDays(1) else today
        while (d.dayOfWeek == DayOfWeek.SUNDAY) d = d.plusDays(1)
        return d
    }

    private suspend fun loadEffectiveLessonsForDate(
        dao: ru.school93.diary.data.DiaryDao,
        date: LocalDate,
        knownSubjects: List<String>
    ): List<WidgetLessonRow> {
        val dateStr = date.toString()
        val ov = dao.getOverridesForDateSync(dateStr)
        val meta = dao.getOverrideMetaForDateSync(dateStr)
        val hwList = dao.getHomeworkForDateSync(dateStr).toMutableList()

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
            val hw = popHw(hwList, slotId, subj, knownSubjects)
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
