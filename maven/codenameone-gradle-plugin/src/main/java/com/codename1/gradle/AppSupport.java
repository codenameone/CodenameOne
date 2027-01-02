/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codename1.gradle;

import com.codename1.gradle.tasks.Cn1BuildTask;
import com.codename1.gradle.tasks.Cn1CssTask;
import com.codename1.gradle.tasks.NativeInterfacesTask;
import com.codename1.gradle.tasks.PrepareSimulatorTask;
import com.codename1.gradle.tasks.ProcessAnnotationsAction;
import com.codename1.gradle.tasks.TranscodeSvgTask;
import com.codename1.maven.SimulatorSupport;
import com.codename1.project.NativePlatform;
import com.codename1.project.ProjectLayout;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.result.ResolvedArtifactResult;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.JavaExec;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.compile.JavaCompile;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Everything an application project gets.
final class AppSupport {
    /// The task group the Codename One tasks are listed under.
    static final String GROUP = "codename one";
    /// The task group the build targets are listed under.
    static final String BUILD_GROUP = "codename one build";

    /// Each named build task: task name, `codename1.platform`,
    /// `codename1.buildTarget`, description. The same pairs as the Maven
    /// build wrappers and the archetype's build.sh.
    static final String[][] BUILD_TARGETS = {
        {"buildAndroid", "android", "android-device", "Sends an Android build to the build server"},
        {"buildAndroidGradleProject", "android", "android-source", "Generates an Android Studio project locally"},
        {"buildIos", "ios", "ios-device", "Sends an iOS debug build to the build server"},
        {"buildIosRelease", "ios", "ios-device-release", "Sends an iOS App Store build to the build server"},
        {"buildIosXcodeProject", "ios", "ios-source", "Generates an Xcode project locally"},
        {"buildMacNative", "ios", "mac-os-x-native", "Sends a native macOS build (no JVM, free) to the build server"},
        {"buildWindowsNative", "win", "windows-device", "Sends a native Windows build (no JVM, free) to the build server"},
        {"buildWindowsDevice", "win", "windows-device", "The same build as buildWindowsNative, under its older name"},
        {"buildMacDesktop", "javase", "mac-os-x-desktop",
            "Sends a macOS desktop (JVM) build to the build server. Pro feature; buildMacNative is free"},
        {"buildWindowsDesktop", "javase", "windows-desktop",
            "Sends a Windows desktop (JVM) build to the build server. Pro feature; buildWindowsNative is free"},
        {"buildLinuxDevice", "linux", "linux-device", "Sends a native Linux build to the build server"},
        {"buildJavascript", "javascript", "javascript", "Sends a JavaScript build to the build server"},
        {"buildJavascriptLocal", "javascript", "local-javascript", "Builds the JavaScript port locally"},
    };

    /// The local JavaScript build `backendWebApp` stages for a backend: as
    /// `buildJavascriptLocal`, made for a server that is not a servlet container.
    static final String WEB_APP_BUILD_TASK = "buildJavascriptWebApp";
    static final String PROTOTYPE_BUILD_TASK = "buildJavascriptPrototype";
    private static final String PROTOTYPE_IMPORT_TASK = "cn1ImportPrototype";

    /// The local native Linux build, which `cn1RunOnDevice` deploys.
    static final String LINUX_LOCAL_BUILD_TASK = "buildLinuxLocal";
    static final String STEAM_LOCAL_BUILD_TASK = "buildSteamLocal";

    /// The embedded board of a local Linux build (`-Pcn1.board=rpi5`).
    static final String BOARD_PROPERTY = "cn1.board";

    private AppSupport() {
    }

