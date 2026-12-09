package ru.school93.diary.data

import org.json.JSONArray
import org.json.JSONObject
import ru.school93.diary.notifications.ParsedScheduleMessage
import ru.school93.diary.notifications.SubjectNormalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID

data class MovedHomeworkNotice(
    val subjectName: String,
    val fromDate: LocalDate,
    val toDate: LocalDate
)

data class HomeworkMutation(
    val upserts: List<HomeworkEntryEntity>,
    val deleteIds: List<Long>,
    val backedUpOriginals: List<HomeworkEntryEntity>,
    val notices: List<MovedHomeworkNotice>
)

data class OverrideApplyResult(
    val targetDate: LocalDate,
    val lessonCount: Int,
    val isIncomplete: Boolean,
    val undoId: String,
    val movedNotices: List<MovedHomeworkNotice>
)

object ScheduleOverrideManager {

    fun planHomeworkTransfers(
        today: LocalDate,
        parsed: ParsedScheduleMessage,
        knownSubjects: List<String>,
        baseSlots: List<ScheduleSlotEntity>,
        overridesByDate: Map<LocalDate, List<DayOverrideSlotEntity>>,
        homeworkInWindow: List<HomeworkEntryEntity>
    ): HomeworkMutation {
        val targetDate = parsed.targetDate
        if (targetDate.isBefore(today)) {
            return HomeworkMutation(emptyList(), emptyList(), emptyList(), emptyList())
        }

        fun effectiveSubjectsOn(date: LocalDate): List<String> {
            val ov = overridesByDate[date]
            return if (!ov.isNullOrEmpty()) {
                ov.map { it.subjectName }
            } else {
                baseSlots.filter { it.dayOfWeek == date.dayOfWeek.value }.map { it.subjectName }
            }
        }

        val oldSubjectsOnTarget = effectiveSubjectsOn(targetDate)
        val newSubjectsOnTarget = parsed.lessons.map { it.subjectName }

        val upserts = mutableMapOf<Long, HomeworkEntryEntity>()
        val deleteIds = mutableSetOf<Long>()
        val backups = mutableMapOf<Long, HomeworkEntryEntity>()
        val notices = mutableListOf<MovedHomeworkNotice>()
        val claimedIds = mutableSetOf<Long>()

        fun currentEntriesOn(date: LocalDate): List<HomeworkEntryEntity> {
            val dateStr = date.toString()
            return homeworkInWindow
                .filter { it.id !in deleteIds }
                .map { upserts[it.id] ?: it }
                .filter { it.date == dateStr }
        }

        fun hasContent(hw: HomeworkEntryEntity): Boolean =
            hw.text.isNotBlank() || hw.photoPaths().isNotEmpty()

        // 1. Backward pull: newly added subject on targetDate pulls nearest future uncompleted HW (within 7 days)
        val addedSubjects = newSubjectsOnTarget
            .distinctBy { SubjectNormalizer.normalizeSubject(it, knownSubjects).lowercase() }
            .filter { newSubj ->
                oldSubjectsOnTarget.none { oldSubj ->
                    SubjectNormalizer.areEquivalent(oldSubj, newSubj, knownSubjects)
                }
            }

        for (addedSubj in addedSubjects) {
            val alreadyHasOnTarget = currentEntriesOn(targetDate).any { hw ->
                hasContent(hw) && SubjectNormalizer.areEquivalent(hw.subjectName, addedSubj, knownSubjects)
            }
            if (alreadyHasOnTarget) continue

            for (daysAhead in 1L..7L) {
                val futureDate = targetDate.plusDays(daysAhead)
                if (futureDate.dayOfWeek == DayOfWeek.SUNDAY || !futureDate.isAfter(today)) continue

                val candidate = currentEntriesOn(futureDate).firstOrNull { hw ->
                    hw.id !in claimedIds &&
                        !hw.isDone &&
                        hasContent(hw) &&
                        SubjectNormalizer.areEquivalent(hw.subjectName, addedSubj, knownSubjects)
                }
                if (candidate != null) {
                    backups.putIfAbsent(candidate.id, candidate)
                    claimedIds += candidate.id
                    upserts[candidate.id] = candidate.copy(
                        date = targetDate.toString(),
                        scheduleSlotId = null
                    )
                    notices += MovedHomeworkNotice(
                        subjectName = addedSubj,
                        fromDate = futureDate,
                        toDate = targetDate
                    )
                    break
                }
            }
        }

        // 2. Forward push: if complete schedule removed a subject from targetDate, push its uncompleted HW forward
        if (!parsed.isIncomplete) {
            val targetEntries = currentEntriesOn(targetDate).filter { hw ->
                hw.id !in claimedIds && !hw.isDone && hasContent(hw)
            }
            for (hw in targetEntries) {
                val stillPresent = newSubjectsOnTarget.any { newSubj ->
                    SubjectNormalizer.areEquivalent(hw.subjectName, newSubj, knownSubjects)
                }
                if (stillPresent) continue

                for (daysAhead in 1L..14L) {
                    val nextDate = targetDate.plusDays(daysAhead)
                    if (nextDate.dayOfWeek == DayOfWeek.SUNDAY) continue

                    val subjectsOnNext = effectiveSubjectsOn(nextDate)
                    val matchesNext = subjectsOnNext.any { nextSubj ->
                        SubjectNormalizer.areEquivalent(hw.subjectName, nextSubj, knownSubjects)
                    }
                    if (!matchesNext) continue

                    val existingDest = currentEntriesOn(nextDate).firstOrNull { dest ->
                        !dest.isDone && SubjectNormalizer.areEquivalent(dest.subjectName, hw.subjectName, knownSubjects)
                    }

                    backups.putIfAbsent(hw.id, hw)
                    claimedIds += hw.id

                    if (existingDest != null && hasContent(existingDest)) {
                        backups.putIfAbsent(existingDest.id, existingDest)
                        val mergedText = mergeTexts(existingDest.text, hw.text)
                        val mergedPhotos = (existingDest.photoPaths() + hw.photoPaths()).distinct()
                        upserts[existingDest.id] = existingDest.copy(
                            text = mergedText,
                            photoPathsSerialized = HomeworkEntryEntity.serializePhotos(mergedPhotos)
                        )
                        deleteIds += hw.id
                    } else {
                        upserts[hw.id] = hw.copy(
                            date = nextDate.toString(),
                            scheduleSlotId = null
                        )
                    }

                    notices += MovedHomeworkNotice(
                        subjectName = hw.subjectName,
                        fromDate = targetDate,
                        toDate = nextDate
                    )
                    break
                }
            }
        }

        return HomeworkMutation(
            upserts = upserts.values.toList(),
            deleteIds = deleteIds.toList(),
            backedUpOriginals = backups.values.toList(),
            notices = notices
        )
    }

