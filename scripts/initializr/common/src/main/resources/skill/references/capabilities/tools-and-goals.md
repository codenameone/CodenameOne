# Build goals and skill tools

Every `cn1:` Maven goal and every `tools/` utility.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AlignmentCheck |  | tools/AlignmentCheck.java | Detects whether UI elements line up on a consistent grid - the kind of thing a designer's alignment guides catch by eye. | 
AsoAdvisor | aso suggestions, keyword suggestions, optimize listing, improve app visibility, app store keywords, keyword field optimizer | tools/AsoAdvisor.java | AsoAdvisor -- turns the build cloud's App Store Optimization insights into proposed edits to the listing text in cn1-metadata, for the developer (or you) to review before mvn cn1:metadata-push. | references/aso-copy.md
BuildLog | build failed, explain build error, build log | tools/BuildLog.java | Names the cause of a failed build from its log, with the fix. | references/build-and-run.md
cn1:advisor | app advisor, permissions list, what permissions, privacy audit, store rejection, app review, pre-submission check, app store guidelines, play policy, lint build hints, android lint, fastlane precheck | cn1:advisor | Opens the App Advisor: every permission the application will ask for and why, the build hints in effect, and what each store will object to, with a way to fix it. | 
cn1:agent | AI agent simulator, MCP simulator, headless agent run | cn1:agent | Runs the simulator for an AI agent: the loopback MCP server is listening from the first frame (no menu to click), the window never takes the focus, and on a Linux machine with no display an Xvfb server is started for it. | references/mcp-agent-control.md
cn1:android-on-device-debugging |  | cn1:android-on-device-debugging | Drives an Android on-device debug session over adb. | 
cn1:aso-report | aso report, keyword ranking report, app visibility, store search insights, rank history, aso insights | cn1:aso-report | Prints this app's App Store Optimization report from the Codename One build cloud: keywords that moved, opportunities, competitor listing changes, the effect of the last listing change and new reviews (-Ddays=30). | references/aso-copy.md
cn1:aso-track | aso, app store optimization, keyword rank, keyword tracking, track keywords, app store rank, play store rank, search ranking, competitor tracking, apptweak, sensor tower, app radar | cn1:aso-track | Tracks App Store or Google Play search keywords and competitors for this app in the Codename One build cloud, which records their ranks once a day (-Dterms=habit tracker,streaks, -Dcompetitors=<App Store id or Play pa... | references/aso-copy.md
cn1:attach-test-artifact |  | cn1:attach-test-artifact | Attaches the test artifact of the project to the build. | 
cn1:backend | run backend, start server, Spring Boot run, server side, Kotlin backend, Spring Kotlin, Ktor, suspend handler, coroutines controller, Flow response, router DSL, coRouter, data class request body | cn1:backend | Runs the project's backend server locally. | references/backend.md
cn1:backend-package |  | cn1:backend-package | Packages the backend server for deployment. | references/backend.md
cn1:backend-test |  | cn1:backend-test | Runs the backend tests. | references/backend.md
cn1:backend-webapp |  | cn1:backend-webapp | Builds the backend's web application. | references/backend.md
cn1:build | cloud build, build server, build apk, build ipa, release build | cn1:build | Mojo that uses the CodenameOneBuildClient to send builds to the CodenameOne build server. | references/build-and-run.md
cn1:buildAndroid | build APK, build AAB, Android build, Play Store upload build | cn1:buildAndroid | Sends an Android build to the Codename One build server. | references/build-and-run.md
cn1:buildAndroidGradleProject | generate Android Studio project, local Android build, Gradle project | cn1:buildAndroidGradleProject | Generates a local Android Gradle project for the application. | references/build-and-run.md
cn1:buildAndroidOnDeviceDebug |  | cn1:buildAndroidOnDeviceDebug | Builds an Android APK with the on-device-debug flag flipped on and submits it through the normal Codename One Android build flow. | 
cn1:buildExecutableJar | desktop jar, runnable jar, fat jar | cn1:buildExecutableJar | Packages the application as an executable desktop jar. | references/build-and-run.md
cn1:buildIos | build iOS app, build IPA, iPhone build, TestFlight build | cn1:buildIos | Sends an iOS debug build to the Codename One build server. | references/build-and-run.md
cn1:buildIosOnDeviceDebug |  | cn1:buildIosOnDeviceDebug | Builds an iOS app instrumented for on-device debugging and submits it to the cloud build server. | 
cn1:buildIosRelease | App Store build, release IPA | cn1:buildIosRelease | Sends an iOS App Store (release) build to the Codename One build server. | references/build-and-run.md
cn1:buildIosXcodeProject | generate Xcode project, local iOS build, open in Xcode | cn1:buildIosXcodeProject | Generates a local Xcode project for the application. | references/build-and-run.md
cn1:buildJavascript | web build, PWA, JavaScript build, browser build | cn1:buildJavascript | Sends a JavaScript (web) build to the Codename One build server. | references/build-and-run.md
cn1:buildLinuxDevice |  | cn1:buildLinuxDevice | Build wrapper for the native Linux (ParparVM -> CMake/Ninja, GTK3/Cairo) cloud target. | 
cn1:buildLinuxLocal |  | cn1:buildLinuxLocal | Builds the native Linux executable on this machine, with no cloud build: mvn cn1:buildLinuxLocal. | 
cn1:buildMacDesktop |  | cn1:buildMacDesktop | Sends a macOS desktop build, which bundles a JVM, to the build server. | 
cn1:buildMacNative |  | cn1:buildMacNative | Sends a native macOS build (AppKit, no JVM) to the build server. | 
cn1:buildSteam |  | cn1:buildSteam | Sends the native Linux build to the cloud as a Steam depot: mvn cn1:buildSteam. | 
cn1:buildSteamLocal |  | cn1:buildSteamLocal | Builds the native Linux executable as a Steam depot on this machine: mvn cn1:buildSteamLocal. | 
cn1:buildWin32 |  | cn1:buildWin32 | Sends a native Windows build (a standalone exe, no JVM) to the build server. | 
cn1:buildWindowsDesktop |  | cn1:buildWindowsDesktop | Sends a Windows desktop build, which bundles a JVM, to the build server. | 
cn1:buildWindowsDevice |  | cn1:buildWindowsDevice | Sends a native Windows build (a standalone exe, no JVM) to the build server. | 
cn1:buildWindowsNative |  | cn1:buildWindowsNative | Sends a native Windows build (a standalone exe, no JVM) to the build server. | 
cn1:bytecode-compliance |  | cn1:bytecode-compliance | Checks the compiled application against the Codename One Java runtime API; see BytecodeCompliance, which holds the check and is shared with the Gradle plugin. | 
cn1:certificatewizard |  | cn1:certificatewizard | Launches the standalone Certificate Wizard for a Codename One project. | 
cn1:clone |  | cn1:clone | Generates a legacy .cn1lib file. | 
cn1:cn1lib |  | cn1:cn1lib | Generates a legacy .cn1lib file. | 
cn1:compile-android-res |  | cn1:compile-android-res | Compiles the Android sources of an application module: src/main/android laid out like an Android Studio module's src/main (AndroidManifest.xml, res/, assets/, java/). | 
cn1:compile-javase-natives |  | cn1:compile-javase-natives | Compiles an application's JavaSE native code when it has no javase module. | 
cn1:compile-unity |  | cn1:compile-unity | Builds the Unity project of an application module: src/main/unity, laid out like any Unity project (Assets/, ProjectSettings/). | 
cn1:compliance-check | API compliance, check unsupported JDK API, verify classes | cn1:compliance-check | Checks the compiled classes against the Java API subset every Codename One target supports. | references/java-api-subset.md
cn1:configure-intellij |  | cn1:configure-intellij | Goal to install the IntelliJ run profiles for the project. | 
cn1:convert-to-gradle |  | cn1:convert-to-gradle | Copies this Maven (or Ant) Codename One application into a new directory as a single-project Gradle build: mvn cn1:convert-to-gradle. | 
cn1:create-game-scene |  | cn1:create-game-scene | Scaffolds a new game scene for the com.codename1.gaming engine, mirroring how create-gui-form scaffolds a .gui + .java pair. | 
cn1:create-gui-form |  | cn1:create-gui-form | A goal to generate a GUI form. | 
cn1:css |  | cn1:css | Compiles the project's CSS files, generating a theme.res file which is placed in the build/classes directory. | 
cn1:css-audit |  | cn1:css-audit | Reports design-system drift in the project's theme.css: colour literals a --variable already names, variables that are never read or never defined, literals repeated often enough to deserve a variable, text below WCAG... | 
cn1:db-check |  | cn1:db-check | mvn cn1:db-check -Ddbstudio.dialects=postgresql,mysql -Ddbstudio.url=JDBC-URL -Ddbstudio.user=U -Ddbstudio.failOn=error/warning/info/never -Ddbstudio.out=FILE: checks this module's ORM mapping, the way the build reads... | 
cn1:dbstudio |  | cn1:dbstudio | mvn cn1:dbstudio -Ddbstudio.url=JDBC-URL -Ddbstudio.user=U -Ddbstudio.dialects=... | 
cn1:debug | debug app, attach debugger, jdwp simulator | cn1:debug | Runs the application in the simulator with a Java debugger port open. | references/debugging.md
cn1:deploy-device |  | cn1:deploy-device | Copies a native Linux build to a device over SSH and runs it there as a systemd service that starts on boot: mvn cn1:deploy-device -Dcn1.device.host=pi.local. | 
cn1:designer |  | cn1:designer | Opens the designer. | 
cn1:device-logs |  | cn1:device-logs | Follows the log of the app installed on a device, without redeploying it: mvn cn1:device-logs -Dcn1.device.host=pi.local. | 
cn1:gamebuilder |  | cn1:gamebuilder | Launches the standalone Codename One game builder, bound to this project, the same way cn1:guibuilder launches the GUI builder. | 
cn1:generate-annotation-stubs |  | cn1:generate-annotation-stubs | Codegen Mojo bound to generate-sources. | 
cn1:generate-app-project |  | cn1:generate-app-project | Generates a Maven project (using the cn1app-archetype) using a provided ANT Codename One application project as a template. | 
cn1:generate-archetype |  | cn1:generate-archetype | A mojo that generates an archetype project from a template. | 
cn1:generate-archetype-projects |  | cn1:generate-archetype-projects | A goal to generate a set of archetype projects from templates located in a specified directory (default ${basedir}/archetype-templates) into an output directory (default $buildDir/generated-archetypes). | 
cn1:generate-cn1lib-project |  | cn1:generate-cn1lib-project | Generates a Maven cn1lib project (using the cn1lib-archetype) using a provided ANT cn1lib project as a template. | 
cn1:generate-desktop-app-wrapper | desktop wrapper, app icon generation | cn1:generate-desktop-app-wrapper | Generates the desktop application wrapper (icons, launcher metadata). | 
cn1:generate-graphql |  | cn1:generate-graphql | Generates user-edited Codename One GraphQL client sources from a GraphQL SDL schema (and, optionally, a set of operation documents). | 
cn1:generate-grpc |  | cn1:generate-grpc | Generates user-edited Codename One gRPC client sources from a proto3 .proto specification. | 
cn1:generate-gui-sources |  | cn1:generate-gui-sources | Goal to generate java sources from the guibuilder files. | 
cn1:generate-javase-sources |  | cn1:generate-javase-sources | Generates the JavaSE port sources for the project. | 
cn1:generate-native-interfaces |  | cn1:generate-native-interfaces | Generates native interface stubs for all native interfaces in the app. | 
cn1:generate-openapi |  | cn1:generate-openapi | Generates user-edited Codename One REST client sources from an OpenAPI 3.x JSON specification. | 
cn1:get-help |  | cn1:get-help | The user-initiated "Get help" action: mvn cn1:get-help. | 
cn1:guibuilder |  | cn1:guibuilder | Opens the modern standalone Codename One GUI Builder for every GUI form in the project. | 
cn1:hosted-platform |  | cn1:hosted-platform | Announces, early in the build, that common is building a platform the application has no module for, and records that decision (see HostedPlatforms#skipProperty(String)) before the executions that read it. | 
cn1:import-android-project |  | cn1:import-android-project | Imports an Android Studio project into this Codename One application. | 
cn1:import-ant-project |  | cn1:import-ant-project | Imports an existing legacy ANT project into the current project. | 
cn1:import-design |  | cn1:import-design | Imports a Figma, Sketch, PSD or SVG design as a form: | 
cn1:import-desktop-project |  | cn1:import-desktop-project | Imports a Swing or JavaFX project into this Codename One application. | 
cn1:import-flutter-project |  | cn1:import-flutter-project | Imports a Flutter project into this Codename One application. | 
cn1:import-kmp-project |  | cn1:import-kmp-project | Imports a Kotlin Multiplatform / Compose Multiplatform module into this Codename One application. | 
cn1:import-python-project | pip install codenameone, cn1 new, cn1 command, pyproject.toml, python project, pip, poetry, uv, python app, write app in python, cn1 new --template, python demo, python starter, python template, subclass java class in python, extend Component in python, python initializr, python edition, full-stack python, python full stack template, python backend, flask template, list-templates | cn1:import-python-project | Imports a Python project into this Codename One application. | 
cn1:import-unity-project |  | cn1:import-unity-project | Imports a Unity project into this Codename One application. | 
cn1:install-cn1lib |  | cn1:install-cn1lib | A goal that installs a legacy cn1lib as a dependency. | 
cn1:install-codenameone |  | cn1:install-codenameone | Installs the Codename One jars into the project. | 
cn1:install-link | short link, short url, smart link, app link page, download page, download button, QR code, qr code for my app, install page, one link for all stores, OneLink, Branch, Firebase Dynamic Links, app.link, store badges, link in bio | cn1:install-link | Updates the app's install link, https://cn1.co/<slug>, from the project's install.* build hints, prints it and saves its QR code. | references/store-launch.md
cn1:installcn1libs | install cn1lib, add library, add plugin, dependency | cn1:installcn1libs | Installs the cn1lib dependencies of the project. | references/cn1libs.md
cn1:ios-on-device-debugging |  | cn1:ios-on-device-debugging | Launches the desktop on-device-debug proxy and prints instructions for attaching jdb. | 
cn1:javase-executable-jar |  | cn1:javase-executable-jar | Packages the application as a runnable desktop jar when it has no javase module, the work that module's executable-jar profile does with the dependency, jar and antrun plugins. | 
cn1:launchpad-prototype | playable prototype, clickable prototype, interactive mockup, click dummy, demo app from a design, Figma to prototype, design to app, prototype from HTML, InVision, Marvel, Framer prototype, ProtoPie, Appetize, app preview on a web page | cn1:launchpad-prototype | Turns a design into a playable prototype for a launch page: | references/launchpad.md
cn1:launchpad-publish | launch site, landing page, waitlist, pre-launch page, coming soon page, beta signup page, publish launch page, launchpad, site.json, Prefinery, LaunchList, Viral Loops, KickoffLabs | cn1:launchpad-publish | Sends the app's launch site, launchpad/site.json, to the Codename One build cloud: a free waitlist page at /launch/<slug> with confirmed signups, referrals, A/B variants and ideas. | references/launchpad.md
cn1:metadata-init |  | cn1:metadata-init | Scaffolds the cn1-metadata folder consumed by cn1:metadata-push: an empty template of per-locale store-listing field files plus screenshot folders, ready to fill in and commit. | 
cn1:metadata-push |  | cn1:metadata-push | Pushes "metadata as code" (store listing text and screenshots, the cn1-metadata folder cn1:metadata-init scaffolds) to the Codename One build cloud, which applies it to App Store Connect and Google Play when the next... | 
cn1:migrate |  | cn1:migrate | Applies every pending schema migration of a backend module to the database it is configured with -- what the server does when it starts, run by hand. | 
cn1:migrate-baseline |  | cn1:migrate-baseline | Marks an existing database as already being at cn1.flyway.baselineVersion, so only the migrations above it are applied. | 
cn1:migrate-build-hints | build hints migration, codenameone_settings | cn1:migrate-build-hints | Migrates legacy build hints to their current form. | references/build-hints.md
cn1:migrate-info |  | cn1:migrate-info | Lists every schema migration of a backend module with its state in the configured database. | 
cn1:migrate-repair |  | cn1:migrate-repair | Removes the rows of failed migrations from the schema history and realigns recorded checksums with the scripts in this build. | 
cn1:migrate-undo |  | cn1:migrate-undo | Undoes the newest applied schema migration of a backend module by running its U script, or every applied one down to cn1.flyway.target, the target included. | 
cn1:migrate-validate |  | cn1:migrate-validate | Fails unless the configured database is exactly at this build's migrations: nothing pending, nothing edited, nothing missing. | 
cn1:prepare-desktop-sources |  | cn1:prepare-desktop-sources | Brings the desktop sources of an application module into its build: src/main/desktop, holding a Swing or JavaFX application as its own project laid it out (see DesktopSources). | 
cn1:prepare-simulator-classpath |  | cn1:prepare-simulator-classpath | A mojo that should be called sometime before simulator runs. | 
cn1:print-user-token |  | cn1:print-user-token | Prints the Codename One user token used for cloud builds. | 
cn1:process-annotations |  | cn1:process-annotations | PROCESS_CLASSES Mojo. | 
cn1:process-test-annotations |  | cn1:process-test-annotations | PROCESS_TEST_CLASSES: makes a backend module's @BackendTest classes runnable. | 
cn1:push | push to device runtime, hot run on device, instant, python on device, python ide, pyodide, pythonista, python repl on phone, run python on iphone | cn1:push | Pushes the project source to a running Codename One Instant device runtime. | references/build-and-run.md
cn1:push-stop |  | cn1:push-stop | Stops the program the Codename One Device Runtime app is running, from the computer that pushed it: mvn cn1:push-stop (with -Dcn1.push.lan or -Dcn1.push.device=... | 
cn1:remap-android |  | cn1:remap-android | The name remap-compat had when Android was the only compatibility layer. | 
cn1:remap-compat |  | cn1:remap-compat | Relocates the compiled application onto whichever compatibility layers it has switched on -- Android, Swing, JavaFX, in any mix -- and ships their runtimes with it; see CompatRemapper. | 
cn1:run | run app, start simulator, launch emulator, run in simulator, mvn run | cn1:run | Runs the application in the Codename One simulator. | references/build-and-run.md
cn1:runOnDevice |  | cn1:runOnDevice | Builds the app for a board on this machine, installs it on the device and follows its log -- one command from source to a running device: mvn cn1:runOnDevice -Dcn1.board=rpi5 -Dcn1.device.host=pi.local. | 
cn1:set-user-token | login, build server credentials | cn1:set-user-token | Stores the Codename One user token used for cloud builds. | 
cn1:settings |  | cn1:settings | Opens the standalone Codename One Settings tool. | 
cn1:setup-cn1app |  | cn1:setup-cn1app | Sets up a Codename One application project. | 
cn1:simulator | simulator, run simulator | cn1:simulator | Launches the Codename One simulator. | references/build-and-run.md
cn1:steamUpload |  | cn1:steamUpload | Uploads the depot cn1:buildSteamLocal produced, with a SteamCMD you installed: mvn cn1:steamUpload -Dsteam.user=builder. | 
cn1:test | run tests, unit tests in simulator, cn1 test | cn1:test | This mojo runs tests in the Codename One Test Runner. | references/testing-and-screenshots.md
cn1:transcode-flutter |  | cn1:transcode-flutter | Runs FlutterProjectBuilder: transpiles Flutter/Dart sources under src/main/flutter into Java source targeting the Codename One Flutter runtime (codenameone-flutter-runtime), so Flutter UI code runs as plain Codename O... | 
cn1:transcode-svg |  | cn1:transcode-svg | Scans an application module for vector animation files (SVG and Lottie / Bodymovin JSON), transcodes each into a com.codename1.ui.GeneratedSVGImage subclass under target/generated-sources/svg, and emits a registry cla... | 
cn1:transpile-python |  | cn1:transpile-python | Transpiles the Python sources of an application module, src/main/python, to Java under target/generated-sources/python, which is added as a source root. | 
cn1:ui-diff | ui diff, visual diff, screen diff, compare screens, before and after screenshots, visual regression, regression test for ui, screenshot diff, snapshot testing, golden test, percy, chromatic, applitools, backstopjs, reg-suit, roborazzi, paparazzi, swift-snapshot-testing, revyl, what changed in the ui, did I break another screen, review ui changes, approve ui changes, ui audit, css change impact | cn1:ui-diff | mvn cn1:ui-diff -Dcn1.uidiff.base=master -Dcn1.uidiff.expect=Cart,Checkout: captures every screen of the application at a base revision and as it is now, and reports what is different: components added, removed, moved... | references/ui-diff.md
cn1:update |  | cn1:update | A mojo that updates Codename One. | 
cn1:verify |  | cn1:verify | mvn cn1:verify starts the simulator hidden, in agent mode, checks the app's first screen in light and dark mode, portrait and landscape and at the largest text size, and writes common/target/cn1-verify/report.html (an... | 
cn1:visualize |  | cn1:visualize | mvn cn1:visualize -Dcodevisualizer.base=master -Dcodevisualizer.root=DIR -Dcodevisualizer.mcp.port=N: opens the Code Visualizer on this project -- charts of its size, change and churn, and package, class, UML, call an... | 
CompareToMockup | compare to design, mockup diff, pixel diff | tools/CompareToMockup.java | Scores how closely a rendered Codename One screen matches a designer mockup and prints a similarity percentage. | references/mockup-comparison.md
DescribeForm |  | tools/DescribeForm.java | Turns a form model (from tools/DumpForm.java) into a concise, designer-oriented outline so an LLM can "see" a screen and iterate on it WITHOUT vision. | 
DesignImport | import Figma, import Sketch, import design tokens | tools/DesignImport.java | Parses a designer file (Figma, Sketch, or Adobe XD) - or an HTML/React design's CSS design tokens (tokens.css / styles.css, e.g. | references/mockup-comparison.md
DumpForm |  | tools/DumpForm.java | Boots a Codename One app as a DESKTOP app (no phone skin, desktop px/mm) and prints a flat, machine-readable model of the current Form to stdout. | 
GuiLint |  | tools/GuiLint.java | A static linter for Codename One screens. | 
IsApiSupported | is this API supported, JDK API available, can I use java.x | tools/IsApiSupported.java | Checks whether a fully-qualified class name (or class#method) is part of the Codename One supported Java API subset. | references/java-api-subset.md
IsCssValid | validate CSS, supported CSS property | tools/IsCssValid.java | Validates that a Codename One theme.css file compiles cleanly via the com.codename1.ui.css.CSSThemeCompiler API. | references/css.md
ListingCopy |  | tools/ListingCopy.java | ListingCopy -- checks the store listing in a cn1-metadata folder before mvn cn1:metadata-push sends it, and prints what each field uses of its limit. | 
MakeIcon | app icon, generate icon, launcher icon | tools/MakeIcon.java | Makes an app icon from the usual ingredients -- a background colour or gradient, one glyph from the Material icon font every Codename One app ships, or the app's initials -- headless, with nothing but a JDK. | 
PromoImage |  | tools/PromoImage.java | PromoImage -- composes store screenshots and promo art from real captures of the app, framed in Codename One simulator skins, headless, with nothing but a JDK. | 
Sim | drive simulator, tap, type, screenshot app, automate UI | tools/Sim.java | Sim -- drive a running Codename One app (simulator, iOS simulator, Android emulator or device) from a shell, for AI agents and CI. | references/mcp-agent-control.md
SkinTool |  | tools/SkinTool.java | SkinTool -- browse the Codename One device database and build a simulator skin (.skin zip) for any phone, with the same images and skin.properties the Skin Designer app writes. | 
StoreAudit |  | tools/StoreAudit.java | Runs the App Advisor without its window: the pre-submission review of a Codename One project against the App Store and Google Play rules in references/store-review.md. | 
StoreScreenshots |  | tools/StoreScreenshots.java | Turns screenshots of the running app into the exact images the App Store and Google Play accept, headless, with nothing but a JDK. | 
ThreeToCn1 | port three.js, convert three.js to Java, translate WebGL scene, three.js to Codename One | tools/ThreeToCn1.java | First-pass translator from a single three.js module to a Codename One com.codename1.gpu.scene class. | references/threejs-to-cn1.md
UiLint | ui lint, lint the ui, eslint for ui, android lint, ui code review, dark mode icon bug, material icon wrong colour, label truncated, ellipsis, SpanLabel not wrapping, undefined uiid, inline style, hardcoded colours | tools/UiLint.java | A deterministic UI linter that reads the app's COMPILED classes -- no simulator, no screenshots, a few seconds -- and flags the code patterns that make a Codename One UI look wrong. | references/ui-components.md
UiShots | screenshot every screen, all screens screenshots, default screenshots, contact sheet, storybook, snapshot all forms, dark mode screenshots, phone and desktop screenshots, visual review | tools/UiShots.java | The default screenshots of an app, in one command: every screen at phone and desktop size, in light and dark mode, with both UI linters run over the result. | references/ui-components.md
UpdateSkills | update skill, refresh agent docs | tools/UpdateSkills.java | Fetches the freshest version of this Codename One skill (SKILL.md, every reference, tool and template) straight from GitHub, so an agent can self-update instead of relying on whatever shipped with the project. | 
