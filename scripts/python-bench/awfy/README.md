# Are We Fast Yet, on Codename One Python

[Are We Fast Yet](https://github.com/smarr/are-we-fast-yet) (AWFY) is a
cross-language benchmark suite with a Python port. Python implementers already
know it, and nobody here wrote it. `awfy.py` runs it on Codename One Python,
CPython, CPython's JIT and PyPy. The method copies Laurence Tratt's
[Adapting CPython for yk](https://tratt.net/laurie/blog/2026/adapting_cpython_for_yk.html):

| | |
|---|---|
| Suite | AWFY's Python port at a pinned commit (`COMMIT` in `awfy.py`), fetched at run time and never edited |
| Programs | The 13 of Tratt's table, at AWFY's standard sizes; Havlak on request |
| Executions | N process executions per cell (`--rounds`), 10 in-process iterations each |
| Statistic | Mean with a bootstrapped 99% confidence interval; never "best of" |
| Headline | Whole-process wall clock, start-up and warm-up included |
| Warm-up | Every iteration's time is kept and printed as a curve |
| CPython | python-build-standalone: PGO, LTO, `--enable-experimental-jit=yes-off` |
| CPython JIT | The same binary with `PYTHON_JIT=1`, confirmed on before every round |

## One override, no edits

AWFY's `run.py` finds a benchmark with `__import__(name.lower())` and
`getattr`, which a closed-world build refuses. `overlay/` is written over the
fetched tree. It holds `cn1-python.properties` and an override body that names
the same classes. No AWFY file is changed. The suite is fetched rather than
vendored because its files carry several licenses, Richards' among them.

## Busy machines: read the ratios

A development machine is never quiet. Every round runs every arm once per
benchmark, interleaved and in a rotating order, so background load lands on
all arms alike. The figure to read is the **ratio to CPython within a round**,
with its CI bootstrapped from the per-round ratios. The seconds table is
there for completeness. Publish only from a run with many rounds
(`--rounds 30`).

## Running it

The native arm is a real ParparVM binary (Python -> Java -> C -> clang -O3,
Linux port), so on any host the run goes through the benchmark container:

```bash
# install the framework into the checkout's repository: see build_parparvm.sh
scripts/python-bench/container/awfy.sh --rounds 5 \
    --md /cn1/scripts/python-bench/target/awfy.md --json /cn1/scripts/python-bench/target/awfy.json
# while iterating on one program
AWFY_NO_BUILD=1 scripts/python-bench/container/awfy.sh --rounds 3 --iterations 3 --bench Richards
```

Without the container, `awfy.py --size --python <cpython>` times one CPython
iteration of every program, and `--cn1-jvm` adds the JVM build as a reference
row. HotSpot is a JIT, so that row says nothing about the native binary.
