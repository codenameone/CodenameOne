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
import java.util.Properties;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

/**
 * Updates the app's install link, {@code https://cn1.co/<slug>}, from the
 * project's {@code install.*} build hints, prints it and saves its QR code. The
 * page detects a visitor's platform and offers that platform's store or download
 * first. A release build does the same; this goal needs none. See
 * {@link InstallLinkPublisher}; the Gradle twin is {@code cn1InstallLink}.
 */
@Mojo(name = "install-link", requiresProject = true)
public class InstallLinkMojo extends AbstractCN1Mojo {

    /** Base URL of the Codename One build cloud. */
    @Parameter(property = "baseUrl", defaultValue = StoreMetadata.DEFAULT_BASE_URL)
    private String baseUrl;

    /** Bearer token; falls back to the cached Codename One sign-in. */
    @Parameter(property = "token")
    private String token;

    /** Where the QR code is saved, as SVG; defaults to {@code target/install-link.svg}. */
    @Parameter(property = "qrFile")
    private File qrFile;

    @Override
    protected void executeImpl() throws MojoExecutionException, MojoFailureException {
        if (!isCN1ProjectDir()) {
            getLog().warn("Not a Codename One project directory; skipping install-link.");
            return;
        }
        Properties settings = new Properties();
        if (properties != null) {
            settings.putAll(properties);
        }
        // -Dcodename1.arg.install.* wins over the settings file, as it does for a build.
        Properties user = getSession() == null ? new Properties() : getSession().getUserProperties();
        for (String key : user.stringPropertyNames()) {
            if (key.startsWith("codename1.")) {
                settings.setProperty(key, user.getProperty(key));
            }
        }
        if (!InstallLinkPublisher.isConfigured(settings)) {
            throw new MojoFailureException(InstallLinkPublisher.NOT_CONFIGURED);
        }
        File qr = qrFile != null ? qrFile
                : new File(getCN1ProjectDir(), "target" + File.separator + InstallLinkPublisher.QR_FILE);
        try {
            String base = LaunchpadPublisher.baseUrl(baseUrl);
            String jwt = new StoreMetadata(MavenLog.of(getLog())).resolveToken(token, base);
            new InstallLinkPublisher(MavenLog.of(getLog())).publish(base, jwt, settings, qr);
        } catch (BuildException e) {
            throw new MojoFailureException(e.getMessage(), e);
        }
    }
}
