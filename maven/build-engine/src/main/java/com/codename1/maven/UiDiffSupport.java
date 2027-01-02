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
package com.codename1.maven;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/// What `mvn cn1:ui-diff` and `./gradlew cn1UiDiff` share: the engine they run and its
/// command line.
///
/// The engine (`codenameone-ui-model`) is resolved when one of them runs and never declared
/// as a plugin dependency, for the reason [DbStudioSupport] gives.
public final class UiDiffSupport {
    /// `com.codenameone:<this>`, at the plugin's own version.
    public static final String ENGINE_ARTIFACT = "codenameone-ui-model";

    /// Options a build passes on as they are: `cn1.uidiff.<name>` is `--<name>`.
    public static final List<String> OPTIONS = java.util.Collections.unmodifiableList(java.util.Arrays.asList(
            "module", "base", "expect", "review", "flows", "forms", "sizes", "modes", "transitions",
            "before", "after"));
    /// The options that name a file, which a build resolves against the project.
    private static final List<String> FILES = java.util.Arrays.asList("review", "flows", "before", "after");

    private static final String ENGINE_MAIN = "com.codename1.tools.uimodel.UiModelCLI";

    /// Receives the engine's output a line at a time.
    public interface LineSink {
        void line(String line);
    }

    private UiDiffSupport() {
    }

    /// The engine's command line. With `before` and `after` it compares two captures that
    /// exist, as the simulator's marks do; otherwise it builds and captures the project. With one
    /// of the two the engine says what is missing.
    ///
    /// @param options values of `OPTIONS`, null or absent for the default
    /// @param build   more options of the engine's `run`: how to build the project
    public static List<String> command(List<File> engine, File root, Map<String, String> options, List<String> build) {
        boolean marks = isOfCaptures(options.get("before"), options.get("after"));
        List<String> cmd = new ArrayList<String>();
        cmd.add(new File(System.getProperty("java.home"), "bin" + File.separator + "java").getPath());
        // Images are compared and written, never shown; the captures are processes of their own.
        cmd.add("-Djava.awt.headless=true");
        cmd.add("-cp");
        StringBuilder cp = new StringBuilder();
        for (File f : engine) {
            cp.append(cp.length() == 0 ? "" : File.pathSeparator).append(f.getAbsolutePath());
        }
        cmd.add(cp.toString());
        cmd.add(ENGINE_MAIN);
        cmd.add(marks ? "compare" : "run");
        cmd.add("--root");
        cmd.add(root.getAbsolutePath());
        for (String name : OPTIONS) {
            String value = options.get(name);
            // The module says where the verdicts are.
            boolean forCaptures = !"expect".equals(name) && !"review".equals(name) && !"before".equals(name)
                    && !"after".equals(name) && !"module".equals(name);
            if (!isSet(value) || marks && forCaptures || !marks && ("before".equals(name) || "after".equals(name))) {
                continue;
            }
            cmd.add("--" + name);
            cmd.add(FILES.contains(name) && !new File(value.trim()).isAbsolute()
                    ? new File(root, value.trim()).getPath() : value.trim());
        }
        if (!marks) {
            cmd.addAll(build);
        }
        return cmd;
    }

    /// Whether the options `before` and `after` ask for a comparison of captures that exist, for which nothing
    /// is built.
    public static boolean isOfCaptures(String before, String after) {
        return isSet(before) || isSet(after);
    }

    private static boolean isSet(String s) {
        return s != null && s.trim().length() > 0;
    }

    /// Runs the engine and hands on every line it prints, progress and errors included: a
    /// Gradle daemon has no standard error anybody sees, so a line sent there, such as the
    /// one naming a screen `expect` did not, would be lost.
    ///
    /// The engine and everything it started end with the build that waits for it, cancelled or
    /// killed: its standard input is held open for as long as this runs, and it stops at the end
    /// of that.
    ///
    /// @return its exit status: 1 for a screen `expect` did not name, 2 for bad options and
    ///         3 when it could not do its work
    public static int run(List<String> command, LineSink out) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(command).redirectErrorStream(true);
        pb.environment().put("CN1_UI_DIFF_PARENT", "1");
        return drain(pb, null, out);
    }

    /// Starts a tool and hands on what it prints until it ends.
    ///
    /// @param input what it reads from its standard input, or null for one that stays open for as
    ///        long as this runs, for a tool that ends with it. One that got its input is stopped
    ///        when the wait is interrupted.
    static int drain(ProcessBuilder pb, String input, LineSink out) throws IOException, InterruptedException {
        final Process p = pb.start();
        // A read from a pipe cannot be interrupted, and a cancelled build is an interrupt.
        final BlockingQueue<String[]> lines = new LinkedBlockingQueue<String[]>();
        Thread reader = new Thread("tool output") {
            @Override
            public void run() {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(),
                        StandardCharsets.UTF_8))) {
                    for (String line = r.readLine(); line != null; line = r.readLine()) {
                        lines.add(new String[]{line});
                    }
                } catch (IOException e) {
                    lines.add(new String[]{"the output ended early: " + e.getMessage()});
                } finally {
                    lines.add(new String[0]);
                }
            }
        };
        reader.setDaemon(true);
        reader.start();
        OutputStream held = p.getOutputStream();
        try {
            if (input != null) {
                try {
                    held.write(input.getBytes(StandardCharsets.UTF_8));
                    held.close();
                } catch (IOException e) {
                    // It ended without reading: what it printed says why.
                    out.line("the tool did not read its arguments: " + e.getMessage());
                }
            }
            for (String[] line = lines.take(); line.length > 0; line = lines.take()) {
                out.line(line[0]);
            }
            return p.waitFor();
        } finally {
            close(held);
            if (input != null) {
                p.destroy();
            }
        }
    }

    /// Closes the input of a tool. On Java 8 that writes what is left in the buffer, and fails once
    /// more for a tool that has ended: what it printed and its status are the answer all the same.
    private static boolean close(OutputStream held) {
        try {
            held.close();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /// Why a build that ran the engine fails, or null when it does not. Differences alone
    /// never fail one: only a screen that `expect` does not name does.
    public static String failure(int status, String task) {
        switch (status) {
            case 0:
                return null;
            case 1:
                return task + ": screens changed, or could not be compared, that `expect` does not name (see above)";
            case 2:
                return task + ": the engine refused its options (see above)";
            default:
                return task + ": the screens could not be captured or compared (see above); this says nothing about them";
        }
    }
}
