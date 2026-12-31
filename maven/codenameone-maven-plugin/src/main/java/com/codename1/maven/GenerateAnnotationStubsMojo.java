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

import com.codename1.maven.annotations.AnnotationProcessor;
import com.codename1.maven.annotations.ProcessingException;
import com.codename1.maven.annotations.ProcessorContext;

import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

/// Codegen Mojo bound to `generate-sources`. Walks every registered
/// `AnnotationProcessor` and asks it to emit its compile-time stub sources,
/// which are written under `target/generated-sources/cn1-annotations` and
/// added to the project's compile source roots so the next `compile` phase
/// picks them up.
///
/// Stubs exist so application code can reference symbols (e.g.
/// `com.codename1.router.generated.RoutesIndex.register()`) that the
/// `process-annotations` PROCESS_CLASSES pass will later overwrite with the
/// real implementation. The stub keeps **compile-time** references resolvable;
/// the rewritten `.class` provides the **runtime** behavior.
///
/// If `process-annotations` is not configured the stubs remain as no-ops so the
/// app still builds — but it sees no registered routes at runtime. This is the
/// least-surprise default for users experimenting with annotations.
///
/// COMPILE resolution, because one kind of stub is generated from the module's
/// DEPENDENCIES: the server half of a REST contract that lives in a library the
/// application and its backend share. See
/// `RestServerAnnotationProcessor.emitStubs`.
@Mojo(name = "generate-annotation-stubs",
      defaultPhase = LifecyclePhase.GENERATE_SOURCES,
      requiresDependencyResolution = org.apache.maven.plugins.annotations.ResolutionScope.COMPILE,
      threadSafe = true)
public class GenerateAnnotationStubsMojo extends AbstractCN1Mojo {

    // The MavenProject reference is inherited from AbstractCN1Mojo.

    @Parameter(defaultValue = "${project.build.directory}/generated-sources/cn1-annotations",
               required = true)
    protected File stubSourceDirectory;

    @Parameter(defaultValue = "false")
    protected boolean skip;

    @Override
    protected void executeImpl() throws MojoExecutionException, MojoFailureException {
        if (skip) {
            getLog().info("cn1: generate-annotation-stubs skipped by configuration");
            return;
        }
        // The backend libraries the last build merged into target/classes would
        // shadow their own jars in the compile that follows (see
        // BackendLibraries#unmerge); process-annotations copies them back.
        try {
            BackendLibraries.unmerge(new File(project.getBuild().getOutputDirectory()));
        } catch (java.io.IOException e) {
            throw new MojoExecutionException("Could not remove the backend libraries merged by the "
                    + "previous build from " + project.getBuild().getOutputDirectory(), e);
        }

        List<AnnotationProcessor> processors = loadProcessors();
        if (processors.isEmpty()) {
            getLog().debug("cn1: no AnnotationProcessor services registered — nothing to do");
            return;
        }

        if (!stubSourceDirectory.exists() && !stubSourceDirectory.mkdirs()) {
            throw new MojoExecutionException("Could not create " + stubSourceDirectory);
        }

        File outputDir = new File(project.getBuild().getOutputDirectory());
        List<String> classpath;
        try {
            classpath = project.getCompileClasspathElements();
        } catch (org.apache.maven.artifact.DependencyResolutionRequiredException unresolved) {
            // Not fatal for the stubs that need no classpath, and said out loud
            // for the one that does: without it no served contract is generated,
            // and the class implementing it then fails to compile for a reason
            // that is nowhere near this message.
            getLog().warn("cn1: the compile classpath for " + project.getArtifactId()
                    + " is unresolved, so no shared REST contract can be read from its "
                    + "dependencies: " + unresolved.getMessage());
            classpath = java.util.Collections.emptyList();
        }
        ProcessorContext ctx = new ProcessorContext(outputDir, stubSourceDirectory,
                /*classIndex*/ java.util.Collections.<String, com.codename1.maven.annotations.AnnotatedClass>emptyMap(),
                MavenLog.of(getLog()), null, null, null, null, null, classpath);

        for (Iterator<AnnotationProcessor> it = processors.iterator(); it.hasNext(); ) {
            AnnotationProcessor p = it.next();
            try {
                p.emitStubs(ctx);
            } catch (ProcessingException e) {
                throw new MojoFailureException(
                        "Annotation processor " + p.getClass().getName() + " failed to emit stubs: "
                                + e.getMessage(), e);
            }
        }

        if (ctx.hasErrors()) {
            StringBuilder sb = new StringBuilder("Codename One stub generation failed:\n");
            for (ProcessorContext.ProcessingError error : ctx.getErrors()) {
                sb.append("  - ").append(error).append('\n');
            }
            throw new MojoFailureException(sb.toString());
        }

        Map<String, String> stubs = ctx.getEmittedStubSources();
        removeStubsNoLongerEmitted(stubs);
        for (Map.Entry<String, String> e : stubs.entrySet()) {
            File f = new File(stubSourceDirectory, e.getKey() + ".java");
            File parent = f.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                throw new MojoExecutionException("Could not create " + parent);
            }
            try {
                writeUtf8(f, e.getValue());
            } catch (IOException ioe) {
                throw new MojoExecutionException("Could not write stub " + f, ioe);
            }
        }

