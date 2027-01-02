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
package com.codename1.impl.javase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;

/// The simulator and the project skill's `DumpForm.java` find broken animations with the same class. The
/// skill's tool is one file that also runs against older releases, so it has a copy within it.
class AnimationWatchTest {
    private static final File REPO = new File(System.getProperty("user.dir"), "../..");

    @Test
    void theToolHasTheSameClass() throws IOException {
        String port = watch("Ports/JavaSE/src/com/codename1/impl/javase/AnimationWatch.java");
        assertTrue(port.length() > 5000, "the class is not where it was: " + port);
        assertEquals(port, watch("scripts/initializr/common/src/main/resources/skill/tools/DumpForm.java"));
    }

    /// The class without its indentation, up to the brace that ends it.
    private static String watch(String path) throws IOException {
        StringBuilder out = new StringBuilder();
        String end = null;
        for (String line : new String(Files.readAllBytes(new File(REPO, path).toPath()), StandardCharsets.UTF_8)
                .split("\r?\n")) {
            int at = line.indexOf("final class AnimationWatch {");
            if (at >= 0) {
                end = line.substring(0, line.length() - line.trim().length()) + "}";
            } else if (end != null) {
                if (line.equals(end)) {
                    return out.toString();
                }
                out.append(line.trim()).append('\n');
            }
        }
        return out.toString();
    }
}
