# Agent Tools

These are small Java 17+ utilities meant to be invoked by an AI agent (or a developer) to answer a single yes/no question about a Codename One project. They use Java's single-file source-mode (Java 11+), so they need no compile step:

```
java tools/<ToolName>.java <args>
```

Each tool prints a one-line result on stdout and exits with status `0` for success, `1` for negative answer, `2` for a usage / discovery error. Diagnostic messages go to stderr.

The tools require **a Java 17+ JDK on `PATH`**. They auto-discover the Codename One jars in the local Maven repository (`~/.m2/repository/`) or the Gradle cache (`~/.gradle/caches/`, or `$GRADLE_USER_HOME`) — build the consuming app once (`./gradlew classes` in a Gradle project, `mvn -pl common compile` in a Maven one) to make sure a cache is populated.

Paths in the examples are a Maven project's; in a Gradle project the app is at the root, so `common/src/main/css/theme.css` is `src/main/css/theme.css` and `common/target/classes` is `build/classes/java/main`.

## Available tools

### `BuildLog.java`

Names the cause of a failed build from its log, and the fix. Give it a downloaded cloud build log, or pipe a local build into it:

```bash
java tools/BuildLog.java build.log
./mvnw package -Dcodename1.platform=ios 2>&1 | java tools/BuildLog.java -
# [CN1-SIGN-PROFILE] The provisioning profile does not fit the build: ...
#   line 812: error: Provisioning profile "Dev" doesn't include signing certificate ...
#   fix: Regenerate the profile for this bundle ID ...
```

Exits 0 when it named a cause, 1 when nothing it knows matched. The IDs are in `references/mcp-agent-control.md`.

### `IsApiSupported.java`

