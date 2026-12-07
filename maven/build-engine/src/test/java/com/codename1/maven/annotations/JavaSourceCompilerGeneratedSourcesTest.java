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
package com.codename1.maven.annotations;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/// The annotation processors compile their output from memory; JavaSourceCompiler
/// also keeps a copy of each source, because cn1:push ships it and the device
/// runtime refuses a class it cannot show the source of. The location is a
/// contract with vm/ByteCodeTranslator's DevicePush.generatedSourcesFor, which
/// DevicePushGeneratedSourcesTest pins to the same literal layout.
public class JavaSourceCompilerGeneratedSourcesTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void theLocationIsBesideTheClassesDirectory() {
        File classes = new File("/work/app/target/classes");
        assertEquals(new File("/work/app/target/generated-sources/cn1-annotations").getAbsolutePath(),
                JavaSourceCompiler.generatedSourcesDir(classes).getAbsolutePath());
    }

    @Test
    public void compilingKeepsEachSourceThereUnderItsPackagePath() throws Exception {
        File classes = tmp.newFolder("target", "classes");
        Map<String, String> sources = new LinkedHashMap<String, String>();
        sources.put("cn1app.MapperBootstrap", "package cn1app; public class MapperBootstrap {}");
        sources.put("com.example.gen.Client_Impl",
                "package com.example.gen; public class Client_Impl { int x = 1; }");
        JavaSourceCompiler.compile(sources, classes, Collections.<File>emptyList());

        File root = JavaSourceCompiler.generatedSourcesDir(classes);
        for (Map.Entry<String, String> e : sources.entrySet()) {
            File f = new File(root, e.getKey().replace('.', File.separatorChar) + ".java");
            assertTrue("kept " + f, f.isFile());
            assertEquals(e.getValue(), new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            assertTrue(new File(classes, e.getKey().replace('.', File.separatorChar) + ".class").isFile());
        }
    }

    /// Several processors compile into one classes directory in one build, so
    /// a later compile must not delete what an earlier one kept.
    @Test
    public void aSecondCompileKeepsTheFirstOnesSources() throws Exception {
        File classes = tmp.newFolder("target", "classes");
        JavaSourceCompiler.compile(Collections.singletonMap("a.A", "package a; public class A {}"),
                classes, Collections.<File>emptyList());
        JavaSourceCompiler.compile(Collections.singletonMap("b.B", "package b; public class B {}"),
                classes, Collections.<File>emptyList());
        File root = JavaSourceCompiler.generatedSourcesDir(classes);
        assertTrue(new File(root, "a" + File.separator + "A.java").isFile());
        assertTrue(new File(root, "b" + File.separator + "B.java").isFile());
    }
}
