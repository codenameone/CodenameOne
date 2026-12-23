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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class UiDiffSupportTest {
    private static final File ROOT = new File("root").getAbsoluteFile();

    @Test
    void whatTheEnginePrintsToStandardErrorReachesTheBuildLog() throws Exception {
        final List<String> lines = new ArrayList<String>();
        // `java -version` prints to standard error alone.
        int status = UiDiffSupport.run(Arrays.asList(
                new File(System.getProperty("java.home"), "bin/java").getPath(), "-version"), lines::add);
        assertEquals(0, status);
        assertTrue(String.join("\n", lines).contains("version"), lines.toString());
    }

    /// Stands for the engine: it goes on until the build that started it is gone.
    public static final class Engine {
        private Engine() {
        }

        public static void main(String[] args) throws Exception {
            System.out.println("told of its parent: " + System.getenv("CN1_UI_DIFF_PARENT"));
            while (System.in.read() >= 0) {
                continue;
            }
            java.nio.file.Files.write(new File(args[0]).toPath(), new byte[1]);
        }
    }

    /// Gradle and a daemon-run Maven cancel a build by interrupting it.
    @Test
    void aCancelledBuildEndsTheEngine(@org.junit.jupiter.api.io.TempDir File dir) throws Exception {
        final File ended = new File(dir, "ended");
        final Thread build = Thread.currentThread();
        final List<String> lines = new ArrayList<String>();
        try {
            org.junit.jupiter.api.Assertions.assertThrows(InterruptedException.class, () -> UiDiffSupport.run(
                    Arrays.asList(new File(System.getProperty("java.home"), "bin/java").getPath(), "-cp",
                            System.getProperty("java.class.path"), Engine.class.getName(), ended.getPath()), line -> {
                        lines.add(line);
                        build.interrupt();
                    }));
        } finally {
            Thread.interrupted();
        }
        assertEquals(Collections.singletonList("told of its parent: 1"), lines);
        for (int i = 0; i < 600 && !ended.isFile(); i++) {
            Thread.sleep(50);
        }
        assertTrue(ended.isFile(), "the engine is still running");
    }

    @Test
    void onlyAnUnexpectedScreenIsReportedAsOne() {
        assertNull(UiDiffSupport.failure(0, "cn1UiDiff"));
        assertTrue(UiDiffSupport.failure(1, "cn1UiDiff").contains("expect"));
        assertNotNull(UiDiffSupport.failure(3, "cn1UiDiff"));
        assertFalse(UiDiffSupport.failure(3, "cn1UiDiff").contains("expect"));
    }

    @Test
    void marksAreComparedWithoutTheBuildArguments() {
        Map<String, String> options = new LinkedHashMap<String, String>();
        options.put("before", "a");
        options.put("after", "b");
        options.put("module", "shop");
        options.put("sizes", "phone=390x844");
        List<String> marks = UiDiffSupport.command(Collections.singletonList(new File("e.jar")), ROOT, options,
                Collections.<String>emptyList());
        assertEquals("shop", marks.get(marks.indexOf("--module") + 1), "its verdicts are in a file of its own");
        assertFalse(marks.contains("--sizes"));
        List<String> build = Arrays.asList("--classes", "classes");
        assertFalse(UiDiffSupport.command(Collections.singletonList(new File("e.jar")), ROOT, options, build)
                .contains("--classes"));
        assertTrue(UiDiffSupport.isOfCaptures("a", null) && UiDiffSupport.isOfCaptures("", "b"));
        assertFalse(UiDiffSupport.isOfCaptures(null, " "), "then the project is built");
        // The engine says that the other is missing. Building everything instead would hide it.
        assertTrue(UiDiffSupport.command(Collections.singletonList(new File("e.jar")), ROOT,
                Collections.singletonMap("before", "a"), build).contains("compare"));
        List<String> project = UiDiffSupport.command(Collections.singletonList(new File("e.jar")), ROOT,
                Collections.singletonMap("expect", "none"), build);
        assertTrue(project.contains("--classes"));
        assertEquals("none", project.get(project.indexOf("--expect") + 1));
    }
}
