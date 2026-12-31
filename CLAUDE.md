# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Finding existing functionality

Before writing a new class, helper, component or tool, or reporting that Codename
One lacks something, grep
`scripts/initializr/common/src/main/resources/skill/references/capabilities/`
(`grep -ri`; the files are small but numerous, never read them all) for the word
you would use and its synonyms from other stacks. It is generated
from the sources (`scripts/gen-capability-index.py`) and lists every public core
type, notable methods, every `cn1:` goal, skill tool and MCP server (BuildCloud is
`codenameone-cloud`), with Android / iOS / web /
Flutter / Swing names. When a search there misses something that exists, add the
words you tried to `scripts/capability-index/aliases.txt` and regenerate; the
`source-gates.yml` step fails if the committed index is stale.

## Build System

The project is transitioning from Ant to Maven. **Maven is the preferred build system.**

### Building from Source

**Requirements:**
- JDK 8 (required for the core framework build)
- JDK 11 through 25 (required at *runtime* for the simulator and "Run as desktop app")
- JDK 17 (required for Android port)
- Apache Maven 3.6+
- macOS with Xcode (for iOS port only)

**Quick Start:**

```bash
# Setup workspace (downloads JDKs, builds core, installs archetypes)
./scripts/setup-workspace.sh -DskipTests
source tools/env.sh

# Build everything
cd maven
mvn install -Plocal-dev-javase
```

**Build Individual Components:**

```bash
# Core modules only
cd maven
mvn install -Plocal-dev-javase -DskipTests

# Android port (requires JAVA17_HOME set)
./scripts/build-android-port.sh -DskipTests

# iOS port (macOS only)
./scripts/build-ios-port.sh -DskipTests
```

**Important Build Notes:**
- The `-Plocal-dev-javase` profile is necessary for building the javase port
- Artifacts are installed to local Maven repository at `~/.m2/repository`
- The build requires `cn1-binaries` repository (automatically cloned to `../cn1-binaries` by setup script)
- Build client is installed to `~/.codenameone/CodeNameOneBuildClient.jar`

### Testing

```bash
# Run JavaSE unit tests (Ant)
ant test-javase

# Run Maven tests
cd maven
mvn test -Plocal-dev-javase

# Run samples application
ant samples
```

## Project Architecture

### ParparVM (iOS Translation)

Located in `vm/`, ParparVM is Codename One's iOS VM that translates Java bytecode to C code:

- **`ByteCodeTranslator/`** - Translates bytecode to C
- **`JavaAPI/`** - Minimal Java runtime for iOS

**Key characteristics:**
- Translates Java bytecode → C code → native iOS binary via Xcode
- Concurrent garbage collector (non-blocking)
- Generates standard Xcode projects
- No JNI overhead - direct C code invocation
- Targets Java 5, parsing Java 8 class files directly

**Build output:** Valid Xcode project that can be opened, debugged, and profiled with native tools.

## Development Workflow

### Creating a Test Project

Use the Codename One initializr to generate a Maven project:
```bash
# Visit https://start.codenameone.com
# Or use Maven archetypes after setup-workspace.sh
```

To use locally-built version, edit the generated `pom.xml`:
```xml
<properties>
    <cn1.version>8.0-SNAPSHOT</cn1.version>
    <cn1.plugin.version>8.0-SNAPSHOT</cn1.plugin.version>
</properties>
```

### Java Version Constraints

- **Core framework**: Java 8 source/target (`maven/core`); only JDK APIs present in BOTH `vm/JavaAPI` and `Ports/CLDC11`
- **Tooling/Plugins**: Can use Java 8+
- **Tests**: Can use Java 11+
- **Android build**: Requires JDK 17 in JAVA17_HOME
- **Main JAVA_HOME (for building the framework)**: Must be JDK 8
- **Runtime JDK for simulator / desktop run**: JDK 11 through 25 is supported. The Codename One Maven plugin checks this on entry to `cn1:run` and `cn1:debug` and aborts with a friendly error when an older JDK is in use. The build-time goals (`generate-desktop-app-wrapper`, `prepare-simulator-classpath`, the `executable-jar` profile) are not gated -- they still work on JDK 8 because they only generate icons / classpath metadata.

### Before every push: `scripts/pre-push-gates.sh`

CI is the final gate, not the QA. Most failed runs on pull requests were checks
any machine can run: inline source blocks in the guide, image alt text cut short
by a comma, a Vale or LanguageTool finding, a Playground snippet that does not
compile (javadoc in `CodenameOne/src` counts), a near-miss class name, a
copyright header, a PMD finding, a build hint named in Initializr skill text,
launcher drift, an Initializr fixture rule. So before every push:

1. **Commit.** CI judges commits, and the selector and header gate here read
   `merge-base(origin/master)..HEAD`. `git fetch origin master` if it is old.
2. **`scripts/pre-push-gates.sh`**, every time, whatever the change.
3. **Add `--full`** when the branch changes Java (SpotBugs, PMD, Checkstyle, Error Prone,
   build hint catalog, cast semantics), the website (Hugo build) or guide Java
   snippets (compiled against the demos).
4. **Push only after exit status 0 and the line `Recorded ... as cleared to push`.** A run
   without a `FAILED` line can still end in `Not recorded for push`, with the reason.
   `NOT RUN` lines are not passes; name them when you report.

The script copies as little as it can. CI's own selector
(`scripts/ci/select-ci-members.py`) picks the gates, and
`scripts/ci/run-workflow-steps.py` executes the **workflow steps themselves**:
`source-gates.yml` and `check-workflows.yml` in full, and the
`developer-guide-docs.yml`, `blog-prose.yml` and `website-docs.yml` steps, the markdown
comment check of `pr.yml` and, with `--full`, `errorprone.yml` and the static analysis
of `pr.yml`. A few steps need a runner around them, or run much more (the whole test suite of
the core): of those the script calls what they call, and names the step in `stands_for`. The steps run with a
real `GITHUB_ENV`, so the step that records a Vale count feeds the step that fails on
it, as it does on the runner. Hand-run copies are how local and CI drifted: plain
`vale` exits 0 on findings CI counts, a bare `check-copyright-headers.sh` sees
only the working tree, and the guide checks without the final "Fail build on
developer guide quality issues" step judge nothing.

- **Agents cannot push without it.** A clean pass over a clean tree records
  HEAD in `<git common dir>/cn1-pre-push-gates`, and the Claude Code hook in
  `.claude/settings.json` (`scripts/ci/claude-pre-push-hook.py`) blocks a
  `git push` of any commit not recorded there, or of a Java-changing commit
  recorded without `--full`. Push in a command of its own: `git commit ... && git push`
  is blocked. Do not hand-write that file or route around the
  hook; fix what the gate reports. Humans pushing from a terminal are not
  affected, and the hook allows what it cannot parse: it guards against
  forgetting the gate, not against evading it.
- **Fix a mismatch by naming a workflow step**, never by pasting a command into
  the script. `check-workflows.yml` runs `scripts/pre-push-gates.sh
  --validate-steps`, so renaming a step the script names with `--step` fails
  that PR; update the script's list in the same change. (`source-gates.yml`
  and `check-workflows.yml` run with `--all-run-steps`: every step, whatever
  its name.) Every selector member without a local gate is printed as NOT RUN.
- Gates that compile against Codename One (the Playground snippets, the guide
  snippet compile) install the snapshots into this checkout's `maven/.m2-repo`
  (`mvn install -Plocal-dev-javase` on JDK 17, never `~/.m2`). They run it
  once, and again only when the sources they are built from are others.
- The script warns when local Vale or Hugo differs from the workflow's pin.
- CI alone runs the device and screenshot suites, the perf gates, the Xcode and
  Android builds, the guide figure comparison and the Initializr's Windows leg.

### Review findings and new dependencies

- **`scripts/list-review-findings.py <pr>`** lists the open threads of a pull request and
  the findings that exist only in a review's body, which no thread shows, fixed ones among them.
  It does not read the comments of the conversation: look at those yourself.
