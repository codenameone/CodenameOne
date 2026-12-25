/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.maven;


import com.codename1.build.BuildArtifact;
import com.codename1.build.BuildExecutionException;
import com.codename1.build.BuildFailureException;
import com.codename1.build.Log;
import com.codename1.build.ProjectHost;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import com.codename1.maven.annotations.AnnotatedClass;
import com.codename1.maven.annotations.ClassScanner;
import com.codename1.maven.annotations.ProcessingException;
import com.codename1.maven.annotations.ProcessorContext;
import com.codename1.maven.annotations.JavaSourceCompiler;
import com.codename1.maven.processors.OrmAnnotationProcessor;
import com.codename1.maven.processors.RestControllerAnnotationProcessor;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Translates a backend module to C and compiles it to a native binary:
 * `mvn cn1:backend-package`.
 *
 * The counterpart to {@link BackendRunMojo}. That one runs the module on this JVM
 * in a couple of seconds and is what a developer uses; this one produces the
 * artifact that deploys -- a single executable with no runtime to install, which
 * is what makes a scratch container the size of the binary and a Lambda cold start
 * a process exec.
 *
 * What it does, in order:
 *
 * 1. Compiles the native backend runtime at Java 8 against its JavaAPI, then the
 *    application at its configured Java level. Checks application bytecode against
 *    the native API so unavailable host-JDK calls fail before translation.
 * 2. Runs the translator over the result, with the runtime's C sources already in
 *    the source root -- they have to be there BEFORE it runs, because a native's
 *    Java method is kept alive by its C symbol being present.
 * 3. Compiles the generated C, either with the host compiler or, for a named
 *    Linux target, in a container.
 *
 * The compiler flags are not negotiable and are documented at the call site:
 * generated C relies on wrapping arithmetic, and clang -O3 miscompiles it without
 * them.
 */
public class BackendPackager {

    /// The build tool's answers about the project.
    protected final ProjectHost host;

    /// A packager for the backend `host` describes.
    public BackendPackager(ProjectHost host) {
        this.host = host;
    }

    protected Log getLog() {
        return host.log();
    }

    /// The entry point, when the module names one.
    protected String mainClass;
    /// Where the binary goes; defaults to the build directory.
    protected File output;
    /// A Linux cross-compile target, musl-x86_64 or musl-arm64; null for this machine.
    protected String target;
    /// The musl sysroot a [target] links against; null for
    /// ~/.codenameone/sysroot/<target>. vm/backend/tools/musl-sysroot.sh builds one.
    protected File sysroot;
    /// The JDK to compile and translate with.
    protected String jdkHome;
    /// The JDK 8 this used to require; still honoured.
    protected String jdk8Home;
    /// Extra C compiler flags.
    protected String cflags;
    /// Link the bundled SQLite engine.
    protected boolean sqlite = true;
    /// Make a failed cast throw.
    protected boolean checkedCasts = true;
    /// Whether the binary carries the development MCP tools; see [#devTools(boolean)].
    protected boolean devTools;

    protected String applicationSource = "8";
    protected String applicationTarget = "8";
    protected String applicationRelease;
    protected List<String> applicationCompilerOptions = new ArrayList<String>();

    protected List<File> applicationGeneratedSources = new ArrayList<File>();

    /// Prior javac source output, regenerated by processors during native compilation.
    public BackendPackager generatedSources(List<File> directories) {
        applicationGeneratedSources = new ArrayList<File>(directories);
        return this;
    }

    public BackendPackager compilerOptions(List<String> options) {
        applicationCompilerOptions = new ArrayList<String>(options);
        return this;
    }

    /// The application's compiler settings, independent of the Java 8 runtime.
    public BackendPackager javaLevel(String source, String target, String release) {
        applicationSource = source == null || source.trim().isEmpty() ? "8" : source.trim();
        applicationTarget = target == null || target.trim().isEmpty() ? applicationSource : target.trim();
        applicationRelease = release == null || release.trim().isEmpty() ? null : release.trim();
        return this;
    }

    /// Sets [mainClass].
    public BackendPackager mainClass(String v) {
        this.mainClass = v;
        return this;
    }

    /// Sets [output].
    public BackendPackager output(File v) {
        this.output = v;
        return this;
    }

    /// Sets [target].
    public BackendPackager target(String v) {
        this.target = v;
        return this;
    }

    /// Sets [sysroot].
    public BackendPackager sysroot(File v) {
        this.sysroot = v;
        return this;
    }

    /// Sets [jdkHome] and [jdk8Home].
    public BackendPackager jdk(String jdkHome, String jdk8Home) {
        this.jdkHome = jdkHome;
        this.jdk8Home = jdk8Home;
        return this;
    }

    /// Sets [cflags].
    public BackendPackager cflags(String v) {
        this.cflags = v;
        return this;
    }

    /// Sets [sqlite].
    public BackendPackager sqlite(boolean v) {
        this.sqlite = v;
        return this;
    }

    /// Whether the packaged server carries the development MCP tools. Off by
    /// default: they read the database and call the server on an agent's
    /// behalf, and a production binary should not contain them at all -- not
    /// merely have them switched off. The JVM run has them.
    public BackendPackager devTools(boolean v) {
        this.devTools = v;
        return this;
    }

    /// Sets [checkedCasts].
    public BackendPackager checkedCasts(boolean v) {
        this.checkedCasts = v;
        return this;
    }

    /// The name the binary gets by default: the module's artifact id.
    protected String binaryName() {
        return host.finalName();
    }

    /// Where the build tool put the module's processed resources.
    protected File processedResourcesDirectory() {
        return host.outputDirectory();
    }

    /// Further processed-resource directories whose files are compiled into the
    /// server over the module's own, in order: a later one wins on the same path.
    /// The compiled-test packager adds the test output directory, so a test's
    /// `getResourceAsStream` answers natively what it answers on the JVM, where
    /// test resources are on the class path ahead of the main ones.
    protected List<File> additionalResourceDirectories() {
        return java.util.Collections.emptyList();
    }

    /// Whether the module declares resources at all, for the warning when none
    /// were processed.
    protected boolean declaresResources() {
        return true;
    }

    /// The encoding the module's sources are written in; see the Maven
    /// plugin's override, which reads the compiler plugin's configuration.
    protected String sourceEncoding() {
        String property = host.projectProperties() == null ? null
                : host.projectProperties().getProperty("project.build.sourceEncoding");
        if (property != null && property.trim().length() > 0) {
            return property.trim();
        }
        return "UTF-8";
    }

    /// Resolves `groupId:artifactId:version:classifier`.
    protected File resolve(String groupId, String artifactId, String version, String classifier)
            throws BuildExecutionException {
        File f = host.getJar(groupId, artifactId, classifier);
        if (f == null) {
            throw new BuildExecutionException("Could not resolve " + groupId + ":"
                    + artifactId + ":" + version + ":" + classifier);
        }
        return f;
    }

    /// Builds the binary and returns where it went.
    public File execute() throws BuildExecutionException {
        File jdk = resolveJdk();
        File work = new File(host.buildDirectory().getPath(), "cn1-backend");
        File classes = new File(work, "classes");
        File javaApi = new File(work, "javaapi-classes");
        File runtimeSources = new File(work, "runtime-src");
        File nativeSources = new File(work, "native");
        File translated = new File(work, "translated");
        File dependencyClasses = new File(work, "dependency-classes");
        // Emptied, not just created. Every one of these is derived, and nothing here
        // removes a file that stopped being produced: a renamed or deleted source
        // left its old .class behind, the translator still read it, and even
        // requireMainClass accepted a main class the module no longer had -- so the
        // package that came out was the previous implementation. Rebuilding from
        // clean costs nothing, since neither the javac nor the clang pass below was
        // ever incremental.
        emptyDirs(classes, javaApi, runtimeSources, nativeSources, translated,
                dependencyClasses);
        mkdirs(work, classes, javaApi, runtimeSources, nativeSources, translated,
                dependencyClasses);

        // The version of the runtime THIS MODULE compiles against, not the
        // module's own: the sources handed to the translator have to be the same
        // ones behind the classes the developer just built against, or the local
        // run and the deployed binary are different programs.
        String runtimeVersion = backendRuntimeVersion();
        File runtimeJar = resolve("com.codenameone", "codenameone-backend",
                runtimeVersion, "parparvm-sources");
        unzip(runtimeJar, runtimeSources, nativeSources);
        File parparvmBundle = resolve("com.codenameone", "codenameone-parparvm",
                runtimeVersion, "bundle");
        File bundleDir = new File(work, "parparvm");
        mkdirs(bundleDir);
        unzip(parparvmBundle, bundleDir, null);
        File compilerJar = new File(bundleDir, "parparvm-compiler.jar");
        File javaApiJar = new File(bundleDir, "parparvm-java-api.jar");
        if (!compilerJar.isFile() || !javaApiJar.isFile()) {
            throw new BuildExecutionException("The ParparVM bundle is missing its "
                    + "compiler or JavaAPI jar: " + parparvmBundle);
        }
        unzip(javaApiJar, javaApi, null);

        prepareSources(work, runtimeVersion);
        compile(jdk, javaApi, runtimeSources, classes);
        // Backend libraries are wired as the module's own classes, exactly as
        // process-annotations does on the JVM; see BackendLibraries.
        try {
            BackendLibraries.merge(compileClasspathWithoutRuntime(), classes);
        } catch (IOException ex) {
            throw new BuildExecutionException("Could not merge the backend libraries: "
                    + ex.getMessage(), ex);
        }
        // Generated code stays at Java 8, but its compiler must be able to read
        // the application's newer class files (including when Maven runs on 8).
        boolean generated = false;
        try (JavaSourceCompiler.CompilerScope ignored = JavaSourceCompiler.useJdk(jdk)) {
            generateControllers(classes, work);
            afterGenerate(jdk, javaApi, classes, work);
            generated = true;
        } finally {
            // After the rewrites above, failed or not; see AnnotationProcessing.run.
            try {
                BackendLibraries.restamp(classes);
            } catch (IOException ex) {
                if (generated) {
                    throw new BuildExecutionException("Could not record the merged backend "
                            + "libraries: " + ex.getMessage(), ex);
                }
            }
        }
        requireMainClass(classes);
        translate(jdk, compilerJar, javaApi, classes, nativeSources, translated,
                dependencyClasses);
        File binary = binaryFile();
        link(translated, binary);
        afterLink(binary);
        return binary;
    }