    static void apply(final Project project, final ProjectLayout layout, final CodenameOneExtension ext,
                      final Provider<Map<String, String>> userProperties) {
        final Provider<String> version = ext.getVersion();
        SourceSetContainer sourceSets = project.getExtensions().getByType(JavaPluginExtension.class).getSourceSets();
        final SourceSet main = sourceSets.getByName(SourceSet.MAIN_SOURCE_SET_NAME);

        // The framework is `provided`: compiled against, supplied by the build server
        // or the simulator, never part of the upload.
        addFramework(project, "compileOnly", version, "codenameone-core", "java-runtime");
        // Writes the source application code compiles against, such as the
        // builder of each record entity.
        addProcessor(project);
        final boolean androidProject = com.codename1.maven.AndroidResourceRunner.isAndroidProject(layout.androidSourceDir());
        if (androidProject) {
            // The android.* API the application compiles against; the remap
            // step copies the runtime itself into the application's classes.
            addFramework(project, "compileOnly", version, "codenameone-android-compat");
        }
        // Swing and JavaFX compatibility: src/main/desktop existing is what
        // enables the layers. Both jars, because the directory does not say
        // which toolkit its sources use; the remap step ships only the
        // runtime the compiled classes refer to. Swing code compiles against
        // the JDK's own java.awt and javax.swing, JavaFX code against the
        // javafx.* API in codenameone-javafx-compat.
        final File desktopDir = layout.desktopSourceDir();
        final boolean desktopProject = com.codename1.maven.DesktopSources.isDesktopProject(desktopDir);
        if (desktopProject) {
            addFramework(project, "compileOnly", version, "codenameone-swing-compat", "codenameone-javafx-compat");
        }
        // Compose sources (src/main/kmp) compile against compose-compat.
        if (com.codename1.maven.KmpProjectImporter.isKmpProject(
                com.codename1.maven.KmpProjectImporter.kmpDir(layout.projectDir()))) {
            addFramework(project, "implementation", version, com.codename1.maven.KmpProjectImporter.COMPOSE_ARTIFACT);
        }
        // Rive files (*.riv next to the theme CSS, like SVGs) become RiveFile
        // subclasses. The runtime is not part of the core; the plugin adds it
        // here, at its own version, so a project never declares it -- the
        // Gradle counterpart of the Maven goal copying it into target/classes.
        if (com.codename1.maven.SvgTranscodeRunner.hasRiveSources(layout.projectDir())) {
            addFramework(project, "implementation", version,
                    com.codename1.maven.SvgTranscodeRunner.RIVE_RUNTIME_ARTIFACT);
        }
        addFramework(project, "testImplementation", version, "codenameone-core", "codenameone-javase");
        Configuration framework = resolvable(project, "cn1Framework", "codenameone-core and java-runtime, for local builds");
        framework.setTransitive(false);
        addFramework(project, framework.getName(), version, "codenameone-core", "java-runtime");
        Configuration simulator = resolvable(project, "cn1Simulator", "The simulator: the JavaSE port and its natives");
        addFramework(project, simulator.getName(), version, "codenameone-core", "codenameone-javase");
        project.getDependencies().addProvider(simulator.getName(),
                version.map(v -> PluginInfo.GROUP + ":cn1-binaries-javase:" + v));
        // cn1-binaries-javase brings ffmpeg's Java half; its natives are chosen by
        // Maven profiles keyed on the host OS, which Gradle does not evaluate. So
        // the host's natives are named here, at the versions that pom was built
        // with -- one platform, where the aggregator used to bring all seven.
        String ffmpegVersion = PluginInfo.builtWith("ffmpeg.version");
        String javacppVersion = PluginInfo.builtWith("javacpp.version");
        if (ffmpegVersion == null || javacppVersion == null) {
            // Skipping the natives here would be a simulator without media and
            // without a word about why. The versions are written into the plugin
            // when it is built, so this is a plugin that was built wrong.
            throw new org.gradle.api.GradleException("The Codename One plugin does not know the ffmpeg"
                    + " and javacpp versions it was built with (plugin.properties). Rebuild the plugin.");
        }
        for (String platform : PluginInfo.hostFfmpegPlatforms(
                System.getProperty("os.name"), System.getProperty("os.arch"))) {
            project.getDependencies().add(simulator.getName(),
                    "org.bytedeco:ffmpeg:" + ffmpegVersion + ":" + platform);
            project.getDependencies().add(simulator.getName(),
                    "org.bytedeco:javacpp:" + javacppVersion + ":" + platform);
        }
        Configuration cssCompiler = resolvable(project, "cn1CssCompiler", "The Codename One CSS compiler");
        addFramework(project, cssCompiler.getName(), version, "codenameone-css-cli");

        Cn1libs.configure(project);

        // Before the javase source set below, which copies the main compile
        // classpath as it is at that moment.
        final TaskProvider<com.codename1.gradle.tasks.CompileUnityTask> unity =
                registerUnity(project, layout, ext, userProperties, main);
        registerFlutter(project, layout, ext, userProperties, main);

        // The simulator's native-interface implementations: a real source set, so
        // src/javase/java compiles against the application and the JavaSE port and
        // lands on the simulator's classpath the next time it runs. Declared always;
        // Gradle is happy with a directory that does not exist yet.
        final SourceSet javase = sourceSets.create("javase", ss -> {
            ss.getJava().setSrcDirs(Collections.singletonList(layout.nativeSourceDir(NativePlatform.JAVASE)));
            ss.getResources().setSrcDirs(Collections.singletonList(
                    new File(layout.projectDir(), "src" + File.separator + "javase" + File.separator + "resources")));
            // Added to the source set's own classpath, not in place of it, so a
            // javaseImplementation(...) dependency still reaches this code.
            ss.setCompileClasspath(ss.getCompileClasspath().plus(main.getOutput()).plus(main.getCompileClasspath())
                    .plus(simulator)
                    .plus(project.getConfigurations().getByName(Cn1libs.configurationName("javase"))));
        });
        // The JVM targets upload this source set's runtime class path beside the
        // application's. Resolved on its own it can pick another version of a
        // library both reach -- the Kotlin plugin gives every source set
        // kotlin-stdlib, which brings org.jetbrains:annotations 13.0 while the
        // Compose runtime asks for 23.0.0 -- and the desktop upload then held
        // both, as duplicate entries. Maven resolves one tree and ships one.
        project.getConfigurations().getByName(javase.getRuntimeClasspathConfigurationName())
                .shouldResolveConsistentlyWith(project.getConfigurations().getByName(main.getRuntimeClasspathConfigurationName()));

        TaskProvider<TranscodeSvgTask> svg = project.getTasks().register("transcodeSvg", TranscodeSvgTask.class, t -> {
            common(t, project, layout, ext, userProperties);
            t.setDescription("Transcodes SVG, Lottie and Rive assets into Java sources");
            // Every directory the transcoder reads, or adding an asset to one of
            // them leaves the task up to date and its generated classes stale.
            t.getSources().from(layout.cssDir(), new File(layout.projectDir(), "src/main/svg"),
                    new File(layout.projectDir(), "src/main/lottie"));
            t.getOutputDirectory().set(new File(layout.buildDir(), "generated/sources/cn1-svg"));
            t.getPlaceholderDirectory().set(new File(layout.buildDir(), "css-resources"));
        });
        main.getJava().srcDir(svg.flatMap(TranscodeSvgTask::getOutputDirectory));

        registerPython(project, layout, ext, userProperties, main);

        registerGuiSources(project, layout, ext, userProperties, main);

        // Android compatibility: src/main/android (manifest, res/, assets/,
        // java/) compiles against codenameone-android-compat; its resources
        // become R classes, the generated factory and the resource table.
        final File androidDir = layout.androidSourceDir();
        // Under the build directory as the build script leaves it, which can move it after the
        // plugin is applied (see cssOutputDir): read when a task is configured or runs.
        final Provider<File> androidState = project.provider(() -> new File(layout.buildDir(), "android-res"));
        java.util.Properties settings = AppSettings.read(layout.settingsFile());
        TaskProvider<com.codename1.gradle.tasks.CompileAndroidResTask> androidRes = project.getTasks().register(
                "compileAndroidRes", com.codename1.gradle.tasks.CompileAndroidResTask.class, t -> {
                    common(t, project, layout, ext, userProperties);
                    t.setDescription("Compiles src/main/android resources for the Android compatibility runtime");
                    t.getSources().from(project.fileTree(androidDir, tree -> tree.exclude("java/**", "kotlin/**")));
                    t.getCompatJar().from(project.getConfigurations().getByName("compileClasspath").filter(
                            f -> f.getName().startsWith(com.codename1.maven.AndroidResourceRunner.COMPAT_ARTIFACT + "-")));
                    t.getMainPackage().set(settings.getProperty("codename1.packageName"));
                    t.getMainClass().set(settings.getProperty("codename1.mainName"));
                    t.getSourceRoots().from(layout.javaSourceDir(), new File(layout.projectDir(), "src/main/kotlin"));
                    t.getOutputDirectory().set(new File(layout.buildDir(), "generated/sources/cn1-android"));
                    t.getResourcesDirectory().set(new File(layout.buildDir(), "generated/resources/cn1-android"));
                    t.getStateDirectory().fileProvider(androidState);
                    t.onlyIf(x -> com.codename1.maven.AndroidResourceRunner.isAndroidProject(androidDir));
                });
        main.getJava().srcDir(androidRes.flatMap(com.codename1.gradle.tasks.CompileAndroidResTask::getOutputDirectory));
        main.getJava().srcDir(new File(androidDir, "java"));
        main.getResources().srcDir(androidRes.flatMap(
                com.codename1.gradle.tasks.CompileAndroidResTask::getResourcesDirectory));

        // The desktop sources, laid out like a desktop project's src/main.
        // Declared always, like the Android directories: Gradle is happy with
        // a directory that does not exist.
        //
        // The build-time style sheet compile step of the JavaFX layer,
        // registered the way compileAndroidRes is above. Its outputs are
        // source and resource roots of `main`, so compileJava and
        // processResources depend on it without being told. The FXML
        // documents are not compiled by it but by compileJava's
        // cn1RemapCompat action, once the application's classes exist; the
        // one source this task writes holds their digest, so a changed
        // document reruns compileJava. The Maven build's counterpart, with
        // the full contract, is
        // PrepareDesktopSourcesMojo.compileDesktopResources.
        final File desktopResources = com.codename1.maven.DesktopSources.resourcesDir(desktopDir).getAbsoluteFile();
        TaskProvider<com.codename1.gradle.tasks.CompileDesktopResourcesTask> desktopRes = project.getTasks().register(
                "compileDesktopResources", com.codename1.gradle.tasks.CompileDesktopResourcesTask.class, t -> {
                    common(t, project, layout, ext, userProperties);
                    t.setDescription("Compiles the FXML documents and style sheets of src/main/desktop/resources");
                    t.getSources().from(project.fileTree(desktopResources,
                            tree -> tree.include("**/*.fxml", "**/*.css")));
                    t.getResourcesRoot().set(desktopResources);
                    t.getCompileClasspath().from(project.getConfigurations().getByName("compileClasspath"));
                    t.getOutputDirectory().set(new File(layout.buildDir(), "generated/sources/cn1-desktop"));
                    t.getResourcesDirectory().set(new File(layout.buildDir(), "generated/resources/cn1-desktop"));
                });
        main.getJava().srcDir(desktopRes.flatMap(
                com.codename1.gradle.tasks.CompileDesktopResourcesTask::getOutputDirectory));
        main.getResources().srcDir(desktopRes.flatMap(
                com.codename1.gradle.tasks.CompileDesktopResourcesTask::getResourcesDirectory));
        main.getJava().srcDir(com.codename1.maven.DesktopSources.javaDir(desktopDir));
        main.getResources().srcDir(desktopResources);
        // A device bundle has no directories, so the relocation step ships a
        // nested desktop resource under a flat name, written into the classes
        // directory from the source file. Maven's resources land in that same
        // directory and the step removes the nested copy there; Gradle's land
        // in a directory of their own, which the step never sees, so the
        // nested copy shipped a second time under a name nothing reads. It is
        // left out here instead: a directory of the desktop resource root is
        // not copied, and the files at the root, which keep their names, are.
        // The filter is the source set's, so it holds for whatever reads the
        // resources; it matches nothing outside that one root.
        main.getResources().exclude(new NestedDesktopResources(desktopResources));
        // The same holds for what compileDesktopResources generates: a compiled
        // style sheet sits beside the path of its source, and ships flat too.
        // Once the build script has run: it can move the build directory, and a root taken now
        // would match nothing compileDesktopResources writes.
        project.afterEvaluate(p -> main.getResources().exclude(new NestedDesktopResources(
                new File(layout.buildDir(), "generated/resources/cn1-desktop").getAbsoluteFile())));

        // Resolved only when importDesign runs, so a project that never imports a design
        // never downloads the tool.
        final Configuration designImport = resolvable(project, "cn1DesignImport", "The Codename One Design Import tool");
        addFramework(project, designImport.getName(), version, "codenameone-design-import");
        project.getTasks().register("importDesign", com.codename1.gradle.tasks.ImportDesignTask.class, t -> {
            common(t, project, layout, ext, userProperties);
            t.setDescription("Imports a Figma, Sketch, PSD or SVG design as a form (the wizard, or -Pcn1.design=FILE)");
            t.getToolClasspath().from(designImport);
            t.getDesign().set(project.getProviders().gradleProperty("cn1.design"));
            t.getClassName().set(project.getProviders().gradleProperty("cn1.design.class"));
            t.getFrame().set(project.getProviders().gradleProperty("cn1.design.frame"));
            t.getPackageName().set(project.getProviders().gradleProperty("cn1.design.package"));
            t.getGui().set(project.getProviders().gradleProperty("cn1.design.gui"));
            t.getMcpPort().set(project.getProviders().gradleProperty("cn1.design.mcp.port"));
            t.getOutputs().upToDateWhen(x -> false);
        });

        TaskProvider<Cn1CssTask> css = project.getTasks().register("cn1Css", Cn1CssTask.class, t -> {
            common(t, project, layout, ext, userProperties);
            t.setDescription("Compiles src/main/css into theme.res");
            // A theme can reference transcoded SVG and Lottie assets, whose
            // placeholders transcodeSvg writes; on a clean build they must exist
            // before the stylesheet is compiled.
            t.dependsOn(svg);
            // i18n too: the CSS compiler bundles whichever of the two exists, as the
            // Maven build does (CssCompiler.localizationSibling).
            t.getSources().from(layout.cssDir(), layout.l10nDir(),
                    new File(layout.l10nDir().getParentFile(), "i18n"), layout.settingsFile());
            // A stylesheet imported from outside src/main/css is an input too:
            // an edit to it changes the theme without touching that directory.
            // Resolved when the inputs are read, so an import added since the
            // last build is seen.
            t.getSources().from(project.provider(
                    () -> com.codename1.maven.CssImportDependencies.outside(layout.cssDir())));
            t.getCompilerClasspath().from(cssCompiler);
            t.getOutputDirectory().set(cssOutputDir(layout));
            t.getWorkDirectory().set(cssWorkDir(layout));
            Provider<Set<ResolvedArtifactResult>> resolved = project.getConfigurations().getByName("compileClasspath")
                    .getIncoming().artifactView(v -> v.setLenient(true)).getArtifacts().getResolvedArtifacts();
            // addAll, not set: the CSS of cn1libs that are projects of this build is
            // added too (Cn1libs), and whichever configures first must not be lost.
            t.getLibraryCss().addAll(resolved.map(AppSupport::cssBundles));
            t.getLibraryCssFiles().from(resolved.map(set -> filesOf(set, true)));
        });
        main.getResources().srcDir(css.flatMap(Cn1CssTask::getOutputDirectory));
        // The CSS compile writes every font a stylesheet names to the resource
        // root, and a project often ships the same font as a resource of its
        // own: the Ledge template has LilitaOne-Regular.ttf in both. That is two
        // sources for one path, and processResources refused the build. Maven
        // compiles the CSS into target/classes after the resources are copied
        // there, so the CSS compile's copy is the one it ships; this keeps the
        // same one, whichever order the resource directories were declared in.
        project.getTasks().named(main.getProcessResourcesTaskName(),
                org.gradle.language.jvm.tasks.ProcessResources.class,
                t -> CssOutputWins.install(t, cssOutputDir(layout)));

        final Provider<List<String>> compileArtifacts = project.getConfigurations()
                .getByName(main.getCompileClasspathConfigurationName()).getIncoming()
                .artifactView(v -> v.setLenient(true)).getArtifacts().getResolvedArtifacts()
                .map(set -> AppSupport.encode(set, "provided"));
        final Map<String, String> complianceProperties = new java.util.HashMap<String, String>();
        // -P, or -D: BytecodeCompliance also honours the JVM system property, so
        // it has to be an input too, or a -D skipped compile would satisfy the
        // next ordinary build as up to date.
        Object skip = skipComplianceCheck(project);
        if (skip != null) {
            complianceProperties.put("skipComplianceCheck", String.valueOf(skip));
        }
        // Where a desktop application's port report goes, as Maven's
        // -Dcn1.desktop.report names it; given with -P or -D.
        Object report = project.findProperty(com.codename1.maven.DesktopPortReport.PROPERTY);
        if (report == null) {
            report = project.getProviders().systemProperty(com.codename1.maven.DesktopPortReport.PROPERTY)
                    .getOrNull();
        }
        if (report != null) {
            complianceProperties.put(com.codename1.maven.DesktopPortReport.PROPERTY, String.valueOf(report));
        }
        // The two post-compile steps depend on more than the sources: hot reload
        // compiles with -PskipComplianceCheck=true, and the codename1.* overrides
        // reach the annotation processors. As inputs, a change in either reruns the
        // compile -- otherwise a native build after a hot-reload compile found
        // compileJava up to date and uploaded classes nobody had checked.
        final String skipInput = String.valueOf(skip);
        // The translated scripts are application classes like any other, so they
        // get the check javac's output gets -- in the task that writes them, as
        // Kotlin's are checked in compileKotlin. They are in Maven too, where
        // the goal installs them in the directory bytecode-compliance scans.
        final File rootDir = layout.rootDir();
        final File projectDir = layout.projectDir();
        final String projectName = project.getName();
        final org.gradle.api.file.FileCollection unityCheckClasspath = project.getConfigurations()
                .getByName(main.getCompileClasspathConfigurationName());
        final Provider<File> buildDirectory = project.getLayout().getBuildDirectory().getAsFile();
        unity.configure(t -> {
            t.getInputs().property("cn1SkipComplianceCheck", skipInput);
            t.doLast("cn1Compliance", new com.codename1.gradle.tasks.ComplianceAction(rootDir, projectDir,
                    t.getClassesDirectory().getAsFile(), projectName, unityCheckClasspath, compileArtifacts,
                    complianceProperties).withBuildDirectory(buildDirectory));
        });
        // The same for where the port report goes: asked for somewhere new,
        // it has to be written there, which only a compile that runs does.
        final String reportInput = String.valueOf(report);
        project.getTasks().named(main.getCompileJavaTaskName(), JavaCompile.class, compile -> {
            if (androidProject || desktopProject) {
                // Relocation rewrites this task's output descriptors. A source edit
                // must compile all Java sources against the original Android API,
                // never against unchanged, relocated classes from the last build.
                // Unchanged builds still use Gradle's task up-to-date checks.
                compile.getOptions().setIncremental(false);
            }
            if (desktopProject) {
                // Which desktop runtime ships is read from the compiled classes,
                // Kotlin's included, by an action of this task -- and a Kotlin
                // edit that leaves its ABI alone leaves this task up to date.
                // The toolkits the sources name are therefore an input: the
                // first Kotlin line to use JavaFX reruns this task, and the
                // action ships the runtime.
                compile.getInputs().property("cn1DesktopToolkits", project.provider(
                        () -> com.codename1.maven.DesktopSources.toolkitsNamedIn(desktopDir)));
            }
            compile.getInputs().property("cn1SkipComplianceCheck", skipInput);
            compile.getInputs().property("cn1DesktopReport", reportInput);
            processingInputs(compile, layout, userProperties);
            Provider<List<String>> roots = project.provider(() -> sourceRoots(main, layout));
            // Compliance first (it caps and rewrites classes in place), then the
            // annotation processors, which stamp the result -- the order the Maven
            // poms bind process-classes in.
            // Kotlin's classes (compiled first, into a directory of their own) are
            // the Java pass's siblings, so Java calling Kotlin resolves.
            // Android, Swing and JavaFX code is relocated onto the
            // compatibility runtimes before the compliance check sees it, as
            // remap-compat precedes bytecode-compliance in the Maven build.
            // For Swing no other order works: its names resolve against
            // nothing until they are relocated.
            compile.doLast("cn1RemapCompat", new com.codename1.gradle.tasks.RemapCompatAction(
                    compile.getDestinationDirectory().getAsFile().get(), main.getCompileClasspath(),
                    onClickNamesFile(androidState.get()), false, main.getOutput().getClassesDirs())
                    .withDesktopSourceDirectory(desktopDir)
                    // The FXML documents are compiled by this action, first:
                    // after javac, so that a document can name a class of
                    // the application, and before the relocation.
                    .withFxmlSourceDirectory(new File(layout.buildDir(), "generated/cn1-fxml"))
                    .withFlutterSourceDirectory(flutterSourceDir(layout)));
            compile.doLast("cn1Compliance", new com.codename1.gradle.tasks.ComplianceAction(layout.rootDir(),
                    layout.projectDir(), compile.getDestinationDirectory().getAsFile(), project.getName(),
                    main.getCompileClasspath(), compileArtifacts, complianceProperties)
                    .withBuildDirectory(project.getLayout().getBuildDirectory().getAsFile())
                    .withSiblingClasses(main.getOutput().getClassesDirs()));
            compile.doLast("processCn1Annotations", new ProcessAnnotationsAction(
                    compile.getDestinationDirectory().getAsFile(), stubsDir(layout), layout.projectDir(),
                    layout.settingsFile(), roots, "UTF-8", userProperties,
                    // javac's own classpath: in a mixed project it holds Kotlin's
                    // classes, which a Java @RestClient's Kotlin DTO resolves from.
                    compile.getClasspath())
                    .withSourceEncoding(javaEncoding(project, main)));
            // Last: in a Java and Kotlin project, both passes have run by now.
            compile.doLast("cn1SplitOutputCheck", new com.codename1.gradle.tasks.SplitOutputCheck(
                    compile.getDestinationDirectory().getAsFile(), main.getOutput().getClassesDirs()));
        });

        // Kotlin compiles into a directory of its own, before javac. The same two
        // steps run over it, so a Kotlin application is checked and processed like a
        // Java one. Wired by name because the Kotlin plugin's types are not on this
        // plugin's classpath.
        //
        // Each pass processes its own directory, so a registry built from every
        // declaration -- Routes, the *Bootstrap classes, the backend's entry point --
        // is complete only when one language declares that annotation. Declared in
        // both, each pass writes a partial copy at the same path, and
        // cn1SplitOutputCheck fails the build naming it rather than letting one copy
        // win. One pass over both directories is not an option: processing rewrites
        // the classes it reads in place, so the Java pass would have to write
        // Kotlin's classes, and a Kotlin-only edit leaves compileJava up to date
        // with nothing reprocessed.
        // Kotlin's source set already includes the Java directories (and so
        // src/main/android/java and the generated R classes); the Android
        // module's own kotlin/ directory is added to it here.
        // Kotlin Multiplatform sources (cn1:import-kmp-project) are Compose
        // code: they compile against compose-compat (added with the framework,
        // above), which ships in the application like any library, and need
        // the Compose compiler plugin,
        // which only the build script can apply -- it is a Gradle plugin of
        // Kotlin's, versioned with the Kotlin plugin the project chose.
        final File kmpDir = com.codename1.maven.KmpProjectImporter.kmpDir(layout.projectDir());
        if (com.codename1.maven.KmpProjectImporter.isKmpProject(kmpDir)) {
            project.afterEvaluate(p -> {
                if (!p.getPluginManager().hasPlugin(com.codename1.maven.KmpProjectImporter.COMPOSE_GRADLE_PLUGIN)) {
                    throw new org.gradle.api.GradleException(kmpDir + " holds Compose sources, which need the "
                            + "Compose compiler: add id(\"" + com.codename1.maven.KmpProjectImporter.COMPOSE_GRADLE_PLUGIN
                            + "\") version \"<your Kotlin version>\" to the plugins block of "
                            + p.getBuildFile().getName());
                }
            });
        }
        project.getPluginManager().withPlugin("org.jetbrains.kotlin.jvm", kotlin -> {
            Object kotlinSources = ((org.gradle.api.plugins.ExtensionAware) main).getExtensions().findByName("kotlin");
            if (kotlinSources instanceof org.gradle.api.file.SourceDirectorySet) {
                ((org.gradle.api.file.SourceDirectorySet) kotlinSources).srcDir(new File(androidDir, "kotlin"));
                ((org.gradle.api.file.SourceDirectorySet) kotlinSources).srcDir(
                        com.codename1.maven.DesktopSources.kotlinDir(desktopDir));
                for (File d : com.codename1.maven.KmpProjectImporter.kotlinDirs(kmpDir)) {
                    ((org.gradle.api.file.SourceDirectorySet) kotlinSources).srcDir(d);
                }
            }
            // Kotlin's classes are relocated after javac rather than right after
            // Kotlin compiles: they are javac's classpath, and Java calling a
            // relocated Kotlin class would not compile (the relocated runtime is
            // not on that classpath). Rewriting compileKotlin's outputs here makes
            // Gradle rerun it from scratch next time, so javac always sees them as
            // Kotlin wrote them.
            final Provider<File> kotlinDir = project.getTasks().named("compileKotlin")
                    .flatMap(k -> kotlinDestinationProvider(k, layout));
            // Captured outside the action: the configuration cache cannot store a
            // SourceSet, so the action must not reach the classpath through one.
            final org.gradle.api.file.FileCollection compileClasspath = main.getCompileClasspath();
            // Providers, read when the relocation runs: this callback runs as the plugin is
            // applied when the Kotlin plugin came first, before the build script.
            final Provider<File> onClickNames = androidState.map(AppSupport::onClickNamesFile);
            // A module with desktop sources may have no Java source at all,
            // and then javac's pass, which ships the runtimes, never runs:
            // Kotlin's directory ships them instead. An Android module always
            // has Java (its generated R classes), so nothing changes for it.
            final org.gradle.api.file.FileCollection javaSources = desktopProject ? main.getJava().getAsFileTree() : null;
            // That pass is then the whole of javac's, so it is handed what
            // javac's is: the directory its FXML is compiled into, ignored
            // while this action only relocates.
            final Provider<File> fxmlSources = project.provider(
                    () -> new File(layout.buildDir(), "generated/cn1-fxml"));
            // The Swing layer's classes exist only under their relocated
            // names, so Kotlin's classes cannot be checked as Kotlin wrote
            // them (see the compileKotlin actions below): for a module with
            // desktop sources the check runs here instead, after relocation.
            final com.codename1.gradle.tasks.ComplianceAction kotlinCompliance = !desktopProject ? null
                    : new com.codename1.gradle.tasks.ComplianceAction(layout.rootDir(), layout.projectDir(),
                            kotlinDir, project.getName(), compileClasspath, compileArtifacts, complianceProperties)
                            .withBuildDirectory(project.getLayout().getBuildDirectory().getAsFile())
                            .withSiblingClasses(main.getOutput().getClassesDirs());
            registerKotlinRelocation(project.getTasks(), main.getCompileJavaTaskName(), main.getClassesTaskName(),
                    kotlinRelocation(t -> new com.codename1.gradle.tasks.RemapCompatAction(
                            kotlinDir.get(), compileClasspath, onClickNames.get(), true, null)
                            .withDesktopSourceDirectory(desktopDir)
                            .withFxmlSourceDirectory(fxmlSources.get())
                            .shippingWhenEmpty(javaSources).execute(t),
                            kotlinCompliance));
        });
        project.getPluginManager().withPlugin("org.jetbrains.kotlin.jvm", kotlin ->
                project.getTasks().named("compileKotlin").configure(compile -> {
                    compile.getInputs().property("cn1SkipComplianceCheck", skipInput);
                    compile.getInputs().property("cn1DesktopReport", reportInput);
                    processingInputs(compile, layout, userProperties);
                    Provider<File> kotlinClasses = kotlinDestinationProvider(compile, layout);
                    Provider<List<String>> roots = project.provider(() -> sourceRoots(main, layout));
                    // Kotlin's classes are relocated after javac (see below), not
                    // here; this check accepts their unrelocated names, which the
                    // compatibility jar provides. The Swing jar provides none --
                    // it is written under the relocated names -- so a module with
                    // desktop sources is checked by the relocation task instead.
                    if (!desktopProject) {
                        compile.doLast("cn1Compliance", new com.codename1.gradle.tasks.ComplianceAction(
                                layout.rootDir(), layout.projectDir(), kotlinClasses, project.getName(),
                                main.getCompileClasspath(), compileArtifacts, complianceProperties)
                                .withBuildDirectory(project.getLayout().getBuildDirectory().getAsFile())
                                .withPendingJavaSources(main.getJava().getSrcDirs()));
                    }
                    compile.doLast("processCn1Annotations", new ProcessAnnotationsAction(kotlinClasses,
                            stubsDir(layout),
                            layout.projectDir(), layout.settingsFile(), roots, "UTF-8", userProperties,
                            main.getCompileClasspath())
                            .withPendingJavaSources(main.getJava().getSrcDirs())
                            .withSourceEncoding(javaEncoding(project, main)));
                }));

        project.getTasks().register("cn1Compile", t -> {
            t.setGroup(GROUP);
            t.setDescription("Compiles the application and its simulator native code (used by hot reload)");
            t.dependsOn(main.getClassesTaskName(), javase.getClassesTaskName());
        });

        TaskProvider<PrepareSimulatorTask> prepare = project.getTasks().register("prepareSimulator",
                PrepareSimulatorTask.class, t -> {
                    common(t, project, layout, ext, userProperties);
                    t.setDescription("Writes the files the simulator reads at startup");
                    t.getCompileClasspath().from(main.getCompileClasspath());
                    t.getCssCompilerClasspath().from(cssCompiler);
                    t.getSimulatorProperties().set(SimulatorSupport.simulatorPropertiesFile(layout.buildDir()));
                    t.getDescriptor().set(layout.descriptorFile());
                    // The main class and package the descriptor records come from here.
                    t.getInputs().files(layout.settingsFile()).withPropertyName("settingsFile");
                });

        registerSimulator(project, "run", "Runs the application in the Codename One simulator", false,
                layout, main, javase, simulator, prepare, css, ext, userProperties);
        registerSimulator(project, "debug", "Runs the simulator suspended, waiting for a debugger on port 5005", true,
                layout, main, javase, simulator, prepare, css, ext, userProperties);
        // The simulator for an AI agent: MCP served from the first frame, the window
        // never takes the focus. The Maven twin is cn1:agent. On a Linux machine with
        // no display run it under xvfb-run -a.
        registerSimulator(project, "cn1Agent", "Runs the simulator for an AI agent, serving MCP on 127.0.0.1"
                        + " (-Pcn1.mcp.port, default 8765); drive it with the skill's tools/Sim.java", false,
                layout, main, javase, simulator, prepare, css, ext, userProperties);
        final Provider<String> agentPort = project.getProviders().gradleProperty(AgentEnvironment.PORT_PROPERTY)
                .orElse("");
        // Where Sim.java looks (build/cn1-agent.port), not a build output: a tool outside Gradle
        // cannot know where a build script moved the build directory, so this stays put.
        final File agentPortFile = new File(layout.projectDir(), "build" + File.separator + AgentEnvironment.PORT_FILE);
        project.getTasks().named("cn1Agent", JavaExec.class).configure(
                t -> {
                    t.doFirst(new AgentEnvironment(agentPort, agentPortFile));
                    // A port file outliving the simulator points tools/Sim.java at a dead port.
                    // doLast covers a normal exit; the shutdown hook covers Ctrl-C and kill.
                    t.doLast(new DeletePortFile(agentPortFile));
                });

        // cn1:verify's twin: the simulator hidden, the first screen checked in light and
        // dark, portrait and landscape and at the largest text size, a report written to
        // build/cn1-verify. Like cn1Agent it needs a display (xvfb-run -a on Linux).
        registerSimulator(project, VerifyEnvironment.TASK, "Checks the app's first screen in the hidden simulator"
                        + " and writes build/cn1-verify/report.html; fails on errors unless"
                        + " -Pcn1.verify.failOnError=false", false,
                layout, main, javase, simulator, prepare, css, ext, userProperties);
        final File verifyDir = new File(layout.buildDir(), VerifyEnvironment.REPORT_DIR);
        final Provider<Boolean> verifyFailOnError = project.getProviders()
                .gradleProperty(VerifyEnvironment.FAIL_ON_ERROR_PROPERTY).map(Boolean::parseBoolean)
                .orElse(Boolean.TRUE);
        project.getTasks().named(VerifyEnvironment.TASK, JavaExec.class).configure(
                t -> {
                    // The report, not the exit status, says what went wrong.
                    t.setIgnoreExitValue(true);
                    t.doFirst(new VerifyEnvironment(verifyDir));
                    t.doLast(new VerifyReport(verifyDir, verifyFailOnError));
                    t.getOutputs().upToDateWhen(x -> false);
                });

        project.getTasks().register("generateNativeInterfaces",
                NativeInterfacesTask.class, t -> {
                    nativeCommon(t, project, layout, ext, userProperties, main);
                    t.setDescription("Writes implementation stubs for every NativeInterface into src/<platform>/");
                    t.getOnly().set(project.getProviders().gradleProperty("cn1.nativeInterface"));
                    t.getSwift().set(flag(project, "cn1.swift"));
                    t.getKotlin().set(flag(project, "cn1.kotlin"));
                    t.getOverwrite().set(flag(project, "cn1.overwrite"));
                    t.getOutputs().upToDateWhen(x -> false);
                });

        final Provider<BuildQueue> queue = project.getGradle().getSharedServices().registerIfAbsent(
                BuildQueue.NAME, BuildQueue.class, spec -> spec.getMaxParallelUsages().set(1));
        for (String[] target : BUILD_TARGETS) {
            registerBuild(project, target[0], target[1], target[2], target[3], layout, main, javase, framework, ext,
                    userProperties, queue);
        }
        // The generic form, for any target: -Pcodename1.platform=... -Pcodename1.buildTarget=...
        registerBuild(project, "cn1Build", null, null,
                "Runs the build given by -Pcodename1.platform and -Pcodename1.buildTarget",
                layout, main, javase, framework, ext, userProperties, queue);
        // The cloud Steam build: linux-device with the steam.package hint, as cn1:buildSteam sends it.
        registerBuild(project, "buildSteam", "linux", "linux-device",
                "Sends a Steam depot build to the build server",
                layout, main, javase, framework, ext, userProperties.map(given -> {
                    Map<String, String> out = new java.util.LinkedHashMap<String, String>(given);
                    out.put("codename1.arg.steam.package", "true");
                    return out;
                }), queue);

        final File settingsFile = layout.settingsFile();
        final Provider<Map<String, String>> hosted = userProperties.map(
                given -> hostedProperties(given, settingsFile));
        registerBuild(project, WEB_APP_BUILD_TASK, "javascript", "local-javascript",
                "Builds the JavaScript port locally for the backend to host (see backendWebApp)",
                layout, main, javase, framework, ext, hosted, queue);
        // The native Linux executable, built here; -Pcn1.board=rpi5 makes it an
        // embedded cross build, as -Dcn1.board does for the Maven goal. Only
        // codename1.* properties reach the builder, so the board travels as the
        // hints the Maven shortcut sets.
        final Provider<String> board = project.getProviders().gradleProperty(BOARD_PROPERTY)
                .orElse(project.getProviders().systemProperty(BOARD_PROPERTY)).orElse("");
        registerBuild(project, LINUX_LOCAL_BUILD_TASK, "linux", "local-linux-device",
                "Builds the native Linux executable locally (-Pcn1.board=rpi5 for an embedded board)",
                layout, main, javase, framework, ext, userProperties.zip(board, (given, b) -> boardProperties(given, b, settingsFile)), queue);
        // The same build laid out as a Steam depot with its SteamPipe scripts.
        registerBuild(project, STEAM_LOCAL_BUILD_TASK, "linux", "local-steam",
                "Builds the native Linux executable locally as a Steam depot (needs steam.appId)",
                layout, main, javase, framework, ext, userProperties, queue);
        // The bundle is found by looking in the build directory, so one an
        // earlier build left there must not be this build's answer.
        final Provider<File> bundle = project.getLayout().getBuildDirectory()
                .file(project.getName() + ".zip").map(f -> f.getAsFile());
        project.getTasks().named(WEB_APP_BUILD_TASK).configure(t -> t.doFirst(new DeleteStaleBundle(bundle)));
        registerPrototype(project, layout, main, javase, framework, ext, userProperties, queue, bundle);

        final SourceSet test = sourceSets.getByName(SourceSet.TEST_SOURCE_SET_NAME);
        project.getTasks().register("cn1Test", com.codename1.gradle.tasks.Cn1TestTask.class, t -> {
            common(t, project, layout, ext, userProperties);
            t.setGroup("verification");
            t.setDescription("Runs the Codename One unit tests in the simulator's test runner");
            t.dependsOn(test.getClassesTaskName(), javase.getClassesTaskName(), css);
            t.getTestClassesDirectories().from(test.getOutput().getClassesDirs());
            t.getRuntimeClasspath().from(test.getRuntimeClasspath(), javase.getRuntimeClasspath(), simulator,
                    project.getConfigurations().getByName(Cn1libs.configurationName("javase")));
            t.getReportsDirectory().set(new File(layout.buildDir(), "cn1-reports"));
        });

        BackendSupport.registerAddBackend(project, layout);
        ToolSupport.register(project, layout, main, ext, userProperties);
        UpdateSupport.register(project, layout);
    }

