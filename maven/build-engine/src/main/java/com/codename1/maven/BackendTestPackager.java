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

import com.codename1.build.BuildExecutionException;
import com.codename1.build.BuildFailureException;
import com.codename1.build.ProjectHost;
import com.codename1.maven.processors.BackendTests;
import com.codename1.maven.processors.RestControllerAnnotationProcessor;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/// Runs a backend module's tests as a native binary: the packaging
/// [BackendPackager] does, with the tests compiled into the same translation.
///
/// The same test classes the JVM runs, translated with the application by
/// ParparVM and linked the way the server is -- so what is tested is the program
/// that ships, generated wiring, woven aspects, natives and all. There is no JUnit
/// and no reflection in that binary: the test pass finds the tests in the bytecode
/// and generates the calls JUnit would make (see `BackendTestGenerator`), and the
/// tests compile against a subset of JUnit 5's API that codenameone-backend-test
/// ships for the purpose.
///
/// What a compiled run cannot do, it reports rather than fails on: a test class
/// that imports Mockito is left out of the compile (a mocking library builds
/// classes at run time), and a class using `@MockitoBean` is reported as skipped.
/// [#strict] turns either into a failure.
///
/// The results land in the build directory's surefire-reports as
/// `TEST-<class>-compiled.xml`, beside the JVM run's, so a CI report shows both.
public abstract class BackendTestPackager extends BackendPackager {
    /// Fail on a test left out of the run or skipped in it.
    protected boolean strict;
    /// How long the test binary may run.
    protected int timeoutSeconds = 900;

    /// Test sources left out of the compile, and why.
    private final Map<String, String> excluded = new LinkedHashMap<String, String>();

    /// A packager for the backend `host` describes.
    protected BackendTestPackager(ProjectHost host) {
        super(host);
    }

    /// The module's test source roots.
    protected abstract List<String> testSourceRoots();

    /// The test resources as the build tool processed them, or null.
    protected abstract File testOutputDirectory();

    @Override
    protected List<File> additionalResourceDirectories() {
        File test = testOutputDirectory();
        return test == null ? java.util.Collections.<File>emptyList()
                : java.util.Collections.singletonList(test);
    }

    /// Whether the JVM run discovers the test class `binaryName`, so the compiled
    /// run runs it too. Every class by default, as Gradle's JUnit Platform scan
    /// finds them; the Maven goal answers with Surefire's includes and excludes.
    protected boolean selectsTestClass(String binaryName) {
        return true;
    }

    /// The test classpath the JVM run resolved -- test-scoped dependencies
    /// included -- or empty when the build tool does not say. Its entries beyond
    /// the compile classpath are compiled against and translated with the tests.
    protected List<String> testClasspathElements() throws BuildExecutionException {
        return new ArrayList<String>();
    }

    /// Test libraries that run only on the JVM: the compiled run brings its own
    /// JUnit (the shim) and test support as sources, and a mocking library builds
    /// classes while it runs. Recognised by their Maven repository directories,
    /// and by the group directories of Gradle's dependency cache.
    private static final String[] JVM_ONLY_TEST_LIBRARIES = {
        "/org/junit/", "/org/opentest4j/", "/org/apiguardian/", "/org/mockito/",
        "/net/bytebuddy/", "/org/objenesis/", "/codenameone-backend-test/",
        "/org.junit.", "/org.junit/", "/org.opentest4j/", "/org.apiguardian/", "/org.mockito/",
        "/net.bytebuddy/", "/org.objenesis/",
    };

    /// The compile classpath plus the test-scoped dependencies a test imports: a
    /// helper library the JVM run compiles and runs the tests with, and which the
    /// compile classpath alone left out, so javac failed on a missing package.
    /// The JVM-only test libraries above stay out.
    @Override
    protected List<String> compileClasspathWithoutRuntime() throws BuildExecutionException {
        List<String> classpath = super.compileClasspathWithoutRuntime();
        String testOutput = testOutputDirectory() == null ? null : testOutputDirectory().getAbsolutePath();
        String mainOutput = host.outputDirectory().getAbsolutePath();
        for (String element : testClasspathElements()) {
            String absolute = new File(element).getAbsolutePath();
            if (classpath.contains(element) || absolute.equals(testOutput) || absolute.equals(mainOutput)
                    || jvmOnlyTestLibrary(absolute)) {
                continue;
            }
            classpath.add(element);
        }
        // The runtime goes as the parent drops it: by file, wherever it came from --
        // the test classpath carries it too, and its JVM build has a main of its own.
        return withoutRuntime(classpath, runtimeArtifactFile(), host.outputDirectory().getPath());
    }

