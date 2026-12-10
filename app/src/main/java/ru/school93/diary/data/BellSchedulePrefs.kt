package ru.school93.diary.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.time.LocalTime
import java.time.format.DateTimeFormatter

object BellSchedulePrefs {
    private const val PREFS = "dnevnik_bell_schedule"
    private const val KEY_BELLS_JSON = "bells_v1"
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    @Volatile
    private var cachedCustom: Map<Int, Map<Int, Pair<String, String>>>? = null

    val version = MutableStateFlow(0)

    fun init(context: Context) {
        ensureLoaded(context)
        ScheduleSeed.customTimeLookup = { lessonNumber, dayOfWeek ->
            getTimeFor(context, lessonNumber, dayOfWeek)
        }
    }

    private fun ensureLoaded(context: Context): Map<Int, Map<Int, Pair<String, String>>> {
        cachedCustom?.let { return it }
        synchronized(this) {
            cachedCustom?.let { return it }
            val raw = context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_BELLS_JSON, null)
            val parsed = if (raw.isNullOrBlank()) emptyMap()
            else runCatching { fromJsonObject(JSONObject(raw)) }.getOrDefault(emptyMap())
            cachedCustom = parsed
            return parsed
        }
    }

    fun getBellsForDay(context: Context, dayOfWeek: Int): Map<Int, Pair<String, String>> {
        val dow = dayOfWeek.coerceIn(1, 6)
        val custom = ensureLoaded(context)[dow]
        return (custom ?: ScheduleSeed.seedBellsForDay(dow)).toSortedMap()
    }

    fun hasCustomDay(context: Context, dayOfWeek: Int): Boolean =
        ensureLoaded(context).containsKey(dayOfWeek.coerceIn(1, 6))

    fun getAllBells(context: Context): Map<Int, Map<Int, Pair<String, String>>> =
        (1..6).associateWith { dow -> getBellsForDay(context, dow) }

    fun getTimeFor(context: Context, lessonNumber: Int, dayOfWeek: Int): Pair<String, String> {
        val dow = dayOfWeek.coerceIn(1, 6)
        return getBellsForDay(context, dow)[lessonNumber]
            ?: ScheduleSeed.seedBellsForDay(dow)[lessonNumber]
            ?: ("08:00" to "08:40")
    }

    fun saveBellsForDay(context: Context, dayOfWeek: Int, bells: Map<Int, Pair<String, String>>) {
        val dow = dayOfWeek.coerceIn(1, 6)
        val clean = bells.entries
            .filter { it.key in 0..14 }
            .associate { (num, pair) ->
                val start = normalizeTimeOrNull(pair.first) ?: "08:00"
                val end = normalizeTimeOrNull(pair.second) ?: plusMinutes(start, 40)
                num to (start to end)
            }
            .toSortedMap()

        synchronized(this) {
            val next = ensureLoaded(context).toMutableMap()
            next[dow] = clean
            persist(context, next)
        }
    }

    fun resetDay(context: Context, dayOfWeek: Int) {
        val dow = dayOfWeek.coerceIn(1, 6)
        synchronized(this) {
            val next = ensureLoaded(context).toMutableMap()
            next.remove(dow)
            persist(context, next)
        }
    }

    fun applyToAllDays(context: Context, bells: Map<Int, Pair<String, String>>) {
        val clean = bells.entries
            .filter { it.key in 0..14 }
            .associate { (num, pair) ->
                val start = normalizeTimeOrNull(pair.first) ?: "08:00"
                val end = normalizeTimeOrNull(pair.second) ?: plusMinutes(start, 40)
                num to (start to end)
            }
            .toSortedMap()

        synchronized(this) {
            val next = (1..6).associateWith { clean }
            persist(context, next)
        }
    }

    private fun persist(context: Context, map: Map<Int, Map<Int, Pair<String, String>>>) {
        cachedCustom = map
        val json = toJsonObject(map).toString()
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_BELLS_JSON, json)
            .apply()
        version.value += 1
    }

    fun toJsonObject(all: Map<Int, Map<Int, Pair<String, String>>>): JSONObject {
        val root = JSONObject()
        all.forEach { (dow, dayMap) ->
            val dayObj = JSONObject()
            dayMap.toSortedMap().forEach { (lessonNum, pair) ->
                dayObj.put(
                    lessonNum.toString(),
                    JSONObject().apply {
                        put("start", pair.first)
                        put("end", pair.second)
                    }
                )
            }
            root.put(dow.toString(), dayObj)
        }
        return root
    }

    fun fromJsonObject(json: JSONObject): Map<Int, Map<Int, Pair<String, String>>> {
        val out = mutableMapOf<Int, Map<Int, Pair<String, String>>>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val dayKey = keys.next()
            val dow = dayKey.toIntOrNull() ?: continue
            if (dow !in 1..6) continue
            val dayObj = json.optJSONObject(dayKey) ?: continue
            val dayMap = sortedMapOf<Int, Pair<String, String>>()
            val lessonKeys = dayObj.keys()
            while (lessonKeys.hasNext()) {
                val lKey = lessonKeys.next()
                val num = lKey.toIntOrNull() ?: continue
                if (num !in 0..14) continue
                val pairObj = dayObj.optJSONObject(lKey) ?: continue
                val s = normalizeTimeOrNull(pairObj.optString("start")) ?: continue
                val e = normalizeTimeOrNull(pairObj.optString("end")) ?: continue
                dayMap[num] = s to e
            }
            if (dayMap.isNotEmpty()) out[dow] = dayMap
        }
        return out
    }

    fun normalizeTimeOrNull(raw: String): String? {
        val digits = raw.trim().replace('.', ':').replace('-', ':').replace(' ', ':')
        val m = Regex("^(\\d{1,2}):(\\d{1,2})$").matchEntire(digits) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: return null
        if (h !in 0..23 || min !in 0..59) return null
        return "%02d:%02d".format(h, min)
    }

    fun plusMinutes(startTime: String, minutes: Long): String {
        val parsed = runCatching { LocalTime.parse(startTime, timeFmt) }.getOrNull() ?: LocalTime.of(8, 0)
        return parsed.plusMinutes(minutes).format(timeFmt)
    }

    fun durationMinutes(startTime: String, endTime: String): Long? {
        val s = runCatching { LocalTime.parse(startTime, timeFmt) }.getOrNull() ?: return null
        val e = runCatching { LocalTime.parse(endTime, timeFmt) }.getOrNull() ?: return null
        val diff = java.time.Duration.between(s, e).toMinutes()
        return diff.takeIf { it > 0 }
    }
}
