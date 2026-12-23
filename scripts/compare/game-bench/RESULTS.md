# Game benchmark: Codename One vs libGDX vs Godot (C#) vs Bevy

N rectangles (1k, 5k, 20k) bounce in a 1280x800 world; each step builds one small `Vec` per entity
and counts AABB overlaps through a uniform grid. 60 s per run, 4 interleaved rounds, medians.
Every arm is set to run uncapped. Bevy is still paced by wgpu presenting through software GL: its median frame at 1k was 24 to
58 ms while its step took about 0.1 ms, so its frame counts measure that path more than the engine. Arms:

- Codename One: native Linux build, ParparVM, clang 19 without LTO. `Display.setNoSleep(true)` turns off its frame-rate lock.
- libGDX: LWJGL3, OpenJDK 17, default G1.
- Godot 4.3 .NET with C# (`godot-cs/Main.cs`, .NET 8). `Vec` is a class, so it is a heap allocation for the .NET GC.
- Bevy 0.14: Rust, wgpu on the GL backend.

The Godot arm draws in `_draw`.

ParparVM's translator turns the step's `new Vec(...)` into a C struct local (scalar replacement), so after the first step, which
allocates the cell cursor buffer once, the Codename One step allocates nothing. HotSpot's escape analysis can do the same for
libGDX; Rust never heap-allocates it; .NET allocates it.

Load average inside the podman VM at the start of each round (1 minute): 8.64, 7.05, 9.41, 16.48. The VM also hosts seven
self-hosted GitHub Actions runner containers and other containers, none of them stopped. The Mac that runs the VM was
busy with other build work too, which the VM's load average does not count. So this is a loaded 12 vCPU machine on a loaded host.
Read the ratios below as this host under this load, not as engine constants; how much they varied is below. Not run:
MonoGame, Unity (excluded).

## Where Codename One wins

- **Median simulation step, at every N and in every round of this series.**
  - 1k: 0.03 ms (0.05 in round 4). libGDX, Godot C# and Bevy ran 0.07 to 0.12 ms.
  - 5k: 0.19 ms (0.31 in round 4), against libGDX 0.30-0.52, Godot C# 0.35-0.49 and Bevy 0.31-0.38.
  - 20k: 1.39 to 1.40 ms (2.35 in round 4), against libGDX 2.64-4.11, Godot C# 2.51-4.71 and Bevy 1.89-2.86. Round 4 was close:
    2.35 against Bevy's 2.44.
  - The margin varied between rounds and runs, and not in step with the VM's recorded load; see the notes. In a second series,
    of an earlier build with Codename One at its default pacing, Bevy's 20k median was the lower in one round of four.
  - On a quiet host the engines may be level or ahead. The previously published series ran on a quieter VM (load 3 to 4), and
    the engines' median steps there were a third to a half of these: Bevy 0.05, 0.175 and 1.10 ms at 1k, 5k and 20k, libGDX
    0.035, 0.19 and 1.63 ms, Godot C# 0.035, 0.19 and 1.575 ms. Codename One's 20k median was 1.20 to 1.40 ms in seven of the
    eight rounds of the two series here, and 2.35 ms in the eighth. Bevy's 1.10 ms is below all of them, and at 5k all three
    engines were level with Codename One. Those are different series and builds; no one interleaved series has measured the arms
    on a quiet host.
  - The translator changes behind this series did most of the step's gain. With the same compiler, in an interleaved A/B on the
    same host, the previous translator's step was 0.35, 0.90 and 5.33 ms at 1k, 5k and 20k, and the new one's 0.05, 0.305 and
    2.245 ms. The previously published series, at 0.63 and 2.50 ms (5k, 20k), behind all three engines, also used gcc 12 instead
    of clang 19.