    // ---- Where a packager built on this one adds to the steps above. ----
    // BackendTestPackager uses them to compile a module's tests into the same
    // translation and run the binary that comes out.

    /// Source trees compiled beside the module's and the runtime's.
    private final List<File> extraSources = new ArrayList<File>();

    /// Adds a source tree to the compile.
    protected void addSources(File dir) {
        extraSources.add(dir);
    }

    /// Before the compile, with the runtime version resolved: unpack more sources
    /// here and add them with [#addSources].
    protected void prepareSources(File work, String runtimeVersion) throws BuildExecutionException {
    }

    /// After the routers and the wiring are generated into `classes`, before the
    /// translator reads it.
    protected void afterGenerate(File jdk, File javaApi, File classes, File work)
            throws BuildExecutionException {
    }

    /// Where the binary goes.
    protected File binaryFile() {
        return output != null ? output
                : new File(host.buildDirectory().getPath(), binaryName());
    }

    /// After the binary is linked.
    protected void afterLink(File binary) throws BuildExecutionException {
        getLog().info("built " + binary);
    }

    /**
     * Compiles the module's sources and the runtime's against the JavaAPI as the
     * BOOTCLASSPATH. See the class comment for why that matters.
     */
    /**
     * The module's application.properties as on disk, which the processors read
     * as the compile-time pass gave it to them -- the Python source directory
     * among them -- or empty.
     */
    private Properties moduleSettings() {
        Properties p = new Properties();
        File f = new File(host.baseDir(), "application.properties");
        if (f.isFile()) {
            try (java.io.InputStream in = new java.io.FileInputStream(f)) {
                p.load(in);
            } catch (IOException err) {
                getLog().warn("Could not read " + f + ": " + err.getMessage());
            }
        }
        return p;
    }

    /**
     * Generates the routers and the bootstrap for this module's `@RestController`
     * classes, into the directory this goal has just compiled into.
     *
     * Not left to the `process-annotations` goal, which writes into Maven's
     * target/classes: that is a different build, made against a JDK rather than
     * against the backend's class library, and the translator never reads it. A
     * router generated there would be absent from the binary while looking present
     * in the project. Generating into the tree that is about to be translated is
     * what makes the wiring real.
     *
     * Sets mainClass to the generated bootstrap when the module did not name one.
     */
    private void generateControllers(File classes, File work) throws BuildExecutionException {
        Map<String, AnnotatedClass> index;
        try {
            index = ClassScanner.scan(classes);
        } catch (ProcessingException err) {
            throw new BuildExecutionException("Could not scan the compiled backend classes: "
                    + err.getMessage(), err);
        }
        RestControllerAnnotationProcessor processor = new RestControllerAnnotationProcessor();
        processor.setDevTools(devTools);
        ProcessorContext ctx = new ProcessorContext(classes, new File(work, "stubs"), index,
                getLog(), host.baseDir(), moduleSettings(), mainClass,
                java.util.Collections.<String>emptyList(), "UTF-8",
                compileClasspathWithoutRuntime());
        // THE ENTITIES FIRST, into this same tree.
        //
        // The entry point generated below references cn1app.BackendDaoBootstrap
        // whenever the module has an @Entity, because that reference is the only
        // thing that keeps the generated daos in the binary -- the translator
        // drops a class nothing names. This goal empties and rebuilds its own
        // class tree and never copies Maven's target/classes into it, so a dao
        // generated by the process-annotations goal is not here: without this
        // pass the entry point names a class that does not exist and packaging
        // fails at its own javac, on any project that has both an entity and a
        // controller.
        //
        // The flavour is forced because the classpath cannot answer for it here;
        // see OrmAnnotationProcessor#setBackendFlavour.
        OrmAnnotationProcessor entities;
        try {
            entities = generateEntities(ctx, index);
        } catch (ProcessingException err) {
            throw new BuildExecutionException("Could not process @Entity: "
                    + err.getMessage(), err);
        }
        // Re-scanned, so the controller pass sees the daos and the bootstrap the
        // pass above just wrote. hasGeneratedDaos() reads this index.
        try {
            index = ClassScanner.scan(classes);
        } catch (ProcessingException err) {
            throw new BuildExecutionException("Could not re-scan the backend classes after "
                    + "generating the entity daos: " + err.getMessage(), err);
        }
        // The @Command classes next, before the controllers, in the order the
        // processor services file runs them: the controller pass reads what this
        // one records to fold the commands into its entry point, and a module with
        // commands and no controller takes this pass's CliApplication as its own.
        com.codename1.maven.processors.CommandAnnotationProcessor commands =
                new com.codename1.maven.processors.CommandAnnotationProcessor();
        // Forced for the reason the entity flavour is: see setBackendModule.
        commands.setBackendModule(true);
        try {
            commands.start(ctx);
            AnnotationProcessing.offer(commands, index.values(), ctx);
            commands.finish(ctx);
        } catch (ProcessingException err) {
            throw new BuildExecutionException("Could not process @Command: "
                    + err.getMessage(), err);
        }
        try {
            processor.start(ctx);
            AnnotationProcessing.offer(processor, index.values(), ctx);
            // finish() runs the bean pass -- the wiring, the rewritten classes and
            // the classes generated beside them -- into this same tree.
            processor.finish(ctx);
            entities.enhance(ctx);
        } catch (ProcessingException err) {
            throw new BuildExecutionException("Could not process @RestController: "
                    + err.getMessage(), err);
        }
        if (ctx.hasErrors()) {
            StringBuilder sb = new StringBuilder("The backend's annotations could not be processed:");
            for (ProcessorContext.ProcessingError e : ctx.getErrors()) {
                sb.append("\n  ").append(e);
            }
            throw new BuildExecutionException(sb.toString());
        }
        // Written into the tree, as the process-annotations goal writes them into
        // target/classes: the compiled test run reads the wiring record back.
        for (Map.Entry<String, byte[]> resource : ctx.getEmittedResources().entrySet()) {
            File file = new File(classes, resource.getKey());
            try {
                java.nio.file.Files.createDirectories(file.getParentFile().toPath());
                java.nio.file.Files.write(file.toPath(), resource.getValue());
            } catch (IOException err) {
                throw new BuildExecutionException("Could not write " + file + ": "
                        + err.getMessage(), err);
            }
        }
        byte[] generated = ctx.getEmittedResources()
                .get(RestControllerAnnotationProcessor.MAIN_CLASS_RESOURCE);
        if (generated == null) {
            return;
        }
        String name;
        try {
            name = new String(generated, "UTF-8").trim();
        } catch (java.io.UnsupportedEncodingException err) {
            throw new BuildExecutionException("UTF-8 is required of every JDK", err);
        }
        if (mainClass == null || mainClass.length() == 0) {
            mainClass = name;
            getLog().info("cn1: entry point " + name + ", generated from the module's annotations");
        }
    }

    /// The pass over the entities, the migrations and what goes with them. Answers
    /// the processor, which has more to do once the beans are there.
    static OrmAnnotationProcessor generateEntities(ProcessorContext ctx, Map<String, AnnotatedClass> index)
            throws ProcessingException {
        OrmAnnotationProcessor entities = new OrmAnnotationProcessor();
        entities.setBackendFlavour(true);
        entities.start(ctx);
        AnnotationProcessing.offer(entities, index.values(), ctx);
        entities.finish(ctx);
        return entities;
    }

    /**
     * Name a missing entry point
     * here so it does not become an unexplained translator failure.
     */
    private void requireMainClass(File classes) throws BuildFailureException {
        if (mainClass == null || mainClass.length() == 0) {
            throw new BuildFailureException("No entry point: set <mainClass>, or annotate "
                    + "a class with @RestController or @Command and let the entry point be generated "
                    + "from it");
        }
        if (new File(classes, mainClass.replace('.', '/') + ".class").isFile()) {
            return;
        }
        throw new BuildFailureException("The main class " + mainClass + " was not "
                + "produced by the backend compile. This goal compiles the module's "
                + "Java sources and takes its compiled Kotlin classes; build the module "
                + "(mvn package) before packaging it, so that a Kotlin entry point exists");
    }

