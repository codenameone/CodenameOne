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
