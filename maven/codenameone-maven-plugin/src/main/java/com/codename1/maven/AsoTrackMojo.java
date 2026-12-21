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
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

/**
 * Tracks App Store or Google Play search keywords and competitors for this app in the
 * Codename One build cloud, which records their ranks once a day ({@code -Dterms=habit tracker,streaks},
 * {@code -Dcompetitors=<App Store id or Play package>}, {@code -Dstore=apple|google},
 * {@code -Dcountry=us}). {@code cn1:aso-report} reads the results. The app must be enrolled in
 * analytics, and the plan sets the limits. Signs in like {@code cn1:metadata-push}. The Gradle
 * twin is {@code cn1AsoTrack}; both run {@link StoreAso#track}.
 */
@Mojo(name = "aso-track", requiresProject = true)
public class AsoTrackMojo extends AbstractCN1Mojo {

    /** Base URL of the Codename One build cloud. */
    @Parameter(property = "baseUrl", defaultValue = StoreMetadata.DEFAULT_BASE_URL)
    private String baseUrl;

    /** Bearer token; falls back to the cached Codename One sign-in. */
    @Parameter(property = "token")
    private String token;

    /** {@code apple} or {@code google}. */
    @Parameter(property = "store", defaultValue = "apple")
    private String store;

    /** Two letter store country. */
    @Parameter(property = "country", defaultValue = "us")
    private String country;

    /** Comma separated search terms to track. */
    @Parameter(property = "terms")
    private String terms;

    /** Comma separated competitors: App Store ids or Play package names. */
    @Parameter(property = "competitors")
    private String competitors;

    /** Bundle/package id; defaults to {@code codename1.packageName}. */
    @Parameter(property = "package")
    private String packageName;

    @Override
    protected void executeImpl() throws MojoExecutionException, MojoFailureException {
        if (!isCN1ProjectDir()) {
            getLog().warn("Not a Codename One project directory; skipping aso-track.");
            return;
        }
        String pkg = packageName != null && !packageName.trim().isEmpty() ? packageName
                : properties != null ? properties.getProperty("codename1.packageName") : null;
        StoreAso aso = new StoreAso(MavenLog.of(getLog()));
        try {
            StoreAso.store(store);
            StoreAso.checkBaseUrl(baseUrl);
            String jwt = new StoreMetadata(MavenLog.of(getLog())).resolveToken(token, baseUrl);
            aso.track(baseUrl, jwt, pkg, store, country, StoreAso.list(terms), StoreAso.list(competitors));
        } catch (BuildException e) {
            throw new MojoFailureException(e.getMessage(), e);
        }
    }
}
