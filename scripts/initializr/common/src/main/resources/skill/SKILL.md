---
name: codename-one
description: Build and modify Codename One cross-platform apps (Java 17, Maven or Gradle; iOS, Android, desktop, web) and their Codename One Backend. Use when the project has `codenameone_settings.properties`, applies the `com.codenameone` Gradle plugin or depends on `codenameone-core`; when editing `src/main/css/` or code using `com.codename1.*`; when running `cn1:run`, `cn1:test`, `cn1:build`, `cn1:backend` or `./gradlew run`; when the user asks for a UI, screen tests, screenshots, a video of a flow, a promotional or demo video, store screenshots, promo images, a feature graphic or the store listing text (title, keywords, description), a device skin or how the app looks on a specific phone or foldable, to run/verify/try the app (headless, simulator, iOS simulator, Android emulator), a server or a full-stack feature; to deploy, host or ship the app and its backend to production (a VPS such as Linode, DigitalOcean or Hetzner, AWS, a container platform, HTTPS, a domain); when porting or running existing Android, Swing, JavaFX, Flutter/Dart or Unity code (`src/main/android|desktop|flutter|unity`, `import-*-project`, `transcode-flutter`); or when asking how a Codename One app is best structured (the Wayline, Savor, Parley, Bastion, Reel, Skirmish and Dash demos).
metadata:
  type: skill
---

# Codename One — App and UI Authoring Skill

This skill teaches you how to write code for a Codename One (CN1) cross-platform mobile project. Codename One compiles Java/Kotlin bytecode to native iOS, Android, desktop and web. It looks like Java AWT/Swing, behaves like a mobile UI toolkit, and styles with a subset of CSS.

**Use this skill when**:

- A file you are editing imports `com.codename1.ui.*`, `com.codename1.io.*`, `com.codename1.testing.*`, or extends `com.codename1.system.Lifecycle`.
- You are editing a file in `src/main/css/` (CN1 CSS) -- `common/src/main/css/` in a Maven project.
- You are running `cn1:run`, `cn1:debug`, `cn1:test`, or `cn1:build` Maven goals, or `./gradlew run`, `debug`, `cn1Test`, `buildAndroid`, `buildIos`, ... Gradle tasks.
- The user asks for a UI screen, a screenshot test, a responsive layout, or wants to convert a Swing/HTML snippet to CN1.

## Before you say Codename One cannot do something

**Grep `references/capabilities/` first** -- for your word *and* the words other
stacks use (`grep -ri -E 'toast|snackbar' references/capabilities/`). Grep it; do
not read its files whole.
It lists every public API type, every notable one-call method (`CN.execute`,
`Component.addPullToRefresh`, ...), every `cn1:` goal, every `tools/` utility and
every MCP server, one line each, with the Android / iOS / React / Flutter / Swing / Spring names for
the same thing. Codename One's API is far larger than what this file mentions, and
most "missing" features are there under another name. Only after a miss there and
in `references/component-catalog.md` should you build something yourself.

**MCP servers.** Native builds, signing, push setup and App Store / Google Play
submission go through BuildCloud, registered as **`codenameone-cloud`**
(`https://cloud.codenameone.com/api/v1/mcp`, browser sign-in, no API key). Not
`codenameone`, and not the simulator's `cn1-<app>` or the backend's `cn1-backend`
servers, which only drive a local run. If it is not connected, read
`references/cloud-agent.md` ("Connect") before adding anything.

## How this skill is organized

`SKILL.md` (this file) is the top-level cheat sheet. Deeper reference material lives under `references/` — pull the relevant file in **only when you need it**:

