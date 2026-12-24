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
import com.codename1.maven.LaunchpadPrototype;
import java.io.File;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

/// `gradle cn1LaunchpadPrototype -Pcn1.design=designs/orbit.sketch [-Pcn1.prototype=orbit]
/// [-Pcn1.design.links=designs/orbit-links.json]`: a design as a playable prototype for a
/// launch page, in `launchpad/prototypes/<name>`. The twin of the Maven goal
/// `cn1:launchpad-prototype`; see [LaunchpadPrototype]. This task is the last step: the import
/// ([ImportPrototypeTask]) and the browser build run before it, and it keeps what they made.
@DisableCachingByDefault(because = "Copies a file")
public abstract class LaunchpadPrototypeTask extends DefaultTask {
    /// The Codename One project folder.
    @Internal
    public abstract Property<File> getProjectDirectory();

    /// The prototype's name.
    @Input
    public abstract Property<String> getPrototype();

    /// Whether the build compiles `src/main/css`.
    @Input
    public abstract Property<Boolean> getStyled();

    /// The archive the browser build writes.
    @Internal
    public abstract Property<File> getBundle();

    @TaskAction
    public void run() {
        LaunchpadPrototype prototypes = new LaunchpadPrototype(new GradleLog(getLogger()));
        File dir = getProjectDirectory().get();
        try {
            prototypes.keep(getBundle().get(), dir, getPrototype().get());
            prototypes.next(dir, getPrototype().get(), getStyled().get());
        } catch (BuildException e) {
            throw new GradleException(e.getMessage(), e);
        }
    }
}
