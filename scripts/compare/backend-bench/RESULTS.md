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


## orders: all frameworks

The same orders API (POST /orders with validation, GET /orders/{id}, GET /orders?limit=100, 1,000 prefilled orders, same JSON shapes,
400 on empty `sku` or `quantity` < 1, 404 on a missing id, list ordered by id) in 11 more arms, run by `orders_grid.py` with the
`orders_cells.py` method: one container `--cpus 3 --memory 128m`, server on cores 0,1, `oha` on core 2, a fresh server process for every
cell, 5 s cells after a 2 s c4 warm-up, arm order rotated per (round, cell), calibration filter. Sources and the container build scripts (`build-java.sh`, `build-other.sh`; Node, Python and .NET arms build in their own images) are in `grid/`. Every arm passed the
conformance requests (`orders_grid.py ... check`: 400/400/404, same totals as Actix, list of 100 ordered by id) except Spring JVM, which
is killed before it answers (below).

**Read before quoting:**

- **These arms were measured with a one-core load generator** (`oha` on core 2), which caps a cell near 175k req/s. The four-arm re-run
  below gives the generator two cores.
- **3 rounds, not 7** (12 arms x 10 cells x 3 rounds is already about 2 hours); all 3 kept by the calibration filter. Medians of 3.
- **CN1 column: see "orders: Codename One after the runtime fixes" below.** The table above does not include CN1. Its numbers from before the
  runtime fixes (e.g. POST c8 22,338 req/s, list c8 1,348 req/s) stay in `orders-cells-results.json` and the earlier sections.
- **JVMs run with `-Xmx96m`** (both JVM and the two GraalVM native images, which take the same flag) so the heap fits the 128 MB cap; metaspace,
  stacks and code cache come on top. No other flag was added. JDK 21 (Temurin), default GC for the container (Serial).
- **Spring Boot on the JVM is OOM-killed by the cgroup during startup in 27 of 30 cells** and never answers; at `--memory 512m` the same
  jar answers in 4 s. That is a result about a 128 MB cap, not a bug. Quarkus and Micronaut on the JVM fit but sit at the cap
  (idle RSS 112 MB) and the cells with 5 ms-class collections turn into thrash: req/s of tens, p99 of seconds.
- **Express and NestJS (Node 18) show the same thrash** (idle RSS 108 MB, 20 to 40 req/s on the large cells, some cells killed). Node was
  not tuned (`--max-old-space-size`); the arms are "as launched". Node is 18 because that is what the harness image carries.
- **A fresh process per cell with a 2 s warm-up penalizes every JIT runtime** (the JVM, Node, Python); the native arms do not pay it.
- Single-process arms (Node, uvicorn with one worker) use one of the two server cores. Django (gunicorn) was skipped for time.
- ASP.NET is .NET 8 Native AOT with hand-written validation (minimal APIs have no declarative validation before .NET 10). Go's net/http
  arm validates by hand; Gin uses `binding` tags (validator); Spring, Quarkus and Micronaut use Jakarta Bean Validation; FastAPI pydantic;
  Express express-validator; NestJS class-validator. Every arm has no access log.
- FastAPI maps its default 422 to 400 with an exception handler.
- App LOC: non-blank source lines excluding the `/hello` reference endpoint (Actix also excludes its count-alloc feature); build files
  and properties are not counted. Dependencies: transitive third-party packages from each arm's own manifest, framework included (Actix:
  crates in Cargo.lock minus the project; .NET: no NuGet packages, the shared framework is not counted). Artifact: the deployable only
  (jar, binary or app dir with node_modules / site-packages); runtimes are separate (`_runtime_mb` in `grid-meta.json`: JDK 347 MB, Python
  stdlib 31 MB; Node not measured). Start = process start to first 200 on `/hello` in a warm container, not a cold page cache.
- Skipped: Django; the Quarkus/Spring native images were built with Oracle GraalVM 21, not Mandrel.