    /// `cn1LaunchpadPrototype`: import the design, build the browser app with the prototype's class
    /// as its main class, keep the result. The Maven goal does the three in one.
    private static void registerPrototype(final Project project, final ProjectLayout layout, final SourceSet main,
                                          final SourceSet javase, final Configuration framework,
                                          final CodenameOneExtension ext,
                                          final Provider<Map<String, String>> userProperties,
                                          final Provider<BuildQueue> queue, final Provider<File> bundle) {
        final Provider<String> design = project.getProviders().gradleProperty("cn1.design");
        final Provider<String> name = project.getProviders().gradleProperty("cn1.prototype").orElse("")
                .zip(design.orElse(""), AppSupport::prototypeName);
        project.getTasks().register(PROTOTYPE_IMPORT_TASK, com.codename1.gradle.tasks.ImportPrototypeTask.class, t -> {
            common(t, project, layout, ext, userProperties);
            t.setGroup(null);
            t.setDescription("Imports the design of cn1LaunchpadPrototype");
            t.getToolClasspath().from(project.getConfigurations().getByName("cn1DesignImport"));
            t.getDesign().set(design);
            t.getPrototype().set(name);
            t.getLinks().set(project.getProviders().gradleProperty("cn1.design.links")
                    .map(f -> new File(f).isAbsolute() ? new File(f) : new File(layout.projectDir(), f)));
            t.getOutputs().upToDateWhen(x -> false);
        });
        final java.util.Properties app = AppSettings.read(layout.settingsFile());
        final String appMain = app.getProperty("codename1.mainName");
        final boolean styled = app.getProperty("codename1.cssTheme") != null;
        registerBuild(project, PROTOTYPE_BUILD_TASK, "javascript", "local-javascript",
                "Builds the prototype of cn1LaunchpadPrototype for the browser",
                layout, main, javase, framework, ext, userProperties.zip(name, (given, n) -> {
                    Map<Object, Object> out = new java.util.LinkedHashMap<Object, Object>(given);
                    com.codename1.maven.LaunchpadPrototype.configure(out, n,
                            given.getOrDefault("codename1.mainName", appMain));
                    Map<String, String> settings = new java.util.LinkedHashMap<String, String>();
                    for (Map.Entry<Object, Object> e : out.entrySet()) {
                        settings.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
                    }
                    return settings;
                }), queue);
        project.getTasks().named(PROTOTYPE_BUILD_TASK).configure(t -> {
            t.setGroup(null);
            t.dependsOn(PROTOTYPE_IMPORT_TASK);
            t.doFirst(new DeleteStaleBundle(bundle));
        });
        // The import writes source, stylesheets and images, so whatever reads them waits for it.
        project.getTasks().configureEach(t -> {
            if (!PROTOTYPE_IMPORT_TASK.equals(t.getName())) {
                t.mustRunAfter(PROTOTYPE_IMPORT_TASK);
            }
        });
        project.getTasks().register("cn1LaunchpadPrototype", com.codename1.gradle.tasks.LaunchpadPrototypeTask.class,
                t -> {
                    t.setGroup(GROUP);
                    t.setDescription("Turns a design into a playable prototype for a launch page (-Pcn1.design=FILE,"
                            + " -Pcn1.prototype=NAME)");
                    t.dependsOn(PROTOTYPE_BUILD_TASK);
                    t.getProjectDirectory().set(layout.projectDir());
                    t.getPrototype().set(name);
                    t.getStyled().set(userProperties.map(given -> styled || given.containsKey("codename1.cssTheme")));
                    t.getBundle().set(bundle);
                    t.getOutputs().upToDateWhen(x -> false);
                });
    }

