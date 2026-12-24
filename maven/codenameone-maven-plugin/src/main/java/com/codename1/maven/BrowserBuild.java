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
import org.apache.maven.artifact.repository.ArtifactRepository;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.shared.invoker.DefaultInvocationRequest;
import org.apache.maven.shared.invoker.DefaultInvoker;
import org.apache.maven.shared.invoker.InvocationRequest;
import org.apache.maven.shared.invoker.InvocationResult;
import org.apache.maven.shared.invoker.MavenInvocationException;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

/// An application's browser build, run by a goal that needs its result: `mvn package
/// -Dcodename1.platform=javascript -Dcodename1.buildTarget=local-javascript` in the
/// application's root, with this build's own settings, repository and profiles.
final class BrowserBuild {
    /// How much of a quiet browser build's output is kept to show if it fails.
    private static final int QUIET_TAIL = 200;

    private BrowserBuild() {
    }

    /// Runs the build and answers the bundle it wrote.
    ///
    /// @param extra settings that win over the ones this build was given
    /// @param elsewhere what to add to the message when the build leaves no bundle
    static File run(Log log, MavenSession session, ArtifactRepository localRepository, File root, Properties extra,
                    String elsewhere) throws BuildFailureException, BuildExecutionException {
        long started = System.currentTimeMillis();
        Properties props = new Properties();
        Properties user = session == null ? null : session.getUserProperties();
        if (user != null) {
            // The application's own build settings: hints given on the command
            // line, the version overrides a snapshot build is run with.
            for (String key : user.stringPropertyNames()) {
                if (key.startsWith("codename1.")
                        || (key.startsWith("cn1.") && !key.startsWith("cn1.backend."))) {
                    props.setProperty(key, user.getProperty(key));
                }
            }
        }
        for (String key : extra.stringPropertyNames()) {
            props.setProperty(key, extra.getProperty(key));
        }
        props.setProperty("codename1.platform", "javascript");
        props.setProperty("codename1.buildTarget", "local-javascript");
        props.setProperty("skipTests", "true");
        // Or the nested build resolves from a different repository than this one.
        if (localRepository != null && localRepository.getBasedir() != null) {
            props.setProperty("maven.repo.local", localRepository.getBasedir());
        }

        InvocationRequest request = new DefaultInvocationRequest();
        request.setBaseDirectory(root);
        request.setGoals(Collections.singletonList("package"));
        request.setProperties(props);
        request.setBatchMode(true);
        // The profiles asked for with -P, and those turned off with -P !id:
        // a separate invocation inherits neither, and the application's
        // profiles can carry the dependencies its browser build needs.
        if (session != null && session.getRequest() != null) {
            List<String> profiles = new ArrayList<String>(session.getRequest().getActiveProfiles());
            for (String off : session.getRequest().getInactiveProfiles()) {
                profiles.add("!" + off);
            }
            if (!profiles.isEmpty()) {
                request.setProfiles(profiles);
            }
        }
        // A build asked to be quiet means all of it: the browser build logs a
        // line per translated class. Its last lines are kept, because a failure
        // with nothing above it says nothing.
        final java.util.ArrayDeque<String> tail = new java.util.ArrayDeque<String>();
        if (!log.isInfoEnabled()) {
            org.apache.maven.shared.invoker.InvocationOutputHandler quiet =
                    new org.apache.maven.shared.invoker.InvocationOutputHandler() {
                @Override
                public void consumeLine(String line) {
                    if (tail.size() >= QUIET_TAIL) {
                        tail.removeFirst();
                    }
                    tail.addLast(line);
                }
            };
            request.setOutputHandler(quiet);
            request.setErrorHandler(quiet);
        }
        if (session != null) {
            request.setOffline(session.isOffline());
            File settings = session.getRequest() == null ? null : session.getRequest().getUserSettingsFile();
            if (settings != null && settings.isFile()) {
                request.setUserSettingsFile(settings);
            }
        }
        try {
            InvocationResult result = new DefaultInvoker().execute(request);
            if (result.getExitCode() != 0) {
                for (String line : tail) {
                    log.error(line);
                }
                throw new BuildFailureException("The browser build of " + root + " failed (exit "
                        + result.getExitCode() + "); its output is above. Run `mvn package "
                        + "-Dcodename1.platform=javascript -Dcodename1.buildTarget=local-javascript` "
                        + "there to see it on its own.");
            }
        } catch (MavenInvocationException ex) {
            throw new BuildExecutionException("Could not run the browser build of " + root, ex);
        }
        File built = BackendWebApp.locateBundle(root);
        // One from an earlier build is not this build's answer.
        if (built == null || built.lastModified() < started - 2000) {
            throw new BuildFailureException("The browser build of " + root + " succeeded and left no "
                    + "bundle in javascript/target or common/target." + elsewhere);
        }
        return built;
    }
}
