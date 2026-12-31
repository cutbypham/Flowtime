<div align="center">
  <img src="docs/icon.svg" width="84" height="84" alt="tiny-clock icon" />
  <h1>tiny-clock</h1>
  <p><b>A super simple, tiny, pure black-and-white OLED clock app for Android.</b></p>
  <blockquote><b>60.87 KB.</b> Wakes you up without waking up half your RAM. #1 class (~50x smaller than Fossify Clock).</blockquote>
</div>

## Screenshot

<p align="center">
  <img src="docs/screenshot.png" width="240" alt="tiny-clock app screenshot" />
</p>

## Why tiny-clock?

- **Single-screen layout:** everything at a glance with zero navigation bloat.
  *(I tried writing a joke about time, but you guys didn't like it.)*
- **Pure OLED `#000000` black & white:** no colors, no shadows, no gradients.
- **Live clock:** native `TextClock` (tap to toggle seconds).
- **Countdown:** quick presets (`1m`, `5m`, `10m`, `15m`, `25m`, `30m`, `1h`), or tap the digits for a custom duration.
- **Timer (Stopwatch):** lap splits and reset, using zero CPU when idle.
- **Alarms:** inline list with ON/OFF toggle, tap time/label to edit, hold-to-delete, and `AlarmManager.setAlarmClock()` for exact Doze wake-up.
  *(Unfortunately, hitting snooze five times is still a hardware feature.)*
- **Tactile & zero deps:** pure Kotlin + Android framework APIs with subtle haptic feedback on buttons, presets, and the wheel picker.

## Build & Install

Requires JDK 17 and Android SDK 35.

```bash
gradle assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## License

MIT © [cutbypham](https://github.com/cutbypham)
