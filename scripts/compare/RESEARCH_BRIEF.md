# Research brief for one batch of competitors

This is the brief given to the agent (or person) that researches a batch from
`roster.yaml`. Rerun it to refresh a file; the dates in `at:` show what is stale.

Codename One is an open-source framework: one Java, Kotlin or Python codebase
compiled to native iOS, Android, desktop, web, watch, embedded Linux and server
applications. It renders its own UI. You record only the **competitor's** facts.

1. Read the schema in `scripts/compare/README.md` ("A competitor file") and the
   allowed row ids in `docs/website/data/compare/dimensions.yaml`. Use no other ids.
2. Write `docs/website/data/compare/competitors/<slug>.yaml`, with the slug, name
   and category from `roster.yaml`.
3. Every cell gets `r: tbd` (the verdict is judged in a later pass against Codename
   One's values) and `src` (the exact URL you read) and `at` (today's date).
4. Sources are the competitor's own docs, repository, release notes or pricing page.
   Third-party measurements only from a named, reproducible benchmark. **If you
   cannot source a fact, omit the cell. Never guess. Copy numbers exactly.**
5. Aim for these rows: every `reach.*`; `lang.primary`, `lang.python`,
   `lang.static_typing`; `ui.model`, `ui.stability`, `ui.native_embed`; `perf.runtime`,
   `perf.gc`, and `perf.app_size`/`perf.startup`/`perf.memory` only with a sourced
   number; `build.ios_without_mac`, `build.cloud`, `build.ci_cost`, `build.tool`;
   `supply.deps`, `supply.registry`; `native.interop`; `test.unit`, `test.screenshot`;
   `dev.reload`, `dev.ide`, `dev.ai`; `migrate.import`; `biz.license`, `biz.cost`,
   `biz.support`, `biz.traction` (stars or downloads, dated). Server frameworks also
   fill `backend.*` (startup, memory, image size only with a sourced number).
   Skip rows that do not apply rather than writing `na`.
   **Record absence too.** Every `reach.*` row, `build.ios_without_mac`,
   `lang.python` and `ui.stability` gets a cell even when the answer is no: start
   `v` with exactly `Yes`, `No`, `Community`, `Beta` or `Preview`, then the detail,
   and cite the page that lists what is supported (the platform list *is* the
   source for an absence). For `ui.stability` the question is "can an OS update
   restyle the shipped UI?": `Yes` when the app draws with the platform's own
   controls, `No` when the UI ships inside the app. `compare.py autojudge` turns
   those first words into verdicts, so they must be exact.
6. `strengths`: 3 to 5 things they genuinely do better, each sourced. `when_they_win`:
   2 or 3 plain scenarios. `edge: []` and `faq: []`.
7. Plain factual prose. No adjectives like "powerful", "seamless", "robust".
8. Check each file parses:
   `python3 -c "import yaml,sys;yaml.safe_load(open(sys.argv[1]))" <file>`.
