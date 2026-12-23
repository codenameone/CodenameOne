> Scroll rerun, 2026-12-20, for the scroll rows only (start, memory and size are quoted from `../RESULTS.md`, the quieter
> 2026-12-16 run). Device: emulator `cn1Api34Arm` (sdk_gphone64_arm64, API 34, arm64, headless, software GL). Host 1-minute
> load average 11.95 to 71.24 across the 24 runs, recorded per run in `runs.jsonl` (`host_load`). The cold-start and
> memory figures below were taken under that load and are not the ones quoted. Wide round-to-round spread on slow
> frames: Compose 1.8-19.9%, Flutter 20.5-87.9%.

# Mobile app benchmark: Codename One vs Jetpack Compose vs Flutter vs React Native

Where Codename One is ahead (ratio = other / Codename One, so above 1 is a Codename One win; differences under 5% left out):

- APK size (MB): Codename One 2.0 against Flutter 15.7 (8.04x)
- APK size (MB): Codename One 2.0 against React Native 18.7 (9.55x)
- Installed code dir, incl. odex/oat (MB): Codename One 4.3 against Flutter 15.6 (3.63x)
- Installed code dir, incl. odex/oat (MB): Codename One 4.3 against React Native 29.5 (6.87x)
- App data dir after the runs (MB): Codename One 0.2 against Jetpack Compose 0.4 (2.44x)
- App data dir after the runs (MB): Codename One 0.2 against Flutter 0.2 (1.16x)
- App data dir after the runs (MB): Codename One 0.2 against React Native 0.6 (3.72x)
- Cold start, am start -W TotalTime (ms): Codename One 699.0 against Flutter 2384.5 (3.41x)
- PSS at idle (MB): Codename One 27.1 against Flutter 75.2 (2.77x)
- PSS at idle (MB): Codename One 27.1 against React Native 69.4 (2.56x)
- PSS after 50 filters (MB): Codename One 35.5 against Jetpack Compose 39.7 (1.12x)
- PSS after 50 filters (MB): Codename One 35.5 against Flutter 82.5 (2.33x)
- PSS after 50 filters (MB): Codename One 35.5 against React Native 178.2 (5.02x)
- Scroll: frame interval p90, SurfaceFlinger (ms): Codename One 25.0 against Jetpack Compose 28.4 (1.14x)
- Scroll: frame interval p90, SurfaceFlinger (ms): Codename One 25.0 against Flutter 41.6 (1.67x)
- Scroll: frame interval p99, SurfaceFlinger (ms): Codename One 49.3 against Jetpack Compose 59.5 (1.21x)
- Scroll: frame interval p99, SurfaceFlinger (ms): Codename One 49.3 against Flutter 84.4 (1.71x)
- Scroll: frame interval p99, SurfaceFlinger (ms): Codename One 49.3 against React Native 53.0 (1.07x)
- Scroll: frames over 1.5x the refresh period (%): Codename One 10.0 against Jetpack Compose 13.3 (1.32x)
- Scroll: frames over 1.5x the refresh period (%): Codename One 10.0 against Flutter 37.2 (3.70x)
- Scroll: frames over 1.5x the refresh period, swipes 4-20 (%): Codename One 9.5 against Jetpack Compose 13.4 (1.41x)
- Scroll: frames over 1.5x the refresh period, swipes 4-20 (%): Codename One 9.5 against Flutter 40.1 (4.22x)
- Scroll: janky frames, gfxinfo (%) [n/a for Flutter]: Codename One 10.5 against Jetpack Compose 19.0 (1.81x)
- Scroll: janky frames, gfxinfo (%) [n/a for Flutter]: Codename One 10.5 against React Native 11.5 (1.10x)

Where it is behind, with the measured distance:

- APK size (MB): Codename One 2.0 against Jetpack Compose 1.1 (Jetpack Compose is 1.86x lower)
- Installed code dir, incl. odex/oat (MB): Codename One 4.3 against Jetpack Compose 2.8 (Jetpack Compose is 1.53x lower)
- Cold start, am start -W TotalTime (ms): Codename One 699.0 against Jetpack Compose 517.0 (Jetpack Compose is 1.35x lower)
- Scroll: frames over 1.5x the refresh period (%): Codename One 10.0 against React Native 9.1 (React Native is 1.11x lower)
- Scroll: frames over 1.5x the refresh period, swipes 4-20 (%): Codename One 9.5 against React Native 8.0 (React Native is 1.20x lower)
- Application code (non-blank, non-comment lines): Codename One 67.0 against Jetpack Compose 40.0 (Jetpack Compose is 1.68x lower)
- Application code (non-blank, non-comment lines): Codename One 67.0 against Flutter 59.0 (Flutter is 1.14x lower)
- Application code (non-blank, non-comment lines): Codename One 67.0 against React Native 29.0 (React Native is 2.31x lower)

## Medians over 6 interleaved rounds, (min-max) in brackets

