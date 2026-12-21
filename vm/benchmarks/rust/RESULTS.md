# Rust vs Codename One (ParparVM) vs HotSpot

Machine: macOS-26.6.2-arm64-arm-64bit-Mach-O arm64
Toolchains: rustc 1.97.1 (8bab26f4f 2026-07-14); Homebrew clang version 22.1.6; openjdk version "1.8.0_372"
Rounds: 5 interleaved (rust, parparvm, hotspot per round); per-process median of 5 reps (3 warmups), then median over rounds. Ratios valid only within this series.

All 11 checksums identical across Rust, ParparVM and HotSpot.

| workload | Rust ms | ParparVM ms | HotSpot ms | CN1/Rust | HotSpot/Rust |
|---|---|---|---|---|---|
| intArithmetic | 67.201 | 67.215 | 64.502 | 1.00 | 0.96 |
| longArithmetic | 45.879 | 45.735 | 42.896 | 1.00 | 0.93 |
| mathTranscendental | 336.57 | 189.652 | 463.67 | 0.56 | 1.38 |
| arraySequential | 10.437 | 10.564 | 16.92 | 1.01 | 1.62 |
| arrayRandom | 263.232 | 263.899 | 264.271 | 1.00 | 1.00 |
| objectAllocation | 88.995 | 15.038 | 11.346 | 0.17 | 0.13 |
| valueEscape | 6.255 | 4.151 | 8.183 | 0.66 | 1.31 |
| hashMapChurn | 20.281 | 17.067 | 20.6 | 0.84 | 1.02 |
| stringBuilding | 34.028 | 15.393 | 15.757 | 0.45 | 0.46 |
| recursion | 60.269 | 91.405 | 61.215 | 1.52 | 1.02 |
| quicksort | 92.422 | 92.55 | 93.714 | 1.00 | 1.01 |

Geomean CN1/Rust: **0.741**; HotSpot/Rust: 0.848.

Reading it: ratio below 1 means ParparVM is faster. The pure compute rows (int, long, arrayRandom, quicksort, arraySequential) are ~1.00, i.e. parity. Rows where Rust loses (objectAllocation, stringBuilding) are the system allocator (malloc/free per Box/String) against the VMs' bump allocation with batched collection; idiomatic safe Rust was kept rather than an arena. recursion (fib) is the one clear CN1 loss (1.52x): LLVM optimizes the Rust recursion more aggressively. mathTranscendental favours ParparVM (libm sin/cos via clang vs Rust's call path). The geomean is therefore not a pure-compute figure; the allocation rows pull it below 1.
