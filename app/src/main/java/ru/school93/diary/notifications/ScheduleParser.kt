package ru.school93.diary.notifications

import ru.school93.diary.data.ScheduleSeed
import ru.school93.diary.data.ScheduleSlotEntity
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

data class ParsedLesson(
    val lessonNumber: Int,
    val subjectName: String,
    val room: String,
    val startTime: String,
    val endTime: String
)

data class ParsedScheduleMessage(
    val targetDate: LocalDate,
    val lessons: List<ParsedLesson>,
    val isIncomplete: Boolean,
    val rawPreview: String
)

object ScheduleMessageParser {

    private val numberedLineRegex = Regex("""^\s*(\d{1,2})[\.\)]\s*(.+?)\s*$""")
    private val explicitDateRegex = Regex("""\b(\d{1,2})\.(\d{1,2})(?:\.(\d{2,4}))?\b""")
    private val monthNameDateRegex = Regex(
        """\b(\d{1,2})\s+(январ[яь]|феврал[яь]|март[а]?|апрел[яь]|ма[яй]|июн[яь]|июл[яь]|август[а]?|сентябр[яь]|октябр[яь]|ноябр[яь]|декабр[яь])\b""",
        RegexOption.IGNORE_CASE
    )
    private val ellipsisEndRegex = Regex("""(\.\.\.|…)\s*$""")

    fun parse(
        rawText: String,
        receivedAt: LocalDateTime,
        allBaseSlots: List<ScheduleSlotEntity>,
        knownSubjects: List<String>,
        overrideTargetDate: LocalDate? = null
    ): ParsedScheduleMessage? {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return null

        val lines = trimmed.lines()
        val matchedNumbered = mutableListOf<Pair<Int, String>>()
        val headerAndFooterLines = mutableListOf<String>()

        for (line in lines) {
            val match = numberedLineRegex.matchEntire(line)
            if (match != null) {
                val num = match.groupValues[1].toIntOrNull()
                if (num != null && num in 1..12) {
                    matchedNumbered += num to match.groupValues[2].trim()
                    continue
                }
            }
            if (line.isNotBlank()) {
                headerAndFooterLines += line.trim()
            }
        }

        // Must have at least 2 numbered lessons in non-decreasing order
        if (matchedNumbered.size < 2) return null
        val isAscending = matchedNumbered.zipWithNext().all { (a, b) -> a.first < b.first }
        if (!isAscending) return null

        val isIncomplete = detectTruncation(trimmed, matchedNumbered)
        val targetDate = overrideTargetDate
            ?: resolveTargetDate(headerAndFooterLines.joinToString(" "), receivedAt)
        val dayOfWeek = targetDate.dayOfWeek.value
        val baseSlotsForDay = allBaseSlots.filter { it.dayOfWeek == dayOfWeek }

        // Build lookup for default rooms by canonical subject name from base schedule
        val roomBySubject = allBaseSlots
            .filter { it.room.isNotBlank() && it.room != ScheduleSeed.NO_ROOM }
            .groupBy { SubjectNormalizer.normalizeSubject(it.subjectName, knownSubjects).lowercase() }
            .mapValues { (_, list) ->
                // Prefer same weekday's room if present
                list.firstOrNull { it.dayOfWeek == dayOfWeek }?.room ?: list.first().room
            }

        val lessons = mutableListOf<ParsedLesson>()
        for ((index, pair) in matchedNumbered.withIndex()) {
            val (num, rawBody) = pair
            val isLastLine = index == matchedNumbered.lastIndex
            val bodyWithoutDots = if (isLastLine && ellipsisEndRegex.containsMatchIn(rawBody)) {
                ellipsisEndRegex.replace(rawBody, "").trim()
            } else {
                rawBody
            }
            if (bodyWithoutDots.isEmpty()) continue

            val extracted = SubjectNormalizer.extractSubjectAndRoom(
                rawBody = bodyWithoutDots,
                dayOfWeek = dayOfWeek,
                lessonNumber = num,
                baseSlotsForDay = baseSlotsForDay,
                knownSubjects = knownSubjects
            ) ?: continue

            val (start, end) = ScheduleSeed.defaultTimeFor(num, dayOfWeek)
            val resolvedRoom = extracted.explicitRoom
                ?: roomBySubject[extracted.subjectName.lowercase()]
                ?: ScheduleSeed.NO_ROOM

            lessons += ParsedLesson(
                lessonNumber = num,
                subjectName = extracted.subjectName,
                room = resolvedRoom,
                startTime = start,
                endTime = end
            )
        }

        if (lessons.isEmpty() && !isIncomplete) return null

        return ParsedScheduleMessage(
            targetDate = targetDate,
            lessons = lessons,
            isIncomplete = isIncomplete,
            rawPreview = trimmed.take(400)
        )
    }

