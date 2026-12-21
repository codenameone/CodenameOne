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
 * Prints this app's App Store Optimization report from the Codename One build cloud: keywords
 * that moved, opportunities, competitor listing changes, the effect of the last listing
 * change and new reviews ({@code -Ddays=30}). Also writes the raw insights to
 * {@code target/cn1-aso/insights.json}, which the agent skill's {@code tools/AsoAdvisor.java} turns
 * into proposed {@code cn1-metadata} edits. Signs in like {@code cn1:metadata-push}. The Gradle twin
 * is {@code cn1AsoReport}; both run {@link StoreAso#report}.
 */
@Mojo(name = "aso-report", requiresProject = true)
public class AsoReportMojo extends AbstractCN1Mojo {

    /** Base URL of the Codename One build cloud. */
    @Parameter(property = "baseUrl", defaultValue = StoreMetadata.DEFAULT_BASE_URL)
    private String baseUrl;

    /** Bearer token; falls back to the cached Codename One sign-in. */
    @Parameter(property = "token")
    private String token;

    /** Days to report on; 0 for the cloud's default. */
    @Parameter(property = "days", defaultValue = "0")
    private int days;

    /** Bundle/package id; defaults to {@code codename1.packageName}. */
    @Parameter(property = "package")
    private String packageName;

    /** Where the raw insights JSON goes. */
    @Parameter(property = "asoOut", defaultValue = "${project.build.directory}/cn1-aso/insights.json")
    private File asoOut;

    @Override
    protected void executeImpl() throws MojoExecutionException, MojoFailureException {
        if (!isCN1ProjectDir()) {
            getLog().warn("Not a Codename One project directory; skipping aso-report.");
            return;
        }
        String pkg = packageName != null && !packageName.trim().isEmpty() ? packageName
                : properties != null ? properties.getProperty("codename1.packageName") : null;
        StoreAso aso = new StoreAso(MavenLog.of(getLog()));
        try {
            StoreAso.checkBaseUrl(baseUrl);
            String jwt = new StoreMetadata(MavenLog.of(getLog())).resolveToken(token, baseUrl);
            aso.report(baseUrl, jwt, pkg, days, asoOut);
        } catch (BuildException e) {
            throw new MojoFailureException(e.getMessage(), e);
        }
    }
}
