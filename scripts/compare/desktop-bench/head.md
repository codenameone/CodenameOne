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
