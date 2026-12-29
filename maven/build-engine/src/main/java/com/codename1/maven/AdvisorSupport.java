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

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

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
    /// The framework is there for every application, and the builders tell its use from calls to it. The
    /// runtime of a Python application is not: only one with Python sources has it, and it ships whole.
    public static boolean isMerged(String group, String artifact) {
        return !("com.codenameone".equals(group)
                && !PythonProjectBuilder.RUNTIME_ARTIFACT.equals(artifact)
                && (artifact.startsWith("codenameone-") || "java-runtime".equals(artifact)));
    }

    /// The value of a yes or no option, as a build got it. One given without a value means yes.
    public static boolean flag(String name, String value) throws BuildFailureException {
        if (value == null || "false".equalsIgnoreCase(value.trim())) {
            return false;
        }
        if (value.trim().isEmpty() || "true".equalsIgnoreCase(value.trim())) {
            return true;
        }
        throw new BuildFailureException("advisor." + name + " takes true or false, not " + value);
    }

    /// Whether a run prints the review: asked for, or because an option only that has was given.
    public static boolean isHeadless(String headless, Map<String, String> options) throws BuildFailureException {
        return flag("headless", headless) || value(options, "report") != null || value(options, "out") != null
                || value(options, "failOn") != null;
    }

    /// The arguments that name the project, for the command line and the window alike.
    ///
    /// @param project the project's directory, or its `common` module
    /// @param classes the directories classes are compiled to
    /// @param settings the `codename1.*` properties of the command line and the build script, which
    ///        a build puts over the settings file
    /// @param options the values of [#NAMES] that were given
    /// @param base what a relative path in an option starts from
    public static List<String> project(File project, Collection<File> classes, Collection<File> libraries,
                                       Map<String, String> settings, Map<String, String> options, File base)
            throws BuildFailureException {
        List<String> args = new ArrayList<String>();
        args.add("--project");
        args.add(project.getAbsolutePath());
        path(args, "--classes", classes);
        path(args, "--libraries", libraries);
        for (Map.Entry<String, String> e : new TreeMap<String, String>(settings).entrySet()) {
            if (e.getKey().startsWith("codename1.") && e.getValue() != null) {
                args.add("--set");
                args.add(e.getKey() + '=' + e.getValue());
            }
        }
        for (String[] o : OPTIONS) {
            String v = value(options, o[0]);
            if (v != null) {
                // Said here: the window starts beside the build, where nobody reads its errors.
                File f = resolve(base, v);
                if (!f.exists()) {
                    throw new BuildFailureException("advisor." + o[0] + ": there is no " + f);
                }
                args.add(o[1]);
                args.add(f.getAbsolutePath());
            }
        }
        boolean network = flag("network", options.get("network"));
        if (network) {
            args.add("--network");
        }
        String urls = value(options, "urls");
        if (urls != null) {
            if (!network) {
                throw new BuildFailureException("advisor.urls are only fetched with advisor.network=true");
            }
            // A comma can be part of an address, so it separates only before the next one.
            for (String u : urls.split(",\\s*(?=[A-Za-z][A-Za-z0-9+.-]*:/)|\\s+")) {
                if (!u.isEmpty()) {
                    args.add("--url");
                    args.add(u);
                }
            }
        }
        return args;
    }

    /// Adds the build's source directories that are not under `src/main`, without what it generates.
    ///
    /// @param module the directory of the module with the application's code
    /// @param target the build's output directory
    public static void sources(List<String> args, File module, Collection<String> roots, File target) {
        List<File> more = new ArrayList<File>();
        for (String root : roots) {
            File f = new File(root).getAbsoluteFile();
            if (f.isDirectory() && !isUnder(f, new File(module, "src/main")) && !isUnder(f, target)) {
                more.add(f);
            }
        }
        path(args, "--sources", more);
    }

    private static boolean isUnder(File f, File dir) {
        return f.toPath().normalize().startsWith(dir.getAbsoluteFile().toPath().normalize());
    }

    private static void path(List<String> args, String name, Collection<File> files) {
        StringBuilder path = new StringBuilder();
        for (File f : files) {
            path.append(path.length() == 0 ? "" : File.pathSeparator).append(f.getAbsolutePath());
        }
        if (path.length() > 0) {
            args.add(name);
            args.add(path.toString());
        }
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

    /// The arguments as the window's binding and the command line's standard input have them: one on
    /// a line, with the line breaks and backslashes in it escaped.
    public static String binding(List<String> args) {
        StringBuilder sb = new StringBuilder("# Codename One App Advisor binding\n");
        for (String a : args) {
            sb.append("arg=").append(a.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r")).append('\n');
        }
        return sb.toString();
    }

    /// Adds what the sources are compiled against, so the window can compile a change made in it.
    public static void compiledWith(List<String> args, Collection<File> classpath) {
        path(args, "--compiled-with", classpath);
    }

    /// Runs the review in a JVM of its own and passes its report to `log`.
    public static void run(List<File> classpath, List<String> args, File dir, final Log log)
            throws BuildExecutionException, BuildFailureException {
        List<String> command = new ArrayList<String>();
        command.add(new File(System.getProperty("java.home"), "bin" + File.separator + "java").getAbsolutePath());
        command.add("-Djava.awt.headless=true");
        command.add("-Dfile.encoding=UTF-8");
        path(command, "-cp", classpath);
        command.add(ENGINE_MAIN);
        command.add("-");
        final List<String> lines = new ArrayList<String>();
        int status;
        try {
            status = UiDiffSupport.drain(new ProcessBuilder(command).directory(dir).redirectErrorStream(true),
                    binding(args), new UiDiffSupport.LineSink() {
                        @Override
                        public void line(String line) {
                            lines.add(line);
                            log.info(line);
                        }
                    });
        } catch (IOException e) {
            throw new BuildExecutionException("Could not start the App Advisor", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BuildExecutionException("Interrupted", e);
        }
        if (status != 0 && !log.isInfoEnabled()) {
            // A quiet build fails with "see above", so there has to be something above.
            for (String line : lines) {
                log.error(line);
            }
        }
        if (status == 1) {
            throw new BuildFailureException("The App Advisor has open findings (see above). Fix them, or dismiss one that "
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
