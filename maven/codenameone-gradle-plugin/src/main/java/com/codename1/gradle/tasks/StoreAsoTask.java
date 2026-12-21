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
import com.codename1.maven.StoreAso;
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

/// App Store Optimization from Gradle: `gradle cn1AsoTrack -Pterms=a,b -Pcompetitors=id` starts
/// tracking keywords and competitors in the build cloud, and `gradle cn1AsoReport -Pdays=30` prints
/// the report and writes `build/cn1-aso/insights.json` for the agent skill's `tools/AsoAdvisor.java`.
/// The same [StoreAso] as the Maven `aso-track` and `aso-report` goals, with the same options as
/// Gradle properties (`-Pstore`, `-Pcountry`, `-Ppackage`, `-Ptoken`, `-PbaseUrl`).
@DisableCachingByDefault(because = "Talks to the build cloud")
public abstract class StoreAsoTask extends DefaultTask {

    /// True for the track task, false for the report.
    @Input
    public abstract Property<Boolean> getTrack();

    /// `apple` or `google`.
    @Input
    @Optional
    public abstract Property<String> getStore();

    /// Two letter store country.
    @Input
    @Optional
    public abstract Property<String> getCountry();

    /// Comma separated terms to track.
    @Input
    @Optional
    public abstract Property<String> getTerms();

    /// Comma separated competitors: App Store ids or Play package names.
    @Input
    @Optional
    public abstract Property<String> getCompetitors();

    /// Days to report on.
    @Input
    @Optional
    public abstract Property<String> getDays();

    /// Where the report writes the raw insights.
    @Internal
    public abstract Property<File> getOutputFile();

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
        GradleLog log = new GradleLog(getLogger());
        StoreAso aso = new StoreAso(log);
        String pkg = getPackageName().getOrNull();
        String base = getBaseUrl().getOrElse(StoreMetadata.DEFAULT_BASE_URL);
        try {
            StoreAso.checkBaseUrl(base);
            if (getTrack().get()) {
                String store = getStore().getOrElse("apple");
                StoreAso.store(store);
                String jwt = new StoreMetadata(log).resolveToken(getToken().getOrNull(), base);
                aso.track(base, jwt, pkg, store, getCountry().getOrElse("us"),
                        StoreAso.list(getTerms().getOrNull()), StoreAso.list(getCompetitors().getOrNull()));
                return;
            }
            int days;
            try {
                days = Integer.parseInt(getDays().getOrElse("0").trim());
            } catch (NumberFormatException e) {
                throw new BuildException("-Pdays must be a number", e);
            }
            String jwt = new StoreMetadata(log).resolveToken(getToken().getOrNull(), base);
            aso.report(base, jwt, pkg, days, getOutputFile().getOrNull());
        } catch (BuildException e) {
            throw new GradleException(e.getMessage(), e);
        }
    }
}
