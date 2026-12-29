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
package com.codename1.tools.advisor;

import com.codename1.build.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

/// What the advisor was asked to look at, from its command line.
final class Options {
    private Project project;
    private boolean network;
    private String format = "text";
    private File out;
    private Outcome failOn = Outcome.BLOCKER;
    private final List<File> compiledWith = new ArrayList<File>();
    private final List<String> urls = new ArrayList<String>();

    private Options() {
    }

    static Options parse(String... args) {
        Options o = new Options();
        File dir = new File(".");
        List<File> classes = new ArrayList<File>();
        Properties overrides = new Properties();
        File metadata = null;
        File accepted = null;
        File policy = null;
        File capabilities = null;
        File manifest = null;
        List<File> libraries = new ArrayList<File>();
        List<File> sources = new ArrayList<File>();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if ("--network".equals(a)) {
                o.network = true;
                continue;
            }
            if (i + 1 == args.length) {
                throw new IllegalArgumentException(a.startsWith("--") ? a + " needs a value" : "Unknown argument " + a);
            }
            String v = args[++i];
            if ("--project".equals(a)) {
                dir = new File(v);
            } else if ("--classes".equals(a)) {
                for (String s : v.split(File.pathSeparator)) {
                    if (!s.isEmpty()) {
                        classes.add(new File(s));
                    }
                }
            } else if ("--set".equals(a)) {
                int eq = v.indexOf('=');
                if (eq < 1) {
                    throw new IllegalArgumentException("--set takes a setting and its value");
                }
                overrides.setProperty(v.substring(0, eq), v.substring(eq + 1));
            } else if ("--libraries".equals(a)) {
                for (String s : v.split(File.pathSeparator)) {
                    if (!s.isEmpty()) {
                        library(new File(s), libraries);
                    }
                }
            } else if ("--compiled-with".equals(a)) {
                for (String s : v.split(File.pathSeparator)) {
                    if (!s.isEmpty()) {
                        o.compiledWith.add(new File(s));
                    }
                }
            } else if ("--sources".equals(a)) {
                for (String s : v.split(File.pathSeparator)) {
                    if (!s.isEmpty()) {
                        sources.add(new File(s));
                    }
                }
            } else if ("--metadata".equals(a)) {
                metadata = new File(v);
            } else if ("--accepted".equals(a)) {
                accepted = new File(v);
            } else if ("--policy".equals(a)) {
                policy = file(v);
            } else if ("--capabilities".equals(a)) {
                capabilities = file(v);
            } else if ("--manifest".equals(a)) {
                manifest = file(v);
            } else if ("--url".equals(a)) {
                o.urls.add(v);
            } else if ("--format".equals(a)) {
                if (!Arrays.asList("text", "json", "md").contains(v)) {
                    throw new IllegalArgumentException("--format takes text, json or md, not " + v);
                }
                o.format = v;
            } else if ("--out".equals(a)) {
                o.out = new File(v);
            } else if ("--fail-on".equals(a)) {
                o.failOn = limit(v);
            } else {
                throw new IllegalArgumentException("Unknown argument " + a);
            }
        }
        if (!o.urls.isEmpty() && !o.network) {
            throw new IllegalArgumentException("--url is only fetched with --network");
        }
        o.project = new Project(dir, classes, libraries, metadata);
        for (File f : sources) {
            o.project.addSources(f);
        }
        o.project.setAccepted(accepted);
        o.project.setPolicy(policy);
        o.project.setOverrides(overrides);
        o.project.setCapabilities(capabilities);
        o.project.setMergedManifest(manifest == null ? find(o.project) : manifest);
        return o;
    }

    /// A directory nothing was compiled into may not be there. A library that is missing would be
    /// left out of the review without a word.
    private static void library(File f, List<File> to) {
        if (f.exists()) {
            to.add(f);
        } else if (f.getName().matches(".*\\.(jar|aar|cn1lib|zip)")) {
            throw new IllegalArgumentException("There is no library " + f);
        }
    }

    private static File file(String path) {
        File f = new File(path);
        if (!f.isFile()) {
            throw new IllegalArgumentException("There is no file " + f);
        }
        return f;
    }

    private static Outcome limit(String v) {
        for (Outcome o : new Outcome[] {Outcome.BLOCKER, Outcome.WARNING, Outcome.NOTE}) {
            if (o.name().equalsIgnoreCase(v)) {
                return o;
            }
        }
        if ("never".equalsIgnoreCase(v)) {
            return null;
        }
        throw new IllegalArgumentException("--fail-on takes blocker, warning, note or never, not " + v);
    }

    /// The manifest Gradle merged in the last local build of the Android project, or null.
    /// A release one is preferred: a debug one has the permissions of debugging tools.
    private static File find(Project p) {
        List<File> found = new ArrayList<File>();
        for (File dir : new File[] {new File(p.root(), "android/target"), new File(p.root(), "build"),
            new File(p.module(), "build")}) {
            collect(dir, false, 0, found);
        }
        File best = null;
        for (File f : found) {
            boolean release = isRelease(f);
            boolean bestRelease = best != null && isRelease(best);
            if (best == null || release && !bestRelease
                    || release == bestRelease && f.lastModified() > best.lastModified()) {
                best = f;
            }
        }
        return best;
    }

    /// Gradle names the variant below its own directory. What is above may be called anything.
    private static boolean isRelease(File manifest) {
        String path = manifest.getPath();
        return path.substring(path.lastIndexOf("merged_manifest")).contains("elease");
    }

    private static void collect(File dir, boolean merged, int depth, List<File> found) {
        File[] children = depth > 16 ? null : dir.listFiles();
        if (children == null) {
            return;
        }
        Arrays.sort(children);
        for (File f : children) {
            if (f.isDirectory()) {
                collect(f, merged || f.getName().startsWith("merged_manifest"), depth + 1, found);
            } else if (merged && "AndroidManifest.xml".equals(f.getName())) {
                found.add(f);
            }
        }
    }

    Project project() {
        return project;
    }

    /// The whole class path of the project's compiler, for the window.
    List<File> compiledWith() {
        return compiledWith;
    }

    boolean network() {
        return network;
    }

    List<String> urls() {
        return urls;
    }

    String format() {
        return format;
    }

    File out() {
        return out;
    }

    /// The outcome that fails the run, or null when nothing does.
    Outcome failOn() {
        return failOn;
    }

    /// The builders explain themselves as they decide. The report says the same in its rows.
    static Log quiet() {
        return new Log() {
            @Override
            public boolean isDebugEnabled() {
                return false;
            }

            @Override
            public void debug(CharSequence content) {
                // Said by the report.
            }

            @Override
            public void debug(CharSequence content, Throwable error) {
                // Said by the report.
            }

            @Override
            public void debug(Throwable error) {
                // Said by the report.
            }

            @Override
            public boolean isInfoEnabled() {
                return false;
            }

            @Override
            public void info(CharSequence content) {
                // Said by the report.
            }

            @Override
            public void info(CharSequence content, Throwable error) {
                // Said by the report.
            }

            @Override
            public void info(Throwable error) {
                // Said by the report.
            }

            @Override
            public boolean isWarnEnabled() {
                return false;
            }

            @Override
            public void warn(CharSequence content) {
                // Said by the report.
            }

            @Override
            public void warn(CharSequence content, Throwable error) {
                // Said by the report.
            }

            @Override
            public void warn(Throwable error) {
                // Said by the report.
            }

            @Override
            public boolean isErrorEnabled() {
                return false;
            }

            @Override
            public void error(CharSequence content) {
                // Said by the report.
            }

            @Override
            public void error(CharSequence content, Throwable error) {
                // Said by the report.
            }

            @Override
            public void error(Throwable error) {
                // Said by the report.
            }
        };
    }
}
