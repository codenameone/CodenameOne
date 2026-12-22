# Game benchmark: Codename One vs libGDX vs Godot (GDScript and C#) vs Bevy

N rectangles (1k, 5k, 20k) bounce in a 1280x800 world; each step builds one small `Vec` per entity
and counts AABB overlaps through a uniform grid. 60 s per run, 4 interleaved rounds, medians.
Every arm runs uncapped. Arms:

- Codename One: native Linux build, ParparVM, clang 19 without LTO. `Display.setNoSleep(true)` turns off its frame-rate lock.
- libGDX: LWJGL3, OpenJDK 17, default G1.
- Godot 4.3 with GDScript (`godot/main.gd`).
- Godot 4.3 .NET with C# (`godot-cs/Main.cs`, .NET 8). It is the GDScript arm line for line, and `Vec` is a class, so it is a
  heap allocation for the .NET GC.
- Bevy 0.14: Rust, wgpu on the GL backend.

Both Godot arms draw in `_draw`.

ParparVM's translator turns the step's `new Vec(...)` into a C struct local (scalar replacement), so the Codename One step allocates
nothing. HotSpot's escape analysis can do the same for libGDX; Rust never heap-allocates it; .NET allocates it.

Load average inside the podman VM at the start of each round (1 minute): 8.64, 7.05, 9.41, 16.48. The VM also hosts seven
self-hosted GitHub Actions runner containers and another session's containers, none of them stopped, so this is a loaded 12 vCPU
machine. Round 4 was the worst for every arm, and it stays in: a median of four absorbs one bad round. Read the ratios below as
this host under this load, not as engine constants. Not run: MonoGame, Unity (excluded).

## Where Codename One wins

- **Median simulation step, at every N and in every round.**
  - 1k: 0.03 ms (0.05 in round 4). libGDX, Godot C# and Bevy ran 0.07 to 0.12 ms.
  - 5k: 0.19 ms (0.31 in round 4), against libGDX 0.30-0.52, Godot C# 0.35-0.49 and Bevy 0.31-0.38.
  - 20k: 1.39 to 1.40 ms (2.35 in round 4), against libGDX 2.64-4.11, Godot C# 2.51-4.71 and Bevy 1.89-2.86. Round 4 was close:
    2.35 against Bevy's 2.44.
  - By median, 2.2x to 3.5x lower than libGDX and Godot C#, and 1.6x to 3.2x lower than Bevy.
  - The previous series, before the translator changes in this branch, had Codename One at 0.63 ms (5k) and 2.50 ms (20k),
    behind libGDX, Godot C# and Bevy at both sizes.
- **Step p99 at 1k:** 0.46 ms, the lowest in every round. libGDX 2.55, Godot C# 1.02, Bevy 1.35.
- **Frames.** Codename One rendered the most frames at every N: 47,409, 9,434 and 2,073 in the minute at 1k, 5k and 20k.
  - libGDX rendered 7,578, 4,894 and 1,628, Godot C# 4,151, 2,382 and 1,138, and Bevy 1,410, 1,072 and 788.
  - It had the most in every round at 1k and 5k, and in 3 of 4 rounds at 20k: in round 1 libGDX rendered 2,258 to its 2,117.
  - Median frame interval: 0.56, 2.62 and 12.39 ms, the lowest at every N. libGDX ran 3.90, 8.48 and 26.91 ms.
  - Slowest frame: 250 to 263 ms at every N, the lowest of the five. The others ran 291 to 911 ms.
  - Share of frames over 16.7 ms: 0.8% at 1k, 6.3% at 5k and 46% at 20k. libGDX had 6.6%, 15% and 88%; Godot C# and Bevy 22% to
    100%.
  - Frame-interval p99 was the lowest at 1k (13.1 ms against 71 to 220). At 5k it was level with libGDX (71.3 against 73.5 ms).
  - Frames include drawing: Codename One's own 2D path in software, against the engines' GL through Mesa llvmpipe. Nothing here
    ran on a GPU.
