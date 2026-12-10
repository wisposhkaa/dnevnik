package ru.school93.diary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.school93.diary.data.HomeworkEntryEntity
import ru.school93.diary.data.ScheduleOverrideManager
import ru.school93.diary.data.ScheduleSeed
import ru.school93.diary.notifications.ParsedLesson
import ru.school93.diary.notifications.ParsedScheduleMessage
import ru.school93.diary.notifications.ScheduleMessageParser
import ru.school93.diary.notifications.SubjectNormalizer
import java.time.LocalDate
import java.time.LocalDateTime

class SelfMaxParserAndTransferTest {

    private val baseSlots = ScheduleSeed.initialScheduleSlots
    private val knownSubjects = ScheduleSeed.builtInSubjects

    @Test
    fun parsesWednesdayWithSlashGroupsAndInlineRooms() {
        val msg = """
            3. Физкультура
            4. Химия
            5. Английский 214/информатика
            6. Английский/информатика
            7. Алгебра

            С 9:40 до 13:55
        """.trimIndent()

        // Tuesday evening -> Wednesday 2026-12-09
        val received = LocalDateTime.of(2026, 12, 8, 19, 15)
        val parsed = ScheduleMessageParser.parse(msg, received, baseSlots, knownSubjects)
        assertNotNull(parsed)
        parsed!!
        assertFalse(parsed.isIncomplete)
        assertEquals(LocalDate.of(2026, 12, 9), parsed.targetDate)
        assertEquals(listOf(3, 4, 5, 6, 7), parsed.lessons.map { it.lessonNumber })
        assertEquals("Физическая культура", parsed.lessons[0].subjectName)
        assertEquals("Химия", parsed.lessons[1].subjectName)
        // Wednesday 5 -> Информатика (group 1), Wednesday 6 -> Английский язык (group 1)
        assertEquals("Информатика", parsed.lessons[2].subjectName)
        assertEquals("312", parsed.lessons[2].room)
        assertEquals("Английский язык", parsed.lessons[3].subjectName)
        assertEquals("403", parsed.lessons[3].room)
        assertEquals("Алгебра", parsed.lessons[4].subjectName)
    }

    @Test
    fun parsesDashLessonAsSkippedAndKeepsDopDistinct() {
        val msg = """
            1. -
            2. Русский
            3. Классный час (актовый зал)
            4. Литература
            5. Физика
            6. История 214
            7. Биология
            8. ОБЗР
            9. Химия (доп)
        """.trimIndent()

        val received = LocalDateTime.of(2026, 12, 9, 8, 5) // morning -> today Dec 9
        val parsed = ScheduleMessageParser.parse(msg, received, baseSlots, knownSubjects)!!
        assertFalse(parsed.isIncomplete)
        assertEquals(LocalDate.of(2026, 12, 9), parsed.targetDate)
        assertEquals(listOf(2, 3, 4, 5, 6, 7, 8, 9), parsed.lessons.map { it.lessonNumber })
        assertEquals("Классный час", parsed.lessons[1].subjectName)
        assertEquals("актовый зал", parsed.lessons[1].room)
        assertEquals("История", parsed.lessons[4].subjectName)
        assertEquals("214", parsed.lessons[4].room)
        assertEquals("Химия (доп)", parsed.lessons[7].subjectName)
    }

    @Test
    fun distinguishesElectivesDopAndCareerGuidance() {
        assertFalse(
            SubjectNormalizer.areEquivalent(
                "Методы решения задач по математике",
                "Электив по математике",
                knownSubjects
            )
        )
        assertFalse(
            SubjectNormalizer.areEquivalent(
                "Обществознание",
                "Общество (доп)",
                knownSubjects
            )
        )
        assertFalse(
            SubjectNormalizer.areEquivalent(
                "Россия — мои горизонты",
                "Выбор профессии",
                knownSubjects
            )
        )
        assertTrue(
            SubjectNormalizer.areEquivalent(
                "Методы решения задач по математике",
                "Решение задач",
                knownSubjects
            )
        )
        assertTrue(
            SubjectNormalizer.areEquivalent(
                "Разговор о важном",
                "Ров",
                knownSubjects
            )
        )
    }

    @Test
    fun toleratesTyposWhenMatchingSubjects() {
        assertEquals("Литература", SubjectNormalizer.normalizeSubject("Литиратура", knownSubjects))
        assertEquals("Биология", SubjectNormalizer.normalizeSubject("Биалогия", knownSubjects))
        assertTrue(SubjectNormalizer.areEquivalent("Литиратура", "Литература", knownSubjects))
        assertTrue(SubjectNormalizer.areEquivalent("Опществознание", "Общество", knownSubjects))
    }

