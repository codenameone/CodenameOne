# Verdict brief: judging researched competitor files

The second pass over a batch. Research wrote the competitor's facts with
`r: tbd`. This pass compares each cell with Codename One's value and writes the
parts of the page that argue.

Inputs: `docs/website/data/compare/dimensions.yaml` (each row's `cn1` value),
`docs/website/data/compare/evidence.yaml` (the measurements, `ev:<id>`), and the
competitor file.

1. **Verdicts.** For every cell, replace `r: tbd` with:
   - `win`: Codename One's value is technically better on that row: more targets,
     smaller, faster, less memory, no Mac needed, fewer packages, a UI an OS update
     cannot restyle, and so on.
   - `loss`: the competitor's is better. Be honest: ecosystem size, mindshare, a
     platform Codename One lacks, raw speed where a measurement says so. How the UI
     is drawn is never a loss: the own renderer is a design decision, and native
     views embed as components. `validate` rejects one.
   - `par`: both are equivalent (both support iOS, both MIT-style free, and so on).
   - `na`: the row does not apply to this competitor.
   Do not change `v`, `src` or `at`. When you are unsure, write `par`.
   Then run `scripts/compare/compare.py autojudge`: the reach rows, the license,
   adoption and a few others are judged by rule, never by you.
2. **Measured rows.** For every evidence entry whose `competitors` list holds this
   slug, add the cells it measures (`perf.app_size`, `perf.startup`, `perf.memory`,
   `perf.compute`, `backend.*`, `build.time`) with the competitor's own number in `v`,
   `src: ev:<id>` and the verdict the numbers give. These are the rows that matter
   most; a page without them is not finished.
3. **`edge`**: 3 to 6 entries, the strongest technical points where Codename One
   is ahead of this competitor. Each needs `src: ev:<id>` from evidence.yaml, or the
   competitor's own source URL with `at`, when the point is their limitation. Use the
   measured numbers exactly as evidence.yaml states them. Lead with measurements
   (size, startup, memory, throughput, build time), then reach, then build cost and
   supply chain. Where Codename One loses on raw speed (for example against Rust or
   C++), state the measured distance instead of hiding it.
   Format: `- {claim: "...", src: "ev:flutter-gallery-blog-2026-10"}`.
4. **`faq`**: 3 entries a developer would search for, such as "Is Codename One faster
   than X?", "Can Codename One replace X for ...?" or "How do I move from X to
   Codename One?". The answers are 1 to 3 factual sentences using only facts in the
   two files.
5. Rules. Codename One renders its own UI; never say it uses native widgets. No
   filler words ("blazing", "seamless", "robust", "powerful"). No Codename One
   version numbers. Keep the competitor's strengths exactly as research wrote them.
6. Run `scripts/compare/compare.py validate` and fix every error in your files.