- **Step p99 at 1k:** 0.46 ms, the lowest in every round. libGDX 2.55, Godot C# 1.02, Bevy 1.35.
- **Frames.** Codename One rendered the most frames at every N: 47,409, 9,435 and 2,073 in the minute at 1k, 5k and 20k.
  - libGDX rendered 7,578, 4,895 and 1,628, Godot C# 4,151, 2,382 and 1,139, and Bevy 1,410, 1,073 and 788 (paced by its
    presentation, see above).
  - It had the most in every round at 1k and 5k, and in 3 of 4 rounds at 20k: in round 1 libGDX rendered 2,258 to its 2,117.
  - Median frame interval: 0.56, 2.62 and 12.39 ms, the lowest at every N. libGDX ran 3.90, 8.48 and 26.91 ms.
  - Slowest frame: 250 to 263 ms at every N, the lowest of the four. The others ran 291 to 911 ms.
  - Share of frames over 16.7 ms, median per run: 0.8% at 1k, 7.5% at 5k and 38% at 20k. libGDX had 9.2%, 16% and 92%; Godot C#
    and Bevy 21% to 100%.
  - Frame-interval p99 was the lowest at 1k (13.1 ms against 71 to 220). At 5k it was level with libGDX (71.3 against 73.5 ms).
  - Frames include drawing: Codename One's own 2D path in software, against the engines' GL through Mesa llvmpipe. Nothing here
    ran on a GPU.