| Arm | start ms | idle RSS / PSS MB | steady 200 req/s: CPU% / PSS MB | OOM or dead cells | artifact MB | app LOC | runtime deps |
|---|---|---|---|---|---|---|---|
| Actix Web 4 (Rust) | 13 | 7.6 / 7.2 | 1.0 / 7.2 | 0 of 30 | 3.5 | 63 | 156 |
| Go net/http + encoding/json | 14 | 12.2 / 12.3 | 2.9 / 12.2 | 0 of 30 | 5.2 | 89 | 0 |
| Gin (Go) | 19 | 19.7 / 19.8 | 2.0 / 18.9 | 0 of 30 | 7.9 | 81 | 16 |
| Express 4 (Node 18) | 301 | 108.2 / 107.5 | 51.9 / 109.8 | 6 of 30 | 10.4 | 39 | 72 |
| NestJS 10 (Node 18) | 627 | 107.5 / 107.3 | 52.9 / 107.7 | 4 of 30 | 44.3 | 66 | 117 |
| FastAPI + uvicorn (Py 3.11) | 314 | 59.1 / 54.9 | 4.1 / 55.0 | 0 of 30 | 38.8 | 54 | 17 |
| ASP.NET Core 8 minimal API, Native AOT | 56 | 27.4 / 27.0 | 5.0 / 27.3 | 0 of 30 | 10.8 | 37 | 0 |
| Spring Boot 3.3 (JVM 21) | - | 112.0 / 111.9 | 106.4 / 111.0 | 27 of 30 | 20.6 | 56 | 39 |
| Spring Boot 3.3 (GraalVM native) | 156 | 97.7 / 97.3 | 4.8 / 96.9 | 0 of 30 | 91.4 | 56 | 39 |
| Quarkus 3.15 (JVM 21) | 795 | 112.2 / 112.1 | 136.3 / 113.8 | 5 of 30 | 19.3 | 72 | 121 |
| Quarkus 3.15 (GraalVM native) | 61 | 68.7 / 68.2 | 4.3 / 60.9 | 0 of 30 | 65.0 | 72 | 121 |
| Micronaut 4.6 (JVM 21) | 728 | 113.4 / 112.7 | 134.4 / 114.9 | 0 of 30 | 10.6 | 57 | 36 |

req/s (median)

| Arm | POST c1 | POST c8 | POST c64 | GET c1 | GET c8 | GET c64 | list c1 | list c8 | list c64 |
|---|---|---|---|---|---|---|---|---|---|
| Actix Web 4 (Rust) | 16,565 | 184,863 | 131,920 | 17,402 | 144,461 | 232,029 | 3,380 | 6,367 | 7,493 |
| Go net/http + encoding/json | 11,583 | 43,561 | 45,579 | 15,067 | 108,041 | 186,797 | 2,966 | 6,867 | 6,705 |
| Gin (Go) | 10,959 | 22,291 | 42,216 | 16,066 | 122,704 | 164,948 | 2,781 | 5,610 | 5,148 |
| Express 4 (Node 18) | 24 | 28 | 35 | 30 | 35 | 40 | 432 | 989 | 215 |
| NestJS 10 (Node 18) | 22 | 23 | 39 | 21 | 20 | 25 | 704 | 185 | 34 |
| FastAPI + uvicorn (Py 3.11) | 6,198 | 12,114 | 12,036 | 8,617 | 15,425 | 16,301 | 502 | 467 | 565 |
| ASP.NET Core 8 minimal API, Native AOT | 15,555 | 63,500 | 66,544 | 23,377 | 75,664 | 154,044 | 2,060 | 4,155 | 2,178 |
| Spring Boot 3.3 (JVM 21) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Spring Boot 3.3 (GraalVM native) | 7,762 | 14,037 | 23,502 | 10,858 | 26,882 | 27,387 | 1,203 | 2,861 | 3,035 |
| Quarkus 3.15 (JVM 21) | 49 | 45 | 13 | 364 | 1,188 | 78 | 57 | 63 | 32 |
| Quarkus 3.15 (GraalVM native) | 4,822 | 22,164 | 17,875 | 9,989 | 40,565 | 94,094 | 1,114 | 1,971 | 2,833 |
| Micronaut 4.6 (JVM 21) | 724 | 1,703 | 3,204 | 5,321 | 10,430 | 15,876 | 277 | 301 | 629 |

p99 latency ms (median)

