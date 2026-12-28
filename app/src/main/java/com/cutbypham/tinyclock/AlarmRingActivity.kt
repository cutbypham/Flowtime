package com.cutbypham.tinyclock

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView

class AlarmRingActivity : Activity() {
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_alarm_ring)

        val time = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_TIME) ?: "00:00"
        val label = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_LABEL) ?: "Alarm"
        val isCountdown = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_COUNTDOWN, false)

        findViewById<TextView>(R.id.ringTime).text = time
        findViewById<TextView>(R.id.ringLabel).text = label.uppercase()

        val snoozeBtn = findViewById<Button>(R.id.snoozeBtn)
        if (isCountdown) {
            snoozeBtn.visibility = View.GONE
        } else {
            snoozeBtn.setOnClickListener {
                stopAlert()
                AlarmScheduler.scheduleSnooze(this, label, 5)
                finish()
            }
        }

        findViewById<Button>(R.id.dismissBtn).setOnClickListener {
            stopAlert()
            finish()
        }

        startAlert(intent.getStringExtra(AlarmScheduler.EXTRA_SOUND_URI) ?: "")
    }

    private fun startAlert(soundUriStr: String) {
        val customUri = if (soundUriStr.isNotBlank()) Uri.parse(soundUriStr) else null
        val uri = customUri
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        try {
            ringtone = RingtoneManager.getRingtone(this, uri)?.apply {
                audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                play()
            }
        } catch (_: Exception) {
            // Fallback to default alarm tone if custom URI became unavailable.
            val fallback = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            try {
                ringtone = RingtoneManager.getRingtone(this, fallback)?.apply { play() }
            } catch (_: Exception) {
            }
        }

        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        val pattern = longArrayOf(0, 400, 300, 400, 600)
        vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
    }

    private fun stopAlert() {
        try {
            ringtone?.stop()
        } catch (_: Exception) {
        }
        ringtone = null
        vibrator?.cancel()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(1001)
        nm.cancel(1002)
    }

    override fun onDestroy() {
        stopAlert()
        super.onDestroy()
    }
}
