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

import com.codename1.python.transpiler.ast.Node;
import com.codename1.python.transpiler.codegen.fixture.StaticSub;
import com.codename1.python.transpiler.parser.Parser;
import java.io.File;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A static a class inherits is called through the class that declares it.
/// `SignatureAlgorithm.valueOf(Class, String)` compiles under javac, but
/// ParparVM names the C function after the class in the call, and the native
/// link failed on a `SignatureAlgorithm_valueOf` that does not exist.
class InheritedStaticTest {
    @Test
    void anInheritedStaticIsCalledThroughItsDeclaringClass() throws Exception {
        File classes = new File(StaticSub.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        ClassPathReader cp = new ClassPathReader(com.codename1.python.transpiler.jvm.JvmClassSource.of(Collections.singletonList(classes)));
        Map<String, Node.Module> trees = new LinkedHashMap<String, Node.Module>();
        trees.put("app.py", Parser.parse("from java.com.codename1.python.transpiler.codegen.fixture import StaticSub\n"
                + "print(StaticSub.helper('x'))\n", "app.py"));
        String out = JavaInteropGenerator.generate(trees, cp, "gen");
        String base = "com.codename1.python.transpiler.codegen.fixture.";
        assertTrue(out.contains(base + "StaticBase.helper("), "called through the declaring class");
        assertFalse(out.contains(base + "StaticSub.helper("), "never through the subclass");
    }
}
