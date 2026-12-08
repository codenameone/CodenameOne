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
import org.objectweb.asm.Opcodes;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// The device runtime binds a pushed field access by its JVM descriptor, so the
/// symbol table must carry the descriptor the class file declared. Rebuilding
/// it from the mangled C name turned `Toolbar$BackCommandPolicy` into
/// `Toolbar/BackCommandPolicy`, and a pushed program reading
/// `BackCommandPolicy.AS_ARROW` failed with NoSuchFieldError.
class JvmFieldDescriptorTest {

    private static String descriptorOf(String desc) {
        ByteCodeField f = new ByteCodeField("com_example_Owner",
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "F", desc, null, null);
        return Parser.jvmDescriptorOf(f);
    }

    @Test
    void nestedTypeKeepsItsDollar() {
        assertEquals("Lcom/codename1/ui/Toolbar$BackCommandPolicy;",
                descriptorOf("Lcom/codename1/ui/Toolbar$BackCommandPolicy;"));
    }

    @Test
    void underscoreInATypeNameSurvives() {
        assertEquals("Lcom/example/my_pkg/Some_Type;",
                descriptorOf("Lcom/example/my_pkg/Some_Type;"));
    }

    @Test
    void arraysAndPrimitivesAreUnchanged() {
        assertEquals("[Lcom/example/Outer$Inner;", descriptorOf("[Lcom/example/Outer$Inner;"));
        assertEquals("I", descriptorOf("I"));
        assertEquals("[[J", descriptorOf("[[J"));
    }
}
