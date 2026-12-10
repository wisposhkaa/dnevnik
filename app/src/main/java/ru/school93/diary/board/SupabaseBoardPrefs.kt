package ru.school93.diary.board

import android.content.Context
import org.json.JSONObject

data class MyBoardProfile(
    val grade: Int = 9,
    val classLetter: String = "А",
    val firstName: String = "",
    val lastName: String = "",
    val sharingEnabled: Boolean = false
) {
    fun isComplete(): Boolean =
        grade in 1..11 &&
            classLetter.trim().length in 1..2 &&
            firstName.trim().isNotEmpty() &&
            lastName.trim().isNotEmpty()
}

data class StoredAuthSession(
    val userId: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSec: Long
)

object SupabaseBoardPrefs {
    private const val PREFS = "dnevnik_board_prefs"
    private const val KEY_GRADE = "profile_grade"
    private const val KEY_LETTER = "profile_letter"
    private const val KEY_FIRST_NAME = "profile_first_name"
    private const val KEY_LAST_NAME = "profile_last_name"
    private const val KEY_SHARING = "sharing_enabled"

    private const val KEY_AUTH_UID = "auth_uid"
    private const val KEY_ACCESS_TOKEN = "auth_access"
    private const val KEY_REFRESH_TOKEN = "auth_refresh"
    private const val KEY_EXPIRES_AT = "auth_expires_at"

    private const val KEY_UPLOADED_PHOTOS = "uploaded_photos_json"
    private const val KEY_LAST_SYNC_MS = "last_sync_ms"
    private const val KEY_LAST_SYNC_ERROR = "last_sync_error"

    fun getProfile(context: Context): MyBoardProfile {
        val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return MyBoardProfile(
            grade = sp.getInt(KEY_GRADE, 9).coerceIn(1, 11),
            classLetter = sp.getString(KEY_LETTER, "А").orEmpty().ifBlank { "А" },
            firstName = sp.getString(KEY_FIRST_NAME, "").orEmpty(),
            lastName = sp.getString(KEY_LAST_NAME, "").orEmpty(),
            sharingEnabled = sp.getBoolean(KEY_SHARING, false)
        )
    }

    fun saveProfile(context: Context, profile: MyBoardProfile) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_GRADE, profile.grade.coerceIn(1, 11))
            .putString(KEY_LETTER, profile.classLetter.trim().uppercase().take(2))
            .putString(KEY_FIRST_NAME, profile.firstName.trim().take(40))
            .putString(KEY_LAST_NAME, profile.lastName.trim().take(40))
            .putBoolean(KEY_SHARING, profile.sharingEnabled)
            .apply()
    }

    fun isSharingEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_SHARING, false)

    fun getSession(context: Context): StoredAuthSession? {
        val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val uid = sp.getString(KEY_AUTH_UID, null)?.takeIf { it.isNotBlank() } ?: return null
        val access = sp.getString(KEY_ACCESS_TOKEN, null)?.takeIf { it.isNotBlank() } ?: return null
        val refresh = sp.getString(KEY_REFRESH_TOKEN, null).orEmpty()
        val exp = sp.getLong(KEY_EXPIRES_AT, 0L)
        return StoredAuthSession(uid, access, refresh, exp)
    }

    fun saveSession(context: Context, session: StoredAuthSession) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_AUTH_UID, session.userId)
            .putString(KEY_ACCESS_TOKEN, session.accessToken)
            .putString(KEY_REFRESH_TOKEN, session.refreshToken)
            .putLong(KEY_EXPIRES_AT, session.expiresAtEpochSec)
            .apply()
    }

    fun clearSession(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_AUTH_UID)
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_EXPIRES_AT)
            .apply()
    }

    data class UploadedPhotoMeta(
        val storageKey: String,
        val uploadedAtMs: Long
    )

    fun getUploadedPhotos(context: Context): Map<String, UploadedPhotoMeta> {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_UPLOADED_PHOTOS, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val out = mutableMapOf<String, UploadedPhotoMeta>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val localPath = keys.next()
                val item = obj.optJSONObject(localPath) ?: continue
                val key = item.optString("key")
                val ts = item.optLong("ts", 0L)
                if (key.isNotBlank()) out[localPath] = UploadedPhotoMeta(key, ts)
            }
            out
        }.getOrDefault(emptyMap())
    }

    fun saveUploadedPhotos(context: Context, map: Map<String, UploadedPhotoMeta>) {
        val root = JSONObject()
        map.forEach { (localPath, meta) ->
            root.put(
                localPath,
                JSONObject().apply {
                    put("key", meta.storageKey)
                    put("ts", meta.uploadedAtMs)
                }
            )
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_UPLOADED_PHOTOS, root.toString())
            .apply()
    }

    fun setSyncStatus(context: Context, syncMs: Long?, error: String?) {
        val ed = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (syncMs != null) ed.putLong(KEY_LAST_SYNC_MS, syncMs)
        if (error.isNullOrBlank()) ed.remove(KEY_LAST_SYNC_ERROR) else ed.putString(KEY_LAST_SYNC_ERROR, error)
        ed.apply()
    }

    fun getLastSyncMs(context: Context): Long =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_SYNC_MS, 0L)

    fun getLastSyncError(context: Context): String? =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LAST_SYNC_ERROR, null)
}