    private fun detectTruncation(
        fullText: String,
        numberedLines: List<Pair<Int, String>>
    ): Boolean {
        if (ellipsisEndRegex.containsMatchIn(fullText)) return true
        val lastBody = numberedLines.lastOrNull()?.second ?: return false
        return ellipsisEndRegex.containsMatchIn(lastBody)
    }

    internal fun resolveTargetDate(metaText: String, receivedAt: LocalDateTime): LocalDate {
        val lower = metaText.lowercase()
        val today = receivedAt.toLocalDate()

        // 1. Explicit dd.MM(.yyyy)
        val dateMatch = explicitDateRegex.find(lower)
        if (dateMatch != null) {
            val day = dateMatch.groupValues[1].toIntOrNull()
            val month = dateMatch.groupValues[2].toIntOrNull()
            val yearRaw = dateMatch.groupValues[3].toIntOrNull()
            val year = when {
                yearRaw == null -> today.year
                yearRaw < 100 -> 2000 + yearRaw
                else -> yearRaw
            }
            if (day != null && month != null) {
                runCatching { LocalDate.of(year, month, day) }.getOrNull()?.let { parsed ->
                    return if (parsed.dayOfWeek == DayOfWeek.SUNDAY) parsed.plusDays(1) else parsed
                }
            }
        }

        // 2. Explicit "9 декабря"
        val monthMatch = monthNameDateRegex.find(lower)
        if (monthMatch != null) {
            val day = monthMatch.groupValues[1].toIntOrNull()
            val month = monthFromRussian(monthMatch.groupValues[2].lowercase())
            if (day != null && month != null) {
                runCatching { LocalDate.of(today.year, month, day) }.getOrNull()?.let { parsed ->
                    return if (parsed.dayOfWeek == DayOfWeek.SUNDAY) parsed.plusDays(1) else parsed
                }
            }
        }

        // 3. Explicit weekday name
        val explicitWeekday = detectRussianWeekday(lower)
        if (explicitWeekday != null) {
            return nextOccurrenceOf(today, explicitWeekday, allowToday = receivedAt.hour < 12)
        }

        // 4. "сегодня" / "завтра"
        if (lower.contains("сегодня")) {
            return if (today.dayOfWeek == DayOfWeek.SUNDAY) today.plusDays(1) else today
        }
        if (lower.contains("завтра")) {
            val tomorrow = today.plusDays(1)
            return if (tomorrow.dayOfWeek == DayOfWeek.SUNDAY) tomorrow.plusDays(1) else tomorrow
        }

        // 5. Time-of-day rule: before 12:00 -> today (unless Sunday -> Monday), >= 12:00 -> next school day
        return if (receivedAt.hour < 12) {
            if (today.dayOfWeek == DayOfWeek.SUNDAY) today.plusDays(1) else today
        } else {
            val next = today.plusDays(1)
            if (next.dayOfWeek == DayOfWeek.SUNDAY) next.plusDays(1) else next
        }
    }

    private fun nextOccurrenceOf(from: LocalDate, targetDow: DayOfWeek, allowToday: Boolean): LocalDate {
        if (allowToday && from.dayOfWeek == targetDow) return from
        var candidate = from.plusDays(1)
        while (candidate.dayOfWeek != targetDow) {
            candidate = candidate.plusDays(1)
        }
        return candidate
    }

    private fun detectRussianWeekday(lower: String): DayOfWeek? = when {
        Regex("""\bпонедельник[ауе]?\b""").containsMatchIn(lower) -> DayOfWeek.MONDAY
        Regex("""\bвторник[ауе]?\b""").containsMatchIn(lower) -> DayOfWeek.TUESDAY
        Regex("""\bсред[ауеы]\b""").containsMatchIn(lower) -> DayOfWeek.WEDNESDAY
        Regex("""\bчетверг[ауе]?\b""").containsMatchIn(lower) -> DayOfWeek.THURSDAY
        Regex("""\bпятниц[ауеы]\b""").containsMatchIn(lower) -> DayOfWeek.FRIDAY
        Regex("""\bсуббот[ауеы]\b""").containsMatchIn(lower) -> DayOfWeek.SATURDAY
        else -> null
    }

    private fun monthFromRussian(word: String): Int? = when {
        word.startsWith("январ") -> 1
        word.startsWith("феврал") -> 2
        word.startsWith("март") -> 3
        word.startsWith("апрел") -> 4
        word.startsWith("ма") -> 5
        word.startsWith("июн") -> 6
        word.startsWith("июл") -> 7
        word.startsWith("август") -> 8
        word.startsWith("сентябр") -> 9
        word.startsWith("октябр") -> 10
        word.startsWith("ноябр") -> 11
        word.startsWith("декабр") -> 12
        else -> null
    }
}
