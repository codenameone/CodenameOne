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
package com.codename1.maven;

import com.codename1.build.BuildExecutionException;
import com.codename1.build.BuildFailureException;
import com.codename1.build.Log;
import com.codename1.maven.annotations.AnnotatedClass;
import com.codename1.maven.annotations.AnnotationProcessor;
import com.codename1.maven.annotations.ClassScanner;
import com.codename1.maven.annotations.ProcessingException;
import com.codename1.maven.annotations.ProcessesInterfaces;
import com.codename1.maven.annotations.ProcessorContext;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.ServiceLoader;
import java.util.Set;

/// Runs the Codename One annotation processors over compiled classes: ASM-scans
/// `outputDirectory`, dispatches each annotated class to the registered
/// [AnnotationProcessor]s, and writes what they emit back into the same tree.
///
/// Fail-fast: any processor-reported error aborts before a generated file is
/// written, so invalid input cannot leak into the build output. This is the body
/// of the Maven plugin's `process-annotations` goal, shared with the Gradle
/// plugin's `processCn1Annotations` task.
public final class AnnotationProcessing {
    private final Log log;
    private final File outputDirectory;
    private final File stubSourceDirectory;
    private final File cn1ProjectDir;
    private final Properties rawSettings;
    private final String mainClass;
    private final List<String> sourceRoots;
    private final String sourceEncoding;
    private final List<String> compileClasspath;

    /// @param outputDirectory the compiled classes, rewritten in place
    /// @param stubSourceDirectory where generated stub sources go
    /// @param cn1ProjectDir the directory holding the settings file
    /// @param rawSettings `codenameone_settings.properties` exactly as on disk --
    ///        NOT overlaid with the command line, since a `-D` hint is an
    ///        override rather than a second declaration; may be null
    /// @param mainClass the binary name of the main class from the EFFECTIVE
    ///        settings, or null
    /// @param sourceRoots every source root the project compiles
    /// @param sourceEncoding the encoding javac is given, or null
    /// @param compileClasspath the compile classpath, where the build hint
    ///        annotations are read from
    public AnnotationProcessing(Log log, File outputDirectory, File stubSourceDirectory, File cn1ProjectDir,
                                Properties rawSettings, String mainClass, List<String> sourceRoots,
                                String sourceEncoding, List<String> compileClasspath) {
        this.log = log;
        this.outputDirectory = outputDirectory;
        this.stubSourceDirectory = stubSourceDirectory;
        this.cn1ProjectDir = cn1ProjectDir;
        this.rawSettings = rawSettings;
        this.mainClass = mainClass;
        this.sourceRoots = sourceRoots;
        this.sourceEncoding = sourceEncoding;
        this.compileClasspath = compileClasspath == null ? Collections.<String>emptyList() : compileClasspath;
    }

    /// Class directories on the compile classpath that hold this module's OWN
    /// classes, compiled by another pass of the same build.
    private List<File> ownClassDirectories = Collections.<File>emptyList();

    /// Names the classpath entries that are the module's own classes and not a
    /// dependency's, so no dependency class is offered out of them.
    ///
    /// A project in two languages is compiled in two passes, and each pass has
    /// the other's classes on its classpath: Kotlin's pass sees the Java it has
    /// not compiled yet, javac's sees Kotlin's output. Those are this module's
    /// classes and the other pass processes them. Read as a dependency's, a
    /// `@Mapped` Java class was mapped by Kotlin's pass and then again by its
    /// own, and the build stopped on two copies of one generated class.
    ///
    /// The entries stay on the classpath -- types are still resolved from them.
    public AnnotationProcessing withOwnClassDirectories(List<File> directories) {
        this.ownClassDirectories = directories == null
                ? Collections.<File>emptyList() : new ArrayList<File>(directories);
        return this;
    }

    /// Whether backend libraries on the classpath are merged into the output
    /// first; see [BackendLibraries].
    private boolean mergeBackendLibraries;

    /// Merges the backend libraries on the compile classpath into the output
    /// directory before anything scans it, so their controllers, beans and
    /// entities are wired as the module's own. For a module's main classes
    /// only: its tests see the merged classes through the main output.
    public AnnotationProcessing withBackendLibraries(boolean merge) {
        this.mergeBackendLibraries = merge;
        return this;
    }

    /// The `cn1.datasource.url` the build was given, or null.
    private String datasourceUrl;

