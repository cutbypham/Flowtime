package com.cutbypham.flowtime

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import kotlin.math.abs
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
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
    private val defaultPresets = listOf(60, 300, 600, 900, 1500, 1800, 3600)
    private val maxVisiblePresets = 7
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
                // UI catches up cleanly; AlarmReceiver wakes & rings reliably even if backgrounded.
                cdRunning = false
                cdRemainingMs = cdTotalMs
                AlarmStore.clearCountdownRunning(this@MainActivity)
                updateCountdownUi()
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

    // Sound picker callback state
    private var pendingSoundCallback: ((String) -> Unit)? = null
    private val REQ_PICK_SOUND = 2001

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

        // Silent background check for newer GitHub releases (max once per 24h)
        UpdateChecker.checkIfDue(this)
    }

    override fun onResume() {
        super.onResume()
        alarms = AlarmStore.load(this)
        renderAlarms()

        // Sync countdown with persisted wall-clock end time so it stays accurate after screen-off / app switch.
        if (AlarmStore.isCountdownRunning(this)) {
            val endWall = AlarmStore.getCountdownEndWallMs(this)
            val left = endWall - System.currentTimeMillis()
            cdTotalMs = AlarmStore.getCountdownTotalMs(this)
            if (left > 0L) {
                cdRunning = true
                cdRemainingMs = left
                cdEndElapsed = SystemClock.elapsedRealtime() + left
                handler.removeCallbacks(cdTicker)
                handler.post(cdTicker)
            } else {
                cdRunning = false
                cdRemainingMs = cdTotalMs
                AlarmStore.clearCountdownRunning(this)
            }
            updateCountdownUi()
        } else if (cdRunning) {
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

    private fun getRankedPresets(): List<Pair<String, Int>> {
        val usage = AlarmStore.loadCountdownUsage(this)
        val allSeconds = linkedSetOf<Int>()
        allSeconds.addAll(usage.keys)
        allSeconds.addAll(defaultPresets)

        val defaultOrder = defaultPresets.withIndex().associate { (i, s) -> s to i }
        return allSeconds
            .sortedWith(
                compareByDescending<Int> { usage[it] ?: 0 }
                    .thenBy { defaultOrder[it] ?: Int.MAX_VALUE }
                    .thenBy { it }
            )
            .take(maxVisiblePresets)
            .map { sec -> formatPresetLabel(sec) to sec }
    }

    private fun formatPresetLabel(totalSeconds: Int): String {
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return when {
            h > 0 && m == 0 && s == 0 -> "${h}h"
            h > 0 && s == 0 -> "${h}h${m}m"
            h > 0 -> "${h}h${m}m${s}s"
            m > 0 && s == 0 -> "${m}m"
            m > 0 -> "${m}m${s}s"
            else -> "${s}s"
        }
    }

    private fun buildPresetChips() {
        presetContainer.removeAllViews()
        val ranked = getRankedPresets()
        val rows = if (ranked.size > 4) listOf(ranked.take(4), ranked.drop(4)) else listOf(ranked)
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
                    setOnLongClickListener {
                        if (sec !in defaultPresets) {
                            AlarmStore.removeCountdownPreset(this@MainActivity, sec)
                            buildPresetChips()
                            true
                        } else {
                            false
                        }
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
        AlarmScheduler.cancelCountdown(this)
        selectedPresetSec = seconds
        AlarmStore.setLastPresetSeconds(this, seconds)
        cdTotalMs = seconds * 1000L
        cdRemainingMs = cdTotalMs
        AlarmStore.saveCountdownState(this, false, 0L, cdRemainingMs, cdTotalMs)
        buildPresetChips()
        updateCountdownUi()
    }

    private fun toggleCountdown() {
        if (cdRunning) {
            cdRunning = false
            handler.removeCallbacks(cdTicker)
            AlarmScheduler.cancelCountdown(this)
            cdRemainingMs = (cdEndElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            AlarmStore.saveCountdownState(this, false, 0L, cdRemainingMs, cdTotalMs)
        } else {
            if (cdRemainingMs <= 0L) cdRemainingMs = cdTotalMs
            // Count actual starts so quick tags rank by most used.
            if (cdRemainingMs == cdTotalMs) {
                AlarmStore.recordCountdownUse(this, (cdTotalMs / 1000L).toInt())
                buildPresetChips()
            }
            cdRunning = true
            cdEndElapsed = SystemClock.elapsedRealtime() + cdRemainingMs
            val endWall = System.currentTimeMillis() + cdRemainingMs
            AlarmStore.saveCountdownState(this, true, endWall, cdRemainingMs, cdTotalMs)
            AlarmScheduler.scheduleCountdown(this, endWall)
            handler.post(cdTicker)
        }
        updateCountdownUi()
    }

    private fun resetCountdown() {
        cdRunning = false
        handler.removeCallbacks(cdTicker)
        AlarmScheduler.cancelCountdown(this)
        cdRemainingMs = cdTotalMs
        AlarmStore.saveCountdownState(this, false, 0L, cdRemainingMs, cdTotalMs)
        updateCountdownUi()
    }

    private fun updateCountdownUi() {
        countdownDisplay.text = formatCountdown(cdRemainingMs)
        countdownStartBtn.text = if (cdRunning) "Pause" else "Start"
    }

    private fun showCustomCountdownDialog() {
        val hoursItems = (0..23).map { it.toString() }
        val minsItems = (0..59).map { String.format("%02d", it) }
        val secsItems = (0..59).map { String.format("%02d", it) }

        val currentSec = (cdTotalMs / 1000L).toInt()
        val initH = (currentSec / 3600).coerceIn(0, 23)
        val initM = ((currentSec % 3600) / 60).coerceIn(0, 59)
        val initS = (currentSec % 60).coerceIn(0, 59)
        var pickedSound = AlarmStore.getCountdownSoundUri(this)

        showWheelDialog(
            title = "COUNTDOWN",
            columns = listOf(
                WheelColumn(hoursItems, initH, wrap = false, suffix = "h"),
                WheelColumn(minsItems, initM, wrap = false, suffix = "m"),
                WheelColumn(secsItems, initS, wrap = false, suffix = "s")
            ),
            extraContent = { soundRowParent ->
                soundRowParent.addView(
                    buildSoundRow(pickedSound) { newUri ->
                        pickedSound = newUri
                        AlarmStore.setCountdownSoundUri(this, newUri)
                    }
                )
            }
        ) { selected ->
            val totalSeconds = (selected[0] * 3600 + selected[1] * 60 + selected[2]).coerceAtLeast(1)
            // Save custom time into usage list immediately so it appears in the quick tags.
            AlarmStore.recordCountdownUse(this, totalSeconds, increment = 1)
            selectPreset(totalSeconds)
        }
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
        showAlarmWheelDialog(
            hour24 = 7,
            minute = 0,
            initialRepeatDays = AlarmItem.REPEAT_DAILY,
            initialSoundUri = ""
        ) { h24, m, repeatDays, soundUri ->
            val newAlarm = AlarmItem(
                id = AlarmStore.nextId(this),
                hour = h24,
                minute = m,
                label = "",
                enabled = true,
                repeatDays = repeatDays,
                soundUri = soundUri
            )
            alarms.add(newAlarm)
            alarms.sortWith(compareBy({ it.hour }, { it.minute }))
            AlarmStore.save(this, alarms)
            AlarmScheduler.schedule(this, newAlarm)
            renderAlarms()
        }
    }

    private fun showAlarmWheelDialog(
        hour24: Int,
        minute: Int,
        initialRepeatDays: Int,
        initialSoundUri: String,
        onSave: (Int, Int, Int, String) -> Unit
    ) {
        val hourItems = (1..12).map { it.toString() }
        val minItems = (0..59).map { String.format("%02d", it) }
        val amPmItems = listOf("AM", "PM")

        val initHourIdx = when {
            hour24 == 0 -> 11
            hour24 > 12 -> hour24 - 13
            else -> hour24 - 1
        }
        val initAmPmIdx = if (hour24 < 12) 0 else 1

        var repeatDays = initialRepeatDays
        var soundUri = initialSoundUri

        showWheelDialog(
            title = "ALARM",
            columns = listOf(
                WheelColumn(hourItems, initHourIdx, wrap = true),
                WheelColumn(minItems, minute.coerceIn(0, 59), wrap = true),
                WheelColumn(amPmItems, initAmPmIdx, wrap = false)
            ),
            extraContent = { extraParent ->
                extraParent.addView(buildRepeatSelector(repeatDays) { updated -> repeatDays = updated })
                extraParent.addView(buildSoundRow(soundUri) { newUri -> soundUri = newUri })
            }
        ) { selected ->
            val h12 = selected[0] + 1
            val isPm = selected[2] == 1
            val h24 = when {
                !isPm && h12 == 12 -> 0
                isPm && h12 == 12 -> 12
                isPm -> h12 + 12
                else -> h12
            }
            onSave(h24, selected[1], repeatDays, soundUri)
        }
    }

    private fun buildRepeatSelector(initialMask: Int, onChange: (Int) -> Unit): View {
        var mask = initialMask
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(14), 0, dp(6))
        }

        val quickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val dayLabels = arrayOf("M", "T", "W", "T", "F", "S", "S")
        val dayChips = mutableListOf<TextView>()

        lateinit var onceBtn: TextView
        lateinit var dailyBtn: TextView

        fun refresh() {
            val isOnce = mask == AlarmItem.REPEAT_ONCE
            val isDaily = mask == AlarmItem.REPEAT_DAILY

            onceBtn.setBackgroundResource(if (isOnce) R.drawable.chip_selected else R.drawable.chip_normal)
            onceBtn.setTextColor(if (isOnce) Color.BLACK else Color.parseColor("#FFB5B5B5"))

            dailyBtn.setBackgroundResource(if (isDaily) R.drawable.chip_selected else R.drawable.chip_normal)
            dailyBtn.setTextColor(if (isDaily) Color.BLACK else Color.parseColor("#FFB5B5B5"))

            for (i in dayChips.indices) {
                val active = (mask and (1 shl i)) != 0
                dayChips[i].setBackgroundResource(if (active) R.drawable.chip_selected else R.drawable.chip_normal)
                dayChips[i].setTextColor(if (active) Color.BLACK else Color.parseColor("#FF808080"))
            }
            onChange(mask)
        }

        onceBtn = TextView(this).apply {
            text = "Once"
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(6), dp(16), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(34)
            )
            setOnClickListener {
                mask = AlarmItem.REPEAT_ONCE
                refresh()
            }
        }
        dailyBtn = TextView(this).apply {
            text = "Daily"
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(6), dp(16), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(34)
            ).apply {
                marginStart = dp(10)
            }
            setOnClickListener {
                mask = AlarmItem.REPEAT_DAILY
                refresh()
            }
        }
        quickRow.addView(onceBtn)
        quickRow.addView(dailyBtn)
        wrapper.addView(quickRow)

        val daysRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        }
        for (i in dayLabels.indices) {
            val chip = TextView(this).apply {
                text = dayLabels[i]
                textSize = 12f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                    if (i > 0) marginStart = dp(6)
                }
                setOnClickListener {
                    mask = mask xor (1 shl i)
                    refresh()
                }
            }
            dayChips.add(chip)
            daysRow.addView(chip)
        }
        wrapper.addView(daysRow)

        refresh()
        return wrapper
    }

    private fun buildSoundRow(initialUri: String, onPicked: (String) -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(14), dp(6), dp(4))
        }
        val label = TextView(this).apply {
            text = "SOUND"
            textSize = 11f
            letterSpacing = 0.14f
            setTextColor(Color.parseColor("#FF6E6E6E"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val value = TextView(this).apply {
            text = "${resolveToneTitle(initialUri)}  ›"
            textSize = 14f
            setTextColor(Color.parseColor("#FFF2F2F2"))
        }
        row.addView(label)
        row.addView(value)
        row.setOnClickListener {
            openSoundPicker(initialUri) { picked ->
                value.text = "${resolveToneTitle(picked)}  ›"
                onPicked(picked)
            }
        }
        return row
    }

    private fun resolveToneTitle(uriStr: String): String {
        if (uriStr.isBlank()) return "Default"
        return try {
            val ring = RingtoneManager.getRingtone(this, Uri.parse(uriStr))
            ring?.getTitle(this)?.takeIf { it.isNotBlank() } ?: "Custom"
        } catch (_: Exception) {
            "Custom"
        }
    }

    @Suppress("DEPRECATION")
    private fun openSoundPicker(currentUri: String, onPicked: (String) -> Unit) {
        pendingSoundCallback = onPicked
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM or RingtoneManager.TYPE_NOTIFICATION)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Choose Sound")
            if (currentUri.isNotBlank()) {
                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(currentUri))
            }
        }
        try {
            startActivityForResult(intent, REQ_PICK_SOUND)
        } catch (_: Exception) {
            pendingSoundCallback = null
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_SOUND && resultCode == RESULT_OK) {
            val uri: Uri? = data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            pendingSoundCallback?.invoke(uri?.toString() ?: "")
            pendingSoundCallback = null
        }
    }

    private data class WheelColumn(
        val items: List<String>,
        val initialIndex: Int,
        val wrap: Boolean,
        val suffix: String? = null
    )

    private fun showWheelDialog(
        title: String,
        columns: List<WheelColumn>,
        extraContent: ((LinearLayout) -> Unit)? = null,
        onConfirm: (List<Int>) -> Unit
    ) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(dp(20), dp(22), dp(20), dp(20))
        }

        val titleView = TextView(this).apply {
            text = title
            textSize = 11f
            letterSpacing = 0.2f
            setTextColor(Color.parseColor("#FF6E6E6E"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(10))
        }
        container.addView(titleView)

        val wheelFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // Centered rounded highlight band matching iOS drum style
        val highlight = View(this).apply {
            setBackgroundResource(R.drawable.wheel_highlight)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                dp(42)
            ).apply {
                gravity = Gravity.CENTER_VERTICAL
            }
        }
        wheelFrame.addView(highlight)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val wheels = mutableListOf<WheelPickerView>()
        for (col in columns) {
            val wheel = WheelPickerView(this).apply {
                wrap = col.wrap
                items = col.items
                setSelectedIndex(col.initialIndex, animate = false)
                layoutParams = LinearLayout.LayoutParams(dp(72), ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            wheels.add(wheel)
            row.addView(wheel)

            if (col.suffix != null) {
                val suffixView = TextView(this).apply {
                    text = col.suffix
                    textSize = 14f
                    setTextColor(Color.parseColor("#FF808080"))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginEnd = dp(8)
                    }
                }
                row.addView(suffixView)
            }
        }

        wheelFrame.addView(row)
        container.addView(wheelFrame)

        if (extraContent != null) {
            val extraContainer = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            extraContent(extraContainer)
            container.addView(extraContainer)
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(18)
            }
        }

        val cancelBtn = Button(this).apply {
            text = "Cancel"
            isAllCaps = false
            textSize = 15f
            stateListAnimator = null
            setTextColor(Color.parseColor("#FFB5B5B5"))
            setBackgroundResource(R.drawable.btn_outline)
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f)
            setOnClickListener { dialog.dismiss() }
        }

        val setBtn = Button(this).apply {
            text = "Set"
            isAllCaps = false
            textSize = 15f
            stateListAnimator = null
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.BLACK)
            setBackgroundResource(R.drawable.btn_primary)
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                marginStart = dp(12)
            }
            setOnClickListener {
                onConfirm(wheels.map { it.selectedIndex })
                dialog.dismiss()
            }
        }

        btnRow.addView(cancelBtn)
        btnRow.addView(setBtn)
        container.addView(btnRow)

        dialog.setContentView(container)
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
        }
        dialog.show()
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
            labelView.text = if (alarm.label.isNotBlank() && alarm.label != "Daily" && alarm.label != "Alarm") {
                "${alarm.label} · ${alarm.repeatSummary()}"
            } else {
                alarm.repeatSummary()
            }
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
                showAlarmWheelDialog(
                    hour24 = alarm.hour,
                    minute = alarm.minute,
                    initialRepeatDays = alarm.repeatDays,
                    initialSoundUri = alarm.soundUri
                ) { h, m, repeatDays, soundUri ->
                    val updated = alarm.copy(
                        hour = h,
                        minute = m,
                        enabled = true,
                        repeatDays = repeatDays,
                        soundUri = soundUri
                    )
                    val idx = alarms.indexOfFirst { it.id == alarm.id }
                    if (idx >= 0) {
                        alarms[idx] = updated
                        alarms.sortWith(compareBy({ it.hour }, { it.minute }))
                        AlarmStore.save(this, alarms)
                        AlarmScheduler.schedule(this, updated)
                        renderAlarms()
                    }
                }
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

            attachSwipeToDelete(row, alarm)

            row.setOnLongClickListener {
                AlertDialog.Builder(this)
                    .setTitle("Delete ${alarm.formattedTime()}?")
                    .setPositiveButton("Delete") { _, _ ->
                        deleteAlarm(alarm)
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
                true
            }

            alarmListView.addView(row)
        }
    }

    private fun deleteAlarm(alarm: AlarmItem) {
        AlarmScheduler.cancel(this, alarm.id)
        alarms.removeAll { it.id == alarm.id }
        AlarmStore.save(this, alarms)
        renderAlarms()
    }

    private fun attachSwipeToDelete(row: View, alarm: AlarmItem) {
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var swiping = false
        var crossedThreshold = false

        row.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    swiping = false
                    crossedThreshold = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!swiping && abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.4f) {
                        swiping = true
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    if (swiping) {
                        val width = v.width.coerceAtLeast(1)
                        v.translationX = dx
                        v.alpha = (1f - (abs(dx) / (width * 0.65f))).coerceIn(0.15f, 1f)
                        val past = abs(dx) > width * 0.35f
                        if (past && !crossedThreshold) {
                            crossedThreshold = true
                            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        } else if (!past) {
                            crossedThreshold = false
                        }
                        true
                    } else {
                        false
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (swiping) {
                        val dx = event.rawX - downX
                        val width = v.width.coerceAtLeast(1)
                        if (abs(dx) > width * 0.35f) {
                            val dir = if (dx > 0) 1f else -1f
                            v.animate()
                                .translationX(dir * width)
                                .alpha(0f)
                                .setDuration(160)
                                .withEndAction { deleteAlarm(alarm) }
                                .start()
                        } else {
                            v.animate()
                                .translationX(0f)
                                .alpha(1f)
                                .setDuration(160)
                                .start()
                        }
                        swiping = false
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
}
