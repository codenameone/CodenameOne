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
