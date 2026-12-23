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
import org.apache.maven.artifact.DependencyResolutionRequiredException;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugin.descriptor.PluginDescriptor;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// `mvn cn1:dbstudio [-Ddbstudio.url=JDBC-URL -Ddbstudio.user=U] [-Ddbstudio.dialects=...]
/// [-Ddbstudio.mcp.port=N]`: opens DB Studio on this project -- its ORM mapping beside the
/// tables it maps to, the schema diagram, the findings per engine, and with a database its
/// data and a read-only SQL console.
///
/// Run it after `compile`: it reads the compiled entities. In a multi module project the
/// first module with compiled classes is analysed (`common` in a generated application),
/// and the window opens once. The password is read from `CN1_DB_PASSWORD`, which the studio
/// inherits; it is never written to the binding file. The assistant tools are served on
/// `dbstudio.mcp.port`, else 8768 (a free port when that is taken), and the port is written
/// to `target/cn1-dbstudio.port` under the module.
@Mojo(name = "dbstudio", requiresDependencyResolution = ResolutionScope.COMPILE, requiresProject = true)
public class OpenDbStudioMojo extends AbstractCN1Mojo {
    private static final String LAUNCHED_KEY = "com.codename1.maven.OpenDbStudioMojo.launched";

    private static final DesktopTool TOOL = DesktopTool.DB_STUDIO;

    @Parameter(defaultValue = "${session}", readonly = true)
    private MavenSession guardSession;

    @Parameter(defaultValue = "${plugin}", readonly = true)
    private PluginDescriptor guardPlugin;

    @Parameter(property = "dbstudio.url")
    private String url;

    @Parameter(property = "dbstudio.user")
    private String user;

    @Parameter(property = "dbstudio.dialects")
    private String dialects;

    @Parameter(property = "dbstudio.mcp.port")
    private Integer mcpPort;

    @Parameter(property = "dbstudio.spawn", defaultValue = "true")
    private boolean spawn;

    @Override
    protected void executeImpl() throws MojoExecutionException, MojoFailureException {
        if ("pom".equals(project.getPackaging())) {
            return;
        }
        File classes = new File(project.getBuild().getOutputDirectory());
        if (!classes.isDirectory()) {
            getLog().debug("cn1:dbstudio: no compiled classes in " + classes);
            return;
        }
        Map<String, Object> context = guardContext();
        if (Boolean.TRUE.equals(context.get(LAUNCHED_KEY))) {
            return;
        }
        context.put(LAUNCHED_KEY, Boolean.TRUE);
        List<String> compileClasspath;
        try {
            compileClasspath = project.getCompileClasspathElements();
        } catch (DependencyResolutionRequiredException e) {
            throw new MojoExecutionException("Could not read the compile class path", e);
        }
        StringBuilder cp = new StringBuilder();
        for (String e : compileClasspath) {
            if (!new File(e).equals(classes)) {
                cp.append(cp.length() == 0 ? "" : File.pathSeparator).append(e);
            }
        }
        // The desktop tools' binding format: one raw key=value a line, no escapes. No password.
        StringBuilder binding = new StringBuilder("# Codename One DB Studio binding\n");
        binding.append("root=").append(project.getBasedir().getAbsolutePath()).append('\n');
        binding.append("classes=").append(classes.getAbsolutePath()).append('\n');
        binding.append("classpath=").append(cp).append('\n');
        append(binding, "url", url);
        append(binding, "user", user);
        append(binding, "dialects", dialects);
        File input = new File(TOOL.runtimeDir(), "dbstudio-" + java.util.UUID.randomUUID() + ".input");
        try {
            FileUtils.write(input, binding.toString(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new MojoExecutionException("Failed to write the DB Studio binding", ex);
        }
        List<File> classpath = new ArrayList<File>(resolveDesktopTool(TOOL, onDemandToolVersion(),
                "To work on DB Studio itself, build scripts/db-studio with -Pexecutable-jar."));
        // The driver of every database the studio may connect to: the one given, and those
        // the application's own configuration names, which the studio opens on its own.
        List<String> urls = new ArrayList<String>();
        if (url != null) {
            urls.add(url);
        }
        for (DbDatasources.Source s : DbDatasources.discover(project.getBasedir())) {
            getLog().info("Database " + s.id + ": " + s.jdbcUrl + (s.getUnsupported() == null ? "" : " (" + s.getUnsupported() + ")"));
            urls.add(s.jdbcUrl);
        }
        List<String> resolved = new ArrayList<String>();
        for (String u : urls) {
            String[] driver = DbStudioSupport.driverFor(u);
            if (driver == null || resolved.contains(driver[1])) {
                continue;
            }
            resolved.add(driver[1]);
            try {
                for (File f : resolveTransitively(driver[0], driver[1], driver[2])) {
                    if (!classpath.contains(f)) {
                        classpath.add(f);
                    }
                }
            } catch (org.apache.maven.plugin.MojoFailureException | RuntimeException e) {
                if (u.equals(url)) {
                    throw e;
                }
                getLog().warn("Could not resolve the " + driver[1] + " driver; " + u + " will not open: " + e.getMessage());
            }
        }
        getLog().info("Launching Codename One DB Studio on " + project.getBasedir()
                + (url == null ? "" : " with " + url));
        launchDesktopTool(TOOL, classpath, input, project.getBasedir(), spawn,
                mcpPort == null ? null : java.util.Collections.singletonList("-Ddbstudio.mcp.port=" + mcpPort));
    }

    private static void append(StringBuilder b, String key, String value) {
        if (value != null && value.trim().length() > 0) {
            b.append(key).append('=').append(value.trim()).append('\n');
        }
    }

    /// One map per invocation, keyed on the top level project, so the window opens once
    /// however many modules the reactor runs the goal in.
    private Map<String, Object> guardContext() {
        if (guardSession == null || guardPlugin == null || guardSession.getTopLevelProject() == null) {
            return getPluginContext();
        }
        MavenProject top = guardSession.getTopLevelProject();
        return guardSession.getPluginContext(guardPlugin, top);
    }
}