| Arm | POST c1 | POST c8 | POST c64 | GET c1 | GET c8 | GET c64 | list c1 | list c8 | list c64 |
|---|---|---|---|---|---|---|---|---|---|
| Actix Web 4 (Rust) | 0.10 | 0.08 | 4.29 | 0.10 | 0.19 | 0.44 | 0.41 | 5.45 | 18.63 |
| Go net/http + encoding/json | 0.20 | 0.69 | 5.46 | 0.16 | 0.29 | 1.48 | 0.41 | 2.61 | 26.89 |
| Gin (Go) | 0.19 | 4.54 | 6.04 | 0.09 | 0.21 | 1.86 | 0.60 | 4.25 | 44.49 |
| Express 4 (Node 18) | 100.55 | 452.01 | 3,196.41 | 156.79 | 426.20 | 3,357.71 | 49.64 | 30.69 | 936.74 |
| NestJS 10 (Node 18) | 83.97 | 532.56 | 2,890.28 | 85.71 | 764.05 | 3,784.68 | 2.74 | 280.15 | 1,634.95 |
| FastAPI + uvicorn (Py 3.11) | 0.41 | 1.23 | 10.27 | 0.15 | 1.00 | 7.61 | 3.02 | 31.74 | 224.02 |
| ASP.NET Core 8 minimal API, Native AOT | 0.18 | 0.54 | 4.79 | 0.09 | 0.38 | 1.41 | 2.52 | 5.35 | 49.97 |
| Spring Boot 3.3 (JVM 21) | - | - | - | - | - | - | - | - | - |
| Spring Boot 3.3 (GraalVM native) | 0.37 | 3.46 | 7.96 | 0.54 | 1.21 | 6.82 | 1.96 | 14.24 | 71.62 |
| Quarkus 3.15 (JVM 21) | 56.96 | 796.56 | 4,832.21 | 38.17 | 51.80 | 3,789.97 | 69.85 | 422.65 | 1,305.30 |
| Quarkus 3.15 (GraalVM native) | 0.41 | 3.01 | 11.51 | 0.26 | 1.26 | 4.14 | 3.87 | 11.10 | 56.55 |
| Micronaut 4.6 (JVM 21) | 46.27 | 88.52 | 53.36 | 2.80 | 14.17 | 29.76 | 25.21 | 61.69 | 226.47 |


## orders: Codename One after the runtime fixes

CN1 re-run through the same grid harness (`orders_grid.py`: 128 MB, server on cores 0,1, fresh server per cell, calibration filter),
with Actix, Go net/http and ASP.NET AOT run again beside it as references. The CN1 server was built fresh at
the current runtime (musl-arm64, `cn1-orders`; faster JSON parsing and request path, and a collector fix). All four arms pass the
conformance check. Raw samples: `orders-grid-cn1-results.json`; tables from `grid_report_cn1.py`.

- **Method changes from the earlier runs:** the load generator (`oha`) now has two cores of its own, the calibration runs inside the VM
  before every cell, and only 200 responses count as `rps`. With one generator core the closed loop capped a cell near 175k req/s, so
  the earlier GET figures of every server were floors.
- **6 rounds run, all 6 kept by the calibration filter.** Medians of 6.
- **Earlier re-runs, one-core generator** (same harness otherwise): two intermediate runtime states measured POST c8 at 63,703 req/s
  and list c8 at 9,378 (6 rounds), and POST c8 at 42,469 and list c8 at 4,412 (5 rounds). Before any runtime fix (`orders-cells-results.json`): POST c8 22,338, list c8 1,348.
- **Footprint, measured per cell:** peak RSS under POST (median over rounds, c8 / c64): CN1 43.5 / 43.9 MB, Actix 7.8 / 10.2, Go 15.2 / 16.0,
  ASP.NET 24.7 / 25.4. Binary: CN1 13,145,584 bytes (12.5 MB).
- Start is process start to first 200 on `/hello`, polled, so 8 to 13 ms is the polling floor for the native arms, not a measured difference.
- Artifact is the deployable binary; CN1 has no runtime dependencies (the runtime is in the binary). Actix lists the crates in its Cargo.lock.
- Go, ASP.NET (same sources, `grid/`) and Actix (`actix-orders/`) are the binaries of the earlier re-runs.