- **`scripts/check-dependency-advisories.py`** (`source-gates.yml`) fails when a change
  adds a version with a published advisory, one with a newer release that is 14 days old,
  or one it cannot read or look up: a stored library, an action at a branch, any lock file
  but npm's of version 2 or later. An action at a release, and a package that only npm's lock file names, is asked
  for advisories alone. An exception goes with its reason into
  `scripts/dependency-advisories-accepted.txt`, and leaves it with the dependency: a line there
  about nothing in the tree fails too. It does not see everything: a tool, an npm or pip
  package or an image that a script fetches, among others, passes without a word ("Not seen, as far as is known"
  in the script's header is the list), so look those up yourself. Never write a version from
  memory: ask the registry.
- **A script that reads source is a parser**: strings, comments, nesting, CRLF
  and an empty result each need a self-test case.

### A justified review finding ends as a gate

**Fixing a CodeRabbit finding that is right includes adding its gate, in the same pull request.**
A reviewer finding the same kind of mistake twice means that a check is missing here.

1. Name the root cause in general terms, not in terms of the class it was found in:
   "adds before it compares", not "SharedSequence.remove". `scripts/code-rules/causes.md` lists
   the causes known so far, each with its gate; add the finding to `causes.tsv` beside it.
2. Widen a rule that is close, or add one:
   - **Java**: an XPath rule in `scripts/code-rules/java.xml`, or, when it needs types or data
     flow, a PMD rule class in `scripts/code-rules/src/cn1rules`. PMD resolves types without
     compiling, so a rule covers the whole tree, samples and templates included.
   - **Error Prone** has it already? Name the check in `errorprone.checks` (`maven/pom.xml`).
   - **C, C++, Objective-C**: `scripts/check-native-code-rules.py`. Waiting and parking belong in the
     two blocking checkers below.
   - **Two copies that must agree**: `// cn1-sync: <group>` above each, then
     `scripts/check-duplicates.py --update`.
   - Wrong behaviour that has no shape in the code gets a fast table or comparison test.
3. Show that it works, twice. The fixture (`scripts/code-rules/fixtures/<rule>.java.txt`,
   `native.m.txt`) holds the code as it was before the fix, with `// BAD` at the end of each line
   that must be found. And a row in `MUTATIONS` (`scripts/code-rules/mutations.py`, or in the native
   checker) **plants the bug in a real source**: a fixture alone let four weak rules pass.
4. Fix or excuse **every** hit in the tree in that pull request. The gate always reads the
   whole tree, never a diff. A false positive is fine: it gets
   `// NOPMD <Rule> - <why it is right here>` on its line, `// cn1-rule: <Rule> - <why>` in native
   code. Read the code before you write the reason. If nearly all hits are noise, narrow the rule instead.
5. `scripts/check-code-rules.py --replay <pr>` runs the rules over the code as the reviewer saw it.
6. "One-off" is not an answer. If you find no fast gate, tell Shai the cause and what you
   tried, and leave it open in `causes.md`.

```bash
scripts/check-code-rules.py              # the whole tree: about a minute, seconds once cached
scripts/check-code-rules.py --self-test  # the fixtures
scripts/check-code-rules.py --mutate     # the planted bugs
scripts/check-code-rules.py --count      # hits by rule and directory
scripts/check-native-code-rules.py       # the same options, but for --count and --replay; seconds
scripts/check-duplicates.py              # --self-test, --mutate, --update [--reason R]; half a minute
scripts/check-errorprone-planted.py      # JDK 17, core compiled
```

**A failure of `check-duplicates.py` names the copy you did not change.** `duplicates.tsv` records
every function of 100 tokens or more that exists more than once, and how alike the copies are.
Change the other copy too, and run `--update`. Copies that part for good need
`--update --reason "<why>"`, which is kept in that file. Copies that stay alike need nothing.

### Static Analysis Gates

PR CI (`.github/workflows/pr.yml`, Java 8 leg) runs SpotBugs over
`core-unittests`, `android`, `ios`, `ByteCodeTranslator`,
`codenameone-maven-plugin`, `build-engine` (the Maven-free build logic both
build plugins share), `project-model` (the project-layout API),
`design-import` (the Design Import engine),
`android-res-compiler` and `android-compat` (the Android compatibility
runtime), `codenameone-gradle-plugin`, `javac` (the in-tree Java compiler,
`vm/JavaCompiler`), `code-model` (the code visualizer's analyzer), `db-model` (DB Studio's ORM and schema analyzer), `app-advisor` (the engine of `cn1:advisor`), `ui-model` (the engine of `cn1:ui-diff`) and `python-transpiler`, plus `python-runtime` in a step of
its own on JDK 17 (it compiles at release 17), then enforces the result in
`.github/scripts/generate-quality-report.py`. `cil-translator` and
`unity-compat` (the Unity compatibility translator and runtime) are held to the
same script with SpotBugs, PMD and Checkstyle all three, but in
`.github/workflows/unity-compat.yml`: they build only with the .NET SDK, and
the Java 8 leg must not need one. That workflow is nightly; on a pull request
it runs only when the Unity tree itself changes, so a change to the core's
`pmd.xml`, `checkstyle.xml` or the report script is judged there overnight.

- **SpotBugs is a zero-findings gate.** *Any* finding of *any* pattern in *any*
  of those projects fails the build, and a project that produces no SpotBugs
  report at all fails it too (see `QUALITY_REPORT_REQUIRED_SPOTBUGS`). There is
  no per-pattern allow-list, so a pattern nobody anticipated still fails.
- **Record intentional exceptions in the project's `spotbugs-exclude.xml`**
  (`maven/core-unittests/`, `Ports/Android/`, `Ports/iOSPort/`,
  `vm/ByteCodeTranslator/`, `maven/codenameone-maven-plugin/`,
  `maven/build-engine/`, `maven/project-model/`, `maven/design-import/`,
  `maven/android-res-compiler/`, `maven/android-compat/`,
  `maven/codenameone-gradle-plugin/`, `maven/javac/`, `maven/code-model/`, `maven/db-model/`, `maven/app-advisor/`, `maven/ui-model/`,
  `maven/python-transpiler/`, `maven/python-runtime/`,
  `maven/cil-translator/`, `maven/unity-compat/`), scoped to the
  class or method it applies to and with a comment explaining why. Keep the
  generated report at zero rather than tolerating known noise.
- **PMD is a zero-findings gate too**, in the same script: any rule fails the
  build. An intentional exception is a `//NOPMD <Rule> - <reason>` on the line.
  It once gated a fixed list of rules, and an unlisted one reached master.
- Checkstyle gates on errors in the same script.

To reproduce the SpotBugs gate locally:

```bash
source tools/env.sh   # JDK 8
export MAVEN_OPTS="-Dmaven.repo.local=$PWD/maven/.m2-repo" JAVA_HOME_17="$JAVA17_HOME"
(cd maven && mvn -B -DskipTests=true -DunitTests -Plocal-dev-javase -pl core-unittests -am verify)
python3 scripts/ci/run-workflow-steps.py .github/workflows/pr.yml --job build-test --matrix java-version=8 \
  --step "Run SpotBugs for ports, Maven plugin and backend runtime" \
  --step "Run SpotBugs for the Python runtime" --step "Run SpotBugs for ByteCodeTranslator" \
  --step "Generate quality report summary" \
  --allow-empty steps.publish-quality-previews. --allow-empty steps.upload-quality-artifacts.
```

The second command runs the steps of CI, so its list of modules is CI's. It needs `cn1-binaries`
in `maven/target` and the snapshots in `maven/.m2-repo`; `scripts/pre-push-gates.sh --full` sees to both.

And the Unity compatibility modules, which need the .NET SDK. `verify` fails on
a SpotBugs finding or a Checkstyle error by itself; **PMD only writes
`target/pmd.xml`**, so the script is what judges it:

```bash
cd maven && mvn -B -Dunity-compat -DskipTests=true -pl cil-translator,unity-compat clean verify
cd .. && QUALITY_REPORT_TARGET_DIRS=maven/cil-translator/target:maven/unity-compat/target \
  QUALITY_REPORT_REQUIRED_SPOTBUGS=cil-translator:unity-compat \
  QUALITY_REPORT_REQUIRED_PMD=cil-translator:unity-compat \
  QUALITY_REPORT_REQUIRED_CHECKSTYLE=cil-translator:unity-compat \
  python3 .github/scripts/generate-quality-report.py
scripts/check-cast-semantics.sh maven/unity-compat/target/classes
```

**Run the `core-unittests` line too, and do not skip it because the second
command "already covered" that module -- it does not.** `core-unittests` is
declared inside the `unittests` profile, so `-am` never reaches it and its
`target/spotbugsXml.xml` is left exactly as some earlier run wrote it. Reading
that file after the second command reports whatever was true last time, which is
how a real finding was declared clean locally and then failed `build-test (8)`.
Delete the report before re-running if you want to be certain you are reading
this run's answer.

Note the module analyses the **core** classes, not just its own tests: a
finding there names a `com.codename1.*` framework class, and adding a caller or
removing one can make a previously-used private method dead.

Findings land in each module's `target/spotbugsXml.xml`.

### Android removes API, and nothing used to notice

Codename One issue #5701: API 37 deleted
`android.hardware.fingerprint.FingerprintManager` and
`Context.FINGERPRINT_SERVICE`, the port named both from files every generated
application compiles, and an unmodified Hello World failed
`:app:compileDebugJavaWithJavac` in sources the developer never wrote. Every
check in the tree was green, and structurally had to be:

- The port's Maven build compiles against the **cn1-binaries `android.jar`**,
  which is old enough to still *contain* whatever a new platform removed.
- The only place port sources meet a current platform is the **generated Gradle
  project**, and `scripts/build-android-app.sh` pins its compile SDK so the
  screenshot baselines and the emulator leg stay reproducible.

Two checks close that, both in `scripts-android.yml` and both on the default
leg only -- what they compare is the platform jar, not the JDK.

```bash
source tools/env.sh
scripts/check-android-api-removals.py                 # offline, ~1 min
scripts/check-android-api-removals.py --require-all   # what CI runs
scripts/verify-android-app-compile-sdk.sh <gradle-project-dir> 37
```

`check-android-api-removals.py` compiles `Ports/Android/src` twice from the
same sources, against two platform jars, and reports the errors that appear
only against the newer one. **The comparison is what makes it work without a
perfect classpath**: the port excludes its optional packages (`ai`, `ar`,
`cipher`, `nearby`) from the module build, so their dependencies are absent and
they cannot compile here at all -- but they fail identically against both jars
and cancel out. Error lines are compared whole, line numbers included, which is
exact because both runs see byte-identical source.

The platform goes on the **boot** class path, not the class path. Through
`-cp` it supplies `android.*` and nothing else -- `java.*` keeps resolving from
the host JDK's system modules, because the class path cannot override the core
library -- so the gate was blind to Android's `java.*`. Measured with
`java.lang.ProcessHandle`, which Android has never shipped: 0 errors through
`-cp`, 1 through `-bootclasspath`. That forces `-source/-target 8`, which javac
requires before it honours `-bootclasspath` at all.

One trap it has to defend against: **a second `android.jar` on the classpath
silently defeats it.** The port's Maven compile classpath carries the
cn1-binaries stub, javac resolves the platform jar first, misses the removed
class, falls through to the stub and finds it -- so the target compile succeeds
on exactly the symbol the gate exists to catch. Any entry named `android.jar`
is therefore dropped from a supplied classpath.

`verify-android-app-compile-sdk.sh` is the end-to-end half: it re-pins the
project the primary build already produced and assembles it again, so AAPT, the
manifest merger, aar metadata and packaging go through the newer platform too.
It reuses the generated sources and the warm Gradle cache, so it costs one more
assemble rather than another build.

**Not covered: runtime.** No API 37 emulator runs anywhere -- the leg is at
`api-level: 36`, and moving it would reseed every Android screenshot baseline.
Android 17 behaviour changes are still unverified.

#### API 37 is the first release with no unsuffixed platform

`sdkmanager` offers `platforms;android-37.0`, `android-37.1` and
`android-37.2`, and nothing called `android-37`. Consequences that have each
already cost a fix:

- **Installing by the bare number is a silent no-op.** `sdkmanager
  "platforms;android-37"` exits 0 and installs nothing; the build then fails
  much later on a missing target. Ask for `android-37.0`.
- **The platform string the builder carries now has a dot in it.** It reaches
  `Integer.parseInt` in `AndroidGradleBuilder`, which threw outright on the
  legacy `android.useGradle8=false` path and made `compileSdkInt` answer 0 --
  the value every caller reads as "could not be determined", so the manifest
  fragments lost the compile SDK they check attribute values against. Reduce a
  platform name to its API level before comparing it, and note that gathering
  its digits (`"37.2"` -> 372) is worse than parsing it: 372 compares greater
  than every floor in the class and defeats all of them silently.
- **`android.suppressUnsupportedCompileSdk` wants the resolved name.** AGP
  8.13.2 builds fine at `compileSdk 37` but warns, and it asks to be suppressed
  with `37.0`, not the `37` the build requested. The property is a
  comma-separated list, so both spellings go in rather than guessing.
- **Prefer the `sdkmanager` inside the SDK root you are building against.** The
  one on `PATH` can belong to a different root (the Homebrew cask), where it
  installs the platform somewhere the build never looks. It also needs JDK 17
  or newer, so a script that has sourced `tools/env.sh` (JDK 8) must run it
  with `JAVA17_HOME`.

Removals are recorded in the platform's own
`data/api-versions.xml`, and against the **minor** they happened in, never the
bare major -- a query for `removed="37"` matches nothing, while `37.0` and
`37.1` are the real answers. The gate prints the whole set when it fails.

### Device runtime (on-device interpreter)

`scripts/cn1-device-runtime/` is Codename One Instant, the device runtime: an
app with a Java editor that also runs Codename One programs pushed from a
desktop, interpreted rather than compiled. See
`docs/developer-guide/Device-Runtime.asciidoc` (for users) and
`scripts/cn1-device-runtime/INTERNALS.asciidoc` (how it works). Verify on both platforms --
`scripts/run-device-runtime-android.sh <Program.java>` (minutes) and
`scripts/run-device-runtime-ios.sh <Program.java>` (~30 min).

- **A pushed `main` runs on the EDT**, like an app's `start()`. `callSerially`
  is legal there, `callSeriallyAndWait` is not.
- **The EDT budget is per entry into the interpreter, not per session.** Every
  framework callback is a fresh entry. Measuring from the start of the run makes
  the budget expire once and stay expired, killing every later callback -- i.e.
  every button press -- with "ran without yielding".
- **Lambdas and method references are desugared** by `InterpLambdaDesugar` when
  the bundle is written; neither target can spin a class at run time. Java 9+
  string concatenation (`StringConcatFactory`) is rewritten to `StringBuilder`
  the same way, so pushed code needs no compiler flag.
- **A linker must dispatch on the receiver's class, not the call site's owner.**
  `list.add(x)` compiles to a call naming `java.util.List`; resolving from there
  finds `AbstractList.add`, whose body throws `UnsupportedOperationException`.
  Android got this free from reflection; iOS resolves the receiver's class id
  and walks up from there.
- **`synchronized` uses the real host monitor**, so it interoperates with the
  framework and `wait`/`notify` work. A synchronized method wraps the call (on
  the peer where there is one); a synchronized block runs its region nested
  inside a real `synchronized`, and `monitorexit` returns to the enclosing
  level, which is what releases it.
- **A pushed tree's non-`.java` files become resources**, published to
  `CodenameOneImplementation` -- not `Display`, which `Resources.openLayered`
  never passes through.
- **`java.lang.Enum` has no shim and needs none** -- the interpreter answers
  name/ordinal/valueOf itself, since Java forbids naming Enum as a superclass.
- **The device dials out; the desktop listens.** A listening socket inside the
  iOS simulator is unreachable from the host. Android needs `adb reverse`, not
  `adb forward`. Both runtimes dial the same host port, so a running emulator
  app will answer a push meant for the simulator -- the iOS script force-stops
  it for exactly this reason.
- **Push from the build tool**: `mvn cn1:push` / `gradle cn1Push` sends the
  project's source tree (`cn1:push-stop` ends the run). `scripts/cn1-push.sh
  <dir> 18234` does the same for a bare tree with no project, which is what the
  probes are. The entry point is discovered -- a `main`, else a `Lifecycle` subclass, which
  is what a real app has. `scripts/devruntime-probes/` holds the battery of
  programs that found the defects worth knowing about; run it after touching
  the interpreter, the linkers or the shims.
- **The shims are generated by the app build** into
  `common/target/generated-sources/shims`, never committed. After changing
  `GenerateInterpShims`, run `scripts/generate-interp-shims.sh`: it fails if a
  shim will not compile (never prune -- that once ate `Interp_ui_Form`), if a
  load-bearing shim is missing, or if generating twice differs.
- **The generator reads the device's `java.*` from the `codenameone-java-runtime`
  jar with ASM, not by reflecting over the JDK**, and runs under `JAVA17_HOME`.
  The two disagree about which methods exist, which are `final`, which
  interfaces a class implements, and which constructors exist. Note `javap`
  resolves `java.*` from the platform even with `-cp`, so inspect the extracted
  `.class` file directly or you will be reading the JDK's copy.
- **Store submission**: listing text in `common/cn1-metadata`
  (`mvn cn1:metadata-push`), review notes and history in `store/`. Run
  `cn1:advisor` in the app before submitting (the command is in
  `store/README.md`); it must pass with the app's `store-audit-accepted.txt`, and a finding that does not apply goes there
  with its reason, not ignored.
### Build hints

A build hint is a `codename1.arg.<name>=<value>` line the builders read as
`request.getArg(name, default)`. An undeclared name is accepted, never read, and
silently does nothing, so every hint must be declared in exactly one place:

- **`CodenameOne/src/com/codename1/annotations/buildhints`** if it has an
  annotation. Hand-written, and the source of truth -- see its
  `package-info.java`.
- **`maven/build-hint-catalog`** otherwise: dynamic families, build-service-only
  hints, the long tail.

Nothing is generated into the tree. `BuildHintCodeGenerator` renders the
annotated hints into `cn1-build-hints.json` for the editors that cannot read
bytecode, and into the developer guide's table -- both during a build, neither
committed. Every module that needs the data file renders it into its own
`target/classes`: `maven/javase`, `maven/codenameone-maven-plugin` and
`scripts/settings/common`. The catalog cannot render its own, because the
generator lives in `build-hint-tools`, which depends on it.

Adding a hint to a builder means declaring it in the same change:

```bash
source tools/env.sh
scripts/gen-build-hint-annotations.sh --check  # the render still works (CI)
scripts/check-build-hint-catalog.sh            # every hint the code reads is declared
```

`scripts/build-hint-catalog-baseline.txt` is an **empty** ratchet: a new entry
means a hint went in undeclared. Do not re-run `tools/build-hint-bootstrap/`; it
seeded the catalog once and would overwrite hand edits.

### A new project's first build is a download, and it is gated

The first thing a developer does is run a project from the initializr on a
machine that has never built one. Maven resolves a plugin's **whole** class path
before its first goal, so every runtime dependency of `codenameone-maven-plugin`
and `codenameone-build-engine` is downloaded by a Hello World in the simulator.
That was 346 MB: 55 MB of ports nothing in a simulator run opens, and 157 MB of
ffmpeg for seven platforms. No test fails when it grows.

- **The ports are not dependencies of the build tools.** `codenameone-ios`,
  `-android`, `-mac`, `-windows`, `-linux` and `-parparvm` are `provided` and
  `optional` in both poms (reactor order and the test class path keep them).
  `AppBuilder.LocalBuild` names the ports each local target reads,
  `ProjectHost.getPortJar` resolves one at the build tool's own version when
  that target is built, and `Executor.getResourceAsStream` reads the class path
  first and those jars second. A builder must read a port **through the
  Executor**, never `SomeClass.class.getResourceAsStream`: that sees the class
  path alone and finds nothing in a customer build while passing every test
  here, where the ports are on the test class path.
- **A new local target, or a new port, is a row in `LocalBuild`** and in
  `LocalBuildPortsTest`, and a new port also in `PORT_ARTIFACTS` in the script
  below.
- **Ports are resolved at the plugin's own version**, by both build tools, and a
  port the *project* depends on is never used: a builder paired with an older
  port writes a project that builds and does not start. A port under the plugin
  declaration's own `<dependencies>` still wins, which is how one is pinned.
- **ffmpeg is the host's alone.** `maven/cn1-binaries/pom.xml` selects the
  natives with OS-activated profiles, which Maven evaluates on the machine that
  resolves the pom -- so that pom must never be flattened. Gradle does not
  evaluate them; `PluginInfo.hostFfmpegPlatforms` is the same table there.
- **The desktop jar is the exception, because it runs somewhere else.**
  `javase-executable-jar` resolves the other desktop platforms' natives itself
  (`missingDesktopNatives`). A project with a `javase` module packages straight
  from its class path, so its generated launch commands pass
  `-Dcn1.ffmpeg.allPlatforms=true` (Maven only), and
  `generate-desktop-app-wrapper` warns when an older project's do not. Those
  commands exist in several copies nothing regenerates: the archetype's
  scripts and IDE launchers, the Initializr's `common.zip` and per-IDE zips,
  the plugin's IntelliJ `workspace.xml`, and `cn1:buildExecutableJar`, which
  sends the property to its child build. `scripts/sync-initializr-launchers.py`
  (`starter-launchers.yml`) fails on a copy that builds the jar without it.
- **`codename1.stageOnly` resolves the target's ports** although it never runs
  the builder, so the staging tests cover resolution for every target they stage.

`scripts/check-first-build-footprint.py` (`archetype-smoke.yml`) generates a
project, builds what `run.sh` builds into an **empty** local repository with the
workspace's repository as a `file://` remote, and fails on a port, on an
`org.bytedeco` native for another platform, on a host with no ffmpeg at all, or
on the total passing `BUDGET_MB`. CI runs it on Linux only, so it first holds
the profile of *every* host in that pom to a table (`HOST_PROFILES`). It
measures a floor: the Maven wrapper's distribution and what the simulator
fetches once running are not in a local repository.

```bash
scripts/check-first-build-footprint.py --repo "$PWD/.m2-repo"
```

### The CSS compiler is headless, and has to stay that way

Compiling `css/theme.css` to `theme.res` opens no window, boots no JavaSE port
and starts no browser. `maven/css-compiler` is the engine and `maven/css-cli`
(`com.codename1.designer.css.CN1CSSCLI`) its command line; neither depends on
`codenameone-javase`. Every build forks that CLI -- the Maven and Gradle css
goals, and the simulator's live reload through `cn1.css.cli.classpath`. The
Designer is a resource editor and has no part in a build.

- **CSS with no native equivalent is painted in process** by the pure-Java
  rasterizer in `com.codename1.designer.css.raster`, into a 9-piece border or a
  stretched background image. Do not reach for AWT windows, CEF or a web view to
  render anything there.
- **Both modules' tests run with `-Djava.awt.headless=true`.** A test that needs
  a display is a regression in the compiler, not a test to exclude.
- **Native themes are built with `-no-raster -native-theme-units`**, by
  `scripts/build-native-themes.sh` and `scripts/verify-native-theme-split.sh`
  and nothing else. `-no-raster` fails the build, naming the rule, when a rule
  would need a generated image: a shipped theme must stay resolution
  independent. `-native-theme-units` is the unit conversion those themes are
  built with. Application builds pass neither.
- **Never wrap a build step in `xvfb-run` for CSS.** `archetype-smoke.yml`
  (`cn1app-staged-jar-test.sh`) and `gradle-smoke.yml` (`gradle-cn1lib-test.sh`)
  run with `DISPLAY` and `WAYLAND_DISPLAY` cleared, precisely so a compiler
  change that reaches for a display fails there. xvfb belongs only to steps
  that start the simulator, run `cn1:test`/`cn1Test` or `@CodenameOneTest`
  classes, take screenshots or drive a browser.

The one place a display is still supplied for a CSS compile is a build that
runs a **published** plugin instead of this tree's: `starter-canary.yml`, and
`scripts/website/build.sh` when it is not bootstrapping the workspace snapshots.

The runnable jar is
`maven/css-cli/target/codenameone-css-cli-<version>-jar-with-dependencies.jar`,
built by `mvn -pl css-cli -am`:

```bash
java -Djava.awt.headless=true -cp <cp> com.codename1.designer.css.CN1CSSCLI \
  -input a.css[,b.css] -output theme.res [-merge file] [-l l10n-dir] [-watch]
```

Exit status is 0, 1 for a stylesheet that failed to compile, 2 for a bad
command line.

### Never rely on ClassCastException

**ParparVM's `CHECKCAST` is unchecked.** `BC_CHECKCAST` expands to nothing and the
optimizer drops the instruction, so a failed cast does *not* throw on iOS -- the
wrong object is handed to the next instruction and the target type's fields get
read out of it. That is a native crash no Java `catch` can see (issue #5531).

Never write a cast whose failure you expect to handle:

```java
// WRONG -- the handler never runs on iOS
try { return Double.parseDouble((String) o); } catch (Exception e) { return def; }

// RIGHT -- works on every platform
if (o instanceof Number) { return ((Number) o).doubleValue(); }
```

`scripts/check-cast-semantics.sh` enforces this in PR CI (Java 8 leg). It reports
a `CHECKCAST` inside a `try` whose handler catches `ClassCastException` or a
supertype, and holds the result against `scripts/cast-semantics-baseline.txt` --
a ratchet of pre-existing debt, not an allow-list. **New code must not add
entries**; delete one when you fix the method. An `instanceof`-guarded cast is
recognized and never reported. Note the rule is about the *cast*: a
`catch (ClassCastException)` with no cast under it is fine, because an
*explicitly thrown* ClassCastException propagates normally.

The scope is what a translation actually sees -- `maven/core`, `maven/ios`,
`vm/JavaAPI` and `maven/android-compat`, whose runtime an application with
Android sources ships relocated inside its own classes, and
`maven/swing-compat` and `maven/javafx-compat`, which are relocated into an
application with desktop sources the same way. `maven/python-runtime` is in
scope too: an application with Python sources ships it. **The Android port is not covered**, and adding it back would be a
mistake: ART implements `CHECKCAST` to spec, so a `catch (Throwable)` around a
`(NotificationManager) getSystemService(...)` there is live, correct code, and
`Ports/Android` is never translated. That is the same reason `Ports/CLDC11` is
out of scope.

Run it locally (needs core/ios/JavaAPI built; unbuilt modules are skipped with a
note):

```bash
source tools/env.sh
scripts/check-cast-semantics.sh
scripts/check-cast-semantics.sh --write-baseline   # after fixing a method
```

### Never copy a core class into `vm/backend`

The backend runtime (`vm/backend`, published by `maven/backend`) needs some core
classes verbatim -- the ORM (`impl/orm`, `orm/session`), the entity annotations. They
live **only** in `CodenameOne/src`, marked `@com.codename1.impl.SharedWithBackend` on
a line of their own above the type declaration, and every backend build compiles them
from there:

- `vm/backend/shared-sources.sh` lists them for the shell builds (`build.sh`,
  `run-javase.sh`, `ws-conformance.sh`, `scripts/check-native-signatures.sh`).
- `maven/backend/pom.xml` copies them into `target/generated-sources/backend-shared`
  with the same line match, for the compiled jar and the `parparvm-sources` jar.

Both **fail the build** if any `vm/backend` source has the same package and class name
as a core source. Behaviour that really differs on the server gets its own class name
behind an interface the shared code declares -- `BackendSqlAccess` implementing the
shared `SqlAccess` is the pattern -- never a second copy. A marked class may only depend
on the JDK subset the backend compiles against and on other marked classes, and
`package-info.java` cannot be marked (javac would emit a `package-info.class`).
A class marked outside the current packages also needs its path added to
the `linux-build-run` entry's `paths` in `.github/ci/ci-members.json`, which cannot read the marker.

### Two API references: client and backend

The website publishes the framework and the backend runtime as two separate API
references, both rendered by `maven/javadoc-hugo-doclet` through the same
templates:

- **Client API** at `/javadoc/` (and `javadocs.zip`): `CodenameOne/src` plus the
  CLDC `java.*` classes. Every existing link points here; its URLs never move.
- **Backend API** at `/backend/javadoc/` (and `backend-javadocs.zip`):
  `vm/backend/src`, the production `vm/backend/impl/parparvm` classes (not the
  `impl/javase` twins, whose comments describe how they differ from production),
  the core classes marked `@SharedWithBackend`, and the CLDC `java.*` classes.

The `java.*` classes are shared whole rather than annotated (they compile
without the `com.codename1` packages): the backend's class library,
`vm/JavaAPI`, provides every public class and member of `Ports/CLDC11/src`, and
the doclet's `--shared-sources` marks every type read from that tree. Keep that
superset true -- a CLDC API that JavaAPI lacks would be documented as working on
a server where it does not.

A shared class is documented in **both**, badged "Client and backend" on each, and
its backend page declares the client page canonical. Every other page carries a
Client/Backend banner and switch, and its `<title>` and meta description name
the reference, because a reader arriving from a search engine sees nothing else.
The doclet takes `--audience`, `--url-root` and `--counterpart-root`; the site
search merges both indexes and labels every hit.

The backend is held to the client's gates:

- `///` markdown comments only, no `package.html`
  (`validate-java25-markdown-docs.sh` covers `vm/backend/src` and `impl/`);
  `package-info.java` per package; no since markers.
- SpotBugs (zero findings, `maven/backend/spotbugs-exclude.xml`), PMD (zero findings) and Checkstyle (zero errors) run in `maven/backend`'s `verify`,
  using the core's own `pmd.xml` and `checkstyle.xml`. Only two of the three
  fail a local build: SpotBugs, and Checkstyle through its `check` execution
  (`checkstyle-zero-errors`). **PMD writes `maven/backend/target/pmd.xml` and
  judges nothing** -- the zero-findings gate lives in
  `.github/scripts/generate-quality-report.py`, which PR CI runs afterwards. A
  green `mvn verify` therefore says nothing about PMD: read the report. Both
  reports once sat at seven and fifteen findings behind green local builds.
- Error Prone's `BanClassForName`, because ParparVM translates the backend too.
- `maven/backend` compiles only the `impl/javase` twins, so the production
  `impl/parparvm` tree gets its own analysis-only module, `maven/backend-parparvm`
  (profile `-DbackendAnalysis`, never published), which compiles it against the
  JDK for PMD and Error Prone. Checkstyle reads sources and covers it directly.
- `build_javadocs.sh` runs BOTH references with `-Xdoclint:all,-missing -Werror`
  and no `|| true`: an unresolved `[Reference]`, a stray `@Word` at the start of a
  comment line, a `@param` naming no parameter, or a duplicated tag fails the
  build. An unresolved reference matters beyond style: the website's doclet
  renders it as plain text without a word, so it is a link that silently
  vanished. JBox2D's `@warning` is registered with `-tag`, not rewritten.

`DM_CONVERT_CASE` is deliberately not excluded for the backend, as it is for the
core: a server folds protocol tokens, and the next section is why that matters.

#### A package shared only in part: `vm/backend/package-docs`

A core package of which the backend takes only SOME classes cannot be described
by the core's `package-info.java`. That file links every class of the package,
and the ones a server does not have are references the backend run cannot
resolve: doclint fails on them, and the website's doclet would print each as
plain text where a link was meant. `com.codename1.security` is the case that
exists -- the server shares the digests and the one-time passwords, not the
client's ciphers and key storage.

`vm/backend/package-docs/<package path>/package-info.java` is the server's own
description of such a package. `build_javadocs.sh` copies that tree into the
backend staging directory *before* it copies the shared classes, and the loop
that follows takes a core `package-info.java` only for a package that has none
yet, so the server's one stays. The website build renders the same staging
directory, so it needs nothing of its own.

- It cannot live in `vm/backend/src`: `shared-sources.sh` and
  `maven/backend/pom.xml` fail the build on any file there with the same package
  and name as a core source, and a `package-info.java` cannot be marked
  `@SharedWithBackend` either.
- It is documentation only. No build compiles it, so nothing but the javadoc
  run tells you it is wrong: after touching one, run the backend half of
  `build_javadocs.sh` under a JDK 25 `javadoc`.
- A package the backend shares WHOLE needs no entry -- the core's description is
  true of it and is taken as it is.
- The directory is in the `paths` of `javadocs.yml` and `website-docs.yml`; a
  new tree beside it would need adding there.

`com.codename1.impl.*` is on the source path of that run but not among the
documented sources, so doclint never reads its comments: a broken reference in
an internal class passes the gate. Write those references fully qualified.

### The developer guide has one edition per language

`docs/developer-guide/languages.json` lists the guide's languages (Java, the
source, and Python today). Every renderer and checker reads it; none names a
language. `scripts/developer-guide/guide_languages.rb` is the asciidoctor
extension and `scripts/developer-guide/render-guide.sh <id> <tool> ...` the way
to render one edition.

- **Never write `ifdef`/`ifndef` for a language.** A chapter is chosen by its
  include, `include::Backend.asciidoc[leveloffset=+1,only=jvm]`; prose by an
  open block, `[only=python]` then `--` ... `--` (it may hold section titles).
  `only=` takes language ids and **traits** -- `jvm` is the Maven, Gradle and
  backend material -- so a Kotlin edition is one registry entry with
  `traits: ["jvm"]`, not an edit to every chapter. Several go in quotes:
  `only="jvm,python"`.
- **Snippets are twins, not conditionals.** A source snippet's tag has a twin
  at the language's `snippets.dir`; with none, the Java renders titled "Java".
  `snippet-twin-coverage.py --language <id>` reports gaps, and the language's
  `snippets.check` script proves every twin builds.
- Filtering happens before parsing, so a section an edition drops never takes
  an id and each edition's anchors are what it would have alone. A
  cross-reference to a dropped section renders as its title and the edition
  that has it.

### No `@author`, `@version` or `@since` in documentation

All three are banned, each by its own gate. `@since` (and "#### Since" sections)
guessed at versions, which is worse than none -- `scripts/check-since-tags.sh`.
`@author` and `@version` say nothing about the API, and a block tag's body runs to
the next tag or the end of the comment: text written after one was swallowed into
it, and since the doclet drops `@author`, 90 published comments had silently lost
a "See also" or "Deprecated" section. `scripts/check-author-tags.py` rejects them
in every tracked `.java` file (`source-gates.yml`), in `///`
and `/** */` comments. A plain `/* */` comment is left alone: vendored license
headers (MiG Layout's BSD notice) carry an `@author` that is part of the notice.

Removing them touched ~1,200 old files, which pulled them into the diff-scoped
copyright-header gate: Codename One's own files got the standard header, and
genuine third-party files (JBox2D, Apache/Harmony, jtar, Itiner.pl, the Maven
JDom fork, contributor-named notices) are listed by exact path in
`scripts/copyright-header-exclusions.txt` with their provenance.

### Never case-fold a protocol token with `toLowerCase()`

`String.toLowerCase()` and `toUpperCase()` are **locale sensitive**, and Codename
One has no `java.util.Locale` to ask for the root locale instead -- the overload
that takes one does not exist in `vm/JavaAPI` or `Ports/CLDC11`. On a device set to
Turkish or Azerbaijani, the `I` of `"IMAGE/PNG".toLowerCase()` folds to a dotless
i, so the result is not equal to `image/png` and every comparison against a
constant fails. Nothing throws; the feature is simply inert for those users.

Anything that is ASCII by specification -- a MIME type, a URI scheme, a file
extension, an HTTP header name, a hex digit -- must therefore be folded by hand or
compared without folding at all:

- **Comparing two strings?** `equalsIgnoreCase`, or `regionMatches(true, ...)` for
  a prefix. Both compare character by character and are locale independent, and
  neither allocates.
- **Storing or keying a canonical form?** A private ASCII fold. There are several
  in the tree already -- `ClipboardContent.asciiLower`,
  `AndroidImplementation.asciiLower`, `WebSocketImpl.asciiLower`,
  `DefaultCalendarHttpTransport.asciiLowerCase` -- all the same six lines. Copy one
  rather than widening a class's API to share it.

There is no gate for this yet, and the tree still has ~160 unswept
`toLowerCase()`/`toUpperCase()` calls across the ports (cookie parsing, crypto
transformation names, font matching, `url.toLowerCase().startsWith("http")`).
Sweeping them is worth doing on its own; do not fold it into an unrelated change.

### Never write a control character into source

A raw control byte -- NUL, US, SOH, DEL -- typed straight into a file instead of
as an escape is invisible in an editor and makes the file *binary* to the tools
around it. `grep` then prints nothing at all for that file: not an error, not
"binary file matches", just success with no output, so a search reads as "the
symbol is not there". `git diff` degrades to "Binary files differ" and
`javac -encoding ascii` refuses the file outright.

The byte is never required. Every language here has an escape that compiles to
the identical value, so `scripts/check-control-characters.py` is absolute:
**no baseline and no exclusions**, and a finding is always fixed by writing the
escape (`'\0'`, `"\u001f"`, `\x1f`). TAB, LF and CR are the only control
characters allowed. It covers every tracked text file -- source, scripts,
config and docs -- because this tree had corrupted files in several of them.

It runs in its own workflow (`.github/workflows/source-gates.yml`, one job with the other cheap tree-wide script gates)
rather than inside `pr.yml`, whose `paths` filter excludes `scripts/**` and
`docs/**` and would let a PR touching only those skip the check.

```bash
scripts/check-control-characters.py            # every tracked text file
scripts/check-control-characters.py PATH ...   # just these
```

Note the related Java trap the gate cannot see, because it is a compile error:
`\u` followed by anything that is not four hex digits is illegal *anywhere* in a
Java file, comments included -- javac processes unicode escapes before it parses
comments. Write "backslash-u" in prose, or double the backslash.

### Working with Native Code

Platform-specific native code locations:
- **iOS**: `Ports/iOSPort/nativeSources/` (Objective-C)
- **Android**: Within Android port module (Java/Kotlin)
- **JavaSE**: Within JavaSE port (Java)

#### Prebuilt Android `.so` files must be 16 KB page aligned

Google Play requires every **64-bit** shared library in an upload to be linked
for 16 KB memory pages -- API 35+ uploads since 2025-11-01, Wear OS uploads
containing native code from 2026-09-15. Each `PT_LOAD` segment needs `p_align`
of `0x4000` or more (<https://developer.android.com/guide/practices/page-sizes>).

Alignment is settled at **link** time. AGP aligns the ZIP entries and bundletool
reports the outcome, but nothing downstream can move a segment inside a prebuilt
`.so`, so a Codename One artifact that gets it wrong ships a broken app the
developer cannot fix from their own sources. And it is silent: the app builds
and runs on every 4 KB device, and only Play review or a real 16 KB device says
otherwise.

Build any Android native artifact with **NDK r28 or newer**. r28 is the first
release that links this way by default, and the first whose prebuilt
`libc++_shared.so` and `libomp.so` are aligned -- those are copied out of the
NDK, so `-Wl,-z,max-page-size=16384` cannot fix them on r26/r27.

Separately, the NDK's own floor has been API 21 since r26, so any AAR built
here needs `minSdk 21` and an entry in `PlatformFeatureCatalog` with
`.androidMinimumSdk(21)` to lift the application's default floor of 19 past the
manifest merger. A lower `minSdk` in the library is a claim the `.so` files do
not honour -- check `.note.android.ident`, which records the API level the
slice was really compiled against.

`scripts/check-16k-page-alignment.py` gates this over every tracked archive and
loose `.so` in the tree, as a step of
`.github/workflows/source-gates.yml` rather than inside `pr.yml`,
whose `paths` filter would let a PR that only adds a native artifact skip it.
Containers and libraries are found by magic bytes, not by extension, so a
`.cn1lib` or any future container is covered.

The rule reaches only 64-bit libraries under Android packaging. 32-bit slices
are exempt because 16 KB pages are a 64-bit feature, and a desktop `.so` --
which a cn1lib can ship through `nativelinux`/`nativese` -- is correct at
0x1000. Integrity is not scoped that way: a `.so` that is not an ELF, or is
truncated, fails wherever it sits.

```bash
scripts/check-16k-page-alignment.py            # every tracked artifact
scripts/check-16k-page-alignment.py --verbose  # list everything scanned
```

**That gate reads tracked files only, and most of an app's natives are not
tracked.** The builder writes Maven coordinates into the generated
`build.gradle` -- `PlatformFeatureCatalog` entries and the play-services
defaults -- and Gradle downloads them on the build machine. CameraX 1.3.4
reached every `CodeScanner` app that way, 4 KB aligned, and Play refused the
upload with every check green. `scripts/check-android-dependency-alignment.py`
(`check-android-dependency-alignment.yml`) resolves that whole list with Gradle,
**each catalog entry in its own configuration** -- pooled, Gradle's
highest-version-wins upgrades an old pin to another entry's newer one and the
old one reads clean -- and runs the same ELF check. It needs the network;
`AndroidSixteenKbPageFloorTest` in build-engine is the offline half, a table of
measured first-aligned versions. A new native dependency in the catalog needs
both: run the script, then add the floor. The cloud builder (BuildDaemon) keeps
its own catalog and runs the same script over its own list.

```bash
cd maven && mvn -pl build-engine test-compile dependency:build-classpath -Dmdep.outputFile=/tmp/cp
java -cp build-engine/target/classes:build-engine/target/test-classes:$(cat /tmp/cp) \
  com.codename1.builders.AndroidDependencyCoordinates /tmp/coords.txt
cd .. && JAVA_HOME=<jdk17> scripts/check-android-dependency-alignment.py --coordinates /tmp/coords.txt
```

#### ParparVM native names are checked, and getting one wrong is silent

ParparVM encodes the **whole Java signature in the C function name**. For
`boolean isBiometricsSupported()` on `com.codename1.impl.ios.IOSNative`:

```c
JAVA_BOOLEAN com_codename1_impl_ios_IOSNative_isBiometricsSupported___R_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject)
```

Three rules, all easy to get wrong by hand:

- `__` opens the argument list and **every argument adds its own leading `_`**, so
  a no-arg method ends in `__` and a one-int method ends in `___int` -- three
  underscores.
- A non-void return appends **`_R` plus that same per-type `_`**: `_R_boolean`,
  `_R_java_lang_String`. Omitting it still compiles.
- Array dimensions collapse to one token: `byte[][]` is `byte_2ARRAY`, never
  `byte_1ARRAY_1ARRAY`.
- Instance methods take `JAVA_OBJECT` after the thread state; static ones do not.

**Neither the compiler nor the linker catches a mistake here.** A misspelled name
is just a different function, so it compiles and links; the correctly named symbol
is then absent, and since a native method is kept alive *by* its symbol appearing
in the native sources (`BytecodeMethod.isMethodUsedByNative`), the dead-code pass
reads that absence as "unused" and drops the Java method. The build is green and
the feature is inert on the device. A right name with a wrong *prototype* is worse:
C links on the name alone, so it runs and reads its arguments out of the wrong
registers.

`NativeSignatureVerifier` gates this, in two places -- **both of them ours, neither
of them on by default in a customer build**:

- **A translation** (iOS, native Windows, native Linux) verifies the generated
  project -- app, cn1libs and the native-interface glue the builders inject -- and
  fails before emitting any C. This is **opt-in**: it does nothing unless
  `CN1_NATIVE_VERIFY` or `-Dparparvm.nativeVerify` says `strict` or `warn`. Making
  the old soft failure hard would change the outcome of app builds that succeed
  today, so our CI opts in (`CN1_NATIVE_VERIFY: strict` at workflow level in
  `pr.yml` and `linux-build-run.yml`, inherited by
  every forked translation) and nobody else has to. The `nativeVerify` build hint
  turns it on for a single build. With the check on, the per-symbol opt-out for a
  native that lives in a prebuilt `.a`/`.framework` is
  `cn1-native-verify-ignore.txt` beside the native sources.
- **PR CI** runs the same verifier offline over our own ports, which needs no
  device build. This half is a CI tool rather than part of any build, so it is
  always strict:

```bash
source tools/env.sh
scripts/check-native-signatures.sh          # skips ports that are not built
scripts/check-native-signatures.sh --require-all   # what CI runs
```

Findings come in three kinds. `MISSING` and `SIGNATURE` fail the build. `ORPHAN`
-- a C function whose name is a near miss for one of ours and that nothing else
calls -- is a warning: it is dead code, not a broken build. Note the offline gate
reads `target/classes`, so **a stale port build reports natives that no longer
exist**; rebuild the module before believing a finding.

#### A native that blocks must park its thread for the collector

ParparVM's collector is stop-the-world for Java threads: it waits for every
thread marked active to reach a safepoint, and the translator adds nothing
around a native call. A native that blocks -- `dispatch_sync` to the main
queue, a semaphore or condition wait, a sleep, a lock -- holds every
collection until it returns; iOS CI measured 10-220 s per cycle, once an
hour, and a main thread that waits on the collector makes it a deadlock.

Bracket the wait with `CN1_YIELD_THREAD` ... `CN1_RESUME_THREAD` (the `_TS`
forms take `threadStateData`) in the same function, and keep Java state out of
the region, block literals written there included: no `threadStateData`, no
`CN1_THREAD_STATE_PASS*`, no allocation, string or monitor helper, no
generated Java call. Where the call cannot block a Java thread (main thread
only, a thread that never ran Java, a lock whose every holder never waits),
say so on the line: `// cn1-blocking: <reason>`.

The plain pair is not nesting-aware: a helper that yields, called from inside
a region, yields twice. A helper reachable both from a parked caller and from
the main queue uses `CN1_YIELD_THREAD_IF_ATTACHED(v)` /
`CN1_RESUME_THREAD_IF_ATTACHED(v)`, which park only an attached, active thread
and resume only what they parked. The gate also follows macros that touch Java
state, keeps a yield inside a block or lambda to that block, fails a resume in
a branch that does not leave, fails a call to a function that parks with the
plain pair from inside a region, and fails a lock whose critical section does
blocking I/O (`send`, `SSL_read`, `fwrite`, `writeToFile:` ...) outside a
region -- no reason excuses that; park the acquirers or move the I/O out.
A "holders never wait" reason is checked as well: every holder of that lock
expression in the same port, followed through the calls the gate can resolve,
must not wait, do blocking I/O, enter Java or take an unverified lock. A reason
saying the holder does block ("parked above; the holder blocks in send") is not
that claim, and "a non-blocking descriptor" excuses socket and TLS calls only
in a file that sets `O_NONBLOCK` or `FIONBIO`.

`scripts/check-native-blocking-calls.py` (`source-gates.yml`) enforces it over
the port natives, `vm/backend/native` and the runtime's native entry points.
No baseline and no exclusions; the helper list is read from the headers.

```bash
scripts/check-native-blocking-calls.py --self-test
scripts/check-native-blocking-calls.py            # every tracked native
scripts/check-native-blocking-calls.py PATH ...   # just these
```

That gate reads one function at a time and trusts a reason such as "holders
never wait", a claim about other functions. `scripts/check-ios-native-blocking-ir.py`
checks the claims: it compiles every iOS port native **and the VM runtime**
(`cn1_globals.m`, `nativeMethods.m`, ...) to LLVM IR with the generated
project's settings and walks every Java native entry interprocedurally. It
fails on (A) a wait while the thread is active, (B) a lock taken while active
whose holder anywhere waits, takes another lock or enters Java, (C) Java --
allocation included -- entered under a native lock, and (D) UIKit/AppKit
called from a Java thread instead of through the main queue, and (E) the Java
heap touched while parked -- a call into Java, an allocation or a `struct obj__*`
field between a yield and the resume (convert arguments before the yield, make
results after the resume). Code under an
`[NSThread isMainThread]` or `dispatch_get_specific(&cn1MainQueueSpecificKey)`
guard is main-only and skipped. Reviewed exceptions live in its `EXEMPT` table,
keyed by rule, function AND the primitive, lock or callee (a new wait in an
exempt function is reported), and the pre-existing UIKit debt in `UI_BASELINE`,
a ratchet; a stale row fails. A park is only a release store of 0 into
`threadActive`, whose field index is read off `cn1GcTryResumeActive`.

It fails closed. A callee with no body in the IR that is in neither
`BLOCKING_FUNCS` nor `KNOWN_EXTERNALS` (nor a narrow prefix) is an *unknown
external*, and one reached while active fails the run: classify it as blocking
or not, with the reason, after reading whether it can wait. File and socket
I/O, DNS, `sqlite3_step` and friends count as blocking. A real run also fails
below parse floors (entries, yields, resumes, locks, sends), so a broken regex
cannot pass as a clean port. Objective-C sends to the SDK fail closed too, by
selector name: a wait when `SDK_BLOCKING_SELECTORS`/`SDK_BLOCKING_FAMILIES` names
it, not one when `SDK_NONBLOCKING_SELECTORS` does, and the ~870 left unclassified
when this was made fail closed are a ratchet
(`scripts/native-blocking-ir-fixtures/sdk-selector-baseline.txt`): a selector in
none of them, or a baseline row no longer sent, fails the run. Indirect calls reached while active are a ratchet,
`BLIND_BASELINE`, counted per function so a second site in a reviewed one fails too,
and an `EXEMPT` row on a helper is bound to the callers reviewed
with it (`EXEMPT_CALLERS`): a new site or caller fails until reviewed.
It needs the iOS SDK and a generated project, so it runs in `scripts-ios.yml`
right after the project is built; its `--self-test` (committed IR fixtures, no
compiler, stamped with the hash of `fixtures.m` so an un-regenerated edit fails)
runs in `source-gates.yml`.

```bash
scripts/check-ios-native-blocking-ir.py --self-test
scripts/check-ios-native-blocking-ir.py --project-dir <...-ios-source/...-src>
```

#### A JavaScript port `@JSBody` runs in a worker

The translated application runs in a Web Worker, and an inline `@JSBody` script
runs there as written: there is no `document`, `jQuery` or `AudioContext`, the
page's own functions are absent, and a DOM object passed in is a token with none
of its methods. It compiles and fails only in a browser, where a `try/catch`
hides it: `el.play()` logged a TypeError and media was silent (issue 6509).

Call a member of the Java JSO interface, which the bridge forwards to the page,
or bind the native in `port.js` to a `hostBridge.register` handler in
`browser_bridge.js`. An event for the page's listeners is made there too
(`HTML5Implementation.createCustomEvent`).

`scripts/check-js-worker-natives.py` (`source-gates.yml`) fails on a script that
uses a global no worker has or a member of a parameter not known to live in the
worker. A script that is right anyway says why on the line above:
`// worker-safe: <reason>`. `scripts/js-worker-natives-baseline.txt` is a ratchet
of the scripts that predate the gate; **new code must not add rows**, and a row is
deleted when its script is fixed. It reads `@JSBody` only: behaviour is covered by
the `media` group of `scripts/test-javascript-composited-rendering.mjs`.

#### The right name is not enough in C++

A native defined in a `.cpp` or `.mm` file gets its name **mangled** unless it is
declared `extern "C"`. The file compiles, the symbol it exports is not the one the
generated code calls, and the link fails on the device in a file nobody touched --
naming a symbol that is visibly right there in the source.

`NativeSignatureVerifier` cannot see it. It checks that a native's *name* matches
its Java method, and a mangled function has the right name too; linkage is not part
of a name. #5845 shipped exactly this in `cn1_windows_window.cpp` and only a real
Windows build caught it.

`scripts/check-native-cpp-linkage.py` closes that, over every tracked `.cpp`, `.cc`,
`.cxx` and `.mm`. It needs no compiler and no build output. Like the control-character
gate it has **no baseline and no exclusions**: a native without C linkage is never
intentional, and the fix is always one line. The script is re-included in `pr.yml`'s
`paths` (both triggers) so a change that weakens the gate cannot merge unexercised.

```bash
scripts/check-native-cpp-linkage.py            # every tracked C++ translation unit
scripts/check-native-cpp-linkage.py PATH ...   # just these
```

Note what it deliberately does not report: a port-internal C++ helper, whose mangling
is correct, and a prototype, which needs no linkage of its own -- only a *definition*
whose symbol the generated code will call.

#### A framework an app gets by accident is a framework it can lose

The iOS port referenced the `UTType` class while `ByteCodeTranslator` linked
`UniformTypeIdentifiers.framework` only on the macOS branch -- and *every* iOS CI
job stayed green for five days while *every* customer archive failed with
`Undefined symbols: "_OBJC_CLASS_$_UTType"`.

Nothing declared the framework in either case. The sample application CI builds
simply supplies it by accident, three different ways, none of which a plain
application has:

- **A Swift autolink hint.** `import SwiftUI` makes swiftc stamp
  `-framework UniformTypeIdentifiers` into the object as an `LC_LINKER_OPTION`,
  and the linker honours it. The sample has Swift in its app target (App Intents,
  Live Activity surfaces); an ordinary Codename One app has none.
- **`CLANG_ENABLE_MODULES`.** `IPhoneBuilder` turns it on for the Metal build,
  for pods, the watch and the VPN extension. With modules on, a plain
  `#import <Framework/Header.h>` autolinks too -- so the *same source* links on
  the Metal build and fails on the GL one.
- **CocoaPods.** A pod's own dependencies are on the link line either way.

So the rule is: **a framework the port's natives reference must be declared in
`ByteCodeTranslator.includeFrameworks`**, never left to an autolink hint. Weakly
(`optionalFrameworks`, which emits `ATTRIBUTES = (Weak, )`) when the API is newer
than the lowest `ios.deployment_target`, so a device without the framework still
launches -- the uses are `@available` fenced. Classify it in `WatchNativeBuilder`
in the same change, the way the watch partition test asks.

`scripts/check-ios-framework-links.py` gates this. It runs over the project
`build-ios-app.sh` already generated, so it costs seconds, and it answers one
question: *every symbol our natives reference that an SDK framework defines -- is
it defined by a framework this project declares?* It compiles the port's natives
with the project's own settings (prefix header, defines, per-file `-fobjc-arc`,
modules where the project asks) and then resolves the undefined symbols against
the declared set alone. **Autolink cannot hide anything from it**: a hint is a
load command, not a definition, so `nm` still reports the symbol undefined, and
the probe it links to confirm a finding carries no hints at all.

Two properties worth keeping if you touch it. A native that fails to compile is
**fatal**, not skipped -- a partial set reporting success is the exact failure
this replaces. And the SDK symbol index self-tests (a symbol floor, plus two
known symbols that must resolve to `Foundation` and `UIKit`), because a text
index that silently parses to nothing reports every project clean.

```bash
scripts/check-ios-framework-links.py <generated-ios-source-dir>
scripts/check-ios-framework-links.py <dir> --sdk iphonesimulator --verbose
```

Scope is the **iOS application target and our own port natives**. Translated C
only calls into natives, and a cn1lib's natives are its author's to declare. The
watch, tv and macOS slices are not covered yet.


#### A private symbol links, ships, and is rejected at upload

App Store Connect refuses an upload that imports any SDK symbol no public header
declares (`Validation failed (409) The app references non-public symbols`). The
toolchain cannot see it: the SDK's `.tbd` stubs export those names, so they compile
and link like any other, and every simulator and device build is green. Customer
uploads were rejected for CommonCrypto's `CCCryptorGCM*` SPI this way, and the same
gate then found `sqlite3_key`/`sqlite3_rekey` imported from Apple's libsqlite3.

`scripts/check-ios-private-api.py` asks one question of every C and Objective-C
import: is the name spelled in a public SDK header (comments stripped)?

- **Source mode** (`scripts-ios.yml`) compiles every port native with **every**
  feature gate on, plus a pass per optional engine the translator can omit
  (`ENGINE_VARIANTS`). The GCM calls sat behind a gate the sample never enables;
  a sweep of what one sample builds would miss them again.
- **Binary mode** (`ios-packaging.yml`) reads the unsigned Release device app and
  every bundle nested in it, so cn1libs, pods and Swift targets are covered.
- **tvOS** (`scripts-ios.yml`, TV job): the same sweep with `--sdk appletvos` and
  `--sdk appletvsimulator`, every gate on. A TV slice compiles the port with the
  switches the iOS app turned on, so a gate tvOS cannot compile is a TV build that
  fails -- turn such a feature off for `TARGET_OS_TV` (the natives are defined
  outside their gates) or guard the unavailable call. The device SDK differs from
  the simulator's (no LocalAuthentication) and no UI job builds it.

Compiler- and toolchain-emitted names go in `COMPILER_EMITTED`, exact names only.
Swift and C++ mangled names are out of scope.

The GCM calls were switched on by a builder bug: `String.replace("//#define
CN1_INCLUDE_CRYPTO", ...)` also matched `CN1_INCLUDE_CRYPTO_GCM`. Switch a define
with `Executor.replaceMarker` (or `replaceInFile`), which matches the whole name;
`scripts/check-builder-define-toggles.py` fails on a raw `.replace` of a `#define`.

```bash
scripts/check-ios-private-api.py --project-dir <generated ...-ios-source/...-src>
scripts/check-ios-private-api.py --binary <Release-iphoneos/App.app>
scripts/check-ios-private-api.py --sdk appletvos --project-dir <...-src>
scripts/check-builder-define-toggles.py
```

#### The port has no ARC, and a `__block` store can be a use-after-free

Every Apple target builds the port with `CLANG_ENABLE_OBJC_ARC = NO`; only a
native that says "requires ARC" gets a per-file `-fobjc-arc`. Without ARC a
`__block` object variable retains nothing, so an autoreleased value a block
stores into one (a completion handler, a main-queue block ending in
`POOL_END()`) is freed before the waiting thread reads it. ParparVM turns the
crash into a NullPointerException with no message. `CN1OidcBrowser.m` shipped
exactly this, and `CN1SmartHome.m` did the reverse: an autoreleased key stored
outside a block and read in a later completion.

It passed QA because `identity-stack.yml` linted those files with
`-fobjc-arc`, the one model under which the code is correct.

`scripts/check-ios-mrc-block-writes.py` (`source-gates.yml`) gates both shapes:
store an owned value (`copy`, `retain`, `alloc`) and release it in the reader,
or explain on the line with `// mrr: <reason>`. It also fails any script or
workflow that compiles with `-fobjc-arc` across the board: tests, lints and
benches build with `-fno-objc-arc`, like the app. Choosing the flag per file
from the "requires ARC" marker is allowed.

### Android compatibility: classic Android apps as Codename One apps

An Android Studio module's `src/main` dropped into `common/src/main/android`
(or imported with `cn1:import-android-project`) builds unmodified:

- **`maven/android-res-compiler`** compiles the manifest and `res/` at build
  time into `R`, a binary resource table (`cn1_android_res.bin`) and a generated
  `com.codename1.generated.android.AndroidAppImpl` that `new`s every activity and
  view class. Nothing on device parses XML or uses reflection.
- **`maven/android-compat`** is the `android.*` API written over Codename One
  (views are peers, layouts run Android's measure/layout). Apps compile against
  it under the real names; its own framework resources live in
  `src/main/framework-res`.
- **The remap step** (goal `remap-compat`; `remap-android` is the same goal
  under its old name, kept so existing poms need no edit) relocates `android/`,
  `androidx/` and `com/google/android/material/` to
  `com/codename1/androidcompat/...`, copies the relocated runtime into the app's
  classes, and generates the `android:onClick`, fragment-factory and WebView
  JS-bridge dispatchers from the compiled classes. The JDK API keeps its
  names: the device's class library (`vm/JavaAPI`, mirrored by
  `Ports/CLDC11`) carries it, and JavaSE and Android run the real JDK. Only
  `Relocation.JDK_SHIMS` moves anything of `java.*` -- `java.util.regex` to
  `com.codename1.util.regex`, `ProcessBuilder`/`Process` to
  `com.codename1.io` -- and every layer shares that table.
- **The remap is one pass over every layer**, split in `build-engine`:
  `CompatLayers` declares each layer (artifact, source prefixes, target
  package), `Relocation` holds the package and JDK-shim tables,
  `ClassRelocator` rewrites a class against all active layers at once,
  `CompatRemapper` drives the step and calls `AndroidRemapper` for what is
  Android's own. The archetype binds `remap-compat` and then
  `bytecode-compliance` in `process-classes`, in that order.

Traps that have already cost a fix:

- **`Object.clone()` returns null on ParparVM** (and in `Ports/CLDC11`); only
  array clones work. Runtime classes copy explicitly; never `super.clone()`.
- **The runtime source names JDK classes the device lacks on purpose** -- they
  are shimmed by the remap, so compiling `android-compat` against CLDC11 reports
  `java.io.File`/`BufferedReader`; every other CLDC error is real.
- **Kotlin compiles before javac and is relocated after it.** Java (and the
  generated factory) refers to Kotlin classes, so the archetype's Kotlin
  profile compiles in `process-resources` (after the `process-sources`
  generators, before javac); javac must then see Kotlin's classes
  *unrelocated*. Maven restores them from `target/kotlin-ic` in
  `compile-android-res`, and copies that tree back only when newer
  (`copyKotlinIncrementalCompileOutputToOutputDir`); Gradle relocates
  Kotlin's directory in `cn1RemapAndroidKotlin`, a task that finalizes
  `compileJava` and runs every build -- never an action of `compileJava`,
  which an ABI-unchanged Kotlin edit leaves up to date. Kotlin's `@Metadata` strings
  are remapped too.
- **`maven/integration-tests/android-compat-test.sh`** imports
  `scripts/android-compat-samples/*` and stages every target's upload jar
  (`.github/workflows/android-compat.yml`); it fails if any shipped class still
  names `android/`.

### Unity compatibility: Unity 2D projects as Codename One apps

A Unity project's `Assets` and `ProjectSettings` dropped into
`common/src/main/unity` (or imported with `cn1:import-unity-project`) builds
unmodified:

- **`maven/cil-translator`** reads the assembly the C# compiler produced and
  writes one class file per C# type (`com.codename1.cil`), and compiles every
  `.unity` scene and `.prefab` to Java source, the generated
  `com.codename1.generated.unity.UnityAppImpl`
  (`com.codename1.unity.scenecompiler`).
- **`maven/unity-compat`** is the runtime the translated classes run against:
  a .NET base library in Java, the `UnityEngine` value types (C#, translated at
  build time) and the engine over `com.codename1.gaming`. Its `references`
  classifier jar carries the three assemblies application scripts compile
  against; `com.codename1.unitycompat.app.UnityApplication` is the lifecycle
  class the imported main class extends.
- **The build step** (`build-engine/.../UnityProjectBuilder`, goal
  `compile-unity` in `generate-sources`) runs `dotnet build` on a generated
  project file, forks the translator and the scene compiler, and installs the
  classes and images in the common module's classes. It has no compile
  dependency on `cil-translator` -- the tool is resolved at the runtime's own
  version and forked -- so `build-engine` builds without the profile below.
- **Gradle** runs the same builder as the `compileUnity` task
  (`codenameone-gradle-plugin`, `AppSupport.registerUnity`), and adds the
  runtime, the tool and the references itself for a project with
  `src/main/unity`. The translated classes go to a directory of their own
  (`build/cn1-unity/classes`, an output directory of the main source set and on
  javac's classpath), never into `compileJava`'s destination: javac empties
  that on a full recompile. The task reads the runtime jar from the
  `compileClasspath` *configuration*; the source set's classpath contains the
  task's own output, and reading that would make the task depend on itself.

Both modules live behind the **`unity-compat` profile** (`-Dunity-compat`),
because building them needs the .NET SDK and the framework build must not.
An application needs the SDK only when it has Unity sources, and only for a
build that follows a change to them.

Both are on the static analysis gates, at zero (see *Static Analysis Gates* for
where they run and how to reproduce them). Three things about the runtime's
exceptions, so that the next finding is fixed rather than added to them:

- **C# member names are excused by package, nothing else is.**
  `get_position`, `GetComponent` and `Item1` are what translated bytecode
  calls, so SpotBugs' `NM_*` patterns are excluded for
  `com.codename1.unitycompat.{system,unityengine}` and each class with such
  members carries `@SuppressWarnings("PMD.MethodNamingConventions")` -- plus
  `"PMD.ClassNamingConventions"` when the type itself has a C# name
  (`Action_1`, `Int32_`, `TMP_Text`). A new runtime class needs that
  annotation; a Java-named helper never does. An `extends Object` in
  `unityengine` is `UnityEngine.Object`, so it carries `// NOPMD ExtendsObject`.
- **The translated classes are left out of SpotBugs by name**
  (`UnityEngine.*`): they are generated bytecode in `target/classes` with no
  Java source. PMD and Checkstyle read sources and never see them. A finding
  there that points at wasted or wrong codegen is the translator's to fix.
- **Indexed loops stay indexed.** `// NOPMD ForLoopCanBeForeach` on a loop over
  a list is deliberate: a for-each allocates an iterator, in code that runs
  every frame, and several of those lists grow while they are walked.

`scripts/check-cast-semantics.sh` covers `maven/unity-compat/target/classes`
(the runtime and the translated classes) whenever the module is built, and
`unity-compat.yml` names it explicitly. It is not one of the roots
`--require-all` demands, because PR CI's Java 8 leg does not build it.

**A release publishes both**, in the core reactor pass and at the release's own
version, because the archetype and both build plugins resolve them at that
version. `release.yml` installs the SDK and passes `-Dunity-compat`; a release
build without the flag *succeeds* two modules short, so its "Confirm artifacts
on R2" step names both, and the `references` jar by file. `versions:set` reads
the modules of every profile, so `update-version.sh` bumps them unaided.

Traps that have already cost a fix:

- **A method returning a struct takes a hidden last parameter**, the object
  the result is written into (`Names`, in `com.codename1.cil.translate`). Java
  has no value types, `a + b` on two vectors is a call, and an object per call
  measured an order of magnitude slower under ParparVM. A hand-written runtime
  method that returns a value type follows the same convention, or the
  translated call site passes one argument more than it declares; and the
  reference it returns may be read but never kept.
- **A static field of a generic type is one per constructed type.** Erasure
  makes every `Singleton<T>` one class, so `GenericStatics` moves such fields
  into a context object, `Type$$S`, with one subclass per constructed type
  whose `<clinit>` runs the type's `.cctor`; static methods take it as a hidden
  last parameter, instances keep it in a field. What cannot be keyed fails the
  build, never shares one field.
- **Float arithmetic has to round the way C# rounds.** Natively that needs
  `-ffp-contract=off`, or clang fuses a multiply and an add and the last bit
  differs from the JVM; on JavaScript every `float` result goes through
  `Math.fround`, because a JavaScript number is a double. Without both, a
  seeded game diverges between targets after a few hundred frames, which is
  what the committed traces compare.
- **A script with no namespace lands in package `global`**, since a class in
  Java's default package cannot be imported by the generated factory.
- **No reflection.** Scenes, prefabs and serialized fields compile to code
  that calls constructors and assigns fields; `Invoke("name")`, `Instantiate` and
  `AddComponent` go through methods the translator writes into each script
  (`$invoke`, `$copyFrom`, `$new`). Nothing looks a name up at run time,
  because ParparVM strips what nothing references.
- **A C# `T[,]` is one flat Java array**, never an array of arrays: an
  `MdArray*` holder (`com.codename1.unitycompat.system`) keeps the lengths,
  and `a[i, j]` is a static `get`/`set` that checks each dimension by itself --
  an index past the end of one row is otherwise a valid element of the next.
- **A helper method that takes an enum has the enum in its name**
  (`Split$StringSplitOptions`, `Names.enumSuffix`). An enum is an `int` once
  erased, so `Split(char[], int)` and `Split(char[], StringSplitOptions)`
  would be one Java method.
- **`Resources.Load` is resolved at build time.** The scene compiler embeds
  what is under any `Resources` folder and generates `loadResource`, a chain
  of string comparisons; a kind it cannot load is a build note, and the call
  answers null.
- **`UnityEngine/*.class` is translated twice** -- into the runtime jar and
  again with the scripts. The builder skips every class the runtime jar
  already has; a second copy in the application would shadow the runtime's.
- **A Unity message is sent only if three places agree.** Unity calls
  `OnMouseDown` by its name; here the translator writes a `$onMouseDown`
  override for a method in `Translator.MESSAGES`, `MonoBehaviour` declares
  the empty hook, and `UnityRuntime` calls it. A documented message in none of
  them is in `UNSENT_MESSAGES`, and a script declaring one gets a build
  warning with its file and line. Dispatching a new one means all three and
  taking it off that list -- otherwise it compiles and is never called.
- **Code outside the frame reaches a script through
  `UnityRuntime.callInFrame`** (`UnityApplication.callInFrame`), never
  directly: a port may run the frame off the EDT. The queue is an
  `AtomicReference` to an immutable array, as the key events are.
- **Animation, tiles and particles are compiled, not loaded.** The scene
  compiler turns every `.anim`, `.controller`, tile asset, tilemap and
  particle module into code (`AnimationAssets`, `TilemapAssets`,
  `ParticleAssets`); nothing parses YAML on the device. A property a curve
  names that the runtime cannot write is a build note, never a silent skip.
- **TextMeshPro and Cinemachine are our own classes**
  (`com.codename1.unitycompat.{tmpro,cinemachine}`), matched to a scene by the
  package's script GUID (`SceneCompiler.PACKAGE_CLASSES`) because a package's
  scripts are not under `Assets`. The packages' sources are never read. A new
  runtime package has to be added in three places or a gate fails far from
  the cause: the source roots the `cil-translator` tests compile, and both
  package patterns in `maven/unity-compat/spotbugs-exclude.xml`.
- **A tilemap collider is outlines, not boxes.** Solid cells are merged and
  traced into chains, so a body sliding along a floor meets no seam between
  two tiles; `platformer2d`'s trace holds the speed of such a slide. Box2D
  makes no contact between two chains, so a tilemap never collides with
  another tilemap -- `World.popContact` used to throw on that pair.
- **ParparVM copied an array of primitive arrays as primitives.** `int[][]`
  has a primitive element class and two dimensions; `System.arraycopy` and
  `clone()` on it skipped the reference path. Fixed in `cn1_globals.m` and
  `nativeMethods.m`, held by `PrimitiveArrayOfArraysIntegrationTest`.
- **The world sweeps only while a body is Continuous.** Box2D finds times of
  impact for every dynamic body against every static one by default; Unity
  does it for a `Rigidbody2D` set to Continuous and no other. Box2D's switch is
  per world, so `PhysicsWorld.sweepIfAnyAsks` turns it on while any body asks.
  Left on, a level of Discrete bodies on a tilemap spent 70% of its step in
  `World.solveTOI`. `platformer2d`'s pebble is the Continuous body: the frame
  it turns back on (150, and 156 when nothing sweeps) is what holds this.
- **A level with a tilemap sorts dozens of broad-phase pairs a step.**
  `Arrays.sort` takes a merge buffer above 31 elements, which was most of
  what such a level allocated; `BroadPhase.sortPairs` sorts in place
  (`BroadPhasePairSortTest`). Contact delivery likewise refills one
  `Collision2D` per side of a pair in touch, as Unity's
  `reuseCollisionCallbacks` does -- a script must not keep the one it is given.
- **Two images with one file name ship as `Name.png` and `Name~N.png`.**
  Resources are flat on a device; a project with `Idle.png` in ten folders is
  ordinary, so the name is made distinct rather than warned about.
- **`unity-compat-project-test.sh` resolves from `MAVEN_REPO_LOCAL`**, and
  reads `~/.m2` when it is unset: export it to the checkout's `.m2-repo` after
  installing `core`, both Unity modules and both build plugins there.
- **Clean room.** Unity's reference source and Unity's own assemblies are
  never read, decompiled or shipped. The `UnityEngine.dll` in the references
  jar is compiled from our own `src/main/csharp`, every body a bare `throw`; the
  API comes from Unity's public documentation and from observed behaviour.
- **`maven/integration-tests/unity-compat-test.sh`** runs every sample under
  `scripts/unity-compat-samples` on the JVM, natively and on JavaScript and
  compares traces; **`unity-compat-project-test.sh`** imports one into an
  archetype application, builds it with the Maven goal, converts it to
  Gradle and holds every target's staged upload to the same entries from both
  (`.github/workflows/unity-compat.yml`). The first also runs each scene
  sample through the real view path without a window
  (`scripts/unity-compat-samples/player/offscreen-check.sh`), so it needs the
  JavaSE port jar and compiled `core-unittests` test classes and stops with the
  build command when either is missing.
- **`netstandard.dll` in the references jar is Microsoft's**, from the NuGet
  package `NETStandard.Library.Ref` (MIT). Its `LICENSE.TXT` and
  `THIRD-PARTY-NOTICES.TXT` are kept verbatim in
  `maven/unity-compat/third-party` and packed into the jar under
  `META-INF/licenses`; the root `NOTICE` has the entry. The .NET SDK does not
  bundle that package, so the first build of `maven/unity-compat` on a machine
  restores it from nuget.org (later ones read `NUGET_PACKAGES`, offline). An
  application build never restores anything: its generated project turns the
  implicit framework reference off and names the three assemblies by path.

#### Unity is tested nightly, not on every pull request

`unity-compat.yml` runs every night (`cron: '11 0 * * *'`) and on a pull
request only when the Unity tree changes: the two modules, their integration
scripts, the Unity goals of the build tools and `scripts/unity-compat-samples`.
`scripts/hellocodenameone` does **not** compile the Unity gallery and has no
`UnityCompat*` screenshot tests: that made every device suite depend on a
.NET build, and a Unity failure stopped iOS, Android, JavaScript and the native
suites alike. Do not add Unity back to the screenshot app or to a `ci.yml`
member; the gallery is still built and run by `unity-compat-test.sh`.

### Desktop compatibility: Swing and JavaFX apps as Codename One apps

A desktop project's `src/main` dropped into `common/src/main/desktop` (or
imported with `cn1:import-desktop-project`) builds unmodified, for every target:

- **`maven/swing-compat`** is `java.awt`, `javax.swing`, `java.beans`,
  `javax.imageio` and a SwingX subset (`org.jdesktop`) written over Codename
  One. **It is authored already relocated**, under
  `com.codename1.desktopcompat.java.awt...`, because the JDK owns `java.awt` and
  no module can declare it. Applications therefore compile against the *JDK's*
  Swing, and the remap points them at this one.
- **`maven/javafx-compat`** is the `javafx.*` subset. Nothing owns that name, so
  it is authored under the real names like `android-compat`, applications
  compile against its jar, and the remap moves it to `com/codename1/fxcompat/`.
  Its internals live in `com/codename1/fxcompat/runtime/`, which the remap maps
  to `com/codename1/fxcompat/rt/`.
- **JDK classes a device lacks are shims in the desktop runtime.** Files,
  `java.nio.file`, `URL`, `ResourceBundle`, `java.util.logging` and
  `java.util.prefs` are written over Codename One (`FileSystemStorage`, the
  network manager, `Log`, `Preferences`) under
  `com.codename1.desktopcompat.shared.jdk.<original name>`, and
  `CompatLayers.DESKTOP_JDK_SHIMS` renames an application's references onto
  them -- on every target, the simulator included. The device's class library
  is not widened for them. When the Android layer is active as well, these
  rows win for the `java.io.File` family it also shims, so one class answers
  for each name in the whole application. `CompatRewrites` redirects the few
  *members* a device cannot have as written -- `Class` resource lookups, the
  default uncaught-exception handler, `Runtime.exec`, the `Math` functions
  CLDC lacks -- for the desktop layers only, and `String`'s regex members for
  every application.
- **Nothing of the layers is in core or a port.** What both desktop layers
  share at run time -- `Resources`, `UncaughtExceptions`, `RuntimeExec`,
  `CompatRegistryBase` and the JDK shims -- is `maven/desktop-compat-runtime`
  (`com.codename1.desktopcompat.shared`), a dependency of each layer that the
  remap copies into the application. No port knows about it: a `cn1res:` URL
  is the shim `URL`'s own scheme.
- **No binary drop-in.** A third-party jar is a dependency like any other: it
  is never relocated onto a layer, and one that names `java.awt`,
  `javax.swing` or `javafx` fails the compliance check. Class loaders,
  `ServiceLoader`, modules and OSGi are not emulated.
- **`maven/fxml-compiler`** turns each `.fxml` into
  `com.codename1.generated.fxml.Fxml_<name>` (in the remap step, after javac)
  and each `.css` into a `.cn1css` table (from `prepare-desktop-sources`);
  `FxmlDispatchGenerator` then runs in the remap, on the compiled classes, to
  widen and reach the controllers' private `@FXML` members. The CSS value
  classes are compiled twice: `fxcompat/runtime/css` is copied into the compiler
  under `com.codename1.fxml.css`, so build and device share one parser.
- **`maven/compat-testing`** is the headless implementation and
  `MainThreadRule` both layers' tests run on.

What holds it together:

- **Unsupported API is a build error, and that is the coverage gate.**
  `bytecode-compliance` runs *after* the remap, so a member the layer lacks is
  a reference to something that does not exist; `BytecodeCompliance` reports it
  under the original name with the source line. What it cannot see: an
  application *override* of a method the layer's type lacks passes, and is
  simply never called.
- **The API shape is tested, not trusted.** `ApiShapeTest` compares every
  public class of `swing-compat` with the JDK class (SwingX with the real
  `swingx-all`), and `NoJdkDesktopReferenceTest` fails if a shipped class names
  the real `java/awt`. In `javafx-compat`, `ApiNamingTest` requires every
  public member that is not JavaFX API to be named `cn1...`/`CN1_...` and listed
  in `src/test/resources/cn1-hooks.txt`. A new hook means a new line there.
- **Coordinates are logical pixels, 1/96 inch**, scaled by the display density
  (Display property `desktopcompat.scale` overrides; both layers read it) and
  snapped edge by edge. Never hand a Swing or JavaFX coordinate to Codename One
  unscaled.
- **The application's own main class starts the desktop app**, as editable
  source in `common/src/main/java`. `cn1:import-desktop-project`
  (`DesktopProjectImporter`) writes it: a Swing app's extends
  `DesktopLifecycle` and calls its `main` in `runMain`, a JavaFX app's extends
  `FxLifecycle` and `new`s the `Application` in `createApplication` -- no
  reflection, no generated class, no properties file. An entry class the main
  class cannot name (not public) is reached through a `CN1DesktopLauncher` in
  its own package. The remap renames every static `main(String[])` and its
  call sites to `cn1DesktopMain`, the main class's call included.
  `main`/`start` run on the EDT, which is the Swing EDT and the JavaFX
  application thread.
- **Registries are generated over placeholders.**
  `com.codename1.generated.compat.CompatRegistry` (resources and bundle
  classes; `ApplicationRegistry` writes it, and the lifecycles
  and the library-mode entry points call its `cn1Install()`) and the FXML
  dispatch class ship as empty placeholders with the right shape and are
  replaced per application; a new method on one needs the generator and the
  placeholder changed together.
- A desktop layer is active only when its jar is present **and** the compiled
  classes name its API, so a Swing app does not ship the JavaFX runtime.

- **Library mode: desktop sources inside a Codename One app.** A main class
  that extends neither lifecycle -- `-Dcn1.desktop.library=true` on the
  import, or a main class that starts an Android application -- leaves the
  desktop classes shipping relocated as a library. Extending the lifecycle is
  what installs the exit hook: there closing the last window exits, otherwise
  `SwingInterop.asComponent` / `FxInterop.asComponent` wrap a component, a
  parent or a scene as a `com.codename1.ui.Component`, and a `JFrame` or
  `Stage` shown is a form over the host's -- closing the last one returns
  there and never exits. Both `asComponent`
  parameters are `Object` **on purpose**: the remap copies the relocated
  runtime into `target/classes`, which shadows the jar on the next non-clean
  compile, so a non-relocated public class naming a toolkit type in a
  signature stops compiling against application source. `hellocodenameone`
  is the library-mode project (`common/src/main/desktop`, the
  `DesktopCompat*` screenshot tests); `DesktopCompatScenesTest` in
  `build-engine` runs the same scenes headless from the remapped classes.

`swing-compat`, `javafx-compat`, `fxml-compiler` and `desktop-compat-runtime` are in the
SpotBugs zero-findings gate, each with its own `spotbugs-exclude.xml`.

Traps that have already cost a fix:

- **SpotBugs XML uses single-quoted attributes.** Grepping the report for
  `type="` finds nothing and reads as zero findings. Match either quote, or
  count `<BugInstance`.
- **`-DskipTests verify` analyses stale classes** if the module was not
  recompiled; delete `target/spotbugsXml.xml` or build clean before believing it.
- **A test must never reach the real `Display.exitApplication()`.** It kills
  the `invokeAndBlock` pool and every later test in the JVM hangs. Install
  `WindowHosts.setExitHook` / `StageHosts.setExitHook` in any test that closes
  a last window or calls `System.exit`/`Platform.exit`.
- **Click count is static state**, kept per button and place.
  `KernelTestBase` calls `EventBridge.resetClickCount()` in cleanup; a test
  class outside it that clicks must do the same or it hands a double click to
  the next test.
- **Revealing a rectangle must not re-enter layout.** `JViewport.doLayout`
  showed the caret, showing a rectangle validated the viewport, and the
  viewport -- still invalid, mid-layout -- laid itself out again: a stack
  overflow. `Container.validateTree` and `JViewport.doLayout` refuse to start a
  pass that is already under way; keep that guard on any new reveal path.
- **A wheel event must scroll exactly once.** The root peer hands Codename
  One's wheel event to the `MouseWheelListener`s before anything scrolls, and
  the content then scrolled as well. The Codename One event is consumed when a
  listener received it or the pane has wheel scrolling off.
- **A JavaFX node repainted alone punches a hole in the sibling under it.**
  Codename One repaints a component over its *parents'* backgrounds and
  takes siblings not to overlap, so a progress indicator over the veil of a
  `StackPane` redrew itself on a square of bare scene. `Node.repaint` walks
  up to the parent while the node lies over an earlier sibling. A capture
  taken while such a scene animates can also catch a half-painted frame;
  shoot it at a different moment before reading it as a bug.
- **A reflecting `LinearGradient` is not handed to `LinearGradientPaint`.**
  The JavaSE port drew the reflected half first, so the stops read
  backwards. Gradients that cycle, radial ones with a focus and every
  gradient stroke go through `GradientRaster`, per pixel, and
  `GradientAndImageTest` holds them to values computed from the JavaFX
  definition.
- **A port's file system throws for any path that is not an absolute
  `file:/` one**, and a test harness must not be kinder. `new
  Image("file:resources/logo.png")` reached `FileSystemStorage` as written
  and killed an application in `start` in the simulator, while every test
  and every capture passed: `HeadlessImplementation` resolved the relative
  path, and the capture harness had called
  `JavaSEPort.setExposeFilesystem(true)`, which switches the check off.
  `HeadlessImplementation.checkPath` now throws what `JavaSEPort.unfile`
  throws; a `file:` URL goes through `ResourceUrls.openFile`, and a JavaFX
  loader records an error instead of letting a port exception out.
- **`Class.getSuperclass()` is not on the device** -- absent from
  `Ports/CLDC11`, though `vm/JavaAPI` has it, so the simulator and iOS pass and
  the compliance check does not. `JTable` finds a renderer by assignability,
  walking registered classes, never by walking up a hierarchy.
- **The shimmed `NumberFormat` cannot extend the device's `java.text.Format`**,
  which is not the JDK's class. Code holding one as a `Format` is a build error
  by design; do not "fix" it by widening the shim.
- **FXML compiles after javac, not in `generate-sources`**: a document may
  name the application's own classes (a custom control), so `remap-compat`
  compiles the documents against the compiled application first and then
  relocates. Nothing in the application references a generated `Fxml_*` class
  by name -- only the generated registry does -- which is what makes the late
  compile possible. CSS still compiles in `prepare-desktop-sources`.
- **`maven/integration-tests/desktop-compat-test.sh`** imports
  `scripts/desktop-compat-samples/*` (and skips when there are none), builds
  with Maven and Gradle, and fails if
  any shipped class still names `java/awt`, `javax/swing`, `java/beans`,
  `org/jdesktop` or `javafx`.
- **`maven/integration-tests/desktop-compat-realport/run.sh`** runs a staged
  application on the real JavaSE port and plays a script of real input
  (`java.awt.Robot`) against it. It fails on anything thrown and on a click,
  drag or key that changes no pixel outside what was already moving. The unit
  tests fire events at the node they are meant for, so they cannot see a
  control that is dead, or scrolls its text, or loses a key, under a real
  port. With no arguments it runs `<sample>.txt` beside it against what
  `desktop-compat-test.sh` staged (`desktop-compat.yml` does, under
  `xvfb-run`). It opens a window: run it under xvfb or in a container. The
  port turns Space and Enter into the same key code, and drops every
  Ctrl/Alt/Meta combination before the form sees it.

### Kotlin Multiplatform: Compose code as a Codename One app

A KMP module's `commonMain` (and its JVM source set, minus the file that opens a
desktop window) dropped into `common/src/main/kmp` -- or imported with
`cn1:import-kmp-project` (`KmpProjectImporter`) -- builds as a Codename One
application. There is no transpiler: kotlinc compiles it for the JVM, with the
Compose compiler plugin, and ParparVM translates the classes like any others.

- **The Compose runtime and `kotlinx.coroutines` ship as they are.** Only the
  UI layer is ours: `maven/compose-compat` is `androidx.compose.{ui,foundation,
  material3,animation}` written over Codename One components and `Graphics`,
  authored under the real names. `androidx/compose/` is **never relocated**
  (`Relocation.isCompose`), not even when the Android layer is active: the
  runtime the application was compiled against is the one it runs.
- **Measuring is Compose's, not Codename One's.** `UiNode` is a `Container`
  whose layout walks the modifier chain outermost first under Compose
  constraints (`BoxPolicy`, `LinearPolicy`, `LeafPolicy`); the Codename One
  layout pass only copies the result out. `ComposeHost` runs the `Recomposer`
  with a `BroadcastFrameClock` fed by `Form.registerAnimated`.
- **`Dispatchers.Main` is the EDT**, found by kotlinx.coroutines through
  `META-INF/services/kotlinx.coroutines.internal.MainDispatcherFactory`
  (`EdtDispatcherFactory`). The translator compiles that file into a registry;
  there is no service loader on the device.
- **JVM 11, not 8.** The Compose runtime's inline functions are JVM 11
  bytecode, so the archetype's `compose` profile (active when `src/main/kmp`
  exists) sets kotlinc's `jvmTarget` and javac's source/target to 11. The
  compiler plugin version must equal the Kotlin version.
