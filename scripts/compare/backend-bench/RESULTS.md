# Codename One Java backend vs Actix Web: an orders JSON service

**All throughput numbers are native (ParparVM, static musl, arm64) against native (Rust, Actix Web 4
release: opt-level 3, LTO, glibc), in one Linux container (`--cpus 3 --memory 128m`).** The
edit-loop rows in the microbenchmark section below are JVM development runs, not served code.
Neither side is hand-tuned: Codename One follows the guide's own pattern (build-generated JSON
codecs for Java records, `@Valid` constraints, `@RestController`); Actix uses `serde` derive and the
`web::Json` extractor. Apple Silicon host, podman linux/arm64 VM, 7 rounds all kept (calibration
loop worst 1.10 to 1.23 s, within 1.5x of the fastest). Reproduce: `orders.py` (sequence run) and
`orders_cells.py` (per-cell run), see "Files".

## The service

`POST /orders` (2,519 byte body: customer, email, address object, 20 lines of sku, description,
quantity, unitPrice) validates `sku` non-empty and `quantity > 0` (400 otherwise; both servers
answered 400 for each in every run), computes the total and answers the order with its id (it is
not stored: storing every POST would outgrow 128 MB on either side). `GET /orders/{id}` reads one
of 1,000 prefilled orders from an in-memory map (id 500: 2.4 KB). `GET /orders?limit=100` lists 100
of them (219,757 bytes). Both servers returned identical totals and list sizes. `GET /hello` is a
reference endpoint only, to compare with the earlier `/hello` benchmark; it is not application code.

## Method (and the change made mid-task)

Server pinned to cores 0 and 1 (`taskset -c 0,1`), `oha` in a sidecar container sharing the
network namespace (not the memory cgroup) on core 2, as in `scripts/embedded/bench/headless/run.sh`
(two server cores, load on the rest). The first attempt pinned one core and was discarded:
Codename One's collector runs on its own thread, and one core makes it compete with the request
threads. Warm-up 2 s, 5 s per cell, connections 1, 8, 32, 64. Arm order alternates per round.
**Two runs, because the first showed a defect that hid the rest:**

1. *Sequence run* (`orders-sequence-results.json`): one server process per arm per round, all 16
   cells in turn, as the earlier harness does. **The Codename One server was OOM-killed by the
   128 MB cgroup in all 7 of 7 rounds** (during the POST cells at 32 and 64 connections, or the
   list cells), so every later cell reads 0. Actix peaked at 9.9 MB and was never killed.
2. *Cell run* (`orders-cells-results.json`, the table below): a fresh server process for every cell,
   so a cell is not judged by what an earlier one did to the heap.

## Results: median of 7 rounds, fresh server per cell

req/s; latency is p50 / p99 in ms; peak RSS in MB (CN1 / Actix); last column is rounds in which
the Codename One server was OOM-killed in that cell (Actix: none).