| Arm | start ms | idle RSS / PSS MB | steady 200 req/s: CPU% / PSS MB | OOM or dead cells | artifact MB | runtime deps |
|---|---|---|---|---|---|---|
| Codename One backend (ParparVM, musl) | 8 | 33.9 / 34.1 | 2.7 / 27.1 | 0 of 60 | 12.5 | 0 |
| Actix Web 4 (Rust) | 8 | 7.7 / 7.1 | 1.5 / 7.1 | 0 of 60 | 3.5 | 156 |
| Go net/http + encoding/json | 13 | 12.4 / 12.6 | 4.2 / 12.4 | 0 of 60 | 5.2 | 0 |
| ASP.NET Core 8 minimal API, Native AOT | 31 | 24.4 / 23.6 | 10.8 / 23.6 | 0 of 60 | 10.8 | 0 |

req/s (median)

| Arm | POST c1 | POST c8 | POST c64 | GET c1 | GET c8 | GET c64 | list c1 | list c8 | list c64 |
|---|---|---|---|---|---|---|---|---|---|
| Codename One backend (ParparVM, musl) | 20,448 | 94,094 | 89,609 | 23,123 | 252,772 | 294,753 | 4,567 | 9,939 | 9,630 |
| Actix Web 4 (Rust) | 17,855 | 179,199 | 220,534 | 19,050 | 151,403 | 348,869 | 3,461 | 8,202 | 8,156 |
| Go net/http + encoding/json | 12,036 | 50,358 | 54,636 | 16,055 | 100,170 | 182,133 | 3,066 | 7,076 | 7,048 |
| ASP.NET Core 8 minimal API, Native AOT | 17,087 | 62,995 | 73,335 | 20,795 | 120,014 | 185,019 | 2,140 | 4,319 | 4,386 |

p99 latency ms (median)

| Arm | POST c1 | POST c8 | POST c64 | GET c1 | GET c8 | GET c64 | list c1 | list c8 | list c64 |
|---|---|---|---|---|---|---|---|---|---|
| Codename One backend (ParparVM, musl) | 0.07 | 0.79 | 5.41 | 0.07 | 0.06 | 0.49 | 0.27 | 1.30 | 14.12 |
| Actix Web 4 (Rust) | 0.07 | 0.08 | 0.38 | 0.07 | 0.08 | 0.26 | 0.33 | 1.08 | 9.31 |
| Go net/http + encoding/json | 0.14 | 0.57 | 4.07 | 0.08 | 0.21 | 1.50 | 0.38 | 2.57 | 25.73 |
| ASP.NET Core 8 minimal API, Native AOT | 0.08 | 0.42 | 4.58 | 0.06 | 0.12 | 0.91 | 0.54 | 4.76 | 22.63 |

### Three server cores

The same four arms, same binaries and method, with the server on cores 0,1,2 (`orders-grid-3core-results.json`). 6 rounds, all 6 kept.
Codename One's collector runs on its own thread, so a third core is where it is meant to run. The other framework arms were not run
this way; compare them with the two-core tables above.

| Arm | start ms | idle RSS / PSS MB | steady 200 req/s: CPU% / PSS MB | OOM or dead cells | artifact MB | runtime deps |
|---|---|---|---|---|---|---|
| Codename One backend (ParparVM, musl) | 9 | 33.4 / 33.5 | 2.8 / 30.9 | 0 of 60 | 12.5 | 0 |
| Actix Web 4 (Rust) | 8 | 7.8 / 7.2 | 1.4 / 7.3 | 0 of 60 | 3.5 | 156 |
| Go net/http + encoding/json | 11 | 12.6 / 12.9 | 4.3 / 12.6 | 0 of 60 | 5.2 | 0 |
| ASP.NET Core 8 minimal API, Native AOT | 36 | 29.2 / 28.6 | 10.7 / 28.9 | 0 of 60 | 10.8 | 0 |

req/s (median)

