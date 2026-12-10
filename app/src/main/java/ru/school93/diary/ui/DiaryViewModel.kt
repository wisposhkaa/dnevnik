package ru.school93.diary.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.school93.diary.board.SupabaseBoardClient
import ru.school93.diary.data.BellSchedulePrefs
import ru.school93.diary.data.DayOverrideMetaEntity
import ru.school93.diary.data.DayOverrideSlotEntity
import ru.school93.diary.data.DiaryDatabase
import ru.school93.diary.data.HomeworkEntryEntity
import ru.school93.diary.data.PhotoStorage
import ru.school93.diary.data.ScheduleOverrideManager
import ru.school93.diary.data.ScheduleSeed
import ru.school93.diary.data.ScheduleSlotEntity
import ru.school93.diary.data.SubjectEntity
import ru.school93.diary.notifications.ScheduleMessageParser
import ru.school93.diary.notifications.SubjectNormalizer
import ru.school93.diary.widgets.WidgetUpdateHelper
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

data class DayUiModel(
    val dayOfWeek: Int,
    val date: LocalDate,
    val isToday: Boolean,
    val hasPendingHomework: Boolean,
    val hasAnyHomework: Boolean,
    val isOverridden: Boolean,
    val isIncomplete: Boolean
)

data class EffectiveLessonUi(
    val key: String,
    val lessonNumber: Int,
    val subjectName: String,
    val startTime: String,
    val endTime: String,
    val room: String,
    val scheduleSlotId: Long?,
    val isOverride: Boolean,
    val homework: HomeworkEntryEntity?
)

data class NextLessonTarget(
    val date: LocalDate,
    val lessonNumber: Int?,
    val startTime: String?,
    val endTime: String?,
    val foundInSchedule: Boolean
)

data class DiaryUiState(
    val weekOffset: Long = 0L,
    val weekMonday: LocalDate = ScheduleSeed.referenceWeekMonday(LocalDate.now()),
    val selectedDayOfWeek: Int = 1,
    val selectedDate: LocalDate = LocalDate.now(),
    val days: List<DayUiModel> = emptyList(),
    val effectiveLessons: List<EffectiveLessonUi> = emptyList(),
    val customLessons: List<HomeworkEntryEntity> = emptyList(),
    val dayOverrideMeta: DayOverrideMetaEntity? = null,
    val isOverriddenDay: Boolean = false,
    val allSlots: List<ScheduleSlotEntity> = emptyList(),
    val subjectNames: List<String> = ScheduleSeed.builtInSubjects
)

@OptIn(ExperimentalCoroutinesApi::class)
class DiaryViewModel(application: Application) : AndroidViewModel(application) {
    private val db = DiaryDatabase.getInstance(application)
    private val dao = db.diaryDao()

    private val today: LocalDate = LocalDate.now()
    private val defaultTargetDate: LocalDate = today.plusDays(1).let { d ->
        if (d.dayOfWeek == DayOfWeek.SUNDAY) d.plusDays(1) else d
    }
    private val referenceMonday: LocalDate = ScheduleSeed.referenceWeekMonday(today)

    private val weekOffset = MutableStateFlow(
        ChronoUnit.WEEKS.between(referenceMonday, ScheduleSeed.referenceWeekMonday(defaultTargetDate))
    )
    private val selectedDayOfWeek = MutableStateFlow(
        defaultTargetDate.dayOfWeek.value.coerceIn(1, 6)
    )

    init {
        BellSchedulePrefs.init(application)
        viewModelScope.launch(Dispatchers.IO) {
            db.ensureSeeded()
        }
    }

    private val weekRangeFlow = weekOffset.flatMapLatest { offset ->
        val monday = referenceMonday.plusWeeks(offset)
        val saturday = monday.plusDays(5)
        val start = monday.toString()
        val end = saturday.toString()
        combine(
            dao.observeHomeworkInRange(start, end),
            dao.observeOverridesInRange(start, end),
            dao.observeOverrideMetaInRange(start, end)
        ) { hw, overrides, metas ->
            Triple(hw, overrides, metas)
        }
    }

