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

import com.codename1.build.BuildFailureException;
import com.codename1.build.Log;
import com.codename1.build.shared.BuildHints;
import com.codename1.maven.AnnotationBuildHints;
import com.codename1.maven.AppBuilder;
import com.codename1.maven.JavaVersionUtil;
import com.codename1.maven.LibraryHintMerger;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/// The build hints a build of the application reads, and where each comes from: the settings
/// file, the annotations on the main class, and the cn1libs, merged by the code the build uses.
final class Hints {
    private static final String ANNOTATIONS = "META-INF/codenameone/build-hints.properties";
    private static final String APPENDED = "codenameone_library_appended.properties";
    private static final String JAVA_VERSION = BuildHints.ARG_PREFIX + "java.version";
    private static final String REQUIRED = "codenameone_library_required.properties";
    private static final String ORIGIN = "cn1.buildHints.origin.";

    /// The kind of origin of a value given on the command line or in a Gradle build script.
    static final String OVERRIDE = "override";

    /// Where a value was set.
    static final class Origin {
        private final String kind;
        private final String where;

        Origin(String kind, String where) {
            this.kind = kind;
            this.where = where;
        }

        String kind() {
            return kind;
        }

        String where() {
            return where;
        }
    }

    private final Map<String, String> values = new TreeMap<String, String>();
    private final Map<String, Origin> origins = new TreeMap<String, Origin>();
    /// The library each setting that no project file has comes from.
    private final Map<String, String> declaredBy = new TreeMap<String, String>();
    /// The library that requires each setting, and the value it has to have.
    private final Map<String, String[]> required = new TreeMap<String, String[]>();
    private final List<String> conflicts = new ArrayList<String>();
    private final Properties overrides;
    private Properties settings = new Properties();

    /// The settings file, as a report names it.
    private String settingsPath = PermissionRules.SETTINGS;

    private Hints(Properties overrides) {
        this.overrides = overrides;
    }

    /// Merges the hints of a project the way a build does.
    static Hints read(Project project, Log log) throws IOException {
        Hints h = new Hints(project.overrides());
        String settingsPath = Sources.relative(project.root(), project.settings());
        h.settingsPath = settingsPath;
        h.settings = load(project.settings());
        SettingsFile file = SettingsFile.read(project.settings());
        for (String key : h.settings.stringPropertyNames()) {
            h.origin(key, "settings", settingsPath + ':' + file.lineOf(key));
        }
        h.settings.putAll(h.overrides);
        Properties merged = new Properties();
        merged.putAll(h.settings);
        h.annotations(project, merged, log);
        // Before the libraries and after the annotations, as in a build.
        merged.putAll(h.overrides);
        for (String key : h.overrides.stringPropertyNames()) {
            h.origin(key, OVERRIDE, "command line or build script");
        }
        // Everything that is appended comes before everything that is required, as in a build: the
        // order decides whether two libraries conflict.
        for (String name : new String[] {APPENDED, REQUIRED}) {
            for (File lib : project.libraries()) {
                merged = h.library(lib, name, merged);
            }
        }
        h.entryPoints(merged, file, settingsPath);
        for (String key : merged.stringPropertyNames()) {
            if (key.startsWith(BuildHints.ARG_PREFIX)) {
                h.values.put(key.substring(BuildHints.ARG_PREFIX.length()), merged.getProperty(key));
            }
        }
        return h;
    }

    static Properties load(File f) throws IOException {
        Properties p = new Properties();
        if (f.isFile()) {
            try (Reader r = new InputStreamReader(Files.newInputStream(f.toPath()), SettingsFile.CHARSET)) {
                p.load(r);
            }
        }
        return p;
    }

    private void origin(String key, String kind, String where) {
        if (key.startsWith(BuildHints.ARG_PREFIX)) {
            origins.put(key.substring(BuildHints.ARG_PREFIX.length()), new Origin(kind, where));
        }
    }

    /// The watch and TV applications are declared beside the main class, without the prefix of a
    /// hint. A build hands them to the builders as hints, and so does this.
    private void entryPoints(Properties merged, SettingsFile file, String settingsPath) {
        Properties before = new Properties();
        before.putAll(merged);
        AppBuilder.mirrorSecondaryEntryPointsToBuildArgs(merged);
        for (String key : merged.stringPropertyNames()) {
            if (!merged.getProperty(key).equals(before.getProperty(key))) {
                String declared = "codename1." + key.substring(BuildHints.ARG_PREFIX.length());
                int line = file.lineOf(declared);
                if (overrides.getProperty(declared) != null) {
                    origin(key, OVERRIDE, "command line or build script");
                } else if (line > 0) {
                    origin(key, "settings", settingsPath + ':' + line);
                } else {
                    origin(key, "library", String.valueOf(declaredBy.get(declared)));
                }
            }
        }
    }

    /// Whether a hint is one a project declares as `codename1.<hint>`, beside its main class.
    static boolean isEntryPoint(String hint) {
        Properties p = new Properties();
        p.setProperty("codename1." + hint, "x");
        AppBuilder.mirrorSecondaryEntryPointsToBuildArgs(p);
        return p.getProperty(BuildHints.ARG_PREFIX + hint) != null;
    }

    /// Why the project cannot give a setting `value`, or null: a build stops when a library requires another.
    String refused(String key, String value) {
        String[] by = required.get(key);
        if (by == null) {
            return null;
        }
        if (JAVA_VERSION.equals(key)) {
            // A minimum. Without the hint a project has 8.
            return JavaVersionUtil.parseJavaVersion(value == null ? "8" : value, 5) >= JavaVersionUtil.parseJavaVersion(by[1], 5) ? null
                    : by[0] + " needs Java " + by[1] + " or newer. A build stops when the project has an older one.";
        }
        return value == null || by[1].equals(value) ? null : key + " is " + by[1] + " in " + by[0]
                + ", which requires it. A build stops when the project says otherwise.";
    }