| Arm | POST c1 | POST c8 | POST c64 | GET c1 | GET c8 | GET c64 | list c1 | list c8 | list c64 |
|---|---|---|---|---|---|---|---|---|---|
| Codename One backend (ParparVM, musl) | 20,401 | 133,217 | 104,461 | 23,646 | 354,426 | 417,872 | 4,596 | 14,972 | 14,626 |
| Actix Web 4 (Rust) | 17,629 | 129,635 | 325,102 | 18,870 | 132,844 | 437,244 | 3,473 | 12,302 | 11,523 |
| Go net/http + encoding/json | 11,980 | 67,355 | 75,095 | 15,328 | 142,096 | 268,420 | 2,963 | 10,589 | 10,517 |
| ASP.NET Core 8 minimal API, Native AOT | 15,527 | 89,970 | 113,618 | 21,927 | 150,763 | 244,733 | 2,258 | 6,407 | 6,483 |

p99 latency ms (median)

| Arm | POST c1 | POST c8 | POST c64 | GET c1 | GET c8 | GET c64 | list c1 | list c8 | list c64 |
|---|---|---|---|---|---|---|---|---|---|
| Codename One backend (ParparVM, musl) | 0.07 | 0.12 | 10.51 | 0.06 | 0.05 | 0.45 | 0.27 | 0.87 | 8.72 |
| Actix Web 4 (Rust) | 0.07 | 0.09 | 0.25 | 0.06 | 0.09 | 0.24 | 0.33 | 0.82 | 6.95 |
| Go net/http + encoding/json | 0.15 | 0.48 | 3.69 | 0.09 | 0.19 | 1.15 | 0.39 | 1.86 | 20.99 |
| ASP.NET Core 8 minimal API, Native AOT | 0.10 | 0.35 | 2.55 | 0.07 | 0.10 | 1.17 | 0.54 | 4.84 | 16.97 |



**Files:** `orders_grid.py` (driver), `grid_inner.py` (container halves, from `orders_inner.py`), `grid_meta.sh` (LOC, deps, artifact size), `grid_report.py` (tables and `results.json` merge), `grid/` (the 11 apps; `orders-grid-results.json` has all samples, `grid-meta.json` the static metrics).

## orders: every arm in one run

All ten arms in one interleaved run, so no ratio crosses two runs: `orders_grid.py` with the two-core load generator, 6 rounds, the
same container limits as above. The host was busy with other jobs for the whole run (1-minute load average 13.3, 16.2, 25.0, 26.7, 31.1, 16.4), so the
calibration filter would have kept one round of six. `samerun_summary.py` keeps all six and reports, per cell, the median request
rate and, in brackets, the median over rounds of Codename One's rate divided by that arm's rate in the same round. Absolute rates are
lower than a quiet host gives; the ratios are the result. Raw rounds: `orders-samerun-rounds.json`; summary:
`orders-samerun-results.json` (`python3 -I samerun_summary.py orders-samerun-rounds.json` regenerates it).

