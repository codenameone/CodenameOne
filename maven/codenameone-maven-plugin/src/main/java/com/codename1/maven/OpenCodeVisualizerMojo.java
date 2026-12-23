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

import org.apache.commons.io.FileUtils;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugin.descriptor.PluginDescriptor;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/// `mvn cn1:visualize [-Dcodevisualizer.base=master] [-Dcodevisualizer.root=DIR] [-Dcodevisualizer.mcp.port=N]`: opens the
/// Code Visualizer on this project -- charts of its size, change and churn, and package,
/// class, UML, call and flow diagrams that drill down to the lines in a code editor. With
/// `codevisualizer.base`, the views also show what the branch changed since its merge base with that
/// revision, and how far the change reaches through callers.
///
/// The root defaults to the top level project of the invocation, so running it from a
/// generated application's root covers every module. The visualizer always serves its
/// assistant tools over MCP, on `codevisualizer.mcp.port` or else 8766 (a free port when
/// that is taken), and writes the port to `target/cn1-visualizer.port` under the root for
/// the project skill's `Sim.java --visualizer`.
@Mojo(name = "visualize", aggregator = true, requiresProject = false)
public class OpenCodeVisualizerMojo extends AbstractCN1Mojo {
    private static final String LAUNCHED_KEY = "com.codename1.maven.OpenCodeVisualizerMojo.launched";

    /// How the visualizer starts, shared with the Gradle plugin's `visualize` task.
    private static final DesktopTool TOOL = DesktopTool.CODE_VISUALIZER;

    @Parameter(defaultValue = "${session}", readonly = true)
    private MavenSession guardSession;

    @Parameter(defaultValue = "${plugin}", readonly = true)
    private PluginDescriptor guardPlugin;

    /// The revision the branch is compared against. The default is what `cn1:ui-diff` last compared the
    /// screens with; without such a comparison the code is shown alone.
    @Parameter(property = "codevisualizer.base", required = false)
    private String base;

    /// The directory to index, when not the top level project.
    @Parameter(property = "codevisualizer.root", required = false)
    private File root;

    /// The loopback port the assistant tools are served on; 8766, or a free one, by default.
    @Parameter(property = "codevisualizer.mcp.port", required = false)
    private Integer mcpPort;

    @Parameter(property = "codevisualizer.spawn", required = false, defaultValue = "true")
    private boolean spawn;

    @Override
    protected void executeImpl() throws MojoExecutionException, MojoFailureException {
        Map<String, Object> context = guardContext();
        if (context != null && Boolean.TRUE.equals(context.get(LAUNCHED_KEY))) {
            return;
        }
        if (context != null) {
            context.put(LAUNCHED_KEY, Boolean.TRUE);
        }
        File dir = root != null ? root : topLevelDir();
        // The desktop tools' binding format (`ProjectDescriptor.format`): one raw key=value a
        // line, no escape sequences, so a Windows path is written as it is.
        StringBuilder binding = new StringBuilder("# Codename One Code Visualizer binding\n");
        binding.append("root=").append(dir.getAbsolutePath()).append('\n');
        if (base != null && base.trim().length() > 0) {
            binding.append("base=").append(base.trim()).append('\n');
        }
        File input = new File(TOOL.runtimeDir(), "codevisualizer-" + java.util.UUID.randomUUID() + ".input");
        try {
            FileUtils.write(input, binding.toString(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new MojoExecutionException("Failed to write the visualizer binding", ex);
        }
        List<File> classpath = resolveDesktopTool(TOOL, pluginVersion(),
                "To work on the visualizer itself, run it from its module:\n"
                + "    scripts/code-visualizer.sh --root DIR [--base REF]");
        getLog().info("Launching Codename One Code Visualizer on " + dir
                + (base == null ? "" : " against " + base));
        launchDesktopTool(TOOL, classpath, input, dir, spawn,
                mcpPort == null ? null : java.util.Collections.singletonList("-Dcodevisualizer.mcp.port=" + mcpPort));
    }

    private File topLevelDir() {
        if (guardSession != null && guardSession.getTopLevelProject() != null
                && guardSession.getTopLevelProject().getBasedir() != null) {
            return guardSession.getTopLevelProject().getBasedir();
        }
        return project != null && project.getBasedir() != null ? project.getBasedir() : new File(".");
    }

    /// One map per invocation, as `OpenGuiBuilderMojo` keys its guard: the goal is an
    /// aggregator, but a reactor that binds it would still reach it once per project.
    private Map<String, Object> guardContext() {
        if (guardSession == null || guardPlugin == null) {
            return getPluginContext();
        }
        MavenProject top = guardSession.getTopLevelProject();
        return top == null ? getPluginContext() : guardSession.getPluginContext(guardPlugin, top);
    }

    private String pluginVersion() {
        if (pluginArtifacts != null) {
            for (Artifact a : pluginArtifacts) {
                if ("codenameone-maven-plugin".equals(a.getArtifactId())
                        && "com.codenameone".equals(a.getGroupId())) {
                    return a.getVersion();
                }
            }
        }
        return "8.0-SNAPSHOT";
    }
}
