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
import com.codename1.maven.InstallLinkPublisher;
import com.codename1.maven.LaunchpadPublisher;
import com.codename1.maven.StoreMetadata;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Map;
import java.util.Properties;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

/// `gradle cn1InstallLink` updates the app's install link, `https://cn1.co/<slug>`,
/// from the project's `install.*` build hints, prints it and saves its QR code. The
/// same [InstallLinkPublisher] as the Maven `install-link` goal, with the same
/// options as Gradle properties: `-Ptoken=...`, `-PbaseUrl=...`, `-PqrFile=...`.
@DisableCachingByDefault(because = "Talks to the build cloud")
public abstract class InstallLinkTask extends DefaultTask {
    /// The project's `codenameone_settings.properties`.
    @Internal
    public abstract Property<File> getSettingsFile();

    /// The `codename1.*` overrides of this build, as in [Cn1Task#getUserProperties()].
    @Internal
    public abstract MapProperty<String, String> getUserProperties();

    /// Where the QR code is saved, as SVG.
    @Internal
    public abstract Property<File> getQrFile();

    /// A Codename One bearer token; the cached sign-in otherwise.
    @Internal
    public abstract Property<String> getToken();

    /// The build cloud.
    @Input
    @Optional
    public abstract Property<String> getBaseUrl();

    @TaskAction
    public void run() {
        Properties settings = new Properties();
        try (InputStream in = Files.newInputStream(getSettingsFile().get().toPath())) {
            settings.load(in);
        } catch (IOException e) {
            throw new GradleException("Couldn't read " + getSettingsFile().get() + ": " + e.getMessage(), e);
        }
        for (Map.Entry<String, String> e : getUserProperties().get().entrySet()) {
            settings.setProperty(e.getKey(), e.getValue());
        }
        if (!InstallLinkPublisher.isConfigured(settings)) {
            throw new GradleException(InstallLinkPublisher.NOT_CONFIGURED);
        }
        GradleLog log = new GradleLog(getLogger());
        try {
            String base = LaunchpadPublisher.baseUrl(getBaseUrl().getOrElse(StoreMetadata.DEFAULT_BASE_URL));
            String jwt = new StoreMetadata(log).resolveToken(getToken().getOrNull(), base);
            new InstallLinkPublisher(log).publish(base, jwt, settings, getQrFile().get());
        } catch (BuildException e) {
            throw new GradleException(e.getMessage(), e);
        }
    }
}
