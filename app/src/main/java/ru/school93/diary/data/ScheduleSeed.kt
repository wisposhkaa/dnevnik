package ru.school93.diary.data

import java.time.DayOfWeek
import java.time.LocalDate

object ScheduleSeed {
    const val NO_ROOM = "—"

    // Обычные дни (Пн, Ср, Чт, Пт, Сб) — по расписанию звонков с фото
    val regularBellSchedule: Map<Int, Pair<String, String>> = mapOf(
        1 to ("08:00" to "08:40"),
        2 to ("08:50" to "09:30"),
        3 to ("09:45" to "10:25"),
        4 to ("10:40" to "11:20"),
        5 to ("11:35" to "12:15"),
        6 to ("12:25" to "13:05"),
        7 to ("13:15" to "13:55"),
        8 to ("14:10" to "14:50"),
        9 to ("15:05" to "15:45"),
        10 to ("15:55" to "16:35"),
        11 to ("16:40" to "17:20"),
        12 to ("17:25" to "18:05")
    )

    // Вторник (сдвинутая сетка после совещания, 1 урок с 8:40) — по расписанию звонков с фото
    val tuesdayBellSchedule: Map<Int, Pair<String, String>> = mapOf(
        1 to ("08:40" to "09:20"),
        2 to ("09:30" to "10:10"),
        3 to ("10:25" to "11:05"),
        4 to ("11:20" to "12:00"),
        5 to ("12:10" to "12:50"),
        6 to ("13:00" to "13:40"),
        7 to ("13:50" to "14:30"),
        8 to ("14:45" to "15:25"),
        9 to ("15:35" to "16:15"),
        10 to ("16:25" to "17:05"),
        11 to ("17:10" to "17:50"),
        12 to ("17:55" to "18:35")
    )

    @Volatile
    var customTimeLookup: ((lessonNumber: Int, dayOfWeek: Int) -> Pair<String, String>?)? = null

    fun seedBellsForDay(dayOfWeek: Int = 1): Map<Int, Pair<String, String>> =
        if (dayOfWeek == 2) tuesdayBellSchedule else regularBellSchedule

    fun defaultTimeFor(lessonNumber: Int, dayOfWeek: Int = 1): Pair<String, String> {
        customTimeLookup?.invoke(lessonNumber, dayOfWeek)?.let { return it }
        return seedBellsForDay(dayOfWeek)[lessonNumber] ?: ("08:00" to "08:40")
    }

    private fun slot(day: Int, num: Int, subject: String, room: String): ScheduleSlotEntity {
        val (start, end) = defaultTimeFor(num, day)
        return ScheduleSlotEntity(
            dayOfWeek = day,
            lessonNumber = num,
            startTime = start,
            endTime = end,
            subjectName = subject,
            room = room
        )
    }

    // 9а, Школа №93 (1-е полугодие 2025/26).
    // Подгруппы: Труд — 2, Английский — 1, Информатика — 1.
    // Где кабинет не указан или обрезан — "—".
    val initialScheduleSlots: List<ScheduleSlotEntity> = listOf(
        // Понедельник (1)
        slot(1, 1, "Разговор о важном", "401"),
        slot(1, 2, "Физика", "415"),
        slot(1, 3, "Семьеведение", "408"),
        slot(1, 4, "Химия", "302"),
        slot(1, 5, "Геометрия", "404"),
        slot(1, 6, "Методы решения задач по математике", NO_ROOM),
        slot(1, 7, "История", "401"),

        // Вторник (2) — звонки с 08:40
        slot(2, 1, "Труд (технология)", "107 (маст.)"),
        slot(2, 2, "Биология", "304"),
        slot(2, 3, "Русский язык", "401"),
        slot(2, 4, "Особенности написания сочинения", NO_ROOM),
        slot(2, 5, "Алгебра", "404"),
        slot(2, 6, "Вероятность и статистика", "404"),

        // Среда (3)
        slot(3, 1, "Физическая культура", "спорт. зал №1"),
        slot(3, 2, "Физическая культура", "спорт. зал №1"),
        slot(3, 3, "Литература", "401"),
        slot(3, 4, "Химия", "302"),
        slot(3, 5, "Информатика", "312"),
        slot(3, 6, "Английский язык", "403"),
        slot(3, 7, "Биология", "304"),

        // Четверг (4)
        slot(4, 1, "Россия — мои горизонты", "401"),
        slot(4, 2, "Русский язык", "401"),
        slot(4, 3, "Физика", "204"),
        slot(4, 4, "Литература", "401"),
        slot(4, 5, "Геометрия", "404"),
        slot(4, 6, "История", "415"),
        slot(4, 7, "География", "409"),

        // Пятница (5)
        slot(5, 2, "География", "409"),
        slot(5, 3, "Литература", "401"),
        slot(5, 4, "Обществознание", "406"),
        slot(5, 5, "Английский язык", "403"),
        slot(5, 6, "Алгебра", "404"),
        slot(5, 7, "ОБЗР", NO_ROOM),

        // Суббота (6)
        slot(6, 2, "Физическая культура", "спорт. зал №1"),
        slot(6, 3, "Физика", NO_ROOM),
        slot(6, 4, "Английский язык", "403"),
        slot(6, 5, "Русский язык", "401"),
        slot(6, 6, "Алгебра", "404")
    )

    val builtInSubjects: List<String> = (
        initialScheduleSlots.map { it.subjectName } +
            listOf("Классный час", "Выбор профессии", "Электив по математике")
        ).distinct().sorted()

    fun formatRoom(room: String): String {
        val trimmed = room.trim()
        if (trimmed.isEmpty() || trimmed == NO_ROOM || trimmed == "-") return "каб. $NO_ROOM"
        return if (trimmed.any { it.isLetter() } && !trimmed.first().isDigit()) {
            trimmed
        } else {
            "каб. $trimmed"
        }
    }

    /**
     * On Sunday, defaults to upcoming Monday so the student immediately sees Monday homework.
     */
    fun referenceWeekMonday(today: LocalDate): LocalDate =
        if (today.dayOfWeek == DayOfWeek.SUNDAY) today.plusDays(1)
        else today.with(DayOfWeek.MONDAY)

    fun filterSubjectSuggestions(subjects: List<String>, query: String): List<String> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return subjects.distinct().sortedBy { it.lowercase() }

        val wordSplitRegex = Regex("[\\s\\-()]+")
        return subjects
            .distinct()
            .filter { it.lowercase().contains(q) }
            .sortedWith(
                compareBy<String>(
                    { name ->
                        val lower = name.lowercase()
                        when {
                            lower.startsWith(q) -> 0
                            lower.split(wordSplitRegex).any { it.startsWith(q) } -> 1
                            else -> 2
                        }
                    },
                    { it.lowercase() }
                )
            )
    }
}
