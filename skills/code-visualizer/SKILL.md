---
name: code-visualizer
description: Use when explaining or reviewing code in this repository or a Codename One project with diagrams -- a branch's changes, a class's structure, a method's callers or flow -- by driving the Code Visualizer over MCP so the person sees clickable charts, UML, call graphs and flow charts that open the exact lines.
---

# Code Visualizer

A Codename One desktop app over the `code-model` analyzer. Launch it, then drive it through its MCP tools.

## Launch

- In this repository: `scripts/code-visualizer.sh --base master --mcp-port 4917` (builds into `.m2-repo` on first use); `--pr NUMBER` reviews a GitHub pull request in a worktree of its own. Run it in the background; it opens one window. Launch it once per session -- never in a loop.
- In a Codename One project: `mvn cn1:visualize -Dcodevisualizer.base=master -Dcodevisualizer.mcp.port=4917` (Gradle: `./gradlew visualize -Pcodevisualizer.base=master`).
- Connect to the MCP server on `127.0.0.1:<port>`.

## Tools

- `visualizer_model {request}` -- query without touching the screen: `summary`, `packages [MODULE]`, `package NAME`, `type NAME|ID`, `method ID|Type#name`, `callgraph ID [DEPTH]`, `diff`, `search TEXT`, `flow LINE PATH`, `history [WEEKS]`, `prsummary`, `highlights` (ranked methods worth studying: kind, view, why, steps and decisions before/after, new and dropped calls, untouched callers), `commits`, `why Type`, `edgecalls FROM TO`. Use it first to find what to point at; `ch` is A/M, `imp` is calls from a change.
- `visualizer_show {view, target, line, endLine, note, commit}` -- views: `summary`, `highlights` (target: 0-based index), `graph`, `file` (path relative to the root, with lines), `method`, `flow`, `change` (flow before and after), `calls` (target `Type#name` or id), `impact`, `overview`, `package`, `type`, `search`. `commit` (sha prefix, `uncommitted` or `all`) narrows every view to one commit. Returns once drawn.
- `visualizer_annotate {text}` -- put your explanation above the view. Keep it to two or three sentences tied to what is visible.
- `visualizer_listen {timeoutSeconds}` -- wait for the person to click Ask and point at something. Answers `{asked: true, question: {id, question, element, view, target, title}, state}`, or `{asked: false}` on timeout; loop on it to stay listening. `element.type` is `node` (id, label, text, opens, target, line), `line` (line, oldLine, text), `text`, `chart` or `view`. Read the code it names with `visualizer_model` before answering.
- `visualizer_explain {questionId, text, steps, diagram, anchor}` -- answer in place: a callout at the element, `steps` `[{text, node, line}]` walked with Next/Back (each moves to and pulses its box or line), `diagram` `{nodes:[{id,label,style}], edges:[{from,to,label}]}` with style plain/added/modified/removed/root. Switch views with `visualizer_show` first when the answer lives elsewhere.
- `visualizer_coach {steps}` -- coach marks: the window dims and each step `{title, text, control|node|line}` lights one toolbar control (by name: Views, Commits, Approved changes, Ask about an element, Find, Take the tour), chart box or code line, advanced by the person. Use it to tour a chart; `visualizer_explain` answers a question.
- Questions arrive from a right-click menu (Explain This sends the question "Explain this.") or the Ask button.
- `flowdiff ID` carries `notes`/`oldNotes` (per line: `comment`, `subject` of the commit that wrote it) and `commits` (sha, subject, body): quote them when explaining why a step was added or removed.
- Approvals: `diff` entries carry `k` (key) and `h` (fingerprint); what the person approved is hidden from every answer while they hide approved changes. Approving in the window turns that hiding on.
- `visualizer_back`, `visualizer_state`; screenshots through the standard `cn1://screen.png` resource.

## Review recipe

1. `visualizer_model prsummary` -- totals, commits, modules and the hotspot methods.
2. `visualizer_model highlights`, then show `highlights` with each index worth explaining, with a note on why.
3. Show `summary` with a note summarising the change; for a commit worth isolating, show it again with `commit`.
4. `why Type` explains a class from its commits and the comments they added; show `graph` and point at it.
5. For each hotspot method: `calls` (who calls it), `change` (what changed inside), then `file` with the lines.
6. Removed public members with remaining callers, and `imp` 1 methods outside the changed files, are where to look for breakage.

The command line is available without the UI: `java -cp <code-model jar + javac jar> com.codename1.tools.codemodel.CodeModelCLI serve --root DIR --base REF` answers the same requests, one per stdin line.
