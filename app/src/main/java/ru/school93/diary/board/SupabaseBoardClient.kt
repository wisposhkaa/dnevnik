package ru.school93.diary.board

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ru.school93.diary.BuildConfig
import ru.school93.diary.data.BellSchedulePrefs
import ru.school93.diary.data.DayOverrideMetaEntity
import ru.school93.diary.data.DayOverrideSlotEntity
import ru.school93.diary.data.ScheduleSlotEntity
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

data class SharedBoardProfile(
    val id: String,
    val grade: Int,
    val classLetter: String,
    val firstName: String,
    val lastName: String,
    val isSharing: Boolean,
    val updatedAt: String
) {
    val fullName: String get() = "$lastName $firstName".trim()
    val classLabel: String get() = "$grade$classLetter"
}

data class SharedHomeworkItem(
    val date: String,
    val lessonNumber: Int?,
    val subjectName: String,
    val text: String,
    val isDone: Boolean,
    val isCustom: Boolean,
    val photoKeys: List<String>
)

data class SharedBoardSnapshot(
    val ownerId: String,
    val updatedAt: String,
    val bellSchedule: Map<Int, Map<Int, Pair<String, String>>>,
    val baseSchedule: List<ScheduleSlotEntity>,
    val dayOverrides: List<DayOverrideSlotEntity>,
    val overrideMeta: List<DayOverrideMetaEntity>,
    val homework: List<SharedHomeworkItem>
)

object SupabaseBoardClient {
    private val baseUrl: String get() = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val apiKey: String get() = BuildConfig.SUPABASE_KEY.trim()
    private val sessionMutex = Mutex()

    suspend fun ensureSession(context: Context): Result<StoredAuthSession> =
        sessionMutex.withLock {
            withContext(Dispatchers.IO) {
                runCatching {
                    val nowSec = System.currentTimeMillis() / 1000L
                    val existing = SupabaseBoardPrefs.getSession(context)
                    if (existing != null && existing.expiresAtEpochSec > nowSec + 60L) {
                        return@runCatching existing
                    }
                    if (existing != null && existing.refreshToken.isNotBlank()) {
                        val refreshed = refreshSession(existing.refreshToken)
                        if (refreshed != null) {
                            SupabaseBoardPrefs.saveSession(context, refreshed)
                            return@runCatching refreshed
                        }
                    }
                    val created = signUpAnonymous()
                    SupabaseBoardPrefs.saveSession(context, created)
                    created
                }
            }
        }

    private fun parseSessionResponse(json: JSONObject): StoredAuthSession {
        val access = json.getString("access_token")
        val refresh = json.optString("refresh_token", "")
        val expiresIn = json.optLong("expires_in", 3600L)
        val userObj = json.getJSONObject("user")
        val uid = userObj.getString("id")
        val exp = (System.currentTimeMillis() / 1000L) + expiresIn
        return StoredAuthSession(uid, access, refresh, exp)
    }

    private fun refreshSession(refreshToken: String): StoredAuthSession? = runCatching {
        val body = JSONObject().put("refresh_token", refreshToken).toString()
        val resp = requestText(
            method = "POST",
            url = "$baseUrl/auth/v1/token?grant_type=refresh_token",
            token = null,
            body = body.toByteArray(Charsets.UTF_8),
            contentType = "application/json"
        )
        if (resp.code !in 200..299) return@runCatching null
        parseSessionResponse(JSONObject(resp.body))
    }.getOrNull()

    private fun signUpAnonymous(): StoredAuthSession {
        val resp = requestText(
            method = "POST",
            url = "$baseUrl/auth/v1/signup",
            token = null,
            body = "{}".toByteArray(Charsets.UTF_8),
            contentType = "application/json"
        )
        if (resp.code !in 200..299) {
            val errJson = runCatching { JSONObject(resp.body) }.getOrNull()
            val code = errJson?.optString("error_code") ?: errJson?.optString("msg") ?: resp.body.take(120)
            if (code.contains("anonymous_provider_disabled", ignoreCase = true)) {
                error("Включи Anonymous Sign-Ins в настройках Supabase Auth")
            }
            error("Auth HTTP ${resp.code}: $code")
        }
        return parseSessionResponse(JSONObject(resp.body))
    }

