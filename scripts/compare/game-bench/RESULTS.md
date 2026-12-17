# Game benchmark: Codename One vs libGDX vs Godot vs Bevy

N rectangles (1k, 5k, 20k) bounce in a 1280x800 world; each step allocates one small `Vec` per entity
(where the language has a heap to allocate on) and counts AABB overlaps through a uniform grid. 60 s per run,
5 interleaved rounds, medians. Arms: Codename One (native Linux build, ParparVM), libGDX (LWJGL3, OpenJDK 17, default G1),
Godot 4.3 (GDScript, `_draw`), Bevy 0.14 (Rust, wgpu on the GL backend). Not run: Godot C#, MonoGame (no .NET SDK
here, see Notes), Unity (excluded).

## Where Codename One wins

- **Memory.** Mid-run PSS is 61-72 MB at every N, against 168-232 MB (libGDX), 173-196 MB (Godot) and 128-203 MB (Bevy):
  2.4x to 3.7x less than the JVM, 2.7x to 2.9x less than Godot, 2.0x to 2.8x less than Bevy.
- **Footprint.** 8.6 MB unpacked, the smallest: libGDX 13.1 MB (plus a JDK), Bevy 40.1 MB, Godot 98.8 MB (the editor binary
  was used as the runtime; an export template is smaller, so read Godot's number as an upper bound).
- **Worst single step.** At 5k and 20k the slowest simulation step in a minute was 2.95 ms and 4.36 ms for Codename One, against
  10.9 ms and 14.4 ms for libGDX (3.7x and 3.3x) and 15.0 ms and 54.2 ms for Godot. At 1k the two ties at about 11.6 ms.
  This is the direction of the concurrent-GC claim, but **it is not shown to be GC**: libGDX's JVM did only 2-4 collections in
  a whole run (G1 with a 12 GB default heap on this 48 GB VM, 6 ms total) and none of them coincided with an over-budget frame, so the JVM's
  spikes here are as likely JIT or allocation-site warm-up. See Losses.
- **Godot GDScript** is 5x to 17x slower than Codename One in the simulation step (2.07 ms vs 0.40 ms at 1k, 44.3 ms vs 2.56 ms at 20k) and falls below
  16.7 ms frames at 20k (1079 frames in the minute, every one over budget).

## Where Codename One loses

- **Simulation step p50: libGDX is faster at every N**, 20x at 1k (0.020 vs 0.400 ms), 5.3x at 5k (0.17 vs 0.90), 1.6x at 20k (1.56 vs 2.56).
  Bevy is 5.7x, 4.7x and 2.5x faster (0.07, 0.19, 1.04 ms). Allocating a `Vec` per entity per step costs more on ParparVM than on HotSpot's
  escape analysis (which removes most of them), and Rust never allocates at all (`Vec2` is `Copy`; the same is true of GDScript's `Vector2`,
  which is why its arm uses a `RefCounted` object).
- **Frames per minute: libGDX renders 25x (1k), 9x (5k) and 2.1x (20k) more frames** (84,712 / 29,989 / 7,256 vs 3,324 / 3,326 / 3,466).
  Not like for like, see below: Codename One's animation loop is paced at about 17.6 ms by its UITimer, libGDX and Godot run uncapped, Bevy
  is paced at about 17-20 ms by wgpu under software GL. Codename One is therefore never frame-limited at 20k (p50 17.6 ms, p99 19.6 ms) while libGDX is
  (p50 8.2 ms) and Godot is far over (55 ms).
- **Frame-interval p99 and "frames over 16.7 ms" do not favour Codename One** (26 ms p99 at 1k, 2032 frames in the minute over 16.7 ms); that
  is the 60 Hz timer's jitter around a 17.6 ms period, not work, because the step is 0.4-2.6 ms. A 1k-sprite frame costs libGDX 0.7 ms.
- **Cold start**: Bevy 86 ms, Codename One 111 ms, libGDX 301 ms, Godot 305 ms (first run of each round; see Notes, the cache drop did not work).

## What this does and does not say about GC

The brief expected Codename One's concurrent collector to show in the frame tail against libGDX and Godot C#. These runs do not show it:
libGDX collected 2-4 times per minute and no over-budget frame followed a collection, so the JVM arm had no GC tail to beat at this garbage
rate (about 1.2M 16-byte objects per second at 20k). A fair test needs far more garbage per frame or a small heap (`-Xmx64m`); not run. The
step-max win above is real but unattributed. Godot C# was not run.

# Game benchmark: Codename One vs libGDX vs Godot vs Bevy

Median over interleaved rounds. Ratio columns are arm / Codename One (above 1x = Codename One is lower).

### Frame interval p99 (ms)

| N | codenameone | libgdx | godot-gdscript | bevy | libgdx / CN1 | godot-gdscript / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 26.13 | 0.84 | 4.40 | 22.65 | 0.0x | 0.2x | 0.9x |
| 5000 | 22.25 | 2.27 | 13.50 | 21.82 | 0.1x | 0.6x | 1.0x |
| 20000 | 19.56 | 9.19 | 58.73 | 18.48 | 0.5x | 3.0x | 0.9x |

### Frame interval max (ms)

| N | codenameone | libgdx | godot-gdscript | bevy | libgdx / CN1 | godot-gdscript / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 85.35 | 22.29 | 47.06 | 97.11 | 0.3x | 0.6x | 1.1x |
| 5000 | 58.45 | 18.80 | 57.14 | 98.35 | 0.3x | 1.0x | 1.7x |
| 20000 | 24.84 | 29.72 | 106.18 | 110.55 | 1.2x | 4.3x | 4.5x |

### Frame interval p50 (ms)

| N | codenameone | libgdx | godot-gdscript | bevy | libgdx / CN1 | godot-gdscript / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 17.40 | 0.69 | 3.94 | 19.85 | 0.0x | 0.2x | 1.1x |
| 5000 | 17.69 | 1.98 | 12.53 | 19.79 | 0.1x | 0.7x | 1.1x |
| 20000 | 17.63 | 8.19 | 55.39 | 17.92 | 0.5x | 3.1x | 1.0x |

### Frames over 16.7 ms (count in the run)

| N | codenameone | libgdx | godot-gdscript | bevy | libgdx / CN1 | godot-gdscript / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 2032 | 2 | 1 | 3002 | 0.0x | 0.0x | 1.5x |
| 5000 | 2131 | 1 | 4 | 3041 | 0.0x | 0.0x | 1.4x |
| 20000 | 2319 | 1 | 1079 | 3342 | 0.0x | 0.5x | 1.4x |

### Frames rendered in the run

| N | codenameone | libgdx | godot-gdscript | bevy | libgdx / CN1 | godot-gdscript / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 3324 | 84712 | 15137 | 3019 | 25.5x | 4.6x | 0.9x |
| 5000 | 3326 | 29989 | 4787 | 3058 | 9.0x | 1.4x | 0.9x |
| 20000 | 3466 | 7256 | 1079 | 3360 | 2.1x | 0.3x | 1.0x |

### Simulation step p50 (ms, in-app)

| N | codenameone | libgdx | godot-gdscript | bevy | libgdx / CN1 | godot-gdscript / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 0.400 | 0.020 | 2.070 | 0.070 | 0.0x | 5.2x | 0.2x |
| 5000 | 0.900 | 0.170 | 8.810 | 0.190 | 0.2x | 9.8x | 0.2x |
| 20000 | 2.560 | 1.560 | 44.300 | 1.040 | 0.6x | 17.3x | 0.4x |

### Simulation step p99 (ms)

| N | codenameone | libgdx | godot-gdscript | bevy | libgdx / CN1 | godot-gdscript / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 0.860 | 0.050 | 2.260 | 0.080 | 0.1x | 2.6x | 0.1x |
| 5000 | 1.230 | 0.210 | 9.510 | 0.220 | 0.2x | 7.7x | 0.2x |
| 20000 | 2.900 | 1.820 | 46.850 | 1.180 | 0.6x | 16.2x | 0.4x |

### Simulation step max (ms)

| N | codenameone | libgdx | godot-gdscript | bevy | libgdx / CN1 | godot-gdscript / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 11.67 | 11.57 | 5.34 | 0.14 | 1.0x | 0.5x | 0.0x |
| 5000 | 2.95 | 10.91 | 15.01 | 0.25 | 3.7x | 5.1x | 0.1x |
| 20000 | 4.36 | 14.41 | 54.18 | 2.88 | 3.3x | 12.4x | 0.7x |

### Steps over 16.7 ms (count)

| N | codenameone | libgdx | godot-gdscript | bevy | libgdx / CN1 | godot-gdscript / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 0 | 0 | 0 | 0 | - | - | - |
| 5000 | 0 | 0 | 0 | 0 | - | - | - |
| 20000 | 0 | 0 | 1080 | 0 | - | - | - |

### PSS mid-run (MB)

| N | codenameone | libgdx | godot-gdscript | bevy | libgdx / CN1 | godot-gdscript / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 63.2 | 232.2 | 173.3 | 128.4 | 3.7x | 2.7x | 2.0x |
| 5000 | 60.9 | 167.6 | 178.1 | 142.3 | 2.8x | 2.9x | 2.3x |
| 20000 | 71.6 | 171.4 | 195.7 | 202.6 | 2.4x | 2.7x | 2.8x |

### RSS mid-run (MB)

| N | codenameone | libgdx | godot-gdscript | bevy | libgdx / CN1 | godot-gdscript / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 66.4 | 256.0 | 197.3 | 149.9 | 3.9x | 3.0x | 2.3x |
| 5000 | 64.0 | 191.4 | 202.1 | 163.8 | 3.0x | 3.2x | 2.6x |
| 20000 | 74.8 | 195.2 | 219.7 | 224.1 | 2.6x | 2.9x | 3.0x |

### Start, size, code

| | codenameone | libgdx | godot-gdscript | bevy |
|---|---|---|---|---|
| First run of round, N=1000, page cache NOT dropped (ms) | 111 | 301 | 305 | 86 |
| Warm start to first frame (ms, N=5000 runs) | 96 | 246 | 251 | 83 |
| Distributable (MB, unpacked) | 8.6 | 13.1 | 98.8 | 40.1 |
| App code (non-blank lines) | 129 | 117 | 125 | 122 |

### libGDX JVM GC (median per run)

| N | collections | GC ms | frames over 16.7 ms with a collection since the previous frame |
|---|---|---|---|
| 1000 | 4 | 6 | 0 |
| 5000 | 3 | 3 | 0 |
| 20000 | 2 | 2 | 0 |

Errors: 0 runs.

## Notes and limits

- Host: Apple silicon Mac, podman machine (12 vCPU, 48 GiB), arm64 Debian bookworm, Xvfb 1280x800 with Mesa llvmpipe (software GL). Only ratios travel.
  Render-limited numbers are suspect under software GL, which is why the in-app simulation step time is reported separately; every arm measures it the same way
  (monotonic clock around the step, 10 microsecond histogram buckets, p50/p99 from the histogram, max exact).
- Frame interval is the time between consecutive frame callbacks of the arm's own loop. Loops are not equally paced (see Losses), so compare interval
  numbers only within an arm's pacing class; the step columns are the comparable ones.
- **Codename One does not use `GameView` here.** On the native Linux build `GameView` (GPU `RenderView`) ran its first frame and never a second in this
  container (the Linux peer renders offscreen and PNG-reads-back each frame, driven by a UITimer); not investigated. The arm is a `Component` painted with
  `Graphics.fillRect` on `Form.registerAnimated`, the port's ordinary 2D path, so it has no Sprite scene and no GPU batching. A `GameView` result needs that fixed first.
- The first run of each round was meant to be cold (page cache dropped by `run.sh` through `podman machine ssh`); that ssh hung during these runs, so
  nothing was dropped and the "first run" column is warm-ish. Memory is sampled 20 s after the first frame, whole process tree, PSS and RSS from smaps_rollup.
- libGDX GC attribution: a frame over 16.7 ms counts as GC-attributed when the JVM collection count changed since the previous frame (`gc_over`, 0 everywhere).
  ParparVM exposes no collection counter, so there is no equivalent for Codename One.
- Collision pair counts differ between arms because floats and bounces round slightly differently; not a correctness comparison.
- Not measured: Godot C# and MonoGame (no .NET SDK in the container or host, skipped by the brief's "if cheap"), Unity (excluded), real GPU, Windows/macOS builds,
  JVM flags other than the defaults, installers. The Codename One toolchain was copied from a sibling checkout's build output (a different commit).
