package ru.school93.diary.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlin.random.Random

object WifiSyncPrefs {
    private const val PREFS = "dnevnik_wifi_sync"
    private const val KEY_ENABLED = "sync_enabled"
    private const val KEY_BG_ENABLED = "sync_bg_enabled"
    private const val KEY_PIN = "sync_pin"
    private const val KEY_LAST_PC_IP = "last_pc_ip"

    private val excludedInterfacePrefixes = listOf(
        "tun", "tap", "ppp", "wg", "vpn", "rmnet", "ccmni", "lo", "dummy", "veth", "docker", "tailscale", "utun"
    )

    fun isSyncEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun setSyncEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }

    fun isBackgroundSyncEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_BG_ENABLED, false)

    fun setBackgroundSyncEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_BG_ENABLED, enabled)
            .apply()
    }

    fun getLastPcIp(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LAST_PC_IP, null)

    fun setLastPcIp(context: Context, ip: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_PC_IP, ip)
            .apply()
    }

    fun getOrCreatePin(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_PIN, null)
        if (!existing.isNullOrBlank()) return existing
        return regeneratePin(context)
    }

    fun regeneratePin(context: Context): String {
        val pin = Random.nextInt(1000, 10000).toString()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PIN, pin)
            .apply()
        return pin
    }

    fun isWifiConnected(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }.getOrDefault(false)

    fun getLocalWifiIpv4Addresses(): List<String> {
        val result = mutableListOf<String>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                val name = iface.name.lowercase()
                if (excludedInterfacePrefixes.any { name.startsWith(it) }) continue
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        val host = addr.hostAddress ?: continue
                        if (!host.startsWith("169.254.")) {
                            if (name.startsWith("wlan") || name.startsWith("ap")) {
                                result.add(0, host)
                            } else {
                                result.add(host)
                            }
                        }
                    }
                }
            }
        }
        return result.distinct()
    }
}
