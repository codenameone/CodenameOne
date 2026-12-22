# iOS app benchmark: Codename One vs SwiftUI vs Flutter vs React Native

The list-filter-form app of `scripts/compare/mobile-bench` (same `records.json`, 1,000 rows, filter field, list, detail screen), as Release builds on one iOS simulator. SwiftUI is the native baseline. Numbers come from an Apple-silicon Mac host simulator, not a phone: only the ratios travel.

Headline: Codename One is smaller than Flutter (1.25x app, 1.37x .ipa-equivalent) and React Native (1.19x app, ties on zip), uses 1.61x less memory at idle and 1.35x less after 50 filters than React Native, and starts 1.23x faster than SwiftUI to its first frame. It loses to the native SwiftUI baseline on size (a 12 MB runtime against a 0.3 MB app that links the system's), on memory after filtering (82 against 54 MB), and on lines of code.

Where Codename One is ahead (other / Codename One, above 1 is a win; under 5% left out):

- App size, device Release, unsigned (MB): Codename One 12.0 against Flutter 15.0 (1.25x)
- App size, device Release, unsigned (MB): Codename One 12.0 against React Native 14.3 (1.19x)
- .ipa-equivalent zip (MB): Codename One 4.6 against Flutter 6.3 (1.37x)
- Cold start to first frame, host marker (ms): Codename One 731.8 against SwiftUI 901.6 (1.23x)
- Physical footprint at idle (MB): Codename One 46.0 against React Native 74.0 (1.61x)
- Physical footprint after 50 filters (MB): Codename One 82.0 against React Native 111.0 (1.35x)

Where it is behind:

- App size, device Release, unsigned (MB): Codename One 12.0 against SwiftUI 0.3 (SwiftUI is 36.84x lower)
- .ipa-equivalent zip (MB): Codename One 4.6 against SwiftUI 41 KB (SwiftUI is 112.19x lower)
- Physical footprint after 50 filters (MB): Codename One 82.0 against SwiftUI 54.0 (SwiftUI is 1.52x lower)
- Application code (non-blank, non-comment, non-import lines): Codename One 78.0 against SwiftUI 50.0 (SwiftUI is 1.56x lower)
- Application code (non-blank, non-comment, non-import lines): Codename One 78.0 against Flutter 56.0 (Flutter is 1.39x lower)
- Application code (non-blank, non-comment, non-import lines): Codename One 78.0 against React Native 39.0 (React Native is 2.00x lower)

## Medians over interleaved rounds, (min-max)

| Metric | Codename One | SwiftUI | Flutter | React Native | SwiftUI / CN1 | Flutter / CN1 | React Native / CN1 |
|---|---|---|---|---|---|---|---|
| App size, device Release, unsigned (MB) | 12.0 | 0.3 | 15.0 | 14.3 | 0.03x | 1.25x | 1.19x |
| .ipa-equivalent zip (MB) | 4.6 | 0.0 | 6.3 | 4.8 | 0.01x | 1.37x | 1.04x |
| Cold start to first frame, host marker (ms) | 731.8 (716.3-744.0) | 901.6 (884.9-919.1) | n/a | 762.0 (749.4-776.3) | 1.23x | n/a | 1.04x |
| Physical footprint at idle (MB) | 46.0 (46.0-47.0) | 48.0 (48.0-50.0) | n/a | 74.0 (71.0-77.0) | 1.04x | n/a | 1.61x |
| Physical footprint after 50 filters (MB) | 82.0 (82.0-83.0) | 54.0 (51.0-55.0) | n/a | 111.0 (103.0-117.0) | 0.66x | n/a | 1.35x |
| Application code (non-blank, non-comment, non-import lines) | 78.0 | 50.0 | 56.0 | 39.0 | 0.64x | 0.72x | 0.50x |

## What was built

- **Codename One**: `cn1app-archetype` project, Xcode project generated locally (`ios-source`, no build server), `xcodebuild` Release. `com.codename1.ui.List` over a `DefaultListModel`, default theme (as the Android bench).
- **SwiftUI**: `NavigationStack`, `List` and `.searchable`, `xcodegen` project, Release.
- **Flutter** 3.35.4: `ListView.builder`, Material, `flutter build ios --release --no-codesign`. The template's iOS 13 deployment target was raised to 15 (Xcode 27 no longer supports 13).
- **React Native** 0.89 (new architecture, Hermes, template defaults, plain `FlatList`), CocoaPods, Release.
- `build.sh` builds, `bench.py` drives the simulator with `xcrun simctl` only, `aggregate.py` writes `table.md` and `results.json`, `run.sh` does all of it. Raw runs: `build/runs.jsonl` (not committed), medians in `results.json`.

## Method

- **Sizes** are the unsigned, stripped device (`iphoneos`) `.app` directory, one architecture (arm64), and the same `.app` zipped under `Payload/` (what an `.ipa` is). Simulator builds are not used for size.
- **Runs**: one simulator booted once (iPhone 17 Pro), simulator Release builds (arm64), 5 rounds in rotating order after one warm-up launch per app. Per launch: `simctl terminate`, `simctl launch`, then the same marker in every arm: the app does an HTTP GET to a host listener at its first frame (Codename One: after the form's show event; SwiftUI: `onAppear` on the next main-queue turn; React Native: first `onLayout`). Cold start is host-clock time from just before `simctl launch` to the arrival of that call, so it contains the `simctl` launch overhead (constant across arms) and the one local HTTP call.
- **Memory**: `footprint -p <pid>` (physical footprint, reported in whole MB by that tool) 4 s after first frame (idle), then the app's held second call is released and it changes the filter text 50 times (`a`, empty, `a`, ... every 15 ms, driven in-app, identical per arm), and the footprint is read again 2 s after its `done` call. No deep link or launch argument is used, the host's held call is the trigger.
- **Lines of code**: non-blank, non-comment, non-import lines of the one app source file; the Codename One count includes the benchmark's host-call code, as every arm's does.

## Limits, read before quoting

- **Flutter has size only.** The Flutter tool refuses `flutter build ios --simulator --release` (Dart cannot AOT-compile for the simulator). A debug-engine run would compare a JIT against three release builds, so it was not made. Needs a device.
- Simulator, not a device: no battery, no real GPU, no real storage. Cold start is not a true cold start: the OS file cache cannot be dropped without root, so every launch after the first is warm on disk.
- Whole-MB footprint granularity: differences of 1 MB are noise. Frame pacing and scroll smoothness were not measured on iOS (the Android bench used SurfaceFlinger; there is no equivalent without Instruments/GUI).
- The cold-start gap to React Native (4%) is inside the 5% the table ignores and within the run-to-run spread; only the SwiftUI gap is a result. SwiftUI's start includes decoding the JSON on the main thread in `onAppear`, as the other arms parse theirs before first frame.
- The simulator `.app` sizes are not used, and the Codename One simulator binary carries an x86_64 slice the build adds regardless of `ARCHS`.
- Codename One came from the 8.0-SNAPSHOT in another checkout's `maven/.m2-repo` (this worktree had none), so the numbers are for that snapshot's iOS port.
- Port 8765 was taken by an unrelated process on the host, so the harness uses 18765.
- Not measured: Android-style scroll smoothness, MAUI/Kotlin Multiplatform, device runs, TestFlight-processed (thinned) sizes.
