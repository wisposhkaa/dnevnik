package ru.school93.diary.notifications

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

object NotificationSettingsPrefs {
    private const val PREFS = "selfmax_monitor_prefs"
    private const val KEY_PACKAGE = "monitored_package"
    private const val KEY_APP_LABEL = "monitored_app_label"
    private const val KEY_LAST_SIG = "last_sig"
    private const val KEY_LAST_SIG_TIME = "last_sig_time"
    private const val KEY_LAST_STATUS = "last_status"
    private const val KEY_LISTENER_FEATURE = "listener_feature_enabled"

    fun isListenerFeatureEnabled(context: Context): Boolean {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (sp.contains(KEY_LISTENER_FEATURE)) {
            return sp.getBoolean(KEY_LISTENER_FEATURE, false)
        }
        return !getMonitoredPackage(context).isNullOrBlank() || isNotificationListenerEnabled(context)
    }

    fun setListenerFeatureEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_LISTENER_FEATURE, enabled)
            .apply()
    }

    fun getMonitoredPackage(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PACKAGE, null)
            ?.takeIf { it.isNotBlank() }

    fun getMonitoredAppLabel(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_APP_LABEL, null)
            ?.takeIf { it.isNotBlank() }

    fun setMonitoredApp(context: Context, packageName: String?, label: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PACKAGE, packageName)
            .putString(KEY_APP_LABEL, label)
            .apply()
    }

    fun isDuplicateRecently(context: Context, signature: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lastSig = prefs.getString(KEY_LAST_SIG, null)
        val lastTime = prefs.getLong(KEY_LAST_SIG_TIME, 0L)
        return lastSig == signature && (nowMs - lastTime) < 120_000L
    }

    fun recordSignature(context: Context, signature: String, nowMs: Long = System.currentTimeMillis()) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_LAST_SIG, signature)
            .putLong(KEY_LAST_SIG_TIME, nowMs)
            .apply()
    }

    fun getLastStatus(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LAST_STATUS, null)

    fun setLastStatus(context: Context, status: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_LAST_STATUS, status)
            .apply()
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        val flat = ComponentName(context, SelfMaxNotificationListener::class.java).flattenToString()
        return enabled.split(':').any { it.equals(flat, ignoreCase = true) }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean = runCatching {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(context.packageName)
    }.getOrDefault(true)

    fun isXiaomiOrPocoDevice(): Boolean = listOf(
        Build.MANUFACTURER,
        Build.BRAND,
        Build.MODEL
    ).any {
        it.contains("xiaomi", ignoreCase = true) ||
            it.contains("redmi", ignoreCase = true) ||
            it.contains("poco", ignoreCase = true)
    }

    fun openBatteryOptimizationSettings(context: Context) {
        val direct = runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:${context.packageName}")
                )
            )
        }.isSuccess
        if (direct) return

        val general = runCatching {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }.isSuccess
        if (!general) openAppDetailsSettings(context)
    }

    fun openXiaomiAutostartSettings(context: Context) {
        val candidates = listOf(
            Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT),
            Intent().setComponent(
                ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
            )
        )
        for (intent in candidates) {
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
        openAppDetailsSettings(context)
    }

    fun openAppDetailsSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                )
            )
        }
    }
}
