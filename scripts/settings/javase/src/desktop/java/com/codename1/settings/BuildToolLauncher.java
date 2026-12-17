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
package com.codename1.settings;

import com.codename1.settings.extensions.ToolLauncher;
import com.codename1.settings.project.ProjectBinding;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/// Opens the Certificate Wizard the way a developer would from a terminal: the project's own
/// build tool runs the goal, so the wizard is resolved at the project's plugin version and
/// is handed the same project description Settings was.
public class BuildToolLauncher implements ToolLauncher {
    static final String MAVEN_GOAL = "cn1:certificatewizard";
    static final String GRADLE_TASK = "certificateWizard";

    private final MavenLibraryInstaller maven;

    public BuildToolLauncher(MavenLibraryInstaller maven) {
        this.maven = maven;
    }

    @Override
    public void openCertificateWizard(ProjectBinding binding) throws Exception {
        List<String> command;
        File directory;
        if (binding.isGradle()) {
            directory = new File(binding.rootDir());
            command = gradleCommand(directory);
        } else if (binding.isMaven()) {
            directory = new File(binding.projectDir());
            command = maven.goalCommand(binding, MAVEN_GOAL);
        } else {
            throw new IOException("The Certificate Wizard is opened through Maven or Gradle, "
                    + "and this project uses neither.");
        }
        start(command, directory);
    }

    static List<String> gradleCommand(File root) throws IOException {
        boolean windows = System.getProperty("os.name", "").startsWith("Windows");
        File wrapper = new File(root, windows ? "gradlew.bat" : "gradlew");
        if (!wrapper.isFile()) {
            throw new IOException("Cannot find the Gradle wrapper in " + root
                    + ". Run gradle " + GRADLE_TASK + " from that directory.");
        }
        List<String> command = new ArrayList<String>();
        if (windows) {
            command.addAll(Arrays.asList("cmd", "/c", wrapper.getPath()));
        } else {
            command.addAll(Arrays.asList("sh", wrapper.getPath()));
        }
        command.add(GRADLE_TASK);
        return command;
    }

    /// The wizard outlives this call and usually this window, so nothing waits for it. Its
    /// output goes where Settings' own does (settings.log).
    void start(List<String> command, File directory) throws IOException {
        System.out.println("Opening the Certificate Wizard in " + directory);
        Process process = new ProcessBuilder(command).directory(directory)
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.INHERIT).start();
        process.getOutputStream().close();
    }
}
