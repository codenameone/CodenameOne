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

import com.codename1.build.BuildExecutionException;
import com.codename1.build.BuildFailureException;
import org.apache.maven.artifact.repository.ArtifactRepository;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Dependency;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

/**
 * Builds the application for the browser and stages it where this server
 * serves it from: `mvn cn1:backend-webapp`.
 *
 * A server that finds an application in its `webapp` directory answers with it
 * at `/`, so one address is both the API and the app and a person can use it
 * with nothing installed. This goal is what fills that directory. It runs the
 * project's own JavaScript build -- the one `mvn package
 * -Dcodename1.platform=javascript -Dcodename1.buildTarget=local-javascript`
 * runs -- finds the bundle, and unpacks it into `target/webapp` with a
 * compressed copy beside each text file.
 *
 * `cn1:backend` then serves it without being told to, and `cn1:backend-package`
 * leaves it beside the binary, which is where a deployed server looks.
 *
 * It is a goal of its own rather than part of every build because the browser
 * build takes about a minute and not every server publishes its app: a server
 * edited and restarted all afternoon should not pay for a translation each
 * time. Run it when the app changed; what it staged stays until `mvn clean`.
 */
// No dependency resolution on purpose. This goal is useful before anything is
// compiled, and resolving a server module's classpath from a clean checkout
// fails on the sibling module it shares with the app.
@Mojo(name = "backend-webapp", threadSafe = false)
public class BackendWebAppMojo extends AbstractMojo {

    /** Passed to the nested build, so a build that runs this goal cannot start itself. */
    static final String NESTED = "cn1.backend.webapp.nested";

    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    @Parameter(defaultValue = "${reactorProjects}", readonly = true)
    private List<MavenProject> reactorProjects;

    @Parameter(defaultValue = "${session}", readonly = true)
    private MavenSession session;

    @Parameter(defaultValue = "${localRepository}", readonly = true)
    private ArtifactRepository localRepository;

    /**
     * A browser build to stage instead of building one: the archive a
     * JavaScript build produced, or a directory unpacked from it. This is how a
     * bundle built somewhere else -- by a build server, or an earlier CI job --
     * is hosted.
     */
    @Parameter(property = "cn1.backend.webapp.bundle")
    private File bundle;

    /** Where the application is staged. The server looks here when run with cn1:backend. */
    @Parameter(property = "cn1.backend.webapp.output", defaultValue = "${project.build.directory}/webapp")
    private File output;

    /**
     * The application's root project, the one whose modules include the client.
     * Defaults to the directory above the server module.
     */
    @Parameter(property = "cn1.backend.webapp.appRoot")
    private File appRoot;

    /** Skips the goal, for a build that binds it and sometimes has no use for it. */
    @Parameter(property = "cn1.backend.webapp.skip", defaultValue = "false")
    private boolean skip;

    @Parameter(property = NESTED, defaultValue = "false", readonly = true)
    private boolean nested;

    public void execute() throws MojoExecutionException, MojoFailureException {
        if (skip || nested) {
            return;
        }
        if (passOver()) {
            return;
        }
        try {
            File source = bundle;
            if (source == null) {
                source = build();
            }
            new BackendWebApp(MavenLog.of(getLog())).stage(source, output);
        } catch (BuildFailureException ex) {
            throw new MojoFailureException(ex.getMessage(), ex.getCause() == null ? ex : ex.getCause());
        } catch (BuildExecutionException ex) {
            throw new MojoExecutionException(ex.getMessage(), ex.getCause() == null ? ex : ex.getCause());
        }
    }

    /**
     * As {@link BackendModules#passOver}, from the declared dependencies: this
     * goal resolves none, so there is no resolved set to ask.
     */
    private boolean passOver() {
        if (reactorProjects == null || reactorProjects.size() < 2) {
            return false;
        }
        List<Dependency> declared = project.getDependencies();
        for (Dependency dependency : declared == null ? Collections.<Dependency>emptyList() : declared) {
            if ("com.codenameone".equals(dependency.getGroupId())
                    && "codenameone-backend".equals(dependency.getArtifactId())) {
                return false;
            }
        }
        getLog().info("cn1:backend-webapp skipped for " + project.getArtifactId()
                + ": it does not depend on codenameone-backend, so it is not a server.");
        return true;
    }

    /** Runs the application's browser build and answers the bundle it produced. */
    private File build() throws BuildFailureException, BuildExecutionException {
        File root = appRoot != null ? appRoot : project.getBasedir().getParentFile();
        if (root == null || !new File(root, "pom.xml").isFile() || !new File(root, "common").isDirectory()) {
            throw new BuildFailureException("cn1:backend-webapp builds the application this server "
                    + "belongs to, and " + root + " is not a Codename One project (no pom.xml with a "
                    + "common module). Name it with -Dcn1.backend.webapp.appRoot=<dir>, or pass a "
                    + "bundle that is already built with -Dcn1.backend.webapp.bundle=<zip or dir>.");
        }
        Properties props = new Properties();
        props.setProperty(NESTED, "true");
        // The JavaScript build sends cross-origin requests through a proxy
        // servlet it expects beside the page. This server is not a servlet
        // container and has no such path, and an app talking to the server that
        // hosts it is same-origin and never proxied anyway -- so the build is
        // told not to wire one in, unless the project has chosen for itself.
        Properties user = session == null ? new Properties() : session.getUserProperties();
        if (user.getProperty("codename1.arg.javascript.inject_proxy") == null
                && user.getProperty("codename1.arg.javascript.proxy.url") == null
                && !BackendWebApp.choosesProxy(new File(root, "common/codenameone_settings.properties"))) {
            props.setProperty("codename1.arg.javascript.inject_proxy", "false");
        }
        getLog().info("Building " + root.getName() + " for the browser");
        return BrowserBuild.run(getLog(), session, localRepository, root, props,
                " A project whose browser build is made elsewhere can stage it with"
                + " -Dcn1.backend.webapp.bundle=<zip or dir>.");
    }
}
