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
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import javax.tools.ToolProvider;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The gate over java.* references of our own translated code. The class library
 * here is a stand-in of a few classes, so a test says exactly what it has.
 */
class RuntimeApiVerifierTest {
    @TempDir
    Path dir;

    @Test
    void reportsAMemberTheLibraryLacksAndNotOneItHas() throws Exception {
        Collection<String> missing = check("class Subject {",
                "    int f(String s) { return s.split(\",\").length + s.length(); }",
                "}");
        assertEquals(1, missing.size(), missing.toString());
        assertTrue(missing.iterator().next().startsWith("Subject.f uses java.lang.String.split("),
                missing.toString());
    }

    @Test
    void reportsAMethodReference() throws Exception {
        Collection<String> missing = check("class Subject {",
                "    interface Splitter { String[] split(String s, String by); }",
                "    Splitter f() { return String::split; }",
                "}");
        assertEquals(1, missing.size(), missing.toString());
    }

    @Test
    void reportsAClassAFieldAndAConstructorTheLibraryLacks() throws Exception {
        assertEquals(1, check("class Subject { boolean f(Object o) { return o instanceof java.util.BitSet; } }").size());
        assertEquals(1, check("class Subject { Object f() { return String.CASE_INSENSITIVE_ORDER; } }").size());
        assertEquals(1, check("class Subject { Object f() { return new String(new char[1]); } }").size());
    }

    @Test
    void findsInheritedMembers() throws Exception {
        assertTrue(check("class Subject {",
                "    int f(Comparable c, String s) { return c.hashCode() + s.hashCode() + s.compareTo(s); }",
                "    int[] g(int[] a) { return a.clone(); }",
                "}").isEmpty());
    }

    private Collection<String> check(String... lines) throws Exception {
        Path library = dir.resolve("library" + System.nanoTime());
        // Written as class files: javac refuses a source in package java.lang.
        type(library, "java/lang/Object", null, "<init>()V", "hashCode()I", "clone()Ljava/lang/Object;");
        type(library, "java/lang/Comparable", "java/lang/Object", "compareTo(Ljava/lang/Object;)I");
        type(library, "java/lang/String", "java/lang/Object", "length()I", "compareTo(Ljava/lang/String;)I");
        Path classes = Files.createDirectories(dir.resolve("classes" + System.nanoTime()));
        Path source = classes.resolve("Subject.java");
        Files.write(source, String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "-nowarn", "-d", classes.toString(), source.toString()));
        return new RuntimeApiVerifier(library.toFile()).check(classes.toFile());
    }

    private static void type(Path library, String name, String parent, String... methods) throws Exception {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, null, parent, null);
        for (String m : methods) {
            int args = m.indexOf('(');
            cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, m.substring(0, args), m.substring(args),
                    null, null).visitEnd();
        }
        cw.visitEnd();
        Path file = library.resolve(name + ".class");
        Files.createDirectories(file.getParent());
        Files.write(file, cw.toByteArray());
    }
}