    protected void compile(File jdk, File javaApi, File runtimeSources, File classes)
            throws BuildExecutionException, BuildFailureException {
        embedResources(runtimeSources);
        List<String> runtime = new ArrayList<String>();
        collectJava(runtimeSources, runtime);
        for (File extra : extraSources) {
            collectJava(extra, runtime);
        }
        List<String> dependencies = compileClasspathWithoutRuntime();
        compileSources(jdk, javaApi, classes, runtime, dependencies, "8", "8", null,
                "compile the backend runtime", java.util.Collections.singletonList("-proc:none"));

        List<String> application = new ArrayList<String>();
        for (String root : host.compileSourceRoots()) {
            collectJava(new File(root), application);
        }
        application = recompilationInputs(application, applicationGeneratedSources, applicationCompilerOptions);
        File applicationClasses = new File(classes.getParentFile(), "application-classes");
        emptyDirs(applicationClasses);
        mkdirs(applicationClasses);
        // Kotlin's classes are staged FIRST and are on the class path of the Java
        // compile, so Java sources of the same module can use Kotlin types (the
        // module's own build compiled them in that order too).
        int kotlin = stageKotlinClasses(kotlinClassesDirectories(), applicationClasses);
        if (kotlin > 0) {
            getLog().info("cn1: staged " + kotlin + " Kotlin class(es) from the module's build");
        }
        List<String> classpath = new ArrayList<String>();
        classpath.add(classes.getAbsolutePath());
        if (kotlin > 0) {
            classpath.add(applicationClasses.getAbsolutePath());
        }
        classpath.addAll(dependencies);
        compileSources(jdk, javaApi, applicationClasses, application, classpath,
                applicationSource, applicationTarget, applicationRelease, "compile the backend application", applicationCompilerOptions);
        if (kotlin > 0) {
            rejectJavaOverKotlin(kotlinClassesDirectories(), applicationClasses);
        }
        rejectRuntimeClassCollisions(applicationClasses, classes);
        checkApplication(applicationClasses, javaApi, classpath);
        try {
            org.apache.commons.io.FileUtils.copyDirectory(applicationClasses, classes);
        } catch (IOException ex) {
            throw new BuildExecutionException("Could not stage the backend application", ex);
        }
        stageResources(classes);
    }

    /// Where the module's build wrote its Kotlin classes. Maven's kotlin plugin
    /// writes into the module's output directory; Gradle's into a directory of
    /// its own, which the Gradle packager adds.
    protected List<File> kotlinClassesDirectories() {
        return java.util.Collections.singletonList(host.outputDirectory());
    }

    /// Copies every class compiled from a `.kt` source out of `roots` into
    /// `destination`, and answers how many.
    ///
    /// Kotlin is not recompiled here the way Java is. The module's own Kotlin
    /// compile is configured by the developer -- compiler plugins (all-open,
    /// no-arg, serialization, KSP), `-Xjsr305`, opt-ins -- and a second kotlinc
    /// run inside this goal could not reproduce that faithfully. What the Java
    /// recompile buys, that only the backend class library's API is used, is
    /// enforced on the bytecode by checkApplication for both languages.
    ///
    /// Classes are chosen by their `SourceFile` attribute, not by
    /// `@kotlin.Metadata`: some synthetic classes do not carry the annotation,
    /// and the router and entry point the wiring generated beside them carry a
    /// `.java` source file and are generated again by this goal. A class the
    /// wiring already rewrote in place is safe to take: rewriting is skipped for
    /// a class that carries the marker, and its helpers are generated again from
    /// the same annotations -- the same as an incremental JVM build.
    static int stageKotlinClasses(List<File> roots, File destination) throws BuildExecutionException {
        int count = 0;
        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (File root : roots) {
            if (root == null || !root.isDirectory()) {
                continue;
            }
            for (File file : org.apache.commons.io.FileUtils.listFiles(root, new String[] {"class"}, true)) {
                String relative = root.toURI().relativize(file.toURI()).getPath();
                try {
                    byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
                    if (!compiledFromKotlin(bytes) || !seen.add(relative)) {
                        continue;
                    }
                    File target = new File(destination, relative);
                    if (target.isFile()) {
                        throw new BuildFailureException("The class "
                                + relative.substring(0, relative.length() - 6).replace('/', '.')
                                + " is compiled from both Java and Kotlin sources");
                    }
                    java.nio.file.Files.createDirectories(target.getParentFile().toPath());
                    java.nio.file.Files.write(target.toPath(), bytes);
                    count++;
                } catch (IOException ex) {
                    throw new BuildExecutionException("Could not stage the Kotlin class " + file, ex);
                }
            }
        }
        return count;
    }

    /// A class staged from Kotlin that the Java compile then replaced: the same
    /// name declared in both languages.
    static void rejectJavaOverKotlin(List<File> roots, File applicationClasses)
            throws BuildExecutionException, BuildFailureException {
        for (File root : roots) {
            if (root == null || !root.isDirectory()) {
                continue;
            }
            for (File file : org.apache.commons.io.FileUtils.listFiles(root, new String[] {"class"}, true)) {
                String relative = root.toURI().relativize(file.toURI()).getPath();
                File staged = new File(applicationClasses, relative);
                try {
                    if (staged.isFile() && compiledFromKotlin(java.nio.file.Files.readAllBytes(file.toPath()))
                            && !compiledFromKotlin(java.nio.file.Files.readAllBytes(staged.toPath()))) {
                        throw new BuildFailureException("The class "
                                + relative.substring(0, relative.length() - 6).replace('/', '.')
                                + " is compiled from both Java and Kotlin sources");
                    }
                } catch (IOException ex) {
                    throw new BuildExecutionException("Could not read " + staged, ex);
                }
            }
        }
    }

