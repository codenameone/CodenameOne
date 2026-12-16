# Competitor grid

The data behind `/vs/` on codenameone.com: one page per competitor, plus
an index that puts every one of them in a single grid. The pages are rendered
from data by a Hugo content adapter (`docs/website/content/vs/_content.gotmpl`).
None of them is written by hand.

Everything a page says is a **cell**, and every cell that takes a side names its
source. `scripts/compare/compare.py validate` fails the build when one does not.

## Files

| Path | What it holds |
|---|---|
| `docs/website/data/compare/dimensions.yaml` | The grid's rows. Each has a group, a label, and Codename One's own value with its evidence. |
| `docs/website/data/compare/evidence.yaml` | Measurements and facts in this repository: a benchmark result, a doc, a source file. Cells cite them as `ev:<id>`. |
| `docs/website/data/compare/competitors/<slug>.yaml` | One competitor. |
| `docs/website/data/compare/approaches.yaml` | Architecture fact sheets (see below), linked from every page they apply to. |
| `docs/website/data/compare/features.json` | Generated from the capability index (`compare.py features`). The feature inventory the grid is checked against. Never edit it. |

## Architecture fact sheets

`docs/website/data/compare/approaches.yaml` holds the arguments that apply to a whole
family of competitors at once: lightweight UI with native peers against heavyweight
toolkits, compiling bytecode against translating source, and GPL with the Classpath
Exception against permissive licenses. Each is argued once at `/vs/why/<id>/` and linked
from every competitor page its `applies_to` rule selects: an explicit slug list, a cell
whose value starts with given words, or a regular expression over the `license` field.
Every point and every concession names a source, exactly like a cell. `validate`
prints how many pages link each sheet and fails a sheet that applies to none.

## A competitor file

```yaml
name: React Native
slug: react-native            # file name without .yaml; URL is /vs/codename-one-vs-<slug>/
category: mobile              # see CATEGORIES in compare.py
vendor: Meta
license: MIT
languages: [JavaScript, TypeScript]
website: https://reactnative.dev
traction:                     # one public, dated signal; never invented
  value: "124k GitHub stars"
  src: https://github.com/facebook/react-native
  at: 2026-12-16
summary: >-                   # one factual sentence: what it is, no adjectives
  JavaScript framework that drives the platform's own UI widgets through a native bridge.
cells:                        # keys are dimension ids from dimensions.yaml
  reach.ios:      {v: "Yes", r: par, src: https://reactnative.dev/docs/environment-setup, at: 2026-12-16}
  build.ios_without_mac: {v: "No: Xcode on macOS is required", r: win, src: https://..., at: 2026-12-16}
strengths:                    # what they do better. Conceded plainly, with a source.
  - {claim: "Largest third-party package ecosystem of any cross-platform UI stack", src: https://..., at: 2026-12-16}
edge:                         # where Codename One is better, technically; each cites evidence
  - {claim: "...", src: ev:flutter-gallery-oct-2026}
deep_dive: {url: /compare/, label: "..."}   # optional: an existing long-form page for this competitor
when_they_win: ["..."]        # honest scenarios where the competitor is the right choice
faq:
  - {q: "...", a: "..."}
```

`r` is the verdict *for Codename One* on that row: `win`, `par`, `loss`, or
`na` (the row does not apply). Every cell except `na` needs `src` and `at`.
`src` is an `https://` URL or `ev:<id>`. A number in `v` must come with a source
that states it.

## Rules the validator enforces

- every dimension id in a competitor exists in `dimensions.yaml`;
- every `ev:` id exists, and the evidence's `path` is a file tracked in git;
- every non-`na` cell, strength and edge has a source; `at` is an ISO date;
- every competitor has at least one strength and one `when_they_win` entry
  (a page that concedes nothing is not believed);
- no "native widgets" claim for Codename One, no version markers of Codename One;
- ASCII-safe slugs, unique slugs, `category` from the known set.

## Writing rules (the validator cannot check these)

- **Truthful, then aggressive.** Lead with the measured dimensions where Codename
  One wins (size, startup, memory, reach, build cost, dependency depth). Where it
  loses (raw speed against Rust or C++, ecosystem size, mindshare) say so in the
  cell, then give the measured distance, not an adjective.
- **No marketing filler.** No "blazing", "seamless", "robust", "powerful",
  "best-in-class", "revolutionary". A cell is a fact.
- Codename One compiles to native apps and **renders its own UI**. Never claim it
  uses the platform's widgets.
- Competitor facts come from the competitor's own docs, repo or release notes,
  dated. A claim found only in a blog post is not a source.

## Commands

```bash
scripts/compare/compare.py features   # regenerate features.json from the capability index
scripts/compare/compare.py validate   # what source-gates.yml runs
scripts/compare/compare.py report     # coverage: competitors per category, cells per row
```
