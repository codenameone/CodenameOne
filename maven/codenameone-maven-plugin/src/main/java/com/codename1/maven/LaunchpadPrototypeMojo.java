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
import com.codename1.builders.BuildException;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import java.io.File;
import java.util.Collections;
import java.util.Properties;

/// Turns a design into a playable prototype for a launch page:
///
/// ```
/// mvn cn1:launchpad-prototype -Dcn1.design=designs/orbit.sketch [-Dcn1.prototype=orbit]
///     [-Dcn1.design.links=designs/orbit-links.json]
/// mvn cn1:launchpad-prototype -Dcn1.prototype=orbit       # builds it again, after an edit
/// ```
///
/// The design is a Sketch, PSD, SVG or HTML file, or a Figma link, that holds the idea's
/// screens. Every screen becomes a form, the links drawn in the design (or guessed from its
/// buttons, or listed in the links file) become taps, and the app they make is built for the
/// browser. The result is in `launchpad/prototypes/<name>`: `app.zip`, a picture of each
/// screen in `shots`, and `prototype.json`. The forms are ordinary source in the application's
/// package, so a prototype can be edited, or written by hand as the class
/// `Prototype<Name>`, and built again without a design.
///
/// `cn1:launchpad-publish` puts it on the launch page. A second prototype beside the first is
/// what the page compares: see [LaunchpadPrototype]. The Gradle twin is `cn1LaunchpadPrototype`.
@Mojo(name = "launchpad-prototype", requiresProject = true, aggregator = true)
public class LaunchpadPrototypeMojo extends AbstractDesignImportMojo {

    /// The design file, or a Figma link (the token comes from `FIGMA_TOKEN`). Without one the
    /// prototype's existing source is built.
    @Parameter(property = "cn1.design")
    private String design;

    /// The prototype's name: a lower-case letter and up to 15 more letters or digits. Defaults
    /// to one made from the design's file name.
    @Parameter(property = "cn1.prototype")
    private String prototype;

    /// Taps the design does not say:
    /// `{"start": "Home", "links": [{"from": "Home", "tap": "signInButton", "to": "Details"}]}`.
    @Parameter(property = "cn1.design.links")
    private File links;

    @Override
    protected void executeImpl() throws MojoExecutionException, MojoFailureException {
        File common = getCN1ProjectDir();
        if (common == null || properties == null) {
            throw new MojoExecutionException("Run this from a Codename One application project");
        }
        File root = common.getAbsoluteFile().getParentFile();
        String pkg = properties.getProperty("codename1.packageName");
        LaunchpadPrototype prototypes = new LaunchpadPrototype(MavenLog.of(getLog()));
        try {
            String file = designFile(design);
            String name = LaunchpadPrototype.name(prototype, file);
            if (file != null) {
                int status = runTool(common, Collections.singletonList("-Djava.awt.headless=true"),
                        LaunchpadPrototype.toolArguments(common, name, file, pkg, links));
                if (status != 0) {
                    throw new MojoFailureException("The design was not imported (exit status " + status + "); see above.");
                }
            }
            LaunchpadPrototype.requireApp(common, name, pkg);
            Properties settings = new Properties();
            LaunchpadPrototype.configure(settings, name, properties.getProperty("codename1.mainName"));
            getLog().info("Building the prototype \"" + name + "\" for the browser; this takes about a minute");
            File bundle = BrowserBuild.run(getLog(), getSession(), localRepository, root, settings, "");
            prototypes.keep(bundle, common, name);
            prototypes.next(common, name, properties.getProperty("codename1.cssTheme") != null);
        } catch (BuildException | BuildFailureException e) {
            throw new MojoFailureException(e.getMessage(), e);
        } catch (BuildExecutionException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        }
    }
}
