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
 * Scaffolds the {@code cn1-metadata} folder consumed by {@code cn1:metadata-push}:
 * an empty template of per-locale store-listing field files plus screenshot
 * folders, ready to fill in and commit. Idempotent -- it only creates what's
 * missing, so re-running never overwrites your text.
 *
 * <pre>
 *   mvn cn1:metadata-init                       # apple + google, en-US
 *   mvn cn1:metadata-init -Dstore=apple -Dlocale=fr-FR
 * </pre>
 *
 * Empty field files are ignored by {@code metadata-push} (an unset field leaves
 * the store's value unchanged). The Gradle twin is {@code cn1MetadataInit}; both
 * run {@link StoreMetadata#scaffold}.
 */
@Mojo(name = "metadata-init", requiresProject = true)
public class MetadataInitMojo extends AbstractCN1Mojo {

    @Parameter(property = "store", defaultValue = "both")
    private String store;

    @Parameter(property = "locale", defaultValue = "en-US")
    private String locale;

    @Parameter(property = "metadataDir")
    private File metadataDir;

    @Override
    protected void executeImpl() throws MojoExecutionException, MojoFailureException {
        if (!isCN1ProjectDir()) {
            getLog().warn("Not a Codename One project directory; skipping metadata-init.");
            return;
        }
        File dir = metadataDir != null ? metadataDir : new File(getCN1ProjectDir(), "cn1-metadata");
        try {
            new StoreMetadata(MavenLog.of(getLog())).scaffold(dir, store, locale);
        } catch (BuildException e) {
            throw new MojoFailureException(e.getMessage(), e);
        }
    }
}