    private static String prototypeName(String asked, String design) {
        try {
            return com.codename1.maven.LaunchpadPrototype.name(asked, design);
        } catch (com.codename1.builders.BuildException e) {
            throw new org.gradle.api.GradleException(e.getMessage(), e);
        }
    }

    private static void registerSimulator(final Project project, String name, String description, final boolean debug,
                                          final ProjectLayout layout, final SourceSet main, final SourceSet javase,
                                          final Configuration simulator,
                                          final TaskProvider<PrepareSimulatorTask> prepare,
                                          final TaskProvider<Cn1CssTask> css, final CodenameOneExtension ext,
                                          final Provider<Map<String, String>> userProperties) {
        project.getTasks().register(name, JavaExec.class, t -> {
            t.setGroup(GROUP);
            t.setDescription(description);
            t.dependsOn(prepare, css, main.getClassesTaskName(), javase.getClassesTaskName());
            t.getMainClass().set(SimulatorSupport.SIMULATOR_MAIN_CLASS);
            // javase's runtime classpath: its output and javaseRuntimeOnly dependencies.
            t.setClasspath(main.getRuntimeClasspath().plus(javase.getRuntimeClasspath()).plus(simulator)
                    .plus(project.getConfigurations().getByName(Cn1libs.configurationName("javase"))));
            t.setWorkingDir(layout.projectDir());
            t.setMaxHeapSize("1024M");
            t.setDebug(debug);
            // Live CSS reload recompiles into the resources the simulator runs from.
            // The cn1libs' stylesheets first, as cn1Css compiled them; a reload from
            // theme.css alone would drop every library style.
            t.getJvmArgumentProviders().add(new CssInputArgument(
                    new File(cssWorkDir(layout), Cn1CssTask.SIMULATOR_INPUTS),
                    layout.themeCss(), layout.projectDir()));
            // Where processResources really put theme.res -- the simulator loads it
            // from there, and a relocated build directory moves it.
            t.getJvmArgumentProviders().add(new SystemPropertyArgument(SimulatorSupport.CSS_OUTPUT_PROPERTY,
                    project.provider(() -> new File(main.getOutput().getResourcesDir(), "theme.res")
                            .getAbsolutePath())));
            t.systemProperty(SimulatorSupport.CSS_MERGE_PROPERTY,
                    new File(cssWorkDir(layout), "theme.css").getAbsolutePath());
            t.getArgumentProviders().add(new MainClassArgument(layout.settingsFile(), userProperties));
            // Hot reload watches and recompiles where the build really keeps the
            // sources and classes, which a sourceSets block or a relocated build
            // directory moves away from the conventional layout.
            t.getJvmArgumentProviders().add(new HotReloadArguments(
                    project.provider(() -> hotReloadRoots(main, layout)),
                    project.provider(() -> main.getJava().getClassesDirectory().get().getAsFile().getAbsolutePath()),
                    project.provider(() -> kotlinClasses(project, layout))));
            // Where the build directory really is: the simulator reads
            // simulator.properties, the classes and the resources from it, and
            // would otherwise look in the conventional build/.
            t.getJvmArgumentProviders().add(new SystemPropertyArgument("cn1.buildDir",
                    project.getLayout().getBuildDirectory().getAsFile().map(File::getAbsolutePath)));
            // Where the CSS really is (codename1.cssDir), which the live CSS
            // watcher must watch; the simulator's own layout cannot know it moved.
            t.systemProperty("cn1.cssDir", layout.cssDir().getAbsolutePath());
            // And the project's Gradle path, which hot reload's build-tool fallback
            // runs cn1Compile under; a build can decouple it from the directory.
            final String gradlePath = project.getPath();
            t.getJvmArgumentProviders().add(new SystemPropertyArgument("cn1.gradleProjectPath",
                    project.provider(() -> gradlePath)));
            // The test recorder saves into the test source set's own directory.
            final SourceSet test = project.getExtensions().getByType(org.gradle.api.plugins.JavaPluginExtension.class)
                    .getSourceSets().getByName(SourceSet.TEST_SOURCE_SET_NAME);
            t.getJvmArgumentProviders().add(new SystemPropertyArgument(SimulatorSupport.TEST_ROOT_PROPERTY,
                    project.provider(() -> ToolSupport.primaryRoot(test.getJava().getSrcDirs(),
                            layout.testSourceDir(), layout).getAbsolutePath())));
            t.getJvmArgumentProviders().add(new SystemPropertyArgument(SimulatorSupport.ENCODING_PROPERTY,
                    javaEncoding(project, main)));
        });
    }

    /// The main source set's own source directories, generated ones under the
    /// build directory left out (the watcher must not recompile on its own
    /// output), plus the CodeRAD views.
    static String hotReloadRoots(SourceSet main, ProjectLayout layout) {
        String build = layout.buildDir().getAbsolutePath() + File.separator;
        StringBuilder sb = new StringBuilder();
        for (String root : ToolSupport.sourceRoots(main)) {
            if (!root.startsWith(build)) {
                sb.append(sb.length() == 0 ? "" : File.pathSeparator).append(root);
            }
        }
        return sb.append(sb.length() == 0 ? "" : File.pathSeparator)
                .append(new File(layout.projectDir(), "src" + File.separator + "main" + File.separator + "rad")
                        .getAbsolutePath()).toString();
    }

    /// compileKotlin's destination, or the conventional one when Kotlin is not
    /// applied.
    static String kotlinClasses(Project project, ProjectLayout layout) {
        org.gradle.api.Task compile = project.getPluginManager().hasPlugin("org.jetbrains.kotlin.jvm")
                ? project.getTasks().findByName("compileKotlin") : null;
        return (compile != null ? kotlinDestination(compile, layout)
                : new File(layout.buildDir(), "classes" + File.separator + "kotlin" + File.separator + "main"))
                .getAbsolutePath();
    }

    /// One `-Dname=value`, the value computed when the task runs.
    static final class SystemPropertyArgument implements org.gradle.process.CommandLineArgumentProvider {
        private final String name;
        private final Provider<String> value;

        SystemPropertyArgument(String name, Provider<String> value) {
            this.name = name;
            this.value = value;
        }

        @Override
        public Iterable<String> asArguments() {
            return Collections.singletonList("-D" + name + "=" + value.get());
        }
    }

    /// The -D arguments behind [SimulatorSupport#SOURCE_ROOTS_PROPERTY].
    static final class HotReloadArguments implements org.gradle.process.CommandLineArgumentProvider {
        private final Provider<String> roots;
        private final Provider<String> javaClasses;
        private final Provider<String> kotlinClasses;

        HotReloadArguments(Provider<String> roots, Provider<String> javaClasses, Provider<String> kotlinClasses) {
            this.roots = roots;
            this.javaClasses = javaClasses;
            this.kotlinClasses = kotlinClasses;
        }

        @Override
        public Iterable<String> asArguments() {
            return java.util.Arrays.asList("-D" + SimulatorSupport.SOURCE_ROOTS_PROPERTY + "=" + roots.get(),
                    "-D" + SimulatorSupport.JAVA_CLASSES_PROPERTY + "=" + javaClasses.get(),
                    "-D" + SimulatorSupport.KOTLIN_CLASSES_PROPERTY + "=" + kotlinClasses.get());
        }
    }

