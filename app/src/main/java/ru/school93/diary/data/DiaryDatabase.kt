package ru.school93.diary.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SubjectEntity::class,
        ScheduleSlotEntity::class,
        DayOverrideSlotEntity::class,
        DayOverrideMetaEntity::class,
        OverrideUndoEntity::class,
        HomeworkEntryEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class DiaryDatabase : RoomDatabase() {
    abstract fun diaryDao(): DiaryDao

    suspend fun ensureSeeded() {
        val dao = diaryDao()
        dao.insertSubjects(
            ScheduleSeed.builtInSubjects.map { SubjectEntity(name = it, isBuiltIn = true) }
        )
        if (dao.countScheduleSlots() == 0) {
            dao.insertScheduleSlots(ScheduleSeed.initialScheduleSlots)
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: DiaryDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `day_override_slots` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `date` TEXT NOT NULL,
                        `lessonNumber` INTEGER NOT NULL,
                        `startTime` TEXT NOT NULL,
                        `endTime` TEXT NOT NULL,
                        `subjectName` TEXT NOT NULL,
                        `room` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_day_override_slots_date` ON `day_override_slots` (`date`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `day_override_meta` (
                        `date` TEXT NOT NULL PRIMARY KEY,
                        `isIncomplete` INTEGER NOT NULL,
                        `rawPreview` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `override_undos` (
                        `undoId` TEXT NOT NULL PRIMARY KEY,
                        `targetDate` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                fixTuesdayBellTimes(db)
            }
        }

        private fun fixTuesdayBellTimes(db: SupportSQLiteDatabase) {
            ScheduleSeed.tuesdayBellSchedule.forEach { (num, tuePair) ->
                val regPair = ScheduleSeed.regularBellSchedule[num] ?: return@forEach
                db.execSQL(
                    "UPDATE schedule_slots SET startTime = ?, endTime = ? WHERE dayOfWeek = 2 AND lessonNumber = ? AND startTime = ? AND endTime = ?",
                    arrayOf<Any>(tuePair.first, tuePair.second, num, regPair.first, regPair.second)
                )
                db.execSQL(
                    "UPDATE day_override_slots SET startTime = ?, endTime = ? WHERE strftime('%w', date) = '2' AND lessonNumber = ? AND startTime = ? AND endTime = ?",
                    arrayOf<Any>(tuePair.first, tuePair.second, num, regPair.first, regPair.second)
                )
            }
        }

        fun getInstance(context: Context): DiaryDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DiaryDatabase::class.java,
                    "diary_9a.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
