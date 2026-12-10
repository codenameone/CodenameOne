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
 * Pushes "metadata as code" (store listing text and screenshots, the
 * {@code cn1-metadata} folder {@code cn1:metadata-init} scaffolds) to the Codename
 * One build cloud, which applies it to App Store Connect and Google Play when the
 * next build is submitted. See {@link StoreMetadata} for the layout.
 *
 * <p>Signs in with the cached Codename One login, or opens the browser to sign in
 * the first time ({@code -Dtoken=...} to pass one). The bundle id is
 * {@code codename1.packageName} from {@code codenameone_settings.properties}.
 * Metadata is a paid feature (Basic and up) and monthly-metered. The Gradle twin
 * is {@code cn1MetadataPush}; both run {@link StoreMetadata#push}.</p>
 */
@Mojo(name = "metadata-push", requiresProject = true)
public class MetadataPushMojo extends AbstractCN1Mojo {

    /** Base URL of the Codename One build cloud. */
    @Parameter(property = "baseUrl", defaultValue = StoreMetadata.DEFAULT_BASE_URL)
    private String baseUrl;

    /** Bearer token; falls back to the cached Codename One sign-in. */
    @Parameter(property = "token")
    private String token;

    /** {@code apple}, {@code google}, or {@code both} (default). */
    @Parameter(property = "store", defaultValue = "both")
    private String store;

    /** Bundle/package id; defaults to {@code codename1.packageName}. */
    @Parameter(property = "package")
    private String packageName;

    /** Metadata folder; defaults to {@code <cn1-project>/cn1-metadata}. */
    @Parameter(property = "metadataDir")
    private File metadataDir;

    @Override
    protected void executeImpl() throws MojoExecutionException, MojoFailureException {
        if (!isCN1ProjectDir()) {
            getLog().warn("Not a Codename One project directory; skipping metadata-push.");
            return;
        }
        String pkg = packageName != null && !packageName.trim().isEmpty() ? packageName
                : properties != null ? properties.getProperty("codename1.packageName") : null;
        File dir = metadataDir != null ? metadataDir : new File(getCN1ProjectDir(), "cn1-metadata");
        StoreMetadata metadata = new StoreMetadata(MavenLog.of(getLog()));
        try {
            StoreMetadata.validate(pkg, store, dir);
            metadata.push(baseUrl, metadata.resolveToken(token, baseUrl), pkg, store, dir);
        } catch (BuildException e) {
            throw new MojoFailureException(e.getMessage(), e);
        }
    }
}