- **Memory.** Mid-run PSS is 37.2 to 43.0 MB (medians), 37.1 to 44.3 MB across all runs.
  - The others: libGDX 154-159 MB, Godot C# 212-239 MB, Bevy 128-203 MB.
  - That is 3.0x (Bevy at 1k) to 6.4x (Godot C# at 20k) less.
- **Footprint.** 7.1 MB unpacked, the smallest. libGDX is 13.1 MB plus a JDK, Bevy 40.0 MB.
  - Godot's .NET editor binary was used as the runtime: 153.8 MB with the .NET assemblies but without the .NET runtime itself.
    So no Godot size is charted.

## Where Codename One loses

- **The step tail at 5k and 20k.**

  | | Codename One | libGDX | Godot C# | Bevy |
  |---|---|---|---|---|
  | Step p99, 5k (ms) | 7.43 | 6.46 | 2.91 | 3.89 |
  | Step p99, 20k (ms) | 61.9 | 30.9 | 15.0 | 21.4 |
  | Slowest step, 1k / 5k / 20k (ms) | 83 / 155 / 149 | 148 / 104 / 120 | 16 / 58 / 84 | 16 / 24 / 84 |
  | Steps over 16.7 ms per 1000 (median per run), 1k / 5k / 20k | 0.4 / 4.6 / 44.9 | 1.2 / 2.3 / 24.5 | 0.1 / 1.0 / 9.2 | 0.3 / 1.4 / 16.9 |

  - The Codename One arm paints in software on the thread that runs the step. Uncapped, that thread never idles: at 20k it ran
    18.9 s of CPU in 20 s.
  - The other arms hand drawing to llvmpipe's worker threads and wait for them, so their step thread is idle for part of every
    frame.
  - A loop in plain C with no runtime that never idles also gets a long tail on this host. In two 30 s runs its step p99 was 49
    and 69 ms and its slowest step 112 and 102 ms. Interleaved runs of the same loop sleeping out a 17 ms frame had a p99 of 24
    and 22 ms and a slowest step of 61 and 68 ms.
  - That control paints 26 ms a frame, about twice the arm's median frame of 12.4 ms, and it ran later than the series, with the
    Mac at a load average of 60 to 69. So it shows the host makes such a tail by itself, not how much of Codename One's tail
    comes from the host.
  - A Codename One game run uncapped on this port carries the tail. Moving the port's painting off the step's thread is what would
    change it, and that has not been done.
  - At the default frame-rate lock, in a separate 4x60 series, the 20k p99 was 23.3 ms and the slowest step 168 ms. See the notes.
- **Start.**
  - Cold start, the first run of each round at N=1000 after a host page cache drop: Bevy 1547 ms median, Codename One 2088 ms.
    Bevy was lower in rounds 1 to 3, Codename One in round 4. This series did not confirm its drops, and Bevy's 925 ms in round 2
    looks like one that had not finished. libGDX took 3971 ms and Godot C# 5929 ms.
  - Warm start to the first frame (the N=5000 runs): Bevy 298 ms, Codename One 353 ms. Bevy was lower in rounds 1 to 3. libGDX took
    1491 ms and Godot C# 1685 ms.
- **Frame-interval p99 at 20k:** Godot C# 160 ms against Codename One's 171 ms.

## What this does and does not say about GC

libGDX collected 0 to 2 times per run, and in 10 of its 12 runs no frame over 16.7 ms followed a collection (1 in each of
the other two). Godot C# ran 11 to 164
gen0 collections per run.

A `-DCN1_GC_CONFORM` build of the Codename One arm in the same container charges every stop of the step thread to a cause:

- Uncapped, 20 s at 1k and at 20k: 1 collection each, with 5 ms and 2 ms of mutator stall in total.
- Their slowest steps were still 39 ms at 1k and 98 ms at 20k.

So Codename One's tail is not its collector. Neither is libGDX's: 2 of its 10734 frames over 16.7 ms followed a collection,
and the rest did not. Godot C# records only a
count of collections, not when they ran, so this says nothing either way about its tail.
# Game benchmark: Codename One vs libGDX vs Godot (C#) vs Bevy

Codename One pacing: uncapped (Display.setNoSleep(true)).

Median over interleaved rounds. Ratio columns are arm / Codename One: above 1x the arm has the larger value, which is the
worse one in every table except frames rendered.

### Frame interval p99 (ms)

| N | codenameone | libgdx | godot-csharp | bevy | libgdx / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 13.14 | 71.25 | 77.38 | 219.93 | 5.4x | 5.9x | 16.7x |
| 5000 | 71.32 | 73.46 | 138.59 | 256.26 | 1.0x | 1.9x | 3.6x |
| 20000 | 171.13 | 205.45 | 160.08 | 250.82 | 1.2x | 0.9x | 1.5x |

### Frame interval max (ms)

| N | codenameone | libgdx | godot-csharp | bevy | libgdx / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 250.14 | 750.65 | 491.91 | 854.17 | 3.0x | 2.0x | 3.4x |
| 5000 | 253.22 | 549.96 | 291.16 | 795.94 | 2.2x | 1.1x | 3.1x |
| 20000 | 262.92 | 911.42 | 878.79 | 649.37 | 3.5x | 3.3x | 2.5x |

### Frame interval p50 (ms)

| N | codenameone | libgdx | godot-csharp | bevy | libgdx / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 0.56 | 3.90 | 10.61 | 33.16 | 7.0x | 18.9x | 59.2x |
| 5000 | 2.62 | 8.48 | 16.42 | 42.73 | 3.2x | 6.3x | 16.3x |
| 20000 | 12.39 | 26.91 | 44.72 | 63.72 | 2.2x | 3.6x | 5.1x |

### Frames over 16.7 ms (count in the run)

| N | codenameone | libgdx | godot-csharp | bevy | libgdx / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 366 | 668 | 846 | 1342 | 1.8x | 2.3x | 3.7x |
| 5000 | 688 | 747 | 1155 | 1067 | 1.1x | 1.7x | 1.6x |
| 20000 | 813 | 1420 | 1139 | 787 | 1.7x | 1.4x | 1.0x |

### Frames rendered in the run

| N | codenameone | libgdx | godot-csharp | bevy | libgdx / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 47409 | 7578 | 4151 | 1410 | 0.2x | 0.09x | 0.03x |
| 5000 | 9435 | 4895 | 2382 | 1073 | 0.5x | 0.3x | 0.1x |
| 20000 | 2073 | 1628 | 1139 | 788 | 0.8x | 0.5x | 0.4x |

### Simulation step p50 (ms, in-app)

| N | codenameone | libgdx | godot-csharp | bevy | libgdx / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 0.030 | 0.105 | 0.105 | 0.095 | 3.5x | 3.5x | 3.2x |
| 5000 | 0.190 | 0.410 | 0.410 | 0.350 | 2.2x | 2.2x | 1.8x |
| 20000 | 1.400 | 3.090 | 3.205 | 2.260 | 2.2x | 2.3x | 1.6x |

### Simulation step p99 (ms)

| N | codenameone | libgdx | godot-csharp | bevy | libgdx / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 0.455 | 2.550 | 1.020 | 1.345 | 5.6x | 2.2x | 3.0x |
| 5000 | 7.430 | 6.460 | 2.910 | 3.890 | 0.9x | 0.4x | 0.5x |
| 20000 | 61.860 | 30.890 | 14.970 | 21.380 | 0.5x | 0.2x | 0.3x |

### Simulation step max (ms)

| N | codenameone | libgdx | godot-csharp | bevy | libgdx / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 82.99 | 148.03 | 16.11 | 16.20 | 1.8x | 0.2x | 0.2x |
| 5000 | 155.00 | 103.63 | 58.24 | 24.12 | 0.7x | 0.4x | 0.2x |
| 20000 | 149.05 | 119.58 | 84.48 | 84.03 | 0.8x | 0.6x | 0.6x |

### Steps over 16.7 ms (count)

| N | codenameone | libgdx | godot-csharp | bevy | libgdx / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 22 | 8 | 1 | 1 | 0.4x | 0.02x | 0.02x |
| 5000 | 42 | 12 | 3 | 2 | 0.3x | 0.06x | 0.04x |
| 20000 | 91 | 30 | 13 | 13 | 0.3x | 0.1x | 0.1x |

### PSS mid-run (MB)

| N | codenameone | libgdx | godot-csharp | bevy | libgdx / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 43.0 | 159.3 | 211.9 | 127.9 | 3.7x | 4.9x | 3.0x |
| 5000 | 37.8 | 154.4 | 220.2 | 144.7 | 4.1x | 5.8x | 3.8x |
| 20000 | 37.2 | 154.8 | 238.9 | 203.2 | 4.2x | 6.4x | 5.5x |

### RSS mid-run (MB)

| N | codenameone | libgdx | godot-csharp | bevy | libgdx / CN1 | godot-csharp / CN1 | bevy / CN1 |
|---|---|---|---|---|---|---|---|
| 1000 | 46.2 | 183.1 | 237.0 | 149.4 | 4.0x | 5.1x | 3.2x |
| 5000 | 41.0 | 178.1 | 245.3 | 166.2 | 4.3x | 6.0x | 4.1x |
| 20000 | 40.3 | 178.6 | 264.1 | 224.7 | 4.4x | 6.5x | 5.6x |

### Start, size, code

| | codenameone | libgdx | godot-csharp | bevy |
|---|---|---|---|---|
| First run of round, N=1000, after a requested (not confirmed) page cache drop (ms) | 2088 | 3971 | 5929 | 1547 |
| Warm start to first frame (ms, N=5000 runs) | 353 | 1491 | 1685 | 298 |
| Distributable (MB, unpacked) | 7.1 | 13.1 | 153.8 | 40.0 |
| App code (non-blank lines) | 155 | 139 | 162 | 122 |

### libGDX JVM GC (median per run)

| N | collections | GC ms | frames over 16.7 ms with a collection since the previous frame |
|---|---|---|---|
| 1000 | 2 | 23 | 0 |
| 5000 | 2 | 22 | 0 |
| 20000 | 1 | 2 | 0 |

Errors: 0 runs.
This series did not record whether each cold run's page cache drop completed, so its cold starts are unconfirmed.
This series did not record exit statuses, so a run that crashed at exit is not shown.
## Notes and limits

- **Host.** Apple silicon Mac running a podman machine (12 vCPU, 48 GiB): arm64 Debian bookworm, Xvfb 1280x800, Mesa llvmpipe
  (software GL). The VM is shared with seven self-hosted GitHub Actions runner containers, two databases and another
  container, and none of them were stopped. The Mac itself was also running other build work. The VM's load average does not count
  that.
  - The ratios move between rounds and runs. Across the eight rounds of the two series here (this one and the paced one below),
    the Codename One median step at 20k was 1.20 to 1.40 ms in seven and 2.35 ms in the eighth, 1.96x from lowest to highest.
    Over the same rounds the engines' 20k medians spanned 1.9x to 2.3x (libGDX 2.18 to 4.11 ms, Godot C# 2.05 to 4.71 ms, Bevy
    1.29 to 2.86 ms). The spread did not follow the VM's recorded load: in round 2 of the paced series (load 6.03) Bevy's 20k
    median, 1.29 ms, was below Codename One's 1.30 ms, and in round 3 (load 5.57, its quietest) it was 1.60 against 1.23. The
    tail probes, run later with the Mac at a load average of 39 to 64, measured Codename One's 20k step at 2.27 ms uncapped
    against Bevy's 2.53 in the first batch, and at 2.31 ms at the default pacing against Godot C#'s 3.63 and libGDX's 4.09 in the
    second.
  - Render-limited numbers are suspect under software GL, so the in-app simulation step time is reported separately.
  - Every arm reads the step from a monotonic clock, into 10 microsecond histogram buckets, with p50 and p99 from the histogram
    and the max exact. The interval is not the same work in every arm. libGDX's runs from the top of `render()`, so it also
    covers two reads of the JVM's collection count (`gcCountNow()`, a walk of the GC MXBeans), one of them never used, and on a
    frame over 16.7 ms a third. Measured on this image's OpenJDK 17, with the same two garbage collector beans, warm, the pair
    took 2.0 microseconds at the median and 2.8 to 12 at p99: about 2% of libGDX's 1k median step, 0.5% at 5k and under 0.1%
    at 20k, and less than one histogram bucket at every N. Taken whole off libGDX's medians, it would move the libGDX ratio from
    3.5x to 3.4x at 1k and from 2.2x to 2.1x at 5k, and not at 20k. The series was measured with those reads in place, so they
    stay in the source.