| Metric | Codename One | Jetpack Compose | Flutter | React Native | Jetpack Compose / CN1 | Flutter / CN1 | React Native / CN1 |
|---|---|---|---|---|---|---|---|
| APK size (MB) | 2.0 | 1.1 | 15.7 | 18.7 | 0.54x | 8.04x | 9.55x |
| Installed code dir, incl. odex/oat (MB) | 4.3 | 2.8 | 15.6 | 29.5 | 0.65x | 3.63x | 6.87x |
| App data dir after the runs (MB) | 0.2 | 0.4 | 0.2 | 0.6 | 2.44x | 1.16x | 3.72x |
| Cold start, am start -W TotalTime (ms) | 699.0 (484.0-1941.0) | 517.0 (351.0-1273.0) | 2384.5 (1174.0-4259.0) | 665.0 (482.0-1461.0) | 0.74x | 3.41x | 0.95x |
| PSS at idle (MB) | 27.1 (25.8-27.4) | 28.3 (26.9-28.6) | 75.2 (70.8-76.5) | 69.4 (66.9-70.4) | 1.04x | 2.77x | 2.56x |
| PSS after 50 filters (MB) | 35.5 (34.2-38.4) | 39.7 (36.1-41.3) | 82.5 (77.2-84.8) | 178.2 (120.8-198.3) | 1.12x | 2.33x | 5.02x |
| Scroll: frame interval p90, SurfaceFlinger (ms) | 25.0 (22.7-40.9) | 28.4 (17.4-33.6) | 41.6 (33.0-103.5) | 24.1 (17.5-31.2) | 1.14x | 1.67x | 0.96x |
| Scroll: frame interval p99, SurfaceFlinger (ms) | 49.3 (39.4-85.1) | 59.5 (33.6-87.7) | 84.4 (63.1-177.0) | 53.0 (24.9-59.1) | 1.21x | 1.71x | 1.07x |
| Scroll: frames over 1.5x the refresh period (%) | 10.0 (7.1-28.7) | 13.3 (1.8-20.0) | 37.2 (21.7-88.8) | 9.1 (1.0-17.3) | 1.32x | 3.70x | 0.90x |
| Scroll: frames over 1.5x the refresh period, swipes 4-20 (%) | 9.5 (6.6-29.7) | 13.4 (1.8-19.9) | 40.1 (20.5-87.9) | 8.0 (1.0-15.1) | 1.41x | 4.22x | 0.84x |
| Scroll: janky frames, gfxinfo (%) [n/a for Flutter] | 10.5 (7.0-29.4) | 19.0 (7.6-28.2) | n/a | 11.5 (3.3-18.4) | 1.81x | n/a | 1.10x |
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
- Scroll smoothness. `dumpsys gfxinfo` reports janky frames only for apps drawing through the HWUI view pipeline: Compose, React Native and Codename One's Android view show there, Flutter draws on its own surface and reports 0 frames. So the **comparable** figures are the SurfaceFlinger ones: `dumpsys SurfaceFlinger --latency <layer>` gives the present time of each of the last 128 frames of the app's layer, and the table reports the interval p90, p99 and the share of intervals longer than 1.5 refresh periods (16.7 ms), pauses between swipes dropped. SurfaceFlinger keeps only the last 128 presents, so the history is cleared before each swipe and read 1.0 s and 2.6 s after it, the two reads unioned by timestamp, because Codename One's fling runs longer than the 128-frame ring (no app presents frames while idle). Codename One's longer fling also reaches the end of the 1,000 rows at about the 16th swipe, after which its swipes are short overscrolls, and the intervals of all 20 swipes are pooled. The row "swipes 4-20" leaves out the first three flings after the cold start, where JIT and first-draw warmup land (an earlier version read it once after the 20th swipe, which measured only the last fling or two: always 126 intervals, one slow frame = 0.8 points, and React Native's 0.0 was that sample). The gfxinfo row is kept for the three apps it covers.
- Lines of application code: non-blank, non-comment lines of the one source file each app needs (Gradle/Maven/pubspec files and generated scaffolding not counted).

## Limits, read before quoting

- Emulator with software rendering, one device image, 5 rounds. Frame pacing on swiftshader says little about a phone's GPU; it compares how much work each toolkit asks of the same renderer.
- `am start -W` ends when the activity's first frame is drawn. Flutter and React Native may draw a first frame (splash or blank) before their content; this is the same definition the Flutter comparison in `scripts/flutter-bench` uses, and it is not a time-to-content measure.
- The apps are not pixel identical: each uses its toolkit's default list row and Material (or, for Codename One, the archetype's default) theme, so the row heights differ and a swipe scrolls a different number of rows. The Codename One default `List` renderer numbers its rows.
- PSS of a Codename One or Compose app is the app's process alone. Flutter and React Native also load their engines inside the app's process, which is counted.
- Compose's APK carries `lib/*` entries (AndroidX graphics-path) for four ABIs; the other APKs are arm64 only or Java only. Codename One's APK has no native libraries.
- Not measured: battery, a real device, iOS, MAUI, startup with Baseline Profiles (none of the apps ships one), Play-delivered (split) sizes.