    private void annotations(Project project, Properties merged, Log log) throws IOException {
        Properties before = new Properties();
        before.putAll(merged);
        List<String> elements = new ArrayList<String>();
        for (File dir : project.classes()) {
            elements.add(dir.getAbsolutePath());
        }
        for (File lib : project.libraries()) {
            elements.add(lib.getAbsolutePath());
        }
        try {
            new AnnotationBuildHints(log, settings, overrides, new ModuleSources(project)).merge(merged, elements);
        } catch (BuildFailureException e) {
            // The build stops here. The report goes on without the annotations and says so.
            conflicts.add(e.getMessage());
            merged.clear();
            merged.putAll(before);
            return;
        }
        Properties manifest = new Properties();
        for (File dir : project.classes()) {
            manifest.putAll(load(new File(dir, ANNOTATIONS)));
        }
        for (String key : merged.stringPropertyNames()) {
            if (key.startsWith(BuildHints.ARG_PREFIX) && !merged.getProperty(key).equals(before.getProperty(key))) {
                String at = manifest.getProperty(ORIGIN + key.substring(BuildHints.ARG_PREFIX.length()));
                origin(key, "annotation", at == null ? "annotation on the main class" : at);
            }
        }
    }

    private Properties library(File lib, String file, Properties merged) throws IOException {
        List<Properties> found = new ArrayList<Properties>();
        if (lib.isDirectory()) {
            inDirectory(new File(lib, "META-INF/codenameone"), file, found);
        } else {
            try (ZipFile zip = new ZipFile(lib)) {
                for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements();) {
                    ZipEntry entry = e.nextElement();
                    String name = entry.getName();
                    if (name.startsWith("META-INF/codenameone/") && name.endsWith('/' + file)) {
                        Properties p = new Properties();
                        p.load(zip.getInputStream(entry));
                        found.add(p);
                    }
                }
            }
        }
        Properties out = merged;
        for (Properties p : found) {
            Properties before = new Properties();
            before.putAll(out);
            if (APPENDED.equals(file)) {
                LibraryHintMerger.mergeAppended(out, p);
            } else {
                for (String key : p.stringPropertyNames()) {
                    String[] other = required.get(key);
                    if (other == null || JAVA_VERSION.equals(key) && JavaVersionUtil.parseJavaVersion(other[1], 5)
                            < JavaVersionUtil.parseJavaVersion(p.getProperty(key), 5)) {
                        required.put(key, new String[] {lib.getName(), p.getProperty(key)});
                    }
                }
                try {
                    out = LibraryHintMerger.mergeRequired(lib.getName(), p, out);
                } catch (BuildFailureException x) {
                    conflicts.add(x.getMessage());
                }
            }
            attribute(lib.getName(), before, out);
        }
        return out;
    }

    private static void inDirectory(File dir, String file, List<Properties> found) throws IOException {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        Arrays.sort(children);
        for (File f : children) {
            if (f.isDirectory()) {
                inDirectory(f, file, found);
            } else if (f.getName().equals(file)) {
                found.add(load(f));
            }
        }
    }

    private void attribute(String library, Properties before, Properties after) {
        for (String key : after.stringPropertyNames()) {
            String was = before.getProperty(key);
            if (was == null) {
                origin(key, "library", library);
                declaredBy.put(key, library);
            } else if (!was.equals(after.getProperty(key)) && key.startsWith(BuildHints.ARG_PREFIX)) {
                Origin o = origins.get(key.substring(BuildHints.ARG_PREFIX.length()));
                origin(key, o.kind(), o.where() + " and " + library);
            }
        }
    }

    /// The value a build reads, or null.
    String get(String name) {
        return values.get(name);
    }

    /// The text a hint gives a prompt, or null: a blank one is none, and `false` leaves it out.
    String text(String name) {
        String v = values.get(name);
        return v == null || v.trim().isEmpty() || "false".equalsIgnoreCase(v.trim()) ? null : v;
    }

    /// The value, or `def`.
    String get(String name, String def) {
        String v = values.get(name);
        return v == null ? def : v;
    }

    /// Whether the hint is set to `true`.
    boolean on(String name) {
        return "true".equals(values.get(name));
    }

    /// The settings file, as a report names it.
    String settingsPath() {
        return settingsPath;
    }

    /// Where a hint is set; the settings file when it is not set at all.
    String where(String name) {
        Origin o = origins.get(name);
        return o == null ? settingsPath : o.where();
    }

    /// The origin of a hint that is set.
    Origin originOf(String name) {
        return origins.get(name);
    }

    /// Every hint by its bare name, sorted.
    Map<String, String> all() {
        return Collections.unmodifiableMap(values);
    }

    /// What stops the build from merging them.
    List<String> conflicts() {
        return Collections.unmodifiableList(conflicts);
    }

    /// A setting that is not a hint, or null.
    String setting(String key) {
        return settings.getProperty(key);
    }

    /// Only the application's own annotations have a source to point at.
    private static final class ModuleSources implements AnnotationBuildHints.Sources {
        private final Project project;

        ModuleSources(Project project) {
            this.project = project;
        }

        @Override
        public List<String> rootsFor(File element) {
            return project.classes().contains(element) ? project.sourceRoots() : Collections.<String>emptyList();
        }

        @Override
        public String encodingFor(File element) {
            return "UTF-8";
        }
    }
}
