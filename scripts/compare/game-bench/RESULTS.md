# Game benchmark: Codename One vs libGDX vs Godot (GDScript and C#) vs Bevy

N rectangles (1k, 5k, 20k) bounce in a 1280x800 world; each step allocates one small `Vec` per entity
(where the language has a heap to allocate on) and counts AABB overlaps through a uniform grid. 60 s per run,
4 interleaved rounds, medians. Arms: Codename One (native Linux build, ParparVM), libGDX (LWJGL3, OpenJDK 17, default G1),
Godot 4.3 with GDScript (`godot/main.gd`) and Godot 4.3 .NET with C# (`godot-cs/Main.cs`, .NET 8, the GDScript arm line for line,
`Vec` a class so it is a heap allocation for the .NET GC), both drawing in `_draw`, and Bevy 0.14 (Rust, wgpu on the GL backend).
Load average inside the podman VM at the start of each round: 4.05, 4.21, 2.96, 4.22 (1 minute); the Mac's own load was not logged for this run.
One Godot C# run (round 1, 5k) printed no result line, so that cell has 3 runs. Not run: MonoGame, Unity (excluded).

## Where Codename One wins

- **Memory.** Mid-run PSS is 46-71 MB at every N, against 167-229 MB (libGDX), 172-193 MB (Godot GDScript), 213-238 MB
  (Godot C#) and 128-203 MB (Bevy): 2.3x to 5.0x less than the JVM, 3.3x to 4.7x less than Godot C#.
- **Footprint.** 8.6 MB unpacked, the smallest: libGDX 13.1 MB (plus a JDK), Bevy 40.0 MB. Godot's editor binaries were used as the
  runtime (98.8 MB, and 153.8 MB with the .NET assemblies but without the .NET runtime itself), so no Godot size is charted.
- **Cold start.** First frame of each round's first run (N=1000), with a page cache drop requested from the host: Bevy 205 ms, Codename One 276 ms, libGDX 730 ms, Godot GDScript 759 ms, Godot C# 971 ms.
- **Godot GDScript** is 9x to 18x slower than Codename One in the simulation step (2.12 ms vs 0.23 ms at 1k, 45.5 ms vs 2.50 ms at 20k) and
  falls below 16.7 ms frames at 20k (1053 frames in the minute, every one over budget).

## Where Codename One loses

- **Godot C# is faster in the simulation step at every N**: median 0.035 vs 0.23 ms at 1k (6.6x), 0.19 vs 0.63 at 5k (3.3x), 1.58 vs 2.50 at 20k (1.6x),
  and its slowest step in a minute was lower too (2.9, 2.4 and 7.5 ms against Codename One's 6.8, 8.9 and 26.3). .NET's generational GC collected
  the per-entity `Vec` garbage 167 to 537 times a minute (gen0 collections) without a step over 16.7 ms. The same C# code is the point of comparison
  with GDScript: moving Godot game logic from GDScript to C# made it 60x (1k) to 29x (20k) faster here.
- **libGDX is faster in the median step at every N** (0.035, 0.19, 1.63 ms) and Bevy faster still at 20k (1.10 ms). Allocating a `Vec` per entity per
  step costs more on ParparVM than on HotSpot's escape analysis or .NET's gen0 nursery, and Rust never allocates at all.
- **Slowest step.** Codename One's slowest step varied widely between rounds (9 to 111 ms at 20k, median 26.3 ms), against libGDX 16.3 ms, Godot C# 7.5 ms
  and Bevy 6.1 ms; at 1k and 5k Codename One (6.8, 8.9 ms) beat libGDX (21.4, 14.0 ms) and GDScript at 5k (19.7 ms) but not C# or Bevy. A median of
  four maxima is noisy; this run does not support the earlier claim of a lower worst-case step than the JVM at 20k.
- **Frames per minute: libGDX renders 20x (1k), 8x (5k) and 1.8x (20k) more frames, Godot C# 8.3x, 4.5x and 1.3x more.** Not like for like:
  Codename One's animation loop is paced at about 17 ms by its UITimer, libGDX and Godot run uncapped, Bevy is paced at about 17-18 ms by wgpu under
  software GL. Frame-interval p99 and "frames over 16.7 ms" therefore do not favour Codename One (1862 frames over 16.7 ms at 1k, the timer's jitter around
  its period, not work).

## What this does and does not say about GC

libGDX collected 2-4 times per minute and no over-budget frame followed a collection. Godot C# collected far more often (gen0) and still never ran a step over
16.7 ms. At this garbage rate (about 1.2M small objects per second at 20k) neither managed runtime shows a GC tail for Codename One's concurrent collector to beat;
a fair test needs far more garbage per frame or a small heap; not run.

# Game benchmark: Codename One vs libGDX vs Godot vs Bevy

Median over interleaved rounds. Ratio columns are arm / Codename One (above 1x = Codename One is lower).

### Frame interval p99 (ms)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 20.04 | 2.12 | 5.11 | 2.88 | 21.83 | 0.1x | 0.3x | 0.1x | 1.1x |
| 5000 | 20.51 | 3.40 | 14.43 | 5.60 | 22.52 | 0.2x | 0.7x | 0.3x | 1.1x |
| 20000 | 20.55 | 11.52 | 66.44 | 22.59 | 27.23 | 0.6x | 3.2x | 1.1x | 1.3x |

### Frame interval max (ms)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 31.22 | 124.53 | 77.51 | 70.64 | 272.49 | 4.0x | 2.5x | 2.3x | 8.7x |
| 5000 | 58.34 | 29.15 | 64.64 | 72.82 | 140.48 | 0.5x | 1.1x | 1.2x | 2.4x |
| 20000 | 46.55 | 48.71 | 128.56 | 93.75 | 166.65 | 1.0x | 2.8x | 2.0x | 3.6x |

### Frame interval p50 (ms)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 16.84 | 0.78 | 4.11 | 2.00 | 18.33 | 0.0x | 0.2x | 0.1x | 1.1x |
| 5000 | 16.95 | 2.12 | 12.65 | 3.56 | 18.31 | 0.1x | 0.7x | 0.2x | 1.1x |
| 20000 | 16.34 | 8.89 | 56.03 | 12.55 | 17.41 | 0.5x | 3.4x | 0.8x | 1.1x |

### Frames over 16.7 ms (count in the run)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 1862 | 11 | 4 | 1 | 3047 | 0.0x | 0.0x | 0.0x | 1.6x |
| 5000 | 1942 | 2 | 16 | 1 | 3089 | 0.0x | 0.0x | 0.0x | 1.6x |
| 20000 | 1296 | 8 | 1053 | 432 | 3213 | 0.0x | 0.8x | 0.3x | 2.5x |

### Frames rendered in the run

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 3530 | 69564 | 14397 | 29233 | 3182 | 19.7x | 4.1x | 8.3x | 0.9x |
| 5000 | 3539 | 27164 | 4720 | 15999 | 3239 | 7.7x | 1.3x | 4.5x | 0.9x |
| 20000 | 3649 | 6639 | 1053 | 4682 | 3396 | 1.8x | 0.3x | 1.3x | 0.9x |

### Simulation step p50 (ms, in-app)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 0.230 | 0.035 | 2.120 | 0.035 | 0.050 | 0.2x | 9.2x | 0.2x | 0.2x |
| 5000 | 0.625 | 0.190 | 9.075 | 0.190 | 0.175 | 0.3x | 14.5x | 0.3x | 0.3x |
| 20000 | 2.495 | 1.630 | 45.530 | 1.575 | 1.100 | 0.7x | 18.2x | 0.6x | 0.4x |

### Simulation step p99 (ms)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 0.725 | 0.370 | 2.450 | 0.080 | 0.090 | 0.5x | 3.4x | 0.1x | 0.1x |
| 5000 | 1.270 | 0.305 | 10.020 | 0.360 | 0.295 | 0.2x | 7.9x | 0.3x | 0.2x |
| 20000 | 3.935 | 2.000 | 50.560 | 2.385 | 1.845 | 0.5x | 12.8x | 0.6x | 0.5x |

### Simulation step max (ms)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 6.82 | 21.35 | 6.62 | 2.91 | 0.76 | 3.1x | 1.0x | 0.4x | 0.1x |
| 5000 | 8.94 | 13.99 | 19.67 | 2.42 | 1.73 | 1.6x | 2.2x | 0.3x | 0.2x |
| 20000 | 26.32 | 16.26 | 62.47 | 7.52 | 6.07 | 0.6x | 2.4x | 0.3x | 0.2x |

### Steps over 16.7 ms (count)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 0 | 1 | 0 | 0 | 0 | - | - | - | - |
| 5000 | 0 | 0 | 2 | 0 | 0 | - | - | - | - |
| 20000 | 2 | 0 | 1054 | 0 | 0 | 0.3x | 702.7x | 0.0x | 0.0x |

### PSS mid-run (MB)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 45.6 | 228.6 | 172.1 | 213.2 | 128.2 | 5.0x | 3.8x | 4.7x | 2.8x |
| 5000 | 65.6 | 166.6 | 177.6 | 220.3 | 143.5 | 2.5x | 2.7x | 3.4x | 2.2x |
| 20000 | 71.4 | 166.8 | 193.4 | 237.9 | 202.7 | 2.3x | 2.7x | 3.3x | 2.8x |

### RSS mid-run (MB)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 48.8 | 252.3 | 196.1 | 238.2 | 149.8 | 5.2x | 4.0x | 4.9x | 3.1x |
| 5000 | 68.7 | 190.3 | 201.6 | 245.4 | 165.1 | 2.8x | 2.9x | 3.6x | 2.4x |
| 20000 | 74.6 | 190.6 | 217.4 | 263.0 | 224.2 | 2.6x | 2.9x | 3.5x | 3.0x |

### Start, size, code

| | codenameone | libgdx | godot-gdscript | godot-csharp | bevy |
|---|---|---|---|---|---|
| First run of round, N=1000, page cache drop requested (ms) | 276.0 | 729.5 | 759.0 | 970.5 | 205.0 |
| Warm start to first frame (ms, N=5000 runs) | 180.0 | 506.0 | 457.5 | 460.0 | 183.0 |
| Distributable (MB, unpacked) | 8.6 | 13.1 | 98.8 | 153.8 | 40.0 |
| App code (non-blank lines) | 151 | 139 | 125 | 140 | 122 |

### libGDX JVM GC (median per run)

| N | collections | GC ms | frames over 16.7 ms with a collection since the previous frame |
|---|---|---|---|
| 1000 | 4 | 12 | 0 |
| 5000 | 3 | 6 | 0 |
| 20000 | 2 | 4 | 0 |

Errors: 1 runs.

## Notes and limits

- Host: Apple silicon Mac, podman machine (12 vCPU, 48 GiB), arm64 Debian bookworm, Xvfb 1280x800 with Mesa llvmpipe (software GL). Only ratios travel.
  Render-limited numbers are suspect under software GL, which is why the in-app simulation step time is reported separately; every arm measures it the same way
  (monotonic clock around the step, 10 microsecond histogram buckets, p50/p99 from the histogram, max exact).
- Frame interval is the time between consecutive frame callbacks of the arm's own loop. Loops are not equally paced (see Losses), so compare interval
  numbers only within an arm's pacing class; the step columns are the comparable ones.
- **Codename One does not use `GameView` here.** On the native Linux build `GameView` (GPU `RenderView`) ran its first frame and never a second in this
  container (the Linux peer renders offscreen and PNG-reads-back each frame, driven by a UITimer); not investigated. The arm is a `Component` painted with
  `Graphics.fillRect` on `Form.registerAnimated`, the port's ordinary 2D path, so it has no Sprite scene and no GPU batching. A `GameView` result needs that fixed first.
- The first run of each round is the cold one: the page cache is dropped from the host through `podman machine ssh` (the container's own write is refused).
  In this run bench.py waited for the first drop only, because the acknowledgement file was never cleared; later drops were requested but not awaited (fixed in bench.py since).
  Memory is sampled 20 s after the first frame, whole process tree, PSS and RSS from smaps_rollup.
- libGDX GC attribution: a frame over 16.7 ms counts as GC-attributed when the JVM collection count changed since the previous frame (`gc_over`, 0 everywhere).
  ParparVM exposes no collection counter, so there is no equivalent for Codename One.
- Collision pair counts differ between arms because floats and bounces round slightly differently; not a correctness comparison.
- Godot C# runs from the .NET editor binary, as GDScript runs from the plain one, so the editor loads the Debug build of the C# assembly; `bench.csproj` compiles that build with `Optimize=true`. Its `gc_count` is `GC.CollectionCount(0)`, gen0 collections.
- Not measured: MonoGame (skipped by the brief's "if cheap"), Unity (excluded), real GPU, Windows/macOS builds,
  JVM flags other than the defaults, installers. The Codename One toolchain was copied from a sibling checkout's build output (a different commit).
