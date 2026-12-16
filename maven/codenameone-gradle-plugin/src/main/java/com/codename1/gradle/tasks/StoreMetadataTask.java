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
package com.codename1.gradle.tasks;

import com.codename1.builders.BuildException;
import com.codename1.gradle.GradleLog;
import com.codename1.maven.StoreMetadata;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import java.io.File;

/// Store listing metadata as code: `gradle cn1MetadataInit` scaffolds the
/// `cn1-metadata` folder and `gradle cn1MetadataPush` sends it to the build cloud,
/// which applies it when the next build is submitted. The same [StoreMetadata] as
/// the Maven `metadata-init` and `metadata-push` goals, with the same options as
/// Gradle properties: `-Pstore=apple|google|both`, `-Plocale=fr-FR`,
/// `-PmetadataDir=...`, and for a push `-Ptoken=...`, `-Ppackage=...`,
/// `-PbaseUrl=...`.
@DisableCachingByDefault(because = "Writes the project's metadata folder or talks to the build cloud")
public abstract class StoreMetadataTask extends DefaultTask {

    /// True for the push task, false for the scaffold.
    @Input
    public abstract Property<Boolean> getPush();

    /// `apple`, `google` or `both`.
    @Input
    @Optional
    public abstract Property<String> getStore();

    /// The locale folder the scaffold creates.
    @Input
    @Optional
    public abstract Property<String> getLocale();

    /// The metadata folder.
    @Internal
    public abstract Property<File> getMetadataDir();

    /// The bundle or package id.
    @Input
    @Optional
    public abstract Property<String> getPackageName();

    /// A Codename One bearer token; the cached sign-in otherwise.
    @Internal
    public abstract Property<String> getToken();

    /// The build cloud.
    @Input
    @Optional
    public abstract Property<String> getBaseUrl();

    @TaskAction
    public void run() {
        StoreMetadata metadata = new StoreMetadata(new GradleLog(getLogger()));
        File dir = getMetadataDir().get();
        String store = getStore().getOrElse("both");
        try {
            if (!getPush().get()) {
                metadata.scaffold(dir, store, getLocale().getOrElse("en-US"));
                return;
            }
            String pkg = getPackageName().getOrNull();
            String base = getBaseUrl().getOrElse(StoreMetadata.DEFAULT_BASE_URL);
            StoreMetadata.validate(pkg, store, dir);
            metadata.push(base, metadata.resolveToken(getToken().getOrNull(), base), pkg, store, dir);
        } catch (BuildException e) {
            throw new GradleException(e.getMessage(), e);
        }
    }
}