    static boolean jvmOnlyTestLibrary(String path) {
        String p = path.replace('\\', '/');
        for (String marker : JVM_ONLY_TEST_LIBRARIES) {
            if (p.indexOf(marker) >= 0) {
                return true;
            }
        }
        return false;
    }

    /// Whether the JVM run runs test `method` of the selected class `binaryName`:
    /// all of them by default; the Maven goal narrows them by `-Dtest=Class#method`.
    protected boolean selectsTestMethod(String binaryName, String method) {
        return true;
    }

    /// The selection the test pass applies: a class name, or `Class#method` for one
    /// of its tests.
    private boolean selects(String name) {
        int hash = name.indexOf('#');
        return hash < 0 ? selectsTestClass(name)
                : selectsTestMethod(name.substring(0, hash), name.substring(hash + 1));
    }

    /// Sets [#strict].
    public BackendTestPackager strict(boolean value) {
        this.strict = value;
        return this;
    }

    /// Sets [#timeoutSeconds].
    public BackendTestPackager timeoutSeconds(int value) {
        this.timeoutSeconds = value;
        return this;
    }

    private String testSource;
    private String testTarget;
    private String testRelease;
    private boolean testJavaLevelConfigured;
    private List<String> testCompilerOptions;
    private List<File> testGeneratedSources = new ArrayList<File>();

    public BackendTestPackager testGeneratedSources(List<File> directories) {
        testGeneratedSources = new ArrayList<File>(directories);
        return this;
    }

    private List<String> effectiveTestCompilerOptions() {
        return testCompilerOptions == null ? applicationCompilerOptions : testCompilerOptions;
    }

    public BackendTestPackager testCompilerOptions(List<String> options) {
        testCompilerOptions = new ArrayList<String>(options);
        return this;
    }

    @Override
    protected int requiredJavaFeature() throws BuildFailureException {
        int feature = super.requiredJavaFeature();
        if (testRelease != null) return Math.max(feature, javaFeature(testRelease));
        if (testSource != null) feature = Math.max(feature, javaFeature(testSource));
        if (testTarget != null) feature = Math.max(feature, javaFeature(testTarget));
        return feature;
    }

    public BackendTestPackager testJavaLevel(String source, String target, String release) {
        testJavaLevelConfigured = true;
        testSource = source;
        testTarget = target;
        testRelease = release;
        return this;
    }

    /// Whether the module has any test source to compile.
    public boolean hasTests() {
        // Kotlin sources count: a suite of only Kotlin tests is one the compiled run
        // cannot compile, and must say so -- reported as "no test sources" it was
        // silently left out, strict mode or not.
        return !testSources().isEmpty() || !kotlinTestSources().isEmpty();
    }

    @Override
    protected void prepareSources(File work, String runtimeVersion) throws BuildExecutionException {
        File testRuntime = new File(work, "test-runtime-src");
        emptyDirs(testRuntime);
        mkdirs(testRuntime);
        File jar = resolve("com.codenameone", "codenameone-backend-test", runtimeVersion,
                "parparvm-sources");
        unzip(jar, testRuntime, null);
        addSources(testRuntime);
    }

    private static final java.util.regex.Pattern MOCKITO =
            java.util.regex.Pattern.compile("\\borg\\s*\\.\\s*mockito\\b");

    /// Whether Java `source` uses Mockito in its code -- an import or a qualified
    /// name. Comments and string or character literals are blanked out first: the
    /// words in a comment, a Javadoc or a fixture string left an otherwise
    /// translatable test file out of the compiled run.
    static boolean usesMockito(String source) {
        return MOCKITO.matcher(codeOnly(source)).find();
    }