- **Gradle**: the plugin adds compose-compat and the kmp source roots, and
  refuses the build, naming the line to add, unless
  `org.jetbrains.kotlin.plugin.compose` is applied; `convert-to-gradle` writes
  it. The settings plugin adds Google's repository, limited to `androidx.*`.

Traps that have already cost a fix:

- **The runtime's own dependencies are in Gradle metadata only.**
  `runtime-desktop`'s pom does not name `androidx.collection`, so Maven
  resolved the runtime without it, every JVM test passed, and the Xcode build
  failed on a missing `androidx_collection_ScatterSet.h`. compose-compat
  declares them itself.
- **A public inline function cannot call internal code**, and the Compose
  layer's internals are internal: `Box`, `Row` and `Column` are not inline
  here, as they are upstream.
- **Tests need JDK 17** (class version 55); on JDK 8 the module builds and
  the `jdk8-no-tests` profile skips them. SpotBugs still runs on the JDK 8 leg.
- **`--` ends an XML comment.** A `spotbugs-exclude.xml` with one in a comment
  is rejected without an error, and every finding comes back.
- **`LazyColumn`/`LazyRow` compose only what is in view** (`LazyListNode`):
  every item is a composition of its own under the list's, made within a
  quarter view of the window and disposed of half a view past it. Sizes of
  items never measured are estimated from the average, and every pass anchors
  on the first visible item, so learning a size above the view cannot move
  what is on screen. `scrollToItem` repeats until the target's real position
  holds. `reverseLayout = true` throws; it is not implemented.

