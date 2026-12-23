# Mobile app benchmark: Codename One vs Jetpack Compose vs Flutter vs React Native

Where Codename One is ahead (ratio = other / Codename One, so above 1 is a Codename One win; differences under 5% left out):

- APK size (MB): Codename One 2.0 against Flutter 15.7 (8.04x)
- APK size (MB): Codename One 2.0 against React Native 18.7 (9.55x)
- Installed code dir, incl. odex/oat (MB): Codename One 4.3 against Flutter 15.6 (3.63x)
- Installed code dir, incl. odex/oat (MB): Codename One 4.3 against React Native 29.5 (6.87x)
- App data dir after the runs (MB): Codename One 0.2 against Jetpack Compose 0.4 (2.44x)
- App data dir after the runs (MB): Codename One 0.2 against Flutter 0.2 (1.12x)
- App data dir after the runs (MB): Codename One 0.2 against React Native 0.6 (3.74x)
- Cold start, am start -W TotalTime (ms): Codename One 296.0 against Flutter 760.0 (2.57x)
- PSS at idle (MB): Codename One 27.2 against Flutter 76.6 (2.82x)
- PSS at idle (MB): Codename One 27.2 against React Native 69.6 (2.56x)
- PSS after 50 filters (MB): Codename One 35.2 against Jetpack Compose 38.4 (1.09x)
- PSS after 50 filters (MB): Codename One 35.2 against Flutter 81.4 (2.31x)
- PSS after 50 filters (MB): Codename One 35.2 against React Native 136.6 (3.88x)
- Scroll: frames over 1.5x the refresh period (%): Codename One 4.8 against Flutter 7.1 (1.50x)

Where it is behind, with the measured distance:

- APK size (MB): Codename One 2.0 against Jetpack Compose 1.1 (Jetpack Compose is 1.86x lower)
- Installed code dir, incl. odex/oat (MB): Codename One 4.3 against Jetpack Compose 2.8 (Jetpack Compose is 1.53x lower)
- Scroll: frame interval p99, SurfaceFlinger (ms): Codename One 36.2 against Jetpack Compose 32.8 (Jetpack Compose is 1.10x lower)
- Scroll: frame interval p99, SurfaceFlinger (ms): Codename One 36.2 against React Native 19.1 (React Native is 1.89x lower)
- Scroll: frames over 1.5x the refresh period (%): Codename One 4.8 against Jetpack Compose 1.6 (Jetpack Compose is 3.00x lower)
- Scroll: janky frames, gfxinfo (%) [n/a for Flutter]: Codename One 5.2 against Jetpack Compose 3.0 (Jetpack Compose is 1.74x lower)
- Scroll: janky frames, gfxinfo (%) [n/a for Flutter]: Codename One 5.2 against React Native 0.6 (React Native is 8.90x lower)
- Application code (non-blank, non-comment lines): Codename One 67.0 against Jetpack Compose 40.0 (Jetpack Compose is 1.68x lower)
- Application code (non-blank, non-comment lines): Codename One 67.0 against Flutter 59.0 (Flutter is 1.14x lower)
- Application code (non-blank, non-comment lines): Codename One 67.0 against React Native 29.0 (React Native is 2.31x lower)

## Medians over 5 interleaved rounds, (min-max) in brackets

| Metric | Codename One | Jetpack Compose | Flutter | React Native | Jetpack Compose / CN1 | Flutter / CN1 | React Native / CN1 |
|---|---|---|---|---|---|---|---|
| APK size (MB) | 2.0 | 1.1 | 15.7 | 18.7 | 0.54x | 8.04x | 9.55x |
| Installed code dir, incl. odex/oat (MB) | 4.3 | 2.8 | 15.6 | 29.5 | 0.65x | 3.63x | 6.87x |
| App data dir after the runs (MB) | 0.2 | 0.4 | 0.2 | 0.6 | 2.44x | 1.12x | 3.74x |
| Cold start, am start -W TotalTime (ms) | 296.0 (275.0-376.0) | 307.0 (257.0-362.0) | 760.0 (640.0-894.0) | 310.0 (288.0-512.0) | 1.04x | 2.57x | 1.05x |
| PSS at idle (MB) | 27.2 (27.2-27.4) | 28.5 (28.2-29.5) | 76.6 (73.3-77.2) | 69.6 (69.4-71.6) | 1.05x | 2.82x | 2.56x |
| PSS after 50 filters (MB) | 35.2 (34.0-36.8) | 38.4 (37.2-40.6) | 81.4 (80.7-83.4) | 136.6 (125.6-140.6) | 1.09x | 2.31x | 3.88x |
| Scroll: frame interval p90, SurfaceFlinger (ms) | 17.7 (17.2-18.7) | 17.2 (17.1-17.6) | 18.0 (17.8-31.1) | 17.5 (17.2-17.6) | 0.97x | 1.02x | 0.99x |
| Scroll: frame interval p99, SurfaceFlinger (ms) | 36.2 (33.4-44.7) | 32.8 (18.4-33.8) | 34.4 (33.8-53.9) | 19.1 (18.0-23.1) | 0.91x | 0.95x | 0.53x |
| Scroll: frames over 1.5x the refresh period (%) | 4.8 (1.6-7.1) | 1.6 (0.8-4.0) | 7.1 (6.3-21.4) | 0.0 (0.0-0.8) | 0.33x | 1.50x | 0.00x |
| Scroll: janky frames, gfxinfo (%) [n/a for Flutter] | 5.2 (4.3-8.7) | 3.0 (0.9-4.2) | n/a | 0.6 (0.3-0.6) | 0.58x | n/a | 0.11x |
| Application code (non-blank, non-comment lines) | 67.0 | 40.0 | 59.0 | 29.0 | 0.60x | 0.88x | 0.43x |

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
- Scroll smoothness. `dumpsys gfxinfo` reports janky frames only for apps drawing through the HWUI view pipeline: Compose, React Native and Codename One's Android view show there, Flutter draws on its own surface and reports 0 frames. So the **comparable** figures are the SurfaceFlinger ones: `dumpsys SurfaceFlinger --latency <layer>` gives the present time of each of the last 128 frames of the app's layer, and the table reports the interval p90, p99 and the share of intervals longer than 1.5 refresh periods (16.7 ms), pauses between swipes dropped. The gfxinfo row is kept for the three apps it covers. 128 frames is the tail of the 20 flings, not all of them.
- Lines of application code: non-blank, non-comment lines of the one source file each app needs (Gradle/Maven/pubspec files and generated scaffolding not counted).

## Limits, read before quoting

- Emulator with software rendering, one device image, 5 rounds. Frame pacing on swiftshader says little about a phone's GPU; it compares how much work each toolkit asks of the same renderer.
- `am start -W` ends when the activity's first frame is drawn. Flutter and React Native may draw a first frame (splash or blank) before their content; this is the same definition the Flutter comparison in `scripts/flutter-bench` uses, and it is not a time-to-content measure.
- The apps are not pixel identical: each uses its toolkit's default list row and Material (or, for Codename One, the archetype's default) theme, so the row heights differ and a swipe scrolls a different number of rows. The Codename One default `List` renderer numbers its rows.
- PSS of a Codename One or Compose app is the app's process alone. Flutter and React Native also load their engines inside the app's process, which is counted.
- Compose's APK carries `lib/*` entries (AndroidX graphics-path) for four ABIs; the other APKs are arm64 only or Java only. Codename One's APK has no native libraries.
- Not measured: battery, a real device, iOS, MAUI, startup with Baseline Profiles (none of the apps ships one), Play-delivered (split) sizes.