- **Every arm runs uncapped.**
  - libGDX: `setForegroundFPS(0)`, vsync off.
  - Godot: `max_fps=0`, vsync off.
  - Bevy: `PresentMode::AutoNoVsync`, though wgpu presenting through software GL still paces it.
  - Codename One: `Display.setNoSleep(true)`, so the EDT no longer sleeps out its frame-rate lock (15 ms by default) between
    cycles.

  The previously published series ran Codename One at that default pacing, about 16 ms a frame. `BENCH_CAPPED=1` reproduces it,
  and only the Codename One arm reads it.
- **An earlier build at the default pacing.** A 4x60 series run before `BENCH_CAPPED` existed, so Codename One kept Display's
  default frame-rate lock while every engine ran uncapped. Its game source is this one without the four lines of that switch
  (151 non-blank lines against 155), translated by the translator as it stood then. It ran at round loads of 7.91, 6.03, 5.57
  and 9.68. It is not the published one, and its numbers are not ratios against the tables above. Its runs are in
  `data/runs-paced.jsonl`.
  - Median step: 0.030, 0.180 and 1.255 ms at 1k, 5k and 20k.
  - Step p99: 0.33, 1.42 and 23.3 ms. Slowest step: 12.7, 11.9 and 168 ms.
  - Steps over 16.7 ms at 20k: 10.9 per 1000.
  - PSS 36.7 to 37.3 MB (medians).
  - Frames in the minute: 2,761 at 20k, against libGDX's 2,578. At 1k and 5k libGDX rendered 7.0x and 2.7x more, because the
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
  translator from `maven/*/target` and `vm/ByteCodeTranslator`). `run.sh` re-translates whenever the translator, JavaAPI, core,
  the Linux port or its C natives, the game, `build-cn1.sh` or `translate.sh` is newer than the last translation, and refuses to
  run while the translator's sources are newer than its jar, which carries the C runtime. The C is built in the image by clang
  19 with ThinLTO off, standing in for the zig cc (LLVM 19, no LTO) the Linux builder ships with; see the Containerfile.
  - The previously published series built this arm with the image's default compiler, gcc 12, and the previous translator. Its
    Codename One step, 0.63 and 2.50 ms at 5k and 20k, therefore mixes the compiler change with the translator's.
  - The translator alone, same compiler: the game was translated twice, against the same core, port and JavaAPI, once by the
    translator as of commit 6919a519a7 and once by the one this series used, then both were built in this image with clang 19
    and run interleaved, uncapped, for 4 rounds of 30 s. The Mac's load average was 20 to 114 during the runs, and the A/B's
    absolute numbers are higher than the series'. Median step at 1k, 5k and 20k: 0.35, 0.90 and 5.33 ms with the previous
    translator, 0.05, 0.305 and 2.245 ms with the new one. The new one was lower in every round at every N. Every run is in
    `data/translator-ab.txt`.