    private static void registerBuild(final Project project, String name, final String platform,
                                      final String buildTarget, String description, final ProjectLayout layout,
                                      final SourceSet main, final SourceSet javase, final Configuration framework,
                                      final CodenameOneExtension ext,
                                      final Provider<Map<String, String>> userProperties,
                                      final Provider<BuildQueue> queue) {
        final Provider<String> platformProvider = platform != null ? project.provider(() -> platform)
                : project.getProviders().gradleProperty("codename1.platform");
        final Provider<String> targetProvider = buildTarget != null ? project.provider(() -> buildTarget)
                : project.getProviders().gradleProperty("codename1.buildTarget");

        TaskProvider<NativeInterfacesTask> verify = project.getTasks().register("verifyNativeInterfaces"
                + name.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + name.substring(1),
                NativeInterfacesTask.class, t -> {
                    nativeCommon(t, project, layout, ext, userProperties, main);
                    t.setGroup(null);
                    t.setDescription("Checks every NativeInterface is implemented for " + name);
                    // Never absent: an absent platform means "generate" to this task, and
                    // cn1Build without -Pcodename1.platform must not write stubs into
                    // src/<platform> before it fails for the missing platform. An empty
                    // one names no platform, so nothing is checked.
                    t.getVerifyPlatform().set(platformProvider.map(AppSupport::nativePlatformOf).orElse(""));
                    t.getSwift().set(false);
                    t.getKotlin().set(false);
                    t.getOverwrite().set(false);
                });

        // The ports this task's target reads, and no others: the build tool does not
        // depend on them, so that a project which only ever runs the simulator or
        // builds in the cloud never downloads one. Nothing resolves this until the
        // task runs. Not transitive -- a port is read as a file, and its pom names the
        // framework jars the project already has.
        final Configuration ports = resolvable(project, "cn1Ports"
                + name.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + name.substring(1),
                "The port jars a local build of " + name + " reads");
        ports.setTransitive(false);
        // At the plugin's version, never the project's: codenameone.version is the
        // framework the application compiles against and may be held behind the
        // plugin, and a builder paired with an older port writes a project that
        // builds and does not start. The Maven plugin resolves them the same way.
        final Provider<String> portVersion = project.provider(PluginInfo::version);
        ports.getDependencies().addAllLater(targetProvider.flatMap(target -> portVersion.map(v -> {
            List<org.gradle.api.artifacts.Dependency> out = new ArrayList<org.gradle.api.artifacts.Dependency>();
            for (String port : com.codename1.maven.AppBuilder.portArtifacts(target)) {
                int colon = port.indexOf(':');
                out.add(project.getDependencies().create(PluginInfo.GROUP + ":"
                        + (colon < 0 ? port : port.substring(0, colon)) + ":" + v
                        + (colon < 0 ? "" : ":" + port.substring(colon + 1))));
            }
            return out;
        })).orElse(Collections.<org.gradle.api.artifacts.Dependency>emptyList()));

        // Data only an application that uses SpellChecker needs. Not an input: the task
        // reads these files only when the builder has found the class in the application,
        // so no other build ever resolves -- or downloads -- them.
        final Configuration onDemand = resolvable(project, "cn1OnDemand"
                + name.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + name.substring(1),
                "Artifacts a local build of " + name + " fetches only when the application needs them");
        onDemand.setTransitive(false);
        onDemand.getDependencies().addAllLater(targetProvider.flatMap(target -> portVersion.map(v -> {
            List<org.gradle.api.artifacts.Dependency> out = new ArrayList<org.gradle.api.artifacts.Dependency>();
            if (!com.codename1.maven.AppBuilder.portArtifacts(target).isEmpty()) {
                out.add(project.getDependencies().create(PluginInfo.GROUP + ":"
                        + com.codename1.maven.AppBuilder.SPELLCHECK_DICTIONARIES + ":" + v));
            }
            return out;
        })).orElse(Collections.<org.gradle.api.artifacts.Dependency>emptyList()));

        project.getTasks().register(name, Cn1BuildTask.class, t -> {
            common(t, project, layout, ext, userProperties);
            t.setGroup(BUILD_GROUP);
            t.setDescription(description);
            // The simulator code only for a JVM target, which is the only upload
            // that carries it: a broken src/javase must not stop an iOS build.
            t.dependsOn(main.getClassesTaskName(), verify, platformProvider.<Object>map(
                    p -> "javase".equals(p) ? javase.getClassesTaskName() : Collections.emptyList())
                    .orElse(Collections.emptyList()));
            t.usesService(queue);
            t.getPlatform().set(platformProvider);
            t.getBuildTarget().set(targetProvider);
            t.getAutomated().set(project.getProviders().gradleProperty("automated").map(Boolean::parseBoolean)
                    .orElse(Boolean.FALSE));
            t.getStageOnly().set(project.getProviders().gradleProperty("codename1.stageOnly")
                    .map(Boolean::parseBoolean).orElse(Boolean.FALSE));
            t.getOpen().set(ext.getOpenGeneratedProjects());
            t.getFrameworkJars().from(framework);
            t.getPortJars().from(ports);
            t.getOnDemandJars().from(onDemand);
            // Resolve after build-script configuration, including Kotlin and added/generated roots.
            t.getSourceRoots().set(project.provider(() -> sourceRoots(main, layout)));
            t.getFinalName().set(project.getName());
            t.getGroupId().set(project.provider(() -> String.valueOf(project.getGroup())));
            // A Maven platform module declares codename1.projectPlatform, and the
            // build runs only in the module whose platform matches. A Gradle
            // project is every platform at once, so each build task says which.
            t.getProjectProperties().set(platformProvider.map(
                    p -> Collections.singletonMap("codename1.projectPlatform", p)));

            ConfigurableFileCollection upload = t.getUploadClasspath();
            upload.from(main.getOutput());
            upload.from(platformProvider.map(p -> platformSources(layout, p, javase)));
            upload.from(project.getConfigurations().getByName(main.getRuntimeClasspathConfigurationName()));
            final Configuration runtime = project.getConfigurations().getByName(main.getRuntimeClasspathConfigurationName());
            Provider<Set<ResolvedArtifactResult>> runtimeArtifacts = runtime.getIncoming()
                    .artifactView(v -> v.setLenient(true)).getArtifacts().getResolvedArtifacts();
            Provider<List<String>> encoded = runtimeArtifacts.map(set -> encode(set, "compile"));
            // Each platform's cn1lib jars, looked up here rather than inside the
            // lambdas: a lambda holding the Project cannot be stored in the
            // configuration cache, which has to store these unevaluated when a
            // dependency is a project of this build (cn1lib(project(":maps"))).
            final Map<String, org.gradle.api.file.FileCollection> platformFiles =
                    new java.util.HashMap<String, org.gradle.api.file.FileCollection>();
            final Map<String, Provider<List<String>>> platformArtifacts =
                    new java.util.HashMap<String, Provider<List<String>>>();
            for (String id : Cn1libs.PLATFORMS) {
                Configuration c = project.getConfigurations().findByName(Cn1libs.configurationName(id));
                if (c != null) {
                    platformFiles.put(id, c.getIncoming().getFiles());
                    platformArtifacts.put(id, c.getIncoming().artifactView(v -> v.setLenient(true)).getArtifacts()
                            .getResolvedArtifacts().map(set -> encode(set, "compile")));
                }
            }
            final Provider<List<String>> none = project.provider(Collections::<String>emptyList);
            upload.from(platformProvider.map(p -> platformFiles.containsKey(p)
                    ? platformFiles.get(p) : Collections.emptyList()));
            t.getArtifacts().set(encoded.zip(platformProvider.flatMap(p -> platformArtifacts.containsKey(p)
                    ? platformArtifacts.get(p) : none), (list, extra) -> {
                        List<String> all = new ArrayList<String>(list);
                        all.addAll(extra);
                        return all;
                    }));
        });
    }

    /// The platform's own sources that ride the upload: the simulator's
    /// compiled native code for the JVM targets, the native source directory
    /// (as resources, exactly as Maven packages a platform module) otherwise.
    private static Object platformSources(ProjectLayout layout, String platform, SourceSet javase) {
        if ("javase".equals(platform)) {
            // Its runtime classpath: the compiled simulator code and what
            // javaseImplementation declares (a converted Ant project's native/javase
            // jars among them).
            return javase.getRuntimeClasspath();
        }
        NativePlatform p = NativePlatform.fromId(platform);
        if (p == null) {
            return Collections.emptyList();
        }
        // The directories whether or not they exist yet. Asking here would be
        // answered once and cached with the configuration, so a directory that
        // generateNativeInterfaces creates later would never reach the upload; the
        // engine skips a classpath element that does not exist. Beside the native
        // sources, the platform's resources -- a Maven platform module's
        // src/main/resources, which the conversion moves to src/<platform>/resources.
        // The Maven plugin uploads the same pair when common builds a platform
        // that has no module of its own.
        return layout.platformUploadDirs(p);
    }

    /// The native platform whose implementations a build platform needs; the
    /// JVM desktop targets use the simulator's.
    static String nativePlatformOf(String platform) {
        return platform;
    }

    /// The encoding the source set's javac reads sources in: its
    /// `options.encoding`, which [ProjectSupport] defaults to UTF-8.
    ///
    /// A plain provider, not one mapped from the task: that would carry a
    /// dependency on compileJava, and opening Settings must not need the
    /// sources to compile.
    static Provider<String> javaEncoding(Project project, SourceSet main) {
        final String name = main.getCompileJavaTaskName();
        return project.provider(() -> {
            String encoding = project.getTasks().named(name, JavaCompile.class).get().getOptions().getEncoding();
            return encoding == null ? "UTF-8" : encoding;
        });
    }

    /// `skipComplianceCheck` as given with -P or -D, or null.
    static String skipComplianceCheck(Project project) {
        Object skip = project.findProperty("skipComplianceCheck");
        return skip != null ? String.valueOf(skip)
                : project.getProviders().systemProperty("skipComplianceCheck").getOrNull();
    }

    /// `src/main/unity`: a Unity project's `Assets` and `ProjectSettings`.
    static File unitySourceDir(ProjectLayout layout) {
        return new File(layout.projectDir(), "src" + File.separator + "main" + File.separator + "unity");
    }

    /// Unity compatibility: `compileUnity` and everything that makes its
    /// output part of the application. Registered for every application and
    /// skipped without a Unity project, as `compileAndroidRes` is without an
    /// Android one -- except for the one build after a project was deleted,
    /// in which it removes that project's output. Only a project that has one
    /// gets the runtime, the tools and the reference assemblies as
    /// dependencies, so no other build resolves them.
    ///
    /// The runtime is an `implementation` dependency, not `compileOnly` like
    /// the Android compatibility jar: nothing copies it into the application's
    /// classes, so it has to reach the upload as the library it is.
    static TaskProvider<com.codename1.gradle.tasks.CompileUnityTask> registerUnity(final Project project,
            final ProjectLayout layout, final CodenameOneExtension ext,
            final Provider<Map<String, String>> userProperties, final SourceSet main) {
        final Provider<String> version = ext.getVersion();
        final File unityDir = unitySourceDir(layout);
        final Configuration tools = resolvable(project, "cn1UnityTools",
                "The C# translator and scene compiler, for src/main/unity");
        final Configuration references = resolvable(project, "cn1UnityReferences",
                "The assemblies the C# scripts in src/main/unity compile against");
        references.setTransitive(false);
        if (com.codename1.maven.UnityProjectBuilder.isUnityProject(unityDir)) {
            addFramework(project, "implementation", version, com.codename1.maven.UnityProjectBuilder.RUNTIME_ARTIFACT);
            addFramework(project, tools.getName(), version, com.codename1.maven.UnityProjectBuilder.TOOL_ARTIFACT);
            project.getDependencies().addProvider(references.getName(), version.map(v -> PluginInfo.GROUP + ":"
                    + com.codename1.maven.UnityProjectBuilder.RUNTIME_ARTIFACT + ":" + v + ":"
                    + com.codename1.maven.UnityProjectBuilder.REFERENCES_CLASSIFIER));
        }
        final java.util.Properties settings = AppSettings.read(layout.settingsFile());
        // The configuration, not the source set's classpath: the latter is about
        // to include this task's own output, and reading it here would make the
        // task depend on itself.
        final org.gradle.api.file.FileCollection runtime = project.getConfigurations()
                .getByName(main.getCompileClasspathConfigurationName())
                .filter(f -> com.codename1.gradle.tasks.CompileUnityTask.isRuntimeJar(f.getName()));
        TaskProvider<com.codename1.gradle.tasks.CompileUnityTask> unity = project.getTasks().register(
                "compileUnity", com.codename1.gradle.tasks.CompileUnityTask.class, t -> {
                    common(t, project, layout, ext, userProperties);
                    t.setDescription("Compiles the Unity project in src/main/unity: C# scripts to classes, scenes to Java");
                    t.getUnityDirectory().set(unityDir);
                    t.getSources().from(new File(unityDir, "Assets"), new File(unityDir, "ProjectSettings"));
                    t.getRuntimeJar().from(runtime);
                    t.getReferencesJar().from(references);
                    t.getToolClasspath().from(tools);
                    t.getMainPackage().set(settings.getProperty("codename1.packageName"));
                    t.getMainClass().set(settings.getProperty("codename1.mainName"));
                    t.getSourceRoots().from(layout.javaSourceDir(), new File(layout.projectDir(), "src/main/kotlin"));
                    // -P, or -D as the Maven build takes it and the error for a
                    // missing SDK suggests.
                    t.getDotnet().set(project.getProviders().gradleProperty(
                            com.codename1.maven.UnityProjectBuilder.DOTNET_PROPERTY).orElse(
                            project.getProviders().systemProperty(
                                    com.codename1.maven.UnityProjectBuilder.DOTNET_PROPERTY)));
                    t.getOutputDirectory().set(new File(layout.buildDir(), "generated/sources/cn1-unity"));
                    t.getClassesDirectory().set(new File(layout.buildDir(), "cn1-unity/classes"));
                    t.getStateDirectory().set(new File(layout.buildDir(), "cn1-unity/state"));
                    // Not the project's presence alone: a project deleted since
                    // the last build left generated sources and classes in
                    // directories the main source set compiles and packages,
                    // and a skipped task never removes them. The task itself is
                    // asked, through the argument, so the spec holds no
                    // reference to the task for the configuration cache to keep.
                    t.onlyIf(x -> ((com.codename1.gradle.tasks.CompileUnityTask) x).hasWork());
                });
        main.getJava().srcDir(unity.flatMap(com.codename1.gradle.tasks.CompileUnityTask::getOutputDirectory));
        // Providers of the task's output, so whatever reads them waits for it.
        Provider<org.gradle.api.file.Directory> classes = unity.flatMap(
                com.codename1.gradle.tasks.CompileUnityTask::getClassesDirectory);
        main.getOutput().dir(classes);
        main.setCompileClasspath(main.getCompileClasspath().plus(project.files(classes)));
        return unity;
    }

