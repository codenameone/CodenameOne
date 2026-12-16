# Codename One Java backend vs Actix Web

Same service on both sides: `GET /hello` returns `{"message":"Hello, v1"}`; `GET /alloc`
builds 10,000 small objects (`id` plus an `"item-N"` string), sums them and returns
`{"n":10000,"checksum":...}`. Reproduce with `JDK_8_HOME=<jdk8> ./run.sh 5` (writes
`results.json`; every sample is in it). Actix Web 4 (release: opt-level 3, LTO), Codename One
backend from this checkout. Host: Apple Silicon Mac, a podman linux/arm64 VM for section 3.

**Only 2 of 5 rounds survived the calibration rule** (rounds 1 and 2; the host was shared with
other CI and benchmark runs, 1-minute load average 28 to 58 on 16 cores). With two rounds a
"median" is the mean of two, so read the ratios as indications, not as 5-round medians.

## Medians (rounds kept: 1, 2)

| Measure | Codename One | Actix Web | CN1 / Actix |
|---|---|---|---|
| Edit to served, compile only (`javac` of the one file vs `cargo build`) | 0.33 s | 1.14 s | 0.29x (CN1 faster) |
| Edit to served, start to new response (JVM entry point vs debug binary) | 0.19 s | 0.019 s | 10x (Actix faster) |
| Edit to served, total | 0.51 s | 1.16 s | 0.44x (CN1 faster) |
| 5 unit tests, compiled, one JVM / `cargo test` | 0.68 s | 0.14 s | 4.9x (Actix faster) |
| Release startup to first response (container) | 14 ms | 15 ms | tie |
| Idle RSS (container) | 6.3 MB | 3.0 MB | 2.1x |
| Peak RSS under load, 128 MB cap | 64.9 MB | 4.0 MB | 16x |
| `/hello`, 1 connection | 12.4k req/s | 12.1k req/s | 1.03x (tie, noisy) |
| `/hello`, 8 connections | 63k req/s | 109k req/s | 0.58x |
| `/alloc`, 1 connection | 624 req/s | 2,055 req/s | 0.30x |
| `/alloc`, 8 connections | 652 req/s | 2,328 req/s | 0.28x |

With `Realtime.getInstance().setMemoryLimit(96 MB)` set (CN1 limited arm): peak RSS 64.0 MB,
startup 19 ms, `/hello` 13.5k and 93.6k req/s, `/alloc` 721 and 855 req/s (0.35x and 0.37x of
Actix). No arm was OOM-killed (`memory.events` `oom_kill` 0 in every kept round) and no request
failed. The cap made no measurable difference to memory here.

## What changed from the first version, and why

The first version timed Maven, ran ApacheBench on the Mac and let the CN1 server grow to 685 MB
because nothing capped it. Each choice below replaces one of those.

1. **Edit loop without Maven.** Maven's own startup is not what an IDE pays. CN1: the build
   classpath is computed once (`dependency:build-classpath`), the edit is compiled with `javac`
   of that one source into `target/classes` (annotation processing already ran, so `-proc:none`),
   then the JVM entry point `cn1:backend` itself launches, `bench.BackendApplication` (the main
   the annotation processor wrote to `META-INF/cn1-backend-main`, see `BackendRunMojo`), is
   started with `java -cp target/classes:<deps>` until the new string is served. Actix:
   `cargo build` (incremental debug, warmed before the edit) then the debug binary. Compile and
   start are reported apart. The CN1 compile starts a fresh `javac` JVM each time; an IDE keeps
   the compiler resident, so that column is if anything pessimistic for CN1. The start is a
   cold JVM with no hot reload, which is where CN1 loses.
2. **Tests without Maven.** Both are already compiled. CN1 runs the five JUnit 5 tests once in
   one JVM through the JUnit Platform Launcher (`cn1/tools/RunTests.java`; the Console launcher
   is not in the checkout's repository). Actix runs `cargo test`, one untimed run first. The
   CN1 time is mostly JVM start and class loading.
3. **Memory and throughput in one Linux container.** One container per round, `--cpus 2
   --memory 128m`, holds the three release servers in turn: the static musl arm64 binary from
   `cn1:backend-package` with `-Dcn1.backend.target=musl-arm64`, the same with the memory cap
   set in a static initializer of `Api` (the generated main cannot be named from user code), and
   Actix built in the same image (glibc, not musl). Each server is pinned to core 0, `oha`
   (6 s per phase, after a 2 s warm-up) to core 1. RSS is `VmRSS` sampled every 20 ms.
   **The load generator runs in a sidecar container sharing the network namespace but not the
   memory cgroup**: inside the 128 MB cap `oha`, which buffers every response, was itself
   OOM-killed. That is the one deviation from "both in the same container". `--cpuset-cpus` is
   unavailable to rootless podman, so pinning is `taskset` inside the containers and `--cpus 2`
   is a quota. The server therefore had one core, which is why `/hello` at 8 connections
   differs from the first version.
4. **Load control.** Three `awk` calibration loops per round (start, before the container
   phase, end), as in `scripts/embedded/bench/headless/run.sh`; a round is dropped when its
   worst loop is above 1.5x the fastest of all rounds. Load average and calibrations are in
   `results.json`. Rounds 3, 4 and 5 were dropped (calibration up to 10.5 s against 1.1 s).
   Round 3 and 5 also lost the CN1 arm because the copy of the binaries in the container had
   not finished when it started (exit 126); the harness now waits for them.

## Reading it

- **Memory**: under a real 128 MB cgroup the ParparVM collector stays well inside the cap (about
  65 MB peak). The 685 MB of the first version was an uncapped Mac process, not a leak, and the
  explicit `Realtime.setMemoryLimit` is not needed to survive here. It is still 16x Actix's 4 MB.
- **Allocation-heavy requests**: about 3x slower than Actix at 1 connection and at 8 (one core),
  the only gap that is not tooling. `/hello` at 1 connection ties; at 8 connections CN1 is
  0.58x, noisier than the rest.
- **Edit loop**: a one-file `javac` plus a cold JVM start beats `cargo build` in total, and loses
  badly on the start itself.

## Not done or not measured

Release rebuild time (dropped: not asked this time), tail latency, a JIT-warmed JVM under load,
Actix built for musl, and any round beyond the two the calibration rule kept.