    @Override
    protected void afterGenerate(File jdk, File javaApi, File classes, File work)
            throws BuildExecutionException {
        File testClasses = new File(work, "test-classes");
        emptyDirs(testClasses);
        mkdirs(testClasses);
        List<String> sources = compilableSources();
        // Kotlin tests are taken compiled from the module's test build, as the
        // packager takes the application's Kotlin classes; see stageKotlinClasses.
        // Staged before the Java compile, so a Java test may use a Kotlin helper.
        int kotlin = 0;
        if (!kotlinTestSources().isEmpty()) {
            File staged = new File(work, "kotlin-test-classes");
            emptyDirs(staged);
            mkdirs(staged);
            // Missing compiler output is judged before the Mockito filter: a
            // module whose Kotlin tests all use Mockito has its classes, and they
            // are left out like such Java tests, not reported as unbuilt.
            if (stageKotlinClasses(kotlinTestClassesDirectories(), staged) == 0) {
                throw new BuildFailureException("The module has Kotlin tests but no compiled "
                        + "Kotlin test classes: build the tests (mvn test-compile) first");
            }
            kotlin = leaveOutMockito(staged);
            copyDirectory(staged, testClasses);
        }
        if (!excluded.isEmpty()) {
            String list = excluded.toString();
            if (strict) {
                throw new BuildFailureException("These tests cannot be compiled: " + list);
            }
            getLog().warn("cn1: left out of the compiled test run: " + list);
        }
        if (sources.isEmpty() && kotlin == 0) {
            throw new BuildFailureException("No test source can be compiled for a native run");
        }
        List<String> classpath = new ArrayList<String>();
        classpath.add(testClasses.getAbsolutePath());
        classpath.add(classes.getAbsolutePath());
        classpath.addAll(compileClasspathWithoutRuntime());
        List<String> options = new ArrayList<String>(effectiveTestCompilerOptions());
        List<String> sourcePath = recompilationInputs(testSourceRoots(), testGeneratedSources, options);
        options.addAll(Arrays.asList("-sourcepath", join(sourcePath, File.pathSeparator), "-implicit:class"));
        compileSources(jdk, javaApi, testClasses, sources, classpath,
                testSource == null ? applicationSource : testSource,
                testTarget == null ? applicationTarget : testTarget,
                testJavaLevelConfigured ? testRelease : applicationRelease,
                "compile the backend tests", options);
        checkApplication(testClasses, javaApi, classpath);
        File processed = testOutputDirectory();
        if (processed != null && processed.isDirectory()) {
            copyResources(processed, testClasses);
        }
        List<String> roots = new ArrayList<String>(host.compileSourceRoots());
        // The application's Kotlin sources are not a compile root of either build
        // tool's Java compile, and the test wiring reads the main classes' sources
        // through these roots: without them a Kotlin application had no beans.
        File kotlinMain = new File(host.baseDir(), "src/main/kotlin");
        if (kotlinMain.isDirectory() && !roots.contains(kotlinMain.getAbsolutePath())) {
            roots.add(kotlinMain.getAbsolutePath());
        }
        roots.addAll(testSourceRoots());
        List<String> cp = new ArrayList<String>(classpath);
        cp.add(javaApi.getAbsolutePath());
        BackendTests.process(classes, testClasses, new File(work, "test-stubs"),
                host.baseDir(), roots, sourceEncoding(), cp, true, this::selects, getLog());
        copyDirectory(testClasses, classes);
        // One main per translation: the app's generated entry point goes, and the
        // test runner's takes its place. No test calls it; a test starts the
        // application through its context instead.
        File marker = new File(classes, RestControllerAnnotationProcessor.MAIN_CLASS_RESOURCE);
        if (marker.isFile()) {
            try {
                String entry = new String(Files.readAllBytes(marker.toPath()),
                        StandardCharsets.UTF_8).trim();
                File entryClass = new File(classes, entry.replace('.', '/') + ".class");
                if (entryClass.isFile() && !entryClass.delete()) {
                    throw new BuildExecutionException("Could not remove " + entryClass
                            + " from the test translation");
                }
            } catch (IOException err) {
                throw new BuildExecutionException("Could not read " + marker, err);
            }
        }
        mainClass = BackendTests.MAIN_CLASS;
    }