    /// The `cn1.datasource.url` given to the build itself (a Maven or Gradle
    /// property), so the backend registers that URL's engine as well as the
    /// ones its `application.properties` files name.
    public AnnotationProcessing withDatasourceUrl(String url) {
        this.datasourceUrl = url == null || url.trim().length() == 0 ? null : url.trim();
        return this;
    }

    /// The compile classpath without [#ownClassDirectories].
    private List<String> dependencyClasspath() {
        if (ownClassDirectories.isEmpty()) {
            return compileClasspath;
        }
        Set<File> own = new java.util.HashSet<File>();
        for (File directory : ownClassDirectories) {
            own.add(canonical(directory));
        }
        List<String> out = new ArrayList<String>();
        for (String element : compileClasspath) {
            if (!own.contains(canonical(new File(element)))) {
                out.add(element);
            }
        }
        return out;
    }

    private static File canonical(File file) {
        try {
            return file.getCanonicalFile();
        } catch (java.io.IOException e) {
            return file.getAbsoluteFile();
        }
    }

    /// Runs every processor.
    public void run() throws BuildExecutionException {
        List<File> classpath = new java.util.ArrayList<File>();
        for (String element : compileClasspath) {
            classpath.add(new File(element));
        }
        com.codename1.maven.annotations.JavaSourceCompiler.setProjectClasspath(classpath);
        boolean processed = false;
        try {
            runProcessors();
            processed = true;
        } finally {
            com.codename1.maven.annotations.JavaSourceCompiler.clearProjectClasspath();
            // The processors rewrite merged classes in place; the record must
            // describe what this build left -- a failed build too, since a
            // processor may have woven some classes before another one threw --
            // or the next build reads every rewritten library class as the
            // module's own and never refreshes it.
            if (mergeBackendLibraries) {
                try {
                    BackendLibraries.restamp(outputDirectory);
                } catch (IOException e) {
                    if (processed) {
                        throw new BuildExecutionException("Could not record the merged backend "
                                + "libraries in " + outputDirectory + ": " + e.getMessage(), e);
                    }
                    // Otherwise the processors' own failure is the one to report.
                }
            }
        }
    }