`maven/integration-tests/kmp-compat-test.sh` imports every sample under
`scripts/kmp-compat-samples`, builds it with Maven and Gradle and stages every
target's upload (`.github/workflows/kmp-compat.yml`). `scripts/kmp-bench` runs
the same Compose source against Compose Multiplatform on an iOS simulator; see
its README for the numbers and what they do not show.

### Pull request CI is one workflow: `ci.yml`

A pull request or master push starts `ci.yml` ("CI") and the path-scoped
workflows of the samples, cn1libs and feature trees; nothing else.

- **Precheck first.** `source-gates.yml` and
  `check-workflows.yml` run in parallel on Linux in a few minutes. Every other
  job of the run `needs:` both, so a missing
  `package-info.java`, a header, a workflow lint error or a broken gate test
  ends the run before any build starts. A cheap check that keeps failing PRs
  late belongs in `source-gates.yml`.
- **The heavy workflows are members**, called from `ci.yml` as reusable
  workflows: `pr`, the `scripts-*` device suites, the ParparVM, Linux and
  Windows native suites and the docs workflows. They have no `pull_request` or
  `push` trigger of their own; their old `paths` filters are in
  `.github/ci/ci-members.json` and `scripts/ci/select-ci-members.py` applies
  them (`test_select_ci_members.py`). A new heavy workflow is a member: an entry
  there and a job in `ci.yml`. They keep `workflow_dispatch` and their
  schedules, so the nightlies dispatch them as before.
