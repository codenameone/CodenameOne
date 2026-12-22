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
