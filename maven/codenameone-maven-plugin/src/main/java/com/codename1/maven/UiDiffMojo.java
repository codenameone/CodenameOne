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

import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// `mvn cn1:ui-diff [-Dcn1.uidiff.base=master] [-Dcn1.uidiff.expect=Cart,Checkout]`: captures
/// every screen of the application at a base revision and as it is now, and reports what is
/// different: components added, removed, moved, resized, restyled or reworded, and areas painted
/// differently, each with the stylesheet rule or the source line behind it.
///
/// The base defaults to the merge base with the main branch, so on that branch itself the
/// comparison is of the uncommitted work. The result is printed a line per change and written
/// to `target/cn1-ui-diff`: `report/report.json`, `index.html` with the screens side by side,
/// and `ui-diff.jar`, whose `show`, `approve` and `reject` commands review it from a shell.
/// `cn1:visualize` shows the same result in its Screens view.
///
/// Differences never fail the build. With `cn1.uidiff.expect` a screen that is not on the list
/// does when it changed or could not be compared; `none` expects no change at all.
///
/// Screens that need a tap or some data first are reached by the flows in the application
/// module's `src/test/ui-flows`. With `cn1.uidiff.before` and `cn1.uidiff.after` two existing
/// captures are compared and nothing is built.
@Mojo(name = "ui-diff", aggregator = true, requiresProject = true)
public class UiDiffMojo extends AbstractCN1Mojo {
    /// The directory of the application, in a project that has several.
    @Parameter(property = "cn1.uidiff.module")
    private String module;

    /// The revision to compare with: a branch, a tag or a commit.
    @Parameter(property = "cn1.uidiff.base")
    private String base;

    /// The screens that may change, separated by commas, or `none`.
    @Parameter(property = "cn1.uidiff.expect")
    private String expect;

    /// The review file; `ui-review.jsonl` in the project by default.
    @Parameter(property = "cn1.uidiff.review")
    private String review;

    /// The directory of flow files; `src/test/ui-flows` in the application module by default.
    @Parameter(property = "cn1.uidiff.flows")
    private String flows;

    /// The form classes to show instead of every one that has a public no-argument constructor.
    @Parameter(property = "cn1.uidiff.forms")
    private String forms;

    /// The sizes to capture, as `name=WIDTHxHEIGHT@PIXELS_PER_MM`, separated by commas. With
    /// `:ios` or `:android` after one, the application runs as on a device of that platform and
    /// with its native theme, as under a simulator skin; without, as a desktop application. The
    /// default is an iOS phone and a desktop window.
    @Parameter(property = "cn1.uidiff.sizes")
    private String sizes;

    /// `light`, `dark` or both.
    @Parameter(property = "cn1.uidiff.modes")
    private String modes;

    /// `true` to film how every form comes up as well, and compare that. A flow films whatever one of its
    /// `film` steps starts, with or without this.
    @Parameter(property = "cn1.uidiff.transitions")
    private String transitions;

    /// A capture to compare from, with `after`, instead of building the project.
    @Parameter(property = "cn1.uidiff.before")
    private String before;

    /// The capture `before` is compared with.
    @Parameter(property = "cn1.uidiff.after")
    private String after;

    @Override
    protected void executeImpl() throws MojoExecutionException, MojoFailureException {
        MavenSession session = getSession();
        File root = session != null && session.getTopLevelProject() != null
                && session.getTopLevelProject().getBasedir() != null
                ? session.getTopLevelProject().getBasedir() : project.getBasedir();
        Map<String, String> options = new LinkedHashMap<String, String>();
        options.put("module", module);
        options.put("base", base);
        options.put("expect", expect);
        options.put("review", review);
        options.put("flows", flows);
        options.put("forms", forms);
        options.put("sizes", sizes);
        options.put("modes", modes);
        options.put("transitions", transitions);
        options.put("before", before);
        options.put("after", after);
        List<String> build = new ArrayList<String>();
        String home = System.getProperty("maven.home");
        if (home != null) {
            // The Maven that is running, so both sides are built by the one that was asked.
            build.add("--maven");
            build.add(new File(home, "bin" + File.separator + (File.separatorChar == '\\' ? "mvn.cmd" : "mvn"))
                    .getPath());
        }
        for (String arg : childMavenArguments()) {
            build.add("--build-arg");
            build.add(arg);
        }
        List<File> engine = resolveTransitively("com.codenameone", UiDiffSupport.ENGINE_ARTIFACT, onDemandToolVersion());
        int status;
        try {
            status = UiDiffSupport.run(UiDiffSupport.command(engine, root, options, build), line -> getLog().info(line));
        } catch (IOException e) {
            throw new MojoExecutionException("Could not start the UI diff", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MojoExecutionException("Interrupted", e);
        }
        String failure = UiDiffSupport.failure(status, "cn1:ui-diff");
        if (status == 1) {
            throw new MojoFailureException(failure);
        }
        if (failure != null) {
            throw new MojoExecutionException(failure);
        }
    }
}