    /// `src/main/flutter`.
    static File flutterSourceDir(ProjectLayout layout) {
        return new File(layout.projectDir(), "src" + File.separator + "main" + File.separator + "flutter");
    }

    /// `transcodeFlutter`, for an application with `src/main/flutter`: the
    /// Dart sources become a main source root and their flattened assets a
    /// directory of the main output. The runtime is an `implementation`
    /// dependency, added here as it is for Unity, at the plugin's own version.
    /// The generated package is the `cn1.flutter.package` Gradle property (or
    /// `-D` system property), as the Maven goal reads it.
    static void registerFlutter(final Project project, final ProjectLayout layout, final CodenameOneExtension ext,
            final Provider<Map<String, String>> userProperties, final SourceSet main) {
        final File flutterDir = flutterSourceDir(layout);
        if (com.codename1.maven.FlutterProjectBuilder.isFlutterProject(flutterDir)) {
            addFramework(project, "implementation", ext.getVersion(),
                    com.codename1.maven.FlutterProjectBuilder.RUNTIME_ARTIFACT);
        }
        // The configuration, not the source set's classpath, which is about to
        // include this task's own output.
        final org.gradle.api.file.FileCollection stubs = project.getConfigurations()
                .getByName(main.getCompileClasspathConfigurationName());
        TaskProvider<com.codename1.gradle.tasks.TranscodeFlutterTask> flutter = project.getTasks().register(
                "transcodeFlutter", com.codename1.gradle.tasks.TranscodeFlutterTask.class, t -> {
                    common(t, project, layout, ext, userProperties);
                    t.setDescription("Transpiles the Flutter/Dart sources in src/main/flutter to Java");
                    t.getFlutterDirectory().set(flutterDir);
                    t.getStubClasspath().from(stubs);
                    // The application's own Java roots: every root of the main
                    // source set outside the build directory, and Kotlin's.
                    // Roots other tasks generate are left out -- reading them
                    // would need a dependency on each of those tasks, this
                    // one's own output among them, and generated SVG, GUI or
                    // Unity code never names a Flutter plugin pack.
                    t.getJavaSourceRoots().from(project.provider(() -> {
                        List<File> roots = new ArrayList<File>();
                        // Canonical: a build directory reached through a symlink
                        // (/tmp and /private/tmp on macOS) is still the same one.
                        String build = layout.buildDir().getCanonicalPath() + File.separator;
                        for (File dir : main.getJava().getSrcDirs()) {
                            if (!dir.getCanonicalPath().startsWith(build)) {
                                roots.add(dir);
                            }
                        }
                        roots.add(new File(layout.projectDir(), "src" + File.separator + "main"
                                + File.separator + "kotlin"));
                        return roots;
                    }));
                    t.getPackageName().set(project.getProviders().gradleProperty("cn1.flutter.package")
                            .orElse(project.getProviders().systemProperty("cn1.flutter.package"))
                            .orElse(com.codename1.maven.FlutterProjectBuilder.DEFAULT_PACKAGE));
                    t.getOutputDirectory().set(new File(layout.buildDir(), "generated" + File.separator + "sources"
                            + File.separator + "cn1-flutter"));
                    t.getAssetsDirectory().set(new File(layout.buildDir(), "cn1-flutter/resources"));
                    t.getStateDirectory().set(new File(layout.buildDir(), "cn1-flutter/state"));
                    // The task itself is asked, through the argument, so the
                    // spec holds no reference to it for the configuration cache.
                    t.onlyIf(x -> ((com.codename1.gradle.tasks.TranscodeFlutterTask) x).hasWork());
                });
        main.getJava().srcDir(flutter.flatMap(com.codename1.gradle.tasks.TranscodeFlutterTask::getOutputDirectory));
        main.getOutput().dir(flutter.flatMap(com.codename1.gradle.tasks.TranscodeFlutterTask::getAssetsDirectory));
    }

    /// `generateGuiSources`, whose generated views are a main source root. An
    /// application's and a cn1lib's alike: a library's own views extend the
    /// `Abstract*` classes it generates, exactly as an application's do.
    static void registerGuiSources(final Project project, final ProjectLayout layout, final CodenameOneExtension ext,
                                   final Provider<Map<String, String>> userProperties, SourceSet main) {
        TaskProvider<com.codename1.gradle.tasks.GenerateGuiSourcesTask> gui = project.getTasks().register(
                "generateGuiSources", com.codename1.gradle.tasks.GenerateGuiSourcesTask.class, t -> {
                    common(t, project, layout, ext, userProperties);
                    t.setDescription("Generates sources from GUI builder XML and CodeRAD view templates");
                    t.getSources().from(layout.guiBuilderDir(), layout.radViewsDir());
                    // The legacy GUI builder writes its Java into a source directory;
                    // the one the source set compiles, which sourceSets can move.
                    t.getJavaSourceDir().set(project.provider(
                            () -> ToolSupport.primaryJavaRoot(main, layout).getAbsolutePath()));
                    // The simulator's hot reload regenerates views into the same place.
                    t.getRadOutputDirectory().set(new File(layout.buildDir(), "generated-sources/rad-views"));
                });
        main.getJava().srcDir(gui.flatMap(com.codename1.gradle.tasks.GenerateGuiSourcesTask::getRadOutputDirectory));
    }

    /// Where the annotation processors write generated stub sources. Asked for
    /// inside the compile tasks' configuration, after the build script has had
    /// its say about the build directory.
    /// The `android:onClick` names compileAndroidRes writes. The task hands
    /// `androidState` to [com.codename1.maven.AndroidResourceRunner] as its build
    /// directory, and the runner nests its files under that, so the path comes
    /// from the runner rather than being rebuilt here.
    static File onClickNamesFile(File androidState) {
        return com.codename1.maven.AndroidResourceRunner.onClickNamesFile(androidState);
    }

    static File stubsDir(ProjectLayout layout) {
        return new File(layout.buildDir(), "generated/sources/cn1-annotations");
    }

    static void common(com.codename1.gradle.tasks.Cn1Task t, Project project, ProjectLayout layout,
                       CodenameOneExtension ext, Provider<Map<String, String>> userProperties) {
        if (t.getGroup() == null) {
            t.setGroup(GROUP);
        }
        t.getRootDirectory().set(layout.rootDir());
        t.getProjectDirectory().set(layout.projectDir());
        t.getBuildDirectory().set(project.getLayout().getBuildDirectory());
        t.getKind().set(layout.kind().name());
        t.getUserProperties().set(userProperties);
        t.getCodenameOneVersion().set(ext.getVersion());
        t.getCssDirectory().set(layout.cssDir());
    }

    private static void nativeCommon(NativeInterfacesTask t, Project project, ProjectLayout layout,
                                     CodenameOneExtension ext, Provider<Map<String, String>> userProperties,
                                     SourceSet main) {
        common(t, project, layout, ext, userProperties);
        t.dependsOn(main.getClassesTaskName());
        t.getClassesDirectories().from(main.getOutput().getClassesDirs());
        t.getCompileClasspath().from(main.getCompileClasspath());
    }

    private static Provider<Boolean> flag(Project project, String name) {
        return project.getProviders().gradleProperty(name).map(v -> v.isEmpty() || Boolean.parseBoolean(v))
                .orElse(Boolean.FALSE);
    }

    static Configuration resolvable(Project project, String name, String description) {
        return project.getConfigurations().create(name, c -> {
            c.setCanBeResolved(true);
            c.setCanBeConsumed(false);
            c.setDescription(description);
        });
    }

    /// [#kotlinDestination(org.gradle.api.Task, ProjectLayout)], lazily: the task's own
    /// `destinationDirectory` provider, which follows a build script that sets
    /// it after the plugin configured the task.
    /// Relocates Kotlin's classes in a task of its own, after javac. Not an
    /// action of `compileJava`: javac's classpath is compared by ABI, so a
    /// Kotlin change to method bodies alone -- or no change at all, since the
    /// previous relocation makes `compileKotlin` rerun and write its classes
    /// unrelocated again -- leaves `compileJava` up to date, its actions never
    /// run, and the packaged Kotlin classes keep their `android/` names. This
    /// task declares no outputs, so it runs on every build, as the Maven
    /// build relocates on every build; relocating classes already relocated
    /// changes nothing. It finalizes `compileJava`, so javac and its
    /// processing always see the classes as Kotlin wrote them, and `classes`
    /// (which every Codename One task depends on) waits for it.
    static TaskProvider<org.gradle.api.Task> registerKotlinRelocation(org.gradle.api.tasks.TaskContainer tasks,
            String compileJavaName, String classesName, org.gradle.api.Action<? super org.gradle.api.Task> remap) {
        TaskProvider<org.gradle.api.Task> relocate = tasks.register("cn1RemapAndroidKotlin", t -> {
            t.setDescription("Relocates Kotlin's classes onto the compatibility runtimes");
            t.dependsOn("compileKotlin");
            t.mustRunAfter(compileJavaName);
            t.doLast(remap);
        });
        tasks.named(compileJavaName).configure(javac -> javac.finalizedBy(relocate));
        tasks.named(classesName).configure(classes -> classes.dependsOn(relocate));
        return relocate;
    }

    /// What the Kotlin relocation task does: relocates Kotlin's classes, then,
    /// when `compliance` is given, checks them. In that order, which is the
    /// only one the Swing layer allows -- its API exists nowhere under the
    /// names an application is compiled against.
    static org.gradle.api.Action<org.gradle.api.Task> kotlinRelocation(
            final org.gradle.api.Action<? super org.gradle.api.Task> remap,
            final org.gradle.api.Action<? super org.gradle.api.Task> compliance) {
        return t -> {
            remap.execute(t);
            if (compliance != null) {
                compliance.execute(t);
            }
        };
    }

