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

