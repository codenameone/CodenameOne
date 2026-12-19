# Desktop app benchmark: Codename One against eight other ways to build the same app

The app is one window with 1,000 bundled records, a filter field and a detail pane, written idiomatically in each stack.
Codename One is the native Linux desktop build (ParparVM to C), not a JVM. Ratios below are medians over 5 interleaved rounds.

## Where Codename One wins

- **Memory against every runtime that ships its own engine.** Idle PSS 40.4 MB against Electron 260.4 (6.4x), Tauri 288.7 (7.1x), Flutter 207.4 (5.1x), JavaFX 187.1 (4.6x), Fyne 102.2 (2.5x), Avalonia 75.3 (1.9x, native AOT) and Swing 74.2 (1.8x). After 50 filters, each drawn before the next, it holds 54.3 MB against Electron 358.3, Tauri 317.5, Flutter 224.3, JavaFX 205.5, Fyne 106.6, Swing 102.1 and Avalonia 82.0.
- **Size against everything except Tauri.** 7.9 MB unpacked (2.8 MB gzipped) against Fyne 21.0 and Flutter 21.4 (2.7x), Avalonia 32.3 (4.1x), Qt 56.0 with its libraries bundled (7.1x), Swing 58.8 (7.5x), JavaFX 66.2 (8.4x), Electron 276.5 (35x). Swing and JavaFX are jlink'd runtimes in a jpackage app image, already stripped.
- **One process and almost no idle burn.** One process like every native arm (Electron 6, Tauri 3). Idle CPU 0.3% of a core; Tauri measured 65% (software-GL repainting) and JavaFX 2%.
- **Start against the engine-carrying stacks.** Cold start 227 ms against Electron 1,394, Tauri 1,079, JavaFX 987, Swing 567 and Flutter 519.

## Where Codename One loses

- **Qt 6 uses less memory:** 27.3 MB PSS idle against 40.4 (0.7x), and 27.4 after the filters against 54.3 (0.5x). smaps puts code and libraries at about 22 to 24 MB file-backed for both; the gap is Codename One's private anonymous memory (its garbage-collected object heap and thread stacks), where Qt's C++ widgets reuse memory they already allocated.
- **Qt starts faster:** 197 ms cold against 227, and 48 ms warm against 120. Fyne (114 ms) and Avalonia (118 ms) also edge it on warm start.
- **Tauri is smaller:** 4.1 MB unpacked against 7.9 (0.5x), 1.3 MB gzipped against 2.8 (0.5x). It relies on the system WebKitGTK, which is not counted, but neither is Codename One's GTK.
- **More source lines.** 152 non-blank lines against 52 (Tauri) to 112 (Avalonia). The counts include each arm's benchmark driver; the Codename One app also parses its own JSON and wires its own list model, where the others lean on a JSON library or the web platform.

## What distorts these numbers