Checks whether a fully-qualified class name (or class#method) is part of the Codename One supported Java API subset.

```bash
java tools/IsApiSupported.java java.util.HashMap
# YES

java tools/IsApiSupported.java java.nio.file.Files
# NO

java tools/IsApiSupported.java java.util.HashMap#put
# YES (class present at java-runtime-7.0.242.jar!java/util/HashMap.class — for method-level confirmation run `javap -p -classpath …` and grep for `put`)
```

Useful when porting code from desktop Java and you want a quick "is this safe to use" check before discovering it at compile time (`mvn cn1:bytecode-compliance`, or any Gradle compile).

For the full picture of what's supported and what isn't, see `references/java-api-subset.md`.

### `ThreeToCn1.java`

First-pass translation of a single-file three.js module into a `com.codename1.gpu.scene` class: names, option objects, typed locals, float literals, the animation loop and the renderer boilerplate. What needs a decision is marked `// TODO(three-port)` with the parity row behind it:

```bash
java tools/ThreeToCn1.java scene.js com.example.MyScene > common/src/main/java/com/example/MyScene.java
# ThreeToCn1: 2 TODO(three-port) markers to resolve
```

Exits 0 with no TODOs left, 1 with some, 2 on a usage error. See `references/threejs-to-cn1.md`.

### `IsCssValid.java`

Validates a `theme.css` file by running it through the Codename One CSS compiler. Reports `VALID` if the compiler produced a theme, `INVALID` plus the compiler's error message otherwise.

```bash
java tools/IsCssValid.java              # finds src/main/css/theme.css or common/src/main/css/theme.css
# VALID
java tools/IsCssValid.java common/src/main/css/theme.css
# VALID
```

The tool loads the latest `codenameone-core` jar from `~/.m2` or the Gradle cache and invokes the compiler via reflection — no manual `-cp` setup needed.

This is **not** a substitute for running the simulator and looking at the result; it catches CSS *syntax* errors and unsupported properties, but a syntactically-valid file that styles the wrong UIID will still pass. Use it as a fast pre-flight before `./gradlew run` / `mvn -pl common cn1:run`.

### `CompareToMockup.java`

Scores how closely a rendered screen matches a designer mockup and prints a similarity percentage.
Reports two numbers: `STRUCTURAL` (an SSIM-style perceptual score — the headline) and `PIXEL` (the
fraction of pixels within the framework's channel-delta tolerance). The render is auto-resized to
the mockup's dimensions first. Pure JDK — it does **not** need the CN1 jars in `~/.m2`.

```bash
java tools/CompareToMockup.java render.png mockup.png
# STRUCTURAL 0.912  PIXEL 0.874   (compared ... )

# Partial mode — mask device chrome the mockup includes but you don't render:
java tools/CompareToMockup.java render.png mockup.png --ignore-top 8% --diff diff.png
java tools/CompareToMockup.java render.png mockup.png --region 24,120,327,180
```

Options: `--region X,Y,W,H`, `--ignore X,Y,W,H` (repeatable), `--ignore-top N[%]`,
`--ignore-bottom N[%]`, `--resize fit|none`, `--diff out.png`, `--min 0..1` (exit 1 if structural
score is below it), `--json`. Exit codes: `0` compared (and above `--min`), `1` below `--min`,
`2` usage/IO error. See `references/mockup-comparison.md` for the full loop.

### `DesignImport.java`

Parses a Figma / Sketch / Adobe XD design — or an HTML/React design's CSS tokens (`tokens.css` /
`styles.css`, e.g. a Claude-generated mockup) — into a **starter** CN1 style: `theme.css`,
`tokens.json`, and `layout.md`. Fully self-contained (embedded JSON parser, JDK only); Figma mode
needs a token + network, the local formats need neither.

```bash
# Local ZIP+JSON formats
java tools/DesignImport.java design.sketch --out target/design-import
java tools/DesignImport.java design.xd     --out target/design-import
# HTML/React design tokens (a tokens.css/styles.css, or a dir containing one)
java tools/DesignImport.java tokens.css    --out target/design-import   # defaults to --px-per-mm 3.78
java tools/DesignImport.java design-dir/   --out target/design-import
# Figma over its REST API
java tools/DesignImport.java figma --token "$FIGMA_TOKEN" --file FILE_KEY --out target/design-import
```

The output is a starting point — refine it, validate the CSS with `java tools/IsCssValid.java
target/design-import/theme.css`, and measure convergence with `CompareToMockup.java`. Exit codes:
`0` imported, `1` nothing recognisable found, `2` usage/IO/network error.

### `DumpForm.java`

Boots the app as a **desktop** app (no phone skin, desktop px/mm — the right lens for
desktop/web UIs) and writes a flat, machine-readable model of the current `Form` (UIID,
absolute bounds, scrolling, opacity, background, border type, layout, text). This is the
capture step for the three analysers below — it lets an agent "see" a screen without vision.
Run **with the project + CN1 jars on the classpath** (it loads your app classes):

```bash
CP="common/target/classes:$(mvn -q -pl common dependency:build-classpath -Dmdep.outputFile=/dev/stdout | tail -1)"
java -cp "$CP" tools/DumpForm.java com.example.myapp.MyApp --out target/form-model.tsv [--width 1180] [--height 800] [--dark]
```

`--png FILE` also saves a screenshot, `--ppmm N` fixes the density (pixels per millimetre) so
captures match across machines, `--forms A,B --shots-dir DIR` shows each listed `Form` class
after the app starts and writes `<Form>.png`/`.tsv` for every one, and `--uiids-out FILE` writes
the UIIDs the loaded theme defines (the input of `UiLint --theme-uiids`). `UiShots.java` drives
all of that for you.

Under **Gradle** there is no `dependency:build-classpath`; add this task to `build.gradle.kts` once and print the same classpath with it (the app's classes, its libraries and the simulator):

```kotlin
tasks.register("printSimulatorClasspath") {
    val main = project.extensions.getByType<SourceSetContainer>()["main"]
    val cp = main.runtimeClasspath + main.compileClasspath + configurations.getByName("cn1Simulator")
    doLast { println(cp.asPath) }
}
```

```bash
CP="$(./gradlew -q printSimulatorClasspath)"
```

### `DescribeForm.java`

Turns a `DumpForm` model into a concise, designer-oriented outline so an LLM can reason about
layout without a screenshot. Self-contained (no CN1 jars).

```bash
java tools/DescribeForm.java target/form-model.tsv
# Form "InitializrForm" @0,0 1180x800  bg #f3f4f7
#   Container/Box "InitializrColumn" @19,140 1142x519  scroll-y
#     Container/Border "InitializrHero" @30,151 1112x229  bg #ffffff  bd:CSSBorder ...
```

### `AlignmentCheck.java`

Designer alignment-guide detection: finds the shared left/right edge "guides" and flags
elements whose edge sits a few px off one (the "nudged 10px right" bug). Self-contained.

```bash
java tools/AlignmentCheck.java target/form-model.tsv [--tol 12] [--min-shared 3] [--min-off 3]
```

Exit `0` aligned, `1` near-miss edges reported.

### `GuiLint.java`

Static bug check for a screen model: nested scrolling, opaque text labels and opaque structural
containers (the dark-mode white-box trap), CSS-generated image borders, a restyled base
`Container` UIID, and zero-size components carrying text. Self-contained.

It also reports a `Button` stretched across a desktop-width `BoxLayout.Y` column. Takes any
number of models.

```bash
java tools/GuiLint.java [--allow RULE:UIID,...] target/form-model.tsv [more.tsv ...]
```

`--allow IMAGE-BORDER:PopupDialog` accepts a finding made on purpose, by rule and exact UIID:
the same rule on another UIID still fails, and the accepted ones are counted. Write why next to
the style it excuses. Exit `0` clean, `1` issues found.

### `UiLint.java`

Deterministic UI lint of the **compiled classes** (it parses the bytecode itself: no
simulator, no CN1 jars, a second or two). Every finding names the source line and the fix:

| Rule | What it catches |
| --- | --- |
| `baked-icon` | `setIcon(FontImage.createMaterial(...))`, an icon image passed to a component constructor: the glyph keeps its first colour, wrong in dark mode and pressed/disabled. Use `component.setMaterialIcon(...)`. |
| `static-icon` | `FontImage.setMaterialIcon(label, ...)`: the same snapshot. Use the instance method. |
| `long-label` | A `Label` with sentence-length constant text (it ends in "..."). Use `SpanLabel`. |
| `span-in-row` | A `SpanLabel`/`SpanButton` in BorderLayout EAST/WEST, before the end of `BoxLayout.encloseX`, or in a `FlowLayout` row: it takes the whole row or drops below it. |
| `undefined-uiid` | A constant UIID that the running theme and the app CSS do not define (needs `--theme-uiids`). |
| `inline-style` (warning) | `getAllStyles().setFgColor/setBgColor/setBorder/...` in code, or a `new Style()` attached with `setUnselectedStyle` and the others: bypasses theme and dark mode. |
| `explicit-size` | `setPreferredSize/W/H` with a constant (error), with a computed mm value (warning), or `setWidth/setHeight/setSize` (warning, the layout overwrites them). Size with the layout's constraints. |
| `needs-center` | A `BrowserComponent`, video, `PeerComponent`, map, `List`, `DataGrid` or scrollable container in BorderLayout NORTH/SOUTH, a `BoxLayout` or a `FlowLayout`: it gets a guess instead of the space. Use `BorderLayout.CENTER`. |
| `nested-scroll` | One of those inside a parent that already scrolls on Y (including a non-BorderLayout `Form`). |
| `scrollable-both` | `setScrollable(true)`: scrolls both axes. Use `setScrollableY(true)` or `setScrollableX(true)`. |

```bash
mvn -q compile        # or: ./gradlew classes
java tools/UiLint.java [common/target/classes] [--theme-uiids target/ui-shots/theme-uiids.txt] [--strict]
```

Justified exceptions go in `ui-lint-accepted.txt` (read from the working directory), one per
line: `<rule> <Class or Class#method, * wildcards>  # why`. Exit `0` clean (warnings allowed
unless `--strict`), `1` errors, `2` unreadable input.

### `UiShots.java`

Every screen of the app at **phone and desktop size, in light and dark mode**, in one
command, with both linters run over the result. It runs the app's own startup, then shows
every public `Form` subclass with a public no-arg constructor (`--forms` overrides the list),
and writes `target/ui-shots/<size>-<mode>/<Form>.png` plus the form models,
`contact-<size>.png` (every screen, light and dark side by side: one image to open),
`index.html`, `theme-uiids.txt` and `lint.txt` (GuiLint over every model, UiLint with the
theme's UIIDs).

```bash
java tools/UiShots.java com.example.myapp.MyApp --cp "$CP" [--out target/ui-shots] \
     [--sizes phone=390x844@6,desktop=1280x800@3.78] [--modes light,dark] [--forms a.B,a.C] \
     [--tour a.ScreenTour] [--allow RULE:UIID,...]
```

`--allow` goes to GuiLint. Exit `0` when every screen was captured and both linters are clean,
so a run can be a CI gate; `1` for findings or a screen that could not be shown (an anonymous
or local `Form` subclass is part of its outer screen and is not counted).

Dark mode is the platform's appearance, set before the app starts, so an app whose own
appearance setting follows the system (and resets dark mode at startup) still comes out dark.

Dialogs, menus, editors with a document open and every other screen a constructor cannot reach
go in a **tour**: `--tour com.example.myapp.ScreenTour` names a class on the classpath that
implements `java.util.Iterator<String>`. Each `next()` runs on the EDT, does one step (open a
file, run a command, show a dialog) and returns the screen's name, or null for a step that is
not captured (closing what the last one opened). Every named screen is captured once its paint
holds still, as `<name>.png`/`.tsv` in the same directories and contact sheets; a step that
throws is reported as a skipped screen.

`cn1:ui-diff` uses it to compare every screen with an earlier commit (`references/ui-diff.md`), with
`--flows DIR` (screens reached by step files), `--stable` (no clocks, animations or old storage) and
`--transitions` (film how every form comes up) and
`--no-lint`, which leaves out the contact sheets and the index too. A size ending in `:ios` or
`:android` gets that platform's native theme. `--jobs N` captures N variants at once (one, unless `--stable` gives each its own storage), and `--cp @FILE` reads the class path from a file.

It opens a window per run; on a Linux server use `xvfb-run`. A screen whose constructor needs
arguments is listed as not shown, which fails the run; capture it from the app with `DumpForm` or a
tour, and give `--forms` the forms a constructor can show (`--forms ''` when the tour has them all). Exit `0` every
screen captured and lint clean, `1` findings or skipped screens, `2` the app did not boot.

### `UpdateSkills.java`

Self-updates the whole skill (SKILL.md, references, tools, templates) from GitHub. Walks the
skill directory via the GitHub contents API and overwrites local files with the latest raw bytes.
Self-contained (JDK only).

```bash
java tools/UpdateSkills.java --dry-run          # show what would change
java tools/UpdateSkills.java                    # update in place
java tools/UpdateSkills.java --ref master --dir path/to/skill --token <PAT>
```

## Adding more tools

The pattern is intentionally minimal — drop a new `.java` file into this directory and document it in this README. Constraints:

- Single Java source file. No external dependencies beyond what's already on the JDK plus the CN1 jars in `~/.m2`.
- One question per tool. Print one line of result on stdout. Send diagnostics to stderr.
- Exit codes: `0` success, `1` negative answer / validation failed, `2` discovery or usage error.
- Auto-discover the CN1 jars from `~/.m2/repository/com/codenameone/`. Tell the user when discovery fails and what to fix.

### `Sim.java`

Drives a running simulator (`./mvnw cn1:agent &`, or `./gradlew cn1Agent &`) over its loopback MCP port, so an agent can look at and operate the app with no window and no MCP host. It reads the port from `cn1-agent.port`, which the goal writes.

```bash
java tools/Sim.java wait                 # until the first form is on screen
java tools/Sim.java snapshot             # the UI tree as JSON
java tools/Sim.java tap "Hello World"    # by label or node id
java tools/Sim.java screenshot shot.png
java tools/Sim.java record-start flow.mp4 && java tools/Sim.java record-stop
java tools/Sim.java mark cart            # before an edit; `mark cart after` prints how to compare
java tools/Sim.java flow start order     # note taps and typing as a flow for cn1:ui-diff
java tools/Sim.java flow film Added      # the next step noted is filmed
```

The comment at the top of the file lists every command, including `device-screenshot` and `device-record` for an iOS simulator or an Android emulator.

### `MakeIcon.java`

Makes the app icon from the usual ingredients: a brand colour or diagonal gradient, and one
glyph from the Material icon font every Codename One app ships (or the app's initials). Headless,
JDK only; the glyph names and the font come from the `codenameone-core` jar in the local cache
(build the project once first; `--text` needs no jar).

```bash
java tools/MakeIcon.java --palettes                       # brand pairs that read well as icons
java tools/MakeIcon.java --list-glyphs fitness            # glyph names containing "fitness"
java tools/MakeIcon.java --glyph check_circle --bg 1f5eff --bg2 6a3df0 --out common/icon.png
java tools/MakeIcon.java --text HT --bg 0f766e --out common/icon.png
# WROTE /.../common/icon.png
```

The default output is what both stores want from a source icon: 1024 x 1024, opaque (App Store
Connect rejects an alpha channel), full bleed, the glyph inside the central safe area. The build
derives every platform size from `common/icon.png` (`icon.png` in a Gradle project).
`--adaptive DIR` also writes Android adaptive-icon layers. Open the PNG and look at it, and show
it to the user with the app's screenshots: one bold glyph, no words, high contrast.

### `StoreAudit.java`

Runs the App Advisor without its window: `./mvnw cn1:advisor -Dadvisor.headless=true` in a Maven project, `./gradlew advisor -Padvisor.headless=true` in a Gradle one. It compiles the project, then reviews the classes, the build hints and the listing against the App Store and Google Play rules in `references/store-review.md`. It uses the network only with `--network`.

```bash
java tools/StoreAudit.java --checklist submission-checklist.md
# 1 blocker, 0 warnings, 0 notes, 38 passed, 5 not checked, 31 do not apply
# Uses: microphone
# [BLOCKER] PURPOSE-MISSING  common/src/main/java/.../ChatForm.java:619
#   The application uses the microphone, and ios.NSMicrophoneUsageDescription is not set.
#   Fix: Set it to what this application does with the microphone.
java tools/StoreAudit.java --network --url https://example.com/privacy --url https://example.com/support
```

`--checklist` writes the review as a Markdown checklist. Exits 1 while a BLOCKER remains (`--strict`: or a WARNING), 2 when no project is found.

A finding re-checked and found not to apply goes in `store-audit-accepted.txt` at the project root (or `--accepted <file>`), one per line as `<ID> [<path prefix, hint or permission>] -- <reason>`. Accepted findings stop failing the run and are listed with their reasons, and the checklist gathers the reasons into draft App Review notes. A line with no reason is not accepted (ACCEPT-NO-REASON), and one that matches nothing is STALE-ACCEPT.

### `StoreScreenshots.java`

Turns screenshots of the running app into images at the exact sizes the App Store and Google Play
take (iPhone 6.7"/6.9", optional iPad, Play phone and tablet). Each screen is put on a brand-colour
background with rounded corners, and a caption above it if you give one. The output has no alpha
channel. Pure JDK, headless.

```bash
java tools/StoreScreenshots.java --in shots --out store --captions captions.txt --bg 1f5eff
# apple APP_IPHONE_67: 4 image(s) in store/apple/APP_IPHONE_67 ...
java tools/StoreScreenshots.java --check store/google/phoneScreenshots/1.png
# store/google/phoneScreenshots/1.png: OK google phoneScreenshots
```

`references/cloud-agent.md` shows how to upload them. For framed, angled promo images use
`PromoImage.java`.

### `PromoImage.java`

Composes store screenshots and promo art from real captures of the app, framed in Codename One
simulator skins (phones, tablets, foldables, watches -- any `.skin`, including ones made with
`SkinTool.java`). Deterministic and headless: change one input, re-render, compare. The full flow
is `references/store-launch.md`.

```bash
java tools/PromoImage.java compose --screen shots/home.png --skin iphone.skin --layout tilt \
    --caption "Book a *ride* in seconds" --bg 0b1f4d,1f5eff --size apple-iphone --out 1.png
java tools/PromoImage.java storyboard store/storyboard.json     # every slide x locale x store slot
java tools/PromoImage.java feature-graphic --name Wayline --tagline "Rides you can count on" \
    --icon common/icon.png --screen shots/home.png --skin pixel.skin --out fg.png
java tools/PromoImage.java contact-sheet cn1-metadata/apple/en-US/screenshots/APP_IPHONE_67/*.png --out sheet.png
java tools/PromoImage.java search-preview 1.png 2.png 3.png --out search.png
java tools/PromoImage.java layouts | sizes | skin-info iphone.skin
```

Layouts: `single`, `bleed` (device runs off the edge), `tilt`, `perspective`, `duo`, `fan`,
`hero` (large device plus a small one), `fold-half` (a foldable bent along its hinge),
`fold-pair` (open beside the cover screen), `screen` (no frame). One `*word*` of the caption is
drawn in the accent colour; right-to-left captions lay out correctly. A capture of a different
shape from the skin's screen is cropped with a warning, never stretched. Warnings also cover
captions too long or unreadable at search-result size and screens too small in the image. The
storyboard writes into `cn1-metadata/<store>/<locale>/screenshots/<type>/` plus contact sheets
and search previews to review.

Devices get a modern frame by default (thin bezel, metal rim, side keys, island or punch hole)
sized from the skin's screen; `--frame skin` uses the skin's own frame image, and foldables
always do. `--texture grain|dots|lines|grid|waves` lays a subtle overlay on the background
(`--texture-opacity`, about 0.07 by default); in a storyboard these are the `style` keys `frame`,
`texture` and `textureOpacity`. The feature graphic refuses the stock template icon.

### `ListingCopy.java`

Checks the store listing text and images in `cn1-metadata/` before `mvn cn1:metadata-push`, and
prints each field's share of its limit. See `references/aso-copy.md` for how to write the copy.

```bash
java tools/ListingCopy.java                 # ./cn1-metadata or common/cn1-metadata
#   App name              36/30   [####################] OVER
#   ERROR App name is 36 characters, over the limit of 30
#   WARN  keywords already in the name or subtitle (Apple indexes those already): ride, fast
java tools/ListingCopy.java --report        # budget table only
```

ERROR (limits, URLs, image sizes, alpha, image counts) exits 1; WARN covers wasted Apple keyword
bytes, ranking and price words or emoji in titles, keyword stuffing and missing fields.

### `AsoAdvisor.java`

Turns the build cloud's App Store Optimization insights (`mvn cn1:aso-report` writes
`target/cn1-aso/insights.json`; Gradle `cn1AsoReport` writes `build/cn1-aso/insights.json`) into
proposed `cn1-metadata` edits. See `references/aso-copy.md` ("Track ranks and act on them").

```bash
java tools/AsoAdvisor.java                       # finds the insights file and cn1-metadata
#   "habit tracker": not indexed (tracker)
#   keyword field proposed: goals,streak,tracker,mood,journal  (33/100 bytes)
java tools/AsoAdvisor.java --insights i.json --write   # also rewrites apple/<primary>/keywords.txt
```

Only `--write` changes a file, and only the Apple keyword field; the name, subtitle and
description are listed for you to write. Run `ListingCopy.java` afterwards.

The target terms are the report's opportunities, the terms that fell and the terms whose demand
is rising. Terms come from the country the primary locale names (`en-US` is `us`); terms tracked in other
countries are listed as skipped, and `--country jp` picks another. A plural counts as its
singular, since Apple matches plurals itself, and a field with nothing to add is left as written.

When the insights carry the store funnel (Pro and up), it also prints each store's biggest leak,
for example `Funnel (apple): biggest leak is page_view -> download (20% vs target 35%)`, and what
moves it: impressions are the words (the keyword advice), page view to download is the first
screenshots (`StoreScreenshots.java`, the storyboard), the subtitle and the first lines of the
description, and a drop after the download (first open, retention, a goal) is not a listing
problem. None of that is written; `--write` still touches only the Apple keyword field.
