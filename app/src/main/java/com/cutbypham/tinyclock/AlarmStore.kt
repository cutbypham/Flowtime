package com.cutbypham.tinyclock

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class AlarmItem(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val label: String,
    val enabled: Boolean,
    val repeatDays: Int = REPEAT_DAILY, // bit 0=Mon .. bit 6=Sun; 0=Once, 127=Daily
    val soundUri: String = ""
) {
    fun formatted12Hour(): String {
        val h12 = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }
        return String.format("%d:%02d", h12, minute)
    }

    fun amPm(): String = if (hour < 12) "AM" else "PM"

    fun formattedTime(): String = "${formatted12Hour()} ${amPm()}"

    fun repeatSummary(): String = formatRepeatDays(repeatDays)

    companion object {
        const val REPEAT_ONCE = 0
        const val REPEAT_DAILY = 0b1111111 // 127
        val DAY_NAMES = arrayOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

        fun formatRepeatDays(mask: Int): String = when (mask) {
            REPEAT_ONCE -> "Once"
            REPEAT_DAILY -> "Daily"
            0b0011111 -> "Weekdays"
            0b1100000 -> "Weekends"
            else -> DAY_NAMES.indices
                .filter { (mask and (1 shl it)) != 0 }
                .joinToString(", ") { DAY_NAMES[it] }
                .ifEmpty { "Once" }
        }
    }
}

object AlarmStore {
    private const val PREFS = "tinyclock_prefs"
    private const val KEY_ALARMS = "alarms"
    private const val KEY_NEXT_ID = "next_id"
    private const val KEY_LAST_PRESET_SEC = "last_preset_sec"
    private const val KEY_CD_END_WALL_MS = "cd_end_wall_ms"
    private const val KEY_CD_TOTAL_MS = "cd_total_ms"
    private const val KEY_CD_RUNNING = "cd_running"
    private const val KEY_CD_REMAINING_MS = "cd_remaining_ms"
    private const val KEY_CD_SOUND_URI = "cd_sound_uri"
    private const val KEY_CD_USAGE = "cd_usage_json"

    fun load(context: Context): MutableList<AlarmItem> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ALARMS, null) ?: return mutableListOf()
        val list = mutableListOf<AlarmItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val defaultDays = if (obj.optBoolean("daily", true)) AlarmItem.REPEAT_DAILY else AlarmItem.REPEAT_ONCE
                val repeatDays = if (obj.has("repeatDays")) obj.optInt("repeatDays", defaultDays) else defaultDays
                list.add(
                    AlarmItem(
                        id = obj.getInt("id"),
                        hour = obj.getInt("hour"),
                        minute = obj.getInt("minute"),
                        label = obj.optString("label", ""),
                        enabled = obj.optBoolean("enabled", true),
                        repeatDays = repeatDays,
                        soundUri = obj.optString("soundUri", "")
                    )
                )
            }
        } catch (_: Exception) {
            return mutableListOf()
        }
        return list.sortedWith(compareBy({ it.hour }, { it.minute })).toMutableList()
    }

    fun save(context: Context, alarms: List<AlarmItem>) {
        val arr = JSONArray()
        for (a in alarms) {
            val obj = JSONObject()
                .put("id", a.id)
                .put("hour", a.hour)
                .put("minute", a.minute)
                .put("label", a.label)
                .put("enabled", a.enabled)
                .put("repeatDays", a.repeatDays)
                .put("soundUri", a.soundUri)
            arr.put(obj)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ALARMS, arr.toString())
            .apply()
    }

    fun nextId(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = prefs.getInt(KEY_NEXT_ID, 1)
        prefs.edit().putInt(KEY_NEXT_ID, id + 1).apply()
        return id
    }

    fun getLastPresetSeconds(context: Context): Int {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_LAST_PRESET_SEC, 300)
    }

    fun setLastPresetSeconds(context: Context, seconds: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_LAST_PRESET_SEC, seconds)
            .apply()
    }

    fun saveCountdownState(
        context: Context,
        running: Boolean,
        endWallClockMs: Long,
        remainingMs: Long,
        totalMs: Long
    ) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CD_RUNNING, running)
            .putLong(KEY_CD_END_WALL_MS, endWallClockMs)
            .putLong(KEY_CD_REMAINING_MS, remainingMs)
            .putLong(KEY_CD_TOTAL_MS, totalMs)
            .apply()
    }

    fun clearCountdownRunning(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CD_RUNNING, false)
            .putLong(KEY_CD_END_WALL_MS, 0L)
            .apply()
    }

    fun isCountdownRunning(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_CD_RUNNING, false)

    fun getCountdownEndWallMs(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_CD_END_WALL_MS, 0L)

    fun getCountdownRemainingMs(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_CD_REMAINING_MS, getLastPresetSeconds(context) * 1000L)

    fun getCountdownTotalMs(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_CD_TOTAL_MS, getLastPresetSeconds(context) * 1000L)

    fun getCountdownSoundUri(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CD_SOUND_URI, "") ?: ""

    fun setCountdownSoundUri(context: Context, uri: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CD_SOUND_URI, uri)
            .apply()
    }

    /** Loads map of durationSeconds -> usageCount (includes user custom times). */
    fun loadCountdownUsage(context: Context): MutableMap<Int, Int> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CD_USAGE, null) ?: return mutableMapOf()
        val map = mutableMapOf<Int, Int>()
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val sec = k.toIntOrNull() ?: continue
                if (sec > 0) map[sec] = obj.optInt(k, 0)
            }
        } catch (_: Exception) {
            return mutableMapOf()
        }
        return map
    }

    fun recordCountdownUse(context: Context, seconds: Int, increment: Int = 1) {
        if (seconds <= 0) return
        val map = loadCountdownUsage(context)
        map[seconds] = (map[seconds] ?: 0) + increment
        saveCountdownUsage(context, map)
    }

    fun removeCountdownPreset(context: Context, seconds: Int) {
        val map = loadCountdownUsage(context)
        if (map.remove(seconds) != null) {
            saveCountdownUsage(context, map)
        }
    }

    private fun saveCountdownUsage(context: Context, map: Map<Int, Int>) {
        val obj = JSONObject()
        for ((sec, count) in map) {
            obj.put(sec.toString(), count)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CD_USAGE, obj.toString())
            .apply()
    }
}
