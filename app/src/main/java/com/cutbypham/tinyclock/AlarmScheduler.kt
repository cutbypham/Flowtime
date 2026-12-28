package com.cutbypham.tinyclock

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.util.Calendar

object AlarmScheduler {
    const val ACTION_ALARM_FIRE = "com.cutbypham.tinyclock.ACTION_ALARM_FIRE"
    const val EXTRA_ALARM_ID = "alarm_id"
    const val EXTRA_ALARM_TIME = "alarm_time"
    const val EXTRA_ALARM_LABEL = "alarm_label"
    const val EXTRA_IS_COUNTDOWN = "is_countdown"
    const val EXTRA_SOUND_URI = "sound_uri"
    private const val COUNTDOWN_REQ_CODE = 88888

    fun scheduleCountdown(context: Context, triggerWallClockMs: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val fireIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_ALARM_FIRE
            putExtra(EXTRA_ALARM_ID, -88)
            putExtra(EXTRA_ALARM_TIME, "00:00")
            putExtra(EXTRA_ALARM_LABEL, "COUNTDOWN DONE")
            putExtra(EXTRA_IS_COUNTDOWN, true)
            putExtra(EXTRA_SOUND_URI, AlarmStore.getCountdownSoundUri(context))
        }
        val pi = PendingIntent.getBroadcast(
            context,
            COUNTDOWN_REQ_CODE,
            fireIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val showIntent = PendingIntent.getActivity(
            context,
            COUNTDOWN_REQ_CODE,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerWallClockMs, showIntent), pi)
        } catch (_: SecurityException) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerWallClockMs, pi)
        }
    }

    fun cancelCountdown(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            context,
            COUNTDOWN_REQ_CODE,
            Intent(context, AlarmReceiver::class.java).apply { action = ACTION_ALARM_FIRE },
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }

    fun schedule(context: Context, alarm: AlarmItem) {
        if (!alarm.enabled) {
            cancel(context, alarm.id)
            return
        }
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAt = nextTriggerTimeMillis(alarm.hour, alarm.minute, alarm.repeatDays)
        val fireIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_ALARM_FIRE
            putExtra(EXTRA_ALARM_ID, alarm.id)
            putExtra(EXTRA_ALARM_TIME, alarm.formattedTime())
            putExtra(EXTRA_ALARM_LABEL, alarm.label.ifBlank { alarm.repeatSummary() })
            putExtra(EXTRA_SOUND_URI, alarm.soundUri)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            alarm.id,
            fireIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val showIntent = PendingIntent.getActivity(
            context,
            alarm.id,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, showIntent), pi)
        } catch (_: SecurityException) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }

    /** Computes the next wall-clock timestamp matching hour:minute and repeatDays bitmask (bit 0=Mon..bit 6=Sun). */
    fun nextTriggerTimeMillis(hour: Int, minute: Int, repeatDays: Int): Long {
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (repeatDays == AlarmItem.REPEAT_ONCE || repeatDays == AlarmItem.REPEAT_DAILY) {
            if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
            return cal.timeInMillis
        }
        for (offset in 0..7) {
            val candidate = (cal.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, offset)
            }
            if (candidate.timeInMillis <= now) continue
            val dayBit = calendarDayToBit(candidate.get(Calendar.DAY_OF_WEEK))
            if ((repeatDays and (1 shl dayBit)) != 0) {
                return candidate.timeInMillis
            }
        }
        if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }

    private fun calendarDayToBit(calendarDay: Int): Int = when (calendarDay) {
        Calendar.MONDAY -> 0
        Calendar.TUESDAY -> 1
        Calendar.WEDNESDAY -> 2
        Calendar.THURSDAY -> 3
        Calendar.FRIDAY -> 4
        Calendar.SATURDAY -> 5
        Calendar.SUNDAY -> 6
        else -> 0
    }

    fun scheduleSnooze(context: Context, label: String, minutes: Int = 5) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAt = System.currentTimeMillis() + minutes * 60_000L
        val cal = Calendar.getInstance().apply { timeInMillis = triggerAt }
        val h24 = cal.get(Calendar.HOUR_OF_DAY)
        val h12 = when {
            h24 == 0 -> 12
            h24 > 12 -> h24 - 12
            else -> h24
        }
        val amPm = if (h24 < 12) "AM" else "PM"
        val timeText = String.format("%d:%02d %s", h12, cal.get(Calendar.MINUTE), amPm)
        val fireIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_ALARM_FIRE
            putExtra(EXTRA_ALARM_ID, -99)
            putExtra(EXTRA_ALARM_TIME, timeText)
            putExtra(EXTRA_ALARM_LABEL, if (label.isBlank()) "Snooze" else "$label · Snooze")
        }
        val pi = PendingIntent.getBroadcast(
            context,
            99999,
            fireIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val showIntent = PendingIntent.getActivity(
            context,
            99999,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, showIntent), pi)
        } catch (_: SecurityException) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }

    fun cancel(context: Context, alarmId: Int) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            context,
            alarmId,
            Intent(context, AlarmReceiver::class.java).apply { action = ACTION_ALARM_FIRE },
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }

    fun rescheduleAll(context: Context) {
        for (alarm in AlarmStore.load(context)) {
            if (alarm.enabled) schedule(context, alarm)
        }
    }
}