- **Memory.** Mid-run PSS is 37.2 to 43.0 MB (medians), 37.1 to 44.3 MB across all runs.
  - The others: libGDX 154-159 MB, Godot GDScript 172-196 MB, Godot C# 212-239 MB, Bevy 128-203 MB.
  - That is 3.0x (Bevy at 1k) to 6.4x (Godot C# at 20k) less.
- **Footprint.** 7.1 MB unpacked, the smallest. libGDX is 13.1 MB plus a JDK, Bevy 40.0 MB.
  - Godot's editor binaries were used as the runtime: 98.8 MB, and 153.8 MB with the .NET assemblies but without the .NET
    runtime itself. So no Godot size is charted.
- **Godot GDScript** is 68x to 155x slower than Codename One in the median step: 4.64 ms vs 0.03 ms at 1k, 95.6 ms vs 1.40 ms at
  20k. Every one of its 5k and 20k frames was over budget.

## Where Codename One loses

- **The step tail at 5k and 20k.**

  | | Codename One | libGDX | Godot C# | Bevy |
  |---|---|---|---|---|
  | Step p99, 5k (ms) | 7.43 | 6.46 | 2.91 | 3.89 |
  | Step p99, 20k (ms) | 61.9 | 30.9 | 15.0 | 21.4 |
  | Slowest step, 1k / 5k / 20k (ms) | 83 / 155 / 149 | 148 / 104 / 120 | 16 / 58 / 84 | 16 / 24 / 84 |
  | Steps over 16.7 ms per 1000, 1k / 5k / 20k | 0.5 / 4.0 / 47.7 | 1.0 / 2.4 / 20.2 | 0.2 / 2.6 / 17.8 | 0.4 / 1.5 / 16.0 |

  - The Codename One arm paints in software on the thread that runs the step. Uncapped, that thread never idles: at 20k it ran
    18.0 s of CPU in 20 s.
  - The other arms hand drawing to llvmpipe's worker threads and wait for them, so their step thread is idle for part of every
    frame.
  - A loop in plain C with no runtime, given the same never-idle shape, gets the same tail on this host. In two 30 s runs its step
    p99 was 34 and 195 ms and its slowest step 145 and 733 ms.
  - Interleaved runs of the same loop sleeping out a 17 ms frame had a p99 of 18 and 27 ms.
  - That explains the size of the tail, not who wins it. A Codename One game run uncapped on this port carries it. Moving the
    port's painting off the step's thread is what would change it, and this branch does not.
  - At the default frame-rate lock, in a separate 4x60 series, the 20k p99 was 23.3 ms and the slowest step 168 ms. See the notes.
- **Start.**
  - Cold start, the first run of each round at N=1000 after a host page cache drop: Bevy 1547 ms median, Codename One 2088 ms.
    Bevy was lower in rounds 1 to 3, Codename One in round 4. libGDX took 3971 ms, Godot C# 5929 ms and Godot GDScript 9032 ms.
  - Warm start to the first frame (the N=5000 runs): Bevy 298 ms, Codename One 353 ms. Bevy was lower in rounds 1 to 3. The others
    took 1105 to 1685 ms.
- **Frame-interval p99 at 20k:** Godot C# 160 ms against Codename One's 171 ms.

## What this does and does not say about GC

libGDX collected 0 to 2 times per run, and in 10 of its 12 runs no frame over 16.7 ms followed a collection (1 in each of
the other two). Godot C# ran 11 to 164
gen0 collections per run.

A `-DCN1_GC_CONFORM` build of the Codename One arm in the same container charges every stop of the step thread to a cause:

- Uncapped, 20 s at 1k and at 20k: 1 collection each, with 5 ms and 2 ms of mutator stall in total.
- The 1k run's slowest step was still 130 ms.

So at this allocation rate none of the three managed runtimes shows a GC tail, and Codename One's tail is not its collector.
# Game benchmark: Codename One vs libGDX vs Godot vs Bevy

Median over interleaved rounds. Ratio columns are arm / Codename One (above 1x = Codename One is lower).

### Frame interval p99 (ms)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 13.13 | 71.25 | 95.13 | 77.38 | 219.93 | 5.4x | 7.2x | 5.9x | 16.7x |
| 5000 | 71.31 | 73.45 | 136.48 | 138.59 | 256.26 | 1.0x | 1.9x | 1.9x | 3.6x |
| 20000 | 171.12 | 205.44 | 510.40 | 160.07 | 250.81 | 1.2x | 3.0x | 0.9x | 1.5x |

### Frame interval max (ms)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 250.14 | 750.65 | 353.63 | 491.91 | 854.17 | 3.0x | 1.4x | 2.0x | 3.4x |
| 5000 | 253.22 | 549.96 | 405.43 | 291.16 | 795.94 | 2.2x | 1.6x | 1.1x | 3.1x |
| 20000 | 262.92 | 911.42 | 841.02 | 878.79 | 649.37 | 3.5x | 3.2x | 3.3x | 2.5x |

### Frame interval p50 (ms)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 0.56 | 3.90 | 15.85 | 10.61 | 33.16 | 7.0x | 28.3x | 18.9x | 59.2x |
| 5000 | 2.62 | 8.48 | 34.81 | 16.41 | 42.73 | 3.2x | 13.3x | 6.3x | 16.3x |
| 20000 | 12.39 | 26.91 | 163.93 | 44.72 | 63.72 | 2.2x | 13.2x | 3.6x | 5.1x |

### Frames over 16.7 ms (count in the run)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 366 | 668 | 1127 | 846 | 1342 | 1.8x | 3.1x | 2.3x | 3.7x |
| 5000 | 688 | 747 | 1416 | 1154 | 1066 | 1.1x | 2.1x | 1.7x | 1.6x |
| 20000 | 813 | 1420 | 318 | 1138 | 786 | 1.7x | 0.4x | 1.4x | 1.0x |

### Frames rendered in the run

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 47409 | 7578 | 2814 | 4151 | 1410 | 0.2x | 0.1x | 0.1x | 0.0x |
| 5000 | 9434 | 4894 | 1416 | 2382 | 1072 | 0.5x | 0.2x | 0.3x | 0.1x |
| 20000 | 2073 | 1628 | 318 | 1138 | 788 | 0.8x | 0.2x | 0.5x | 0.4x |

### Simulation step p50 (ms, in-app)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 0.030 | 0.105 | 4.640 | 0.105 | 0.095 | 3.5x | 154.7x | 3.5x | 3.2x |
| 5000 | 0.190 | 0.410 | 18.515 | 0.410 | 0.350 | 2.2x | 97.4x | 2.2x | 1.8x |
| 20000 | 1.400 | 3.090 | 95.555 | 3.205 | 2.260 | 2.2x | 68.3x | 2.3x | 1.6x |

### Simulation step p99 (ms)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 0.455 | 2.550 | 20.140 | 1.020 | 1.345 | 5.6x | 44.3x | 2.2x | 3.0x |
| 5000 | 7.430 | 6.460 | 66.715 | 2.910 | 3.890 | 0.9x | 9.0x | 0.4x | 0.5x |
| 20000 | 61.860 | 30.890 | 327.485 | 14.970 | 21.380 | 0.5x | 5.3x | 0.2x | 0.3x |

### Simulation step max (ms)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 82.99 | 148.03 | 108.82 | 16.11 | 16.20 | 1.8x | 1.3x | 0.2x | 0.2x |
| 5000 | 155.00 | 103.63 | 138.63 | 58.24 | 24.12 | 0.7x | 0.9x | 0.4x | 0.2x |
| 20000 | 149.05 | 119.58 | 658.63 | 84.48 | 84.03 | 0.8x | 4.4x | 0.6x | 0.6x |

### Steps over 16.7 ms (count)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 22 | 8 | 44 | 0 | 0 | 0.4x | 2.0x | 0.0x | 0.0x |
| 5000 | 42 | 12 | 556 | 2 | 2 | 0.3x | 13.2x | 0.1x | 0.0x |
| 20000 | 90 | 30 | 318 | 12 | 13 | 0.3x | 3.5x | 0.1x | 0.1x |

### PSS mid-run (MB)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 43.0 | 159.3 | 171.7 | 211.9 | 127.9 | 3.7x | 4.0x | 4.9x | 3.0x |
| 5000 | 37.8 | 154.4 | 177.7 | 220.2 | 144.7 | 4.1x | 4.7x | 5.8x | 3.8x |
| 20000 | 37.2 | 154.8 | 195.6 | 238.9 | 203.2 | 4.2x | 5.3x | 6.4x | 5.5x |

### RSS mid-run (MB)

| N | codenameone | libgdx | godot-gdscript | godot-csharp | bevy | libgdx / CN1 | godot-gdscript / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|---|---|
| 1000 | 46.2 | 183.1 | 195.7 | 237.0 | 149.4 | 4.0x | 4.2x | 5.1x | 3.2x |
| 5000 | 41.0 | 178.1 | 201.8 | 245.3 | 166.2 | 4.3x | 4.9x | 6.0x | 4.1x |
| 20000 | 40.3 | 178.6 | 219.6 | 264.1 | 224.7 | 4.4x | 5.4x | 6.5x | 5.6x |

### Start, size, code

| | codenameone | libgdx | godot-gdscript | godot-csharp | bevy |
|---|---|---|---|---|---|
| First run of round, N=1000, page cache drop requested (ms) | 2087.5 | 3971.0 | 9031.5 | 5928.5 | 1547.0 |
| Warm start to first frame (ms, N=5000 runs) | 353.0 | 1491.0 | 1104.5 | 1685.0 | 298.0 |
| Distributable (MB, unpacked) | 7.1 | 13.1 | 98.8 | 153.8 | 40.0 |
| App code (non-blank lines) | 155 | 139 | 125 | 162 | 122 |

### libGDX JVM GC (median per run)

| N | collections | GC ms | frames over 16.7 ms with a collection since the previous frame |
|---|---|---|---|
| 1000 | 2 | 22 | 0 |
| 5000 | 2 | 22 | 0 |
| 20000 | 0 | 2 | 0 |

Errors: 0 runs.
## Notes and limits

- **Host.** Apple silicon Mac running a podman machine (12 vCPU, 48 GiB): arm64 Debian bookworm, Xvfb 1280x800, Mesa llvmpipe
  (software GL). The VM is shared with seven self-hosted GitHub Actions runner containers, two databases and another session's
  container, and none of them were stopped. Only ratios travel.
  - Render-limited numbers are suspect under software GL, so the in-app simulation step time is reported separately.
  - Every arm measures the step the same way: a monotonic clock around the step, 10 microsecond histogram buckets, p50 and p99
    from the histogram, max exact.
- **Every arm runs uncapped.**
  - libGDX: `setForegroundFPS(0)`, vsync off.
  - Godot: `max_fps=0`, vsync off.
  - Bevy: `PresentMode::AutoNoVsync`, though wgpu presenting through software GL still paces it.
  - Codename One: `Display.setNoSleep(true)`, so the EDT no longer sleeps out its frame-rate lock (15 ms by default) between
    cycles.

  The previously published series ran Codename One at that default pacing, about 16 ms a frame. `BENCH_CAPPED=1` reproduces it,
  and only the Codename One arm reads it.
- **This branch at the default pacing.** A 4x60 series of this branch, with only Codename One paced, ran at round loads of 7.91,
  6.03, 5.57 and 9.68. It is not the published one, and its numbers are not ratios against the tables above.
  - Median step: 0.030, 0.180 and 1.255 ms at 1k, 5k and 20k.
  - Step p99: 0.33, 1.42 and 23.3 ms. Slowest step: 12.7, 11.9 and 168 ms.
  - Steps over 16.7 ms at 20k: 10.9 per 1000.
  - PSS 36.7 to 37.3 MB.
  - Frames in the minute: 2,760 at 20k, against libGDX's 2,578. At 1k and 5k libGDX rendered 7.0x and 2.7x more, because the
    paced arm drew at most one frame every 16 ms or so.
- **Frame interval** is the time between consecutive frame callbacks of the arm's own loop. It includes drawing, which software
  GL dominates; the step columns are the comparable ones.
- **Codename One does not use `GameView` here.** On the native Linux build, `GameView` (GPU `RenderView`) ran its first frame and
  never a second in this container. The Linux peer renders offscreen and PNG-reads-back each frame, driven by a UITimer; this was
  not investigated.
  - The arm is a `Component` painted with `Graphics.fillRect` on `Form.registerAnimated`, the port's ordinary 2D path. So it has
    no Sprite scene and no GPU batching.
  - A `GameView` result needs that fixed first.
- **Toolchain.** The Codename One arm is compiled and translated by this checkout (`build-cn1.sh`: core, the Linux port and the
  translator from `maven/*/target` and `vm/ByteCodeTranslator`). `run.sh` re-translates whenever the translator jar or the game is
  newer than the last translation. The C is built in the image by clang 19 with ThinLTO off, standing in for the zig cc (LLVM 19,
  no LTO) the Linux builder ships with; see the Containerfile.
- **Cold start.** The first run of each round is the cold one. The page cache is dropped from the host through
  `podman machine ssh`, because the container's own write is refused, and bench.py now waits for every drop to be acknowledged.
  The previous series waited only for the first, so its cold starts (205 to 971 ms) cannot be compared with these.
- **Memory** is sampled 20 s after the first frame, for the whole process tree: PSS and RSS from smaps_rollup.
- **libGDX GC attribution.** A frame over 16.7 ms counts as GC-attributed when the JVM collection count changed since the previous
  frame (`gc_over`).
- **The Codename One step allocates nothing.** ParparVM's translator scalar-replaces the per-entity `Vec`, so the step's only
  allocation is the one-time cursor buffer. `tail-probes/run.sh gc` rebuilds the arm with `-DCN1_GC_CONFORM` and charges every
  stop of the step thread to a cause:
  - Uncapped, 20 s at 1k and at 20k: 1 collection each, 5 and 2 ms of stall in total. The 1k run's slowest step was 130 ms anyway.
  - At the default pacing, 20k for 60 s: 2 collections, 8 ms of stall in total, the largest single stop 1.9 ms. The step p99 and
    slowest step were 16.3 and 106 ms in that same run.
- **The tail needs no runtime.** `tail-probes/step-control.c` is the step's shape (a float loop over 20,000 entities, about 1.3
  ms), then busy "paint", then a sleep to the end of the frame. There is no runtime, no collector and no allocation.
  - `run.sh control 30 26 0` is the uncapped 20k arm: 26 ms of paint and no sleep. `run.sh control 30 12 17` is the arm at its
    default pacing.
  - Two interleaved pairs of 30 s runs gave these step tails:

    | Control shape | p99 (ms) | Slowest (ms) | Steps over 16.7 ms |
    |---|---|---|---|
    | 12 ms paint, 17 ms frame | 17.9 and 26.8 | 47 and 136 | 1.1% and 2.2% |
    | 26 ms paint, never sleeps | 33.6 and 195 | 145 and 733 | 2.9% and 23% |
  - A slowest step can be either of two things. In an earlier 60 s run of the paced shape, the guest charged 281 ms of thread CPU
    to a 284 ms step: the guest kernel never took the thread off the vCPU, so the host took the vCPU, and the guest's steal column
    read 0. The uncapped control's 733 ms step was charged 0 ms of CPU: the guest did not run the thread at all.
  - `tail-probes/run.sh threads` prints per-thread CPU, run-queue wait and timeslices over 20 s.
    - Uncapped at 20k, the Codename One EDT ran 18.0 s of CPU in 139 slices, with 26 ms of run-queue wait; the next busiest thread
      ran 0.45 s.
    - At the default pacing it ran 15.1 s with 128 ms of wait.
    - Bevy spread its frame over 12 llvmpipe threads, each with 3.7 to 4.7 s of CPU and 1.2 to 2.0 s of run-queue wait, and its
      own main thread ran 4.0 s.
  - So the Codename One step shares a thread with a software painter that never idles. A thread of that shape, with no runtime,
    gets this host's tail. The engines' step threads wait on llvmpipe for part of every frame.
- **Collision pair counts** differ between arms because floats and bounces round slightly differently; this is not a correctness
  comparison.
- **Godot C# build.** Godot C# runs from the .NET editor binary, as GDScript runs from the plain one, so the editor loads the Debug
  build of the C# assembly. `bench.csproj` compiles that build with `Optimize=true`. Its `gc_count` is `GC.CollectionCount(0)`,
  gen0 collections.
- **Not measured:**
  - MonoGame (skipped by the brief's "if cheap") and Unity (excluded).
  - A real GPU, and Windows or macOS builds.
  - JVM flags other than the defaults.
  - Installers.