- **One build per platform family, then the tests.** `scripts-ios.yml` builds
  the iOS and Mac ports once (`_build-ios-port.yml`, `mac_port: true`) and runs
  the suites in TWO jobs, split by the Xcode they need: iOS Metal and iOS
  fidelity on `xcode-27` (their goldens are iOS 27 renders), watchOS, tvOS and
  macOS on `macos-15` with Xcode 26 (their goldens come from that job's capture
  artifacts). Each job **stops at the first failure** --
  do not put `!cancelled()` back on a suite step; only a failed suite's own
  upload steps run after it. xcodebuild
  goes through `cn1_xcodebuild_quiet` (`scripts/lib/xcode.sh`): the full log is
  a file in the suite's artifacts, the job log gets errors and verdicts only. A
  teed build once made one job log 157 MB, which GitHub cannot display. `linux-build-run.yml` holds every native ParparVM suite (Linux, Windows
  cross and native, the ParparVM JVM tests) behind one `prepare-suite`
  producer, and Android fidelity runs inside `scripts-android.yml`. Do not split
  a suite back out into its own workflow or runner: every extra macOS job is
  another wait.
- **Only what needs Xcode 27 runs on `xcode-27`.** That image is a small pool
  GitHub sometimes cannot fill for hours ("not acquired by Runner of type
  hosted"), and we have no paid larger runners. With every macOS job on it,
  the iOS nightly died waiting for its port build. Everything else uses Xcode
  26, with `CN1_XCODE_MAJOR: '26'` and `.github/actions/select-xcode`, which
  pins that Xcode for every step of the job. Left on `xcode-27` besides the suites: the dispatch-only macOS legs of
  `fidelity-desktop-native-ref.yml` and `scripts-fidelity-desktop.yml`, which
  match the macOS 27 look, and `purchase-e2e`'s StoreKit 2 leg.
- **A new macOS job goes on `macos-15-intel`** unless its result depends on the
  machine. GitHub is short of Apple silicon Macs and drops jobs that wait too
  long; the Intel image has the same Xcode 26. The samples' iOS builds, the
  cn1lib and syntax checks and the launchers run there. Screenshots, timings,
  the desktop natives and whatever builds `hellocodenameone` (`native`,
  `packaging`) stay on Apple silicon (`macos-15`): installing that app's
  TensorFlow pods did not finish on Intel. Add `runner.arch` to the key of a cache that holds tools or
  gems, and do not `brew install` there: Homebrew builds nothing new for Intel.
  GitHub retires the image in fall 2027.
- **One run shares its artifacts.** Inside a member `github.workflow` is `CI`, so each member's concurrency group
  starts with its own file name; keep that on a new one.
- **Check names are `CI / <member> / <job>`.** Branch protection and anything
  that looks a PR run up by workflow name must use them.

### Screenshot goldens come from the run's artifact

A screenshot with no committed golden fails its leg (`missing_expected`,
`cn1ss_process_and_report`), and every screenshot leg uploads the images that
had no golden as `cn1ss-capture-<leg>`, each filed at its golden's repository
path. To add a golden, download that artifact from the failed run and commit
its files; never render one by hand. Two legs that share a directory (the
Android JDK legs, the Windows legs) must agree, so take the image from the leg
the directory is compared against.

There is no capture or harvest workflow: an earlier golden-capture mode that
cancelled a PR's checks, dispatched capture runs and committed their images
was removed because it made CI slower and harder to read.

### Nightly CI: what runs on a pull request and what does not

Measured over two weeks, the sample applications, cn1libs, device
integrations, benchmarks, `gradle-smoke` and the full reactor (`ant.yml`,
"Java CI") took about half of all runner time on pull requests and almost
never failed there. They now run:

- **On a pull request only when their own tree changes** -- the sample's
  `scripts/<name>/**`, the cn1lib's module, the feature's own files -- plus
  their workflow file. Never on core, ports, builders or backend paths.
- **Nightly on master**, each with `cron: '11 0 * * *'` -- off the top of the
  hour, where GitHub delays and may drop scheduled runs. A suite that needs an
  Apple silicon Mac may take a later hour, up to `11 5 * * *`, so that they do
  not all wait for one at once. No `push`
  trigger: a red master push went unread.
- **`nightly-watchdog.yml`** (07:30, 13:30 and 19:30 UTC -- GitHub starts the
  crons hours late) finds every workflow carrying such
  an uncommented cron, minute 11 of hours 0 to 5, judges its newest scheduled run (the previous
  completed one while a run is still going), and keeps one issue, "Nightly
  CI failures", open and assigned to `vars.NIGHTLY_ALERT_ASSIGNEE` (default
  `shai-almog`) until a night where every suite finished green. A suite with
  no scheduled run in 30 hours is reported too.
