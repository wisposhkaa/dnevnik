package ru.school93.diary.notifications

import android.content.ComponentName
import android.content.Context
import android.provider.Settings

object NotificationSettingsPrefs {
    private const val PREFS = "selfmax_monitor_prefs"
    private const val KEY_PACKAGE = "monitored_package"
    private const val KEY_APP_LABEL = "monitored_app_label"
    private const val KEY_LAST_SIG = "last_sig"
    private const val KEY_LAST_SIG_TIME = "last_sig_time"
    private const val KEY_LAST_STATUS = "last_status"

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
}
