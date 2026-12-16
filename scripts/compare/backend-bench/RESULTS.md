# Codename One Java backend vs Actix Web

Same service on both sides: `GET /hello` returns `{"message":"Hello, v1"}`; `GET /alloc`
builds 10,000 small objects (`id` plus an `"item-N"` string), sums them and returns
`{"n":10000,"checksum":...}`. Reproduce with `JDK_8_HOME=<jdk8> ./run.sh 5`
(writes `results.json`). Medians of 5 rounds, Apple Silicon Mac (16 cores), Actix Web 4.23
(release: opt-level 3, LTO), Codename One `cn1:backend` and `cn1:backend-package` (native
binary, clang) from this checkout.

| Measure | Codename One | Actix Web | CN1 / Actix |
|---|---|---|---|
| Edit to new response served (dev run: `mvn process-classes cn1:backend` vs `cargo run`) | 2.1 s | 0.56 s | 3.8x (Actix faster) |
| Release rebuild after a one-string edit (native backend build vs `cargo build --release`) | 25.5 s | 15.0 s | 1.7x (Actix faster) |
| Unit tests, 5 tests, warm (`mvn test` vs `cargo test`) | 2.65 s | 0.12 s | 22x (Actix faster) |
| Startup to first response (release) | 15 ms | 15 ms | 0.97x (tie) |
| Idle RSS (release) | 14.2 MB | 4.1 MB | 3.5x (Actix smaller) |
| Peak RSS under load (release) | 685 MB | 16 MB | 42x (Actix smaller) |
| `/alloc`, 1 connection | 2,930 req/s | 3,030 req/s | 0.97x (tie) |
| `/alloc`, 8 connections | 7,090 req/s | 24,000 req/s | 0.30x (Actix 3.4x faster) |
| `/hello`, 8 connections | 140k req/s | 149k req/s | 0.94x (near tie) |

## Reading it honestly

Actix wins every row except startup, where they tie, and single-connection allocation and
plain `/hello`, which are within noise-to-6%. The large gaps:

- **Unit tests**: Maven starts a fresh JVM per test class (`reuseForks=false`, as the docs
  prescribe), cargo runs a prebuilt binary. The 2.65 s is mostly JVM and Maven startup.
- **Edit loop**: the CN1 dev run is a fresh JVM per edit (no hot reload exists), through Maven.
- **Allocation under concurrency**: with one connection the native CN1 binary matches Actix.
  At 8 connections it is 3.4x slower and its peak RSS balloons to ~685 MB versus 16 MB: the
  ParparVM collector is not reclaiming the 10k-object garbage as fast as eight requests
  produce it. This is the one place the benchmark found a real weakness rather than
  tooling overhead. Not investigated further here.
- Idle RSS: 14 MB vs 4 MB.

## Method and caveats

- Per round, both arms run back to back (tests, edit loop, release rebuild, then startup /
  RSS / load), so host contention hits both. The host is shared (a podman VM runs CI
  containers); the 1-minute load average at round start was 31, 28, 14, 21, 24 on 16 cores, so
  absolute numbers are noisy and only the within-series ratios mean anything.
- Edit loop: the timer starts at the edit of the handler string and stops when the new string
  is served. Dependencies and the previous build are warm; the debug build of Actix is
  rebuilt (untimed) before each edit so only the edit's incremental work is measured.
  Maven runs offline against `maven/.m2-repo`.
- Tests: five equivalent tests per side (status, content type, JSON field, alloc count, 404).
  CN1 uses `@BackendTest` + `MockMvc` (in process, no socket); Actix uses
  `actix_web::test` (also in process). An untimed run precedes each timed run.
  The CN1 test classpath needs `sqlite-jdbc` and `slf4j-api` because the default backend
  wiring opens an in-memory SQLite database.
- Load: ApacheBench (`ab -k`), 300 warm-up, 1,500 requests at 1 connection, 4,000 at 8,
  20,000 `/hello` at 8; ab and both servers share the machine. Peak RSS is sampled every 50 ms
  (process plus children).
- Native CN1 build ran locally (about 25 s), so nothing was skipped.
- Not measured: tail latency, JIT-warmed JVM serving (the `cn1:backend` JVM mode under load),
  and other Actix tuning (worker count is the default, one per core).
