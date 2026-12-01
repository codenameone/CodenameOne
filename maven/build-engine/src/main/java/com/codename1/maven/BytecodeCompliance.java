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

import org.apache.commons.io.FileUtils;
import com.codename1.build.BuildArtifact;
import com.codename1.build.BuildExecutionException;
import com.codename1.build.BuildFailureException;
import com.codename1.build.Log;
import com.codename1.build.ProjectHost;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.util.CheckClassAdapter;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicInterpreter;
import org.objectweb.asm.tree.analysis.BasicValue;
import org.objectweb.asm.tree.analysis.Frame;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FilenameFilter;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static com.codename1.maven.PathUtil.path;

/**
 * Performs bytecode-level API compliance checks by scanning compiled classes.
 */
/// Checks the compiled application against the Codename One Java runtime API and
/// rewrites what it can: caps class files at Java 17, redirects the JDK calls the
/// runtime provides elsewhere, and fails the build on anything a device build
/// could not link.
///
/// The body of the Maven plugin's `bytecode-compliance` goal, shared with the
/// Gradle plugin, which runs it after every compile.
public class BytecodeCompliance {
    protected static final String GROUP_ID = "com.codenameone";
    protected static final String JAVA_RUNTIME_ARTIFACT_ID = "java-runtime";

    /// The build tool's answers about the project.
    protected final ProjectHost host;

    private List<File> siblingClassRoots = Collections.emptyList();
    private List<File> checkedDependencyRoots = Collections.emptyList();

    private boolean backendCheck;

    private Set<String> pendingProjectClasses = Collections.emptySet();

    private List<Relocation> activeLayers;

    /// A check of the project `host` describes.
    public BytecodeCompliance(ProjectHost host) {
        this.host = host;
    }

    /// Other directories of this project's own compiled classes, which the
    /// checked classes may refer to but which are not checked here. Gradle
    /// compiles Kotlin and Java into separate directories and checks each in its
    /// own compile task, so a Java class calling a Kotlin one needs Kotlin's
    /// directory as a sibling. Maven compiles both into one directory and needs
    /// none.
    public BytecodeCompliance siblingClassRoots(List<File> roots) {
        this.siblingClassRoots = roots == null ? Collections.<File>emptyList() : new ArrayList<File>(roots);
        return this;
    }

    /// Class directories of plain modules this project depends on from the same
    /// build, which are checked along with the project's own classes.
    ///
    /// A module that holds the classes an application shares with its server --
    /// the DTOs and the `@RestClient` contracts -- is an ordinary jar module, so
    /// nothing checks it when it is built: it compiles against the whole JDK.
    /// Its classes end up in the application all the same, and one that names a
    /// class the device runtime lacks would pass every step here and fail in the
    /// device build, far from the line that caused it. Checking them where they
    /// are consumed reports it at once, against the module's own class file.
    public BytecodeCompliance checkedDependencyRoots(List<File> roots) {
        this.checkedDependencyRoots = roots == null ? Collections.<File>emptyList() : new ArrayList<File>(roots);
        return this;
    }

    /// Internal names (`a/b/C`) of this project's classes that are not compiled
    /// yet, so a reference to one -- or to a class nested in one -- is the
    /// project's own and allowed. Kotlin compiles before javac, so a Kotlin class
    /// calling a Java one is checked before that class exists. The Java class
    /// itself is checked by javac's own pass; what this gives up is only the
    /// inherited-member walk through it, for members the Kotlin compiler has
    /// already resolved against the Java source.
    public BytecodeCompliance pendingProjectClasses(Set<String> internalNames) {
        this.pendingProjectClasses = internalNames == null ? Collections.<String>emptySet()
                : new HashSet<String>(internalNames);
        return this;
    }

    /// The compatibility layers the checked classes were relocated by. Left
    /// unset, [#execute] works them out from the project's dependencies
    /// ([CompatLayers#active]), which is right for every build; a caller that
    /// already knows them can say so. They decide two things: a reference
    /// into a layer's packages is reported under the name the application was
    /// compiled against, and it is looked for in more places (see
    /// `ComplianceScanner`).
    public BytecodeCompliance activeLayers(List<Relocation> layers) {
        this.activeLayers = layers == null ? null : new ArrayList<Relocation>(layers);
        return this;
    }

    /// The `invokedynamic` bootstrap classes a device implements: what a
    /// lambda, a method reference and a string concatenation compile to.
    private static final Set<String> SUPPORTED_BOOTSTRAPS = new HashSet<String>(Arrays.asList(
            "java/lang/invoke/LambdaMetafactory", "java/lang/invoke/StringConcatFactory"));

    /// The bootstrap classes the remap step rewrites into plain methods
    /// before this check runs. None of them is supported by a device, so one
    /// that is still in a class when it is checked was not rewritten, and is
    /// reported: being on this list changes what the message says, never
    /// whether there is one. `ObjectMethods` is what a record's generated
    /// `equals`, `hashCode` and `toString` call.
    static final Set<String> DESUGARED_BOOTSTRAPS = new HashSet<String>(Arrays.asList(
            "java/lang/runtime/ObjectMethods"));

    /// What the last scan counted, for the port report.
    private ScanStats stats = new ScanStats();

    /// Counts taken while the classes are scanned.
    private static final class ScanStats {
        /// The application's own classes, and the source files they came
        /// from as paths from the source root.
        private int applicationClasses;
        private final Set<String> applicationFiles = new java.util.TreeSet<String>();
        /// The application's references into a compatibility layer, and how
        /// many of them are to API the layer lacks.
        private int toolkitCallSites;
        private int toolkitCallSitesMissing;
        /// Class files newer than the device format, and the newest.
        private int newerClassFiles;
        private int newestClassVersion;
    }

    /// The property `name` as the command line gives it (`-Dname=value`),
    /// else as the project declares it; null when neither does.
    private String property(String name) {
        String value = System.getProperty(name);
        if (value == null || value.isEmpty()) {
            java.util.Properties user = host.userProperties();
            value = user == null ? null : user.getProperty(name);
        }
        if (value == null || value.isEmpty()) {
            java.util.Properties project = host.projectProperties();
            value = project == null ? null : project.getProperty(name);
        }
        return value == null || value.isEmpty() ? null : value;
    }

    private List<Relocation> layers() {
        return activeLayers == null ? Collections.<Relocation>emptyList() : activeLayers;
    }

    private boolean isPendingProjectClass(String owner) {
        if (pendingProjectClasses.isEmpty() || owner == null) {
            return false;
        }
        int nested = owner.indexOf('$');
        return pendingProjectClasses.contains(nested < 0 ? owner : owner.substring(0, nested));
    }

    protected Log getLog() {
        return host.log();
    }

    /// The newest modification time among the sources that decide whether the
    /// last check still stands.
    protected long sourcesModificationTime() throws IOException {
        return host.sourcesModificationTime();
    }

    /// Runs before the output is examined; the Maven plugin copies Kotlin's
    /// incremental output into place here.
    protected void beforeCheck() {
    }