| Arm | Start (ms) | Idle RSS (MB) | POST c1 | POST c8 | POST c64 | GET one c1 | GET one c8 | GET one c64 | list 100 c1 | list 100 c8 | list 100 c64 |
|---|---|---|---|---|---|---|---|---|---|---|---|
| Gin | 29 | 19.1 | 9,700 (2.0x) | 36,916 (2.0x) | 41,464 (1.8x) | 8,151 (1.7x) | 57,543 (2.5x) | 70,280 (2.3x) | 1,365 (1.6x) | 2,262 (2.0x) | 3,256 (2.2x) |
| Express (Node.js) | 381 | 106.0 | 39 (505.1x) | 37 (2369.4x) | under 1 (1451.4x) | 2,009 (5.6x) | 29 (6335.4x) | 9 (661.5x) | 613 (3.8x) | 279 (23.5x) | under 1 (50.9x) |
| NestJS (Node.js) | 894 | 106.8 | 27 (704.6x) | 32 (2273.6x) | 38 (1728.1x) | 17 (946.6x) | 15 (9416.8x) | 21 (8158.7x) | 407 (6.3x) | 183 (17.9x) | under 1 (266.4x) |
| FastAPI | 443 | 59.1 | 5,865 (3.1x) | 9,961 (7.5x) | 11,195 (6.7x) | 3,649 (4.6x) | 12,716 (12.9x) | 10,426 (16.6x) | 201 (8.3x) | 382 (19.7x) | 501 (16.6x) |
| Spring Boot, native image | 182 | 97.3 | 5,365 (3.1x) | 14,516 (5.3x) | 20,848 (3.6x) | 6,998 (3.6x) | 25,895 (6.3x) | 32,387 (6.3x) | 565 (3.2x) | 2,198 (3.6x) | 1,864 (3.8x) |
| Spring Boot, JVM | never up | 112.8 | none served | none served | none served | none served | none served | none served | none served | none served | none served |
| Quarkus, native image | 119 | 70.3 | 2,051 (6.0x) | 23,358 (3.3x) | 13,393 (4.7x) | 9,946 (2.1x) | 49,640 (3.4x) | 60,711 (3.4x) | 1,315 (2.8x) | 2,411 (3.1x) | 793 (7.8x) |
| Quarkus, JVM | 1001 | 111.9 | 108 (187.4x) | 647 (91.1x) | under 1 (2827.3x) | 438 (93.3x) | 45 (2626.0x) | 44 (4734.9x) | 143 (11.5x) | 206 (37.6x) | none served |
| Micronaut, JVM | 816 | 113.2 | 584 (25.8x) | 1,499 (46.1x) | 919 (60.3x) | 2,867 (3.5x) | 12,442 (11.3x) | 14,693 (12.6x) | 326 (10.4x) | 582 (12.1x) | 651 (13.8x) |
| Codename One backend (ParparVM, musl) | 21 | 28.8 | 19,091 | 76,028 | 72,899 | 17,618 | 156,483 | 192,795 | 3,375 | 7,284 | 7,875 |

- Re-checked against Gin with the server built from the runtime as it is merged (6 more rounds, host load 26 to 84): medians of
  Codename One over Gin from 1.64 (GET one, c64) to 2.44 (POST, c1), the same range as the table. Two rounds at load 84 and 26
  had Gin ahead at 8 connections on POST and GET one; the median of every cell stayed above 1.6.
- A bracketed ratio is the median of six per-round ratios, so it need not equal the quotient of the two medians shown.
- Spring Boot on the JVM never answered inside 128 MB. Quarkus on the JVM ran out of memory in 12 of its 54 cells.
- Express and NestJS idled at about 106 MB of the 128 MB cap and served tens of requests a second from eight connections on; the run
  recorded no out-of-memory kill for either, so the cause is not established. Read their concurrent cells with that in mind.

## orders: audit of the Actix POST number

This audit was made on the earlier re-run (one-core generator, an intermediate runtime state); its figures are that run's, not the tables above.
Its closed-loop finding is why the generator now has two cores.

Actix's POST c8 (184k req/s) is 3 to 4 times every other native arm and above its own GET, so it was checked from outside the harness
(`audit/`: `probe.py` + `run.sh`, a second load client `lc.c`, `strace.sh`; raw output in `audit/probe-c8.log`). Same container limits and
pinning as the grid, same binaries, 4 s cells at c8. **Verdict: the number is real and the work is equal.**

- **Same request.** `oha` sends `POST /orders HTTP/1.1`, `content-type: application/json`, `content-length: 2519`, keep-alive, body
  byte-identical to the conformance body, to every arm.
- **Same response, all 200.** Under load every arm answered 200 only, with the whole order: 2,545 bytes a response from Actix and
  Codename One, 2,544 Go, 2,543 ASP.NET (GET 2,250 to 2,252, list 219.6 to 219.8 KB). No short body, no closed connection.
- **Every arm parses and validates under load.** `quantity: 0`, a body cut by one byte and a body cut at 1,200 bytes each got 100% 400
  from all four arms at c8.
- **The kernel agrees.** Loopback carried 5,463 bytes a request for Actix (5,480 Go, 5,511 ASP.NET, 5,502 Codename One): 856 MB/s at
  172k req/s. Under `strace -c` Actix made 1.00 `recvfrom` and 1.00 `sendto` a request (Go 1.03 `read`, 1.00 `write`).
- **A second client agrees.** `lc.c` (8 blocking threads on core 2, checks status and length of each response): Actix 135k req/s, 0
  non-200, bodies 2,545 to 2,546 bytes; ASP.NET 56k, Codename One 58k. It is a slower client, and the ranking and sizes are the same.