    @Override
    protected File binaryFile() {
        File dir = new File(host.buildDirectory(), "cn1-backend-test");
        mkdirs(dir);
        return new File(dir, binaryName() + "-tests");
    }

    @Override
    protected void afterLink(File binary) throws BuildExecutionException {
        File log = new File(binary.getParentFile(), "test-output.txt");
        int status;
        try {
            ProcessBuilder builder = new ProcessBuilder(binary.getAbsolutePath());
            builder.directory(host.baseDir());
            builder.redirectErrorStream(true);
            builder.redirectOutput(log);
            Process process = builder.start();
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new BuildFailureException("The compiled tests did not finish in "
                        + timeoutSeconds + " seconds; their output is in " + log);
            }
            status = process.exitValue();
        } catch (IOException err) {
            throw new BuildExecutionException("Could not run " + binary, err);
        } catch (InterruptedException err) {
            Thread.currentThread().interrupt();
            throw new BuildExecutionException("Interrupted while running the compiled tests", err);
        }
        List<String> lines;
        try {
            lines = Files.readAllLines(log.toPath(), StandardCharsets.UTF_8);
        } catch (IOException err) {
            throw new BuildExecutionException("Could not read " + log, err);
        }
        CompiledTestReport report = CompiledTestReport.parse(lines);
        for (String line : lines) {
            if (!line.startsWith("CN1TEST\t")) {
                getLog().info("[compiled] " + line);
            }
        }
        File reports = new File(host.buildDirectory(), "surefire-reports");
        try {
            report.write(reports);
        } catch (IOException err) {
            throw new BuildExecutionException("Could not write the test reports: "
                    + err.getMessage(), err);
        }
        getLog().info("cn1: compiled tests: " + report.passed + " passed, " + report.failed
                + " failed, " + report.skipped + " skipped");
        if (strict && report.skipped > 0) {
            throw new BuildFailureException(report.skipped + " compiled test(s) were skipped and "
                    + "strict mode is on:\n" + report.skips());
        }
        if (!report.done) {
            throw new BuildFailureException("The compiled tests stopped before reporting their "
                    + "totals (exit " + status + "): the binary crashed. Its output is in " + log);
        }
        if (report.failed > 0 || status != 0) {
            throw new BuildFailureException(report.failed + " compiled test(s) failed:\n"
                    + report.failures());
        }
    }

    /// Where the module's build wrote its Kotlin test classes; the Gradle packager
    /// adds compileTestKotlin's directory.
    protected List<File> kotlinTestClassesDirectories() {
        File out = testOutputDirectory();
        return out == null ? java.util.Collections.<File>emptyList() : java.util.Collections.singletonList(out);
    }

    /// Removes staged Kotlin classes that use Mockito, as a Java test that does is
    /// left out (a mocking library builds classes while it runs), together with
    /// every staged class that depends on a removed one (a test extending a
    /// Mockito base), and answers how many classes remain.
    ///
    /// Uses are the class's symbolic type references, read with ASM -- never its
    /// string constants, so a test that merely mentions "org/mockito/..." in a
    /// literal is kept. A JAVA test that uses a removed Kotlin helper is not
    /// followed here; it fails the Java test compile naming the missing class.
    private int leaveOutMockito(File staged) throws BuildExecutionException {
        java.util.Map<String, java.util.Set<String>> refs = new java.util.LinkedHashMap<String, java.util.Set<String>>();
        java.util.Map<String, File> files = new java.util.HashMap<String, File>();
        for (File file : org.apache.commons.io.FileUtils.listFiles(staged, new String[] {"class"}, true)) {
            String relative = staged.toURI().relativize(file.toURI()).getPath();
            String name = relative.substring(0, relative.length() - 6);
            try {
                refs.put(name, typeReferences(Files.readAllBytes(file.toPath())));
            } catch (IOException ex) {
                throw new BuildExecutionException("Could not read " + file, ex);
            }
            files.put(name, file);
        }
        java.util.Set<String> removed = new java.util.HashSet<String>();
        boolean changed = true;
        while (changed) {
            changed = false;
            for (java.util.Map.Entry<String, java.util.Set<String>> e : refs.entrySet()) {
                if (removed.contains(e.getKey())) {
                    continue;
                }
                String reason = null;
                for (String ref : e.getValue()) {
                    if (ref.startsWith("org/mockito/")) {
                        reason = "uses Mockito";
                        break;
                    }
                    if (removed.contains(ref)) {
                        reason = "depends on " + ref.replace('/', '.') + ", which uses Mockito";
                        break;
                    }
                }
                if (reason != null) {
                    removed.add(e.getKey());
                    // Removed either way, but reported only for a test the run
                    // selected (-Dtest): an unselected one would otherwise fail
                    // a strict run that never asked for it.
                    String binary = e.getKey().replace('/', '.');
                    int nested = binary.indexOf('$');
                    // A nested class may be selected by itself (an include
                    // pattern matching only it) or through its enclosing test.
                    if (selectsTestClass(binary)
                            || nested >= 0 && selectsTestClass(binary.substring(0, nested))) {
                        excluded.put(binary, reason);
                    }
                    changed = true;
                }
            }
        }
        for (String name : removed) {
            File file = files.get(name);
            if (!file.delete()) {
                throw new BuildExecutionException("Could not remove " + file);
            }
        }
        return refs.size() - removed.size();
    }

    /// Every class a class file names as a type: its supertypes, fields,
    /// descriptors, signatures, annotations and type instructions.
    private static java.util.Set<String> typeReferences(byte[] classFile) {
        final java.util.Set<String> out = new java.util.HashSet<String>();
        org.objectweb.asm.commons.Remapper collector = new org.objectweb.asm.commons.Remapper() {
            @Override
            public String map(String internalName) {
                out.add(internalName);
                return internalName;
            }
        };
        new org.objectweb.asm.ClassReader(classFile).accept(
                new org.objectweb.asm.commons.ClassRemapper(
                        // A writer as the delegate, never an empty visitor: an
                        // empty one answers null for each member, and the remapper
                        // then skips the method bodies and field annotations --
                        // where a test's Mockito calls are.
                        new org.objectweb.asm.ClassWriter(0), collector), 0);
        return out;
    }

    private List<String> kotlinTestSources() {
        List<String> out = new ArrayList<String>();
        for (String root : testSourceRoots()) {
            collectKotlin(new File(root), out);
        }
        return out;
    }

    private static void collectKotlin(File dir, List<String> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                collectKotlin(child, out);
            } else if (child.getName().endsWith(".kt")) {
                out.add(child.getName());
            }
        }
    }

    /// Runs the compiled tests -- or, when nothing selected can be compiled and
    /// strict is off, says so and returns null. Leaving out a Mockito test is a
    /// warning in that mode, so a module whose tests all use Mockito, or a
    /// selection that names none of the module's tests, is a run with nothing in
    /// it rather than a failed build.
    @Override
    public File execute() throws BuildExecutionException {
        clearCompiledReports();
        if (!hasTests()) {
            // Here, for every build tool: the Maven goal checked before calling,
            // Gradle's backendTest did not, and a module with no tests failed with
            // "No test source can be compiled" instead of having nothing to run.
            getLog().info("cn1: no test sources, so no compiled backend tests");
            return null;
        }
        if (!strict && kotlinTestSources().isEmpty() && !testSources().isEmpty()
                && compilableSources().isEmpty()) {
            getLog().warn("cn1: no compiled backend tests to run"
                    + (excluded.isEmpty() ? ": the selection names none of this module's tests"
                    : "; left out: " + excluded));
            excluded.clear();
            return null;
        }
        excluded.clear();
        return super.execute();
    }

    /// Deletes the compiled-run reports an earlier run left in surefire-reports:
    /// a targeted run (`-Dtest=ApiTest`) writes reports only for what it ran, and
    /// the rest from a previous full run read as if they had run this time.
    private void clearCompiledReports() {
        for (File f : clearCompiledReports(host.buildDirectory())) {
            getLog().warn("cn1: could not remove the stale report " + f);
        }
    }

    /// Deletes the compiled run's reports under `buildDirectory`, answering the
    /// ones that would not go. Also called by a build whose compiled run is off:
    /// a report a previous run left would otherwise be collected as this one's.
    public static List<File> clearCompiledReports(File buildDirectory) {
        List<File> stuck = new ArrayList<File>();
        File[] old = new File(buildDirectory, "surefire-reports").listFiles();
        if (old == null) {
            return stuck;
        }
        for (File f : old) {
            String name = f.getName();
            if (name.startsWith("TEST-") && name.endsWith("-compiled.xml") && !f.delete()) {
                stuck.add(f);
            }
        }
        return stuck;
    }

    /// The test sources the compiled run names to javac: the ones whose class the
    /// JVM run selects, less those that use Mockito, which go into [#excluded].
    private List<String> compilableSources() throws BuildExecutionException {
        Map<String, List<String>> declared = declaredClasses(testOutputDirectory());
        // Every test source, selected or not: javac compiles an unselected support
        // source a selected test uses, through -sourcepath.
        Map<File, String> texts = new LinkedHashMap<File, String>();
        Map<File, File> roots = new LinkedHashMap<File, File>();
        for (String root : testSourceRoots()) {
            File base = new File(root);
            List<String> found = new ArrayList<String>();
            collectJava(base, found);
            for (String path : recompilationInputs(found, testGeneratedSources, effectiveTestCompilerOptions())) {
                File f = new File(path);
                try {
                    texts.put(f, new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                } catch (IOException err) {
                    throw new BuildExecutionException("Could not read " + f, err);
                }
                roots.put(f, base);
            }
        }
        Map<File, String> mockito = mockitoReach(texts);
        List<String> sources = new ArrayList<String>();
        for (Map.Entry<File, String> e : texts.entrySet()) {
            File f = e.getKey();
            File base = roots.get(f);
            if (!selects(declared.get(sourcePath(base, f)), binaryName(base, f))) {
                continue;
            }
            String why = mockito.get(f);
            if (why != null) {
                excluded.put(f.getName(), why);
                continue;
            }
            sources.add(f.getAbsolutePath());
        }
        return sources;
    }

    /// The test sources that cannot be compiled without Mockito, with why: those
    /// whose code uses it, and -- to a fixed point -- those that name one of them.
    /// A test with no Mockito of its own that extends a MockitoTestBase still
    /// pulls the base in through -sourcepath, and the Mockito jars are not on the
    /// compiled run's classpath, so the compile failed instead of the test being
    /// left out. Matched by simple class name in the code, comments and string
    /// literals stripped; a same-named class in another package still matches,
    /// which is not resolved because a false match only leaves a test out, and
    /// the run's warning names it.
    static Map<File, String> mockitoReach(Map<File, String> texts) {
        Map<File, String> out = new LinkedHashMap<File, String>();
        Map<File, String> names = new LinkedHashMap<File, String>();
        Map<File, String> code = new LinkedHashMap<File, String>();
        for (Map.Entry<File, String> e : texts.entrySet()) {
            code.put(e.getKey(), codeOnly(e.getValue()));
            String file = e.getKey().getName();
            names.put(e.getKey(), file.endsWith(".java") ? file.substring(0, file.length() - 5) : file);
            if (usesMockito(e.getValue())) {
                out.put(e.getKey(), "imports Mockito, which runs only on the JVM");
            }
        }
        boolean grew = true;
        while (grew) {
            grew = false;
            for (Map.Entry<File, String> e : texts.entrySet()) {
                if (out.containsKey(e.getKey())) {
                    continue;
                }
                for (File tainted : new ArrayList<File>(out.keySet())) {
                    String name = names.get(tainted);
                    if (java.util.regex.Pattern.compile("\\b" + java.util.regex.Pattern.quote(name) + "\\b")
                            .matcher(code.get(e.getKey())).find()) {
                        out.put(e.getKey(), "uses " + name + ", which needs Mockito, which runs only on the JVM");
                        grew = true;
                        break;
                    }
                }
            }
        }
        return out;
    }

    /// `source` with its comments and string, character and text-block literals
    /// blanked, so a name mentioned in prose or a message is not a use.
    static String codeOnly(String source) {
        StringBuilder code = new StringBuilder(source.length());
        int n = source.length();
        int i = 0;
        while (i < n) {
            char c = source.charAt(i);
            char next = i + 1 < n ? source.charAt(i + 1) : 0;
            if (c == '/' && next == '/') {
                while (i < n && source.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && next == '*') {
                int end = source.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 2;
                code.append(' ');
            } else if (c == '"' && source.startsWith("\"\"\"", i)) {
                int end = source.indexOf("\"\"\"", i + 3);
                i = end < 0 ? n : end + 3;
                code.append(' ');
            } else if (c == '"' || c == '\'') {
                i++;
                while (i < n && source.charAt(i) != c && source.charAt(i) != '\n') {
                    i += source.charAt(i) == '\\' ? 2 : 1;
                }
                i++;
                code.append(' ');
            } else {
                code.append(c);
                i++;
            }
        }
        return code.toString();
    }

    /// Whether the JVM run selects a source: by the top-level classes compiled
    /// from it, which is what Surefire matches -- `Fixtures.java` may declare a
    /// package-private `class ApiTest` -- or by its file name when those are not
    /// known.
    private boolean selects(List<String> classes, String byFileName) {
        if (classes == null || classes.isEmpty()) {
            return selectsTestClass(byFileName);
        }
        for (String name : classes) {
            if (selectsTestClass(name)) {
                return true;
            }
        }
        return false;
    }

    /// The top-level classes compiled from each test source, keyed by the
    /// source's path under its root (`com/acme/Fixtures.java`), read from the
    /// JVM build's test classes; empty when there are none to read.
    static Map<String, List<String>> declaredClasses(File testClasses) {
        Map<String, List<String>> out = new LinkedHashMap<String, List<String>>();
        if (testClasses == null || !testClasses.isDirectory()) {
            return out;
        }
        List<File> files = new ArrayList<File>();
        collectClasses(testClasses, files);
        for (File f : files) {
            final String[] found = new String[2];
            try {
                new org.objectweb.asm.ClassReader(Files.readAllBytes(f.toPath())).accept(
                        new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                            @Override
                            public void visit(int version, int access, String name, String signature,
                                              String superName, String[] interfaces) {
                                found[0] = name;
                            }

                            @Override
                            public void visitSource(String source, String debug) {
                                found[1] = source;
                            }
                        }, org.objectweb.asm.ClassReader.SKIP_CODE);
            } catch (IOException | RuntimeException unreadable) {
                continue;
            }
            if (found[0] == null || found[1] == null || found[0].indexOf('$') >= 0) {
                continue;
            }
            int slash = found[0].lastIndexOf('/');
            String key = (slash < 0 ? "" : found[0].substring(0, slash + 1)) + found[1];
            List<String> classes = out.get(key);
            if (classes == null) {
                classes = new ArrayList<String>();
                out.put(key, classes);
            }
            classes.add(found[0].replace('/', '.'));
        }
        return out;
    }

    private static void collectClasses(File dir, List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                collectClasses(child, out);
            } else if (child.getName().endsWith(".class")) {
                out.add(child);
            }
        }
    }

    /// A source file's path under `root`, with `/` separators.
    static String sourcePath(File root, File source) {
        return root.toURI().relativize(source.toURI()).getPath();
    }

    /// The binary name of the class a source file under `root` declares.
    static String binaryName(File root, File source) {
        String relative = root.toURI().relativize(source.toURI()).getPath();
        if (relative.endsWith(".java")) {
            relative = relative.substring(0, relative.length() - ".java".length());
        }
        return relative.replace('/', '.');
    }

    private List<File> testSources() {
        List<File> out = new ArrayList<File>();
        for (String root : testSourceRoots()) {
            List<String> found = new ArrayList<String>();
            collectJava(new File(root), found);
            for (String f : found) {
                out.add(new File(f));
            }
        }
        return out;
    }

    private static void copyResources(File from, File to) throws BuildExecutionException {
        File[] children = from.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            File target = new File(to, child.getName());
            if (child.isDirectory()) {
                copyResources(child, target);
            } else if (!child.getName().endsWith(".class")) {
                try {
                    Files.createDirectories(to.toPath());
                    Files.copy(child.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException err) {
                    throw new BuildExecutionException("Could not copy " + child, err);
                }
            }
        }
    }

    private static String join(List<String> parts, String separator) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (sb.length() > 0) {
                sb.append(separator);
            }
            sb.append(p);
        }
        return sb.toString();
    }
}
