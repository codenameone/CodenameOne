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
import com.codename1.maven.PythonPackageResolver;
import com.codename1.maven.PythonProjectImporter;
import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/// Downloads the PyPI packages a project depends on into `python-packages`
/// beside the Python sources, pinned in its `python.lock`: the Gradle side of
/// what `cn1:import-python-project` does once. The requirements are read from
/// the `pyproject.toml` and `requirements.txt` beside the source directory,
/// which is where the `codenameone` pip package's projects keep them.
///
/// It needs the network the first time, so nothing depends on it: it is run
/// by name (`cn1 install`, or `gradle resolvePythonPackages`), and the
/// transpile reads whatever it left.
@DisableCachingByDefault(because = "Downloads from a package index")
public abstract class ResolvePythonPackagesTask extends Cn1Task {
    /// The `pyproject.toml` the dependencies are read from.
    @Internal
    public abstract RegularFileProperty getPyproject();

    /// The `requirements.txt` read with it, when there is one.
    @Internal
    public abstract RegularFileProperty getRequirementsFile();

    /// `python-packages`, beside the Python sources.
    @Internal
    public abstract DirectoryProperty getPackagesDirectory();

    /// Where stubs for compiled (C extension) modules are written.
    @Internal
    public abstract DirectoryProperty getJavaStubDirectory();

    /// An index that speaks PyPI's JSON API, in place of pypi.org.
    @Input
    @Optional
    public abstract Property<String> getIndex();

    @TaskAction
    public void resolve() {
        String pyproject = read(getPyproject().getAsFile().getOrNull());
        String requirements = read(getRequirementsFile().getAsFile().getOrNull());
        List<String> specs = PythonProjectImporter.requirementSpecs(pyproject, requirements);
        File packages = getPackagesDirectory().get().getAsFile();
        if (specs.isEmpty()) {
            getLogger().lifecycle("The project depends on no Python packages");
            if (!packages.isDirectory()) {
                return;
            }
            // The last dependency was removed: resolving nothing downloads
            // nothing and removes what an earlier resolution installed.
        }
        try {
            PythonPackageResolver resolver = new PythonPackageResolver(log());
            String index = getIndex().getOrNull();
            if (index != null && !index.trim().isEmpty()) {
                resolver.index(index.trim());
            }
            PythonPackageResolver.Result r = resolver.resolve(specs,
                    packages, getJavaStubDirectory().get().getAsFile());
            if (!r.provided.isEmpty()) {
                getLogger().lifecycle("Provided by the Codename One Python runtime: " + r.provided);
            }
            if (!r.installed.isEmpty()) {
                getLogger().lifecycle("Installed: " + r.installed);
            }
            for (java.util.Map.Entry<String, String> e : r.nativeModules.entrySet()) {
                getLogger().warn("C extension module " + e.getKey() + " is written in Java by " + e.getValue()
                        + (r.stubsWritten.contains(e.getValue()) ? " (stub generated: fill in its functions)" : ""));
            }
        } catch (BuildException ex) {
            throw new GradleException(ex.getMessage(), ex.getCause() == null ? ex : ex.getCause());
        }
    }

    private static String read(File f) {
        if (f == null || !f.isFile()) {
            return null;
        }
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new GradleException("Cannot read " + f + ": " + e.getMessage(), e);
        }
    }
}