- **A first failure after a green night is re-run before it is reported.**
  The watchdog re-runs the failed jobs of such a run once and lists it apart;
  only a second failure reaches the issue. Not a cancelled run, not a suite
  that was already red the night before, not from a manual run of the
  watchdog, and not when more than five suites fail together -- that is
  master or an outage, and is reported at once. Maven Central 429s and
  evicted caches are an ordinary night. A test that fails once and passes on
  the re-run is therefore *not* reported -- the run's attempt count is the
  only trace. Re-running a nightly by hand keeps `event: schedule`, so the
  watchdog judges the re-run.

- **The sample applications are one workflow, `samples.yml`.** One job per
  kind of check (template sync, server tests, each database, client end to
  end, browser, Android, iOS in two shards), and each sample a step of it,
  named `<sample>: ...`; its `select` job keeps every sample's old `paths`
  filter. They were fourteen workflows of eight to ten jobs each. A new sample
  goes in as steps of the existing jobs, not as a workflow of its own.
- **The samples' nightly iOS builds are one workflow**,
  `samples-ios-nightly.yml`: the port built once, then two macOS shards build
  every sample, one step each (`scripts/ci/build-sample-ios-simulator.sh`).
  Each sample's own iOS jobs carry `if: github.event_name != 'schedule'` and
  still run on its pull requests. Two macOS jobs per sample, all at 00:11, hit
  the macOS concurrency cap and jobs timed out without ever getting a runner.
  A new sample with an iOS build goes into that workflow too; the watchdog
  names the failing step, so the alert still says which sample broke.

