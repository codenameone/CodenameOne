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
    public void openCertificateWizard(ProjectBinding binding, Failed failed) throws Exception {
        if (binding == null) {
            throw new IOException("Open a Codename One project in Settings first; the Certificate "
                    + "Wizard works on a project.");
        }
        List<String> command;
        File directory;
        if (binding.isGradle()) {
            directory = new File(binding.rootDir());
            command = gradleCommand(directory, new File(binding.projectDir()));
        } else if (binding.isMaven()) {
            directory = new File(binding.projectDir());
            command = maven.goalCommand(binding, MAVEN_GOAL);
        } else {
            throw new IOException("The Certificate Wizard is opened through Maven or Gradle, "
                    + "and this project uses neither.");
        }
        start(command, directory, failed);
    }

    static List<String> gradleCommand(File root, File project) throws IOException {
        boolean windows = System.getProperty("os.name", "").startsWith("Windows");
        File wrapper = new File(root, windows ? "gradlew.bat" : "gradlew");
        if (!wrapper.isFile()) {
            throw new IOException("Cannot find the Gradle wrapper in " + root
                    + ". Run gradle " + GRADLE_TASK + " from that directory.");
        }
        List<String> command = new ArrayList<String>();
        if (windows) {
            // By name, not by path: the process starts in the project root, and a path with
            // an ampersand or a parenthesis in it is not one argument to cmd.
            command.addAll(Arrays.asList("cmd", "/c", wrapper.getName()));
        } else {
            command.addAll(Arrays.asList("sh", wrapper.getPath()));
        }
        // A build can hold more than one Codename One application, and a bare task name
        // selects the task in every project that has it: each would open a wizard. -p names
        // the project by directory, so it holds whatever the build calls that project.
        String inRoot = relative(root, project);
        if (inRoot.length() > 0) {
            command.add("-p");
            command.add(inRoot);
        }
        command.add(GRADLE_TASK);
        return command;
    }

    /// `project` as a path inside `root`, or empty when it is the root or not under it.
    private static String relative(File root, File project) throws IOException {
        if (project == null) {
            return "";
        }
        String r = root.getCanonicalPath();
        String p = project.getCanonicalPath();
        if (p.length() <= r.length() || !p.startsWith(r) || p.charAt(r.length()) != File.separatorChar) {
            return "";
        }
        return p.substring(r.length() + 1);
    }

    /// The wizard outlives this call and usually this window, so the caller does not wait for
    /// it. Its output goes where Settings' own does (settings.log). A daemon thread does wait,
    /// only to report a build tool that ended in failure: without it a goal the project's
    /// plugin does not have looked exactly like a wizard that was slow to open.
    void start(List<String> command, File directory, Failed failed) throws IOException {
        System.out.println("Opening the Certificate Wizard in " + directory);
        final Process process = new ProcessBuilder(command).directory(directory)
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.INHERIT).start();
        process.getOutputStream().close();
        Thread watcher = new Thread(() -> {
            try {
                int exit = process.waitFor();
                if (exit != 0 && failed != null) {
                    failed.failed(exitMessage(exit));
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }, "certificate-wizard-exit");
        watcher.setDaemon(true);
        watcher.start();
    }

    static String exitMessage(int exit) {
        return "The build tool that opens the Certificate Wizard ended with exit code " + exit
                + ". Its output is in the Settings log.";
    }
}