- `references/build-and-run.md` — Local vs cloud builds, JDK matrix, Maven goals, `codenameone_settings.properties`, running the simulator, building for iOS/Android/Web, automated (Enterprise) cloud builds in CI.
- `references/cloud-agent.md` — Shipping from an agent through the BuildCloud MCP server (`.mcp.json` in the project): the one-click browser approval and its checkboxes, then cloud builds, iOS signing (certificates, profiles, `.p12`), Android keystore, push credentials and App Store / Google Play submission. **Read this when asked to sign, set up push, ship or submit the app.**
- `references/launchpad.md` — **Launchpad**, free hosted launch sites at `cloud.codenameone.com/launch/<slug>` that sell an idea before the app exists: a design (or HTML you write) becomes a **playable prototype** on the page in one command (`cn1:launchpad-prototype`), two prototypes compete as A/B variants with a report of who tried and joined, plus screenshots, a double opt-in waitlist, referral queue-jumping with rewards and a leaderboard, ideas and votes, webhooks and CSV, and inviting the queue into TestFlight or Google Play testing. **Read this when asked for a waitlist, a landing or pre-launch page, beta signups, or something like Prefinery, LaunchList or Viral Loops.**
- `references/store-review.md` — Passing App Store and Google Play review: payments/IAP and restore, purpose strings and the privacy manifest, tracking and third-party AI disclosure, account deletion and Sign in with Apple, reviewer demo accounts, UGC moderation, age rating, completeness, Play's Data safety, developer verification and sensitive-permission rules, age assurance, security, accessibility labels and EU/US legal requirements, with the submission checklist process built on `cn1:advisor`. **Read this before every store submission and after any rejection.**
- `references/crash-triage.md` -- Fixing crashes from shipped builds. Crash Protection files each crash as a symbolicated, deduplicated GitHub issue, so you read the crashes with `gh`, rank them by occurrence count, fix them, reference the issue, and ship the fix through the cloud. **Read this when asked why the app crashes or to fix what users hit.**
- `references/build-hints.md` — Curated index of `codename1.arg.*` build hints (iOS, Android, push, web).
- `references/java-api-subset.md` — How to inspect the supported Java API subset, IO (`Storage`, `FileSystemStorage`), networking (`ConnectionRequest`, `Rest`), OAuth/OpenID Connect (`OidcClient`), WebSockets (cn1lib), concurrency, dates, SQLite. **Read this whenever the compliance check fails or when you reach for a `java.*` API.**
- `references/api-clients.md` — The three "spec to typed client" code generators that share one architecture: REST/OpenAPI (`cn1:generate-openapi` + `@RestClient`), gRPC (`cn1:generate-grpc` + `@GrpcClient`), and GraphQL (`cn1:generate-graphql` + `@GraphQLClient`). Read this when the backend has an OpenAPI spec, a `.proto`, or a GraphQL schema and you want a generated, annotated client instead of hand-rolling calls.
- `references/capabilities/` — **Grep this before concluding anything is missing; never read it whole.** One line per public API type, notable method, `cn1:` goal, skill tool and MCP server, split into small files by package, with its import, purpose and the names other stacks use (generated from the sources).
- `references/component-catalog.md` — **Read this before building any widget or saying Codename One lacks one.** Maps pub.dev / npm package names (Lottie, Rive, flutter_slidable, reorderables, flutter_markdown, dropdown_search, photo_view, image_cropper, rating bar, data grid, kanban, calendar, Gantt, charts, PDF, maps, chat, ...) to the class or method that already does it, and lists what is genuinely not built in.
- `references/ui-components.md` — Form, Toolbar, Container layouts (Border/Box/Flow/Grid/Layered), common components, navigation, dialogs, and the loading/onboarding set: `Skeleton` (skeleton screen, shimmer placeholder), `EmptyState`, `Carousel` + `PageIndicator` (image slider, view pager), `CoachMarks` (feature tour, onboarding spotlight).
- `references/binding-and-validation.md` — `@Bindable` / `@Bind` annotation binding **and** annotation-driven validation (`@Required`, `@Length`, `@Regex`, `@Email`, `@Url`, `@Numeric`, `@ExistIn`, `@Validate`). Read this whenever you see one of those annotations, wire a model to a form, or need to gate a submit button on validation.
- `references/css.md` — CSS capabilities and (important) **limitations**. Selectors, supported properties, 9-patch borders, theme constants, and the build-time vector transcoder that compiles SVG, Lottie / Bodymovin JSON and Rive `.riv` files referenced via `url(...)` into images (Rive state machines, inputs and events included).
- `references/swing-comparison.md` — Mapping Swing concepts and code to Codename One. Read this when porting Swing code.
- `references/html-css-cheatsheet.md` — Converting common HTML/CSS snippets to CN1 components + CSS.
- `references/android-to-cn1.md` — Porting Android (XML + Kotlin/Java) screens to Codename One.
- `references/react-to-cn1.md` — Bringing a **React / JSX + CSS design** (e.g. a Claude-generated bundle: `*.jsx` + `tokens.css` + `styles.css`) into Codename One: the component/hook/CSS mapping, the `tokens.css` -> `theme.css` token workflow, dark-mode re-skinning, and the **render-on-desktop-then-inspect** loop. Read this when the user hands you a React/HTML design to rebuild in CN1.
- `references/demos.md` — The full-stack demo applications (among them Wayline ride hailing, Savor food delivery, Parley encrypted messenger, Bastion secure bank and exchange, Reel video streaming, Skirmish 3D card game, Dash endless runner, Fieldline field service that works offline): where their source is, which one to read for which feature, and the structural patterns they all share. **Read this before inventing an app structure, networking layer, live-update channel or theme layout** -- copy how a demo does it.
- `references/compatibility.md` — The build-time compatibility tools: run an existing **Android** app (`src/main/android`), **Swing** or **JavaFX** app (`src/main/desktop`), **Flutter** code (`src/main/flutter`) or **Unity 2D** project (`src/main/unity`) on every Codename One target without rewriting it, the `import-*-project` goals, how to mix ported and new code, limits, and sample inputs. Read this first whenever the user has an existing app in one of those frameworks.
- `references/flutter-to-cn1.md` — Bringing **Dart / Flutter widget source** into Codename One. Unlike the other porting guides this is mostly not a rewrite: the `transcode-flutter` Maven goal compiles Dart widgets to Java at build time (no Dart SDK involved), and `FlutterUI.wrap` / `FlutterUI.runApp` mount the result. Read this when the user has Dart or Flutter code, asks to embed a Flutter screen in a CN1 app, or asks whether a Flutter app can be ported.
- `references/testing-and-screenshots.md` — `AbstractTest`, `TestUtils`, `screenshotTest`, the `cn1:test` Maven goal, the screenshot tolerance algorithm.
- `references/mockup-comparison.md` — **Importing a whole screen from a design** with Design Import (`cn1:import-design`: Figma, Sketch, PSD, SVG or HTML into a form, stylesheet and test; deterministic, every guess listed as an issue; you drive its wizard over MCP with `tools/Sim.java --design-import`), and building a screen to **match a designer mockup**: `tools/CompareToMockup.java` scores a render against a mockup image and prints a similarity % (with partial/region masking so device chrome doesn't sabotage the score), and `tools/DesignImport.java` turns a Figma/Sketch/Adobe XD file **or an HTML/React design's `tokens.css`/`styles.css`** (e.g. a Claude-generated mockup) into a starter `theme.css` + tokens + layout map. Read this when the user gives you a mockup, a Figma/Sketch/XD file, an HTML/CSS design bundle, or asks "how close is this screen to the design".
- `references/junit-testing.md` — Standard JUnit 5 tests against the simulator via `@CodenameOneTest`. Annotations (`@RunOnEdt`, `@Theme`, `@DarkMode`, `@LargerText`, `@Orientation`, `@RTL`, `@SimulatorProperty`), how it coexists with `cn1:test`, and why a headless CI runner has to be configured with Xvfb (or accepts that JUnit test classes will be skipped).
- `references/mobile-adaptability.md` — Density-independent units (mm), `convertToPixels`, `LayeredLayout` for responsive design, `Display.isTablet()`, font scaling.
- `references/native-interfaces.md` — Authoring native interfaces for iOS/Android/JavaScript/Desktop with `cn1:generate-native-interfaces` and platform callbacks.
- `references/cn1libs.md` — Creating, packaging, and consuming Codename One libraries (Maven and legacy `.cn1lib`).
- `references/ai-and-speech.md` — LLM client (`com.codename1.ai`), built-in vision/LiteRT/language APIs, `ChatView`, `SpeechRecognizer`, `TextToSpeech`, non-prompting `SecureStorage` overloads, and the simulator's offline Ollama redirect. Read this when the user asks for chat, voice, embeddings, image generation, barcode/document/face detection, or wants to store an LLM API key.
- `references/printing.md` — Cross-platform printing (`com.codename1.printing`): `Printer.printPDF` / `printImage` / `print`, the `PrintResult` outcome, and per-platform caveats (iOS AirPrint, Android, desktop, native Windows, web). Read this when the user wants to print a document, report, image, or the current screen.
- `references/games.md` — Game development (`com.codename1.gaming`): the `GameView` update loop, `Sprite` / `AnimatedSprite` / `SpriteSheet`, pollable `GameInput`, `TouchControls`, `SoundPool`, and 2D `com.codename1.gaming.physics` (Box2D). Read this for arcade/casual/scroller/board games or any real-time animated canvas.
- `references/platformer.md` — The deterministic platformer engine (`com.codename1.gaming.platformer`): actors and abilities, `PlatformView`, input recording and server-verified replay, ghosts. Read this for any platformer or side-scroller.
- `references/platformer-levels.md` — Platformer level JSON and the Ledge sketch format, level design rules, and proving a level can be finished with the solver. Read before writing or generating a level.
- `references/platformer-art.md` — The Ledge art pipeline (`tools/make-art.py`): sheet and atlas conventions, re-skinning, new enemies and worlds.
- `references/threejs-to-cn1.md` — **three.js scenes in Codename One**: `com.codename1.gpu.scene` has three.js names (`Scene`, `PerspectiveCamera`, `MeshNode`, `MeshStandardMaterial`, `OrbitControls`, `GLTFLoader`, `AnimationMixer`, `Raycaster`); the idiom table, JS-to-Java pitfalls, side-by-side ports, and `tools/ThreeToCn1.java`, which translates a three.js module mechanically. `references/three-parity.md` lists every three.js class and its status. Read this for any 3D scene, and whenever the user has three.js code or asks for "something like a three.js demo".
- `references/3d-graphics.md` — Portable GPU 3D (`com.codename1.gpu`): the `RenderView` + `Renderer` loop, declarative `Material` / `VertexFormat` (engine-generated shaders — no GLSL), `Primitives`, `GltfLoader` for glTF models, `Camera` / `Light` / `Matrix4`, and platform backends. Read this for custom GPU rendering below the scene layer; for a 3D scene start with `references/threejs-to-cn1.md`.
- `references/snapshot-builds.md` — Edge case: compiling against a Codename One SNAPSHOT from git.
- `references/debugging.md` — `jdb`-attach workflow for an agent: start the simulator paused, set breakpoints, dump locals, drive the session non-interactively from a script.
- `references/backend.md` — The **server side** (`backend/` module): Spring-style `@RestController`, `@Component`, `@Autowired`, `@Value`, scopes, `@Transactional`, `@Async`/`@Scheduled` and virtual vs platform threads, sessions, metrics and management endpoints, `@McpTool`, the development MCP tools (`backend_routes`, `backend_call`, `backend_sql`, ...), testing, and what each build error means. Everything is resolved at **build time** — read this before writing backend code, because a few Spring habits (runtime scanning, reflection, `org.springframework` imports) do not apply.
- `references/offline-sync.md` — **Offline-first data**: `@Synced` entities on the phone and the server, the write queue, conflicts, refused edits, per-user scopes and photos. Read it before writing any queue or merge code of your own.
- `references/full-stack-loop.md` — A change that spans the app **and** the backend: run the backend, connect its MCP and the simulator's, point the app at it, then drive the UI while checking the requests and rows the server saw.
- `references/deployment.md` -- Taking the app and its backend to **production**: packaging the backend for Linux (it does not cross-compile from a Mac), a VPS (Linode, DigitalOcean, Hetzner, Vultr, AWS Lightsail/EC2, ...) with systemd, HTTPS through Caddy or the server's own TLS, the database and secrets, health checks, deploy and rollback, containers and AWS, then the browser, mobile and desktop apps pointed at the server. Copy-ready files are in `templates/deploy/`. **Read this whenever the user asks to deploy, host or ship.**
- `references/mcp-agent-control.md` — Driving the **running** simulator yourself over MCP: start it with `./mvnw cn1:agent &` (Gradle: `./gradlew cn1Agent &`) and use `tools/Sim.java`, or turn the server on from the simulator's `MCP` menu for a human-run session; then read the screen with `ui_snapshot`, find a field with `ui_find`, type with `ui_set_text` and tap with `ui_activate`. Read this when you need to know whether a flow *behaves* correctly, not just how it looks.
- `references/code-visualizer.md` -- Reviewing and explaining code **with the user**: `./mvnw cn1:visualize -Dcodevisualizer.base=master &` opens a window of what the branch changed (highlights, before/after flowcharts, call graphs, the exact lines), you drive it with `java tools/Sim.java --visualizer call visualizer_show ...`, and the user right-clicks anything to ask you about it. **Read this when the user asks to review a branch or a large change, to explain code visually, or when the Code Visualizer is open** -- and keep its listen loop running while it is.
- `references/ui-diff.md` -- **What did my change do to the UI?** `./mvnw cn1:ui-diff` (Gradle: `./gradlew cn1UiDiff`) captures every screen at the base commit and now, and prints each component that was added, removed, moved, resized, restyled or reworded with the CSS rule or class that did it; `java -jar target/cn1-ui-diff/ui-diff.jar` then lists, shows, approves and rejects from the shell. **Run it after any change to `theme.css`, a form or a GUI Builder file, and before you call UI work done**: it is how you notice the screen you did not mean to touch.
- **After writing or changing `@Entity` classes, run `./mvnw compile cn1:db-check`** (Gradle: `./gradlew cn1DbCheck`). It checks the ORM mapping the way the build reads it against every supported database and prints one stable rule ID a line (`ORM-*` unsupported mappings, `MAP-*` schema gaps, `PERF-*` missing indexes and eager loads, `XDB-*` engine differences); errors fail it. Fix what it reports before moving on. `./mvnw cn1:dbstudio &` shows the same findings on diagrams for the user, and serves `db_findings`, `db_query` and `db_show` over MCP on the port in `common/target/cn1-dbstudio.port`; add `-Ddbstudio.url=<jdbc-url>` to compare with a real database (password in `CN1_DB_PASSWORD`).
- **"Which permissions will my app ask for?", "is this build hint safe?", "will the store reject it?"**: run `./mvnw cn1:advisor -Dadvisor.headless=true` (Gradle: `./gradlew advisor -Padvisor.headless=true`). It prints what is wrong with the place and the fix, what it could not check and why, and every permission on every platform with the line of code that is the reason. Add `-Dadvisor.report=json` for all of it, also every build hint in effect and every rule that passed: the file is `common/target/app-advisor.json` (Gradle: `build/app-advisor.json`). The same project always gets the same answer; a blocker fails it. **Run it after adding a feature that touches the camera, location, contacts, payments, sign-in or an SDK, after changing build hints, and before every upload.** `./mvnw cn1:advisor &` opens the same review in a window for the user, with a button that applies a fix after showing the change, and serves `advisor_report` and `advisor_show` over MCP on the port in `common/target/cn1-advisor.port` (Gradle: `build/cn1-advisor.port`).
- `references/store-launch.md` — **Store screenshots, promo images and the listing**, end to end: brief, a storyboard the user approves, real captures in the hidden simulator per locale, `tools/PromoImage.java` framing them in device skins (phones, tablets, foldables; tilted, 3D, multi-device, panorama) at every store size, the Play feature graphic, a review rubric with the knob for each failure, required web pages (`templates/store-pages/`), and `cn1:metadata-push` after an explicit yes. `references/aso-copy.md` is how to write the title, subtitle, keywords and description per locale. **Read this when asked for store screenshots, promo images or listing text.**
- `references/promo-videos-and-skins.md` — **Promotional / demo videos** and **device skins**: run the simulator **hidden** (no window: `cn1:agent -Dcn1.agent.hidden=true`), record the device in its bezel on a 16:9 stage, scripted fold/rotate clips that render every frame smoothly (lockstep), **foldables** (`fold`, postures, cover display), and `tools/SkinTool.java` to browse the current **device database** and build a skin for **any phone**. Read this when the user wants a promo video, screenshots on a specific device, a skin, or to see the app on a foldable.
- `tools/` — runnable Java 17 single-file utilities. `tools/IsApiSupported.java` answers "is this `java.*` class in the CN1 subset?"; `tools/IsCssValid.java` answers "does this `theme.css` compile?"; `tools/CompareToMockup.java` scores a rendered screenshot against a designer mockup (similarity %, with region masking); `tools/DesignImport.java` turns a Figma/Sketch/Adobe XD design — or an HTML/React design's `tokens.css`/`styles.css` (Claude-generated mockups) — into starter CN1 CSS + tokens + a layout map. **`tools/DumpForm.java`** boots the app in **desktop mode** and dumps a model of the current screen, which **`tools/DescribeForm.java`** (vision-free outline), **`tools/AlignmentCheck.java`** (designer alignment guides) and **`tools/GuiLint.java`** (nested scroll, opaque text/containers, image borders, squeezed and stretched components) analyse. **`tools/UiLint.java`** lints the compiled classes for UI mistakes (baked icon colours, one-line labels holding sentences, SpanLabels in rows, explicit sizes, browsers/videos/scrollers outside BorderLayout.CENTER, nested scrolling, `setScrollable(true)`, undefined UIIDs, inline styles); **`tools/UiShots.java`** captures every screen at phone and desktop size in light and dark, writes contact sheets and runs both linters. **`tools/SkinTool.java`** searches the device database and builds a simulator skin for any phone (see `references/promo-videos-and-skins.md`). **`tools/MakeIcon.java`** makes the 512px app icon the build reads from a brand colour and a Material glyph or initials. **`tools/StoreAudit.java`** is a shorthand for the App Advisor without its window (`cn1:advisor -Dadvisor.headless=true`): it reviews the project against App Store and Google Play rules and writes a submission checklist (see `references/store-review.md`). **`tools/StoreScreenshots.java`** turns app screenshots into images at each store's required sizes (with captions) and checks them. **`tools/PromoImage.java`** frames real captures in device skins with 3D layouts, highlighted captions and storyboards for every locale, and makes the Play feature graphic; **`tools/ListingCopy.java`** checks the listing text and images in `cn1-metadata/` (see `references/store-launch.md`). **`tools/AsoAdvisor.java`** turns the cloud's keyword-rank insights (`mvn cn1:aso-report`) into proposed listing edits (see `references/aso-copy.md`). **`tools/UpdateSkills.java`** self-updates this whole skill from GitHub. Run with `java tools/<Name>.java <args>`.

When the user's task hits any one of those topics, **read the matching reference before generating code**. Do not paste large snippets without checking.

## Step 0: detect the build tool

A Codename One project is built with **Maven** or with **Gradle**, and the two lay the app out differently. Check before running anything or quoting a path:

- **Gradle** -- a `settings.gradle.kts` (or `build.gradle.kts`) that names the `com.codenameone` plugin, `gradlew` at the root, `codenameone_settings.properties` at the root, and **no** `pom.xml`.
- **Maven** -- a root `pom.xml` and a `common/` directory holding `codenameone_settings.properties`, plus `mvnw`.

Every path in this skill and its references is written relative to the **app directory**: `common/` in a Maven project, the project root in a Gradle project. So `src/main/css/theme.css` means `common/src/main/css/theme.css` under Maven and `src/main/css/theme.css` under Gradle. Where a reference shows only a Maven command, translate it with the table below.

| To... | Maven (from the project root) | Gradle (from the project root) |
| --- | --- | --- |
| Run in the simulator | `mvn -pl common cn1:run` | `./gradlew run` |
| Run with a debugger (port 5005) | `mvn -pl common cn1:debug` | `./gradlew debug` |
| Run the `AbstractTest` runner | `mvn -pl common cn1:test` | `./gradlew cn1Test` |
| Run JUnit tests | `mvn test` | `./gradlew test` |
| Compile the CSS theme | `mvn -pl common cn1:css` (runs with every build) | `./gradlew cn1Css` |
| Android cloud build | `mvn package -Dcodename1.platform=android -Dcodename1.buildTarget=android-device` | `./gradlew buildAndroid` |
| iOS cloud build (debug / App Store) | `mvn package -Dcodename1.platform=ios -Dcodename1.buildTarget=ios-device` (`ios-device-release`) | `./gradlew buildIos` / `./gradlew buildIosRelease` |
| Xcode / Android Studio project, locally | `-Dcodename1.buildTarget=ios-source` / `android-source`, always with `-Dopen=false` | `./gradlew buildIosXcodeProject -Pcodename1.open=false` / `./gradlew buildAndroidGradleProject -Pcodename1.open=false` |
| Web app, locally / in the cloud | `mvn package -Dcodename1.platform=javascript -Dcodename1.buildTarget=local-javascript` (`javascript`) | `./gradlew buildJavascriptLocal` / `./gradlew buildJavascript` |
| Native desktop app, no JVM. The default for "a Mac/Windows app"; the Mac and Windows ones are free | `mac-os-x-native` (platform `ios`) / `windows-device` (platform `win`) / `linux-device` (platform `linux`) | `./gradlew buildMacNative` / `buildWindowsDevice` / `buildLinuxDevice` |
| Mac or Windows desktop app on a bundled JVM (**Pro feature**; only when asked for by name) | `-Dcodename1.buildTarget=mac-os-x-desktop` / `windows-desktop` | `./gradlew buildMacDesktop` / `./gradlew buildWindowsDesktop` |
| Any other build target | `-Dcodename1.platform=<p> -Dcodename1.buildTarget=<t>` | `./gradlew cn1Build -Pcodename1.platform=<p> -Pcodename1.buildTarget=<t>` |
| Regenerate GUI builder / CodeRAD view sources | `mvn -pl common generate-sources` | `./gradlew generateGuiSources` (also runs before every compile) |
| Generate native interface stubs | `mvn cn1:generate-native-interfaces` | `./gradlew generateNativeInterfaces` |
| Codename One Settings / GUI builder / Game Builder / Certificate Wizard | `mvn cn1:settings` / `cn1:guibuilder` / `cn1:gamebuilder` / `cn1:certificatewizard` | `./gradlew settings` / `guibuilder` / `gameBuilder` / `certificateWizard` |
| Update Codename One | `mvn cn1:update` | `./gradlew cn1Update` |
| Add a cn1lib | a `<dependency>` in `common/pom.xml` | `cn1lib("group:artifact-lib:version")` in `build.gradle.kts` |
| Run the app's backend | `mvn -pl backend -Dcodename1.platform=backend cn1:backend` | `./gradlew :backend:runBackend` (`./gradlew addBackend` creates it) |
| Package the backend as a native binary | `mvn -pl backend -Dcodename1.platform=backend cn1:backend-package` | `./gradlew :backend:backendPackage` |

`./gradlew tasks` lists every task. A `-Dcodename1.arg.<hint>=<value>` override on a Maven command is `-Pcodename1.arg.<hint>=<value>` on a Gradle task. On Windows use `.\gradlew.bat` (or `mvnw.cmd`).

## Project layout

### Gradle (single project)

```
my-app/
├── settings.gradle.kts           # plugins { id("com.codenameone") version "..." } -- the version is pinned here.
├── build.gradle.kts              # The app's dependencies, including cn1lib("group:artifact:version").
├── gradle.properties
├── gradlew, gradlew.bat, gradle/wrapper/
├── codenameone_settings.properties
├── icon.png
├── src/main/
│   ├── java/<pkg>/<MainClass>.java   # THIS IS WHERE THE APP LIVES (Kotlin: src/main/kotlin/).
│   ├── css/theme.css             # CN1 CSS (NOT regular web CSS - see references/css.md)
│   ├── l10n/                     # i18n bundles (NOT src/main/resources!)
│   └── resources/
├── src/test/java/
├── src/<platform>/<lang>/        # Native interface implementations; created by generateNativeInterfaces.
└── backend/                      # Optional server subproject (./gradlew addBackend).
```

Gradle projects always target Java 17; the plugin sets the compiler release itself.

### Maven

```
my-app/
├── pom.xml                       # Aggregator. cn1.plugin.version + cn1.version pinned here.
├── common/                       # Cross-platform Java/Kotlin source. THIS IS WHERE THE APP LIVES.
│   ├── pom.xml                   # <source>17</source> <target>17</target> by default
│   ├── codenameone_settings.properties
│   └── src/main/
│       ├── java/<pkg>/<MainClass>.java
│       ├── css/theme.css         # CN1 CSS (NOT regular web CSS - see references/css.md)
│       ├── l10n/                 # i18n bundles (NOT src/main/resources!)
│       └── guibuilder/           # Optional GUI builder XML
├── javase/                       # Optional: desktop simulator port
├── android/                      # Optional: Android wrapper (built via build server or local Gradle)
├── ios/                          # Optional: iOS wrapper (ParparVM)
├── javascript/                   # Optional: web port
└── backend/                      # Optional server side (see references/backend.md)
    ├── application.properties    # Server settings: in the MODULE ROOT, not src/main/resources
    └── src/main/java/<pkg>/      # @RestController / @Component classes (Java 8 level, no UI classes)
```

**Only edit `common/`** for the app, and `backend/` for the server. The platform modules are optional thin wrappers: a project without them builds every platform from `common/`, and native interface implementations still go in `android/src/main/java`, `ios/src/main/objectivec` and so on, with or without a `pom.xml` beside them. Touching a platform module is almost always wrong unless you are intentionally writing a native interface.

## Java version and language features

This project targets **Java 17** (`<source>17</source>` / `<target>17</target>` in `common/pom.xml` under Maven, set by the plugin under Gradle, plus `codename1.arg.java.version=17` in `codenameone_settings.properties`). Use:

- `var` for local variable type inference
- Text blocks (`"""..."""`)
- Records
- Pattern matching for `instanceof`
- `switch` expressions
- Lambdas, method references, `Stream`s

**Caveat — the build server cross-compiles to bytecode that ParparVM/TeaVM can consume.** Codename One ships a curated subset of the JDK, **not** the full `java.*` namespace. The bytecode compliance check (`cn1:bytecode-compliance` under Maven; part of every build under Gradle) runs on every compile and fails the build if you call an unsupported API. The most common gotchas:

- No `java.nio.file.*` — use `com.codename1.io.FileSystemStorage` and `Storage`.
- No `java.net.http.*` / `java.net.URLConnection` — use `com.codename1.io.rest.Rest` (preferred) or `ConnectionRequest`.
- No `java.util.concurrent.locks.*` beyond simple `synchronized` — use `Display.getInstance().callSerially(...)` or `Display.startThread(...)`.
- No `java.awt.*` / `javax.swing.*` — CN1 has its own UI stack. See `references/swing-comparison.md`.
- No `java.lang.reflect.*` on production builds — works in the simulator only.
- No threads spawned with `new Thread(...).start()` for UI work — always go through `Display.callSerially` or `Display.startThread(...)`.

For the authoritative subset list and IO/networking patterns, read `references/java-api-subset.md` (which also shows how to grep the `java-runtime` jar to verify any specific class/method).

## The Event Dispatch Thread (EDT)

CN1 has a single EDT, exactly like Swing. All UI mutation **must** happen on it.

- Inside event listeners and lifecycle callbacks (`start`, `stop`, `init`) you are already on the EDT.
- From a background thread, hop back with `Display.getInstance().callSerially(() -> { ... })` (or `callSeriallyAndWait` if you need to block).
- Use `Display.getInstance().startThread(runnable, "name").start()` instead of `new Thread(...)` so cleanup happens correctly across platforms.

`references/swing-comparison.md` contains a Swing→CN1 EDT idiom table.

## The Lifecycle main class

Every CN1 app extends `com.codename1.system.Lifecycle` (or `com.codename1.ui.util.Lifecycle` in older code). The four methods you may override:

```java
public class MyAppName extends Lifecycle {
    @Override
    public void init(Object context) {
        // Called once on the EDT. The Lifecycle base class already installs
        // the theme; reach for the cached global resources instance from
        // here on (Resources.getGlobalResources() returns the in-RAM copy,
        // no disk re-read).
    }

    @Override
    public void runApp() {
        // Build and show the first form.
        Form f = new Form("Hello", new BorderLayout());
        f.add(BorderLayout.CENTER, new Label("Welcome"));
        f.show();
    }

    @Override
    public void stop() { /* App backgrounded */ }

    @Override
    public void destroy() { /* App killed */ }
}
```

## Minimal "first screen" pattern

```java
import static com.codename1.ui.CN.*;       // Convenience statics: callSerially, etc.
import com.codename1.ui.*;
import com.codename1.ui.layouts.*;

Form f = new Form("Profile", BoxLayout.y());
f.getToolbar().addCommandToRightBar("Save", null, e -> save());
f.add(new Label("Name"))
 .add(new TextField())
 .add(new Button("Submit"));
f.show();
```

`BoxLayout.y()` (vertical) and `BoxLayout.x()` (horizontal) are the most common layouts. Wrap a `Form` content pane in `BorderLayout` when you want a header/footer/center split. See `references/ui-components.md` for the full layout matrix.

## A UI that looks right from the start

Most ugly Codename One screens come from a handful of habits, and each is checkable:

- **Start from the native theme.** A project ships with the modern native themes (iOS, Material, desktop), which already style `Label`, `Button`, `TextField`, `Toolbar`, `Title`, `SpanLabel`, lists and dialogs for light **and** dark mode. Use those UIIDs. Add a UIID in `theme.css` only for a role the theme has no style for, and give it an `@media (prefers-color-scheme: dark)` rule when it sets colours. Hundreds of private UIIDs repainting what the theme already does is how an app ends up inconsistent and broken in dark mode.
- **Icons**: `component.setMaterialIcon(FontImage.MATERIAL_X[, mm])`, never `setIcon(FontImage.createMaterial(...))` or the static `FontImage.setMaterialIcon(label, ...)`: those freeze the glyph's colour, so it is wrong in dark mode and in pressed/disabled states.
- **Text**: `Label` is one line (cut off, with "..." only when the theme sets `endsWith3PointsBool`); anything longer than a few words is a `SpanLabel`. A SpanLabel goes in a `BorderLayout.CENTER`, a `BoxLayout.Y` or last in a `BoxLayout.X` row, never in EAST/WEST, first in a row or in a `FlowLayout` row (`references/ui-components.md`, *SpanLabel needs a bounded width*).
- **Buttons** keep their natural width on wide screens: `FlowLayout.encloseIn(button)`, not a button straight in a `BoxLayout.Y`.
- **Let the layout size things.** A component's position and size belong to its parent's layout manager: never call `setX`, `setY`, `setWidth`, `setHeight`, `setSize` or `setBounds` from app code, because the next layout pass overwrites them. A component influences its size only through its preferred size, and that comes from its content and theme. No `setPreferredSize`/`setPreferredW`/`setPreferredH` with constants; fill with `BorderLayout.CENTER`, proportion with `GridLayout`/`TableLayout`, space with mm padding in theme.css. A `BrowserComponent`, video, map, `List`, `DataGrid` or scrolling container goes in `BorderLayout.CENTER` of a BorderLayout form, never in a `BoxLayout`, `FlowLayout`, NORTH/SOUTH or inside another Y-scrolling parent (a non-BorderLayout `Form` scrolls). Scroll one axis: `setScrollableY(true)`, never `setScrollable(true)` (`references/ui-components.md`, *Let the layout size things*).
- **No inline colours**: `getAllStyles().setFgColor(...)` and friends bypass the theme and dark mode. Style in `theme.css`.
- **Look at every screen, in both modes and both sizes**, before calling UI work done: `java tools/UiLint.java` (seconds, compiled classes) and `java tools/UiShots.java <MainClass> --cp "$CP"` (every screen, phone and desktop, light and dark, a contact sheet to open and both linters' report). Fix what they report.
- **Then see what you changed**: `./mvnw cn1:ui-diff` compares every screen with the base commit; a screen in its list that you did not mean to change is a bug you just made (`references/ui-diff.md`).

## CSS in Codename One

CN1 ships with a CSS compiler that bakes `src/main/css/theme.css` (`common/src/main/css/theme.css` under Maven) into the binary theme resource (`theme.res`). It supports a deliberate **subset** of web CSS:

```css
Form {
    background-color: #0f172a;        /* hex, rgb(), or named colors */
    padding: 2mm;                     /* mm is the recommended unit */
}

Button {
    background-color: #1d4ed8;
    color: #ffffff;
    border: 1px solid #1d4ed8;
    border-radius: 3mm;
    padding: 2mm 4mm;
}

Button.pressed {                      /* state pseudo-class baked as UIID */
    background-color: #1e3a8a;
}

#Constants {
    useLargerTextScaleBool: true;     /* theme constants, not standard CSS */
}
```

**Key differences from web CSS** (read `references/css.md` before authoring more):

- Selectors target **UIIDs** (Codename One component style names), not arbitrary HTML elements. `Button`, `Form`, `Label`, `Toolbar`, `Title` are the most common.
- No descendant combinator, no `:hover`, and of the media queries only the ones `css.md` lists, such as `@media (prefers-color-scheme: dark)`. State variants are baked: `.pressed`, `.disabled`, `.selected`.
- Units: prefer `mm` (millimeters) over `px`. CN1 converts `mm` to device pixels via `Display.convertToPixels`. `1mm` ≈ 6-9 px depending on density.
- `border-radius` works but is rasterized at compile time — animating it at runtime requires programmatic styling.
- No `transform`, no `flex`, no `grid`. Use CN1 Java layouts for arrangement; CSS is only for *styling*.
- Bundled named colors are limited: `pink`, `orange`, `purple`, `yellow`, `gray`/`grey` are translated to hex by the initializr, anything else you must specify as hex.

`references/html-css-cheatsheet.md` shows how to map "I want a flexbox row" / "I want a hero section" / "I want a card" to CN1 idioms.

## Adaptability and responsive design

Mobile screens vary wildly. CN1 gives you:

- **Density-independent units**: `1mm` always renders ~1mm tall regardless of pixel density. Always size in `mm`, not `px`.
- `Display.getInstance().convertToPixels(2.5f)` — convert millimeters to current device pixels programmatically.
- `Display.getInstance().isTablet()`, `Display.getInstance().isPortrait()`, `Display.getInstance().getDisplayWidth/Height()` — branch on form factor.
- `LayeredLayout` with `LayeredLayoutConstraint` for precise responsive positioning (percent-based insets).
- `Toolbar` automatically reshapes to platform conventions (Android side menu / iOS tab bar).

See `references/mobile-adaptability.md` for patterns: phone-vs-tablet master-detail, orientation listeners, dynamic font scaling.

## Testing

CN1 supports two compatible test styles in the same project:

1. **Legacy `AbstractTest` + `cn1:test`** (`./gradlew cn1Test` under Gradle). Required for tests that must also run on a device (`mvn cn1:test -Dtarget=ios`). Compiles under the device subset (no reflection, no JavaSE APIs). See `references/testing-and-screenshots.md`.
2. **Standard JUnit 5 + `@CodenameOneTest`.** Runs only in the simulator JVM via Surefire, so you get reflection, Mockito, AssertJ, IDE green-bar integration, `-Dtest=Foo#bar` filtering. Faster startup. See `references/junit-testing.md`.

Both runners coexist — `cn1:test` discovers `UnitTest` implementers, Surefire discovers `@Test` methods, they don't trip over each other. Pick per test class.

```java
// Legacy AbstractTest -- compiles under the device subset, runs via `cn1:test`.
public class LoginFormTest extends AbstractTest {
    @Override public boolean shouldExecuteOnEDT() { return true; }
    @Override public boolean runTest() throws Exception {
        new MyAppName().runApp();
        TestUtils.waitForFormTitle("Login");
        TestUtils.setText("usernameField", "alice");
        TestUtils.clickButtonByLabel("Sign In");
        TestUtils.waitForFormTitle("Home");
        return screenshotTest("home-screen-baseline");
    }
}

// JUnit 5 -- simulator-only, runs via `mvn test` / Surefire (`./gradlew test`).
@CodenameOneTest
class GreetingFormTest {
    @Test
    @RunOnEdt
    void formShowsExpectedTitle() {
        new Form("Hello").show();
        assertEquals("Hello", Display.getInstance().getCurrent().getTitle());
    }
}
```

Run with `mvn -pl common cn1:test` (cn1:test runner only) or `mvn test` (both runners); under Gradle, `./gradlew cn1Test` and `./gradlew test`. The cn1app archetype already wires up Surefire + JUnit Jupiter in the generated POMs.

`screenshotTest(name)` captures the current form, compares against a stored baseline under `Storage`, and returns `true` if within tolerance. First run records the baseline. See `references/testing-and-screenshots.md` for the tolerance algorithm and how to validate UI you just wrote.

> Important: a "screenshot matches baseline" only proves consistency, **not** correctness. If you just generated the baseline yourself, you have not validated the screen — visually inspect at least once before treating that baseline as ground truth.

> Headless: both flavors run without a monitor. macOS needs nothing; on Linux with no display wrap the command in `xvfb-run -a`. A `@CodenameOneTest` class on a JVM forced to `java.awt.headless=true` is reported skipped, not passed -- that is not verification.

## Build and run commands

From the project root. **Gradle:**

```bash
./gradlew run                    # the desktop simulator (JDK 17+)
./gradlew debug                  # suspended, waiting for a debugger on port 5005
./gradlew cn1Test                # the CN1 test runner
./gradlew buildAndroid           # cloud builds (require CN1 build server creds)
./gradlew buildIos
./gradlew buildJavascriptLocal   # web bundle, built locally; buildJavascript uses the cloud
```

**Maven:**

```bash
# Run in the desktop simulator (requires JDK 11–25 at runtime; build still uses JDK 17 source level)
mvn -pl common cn1:run

# Run with breakpoints
mvn -pl common cn1:debug

# Execute the CN1 test runner
mvn -pl common cn1:test

# Cloud build for Android/iOS (requires CN1 build server creds)
mvn package -Dcodename1.platform=android -Dcodename1.buildTarget=android-device
mvn package -Dcodename1.platform=ios     -Dcodename1.buildTarget=ios-device

# JavaScript / web bundle, built locally via the ParparVM to JavaScript translator.
# Use -Dcodename1.buildTarget=javascript instead for the cloud builder; set
# javascript.port=teavm only when the legacy compatibility fallback is needed.
mvn package -Dcodename1.platform=javascript -Dcodename1.buildTarget=local-javascript

# The backend: run it on this JVM (dev profile = in-memory database + MCP dev tools at /mcp),
# or package it as a native server binary. -Dcodename1.platform=backend is required.
# (Only in a project with a backend/ module.)
CN1_PROFILE=dev mvn -pl backend -Dcodename1.platform=backend cn1:backend
mvn -pl backend -Dcodename1.platform=backend cn1:backend-package
```

See `references/build-and-run.md` for the local-vs-cloud matrix, automated-build mode (Enterprise), iOS local-build prerequisites, and the complete goal list. The full `codename1.arg.*` index lives in `references/build-hints.md`.

## What NOT to do

- Don't use `java.awt.Color` / `java.awt.Font` / `javax.swing.*` — CN1 has its own `Color` constants (just `int` ARGB), `Font.createTrueTypeFont`, and `Component` hierarchy.
- Don't add CSS that references web-only properties (`display`, `flex`, `position`, `transform`, `@media` by width) — the CN1 CSS compiler will silently ignore them or fail.
- Don't put localization bundles under `src/main/resources/`. The CN1 plugin scans `src/main/l10n/` (or `src/main/i18n/`) of the app directory (`common/` under Maven); bundles placed anywhere else are NOT baked into `theme.res` and `Resources.getL10N("messages", lang)` returns `null` at runtime.
- Don't spin up `new Thread(...)` for UI work — use `Display.getInstance().callSerially(...)` or `Display.startThread(...)`.
- Don't mutate UI off the EDT. Symptoms: random repaint glitches, native crashes on iOS.
- Don't write screenshot tests where the baseline was just generated by the same code you are validating — that proves nothing.

## Sanity-check loop before reporting "done"

You can run, see and drive the app yourself -- no human, display or MCP host setup.
For any UI-altering change:

1. Start the app for yourself in the background: `./mvnw cn1:agent &` (Gradle: `./gradlew cn1Agent &`; Linux without a display: `xvfb-run -a ./gradlew cn1Agent &` -- the Maven goal starts Xvfb by itself). The window never takes the focus.
2. From the project root, `java .agent-skills/codename-one/tools/Sim.java wait`, then `freeze` once, then `snapshot` to read the screen, `tap`/`type` to walk the changed flow (by label or node id), `settle` after every tap that navigates or animates, and `screenshot out.png` -- **open the PNG and look at it**. Frozen time means a screenshot never catches half a transition; never sleep to wait for an animation. `release` when you hand the simulator back to the developer. Before you call a screen done, run `verify` on it and fix every error it reports (unlabeled controls, cut-off text, low contrast in light, dark, landscape and large text); `./mvnw cn1:verify` checks the first screen the same way. When a build fails, run `java .agent-skills/codename-one/tools/BuildLog.java <log>` on its log (a cloud build's log is a download; pipe a local one in with `- `) and apply the fix it prints before reading the log by hand. When Codename One itself gets in your way (an error that didn't say how to fix it, a missing API, a step that took several tries), ask the developer whether to report it, and if they agree, file a GitHub issue at https://github.com/codenameone/CodenameOne/issues (`gh issue create --repo codenameone/CodenameOne`). Say what you were doing, what happened, the error ID if there was one, and the Codename One, Java and OS versions. Never include the app's source code or anything private.
3. For a flow worth showing, `record-start flow.mp4` ... `record-stop` (needs ffmpeg). `call sim_rotate '{"orientation":"landscape"}'` checks another form factor.
4. If you wrote a `screenshotTest`, delete the auto-generated baseline once if the screen has changed, then re-run twice -- the second run should pass with `true`.
5. Stop the background simulator (`kill %1`) when you are done.
6. Run `java .agent-skills/codename-one/tools/UiLint.java` after compiling, and `UiShots.java` (see *A UI that looks right from the start*) when screens changed; open the contact sheets it writes and fix every error before reporting done.

Native behaviour: build a development build for the iOS simulator or an Android emulator, start `MCP.startSocketServer(8765)` in it, and drive it with the same `Sim.java` commands (`device-screenshot`, `device-record` capture it). See `references/mcp-agent-control.md`.

Report "could not verify" only after one of these steps actually failed, and quote the failure.

## Reference quick-look index

| If the user asks for... | Open this reference |
| --- | --- |
| "Add a screen with a list / form / dialog" | `references/ui-components.md` |
| "Wire this form to a model" / "Validate this form" / `@Bindable`, `@Required`, `@Email`, ... | `references/binding-and-validation.md` |
| "Make this look like X" / CSS tweaks | `references/css.md` |
| "Port this from Swing" / Swing idioms | `references/swing-comparison.md` |
| "I have HTML/CSS, convert it" | `references/html-css-cheatsheet.md` |
| "I have a React/JSX design (jsx + tokens.css), rebuild it in CN1" / "match this Claude design" | `references/react-to-cn1.md` |
| "I have Android XML/Kotlin/Java, convert it" | `references/android-to-cn1.md` |
| "Run my existing Android / Swing / JavaFX / Flutter / Unity app" / `import-*-project` / `src/main/android`, `desktop`, `flutter`, `unity` | `references/compatibility.md` |
| "How should I structure this app" / "show me a real example" / best practice for networking, live updates, maps, chat, payments, video, security, banking, games | `references/demos.md` (then read the demo's source) |
| "Generate a client for this OpenAPI spec / `.proto` / GraphQL schema" / `@RestClient`, `@GrpcClient`, `@GraphQLClient` | `references/api-clients.md` |
| "Write a test for this screen" / "Compare to a baseline" | `references/testing-and-screenshots.md` |
| "Did I break another screen" / "what changed in the UI" / "show before and after" / audit or approve UI changes / visual regression without baselines | `references/ui-diff.md` |
| "Match this mockup" / "Compare to a Figma/Sketch/XD design" / "Import this HTML/CSS (Claude) design's tokens" / "How close is this screen to the design" | `references/mockup-comparison.md` |
| "Make it look right on tablet/landscape" | `references/mobile-adaptability.md` |
| "How do I run/build/deploy" | `references/build-and-run.md` |
| "Why does the app crash" / "Fix the crashes users hit" / Crash Protection issues | `references/crash-triage.md` |
| "What's the right `codename1.arg.*` for X" / native config | `references/build-hints.md` |
| "Why does the compliance check fail" / Java/IO/networking | `references/java-api-subset.md` |
| "I need to call a native iOS/Android/JS/desktop API" | `references/native-interfaces.md` |
| "How do I create / consume a cn1lib" | `references/cn1libs.md` |
| "Add a chatbot" / "Integrate OpenAI/Ollama/Anthropic" / "Stream LLM tokens" / "Generate an image" / "Embed text" | `references/ai-and-speech.md` |
| "Read voice input" / "Speak text aloud" / "Add a voice button to my chat" | `references/ai-and-speech.md` |
| "Print a document / report / image" / "print the current screen" / AirPrint | `references/printing.md` |
| "Build a game" / sprites, game loop, joystick, collisions / `GameView` | `references/games.md` |
| Platformer, side-scroller, level editor, replays/ghosts | `references/platformer.md`, `references/platformer-levels.md`, `references/platformer-art.md` |
| "Port this three.js code" / "a 3D scene like three.js" / WebGL demo / react-three-fiber | `references/threejs-to-cn1.md` (then `references/three-parity.md`) |
| "Render 3D" / "show a 3D model" / glTF / `RenderView` / custom GPU drawing | `references/3d-graphics.md` |
| "Scan a barcode" / "Detect a face" / "Crop a document photo" via ML Kit | `references/ai-and-speech.md` |
| "Store an LLM API key" / non-prompting SecureStorage | `references/ai-and-speech.md` |
| "Build against a Codename One SNAPSHOT from git" | `references/snapshot-builds.md` |
| "Debug a faulty screen — attach `jdb` to the simulator" | `references/debugging.md` |
| "It only breaks on the phone" / "attach a debugger to the Android/iOS build" / `android.onDeviceDebug`, `ios.onDeviceDebug` / drive the app on a device over MCP | `references/on-device-debugging.md` |
| "Try the flow" / "fill in this form and press submit" / "drive the running app" / "show me a screenshot / video" / run headless / MCP | `references/mcp-agent-control.md` |
| "Make a promo / demo video" / "record it on a Pixel" / "build a skin for this phone" / "how does it look on a foldable" / record without a window | `references/promo-videos-and-skins.md` |
| "Add an endpoint / a service / a scheduled job" / `@RestController`, `@Component`, `@Transactional`, `@Scheduled`, `@Async` / "the server side" | `references/backend.md` |
| "Inspect or exercise the running backend" / `backend_*` MCP tools / "why did this request fail" | `references/backend.md` |
| "Work offline" / "sync the data" / "queue it until there is a network" / conflicts between devices | `references/offline-sync.md` |
| "Build this feature end to end" / "the screen should save to the server" / a bug that could be client or server | `references/full-stack-loop.md` |
| Quick yes/no check: "is this `java.*` class supported", "does my `theme.css` compile" | `tools/` directory — `java tools/IsApiSupported.java <class>` / `java tools/IsCssValid.java <file>` |
| "Import this Figma/Sketch/PSD/SVG/HTML design as a screen" | `./mvnw cn1:import-design -Dcn1.design=<file> -Dcn1.design.gui=true &`, then drive it with `java tools/Sim.java --design-import call designimport_*` (see `references/mockup-comparison.md`) |
| "Score this screen against a mockup" / "Import a Figma/Sketch/XD design" | `tools/` directory — `java tools/CompareToMockup.java <render> <mockup>` / `java tools/DesignImport.java <design>` (see `references/mockup-comparison.md`) |
| "Describe this screen" / "are these elements aligned" / "lint this UI for bugs" | `tools/` — `java -cp <cp> tools/DumpForm.java <MainClass>` then `tools/DescribeForm.java` / `tools/AlignmentCheck.java` / `tools/GuiLint.java` on the model (see `references/mockup-comparison.md`) |
| "Make the UI look good" / "screenshot every screen" / "check dark mode" / "lint the UI code" | `tools/UiLint.java` on the compiled classes, then `tools/UiShots.java <MainClass> --cp "$CP"` (every screen, phone + desktop, light + dark); see *A UI that looks right from the start* |
| "Make a waitlist" / "landing page" / "pre-launch page" / "validate the idea" / "collect beta signups" / "A/B test the pitch" / "make a playable prototype" / "turn this design into a demo" | `references/launchpad.md`, `references/cloud-agent.md` |
| "Make store screenshots" / "promo images" / "feature graphic" / "write the store listing" / "keywords" / "prepare the listing" | `references/store-launch.md`, `references/aso-copy.md` |
| "Will this pass App Store / Play review" / "prepare a store submission" | `tools/` -- `java tools/StoreAudit.java --checklist submission-checklist.md`, then `references/store-review.md` |
| "Update / refresh the Codename One skill to the latest" | `tools/` — `java tools/UpdateSkills.java [--dry-run]` |
