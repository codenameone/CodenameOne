# Rust port of CommonWorkloads

An honest "how close is Codename One to Rust" number: the eleven workloads of
`com.bench.CommonWorkloads` ported to safe, idiomatic Rust (`src/main.rs`).

- Same algorithms and Java semantics: wrapping `i32`/`i64` ops, `>>>` as an unsigned shift,
  Java `String.hashCode`, `%` on doubles as `fmod`. No `unsafe`, no SIMD intrinsics.
- Every workload returns the checksum Java returns. `run.sh` refuses to print ratios when any
  arm (Rust, ParparVM, HotSpot) disagrees.
- Release profile: `opt-level = 3`, `lto = true`, one codegen unit, `panic = "abort"`.
- The binary prints the same `BENCH <name> rep <n> ns=<ns> checksum=<long>` lines as
  `com.bench.Bench` (3 warmup runs, then N measured reps; `bench [reps] [onlyName]`).

## Run

```bash
export JDK_8_HOME=<jdk 8 home>
vm/benchmarks/rust/run.sh [rounds]
```

Builds the Rust binary, the ParparVM native build of `Bench` (`translate-and-build.sh`, ThinLTO,
Maven against the checkout's `maven/.m2-repo`), and the HotSpot classes, then runs the three arms
interleaved. Each round's value per workload is the median of that process's reps; the table is
the median over rounds. Ratios are only meaningful within one series on one machine. Results go
to `results.json`; see `RESULTS.md`.

Allocation notes: `objectAllocation` uses `Box` nodes (a real heap allocation per node, like
Java); `valueEscape` is a plain struct that LLVM keeps in registers, as HotSpot/ParparVM do.