- **Cold start.** The first run of each round is the cold one. The page cache is dropped from the host through
  `podman machine ssh`, because the container's own write is refused. In this series that drop was not confirmed: the
  host acknowledged it whether or not the command succeeded, and bench.py waited at most 4 s for the acknowledgement and
  then started the run anyway. A drop that took longer may have landed after the run began, or not at all; Bevy's 925 ms
  in round 2, against 1562 and 1532 ms in rounds 1 and 3, looks like one. bench.py now waits up to 10 s, the host
  acknowledges only a drop that succeeded, and each cold run records which it got (`cache_drop`); only a confirmed one
  counts. The previous series waited only for the first, so its cold starts (205 to 971 ms) cannot be compared with these.
- **Memory** is sampled 20 s after the first frame, for the whole process tree: PSS and RSS from smaps_rollup.
- **libGDX GC attribution.** A frame over 16.7 ms counts as GC-attributed when the JVM collection count changed since the previous
  frame (`gc_over`).
- **After its first, the Codename One step allocates nothing.** ParparVM's translator scalar-replaces the per-entity `Vec`, so
  the step's only allocation is the cell cursor buffer, made once, by the first step. `tail-probes/run.sh gc` rebuilds the arm
  with `-DCN1_GC_CONFORM` and charges every stop of the step thread to a cause:
  - Uncapped, 20 s at 1k and at 20k: 1 collection each, 5 and 2 ms of stall in total, the largest single stop 0.9 and 1.2 ms.
    The slowest steps were 39 and 98 ms anyway.
  - At the default pacing, 20k for 60 s: 2 collections, 10 ms of stall in total, the largest single stop 4.0 ms. The step p99
    and slowest step were 12.4 and 67 ms in that same run.