Moving a suite to the nightly is therefore one cron line and a narrowed
`paths`; there is no list to update. Keep on pull requests whatever has
caught real regressions there: `pr.yml`, the `scripts-*` device suites, the
ParparVM tests, `linux-build-run`, the docs and source gates.
`scripts/check-cn1lib-native-coverage.py` accepts a cn1lib as covered when
its module is in the `pull_request` paths and the workflow runs nightly.

### App Advisor: permissions, build hints and store rules

`mvn cn1:advisor` (Gradle `advisor`) reviews an application the way a store does:
what it will ask for and why, what its hints do, what a store objects to.
`maven/app-advisor` is the engine, `scripts/app-advisor` the window; the skill's
`StoreAudit.java` only starts the goal. No build runs it on its own.

- **It asks the builders, it never guesses.** `AndroidPermissions`,
  `ApplePermissions` and `WindowsPermissions` in `build-engine` run the decisions
  the real build runs, with a `PermissionTrace` that notes the cause. A new
  permission goes into those decisions, not into the advisor, and a build must
  never read the trace.
- **A hint's risk is declared beside the hint**, in the catalog or its annotation.
- **Every rule answers on every project**: a finding, a pass that says what was
  read, not applicable, or not checked with the reason. `Advisor.review` throws for
  a rule with no row, and `RulesTest` for one with no breaking and no passing case.
