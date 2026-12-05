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
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/// Imports a Figma, Sketch, PSD or SVG design as a form:
///
/// ```
/// mvn cn1:import-design                                   # the wizard, in a window
/// mvn cn1:import-design -Dcn1.design=designs/login.fig [-Dcn1.design.class=LoginForm]
///     [-Dcn1.design.frame="Page 1/Login"] [-Dcn1.design.gui=true]
/// ```
///
/// With no design named, or with `cn1.design.gui`, it opens the import wizard: choose the
/// design and the screen in it, review and correct what the import decided, and write the
/// form. Otherwise it imports without a window and prints the issues.
///
/// Writes a generated base class and a subclass that is yours to edit into the common
/// module's package, the form's stylesheet (imported from `theme.css`), its images and a unit
/// test, and prints the issues the import raised. Importing again rewrites the base class and
/// the stylesheet and leaves your subclass alone.
///
/// The wizard also serves its `designimport_*` tools over MCP on a loopback port, so a coding
/// agent can watch and drive the session the user sees: `cn1.design.mcp.port`, else 8767,
/// else a free port when 8767 is taken. The port is written to
/// `target/cn1-design-import.port` while the window is open; the agent skill's
/// `Sim.java --design-import` reads it from there.
///
/// The tool is `com.codenameone:codenameone-design-import`, resolved at this plugin's own
/// version the first time it is needed and forked: the plugin does not depend on it, so a
/// project that never imports a design never downloads it.
@Mojo(name = "import-design", requiresProject = true, aggregator = true)
public class ImportDesignMojo extends AbstractCN1Mojo {
    static final String TOOL_ARTIFACT = "codenameone-design-import";
    static final String TOOL_MAIN = "com.codename1.designimport.DesignImportCli";
    /// DesignImportWindow.CLOSED_WITHOUT_IMPORT: the tool is forked, not linked.
    static final int CLOSED_WITHOUT_IMPORT = 4;

    /// The design file, or a Figma link (the token comes from `FIGMA_TOKEN`).
    @Parameter(property = "cn1.design")
    private String design;

    /// The form's class name; defaults to one made from the frame's name.
    @Parameter(property = "cn1.design.class")
    private String className;

    /// The frame to import: a layer id, an index path (`#0/2`) or a name path
    /// (`Page 1/Login`). Defaults to the most screen-like frame, paired with a tablet
    /// frame of the same name when there is one.
    @Parameter(property = "cn1.design.frame")
    private String frame;

    /// The package; defaults to the application's `codename1.packageName`.
    @Parameter(property = "cn1.design.package")
    private String packageName;

    /// Opens the wizard even though a design is named.
    @Parameter(property = "cn1.design.gui", defaultValue = "false")
    private boolean gui;

    /// The loopback port the wizard serves MCP on; 8767, or a free one, by default.
    @Parameter(property = "cn1.design.mcp.port")
    private Integer mcpPort;

    /// The port the wizard serves MCP on when none is asked for.
    static final int DEFAULT_MCP_PORT = 8767;

    @Override
    protected void executeImpl() throws MojoExecutionException, MojoFailureException {
        boolean window = gui || design == null;
        String file = null;
        if (design != null && design.length() > 0) {
            if (isFigmaLink(design)) {
                // Passed on as written: the tool reads it from Figma's API.
                file = design;
            } else {
                File f = new File(design);
                f = f.isAbsolute() ? f : new File(project.getBasedir(), design);
                if (!f.isFile()) {
                    throw new MojoFailureException("No design at " + f);
                }
                file = f.getAbsolutePath();
            }
        } else {
            window = true;
        }
        File common = getCN1ProjectDir();
        if (common == null) {
            throw new MojoExecutionException("Run this from a Codename One application project");
        }
        String pkg = packageName;
        if (pkg == null && properties != null) {
            pkg = properties.getProperty("codename1.packageName");
        }
        String version = ownVersion();
        if (version == null) {
            throw new MojoExecutionException("Cannot tell which version of " + TOOL_ARTIFACT + " to use");
        }
        getLog().info("[design-import] resolving " + TOOL_ARTIFACT + " " + version
                + " (downloaded once, then read from the local repository)");
        List<File> cp = resolveTool(version);
        List<String> cmd = new ArrayList<String>();
        cmd.add(new File(new File(System.getProperty("java.home"), "bin"), "java").getPath());
        File portFile = null;
        if (!window) {
            cmd.add("-Djava.awt.headless=true");
        } else {
            int port = mcpPort != null ? mcpPort : pickPort(DEFAULT_MCP_PORT);
            cmd.add("-Ddesignimport.mcp.port=" + port);
            portFile = new File(project.getBasedir(), "target/cn1-design-import.port");
            try {
                java.nio.file.Files.createDirectories(portFile.getParentFile().toPath());
                java.nio.file.Files.write(portFile.toPath(), String.valueOf(port).getBytes(StandardCharsets.UTF_8));
            } catch (IOException ex) {
                throw new MojoExecutionException("Could not write " + portFile, ex);
            }
            getLog().info("[design-import] opening the import wizard; close its window to stop."
                    + " Its designimport_* MCP tools are on 127.0.0.1:" + port);
        }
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
        cmd.addAll(toolArguments(window, common, file, className, pkg, frame,
                new File(common, "target/design-import")));
        int status;
        try {
            Process p = new ProcessBuilder(cmd).directory(common).start();
            p.getOutputStream().close();
            Thread err = relay(p.getErrorStream(), true);
            relay(p.getInputStream(), false).join();
            err.join();
            status = p.waitFor();
        } catch (IOException ex) {
            throw new MojoExecutionException("Could not start the Design Import tool", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new MojoExecutionException("Interrupted", ex);
        } finally {
            if (portFile != null && !portFile.delete()) {
                portFile.deleteOnExit();
            }
        }
        if (window && status == CLOSED_WITHOUT_IMPORT) {
            getLog().info("The wizard was closed before it wrote anything; nothing was imported.");
            return;
        }
        if (status != 0) {
            throw new MojoFailureException("Design Import failed (exit status " + status + "); see above.");
        }
    }

    /// `preferred` when nothing listens on it, else a free port the system picks.
    static int pickPort(int preferred) {
        for (int candidate : new int[] {preferred, 0}) {
            try (java.net.ServerSocket s = new java.net.ServerSocket()) {
                s.setReuseAddress(true);
                s.bind(new java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), candidate));
                return s.getLocalPort();
            } catch (IOException ex) {
                // Taken; fall through to a port the system picks.
            }
        }
        return preferred;
    }

    /// The command line DesignImportCli takes: its project mode, or its wizard (`--gui`),
    /// which may start without a design and writes no renders.
    static List<String> toolArguments(boolean gui, File project, String design, String className, String pkg,
                                      String frame, File previewDir) {
        List<String> a = new ArrayList<String>();
        if (gui) {
            a.add("--gui");
        }
        a.add("--project");
        a.add(project.getAbsolutePath());
        if (design != null) {
            a.add("--design");
            a.add(design);
        }
        if (className != null && className.length() > 0) {
            a.add("--class");
            a.add(className);
        }
        if (pkg != null && pkg.length() > 0) {
            a.add("--package");
            a.add(pkg);
        }
        if (frame != null && frame.length() > 0) {
            a.add("--frame");
            a.add(frame);
        }
        if (!gui) {
            a.add("--preview");
            a.add(previewDir.getAbsolutePath());
        }
        return a;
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