    static boolean compiledFromKotlin(byte[] classFile) {
        final String[] source = {null};
        new org.objectweb.asm.ClassReader(classFile).accept(
                new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitSource(String file, String debug) {
                        source[0] = file;
                    }
                }, org.objectweb.asm.ClassReader.SKIP_CODE | org.objectweb.asm.ClassReader.SKIP_FRAMES);
        return source[0] != null && source[0].endsWith(".kt");
    }

    /// Applies to both explicit sources and source-path roots. Do not reuse a
    /// processor's previous output while rerunning it: Filer forbids recreating
    /// an explicit input. Other generators' sources remain inputs.
    protected static List<String> recompilationInputs(List<String> inputs, List<File> generated,
            List<String> options) throws BuildExecutionException {
        boolean processing = true;
        for (String option : options) {
            if (option.startsWith("-proc:")) processing = !"-proc:none".equals(option);
        }
        if (!processing || generated.isEmpty()) return inputs;
        List<String> result = new ArrayList<String>();
        try {
            List<java.nio.file.Path> roots = new ArrayList<java.nio.file.Path>();
            for (File directory : generated) roots.add(directory.getCanonicalFile().toPath());
            for (String input : inputs) {
                java.nio.file.Path path = new File(input).getCanonicalFile().toPath();
                boolean previousOutput = false;
                for (java.nio.file.Path root : roots) previousOutput |= path.startsWith(root);
                if (!previousOutput) result.add(input);
            }
        } catch (IOException ex) {
            throw new BuildExecutionException("Could not identify generated compiler sources", ex);
        }
        return result;
    }

    // Inspect compiler output so classes generated by annotation processors are
    // checked too. Complete the check before copying any application classes.
    static void rejectRuntimeClassCollisions(File application, File runtime) throws BuildExecutionException {
        for (File file : org.apache.commons.io.FileUtils.listFiles(application, new String[] {"class"}, true)) {
            String relative = application.toURI().relativize(file.toURI()).getPath();
            if (new File(runtime, relative).isFile()) {
                throw new BuildFailureException("Application class "
                        + relative.substring(0, relative.length() - 6).replace('/', '.')
                        + " conflicts with a backend runtime class. Rename the application class.");
            }
        }
    }

    /// Compiles library sources at 8 and application sources at their own level.
    /// Modern javac cannot use -bootclasspath: check the resulting application
    /// bytecode against the actual native API before it reaches the translator.
    protected void compileSources(File jdk, File javaApi, File destination,
            List<String> sources, List<String> classpath, String source, String target,
            String release, String operation) throws BuildExecutionException {
        compileSources(jdk, javaApi, destination, sources, classpath, source, target,
                release, operation, java.util.Collections.<String>emptyList());
    }

    protected void compileSources(File jdk, File javaApi, File destination,
            List<String> sources, List<String> classpath, String source, String target,
            String release, String operation, List<String> extraOptions) throws BuildExecutionException {
        if (sources.isEmpty()) {
            return;
        }
        List<String> command = new ArrayList<String>(Arrays.asList(
                new File(jdk, "bin/javac").getAbsolutePath(),
                "-nowarn", "-encoding", sourceEncoding()));
        // JDK 23+ no longer discovers classpath processors unless explicitly enabled.
        // Keep the historical discovery behavior for application/test recompiles.
        boolean processingConfigured = false;
        for (String option : extraOptions) processingConfigured |= option.startsWith("-proc:");
        if (!processingConfigured && javacMajor(jdk) >= 21) command.add("-proc:full");
        if (javaFeature(release == null ? target : release) <= 8) {
            // --release cannot be combined with a custom bootclasspath. At 8
            // the latter already enforces the runtime's API, not the host JDK's.
            command.addAll(Arrays.asList("-bootclasspath", javaApi.getAbsolutePath(),
                    "-source", release == null ? source : release,
                    "-target", release == null ? target : release));
        } else if (release != null) {
            command.addAll(Arrays.asList("--release", release));
        } else {
            command.addAll(Arrays.asList("-source", source, "-target", target));
        }
        if (!classpath.isEmpty()) {
            command.addAll(Arrays.asList("-classpath", join(classpath, File.pathSeparator)));
        }
        command.addAll(Arrays.asList("-d", destination.getAbsolutePath()));
        command.addAll(extraOptions);
        command.addAll(sources);
        try {
            run(command, host.baseDir(), operation);
        } catch (BuildFailureException ex) {
            throw dropsSourceEight(ex)
                    ? new BuildFailureException(ex.getMessage() + "\n\n" + SOURCE_EIGHT_REMOVED_HINT, ex)
                    : ex;
        }
    }

    static int javaFeature(String level) throws BuildFailureException {
        try {
            return Integer.parseInt(level.startsWith("1.") ? level.substring(2) : level);
        } catch (RuntimeException ex) {
            throw new BuildFailureException("Invalid backend Java level: " + level, ex);
        }
    }

    protected void checkApplication(File output, File javaApi, List<String> classpath)
            throws BuildExecutionException {
        List<File> dependencies = new ArrayList<File>();
        for (String entry : classpath) {
            dependencies.add(new File(entry));
        }
        try {
            BackendRecordMethods.rewrite(output);
        } catch (IOException ex) {
            throw new BuildExecutionException("Could not materialize backend record methods", ex);
        }
        new BytecodeCompliance(host).checkBackend(output, javaApi, dependencies);
        try {
            clearPreviewMarkers(output);
        } catch (IOException ex) {
            throw new BuildExecutionException("Could not prepare preview classes for native wiring", ex);
        }
    }

    // These are private native-translation inputs, not the JVM build's output.
    // After API/bootstrap validation, discard the JVM preview-loading marker so
    // javac can read them while compiling Java 8 wiring. Keep the major version.
    private static void clearPreviewMarkers(File directory) throws IOException {
        File[] files = directory.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isDirectory()) clearPreviewMarkers(file);
            else if (file.getName().endsWith(".class")) {
                byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
                if (bytes.length > 8 && bytes[4] == (byte) 255 && bytes[5] == (byte) 255) {
                    bytes[4] = 0;
                    bytes[5] = 0;
                    java.nio.file.Files.write(file.toPath(), bytes);
                }
            }
        }
    }

    /**
     * Copies the module's resources in beside the classes just compiled.
     *
     * This directory is emptied and then filled from .java alone, and the project's
     * own output directory is excluded from the translator input on purpose -- its
     * classes were built against a JDK. The consequence was that anything read from
     * the classpath, a properties or configuration file, was present under
     * cn1:backend and simply absent from the packaged binary. Nothing failed at
     * build time; the resource was just not there at runtime.
     *
     * Everything EXCEPT .class is taken, which is exactly the resources and none of
     * the JDK-compiled code.
     *
     * ONLY Maven's processed output, never the raw resource directories. Those
     * directories are what a <includes>/<excludes> selects FROM, so copying them
     * wholesale packaged the files the build was configured to leave out -- an
     * environment file or a secret excluded on purpose would have gone into the
     * executable, and the later overlay could not remove it. The processed copy is
     * the answer Maven already computed.
     */
    private void stageResources(File classes) throws BuildExecutionException {
        File processed = processedResourcesDirectory();
        if (!processed.isDirectory()) {
            // Nothing has processed the resources, so there are none to stage and
            // nothing to guess at. Said out loud, because a resource silently absent
            // from the binary is the failure this whole step exists to prevent.
            if (declaresResources()) {
                getLog().warn("cn1: this module declares resources but "
                        + processed + " does not exist, so none are packaged. Run "
                        + "process-resources first, or invoke this through the "
                        + "lifecycle rather than as a bare goal.");
            }
            return;
        }
        try {
            // NOT the migration scripts. The build compiles those into a class (see
            // MigrationGenerator), so the copy here would be dead weight in the
            // translator input and would trip the warning below over files the
            // server never reads from the classpath.
            compiledInResources = new File(processed, "db" + File.separator + "migration");
            // Staged for what reads them at BUILD time (the translator's
            // META-INF/services registry). What the server reads at run time is
            // compiled in separately, by embedResources.
            copyNonClasses(processed, classes);
        } catch (IOException err) {
            // A resource that cannot be staged is a packaging failure, not a note:
            // the executable would be reported as built while missing something
            // cn1:backend has, and the difference would first appear in production.
            throw new BuildExecutionException("Could not stage the processed resources "
                    + "from " + processed + " into " + classes, err);
        }
    }

    /// Base64 characters per string constant: a class file caps one at 65535
    /// bytes, and Base64 is ASCII, so this stays well inside it.
    private static final int EMBED_CHUNK = 32768;

    /// The generated replacement for the runtime's `EmbeddedResources`
    /// placeholder, written over it in `runtimeSources`: every resource of the
    /// module under its path from the resource root -- `a/b/X.pem`, never
    /// flattened to `X.pem` -- so `getResourceAsStream` in the packaged server
    /// answers what it answers under cn1:backend. The migrations are left out;
    /// they are compiled into code of their own.
    private void embedResources(File runtimeSources) throws BuildExecutionException {
        File processed = processedResourcesDirectory();
        java.util.TreeMap<String, File> files = new java.util.TreeMap<String, File>();
        if (processed != null && processed.isDirectory()) {
            File migrations = new File(processed, "db" + File.separator + "migration");
            collectResources(processed, "", migrations, files);
        }
        for (File extra : additionalResourceDirectories()) {
            if (extra != null && extra.isDirectory()) {
                collectResources(extra, "", null, files);
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append("package com.codename1.backend;\n\n")
          .append("/// Generated by the backend packager: the module's resources.\n")
          .append("final class EmbeddedResources {\n")
          .append("    private EmbeddedResources() {\n    }\n\n")
          .append("    static String[] chunks(String path) {\n");
        int index = 0;
        for (Map.Entry<String, File> e : files.entrySet()) {
            sb.append("        if (path.equals(").append(javaString(e.getKey())).append(")) {\n")
              .append("            return r").append(index).append("();\n        }\n");
            index++;
        }
        sb.append("        return null;\n    }\n");
        index = 0;
        try {
            for (Map.Entry<String, File> e : files.entrySet()) {
                // One method per resource, so a large one cannot push a single
                // method past the class file's 64 KB code limit with the others.
                String encoded = java.util.Base64.getEncoder().encodeToString(
                        java.nio.file.Files.readAllBytes(e.getValue().toPath()));
                sb.append("\n    private static String[] r").append(index++).append("() {\n")
                  .append("        return new String[] {");
                for (int at = 0; at < encoded.length(); at += EMBED_CHUNK) {
                    if (at > 0) {
                        sb.append(',');
                    }
                    sb.append("\n            \"")
                      .append(encoded, at, Math.min(encoded.length(), at + EMBED_CHUNK)).append('"');
                }
                sb.append("};\n    }\n");
            }
            sb.append("}\n");
            File target = new File(runtimeSources, "com/codename1/backend/EmbeddedResources.java");
            mkdirs(target.getParentFile());
            java.nio.file.Files.write(target.toPath(), sb.toString().getBytes("US-ASCII"));
        } catch (IOException err) {
            throw new BuildExecutionException("Could not embed the module's resources", err);
        }
        if (!files.isEmpty()) {
            getLog().info("cn1: compiled " + files.size() + " resource file(s) into the server");
        }
    }

    private static void collectResources(File dir, String prefix, File skip, Map<String, File> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            String path = prefix + child.getName();
            if (child.isDirectory()) {
                if (!child.equals(skip)) {
                    collectResources(child, path + "/", skip, out);
                }
            } else if (!child.getName().endsWith(".class")) {
                out.put(path, child);
            }
        }
    }

    private static String javaString(String value) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c < 0x20 || c > 0x7e) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    /** A processed-resources directory that is not staged; see stageResources. */
    private File compiledInResources;

    /** @return how many non-class files were copied. */
    private int copyNonClasses(File from, File to) throws IOException {
        if (from == null || !from.isDirectory()) {
            return 0;
        }
        File[] children = from.listFiles();
        if (children == null) {
            return 0;
        }
        int copied = 0;
        for (File child : children) {
            File target = new File(to, child.getName());
            if (child.isDirectory()) {
                if (child.equals(compiledInResources)) {
                    continue;
                }
                target.mkdirs();
                copied += copyNonClasses(child, target);
            } else if (!child.getName().endsWith(".class")) {
                copyFile(child, target);
                copied++;
            }
        }
        return copied;
    }

    private static void copyFile(File from, File to) throws IOException {
        InputStream in = new java.io.FileInputStream(from);
        try {
            OutputStream out = new java.io.FileOutputStream(to);
            try {
                byte[] chunk = new byte[8192];
                int n;
                while ((n = in.read(chunk)) > 0) {
                    out.write(chunk, 0, n);
                }
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
    }

    protected List<String> compileClasspathWithoutRuntime() throws BuildExecutionException {
        List<String> classpath = new ArrayList<String>();
        try {
            for (Object element : host.compileClasspathElements()) {
                classpath.add(String.valueOf(element));
            }
        } catch (Exception err) {
            throw new BuildExecutionException("Could not resolve the compile classpath", err);
        }
        return withoutRuntime(classpath, runtimeArtifactFile(),
                host.outputDirectory().getPath());
    }

    /**
     * The classpath without the backend runtime and without this module's own
     * output.
     *
     * <p>IDENTIFIED BY FILE, not by looking for "codenameone-backend" anywhere in
     * a path. A project checked out under a directory whose name contains that --
     * /work/codenameone-backend-demo/ is the obvious one -- has EVERY reactor
     * dependency below it match, so a backend depending on a sibling contract
     * module lost it from both the compile classpath and the translation, and
     * failed on classes it plainly depends on. The name of a directory somewhere
     * above the project is not something a build should read meaning into.
     *
     * <p>The runtime is left out because its sources are compiled into `classes`
     * already; the module's own output for the same reason.
     *
     * @param runtime the resolved runtime artifact, or null when it cannot be
     *                located -- then nothing is dropped for it, which is
     *                duplicate work rather than a missing class
     */
    static List<String> withoutRuntime(List<String> classpath, File runtime, String ownOutput) {
        List<String> out = new ArrayList<String>();
        File runtimeFile = runtime == null ? null : runtime.getAbsoluteFile();
        File output = ownOutput == null ? null : new File(ownOutput).getAbsoluteFile();
        for (int i = 0; i < classpath.size(); i++) {
            String path = classpath.get(i);
            File element = new File(path).getAbsoluteFile();
            if (runtimeFile != null && runtimeFile.equals(element)) {
                continue;
            }
            if (output != null && output.equals(element)) {
                continue;
            }
            out.add(path);
        }
        return out;
    }

    /** The resolved file of com.codenameone:codenameone-backend, or null. */
    protected File runtimeArtifactFile() {
        java.util.Collection<BuildArtifact> artifacts = host.artifacts();
        if (artifacts != null) {
            for (BuildArtifact artifact : artifacts) {
                if ("com.codenameone".equals(artifact.getGroupId())
                        && "codenameone-backend".equals(artifact.getArtifactId())) {
                    return artifact.getFile();
                }
            }
        }
        return null;
    }

    /**
     * The compile classpath staged as ONE directory the translator can read.
     *
     * ByteCodeTranslator walks its inputs with File.listFiles, which answers NULL
     * for a jar -- and the walk reads null as an empty directory, so a dependency
     * resolved from the repository as a jar contributed nothing at all, without a
     * word. The build then failed much later, while linking, on the symbols of
     * classes the translator had never been shown. A module in the same reactor
     * resolves to its target/classes and worked, which is why the generated
     * project's own contract module never showed this.
     *
     * <p>ONE TREE, FIRST WINS, IN CLASSPATH ORDER, and not a list of inputs.
     * Parser.classIndex keeps the first definition of a class it parsed, so the
     * order of the translator's inputs IS precedence -- and javac resolved the
     * same classpath the same way, so anything that reorders it compiles against
     * one definition and translates another. Staging settles it on disk instead:
     * whatever arrives first is what is there, every later copy is skipped, and
     * there is no order left to get wrong. It also means a class two dependencies
     * both carry is PARSED once rather than twice, which is where duplicate
     * symbols came from.
     *
     * <p>Directories are copied rather than passed through for that reason alone.
     * They cost a copy of their class files per build, which is a reactor
     * module's output and small beside the translation that follows.
     *
     * <p>cn1-native goes where the runtime jar's natives go, so a dependency that
     * ships them is built rather than dropped just as quietly. META-INF is
     * skipped out of jars by the same unpacking the runtime gets; a directory is
     * copied as it stands, which is what passing it as an input already did.
     *
     * @param classpath compile classpath elements, in classpath order
     * @param staged directory to stage into; assumed empty
     * @param nativeSources where a dependency's cn1-native entries belong
     */
    List<String> stageDependencyClasses(List<String> classpath, File staged,
            File nativeSources) throws BuildExecutionException {
        List<String> out = new ArrayList<String>();
        boolean any = false;
        for (int i = 0; i < classpath.size(); i++) {
            File element = new File(classpath.get(i));
            if (BackendLibraries.isLibrary(element)) {
                // Its classes were merged into the module's own; only its
                // natives are taken from here, so no class is translated twice.
                // Tested before the directory branch: a sibling reactor module's
                // target/classes is a library too.
                if (element.isDirectory()) {
                    File natives = new File(element, "cn1-native");
                    if (natives.isDirectory()) {
                        mkdirs(nativeSources);
                        copyDirectoryFirstWins(natives, nativeSources);
                    }
                } else {
                    File scratch = new File(staged.getParentFile(), "backend-library-" + i);
                    unzip(element, scratch, nativeSources, true);
                }
            } else if (element.isDirectory()) {
                copyDirectoryFirstWins(element, staged, nativeSources);
                any = true;
            } else if (element.isFile()) {
                unzip(element, staged, nativeSources, true);
                any = true;
            }
            // An entry that is neither is one javac will complain about; there is
            // nothing here to stage and nothing to say that it will not say.
        }
        if (any) {
            out.add(staged.getAbsolutePath());
        }
        return out;
    }

    /// Transform copies only: never modify dependency jars or reactor outputs.
    List<String> prepareDependencyClasses(List<String> classpath, File staged,
            File nativeSources) throws BuildExecutionException {
        List<String> inputs = stageDependencyClasses(classpath, staged, nativeSources);
        try {
            BackendRecordMethods.rewrite(staged);
        } catch (IOException ex) {
            throw new BuildExecutionException("Could not materialize dependency record methods", ex);
        }
        // Dependency bootstrap validation belongs after the translator's
        // reachability pass: unused library methods need not be translatable.
        return inputs;
    }

    private static final String[] CRYPTO_KERNEL_TYPES = {
        "com/codename1/security/Secp256k1", "com/codename1/security/Schnorr",
        "com/codename1/security/Ed25519", "com/codename1/crypto/"
    };

    /// Whether a class outside `com/codename1` under `dir` names one of the
    /// [#CRYPTO_KERNEL_TYPES]. A constant-pool search rather than a parse: a
    /// string literal that happens to match costs only binary size.
    static boolean usesCryptoKernels(File dir) throws BuildExecutionException {
        if (dir == null || !dir.isDirectory()) {
            return false;
        }
        return usesCryptoKernels(dir, "");
    }

    private static boolean usesCryptoKernels(File dir, String path) throws BuildExecutionException {
        File[] children = dir.listFiles();
        if (children == null) {
            return false;
        }
        for (File child : children) {
            String childPath = path.length() == 0 ? child.getName() : path + "/" + child.getName();
            if (child.isDirectory()) {
                if (!"com/codename1".equals(childPath) && usesCryptoKernels(child, childPath)) {
                    return true;
                }
            } else if (child.getName().endsWith(".class")) {
                try {
                    String text = new String(java.nio.file.Files.readAllBytes(child.toPath()), "ISO-8859-1");
                    for (String type : CRYPTO_KERNEL_TYPES) {
                        if (text.indexOf(type) >= 0) {
                            return true;
                        }
                    }
                } catch (IOException ex) {
                    throw new BuildExecutionException("Could not read " + child, ex);
                }
            }
        }
        return false;
    }

    private void translate(File jdk, File compilerJar, File javaApi, File classes,
            File nativeSources, File translated, File dependencyClasses)
            throws BuildExecutionException, BuildFailureException {
        String simpleName = mainClass.substring(mainClass.lastIndexOf('.') + 1);
        String packageName = mainClass.lastIndexOf('.') < 0 ? ""
                : mainClass.substring(0, mainClass.lastIndexOf('.'));

        // BEFORE the natives are copied below, because a dependency that ships
        // cn1-native adds to them.
        List<String> dependencyInputs = prepareDependencyClasses(
                compileClasspathWithoutRuntime(), dependencyClasses, nativeSources);

        // The C has to be in the source root BEFORE the translator runs: it reads
        // the directory to decide which native-only Java methods to keep, and the
        // signature verifier checks every declared native against an actual
        // implementation.
        File sourceDir = new File(translated, "dist/" + simpleName + "-src");
        mkdirs(sourceDir);
        copyDirectory(nativeSources, sourceDir);

        // One main per translation, and it is the server's (or the test runner's).
        // The migrate goals' entry point is a main too, generated beside the
        // scripts for the JVM to launch (BackendMigrateEntryPoint.CLASS_NAME);
        // left in, the translator stops with "Multiple main classes".
        File migrateCli = BackendMigrateEntryPoint.classFile(classes);
        if (migrateCli.isFile() && !migrateCli.delete()) {
            throw new BuildExecutionException("Could not remove " + migrateCli
                    + " from the translation");
        }

        List<String> command = new ArrayList<String>();
        command.add(new File(jdk, "bin/java").getAbsolutePath());
        if (sqlite) {
            command.add("-Dcn1.sqlite=true");
        }
        // The kernels are about 4 MB of C; only a server whose own classes use
        // the elliptic-curve APIs compiles them, the way the client builders decide.
        if (usesCryptoKernels(classes) || usesCryptoKernels(dependencyClasses)) {
            command.add("-Dcn1.cryptoKernels=true");
        }
        if (checkedCasts) {
            command.add("-Dcn1.checkedCasts=true");
        }
        // As vm/backend/build.sh passes it: a long handler shares its host thread.
        command.add("-Dcn1.virtualThreadSlices=true");
        // Linux servers link rpmalloc in place of libc's malloc. musl's allocator
        // takes one global lock: the orders bench (2 cores, POST /orders) spent its
        // request threads in __libc_malloc_impl and its collector in __libc_free.
        if ((target != null && target.trim().length() > 0) || isLinuxHost()) {
            command.add("-DUSE_RPMALLOC=true");
        }
        // The entry point is the configured or generated one, never a scan: a
        // dependency class with a main() otherwise stops the translation.
        command.add("-Dcn1.mainClass=" + mainClass);
        command.add("-cp");
        command.add(compilerJar.getAbsolutePath());
        command.add("com.codename1.tools.translator.ByteCodeTranslator");
        command.add("clean");
        // The module's dependencies belong on the translator's input, not only on
        // javac's classpath. Without them a backend that uses a type from another
        // module -- the shared contract or DTO module the generated project
        // recommends -- compiles here and then fails to translate, because javac
        // resolved the type from a jar whose bytecode the translator never sees.
        // The runtime is excluded for the same reason it is excluded from javac's
        // classpath: its sources are compiled into `classes` already.
        StringBuilder translatorInput = new StringBuilder();
        translatorInput.append(javaApi.getAbsolutePath())
                .append(';').append(classes.getAbsolutePath());
        for (int i = 0; i < dependencyInputs.size(); i++) {
            translatorInput.append(';').append(dependencyInputs.get(i));
        }
        command.add(translatorInput.toString());
        command.add(translated.getAbsolutePath());
        command.add(simpleName);
        command.add(packageName);
        command.add(simpleName);
        command.add("1.0");
        command.add("clean");
        command.add("none");
        run(command, host.baseDir(), "translate the backend to C");
    }

    private void link(File translated, File binary)
            throws BuildExecutionException, BuildFailureException {
        String simpleName = mainClass.substring(mainClass.lastIndexOf('.') + 1);
        File sourceDir = new File(translated, "dist/" + simpleName + "-src");
        CrossTarget cross = target != null && target.trim().length() > 0
                ? CrossTarget.resolve(target.trim(), sysroot) : null;
        List<String> command = new ArrayList<String>(Arrays.asList(
                cross != null ? cross.compiler() : "clang", "-O3", "-w",
                // Mandatory for generated C: Java arithmetic wraps, and clang -O3
                // provably miscompiles the output without these.
                "-fwrapv", "-fno-strict-aliasing",
                "-fno-builtin-fmod", "-fno-builtin-fmodf",
                // Java evaluates a * b + c as two rounded operations. Clang fuses
                // them into one multiply-add where the CPU has one (arm64), which
                // rounds once and answers differently from every other target.
                "-ffp-contract=off",
                // One section per function and per object, so that the link
                // below can leave out what nothing reaches. The natives are
                // compiled whole; without this a server that signs nothing
                // carried every signature and cipher native. The same flags as
                // vm/backend/build.sh and docker/link.sh.
                "-ffunction-sections", "-fdata-sections"));
        if (!sqlite) {
            // Turning the engine OFF is two changes, not one. Without
            // -Dcn1.sqlite=true the translator leaves cn1_sqlite3.h out, but
            // cn1_backend_db.c is copied and compiled either way -- and its
            // SQLite branch includes that header unconditionally, so the compile
            // fails with "cn1_sqlite3.h file not found" and the option advertised
            // as saving the engine could not produce a binary at all. The macro
            // is what compiles that file to stubs instead, which answer "could
            // not open" and become an IOException, rather than dropping the Db
            // natives and taking their Java methods with them. build.sh has
            // always set both; this half had only the first.
            command.add("-DCN1_BACKEND_NO_SQLITE");
        }
        // The collector's floors for a server process, as vm/backend/build.sh
        // sets them (its comments have the measurements): collect from 4MB of
        // garbage rather than the VM's 24MB, and hold the heap near the live
        // set while the collector is mostly idle. This goal set neither, so a
        // packaged binary let its trigger climb to the 128MB ceiling -- the
        // a measured application peaked at a 200MB footprint, and 100-125MB with these,
        // at the same wall time. Before the cflags, which may override them.
        command.add("-DCN1_BIBOP_GC_MIN_TRIGGER_BYTES=" + (4 * 1024 * 1024));
        command.add("-DCN1_BIBOP_TIGHT_SURVIVAL_PERCENT=66");
        if (cflags != null && cflags.trim().length() > 0) {
            command.addAll(Arrays.asList(cflags.trim().split("\\s+")));
        }
        // Before -I on the generated sources, which is where build.sh puts them.
        if (cross != null) {
            command.addAll(cross.compileFlags());
        } else {
            command.addAll(hostLibraryFlags(opensslPrefixes(), nghttp2Prefixes()));
        }
        command.add("-I" + sourceDir.getAbsolutePath());
        File[] cFiles = sourceDir.listFiles();
        if (cFiles == null) {
            throw new BuildExecutionException("The translator produced nothing in " + sourceDir);
        }
        List<File> sources = new ArrayList<File>();
        for (File file : cFiles) {
            String name = file.getName();
            // .S as well as .c, which is what vm/backend/build.sh compiles. The
            // translator always emits cn1_virtual_thread_asm.S, and
            // cn1_virtual_thread.c calls cn1VirtualThreadSwitch out of it, so a
            // command that passed only .c reached the linker with that symbol
            // undefined and this goal could not produce a binary at all.
            // Generated resource assembly is in the same position.
            if (name.endsWith(".c") || name.endsWith(".S") || name.endsWith(".s")) {
                sources.add(file);
            }
        }
        // Each file to an object on every core, then one link. A single clang
        // given every file compiles them one after another: a Python tool of a
        // few thousand modules took 37 minutes on one core. Nothing is lost by
        // splitting, since without LTO clang optimises each file on its own
        // either way.
        File objects = new File(sourceDir.getParentFile(), simpleName + "-obj");
        emptyDirs(objects);
        mkdirs(objects);
        if (cross == null && System.getProperty("os.name", "").startsWith("Linux")) {
            // libcurl is opened on the first outbound request (cn1_backend_web.c),
            // so an idle server never maps it or the TLS stack it was built with.
            // A compile flag, so it goes before the objects are compiled.
            command.add("-DCN1_BACKEND_CURL_DLOPEN");
        }
        List<File> compiled = compileObjects(new ArrayList<String>(command), sources, objects);
        StringBuilder list = new StringBuilder();
        for (File object : compiled) {
            list.append('"').append(object.getAbsolutePath().replace("\\", "\\\\")
                    .replace("\"", "\\\"")).append("\"\n");
        }
        // Through a response file rather than on the command line: thousands of
        // objects outgrow the kernel's argument limit (E2BIG) and the linker
        // could not be started at all. Both clang and gcc read @file.
        File responseFile = new File(sourceDir.getParentFile(), "c-objects.rsp");
        try {
            java.nio.file.Files.write(responseFile.toPath(),
                    list.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (IOException err) {
            throw new BuildExecutionException("Could not write " + responseFile + ": "
                    + err.getMessage(), err);
        }
        command.add("@" + responseFile.getAbsolutePath());
        if (cross != null) {
            command.addAll(cross.linkFlags());
            command.add("-o");
            command.add(binary.getAbsolutePath());
            run(command, host.baseDir(), "link the generated C for " + target);
            return;
        }
        command.addAll(Arrays.asList("-lm", "-lpthread", "-lssl", "-lcrypto", "-lnghttp2"));
        if (System.getProperty("os.name", "").startsWith("Linux")) {
            // dlopen, for the libcurl the define above loads on demand.
            command.add("-ldl");
        } else {
            command.add("-lcurl");
        }
        command.add(deadStripFlag(System.getProperty("os.name", "")));
        command.add("-o");
        command.add(binary.getAbsolutePath());
        run(command, host.baseDir(), "link the generated C");
    }

    /**
     * The linker flag that leaves unreferenced sections out: Apple's linker and
     * the ELF ones spell it differently.
     *
     * @param osName the os.name of the machine that links
     */
    private static boolean isLinuxHost() {
        return System.getProperty("os.name", "").startsWith("Linux");
    }

    static String deadStripFlag(String osName) {
        return osName.regionMatches(true, 0, "mac", 0, 3) ? "-Wl,-dead_strip"
                : "-Wl,--gc-sections";
    }

    /**
     * -I and -L for the TLS and HTTP/2 libraries, where this machine keeps them.
     *
     * macOS ships libcrypto WITHOUT its headers, so a stock machine with the
     * usual Homebrew OpenSSL could not compile the generated C at all: the goal
     * the documentation tells a developer to run failed on openssl/ssl.h, and the
     * only way out was to work out cn1.backend.cflags for themselves. The same
     * prefixes and the same probe headers as vm/backend/build.sh, so the two ways
     * of building a backend look in the same places -- including OPENSSL_PREFIX
     * and NGHTTP2_PREFIX, which a developer who has already set them for build.sh
     * should not have to set again under another name.
     *
     * <p>On a Linux box the distribution's -dev package puts the headers where
     * clang already looks, none of these probes match, and this adds nothing.
     *
     * @param openssl candidate prefixes for OpenSSL, in order of preference
     * @param nghttp2 candidate prefixes for nghttp2
     */
    static List<String> hostLibraryFlags(List<String> openssl, List<String> nghttp2) {
        List<String> out = new ArrayList<String>();
        addPrefix(out, openssl, "include/openssl/sha.h");
        addPrefix(out, nghttp2, "include/nghttp2/nghttp2.h");
        return out;
    }

    /** The first prefix that actually carries `probe`, as -I and -L. */
    private static void addPrefix(List<String> out, List<String> prefixes, String probe) {
        if (prefixes == null) {
            return;
        }
        for (int i = 0; i < prefixes.size(); i++) {
            String prefix = prefixes.get(i);
            if (prefix == null || prefix.length() == 0) {
                continue;
            }
            if (new File(prefix, probe).isFile()) {
                out.add("-I" + new File(prefix, "include").getAbsolutePath());
                out.add("-L" + new File(prefix, "lib").getAbsolutePath());
                return;
            }
        }
    }

    private List<String> opensslPrefixes() {
        return prefixesFrom(System.getenv("OPENSSL_PREFIX"),
                "/opt/homebrew/opt/openssl@3", "/usr/local/opt/openssl@3");
    }

    private List<String> nghttp2Prefixes() {
        return prefixesFrom(System.getenv("NGHTTP2_PREFIX"),
                "/opt/homebrew/opt/libnghttp2", "/opt/homebrew/opt/nghttp2",
                "/usr/local/opt/libnghttp2");
    }

    private static List<String> prefixesFrom(String fromEnvironment, String... defaults) {
        List<String> out = new ArrayList<String>();
        if (fromEnvironment != null && fromEnvironment.length() > 0) {
            out.add(fromEnvironment);
        }
        out.addAll(Arrays.asList(defaults));
        return out;
    }

    /**
     * The codenameone-backend version this module depends on.
     *
     * Deliberately an error rather than a default when the dependency is absent:
     * guessing a version here would translate a different runtime from the one the
     * module was compiled and tested against.
     */
    private String backendRuntimeVersion() throws BuildFailureException {
        java.util.Collection<BuildArtifact> artifacts = host.artifacts();
        if (artifacts != null) {
            for (BuildArtifact artifact : artifacts) {
                if ("com.codenameone".equals(artifact.getGroupId())
                        && "codenameone-backend".equals(artifact.getArtifactId())) {
                    return artifact.getVersion();
                }
            }
        }
        throw new BuildFailureException("This module does not depend on "
                + "com.codenameone:codenameone-backend, so there is no backend "
                + "runtime to translate. Add it as a dependency.");
    }

    /// Highest configured source/target level across the source sets we compile.
    protected int requiredJavaFeature() throws BuildFailureException {
        return applicationRelease == null ? Math.max(javaFeature(applicationSource), javaFeature(applicationTarget))
                : javaFeature(applicationRelease);
    }

    /// Use the explicit JDK or the build JVM; retain the legacy override for Java 8 projects.
    File resolveJdk() throws BuildFailureException {
        // The legacy environment override only applies to Java 8 projects.
        // ...and only while every dependency is Java 8 bytecode too. A Java 8
        // application may depend on a contract module compiled at release 17
        // (records as transfer objects are the reason to), and JDK 8's javac
        // cannot read a version 61 class file: the compile fails with "class
        // file has wrong version 61.0, should be 52.0" on a project the JVM
        // build and tests accept.
        String[] configured = {jdkHome,
                requiredJavaFeature() <= 8 && !dependencyNeedsNewerThanJava8() ? jdk8Home : null};
        for (int i = 0; i < configured.length; i++) {
            if (configured[i] != null && configured[i].length() > 0) {
                File home = new File(configured[i]);
                if (hasJavac(home)) {
                    return requireEightOrNewer(home);
                }
            }
        }
        File running = new File(System.getProperty("java.home"));
        if (hasJavac(running)) {
            return requireEightOrNewer(running);
        }
        // The Java 8 layout points java.home at the jre inside the JDK, where
        // there is no compiler; it is one level up.
        File parent = running.getParentFile();
        if (parent != null && hasJavac(parent)) {
            return requireEightOrNewer(parent);
        }
        throw new BuildFailureException("Packaging a backend needs a JDK, and "
                + System.getProperty("java.home") + " has no javac -- Maven is "
                + "running on a JRE. Run it on a JDK, or point "
                + "-Dcn1.backend.jdk at one.");
    }

    /**
     * True when a class file on the compile classpath is newer than Java 8.
     *
     * `module-info.class` and everything under `META-INF/` are skipped: many Java 8
     * libraries ship a version 53 module descriptor or multi-release classes
     * that a Java 8 compile never reads. A classpath that cannot be resolved here
     * answers false, which keeps the configured JDK 8 -- the compile that follows
     * reports the real problem.
     */
    boolean dependencyNeedsNewerThanJava8() {
        List<String> classpath;
        try {
            classpath = compileClasspathWithoutRuntime();
        } catch (Exception unresolved) {
            return false;
        }
        for (String element : classpath) {
            File file = new File(element);
            try {
                if (file.isDirectory() ? newerThanJava8(file, file) : file.isFile()
                        && newerThanJava8(file)) {
                    return true;
                }
            } catch (IOException unreadable) {
                // Not a class container we can read; javac will say so if it matters.
            }
        }
        return false;
    }

    private static boolean newerThanJava8(File root, File dir) throws IOException {
        File[] children = dir.listFiles();
        if (children == null) {
            return false;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                if (!(dir.equals(root) && "META-INF".equals(child.getName()))
                        && newerThanJava8(root, child)) {
                    return true;
                }
            } else if (child.getName().endsWith(".class")
                    && !"module-info.class".equals(child.getName())) {
                java.io.InputStream in = new java.io.FileInputStream(child);
                try {
                    if (classMajor(in) > 52) {
                        return true;
                    }
                } finally {
                    in.close();
                }
            }
        }
        return false;
    }

    private static boolean newerThanJava8(File jar) throws IOException {
        java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar);
        try {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                java.util.zip.ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || !name.endsWith(".class") || name.startsWith("META-INF/")
                        || name.endsWith("module-info.class")) {
                    continue;
                }
                java.io.InputStream in = zip.getInputStream(entry);
                try {
                    if (classMajor(in) > 52) {
                        return true;
                    }
                } finally {
                    in.close();
                }
            }
        } finally {
            zip.close();
        }
        return false;
    }

    /// The class file major version, or -1 for anything that is not a class file.
    static int classMajor(java.io.InputStream in) throws IOException {
        byte[] head = new byte[8];
        int read = 0;
        while (read < head.length) {
            int n = in.read(head, read, head.length - read);
            if (n < 0) {
                return -1;
            }
            read += n;
        }
        if ((head[0] & 0xff) != 0xCA || (head[1] & 0xff) != 0xFE
                || (head[2] & 0xff) != 0xBA || (head[3] & 0xff) != 0xBE) {
            return -1;
        }
        return ((head[6] & 0xff) << 8) | (head[7] & 0xff);
    }

    /**
     * Refuses a JDK older than 8, whose javac cannot emit the format the
     * translator reads.
     *
     * Only reachable through an explicitly configured JDK: Maven itself needs 8
     * or newer, so the running one always passes. A javac that cannot be asked
     * its version is ACCEPTED rather than refused -- the compile that follows
     * reports what is actually wrong with it, and inventing a failure here would
     * hide that.
     */
    File requireEightOrNewer(File home) throws BuildFailureException {
        int major = javacMajor(home);
        if (major > 0 && major < 8) {
            throw new BuildFailureException("A JDK 8 or newer is required to "
                    + "package a backend; " + home + " is a JDK " + major + ".");
        }
        return home;
    }

    /**
     * The feature version of a JDK's javac, or -1 when it cannot be determined.
     *
     * Read by running it, not by parsing the path: a directory name says nothing
     * reliable. Java 8 prints "javac 1.8.0_402" on stderr and later releases
     * print "javac 21.0.2" on stdout, so both streams are read and both spellings
     * are understood.
     */
    private static int javacMajor(File home) {
        try {
            ProcessBuilder builder = new ProcessBuilder(
                    new File(home, "bin/javac").isFile()
                            ? new File(home, "bin/javac").getAbsolutePath()
                            : new File(home, "bin/javac.exe").getAbsolutePath(),
                    "-version");
            builder.redirectErrorStream(true);
            Process process = builder.start();
            StringBuilder output = new StringBuilder();
            InputStream in = process.getInputStream();
            byte[] chunk = new byte[512];
            int n;
            while ((n = in.read(chunk)) > 0) {
                output.append(new String(chunk, 0, n, "UTF-8"));
            }
            process.waitFor();
            return parseJavacVersion(output.toString());
        } catch (IOException err) {
            return -1;
        } catch (InterruptedException err) {
            Thread.currentThread().interrupt();
            return -1;
        }
    }

    /** Package private so the parsing is testable without a JDK to run. */
    static int parseJavacVersion(String output) {
        if (output == null) {
            return -1;
        }
        int at = output.indexOf("javac ");
        if (at < 0) {
            return -1;
        }
        String version = output.substring(at + "javac ".length()).trim();
        // "1.8.0_402" is Java 8; "21.0.2" is Java 21. The leading "1." is the old
        // spelling and the number after it is the feature version.
        if (version.startsWith("1.")) {
            version = version.substring(2);
        }
        int end = 0;
        while (end < version.length() && Character.isDigit(version.charAt(end))) {
            end++;
        }
        if (end == 0) {
            return -1;
        }
        try {
            return Integer.parseInt(version.substring(0, end));
        } catch (NumberFormatException err) {
            return -1;
        }
    }

    /** The runtime libraries and generated wiring still use Java 8 bytecode. */
    static final String SOURCE_EIGHT_REMOVED_HINT =
            "This javac no longer accepts -source 8, used for backend libraries and generated wiring. "
            + "Set -Dcn1.backend.jdk (Maven) or -Pcn1.backend.jdk (Gradle) to a JDK that "
            + "accepts both Java 8 library sources and the application's configured Java level.";

    /**
     * Whether a failed compile is javac refusing -source 8 outright, rather than
     * anything about the sources.
     *
     * A future release will remove the option -- 21 and 25 already warn that it is
     * obsolete -- and javac's own wording ("Source option 8 is no longer
     * supported") names no way forward, so the caller adds one.
     */
    static boolean dropsSourceEight(BuildFailureException err) {
        String message = err.getMessage();
        return message != null
                && message.indexOf("Source option") >= 0
                && message.indexOf("no longer supported") >= 0;
    }

    /** Windows names it javac.exe, and a JRE has neither. */
    private static boolean hasJavac(File home) {
        return new File(home, "bin/javac").isFile()
                || new File(home, "bin/javac.exe").isFile();
    }

    /**
     * Unpacks a jar. Entries under cn1-native/ go to `nativeTarget` when one is
     * given, because the C belongs in the translator's source root rather than on
     * the Java source path.
     */
    protected void unzip(File jar, File javaTarget, File nativeTarget)
            throws BuildExecutionException {
        unzip(jar, javaTarget, nativeTarget, false);
    }

    /**
     * @param firstWins leave an entry alone when something is already at its
     *                  destination, which is how a classpath resolves a class two
     *                  entries both carry
     */
    private void unzip(File jar, File javaTarget, File nativeTarget, boolean firstWins)
            throws BuildExecutionException {
        try {
            ZipFile zip = new ZipFile(jar);
            try {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (entry.isDirectory()) {
                        continue;
                    }
                    String name = entry.getName();
                    File destination;
                    if (name.startsWith("cn1-native/")) {
                        if (nativeTarget == null) {
                            continue;
                        }
                        destination = resolveInside(nativeTarget,
                                name.substring("cn1-native/".length()), jar, name);
                    } else if (name.startsWith("META-INF/")) {
                        continue;
                    } else {
                        destination = resolveInside(javaTarget, name, jar, name);
                    }
                    if (firstWins && destination.isFile()) {
                        continue;
                    }
                    mkdirs(destination.getParentFile());
                    InputStream in = zip.getInputStream(entry);
                    try {
                        copy(in, destination);
                    } finally {
                        in.close();
                    }
                }
            } finally {
                zip.close();
            }
        } catch (IOException err) {
            throw new BuildExecutionException("Could not unpack " + jar, err);
        }
    }

    /**
     * The entry's destination, proven to be inside the directory it unpacks into.
     *
     * An archive entry name is attacker-controlled data, not a path this build
     * chose: an entry called `../../../../etc/whatever` makes `new File(root, name)`
     * resolve outside `root`, so unpacking writes wherever the entry says. That is
     * Zip Slip, and here it would run with the developer's privileges during an
     * ordinary `mvn package` against whatever jar the coordinates resolved to.
     *
     * Compared after canonicalisation rather than on the raw string, because `..`
     * is not the only way out -- a symlinked parent resolves elsewhere too, and the
     * textual check passes for both. The separator is appended to the root so a
     * sibling whose name merely starts with it ("/tmp/outdir-evil" against
     * "/tmp/outdir") cannot satisfy the prefix test.
     */
    private static File resolveInside(File root, String relative, File jar, String entryName)
            throws IOException {
        File destination = new File(root, relative);
        String prefix = root.getCanonicalPath() + File.separator;
        String resolved = destination.getCanonicalPath();
        if (!resolved.startsWith(prefix)) {
            throw new IOException("Refusing to unpack " + jar + ": entry \"" + entryName
                    + "\" resolves to " + resolved + ", outside " + root.getCanonicalPath());
        }
        return destination;
    }

    private static void copy(InputStream in, File destination) throws IOException {
        OutputStream out = new FileOutputStream(destination);
        try {
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) > 0) {
                out.write(chunk, 0, n);
            }
        } finally {
            out.close();
        }
    }

    /** As copyDirectory, but never replacing a file that is already there. */
    private void copyDirectoryFirstWins(File from, File to) throws BuildExecutionException {
        copyDirectoryFirstWins(from, to, null);
    }

    /**
     * @param nativeTarget where a top-level cn1-native subtree belongs, or null
     *                     when this is already below one
     *
     * <p>The same routing the jar branch does, and for the same reason: the
     * translator has no code that looks for cn1-native inside a class input, and
     * only nativeSources is copied into its C source root. Copied as it stood,
     * a reactor module's C was staged among the classes where nothing reads it --
     * and a native whose C is absent is not a link error, because a Java native
     * method is kept alive BY its symbol appearing in the native sources, so the
     * dead-code pass drops the method and the build stays green with the feature
     * inert. The same dependency packaged correctly once it was installed as a
     * jar and consumed that way, which is the worst shape for this to take.
     */
    private void copyDirectoryFirstWins(File from, File to, File nativeTarget)
            throws BuildExecutionException {
        File[] children = from.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (nativeTarget != null && child.isDirectory()
                    && "cn1-native".equals(child.getName())) {
                mkdirs(nativeTarget);
                // Without the native target below it: cn1-native is matched at the
                // root only, exactly as the jar branch matches the prefix.
                copyDirectoryFirstWins(child, nativeTarget);
                continue;
            }
            File destination = new File(to, child.getName());
            if (child.isDirectory()) {
                mkdirs(destination);
                copyDirectoryFirstWins(child, destination);
                continue;
            }
            if (destination.isFile()) {
                continue;
            }
            try {
                InputStream in = new java.io.FileInputStream(child);
                try {
                    copy(in, destination);
                } finally {
                    in.close();
                }
            } catch (IOException err) {
                throw new BuildExecutionException("Could not copy " + child, err);
            }
        }
    }

    protected void copyDirectory(File from, File to) throws BuildExecutionException {
        File[] children = from.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            File destination = new File(to, child.getName());
            if (child.isDirectory()) {
                mkdirs(destination);
                copyDirectory(child, destination);
                continue;
            }
            try {
                InputStream in = new java.io.FileInputStream(child);
                try {
                    copy(in, destination);
                } finally {
                    in.close();
                }
            } catch (IOException err) {
                throw new BuildExecutionException("Could not copy " + child, err);
            }
        }
    }

    protected void collectJava(File dir, List<String> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                collectJava(child, out);
            } else if (child.getName().endsWith(".java")) {
                out.add(child.getAbsolutePath());
            }
        }
    }

    /// Compiles every source to an object in `objects` with `flags`, one
    /// compiler per core, and answers the objects in source order. The first
    /// failure is reported with the compiler's output, as a single compile was.
    private List<File> compileObjects(final List<String> flags, List<File> sources, File objects)
            throws BuildExecutionException, BuildFailureException {
        List<File> out = new ArrayList<File>();
        List<java.util.concurrent.Future<Void>> pending = new ArrayList<java.util.concurrent.Future<Void>>();
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(
                Math.max(1, Runtime.getRuntime().availableProcessors()));
        try {
            int index = 0;
            for (final File source : sources) {
                // Numbered: two sources may share a name once the suffix is dropped.
                final File object = new File(objects, (index++) + "-" + source.getName() + ".o");
                out.add(object);
                pending.add(pool.submit(new java.util.concurrent.Callable<Void>() {
                    @Override
                    public Void call() throws Exception {
                        List<String> cmd = new ArrayList<String>(flags);
                        cmd.add("-c");
                        cmd.add(source.getAbsolutePath());
                        cmd.add("-o");
                        cmd.add(object.getAbsolutePath());
                        run(cmd, host.baseDir(), "compile the generated C (" + source.getName() + ")");
                        return null;
                    }
                }));
            }
            for (java.util.concurrent.Future<Void> f : pending) {
                try {
                    f.get();
                } catch (java.util.concurrent.ExecutionException err) {
                    Throwable cause = err.getCause();
                    if (cause instanceof BuildFailureException) {
                        throw (BuildFailureException) cause;
                    }
                    if (cause instanceof BuildExecutionException) {
                        throw (BuildExecutionException) cause;
                    }
                    throw new BuildExecutionException("Could not compile the generated C", cause);
                }
            }
        } catch (InterruptedException err) {
            Thread.currentThread().interrupt();
            throw new BuildExecutionException("Interrupted while compiling the generated C", err);
        } finally {
            pool.shutdownNow();
        }
        return out;
    }

    protected void run(List<String> command, File directory, String what)
            throws BuildExecutionException, BuildFailureException {
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.directory(directory);
            builder.redirectErrorStream(true);
            Process process = builder.start();
            StringBuilder output = new StringBuilder();
            InputStream in = process.getInputStream();
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) > 0) {
                output.append(new String(chunk, 0, n, "UTF-8"));
            }
            int status = process.waitFor();
            if (status != 0) {
                throw new BuildFailureException("Could not " + what + ":\n" + output);
            }
            if (output.length() > 0) {
                getLog().debug(output.toString());
            }
        } catch (IOException err) {
            throw new BuildExecutionException("Could not " + what, err);
        } catch (InterruptedException err) {
            Thread.currentThread().interrupt();
            throw new BuildExecutionException("Interrupted while trying to " + what, err);
        }
    }

    /**
     * Removes each directory and its contents, and refuses to continue if one
     * survives.
     *
     * The emptiness is the point, and it used to be assumed: File.delete returns
     * false for a locked file on Windows or anything under a read-only directory,
     * nothing looked at that, and the stale .class stayed where ClassScanner,
     * requireMainClass and the translator would all find it. A controller or an
     * entry point deleted from the source tree is then still packaged, so the
     * build ships the previous implementation and says nothing. Checking the
     * result rather than each delete catches every reason one can survive.
     */
    protected static void emptyDirs(File... dirs) throws BuildExecutionException {
        for (File dir : dirs) {
            deleteTree(dir);
            if (dir == null || !dir.exists()) {
                continue;
            }
            String[] left = dir.list();
            if (left != null && left.length > 0) {
                throw new BuildExecutionException("Could not empty " + dir
                        + ": " + left.length + " entr" + (left.length == 1 ? "y" : "ies")
                        + " could not be deleted, and building over them would package "
                        + "classes that are no longer in the source tree.");
            }
        }
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteTree(child);
            }
        }
        // The result is checked by emptyDirs, which looks at what actually
        // survived rather than at each delete: a directory that could not be
        // removed but is empty is harmless, and one that still holds a class is
        // not, whatever the reason.
        file.delete();
    }

    protected static void mkdirs(File... dirs) {
        for (File dir : dirs) {
            if (dir != null && !dir.isDirectory()) {
                dir.mkdirs();
            }
        }
    }

    private static String join(List<String> parts, String separator) {
        StringBuilder out = new StringBuilder();
        for (int iter = 0; iter < parts.size(); iter++) {
            if (iter > 0) {
                out.append(separator);
            }
            out.append(parts.get(iter));
        }
        return out.toString();
    }
}