    private void runProcessors() throws BuildExecutionException {
        if (!outputDirectory.isDirectory()) {
            log.debug("cn1: nothing compiled at " + outputDirectory + " -- skipping annotation processing");
            return;
        }
        if (new File(outputDirectory, BackendLibraries.MARKER).isFile()) {
            // A backend library is wired by the server that uses it, as that
            // server's own classes. Processed here as well, it would ship
            // generated classes with fixed names -- cn1app.DaoBootstrap, the
            // wiring record -- that collide with the server's.
            log.info("cn1: " + outputDirectory + " is a backend library; it is processed "
                    + "by the server that depends on it");
            return;
        }
        if (mergeBackendLibraries) {
            try {
                int merged = BackendLibraries.merge(compileClasspath, outputDirectory);
                if (merged > 0) {
                    log.info("cn1: merged " + merged + " backend librar"
                            + (merged == 1 ? "y" : "ies") + " into " + outputDirectory);
                }
            } catch (IOException e) {
                throw new BuildExecutionException("Could not merge the backend libraries into "
                        + outputDirectory + ": " + e.getMessage(), e);
            }
        }
        List<AnnotationProcessor> processors = loadProcessors();
        if (processors.isEmpty()) {
            log.debug("cn1: no AnnotationProcessor services registered -- nothing to do");
            return;
        }

        Map<String, AnnotatedClass> index;
        try {
            index = ClassScanner.scan(outputDirectory);
        } catch (ProcessingException e) {
            throw new BuildExecutionException("Failed to scan compiled classes under "
                    + outputDirectory + ": " + e.getMessage(), e);
        }

        // What javac left, so the classes the processors write -- through the
        // context or by compiling generated source straight into the output, as
        // the mapper processor does -- can be told apart from it afterwards.
        Map<String, Long> before = new java.util.HashMap<String, Long>();
        listClassFiles(outputDirectory, "", before);
        // and the classes the last run added, so one it no longer generates goes
        File lastList = addedList(outputDirectory);
        java.util.Set<String> lastAdded = readGeneratedList(lastList);
        long lastListed = lastList.lastModified();
        long started = System.currentTimeMillis();

        ProcessorContext ctx = new ProcessorContext(outputDirectory, stubSourceDirectory,
                index, log, cn1ProjectDir, rawSettings, mainClass,
                // The roots the build is actually compiling, so a processor asking
                // whether a class still has a source is not guessing at the layout.
                sourceRoots,
                // The charset javac is given, so a processor reading a source back
                // decodes the text that was actually compiled rather than one of
                // the single-byte encodings that all decode without error and
                // disagree about every non-ASCII character.
                sourceEncoding,
                // Where the build hint annotations are, so the processor reads what
                // a member sets from the annotation rather than from a generated
                // table naming each of them.
                compileClasspath);
        if (datasourceUrl != null) {
            ctx.setAttribute("cn1.datasource.url", datasourceUrl);
        }

        // start()
        for (Iterator<AnnotationProcessor> it = processors.iterator(); it.hasNext(); ) {
            AnnotationProcessor p = it.next();
            try {
                p.start(ctx);
            } catch (ProcessingException e) {
                throw new BuildFailureException(
                        "Annotation processor " + p.getClass().getName() + " start failed: "
                                + e.getMessage(), e);
            }
        }

        // processClass() -- dispatched only when the class carries an annotation
        // the processor declares interest in, anywhere in the class.
        //
        // The test is against getAllAnnotationDescriptors(), not
        // getClassAnnotations(): a class whose only annotation sits on a method
        // has an empty class-annotation map, so gating on that map alone would
        // silently skip it. That is not hypothetical -- it is exactly the shape
        // of the documented static-factory @Route form and of an @AppIntent
        // handler, and such a class would be dropped with no error anywhere.
        for (AnnotatedClass cls : index.values()) {
            Set<String> present = cls.getAllAnnotationDescriptors();
            for (Iterator<AnnotationProcessor> it = processors.iterator(); it.hasNext(); ) {
                AnnotationProcessor p = it.next();
                if (intersects(p.getAnnotationDescriptors(), present) || implementsOneFor(p, cls, ctx)) {
                    try {
                        p.processClass(cls, ctx);
                    } catch (ProcessingException e) {
                        throw new BuildFailureException(
                                "Annotation processor " + p.getClass().getName() + " failed on class "
                                        + cls.getBinaryName() + ": " + e.getMessage(), e);
                    }
                }
            }
        }

        offerDependencyClasses(processors, ctx);

        // finish()
        for (Iterator<AnnotationProcessor> it = processors.iterator(); it.hasNext(); ) {
            AnnotationProcessor p = it.next();
            try {
                p.finish(ctx);
            } catch (ProcessingException e) {
                throw new BuildFailureException(
                        "Annotation processor " + p.getClass().getName() + " finish failed: "
                                + e.getMessage(), e);
            }
        }

        // Fail-fast: surface every recoverable error and abort if any.
        if (ctx.hasErrors()) {
            StringBuilder sb = new StringBuilder("Codename One annotation processing failed:\n");
            List<ProcessorContext.ProcessingError> errs = ctx.getErrors();
            for (int i = 0; i < errs.size(); i++) {
                sb.append("  - ").append(errs.get(i)).append('\n');
            }
            sb.append("Aborting before any generated class is written, so the build output reflects the source.");
            throw new BuildFailureException(sb.toString());
        }

        // Flush emitted bytecode.
        Map<String, byte[]> emitted = ctx.getEmittedClasses();
        for (Map.Entry<String, byte[]> e : emitted.entrySet()) {
            File target = new File(outputDirectory, e.getKey() + ".class");
            File parent = target.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                throw new BuildExecutionException("Could not create " + parent);
            }
            try {
                FileOutputStream fos = new FileOutputStream(target);
                try {
                    fos.write(e.getValue());
                } finally {
                    fos.close();
                }
            } catch (IOException ioe) {
                throw new BuildExecutionException("Could not write generated class " + target, ioe);
            }
        }

        // Taken before the ORM enhancer rewrites entity classes in place: those
        // are the project's own and javac writes them afresh every build.
        Map<String, Long> after = new java.util.HashMap<String, Long>();
        listClassFiles(outputDirectory, "", after);
        java.util.Set<String> generated = new java.util.TreeSet<String>();
        for (Map.Entry<String, Long> e : after.entrySet()) {
            if (!e.getValue().equals(before.get(e.getKey()))) {
                generated.add(e.getKey());
            }
        }

