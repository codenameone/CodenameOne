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

import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.resolver.ArtifactResolutionRequest;
import org.apache.maven.artifact.resolver.ArtifactResolutionResult;
import org.apache.maven.artifact.resolver.filter.ScopeArtifactFilter;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/// A goal that runs the Design Import tool, `com.codenameone:codenameone-design-import`. The
/// tool is resolved at this plugin's own version the first time it is needed and forked: the
/// plugin does not depend on it, so a project that never imports a design never downloads it.
abstract class AbstractDesignImportMojo extends AbstractCN1Mojo {
    static final String TOOL_ARTIFACT = "codenameone-design-import";
    static final String TOOL_MAIN = "com.codename1.designimport.DesignImportCli";

    /// The design the tool is given: the absolute path of a file or of a folder of HTML pages,
    /// or a Figma link as it was written, which the tool reads from Figma's API. Null when none was named.
    String designFile(String design) throws MojoFailureException {
        if (design == null || design.length() == 0) {
            return null;
        }
        if (isFigmaLink(design)) {
            return design;
        }
        File f = new File(design);
        f = f.isAbsolute() ? f : new File(project.getBasedir(), design);
        if (!f.exists()) {
            throw new MojoFailureException("No design at " + f);
        }
        return f.getAbsolutePath();
    }

    /// Runs the tool in the project's folder, passing its steps on as they come, and answers its
    /// exit status.
    int runTool(File common, List<String> jvm, List<String> args) throws MojoExecutionException, MojoFailureException {
        String version = ownVersion();
        if (version == null) {
            throw new MojoExecutionException("Cannot tell which version of " + TOOL_ARTIFACT + " to use");
        }
        getLog().info("[design-import] resolving " + TOOL_ARTIFACT + " " + version
                + " (downloaded once, then read from the local repository)");
        List<File> cp = resolveTool(version);
        List<String> cmd = new ArrayList<String>();
        cmd.add(new File(new File(System.getProperty("java.home"), "bin"), "java").getPath());
        cmd.addAll(jvm);
        cmd.add("-cp");
        StringBuilder sb = new StringBuilder();
        for (File f : cp) {
            if (sb.length() > 0) {
                sb.append(File.pathSeparatorChar);
            }
            sb.append(f.getAbsolutePath());
        }
        cmd.add(sb.toString());
        cmd.add(TOOL_MAIN);
        cmd.addAll(args);
        try {
            Process p = new ProcessBuilder(cmd).directory(common).start();
            p.getOutputStream().close();
            Thread err = relay(p.getErrorStream(), true);
            relay(p.getInputStream(), false).join();
            err.join();
            return p.waitFor();
        } catch (IOException ex) {
            throw new MojoExecutionException("Could not start the Design Import tool", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new MojoExecutionException("Interrupted", ex);
        }
    }

    /// A Figma link (`figma.com/design/...`, `/file/`, `/proto/`), which is not a file path.
    static boolean isFigmaLink(String s) {
        String t = s.trim();
        return t.startsWith("https://") && t.contains("figma.com/") || t.startsWith("figma.com/")
                || t.startsWith("www.figma.com/");
    }

    /// Passes the tool's output on line by line, as it comes: its standard error carries
    /// the steps (`[design-import] ...`) and the port's own chatter, which is dropped.
    private Thread relay(final InputStream in, final boolean steps) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                    String line;
                    while ((line = r.readLine()) != null) {
                        if (!steps) {
                            getLog().info(line);
                        } else if (line.startsWith("[design-import]")) {
                            getLog().info(line);
                        } else if (line.contains("Exception") || line.startsWith("\tat ")) {
                            getLog().warn(line);
                        } else {
                            getLog().debug(line);
                        }
                    }
                } catch (IOException ex) {
                    getLog().debug(ex);
                }
            }
        }, "design-import-" + (steps ? "err" : "out"));
        t.setDaemon(true);
        t.start();
        return t;
    }

    private static final ScopeArtifactFilter RUNTIME_SCOPE = new ScopeArtifactFilter(Artifact.SCOPE_RUNTIME);

    /// The tool jar first, then its runtime dependencies (the core and the JavaSE port).
    private List<File> resolveTool(String version) throws MojoFailureException {
        Artifact artifact = repositorySystem.createArtifact(GROUP_ID, TOOL_ARTIFACT, version, "jar");
        List<org.apache.maven.artifact.repository.ArtifactRepository> repositories =
                new ArrayList<org.apache.maven.artifact.repository.ArtifactRepository>();
        if (remoteRepositories != null) {
            repositories.addAll(remoteRepositories);
        }
        if (project != null && project.getPluginArtifactRepositories() != null) {
            for (org.apache.maven.artifact.repository.ArtifactRepository r : project.getPluginArtifactRepositories()) {
                if (!repositories.contains(r)) {
                    repositories.add(r);
                }
            }
        }
        ArtifactResolutionResult result = repositorySystem.resolve(new ArtifactResolutionRequest()
                .setLocalRepository(localRepository)
                .setRemoteRepositories(repositories)
                .setResolveTransitively(true)
                .setCollectionFilter(RUNTIME_SCOPE)
                .setResolutionFilter(RUNTIME_SCOPE)
                .setOffline(offline)
                .setArtifact(artifact));
        String incomplete = resolutionFailure(result);
        if (incomplete != null || artifact.getFile() == null || !artifact.getFile().isFile()) {
            throw new MojoFailureException("Importing a design needs " + GROUP_ID + ":" + TOOL_ARTIFACT + ":" + version
                    + ", which could not be resolved" + (incomplete == null ? "" : ": " + incomplete)
                    + ".\nRun again with -U, or without -o if the build is offline.");
        }
        List<File> files = new ArrayList<File>();
        files.add(artifact.getFile());
        if (result.getArtifacts() != null) {
            for (Artifact a : result.getArtifacts()) {
                File f = a.getFile();
                if (f != null && f.isFile() && !files.contains(f)) {
                    files.add(f);
                }
            }
        }
        return files;
    }
}
