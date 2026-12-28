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

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

/// The application under review: where its files are.
public final class Project {
    private final File root;
    private final File module;
    private final List<File> classes;
    private final List<File> libraries;
    private final List<File> moreSources = new ArrayList<File>();
    private final File metadata;
    private File accepted;
    private File policy;
    private File capabilities;
    private File manifest;
    private Properties overrides = new Properties();

    /// @param dir the project's root or the module with `codenameone_settings.properties`
    /// @param classes the directories of the application's compiled classes; empty for `target/classes`
    /// @param libraries the archives a build merges into the application, without the framework
    /// @param metadata the store listing's directory, or null for `cn1-metadata` in the module
    public Project(File dir, List<File> classes, List<File> libraries, File metadata) {
        File d = dir.getAbsoluteFile().toPath().normalize().toFile();
        File common = new File(d, "common");
        if (hasSettings(common)) {
            root = d;
            module = common;
        } else if (hasSettings(d)) {
            module = d;
            root = "common".equals(d.getName()) && d.getParentFile() != null ? d.getParentFile() : d;
        } else {
            throw new IllegalArgumentException("No Codename One project at " + d
                    + " (looked for codenameone_settings.properties)");
        }
        // Gradle keeps the classes of each language apart, and names a directory it wrote nothing to.
        List<File> compiled = new ArrayList<File>();
        for (File c : classes.isEmpty() ? Collections.singletonList(new File(module, "target/classes")) : classes) {
            if (c.isDirectory()) {
                compiled.add(c.getAbsoluteFile());
            }
        }
        this.classes = Collections.unmodifiableList(compiled);
        List<File> kept = new ArrayList<File>();
        for (File lib : libraries) {
            if (lib.isDirectory() || isArchive(lib)) {
                kept.add(lib);
            }
        }
        this.libraries = Collections.unmodifiableList(kept);
        this.metadata = metadata == null ? new File(module, "cn1-metadata") : metadata;
    }

    /// The same application with its classes read from other directories.
    Project withClasses(List<File> dirs) {
        Project p = new Project(root, dirs, libraries, metadata);
        p.moreSources.addAll(moreSources);
        p.accepted = accepted;
        p.policy = policy;
        p.capabilities = capabilities;
        p.manifest = manifest;
        p.overrides = overrides;
        return p;
    }

    /// A dependency of type pom, so or properties is on the class path too, and has no classes. A
    /// damaged jar is not skipped: it stops the review.
    private static boolean isArchive(File f) {
        if (f.getName().matches(".*\\.(jar|aar|cn1lib|zip)")) {
            return true;
        }
        try (InputStream in = Files.newInputStream(f.toPath())) {
            return in.read() == 'P' && in.read() == 'K';
        } catch (IOException e) {
            return true;
        }
    }

    private static boolean hasSettings(File dir) {
        return new File(dir, "codenameone_settings.properties").isFile();
    }

    /// The directory paths in the report start from.
    public File root() {
        return root;
    }

    /// The module that holds the application.
    public File module() {
        return module;
    }

    /// The directories of the application's compiled classes that exist.
    public List<File> classes() {
        return classes;
    }

    /// The archives of its libraries.
    public List<File> libraries() {
        return libraries;
    }

    /// Its settings.
    public File settings() {
        return new File(module, "codenameone_settings.properties");
    }

    /// The store listing's directory.
    public File metadata() {
        return metadata;
    }

    /// The source directories of the module that exist.
    List<File> sourceDirs() {
        File main = new File(module, "src/main");
        List<File> out = new ArrayList<File>();
        if (main.isDirectory()) {
            out.add(main);
        }
        out.addAll(moreSources);
        return out;
    }

    /// The Java and Kotlin source roots, as a build names them.
    List<String> sourceRoots() {
        List<String> out = new ArrayList<String>();
        for (String s : new String[] {"src/main/java", "src/main/kotlin"}) {
            File f = new File(module, s);
            if (f.isDirectory()) {
                out.add(f.getAbsolutePath());
            }
        }
        for (File f : moreSources) {
            out.add(f.getAbsolutePath());
        }
        return out;
    }

    /// Adds a source directory the build has outside `src/main`.
    void addSources(File f) {
        if (f.isDirectory()) {
            moreSources.add(f);
        }
    }

    /// The findings the developer accepted.
    public File accepted() {
        return accepted == null ? new File(root, "store-audit-accepted.txt") : accepted;
    }

    /// Whether the file of accepted findings was named, and so has to exist.
    boolean isAcceptedNamed() {
        return accepted != null;
    }

    void setAccepted(File f) {
        accepted = f;
    }

    /// The privacy policy's text, or null.
    File policy() {
        return policy;
    }

    void setPolicy(File f) {
        policy = f;
    }

    /// What an application that runs its users' programs decided for each capability.
    File capabilities() {
        return capabilities == null ? new File(root, "store-capabilities.txt") : capabilities;
    }

    void setCapabilities(File f) {
        capabilities = f;
    }

    /// The settings given on the command line or in a build script, which win over the file.
    Properties overrides() {
        return overrides;
    }

    void setOverrides(Properties p) {
        overrides = p;
    }

    /// The merged Android manifest of a local build, or null when there is none.
    File mergedManifest() {
        return manifest;
    }

    void setMergedManifest(File f) {
        manifest = f;
    }

    /// `f` as the report writes it.
    String path(File f) {
        return Sources.relative(root, f);
    }
}
