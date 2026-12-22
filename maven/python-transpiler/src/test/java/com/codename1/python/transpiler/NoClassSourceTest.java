/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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
package com.codename1.python.transpiler;

import com.codename1.python.transpiler.api.PythonSyntaxError;
import com.codename1.python.transpiler.api.PythonTranspiler;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The two-argument `transpile` resolves no Java classes: it is what a
/// device calls without a class source, and there is no JDK to fall back on.
class NoClassSourceTest {
    @Test
    void pythonOnlyProgramTranspiles() {
        Map<String, String> out = PythonTranspiler.transpile(
                Collections.singletonMap("main.py", "print(1 + 2)\n"), "main");
        assertFalse(out.isEmpty());
    }

    @Test
    void javaImportIsRefused() {
        PythonSyntaxError e = assertThrows(PythonSyntaxError.class, () -> PythonTranspiler.transpile(
                Collections.singletonMap("main.py", "from java.java.lang import StringBuilder\n"), "main"));
        assertTrue(e.getMessage().contains("no Java class java.lang.StringBuilder"), e.getMessage());
    }
}