- **The probes ran after the series, in two batches**, with the Mac at a load average of 39 to 82. Their output is in
  `data/tail-probes-1.txt` (the arm uncapped, Bevy and the control) and `data/tail-probes-2.txt` (the arm at its default pacing,
  libGDX and Godot C#).
- **A thread that never idles gets a long tail on this host, runtime or not.** `tail-probes/step-control.c` is the step's
  shape (a float loop over 20,000 entities, about 1.3 ms), then busy "paint", then a sleep to the end of the frame. There is no
  runtime, no collector and no allocation.
  - `./tail-probes/run.sh control 30 26 0` stands in for the uncapped 20k arm: 26 ms of paint and no sleep. That is more paint than the arm
    had, whose median frame was 12.4 ms. `./tail-probes/run.sh control 30 12 17` is the arm at its default pacing.
  - So the control shows the host makes a tail of this kind by itself. It does not measure how much of Codename One's tail
    comes from the host.
  - Two interleaved pairs of 30 s runs gave these step tails:

    | Control shape | p99 (ms) | Slowest (ms) | Steps over 16.7 ms |
    |---|---|---|---|
    | 12 ms paint, 17 ms frame | 24.5 and 21.9 | 61 and 68 | 2.2% and 1.9% |
    | 26 ms paint, never sleeps | 48.6 and 69.0 | 112 and 102 | 6.3% and 5.8% |
  - Either way the slowest step is the host's. In the first never-sleeping run, the 112 ms step was charged 112 ms of thread
    CPU: the guest kernel never took the thread off its vCPU, so the host took the vCPU, and the guest's steal column read 0. In
    the second, the 102 ms step was charged 52 ms: for the rest the guest did not run the thread at all.
  - `tail-probes/run.sh threads` prints per-thread CPU, run-queue wait and timeslices over 20 s, at 20k.
    - Uncapped, the Codename One EDT ran 18.9 s of CPU in 107 slices, with 6 ms of run-queue wait; the next busiest thread ran
      0.68 s.
    - At the default pacing it ran 16.9 s in 971 slices, with 232 ms of wait. At 20k almost every frame took longer than 16.7
      ms, so even paced the thread was busy for 85% of the run.
    - Bevy's main thread ran 3.7 s in 11,296 slices. Its 12 llvmpipe threads ran 4.9 to 6.1 s each, with 1.1 to 1.8 s of
      run-queue wait.
    - libGDX (`threads "java -jar /w/libgdx/target/game-1.jar"`): its main thread ran 11.5 s in 2,750 slices, and 12 llvmpipe
      threads 2.5 to 4.1 s each.
    - Godot C#: its main thread ran 11.4 s in 6,066 slices, and 12 llvmpipe threads 2.6 to 4.4 s each.
  - So the Codename One step shares a thread with a software painter that never idles. A thread of that shape, with no runtime,
    gets this host's tail. The engines' step threads ran 11.4 to 11.5 s of the 20 (Bevy's 3.7 s) and gave up the core thousands
    of times while llvmpipe drew.
- **Collision pair counts** differ between arms because floats and bounces round slightly differently; this is not a correctness
  comparison.
- **Godot C# build.** Godot C# runs from the .NET editor binary, so the editor loads the Debug build of the C#
  assembly. `bench.csproj` compiles that build with `Optimize=true`. Its `gc_count` is `GC.CollectionCount(0)`,
  gen0 collections.
- **Not measured:**
  - MonoGame (not built for this run) and Unity (excluded).
  - A real GPU, and Windows or macOS builds.
  - JVM flags other than the defaults.
  - Installers.
