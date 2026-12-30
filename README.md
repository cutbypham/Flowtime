# tiny-clock

Super simple, tiny, pure black-and-white OLED clock app for Android.

> **60.87 KB.** Wakes you up without waking up half your RAM. #1 class (~50x smaller than Fossify Clock).

<p align="center">
  <img src="docs/screenshot.png" width="240" alt="tiny-clock app screenshot" />
</p>

## Features
- **Single-screen layout** — everything at a glance, zero navigation bloat
- **Pure OLED `#000000` black & white** — no colors, no shadows, no gradients
- **Live clock** — native `TextClock` (tap to toggle seconds)
- **Countdown** — quick-click presets (`1m`, `5m`, `10m`, `15m`, `25m`, `30m`, `1h`), tap digits for custom duration
- **Timer (Stopwatch)** — lap splits and reset, zero CPU when idle
- **Alarms** — inline list with ON/OFF toggle, tap time/label to edit, long-press to delete, `AlarmManager.setAlarmClock()` for exact Doze wake-up
- **Zero dependencies** — pure Kotlin + Android framework APIs for a tiny APK and instant cold start

## Build & Install
Requires JDK 17 and Android SDK 35.

```bash
gradle assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## License
MIT © [cutbypham](https://github.com/cutbypham)
