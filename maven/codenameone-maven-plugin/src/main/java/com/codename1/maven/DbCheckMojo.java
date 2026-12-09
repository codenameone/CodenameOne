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
import org.apache.maven.artifact.DependencyResolutionRequiredException;
import org.apache.maven.artifact.resolver.ArtifactResolutionRequest;
import org.apache.maven.artifact.resolver.ArtifactResolutionResult;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/// `mvn cn1:db-check [-Ddbstudio.dialects=postgresql,mysql] [-Ddbstudio.url=JDBC-URL -Ddbstudio.user=U]
/// [-Ddbstudio.failOn=error|warning|info|never] [-Ddbstudio.out=FILE]`: checks this module's ORM
/// mapping, the way the build reads it, against every target engine -- and against a live
/// database or the module's migration scripts when there is one -- and fails on findings.
///
/// Prints one finding a line, `SEVERITY RULE subject: message`, and writes the whole JSON
/// model with `dbstudio.out`. The password comes from `CN1_DB_PASSWORD`. Not bound to any
/// phase by default; run it after `compile`, or bind it in `verify` to gate a build. The
/// analyzer and the database's JDBC driver are resolved when the goal runs, so a project that
/// never runs it downloads neither.
@Mojo(name = "db-check", defaultPhase = LifecyclePhase.VERIFY, requiresDependencyResolution = ResolutionScope.COMPILE,
        threadSafe = true)
public class DbCheckMojo extends AbstractCN1Mojo {
    @Parameter(property = "dbstudio.dialects")
    private String dialects;

    @Parameter(property = "dbstudio.url")
    private String url;

    @Parameter(property = "dbstudio.user")
    private String user;

    @Parameter(property = "dbstudio.failOn", defaultValue = "error")
    private String failOn;

    @Parameter(property = "dbstudio.out")
    private File out;

    @Parameter(property = "dbstudio.skip", defaultValue = "false")
    private boolean skip;

    @Override
    protected void executeImpl() throws MojoExecutionException, MojoFailureException {
        if (skip || "pom".equals(project.getPackaging())) {
            return;
        }
        File classes = new File(project.getBuild().getOutputDirectory());
        if (!classes.isDirectory()) {
            getLog().debug("cn1:db-check: no compiled classes in " + classes + "; skipped");
            return;
        }
        List<String> compileClasspath;
        try {
            compileClasspath = project.getCompileClasspathElements();
        } catch (DependencyResolutionRequiredException e) {
            throw new MojoExecutionException("Could not read the compile class path", e);
        }
        String version = pluginVersion();
        List<File> cp = resolve("com.codenameone", DbStudioSupport.ANALYZER_ARTIFACT, version);
        String[] driver = DbStudioSupport.driverFor(url);
        if (driver != null) {
            cp.addAll(resolve(driver[0], driver[1], driver[2]));
        }
        List<String> command = new ArrayList<String>();
        command.add(new File(System.getProperty("java.home"), "bin" + File.separator + "java").getAbsolutePath());
        command.add("-Djava.awt.headless=true");
        command.add("-cp");
        StringBuilder path = new StringBuilder();
        for (File f : cp) {
            if (path.length() > 0) {
                path.append(File.pathSeparatorChar);
            }
            path.append(f.getAbsolutePath());
        }
        command.add(path.toString());
        command.add(DbStudioSupport.ANALYZER_MAIN);
        command.addAll(DbStudioSupport.arguments("findings", classes, compileClasspath, project.getBasedir(),
                dialects, url, user, failOn, out));
        int status = run(command);
        if (status == 2) {
            throw new MojoExecutionException("cn1:db-check: the analyzer refused its arguments (see above)");
        }
        if (status != 0) {
            throw new MojoFailureException("cn1:db-check: the mapping has findings at or above " + failOn
                    + ". Run mvn cn1:dbstudio to see them on diagrams, or set -Ddbstudio.failOn=never to only report.");
        }
    }

    /// Runs the analyzer and prints its findings one a line. The JSON array is
    /// parsed loosely: this is a report, and the exit status is the verdict.
    private int run(List<String> command) throws MojoExecutionException {
        try {
            ProcessBuilder pb = new ProcessBuilder(command).redirectErrorStream(false);
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            Process p = pb.start();
            StringBuilder json = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    json.append(line).append('\n');
                }
            }
            int status = p.waitFor();
            report(json.toString());
            return status;
        } catch (IOException e) {
            throw new MojoExecutionException("Could not start the database analyzer", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MojoExecutionException("Interrupted", e);
        }
    }

    private void report(String json) {
        if (out != null) {
            getLog().info("cn1:db-check: " + json.trim());
            getLog().info("cn1:db-check: model written to " + out);
            return;
        }
        try {
            org.json.JSONArray findings = new org.json.JSONArray(json.trim());
            if (findings.length() == 0) {
                getLog().info("cn1:db-check: no findings");
            }
            for (int i = 0; i < findings.length(); i++) {
                org.json.JSONObject f = findings.getJSONObject(i);
                String line = f.getString("rule") + " " + f.getString("subject") + ": "
                        + f.getString("message") + (f.getJSONArray("engines").length() == 0 ? ""
                        : " [" + f.getJSONArray("engines").join(", ").replace("\"", "") + "]");
                if ("ERROR".equals(f.getString("severity"))) {
                    getLog().error(line);
                } else if ("WARNING".equals(f.getString("severity"))) {
                    getLog().warn(line);
                } else {
                    getLog().info(line);
                }
            }
        } catch (org.json.JSONException notAnArray) {
            getLog().info(json.trim());
        }
    }

    private List<File> resolve(String groupId, String artifactId, String version) throws MojoFailureException {
        Artifact artifact = repositorySystem.createArtifact(groupId, artifactId, version, "jar");
        ArtifactResolutionResult result = repositorySystem.resolve(new ArtifactResolutionRequest()
                .setLocalRepository(localRepository)
                .setRemoteRepositories(new ArrayList<org.apache.maven.artifact.repository.ArtifactRepository>(
                        remoteRepositories))
                .setResolveTransitively(true)
                .setOffline(offline)
                .setArtifact(artifact));
        String failure = resolutionFailure(result);
        List<File> files = new ArrayList<File>();
        if (result != null && result.getArtifacts() != null) {
            for (Artifact a : result.getArtifacts()) {
                if (a.getFile() != null && !files.contains(a.getFile())) {
                    files.add(a.getFile());
                }
            }
        }
        if (failure != null || files.isEmpty()) {
            throw new MojoFailureException("Could not resolve " + groupId + ":" + artifactId + ":" + version
                    + (failure == null ? "" : ": " + failure));
        }
        return files;
    }

    private String pluginVersion() {
        if (pluginArtifacts != null) {
            for (Artifact a : pluginArtifacts) {
                if ("codenameone-maven-plugin".equals(a.getArtifactId()) && "com.codenameone".equals(a.getGroupId())) {
                    return a.getVersion();
                }
            }
        }
        return "8.0-SNAPSHOT";
    }
}
