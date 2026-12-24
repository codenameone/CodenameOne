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

import com.codename1.builders.BuildException;
import java.io.File;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

/**
 * Sends the app's launch site, {@code launchpad/site.json}, to the Codename One
 * build cloud: a free waitlist page at {@code /launch/<slug>} with confirmed
 * signups, referrals, A/B variants and ideas. The first run writes a starter
 * file and stops; later runs create the site as a draft (or update it) and print its
 * link. {@code -Dlive=true} publishes it, and is needed to change a site that is already
 * live, since that changes the public page. See {@link LaunchpadPublisher};
 * the Gradle twin is {@code cn1LaunchpadPublish}.
 */
@Mojo(name = "launchpad-publish", requiresProject = true)
public class LaunchpadPublishMojo extends AbstractCN1Mojo {

    /**
     * Base URL of the Codename One build cloud. baseUrl and token are unprefixed because every cloud
     * goal of this plugin takes them by those names (metadata-push, aso-report, aso-track): one
     * command line serves all of them, and a cn1.launchpad prefix would make this goal the odd one.
     */
    @Parameter(property = "baseUrl", defaultValue = StoreMetadata.DEFAULT_BASE_URL)
    private String baseUrl;

    /** Bearer token; falls back to the cached Codename One sign-in. */
    @Parameter(property = "token")
    private String token;

    /** The site file; defaults to {@code <cn1-project>/launchpad/site.json}. */
    @Parameter(property = "siteFile")
    private File siteFile;

    /**
     * Publish the site, not just preview it. No other goal reads a property named live, so -Dlive
     * reaches this goal alone even in a command that runs several.
     */
    @Parameter(property = "live", defaultValue = "false")
    private boolean live;

    @Override
    protected void executeImpl() throws MojoExecutionException, MojoFailureException {
        if (!isCN1ProjectDir()) {
            getLog().warn("Not a Codename One project directory; skipping launchpad-publish.");
            return;
        }
        File file = siteFile != null ? siteFile : new File(getCN1ProjectDir(), LaunchpadPublisher.SITE_FILE);
        String pkg = properties != null ? properties.getProperty("codename1.packageName") : null;
        LaunchpadPublisher launchpad = new LaunchpadPublisher(MavenLog.of(getLog()));
        try {
            String title = properties != null ? properties.getProperty("codename1.displayName", "My app") : "My app";
            if (launchpad.scaffold(file, LaunchpadPublisher.slugOf(title), title)) {
                return;
            }
            LaunchpadPublisher.read(file);
            StoreMetadata auth = new StoreMetadata(MavenLog.of(getLog()));
            String base = LaunchpadPublisher.baseUrl(baseUrl);
            launchpad.publish(base, auth.resolveToken(token, base), file, pkg, live);
        } catch (BuildException e) {
            throw new MojoFailureException(e.getMessage(), e);
        }
    }
}
