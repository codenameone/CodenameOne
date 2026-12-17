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