| Cell | CN1 req/s | Actix req/s | CN1 / Actix | CN1 p50 / p99 | Actix p50 / p99 | Peak RSS | CN1 OOM |
|---|---|---|---|---|---|---|---|
| GET_hello_c1 | 26,340 | 20,874 | 1.26x | 0.04 / 0.10 | 0.05 / 0.10 | 26 / 8 | 0 |
| GET_hello_c8 | 219,573 | 172,471 | 1.27x | 0.03 / 0.06 | 0.04 / 0.11 | 28 / 8 | 0 |
| GET_hello_c32 | 219,710 | 207,373 | 1.06x | 0.13 / 0.44 | 0.14 / 0.29 | 30 / 8 | 0 |
| GET_hello_c64 | 214,724 | 212,339 | 1.01x | 0.27 / 0.81 | 0.26 / 0.59 | 31 / 8 | 0 |
| POST_orders_c1 | 13,654 | 22,158 | 0.62x | 0.06 / 0.20 | 0.03 / 0.10 | 64 / 8 | 0 |
| POST_orders_c8 | 22,338 | 177,889 | 0.13x | 0.20 / 4.18 | 0.04 / 0.14 | 100 / 8 | 0 |
| POST_orders_c32 | 22,460 | 221,022 | 0.10x | 0.85 / 7.40 | 0.14 / 0.23 | 102 / 9 | 0 |
| POST_orders_c64 | 21,736 | 211,259 | 0.10x | 1.86 / 10.27 | 0.28 / 0.50 | 105 / 10 | 0 |
| GET_orders_500_c1 | 22,724 | 19,252 | 1.18x | 0.04 / 0.09 | 0.05 / 0.08 | 22 / 8 | 0 |
| GET_orders_500_c8 | 96,571 | 179,642 | 0.54x | 0.06 / 0.18 | 0.04 / 0.10 | 24 / 8 | 0 |
| GET_orders_500_c32 | 98,376 | 205,516 | 0.48x | 0.23 / 2.37 | 0.14 / 0.30 | 25 / 8 | 0 |
| GET_orders_500_c64 | 96,494 | 207,402 | 0.47x | 0.50 / 4.98 | 0.29 / 0.53 | 28 / 9 | 0 |
| GET_orders_list_c1 | 940.45 | 2,962 | 0.32x | 0.98 / 1.79 | 0.31 / 0.77 | 62 / 9 | 0 |
| GET_orders_list_c8 | 1,348 | 6,702 | 0.20x | 5.08 / 17.27 | 1.00 / 5.08 | 58 / 9 | 0 |
| GET_orders_list_c32 | 1,574 | 7,865 | 0.20x | 19.22 / 41.31 | 4.00 / 6.14 | 103 / 9 | 0 |
| GET_orders_list_c64 | 68.87 | 7,785 | 0.01x | 42.69 / 72.14 | 8.12 / 11.47 | 116 / 10 | 2 |

Reading it, honestly:

- `/hello` (the reference): Codename One ties or wins, 1.0x to 1.27x of Actix, which agrees with the
  earlier embedded benchmark's direction (Codename One at 1.31x axum's peak on `/json`, 32
  connections). The earlier microbenchmark here showed 0.58x at 8 connections only because the server
  had one core; with two the collector has its own. Same-endpoint numbers differ from the
  embedded harness only in hardware, JSON body size and the 128 MB cap.
- A realistic JSON body changes the picture. `GET /orders/{id}` (2.4 KB response): CN1 is 1.18x
  at one connection and about 0.5x at 8 to 64. `POST /orders`: 0.62x at one connection and
  **about 0.10x at 8 or more** (22k against 180k to 220k req/s). The list (220 KB, about 4,800
  allocations per response on the Rust side): 0.2x to 0.3x, and at 64 connections the Codename One
  server was killed by the cap in 2 of 7 rounds, hence 69 req/s.
- Latency follows: CN1 p99 is 10 to 50x Actix's on POST at 8+ connections; both are sub-millisecond
  at one connection.
- I did not find the cause of the POST gap (parse of a 2.5 KB body into records plus validation plus
  re-encoding); it is the largest finding here and worth a profile before anyone quotes it.

## Memory (container, median of 7)

| | Codename One | Actix |
|---|---|---|
| Idle RSS / PSS (2 s after first response) | 40.7 / 40.8 MB | 7.7 / 7.3 MB |
| Peak RSS, sequence run | 115.6 MB (OOM-killed 7 of 7 rounds) | 9.9 MB |
| Peak PSS, sequence run | 115.7 MB | 9.4 MB |
| Steady 200 req/s POST for 10 s: server CPU / PSS | 2.8 % of one core / 36.1 MB | 0.9 % / 7.2 MB |
| Cold start to first response | 13.9 ms | 14.7 ms |

