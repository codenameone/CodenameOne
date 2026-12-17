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
package com.codename1.python.transpiler.codegen;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The bridge's dispatch switches are split across chained methods, so a
/// program importing a lot of the API cannot push one past the JVM's 64 KB
/// limit on a method's code (the developer guide's Python twins did).
class DispatchChunkTest {
    @Test
    void longSwitchContinuesInChainedMethods() {
        List<String[]> cases = new ArrayList<String[]>();
        int n = JavaInteropGenerator.DISPATCH_CHUNK * 2 + 1;
        for (int i = 0; i < n; i++) {
            cases.add(new String[] {"\"m" + i + "\"", "return " + i + ";"});
        }
        StringBuilder out = new StringBuilder();
        JavaInteropGenerator.dispatch(out, "@Override\n    public Object find(Object target, String name)", "name",
                "target, name", cases, "null");
        String s = out.toString();
        assertTrue(s.contains("public Object find(Object target, String name) {"), s);
        assertTrue(s.contains("default: return find$1(target, name);"), s);
        assertTrue(s.contains("private static Object find$2(Object target, String name) {"), s);
        assertTrue(s.contains("default: return null;"), s);
        assertEquals(n, s.split("case ", -1).length - 1);
        assertEquals(3, s.split("switch \\(name\\)", -1).length - 1);
    }
}
