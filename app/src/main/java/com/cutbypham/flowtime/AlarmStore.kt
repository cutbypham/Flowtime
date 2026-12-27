package com.cutbypham.flowtime

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class AlarmItem(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val label: String,
    val enabled: Boolean,
    val daily: Boolean = true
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
}

object AlarmStore {
    private const val PREFS = "flowtime_prefs"
    private const val KEY_ALARMS = "alarms"
    private const val KEY_NEXT_ID = "next_id"
    private const val KEY_LAST_PRESET_SEC = "last_preset_sec"

    fun load(context: Context): MutableList<AlarmItem> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ALARMS, null) ?: return mutableListOf()
        val list = mutableListOf<AlarmItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    AlarmItem(
                        id = obj.getInt("id"),
                        hour = obj.getInt("hour"),
                        minute = obj.getInt("minute"),
                        label = obj.optString("label", "Daily"),
                        enabled = obj.optBoolean("enabled", true),
                        daily = obj.optBoolean("daily", true)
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
                .put("daily", a.daily)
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
}