- **No extra cores.** Every server thread of every arm has affinity 0-1 (Actix 4 threads, Go 6, Codename One 5, ASP.NET 16).

Server CPU (from `/proc/<pid>/stat`) at c8:

| Arm | POST req/s | cores used | CPU-s per 100k POST | per 100k GET | per 100k list | per 100k `/hello` | parse + validate, MB/s per core |
|---|---|---|---|---|---|---|---|
| Actix Web 4 (Rust) | 171,635 | 1.40 | 0.89 | 0.63 | 26.6 | 0.36 | ~970 |
| Codename One backend | 66,827 | 1.54 | 2.35 | 0.91 | 19.9 | 0.81 | ~175 |
| ASP.NET Core 8 AOT | 61,610 | 1.54 | 2.53 | 1.36 | 46.9 | 1.21 | ~215 |
| Go net/http + encoding/json | 49,104 | 1.50 | 3.13 | 0.94 | 28.3 | 0.65 | ~115 |

The last column is 2,519 request bytes over (POST CPU minus GET CPU), an estimate: a GET writes the same-size order without reading one.

- **Why Actix is that fast:** serde_json's derived deserializer parses the 2.5 KB order in about 2.6 us of CPU; Go's reflection-driven
  `encoding/json` takes about 22 us, System.Text.Json about 12, Codename One about 14. Actix also spends less on a request before any
  JSON (`/hello`: 3.6 us against 6.5 to 12.1).
- **Why its POST is not slower than its GET:** at c8 the Actix cells are bound by the closed loop, not the server. POST, GET and
  `/hello` all land at 172k to 179k req/s while the server uses 1.40, 0.97 and 0.57 of its 2 cores, and `oha` 0.71 to 0.77 of its one.
  Actix's c8 figures (and any cell near 170k to 210k, Codename One's GET included) are therefore floors; the CPU column is the comparison.
- **Harness hardening, no number changed:** `oha`'s `requestsPerSec` counts 4xx/5xx and refused connections (a dead server scores 136k
  req/s of `ECONNREFUSED`). `grid_inner.py` and `orders_inner.py` now report 200s only as `rps` and keep the raw figure as `rps_all`.
  None of the 216 four-arm cells published above had a non-200 or an error, so the tables stand and nothing was re-run.

## orders: Ktor and Dropwizard with the JIT stopped at C1

Both JVM arms ran out of memory in the 128 MB container. A second interleaved run of 5 rounds put Codename One, plain Ktor and Dropwizard,
and the same jars with `-XX:TieredStopAtLevel=1` (same `-Xmx96m`; launchers `ktor-jvm-c1` and `dropwizard-jvm-c1` in `grid/build-java.sh`)
through `orders_grid.py`. The host's 1-minute load average per round was 20.7, 37.6, 9.3, 18.4 and 10.2. Raw rounds:
`orders-jvm-c1-rounds.json`; summary: `orders-jvm-c1-results.json` (`python3 -I samerun_summary.py orders-jvm-c1-rounds.json`).

| Arm | Idle RSS (MB) | Cells failed for memory (of 50) | Rounds with a failure (of 5) | GET one c8 | POST c8 | list 100 c8 |
|---|---|---|---|---|---|---|
| Codename One | 30.8 | 0 | 0 | 165,762 | 62,605 | 9,542 |
| Ktor | 112.7 | 8 | 5 | 1,353 | 697 | 646 |
| Ktor, C1 only | 96.5 | 0 | 0 | 15,889 | 7,152 | 1,130 |
| Dropwizard | 111.7 | 15 | 5 | 506 | 71 | 85 |
| Dropwizard, C1 only | 106.3 | 8 | 5 | 17,487 | 9,225 | 935 |

Native memory tracking after warm-up, read once with the cap lifted (committed MB): Ktor 128.0 (heap 31.2, metaspace 23.0, JIT code 28.5,
compiler arenas 4.2, class archive 13.7), with C1 100.3; Dropwizard 131.6 (heap 26.9, metaspace 28.1, JIT code 32.2, compiler arenas 11.3,
class archive 13.7), with C1 93.8.