        for (AnnotationProcessor processor : processors) {
            if (processor instanceof com.codename1.maven.processors.OrmAnnotationProcessor) {
                try { ((com.codename1.maven.processors.OrmAnnotationProcessor) processor).enhance(ctx); }
                catch (ProcessingException error) { throw new BuildFailureException(error.getMessage(),error); }
            }
        }

        if (!emitted.isEmpty()) {
            log.info("cn1: emitted " + emitted.size() + " generated class(es) under "
                    + outputDirectory);
        }
        // Only a run that got here records what it generated. One that failed part way leaves
        // classes no list names, and so they are never deleted: a class nobody can show to be
        // the processors' may be the project's own, and a stale one goes with the next clean.
        java.util.Set<String> added = added(before, generated, lastAdded, lastListed);
        added.addAll(removeOrphans(outputDirectory, lastAdded, generated, lastListed, started, sourceRoots));
        writeGeneratedList(generatedList(outputDirectory), generated);
        writeGeneratedList(addedList(outputDirectory), added);

        // Flush generated resources. These ride the project jar to the native
        // builders -- including a cloud build server, which receives the whole
        // artifact -- so they are how build-time metadata reaches the iOS and
        // Android sides. Written after the error check for the same reason the
        // classes are: a failed validation must not leave a manifest behind.
        Map<String, byte[]> resources = ctx.getEmittedResources();
        for (Map.Entry<String, byte[]> e : resources.entrySet()) {
            File target = new File(outputDirectory, e.getKey());
            File parent = target.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                throw new BuildExecutionException("Could not create " + parent);
            }
            try {
                FileOutputStream fos = new FileOutputStream(target);
                try {
                    fos.write(e.getValue());
                } finally {
                    fos.close();
                }
            } catch (IOException ioe) {
                throw new BuildExecutionException("Could not write generated resource " + target, ioe);
            }
        }

        if (!resources.isEmpty()) {
            log.info("cn1: emitted " + resources.size() + " generated resource(s) under "
                    + outputDirectory);
        }

        // The build hint manifest records the main class's own bytes so the
        // simulator, which has no bytecode reader, can tell a current manifest
        // from one an earlier build left behind. A processor may REPLACE that
        // class through emitClass -- BindingAnnotationProcessor does, for a
        // two-way @Bindable setter -- and those are flushed above, after every
        // finish(). So the stamp is corrected here, which is the first moment
        // the class on disk is final. A no-op when there is no manifest.
        try {
            com.codename1.maven.processors.BuildHintAnnotationProcessor
                    .restampClassDigest(outputDirectory);
        } catch (IOException ioe) {
            throw new BuildExecutionException(
                    "Could not stamp the build hint manifest under " + outputDirectory, ioe);
        }
    }

    /// Offers the annotated classes of the module's dependencies to the
    /// processors that asked for them.
    ///
    /// This is what lets a library be shared between an application and its
    /// server: the REST contract and the objects it transfers are compiled once,
    /// in a module both depend on, and each side generates its own half from
    /// them here. Without it a class outside the module's own output directory
    /// was invisible to every processor.
    ///
    /// A class is not offered when the module itself defines one of the same
    /// name -- the module's own definition shadows it on the classpath, and has
    /// already been processed above.
    private void offerDependencyClasses(List<AnnotationProcessor> processors, ProcessorContext ctx)
            throws BuildExecutionException {
        List<AnnotationProcessor> interested = new ArrayList<AnnotationProcessor>();
        Set<String> descriptors = new java.util.LinkedHashSet<String>();
        for (AnnotationProcessor p : processors) {
            if (p instanceof com.codename1.maven.annotations.ProcessesDependencyClasses
                    && ((com.codename1.maven.annotations.ProcessesDependencyClasses) p)
                            .acceptsDependencyClasses(ctx)) {
                interested.add(p);
                descriptors.addAll(p.getAnnotationDescriptors());
            }
        }
        if (interested.isEmpty()) {
            return;
        }
        Map<String, AnnotatedClass> dependencies;
        try {
            dependencies = com.codename1.maven.annotations.DependencyClasses.scan(
                    dependencyClasspath(), outputDirectory, descriptors);
        } catch (ProcessingException e) {
            throw new BuildExecutionException("Failed to scan the classes of "
                    + outputDirectory + "'s dependencies: " + e.getMessage(), e);
        }
        if (dependencies.isEmpty()) {
            return;
        }
        ctx.setDependencyIndex(dependencies);
        for (AnnotatedClass cls : dependencies.values()) {
            if (ctx.lookup(cls.getInternalName()) != null) {
                continue;
            }
            Set<String> present = cls.getAllAnnotationDescriptors();
            for (AnnotationProcessor p : interested) {
                if (intersects(p.getAnnotationDescriptors(), present)) {
                    try {
                        p.processClass(cls, ctx);
                    } catch (ProcessingException e) {
                        throw new BuildFailureException(
                                "Annotation processor " + p.getClass().getName()
                                        + " failed on dependency class " + cls.getBinaryName()
                                        + ": " + e.getMessage(), e);
                    }
                }
            }
        }
    }

    /// Offers `p` the classes a build that runs its processors by hand has for it:
    /// the annotated ones, and those a [ProcessesInterfaces] asks for.
    ///
    /// The packaging of a native backend is such a build. It had a loop of its own
    /// that knew only of annotations, and a class known by its interface was in the
    /// server on a JVM and missing from the native one.
    static void offer(AnnotationProcessor p, Iterable<AnnotatedClass> classes, ProcessorContext ctx)
            throws ProcessingException {
        for (AnnotatedClass cls : classes) {
            if (!cls.getClassAnnotations().isEmpty() || implementsOneFor(p, cls, ctx)) {
                p.processClass(cls, ctx);
            }
        }
    }

    private static boolean implementsOneFor(AnnotationProcessor p, AnnotatedClass cls, ProcessorContext ctx) {
        if (!(p instanceof ProcessesInterfaces)) {
            return false;
        }
        for (String each : ((ProcessesInterfaces) p).getInterfaceInternalNames()) {
            if (ctx.isImplementedBy(each, cls)) {
                return true;
            }
        }
        return false;
    }

    private static boolean intersects(Set<String> a, Set<String> b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return false;
        if (a.size() > b.size()) {
            for (String s : b) if (a.contains(s)) return true;
        } else {
            for (String s : a) if (b.contains(s)) return true;
        }
        return false;
    }

    private static List<AnnotationProcessor> loadProcessors() {
        ServiceLoader<AnnotationProcessor> sl = ServiceLoader.load(
                AnnotationProcessor.class, AnnotationProcessor.class.getClassLoader());
        List<AnnotationProcessor> out = new ArrayList<AnnotationProcessor>();
        for (AnnotationProcessor p : sl) out.add(p);
        return Collections.unmodifiableList(out);
    }


    private static void listClassFiles(File dir, String prefix, Map<String, Long> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            String name = child.getName();
            if (child.isDirectory()) {
                listClassFiles(child, prefix + name + "/", out);
            } else if (name.endsWith(".class")) {
                out.put(prefix + name.substring(0, name.length() - 6), Long.valueOf(child.lastModified()));
            }
        }
    }

    /// The file beside `classes` that names the classes the last run of the
    /// processors wrote into it, one internal name a line.
    public static File generatedList(File classes) {
        return new File(classes.getParentFile(), classes.getName() + ".cn1-generated.txt");
    }

    /// The file beside `classes` that names the classes the processors added to it. Not
    /// [#generatedList(File)]: that one also names the project's own classes the processors
    /// rewrote in place (a woven service, a constructor added to a Kotlin class), which a
    /// later run leaves alone because they are done, and which are never to be deleted.
    static File addedList(File classes) {
        return new File(classes.getParentFile(), classes.getName() + ".cn1-added.txt");
    }

    /// Of the classes this run wrote, the ones that are the processors' own: those that were
    /// not there before it, and those they had added earlier that nothing else has written
    /// since.
    ///
    /// #### Parameters
    ///
    /// - `before`: every class and its time, as the processors found them
    ///
    /// - `written`: the classes this run wrote
    ///
    /// - `last`: the classes earlier runs added
    ///
    /// - `listed`: when `last` was recorded
    static java.util.Set<String> added(Map<String, Long> before, java.util.Set<String> written,
            java.util.Set<String> last, long listed) {
        java.util.Set<String> out = new java.util.TreeSet<String>();
        for (String name : written) {
            Long found = before.get(name);
            if (found == null || last.contains(name) && found.longValue() <= listed) {
                out.add(name);
            }
        }
        return out;
    }

    // the names in a list writeGeneratedList wrote, or none
    private static java.util.Set<String> readGeneratedList(File list) {
        java.util.Set<String> out = new java.util.HashSet<String>();
        if (!list.isFile()) {
            return out;
        }
        try {
            for (String line : java.nio.file.Files.readAllLines(list.toPath(), java.nio.charset.StandardCharsets.UTF_8)) {
                String name = line.trim();
                if (name.length() > 0) {
                    out.add(name);
                }
            }
        } catch (IOException unreadable) {
            out.clear();
        }
        return out;
    }

    /// Deletes what the last run of the processors added and this one did
    /// not: a mapper or client for a shared type that was since deleted. Left
    /// behind, it drops off the generated list, and the next build's
    /// [BytecodeCompliance] fails on references to a type nobody has. A class
    /// written since that list (javac now compiles a source by that name) is
    /// the project's and stays.
    ///
    /// #### Returns
    ///
    /// the classes left for the next run to judge: a file system or a JDK that keeps times
    /// in whole seconds cannot tell one written again within the second from an old one
    static java.util.Set<String> removeOrphans(File classes, java.util.Set<String> last,
            java.util.Set<String> now, long listed, long started, List<String> sourceRoots) throws BuildExecutionException {
        java.util.Set<String> undecided = new java.util.HashSet<String>();
        long second = started / 1000 * 1000;
        File sources = com.codename1.maven.annotations.JavaSourceCompiler.generatedSourcesDir(classes);
        for (String name : last) {
            File f = new File(classes, name + ".class");
            if (now.contains(name) || !f.isFile() || f.lastModified() > listed) {
                continue;
            }
            if (f.lastModified() >= second) {
                undecided.add(name);
                continue;
            }
            if (hasSource(sourceRoots, sources, name, f)) {
                // the project's own by now, compiled in the second the list was written
                continue;
            }
            File copy = new File(sources, name + ".java");
            // the class last: while it is there, the next build comes back to both
            if (copy.isFile() && !copy.delete() || !f.delete()) {
                throw new BuildExecutionException("Could not delete " + f + ", which the annotation "
                        + "processors generated and no longer do; delete it, or build clean");
            }
        }
        return undecided;
    }

    // Whether a source root other than the processors' own has the class's source. The class
    // file says what it was compiled from; a '$' in its name does not say it is nested: the
    // mapper of a nested type is a class of its own, Outer$InnerCn1Mapper.
    private static boolean hasSource(List<String> roots, File generated, String name, File compiled) {
        final String[] source = new String[1];
        try {
            new org.objectweb.asm.ClassReader(java.nio.file.Files.readAllBytes(compiled.toPath())).accept(
                    new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                        @Override
                        public void visitSource(String file, String debug) {
                            source[0] = file;
                        }
                    }, org.objectweb.asm.ClassReader.SKIP_CODE);
        } catch (IOException unreadable) {
            source[0] = null;
        } catch (RuntimeException notAClass) {
            source[0] = null;
        }
        if (source[0] != null && source[0].endsWith(".kt")) {
            // the processors write Java alone, and a Kotlin file need not lie in its package's directory
            return true;
        }
        int nested = name.indexOf('$', name.lastIndexOf('/') + 2);
        String file = source[0] != null ? name.substring(0, name.lastIndexOf('/') + 1) + source[0]
                : (nested < 0 ? name : name.substring(0, nested)) + ".java";
        if (roots != null) {
            for (String root : roots) {
                File dir = new File(root);
                if (!dir.getAbsoluteFile().equals(generated.getAbsoluteFile()) && new File(dir, file).isFile()) {
                    return true;
                }
            }
        }
        return false;
    }

    /// Records what was generated, for [BytecodeCompliance], which runs before
    /// this step on the next build and would otherwise check last build's
    /// generated classes -- stale ones, when a shared class they were made
    /// from has changed since.
    private static void writeGeneratedList(File list, java.util.Set<String> names) {
        if (list.getParentFile() == null) {
            return;
        }
        StringBuilder out = new StringBuilder();
        for (String name : new java.util.TreeSet<String>(names)) {
            out.append(name).append('\n');
        }
        try {
            FileOutputStream fos = new FileOutputStream(list);
            try {
                fos.write(out.toString().getBytes("UTF-8"));
            } finally {
                fos.close();
            }
        } catch (IOException unwritable) {
            // The next compliance check then reads last build's generated
            // classes as it always did, and an orphan waits for a clean build.
        }
    }
}
