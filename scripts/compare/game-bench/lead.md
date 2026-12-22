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