    @Test
    fun detectsTruncatedNotificationWithEllipsis() {
        val msg = """
            1. Труд
            2. Биология
            3. Русский
            4. Ли...
        """.trimIndent()
        val parsed = ScheduleMessageParser.parse(
            msg,
            LocalDateTime.of(2026, 12, 7, 18, 0),
            baseSlots,
            knownSubjects
        )!!
        assertTrue(parsed.isIncomplete)
        assertEquals(4, parsed.lessons.size)
        assertEquals("Труд (технология)", parsed.lessons[0].subjectName)
    }

    @Test
    fun ignoresNonScheduleText() {
        val text = "ООО «Зодчий» поддерживает создание проектно-экспертного бюро при Институте энергетики..."
        val parsed = ScheduleMessageParser.parse(
            text,
            LocalDateTime.of(2026, 12, 8, 15, 0),
            baseSlots,
            knownSubjects
        )
        assertNull(parsed)
    }

    @Test
    fun saturdayEveningDefaultsToMonday() {
        val msg = "1. Ров\n2. Физика\n3. Химия"
        val saturdayEvening = LocalDateTime.of(2026, 12, 12, 18, 30)
        val parsed = ScheduleMessageParser.parse(msg, saturdayEvening, baseSlots, knownSubjects)!!
        assertEquals(LocalDate.of(2026, 12, 14), parsed.targetDate) // Monday
    }

    @Test
    fun backwardPullMovesWednesdayAlgebraHomeworkToTuesdayWhenTuesdayAddsAlgebra() {
        // Note: construct a base schedule where Algebra is on Wednesday (3), NOT Tuesday (2)
        val customBase = baseSlots.filterNot { it.dayOfWeek == 2 && it.subjectName == "Алгебра" } +
            baseSlots.first { it.dayOfWeek == 2 && it.lessonNumber == 5 }.copy(subjectName = "Биология")

        val monday = LocalDate.of(2026, 12, 7)
        val tuesday = LocalDate.of(2026, 12, 8)
        val wednesday = LocalDate.of(2026, 12, 9)

        val wedAlgebraHw = HomeworkEntryEntity(
            id = 10L,
            date = wednesday.toString(),
            scheduleSlotId = null,
            subjectName = "Алгебра",
            text = "№ 412, 415",
            isDone = false
        )

        val tuesdayOverride = ParsedScheduleMessage(
            targetDate = tuesday,
            lessons = listOf(
                ParsedLesson(1, "Труд (технология)", "107", "08:40", "09:20"),
                ParsedLesson(2, "Алгебра", "404", "09:30", "10:10")
            ),
            isIncomplete = false,
            rawPreview = "1. Труд\n2. Алгебра"
        )

        val mutation = ScheduleOverrideManager.planHomeworkTransfers(
            today = monday,
            parsed = tuesdayOverride,
            knownSubjects = knownSubjects,
            baseSlots = customBase,
            overridesByDate = emptyMap(),
            homeworkInWindow = listOf(wedAlgebraHw)
        )

        assertEquals(1, mutation.upserts.size)
        assertEquals(tuesday.toString(), mutation.upserts.first().date)
        assertEquals("№ 412, 415", mutation.upserts.first().text)
        assertEquals(1, mutation.notices.size)
        assertEquals(wednesday, mutation.notices.first().fromDate)
        assertEquals(tuesday, mutation.notices.first().toDate)
    }

