package ru.school93.diary.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "subjects",
    indices = [Index(value = ["name"], unique = true)]
)
data class SubjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val isBuiltIn: Boolean = false
)

@Entity(tableName = "schedule_slots")
data class ScheduleSlotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dayOfWeek: Int, // 1 = Monday .. 6 = Saturday
    val lessonNumber: Int,
    val startTime: String,
    val endTime: String,
    val subjectName: String,
    val room: String
)

@Entity(
    tableName = "day_override_slots",
    indices = [Index(value = ["date"])]
)
data class DayOverrideSlotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String, // ISO YYYY-MM-DD
    val lessonNumber: Int,
    val startTime: String,
    val endTime: String,
    val subjectName: String,
    val room: String
)

@Entity(tableName = "day_override_meta")
data class DayOverrideMetaEntity(
    @PrimaryKey val date: String, // ISO YYYY-MM-DD
    val isIncomplete: Boolean,
    val rawPreview: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "override_undos")
data class OverrideUndoEntity(
    @PrimaryKey val undoId: String,
    val targetDate: String,
    val payloadJson: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "homework_entries",
    indices = [Index(value = ["date"])]
)
data class HomeworkEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String, // ISO YYYY-MM-DD
    val scheduleSlotId: Long?, // null when added via "+" or transferred without static slot
    val subjectName: String,
    val text: String,
    val photoPathsSerialized: String = "",
    val isDone: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun photoPaths(): List<String> =
        if (photoPathsSerialized.isBlank()) emptyList()
        else photoPathsSerialized.split('\n').filter { it.isNotBlank() }

    companion object {
        fun serializePhotos(paths: List<String>): String =
            paths.filter { it.isNotBlank() }.joinToString("\n")
    }
}
