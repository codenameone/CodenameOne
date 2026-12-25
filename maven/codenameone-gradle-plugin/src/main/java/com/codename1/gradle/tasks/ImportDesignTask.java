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
package com.codename1.gradle.tasks;

import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.TaskAction;
import org.gradle.process.ExecOperations;

import javax.inject.Inject;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/// `gradle importDesign [-Pcn1.design=designs/login.sketch] [-Pcn1.design.class=LoginForm]
/// [-Pcn1.design.frame="Page 1/Login"] [-Pcn1.design.package=com.acme] [-Pcn1.design.gui=true]`:
/// the Gradle twin of `cn1:import-design`. With no design, or with `cn1.design.gui`, it opens
/// the import wizard in a window. Forks `codenameone-design-import`, which the `cn1DesignImport`
/// configuration resolves at the plugin's version the first time this task runs; its steps
/// are printed as they happen. The wizard serves its `designimport_*` tools over MCP on
/// `cn1.design.mcp.port`, else 8767, else a free port, and writes the port to
/// `build/cn1-design-import.port` while it is open, for the agent skill's
/// `Sim.java --design-import`.
public abstract class ImportDesignTask extends Cn1Task {
    /// The tool and its runtime dependencies.
    @Classpath
    public abstract ConfigurableFileCollection getToolClasspath();

    /// The design file, relative to the project directory unless absolute.
    @Input
    @Optional
    public abstract Property<String> getDesign();

    @Input
    @Optional
    public abstract Property<String> getClassName();

    @Input
    @Optional
    public abstract Property<String> getFrame();

    @Input
    @Optional
    public abstract Property<String> getPackageName();

    /// `true` opens the wizard even though a design is named.
    @Input
    @Optional
    public abstract Property<String> getGui();

    /// The loopback port the wizard serves MCP on; 8767, or a free one, by default.
    @Input
    @Optional
    public abstract Property<String> getMcpPort();

    @Inject
    protected abstract ExecOperations getExecOperations();

    @TaskAction
    public void importDesign() {
        File dir = getProjectDirectory().get().getAsFile();
        boolean named = getDesign().isPresent() && getDesign().get().length() > 0;
        final boolean window = !named || "true".equals(getGui().getOrNull());
        String design = named ? designFile(dir, getDesign().get()) : null;
        String pkg = getPackageName().getOrNull();
        if (pkg == null) {
            pkg = effectiveSettings().getProperty("codename1.packageName");
        }
        final List<String> args = new ArrayList<String>();
        if (window) {
            args.add("--gui");
            getLogger().lifecycle("[design-import] opening the import wizard; close its window to stop");
        }
        args.add("--project");
        args.add(dir.getAbsolutePath());
        if (design != null) {
            args.add("--design");
            args.add(design);
        }
        add(args, "--class", getClassName().getOrNull());
        add(args, "--package", pkg);
        add(args, "--frame", getFrame().getOrNull());
        if (!window) {
            args.add("--preview");
            args.add(new File(getBuildDirectory().get().getAsFile(), "design-import").getAbsolutePath());
        }
        final List<String> jvm = new ArrayList<String>();
        File portFile = null;
        if (window) {
            String asked = getMcpPort().getOrNull();
            int port = asked != null && asked.trim().length() > 0 ? Integer.parseInt(asked.trim()) : pickPort(8767);
            jvm.add("-Ddesignimport.mcp.port=" + port);
            portFile = new File(getBuildDirectory().get().getAsFile(), "cn1-design-import.port");
            try {
                java.nio.file.Files.createDirectories(portFile.getParentFile().toPath());
                java.nio.file.Files.write(portFile.toPath(),
                        String.valueOf(port).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            } catch (java.io.IOException ex) {
                throw new GradleException("Could not write " + portFile, ex);
            }
            getLogger().lifecycle("[design-import] its designimport_* MCP tools are on 127.0.0.1:" + port);
        }
        int status;
        try {
        status = getExecOperations().javaexec(spec -> {
            spec.classpath(getToolClasspath());
            spec.getMainClass().set("com.codename1.designimport.DesignImportCli");
            if (!window) {
                spec.jvmArgs("-Djava.awt.headless=true");
            }
            spec.jvmArgs(jvm);
            spec.args(args);
            spec.setWorkingDir(dir);
            spec.setIgnoreExitValue(true);
        }).getExitValue();
        } finally {
            if (portFile != null && !portFile.delete()) {
                portFile.deleteOnExit();
            }
        }
        // 4 is DesignImportWindow.CLOSED_WITHOUT_IMPORT: the tool is forked, not linked.
        if (window && status == 4) {
            getLogger().lifecycle("The wizard was closed before it wrote anything; nothing was imported.");
        } else if (status != 0) {
            throw new GradleException("Design Import failed (exit status " + status + "); see above.");
        }
    }

    /// The design the tool is given: a Figma link as it was written (the token comes from
    /// FIGMA_TOKEN), or the absolute path of a file or of a folder of HTML pages.
    static String designFile(File dir, String given) {
        String d = given.trim();
        if (d.startsWith("https://") && d.contains("figma.com/") || d.startsWith("figma.com/")
                || d.startsWith("www.figma.com/")) {
            return d;
        }
        File f = new File(d);
        if (!f.isAbsolute()) {
            f = new File(dir, d);
        }
        if (!f.exists()) {
            throw new GradleException("No design at " + f);
        }
        return f.getAbsolutePath();
    }

    /// `preferred` when nothing listens on it, else a free port the system picks.
    static int pickPort(int preferred) {
        for (int candidate : new int[] {preferred, 0}) {
            try (java.net.ServerSocket s = new java.net.ServerSocket()) {
                s.setReuseAddress(true);
                s.bind(new java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), candidate));
                return s.getLocalPort();
            } catch (java.io.IOException ex) {
                // Taken; fall through to a port the system picks.
            }
        }
        return preferred;
    }

    private static void add(List<String> args, String flag, String value) {
        if (value != null && value.length() > 0) {
            args.add(flag);
            args.add(value);
        }
    }
}
