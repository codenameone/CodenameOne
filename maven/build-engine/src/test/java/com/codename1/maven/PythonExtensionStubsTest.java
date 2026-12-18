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

import org.junit.Test;

import java.util.Arrays;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/// The names a package takes from a compiled module, which become its stubs.
public class PythonExtensionStubsTest {
    private static TreeSet<String> names(String source) {
        TreeSet<String> names = new TreeSet<String>();
        PythonExtensionStubs.imports(source, "pkg", "pkg._core", names);
        return names;
    }

    @Test
    public void namesOnOneLine() {
        assertEquals(new TreeSet<String>(Arrays.asList("fast_sum", "fast_mean")),
                names("from ._core import fast_sum, fast_mean  # accelerators\n"));
    }

    @Test
    public void parenthesizedNamesOverSeveralLines() {
        assertEquals(new TreeSet<String>(Arrays.asList("fast_sum", "fast_mean", "fast_max")),
                names("from ._core import (\n"
                        + "    fast_sum,  # the hot one\n"
                        + "    fast_mean as mean,\n"
                        + "    fast_max,\n"
                        + ")\n"
                        + "from .other import unrelated\n"));
    }

    @Test
    public void parenthesizedNamesOnTheOpeningLine() {
        assertEquals(new TreeSet<String>(Arrays.asList("fast_sum", "fast_mean")),
                names("from ._core import (fast_sum,\n    fast_mean)\n"));
    }

    @Test
    public void commentWithParenthesisOnTheOpeningLine() {
        assertEquals(new TreeSet<String>(Arrays.asList("fast_sum")),
                names("from ._core import (  # accelerator API (optional)\n"
                        + "    fast_sum,\n"
                        + ")\n"));
    }

    private static boolean guardedImport(String source) {
        int[] at = PythonExtensionStubs.imports(source, "pkg", "pkg._core", null).get(0);
        return PythonExtensionStubs.guarded(source, at[0], at[1]);
    }

    @Test
    public void multiLineImportInATryIsOptional() {
        assertTrue(guardedImport("try:\n"
                + "    from . import (\n"
                + "        _core,\n"
                + ")\n"
                + "except ImportError:\n"
                + "    _core = None\n"));
    }

    @Test
    public void statementAfterTheTryIsNotAHandler() {
        assertFalse(guardedImport("try:\n"
                + "    from . import (\n"
                + "        _core,\n"
                + "    )\n"
                + "finally:\n"
                + "    pass\n"));
    }

    @Test
    public void parenthesisOfALaterStatementOnTheLineIsNotTheImports() {
        assertTrue(guardedImport("try:\n"
                + "    import pkg._core; marker = \"(\"\n"
                + "except ImportError:\n"
                + "    pass\n"
                + "print(\"done\")\n"));
    }
}