        project.addCompileSourceRoot(stubSourceDirectory.getAbsolutePath());
        if (!stubs.isEmpty()) {
            getLog().info("cn1: emitted " + stubs.size() + " annotation stub(s) under "
                    + stubSourceDirectory);
        }
    }

    /// Deletes the stubs an earlier run wrote and this one did not, and records
    /// what this one writes.
    ///
    /// The directory is a compile source root, so a stub left in it is compiled
    /// again: after a contract was removed or renamed, a build without `clean`
    /// went on compiling against the stub of an API that no longer existed.
    /// Only this goal's own files are touched -- the list of them is kept
    /// beside the directory -- because `process-annotations` writes there too.
    void removeStubsNoLongerEmitted(Map<String, String> stubs) throws MojoExecutionException {
        File list = new File(stubSourceDirectory.getParentFile(),
                stubSourceDirectory.getName() + ".stubs");
        try {
            if (list.isFile()) {
                String[] before = new String(java.nio.file.Files.readAllBytes(list.toPath()),
                        java.nio.charset.StandardCharsets.UTF_8).split("\n");
                for (String name : before) {
                    // A name is a class name with slashes, as the processors
                    // emit it: nothing that leaves the directory is followed.
                    if (name.length() == 0 || stubs.containsKey(name) || name.indexOf("..") >= 0) {
                        continue;
                    }
                    File stale = new File(stubSourceDirectory, name + ".java");
                    if (stale.isFile() && !stale.delete()) {
                        throw new MojoExecutionException("Could not delete the stale stub " + stale);
                    }
                }
            }
            StringBuilder now = new StringBuilder();
            for (String name : stubs.keySet()) {
                now.append(name).append('\n');
            }
            writeUtf8(list, now.toString());
        } catch (IOException e) {
            throw new MojoExecutionException("Could not keep the list of stubs " + list, e);
        }
    }

    private List<AnnotationProcessor> loadProcessors() {
        // ServiceLoader against this plugin's classloader. The processors live
        // in this artifact, so the plugin's loader sees them by default. We
        // expose this as a separate method so plugin-test fixtures can subclass
        // and inject custom processors.
        ServiceLoader<AnnotationProcessor> sl = ServiceLoader.load(
                AnnotationProcessor.class, AnnotationProcessor.class.getClassLoader());
        List<AnnotationProcessor> out = new ArrayList<AnnotationProcessor>();
        for (AnnotationProcessor p : sl) out.add(p);
        return out;
    }

    private static void writeUtf8(File f, String content) throws IOException {
        FileOutputStream fos = new FileOutputStream(f);
        Writer w = new OutputStreamWriter(fos, "UTF-8");
        try {
            w.write(content);
            w.flush();
        } finally {
            w.close();
        }
    }
}