    @Test
    fun forwardPushMovesHomeworkWhenCompleteOverrideRemovesSubjectAndNeverMovesCompleted() {
        val monday = LocalDate.of(2026, 12, 7)
        val wednesday = LocalDate.of(2026, 12, 9) // Base has Химия on Mon & Wed
        val nextMonday = LocalDate.of(2026, 12, 14)

        val wedChemHw = HomeworkEntryEntity(
            id = 20L,
            date = wednesday.toString(),
            scheduleSlotId = null,
            subjectName = "Химия",
            text = "§ 15, задачи 1-3",
            isDone = false
        )
        val wedLitDoneHw = HomeworkEntryEntity(
            id = 21L,
            date = wednesday.toString(),
            scheduleSlotId = null,
            subjectName = "Литература",
            text = "Выучить стих",
            isDone = true
        )

        val wedOverrideWithoutChemOrLit = ParsedScheduleMessage(
            targetDate = wednesday,
            lessons = listOf(
                ParsedLesson(1, "Физическая культура", "спорт. зал №1", "08:00", "08:40"),
                ParsedLesson(2, "Алгебра", "404", "08:50", "09:30")
            ),
            isIncomplete = false,
            rawPreview = "1. Физкультура\n2. Алгебра"
        )

        val mutation = ScheduleOverrideManager.planHomeworkTransfers(
            today = monday,
            parsed = wedOverrideWithoutChemOrLit,
            knownSubjects = knownSubjects,
            baseSlots = baseSlots,
            overridesByDate = emptyMap(),
            homeworkInWindow = listOf(wedChemHw, wedLitDoneHw)
        )

        // Only uncompleted Химия moves to next occurrence (Monday Dec 14); completed Литература stays!
        assertEquals(1, mutation.upserts.size)
        assertEquals(20L, mutation.upserts.first().id)
        assertEquals(nextMonday.toString(), mutation.upserts.first().date)
    }

    @Test
    fun truncatedOverrideDoesNotPushHomeworkAway() {
        val monday = LocalDate.of(2026, 12, 7)
        val wednesday = LocalDate.of(2026, 12, 9)
        val wedChemHw = HomeworkEntryEntity(
            id = 30L,
            date = wednesday.toString(),
            scheduleSlotId = null,
            subjectName = "Химия",
            text = "§ 15",
            isDone = false
        )

        val truncatedOverride = ParsedScheduleMessage(
            targetDate = wednesday,
            lessons = listOf(
                ParsedLesson(1, "Физическая культура", "спорт. зал №1", "08:00", "08:40"),
                ParsedLesson(2, "Алгебра", "404", "08:50", "09:30")
            ),
            isIncomplete = true,
            rawPreview = "1. Физкультура\n2. Алгебра..."
        )

        val mutation = ScheduleOverrideManager.planHomeworkTransfers(
            today = monday,
            parsed = truncatedOverride,
            knownSubjects = knownSubjects,
            baseSlots = baseSlots,
            overridesByDate = emptyMap(),
            homeworkInWindow = listOf(wedChemHw)
        )

        assertTrue(mutation.upserts.isEmpty())
    }

    @Test
    fun overrideTargetDateForcesPastedDateAndSkipsZeroLesson() {
        val msg = """
            0. Труд
            1. Русский
            2. Литература
        """.trimIndent()
        val chosenDate = LocalDate.of(2026, 12, 10)
        val parsed = ScheduleMessageParser.parse(
            rawText = msg,
            receivedAt = LocalDateTime.of(2026, 12, 8, 18, 0),
            allBaseSlots = baseSlots,
            knownSubjects = knownSubjects,
            overrideTargetDate = chosenDate
        )!!
        assertEquals(chosenDate, parsed.targetDate)
        assertEquals(listOf(1, 2), parsed.lessons.map { it.lessonNumber })
    }

    @Test
    fun parsesMessagingStyleScheduleFromAntonovSashaWithTimeFooter() {
        val msg = """
            Антонов Саша
            1. ОБЗР 108
            2. География
            3. Литература
            4. Общество 413
            5. Английский
            6. Алгебра

            С 8:00 до 13:05
        """.trimIndent()
        val received = LocalDateTime.of(2026, 12, 10, 16, 55)
        val parsed = ScheduleMessageParser.parse(msg, received, baseSlots, knownSubjects)!!
        assertEquals(LocalDate.of(2026, 12, 11), parsed.targetDate)
        assertEquals(6, parsed.lessons.size)
        assertEquals("ОБЗР", parsed.lessons[0].subjectName)
        assertEquals("108", parsed.lessons[0].room)
        assertEquals("Обществознание", parsed.lessons[3].subjectName)
        assertEquals("413", parsed.lessons[3].room)
        assertEquals("Алгебра", parsed.lessons[5].subjectName)
        assertEquals(false, parsed.isIncomplete)
    }

    @Test
    fun parsesParenthesisNumberingFormat() {
        val msg = """
            1) Физика 204
            2) Литература
            3) Алгебра
        """.trimIndent()
        val received = LocalDateTime.of(2026, 12, 10, 17, 0)
        val parsed = ScheduleMessageParser.parse(msg, received, baseSlots, knownSubjects)!!
        assertEquals(3, parsed.lessons.size)
        assertEquals("Физика", parsed.lessons[0].subjectName)
        assertEquals("204", parsed.lessons[0].room)
        assertEquals("Алгебра", parsed.lessons[2].subjectName)
    }
}
