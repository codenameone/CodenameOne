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

import java.io.File;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImportDesignMojoTest {
    @Test
    void passesOnlyWhatWasGiven() {
        File p = new File("/p").getAbsoluteFile();
        String d = new File("/d.fig").getAbsolutePath();
        File out = new File("/p/target/design-import").getAbsoluteFile();
        List<String> a = ImportDesignMojo.toolArguments(false, p, d, null, "com.acme", "", out);
        assertEquals(Arrays.asList("--project", p.getPath(), "--design", d, "--package", "com.acme",
                "--preview", out.getPath()), a);
        List<String> b = ImportDesignMojo.toolArguments(false, p, d, "LoginForm", null, "Page 1/Login", out);
        assertEquals(Arrays.asList("--project", p.getPath(), "--design", d, "--class", "LoginForm",
                "--frame", "Page 1/Login", "--preview", out.getPath()), b);
        // The wizard can start with nothing chosen, and renders nothing.
        assertEquals(Arrays.asList("--gui", "--project", p.getPath()),
                ImportDesignMojo.toolArguments(true, p, null, null, null, null, out));
    }

    @Test
    void aFigmaLinkIsNotAFile() {
        assertTrue(ImportDesignMojo.isFigmaLink("https://www.figma.com/design/AbC123/Shop?node-id=0-1"));
        assertTrue(ImportDesignMojo.isFigmaLink("figma.com/file/AbC123/Shop"));
        assertFalse(ImportDesignMojo.isFigmaLink("designs/figma.com/login.fig"));
        assertFalse(ImportDesignMojo.isFigmaLink("/d.fig"));
    }
}
