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
package com.codename1.gradle.tasks;

import com.codename1.builders.BuildException;
import com.codename1.gradle.GradleLog;
import com.codename1.maven.LaunchpadPublisher;
import com.codename1.maven.StoreMetadata;
import java.io.File;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

/// `gradle cn1LaunchpadPublish` sends `launchpad/site.json` to the build cloud
/// as a launch site; the first run writes a starter file. The same
/// [LaunchpadPublisher] as the Maven `launchpad-publish` goal, with the same
/// options as Gradle properties: `-Plive=true`, `-Ptoken=...`, `-PbaseUrl=...`,
/// `-PsiteFile=...`.
@DisableCachingByDefault(because = "Talks to the build cloud")
public abstract class LaunchpadPublishTask extends DefaultTask {
    /// The site file.
    @Internal
    public abstract Property<File> getSiteFile();

    /// The app's display name, for the starter file.
    @Input
    @Optional
    public abstract Property<String> getTitle();

    /// The app's package, so the waitlist shows in its analytics.
    @Input
    @Optional
    public abstract Property<String> getPackageName();

    /// Publish, not just preview.
    @Input
    @Optional
    public abstract Property<Boolean> getLive();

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
        LaunchpadPublisher launchpad = new LaunchpadPublisher(log);
        File file = getSiteFile().get();
        String title = getTitle().getOrElse("My app");
        try {
            if (launchpad.scaffold(file, LaunchpadPublisher.slugOf(title), title)) {
                return;
            }
            LaunchpadPublisher.read(file);
            String base = LaunchpadPublisher.baseUrl(getBaseUrl().getOrElse(StoreMetadata.DEFAULT_BASE_URL));
            launchpad.publish(base, new StoreMetadata(log).resolveToken(getToken().getOrNull(), base), file,
                    getPackageName().getOrNull(), getLive().getOrElse(false));
        } catch (BuildException e) {
            throw new GradleException(e.getMessage(), e);
        }
    }
}
