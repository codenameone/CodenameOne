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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Which reactor modules cn1:push sends. A multi-module project's library
/// module (`shared`) has src/main sources too, and pushing it failed the
/// whole run with "no entry point"; only the module that carries
/// codenameone_settings.properties is the application.
class DevicePushMojoModulesTest {

    private static File dir(Path base, String rel) throws Exception {
        return Files.createDirectories(base.resolve(rel)).toFile();
    }

    @Test
    void theApplicationModuleIsPushed(@TempDir Path base) throws Exception {
        Files.write(base.resolve("codenameone_settings.properties"), new byte[0]);
        File src = dir(base, "src/main/java");
        assertTrue(DevicePushMojo.hasApplicationSources(base.toFile(),
                Collections.singletonList(src.getPath())));
    }

    @Test
    void aLibraryModuleIsSkipped(@TempDir Path base) throws Exception {
        File src = dir(base, "src/main/java");
        assertFalse(DevicePushMojo.hasApplicationSources(base.toFile(),
                Collections.singletonList(src.getPath())));
    }

    @Test
    void onlyGeneratedRootsAreNotApplicationSources(@TempDir Path base) throws Exception {
        Files.write(base.resolve("codenameone_settings.properties"), new byte[0]);
        File gen = dir(base, "target/generated-sources/annotations");
        assertFalse(DevicePushMojo.hasApplicationSources(base.toFile(),
                Collections.singletonList(gen.getPath())));
    }

    @Test
    void aMissingRootIsIgnored(@TempDir Path base) throws Exception {
        Files.write(base.resolve("codenameone_settings.properties"), new byte[0]);
        File kotlin = dir(base, "src/main/kotlin");
        assertTrue(DevicePushMojo.hasApplicationSources(base.toFile(), Arrays.asList(
                base.resolve("src/main/java").toString(), kotlin.getPath())));
    }

    /// A Python application's own sources are src/main/python, which is not
    /// a compile source root; the Java made of it is generated under target.
    @Test
    void aPythonApplicationIsPushed(@TempDir Path base) throws Exception {
        Files.write(base.resolve("codenameone_settings.properties"), new byte[0]);
        dir(base, "src/main/python");
        File gen = dir(base, "target/generated-sources/python");
        assertTrue(DevicePushMojo.hasApplicationSources(base.toFile(),
                Collections.singletonList(gen.getPath())));
    }
}