    val uiState: StateFlow<DiaryUiState> = combine(
        weekOffset,
        selectedDayOfWeek,
        dao.observeAllScheduleSlots(),
        dao.observeAllSubjects(),
        weekRangeFlow
    ) { offset, dayOfWeek, allSlots, subjects, weekData ->
        val (weekHomework, weekOverrides, weekMetas) = weekData
        val monday = referenceMonday.plusWeeks(offset)
        val selectedDate = monday.plusDays((dayOfWeek - 1).toLong())
        val hwByDate = weekHomework.groupBy { it.date }
        val overridesByDate = weekOverrides.groupBy { it.date }
        val metasByDate = weekMetas.associateBy { it.date }
        val subjectNames = subjects.map { it.name }.ifEmpty { ScheduleSeed.builtInSubjects }

        val days = (1..6).map { dow ->
            val d = monday.plusDays((dow - 1).toLong())
            val dStr = d.toString()
            val dayHw = hwByDate[dStr].orEmpty()
                .filter { it.text.isNotBlank() || it.photoPaths().isNotEmpty() || it.scheduleSlotId == null }
            val meta = metasByDate[dStr]
            val hasOv = meta != null || !overridesByDate[dStr].isNullOrEmpty()
            DayUiModel(
                dayOfWeek = dow,
                date = d,
                isToday = d == today,
                hasPendingHomework = dayHw.any { !it.isDone },
                hasAnyHomework = dayHw.isNotEmpty(),
                isOverridden = hasOv,
                isIncomplete = meta?.isIncomplete == true
            )
        }

        val selectedDateStr = selectedDate.toString()
        val selectedMeta = metasByDate[selectedDateStr]
        val dayOverrides = overridesByDate[selectedDateStr].orEmpty()
        val isOverriddenDay = selectedMeta != null || dayOverrides.isNotEmpty()
        val remainingHw = hwByDate[selectedDateStr].orEmpty().toMutableList()

        val effectiveLessons: List<EffectiveLessonUi> = if (isOverriddenDay) {
            dayOverrides.map { ov ->
                val matchedHw = popMatchingHomework(
                    remaining = remainingHw,
                    slotId = null,
                    subjectName = ov.subjectName,
                    knownSubjects = subjectNames
                )
                EffectiveLessonUi(
                    key = "ov_${ov.id}",
                    lessonNumber = ov.lessonNumber,
                    subjectName = ov.subjectName,
                    startTime = ov.startTime,
                    endTime = ov.endTime,
                    room = ov.room,
                    scheduleSlotId = null,
                    isOverride = true,
                    homework = matchedHw
                )
            }
        } else {
            allSlots.filter { it.dayOfWeek == dayOfWeek }.map { slot ->
                val matchedHw = popMatchingHomework(
                    remaining = remainingHw,
                    slotId = slot.id,
                    subjectName = slot.subjectName,
                    knownSubjects = subjectNames
                )
                EffectiveLessonUi(
                    key = "slot_${slot.id}",
                    lessonNumber = slot.lessonNumber,
                    subjectName = slot.subjectName,
                    startTime = slot.startTime,
                    endTime = slot.endTime,
                    room = slot.room,
                    scheduleSlotId = slot.id,
                    isOverride = false,
                    homework = matchedHw
                )
            }
        }

        val customLessons = remainingHw.filter {
            it.text.isNotBlank() || it.photoPaths().isNotEmpty() || it.scheduleSlotId == null
        }

        DiaryUiState(
            weekOffset = offset,
            weekMonday = monday,
            selectedDayOfWeek = dayOfWeek,
            selectedDate = selectedDate,
            days = days,
            effectiveLessons = effectiveLessons,
            customLessons = customLessons,
            dayOverrideMeta = selectedMeta,
            isOverriddenDay = isOverriddenDay,
            allSlots = allSlots,
            subjectNames = subjectNames
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DiaryUiState()
    )

    private fun popMatchingHomework(
        remaining: MutableList<HomeworkEntryEntity>,
        slotId: Long?,
        subjectName: String,
        knownSubjects: List<String>
    ): HomeworkEntryEntity? {
        if (slotId != null) {
            val byIdIdx = remaining.indexOfFirst { it.scheduleSlotId == slotId }
            if (byIdIdx >= 0) return remaining.removeAt(byIdIdx)
        }
        val bySubjectIdx = remaining.indexOfFirst { hw ->
            SubjectNormalizer.areEquivalent(hw.subjectName, subjectName, knownSubjects)
        }
        if (bySubjectIdx >= 0) return remaining.removeAt(bySubjectIdx)
        return null
    }

    fun selectDay(dayOfWeek: Int) {
        selectedDayOfWeek.value = dayOfWeek.coerceIn(1, 6)
    }

    fun previousWeek() {
        weekOffset.value -= 1L
    }

    fun nextWeek() {
        weekOffset.value += 1L
    }

    fun jumpToCurrentWeek() {
        val tomorrow = LocalDate.now().plusDays(1).let { d ->
            if (d.dayOfWeek == DayOfWeek.SUNDAY) d.plusDays(1) else d
        }
        weekOffset.value = ChronoUnit.WEEKS.between(
            referenceMonday,
            ScheduleSeed.referenceWeekMonday(tomorrow)
        )
        selectedDayOfWeek.value = tomorrow.dayOfWeek.value.coerceIn(1, 6)
    }

    fun jumpToDate(date: LocalDate) {
        val targetDate = if (date.dayOfWeek == DayOfWeek.SUNDAY) date.plusDays(1) else date
        val targetMonday = targetDate.with(DayOfWeek.MONDAY)
        weekOffset.value = ChronoUnit.WEEKS.between(referenceMonday, targetMonday)
        selectedDayOfWeek.value = targetDate.dayOfWeek.value.coerceIn(1, 6)
    }

    fun toggleHomeworkDone(entry: HomeworkEntryEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.updateHomeworkDone(entry.id, !entry.isDone)
            WidgetUpdateHelper.refreshAll(getApplication())
        }
    }

