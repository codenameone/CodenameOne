# Desktop app benchmark: Codename One against eight other ways to build the same app

The app is one window with 1,000 bundled records, a filter field and a detail pane, written idiomatically in each stack.
Codename One is the native Linux desktop build (ParparVM to C), not a JVM. Ratios below are medians over 5 interleaved rounds.

## Where Codename One wins

- **Memory against every runtime that ships its own engine.** Idle PSS 40.8 MB against Electron 259.7 (6.4x), Tauri 289.5 (7.1x), Flutter 203.7 (5.0x), JavaFX 185.9 (4.6x), Fyne 102.3 (2.5x), Swing 74.1 (1.8x) and Avalonia 74.8 (1.8x, native AOT). After 50 filters the gaps hold (49.8 MB against 91.6 for Swing, 81.2 for Avalonia).
- **Size against everything except Tauri.** 8.9 MB unpacked (3.2 MB gzipped) against Fyne 21.0 and Flutter 21.4 (2.4x), Avalonia 32.3 (3.6x), Qt 56.0 with its libraries bundled (6.3x), Swing 58.8 (6.6x), JavaFX 66.2 (7.4x), Electron 276.5 (31x). Swing and JavaFX are jlink'd runtimes in a jpackage app image, already stripped.
- **One process and no idle burn.** One process like every native arm (Electron 6, Tauri 3). Idle CPU 0.7%; Tauri measured 118% and JavaFX 5%.
- **Start, when the host was quiet.** The earlier run, before this one, measured 189 ms cold and 92 ms warm for Codename One against 973 and 302 for Electron (5.1x and 3.3x). See the caveat below for why this run's start times are not comparable.

## Where Codename One loses

- **Qt 6 uses less memory:** 27.1 MB PSS idle against 40.8 (0.66x), and it stays flat after the filters (27.1 against 49.8, 0.54x). Qt is native C++ with no managed heap.
- **Tauri is smaller:** 4.2 MB unpacked against 8.9 (0.47x), 1.3 MB gzipped against 3.2 (0.41x). It relies on the system WebKitGTK, which is not counted, but neither is Codename One's GTK.
- **More application code.** 123 non-blank lines against 47 (Electron), 49 (Tauri), 72 (Qt), 76 (Flutter), 83 (JavaFX), 84 (Swing, Avalonia) and 91 (Fyne): 1.4x to 2.6x more. The Codename One app parses its own JSON and wires its own list model; the others lean on a JSON library or the web platform.
- **Start under load.** In this run Avalonia (AOT) had the lowest cold median (798 ms against 1163) and Qt started warm in 330 ms against 254 for Codename One; Codename One still led warm start but only narrowly over Qt (1.3x). Under that load the spread within one arm is 5x or more, so treat start ordering inside the native group (Codename One, Qt, Avalonia, Fyne) as a tie.

## What distorts these numbers