    static Provider<File> kotlinDestinationProvider(final org.gradle.api.Task compile, final ProjectLayout layout) {
        try {
            Object dir = compile.getClass().getMethod("getDestinationDirectory").invoke(compile);
            if (dir instanceof org.gradle.api.file.DirectoryProperty) {
                return ((org.gradle.api.file.DirectoryProperty) dir).getAsFile();
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            compile.getLogger().info("cn1: " + compile.getPath() + " did not report its destination: " + ex);
        }
        return compile.getProject().provider(() -> kotlinDestination(compile, layout));
    }

    /// Where a Kotlin compile task writes its classes: the task's own
    /// `destinationDirectory`, which follows a relocated build directory, read by
    /// reflection because the Kotlin plugin's types are not on this plugin's
    /// classpath. The conventional path only if the task will not say.
    static File kotlinDestination(org.gradle.api.Task compile, ProjectLayout layout) {
        try {
            Object dir = compile.getClass().getMethod("getDestinationDirectory").invoke(compile);
            if (dir instanceof org.gradle.api.file.DirectoryProperty) {
                return ((org.gradle.api.file.DirectoryProperty) dir).get().getAsFile();
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            compile.getLogger().info("cn1: " + compile.getPath() + " did not report its destination: " + ex);
        }
        return new File(layout.buildDir(), "classes" + File.separator + "kotlin" + File.separator + "main");
    }

    /// What the annotation processors read besides the compiled classes: the
    /// codename1.* overrides and the settings file -- its mainName and
    /// packageName pick the entry point the manifest is stamped for. As inputs,
    /// changing either reruns the compile and so the processing.
    ///
    /// The migration scripts are read by them as well, and compiled into
    /// `cn1app.ClientMigrations` or `cn1app.BackendMigrations`. Without them
    /// here, a change to nothing but a script left the compile up to date, and
    /// the application was built with the schema of before.
    static void processingInputs(org.gradle.api.Task compile, ProjectLayout layout,
                                 Provider<Map<String, String>> userProperties) {
        compile.getInputs().property("cn1UserProperties", userProperties);
        compile.getInputs().files(layout.settingsFile()).withPropertyName("cn1Settings")
                .withPathSensitivity(org.gradle.api.tasks.PathSensitivity.RELATIVE);
        // files(), not dir(): most projects have neither directory.
        compile.getInputs().files(new File(layout.projectDir(), CLIENT_MIGRATIONS),
                new File(layout.projectDir(), BACKEND_MIGRATIONS)).withPropertyName("cn1Migrations")
                .withPathSensitivity(org.gradle.api.tasks.PathSensitivity.RELATIVE);
    }

    /// Where `MigrationGenerator` reads an application's scripts.
    static final String CLIENT_MIGRATIONS = "src/main/db/migration";

    /// Where `MigrationGenerator` reads a backend's scripts.
    static final String BACKEND_MIGRATIONS = "src/main/resources/db/migration";

    /// The main source set's source directories, as the build really has them:
    /// Java's and, with the Kotlin plugin, Kotlin's -- including any a build
    /// script added. The processors use them to tell live classes from stale
    /// output, so a directory missing here makes its classes look orphaned.
    static List<String> sourceRoots(SourceSet main, ProjectLayout layout) {
        java.util.LinkedHashSet<String> roots = new java.util.LinkedHashSet<String>();
        roots.add(layout.javaSourceDir().getAbsolutePath());
        for (File dir : main.getJava().getSrcDirs()) {
            roots.add(dir.getAbsolutePath());
        }
        Object kotlin = main.getExtensions().findByName("kotlin");
        if (kotlin instanceof org.gradle.api.file.SourceDirectorySet) {
            for (File dir : ((org.gradle.api.file.SourceDirectorySet) kotlin).getSrcDirs()) {
                roots.add(dir.getAbsolutePath());
            }
        } else {
            roots.add(new File(layout.projectDir(), "src/main/kotlin").getAbsolutePath());
        }
        return new ArrayList<String>(roots);
    }

    /// Gradle property naming the Python source directory, relative to the
    /// project directory or absolute. Unset, it is `src/main/python`. The
    /// `cn1` command of the `codenameone` pip package sets it, because its
    /// projects keep their modules in a Python-style `src/` beside
    /// `pyproject.toml` while the Gradle build it generates lives in `.cn1/`.
    static final String PYTHON_SOURCE_DIR_PROPERTY = "codename1.python.sourceDir";

    static File pythonDirectory(Project project, ProjectLayout layout) {
        return pythonDirectory(project.findProperty(PYTHON_SOURCE_DIR_PROPERTY), layout.projectDir());
    }

    /// Gradle property naming the Java source directory Python imports from
    /// and C extension stubs are written to; `src/main/java` when unset.
    static final String PYTHON_JAVA_DIR_PROPERTY = "codename1.python.javaDir";

    static File pythonJavaDirectory(Object configured, File projectDir) {
        File dir = ProjectSupport.configuredDirectory(configured, projectDir);
        return dir != null ? dir : new File(projectDir, "src/main/java");
    }

    static File pythonDirectory(Object configured, File projectDir) {
        File dir = ProjectSupport.configuredDirectory(configured, projectDir);
        return dir != null ? dir : new File(projectDir, "src/main/python");
    }

    /// Python: src/main/python transpiles to Java the main source set
    /// compiles, against codenameone-python-runtime, which only a project with
    /// Python sources gets as a dependency. An application and a backend or
    /// command-line tool alike; the transpiler reads the project's own class
    /// path, so a backend's program imports the backend's Java classes.
    static void registerPython(Project project, ProjectLayout layout, CodenameOneExtension ext,
                               Provider<Map<String, String>> userProperties, SourceSet main) {
        final File pythonDir = pythonDirectory(project, layout);
        if (com.codename1.maven.PythonProjectBuilder.isPythonProject(pythonDir)) {
            addFramework(project, "implementation", ext.getVersion(),
                    com.codename1.maven.PythonProjectBuilder.RUNTIME_ARTIFACT);
        }
        final java.util.Properties pythonSettings = AppSettings.read(layout.settingsFile());
        final String pythonMain = pythonSettings
                .getProperty(com.codename1.maven.PythonProjectImporter.MAIN_MODULE_SETTING);
        final String pythonStack = pythonSettings
                .getProperty(com.codename1.maven.PythonProjectBuilder.VIRTUAL_THREAD_STACK_HINT);
        // The Java the Python imports, and where stubs for C extension modules
        // are written: src/main/java, or (codename1.python.javaDir) the java/
        // beside a pip package project's src/, which the build adds as a source
        // root of its own. One directory for both, so a stub the resolver writes
        // is one the transpiler compiles before reading the Python that imports it.
        final File pythonJavaDir = pythonJavaDirectory(project.findProperty(PYTHON_JAVA_DIR_PROPERTY),
                layout.projectDir());
        TaskProvider<com.codename1.gradle.tasks.TranspilePythonTask> python = project.getTasks().register(
                "transpilePython", com.codename1.gradle.tasks.TranspilePythonTask.class, t -> {
                    common(t, project, layout, ext, userProperties);
                    t.setDescription("Transpiles the Python sources in " + pythonDir.getPath() + " to Java");
                    t.getPythonDirectory().set(pythonDir);
                    // Every file: a data file beside a module ships in cn1python.dat.
                    t.getSources().from(project.fileTree(pythonDir));
                    t.getSources().from(project.fileTree(new File(pythonDir.getParentFile(),
                            com.codename1.maven.PythonPackageResolver.PACKAGES_DIR)));
                    if (pythonMain != null) {
                        t.getMainModule().set(pythonMain);
                    }
                    if (pythonStack != null) {
                        t.getVirtualThreadStack().set(pythonStack);
                    }
                    t.getJavaClassPath().from(project.getConfigurations().getByName("compileClasspath"));
                    t.getOutputDirectory().set(new File(layout.buildDir(), "generated/sources/cn1-python"));
                    File javaDir = pythonJavaDir;
                    t.getJavaSourceDirectory().set(javaDir);
                    t.getJavaSources().from(project.fileTree(javaDir, f -> f.include("**/*.java")));
                    // And the tests beside it: the builder keeps what their
                    // string literals name (PythonProjectBuilder.javaNames),
                    // so a test-only change must run the transpile again.
                    File srcDir = javaDir.getParentFile() == null ? null : javaDir.getParentFile().getParentFile();
                    if (srcDir != null) {
                        t.getJavaSources().from(project.fileTree(new File(srcDir, "test/java"),
                                f -> f.include("**/*.java")));
                    }
                    t.getJavaImportsDirectory().set(new File(layout.buildDir(), "cn1-python-java-imports"));
                    t.getPackageDataDirectory().set(new File(layout.buildDir(), "cn1-python-resources"));
                });
        final File pythonParent = pythonDir.getAbsoluteFile().getParentFile();
        final Object pythonIndex = project.findProperty("codename1.python.index");
        project.getTasks().register("resolvePythonPackages",
                com.codename1.gradle.tasks.ResolvePythonPackagesTask.class, t -> {
                    common(t, project, layout, ext, userProperties);
                    t.setDescription("Downloads the PyPI packages pyproject.toml and requirements.txt beside "
                            + pythonDir.getPath() + " depend on");
                    t.getPyproject().set(new File(pythonParent, "pyproject.toml"));
                    t.getRequirementsFile().set(new File(pythonParent, "requirements.txt"));
                    t.getPackagesDirectory().set(new File(pythonParent,
                            com.codename1.maven.PythonPackageResolver.PACKAGES_DIR));
                    t.getJavaStubDirectory().set(pythonJavaDir);
                    if (pythonIndex != null) {
                        t.getIndex().set(pythonIndex.toString());
                    }
                });
        main.getJava().srcDir(python.flatMap(com.codename1.gradle.tasks.TranspilePythonTask::getOutputDirectory));
        main.getResources().srcDir(python.flatMap(com.codename1.gradle.tasks.TranspilePythonTask::getPackageDataDirectory));
    }

    /// The javac annotation processor that writes the source a project compiles
    /// against, such as the builder of each record entity. It is the plugin's
    /// own version, not the framework's: it depends on nothing, and a project
    /// may pin a framework released before the processor existed.
    static void addProcessor(Project project) {
        project.getDependencies().add("annotationProcessor",
                PluginInfo.GROUP + ":codenameone-annotation-processor:" + PluginInfo.version());
    }

    static void addFramework(Project project, String configuration, Provider<String> version, String... artifactIds) {
        for (final String artifactId : artifactIds) {
            project.getDependencies().addProvider(configuration,
                    version.map(v -> PluginInfo.GROUP + ":" + artifactId + ":" + v));
        }
    }

    static List<String> encode(Set<ResolvedArtifactResult> set, String scope) {
        List<String> out = new ArrayList<String>();
        for (ResolvedArtifactResult r : set) {
            String e = GradleHostFactory.encode(r, scope);
            if (e != null) {
                out.add(e);
            }
        }
        return out;
    }

    private static List<String> cssBundles(Set<ResolvedArtifactResult> set) {
        List<String> out = new ArrayList<String>();
        for (String e : encode(set, "compile")) {
            com.codename1.build.BuildArtifact a = GradleHostFactory.decode(e);
            if (a != null && "cn1css".equals(a.getClassifier())) {
                out.add(e);
            }
        }
        return out;
    }

    private static List<File> filesOf(Set<ResolvedArtifactResult> set, boolean cssOnly) {
        List<File> out = new ArrayList<File>();
        for (ResolvedArtifactResult r : set) {
            if (!cssOnly || r.getFile().getName().endsWith("-cn1css.zip")) {
                out.add(r.getFile());
            }
        }
        return out;
    }

    /// The simulator's one argument: the application's main class, from the
    /// effective settings so a `-Pcodename1.mainName` override is honoured.
    /// cn1Css's work directory, which the simulator reads its CSS inputs from.
    static File cssWorkDir(ProjectLayout layout) {
        return new File(layout.buildDir(), "css");
    }

    /// Where cn1Css writes. Read when a task is configured, never when the plugin is
    /// applied: the build script, which runs after that, can move the build directory
    /// (`layout.buildDirectory.set(file("out"))`), and a path taken earlier writes into
    /// the old one.
    static File cssOutputDir(ProjectLayout layout) {
        return new File(layout.buildDir(), "generated/resources/cn1-css");
    }

    /// The simulator's live CSS reload inputs: what cn1Css recorded when it ran,
    /// else the application's theme.css alone (CSS switched off, so no list).
    static final class CssInputArgument implements org.gradle.process.CommandLineArgumentProvider {
        private final File recorded;
        private final File themeCss;
        private final File projectDir;

        CssInputArgument(File recorded, File themeCss, File projectDir) {
            this.recorded = recorded;
            this.themeCss = themeCss;
            this.projectDir = projectDir;
        }

        @Override
        public Iterable<String> asArguments() {
            String inputs = themeCss.getAbsolutePath();
            if (recorded.isFile()) {
                try {
                    String listed = new String(java.nio.file.Files.readAllBytes(recorded.toPath()),
                            java.nio.charset.StandardCharsets.UTF_8).trim();
                    if (!listed.isEmpty()) {
                        // Recorded relative to the project (it is a cached output).
                        StringBuilder sb = new StringBuilder();
                        for (String path : listed.split(",")) {
                            File f = new File(path);
                            sb.append(sb.length() == 0 ? "" : ",")
                                    .append((f.isAbsolute() ? f : new File(projectDir, path)).getAbsolutePath());
                        }
                        inputs = sb.toString();
                    }
                } catch (java.io.IOException ignored) {
                    // Falls back to the application's own stylesheet.
                }
            }
            return Collections.singletonList("-D" + SimulatorSupport.CSS_INPUT_PROPERTY + "=" + inputs);
        }
    }

    /// The build properties of a browser build a backend will host.
    ///
    /// The JavaScript build sends cross-origin requests through a proxy servlet
    /// it expects beside the page. A backend is not a servlet container and has
    /// no such path, and an app talking to the server that hosts it is
    /// same-origin and never proxied anyway -- so the build is told not to wire
    /// one in, unless the project has chosen for itself: on the command line, in
    /// `codenameone { buildHints }` or in its settings file.
    /// `given` with the hints `cn1.board` stands for: the board, and
    /// `linux.embedded` unless the command line or the settings already say.
    static Map<String, String> boardProperties(Map<String, String> given, String board, File settingsFile) {
        if (board == null || board.trim().isEmpty()) {
            return given;
        }
        Map<String, String> out = new java.util.LinkedHashMap<String, String>(given);
        out.put("codename1.arg.linux.embedded.board", board.trim());
        if (!out.containsKey("codename1.arg.linux.embedded") && !settingsDeclare(settingsFile, "codename1.arg.linux.embedded")) {
            out.put("codename1.arg.linux.embedded", "true");
        }
        return out;
    }

    private static boolean settingsDeclare(File settingsFile, String key) {
        java.util.Properties p = new java.util.Properties();
        if (settingsFile.isFile()) {
            try (java.io.InputStream in = new java.io.FileInputStream(settingsFile)) {
                p.load(in);
            } catch (java.io.IOException ignored) {
                // An unreadable settings file declares nothing; the build reports it.
            }
        }
        return p.getProperty(key) != null;
    }

    static Map<String, String> hostedProperties(Map<String, String> given, File settingsFile) {
        Map<String, String> out = new java.util.LinkedHashMap<String, String>(given);
        try {
            if (!out.containsKey("codename1.arg.javascript.inject_proxy")
                    && !out.containsKey("codename1.arg.javascript.proxy.url")
                    && !com.codename1.maven.BackendWebApp.choosesProxy(settingsFile)) {
                out.put("codename1.arg.javascript.inject_proxy", "false");
            }
        } catch (com.codename1.build.BuildExecutionException ex) {
            throw new org.gradle.api.GradleException(ex.getMessage(), ex);
        }
        return out;
    }

    /// Deletes the port file cn1Agent wrote once the simulator has exited.
    static final class DeletePortFile implements org.gradle.api.Action<org.gradle.api.Task> {
        private final File portFile;

        DeletePortFile(File portFile) {
            this.portFile = portFile;
        }

        @Override
        public void execute(org.gradle.api.Task task) {
            if (portFile.exists() && !portFile.delete()) {
                task.getLogger().info("Could not delete " + portFile);
            }
        }
    }

    /// Picks the agent's MCP port -- 8765, or a free one when something else holds
    /// it and none was asked for -- hands it to the simulator through the
    /// environment, and records it where tools/Sim.java looks.
    static final class AgentEnvironment implements org.gradle.api.Action<org.gradle.api.Task> {
        static final String PORT_PROPERTY = "cn1.mcp.port";
        static final String PORT_FILE = "cn1-agent.port";
        static final int DEFAULT_PORT = 8765;
        private final Provider<String> requested;
        private final File portFile;

        AgentEnvironment(Provider<String> requested, File portFile) {
            this.requested = requested;
            this.portFile = portFile;
        }

        @Override
        public void execute(org.gradle.api.Task task) {
            String asked = requested.get().trim();
            int port;
            try {
                port = asked.isEmpty() ? DEFAULT_PORT : Integer.parseInt(asked);
            } catch (NumberFormatException ex) {
                throw new org.gradle.api.GradleException("-P" + PORT_PROPERTY + " must be a port number, not \""
                        + asked + "\"", ex);
            }
            if (!portFree(port)) {
                if (!asked.isEmpty()) {
                    throw new org.gradle.api.GradleException("Port " + port
                            + " is already in use on 127.0.0.1; pass another -P" + PORT_PROPERTY);
                }
                int chosen = freePort();
                task.getLogger().warn("Port " + port + " is in use by another process; using " + chosen + " instead.");
                port = chosen;
            }
            File dir = portFile.getParentFile();
            try {
                if (!dir.isDirectory() && !dir.mkdirs()) {
                    throw new java.io.IOException("cannot create " + dir);
                }
                java.nio.file.Files.write(portFile.toPath(),
                        String.valueOf(port).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            } catch (java.io.IOException ex) {
                task.getLogger().warn("Could not write " + portFile + ": " + ex.getMessage());
            }
            final File written = portFile;
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                if (written.exists() && !written.delete()) {
                    written.deleteOnExit();
                }
            }, "cn1-agent-port-file"));
            JavaExec exec = (JavaExec) task;
            exec.environment("CN1_MCP_PORT", String.valueOf(port));
            exec.environment("CN1_AGENT_BACKGROUND", "1");
            // -Pcn1.agent.hidden=true: no window at all, everything still renders.
            Object hiddenProp = task.getProject().findProperty("cn1.agent.hidden");
            if (hiddenProp != null && "true".equalsIgnoreCase(String.valueOf(hiddenProp).trim())) {
                exec.environment("CN1_SIMULATOR_HIDDEN", "1");
            }
            // -Pcn1.agent.locale=he: the app in that language, with empty storage of its own
            // (-Pcn1.agent.freshStorage=false keeps the developer's); the simulator applies both.
            Object localeProp = task.getProject().findProperty("cn1.agent.locale");
            if (localeProp != null && String.valueOf(localeProp).trim().length() > 0) {
                exec.environment("CN1_SIMULATOR_LOCALE", String.valueOf(localeProp).trim());
            }
            Object freshProp = task.getProject().findProperty("cn1.agent.freshStorage");
            if (freshProp != null && String.valueOf(freshProp).trim().length() > 0) {
                exec.environment("CN1_SIMULATOR_FRESH_STORAGE", String.valueOf(freshProp).trim());
            }
            task.getLogger().lifecycle("[cn1.mcp] agent mode: the simulator will serve MCP on 127.0.0.1:" + port);
        }

        static boolean portFree(int port) {
            try (java.net.ServerSocket s = new java.net.ServerSocket(port, 1,
                    java.net.InetAddress.getByName("127.0.0.1"))) {
                return s.getLocalPort() == port;
            } catch (java.io.IOException ex) {
                return false;
            }
        }

        static int freePort() {
            try (java.net.ServerSocket s = new java.net.ServerSocket(0, 1,
                    java.net.InetAddress.getByName("127.0.0.1"))) {
                return s.getLocalPort();
            } catch (java.io.IOException ex) {
                throw new org.gradle.api.GradleException("Could not find a free loopback port", ex);
            }
        }
    }

