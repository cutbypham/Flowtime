package com.cutbypham.flowtime

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())

    // Countdown
    private lateinit var countdownDisplay: TextView
    private lateinit var countdownStartBtn: Button
    private lateinit var countdownResetBtn: Button
    private lateinit var presetContainer: LinearLayout
    private val presets = listOf(
        "1m" to 60,
        "5m" to 300,
        "10m" to 600,
        "15m" to 900,
        "25m" to 1500,
        "30m" to 1800,
        "1h" to 3600
    )
    private var cdTotalMs = 300_000L
    private var cdRemainingMs = 300_000L
    private var cdEndElapsed = 0L
    private var cdRunning = false
    private var selectedPresetSec = 300

    private val cdTicker = object : Runnable {
        override fun run() {
            if (!cdRunning) return
            val left = cdEndElapsed - SystemClock.elapsedRealtime()
            if (left <= 0L) {
                cdRunning = false
                cdRemainingMs = cdTotalMs
                updateCountdownUi()
                triggerCountdownDone()
                return
            }
            cdRemainingMs = left
            countdownDisplay.text = formatCountdown(left)
            handler.postDelayed(this, 100L)
        }
    }

    // Stopwatch (Timer)
    private lateinit var stopwatchDisplay: TextView
    private lateinit var swStartBtn: Button
    private lateinit var swLapBtn: Button
    private lateinit var swResetBtn: Button
    private lateinit var lapStrip: TextView
    private var swRunning = false
    private var swStartElapsed = 0L
    private var swAccumulatedMs = 0L
    private val laps = mutableListOf<Long>()

    private val swTicker = object : Runnable {
        override fun run() {
            if (!swRunning) return
            val elapsed = swAccumulatedMs + (SystemClock.elapsedRealtime() - swStartElapsed)
            stopwatchDisplay.text = formatStopwatch(elapsed)
            handler.postDelayed(this, 50L)
        }
    }

    // Alarms
    private lateinit var alarmListView: LinearLayout
    private var alarms = mutableListOf<AlarmItem>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        requestNotificationPermissionIfNeeded()

        // Countdown
        countdownDisplay = findViewById(R.id.countdownDisplay)
        countdownStartBtn = findViewById(R.id.countdownStartBtn)
        countdownResetBtn = findViewById(R.id.countdownResetBtn)
        presetContainer = findViewById(R.id.presetContainer)

        selectedPresetSec = AlarmStore.getLastPresetSeconds(this)
        cdTotalMs = selectedPresetSec * 1000L
        cdRemainingMs = cdTotalMs

        buildPresetChips()
        updateCountdownUi()

        countdownDisplay.setOnClickListener { showCustomCountdownDialog() }
        countdownStartBtn.setOnClickListener { toggleCountdown() }
        countdownResetBtn.setOnClickListener { resetCountdown() }

        // Stopwatch
        stopwatchDisplay = findViewById(R.id.stopwatchDisplay)
        swStartBtn = findViewById(R.id.swStartBtn)
        swLapBtn = findViewById(R.id.swLapBtn)
        swResetBtn = findViewById(R.id.swResetBtn)
        lapStrip = findViewById(R.id.lapStrip)

        swStartBtn.setOnClickListener { toggleStopwatch() }
        swLapBtn.setOnClickListener { recordLap() }
        swResetBtn.setOnClickListener { resetStopwatch() }

        // Alarms
        alarmListView = findViewById(R.id.alarmList)
        findViewById<View>(R.id.addAlarmBtn).setOnClickListener { openAddAlarmPicker() }
    }

    override fun onResume() {
        super.onResume()
        alarms = AlarmStore.load(this)
        renderAlarms()
        if (cdRunning) {
            handler.removeCallbacks(cdTicker)
            handler.post(cdTicker)
        }
        if (swRunning) {
            handler.removeCallbacks(swTicker)
            handler.post(swTicker)
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(cdTicker)
        handler.removeCallbacks(swTicker)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
            }
        }
    }

    // --- COUNTDOWN ---

    private fun buildPresetChips() {
        presetContainer.removeAllViews()
        val rows = listOf(presets.take(4), presets.drop(4))
        val chipH = dp(44)
        val padH = dp(18)
        val gap = dp(10)
        val rowGap = dp(10)

        for ((rowIndex, rowItems) in rows.withIndex()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (rowIndex > 0) topMargin = rowGap
                }
            }
            for ((index, pair) in rowItems.withIndex()) {
                val (label, sec) = pair
                val selected = sec == selectedPresetSec
                val chip = TextView(this).apply {
                    text = label
                    textSize = 15f
                    gravity = Gravity.CENTER
                    minWidth = dp(68)
                    setPadding(padH, 0, padH, 0)
                    setBackgroundResource(if (selected) R.drawable.chip_selected else R.drawable.chip_normal)
                    setTextColor(if (selected) Color.BLACK else Color.parseColor("#FFB5B5B5"))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        chipH
                    ).apply {
                        if (index > 0) marginStart = gap
                    }
                    setOnClickListener {
                        selectPreset(sec)
                    }
                }
                row.addView(chip)
            }
            presetContainer.addView(row)
        }
    }

    private fun selectPreset(seconds: Int) {
        cdRunning = false
        handler.removeCallbacks(cdTicker)
        selectedPresetSec = seconds
        AlarmStore.setLastPresetSeconds(this, seconds)
        cdTotalMs = seconds * 1000L
        cdRemainingMs = cdTotalMs
        buildPresetChips()
        updateCountdownUi()
    }

    private fun toggleCountdown() {
        if (cdRunning) {
            cdRunning = false
            handler.removeCallbacks(cdTicker)
            cdRemainingMs = (cdEndElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        } else {
            if (cdRemainingMs <= 0L) cdRemainingMs = cdTotalMs
            cdRunning = true
            cdEndElapsed = SystemClock.elapsedRealtime() + cdRemainingMs
            handler.post(cdTicker)
        }
        updateCountdownUi()
    }

    private fun resetCountdown() {
        cdRunning = false
        handler.removeCallbacks(cdTicker)
        cdRemainingMs = cdTotalMs
        updateCountdownUi()
    }

    private fun updateCountdownUi() {
        countdownDisplay.text = formatCountdown(cdRemainingMs)
        countdownStartBtn.text = if (cdRunning) "Pause" else "Start"
    }

    private fun showCustomCountdownDialog() {
        val input = EditText(this).apply {
            hint = "Minutes (e.g. 7 or 1.5)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#FF6E6E6E"))
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        AlertDialog.Builder(this)
            .setTitle("Custom Countdown")
            .setView(input)
            .setPositiveButton("Set") { _, _ ->
                val minutes = input.text.toString().toDoubleOrNull() ?: return@setPositiveButton
                val seconds = (minutes * 60).toInt().coerceIn(1, 86_400)
                selectPreset(seconds)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun triggerCountdownDone() {
        val intent = Intent(this, AlarmRingActivity::class.java).apply {
            putExtra(AlarmScheduler.EXTRA_ALARM_TIME, "00:00")
            putExtra(AlarmScheduler.EXTRA_ALARM_LABEL, "COUNTDOWN DONE")
            putExtra(AlarmScheduler.EXTRA_IS_COUNTDOWN, true)
        }
        startActivity(intent)
    }

    private fun formatCountdown(ms: Long): String {
        val totalSec = ((ms + 999) / 1000).coerceAtLeast(0L)
        val hours = totalSec / 3600
        val mins = (totalSec % 3600) / 60
        val secs = totalSec % 60
        return if (hours > 0) {
            String.format("%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format("%02d:%02d", mins, secs)
        }
    }

    // --- STOPWATCH ---

    private fun toggleStopwatch() {
        if (swRunning) {
            swRunning = false
            handler.removeCallbacks(swTicker)
            swAccumulatedMs += SystemClock.elapsedRealtime() - swStartElapsed
            swStartBtn.text = "Start"
        } else {
            swRunning = true
            swStartElapsed = SystemClock.elapsedRealtime()
            swStartBtn.text = "Pause"
            handler.post(swTicker)
        }
    }

    private fun recordLap() {
        val current = if (swRunning) {
            swAccumulatedMs + (SystemClock.elapsedRealtime() - swStartElapsed)
        } else {
            swAccumulatedMs
        }
        if (current <= 0L) return
        laps.add(0, current)
        if (laps.size > 6) laps.removeAt(laps.lastIndex)
        renderLaps()
    }

    private fun resetStopwatch() {
        swRunning = false
        handler.removeCallbacks(swTicker)
        swAccumulatedMs = 0L
        stopwatchDisplay.text = "00:00.00"
        swStartBtn.text = "Start"
        laps.clear()
        lapStrip.visibility = View.GONE
    }

    private fun renderLaps() {
        if (laps.isEmpty()) {
            lapStrip.visibility = View.GONE
            return
        }
        lapStrip.visibility = View.VISIBLE
        val sb = StringBuilder()
        val total = laps.size
        for (i in 0 until total) {
            if (i > 0) sb.append("    ")
            sb.append(String.format("%02d · %s", total - i, formatStopwatch(laps[i])))
        }
        lapStrip.text = sb.toString()
    }

    private fun formatStopwatch(ms: Long): String {
        val centis = (ms / 10) % 100
        val totalSec = ms / 1000
        val mins = (totalSec / 60) % 60
        val secs = totalSec % 60
        val hours = totalSec / 3600
        return if (hours > 0) {
            String.format("%d:%02d:%02d.%02d", hours, mins, secs, centis)
        } else {
            String.format("%02d:%02d.%02d", mins, secs, centis)
        }
    }

    // --- ALARMS ---

    private fun openAddAlarmPicker() {
        TimePickerDialog(
            this,
            { _, hour, minute ->
                val newAlarm = AlarmItem(
                    id = AlarmStore.nextId(this),
                    hour = hour,
                    minute = minute,
                    label = "Daily",
                    enabled = true,
                    daily = true
                )
                alarms.add(newAlarm)
                alarms.sortWith(compareBy({ it.hour }, { it.minute }))
                AlarmStore.save(this, alarms)
                AlarmScheduler.schedule(this, newAlarm)
                renderAlarms()
            },
            7,
            0,
            false
        ).show()
    }

    private fun renderAlarms() {
        alarmListView.removeAllViews()
        if (alarms.isEmpty()) {
            val empty = TextView(this).apply {
                text = "No alarms · tap + to add"
                textSize = 13f
                setTextColor(Color.parseColor("#FF6E6E6E"))
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(12), 0, dp(12))
            }
            alarmListView.addView(empty)
            return
        }

        val inflater = LayoutInflater.from(this)
        for (alarm in alarms) {
            val row = inflater.inflate(R.layout.item_alarm, alarmListView, false)
            val timeGroup = row.findViewById<View>(R.id.alarmTimeGroup)
            val timeView = row.findViewById<TextView>(R.id.alarmTime)
            val amPmView = row.findViewById<TextView>(R.id.alarmAmPm)
            val labelView = row.findViewById<TextView>(R.id.alarmLabel)
            val switchView = row.findViewById<Switch>(R.id.alarmSwitch)

            timeView.text = alarm.formatted12Hour()
            amPmView.text = alarm.amPm()
            val activeColor = if (alarm.enabled) Color.WHITE else Color.parseColor("#FF6E6E6E")
            timeView.setTextColor(activeColor)
            amPmView.setTextColor(if (alarm.enabled) Color.parseColor("#FFB5B5B5") else Color.parseColor("#FF505050"))
            labelView.text = alarm.label
            switchView.setOnCheckedChangeListener(null)
            switchView.isChecked = alarm.enabled

            switchView.setOnCheckedChangeListener { _, checked ->
                val updated = alarm.copy(enabled = checked)
                val idx = alarms.indexOfFirst { it.id == alarm.id }
                if (idx >= 0) {
                    alarms[idx] = updated
                    AlarmStore.save(this, alarms)
                    AlarmScheduler.schedule(this, updated)
                    timeView.setTextColor(if (checked) Color.WHITE else Color.parseColor("#FF6E6E6E"))
                    amPmView.setTextColor(if (checked) Color.parseColor("#FFB5B5B5") else Color.parseColor("#FF505050"))
                }
            }

            timeGroup.setOnClickListener {
                TimePickerDialog(
                    this,
                    { _, h, m ->
                        val updated = alarm.copy(hour = h, minute = m, enabled = true)
                        val idx = alarms.indexOfFirst { it.id == alarm.id }
                        if (idx >= 0) {
                            alarms[idx] = updated
                            alarms.sortWith(compareBy({ it.hour }, { it.minute }))
                            AlarmStore.save(this, alarms)
                            AlarmScheduler.schedule(this, updated)
                            renderAlarms()
                        }
                    },
                    alarm.hour,
                    alarm.minute,
                    false
                ).show()
            }

            labelView.setOnClickListener {
                val input = EditText(this).apply {
                    setText(alarm.label)
                    setTextColor(Color.WHITE)
                    setSelection(text.length)
                    setPadding(dp(20), dp(16), dp(20), dp(16))
                }
                AlertDialog.Builder(this)
                    .setTitle("Alarm Label")
                    .setView(input)
                    .setPositiveButton("Save") { _, _ ->
                        val newLabel = input.text.toString().trim().ifEmpty { "Daily" }
                        val idx = alarms.indexOfFirst { it.id == alarm.id }
                        if (idx >= 0) {
                            val updated = alarm.copy(label = newLabel)
                            alarms[idx] = updated
                            AlarmStore.save(this, alarms)
                            if (updated.enabled) AlarmScheduler.schedule(this, updated)
                            renderAlarms()
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }

            row.setOnLongClickListener {
                AlertDialog.Builder(this)
                    .setTitle("Delete ${alarm.formattedTime()}?")
                    .setPositiveButton("Delete") { _, _ ->
                        AlarmScheduler.cancel(this, alarm.id)
                        alarms.removeAll { it.id == alarm.id }
                        AlarmStore.save(this, alarms)
                        renderAlarms()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
                true
            }

            alarmListView.addView(row)
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
}
