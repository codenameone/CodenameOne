# Code Visualizer: Reviewing and Explaining Code With the User

The Code Visualizer is a desktop window over this project's code: charts of what a branch changed, the methods most worth studying, before-and-after flowcharts, call graphs, UML, and a code view that opens the exact lines. It is built for reviewing code nobody wrote by hand line by line -- such as a large change you, the agent, just made -- and for explaining code to the user while they look at it.

**You are always connected to it.** The window serves its tools over MCP from the moment it opens, and you reach them with the skill's `tools/Sim.java --visualizer` from the project root. The user can right-click anything in the window and choose *Explain This* or *Ask About This*; that question reaches you only while you are listening, so whenever the visualizer is open, keep a listen loop running (below).

## Start it, or find the one that is running

```bash
./mvnw cn1:visualize -Dcodevisualizer.base=master &      # Gradle: ./gradlew visualize -Pcodevisualizer.base=master &
S=.agent-skills/codename-one/tools/Sim.java
java $S --visualizer tools                                # retry for a few seconds while the window opens
```

- `codevisualizer.base` is the branch or commit the work is compared with; left out, it is what `cn1:ui-diff` last compared the screens with, or without such a comparison the code is shown alone.
- Launch it once per session. If the user already started it, do not start a second one: `target/cn1-visualizer.port` (Gradle: `build/cn1-visualizer.port`) exists while it runs, and `Sim.java --visualizer` reads it.
- The port is 8766, or a free one when 8766 is taken; `-Dcodevisualizer.mcp.port=N` (Gradle `-Pcodevisualizer.mcp.port=N`) insists on one. With `-Dcodevisualizer.root=DIR` the file is under `DIR` instead: pass `--port N` (or set `CN1_VISUALIZER_PORT`) when you run `Sim.java` elsewhere.

Every tool is called the same way:

```bash
java $S --visualizer call visualizer_model '{"request":"summary"}'
java $S --visualizer call visualizer_show '{"view":"highlights","target":"0","note":"Start here: the parser now ..."}'
```

## Listen for the user's questions

Run this in a loop for as long as the window is open:

```bash
java $S --visualizer call visualizer_listen '{"timeoutSeconds":240}'
```

It answers `{asked: false}` after the timeout (call it again) or `{asked: true, question: {id, question, element, view, target, title}, state}`. `element.type` is `node` (id, label, text, opens, target, line), `line` (line, oldLine, text), `screen` (a picture in the Screens view: screen, change, text), `text`, `chart` or `view`. Read the code it names with `visualizer_model` first, then answer in the window:

```bash
java $S --visualizer call visualizer_explain '{"questionId":"q1","text":"This loop retries ...","steps":[{"text":"First ...","line":42}]}'
```

`visualizer_explain` takes `questionId`, `text`, optional `steps` `[{text, node, line}]` (walked with Next/Back, each moving to and pulsing its box or line) and an optional `diagram` `{nodes:[{id,label,style}], edges:[{from,to,label}]}` with style `plain`, `added`, `modified`, `removed` or `root`. When the answer lives in another view, `visualizer_show` it first. A question you take and do not answer within three minutes goes back to the queue.

## Tools

- `visualizer_model {request}` -- query without touching the screen: `summary`, `packages [MODULE]`, `package NAME`, `type NAME|ID`, `method ID|Type#name`, `callgraph ID [DEPTH]`, `diff`, `search TEXT`, `flow LINE PATH`, `history [WEEKS]`, `prsummary`, `highlights` (ranked methods worth studying: why, steps and decisions before and after, new and dropped calls, untouched callers), `commits`, `why Type`, `edgecalls FROM TO`; and for the screens `ui screens`, `ui screen NAME|ID`, `ui verdict {"verdict":...}` (`references/ui-diff.md`). Use it to find what to point at; `ch` is A/M, `imp` is calls away from a change.
- `visualizer_show {view, target, line, endLine, note, commit}` -- views: `summary`, `highlights` (target: 0-based index), `graph`, `file` (path relative to the project root, with lines), `method`, `flow`, `change` (flowchart before and after), `calls` (target `Type#name` or id), `screens` (every screen before and after, from the last `cn1:ui-diff`; target: a screen or change id), `impact`, `overview`, `package`, `type`, `search`. `commit` (sha prefix, `uncommitted` or `all`) narrows the views of code to one commit. Returns once drawn.
- `visualizer_annotate {text}` -- your explanation above the view; two or three sentences about what is visible.
- `visualizer_coach {steps}` -- a guided tour: the window dims and each step `{title, text, control|node|line}` lights one toolbar control, chart box or code line, advanced by the user.
- `visualizer_settings {theme, fontScale}`, `visualizer_back`, `visualizer_state`; the standard `ui_*` tools, and `java $S --visualizer screenshot out.png` to see the window.
- `flowdiff ID` answers carry `notes`/`oldNotes` (the comment and the commit that wrote each step) and `commits`: quote them when explaining why a step was added or removed.
- Approvals: what the user approved in the window is left out of every answer while they show *Unapproved Only*. Not so for screens: `ui screens` always lists them all.

## Walking the user through a change

1. `prsummary` -- totals, commits, modules and the hotspot methods.
2. `highlights`, then show `highlights` at each index worth explaining, with a note on why.
3. Show `summary` with a note summing the change up; for a commit worth isolating, show it again with `commit`.
4. For each hotspot method: `calls` (who calls it), `change` (what changed inside), then `file` with the lines.
5. Removed public members that still have callers, and methods one call away outside the changed files, are where breakage hides.

Then stay in the listen loop: the user reviews at their own pace, approves what they have read, and asks about the rest.
