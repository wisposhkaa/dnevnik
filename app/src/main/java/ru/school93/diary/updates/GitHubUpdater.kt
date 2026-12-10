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

data class UpdateCheckResult(
    val update: AvailableUpdate?,
    val errorMessage: String? = null
)

enum class InstallLaunchResult {
    LAUNCHED,
    NEEDS_PERMISSION
}

object GitHubUpdater {
    private const val PREFS = "dnevnik_updates"
    private const val KEY_LAST_CHECK = "last_check_ms"

    fun getConfiguredRepo(@Suppress("UNUSED_PARAMETER") context: Context): String =
        BuildConfig.GITHUB_REPO.trim()

    fun shouldAutoCheck(context: Context): Boolean =
        getConfiguredRepo(context).isNotBlank()

    suspend fun checkForUpdate(context: Context, markChecked: Boolean = true): AvailableUpdate? =
        checkForUpdateDetailed(context, markChecked).update

    suspend fun checkForUpdateDetailed(
        context: Context,
        markChecked: Boolean = true
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val repo = getConfiguredRepo(context)
        if (repo.isBlank() || !repo.contains('/')) {
            return@withContext UpdateCheckResult(null, "Репозиторий обновлений не задан")
        }

        if (markChecked) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
                .apply()
        }

        // 1. Try official GitHub REST API (gives changelog + exact asset URL)
        val apiAttempt = runCatching {
            val url = URL("https://api.github.com/repos/$repo/releases/latest")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "dnevnik-android/${BuildConfig.VERSION_NAME}")
            }
            try {
                val code = conn.responseCode
                if (code != 200) error("GitHub API HTTP $code")
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val tag = json.optString("tag_name", "").trim()
                if (tag.isEmpty()) error("Пустой tag_name")
                val remoteVersion = tag.removePrefix("v").removePrefix("V")
                if (!isRemoteNewer(remoteVersion, BuildConfig.VERSION_NAME)) {
                    return@runCatching null
                }

                val assets = json.optJSONArray("assets")
                var apkUrl: String? = null
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        val name = asset.optString("name", "").lowercase()
                        if (name == "dnevnik.apk" || (apkUrl == null && name.endsWith(".apk"))) {
                            apkUrl = asset.optString("browser_download_url")
                            if (name == "dnevnik.apk") break
                        }
                    }
                }
                if (apkUrl.isNullOrBlank()) error("В релизе $tag нет файла dnevnik.apk")

                AvailableUpdate(
                    tagName = tag,
                    versionName = remoteVersion,
                    releaseNotes = json.optString("body", "").take(600),
                    apkDownloadUrl = apkUrl,
                    htmlUrl = json.optString("html_url", "https://github.com/$repo/releases/latest")
                )
            } finally {
                conn.disconnect()
            }
        }

        if (apiAttempt.isSuccess) {
            return@withContext UpdateCheckResult(apiAttempt.getOrNull(), null)
        }

        // 2. Fallback via web redirect https://github.com/<repo>/releases/latest -> /releases/tag/<tag>
        // Bypasses api.github.com 60 req/hr unauthenticated rate limit on shared mobile/school IPs
        val webAttempt = runCatching {
            val tag = resolveLatestTagViaWebRedirect(repo)
                ?: error(apiAttempt.exceptionOrNull()?.message ?: "Нет связи с GitHub")
            val remoteVersion = tag.removePrefix("v").removePrefix("V")
            if (!isRemoteNewer(remoteVersion, BuildConfig.VERSION_NAME)) {
                return@runCatching null
            }
            AvailableUpdate(
                tagName = tag,
                versionName = remoteVersion,
                releaseNotes = "",
                apkDownloadUrl = "https://github.com/$repo/releases/download/$tag/dnevnik.apk",
                htmlUrl = "https://github.com/$repo/releases/tag/$tag"
            )
        }

        return@withContext if (webAttempt.isSuccess) {
            UpdateCheckResult(webAttempt.getOrNull(), null)
        } else {
            val msg = webAttempt.exceptionOrNull()?.message
                ?: apiAttempt.exceptionOrNull()?.message
                ?: "Не удалось проверить обновления"
            UpdateCheckResult(null, msg)
        }
    }

    internal fun extractTagFromLocation(location: String): String? {
        val marker = "/releases/tag/"
        val idx = location.indexOf(marker)
        if (idx < 0) return null
        return location.substring(idx + marker.length)
            .substringBefore('?')
            .substringBefore('#')
            .trim()
            .takeIf { it.isNotEmpty() }
    }

    private fun resolveLatestTagViaWebRedirect(repo: String): String? {
        val conn = (URL("https://github.com/$repo/releases/latest").openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            instanceFollowRedirects = false
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", "dnevnik-android/${BuildConfig.VERSION_NAME}")
        }
        return try {
            val code = conn.responseCode
            val loc = conn.getHeaderField("Location").orEmpty()
            if (code in 300..399 && loc.isNotEmpty()) {
                extractTagFromLocation(loc)
            } else {
                extractTagFromLocation(conn.url.toString())
            }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun downloadApk(
        context: Context,
        downloadUrl: String,
        tagName: String = "latest",
        onProgress: (Float) -> Unit
    ): File? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { if (!exists()) mkdirs() }
        val safeTag = tagName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "latest" }
        val outFile = File(dir, "dnevnik_$safeTag.apk")
        if (isValidApkZip(outFile)) {
            withContext(Dispatchers.Main) { onProgress(1f) }
            return@withContext outFile
        }

        val tmpFile = File(dir, "dnevnik_$safeTag.apk.tmp")
        runCatching {
            val conn = openFollowingRedirects(downloadUrl)
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                val total = conn.contentLengthLong
                var copied = 0L
                var lastReportedPct = -1
                conn.inputStream.use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buf = ByteArray(16_384)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            copied += n
                            if (total > 0) {
                                val pct = ((copied * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastReportedPct) {
                                    lastReportedPct = pct
                                    val frac = pct / 100f
                                    withContext(Dispatchers.Main) { onProgress(frac) }
                                }
                            }
                        }
                    }
                }
                if (!isValidApkZip(tmpFile)) {
                    tmpFile.delete()
                    return@runCatching null
                }
                if (outFile.exists()) outFile.delete()
                if (!tmpFile.renameTo(outFile)) {
                    tmpFile.copyTo(outFile, overwrite = true)
                    tmpFile.delete()
                }
                // Remove older cached APKs
                dir.listFiles()?.forEach { f ->
                    if (f != outFile && f.name.endsWith(".apk")) f.delete()
                }
                outFile
            } finally {
                conn.disconnect()
            }
        }.onFailure {
            tmpFile.delete()
        }.getOrNull()
    }

    private fun openFollowingRedirects(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        for (hop in 0..6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 45_000
                setRequestProperty("User-Agent", "dnevnik-android/${BuildConfig.VERSION_NAME}")
                setRequestProperty("Accept", "application/octet-stream, */*")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) error("Пустой redirect при скачивании APK")
                currentUrl = URL(URL(currentUrl), loc).toString()
            } else {
                return conn
            }
        }
        error("Слишком много редиректов при скачивании APK")
    }

    internal fun isValidApkZip(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 100_000L) return false
        return runCatching {
            file.inputStream().use { s ->
                val b0 = s.read()
                val b1 = s.read()
                b0 == 'P'.code && b1 == 'K'.code
            }
        }.getOrDefault(false)
    }

    fun launchApkInstall(context: Context, apkFile: File): InstallLaunchResult {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            runCatching { context.startActivity(permIntent) }
            return InstallLaunchResult.NEEDS_PERMISSION
        }

        val launched = runCatching {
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
        }.isSuccess || runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            @Suppress("DEPRECATION")
            val fallbackIntent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                data = uri
                flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(fallbackIntent)
        }.isSuccess
        return if (launched) InstallLaunchResult.LAUNCHED else InstallLaunchResult.NEEDS_PERMISSION
    }

    fun openReleaseInBrowser(context: Context, htmlUrl: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(htmlUrl)).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
            )
        }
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