- **The host was shared.** Other jobs ran on the 12 vCPU podman machine during the run, so start times and idle CPU carry noise that memory and size do not; memory and size repeat to within 1 MB.
- **Xvfb with software GL.** Flutter, Fyne, JavaFX (its Prism pipeline falls back to software) and Tauri render on the CPU. That costs them start time and idle CPU (Tauri's 118% is repainting under software rendering) and may flatter or hurt them differently on a real GPU. Codename One and Qt draw with the CPU anyway, so this setup favors them.
- **First-frame markers are not identical.** Swing: first `paint` of the content pane. JavaFX: second pulse after show. Qt: first `paintEvent`. Fyne: first draw of a 1x1 raster in the layout. Avalonia: second animation frame after open. Flutter: second post-frame callback after the list loads. Codename One: first form paint. Each is before the pixels reach the X server.

## Medians over 5 interleaved rounds

Each cell is the median. The second table divides each arm by Codename One (1.0x; above 1 is worse than Codename One).

| Metric | Codename One | Electron | Tauri | Swing | JavaFX | Qt 6 | Fyne | Avalonia | Flutter |
|---|---|---|---|---|---|---|---|---|---|
| Unpacked size (MB) | 7.9 | 276.5 | 4.1 | 58.8 | 66.2 | 56.0 | 21.0 | 32.3 | 21.4 |
| Compressed .tar.gz (MB) | 2.8 | 106.3 | 1.3 | 34.5 | 41.0 | 22.2 | 9.9 | 12.6 | 8.6 |
| Cold start to first frame (ms) | 227.0 | 1394.0 | 1079.0 | 567.0 | 987.0 | 197.0 | 277.0 | 345.0 | 519.0 |
| Warm start to first frame (ms) | 120.0 | 337.0 | 431.0 | 282.0 | 500.0 | 48.0 | 114.0 | 118.0 | 157.0 |
| Idle PSS, whole app (MB) | 40.4 | 260.4 | 288.7 | 74.2 | 187.1 | 27.3 | 102.2 | 75.3 | 207.4 |
| Idle RSS, whole app (MB) | 44.1 | 521.5 | 450.6 | 75.3 | 211.6 | 30.5 | 125.0 | 97.2 | 231.6 |
| PSS after 50 filters (MB) | 54.3 | 358.3 | 317.5 | 102.1 | 205.5 | 27.4 | 106.6 | 82.0 | 224.3 |
| RSS after 50 filters (MB) | 58.0 | 621.9 | 479.4 | 103.2 | 230.0 | 30.7 | 129.5 | 103.9 | 248.6 |
| Idle CPU (% of one core) | 0.33 | 0.00 | 64.94 | 0.33 | 2.00 | 0.00 | 0.67 | 0.00 | 0.00 |
| Processes | 1.0 | 6.0 | 3.0 | 1.0 | 1.0 | 1.0 | 1.0 | 1.0 | 1.0 |
| App source (non-blank lines) | 152 | 94 | 52 | 110 | 111 | 99 | 96 | 112 | 80 |

| Ratio to Codename One | Codename One | Electron | Tauri | Swing | JavaFX | Qt 6 | Fyne | Avalonia | Flutter |
|---|---|---|---|---|---|---|---|---|---|
| Unpacked size (MB) | 1.0x | 35.1x | 0.5x | 7.5x | 8.4x | 7.1x | 2.7x | 4.1x | 2.7x |
| Compressed .tar.gz (MB) | 1.0x | 38.2x | 0.5x | 12.4x | 14.8x | 8.0x | 3.6x | 4.5x | 3.1x |
| Cold start to first frame (ms) | 1.0x | 6.1x | 4.8x | 2.5x | 4.3x | 0.9x | 1.2x | 1.5x | 2.3x |
| Warm start to first frame (ms) | 1.0x | 2.8x | 3.6x | 2.4x | 4.2x | 0.4x | 0.9x | 1.0x | 1.3x |
| Idle PSS, whole app (MB) | 1.0x | 6.4x | 7.1x | 1.8x | 4.6x | 0.7x | 2.5x | 1.9x | 5.1x |
| Idle RSS, whole app (MB) | 1.0x | 11.8x | 10.2x | 1.7x | 4.8x | 0.7x | 2.8x | 2.2x | 5.2x |
| PSS after 50 filters (MB) | 1.0x | 6.6x | 5.8x | 1.9x | 3.8x | 0.5x | 2.0x | 1.5x | 4.1x |
| RSS after 50 filters (MB) | 1.0x | 10.7x | 8.3x | 1.8x | 4.0x | 0.5x | 2.2x | 1.8x | 4.3x |
| Idle CPU (% of one core) | 1.0x | 0.0x | 196.8x | 1.0x | 6.1x | 0.0x | 2.0x | 0.0x | 0.0x |
| Processes | 1.0x | 6.0x | 3.0x | 1.0x | 1.0x | 1.0x | 1.0x | 1.0x | 1.0x |
| App source (non-blank lines) | 1.0x | 0.6x | 0.3x | 0.7x | 0.7x | 0.7x | 0.6x | 0.7x | 0.5x |

Min-max per metric is in results.json. Errors: 0 runs.

## Notes and limits

- Host: Apple silicon Mac, podman machine (12 vCPU, 48 GiB), arm64 Debian bookworm, Xvfb 1280x800, software GL. Only the ratios travel. Caches for cold runs are dropped in the VM before each cold run.
- Method follows scripts/embedded/bench/run.sh: PSS and RSS from smaps_rollup summed over the app's whole process tree. Cold and warm start come from separate runs; memory columns are from the warm runs. Idle CPU is utime+stime over 3 s starting 2 s after the first frame.
- Sizes: the unpacked application directory (or executable) and its .tar.gz. Codename One, Tauri, Fyne and Flutter rely on system GTK (and WebKitGTK for Tauri), X11 and libc, not counted. Qt is counted with libQt6Core, Gui, Widgets, ICU and the xcb platform plugin copied beside the binary (as windeployqt would); the Qt binary alone is small. No installer is built for any arm.
- Swing and JavaFX: Temurin 21, runtime from jlink (`java.desktop`, plus `javafx.controls` from OpenJFX 22.0.2 on Maven Central, natives copied into the runtime's lib), wrapped by `jpackage --type app-image`. OpenJFX 17 and 21 have no aarch64 jars on Maven Central and 17.0.20 needs a newer glibc than Debian bookworm, hence 22.0.2.
- Avalonia 11.2.3 on .NET 8 was published with native AOT (mode.txt in the image said `aot`). Flutter is the stable channel `flutter build linux --release`. Fyne 2.5.4 on Go 1.23 with `-s -w`. Qt 6.4 from Debian, Release.
- The older three arms (Codename One, Electron, Tauri) were copied from the original image into `Containerfile.arms`'s runtime stage; the app binaries are unchanged. This run's runtime is a fresh `debian:bookworm` plus apt packages, not the previous image, so the older arms' numbers differ slightly from the earlier table (mostly start times; memory matches within 1 MB).
- Because the podman VM disk was nearly full, the arms were built one stage at a time and mounted read-only into the runtime image rather than assembled by the final stage of `Containerfile.arms`. The final stage does the same copies; it was not exercised.
- Tauri idle CPU is measured, not tuned: WebKitGTK under Xvfb keeps repainting. No framework got extra flags beyond `--no-sandbox` for Electron as root.
- Not measured: macOS or Windows builds, a real GPU, installers, battery, Wayland.
