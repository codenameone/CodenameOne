# Desktop app benchmark: Codename One vs Electron vs Tauri

Median over 5 interleaved rounds, (min-max) in brackets. Last column: Electron / Codename One and Tauri / Codename One.

| Metric | Codename One | Electron | Tauri | Electron / CN1 | Tauri / CN1 |
|---|---|---|---|---|---|
| Unpacked size (MB) | 8.9 | 276.5 | 4.2 | 30.9x | 0.5x |
| Compressed .tar.gz (MB) | 3.2 | 106.3 | 1.3 | 33.6x | 0.4x |
| Cold start to first frame (ms) | 189.0 (158.0-355.0) | 973.0 (718.0-1352.0) | 1124.0 (820.0-1291.0) | 5.1x | 5.9x |
| Warm start to first frame (ms) | 92.0 (74.0-121.0) | 302.0 (244.0-342.0) | 406.0 (335.0-430.0) | 3.3x | 4.4x |
| Idle PSS, whole app (MB) | 40.8 (40.7-40.8) | 259.2 (259.1-260.6) | 289.5 (286.2-291.2) | 6.4x | 7.1x |
| Idle RSS, whole app (MB) | 44.5 (44.5-44.5) | 518.2 (516.7-522.6) | 451.3 (448.1-453.1) | 11.7x | 10.1x |
| PSS after 50 filters (MB) | 49.8 (49.8-49.8) | 282.7 (282.5-283.0) | 313.1 (309.1-314.5) | 5.7x | 6.3x |
| RSS after 50 filters (MB) | 53.5 (53.5-53.6) | 542.2 (541.0-545.1) | 475.1 (471.1-476.4) | 10.1x | 8.9x |
| Idle CPU (% of one core) | 0.33 (0.00-0.67) | 0.33 (0.00-0.67) | 78.65 (76.55-81.38) | 1.0x | 238.3x |
| Processes | 1.0 (1.0-1.0) | 6.0 (6.0-6.0) | 3.0 (3.0-3.0) | 6.0x | 3.0x |

Errors: 0 runs.

Notes and limits

- Host: Apple silicon Mac, podman machine (12 vCPU, 48 GiB), arm64 Debian bookworm, Xvfb 1280x800, software GL. Numbers are from a VM and a virtual display; only the ratios travel. Caches for cold runs are dropped in the VM by run.sh.
- Method follows scripts/embedded/bench/run.sh: PSS and RSS from smaps_rollup summed over the app's whole process tree (Electron main, zygote, GPU, renderer, utility; Tauri plus the WebKit web and network processes). Start is measured from exec to a wall-clock first-frame marker the app prints itself (Codename One: first paint; Electron and Tauri: second animation frame after the list renders).
- Cold and warm start come from separate runs; memory columns are from the warm runs.
- Sizes: the unpacked application directory or executable, and its .tar.gz. Tauri and Codename One rely on system GTK, WebKitGTK and X11 (not counted); Electron ships Chromium. No installer is built: Tauri is a cargo release build, not the tauri CLI bundler.
- Codename One is the native Linux desktop build (ParparVM to C, GTK window), not a packaged JVM. The binary links the optional webkit2gtk, but nothing here opens a WebView.
- Tauri idle CPU of about 78% is measured: WebKitGTK under Xvfb with software rendering keeps repainting. Probably a property of this environment (no GPU, no compositor); it may be lower on a real desktop and was not investigated or tuned. No framework got extra flags beyond --no-sandbox for Electron as root.
- Not measured: macOS or Windows builds, a real GPU, installers (.deb, .dmg, .msi), battery.
