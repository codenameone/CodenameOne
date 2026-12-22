# Story brief: writing a comparison page as an article

The third pass over a competitor file. Research wrote the facts and the judge
pass wrote `edge`. This pass adds the two fields that make the page read like a
blog post that tells Codename One's story against this competitor:

- `abstract`: two short paragraphs at the top of the page that frame everything
  below. The first says what the competitor is and what the comparison found,
  with the strongest one or two measured numbers if there are any. The second
  sells the full stack (see below).
- `story`: 3 to 6 sections, each `{title, body, charts?}`. `body` is Markdown
  prose in paragraphs, never a bullet list. `charts` is an optional list of
  chart ids from `docs/website/data/compare/charts.yaml` to show under that
  section; only ids whose series include this competitor's slug. Charts you do
  not place are shown anyway, in a section after the story.

`docs/website/data/compare/competitors/actix-web.yaml` is the model. Read its
`abstract` and `story` before writing, and match its register and length
(roughly 350 to 600 words of story per page; less when there is little
measured).

## What the story must do

1. **Lead with the win.** Open with where Codename One is ahead and say it
   plainly. This is advocacy that is true, not a neutral survey.
2. **Use only facts already in the files**: this competitor's `cells`,
   `strengths`, `edge` and `features`, the `cn1` values in `dimensions.yaml`,
   and `evidence.yaml`. Quote measured numbers exactly as the evidence states
   them. No new measurements, no invented numbers, nothing unmeasured presented
   as measured. If the page has no benchmark, argue from reach, architecture,
   build pipeline, supply chain and the full stack, and do not imply a benchmark.
3. **Frame a loss as a trade.** Where the competitor leads, say so in a
   sentence, give the number, say what the competitor is optimised for and what
   Codename One gets in exchange. Put context beside it when the evidence has
   other arms (for example other servers in the same run).
4. **Sell the full stack, in every page.** Codename One is one Java or Kotlin
   codebase for iOS, Android, web, Windows, macOS, Linux, watches, TV and
   embedded Linux, plus a server in the same language whose entity and ORM
   classes are shared with the apps. Phrase it for the competitor's category:
   - a server framework gives you a server; Codename One gives you one and the
     apps that call it;
   - a UI or mobile framework gives you the client; Codename One also ships
     the backend, compiled to a native binary, so the model and validation are
     written once;
   - a single-platform toolkit covers one target; a language or compiler gives
     you a toolchain, not an application framework; a game engine, embedded
     toolkit or low-code tool covers its niche. Say what else a product needs
     and that Codename One has it in one build.
   The last story section is always this one.
5. **End with who should pick which.** One or two sentences, fair to the
   competitor, in the final section.

## Rules

- Codename One draws its own UI. Never say it uses native widgets or native
  controls.
- No license comparison, no GitHub stars or adoption numbers, no verdict labels,
  no FAQ, no Codename One version numbers.
- No filler ("blazing", "seamless", "robust", "powerful", "game-changer"), no
  rhetorical questions, no em dashes. Plain sentences.
- Do not change `cells`, `edge`, `strengths`, `features`, `summary` or `blurb`.
- Write the two fields at the end of the file as YAML block scalars (`|-`), the
  way actix-web.yaml does. Bold (`**...**`) at most one headline number per
  section.
- Run `scripts/compare/compare.py validate` and fix every error in your files.
