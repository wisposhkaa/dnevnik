package ru.school93.diary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.school93.diary.board.MyBoardProfile
import ru.school93.diary.data.BellSchedulePrefs
import ru.school93.diary.data.HomeworkEntryEntity
import ru.school93.diary.data.ScheduleSeed
import ru.school93.diary.ui.AppThemePalette
import ru.school93.diary.updates.GitHubUpdater
import java.time.LocalDate

class DiaryLogicTest {

    @Test
    fun autocompleteSuggestsLiteratureOnPrefixLi() {
        val matches = ScheduleSeed.filterSubjectSuggestions(ScheduleSeed.builtInSubjects, "ли")
        assertTrue(matches.isNotEmpty())
        assertEquals("Литература", matches.first())
    }

    @Test
    fun autocompleteRanksPrefixBeforeSubstring() {
        val subjects = listOf("Физическая культура", "География", "Физика")
        val matches = ScheduleSeed.filterSubjectSuggestions(subjects, "фи")
        assertEquals(listOf("Физика", "Физическая культура", "География"), matches)
    }

    @Test
    fun autocompleteAllowsUnmatchedCustomSubject() {
        val matches = ScheduleSeed.filterSubjectSuggestions(ScheduleSeed.builtInSubjects, "Астрономия")
        assertTrue(matches.isEmpty())
    }

    @Test
    fun formatRoomUsesDashWhenMissing() {
        assertEquals("каб. —", ScheduleSeed.formatRoom(ScheduleSeed.NO_ROOM))
        assertEquals("каб. —", ScheduleSeed.formatRoom(""))
        assertEquals("каб. 401", ScheduleSeed.formatRoom("401"))
        assertEquals("спорт. зал №1", ScheduleSeed.formatRoom("спорт. зал №1"))
    }

    @Test
    fun sundayDefaultsToNextMonday() {
        val monday = LocalDate.of(2026, 12, 7)
        val sundayBefore = LocalDate.of(2026, 12, 6)
        assertEquals(monday, ScheduleSeed.referenceWeekMonday(sundayBefore))
    }

    @Test
    fun tuesdayUsesShiftedBellScheduleWithoutZeroLesson() {
        assertTrue(!ScheduleSeed.tuesdayBellSchedule.containsKey(0))
        assertTrue(ScheduleSeed.builtInSubjects.contains("Классный час"))
        assertEquals("08:40" to "09:20", ScheduleSeed.defaultTimeFor(1, dayOfWeek = 2))
        assertEquals("13:00" to "13:40", ScheduleSeed.defaultTimeFor(6, dayOfWeek = 2))
        assertEquals("08:00" to "08:40", ScheduleSeed.defaultTimeFor(1, dayOfWeek = 1))
        assertEquals("13:15" to "13:55", ScheduleSeed.defaultTimeFor(7, dayOfWeek = 1))
    }

    @Test
    fun seedMatches9ASubgroupsAndMissingRooms() {
        val slots = ScheduleSeed.initialScheduleSlots
        assertEquals(38, slots.size)

        val mon6 = slots.first { it.dayOfWeek == 1 && it.lessonNumber == 6 }
        assertEquals("Методы решения задач по математике", mon6.subjectName)
        assertEquals(ScheduleSeed.NO_ROOM, mon6.room)

        val tue1 = slots.first { it.dayOfWeek == 2 && it.lessonNumber == 1 }
        assertEquals("Труд (технология)", tue1.subjectName)
        assertEquals("107 (маст.)", tue1.room)
        assertEquals("08:40", tue1.startTime)

        val wed5 = slots.first { it.dayOfWeek == 3 && it.lessonNumber == 5 }
        assertEquals("Информатика", wed5.subjectName)
        assertEquals("312", wed5.room)

        val wed6 = slots.first { it.dayOfWeek == 3 && it.lessonNumber == 6 }
        assertEquals("Английский язык", wed6.subjectName)
        assertEquals("403", wed6.room)
    }

