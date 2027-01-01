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
import java.util.Collections;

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

    @Test
    void readsAMemberCalledThroughOurOwnSubclass() throws Exception {
        Collection<String> missing = check("class Subject extends Thread {",
                "    void own() { }",
                "    void f() { own(); start(); setDaemon(true); }",
                "}");
        assertEquals(1, missing.size(), missing.toString());
        assertTrue(missing.iterator().next().contains("Subject.setDaemon(Z)V"), missing.toString());
    }

    @Test
    void reportsAClassNamedByAParentACatchALiteralOrAnArray() throws Exception {
        assertEquals(1, check("abstract class Subject implements java.io.Flushable { }").size());
        assertEquals(1, check("class Subject { void f() { try { hashCode(); } catch (IllegalStateException e) { } } }").size());
        assertEquals(1, check("class Subject { Object f() { return java.util.BitSet.class; } }").size());
        assertEquals(1, check("class Subject { Object f() { return org.w3c.dom.Node.class; } }").size());
        assertEquals(1, check("class Subject { Object f() { return new java.util.BitSet[1][2]; } }").size());
        assertEquals(1, check("class Subject { Object f(Object o) { return (java.util.BitSet[]) o; } }").size());
    }

    @Test
    void tellsAStaticMemberFromAnInstanceOne() throws Exception {
        // The library here has valueOf, as a method of an instance.
        assertEquals(1, check("class Subject { String f(Object o) { return String.valueOf(o); } }").size());
    }

    @Test
    void checksEachPortWithTheCoreAndNotWithAnotherPort() throws Exception {
        Path core = compile("public class Shared { }");
        Path one = compile("class Impl extends Shared { static int own() { return 1; } int f() { return own(); } }", core);
        Path two = compile("class Impl { }");
        Path library = library();
        assertEquals(0, RuntimeApiVerifier.run(new String[] {"--runtime", library.toString(),
                core.toString(), one.toString(), two.toString()}));
        Path bad = compile("class Impl extends Shared { Object f() { return new java.util.BitSet(); } }", core);
        assertEquals(1, RuntimeApiVerifier.run(new String[] {"--runtime", library.toString(),
                core.toString(), bad.toString()}));
        assertEquals(2, RuntimeApiVerifier.run(new String[] {"--runtime", library.toString(),
                core.toString(), Files.createDirectories(dir.resolve("empty")).toString()}));
        assertEquals(2, RuntimeApiVerifier.run(new String[] {"--runtime", core.toString(), core.toString()}));
    }

    private Collection<String> check(String... lines) throws Exception {
        Path classes = compile(String.join("\n", lines));
        return new RuntimeApiVerifier(library().toFile(), Collections.singletonList(classes.toFile()))
                .check(classes.toFile());
    }

    private Path compile(String source, Path... classPath) throws Exception {
        Path classes = Files.createTempDirectory(dir, "classes");
        String name = source.replaceAll("(?s)^.*?class (\\w+).*$", "$1");
        Path file = classes.resolve(name + ".java");
        Files.write(file, source.getBytes(StandardCharsets.UTF_8));
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-nowarn",
                "-cp", classPath.length == 0 ? classes.toString() : classPath[0].toString(),
                "-d", classes.toString(), file.toString()));
        return classes;
    }

    private Path library() throws Exception {
        Path library = Files.createTempDirectory(dir, "library");
        // Written as class files: javac refuses a source in package java.lang.
        type(library, "java/lang/Object", null, "<init>()V", "hashCode()I", "clone()Ljava/lang/Object;");
        type(library, "java/lang/Comparable", "java/lang/Object", "compareTo(Ljava/lang/Object;)I");
        type(library, "java/lang/String", "java/lang/Object", "length()I", "compareTo(Ljava/lang/String;)I",
                "valueOf(Ljava/lang/Object;)Ljava/lang/String;");
        type(library, "java/lang/Thread", "java/lang/Object", "<init>()V", "start()V");
        return library;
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
