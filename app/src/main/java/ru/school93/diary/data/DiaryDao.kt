package ru.school93.diary.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface DiaryDao {
    @Query("SELECT * FROM subjects ORDER BY name COLLATE NOCASE ASC")
    fun observeAllSubjects(): Flow<List<SubjectEntity>>

    @Query("SELECT * FROM subjects ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllSubjectsSync(): List<SubjectEntity>

    @Query("SELECT COUNT(*) FROM subjects")
    suspend fun countSubjects(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSubjects(subjects: List<SubjectEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSubject(subject: SubjectEntity): Long

    @Query("SELECT * FROM schedule_slots ORDER BY dayOfWeek ASC, lessonNumber ASC, id ASC")
    fun observeAllScheduleSlots(): Flow<List<ScheduleSlotEntity>>

    @Query("SELECT * FROM schedule_slots ORDER BY dayOfWeek ASC, lessonNumber ASC, id ASC")
    suspend fun getAllScheduleSlotsSync(): List<ScheduleSlotEntity>

    @Query("SELECT * FROM schedule_slots WHERE dayOfWeek = :dayOfWeek ORDER BY lessonNumber ASC, id ASC")
    suspend fun getScheduleSlotsForDaySync(dayOfWeek: Int): List<ScheduleSlotEntity>

    @Query("SELECT COUNT(*) FROM schedule_slots")
    suspend fun countScheduleSlots(): Int

    @Insert
    suspend fun insertScheduleSlots(slots: List<ScheduleSlotEntity>)

    @Upsert
    suspend fun upsertScheduleSlot(slot: ScheduleSlotEntity): Long

    @Delete
    suspend fun deleteScheduleSlot(slot: ScheduleSlotEntity)

    // Day overrides
    @Query("SELECT * FROM day_override_slots WHERE date BETWEEN :startDate AND :endDate ORDER BY date ASC, lessonNumber ASC, id ASC")
    fun observeOverridesInRange(startDate: String, endDate: String): Flow<List<DayOverrideSlotEntity>>

    @Query("SELECT * FROM day_override_meta WHERE date BETWEEN :startDate AND :endDate")
    fun observeOverrideMetaInRange(startDate: String, endDate: String): Flow<List<DayOverrideMetaEntity>>

    @Query("SELECT * FROM day_override_slots WHERE date = :date ORDER BY lessonNumber ASC, id ASC")
    suspend fun getOverridesForDateSync(date: String): List<DayOverrideSlotEntity>

    @Query("SELECT * FROM day_override_slots WHERE date >= :fromDate ORDER BY date ASC, lessonNumber ASC, id ASC")
    suspend fun getOverridesFromDateSync(fromDate: String): List<DayOverrideSlotEntity>

    @Query("SELECT * FROM day_override_slots ORDER BY date ASC, lessonNumber ASC, id ASC")
    suspend fun getAllOverridesSync(): List<DayOverrideSlotEntity>

    @Query("SELECT * FROM day_override_meta ORDER BY date ASC")
    suspend fun getAllOverrideMetaSync(): List<DayOverrideMetaEntity>

    @Query("SELECT * FROM day_override_meta WHERE date = :date")
    suspend fun getOverrideMetaForDateSync(date: String): DayOverrideMetaEntity?

    @Query("DELETE FROM day_override_slots WHERE date = :date")
    suspend fun deleteOverridesForDate(date: String)

    @Insert
    suspend fun insertOverrideSlots(slots: List<DayOverrideSlotEntity>)

    @Upsert
    suspend fun upsertOverrideSlot(slot: DayOverrideSlotEntity): Long

    @Delete
    suspend fun deleteOverrideSlot(slot: DayOverrideSlotEntity)

    @Upsert
    suspend fun upsertOverrideMeta(meta: DayOverrideMetaEntity)

    @Query("DELETE FROM day_override_meta WHERE date = :date")
    suspend fun deleteOverrideMeta(date: String)

    // Homework
    @Query("SELECT * FROM homework_entries WHERE date BETWEEN :startDate AND :endDate ORDER BY createdAt ASC, id ASC")
    fun observeHomeworkInRange(startDate: String, endDate: String): Flow<List<HomeworkEntryEntity>>

    @Query("SELECT * FROM homework_entries WHERE date BETWEEN :startDate AND :endDate ORDER BY date ASC, createdAt ASC, id ASC")
    suspend fun getHomeworkInRangeSync(startDate: String, endDate: String): List<HomeworkEntryEntity>

    @Query("SELECT * FROM homework_entries WHERE date = :date ORDER BY createdAt ASC, id ASC")
    suspend fun getHomeworkForDateSync(date: String): List<HomeworkEntryEntity>

    @Query("SELECT * FROM homework_entries WHERE id = :id")
    suspend fun getHomeworkByIdSync(id: Long): HomeworkEntryEntity?

    @Upsert
    suspend fun upsertHomework(entry: HomeworkEntryEntity): Long

    @Query("DELETE FROM homework_entries WHERE id = :id")
    suspend fun deleteHomeworkById(id: Long)

    @Query("UPDATE homework_entries SET isDone = :isDone WHERE id = :id")
    suspend fun updateHomeworkDone(id: Long, isDone: Boolean)

    // Undo snapshots
    @Upsert
    suspend fun upsertUndo(undo: OverrideUndoEntity)

    @Query("SELECT * FROM override_undos WHERE undoId = :undoId")
    suspend fun getUndo(undoId: String): OverrideUndoEntity?

    @Query("SELECT * FROM override_undos ORDER BY createdAt DESC LIMIT 1")
    suspend fun getLatestUndo(): OverrideUndoEntity?

    @Query("DELETE FROM override_undos WHERE undoId = :undoId")
    suspend fun deleteUndo(undoId: String)

    @Query("DELETE FROM override_undos WHERE createdAt < :beforeMs")
    suspend fun deleteOldUndos(beforeMs: Long)
}