- **The host was heavily loaded** (load average 50 to 130 on the 12 vCPU podman machine) by other jobs during the whole run. Start times and idle CPU swing by 5x within one arm (Codename One cold 413 to 2227 ms). Memory and size do not depend on it and repeat to within 1 MB. The first run of this table, taken on a quiet machine, gave Codename One 189 ms cold and 92 ms warm; this run's 1163 and 254 are the same binary under load.
- **Xvfb with software GL.** Flutter, Fyne, JavaFX (its Prism pipeline falls back to software) and Tauri render on the CPU. That costs them start time and idle CPU (Tauri's 118% is repainting under software rendering) and may flatter or hurt them differently on a real GPU. Codename One and Qt draw with the CPU anyway, so this setup favors them.
- **First-frame markers are not identical.** Swing: first `paint` of the content pane. JavaFX: second pulse after show. Qt: first `paintEvent`. Fyne: first draw of a 1x1 raster in the layout. Avalonia: second animation frame after open. Flutter: second post-frame callback after the list loads. Codename One: first form paint. Each is before the pixels reach the X server.

## Medians over 5 interleaved rounds

Each cell is the median. The second table divides each arm by Codename One (1.0x; above 1 is worse than Codename One).

| Metric | Codename One | Electron | Tauri | Swing | JavaFX | Qt 6 | Fyne | Avalonia | Flutter |
|---|---|---|---|---|---|---|---|---|---|
| Unpacked size (MB) | 8.9 | 276.5 | 4.2 | 58.8 | 66.2 | 56.0 | 21.0 | 32.3 | 21.4 |
| Compressed .tar.gz (MB) | 3.2 | 106.3 | 1.3 | 34.5 | 41.0 | 22.2 | 9.9 | 12.6 | 8.6 |
| Cold start to first frame (ms) | 1163.0 | 2846.0 | 2432.0 | 1974.0 | 3004.0 | 1304.0 | 1116.0 | 798.0 | 2006.0 |
| Warm start to first frame (ms) | 254.0 | 735.0 | 1367.0 | 1221.0 | 2272.0 | 330.0 | 634.0 | 382.0 | 1078.0 |
| Idle PSS, whole app (MB) | 40.8 | 259.7 | 289.5 | 74.1 | 185.9 | 27.1 | 102.3 | 74.8 | 203.7 |
| Idle RSS, whole app (MB) | 44.5 | 521.1 | 451.3 | 75.2 | 210.3 | 30.3 | 125.1 | 96.7 | 227.9 |
| PSS after 50 filters (MB) | 49.8 | 282.8 | 314.0 | 91.6 | 188.1 | 27.1 | 103.1 | 81.2 | 208.4 |
| RSS after 50 filters (MB) | 53.5 | 545.2 | 475.9 | 92.7 | 212.6 | 30.3 | 125.9 | 103.1 | 232.7 |
| Idle CPU (% of one core) | 0.67 | 0.33 | 117.63 | 0.33 | 5.00 | 0.00 | 1.34 | 0.33 | 0.00 |
| Processes | 1.0 | 6.0 | 3.0 | 1.0 | 1.0 | 1.0 | 1.0 | 1.0 | 1.0 |
| App source (non-blank lines) | 123 | 47 | 49 | 84 | 83 | 72 | 91 | 84 | 76 |

| Ratio to Codename One | Codename One | Electron | Tauri | Swing | JavaFX | Qt 6 | Fyne | Avalonia | Flutter |
|---|---|---|---|---|---|---|---|---|---|
| Unpacked size (MB) | 1.0x | 30.9x | 0.5x | 6.6x | 7.4x | 6.3x | 2.4x | 3.6x | 2.4x |
| Compressed .tar.gz (MB) | 1.0x | 33.6x | 0.4x | 10.9x | 13.0x | 7.0x | 3.1x | 4.0x | 2.7x |
| Cold start to first frame (ms) | 1.0x | 2.4x | 2.1x | 1.7x | 2.6x | 1.1x | 1.0x | 0.7x | 1.7x |
| Warm start to first frame (ms) | 1.0x | 2.9x | 5.4x | 4.8x | 8.9x | 1.3x | 2.5x | 1.5x | 4.2x |
| Idle PSS, whole app (MB) | 1.0x | 6.4x | 7.1x | 1.8x | 4.6x | 0.7x | 2.5x | 1.8x | 5.0x |
| Idle RSS, whole app (MB) | 1.0x | 11.7x | 10.1x | 1.7x | 4.7x | 0.7x | 2.8x | 2.2x | 5.1x |
| PSS after 50 filters (MB) | 1.0x | 5.7x | 6.3x | 1.8x | 3.8x | 0.5x | 2.1x | 1.6x | 4.2x |
| RSS after 50 filters (MB) | 1.0x | 10.2x | 8.9x | 1.7x | 4.0x | 0.6x | 2.4x | 1.9x | 4.3x |
| Idle CPU (% of one core) | 1.0x | 0.5x | 175.6x | 0.5x | 7.5x | 0.0x | 2.0x | 0.5x | 0.0x |
| Processes | 1.0x | 6.0x | 3.0x | 1.0x | 1.0x | 1.0x | 1.0x | 1.0x | 1.0x |
| App source (non-blank lines) | 1.0x | 0.4x | 0.4x | 0.7x | 0.7x | 0.6x | 0.7x | 0.7x | 0.6x |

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

## Start times on a quiet host

The first run of this harness had three arms and an idle host. Median over 5 interleaved rounds, (min-max) in brackets; the last columns are Electron and Tauri divided by Codename One.

| Metric | Codename One | Electron | Tauri | Electron / CN1 | Tauri / CN1 |
|---|---|---|---|---|---|
| Cold start to first frame (ms) | 189.0 (158.0-355.0) | 973.0 (718.0-1352.0) | 1124.0 (820.0-1291.0) | 5.1x | 5.9x |
| Warm start to first frame (ms) | 92.0 (74.0-121.0) | 302.0 (244.0-342.0) | 406.0 (335.0-430.0) | 3.3x | 4.4x |