    private fun mergeTexts(first: String, second: String): String {
        val a = first.trim()
        val b = second.trim()
        return when {
            a.isEmpty() -> b
            b.isEmpty() -> a
            a == b -> a
            else -> "$a\n—\n$b"
        }
    }

    suspend fun applyParsedSchedule(
        dao: DiaryDao,
        parsed: ParsedScheduleMessage,
        today: LocalDate = LocalDate.now()
    ): OverrideApplyResult {
        val targetDate = parsed.targetDate
        val windowStart = targetDate.toString()
        val windowEnd = targetDate.plusDays(14).toString()

        val baseSlots = dao.getAllScheduleSlotsSync()
        val knownSubjects = dao.getAllSubjectsSync().map { it.name }.ifEmpty { ScheduleSeed.builtInSubjects }
        val existingOverrides = dao.getOverridesForDateSync(targetDate.toString())
        val existingMeta = dao.getOverrideMetaForDateSync(targetDate.toString())

        val overridesInWindow = mutableMapOf<LocalDate, List<DayOverrideSlotEntity>>()
        for (offset in 0L..14L) {
            val d = targetDate.plusDays(offset)
            val list = if (offset == 0L) existingOverrides else dao.getOverridesForDateSync(d.toString())
            if (list.isNotEmpty()) overridesInWindow[d] = list
        }
        val homeworkInWindow = dao.getHomeworkInRangeSync(windowStart, windowEnd)

        val mutation = planHomeworkTransfers(
            today = today,
            parsed = parsed,
            knownSubjects = knownSubjects,
            baseSlots = baseSlots,
            overridesByDate = overridesInWindow,
            homeworkInWindow = homeworkInWindow
        )

        val undoId = UUID.randomUUID().toString()
        val payloadJson = serializeUndoPayload(
            previousOverrides = existingOverrides,
            previousMeta = existingMeta,
            backedUpHomework = mutation.backedUpOriginals
        )
        dao.upsertUndo(
            OverrideUndoEntity(
                undoId = undoId,
                targetDate = targetDate.toString(),
                payloadJson = payloadJson
            )
        )
        // Keep undo history tidy (delete older than 7 days)
        dao.deleteOldUndos(System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000)

        // Apply schedule override
        dao.deleteOverridesForDate(targetDate.toString())
        val newEntities = parsed.lessons.map { lesson ->
            DayOverrideSlotEntity(
                date = targetDate.toString(),
                lessonNumber = lesson.lessonNumber,
                startTime = lesson.startTime,
                endTime = lesson.endTime,
                subjectName = lesson.subjectName,
                room = lesson.room
            )
        }
        if (newEntities.isNotEmpty()) {
            dao.insertOverrideSlots(newEntities)
        }
        dao.upsertOverrideMeta(
            DayOverrideMetaEntity(
                date = targetDate.toString(),
                isIncomplete = parsed.isIncomplete,
                rawPreview = parsed.rawPreview
            )
        )

        // Apply homework transfers
        mutation.deleteIds.forEach { dao.deleteHomeworkById(it) }
        mutation.upserts.forEach { dao.upsertHomework(it) }

        return OverrideApplyResult(
            targetDate = targetDate,
            lessonCount = newEntities.size,
            isIncomplete = parsed.isIncomplete,
            undoId = undoId,
            movedNotices = mutation.notices
        )
    }

