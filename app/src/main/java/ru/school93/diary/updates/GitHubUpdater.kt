package ru.school93.diary.updates

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ru.school93.diary.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class AvailableUpdate(
    val tagName: String,
    val versionName: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val htmlUrl: String
)

enum class InstallLaunchResult {
    LAUNCHED,
    NEEDS_PERMISSION
}

object GitHubUpdater {
    private const val PREFS = "dnevnik_updates"
    private const val KEY_REPO = "github_repo"
    private const val KEY_LAST_CHECK = "last_check_ms"

    fun getConfiguredRepo(context: Context): String {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_REPO, null)
            ?.trim()
        if (!saved.isNullOrEmpty()) return saved
        return BuildConfig.GITHUB_REPO.trim()
    }

    fun setConfiguredRepo(context: Context, repo: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_REPO, repo.trim().removePrefix("https://github.com/").trim('/'))
            .apply()
    }

    fun shouldAutoCheck(context: Context): Boolean {
        if (getConfiguredRepo(context).isBlank()) return false
        val last = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST_CHECK, 0L)
        return (System.currentTimeMillis() - last) > 6L * 60 * 60 * 1000
    }

    suspend fun checkForUpdate(context: Context, markChecked: Boolean = true): AvailableUpdate? =
        withContext(Dispatchers.IO) {
            val repo = getConfiguredRepo(context)
            if (repo.isBlank() || !repo.contains('/')) return@withContext null

            if (markChecked) {
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
                    .apply()
            }

            runCatching {
                val url = URL("https://api.github.com/repos/$repo/releases/latest")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8_000
                    readTimeout = 8_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "dnevnik-android/${BuildConfig.VERSION_NAME}")
                }
                if (conn.responseCode != 200) return@runCatching null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val tag = json.optString("tag_name", "")
                val remoteVersion = tag.trim().removePrefix("v").removePrefix("V")
                if (!isRemoteNewer(remoteVersion, BuildConfig.VERSION_NAME)) return@runCatching null

                val assets = json.optJSONArray("assets") ?: return@runCatching null
                var apkUrl: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name", "").lowercase()
                    if (name == "dnevnik.apk" || (apkUrl == null && name.endsWith(".apk"))) {
                        apkUrl = asset.optString("browser_download_url")
                        if (name == "dnevnik.apk") break
                    }
                }
                if (apkUrl.isNullOrBlank()) return@runCatching null

                AvailableUpdate(
                    tagName = tag,
                    versionName = remoteVersion,
                    releaseNotes = json.optString("body", "").take(600),
                    apkDownloadUrl = apkUrl,
                    htmlUrl = json.optString("html_url", "https://github.com/$repo/releases/latest")
                )
            }.getOrNull()
        }

    suspend fun downloadApk(
        context: Context,
        downloadUrl: String,
        onProgress: (Float) -> Unit
    ): File? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { if (!exists()) mkdirs() }
        val outFile = File(dir, "dnevnik.apk")
        runCatching {
            val conn = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "dnevnik-android/${BuildConfig.VERSION_NAME}")
            }
            if (conn.responseCode !in 200..299) return@runCatching null
            val total = conn.contentLengthLong
            var copied = 0L
            conn.inputStream.use { input ->
                FileOutputStream(outFile).use { output ->
                    val buf = ByteArray(16_384)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        copied += n
                        if (total > 0) {
                            onProgress((copied.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            outFile
        }.getOrNull()
    }

    fun launchApkInstall(context: Context, apkFile: File): InstallLaunchResult {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(permIntent)
            return InstallLaunchResult.NEEDS_PERMISSION
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(installIntent)
        return InstallLaunchResult.LAUNCHED
    }

    internal fun isRemoteNewer(remote: String, local: String): Boolean {
        val rParts = parseVersionParts(remote)
        val lParts = parseVersionParts(local)
        val maxLen = maxOf(rParts.size, lParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val l = lParts.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }

    private fun parseVersionParts(v: String): List<Int> =
        v.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .split('.')
            .map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
}