    @Test
    fun photoSerializationRoundTripsCleanly() {
        val paths = listOf("/data/user/0/app/files/hw_1.jpg", "/data/user/0/app/files/hw_2.jpg")
        val serialized = HomeworkEntryEntity.serializePhotos(paths)
        val entity = HomeworkEntryEntity(
            date = "2026-12-07",
            scheduleSlotId = null,
            subjectName = "Литература",
            text = "Стр. 10",
            photoPathsSerialized = serialized
        )
        assertEquals(paths, entity.photoPaths())
    }

    @Test
    fun githubUpdaterComparesSemanticVersionsCorrectly() {
        assertTrue(GitHubUpdater.isRemoteNewer("1.3", "1.2"))
        assertTrue(GitHubUpdater.isRemoteNewer("v2.0.0", "1.9.5"))
        assertTrue(GitHubUpdater.isRemoteNewer("1.9.1", "1.9"))
        assertTrue(GitHubUpdater.isRemoteNewer("1.9", "1.8.1"))
        assertFalse(GitHubUpdater.isRemoteNewer("1.2", "1.2"))
        assertFalse(GitHubUpdater.isRemoteNewer("1.1.9", "1.2"))
        assertEquals(
            "v1.9.1",
            GitHubUpdater.extractTagFromLocation("https://github.com/wisposhkaa/dnevnik/releases/tag/v1.9.1")
        )
    }

    @Test
    fun bellScheduleNormalizationAndCustomLookupWork() {
        assertEquals("08:40", BellSchedulePrefs.normalizeTimeOrNull("8:40"))
        assertEquals("09:05", BellSchedulePrefs.normalizeTimeOrNull("9.5"))
        assertNull(BellSchedulePrefs.normalizeTimeOrNull("25:00"))
        assertNull(BellSchedulePrefs.normalizeTimeOrNull("12:60"))
        assertEquals("09:20", BellSchedulePrefs.plusMinutes("08:40", 40))
        assertEquals(45L, BellSchedulePrefs.durationMinutes("08:00", "08:45"))

        try {
            ScheduleSeed.customTimeLookup = { num, dow ->
                if (dow == 1 && num == 1) ("09:00" to "09:45") else null
            }
            assertEquals("09:00" to "09:45", ScheduleSeed.defaultTimeFor(1, dayOfWeek = 1))
            assertEquals("08:40" to "09:20", ScheduleSeed.defaultTimeFor(1, dayOfWeek = 2))
        } finally {
            ScheduleSeed.customTimeLookup = null
        }

        assertFalse(MyBoardProfile(grade = 9, classLetter = "А", firstName = "", lastName = "Иванов").isComplete())
        assertTrue(MyBoardProfile(grade = 9, classLetter = "А", firstName = "Иван", lastName = "Иванов").isComplete())
    }

    @Test
    fun themePaletteLookupCoversAllSevenColorsWithBlueFallback() {
        assertEquals(7, AppThemePalette.entries.size)
        assertEquals(AppThemePalette.RED, AppThemePalette.fromKey("red"))
        assertEquals(AppThemePalette.PINK, AppThemePalette.fromKey("pink"))
        assertEquals(AppThemePalette.GREEN, AppThemePalette.fromKey("green"))
        assertEquals(AppThemePalette.YELLOW, AppThemePalette.fromKey("yellow"))
        assertEquals(AppThemePalette.BLACK, AppThemePalette.fromKey("black"))
        assertEquals(AppThemePalette.WHITE, AppThemePalette.fromKey("white"))
        assertEquals(AppThemePalette.BLUE, AppThemePalette.fromKey("unknown"))
        assertTrue(AppThemePalette.BLACK.isDarkEffective(systemDark = false))
        assertFalse(AppThemePalette.WHITE.isDarkEffective(systemDark = true))
    }
}
