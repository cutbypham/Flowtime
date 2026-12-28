package com.cutbypham.tinyclock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            AlarmScheduler.ACTION_ALARM_FIRE -> {
                // Briefly wake CPU & screen so lockscreen ringing works even after Doze/screen-off.
                val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                @Suppress("DEPRECATION")
                val wl = pm.newWakeLock(
                    PowerManager.FULL_WAKE_LOCK or
                        PowerManager.ACQUIRE_CAUSES_WAKEUP or
                        PowerManager.ON_AFTER_RELEASE,
                    "tinyclock:alarm_wake"
                )
                wl.acquire(15_000L)

                val id = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
                val time = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_TIME) ?: ""
                val label = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_LABEL) ?: "Alarm"
                val isCountdown = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_COUNTDOWN, false)
                val soundUri = intent.getStringExtra(AlarmScheduler.EXTRA_SOUND_URI) ?: ""

                if (isCountdown) {
                    AlarmStore.clearCountdownRunning(context)
                } else if (id > 0) {
                    val alarms = AlarmStore.load(context).toMutableList()
                    val idx = alarms.indexOfFirst { it.id == id }
                    if (idx >= 0) {
                        val fired = alarms[idx]
                        if (fired.repeatDays != AlarmItem.REPEAT_ONCE && fired.enabled) {
                            // Repeating alarm: reschedule for the next matching day.
                            AlarmScheduler.schedule(context, fired)
                        } else {
                            alarms[idx] = fired.copy(enabled = false)
                            AlarmStore.save(context, alarms)
                        }
                    }
                }

                val ringIntent = Intent(context, AlarmRingActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(AlarmScheduler.EXTRA_ALARM_TIME, time)
                    putExtra(AlarmScheduler.EXTRA_ALARM_LABEL, label)
                    putExtra(AlarmScheduler.EXTRA_IS_COUNTDOWN, isCountdown)
                    putExtra(AlarmScheduler.EXTRA_SOUND_URI, soundUri)
                }
                showFullScreenNotification(context, time, label, ringIntent, isCountdown)
                try {
                    context.startActivity(ringIntent)
                } catch (_: Exception) {
                    // Fallback handled by full-screen notification.
                }
            }
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                AlarmScheduler.rescheduleAll(context)
            }
        }
    }

    private fun showFullScreenNotification(
        context: Context,
        time: String,
        label: String,
        ringIntent: Intent,
        isCountdown: Boolean
    ) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "tinyclock_alarms"
        val channel = NotificationChannel(
            channelId,
            "Alarms & Countdown",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            setSound(null, null)
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(channel)

        val notifyId = if (isCountdown) 1002 else 1001
        val pi = PendingIntent.getActivity(
            context,
            notifyId,
            ringIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(if (isCountdown) "Countdown done" else if (time.isNotBlank()) time else "tiny-clock")
            .setContentText(label)
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(true)
            .setFullScreenIntent(pi, true)
            .build()
        nm.notify(notifyId, notification)
    }
}
