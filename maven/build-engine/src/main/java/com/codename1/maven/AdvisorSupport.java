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

import com.codename1.build.BuildExecutionException;
import com.codename1.build.BuildFailureException;
import com.codename1.build.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/// What `cn1:advisor` and the Gradle plugin's `advisor` task share: the arguments of the App
/// Advisor's command line, the binding of its window and what an exit status means.
public final class AdvisorSupport {
    /// `com.codenameone:<this>`, at the plugin's own version.
    public static final String ENGINE_ARTIFACT = "codenameone-app-advisor";
    public static final String ENGINE_MAIN = "com.codename1.tools.advisor.AdvisorCLI";

    /// The options both build tools take as `advisor.<name>`, with the argument each becomes.
    private static final String[][] OPTIONS = {
        {"metadata", "--metadata"}, {"accepted", "--accepted"}, {"policy", "--policy"},
        {"capabilities", "--capabilities"}, {"manifest", "--manifest"},
    };

    /// Every `advisor.*` property, for a build tool that has to list them.
    public static final List<String> NAMES = Collections.unmodifiableList(Arrays.asList("metadata", "accepted",
            "policy", "capabilities", "manifest", "network", "urls", "report", "out", "failOn"));

    private AdvisorSupport() {
    }

    /// Whether a build puts this dependency into the application, so that what it does counts.
    /// The framework is there for every application, and the builders tell its use from calls to it.
    public static boolean isMerged(String group, String artifact) {
        return !("com.codenameone".equals(group)
                && (artifact.startsWith("codenameone-") || "java-runtime".equals(artifact)));
    }

    /// The arguments that name the project, for the command line and the window alike.
    ///
    /// @param project the project's directory, or its `common` module
    /// @param options the values of [#NAMES] that were given
    /// @param base what a relative path in an option starts from
    public static List<String> project(File project, File classes, List<File> libraries, Map<String, String> options,
                                       File base) {
        List<String> args = new ArrayList<String>();
        args.add("--project");
        args.add(project.getAbsolutePath());
        args.add("--classes");
        args.add(classes.getAbsolutePath());
        StringBuilder path = new StringBuilder();
        for (File f : libraries) {
            path.append(path.length() == 0 ? "" : File.pathSeparator).append(f.getAbsolutePath());
        }
        if (path.length() > 0) {
            args.add("--libraries");
            args.add(path.toString());
        }
        for (String[] o : OPTIONS) {
            String v = value(options, o[0]);
            if (v != null) {
                args.add(o[1]);
                args.add(resolve(base, v).getAbsolutePath());
            }
        }
        if ("true".equalsIgnoreCase(value(options, "network"))) {
            args.add("--network");
        }
        String urls = value(options, "urls");
        if (urls != null) {
            for (String u : urls.split(",")) {
                if (!u.trim().isEmpty()) {
                    args.add("--url");
                    args.add(u.trim());
                }
            }
        }
        return args;
    }

    /// The arguments a run without the window has beside [#project].
    ///
    /// @param target the build's output directory, where a JSON or Markdown report goes unless
    ///        `advisor.out` names a file
    public static List<String> report(Map<String, String> options, File base, File target)
            throws BuildExecutionException {
        List<String> args = new ArrayList<String>();
        String format = value(options, "report") == null ? "text" : value(options, "report");
        String out = value(options, "out");
        args.add("--format");
        args.add(format);
        if (out != null || !"text".equals(format)) {
            args.add("--out");
            args.add((out == null ? new File(target, "app-advisor." + format) : resolve(base, out)).getAbsolutePath());
        }
        String failOn = value(options, "failOn");
        if (failOn != null) {
            args.add("--fail-on");
            args.add(failOn);
        }
        return args;
    }

    /// The window's binding: its arguments, one a line.
    public static String binding(List<String> args) {
        StringBuilder sb = new StringBuilder("# Codename One App Advisor binding\n");
        for (String a : args) {
            sb.append("arg=").append(a).append('\n');
        }
        return sb.toString();
    }

    /// Runs the review in a JVM of its own and passes its report to `log`.
    public static void run(List<File> classpath, List<String> args, File dir, Log log)
            throws BuildExecutionException, BuildFailureException {
        List<String> command = new ArrayList<String>();
        command.add(new File(System.getProperty("java.home"), "bin" + File.separator + "java").getAbsolutePath());
        command.add("-Djava.awt.headless=true");
        command.add("-Dfile.encoding=UTF-8");
        command.add("-cp");
        StringBuilder cp = new StringBuilder();
        for (File f : classpath) {
            cp.append(cp.length() == 0 ? "" : File.pathSeparator).append(f.getAbsolutePath());
        }
        command.add(cp.toString());
        command.add(ENGINE_MAIN);
        command.addAll(args);
        int status;
        try {
            Process p = new ProcessBuilder(command).directory(dir).redirectErrorStream(true).start();
            p.getOutputStream().close();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
            try {
                String line = r.readLine();
                while (line != null) {
                    log.info(line);
                    line = r.readLine();
                }
            } finally {
                r.close();
            }
            status = p.waitFor();
        } catch (IOException e) {
            throw new BuildExecutionException("Could not start the App Advisor", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BuildExecutionException("Interrupted", e);
        }
        if (status == 1) {
            throw new BuildFailureException("The App Advisor has open findings (see above). Fix them, or accept one that "
                    + "does not apply in store-audit-accepted.txt with the reason. advisor.failOn=never only reports.");
        }
        if (status != 0) {
            throw new BuildExecutionException(status == 2 ? "The App Advisor refused its arguments (see above)"
                    : "The App Advisor failed (see above); this is not a finding");
        }
    }

    private static String value(Map<String, String> options, String name) {
        String v = options.get(name);
        return v == null || v.trim().isEmpty() ? null : v.trim();
    }

    private static File resolve(File base, String path) {
        File f = new File(path);
        return f.isAbsolute() ? f : new File(base, path);
    }
}