    suspend fun upsertProfile(context: Context, profile: MyBoardProfile): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val session = ensureSession(context).getOrThrow()
                val payload = JSONObject().apply {
                    put("id", session.userId)
                    put("grade", profile.grade.coerceIn(1, 11))
                    put("class_letter", profile.classLetter.trim().uppercase().take(2))
                    put("first_name", profile.firstName.trim().take(40))
                    put("last_name", profile.lastName.trim().take(40))
                    put("is_sharing", profile.sharingEnabled)
                }
                val resp = requestWithAutoRetry(
                    context = context,
                    method = "POST",
                    url = "$baseUrl/rest/v1/board_profiles?on_conflict=id",
                    body = payload.toString().toByteArray(Charsets.UTF_8),
                    contentType = "application/json",
                    extraHeaders = mapOf("Prefer" to "resolution=merge-duplicates,return=minimal")
                )
                if (resp.code !in 200..299) {
                    error("Profile HTTP ${resp.code}: ${resp.body.take(140)}")
                }
                session.userId
            }
        }

    suspend fun upsertSnapshot(
        context: Context,
        ownerId: String,
        bellSchedule: JSONObject,
        baseSchedule: JSONArray,
        dayOverrides: JSONArray,
        overrideMeta: JSONArray,
        homework: JSONArray
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("owner_id", ownerId)
                put("bell_schedule", bellSchedule)
                put("base_schedule", baseSchedule)
                put("day_overrides", dayOverrides)
                put("override_meta", overrideMeta)
                put("homework", homework)
            }
            val resp = requestWithAutoRetry(
                context = context,
                method = "POST",
                url = "$baseUrl/rest/v1/board_snapshots?on_conflict=owner_id",
                body = payload.toString().toByteArray(Charsets.UTF_8),
                contentType = "application/json",
                extraHeaders = mapOf("Prefer" to "resolution=merge-duplicates,return=minimal")
            )
            if (resp.code !in 200..299) {
                error("Snapshot HTTP ${resp.code}: ${resp.body.take(160)}")
            }
        }
    }

    suspend fun deleteOwnSnapshot(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val session = ensureSession(context).getOrThrow()
            val resp = requestWithAutoRetry(
                context = context,
                method = "DELETE",
                url = "$baseUrl/rest/v1/board_snapshots?owner_id=eq.${enc(session.userId)}",
                body = null,
                contentType = null
            )
            if (resp.code !in 200..299 && resp.code != 404) {
                error("Delete snapshot HTTP ${resp.code}")
            }
        }
    }

    suspend fun fetchSharingProfiles(context: Context): Result<List<SharedBoardProfile>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resp = requestWithAutoRetry(
                    context = context,
                    method = "GET",
                    url = "$baseUrl/rest/v1/board_profiles?is_sharing=eq.true&select=id,grade,class_letter,first_name,last_name,is_sharing,updated_at&order=grade.asc,class_letter.asc,last_name.asc,first_name.asc",
                    body = null,
                    contentType = null
                )
                if (resp.code !in 200..299) {
                    error("List HTTP ${resp.code}: ${resp.body.take(140)}")
                }
                val arr = JSONArray(resp.body)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        add(
                            SharedBoardProfile(
                                id = o.getString("id"),
                                grade = o.getInt("grade"),
                                classLetter = o.getString("class_letter"),
                                firstName = o.getString("first_name"),
                                lastName = o.getString("last_name"),
                                isSharing = o.optBoolean("is_sharing", true),
                                updatedAt = o.optString("updated_at", "")
                            )
                        )
                    }
                }
            }
        }

    suspend fun fetchSnapshot(context: Context, ownerId: String): Result<SharedBoardSnapshot?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resp = requestWithAutoRetry(
                    context = context,
                    method = "GET",
                    url = "$baseUrl/rest/v1/board_snapshots?owner_id=eq.${enc(ownerId)}&select=owner_id,updated_at,bell_schedule,base_schedule,day_overrides,override_meta,homework",
                    body = null,
                    contentType = null
                )
                if (resp.code !in 200..299) {
                    error("Fetch snapshot HTTP ${resp.code}: ${resp.body.take(140)}")
                }
                val arr = JSONArray(resp.body)
                if (arr.length() == 0) return@runCatching null
                val row = arr.getJSONObject(0)

                val bells = row.optJSONObject("bell_schedule")
                    ?.let { BellSchedulePrefs.fromJsonObject(it) }
                    ?: emptyMap()

                val baseArr = row.optJSONArray("base_schedule") ?: JSONArray()
                val baseSlots = buildList {
                    for (i in 0 until baseArr.length()) {
                        val s = baseArr.getJSONObject(i)
                        add(
                            ScheduleSlotEntity(
                                id = -(i + 1L),
                                dayOfWeek = s.getInt("dayOfWeek"),
                                lessonNumber = s.getInt("lessonNumber"),
                                startTime = s.getString("startTime"),
                                endTime = s.getString("endTime"),
                                subjectName = s.getString("subjectName"),
                                room = s.optString("room", "—")
                            )
                        )
                    }
                }

                val ovArr = row.optJSONArray("day_overrides") ?: JSONArray()
                val ovSlots = buildList {
                    for (i in 0 until ovArr.length()) {
                        val o = ovArr.getJSONObject(i)
                        add(
                            DayOverrideSlotEntity(
                                id = -(i + 1L),
                                date = o.getString("date"),
                                lessonNumber = o.getInt("lessonNumber"),
                                startTime = o.getString("startTime"),
                                endTime = o.getString("endTime"),
                                subjectName = o.getString("subjectName"),
                                room = o.optString("room", "—")
                            )
                        )
                    }
                }

                val metaArr = row.optJSONArray("override_meta") ?: JSONArray()
                val metas = buildList {
                    for (i in 0 until metaArr.length()) {
                        val m = metaArr.getJSONObject(i)
                        add(
                            DayOverrideMetaEntity(
                                date = m.getString("date"),
                                isIncomplete = m.optBoolean("isIncomplete", false)
                            )
                        )
                    }
                }

                val hwArr = row.optJSONArray("homework") ?: JSONArray()
                val hws = buildList {
                    for (i in 0 until hwArr.length()) {
                        val h = hwArr.getJSONObject(i)
                        val keysArr = h.optJSONArray("photoKeys") ?: JSONArray()
                        val keys = buildList {
                            for (j in 0 until keysArr.length()) {
                                val k = keysArr.optString(j)
                                if (k.isNotBlank()) add(k)
                            }
                        }
                        val lessonNum = if (h.has("lessonNumber") && !h.isNull("lessonNumber")) {
                            h.getInt("lessonNumber")
                        } else null
                        add(
                            SharedHomeworkItem(
                                date = h.getString("date"),
                                lessonNumber = lessonNum,
                                subjectName = h.getString("subjectName"),
                                text = h.optString("text", ""),
                                isDone = h.optBoolean("isDone", false),
                                isCustom = h.optBoolean("isCustom", false),
                                photoKeys = keys
                            )
                        )
                    }
                }

                SharedBoardSnapshot(
                    ownerId = row.getString("owner_id"),
                    updatedAt = row.optString("updated_at", ""),
                    bellSchedule = bells,
                    baseSchedule = baseSlots,
                    dayOverrides = ovSlots,
                    overrideMeta = metas,
                    homework = hws
                )
            }
        }

    suspend fun uploadPhotoFile(context: Context, userId: String, localFile: File): String? =
        withContext(Dispatchers.IO) {
            if (!localFile.exists() || !localFile.isFile) return@withContext null
            val bytes = compressPhotoForCloud(localFile) ?: return@withContext null
            val hash = sha1Hex(localFile.absolutePath).take(24)
            val objectKey = "$userId/hw_$hash.jpg"
            val resp = requestWithAutoRetry(
                context = context,
                method = "POST",
                url = "$baseUrl/storage/v1/object/homework-photos/$objectKey",
                body = bytes,
                contentType = "image/jpeg",
                extraHeaders = mapOf("x-upsert" to "true")
            )
            if (resp.code in 200..299) objectKey else null
        }

    suspend fun deletePhotoObject(context: Context, objectKey: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                requestWithAutoRetry(
                    context = context,
                    method = "DELETE",
                    url = "$baseUrl/storage/v1/object/homework-photos/$objectKey",
                    body = null,
                    contentType = null
                )
            }
        }
    }

    suspend fun downloadPhotoToCache(context: Context, objectKey: String): File? =
        withContext(Dispatchers.IO) {
            val cacheDir = File(context.cacheDir, "board_photo_cache").apply { if (!exists()) mkdirs() }
            val outFile = File(cacheDir, "${sha1Hex(objectKey)}.jpg")
            if (outFile.exists() && outFile.length() > 0L) return@withContext outFile

            val session = ensureSession(context).getOrNull() ?: return@withContext null
            val encodedPath = objectKey.split('/').joinToString("/") { enc(it).replace("+", "%20") }
            val resp = requestBytes(
                method = "GET",
                url = "$baseUrl/storage/v1/object/authenticated/homework-photos/$encodedPath",
                token = session.accessToken,
                body = null,
                contentType = null
            )
            if (resp.code !in 200..299 || resp.bytes.isEmpty()) return@withContext null
            outFile.writeBytes(resp.bytes)
            outFile
        }

    private fun compressPhotoForCloud(file: File): ByteArray? = runCatching {
        val decoded = BitmapFactory.decodeFile(file.absolutePath) ?: return@runCatching file.readBytes().takeIf { it.size <= 950_000 }
        val maxDim = 1280
        val maxSide = maxOf(decoded.width, decoded.height)
        val scaled = if (maxSide > maxDim) {
            val ratio = maxDim.toFloat() / maxSide
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * ratio).toInt().coerceAtLeast(1),
                (decoded.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else decoded

        val baos = ByteArrayOutputStream()
        var quality = 78
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        while (baos.size() > 850_000 && quality > 45) {
            baos.reset()
            quality -= 12
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        }
        if (scaled !== decoded) scaled.recycle()
        decoded.recycle()
        baos.toByteArray()
    }.getOrNull()

    private suspend fun requestWithAutoRetry(
        context: Context,
        method: String,
        url: String,
        body: ByteArray?,
        contentType: String?,
        extraHeaders: Map<String, String> = emptyMap()
    ): TextResponse {
        val session = ensureSession(context).getOrThrow()
        val first = requestText(method, url, session.accessToken, body, contentType, extraHeaders)
        if (first.code == 401) {
            SupabaseBoardPrefs.clearSession(context)
            val fresh = ensureSession(context).getOrThrow()
            return requestText(method, url, fresh.accessToken, body, contentType, extraHeaders)
        }
        return first
    }

    private data class TextResponse(val code: Int, val body: String)
    private data class BytesResponse(val code: Int, val bytes: ByteArray)

    private fun requestText(
        method: String,
        url: String,
        token: String?,
        body: ByteArray?,
        contentType: String?,
        extraHeaders: Map<String, String> = emptyMap()
    ): TextResponse {
        val res = requestBytes(method, url, token, body, contentType, extraHeaders)
        return TextResponse(res.code, String(res.bytes, Charsets.UTF_8))
    }

    private fun requestBytes(
        method: String,
        url: String,
        token: String?,
        body: ByteArray?,
        contentType: String?,
        extraHeaders: Map<String, String> = emptyMap()
    ): BytesResponse {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("apikey", apiKey)
            if (!token.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
            if (!contentType.isNullOrBlank()) {
                setRequestProperty("Content-Type", contentType)
            }
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) {
                doOutput = true
                outputStream.use { it.write(body) }
            }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
        return BytesResponse(code, bytes)
    }

    private fun sha1Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")
}