    protected static long lastModifiedRecursive(File file, FilenameFilter filter) {
        long lastModified = 0L;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    lastModified = Math.max(lastModifiedRecursive(child, filter), lastModified);
                }
            }
        } else if (filter.accept(file.getParentFile(), file.getName())) {
            lastModified = file.lastModified();
        }
        return lastModified;
    }


    private static final Map<String, String> SUGGESTED_REPLACEMENTS;
    private static final Set<String> SIMD_OWNER_NAMES;
    private static final Set<String> PRIMITIVE_WRAPPER_INTERNAL_NAMES;

    static {
        Map<String, String> m = new HashMap<String, String>();
        m.put("java/lang/System#exit(I)V", "Use com.codename1.ui.CN.exitApplication() to close apps on supported targets.");
        m.put("java/lang/Thread#sleep(J)V", "Use com.codename1.ui.util.UITimer or Display.callSerially() instead of blocking sleeps.");
        m.put("java/lang/Thread#sleep(JI)V", "Use com.codename1.ui.util.UITimer or Display.callSerially() instead of blocking sleeps.");
        m.put("java/lang/Runtime#getRuntime()Ljava/lang/Runtime;", "Use Codename One platform services instead of raw java.lang.Runtime access.");
        SUGGESTED_REPLACEMENTS = Collections.unmodifiableMap(m);
        Set<String> simdOwners = new HashSet<String>();
        simdOwners.add("com/codename1/util/Simd");
        simdOwners.add("com/codename1/impl/ios/IOSSimd");
        simdOwners.add("com/codename1/impl/javase/JavaSESimd");
        SIMD_OWNER_NAMES = Collections.unmodifiableSet(simdOwners);
        Set<String> primitiveWrappers = new HashSet<String>();
        primitiveWrappers.add("java/lang/Boolean");
        primitiveWrappers.add("java/lang/Byte");
        primitiveWrappers.add("java/lang/Character");
        primitiveWrappers.add("java/lang/Double");
        primitiveWrappers.add("java/lang/Float");
        primitiveWrappers.add("java/lang/Integer");
        primitiveWrappers.add("java/lang/Long");
        primitiveWrappers.add("java/lang/Short");
        PRIMITIVE_WRAPPER_INTERNAL_NAMES = Collections.unmodifiableSet(primitiveWrappers);
    }

    private static final int MAX_CLASS_MAJOR_VERSION = Opcodes.V17;
    private static final String JDK_API_REWRITE_HELPER_INTERNAL_NAME = "com/codename1/impl/JdkApiRewriteHelper";
    private static final String STRING_REGEX_INTERNAL_NAME = "com/codename1/util/regex/StringRegex";
    /// Name and descriptor of every `java.lang.String` member that takes a
    /// regular expression. See the comment in createInvocationRewriteRules:
    /// this list is complete by test, and every entry is rewritten always.
    static final String[][] STRING_REGEX_MEMBERS = {
        {"matches", "(Ljava/lang/String;)Z"},
        {"split", "(Ljava/lang/String;)[Ljava/lang/String;"},
        {"split", "(Ljava/lang/String;I)[Ljava/lang/String;"},
        {"replaceAll", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"},
        {"replaceFirst", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"},
    };
    private static final String SIMD_INTERNAL_NAME = "com/codename1/util/Simd";
    private static final Map<MethodRef, MethodRef> INVOCATION_REWRITE_RULES = createInvocationRewriteRules();
    /// The rules a backend gets: the String regex members alone. The other
    /// rules point at the client's JdkApiRewriteHelper, which the server
    /// runtime does not have; vm/JavaAPI defines those methods itself.
    private static final Map<MethodRef, MethodRef> BACKEND_INVOCATION_REWRITE_RULES = createBackendInvocationRewriteRules();

    private File complianceOutputFile;
    private InvocationRewriteSummary lastInvocationRewriteSummary = new InvocationRewriteSummary();
    private URLClassLoader validationClassLoader;

    private static Map<MethodRef, MethodRef> createBackendInvocationRewriteRules() {
        Map<MethodRef, MethodRef> rules = new LinkedHashMap<MethodRef, MethodRef>();
        for (Map.Entry<MethodRef, MethodRef> rule : INVOCATION_REWRITE_RULES.entrySet()) {
            if (STRING_REGEX_INTERNAL_NAME.equals(rule.getValue().owner)) {
                rules.put(rule.getKey(), rule.getValue());
            }
        }
        return Collections.unmodifiableMap(rules);
    }

    /// The `java.util.regex` rows of [Relocation#JDK_SHIMS], the only rows a
    /// backend applies: the server shares the framework's regex engine
    /// (`com.codename1.util.regex`, marked `SharedWithBackend`), and nothing
    /// else of that table.
    private static Map<String, String> backendRegexRelocation() {
        Map<String, String> map = new HashMap<String, String>();
        for (String[] row : Relocation.JDK_SHIMS) {
            if (row[0].startsWith("java/util/regex/")) {
                map.put(row[0], row[1]);
            }
        }
        return map;
    }

    /// Moves a backend application's `java.util.regex` onto the framework's
    /// engine and its String regex calls onto `StringRegex`, as a client build
    /// does, IN PLACE. vm/JavaAPI has no `java.util.regex` and no String regex
    /// members, so without this every such call is a forbidden reference.
    private InvocationRewriteSummary applyBackendRegexRewrites(File output) throws BuildExecutionException {
        InvocationRewriteSummary summary = new InvocationRewriteSummary();
        List<File> classFiles = new ArrayList<File>();
        collectClassFiles(output, classFiles);
        final Map<String, String> relocation = backendRegexRelocation();
        for (File classFile : classFiles) {
            try {
                byte[] original = FileUtils.readFileToByteArray(classFile);
                final boolean[] moved = new boolean[1];
                ClassReader reader = new ClassReader(original);
                ClassWriter writer = new ClassWriter(0);
                reader.accept(new ClassRemapper(writer, new SimpleRemapper(relocation) {
                    @Override
                    public String map(String key) {
                        String mapped = super.map(key);
                        if (mapped != null) {
                            moved[0] = true;
                        }
                        return mapped;
                    }
                }), 0);
                byte[] relocated = moved[0] ? writer.toByteArray() : original;
                InvocationRewriteResult result = rewriteClassInvocations(relocated, BACKEND_INVOCATION_REWRITE_RULES);
                if (moved[0] || result.rewrittenCallsites > 0) {
                    FileUtils.writeByteArrayToFile(classFile, result.bytes);
                    summary.rewrittenClasses++;
                    summary.rewrittenCallsites += result.rewrittenCallsites;
                }
            } catch (IOException ex) {
                throw new BuildExecutionException("Failed to rewrite regular expressions in " + classFile, ex);
            }
        }
        return summary;
    }

    /// Callsites the last check rewrote, as its report states them.
    int lastRewrittenCallsites() {
        return lastInvocationRewriteSummary.rewrittenCallsites;
    }

    private static Map<MethodRef, MethodRef> createInvocationRewriteRules() {
        Map<MethodRef, MethodRef> rules = new LinkedHashMap<MethodRef, MethodRef>();
        // ====================================================================
        // THE STRING REGEX REWRITE IS UNCONDITIONAL. DO NOT GATE IT, DO NOT
        // MOVE IT, DO NOT GIVE IT A SECOND ENGINE.
        //
        // Every String member that takes a regular expression is redirected,
        // in EVERY application on EVERY target -- the simulator and Android
        // included -- to com.codename1.util.regex.StringRegex. That is what
        // makes `s.split(",")` give the same answer everywhere without a JDK
        // TCK: no target ever runs its own String regex code, so there is
        // nothing to diverge.
        //
        // It was once broken twice at the same time: `matches` was missing
        // from this list, and the full set lived in a rewrite that ran only
        // when a desktop compatibility layer was active, over a different
        // engine than these rules used. The same call then answered
        // differently depending on which layers an application happened to
        // pull in. BytecodeComplianceTest#theStringRegexRewriteIsUnconditional
        // and #everyRegexMemberOfStringIsRewritten fail if any of that comes
        // back: the second derives the list from the JDK's own String, so a
        // member left out here is a test failure, not a silent hole.
        //
        // Method references (`String::matches`) are rewritten too, in
        // rewriteClassInvocations' invokedynamic visitor.
        // ====================================================================
        for (String[] member : STRING_REGEX_MEMBERS) {
            rules.put(MethodRef.virtual("java/lang/String", member[0], member[1]),
                    MethodRef.staticRef(STRING_REGEX_INTERNAL_NAME, member[0],
                            "(Ljava/lang/String;" + member[1].substring(1)));
        }
        // Java 8's static wrapper hash and compare methods (Kotlin data classes
        // call them), onto the helper's identical implementations.
        String[][] wrappers = {
            {"java/lang/Integer", "I"}, {"java/lang/Long", "J"}, {"java/lang/Double", "D"},
            {"java/lang/Float", "F"}, {"java/lang/Boolean", "Z"}, {"java/lang/Character", "C"},
            {"java/lang/Short", "S"}, {"java/lang/Byte", "B"},
        };
        for (String[] w : wrappers) {
            rules.put(MethodRef.staticRef(w[0], "hashCode", "(" + w[1] + ")I"),
                    MethodRef.staticRef(JDK_API_REWRITE_HELPER_INTERNAL_NAME, "hashCode", "(" + w[1] + ")I"));
        }
        for (String[] w : new String[][] {{"java/lang/Boolean", "Z"}, {"java/lang/Character", "C"},
                {"java/lang/Byte", "B"}}) {
            rules.put(MethodRef.staticRef(w[0], "compare", "(" + w[1] + w[1] + ")I"),
                    MethodRef.staticRef(JDK_API_REWRITE_HELPER_INTERNAL_NAME, "compare", "(" + w[1] + w[1] + ")I"));
        }
        return Collections.unmodifiableMap(rules);
    }

    private static boolean isSimdOwner(String owner) {
        return owner != null && SIMD_OWNER_NAMES.contains(owner);
    }

    private static boolean isSimdAllocaMethod(String owner, String name, String descriptor) {
        if (!isSimdOwner(owner)) {
            return false;
        }
        return name != null
                && name.startsWith("alloca")
                && name.length() > "alloca".length()
                && Character.isUpperCase(name.charAt("alloca".length()))
                && isSimdAllocaDescriptor(descriptor);
    }

    private static boolean isSimdAllocaDescriptor(String descriptor) {
        if (descriptor == null) {
            return false;
        }
        Type returnType = Type.getReturnType(descriptor);
        if (returnType == null || returnType.getSort() != Type.ARRAY || returnType.getDimensions() != 1) {
            return false;
        }
        Type elementType = returnType.getElementType();
        int elementSort = elementType.getSort();
        return elementSort == Type.BYTE || elementSort == Type.INT || elementSort == Type.FLOAT;
    }

    /// Runs the check.
    public void execute() throws BuildExecutionException {
        if (shouldSkipComplianceCheck()) {
            return;
        }

        complianceOutputFile = new File(path(host.buildDirectory().getPath(), "codenameone", "compliance_check.txt"));
        getLog().info("Running bytecode compliance check against Codename One Java Runtime API");
        getLog().info("See https://www.codenameone.com/javadoc/ for supported Classes and Methods");

        if (!hasChangedSinceLastCheck()) {
            // The port report is written by the check, so one that is asked
            // for somewhere it has not been written yet is a reason to run.
            File report = portReportTarget();
            if (report == null || report.isFile()) {
                getLog().info("Sources haven't changed since the last compliance check. Skipping check");
                return;
            }
        }

        beforeCheck();

        File outputDir = new File(host.outputDirectory().getPath());
        regenerated = regeneratedClasses(outputDir);
        if (!outputDir.isDirectory()) {
            writeComplianceSuccess("No output classes found for compliance check in " + outputDir.getAbsolutePath(), 0);
            return;
        }

        stats = new ScanStats();
        int rewrittenClassCount = enforceMaxClassVersion(outputDir, MAX_CLASS_MAJOR_VERSION);
        desugarBootstraps(outputDir);
        InvocationRewriteSummary invocationRewriteSummary = applyInvocationRewrites(outputDir);
        lastInvocationRewriteSummary = invocationRewriteSummary;

        // Both calls above rewrite class files IN PLACE -- capping a class to the
        // supported version, and redirecting a call the runtime does not have. If
        // the main class is one of them, its bytes no longer match the digest the
        // build hint manifest recorded, and the simulator -- which has no bytecode
        // reader and so compares the class file itself -- reads a manifest written
        // moments ago as stale and publishes none of the annotated hints.
        //
        // Every pom in this repository runs process-annotations after this goal,
        // where the stamp would be taken from the rewritten bytes anyway. Stamping
        // here as well is what makes that ordering stop mattering: whichever of
        // the two runs last leaves a manifest describing the class on disk. A
        // no-op when there is no manifest, which is every project that declares
        // its hints in codenameone_settings.properties.
        try {
            com.codename1.maven.processors.BuildHintAnnotationProcessor
                    .restampClassDigest(outputDir);
        } catch (IOException ioe) {
            throw new BuildExecutionException(
                    "Could not stamp the build hint manifest under " + outputDir, ioe);
        }

        List<File> dependencyJars = getDependencyJarsForScanning();
        Map<String, ClassMetadata> allowedIndex = buildClassIndex(Arrays.asList(getJavaRuntimeJar(), getCodenameOneJar()));
        Map<String, ClassMetadata> projectAndDependencyIndex = buildClassIndexWithOutput(outputDir, dependencyJars);
        projectAndDependencyIndex.putAll(buildClassIndex(siblingClassRoots));
        if (activeLayers == null) {
            activeLayers = CompatLayers.active(dependencyJars);
        }

        List<Violation> violations = scanProjectClasses(outputDir, allowedIndex, projectAndDependencyIndex);
        // A shared module's classes are checked as they are, never through
        // applyInvocationRewrites, so a call the rewrites would redirect in an
        // application class (String.replaceAll, the wrappers' static hashCode)
        // is reported here instead. That is deliberate. The same classes are
        // translated for the server too, against vm/JavaAPI, which has none of
        // those methods and gets no rewrites (checkBackend applies none, and
        // the server runtime has no JdkApiRewriteHelper). A rewritten client
        // overlay would only move the failure into the native backend build,
        // far from the line that caused it; a shared module keeps to what both
        // runtimes define.
        for (File root : checkedDependencyRoots) {
            if (root != null && root.isDirectory()) {
                violations.addAll(scanProjectClasses(root, allowedIndex, projectAndDependencyIndex));
            }
        }
        ComplianceFindings findings = group(violations);
        portReportFile = writePortReport(outputDir, findings, violations);
        if (!violations.isEmpty()) {
            writeComplianceReport(violations, outputDir, dependencyJars, rewrittenClassCount);
            logViolationSummary(violations);
            throw new BuildFailureException(buildFailureSummary(violations));
        }

        writeComplianceSuccess("Completed compliance check on " + host.finalName(), rewrittenClassCount);
        getLog().info("Invocation rewrite summary: classes rewritten=" + invocationRewriteSummary.rewrittenClasses + ", callsites rewritten=" + invocationRewriteSummary.rewrittenCallsites);
    }

    private Boolean desktopProject;

    /// Whether the classes are a desktop application's: a Swing or JavaFX
    /// layer is among the project's dependencies **and** its classes use
    /// it. The jar alone says nothing -- every generated project has both --
    /// so this asks what the remap step asks ([CompatLayers#active]).
    private boolean isDesktopProject() {
        if (desktopProject == null) {
            boolean desktop = false;
            if (activeLayers == null || activeLayers.contains(CompatLayers.SWING)
                    || activeLayers.contains(CompatLayers.JAVAFX)) {
                try {
                    List<Relocation> used = CompatLayers.active(getDependencyJarsForScanning(),
                            Collections.singletonList(new File(host.outputDirectory().getPath())));
                    desktop = used.contains(CompatLayers.SWING) || used.contains(CompatLayers.JAVAFX);
                } catch (IOException e) {
                    getLog().debug("Could not tell whether this is a desktop application", e);
                }
            }
            desktopProject = Boolean.valueOf(desktop);
        }
        return desktopProject.booleanValue();
    }

    /// The findings of `violations`, arranged for reading.
    private static ComplianceFindings group(List<Violation> violations) {
        ComplianceFindings findings = new ComplianceFindings();
        for (Violation v : violations) {
            if (v.language) {
                findings.addLanguage(null, v.file(), v.line, v.api, v.suggestion);
            } else {
                findings.add(null, v.file(), v.line, v.owner, v.api == null ? v.referencedMember : v.api, v.key);
            }
        }
        return findings;
    }

    /// The report file, or null when the classes are no desktop
    /// application's.
    private File portReportFile;
    private File requestedPortReport;

    /// Where the port report of a desktop application goes, for a plugin
    /// that declares the choice as a parameter of its own; null leaves it to
    /// the `cn1.desktop.report` property and then to the default,
    /// `codenameone/desktop-port-report.md` in the build directory.
    public BytecodeCompliance portReport(File file) {
        this.requestedPortReport = file;
        return this;
    }

    /// Where the port report goes: what a plugin asked for, else the
    /// `cn1.desktop.report` property, else the default in the build
    /// directory; a relative path is the project's. Null for a project that
    /// is no desktop application.
    private File portReportTarget() {
        if (!isDesktopProject()) {
            return null;
        }
        String named = property(DesktopPortReport.PROPERTY);
        File file = requestedPortReport != null ? requestedPortReport : named != null ? new File(named)
                : new File(host.buildDirectory(), DesktopPortReport.DEFAULT_PATH.replace('/', File.separatorChar));
        if (!file.isAbsolute()) {
            file = new File(host.baseDir(), file.getPath());
        }
        return file;
    }

    /// Writes the port report of a desktop application and answers the
    /// file; null for any other project, which has nothing to port.
    private File writePortReport(File outputDir, ComplianceFindings findings, List<Violation> violations)
            throws BuildExecutionException {
        File file = portReportTarget();
        if (file == null) {
            return null;
        }
        String text = new DesktopPortReport(findings)
                .application(stats.applicationClasses, stats.applicationFiles)
                .toolkitCallSites(stats.toolkitCallSites, stats.toolkitCallSitesMissing)
                .newerClassFiles(stats.newerClassFiles, stats.newestClassVersion - 44)
                .render();
        try {
            FileUtils.writeStringToFile(file, text, "UTF-8");
        } catch (IOException ex) {
            throw new BuildExecutionException("Failed to write the desktop port report " + file, ex);
        }
        getLog().info("Desktop port report: " + file.getAbsolutePath());
        return file;
    }

    /// Checks freshly compiled backend application/test classes against the native
    /// JavaAPI, not the client runtime or host JDK. Never skips or consults the
    /// client's success marker. Backend bytecode retains its configured version.
    public void checkBackend(File output, File javaApi, List<File> dependencies)
            throws BuildExecutionException {
        checkBackendBootstraps(output);
        lastInvocationRewriteSummary = applyBackendRegexRewrites(output);
        complianceOutputFile = new File(output.getParentFile(), output.getName() + "-compliance.txt");
        Map<String, ClassMetadata> allowed = buildClassIndex(Collections.singletonList(javaApi));
        Map<String, ClassMetadata> project = buildClassIndexWithOutput(output, dependencies);
        // A dependency must not replace a native Java platform class during checks.
        for (String name : new ArrayList<String>(project.keySet())) {
            if (allowed.containsKey(name)) {
                project.remove(name);
            }
        }
        List<Violation> violations;
        backendCheck = true;
        try {
            violations = scanProjectClasses(output, allowed, project);
        } finally {
            backendCheck = false;
        }
        if (!violations.isEmpty()) {
            writeComplianceReport(violations, output, dependencies, 0);
            throw new BuildFailureException(buildFailureSummary(violations));
        }
    }

    /// Application classes must use bootstraps the native translator implements.
    /// Dependencies are checked by the translator after dead-code elimination.
    /// Record ObjectMethods must be lowered first.
    public void checkBackendBootstraps(File output) throws BuildExecutionException {
        List<File> files = new ArrayList<File>();
        collectClassFiles(output, files);
        final List<String> unsupported = new ArrayList<String>();
        for (final File file : files) {
            try (InputStream input = new BufferedInputStream(new FileInputStream(file))) {
                new ClassReader(input).accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(int access, final String name, final String descriptor,
                            String signature, String[] exceptions) {
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitInvokeDynamicInsn(String invokedName, String invokedDescriptor,
                                    org.objectweb.asm.Handle bootstrap, Object... arguments) {
                                String owner = bootstrap.getOwner();
                                String method = bootstrap.getName();
                                boolean supported = bootstrap.getTag() == Opcodes.H_INVOKESTATIC
                                        && !bootstrap.isInterface()
                                        && (("java/lang/invoke/StringConcatFactory".equals(owner)
                                                && ("makeConcat".equals(method) || "makeConcatWithConstants".equals(method)))
                                            || ("java/lang/invoke/LambdaMetafactory".equals(owner)
                                                && ("metafactory".equals(method) || "altMetafactory".equals(method))));
                                if (!supported) unsupported.add(file + " in " + name + descriptor
                                        + ": " + owner + "." + method);
                            }

                            @Override
                            public void visitLdcInsn(Object value) {
                                if (value instanceof org.objectweb.asm.ConstantDynamic) {
                                    unsupported.add(file + " in " + name + descriptor
                                            + ": dynamic constant " + ((org.objectweb.asm.ConstantDynamic) value).getName());
                                }
                            }
                        };
                    }
                }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            } catch (IOException ex) {
                throw new BuildExecutionException("Could not check native bootstraps in " + file, ex);
            }
        }
        if (!unsupported.isEmpty()) {
            throw new BuildFailureException("Unsupported native bytecode bootstrap(s): " + unsupported
                    + ". The native translator supports lambda and string-concatenation bootstraps; "
                    + "rewrite the unsupported construct before native packaging.");
        }
    }

    private boolean shouldSkipComplianceCheck() {
        if ("true".equals(System.getProperty("skipComplianceCheck", "false"))) {
            return true;
        }
        if ("true".equals(host.projectProperties().getProperty("skipComplianceCheck", "false"))) {
            return true;
        }
        if ("true".equals(System.getProperty("reloadClasses", "false"))) {
            return true;
        }
        return "true".equals(host.projectProperties().getProperty("reloadClasses", "false"));
    }

    private boolean hasChangedSinceLastCheck() {
        if (!complianceOutputFile.exists()) {
            return true;
        }
        try {
            long lastCheck = complianceOutputFile.lastModified();
            if (sourcesModificationTime() > lastCheck) {
                return true;
            }
            if (lastCheckFailed()) {
                // A failure report is not a completed check. Without this a
                // rerun with unchanged sources would skip straight past the
                // violations that just failed the build.
                return true;
            }
            // The invocation rewrites and the class-version cap mutate the
            // compiled classes in place, so gating on source mtimes alone is
            // not enough: a later compile pass can regenerate target/classes
            // with unchanged sources (e.g. another `mvn package` re-running
            // javac), silently shedding the rewrites. Shipping such classes
            // breaks device builds -- the iOS translator emits calls to
            // virtual_java_lang_String_replaceAll etc. that ParparVM's
            // JavaAPI never declares. Re-run whenever any compiled class is
            // newer than the last check; the marker is written after the
            // rewrites, so an up-to-date output tree stays skippable.
            return getCompiledClassesModificationTime() > lastCheck;
        } catch (IOException ex) {
            getLog().error("Failed to check sources/classes modification time for compliance check", ex);
            return true;
        }
    }

    private boolean lastCheckFailed() throws IOException {
        String content = FileUtils.readFileToString(complianceOutputFile, "UTF-8");
        return content.startsWith(FAILURE_REPORT_HEADER);
    }

    private static final FilenameFilter CLASS_FILES_FILTER = (dir, name) -> name.endsWith(".class");

    long getCompiledClassesModificationTime() {
        long mTime = lastModifiedRecursive(new File(host.outputDirectory().getPath()), CLASS_FILES_FILTER);
        // With kotlin.compiler.incremental the Kotlin compiler writes to its
        // own output tree which executeImpl copies into the output directory,
        // so fresh classes can sit there before any copy has happened.
        File kotlinIncrementalOutputDir = new File(path(host.buildDirectory().getPath(), "kotlin-ic", "compile", "classes"));
        if (kotlinIncrementalOutputDir.exists()) {
            mTime = Math.max(mTime, lastModifiedRecursive(kotlinIncrementalOutputDir, CLASS_FILES_FILTER));
        }
        // The sibling modules checked with these classes (a `shared` module of
        // DTOs and contracts). They are compiled by their own module, so a
        // change to one alone leaves this module's sources and classes as they
        // were, and the check would be skipped without reading the new ones.
        for (File root : checkedDependencyRoots) {
            mTime = Math.max(mTime, lastModifiedRecursive(root, CLASS_FILES_FILTER));
        }
        return mTime;
    }

    private void writeComplianceSuccess(String message, int rewrittenClassCount) throws BuildExecutionException {
        complianceOutputFile.getParentFile().mkdirs();
        try {
            StringBuilder content = new StringBuilder();
            content.append(message).append("\n");
            content.append("Rewritten class files to Java 17 major version: ").append(rewrittenClassCount).append("\n");
            content.append(newerClassFilesNote());
            content.append("Rewritten JDK API callsites: ").append(lastInvocationRewriteSummary.rewrittenCallsites)
                    .append(" across ").append(lastInvocationRewriteSummary.rewrittenClasses).append(" class(es)").append("\n");
            FileUtils.writeStringToFile(complianceOutputFile, content.toString(), "UTF-8");
        } catch (IOException ex) {
            throw new BuildExecutionException("Failed to write compliance file", ex);
        }
    }

    private static final String FAILURE_REPORT_HEADER = "Codename One compliance check failed.";

    private void writeComplianceReport(List<Violation> violations, File outputDir, List<File> dependencyJars, int rewrittenClassCount) throws BuildExecutionException {
        StringBuilder report = new StringBuilder();
        report.append(FAILURE_REPORT_HEADER).append("\n");
        report.append("Project: ").append(host.finalName()).append("\n");
        report.append("Output classes: ").append(outputDir.getAbsolutePath()).append("\n");
        report.append("Dependency jars scanned: ").append(dependencyJars.size()).append("\n");
        report.append("Rewritten class files to Java 17 major version: ").append(rewrittenClassCount).append("\n");
        report.append(newerClassFilesNote()).append("\n");
        report.append("Rewritten JDK API callsites: ").append(lastInvocationRewriteSummary.rewrittenCallsites)
                .append(" across ").append(lastInvocationRewriteSummary.rewrittenClasses).append(" class(es)").append("\n\n");
        ComplianceFindings findings = group(violations);
        report.append(findings.summary()).append("\n\n");
        if (portReportFile != null) {
            report.append("The port report, which lists the same findings by source file, is ")
                    .append(portReportFile.getAbsolutePath()).append("\n\n");
        }
        report.append(findings.report());
        if (violations.size() <= MAX_DETAILED_VIOLATIONS) {
            report.append("Violations (").append(violations.size()).append(")\n");
            report.append("========================================\n");
            int i = 1;
            for (Violation violation : violations) {
                report.append(i++).append(") ").append(violation.render()).append("\n\n");
            }
        }

        complianceOutputFile.getParentFile().mkdirs();
        try {
            FileUtils.writeStringToFile(complianceOutputFile, report.toString(), "UTF-8");
        } catch (IOException ex) {
            throw new BuildExecutionException("Failed to write compliance report", ex);
        }
    }

    /// Up to this many violations are each spelled out, in the message and
    /// in the file, the way a single one always was. Beyond it only the
    /// grouped report is of any use: nobody reads the 3,000th entry.
    private static final int MAX_LISTED_VIOLATIONS = 5;

    /// Up to this many violations are each written out in full in the
    /// compliance file, after the grouped report.
    private static final int MAX_DETAILED_VIOLATIONS = 50;

    private String buildFailureSummary(List<Violation> violations) {
        StringBuilder sb = new StringBuilder();
        sb.append("Compliance check failed with ").append(violations.size()).append(" forbidden API reference");
        if (violations.size() != 1) {
            sb.append("s");
        }
        sb.append(".\n");
        sb.append("See ").append(complianceOutputFile.getAbsolutePath()).append(" for the full report.\n");
        if (violations.size() > MAX_LISTED_VIOLATIONS) {
            sb.append(group(violations).summary());
            if (portReportFile != null) {
                sb.append("\nWhat to change, file by file: ").append(portReportFile.getAbsolutePath());
            }
            return sb.toString();
        }
        sb.append("First ").append(violations.size()).append(" violation(s):");
        for (Violation v : violations) {
            sb.append("\n - ").append(v.renderInline());
        }
        return sb.toString();
    }

    private void logViolationSummary(List<Violation> violations) {
        getLog().error("Bytecode compliance check found " + violations.size() + " violation(s).");
        getLog().error("Detailed report written to " + complianceOutputFile.getAbsolutePath());
        if (violations.size() > MAX_LISTED_VIOLATIONS) {
            // The failure itself carries the grouped summary.
            return;
        }
        for (int i = 0; i < violations.size(); i++) {
            getLog().error("[" + (i + 1) + "] " + violations.get(i).renderInline());
        }
    }

    /// What became of class files newer than the device format, as a line
    /// of the compliance file; empty when there were none.
    private String newerClassFilesNote() {
        if (stats.newerClassFiles == 0) {
            return "";
        }
        return stats.newerClassFiles + " class file(s) were compiled for a Java newer than 17 (up to Java "
                + (stats.newestClassVersion - 44) + ") and were rewritten to the Java 17 class format. "
                + "What they call, by instruction or by invokedynamic, is checked like any other class's.\n";
    }


    private int enforceMaxClassVersion(File outputDir, final int maxVersion) throws BuildExecutionException {
        List<File> classFiles = new ArrayList<File>();
        collectClassFiles(outputDir, classFiles);
        int rewritten = 0;
        for (File classFile : classFiles) {
            try {
                byte[] originalBytes = FileUtils.readFileToByteArray(classFile);
                ClassVersionInfo versionInfo = readClassVersion(originalBytes);
                if (versionInfo.majorVersion > maxVersion) {
                    byte[] rewrittenBytes = rewriteClassVersion(originalBytes, maxVersion);
                    FileUtils.writeByteArrayToFile(classFile, rewrittenBytes);
                    rewritten++;
                    stats.newestClassVersion = Math.max(stats.newestClassVersion, versionInfo.majorVersion);
                    getLog().debug("Rewrote class major version " + versionInfo.majorVersion + " -> " + maxVersion + " for " + classFile.getAbsolutePath());
                }
            } catch (IOException ex) {
                throw new BuildExecutionException("Failed to enforce class version for " + classFile, ex);
            }
        }
        stats.newerClassFiles = rewritten;
        if (rewritten > 0) {
            getLog().info("Rewrote " + rewritten + " class file(s) to Java 17 major version " + maxVersion
                    + ": they were compiled for a newer Java (up to Java " + (stats.newestClassVersion - 44)
                    + "). What they call, by instruction or by invokedynamic, is checked like any other class's");
        }
        return rewritten;
    }

    /// Gives every record its `equals`, `hashCode` and `toString`, and every
    /// pattern switch its test, as plain methods ([RecordDesugar]). A project
    /// with a compatibility layer had this done by the remap step, and then
    /// nothing here is rewritten; a plain application's classes come
    /// straight from javac, and no translator implements the two bootstrap
    /// classes they call. Whatever is left afterwards is what the scan
    /// reports.
    private void desugarBootstraps(File outputDir) throws BuildExecutionException {
        List<File> classFiles = new ArrayList<File>();
        collectClassFiles(outputDir, classFiles);
        int rewritten = 0;
        for (File classFile : classFiles) {
            try {
                byte[] originalBytes = FileUtils.readFileToByteArray(classFile);
                byte[] rewrittenBytes = RecordDesugar.apply(originalBytes);
                if (rewrittenBytes != originalBytes) {
                    validateClass(rewrittenBytes, classFile, outputDir);
                    FileUtils.writeByteArrayToFile(classFile, rewrittenBytes);
                    rewritten++;
                }
            } catch (IOException ex) {
                throw new BuildExecutionException("Failed to rewrite the record and switch methods of " + classFile,
                        ex);
            }
        }
        if (rewritten > 0) {
            getLog().info("Generated the record and pattern-switch methods of " + rewritten + " class file(s)");
        }
    }

    private ClassVersionInfo readClassVersion(byte[] classBytes) {
        final ClassVersionInfo out = new ClassVersionInfo();
        ClassReader reader = new ClassReader(classBytes);
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
                out.majorVersion = version;
                out.className = name;
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return out;
    }

    private byte[] rewriteClassVersion(byte[] classBytes, final int maxVersion) {
        ClassReader reader = new ClassReader(classBytes);
        ClassWriter writer = new ClassWriter(reader, 0);
        ClassVisitor visitor = new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
                int effectiveVersion = version > maxVersion ? maxVersion : version;
                super.visit(effectiveVersion, access, name, signature, superName, interfaces);
            }
        };
        reader.accept(visitor, 0);
        return writer.toByteArray();
    }

    private InvocationRewriteSummary applyInvocationRewrites(File outputDir) throws BuildExecutionException {
        InvocationRewriteSummary summary = new InvocationRewriteSummary();
        List<File> classFiles = new ArrayList<File>();
        collectClassFiles(outputDir, classFiles);
        try {
            for (File classFile : classFiles) {
                try {
                    byte[] originalBytes = FileUtils.readFileToByteArray(classFile);
                    InvocationRewriteResult rewriteResult = rewriteClassInvocations(originalBytes, INVOCATION_REWRITE_RULES);
                    if (rewriteResult.rewrittenCallsites > 0) {
                        validateClass(rewriteResult.bytes, classFile, outputDir);
                        FileUtils.writeByteArrayToFile(classFile, rewriteResult.bytes);
                        summary.rewrittenClasses++;
                        summary.rewrittenCallsites += rewriteResult.rewrittenCallsites;
                        getLog().info("Applied " + rewriteResult.rewrittenCallsites + " invocation rewrite(s) in " + classFile.getAbsolutePath());
                    }
                } catch (IOException ex) {
                    throw new BuildExecutionException("Failed to rewrite invocations for " + classFile, ex);
                }
            }
        } finally {
            closeValidationClassLoader();
        }
        return summary;
    }

    /// `classBytes` with every invocation rewrite rule applied, as a build
    /// applies them: for tests that run a class the way it ships.
    static byte[] rewriteInvocations(byte[] classBytes) {
        return rewriteClassInvocations(classBytes, INVOCATION_REWRITE_RULES).bytes;
    }

    /// Applies the invocation rewrites to every class in `jar`, in place, and
    /// answers how many callsites were redirected.
    ///
    /// The goal itself rewrites only the module's own output directory. A
    /// dependency jar is merged into the staged jar as it is, so a library
    /// calling `String.replaceAll` reached the iOS translator unchanged and
    /// became a call to `virtual_java_lang_String_replaceAll...`, a function
    /// vm/JavaAPI never defines: a green build and an Xcode compile error
    /// (issue #6363). The staged jar is everything that ships, so rewriting it
    /// covers dependencies and cn1libs built before a rule existed alike. The
    /// rewrite is idempotent; classes the goal already rewrote are unchanged.
    public static int rewriteInvocationsInJar(File jar) throws IOException {
        File rewritten = new File(jar.getPath() + ".rewrite.tmp");
        int callsites = 0;
        // Read in physical order and write with Ant's stream: the staged jar is
        // merged by Ant's zip task, which keeps duplicate entries (one per
        // input jar that carries, say, META-INF/cn1/orm-enhanced-dependencies.list),
        // and java.util.zip.ZipOutputStream refuses a duplicate name. Every
        // entry is copied as it is, duplicates included, so the jar the
        // builder reads differs only in the rewritten classes.
        java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(
                new java.io.BufferedInputStream(new java.io.FileInputStream(jar)));
        try {
            org.apache.tools.zip.ZipOutputStream out = new org.apache.tools.zip.ZipOutputStream(rewritten);
            try {
                java.util.zip.ZipEntry entry;
                while ((entry = in.getNextEntry()) != null) {
                    byte[] bytes = org.apache.commons.io.IOUtils.toByteArray(in);
                    if (!entry.isDirectory() && entry.getName().endsWith(".class")
                            && !entry.getName().startsWith("META-INF/")) {
                        InvocationRewriteResult result = rewriteClassInvocations(bytes, INVOCATION_REWRITE_RULES);
                        if (result.rewrittenCallsites > 0) {
                            bytes = result.bytes;
                            callsites += result.rewrittenCallsites;
                        }
                    }
                    org.apache.tools.zip.ZipEntry copy = new org.apache.tools.zip.ZipEntry(entry.getName());
                    copy.setTime(entry.getTime());
                    out.putNextEntry(copy);
                    out.write(bytes);
                    out.closeEntry();
                }
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
        if (callsites == 0) {
            FileUtils.deleteQuietly(rewritten);
            return 0;
        }
        FileUtils.deleteQuietly(jar);
        FileUtils.moveFile(rewritten, jar);
        return callsites;
    }

    private static InvocationRewriteResult rewriteClassInvocations(byte[] classBytes,
            final Map<MethodRef, MethodRef> rules) {
        final InvocationRewriteResult result = new InvocationRewriteResult();
        final ClassReader reader = new ClassReader(classBytes);
        final ClassWriter writer = new ClassWriter(reader, 0);
        ClassVisitor visitor = new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                MethodVisitor delegate = super.visitMethod(access, name, descriptor, signature, exceptions);
                return new MethodVisitor(Opcodes.ASM9, delegate) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String methodName, String methodDescriptor, boolean isInterface) {
                        MethodRef source = new MethodRef(opcode, owner, methodName, methodDescriptor);
                        MethodRef target = rules.get(source);
                        if (target != null) {
                            result.rewrittenCallsites++;
                            super.visitMethodInsn(target.opcode, target.owner, target.name, target.descriptor, false);
                            return;
                        }
                        super.visitMethodInsn(opcode, owner, methodName, methodDescriptor, isInterface);
                    }

                    @Override
                    public void visitInvokeDynamicInsn(String indyName, String indyDescriptor, Handle bootstrap,
                            Object... arguments) {
                        Object[] moved = arguments;
                        for (int i = 0; i < arguments.length; i++) {
                            if (!(arguments[i] instanceof Handle)) {
                                continue;
                            }
                            Handle h = (Handle) arguments[i];
                            int opcode = h.getTag() == Opcodes.H_INVOKESTATIC ? Opcodes.INVOKESTATIC
                                    : h.getTag() == Opcodes.H_INVOKEVIRTUAL ? Opcodes.INVOKEVIRTUAL : -1;
                            MethodRef target = opcode < 0 ? null
                                    : rules.get(new MethodRef(opcode, h.getOwner(), h.getName(), h.getDesc()));
                            if (target == null) {
                                continue;
                            }
                            if (moved == arguments) {
                                moved = arguments.clone();
                            }
                            // A reference to an instance method takes its receiver
                            // first, which is what the static stand-in takes.
                            moved[i] = new Handle(Opcodes.H_INVOKESTATIC, target.owner, target.name,
                                    target.descriptor, false);
                            result.rewrittenCallsites++;
                        }
                        super.visitInvokeDynamicInsn(indyName, indyDescriptor, bootstrap, moved);
                    }
                };
            }
        };
        reader.accept(visitor, 0);
        result.bytes = result.rewrittenCallsites > 0 ? writer.toByteArray() : classBytes;
        return result;
    }

    private void validateClass(byte[] classBytes, File classFile, File outputDir) throws BuildExecutionException {
        ClassLoader loader = getValidationClassLoader(outputDir);
        try {
            StringWriter stringWriter = new StringWriter();
            PrintWriter printWriter = new PrintWriter(stringWriter);
            CheckClassAdapter.verify(new ClassReader(classBytes), loader, false, printWriter);
            printWriter.flush();
            String validationOutput = stringWriter.toString().trim();
            if (!validationOutput.isEmpty()) {
                if (isUnresolvableTypeOutput(validationOutput)) {
                    getLog().debug("Skipping deep verification for " + classFile.getName()
                            + ": referenced type(s) not on classpath. Output: " + validationOutput);
                    return;
                }
                throw new BuildExecutionException("Bytecode validation failed for " + classFile + ": " + validationOutput);
            }
        } catch (RuntimeException ex) {
            if (isUnresolvableTypeCause(ex)) {
                getLog().debug("Skipping deep verification for " + classFile.getName()
                        + ": referenced type(s) not on classpath (" + ex.getMessage() + ").");
                return;
            }
            throw new BuildExecutionException("Bytecode validation failed for " + classFile, ex);
        }
    }

    private ClassLoader getValidationClassLoader(File outputDir) {
        if (validationClassLoader != null) {
            return validationClassLoader;
        }
        List<URL> urls = new ArrayList<URL>();
        try {
            if (outputDir != null && outputDir.isDirectory()) {
                urls.add(outputDir.toURI().toURL());
            }
            if (host != null) {
                for (File jar : getDependencyJarsForScanning()) {
                    if (jar != null && jar.exists()) {
                        urls.add(jar.toURI().toURL());
                    }
                }
            }
        } catch (MalformedURLException ex) {
            getLog().debug("Failed to assemble validation classloader URLs; falling back to plugin classloader.", ex);
            return getClass().getClassLoader();
        }
        validationClassLoader = new URLClassLoader(urls.toArray(new URL[0]), getClass().getClassLoader());
        return validationClassLoader;
    }

    private void closeValidationClassLoader() {
        if (validationClassLoader != null) {
            try {
                validationClassLoader.close();
            } catch (IOException ex) {
                getLog().debug("Failed to close validation classloader", ex);
            }
            validationClassLoader = null;
        }
    }

    private static boolean isUnresolvableTypeCause(Throwable ex) {
        Throwable t = ex;
        while (t != null) {
            if (t instanceof ClassNotFoundException || t instanceof TypeNotPresentException || t instanceof NoClassDefFoundError) {
                return true;
            }
            t = t.getCause();
        }
        return false;
    }

    private static boolean isUnresolvableTypeOutput(String output) {
        return output.contains("ClassNotFoundException")
                || output.contains("TypeNotPresentException")
                || output.contains("NoClassDefFoundError")
                || output.contains(" not present");
    }

    private List<Violation> scanProjectClasses(File outputDir, final Map<String, ClassMetadata> allowedIndex, final Map<String, ClassMetadata> projectAndDependencyIndex) throws BuildExecutionException {
        List<File> classFiles = new ArrayList<File>();
        collectClassFiles(outputDir, classFiles);
        List<Violation> violations = new ArrayList<Violation>();
        for (File classFile : classFiles) {
            try {
                InputStream inputStream = new BufferedInputStream(new FileInputStream(classFile));
                try {
                    ClassReader reader = new ClassReader(inputStream);
                    reader.accept(new ComplianceScanner(classFile, outputDir, allowedIndex, projectAndDependencyIndex, violations), ClassReader.SKIP_FRAMES);
                    addSemanticStackViolations(classFile, outputDir, reader, violations);
                } finally {
                    inputStream.close();
                }
            } catch (IOException ex) {
                throw new BuildExecutionException("Failed to scan class " + classFile, ex);
            }
        }
        return violations;
    }

    private void addSemanticStackViolations(File classFile, File outputDir, ClassReader reader, List<Violation> violations) throws IOException, BuildExecutionException {
        ClassNode classNode = new ClassNode();
        reader.accept(classNode, ClassReader.EXPAND_FRAMES);
        for (MethodNode method : classNode.methods) {
            if (method.instructions == null || method.instructions.size() == 0) {
                continue;
            }
            Frame<BasicValue>[] frames;
            try {
                Analyzer<BasicValue> analyzer = new Analyzer<BasicValue>(new SimdAllocaInterpreter());
                frames = analyzer.analyze(classNode.name, method);
            } catch (AnalyzerException ex) {
                throw new BuildExecutionException("Failed to analyze bytecode semantics for " + classFile + " in " + classNode.name + "#" + method.name + method.desc, ex);
            }
            for (AbstractInsnNode instruction = method.instructions.getFirst(); instruction != null; instruction = instruction.getNext()) {
                int index = method.instructions.indexOf(instruction);
                Frame<BasicValue> frame = frames[index];
                if (frame == null) {
                    continue;
                }
                int opcode = instruction.getOpcode();
                if (opcode == Opcodes.MONITORENTER) {
                    BasicValue lockValue = frame.getStack(frame.getStackSize() - 1);
                    if (isPrimitiveWrapperValue(lockValue)) {
                        addSemanticViolation(violations, classFile, outputDir, classNode.name, method,
                                "Synchronization on primitive wrapper " + lockValue.getType().getInternalName(),
                                "Use a dedicated Object lock instead of synchronizing on primitive wrapper values.");
                    }
                    continue;
                }
                if (opcode == Opcodes.ARETURN) {
                    if (isAllocaValue(frame.getStack(frame.getStackSize() - 1))) {
                        addSemanticViolation(violations, classFile, outputDir, classNode.name, method,
                                "SIMD alloca value returned from method",
                                "Keep SIMD alloca scratch arrays method-local and only pass them to Simd methods.");
                    }
                    continue;
                }
                if (opcode == Opcodes.PUTSTATIC) {
                    if (isAllocaValue(frame.getStack(frame.getStackSize() - 1))) {
                        addSemanticViolation(violations, classFile, outputDir, classNode.name, method,
                                "SIMD alloca value stored into static field",
                                "Keep SIMD alloca scratch arrays method-local and only pass them to Simd methods.");
                    }
                    continue;
                }
                if (opcode == Opcodes.PUTFIELD) {
                    if (isAllocaValue(frame.getStack(frame.getStackSize() - 1))) {
                        addSemanticViolation(violations, classFile, outputDir, classNode.name, method,
                                "SIMD alloca value stored into instance field",
                                "Keep SIMD alloca scratch arrays method-local and only pass them to Simd methods.");
                    }
                    continue;
                }
                if (opcode == Opcodes.AASTORE) {
                    if (isAllocaValue(frame.getStack(frame.getStackSize() - 1))) {
                        addSemanticViolation(violations, classFile, outputDir, classNode.name, method,
                                "SIMD alloca value stored into object array",
                                "Keep SIMD alloca scratch arrays method-local and only pass them to Simd methods.");
                    }
                    continue;
                }
                if (instruction instanceof MethodInsnNode) {
                    MethodInsnNode methodInsn = (MethodInsnNode) instruction;
                    int argumentCount = Type.getArgumentTypes(methodInsn.desc).length;
                    boolean usesAlloca = false;
                    for (int i = 0; i < argumentCount; i++) {
                        if (isAllocaValue(frame.getStack(frame.getStackSize() - 1 - i))) {
                            usesAlloca = true;
                            break;
                        }
                    }
                    // Non-static calls also consume the receiver object from the stack.
                    if (!usesAlloca && opcode != Opcodes.INVOKESTATIC
                            && isAllocaValue(frame.getStack(frame.getStackSize() - 1 - argumentCount))) {
                        usesAlloca = true;
                    }
                    if (usesAlloca && !isSimdOwner(methodInsn.owner)) {
                        addSemanticViolation(violations, classFile, outputDir, classNode.name, method,
                                "SIMD alloca value passed to non-Simd method " + methodInsn.owner + "#" + methodInsn.name + methodInsn.desc,
                                "Keep SIMD alloca scratch arrays method-local and only pass them to Simd methods.");
                    }
                    continue;
                }
                if (instruction instanceof InvokeDynamicInsnNode) {
                    Type[] args = Type.getArgumentTypes(((InvokeDynamicInsnNode) instruction).desc);
                    for (int i = 0; i < args.length; i++) {
                        if (isAllocaValue(frame.getStack(frame.getStackSize() - 1 - i))) {
                            addSemanticViolation(violations, classFile, outputDir, classNode.name, method,
                                    "SIMD alloca value passed to invokedynamic",
                                    "Keep SIMD alloca scratch arrays method-local and only pass them to Simd methods.");
                            break;
                        }
                    }
                }
            }
        }
    }

    private void addSemanticViolation(List<Violation> violations, File classFile, File outputDir, String sourceClass, MethodNode method, String referencedMember, String suggestion) {
        String relativePath = classFile.getAbsolutePath().replace(outputDir.getAbsolutePath(), "");
        if (relativePath.startsWith(File.separator)) {
            relativePath = relativePath.substring(1);
        }
        violations.add(new Violation(sourceClass, method.name + method.desc, referencedMember,
                suggestion, relativePath));
    }

    private static boolean isAllocaValue(BasicValue value) {
        return value instanceof SimdAllocaValue && ((SimdAllocaValue) value).alloca;
    }

    private static boolean isPrimitiveWrapperValue(BasicValue value) {
        if (value == null || value.getType() == null || value.getType().getSort() != Type.OBJECT) {
            return false;
        }
        return PRIMITIVE_WRAPPER_INTERNAL_NAMES.contains(value.getType().getInternalName());
    }

    private static final class SimdAllocaValue extends BasicValue {
        private final boolean alloca;

        private SimdAllocaValue(Type type, boolean alloca) {
            super(type);
            this.alloca = alloca;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (obj == null || obj.getClass() != SimdAllocaValue.class) {
                return false;
            }
            SimdAllocaValue other = (SimdAllocaValue) obj;
            Type type = getType();
            Type otherType = other.getType();
            if (type == null ? otherType != null : !type.equals(otherType)) {
                return false;
            }
            return alloca == other.alloca;
        }

        @Override
        public int hashCode() {
            Type type = getType();
            return 31 * (type != null ? type.hashCode() : 0) + (alloca ? 1 : 0);
        }
    }

    private static final class SimdAllocaInterpreter extends BasicInterpreter {
        private SimdAllocaInterpreter() {
            super(Opcodes.ASM9);
        }

        @Override
        public BasicValue newValue(Type type) {
            if (type == null) {
                return BasicValue.UNINITIALIZED_VALUE;
            }
            if (type == Type.VOID_TYPE) {
                return null;
            }
            return new SimdAllocaValue(type, false);
        }

        @Override
        public BasicValue copyOperation(AbstractInsnNode insn, BasicValue value) throws AnalyzerException {
            return value;
        }

        @Override
        public BasicValue unaryOperation(AbstractInsnNode insn, BasicValue value) throws AnalyzerException {
            BasicValue base = super.unaryOperation(insn, value);
            if (base == null) {
                return null;
            }
            return new SimdAllocaValue(base.getType(), isAllocaValue(value));
        }

        @Override
        public BasicValue binaryOperation(AbstractInsnNode insn, BasicValue value1, BasicValue value2) throws AnalyzerException {
            BasicValue base = super.binaryOperation(insn, value1, value2);
            if (base == null) {
                return null;
            }
            return new SimdAllocaValue(base.getType(), isAllocaValue(value1) || isAllocaValue(value2));
        }

        @Override
        public BasicValue ternaryOperation(AbstractInsnNode insn, BasicValue value1, BasicValue value2, BasicValue value3) throws AnalyzerException {
            BasicValue base = super.ternaryOperation(insn, value1, value2, value3);
            if (base == null) {
                return null;
            }
            return new SimdAllocaValue(base.getType(), isAllocaValue(value1) || isAllocaValue(value2) || isAllocaValue(value3));
        }

        @Override
        public BasicValue naryOperation(AbstractInsnNode insn, List<? extends BasicValue> values) throws AnalyzerException {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode methodInsn = (MethodInsnNode) insn;
                if (isSimdAllocaMethod(methodInsn.owner, methodInsn.name, methodInsn.desc)) {
                    return new SimdAllocaValue(Type.getReturnType(methodInsn.desc), true);
                }
            }
            BasicValue base = super.naryOperation(insn, values);
            if (base == null) {
                return null;
            }
            boolean alloca = false;
            for (BasicValue value : values) {
                if (isAllocaValue(value)) {
                    alloca = true;
                    break;
                }
            }
            return new SimdAllocaValue(base.getType(), alloca);
        }

        @Override
        public BasicValue merge(BasicValue value1, BasicValue value2) {
            boolean alloca = isAllocaValue(value1) || isAllocaValue(value2);
            // Compare the types, not the values: BasicInterpreter's own
            // constants (LCONST_1 pushes BasicValue.LONG_VALUE) are not
            // SimdAllocaValues, so equals() fails against ours for the same
            // type and super.merge() would widen a long to a one-slot
            // UNINITIALIZED_VALUE -- the next DUP2 then reports "Illegal use
            // of DUP2" on bytecode ASM's plain analyzer accepts.
            Type t1 = value1.getType();
            if (t1 != null && t1.equals(value2.getType())) {
                return new SimdAllocaValue(t1, alloca);
            }
            if (isReferenceValue(value1) && isReferenceValue(value2)) {
                return new SimdAllocaValue(Type.getObjectType("java/lang/Object"), alloca);
            }
            BasicValue base = super.merge(value1, value2);
            if (base == null) {
                return null;
            }
            return new SimdAllocaValue(base.getType(), alloca);
        }
    }

    private static boolean isReferenceValue(BasicValue value) {
        if (value == null || value.getType() == null) {
            return false;
        }
        int sort = value.getType().getSort();
        return sort == Type.OBJECT || sort == Type.ARRAY;
    }

    /// Class files under the output that the annotation processors wrote on
    /// the last build and will write again after this check
    /// ([AnnotationProcessing#generatedList(File)]). A clean build checks none
    /// of them, as they do not exist yet; an incremental one used to check
    /// last build's copies, and fail on a stale mapper that still called the
    /// old constructor of a shared record that has since changed.
    private Set<String> regenerated = Collections.emptySet();

    private static Set<String> regeneratedClasses(File outputDir) {
        File list = AnnotationProcessing.generatedList(outputDir);
        if (!list.isFile()) {
            return Collections.emptySet();
        }
        Set<String> out = new HashSet<String>();
        try {
            for (String line : FileUtils.readLines(list, "UTF-8")) {
                String name = line.trim();
                if (name.length() > 0) {
                    out.add(new File(outputDir, name + ".class").getAbsolutePath());
                }
            }
        } catch (IOException unreadable) {
            return Collections.emptySet();
        }
        return out;
    }

    private void collectClassFiles(File file, List<File> out) {
        if (file == null || !file.exists()) {
            return;
        }
        if (file.isFile() && file.getName().endsWith(".class")) {
            if (!regenerated.contains(file.getAbsolutePath())) {
                out.add(file);
            }
            return;
        }
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null) {
                return;
            }
            for (File child : children) {
                collectClassFiles(child, out);
            }
        }
    }

    private Map<String, ClassMetadata> buildClassIndexWithOutput(File outputDir, List<File> dependencyJars) throws BuildExecutionException {
        Map<String, ClassMetadata> index = buildClassIndex(Collections.singletonList(outputDir));
        Map<String, ClassMetadata> dependencyIndex = buildClassIndex(dependencyJars);
        for (Map.Entry<String, ClassMetadata> entry : dependencyIndex.entrySet()) {
            index.putIfAbsent(entry.getKey(), entry.getValue());
        }
        return index;
    }

    private Map<String, ClassMetadata> buildClassIndex(List<File> roots) throws BuildExecutionException {
        Map<String, ClassMetadata> index = new HashMap<String, ClassMetadata>();
        for (File root : roots) {
            if (root == null || !root.exists()) {
                continue;
            }
            if (root.isDirectory()) {
                List<File> classFiles = new ArrayList<File>();
                collectClassFiles(root, classFiles);
                for (File classFile : classFiles) {
                    try {
                        InputStream inputStream = new BufferedInputStream(new FileInputStream(classFile));
                        try {
                            ClassMetadata metadata = readClassMetadata(inputStream, classFile.getAbsolutePath());
                            if (metadata != null) {
                                index.putIfAbsent(metadata.name, metadata);
                            }
                        } finally {
                            inputStream.close();
                        }
                    } catch (IOException ex) {
                        throw new BuildExecutionException("Failed reading class metadata from " + classFile, ex);
                    }
                }
            } else if (isClassArchive(root)) {
                try {
                    indexArchive(root, index);
                } catch (IOException ex) {
                    throw new BuildExecutionException("Failed reading jar metadata from " + root, ex);
                }
            }
        }
        return index;
    }

    private void indexArchive(File archive, Map<String, ClassMetadata> index) throws IOException {
        InputStream fis = new BufferedInputStream(new FileInputStream(archive));
        try {
            indexArchiveStream(fis, archive.getAbsolutePath(), index,
                    CompatLayers.EVERY.layerOf(archive) != null);
        } finally {
            fis.close();
        }
    }

    private void indexArchiveStream(InputStream archiveStream, String sourcePrefix, Map<String, ClassMetadata> index) throws IOException {
        indexArchiveStream(archiveStream, sourcePrefix, index, false);
    }

    /// `relocated`: a compatibility layer's runtime, which the remap step
    /// ships relocated; its classes are indexed under those names too, so a
    /// pass checked before the runtime is copied in (Gradle's Kotlin pass)
    /// resolves the relocated references.
    private void indexArchiveStream(InputStream archiveStream, String sourcePrefix, Map<String, ClassMetadata> index,
                                    boolean relocated) throws IOException {
        ZipInputStream zip = new ZipInputStream(archiveStream);
        try {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                String entryName = entry.getName();
                byte[] bytes = readAllBytes(zip);
                if (entryName.endsWith(".class")) {
                    if (shouldSkipArchiveClassEntry(entryName)) {
                        continue;
                    }
                    ClassMetadata metadata = readClassMetadata(new ByteArrayInputStream(bytes), sourcePrefix + "!" + entryName);
                    ClassMetadata moved = null;
                    if (relocated) {
                        moved = readClassMetadata(new ByteArrayInputStream(CompatLayers.EVERY.remap(bytes)),
                                sourcePrefix + "!" + entryName);
                    }
                    // A runtime authored under the names it ships with (the
                    // Swing layer's) keeps its name through relocation. It is
                    // then one class, not two, and the relocated reading is
                    // the one to keep: its members name the classes the
                    // device has, as the application's relocated calls do.
                    if (metadata != null && (moved == null || !metadata.name.equals(moved.name))) {
                        index.putIfAbsent(metadata.name, metadata);
                    }
                    if (moved != null) {
                        index.putIfAbsent(moved.name, moved);
                    }
                } else if (isClassArchiveName(entryName)) {
                    indexArchiveStream(new ByteArrayInputStream(bytes), sourcePrefix + "!" + entryName, index);
                }
            }
        } finally {
            zip.close();
        }
    }

    private byte[] readAllBytes(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int len;
        while ((len = input.read(buffer)) != -1) {
            out.write(buffer, 0, len);
        }
        return out.toByteArray();
    }

    private boolean shouldSkipArchiveClassEntry(String name) {
        if (name == null || name.isEmpty()) {
            return true;
        }
        if (!name.endsWith(".class")) {
            return true;
        }
        if ("module-info.class".equals(name)) {
            return true;
        }
        return name.startsWith("META-INF/versions/");
    }

    private boolean isClassArchive(File file) {
        if (file == null || !file.isFile()) {
            return false;
        }
        return isClassArchiveName(file.getName());
    }

    private boolean isClassArchiveName(String name) {
        if (name == null) {
            return false;
        }
        String lower = name.toLowerCase();
        return lower.endsWith(".jar") || lower.endsWith(".cn1lib") || lower.endsWith(".zip");
    }

    private ClassMetadata readClassMetadata(InputStream inputStream, String sourceDescription) throws IOException {
        final ClassMetadata metadata = new ClassMetadata();
        try {
            ClassReader reader = new ClassReader(inputStream);
            reader.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
                    metadata.name = name;
                    metadata.superName = superName;
                    metadata.interfaces = interfaces == null ? Collections.<String>emptyList() : Arrays.asList(interfaces);
                }


                @Override
                public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
                    metadata.fields.add(memberKey(name, descriptor));
                    return null;
                }

                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    metadata.methods.add(memberKey(name, descriptor));
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return metadata;
        } catch (RuntimeException ex) {
            getLog().warn("Skipping unreadable class metadata from " + sourceDescription + ": " + ex.getMessage());
            return null;
        }
    }

    private List<File> getDependencyJarsForScanning() {
        List<File> jars = new ArrayList<File>();
        for (BuildArtifact artifact : host.artifacts()) {
            if (artifact == null || artifact.getScope() == null) {
                continue;
            }
            if (artifact.getGroupId().equals("com.codenameone") && artifact.getArtifactId().equals("codenameone-core")) {
                continue;
            }
            if (artifact.getGroupId().equals("com.codenameone") && artifact.getArtifactId().equals("java-runtime")) {
                continue;
            }
            if ("compile".equals(artifact.getScope())
                    || "provided".equals(artifact.getScope())
                    || "system".equals(artifact.getScope())
                    || "runtime".equals(artifact.getScope())
                    || "test".equals(artifact.getScope())) {
                File jar = host.getJar(artifact);
                // A module of the same build resolves to its classes DIRECTORY
                // whenever the build stops short of `package` -- `mvn compile`,
                // an IDE's incremental build. Left out, every class of that
                // module was reported as a forbidden API, hundreds of
                // violations naming the application's own DTOs.
                if (isClassArchive(jar) || (jar != null && jar.isDirectory())) {
                    jars.add(jar);
                }
            }
        }
        return jars;
    }

    private File getJavaRuntimeJar() {
        for (BuildArtifact artifact : host.artifacts()) {
            if (JAVA_RUNTIME_ARTIFACT_ID.equals(artifact.getArtifactId()) && GROUP_ID.equals(artifact.getGroupId())) {
                return host.getJar(artifact);
            }
        }
        File fromTool = host.getJar(GROUP_ID, JAVA_RUNTIME_ARTIFACT_ID, null);
        if (fromTool != null) {
            return fromTool;
        }
        throw new RuntimeException(JAVA_RUNTIME_ARTIFACT_ID + " not found in dependencies");
    }

    private File getCodenameOneJar() {
        String codenameOneCoreId = "codenameone-core";
        for (BuildArtifact artifact : host.artifacts()) {
            if (codenameOneCoreId.equals(artifact.getArtifactId()) && GROUP_ID.equals(artifact.getGroupId())) {
                return host.getJar(artifact);
            }
        }
        File fromTool = host.getJar(GROUP_ID, codenameOneCoreId, null);
        if (fromTool != null) {
            return fromTool;
        }
        throw new RuntimeException(codenameOneCoreId + " not found in dependencies");
    }

    private static String memberKey(String name, String descriptor) {
        return name + descriptor;
    }

    private static final class MethodRef {
        final int opcode;
        final String owner;
        final String name;
        final String descriptor;

        private MethodRef(int opcode, String owner, String name, String descriptor) {
            this.opcode = opcode;
            this.owner = owner;
            this.name = name;
            this.descriptor = descriptor;
        }

        private static MethodRef virtual(String owner, String name, String descriptor) {
            return new MethodRef(Opcodes.INVOKEVIRTUAL, owner, name, descriptor);
        }

        private static MethodRef staticRef(String owner, String name, String descriptor) {
            return new MethodRef(Opcodes.INVOKESTATIC, owner, name, descriptor);
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof MethodRef)) {
                return false;
            }
            MethodRef other = (MethodRef) obj;
            return opcode == other.opcode
                    && owner.equals(other.owner)
                    && name.equals(other.name)
                    && descriptor.equals(other.descriptor);
        }

        @Override
        public int hashCode() {
            int result = opcode;
            result = 31 * result + owner.hashCode();
            result = 31 * result + name.hashCode();
            result = 31 * result + descriptor.hashCode();
            return result;
        }
    }

    private static final class InvocationRewriteResult {
        byte[] bytes;
        int rewrittenCallsites;
    }

    private static final class InvocationRewriteSummary {
        int rewrittenClasses;
        int rewrittenCallsites;
    }

    private static final class ClassVersionInfo {
        int majorVersion;
        String className;
    }

    private static final class ClassMetadata {
        String name;
        String superName;
        List<String> interfaces = Collections.emptyList();
        Set<String> methods = new HashSet<String>();
        Set<String> fields = new HashSet<String>();
    }

    /// Reports every reference a class makes that the device could not link.
    ///
    /// A project with no compatibility layer is checked at its method, field
    /// and type instructions, and each failing instruction is one violation.
    ///
    /// A reference into an ACTIVE layer's relocated packages is held to more,
    /// because for the Swing layer this check is the only compiler there is:
    /// the application compiled against the real JDK, so javac accepted every
    /// call the JDK has, and nothing before this point knows which of them
    /// the layer provides. Such a reference is therefore also looked for in
    /// the superclass and interfaces, the types of declared fields and
    /// methods, declared `throws`, `catch` types, class constants, array
    /// types, and the three parts of an `invokedynamic` -- which is what every
    /// lambda and method reference compiles to: the functional interface in
    /// its descriptor, the bootstrap method types, and the method handle's
    /// target. It is reported under the name the developer wrote
    /// (`javax.swing.JTable.setAutoCreateRowSorter(boolean)`), once per source
    /// line, with a missing class reported as the class rather than as each
    /// of its members.
    ///
    /// None of the additional places is examined for any other reference, so
    /// the result for a project with no layer is what it always was.
    ///
    /// #### What it cannot see
    ///
    /// An application class that overrides or implements a method the JDK
    /// type declares but the layer's type does not -- `paintComponent` on a
    /// component whose compat class never calls it, a listener method the
    /// compat interface lacks -- passes. The override is an ordinary method
    /// of the application's own class; nothing in the class file says which
    /// inherited method it was written against, and telling would need the
    /// JDK's own signatures to compare the layer with. The method is then
    /// simply never called on a device. Only an explicit `super.method()`
    /// call, which is a method instruction like any other, is caught.
    private final class ComplianceScanner extends ClassVisitor {
        private final File classFile;
        private final File outputDir;
        private final Map<String, ClassMetadata> allowedIndex;
        private final Map<String, ClassMetadata> projectAndDependencyIndex;
        private final List<Violation> violations;
        private final List<Relocation> layers = layers();
        private final ClassRelocator layerNames = new ClassRelocator(layers);
        /// Layer symbols already reported for this class: `symbol` alone, and
        /// `symbol@line` for each line it was reported at.
        private final Set<String> reportedLayerSymbols = new HashSet<String>();
        /// Layer symbols missing from a declaration, which has no line of its
        /// own. Reported at the end, and only when no instruction reported
        /// the same symbol with a line.
        private final Map<String, DeclaredSymbol> declaredLayerSymbols = new LinkedHashMap<String, DeclaredSymbol>();
        private String className;
        private String sourceFile;
        private int currentLine;

        private ComplianceScanner(File classFile,
                                  File outputDir,
                                  Map<String, ClassMetadata> allowedIndex,
                                  Map<String, ClassMetadata> projectAndDependencyIndex,
                                  List<Violation> violations) {
            super(Opcodes.ASM9);
            this.classFile = classFile;
            this.outputDir = outputDir;
            this.allowedIndex = allowedIndex;
            this.projectAndDependencyIndex = projectAndDependencyIndex;
            this.violations = violations;
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
            className = name;
            if (isApplicationClass()) {
                stats.applicationClasses++;
            }
            if (backendCheck) {
                if (superName != null) checkTypeReference(name, "<class>", superName);
                if (interfaces != null) for (String iface : interfaces) checkTypeReference(name, "<class>", iface);
            }
            if (layers.isEmpty()) {
                return;
            }
            List<DeclaredSymbol> declared = new ArrayList<DeclaredSymbol>();
            checkLayerType("(extends)", superName, declared);
            if (interfaces != null) {
                for (String iface : interfaces) {
                    checkLayerType("(implements)", iface, declared);
                }
            }
        }

        @Override
        public void visitSource(String source, String debug) {
            sourceFile = source;
            // A class the build generated names something that is no file.
            if (isApplicationClass() && source != null && source.indexOf('.') > 0) {
                stats.applicationFiles.add(packagePath(className) + source);
            }
        }

        /// Whether the class being scanned is one the developer wrote:
        /// neither a layer's runtime nor a class the build generated.
        private boolean isApplicationClass() {
            return className != null && !CompatLayers.isExtractedRuntime(className)
                    && !ApplicationRegistry.isGenerated(className);
        }

        /// Counts one reference of the application into a layer.
        private void countToolkit(String owner, boolean supported) {
            if (layerOf(owner) != null && isApplicationClass()) {
                stats.toolkitCallSites++;
                if (!supported) {
                    stats.toolkitCallSitesMissing++;
                }
            }
        }

        @Override
        public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
            if (backendCheck) checkDescriptor(name, descriptor);
            if (!layers.isEmpty()) {
                checkLayerDescriptor("(field " + name + ")", descriptor, new ArrayList<DeclaredSymbol>());
            }
            return null;
        }

        private void checkDescriptor(String member, String descriptor) {
            Type type = Type.getType(descriptor);
            if (type.getSort() == Type.METHOD) {
                for (Type argument : type.getArgumentTypes()) checkDescriptor(member, argument.getDescriptor());
                checkDescriptor(member, type.getReturnType().getDescriptor());
            } else if (type.getSort() == Type.ARRAY) {
                checkDescriptor(member, type.getElementType().getDescriptor());
            } else if (type.getSort() == Type.OBJECT) {
                checkTypeReference(className, member, type.getInternalName());
            }
        }

        private void checkHandle(String member, org.objectweb.asm.Handle handle) {
            if (handle.getTag() <= Opcodes.H_PUTSTATIC) {
                checkFieldReference(className, member, handle.getOwner(), handle.getName(), handle.getDesc());
            } else {
                checkMethodReference(className, member, handle.getOwner(), handle.getName(), handle.getDesc());
            }
            checkDescriptor(member, handle.getDesc());
        }

        @Override
        public MethodVisitor visitMethod(int access, final String name, final String descriptor, String signature, String[] exceptions) {
            final String sourceMethod = name + descriptor;
            currentLine = 0;
            // What the method's own declaration is missing. It has no line, so
            // it is given the method's first one when the code turns up.
            final List<DeclaredSymbol> declared = new ArrayList<DeclaredSymbol>();
            if (!layers.isEmpty()) {
                checkLayerDescriptor(sourceMethod, descriptor, declared);
                if (exceptions != null) {
                    for (String thrown : exceptions) {
                        checkLayerType(sourceMethod, thrown, declared);
                    }
                }
            }
            if (backendCheck) {
                checkDescriptor(sourceMethod, descriptor);
                if (exceptions != null) for (String exception : exceptions) checkTypeReference(className, sourceMethod, exception);
            }
            return new MethodVisitor(Opcodes.ASM9) {
                @Override
                public void visitLineNumber(int line, Label start) {
                    if (currentLine == 0) {
                        for (DeclaredSymbol d : declared) {
                            d.line = line;
                        }
                    }
                    currentLine = line;
                }

                @Override
                public void visitMethodInsn(int opcode, String owner, String memberName, String memberDescriptor, boolean isInterface) {
                    checkMethodReference(className, sourceMethod, owner, memberName, memberDescriptor);
                    if (backendCheck) checkDescriptor(sourceMethod, memberDescriptor);
                }

                @Override
                public void visitFieldInsn(int opcode, String owner, String memberName, String memberDescriptor) {
                    checkFieldReference(className, sourceMethod, owner, memberName, memberDescriptor);
                    if (backendCheck) checkDescriptor(sourceMethod, memberDescriptor);
                }

                @Override
                public void visitTypeInsn(int opcode, String type) {
                    checkTypeReference(className, sourceMethod, type);
                }

                @Override
                public void visitMultiANewArrayInsn(String arrayDescriptor, int dimensions) {
                    if (backendCheck) checkDescriptor(sourceMethod, arrayDescriptor);
                    if (!layers.isEmpty()) {
                        checkLayerType(sourceMethod, arrayDescriptor, null);
                    }
                }

                @Override
                public void visitTryCatchBlock(Label start, Label end, Label handler, String type) {
                    // Visited before the code it covers, so before any line:
                    // it is a declaration of the method, like its throws.
                    if (backendCheck && type != null) checkTypeReference(className, sourceMethod, type);
                    if (!layers.isEmpty() && type != null) {
                        checkLayerType(sourceMethod, type, declared);
                    }
                }

                @Override
                public void visitLdcInsn(Object value) {
                    if (backendCheck) {
                        // A backend's bootstraps and dynamic constants are
                        // judged by checkBackendBootstraps before this scan.
                        if (value instanceof Type) checkDescriptor(sourceMethod, ((Type) value).getDescriptor());
                        if (value instanceof Handle) checkHandle(sourceMethod, (Handle) value);
                        return;
                    }
                    if (value instanceof ConstantDynamic) {
                        reportDynamicConstant(sourceMethod, (ConstantDynamic) value);
                    }
                    if (!layers.isEmpty()) {
                        checkLayerConstant(sourceMethod, value);
                    }
                }

                @Override
                public void visitInvokeDynamicInsn(String indyName, String indyDescriptor, Handle bootstrap,
                                                   Object... bootstrapArguments) {
                    if (backendCheck) {
                        checkDescriptor(sourceMethod, indyDescriptor);
                        for (Object arg : bootstrapArguments) {
                            if (arg instanceof Handle) checkHandle(sourceMethod, (Handle) arg);
                            if (arg instanceof Type) checkDescriptor(sourceMethod, ((Type) arg).getDescriptor());
                        }
                        return;
                    }
                    // Every project, with a layer or without: the call is
                    // made by the bootstrap method, and what that reaches is
                    // named only in its static arguments.
                    if (checkBootstrap(sourceMethod, bootstrap)) {
                        for (Object argument : bootstrapArguments) {
                            checkBootstrapArgument(sourceMethod, argument);
                        }
                    }
                    if (layers.isEmpty()) {
                        return;
                    }
                    int before = violations.size();
                    checkLayerDescriptor(sourceMethod, indyDescriptor, null);
                    for (Object argument : bootstrapArguments) {
                        checkLayerConstant(sourceMethod, argument);
                    }
                    if (violations.size() == before) {
                        // Only when every class it names exists: a missing
                        // parameter type already explains a missing method.
                        checkFunctionalInterfaceMethod(sourceMethod, indyName, indyDescriptor, bootstrap,
                                bootstrapArguments);
                    }
                }
            };
        }

        @Override
        public void visitEnd() {
            for (Map.Entry<String, DeclaredSymbol> e : declaredLayerSymbols.entrySet()) {
                if (reportedLayerSymbols.add(e.getKey())) {
                    DeclaredSymbol d = e.getValue();
                    violations.add(new Violation(className, d.sourceMethod, d.message, null, relativePath(),
                            sourceFile, d.line).names(d.owner, d.api, apiKey(d.api)));
                }
            }
        }

        /// An `invokedynamic` is a call to whatever its bootstrap method
        /// builds at run time. A device builds nothing at run time: the
        /// translators implement the bootstraps of [#SUPPORTED_BOOTSTRAPS]
        /// by hand, and any other would pass every other check here and
        /// then fail where it is first reached.
        ///
        /// Answers whether the bootstrap is one a device implements, which is
        /// when its static arguments are worth reading.
        private boolean checkBootstrap(String sourceMethod, Handle bootstrap) {
            String owner = bootstrap.getOwner();
            if (SUPPORTED_BOOTSTRAPS.contains(owner)) {
                return true;
            }
            if ("java/lang/runtime/ObjectMethods".equals(owner) && "bootstrap".equals(bootstrap.getName())) {
                // What javac emits for a record. This module's own records were
                // rewritten above; a record left here is in a class that is not
                // rewritten in place -- a sibling module's, through
                // checkedDependencyRoots -- and the translator lowers that call
                // itself (Parser's recordMethod), for the C and the JavaScript
                // backends alike. Any other ObjectMethods bootstrap is still a
                // finding.
                return false;
            }
            String name = owner.replace('/', '.');
            String feature;
            String advice;
            if ("java/lang/runtime/ObjectMethods".equals(owner)) {
                feature = "a record's generated equals, hashCode and toString (invokedynamic through " + name + ")";
                advice = "A device cannot run them as compiled. Declare equals, hashCode and toString in the record "
                        + "yourself, or make it a class.";
            } else if ("java/lang/runtime/SwitchBootstraps".equals(owner)) {
                feature = "a switch over patterns (invokedynamic through " + name + ")";
                advice = "A device cannot run it as compiled. Compile for Java 17 (maven.compiler.release 17), or "
                        + "write the switch as instanceof tests.";
            } else {
                feature = "invokedynamic through " + name + "." + bootstrap.getName();
                advice = "A device cannot run it: only lambdas, method references and string concatenation are "
                        + "compiled ahead of time.";
            }
            if (DESUGARED_BOOTSTRAPS.contains(owner)) {
                advice += " The build normally rewrites this into plain methods; this class was not rewritten.";
            }
            reportLanguage(sourceMethod, "indy " + owner, feature, advice);
            return false;
        }

        /// One finding for a feature of the language, once for each method
        /// it is used in.
        private void reportLanguage(String sourceMethod, String key, String feature, String advice) {
            if (!reportedLayerSymbols.add(key + "@" + sourceMethod)) {
                return;
            }
            Violation v = new Violation(className, sourceMethod, feature + " is not supported on a device", advice,
                    relativePath(), sourceFile, currentLine);
            v.language = true;
            v.api = feature;
            violations.add(v);
        }

        /// A constant computed by a bootstrap method the first time it is
        /// loaded. No translator computes one, whatever the bootstrap.
        private void reportDynamicConstant(String sourceMethod, ConstantDynamic constant) {
            Handle bootstrap = constant.getBootstrapMethod();
            String name = bootstrap.getOwner().replace('/', '.') + "." + bootstrap.getName();
            reportLanguage(sourceMethod, "condy " + name, "a dynamic constant (computed by " + name + ")",
                    "A device cannot compute a constant at run time. Compile for Java 17 "
                            + "(maven.compiler.release 17) or write the value out.");
        }

        /// What a supported bootstrap is handed: the method a lambda or a
        /// method reference runs is named here and in no instruction, so a
        /// reference to API a device lacks would otherwise pass. A layer's own
        /// classes are left to the wider scan, which reports them under the
        /// name the application used.
        private void checkBootstrapArgument(String sourceMethod, Object argument) {
            if (argument instanceof ConstantDynamic) {
                reportDynamicConstant(sourceMethod, (ConstantDynamic) argument);
            } else if (argument instanceof Handle) {
                Handle handle = (Handle) argument;
                String owner = handle.getOwner();
                if (layerOf(owner) != null || owner.equals(className)) {
                    // A layer's member is checked with the layer's own
                    // rules below, and a handle on this class is the body of
                    // a lambda: a method of this file, read like the rest.
                    return;
                }
                if (handle.getTag() >= Opcodes.H_INVOKEVIRTUAL) {
                    checkMethodReference(className, sourceMethod, owner, handle.getName(), handle.getDesc());
                } else {
                    checkFieldReference(className, sourceMethod, owner, handle.getName(), handle.getDesc());
                }
            } else if (argument instanceof Type) {
                Type type = (Type) argument;
                if (type.getSort() == Type.METHOD) {
                    for (Type parameter : type.getArgumentTypes()) {
                        checkBootstrapType(sourceMethod, parameter);
                    }
                    checkBootstrapType(sourceMethod, type.getReturnType());
                } else {
                    checkBootstrapType(sourceMethod, type);
                }
            }
        }

        private void checkBootstrapType(String sourceMethod, Type type) {
            Type element = type.getSort() == Type.ARRAY ? type.getElementType() : type;
            if (element.getSort() == Type.OBJECT && layerOf(element.getInternalName()) == null) {
                checkTypeReference(className, sourceMethod, element.getInternalName());
            }
        }

        private void checkMethodReference(String sourceClass, String sourceMethod, String owner, String memberName, String memberDescriptor) {
            boolean allowed = shouldAllowMethod(owner, memberName, memberDescriptor);
            countToolkit(owner, allowed);
            if (allowed) {
                return;
            }
            if (reportLayerMember(sourceMethod, owner, memberName, memberDescriptor, true)) {
                return;
            }
            addViolation(sourceClass, sourceMethod, owner, owner + "#" + memberName + memberDescriptor)
                    .names(originalName(owner), javaMember(owner, memberName, memberDescriptor, true),
                            lookupKey(owner, memberName));
        }

        private void checkFieldReference(String sourceClass, String sourceMethod, String owner, String memberName, String memberDescriptor) {
            boolean allowed = shouldAllowField(owner, memberName, memberDescriptor);
            countToolkit(owner, allowed);
            if (allowed) {
                return;
            }
            if (reportLayerMember(sourceMethod, owner, memberName, memberDescriptor, false)) {
                return;
            }
            addViolation(sourceClass, sourceMethod, owner, owner + "#" + memberName + ":" + memberDescriptor)
                    .names(originalName(owner), javaMember(owner, memberName, memberDescriptor, false),
                            lookupKey(owner, memberName));
        }

        /// `java.lang.Runtime.exec` for a member, and the class alone for a
        /// constructor: what the alternatives table is looked up by.
        private String lookupKey(String owner, String memberName) {
            String name = javaName(owner);
            return "<init>".equals(memberName) || "<clinit>".equals(memberName) ? name : name + "." + memberName;
        }

        private void checkTypeReference(String sourceClass, String sourceMethod, String owner) {
            if (isArrayDescriptor(owner)) {
                // An array of a layer's class is still a reference to the
                // class; of anything else it was never examined.
                if (!layers.isEmpty()) {
                    checkLayerType(sourceMethod, owner, null);
                }
                if (backendCheck) checkDescriptor(sourceMethod, owner);
                return;
            }
            if (isInternalRewriteHelper(owner)) {
                return;
            }
            boolean known = isKnownClass(owner);
            countToolkit(owner, known);
            if (known) {
                return;
            }
            Relocation layer = layerOf(owner);
            if (layer != null) {
                reportLayerSymbol(sourceMethod, layer, owner, javaName(owner), null);
                return;
            }
            addViolation(sourceClass, sourceMethod, owner, owner + " (type)")
                    .names(originalName(owner), javaName(owner), javaName(owner));
        }

        private boolean isKnownClass(String internalName) {
            ClassMetadata project = projectAndDependencyIndex.get(internalName);
            if (project != null) {
                return true;
            }
            return allowedIndex.containsKey(internalName) || isPendingProjectClass(internalName);
        }

        private String relativePath() {
            String relativePath = classFile.getAbsolutePath().replace(outputDir.getAbsolutePath(), "");
            if (relativePath.startsWith(File.separator)) {
                relativePath = relativePath.substring(1);
            }
            return relativePath;
        }

        private Violation addViolation(String sourceClass, String sourceMethod, String owner, String referencedMember) {
            Violation v = new Violation(sourceClass, sourceMethod, referencedMember,
                    replacementFor(referencedMember, owner, layers), relativePath(), sourceFile, currentLine);
            violations.add(v);
            return v;
        }

        /// The active layer whose relocated packages `internalName` is in, or
        /// null: the references the wider scan applies to.
        private Relocation layerOf(String internalName) {
            if (internalName == null) {
                return null;
            }
            for (Relocation layer : layers) {
                if (layer.original(internalName) != null) {
                    return layer;
                }
            }
            return null;
        }

        /// Records that `api` is missing from `layer`. `declared` is non-null
        /// for a reference made by a declaration rather than by an
        /// instruction; such a reference is held in `declaredLayerSymbols`.
        private void reportLayerSymbol(String sourceMethod, Relocation layer, String symbol, String api,
                                       List<DeclaredSymbol> declared) {
            String message = api + " is not supported by the Codename One " + layer.name() + " compatibility layer";
            int member = symbol.indexOf('#');
            String owner = originalName(member < 0 ? symbol : symbol.substring(0, member));
            if (declared != null) {
                if (!declaredLayerSymbols.containsKey(symbol)) {
                    DeclaredSymbol d = new DeclaredSymbol(sourceMethod, message);
                    d.owner = owner;
                    d.api = api;
                    declaredLayerSymbols.put(symbol, d);
                    declared.add(d);
                }
                return;
            }
            if (!reportedLayerSymbols.add(symbol + "@" + currentLine)) {
                return;
            }
            reportedLayerSymbols.add(symbol);
            Violation v = new Violation(className, sourceMethod, message, null, relativePath(), sourceFile,
                    currentLine);
            violations.add(v.names(owner, api, apiKey(api)));
        }

        /// Reports an unresolved member whose owner is a layer's class, and
        /// answers whether it was one. A class the layer lacks altogether is
        /// reported as the class: its constructor and every method called on
        /// it would otherwise each say the same thing.
        private boolean reportLayerMember(String sourceMethod, String owner, String memberName, String memberDescriptor,
                                          boolean method) {
            Relocation layer = layerOf(owner);
            if (layer == null) {
                return false;
            }
            if (!isKnownClass(owner)) {
                reportLayerSymbol(sourceMethod, layer, owner, javaName(owner), null);
            } else {
                reportLayerSymbol(sourceMethod, layer, owner + "#" + memberName + (method ? "" : ":") + memberDescriptor,
                        javaMember(owner, memberName, memberDescriptor, method), null);
            }
            return true;
        }

        /// `type` is an internal name or an array descriptor.
        private void checkLayerType(String sourceMethod, String type, List<DeclaredSymbol> declared) {
            if (type == null) {
                return;
            }
            String name = type;
            if (isArrayDescriptor(type)) {
                Type element = Type.getType(type).getElementType();
                if (element.getSort() != Type.OBJECT) {
                    return;
                }
                name = element.getInternalName();
            }
            Relocation layer = layerOf(name);
            if (layer != null && !isKnownClass(name)) {
                reportLayerSymbol(sourceMethod, layer, name, javaName(name), declared);
            }
        }

        /// Every class a field or method descriptor names.
        private void checkLayerDescriptor(String sourceMethod, String descriptor, List<DeclaredSymbol> declared) {
            Type type = Type.getType(descriptor);
            if (type.getSort() == Type.METHOD) {
                for (Type argument : type.getArgumentTypes()) {
                    checkLayerValueType(sourceMethod, argument, declared);
                }
                checkLayerValueType(sourceMethod, type.getReturnType(), declared);
            } else {
                checkLayerValueType(sourceMethod, type, declared);
            }
        }

        private void checkLayerValueType(String sourceMethod, Type type, List<DeclaredSymbol> declared) {
            Type element = type.getSort() == Type.ARRAY ? type.getElementType() : type;
            if (element.getSort() == Type.OBJECT) {
                checkLayerType(sourceMethod, element.getInternalName(), declared);
            }
        }

        /// A constant-pool value an instruction loads: a class, a method type,
        /// a method handle or a dynamic constant. Anything else names no class.
        private void checkLayerConstant(String sourceMethod, Object value) {
            if (value instanceof Type) {
                checkLayerDescriptor(sourceMethod, ((Type) value).getDescriptor(), null);
            } else if (value instanceof Handle) {
                checkLayerHandle(sourceMethod, (Handle) value);
            } else if (value instanceof ConstantDynamic) {
                ConstantDynamic constant = (ConstantDynamic) value;
                checkLayerDescriptor(sourceMethod, constant.getDescriptor(), null);
                for (int i = 0; i < constant.getBootstrapMethodArgumentCount(); i++) {
                    checkLayerConstant(sourceMethod, constant.getBootstrapMethodArgument(i));
                }
            }
        }

        /// A method handle is a call or field access spelled as a constant:
        /// `JTable::setAutoCreateRowSorter` reaches the method through one and
        /// through no method instruction.
        private void checkLayerHandle(String sourceMethod, Handle handle) {
            String owner = handle.getOwner();
            boolean method = handle.getTag() >= Opcodes.H_INVOKEVIRTUAL;
            if (!isArrayDescriptor(owner) && layerOf(owner) != null
                    && !resolveMember(owner, memberKey(handle.getName(), handle.getDesc()), method)) {
                reportLayerMember(sourceMethod, owner, handle.getName(), handle.getDesc(), method);
            }
            checkLayerDescriptor(sourceMethod, handle.getDesc(), null);
        }

        /// A lambda implements one method of the interface its `invokedynamic`
        /// returns. The interface existing is not enough: the layer's version
        /// has to declare that method, or the lambda can never be called.
        private void checkFunctionalInterfaceMethod(String sourceMethod, String methodName, String indyDescriptor,
                                                    Handle bootstrap, Object[] bootstrapArguments) {
            if (!"java/lang/invoke/LambdaMetafactory".equals(bootstrap.getOwner()) || bootstrapArguments.length == 0
                    || !(bootstrapArguments[0] instanceof Type)) {
                return;
            }
            Type functional = Type.getReturnType(indyDescriptor);
            Type implemented = (Type) bootstrapArguments[0];
            if (functional.getSort() != Type.OBJECT || implemented.getSort() != Type.METHOD) {
                return;
            }
            String owner = functional.getInternalName();
            if (layerOf(owner) != null && isKnownClass(owner)
                    && !resolveMember(owner, memberKey(methodName, implemented.getDescriptor()), true)) {
                reportLayerMember(sourceMethod, owner, methodName, implemented.getDescriptor(), true);
            }
        }

        /// `javax.swing.JTable` for the internal name the class ships under.
        private String javaName(String internalName) {
            return originalName(internalName).replace('/', '.').replace('$', '.');
        }

        /// `javax/swing/JTable` for the internal name the class ships
        /// under: the name the application was compiled against.
        private String originalName(String internalName) {
            String original = layerNames.original(internalName);
            for (String[][] table : new String[][][] {Relocation.JDK_SHIMS, CompatLayers.DESKTOP_JDK_SHIMS,
                AndroidRemapper.ANDROID_JDK_SHIMS}) {
                for (String[] shim : table) {
                    // A shim onto another JDK class (Closeable -> AutoCloseable)
                    // cannot be reversed: the target is a name in its own right,
                    // and the application may well have named it itself.
                    if (shim[1].startsWith("java/")) {
                        continue;
                    }
                    if (shim[1].equals(original)) {
                        return shim[0];
                    }
                    if (original.startsWith(shim[1] + "$")) {
                        return shim[0] + original.substring(shim[1].length());
                    }
                }
            }
            return original;
        }

        private String javaTypeName(Type type) {
            if (type.getSort() == Type.ARRAY) {
                StringBuilder sb = new StringBuilder(javaTypeName(type.getElementType()));
                for (int i = 0; i < type.getDimensions(); i++) {
                    sb.append("[]");
                }
                return sb.toString();
            }
            return type.getSort() == Type.OBJECT ? javaName(type.getInternalName()) : type.getClassName();
        }

        /// The member as its documentation spells it:
        /// `javax.swing.JTable.setAutoCreateRowSorter(boolean)`,
        /// `new javax.swing.JTable(int, int)`, `javax.swing.JTable.AUTO_RESIZE_OFF`.
        private String javaMember(String owner, String memberName, String memberDescriptor, boolean method) {
            String ownerName = javaName(owner);
            if (!method) {
                return ownerName + "." + memberName;
            }
            StringBuilder sb = new StringBuilder();
            if ("<init>".equals(memberName)) {
                sb.append("new ").append(ownerName);
            } else {
                sb.append(ownerName).append('.').append(memberName);
            }
            sb.append('(');
            Type[] arguments = Type.getArgumentTypes(memberDescriptor);
            for (int i = 0; i < arguments.length; i++) {
                sb.append(i == 0 ? "" : ", ").append(javaTypeName(arguments[i]));
            }
            return sb.append(')').toString();
        }

        private boolean shouldAllowMethod(String owner, String name, String descriptor) {
            if (isArrayDescriptor(owner)) {
                return true;
            }
            if (isInternalRewriteHelper(owner) || isPendingProjectClass(owner)) {
                return true;
            }
            return resolveMember(owner, memberKey(name, descriptor), true);
        }

        private boolean shouldAllowField(String owner, String name, String descriptor) {
            if (isArrayDescriptor(owner)) {
                return true;
            }
            if (isInternalRewriteHelper(owner) || isPendingProjectClass(owner)) {
                return true;
            }
            return resolveMember(owner, memberKey(name, descriptor), false);
        }

        private boolean resolveMember(String owner, String member, boolean method) {
            if (owner == null || owner.isEmpty()) {
                return false;
            }
            Deque<String> queue = new ArrayDeque<String>();
            Set<String> seen = new HashSet<String>();
            queue.add(owner);
            while (!queue.isEmpty()) {
                String current = queue.removeFirst();
                if (!seen.add(current)) {
                    continue;
                }
                if (isPendingProjectClass(current)) {
                    // A Kotlin class extending a Java one not compiled yet
                    // inherits members the Kotlin compiler already resolved.
                    return true;
                }
                ClassMetadata metadata = projectAndDependencyIndex.get(current);
                if (metadata == null) {
                    metadata = allowedIndex.get(current);
                }
                if (metadata == null) {
                    continue;
                }
                Set<String> members = method ? metadata.methods : metadata.fields;
                if (members.contains(member)) {
                    return true;
                }
                if (metadata.superName != null) {
                    queue.add(metadata.superName);
                }
                for (String iface : metadata.interfaces) {
                    queue.add(iface);
                }
            }
            return false;
        }
    }

    private static boolean isArrayDescriptor(String type) {
        return type != null && type.startsWith("[");
    }

    private static boolean isInternalRewriteHelper(String owner) {
        return JDK_API_REWRITE_HELPER_INTERNAL_NAME.equals(owner);
    }

    /// The advice printed beside a violation, or null. `owner` is the class
    /// the reference names. A class of a compatibility layer's API that
    /// arrives here unrelocated belongs to a project that has not switched
    /// the layer on; the wording for that is [CompatLayers#enableHint].
    private static String replacementFor(String referencedMember, String owner, List<Relocation> active) {
        String direct = SUGGESTED_REPLACEMENTS.get(referencedMember);
        if (direct != null) {
            return direct;
        }
        if (owner != null) {
            Relocation layer = CompatLayers.owning(owner);
            if (layer != null && !active.contains(layer)) {
                return CompatLayers.enableHint(layer);
            }
        }
        return null;
    }

    /// `javax.swing.JTable.print` for the API `javax.swing.JTable.print()`,
    /// and `javax.swing.JTable` for `new javax.swing.JTable(int, int)`: the
    /// API without its parameters, which is what the alternatives table is
    /// looked up by.
    static String apiKey(String api) {
        if (api == null) {
            return null;
        }
        String key = api.startsWith("new ") ? api.substring("new ".length()) : api;
        int paren = key.indexOf('(');
        return paren < 0 ? key : key.substring(0, paren);
    }

    /// The path of `internalName`'s package, with the trailing slash.
    private static String packagePath(String internalName) {
        int slash = internalName.lastIndexOf('/');
        return slash < 0 ? "" : internalName.substring(0, slash + 1);
    }

    /// A reference missing from a declaration, held back until the class has
    /// been read; see `ComplianceScanner`.
    private static final class DeclaredSymbol {
        private final String sourceMethod;
        private final String message;
        private int line;
        private String owner;
        private String api;

        private DeclaredSymbol(String sourceMethod, String message) {
            this.sourceMethod = sourceMethod;
            this.message = message;
        }
    }

    private static final class Violation {
        private final String sourceClass;
        private final String sourceMethod;
        private final String referencedMember;
        private final String suggestion;
        private final String sourcePath;
        /// The source file the class was compiled from and the line of the
        /// reference, when the class carries debug information: null and 0
        /// otherwise, each on its own.
        private final String sourceFile;
        private final int line;
        /// What the reference is to, for the grouped report: the class it
        /// belongs to as the application was compiled against it (an
        /// internal name), the API as its documentation spells it, and the
        /// key the alternatives table is looked up by. All null for a
        /// finding that names no API.
        private String owner;
        private String api;
        private String key;
        /// Whether the finding is a language feature rather than an API.
        private boolean language;

        private Violation names(String owner, String api, String key) {
            this.owner = owner;
            this.api = api;
            this.key = key;
            return this;
        }

        /// The source file from the source root, or the class file when the
        /// class says nothing about its source.
        private String file() {
            if (sourceFile == null || sourceFile.isEmpty()) {
                return sourcePath == null ? sourceClass : sourcePath.replace(File.separatorChar, '/');
            }
            return packagePath(sourceClass.replace('.', '/')) + sourceFile;
        }

        private Violation(String sourceClass, String sourceMethod, String referencedMember, String suggestion, String sourcePath) {
            this(sourceClass, sourceMethod, referencedMember, suggestion, sourcePath, null, 0);
        }

        private Violation(String sourceClass, String sourceMethod, String referencedMember, String suggestion, String sourcePath,
                          String sourceFile, int line) {
            this.sourceClass = sourceClass;
            this.sourceMethod = sourceMethod;
            this.referencedMember = referencedMember;
            this.suggestion = suggestion;
            this.sourcePath = sourcePath;
            this.sourceFile = sourceFile;
            this.line = line;
        }

        /// `Foo.java:123`, `Foo.java` when only the file is known, else null.
        private String location() {
            if (sourceFile == null || sourceFile.isEmpty()) {
                return null;
            }
            return line > 0 ? sourceFile + ":" + line : sourceFile;
        }

        private String render() {
            StringBuilder sb = new StringBuilder();
            sb.append("Source class: ").append(sourceClass).append("\n");
            sb.append("Source method: ").append(sourceMethod).append("\n");
            String location = location();
            if (location != null) {
                sb.append("Source location: ").append(location).append("\n");
            }
            sb.append("Source bytecode file: ").append(sourcePath).append("\n");
            sb.append("Forbidden reference: ").append(referencedMember);
            if (suggestion != null && !suggestion.isEmpty()) {
                sb.append("\nSuggested replacement: ").append(suggestion);
            }
            return sb.toString();
        }

        private String renderInline() {
            StringBuilder sb = new StringBuilder();
            sb.append(sourceClass).append("#").append(sourceMethod)
                    .append(" -> ").append(referencedMember)
                    .append(" (").append(sourcePath).append(")");
            String location = location();
            if (location != null) {
                sb.append(" at ").append(location);
            }
            if (suggestion != null && !suggestion.isEmpty()) {
                sb.append(" Suggestion: ").append(suggestion);
            }
            return sb.toString();
        }
    }
}