    /// Starts cn1Verify's simulator hidden, in agent mode on a port of its own (it
    /// may run beside a cn1Agent session, whose port file it leaves alone), with
    /// `CN1_VERIFY_DIR` set so the simulator verifies its first form, writes the
    /// report there and exits. A previous report is deleted first, so a run that
    /// writes none cannot be read as passing.
    static final class VerifyEnvironment implements org.gradle.api.Action<org.gradle.api.Task> {
        static final String TASK = "cn1Verify";
        static final String REPORT_DIR = "cn1-verify";
        static final String FAIL_ON_ERROR_PROPERTY = "cn1.verify.failOnError";
        private final File reportDir;

        VerifyEnvironment(File reportDir) {
            this.reportDir = reportDir;
        }

        @Override
        public void execute(org.gradle.api.Task task) {
            File json = new File(reportDir, "report.json");
            if (json.exists() && !json.delete()) {
                throw new org.gradle.api.GradleException("Could not delete the previous " + json);
            }
            int port = AgentEnvironment.portFree(AgentEnvironment.DEFAULT_PORT) ? AgentEnvironment.DEFAULT_PORT
                    : AgentEnvironment.freePort();
            JavaExec exec = (JavaExec) task;
            exec.environment("CN1_MCP_PORT", String.valueOf(port));
            exec.environment("CN1_AGENT_BACKGROUND", "1");
            exec.environment("CN1_SIMULATOR_HIDDEN", "1");
            exec.environment("CN1_VERIFY_DIR", reportDir.getAbsolutePath());
        }
    }

    /// Reads the report cn1Verify's simulator wrote and fails the task on errors,
    /// unless `-Pcn1.verify.failOnError=false`, as `cn1:verify` does.
    static final class VerifyReport implements org.gradle.api.Action<org.gradle.api.Task> {
        private final File reportDir;
        private final Provider<Boolean> failOnError;

        VerifyReport(File reportDir, Provider<Boolean> failOnError) {
            this.reportDir = reportDir;
            this.failOnError = failOnError;
        }

        @Override
        public void execute(org.gradle.api.Task task) {
            File json = new File(reportDir, "report.json");
            String report;
            try {
                report = new String(java.nio.file.Files.readAllBytes(json.toPath()),
                        java.nio.charset.StandardCharsets.UTF_8);
            } catch (java.io.IOException ex) {
                throw new org.gradle.api.GradleException("The simulator wrote no report (" + json
                        + "); see its output above.", ex);
            }
            String summary = summarize(report, new File(reportDir, "report.html"), failOnError.get());
            task.getLogger().lifecycle(VerifyEnvironment.TASK + ": " + summary);
        }

        /// The line the task logs, or a GradleException when the report fails the build.
        static String summarize(String report, File html, boolean failOnError) {
            // A failure report is an object whose only key is "failed"; a clean report can
            // hold the word anywhere in app text, so only its first key counts.
            if (report.trim().matches("(?s)\\{\\s*\"failed\"\\s*:.*")) {
                throw new org.gradle.api.GradleException(VerifyEnvironment.TASK + " could not run: " + report);
            }
            int errors = count(report, "errors");
            int warnings = count(report, "warnings");
            String summary = errors + " error(s), " + warnings + " warning(s); report: " + html;
            if (errors > 0 && failOnError) {
                throw new org.gradle.api.GradleException(VerifyEnvironment.TASK + " found " + summary);
            }
            return summary;
        }

        static int count(String json, String key) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"" + key + "\"\\s*:\\s*(\\d+)")
                    .matcher(json);
            return m.find() ? Integer.parseInt(m.group(1)) : 0;
        }
    }

    /// Removes the bundle a previous browser build wrote, before the next one
    /// runs: a build that then writes none leaves none to be mistaken for its own.
    static final class DeleteStaleBundle implements org.gradle.api.Action<org.gradle.api.Task> {
        private final Provider<File> bundle;

        DeleteStaleBundle(Provider<File> bundle) {
            this.bundle = bundle;
        }

        @Override
        public void execute(org.gradle.api.Task task) {
            File stale = bundle.get();
            if (stale.isFile() && !stale.delete()) {
                throw new org.gradle.api.GradleException("Could not remove the earlier browser build " + stale);
            }
        }
    }

    static final class MainClassArgument implements org.gradle.process.CommandLineArgumentProvider {
        private final File settingsFile;
        private final Provider<Map<String, String>> userProperties;

        MainClassArgument(File settingsFile, Provider<Map<String, String>> userProperties) {
            this.settingsFile = settingsFile;
            this.userProperties = userProperties;
        }

        @Override
        public Iterable<String> asArguments() {
            java.util.Properties p = new java.util.Properties();
            if (settingsFile.isFile()) {
                try (java.io.InputStream in = new java.io.FileInputStream(settingsFile)) {
                    p.load(in);
                } catch (java.io.IOException ignored) {
                    // The simulator reports a missing main class itself.
                }
            }
            for (Map.Entry<String, String> e : userProperties.get().entrySet()) {
                p.setProperty(e.getKey(), e.getValue());
            }
            String main = p.getProperty("codename1.mainName", "").trim();
            String pkg = p.getProperty("codename1.packageName", "").trim();
            return Collections.singletonList(pkg.isEmpty() ? main : pkg + "." + main);
        }
    }

    /// Matches the directories directly inside the desktop resource root, so
    /// that the main resources leave everything nested in it alone: those
    /// resources ship under flat names the relocation step writes. A class of
    /// its own rather than a lambda so that the configuration cache can store
    /// it.
    static final class NestedDesktopResources
            implements org.gradle.api.specs.Spec<org.gradle.api.file.FileTreeElement>, java.io.Serializable {
        private static final long serialVersionUID = 1L;
        private final File root;

        NestedDesktopResources(File root) {
            this.root = root;
        }

        @Override
        public boolean isSatisfiedBy(org.gradle.api.file.FileTreeElement element) {
            if (!element.isDirectory()) {
                return false;
            }
            File parent = element.getFile().getAbsoluteFile().getParentFile();
            return root.equals(parent);
        }
    }

    /// Leaves out a project resource at a path the CSS compile also wrote, so
    /// the CSS compile's copy is the one processResources ships (see the
    /// call site).
    static final class CssOutputWins implements org.gradle.api.Action<org.gradle.api.file.FileCopyDetails> {
        private final File cssOutput;

        CssOutputWins(File cssOutput) {
            this.cssOutput = cssOutput;
        }

        static void install(org.gradle.language.jvm.tasks.ProcessResources task, File cssOutput) {
            // eachFile returns the task, for chaining; what it does is add the action.
            task.eachFile(new CssOutputWins(cssOutput));
        }

        @Override
        public void execute(org.gradle.api.file.FileCopyDetails details) {
            if (shadowedByCss(details.getFile(), details.getRelativePath().getPathString(), cssOutput)) {
                details.exclude();
            }
        }

        /// Whether `source`, copied to `relativePath`, is a file of some other
        /// resource directory that the CSS compile also wrote into `cssOutput`.
        static boolean shadowedByCss(File source, String relativePath, File cssOutput) {
            java.nio.file.Path out = cssOutput.toPath().toAbsolutePath().normalize();
            return !source.toPath().toAbsolutePath().normalize().startsWith(out)
                    && new File(cssOutput, relativePath).isFile();
        }
    }
}