- **A finding says where to change something** (`Places`), not only what caused it, and leads
  with what is wrong. `RulesTest` holds every one to a file and a line that exist.
- **A finding turns green only when its rule passes on what was saved.** The window's editor writes
  the file and `SourceCompiler` compiles it into a copy of the classes; the project's own
  `target/classes` are never written, or the next build would skip its later steps for them.
- **A suggested fix is `ready` only when it settles the finding by itself** (`Suggestions`). One
  that needs the developer's words or judgement opens in the editor. Code it suggests has to
  compile: `SuggestedCodeTest` builds every piece against the framework.
- **What it cannot read is never a pass.** Console answers are a list to confirm.
- Rule IDs are what `store-audit-accepted.txt` files name: do not rename one.
- It uses the network only when asked, and no answer depends on the date.

### UI diff: every screen before and after a change

`mvn cn1:ui-diff` (Gradle `cn1UiDiff`) builds the merge base and the working tree,
captures every screen of both and reports what changed, down to the CSS rule or class
behind it. `maven/ui-model` is the engine; the goal, the Gradle task, the `ui-diff.jar`
a run leaves behind and the Code Visualizer's Screens view all read its `report.json`
and share one review file, `ui-review.jsonl`.

- **It is bound to no phase and never fails on a difference** unless `expect` is set.
- **There are no goldens.** Do not add an image to compare with: the base is a commit.
- **The capture tools are the skill's own** `DumpForm.java` and `UiShots.java`, packed
  into the engine's jar by its pom. They also run against the base's release, so they
  may only use API old releases have. `FormModelWriter` in the JavaSE port writes the
  same lines for `sim_screen_capture`, and `FormModelWriterTest` holds the two equal: a
  new field goes into both.
- **An answer to an agent leaves nothing out.** Approved, unstable and uncaptured
  screens are always in the report; only the visualizer's window hides approved ones.
- **A change's id comes from the base side** (`Change.key`), so an approval survives a
  second rewording as "reopened". Building it from the current side loses the approval. An
  added component has no base side: its id is the base key of the parent it was put into and
  its own part.
- **What a run builds is cached by commit and settings.** A change to what `Project`
  builds needs a higher `UiDiffRun.CACHE_FORMAT`, or old captures of the base are compared.
- **A change that moved everything explains the moving and nothing else.** `Shown` lays each
  component over itself wherever it went, so a swapped picture is found under a new row, and
  a move or a resize only follows from changes that add up to it (`Layout`): a label that
  got a letter longer does not explain a button sixty pixels taller, and neither does noise.
  The list names the resizes it files under another change: that they follow is worked out.
- **A picture in another size cannot be laid over itself.** `Shown.isAnother` gives a
  custom-painted component that was resized a line of its own, and never "follows".
- **The same change in light and dark is one**, also when an app has its own style names for
  dark mode (`ScreenDiff.isOtherMode`): the place in the tree tells, not the style.
- **A wrong pointer to code is worse than none** (`SourceChanges`). A line that was only put
  elsewhere explains a component that moved, came or went, and nothing about how one reads; a
  line that says something else makes another component of that style. The trees are needed
  for this: `ScreenDiff.letGo` comes after the causes are known.
- **One window is about one change.** Opened without a base, the Code Visualizer compares the code
  with the commit the screens were compared with (`UiModelSession.comparedWith`, `ui follow`), so
  Summary, Highlights and Graph are there beside Screens.
- **Every capture has storage and preferences of its own** (`DumpForm --stable`). The simulator
  keeps SecureStorage in `java.util.prefs`, and a sign-in there reached the next capture.
- **Noise is judged for each size and mode, kind and property**, by a second capture of
  the same code. Never drop a change because its component is noisy elsewhere, and list
  what is dropped: a reported difference nobody made and a hidden one are both bugs.
  Of what varies, the part both captures agree on is still compared (`Noise.steady`): the
  words around a number, the size of a random picture. What varies cannot explain the size or
  place of what does not (`Layout.isApart`).
- **What only moved has the state of the change that moved it** (`Report.settle`), whatever
  state it had with an earlier verdict, unless somebody rejected it by its own id. That never
  goes for a new resize.
- **A print has two halves** (`Change.Sighting.print`): all that was seen, and that without
  what depends on the moment (`Unsteady`). A verdict holds while either is the same. With
  one half, an approval of "Updated 10:01" ends a minute later, or one of a screen whose
  second capture found something random by chance. Whatever goes into one half needs its
  counterpart in the other. A component that is new also says where it stands
  (`FormDiff.standing`): its pixels do not.
- **A text like a date is in neither half but in a list after them** (`ClockText.dated`), with
  how the date is written: "Open Mon to Fri" is today on two days of the week. What such a
  text can push around is another on those days, so `Unsteady` works out both and
  `Change.either` keeps them; the wider one counts only when other texts are the day's.
- **A capture sets the look of the simulated system, not only the application's** (`DumpForm.systemLook`):
  one that follows the system calls `setDarkMode(null)` at its start and was captured light twice. Dark
  pictures that are the light ones are said to be (`Report.AS_LIGHT`, and a note when all are).
- **What could not be compared is said**, never read as "no difference": a missing
  screen, a missing size (`gaps`), an unknown base revision, an unchecked rejection. A new
  form that crashes is `added`, never `uncovered`: the change did that.
- `maven/integration-tests/ui-diff-test.sh` (`archetype-smoke.yml`) makes one change of
  each kind to a generated project and audits the result from the shell. The engine's
  unit tests run in `code-visualizer.yml`.

### Integration Tests

Located in `maven/integration-tests/`:
```bash
cd maven/integration-tests
./cn1app-archetype-test.sh      # Test archetype generation
./android-native-interface-test.sh  # Test Android native interfaces
```

## Common Patterns

### Resource Files

Resources are managed via `.res` files:
- `CodenameOne/src/CN1Resource.res` - Default resources
- Edit with Designer tool or programmatically

### Theme and Styling

- CSS-based styling supported
- Material Design font included: `CodenameOne/src/material-design-font.ttf`
- Theme files are part of `.res` resources

### Version Management

Version is centrally managed in `maven/pom.xml`:
```bash
# Update version
cd maven
bash update-version.sh 8.0.1
```

## Deployment and Release

### Release Deployment

Releases go to the Codename One Maven repository at
<https://repo.codenameone.com/maven2> (Cloudflare R2), **not** to Maven Central.
Central keeps every version published before the cutover and nothing is removed
from it, but it receives no new ones. Do not add a Central publication step back;
the reasons and the rules the publishing scripts enforce are in
`maven/scripts/r2/README.md`.

`central-publishing-maven-plugin` is still what builds a release. That is not a
leftover: it stages a complete Maven layout with all four checksums and `.asc`
signatures, which is exactly the tree R2 needs. Every build passes
`-DskipPublishing=true`, so it stages and never uploads. It still needs a `central`
server entry in `settings.xml` or it NPEs before staging, which is why the release
workflow keeps `server-id: central` with no credentials attached.

See `maven/README.adoc` for the full process. Summary:
1. Update to release version: `bash update-version.sh X.Y.Z`
2. Push tags, **one at a time** (triggers `.github/workflows/release.yml`) --
   a third tag pushed during a running release replaces the pending second one
   and it is never published
3. Update to next SNAPSHOT: `bash update-version.sh X.Y.Z+1-SNAPSHOT`

Some artifacts are resolved by a release at a version that is not the release's
own -- `codenameone-designer` and `codenameone-javase-svg` at
`cn1.designer.version`, and `cn1-builder-resources-{common,android}` at their
pinned version. They are published nowhere but Maven Central, so they have to be
copied into the repository once. `maven/scripts/r2/frozen-coordinates.py`
**derives** that set from the tree; do not replace it with a hand-written list,
which was wrong twice in its single commit of existence. After bumping any such
pin, run the *Seed frozen artifacts to R2* workflow before the next release tag.
The release refuses to build while a pinned version is absent from the
repository, so the ordering is enforced rather than remembered.

### Build Server

Codename One uses build servers for cloud builds. The build client (`CodeNameOneBuildClient.jar`) communicates with these servers for Android/iOS builds when not building locally.

## Debugging and Troubleshooting

### Simulator

The JavaSE port serves as the simulator with:
- Fast startup (no emulator overhead)
- Live code reload support
- CSS live updates
- Component inspector
- Network monitor
- Interactive Groovy console

### Native Debugging

- **iOS**: Open generated Xcode project, use Xcode debugger and Instruments
- **Android**: Standard Android debugging via Android Studio

### Common Issues

- **JDK version mismatch**: Ensure JAVA_HOME is JDK 8 for building the framework, JAVA17_HOME is JDK 17 for the Android port
- **`Unrecognized option: --add-exports=...`** when running the simulator or desktop app: the project is being executed on a JDK older than 11. Switch to JDK 11 through 25 (Azul Zulu from <https://www.azul.com/downloads/?package=jdk>) and re-run. The Codename One Maven plugin now detects this and prints a friendly error before the JVM is forked.
- **Missing cn1-binaries**: Run `setup-workspace.sh` or manually clone to `../cn1-binaries`
- **Build client missing**: Copy `maven/CodeNameOneBuildClient.jar` to `~/.codenameone/`
- **macOS ARM JDK8**: Setup script downloads x64 version (works via Rosetta)