CN1 idle PSS (41 MB) is far above the earlier microbenchmark's 6 MB: this service holds 1,000
prefilled orders (20 line records each) and runs with two cores. I did not separate the two
causes. Under the 128 MB cgroup the collector does not keep a high-allocation workload inside the
cap at 32+ connections; the earlier `Realtime.setMemoryLimit(96 MB)` variant was not re-run here.

## Allocation per request

Codename One's native build reports no GC counters (`RuntimeGauges.gcCount()` and `gcTime()` answer
NaN on ParparVM), so there is **no Codename One number**. Rust, from a separate instrumented build
(counting global allocator, never used for the throughput runs; 2,000 requests each, macOS host):
`/hello` 21 allocations and 20.6 KB; `POST /orders` 79 and 42.4 KB; `GET /orders/{id}` 73 and
30.8 KB; `GET /orders?limit=100` 4,835 and 1,012 KB per request.

## Code size, binary size, build-time type safety

| | Codename One | Actix |
|---|---|---|
| Application lines (non-blank, non-comment: DTOs, handlers, validation, prefill; includes `package`/`import`/`use`) | 73 (5 files: 4 records, 1 controller) | 69 (1 file) |
| Release binary | 13.0 MB (static musl, ParparVM runtime included) | 3.7 MB (stripped, dynamic glibc) |

Type safety at build time: Codename One writes the JSON codec for each record at build time (no
reflection at run time) and generates the `@Valid`, `@Min` and `@NotEmpty` checks as code; a
constraint on a type that cannot carry it fails the build. Actix checks the same through `serde`
derive (a missing field or wrong type is a 400 from the extractor); its two validation rules are
written by hand in the handler, which the CN1 side expresses as annotations.

## Not done

Codename One GC counters, Codename One allocation per request, a rerun with `setMemoryLimit`, and a
profile of the POST path.

## Files

`orders.py` and `orders_inner.py` (sequence run), `orders_cells.py` (cell run),
`cn1-orders/`, `actix-orders/`; data in `orders-sequence-results.json`,
`orders-cells-results.json`, `orders-rust-allocs.json`; summary in `results.json`.

## Microbenchmarks (`/hello`, `/alloc`; earlier run, 1 core per server)

Same service on both sides: `GET /hello` returns `{"message":"Hello, v1"}`; `GET /alloc`
builds 10,000 small objects (`id` plus an `"item-N"` string), sums them and returns
`{"n":10000,"checksum":...}`. Reproduce with `JDK_8_HOME=<jdk8> ./run.sh 5` (writes
`results.json`; every sample is in it). Actix Web 4 (release: opt-level 3, LTO), Codename One
backend from this checkout. Host: Apple Silicon Mac, a podman linux/arm64 VM for section 3.

**Only 2 of 5 rounds survived the calibration rule** (rounds 1 and 2; the host was shared with
other CI and benchmark runs, 1-minute load average 28 to 58 on 16 cores). With two rounds a
"median" is the mean of two, so read the ratios as indications, not as 5-round medians.

### Medians (rounds kept: 1, 2)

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

### What changed from the first version, and why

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

### Reading it

- **Memory**: under a real 128 MB cgroup the ParparVM collector stays well inside the cap (about
  65 MB peak). The 685 MB of the first version was an uncapped Mac process, not a leak, and the
  explicit `Realtime.setMemoryLimit` is not needed to survive here. It is still 16x Actix's 4 MB.
- **Allocation-heavy requests**: about 3x slower than Actix at 1 connection and at 8 (one core),
  the only gap that is not tooling. `/hello` at 1 connection ties; at 8 connections CN1 is
  0.58x, noisier than the rest.
- **Edit loop**: a one-file `javac` plus a cold JVM start beats `cargo build` in total, and loses
  badly on the start itself.

### Not done or not measured

Release rebuild time (dropped: not asked this time), tail latency, a JIT-warmed JVM under load,
Actix built for musl, and any round beyond the two the calibration rule kept.
