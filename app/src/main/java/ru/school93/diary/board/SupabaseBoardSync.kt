package ru.school93.diary.board

import android.content.Context
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import ru.school93.diary.data.BellSchedulePrefs
import ru.school93.diary.data.DiaryDatabase
import java.io.File
import java.time.LocalDate

object SupabaseBoardSync {
    private const val PHOTO_TTL_MS = 30L * 24L * 60L * 60L * 1000L
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> }
    )
    private var pendingJob: Job? = null
    private val pushMutex = Mutex()
    val isSyncing = MutableStateFlow(false)
    val syncSequence = MutableStateFlow(0L)

    fun scheduleAutoPushIfEnabled(context: Context) {
        val appCtx = context.applicationContext
        if (!SupabaseBoardPrefs.isSharingEnabled(appCtx)) return
        pendingJob?.cancel()
        pendingJob = scope.launch {
            delay(350L)
            pushNow(appCtx)
        }
    }

    suspend fun pushNow(context: Context): Result<Unit> = pushMutex.withLock {
        val appCtx = context.applicationContext
        isSyncing.value = true
        try {
            pushInternal(appCtx)
        } finally {
            isSyncing.value = false
        }
    }

    private suspend fun pushInternal(appCtx: Context): Result<Unit> {
        val profile = SupabaseBoardPrefs.getProfile(appCtx)
        if (!profile.sharingEnabled) {
            SupabaseBoardClient.upsertProfile(appCtx, profile)
            SupabaseBoardClient.deleteOwnSnapshot(appCtx)
            SupabaseBoardPrefs.setSyncStatus(appCtx, System.currentTimeMillis(), null)
            syncSequence.value += 1L
            return Result.success(Unit)
        }
        if (!profile.isComplete()) {
            val err = "Заполни класс, букву, имя и фамилию"
            SupabaseBoardPrefs.setSyncStatus(appCtx, null, err)
            return Result.failure(IllegalStateException(err))
        }

        val uid = SupabaseBoardClient.upsertProfile(appCtx, profile)
            .onFailure { SupabaseBoardPrefs.setSyncStatus(appCtx, null, it.message) }
            .getOrElse { return Result.failure(it) }

        val db = DiaryDatabase.getInstance(appCtx)
        db.ensureSeeded()
        val dao = db.diaryDao()

        val today = LocalDate.now()
        val ovFrom = today.minusDays(14).toString()
        val ovTo = today.plusDays(90).toString()
        val hwFrom = today.minusDays(14).toString()
        val hwTo = today.plusDays(90).toString()

        val slots = dao.getAllScheduleSlotsSync()
        val slotLessonById = slots.associateBy { it.id }

        val ovSlots = dao.getAllOverridesSync().filter { it.date in ovFrom..ovTo }
        val ovMetas = dao.getAllOverrideMetaSync().filter { it.date in ovFrom..ovTo }
        val homework = dao.getHomeworkInRangeSync(hwFrom, hwTo)
            .filter { it.text.isNotBlank() || it.photoPaths().isNotEmpty() || it.scheduleSlotId == null }

        // Sync photos (compress + upload new, delete old > 30d or removed)
        val nowMs = System.currentTimeMillis()
        val oldMap = SupabaseBoardPrefs.getUploadedPhotos(appCtx).toMutableMap()
        val activeLocalPaths = homework.flatMap { it.photoPaths() }.toSet()

        val toRemove = oldMap.filter { (localPath, meta) ->
            localPath !in activeLocalPaths || (nowMs - meta.uploadedAtMs > PHOTO_TTL_MS)
        }.keys.toList()
        for (stalePath in toRemove) {
            oldMap.remove(stalePath)?.let { meta ->
                SupabaseBoardClient.deletePhotoObject(appCtx, meta.storageKey)
            }
        }

        for (localPath in activeLocalPaths) {
            if (localPath !in oldMap) {
                val file = File(localPath)
                val uploadedKey = SupabaseBoardClient.uploadPhotoFile(appCtx, uid, file)
                if (uploadedKey != null) {
                    oldMap[localPath] = SupabaseBoardPrefs.UploadedPhotoMeta(uploadedKey, nowMs)
                }
            }
        }
        SupabaseBoardPrefs.saveUploadedPhotos(appCtx, oldMap)

        val bellsJson = BellSchedulePrefs.toJsonObject(BellSchedulePrefs.getAllBells(appCtx))

        val baseArr = JSONArray().apply {
            slots.forEach { s ->
                put(
                    JSONObject().apply {
                        put("dayOfWeek", s.dayOfWeek)
                        put("lessonNumber", s.lessonNumber)
                        put("startTime", s.startTime)
                        put("endTime", s.endTime)
                        put("subjectName", s.subjectName)
                        put("room", s.room)
                    }
                )
            }
        }

        val ovArr = JSONArray().apply {
            ovSlots.forEach { o ->
                put(
                    JSONObject().apply {
                        put("date", o.date)
                        put("lessonNumber", o.lessonNumber)
                        put("startTime", o.startTime)
                        put("endTime", o.endTime)
                        put("subjectName", o.subjectName)
                        put("room", o.room)
                    }
                )
            }
        }

        val metaArr = JSONArray().apply {
            ovMetas.forEach { m ->
                put(
                    JSONObject().apply {
                        put("date", m.date)
                        put("isIncomplete", m.isIncomplete)
                    }
                )
            }
        }

        val hwArr = JSONArray().apply {
            homework.forEach { h ->
                val keysArr = JSONArray()
                h.photoPaths().forEach { localPath ->
                    oldMap[localPath]?.storageKey?.let { keysArr.put(it) }
                }
                val lessonNum = h.scheduleSlotId?.let { slotLessonById[it]?.lessonNumber }
                put(
                    JSONObject().apply {
                        put("date", h.date)
                        put("lessonNumber", lessonNum ?: JSONObject.NULL)
                        put("subjectName", h.subjectName)
                        put("text", h.text)
                        put("isDone", h.isDone)
                        put("isCustom", h.scheduleSlotId == null)
                        put("photoKeys", keysArr)
                    }
                )
            }
        }

        return SupabaseBoardClient.upsertSnapshot(
            context = appCtx,
            ownerId = uid,
            bellSchedule = bellsJson,
            baseSchedule = baseArr,
            dayOverrides = ovArr,
            overrideMeta = metaArr,
            homework = hwArr
        ).onSuccess {
            SupabaseBoardPrefs.setSyncStatus(appCtx, System.currentTimeMillis(), null)
            syncSequence.value += 1L
        }.onFailure {
            SupabaseBoardPrefs.setSyncStatus(appCtx, null, it.message)
        }
    }
}