    suspend fun undoOverride(dao: DiaryDao, undoId: String): LocalDate? {
        val record = dao.getUndo(undoId) ?: return null
        val root = JSONObject(record.payloadJson)
        val targetDate = record.targetDate

        dao.deleteOverridesForDate(targetDate)
        val prevSlotsArr = root.optJSONArray("previousOverrides") ?: JSONArray()
        val restoredSlots = mutableListOf<DayOverrideSlotEntity>()
        for (i in 0 until prevSlotsArr.length()) {
            val obj = prevSlotsArr.getJSONObject(i)
            restoredSlots += DayOverrideSlotEntity(
                date = obj.getString("date"),
                lessonNumber = obj.getInt("lessonNumber"),
                startTime = obj.getString("startTime"),
                endTime = obj.getString("endTime"),
                subjectName = obj.getString("subjectName"),
                room = obj.getString("room")
            )
        }
        if (restoredSlots.isNotEmpty()) {
            dao.insertOverrideSlots(restoredSlots)
        }

        if (root.has("previousMeta") && !root.isNull("previousMeta")) {
            val m = root.getJSONObject("previousMeta")
            dao.upsertOverrideMeta(
                DayOverrideMetaEntity(
                    date = m.getString("date"),
                    isIncomplete = m.getBoolean("isIncomplete"),
                    rawPreview = m.optString("rawPreview", ""),
                    updatedAt = m.optLong("updatedAt", System.currentTimeMillis())
                )
            )
        } else {
            dao.deleteOverrideMeta(targetDate)
        }

        val hwArr = root.optJSONArray("backedUpHomework") ?: JSONArray()
        for (i in 0 until hwArr.length()) {
            val obj = hwArr.getJSONObject(i)
            dao.upsertHomework(
                HomeworkEntryEntity(
                    id = obj.getLong("id"),
                    date = obj.getString("date"),
                    scheduleSlotId = if (obj.isNull("scheduleSlotId")) null else obj.getLong("scheduleSlotId"),
                    subjectName = obj.getString("subjectName"),
                    text = obj.getString("text"),
                    photoPathsSerialized = obj.optString("photoPathsSerialized", ""),
                    isDone = obj.optBoolean("isDone", false),
                    createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                )
            )
        }

        dao.deleteUndo(undoId)
        return runCatching { LocalDate.parse(targetDate) }.getOrNull()
    }

    private fun serializeUndoPayload(
        previousOverrides: List<DayOverrideSlotEntity>,
        previousMeta: DayOverrideMetaEntity?,
        backedUpHomework: List<HomeworkEntryEntity>
    ): String {
        val root = JSONObject()
        val ovArr = JSONArray()
        previousOverrides.forEach { slot ->
            ovArr.put(
                JSONObject().apply {
                    put("date", slot.date)
                    put("lessonNumber", slot.lessonNumber)
                    put("startTime", slot.startTime)
                    put("endTime", slot.endTime)
                    put("subjectName", slot.subjectName)
                    put("room", slot.room)
                }
            )
        }
        root.put("previousOverrides", ovArr)

        if (previousMeta != null) {
            root.put(
                "previousMeta",
                JSONObject().apply {
                    put("date", previousMeta.date)
                    put("isIncomplete", previousMeta.isIncomplete)
                    put("rawPreview", previousMeta.rawPreview)
                    put("updatedAt", previousMeta.updatedAt)
                }
            )
        } else {
            root.put("previousMeta", JSONObject.NULL)
        }

        val hwArr = JSONArray()
        backedUpHomework.forEach { hw ->
            hwArr.put(
                JSONObject().apply {
                    put("id", hw.id)
                    put("date", hw.date)
                    put("scheduleSlotId", hw.scheduleSlotId ?: JSONObject.NULL)
                    put("subjectName", hw.subjectName)
                    put("text", hw.text)
                    put("photoPathsSerialized", hw.photoPathsSerialized)
                    put("isDone", hw.isDone)
                    put("createdAt", hw.createdAt)
                }
            )
        }
        root.put("backedUpHomework", hwArr)
        return root.toString()
    }
}
