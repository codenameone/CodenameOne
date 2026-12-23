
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
