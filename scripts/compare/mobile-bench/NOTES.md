## What was built

The app of `scripts/compare/desktop-bench` (shared `shared/records.json`, 1,000 rows), laid out for a phone: a
filter field (case-insensitive name contains), a scrolling list of names, and a detail screen opened by tapping a
row (name, email, company, city, notes) with a Back control. Release builds, each toolchain's own release defaults,
no hand tuning:

- **Codename One**: `cn1app-archetype` project, local Android build (`android-source` target, then `gradlew assembleRelease`, as `scripts/flutter-bench/app/build_apps.sh` does), `com.codename1.ui.List` over a `DefaultListModel`. R8 is on in the generated Gradle project. Default theme.
- **Jetpack Compose**: `LazyColumn`, Material 3, R8 and resource shrinking on, BOM 2024.12.01.
- **Flutter** 3.35.4: `ListView.builder`, Material, `flutter build apk --release --target-platform android-arm64`.
- **React Native** (current CLI template): new architecture and Hermes (template defaults), plain `FlatList`, arm64 only. The template ships with minify off for release, and that default was kept.
- **.NET MAUI**: not built, no .NET SDK on this machine (`dotnet` absent) and the Android workload is several GB; skipped rather than installed.

`build.sh` produces the four APKs, `bench.py` drives one emulator with `adb` only, `aggregate.py` writes this file and
`results.json`, `run.sh` does all of it.

## Method

- Emulator: Android 14 (API 34) google_apis arm64 image, 2 cores, 2 GB RAM, headless (`-no-window`, software GL). Numbers are from an emulator; only the ratios travel. All APKs signed with the debug key.
- Per round and app, in rotating order (interleaved): `am force-stop`, `echo 3 > /proc/sys/vm/drop_caches` (adb root), `am start -W` (TotalTime = cold start to the first drawn frame of the activity), 5 s idle, PSS (`dumpsys meminfo`, TOTAL PSS), 20 `input swipe` flings over the list, a tap on the filter field, 50 key events (25 times: type `a`, backspace, so every event changes the list), PSS again. The soft keyboard (Gboard) was disabled for the run: with it, its autocorrection rewrote the Compose field's text and the apps no longer saw the same input.
- APK size is the file; installed size is `du` of the app's `/data/app` directory (APK, native libraries and the odex/oat the runtime compiled) after the runs, and the data directory is listed separately.
- Scroll smoothness. `dumpsys gfxinfo` reports janky frames only for apps drawing through the HWUI view pipeline: Compose, React Native and Codename One's Android view show there, Flutter draws on its own surface and reports 0 frames. So the **comparable** figures are the SurfaceFlinger ones: `dumpsys SurfaceFlinger --latency <layer>` gives the present time of each of the last 128 frames of the app's layer, and the table reports the interval p90, p99 and the share of intervals longer than 1.5 refresh periods (16.7 ms), pauses between swipes dropped. SurfaceFlinger keeps only the last 128 presents, so the history is cleared before each swipe and read 1.0 s and 2.6 s after it, the two reads unioned by timestamp, because Codename One's fling runs longer than the 128-frame ring (no app presents frames while idle). Codename One's longer fling also reaches the end of the 1,000 rows at about the 16th swipe, after which its swipes are short overscrolls, and the intervals of all 20 swipes are pooled. The row "swipes 4-20" leaves out the first three flings after the cold start, where JIT and first-draw warmup land (an earlier version read it once after the 20th swipe, which measured only the last fling or two: always 126 intervals, one slow frame = 0.8 points, and React Native's 0.0 was that sample). The gfxinfo row is kept for the three apps it covers.
- Lines of application code: non-blank, non-comment lines of the one source file each app needs (Gradle/Maven/pubspec files and generated scaffolding not counted).

## Limits, read before quoting

- Emulator with software rendering, one device image, 5 rounds. Frame pacing on swiftshader says little about a phone's GPU; it compares how much work each toolkit asks of the same renderer.
- `am start -W` ends when the activity's first frame is drawn. Flutter and React Native may draw a first frame (splash or blank) before their content; this is the same definition the Flutter comparison in `scripts/flutter-bench` uses, and it is not a time-to-content measure.
- The apps are not pixel identical: each uses its toolkit's default list row and Material (or, for Codename One, the archetype's default) theme, so the row heights differ and a swipe scrolls a different number of rows. The Codename One default `List` renderer numbers its rows.
- PSS of a Codename One or Compose app is the app's process alone. Flutter and React Native also load their engines inside the app's process, which is counted.
- Compose's APK carries `lib/*` entries (AndroidX graphics-path) for four ABIs; the other APKs are arm64 only or Java only. Codename One's APK has no native libraries.
- Not measured: battery, a real device, iOS, MAUI, startup with Baseline Profiles (none of the apps ships one), Play-delivered (split) sizes.
