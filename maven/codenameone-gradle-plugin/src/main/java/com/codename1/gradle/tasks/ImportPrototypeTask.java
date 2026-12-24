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
import com.codename1.maven.LaunchpadPrototype;
import java.io.File;
import java.util.List;
import javax.inject.Inject;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.TaskAction;
import org.gradle.process.ExecOperations;

/// The first step of `cn1LaunchpadPrototype`: turns the design into the prototype's source and
/// pictures with the Design Import tool, or, with no design, checks that the source is there.
public abstract class ImportPrototypeTask extends Cn1Task {
    /// The tool and its runtime dependencies; not an input, so a prototype built from its source
    /// alone never downloads it.
    @Internal
    public abstract ConfigurableFileCollection getToolClasspath();

    /// The design file or Figma link.
    @Input
    @Optional
    public abstract Property<String> getDesign();

    /// The prototype's name.
    @Input
    public abstract Property<String> getPrototype();

    /// The file of extra taps.
    @Internal
    public abstract Property<File> getLinks();

    @Inject
    protected abstract ExecOperations getExecOperations();

    @TaskAction
    public void importPrototype() {
        final File dir = getProjectDirectory().get().getAsFile();
        String pkg = effectiveSettings().getProperty("codename1.packageName");
        String name = getPrototype().get();
        if (getDesign().isPresent() && !getDesign().get().trim().isEmpty()) {
            final List<String> args = LaunchpadPrototype.toolArguments(dir, name,
                    ImportDesignTask.designFile(dir, getDesign().get()), pkg, getLinks().getOrNull());
            int status = getExecOperations().javaexec(spec -> {
                spec.classpath(getToolClasspath());
                spec.getMainClass().set("com.codename1.designimport.DesignImportCli");
                spec.jvmArgs("-Djava.awt.headless=true");
                spec.args(args);
                spec.setWorkingDir(dir);
                spec.setIgnoreExitValue(true);
            }).getExitValue();
            if (status != 0) {
                throw new GradleException("The design was not imported (exit status " + status + "); see above.");
            }
        }
        try {
            LaunchpadPrototype.requireApp(dir, name, pkg);
        } catch (BuildException e) {
            throw new GradleException(e.getMessage(), e);
        }
    }
}