    fun saveSlotHomework(
        date: LocalDate,
        lesson: EffectiveLessonUi,
        existing: HomeworkEntryEntity?,
        text: String,
        photoPaths: List<String>,
        removedPhotoPaths: List<String>,
        isDone: Boolean
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            PhotoStorage.deleteFiles(removedPhotoPaths)
            val cleanText = text.trim()
            if (cleanText.isEmpty() && photoPaths.isEmpty()) {
                if (existing != null) {
                    dao.deleteHomeworkById(existing.id)
                }
                WidgetUpdateHelper.refreshAll(getApplication())
                return@launch
            }
            dao.upsertHomework(
                HomeworkEntryEntity(
                    id = existing?.id ?: 0L,
                    date = date.toString(),
                    scheduleSlotId = lesson.scheduleSlotId,
                    subjectName = lesson.subjectName,
                    text = cleanText,
                    photoPathsSerialized = HomeworkEntryEntity.serializePhotos(photoPaths),
                    isDone = isDone,
                    createdAt = existing?.createdAt ?: System.currentTimeMillis()
                )
            )
            WidgetUpdateHelper.refreshAll(getApplication())
        }
    }

    fun saveCustomHomework(
        date: LocalDate,
        existing: HomeworkEntryEntity?,
        subjectName: String,
        text: String,
        photoPaths: List<String>,
        removedPhotoPaths: List<String>,
        isDone: Boolean
    ) {
        val cleanSubject = subjectName.trim()
        if (cleanSubject.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            PhotoStorage.deleteFiles(removedPhotoPaths)
            dao.insertSubject(SubjectEntity(name = cleanSubject, isBuiltIn = false))
            dao.upsertHomework(
                HomeworkEntryEntity(
                    id = existing?.id ?: 0L,
                    date = date.toString(),
                    scheduleSlotId = null,
                    subjectName = cleanSubject,
                    text = text.trim(),
                    photoPathsSerialized = HomeworkEntryEntity.serializePhotos(photoPaths),
                    isDone = isDone,
                    createdAt = existing?.createdAt ?: System.currentTimeMillis()
                )
            )
            WidgetUpdateHelper.refreshAll(getApplication())
        }
    }

    suspend fun findNextLessonTarget(rawSubject: String): NextLessonTarget =
        withContext(Dispatchers.IO) {
            val todayDate = LocalDate.now()
            val clean = rawSubject.trim()
            val knownSubjects = dao.getAllSubjectsSync().map { it.name }.ifEmpty { ScheduleSeed.builtInSubjects }
            val normalized = SubjectNormalizer.normalizeSubject(clean, knownSubjects)
            val baseSlots = dao.getAllScheduleSlotsSync()

            if (normalized.isNotBlank()) {
                for (offset in 1L..21L) {
                    val d = todayDate.plusDays(offset)
                    if (d.dayOfWeek == DayOfWeek.SUNDAY) continue
                    val ov = dao.getOverridesForDateSync(d.toString())
                    if (ov.isNotEmpty()) {
                        val match = ov.firstOrNull {
                            SubjectNormalizer.areEquivalent(it.subjectName, normalized, knownSubjects)
                        }
                        if (match != null) {
                            return@withContext NextLessonTarget(
                                date = d,
                                lessonNumber = match.lessonNumber,
                                startTime = match.startTime,
                                endTime = match.endTime,
                                foundInSchedule = true
                            )
                        }
                    } else {
                        val match = baseSlots
                            .filter { it.dayOfWeek == d.dayOfWeek.value }
                            .firstOrNull {
                                SubjectNormalizer.areEquivalent(it.subjectName, normalized, knownSubjects)
                            }
                        if (match != null) {
                            return@withContext NextLessonTarget(
                                date = d,
                                lessonNumber = match.lessonNumber,
                                startTime = match.startTime,
                                endTime = match.endTime,
                                foundInSchedule = true
                            )
                        }
                    }
                }
            }

            var fallback = todayDate.plusDays(1)
            while (fallback.dayOfWeek == DayOfWeek.SUNDAY) fallback = fallback.plusDays(1)
            NextLessonTarget(
                date = fallback,
                lessonNumber = null,
                startTime = null,
                endTime = null,
                foundInSchedule = false
            )
        }

    fun saveNextLessonHomework(
        targetDate: LocalDate,
        rawSubjectName: String,
        text: String,
        photoPaths: List<String>,
        isDone: Boolean
    ) {
        val cleanRaw = rawSubjectName.trim()
        if (cleanRaw.isEmpty()) return
        val cleanText = text.trim()
        if (cleanText.isEmpty() && photoPaths.isEmpty()) return

        viewModelScope.launch(Dispatchers.IO) {
            val knownSubjects = dao.getAllSubjectsSync().map { it.name }.ifEmpty { ScheduleSeed.builtInSubjects }
            val canonicalSubject = SubjectNormalizer.normalizeSubject(cleanRaw, knownSubjects)
            dao.insertSubject(SubjectEntity(name = canonicalSubject, isBuiltIn = false))

            val existing = dao.getHomeworkForDateSync(targetDate.toString()).firstOrNull {
                !it.isDone && SubjectNormalizer.areEquivalent(it.subjectName, canonicalSubject, knownSubjects)
            }
            if (existing != null && !isDone) {
                val mergedText = listOf(existing.text.trim(), cleanText)
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .joinToString("\n—\n")
                val mergedPhotos = (existing.photoPaths() + photoPaths).distinct()
                dao.upsertHomework(
                    existing.copy(
                        text = mergedText,
                        photoPathsSerialized = HomeworkEntryEntity.serializePhotos(mergedPhotos)
                    )
                )
            } else {
                dao.upsertHomework(
                    HomeworkEntryEntity(
                        date = targetDate.toString(),
                        scheduleSlotId = null,
                        subjectName = canonicalSubject,
                        text = cleanText,
                        photoPathsSerialized = HomeworkEntryEntity.serializePhotos(photoPaths),
                        isDone = isDone
                    )
                )
            }
            WidgetUpdateHelper.refreshAll(getApplication())
        }
    }

    fun deleteHomework(entry: HomeworkEntryEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            PhotoStorage.deleteFiles(entry.photoPaths())
            dao.deleteHomeworkById(entry.id)
            WidgetUpdateHelper.refreshAll(getApplication())
        }
    }

    fun moveHomeworkToDate(entry: HomeworkEntryEntity, newDate: LocalDate) {
        viewModelScope.launch(Dispatchers.IO) {
            val destStr = newDate.toString()
            val knownSubjects = dao.getAllSubjectsSync().map { it.name }
            val existingOnDest = dao.getHomeworkForDateSync(destStr).firstOrNull {
                !it.isDone && SubjectNormalizer.areEquivalent(it.subjectName, entry.subjectName, knownSubjects)
            }
            if (existingOnDest != null && existingOnDest.id != entry.id) {
                val mergedText = listOf(existingOnDest.text.trim(), entry.text.trim())
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .joinToString("\n—\n")
                val mergedPhotos = (existingOnDest.photoPaths() + entry.photoPaths()).distinct()
                dao.upsertHomework(
                    existingOnDest.copy(
                        text = mergedText,
                        photoPathsSerialized = HomeworkEntryEntity.serializePhotos(mergedPhotos)
                    )
                )
                dao.deleteHomeworkById(entry.id)
            } else {
                dao.upsertHomework(entry.copy(date = destStr, scheduleSlotId = null))
            }
            WidgetUpdateHelper.refreshAll(getApplication())
        }
    }

    suspend fun findUpcomingDatesForSubject(subjectName: String, afterDate: LocalDate): List<LocalDate> =
        withContext(Dispatchers.IO) {
            val knownSubjects = dao.getAllSubjectsSync().map { it.name }
            val baseSlots = dao.getAllScheduleSlotsSync()
            val result = mutableListOf<LocalDate>()
            for (offset in 1L..21L) {
                val d = afterDate.plusDays(offset)
                if (d.dayOfWeek == DayOfWeek.SUNDAY) continue
                val ov = dao.getOverridesForDateSync(d.toString())
                val subjects = if (ov.isNotEmpty()) {
                    ov.map { it.subjectName }
                } else {
                    baseSlots.filter { it.dayOfWeek == d.dayOfWeek.value }.map { it.subjectName }
                }
                if (subjects.any { SubjectNormalizer.areEquivalent(it, subjectName, knownSubjects) }) {
                    result += d
                    if (result.size >= 4) break
                }
            }
            result
        }

    fun addOverrideLesson(
        date: LocalDate,
        lessonNumber: Int,
        subjectName: String,
        room: String,
        markComplete: Boolean
    ) {
        val cleanSubject = subjectName.trim()
        if (cleanSubject.isEmpty()) return
        val cleanRoom = room.trim().ifEmpty { ScheduleSeed.NO_ROOM }
        val (start, end) = ScheduleSeed.defaultTimeFor(lessonNumber, date.dayOfWeek.value)
        viewModelScope.launch(Dispatchers.IO) {
            dao.insertSubject(SubjectEntity(name = cleanSubject, isBuiltIn = false))
            dao.upsertOverrideSlot(
                DayOverrideSlotEntity(
                    date = date.toString(),
                    lessonNumber = lessonNumber,
                    startTime = start,
                    endTime = end,
                    subjectName = cleanSubject,
                    room = cleanRoom
                )
            )
            val meta = dao.getOverrideMetaForDateSync(date.toString())
            if (meta != null && markComplete) {
                dao.upsertOverrideMeta(meta.copy(isIncomplete = false))
            }
            WidgetUpdateHelper.refreshAll(getApplication())
        }
    }

    fun markOverrideComplete(date: LocalDate) {
        viewModelScope.launch(Dispatchers.IO) {
            val meta = dao.getOverrideMetaForDateSync(date.toString()) ?: return@launch
            dao.upsertOverrideMeta(meta.copy(isIncomplete = false))
            WidgetUpdateHelper.refreshAll(getApplication())
        }
    }

    fun resetOverrideForDate(date: LocalDate) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.deleteOverridesForDate(date.toString())
            dao.deleteOverrideMeta(date.toString())
            WidgetUpdateHelper.refreshAll(getApplication())
        }
    }

    suspend fun applyPastedScheduleText(date: LocalDate, rawText: String): Boolean =
        withContext(Dispatchers.IO) {
            db.ensureSeeded()
            val baseSlots = dao.getAllScheduleSlotsSync()
            val knownSubjects = dao.getAllSubjectsSync().map { it.name }
            val parsed = ScheduleMessageParser.parse(
                rawText = rawText,
                receivedAt = LocalDateTime.now(),
                allBaseSlots = baseSlots,
                knownSubjects = knownSubjects,
                overrideTargetDate = date
            ) ?: return@withContext false
            if (parsed.lessons.isEmpty()) return@withContext false
            ScheduleOverrideManager.applyParsedSchedule(dao, parsed)
            WidgetUpdateHelper.refreshAll(getApplication())
            true
        }

    fun saveScheduleSlot(slot: ScheduleSlotEntity) {
        val cleanSubject = slot.subjectName.trim()
        if (cleanSubject.isEmpty()) return
        val cleanRoom = slot.room.trim().ifEmpty { ScheduleSeed.NO_ROOM }
        viewModelScope.launch(Dispatchers.IO) {
            dao.insertSubject(SubjectEntity(name = cleanSubject, isBuiltIn = false))
            dao.upsertScheduleSlot(
                slot.copy(
                    subjectName = cleanSubject,
                    room = cleanRoom,
                    startTime = slot.startTime.trim().ifEmpty { "08:00" },
                    endTime = slot.endTime.trim().ifEmpty { "08:40" }
                )
            )
            WidgetUpdateHelper.refreshAll(getApplication())
        }
    }

    fun deleteScheduleSlot(slot: ScheduleSlotEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.deleteScheduleSlot(slot)
            WidgetUpdateHelper.refreshAll(getApplication())
        }
    }

    suspend fun importPickedPhotos(uris: List<Uri>): List<String> = withContext(Dispatchers.IO) {
        val app = getApplication<Application>()
        uris.mapNotNull { PhotoStorage.copyFromUri(app, it) }
    }

    fun saveBellScheduleForDay(dayOfWeek: Int, bells: Map<Int, Pair<String, String>>) {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            BellSchedulePrefs.saveBellsForDay(app, dayOfWeek, bells)
            syncSlotTimesWithBells(setOf(dayOfWeek))
            WidgetUpdateHelper.refreshAll(app)
        }
    }

    fun resetBellScheduleForDay(dayOfWeek: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            BellSchedulePrefs.resetDay(app, dayOfWeek)
            syncSlotTimesWithBells(setOf(dayOfWeek))
            WidgetUpdateHelper.refreshAll(app)
        }
    }

    fun applyBellScheduleToAllDays(bells: Map<Int, Pair<String, String>>) {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            BellSchedulePrefs.applyToAllDays(app, bells)
            syncSlotTimesWithBells((1..6).toSet())
            WidgetUpdateHelper.refreshAll(app)
        }
    }

    private suspend fun syncSlotTimesWithBells(daysOfWeek: Set<Int>) {
        val app = getApplication<Application>()
        val slots = dao.getAllScheduleSlotsSync()
        for (slot in slots) {
            if (slot.dayOfWeek !in daysOfWeek) continue
            val (s, e) = BellSchedulePrefs.getTimeFor(app, slot.lessonNumber, slot.dayOfWeek)
            if (slot.startTime != s || slot.endTime != e) {
                dao.upsertScheduleSlot(slot.copy(startTime = s, endTime = e))
            }
        }
        val todayStr = LocalDate.now().toString()
        val futureOverrides = dao.getOverridesFromDateSync(todayStr)
        for (ov in futureOverrides) {
            val dow = runCatching { LocalDate.parse(ov.date).dayOfWeek.value }.getOrNull() ?: continue
            if (dow !in daysOfWeek) continue
            val (s, e) = BellSchedulePrefs.getTimeFor(app, ov.lessonNumber, dow)
            if (ov.startTime != s || ov.endTime != e) {
                dao.upsertOverrideSlot(ov.copy(startTime = s, endTime = e))
            }
        }
    }

    suspend fun copySharedLessonToOwnDiary(
        date: LocalDate,
        lessonNumber: Int?,
        startTime: String?,
        endTime: String?,
        room: String?,
        subjectName: String,
        text: String,
        photoKeys: List<String>
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanSubject = subjectName.trim()
        val cleanText = text.trim()
        if (cleanSubject.isEmpty() || (cleanText.isEmpty() && photoKeys.isEmpty())) return@withContext false

        val app = getApplication<Application>()
        db.ensureSeeded()
        val knownSubjects = dao.getAllSubjectsSync().map { it.name }.ifEmpty { ScheduleSeed.builtInSubjects }
        val canonicalSubject = SubjectNormalizer.normalizeSubject(cleanSubject, knownSubjects)
        dao.insertSubject(SubjectEntity(name = canonicalSubject, isBuiltIn = false))

        val importedPhotos = photoKeys.mapNotNull { key ->
            val cached = SupabaseBoardClient.downloadPhotoToCache(app, key) ?: return@mapNotNull null
            PhotoStorage.copyFromUri(app, android.net.Uri.fromFile(cached))
        }

        val dateStr = date.toString()
        var currentOverrides = dao.getOverridesForDateSync(dateStr)
        val dayBaseSlots = dao.getScheduleSlotsForDaySync(date.dayOfWeek.value)
        val hasMatchingLessonInDay = if (currentOverrides.isNotEmpty()) {
            currentOverrides.any { SubjectNormalizer.areEquivalent(it.subjectName, canonicalSubject, knownSubjects) }
        } else {
            dayBaseSlots.any { SubjectNormalizer.areEquivalent(it.subjectName, canonicalSubject, knownSubjects) }
        }

        // If this came from a scheduled lesson (not a custom note) and the user doesn't have this lesson on date,
        // ensure the lesson exists in day overrides so homework attaches to the lesson instead of falling into notes.
        if (!hasMatchingLessonInDay && lessonNumber != null) {
            if (currentOverrides.isEmpty()) {
                val seededOverrides = dayBaseSlots.map { s ->
                    DayOverrideSlotEntity(
                        id = 0L,
                        date = dateStr,
                        lessonNumber = s.lessonNumber,
                        startTime = s.startTime,
                        endTime = s.endTime,
                        subjectName = s.subjectName,
                        room = s.room
                    )
                }
                if (seededOverrides.isNotEmpty()) {
                    dao.insertOverrideSlots(seededOverrides)
                }
            }
            val (defStart, defEnd) = BellSchedulePrefs.getTimeFor(app, lessonNumber, date.dayOfWeek.value)
            dao.upsertOverrideSlot(
                DayOverrideSlotEntity(
                    id = 0L,
                    date = dateStr,
                    lessonNumber = lessonNumber,
                    startTime = startTime?.takeIf { it.isNotBlank() } ?: defStart,
                    endTime = endTime?.takeIf { it.isNotBlank() } ?: defEnd,
                    subjectName = canonicalSubject,
                    room = room?.takeIf { it.isNotBlank() } ?: ScheduleSeed.NO_ROOM
                )
            )
            val existingMeta = dao.getOverrideMetaForDateSync(dateStr)
            if (existingMeta == null) {
                dao.upsertOverrideMeta(
                    DayOverrideMetaEntity(
                        date = dateStr,
                        isIncomplete = false,
                        rawPreview = "Добавлен урок из Доски ДЗ"
                    )
                )
            }
            currentOverrides = dao.getOverridesForDateSync(dateStr)
        }

        val matchedSlotId = if (currentOverrides.isEmpty()) {
            dayBaseSlots.firstOrNull {
                SubjectNormalizer.areEquivalent(it.subjectName, canonicalSubject, knownSubjects)
            }?.id
        } else null

        val dayHomeworks = dao.getHomeworkForDateSync(dateStr)
        val existingOnDate = dayHomeworks.firstOrNull { hw ->
            (matchedSlotId != null && hw.scheduleSlotId == matchedSlotId) ||
                SubjectNormalizer.areEquivalent(hw.subjectName, canonicalSubject, knownSubjects)
        }

        if (existingOnDate != null) {
            val mergedText = listOf(existingOnDate.text.trim(), cleanText)
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString("\n—\n")
            val mergedPhotos = (existingOnDate.photoPaths() + importedPhotos).distinct()
            dao.upsertHomework(
                existingOnDate.copy(
                    scheduleSlotId = existingOnDate.scheduleSlotId ?: matchedSlotId,
                    text = mergedText,
                    photoPathsSerialized = HomeworkEntryEntity.serializePhotos(mergedPhotos),
                    isDone = false
                )
            )
        } else {
            dao.upsertHomework(
                HomeworkEntryEntity(
                    date = dateStr,
                    scheduleSlotId = matchedSlotId,
                    subjectName = canonicalSubject,
                    text = cleanText,
                    photoPathsSerialized = HomeworkEntryEntity.serializePhotos(importedPhotos),
                    isDone = false
                )
            )
        }
        WidgetUpdateHelper.refreshAll(app)
        true
    }

    suspend fun copySharedDayScheduleToOwn(
        date: LocalDate,
        lessons: List<DayOverrideSlotEntity>
    ): Boolean = withContext(Dispatchers.IO) {
        if (lessons.isEmpty()) return@withContext false
        val app = getApplication<Application>()
        db.ensureSeeded()
        val dateStr = date.toString()
        lessons.forEach { dao.insertSubject(SubjectEntity(name = it.subjectName, isBuiltIn = false)) }
        dao.deleteOverridesForDate(dateStr)
        dao.insertOverrideSlots(
            lessons.sortedBy { it.lessonNumber }.map {
                DayOverrideSlotEntity(
                    id = 0L,
                    date = dateStr,
                    lessonNumber = it.lessonNumber,
                    startTime = it.startTime,
                    endTime = it.endTime,
                    subjectName = it.subjectName,
                    room = it.room
                )
            }
        )
        dao.upsertOverrideMeta(
            DayOverrideMetaEntity(
                date = dateStr,
                isIncomplete = false,
                rawPreview = "Скопировано из Доски ДЗ"
            )
        )
        WidgetUpdateHelper.refreshAll(app)
        true
    }
}
