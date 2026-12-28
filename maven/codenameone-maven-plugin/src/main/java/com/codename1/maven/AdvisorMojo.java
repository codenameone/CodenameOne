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

import org.apache.maven.artifact.Artifact;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Execute;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Opens the App Advisor: every permission the application will ask for and why, the build
/// hints in effect, and what each store will object to, with a way to fix it.
///
/// `-Dadvisor.headless=true` prints the review instead and fails on a blocker, for a script or
/// a CI job. `-Dadvisor.report=json|md` writes it to `target/app-advisor.<format>`,
/// `-Dadvisor.failOn=blocker|warning|note|never` chooses what fails. Each of these also means headless.
///
/// The review always gives the same answer for the same project. It reads the compiled classes,
/// so the goal compiles first, and it uses the network only with `-Dadvisor.network=true`.
@Execute(phase = LifecyclePhase.PROCESS_CLASSES)
@Mojo(name = "advisor", requiresDependencyResolution = ResolutionScope.COMPILE_PLUS_RUNTIME)
public class AdvisorMojo extends AbstractCN1Mojo {
    private static final DesktopTool TOOL = DesktopTool.APP_ADVISOR;

    /// The project as the forked build left it: only this copy has a source directory that a plugin
    /// added while it ran.
    @Parameter(defaultValue = "${executedProject}", readonly = true)
    private MavenProject executedProject;

    @Parameter(defaultValue = "${session}", readonly = true)
    private MavenSession mavenSession;

    /// Prints the review instead of opening the window.
    @Parameter(property = "advisor.headless")
    private String headless;

    /// `text`, `json` or `md`.
    @Parameter(property = "advisor.report")
    private String report;

    /// The file the report is written to.
    @Parameter(property = "advisor.out")
    private String out;

    /// The mildest finding that fails the build: `blocker`, `warning`, `note` or `never`.
    @Parameter(property = "advisor.failOn")
    private String failOn;

    /// The store listing's directory, when it is not `cn1-metadata`.
    @Parameter(property = "advisor.metadata")
    private String metadata;

    /// The accepted findings, when they are not in `store-audit-accepted.txt`.
    @Parameter(property = "advisor.accepted")
    private String accepted;

    /// The text of the privacy policy, compared with what the application declares.
    @Parameter(property = "advisor.policy")
    private String policy;

    /// The decisions of an application that runs its users' programs.
    @Parameter(property = "advisor.capabilities")
    private String capabilities;

    /// A merged Android manifest, when it is not the one of the last local build.
    @Parameter(property = "advisor.manifest")
    private String manifest;

    /// Also fetches the listing's addresses and looks up the hosts the sources name.
    @Parameter(property = "advisor.network")
    private String network;

    /// More addresses to fetch, separated by commas.
    @Parameter(property = "advisor.urls")
    private String urls;

    @Parameter(property = "advisor.mcp.port")
    private Integer mcpPort;

    @Parameter(property = "advisor.spawn", defaultValue = "true")
    private boolean spawn;

    @Override
    protected void executeImpl() throws MojoExecutionException, MojoFailureException {
        // The module with the settings is the application; the others are its platforms.
        if (!isApplication(project)) {
            requireAnApplication();
            return;
        }
        File base = new File(mavenSession.getExecutionRootDirectory());
        List<File> libraries = new ArrayList<File>();
        for (Artifact a : project.getArtifacts()) {
            boolean runs = Artifact.SCOPE_COMPILE.equals(a.getScope()) || Artifact.SCOPE_RUNTIME.equals(a.getScope());
            if (runs && a.getFile() != null && AdvisorSupport.isMerged(a.getGroupId(), a.getArtifactId())) {
                libraries.add(a.getFile());
            }
        }
        File target = new File(project.getBuild().getDirectory());
        Map<String, String> options = options();
        Map<String, String> settings = new HashMap<String, String>();
        for (String key : mavenSession.getUserProperties().stringPropertyNames()) {
            settings.put(key, mavenSession.getUserProperties().getProperty(key));
        }
        String version = onDemandToolVersion();
        try {
            List<String> args = AdvisorSupport.project(project.getBasedir(),
                    Collections.singletonList(new File(project.getBuild().getOutputDirectory())), libraries, settings,
                    options, base);
            AdvisorSupport.sources(args, project.getBasedir(),
                    (executedProject == null ? project : executedProject).getCompileSourceRoots(),
                    new File(project.getBuild().getDirectory()));
            if (AdvisorSupport.isHeadless(headless, options)) {
                args.addAll(AdvisorSupport.report(options, base, target));
                AdvisorSupport.run(resolveTransitively("com.codenameone", AdvisorSupport.ENGINE_ARTIFACT, version), args,
                        project.getBasedir(), MavenLog.of(getLog()));
                return;
            }
            List<File> classpath = resolveDesktopTool(TOOL, version,
                    "To work on the App Advisor itself, build scripts/app-advisor with -Pexecutable-jar.");
            List<File> compiledWith = new ArrayList<File>();
            for (Artifact a : project.getArtifacts()) {
                if (a.getFile() != null && !Artifact.SCOPE_TEST.equals(a.getScope())
                        && !Artifact.SCOPE_RUNTIME.equals(a.getScope())) {
                    compiledWith.add(a.getFile());
                }
            }
            AdvisorSupport.compiledWith(args, compiledWith);
            // Once the tool is there to read it: the settings of the command line are in it.
            File input = TOOL.writeBinding(AdvisorSupport.binding(args));
            launchDesktopTool(TOOL, classpath, input, project.getBasedir(), spawn, mcpPort == null
                    ? null : Collections.singletonList("-Dadvisor.mcp.port=" + mcpPort));
        } catch (BuildFailureException e) {
            throw new MojoFailureException(e.getMessage(), e);
        } catch (BuildExecutionException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        } catch (IOException e) {
            throw new MojoExecutionException("Could not write the App Advisor's binding", e);
        }
    }

    private static boolean isApplication(MavenProject p) {
        return new File(p.getBasedir(), "codenameone_settings.properties").isFile();
    }

    /// A run that reviews nothing must not look like one that found nothing.
    private void requireAnApplication() throws MojoFailureException {
        List<MavenProject> all = mavenSession.getProjects();
        for (MavenProject p : all) {
            if (isApplication(p)) {
                return;
            }
        }
        if (project.equals(all.get(all.size() - 1))) {
            throw new MojoFailureException("There is nothing to review: no module of this build has a "
                    + "codenameone_settings.properties. Run it in the project's root, without -pl.");
        }
    }

    private Map<String, String> options() {
        Map<String, String> o = new HashMap<String, String>();
        o.put("metadata", metadata);
        o.put("accepted", accepted);
        o.put("policy", policy);
        o.put("capabilities", capabilities);
        o.put("manifest", manifest);
        o.put("network", network);
        o.put("urls", urls);
        o.put("report", report);
        o.put("out", out);
        o.put("failOn", failOn);
        return o;
    }
}
