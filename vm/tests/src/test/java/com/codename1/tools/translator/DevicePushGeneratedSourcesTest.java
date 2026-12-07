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
package com.codename1.tools.translator;

import org.junit.jupiter.api.Test;

import java.io.File;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// cn1:push reads the sources of what cn1:process-annotations generated from
/// beside the classes directory. build-engine writes them there
/// (JavaSourceCompiler.generatedSourcesDir, pinned to the same literal layout by
/// JavaSourceCompilerGeneratedSourcesTest); if either side moves alone, every
/// pushed class with a @RestClient, mapper or route is refused for having no
/// source.
class DevicePushGeneratedSourcesTest {

    @Test
    void generatedSourcesSitBesideTheClassesDirectory() {
        File classes = new File("/work/app/target/classes");
        assertEquals(new File("/work/app/target/generated-sources/cn1-annotations").getAbsolutePath(),
                DevicePush.generatedSourcesFor(classes).getAbsolutePath());
    }

    @Test
    void aRelativeClassesDirectoryResolvesAgainstTheWorkingDirectory() {
        File expected = new File(new File("target").getAbsoluteFile(),
                "generated-sources" + File.separator + "cn1-annotations");
        assertEquals(expected, DevicePush.generatedSourcesFor(new File("target/classes")));
    }
}
