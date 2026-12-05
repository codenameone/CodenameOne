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
package com.codename1.impl.interp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The source rule (App Store guideline 2.5.2): every class of the project must
 * have its source in the push, while classes from a cn1lib may run without
 * it. Driven through the real writer and reader.
 */
class InterpSourceRuleTest {

    private static final String APP = "package app;\n"
            + "public class Main {\n"
            + "  class Inner { }\n"
            + "  public static void main(String[] a) {\n"
            + "    new Main().new Inner();\n"
            + "    Runnable r = () -> lib.Helper.help();\n"
            + "    r.run();\n"
            + "    new Object() { };\n"
            + "  }\n"
            + "}\n";
    private static final String HELPER = "package app;\npublic class Helper2 { }\n";
    private static final String LIB = "package lib;\n"
            + "public class Helper {\n"
            + "  public static void help() { Runnable r = () -> { }; r.run(); }\n"
            + "}\n";

    private final Class<?> writerClass;

    InterpSourceRuleTest() throws Exception {
        writerClass = Class.forName("com.codename1.tools.translator.InterpBundleWriter");
    }

    private static Path compile() throws Exception {
        Path dir = Files.createTempDirectory("interp-source-rule");
        Path app = dir.resolve("Main.java");
        Path helper = dir.resolve("Helper2.java");
        Path lib = dir.resolve("Helper.java");
        Files.write(app, APP.getBytes(StandardCharsets.UTF_8));
        Files.write(helper, HELPER.getBytes(StandardCharsets.UTF_8));
        Files.write(lib, LIB.getBytes(StandardCharsets.UTF_8));
        int rc = javax.tools.ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "-g", "-nowarn", "-d", dir.toString(), app.toString(), helper.toString(), lib.toString());
        assertTrue(rc == 0, "test sources compile");
        return dir;
    }

    private void add(Object w, String method, File f) throws Exception {
        writerClass.getMethod(method, byte[].class).invoke(w, (Object) Files.readAllBytes(f.toPath()));
    }

    private InterpBundle build(Path dir, boolean libraryMarked, boolean helperSource) throws Exception {
        Object w = writerClass.getDeclaredConstructor().newInstance();
        File[] appClasses = dir.resolve("app").toFile().listFiles();
        for (File f : appClasses) {
            add(w, "addClass", f);
        }
        add(w, libraryMarked ? "addLibraryClass" : "addClass", dir.resolve("lib/Helper.class").toFile());
        Method addSource = writerClass.getMethod("addSource", String.class, String.class);
        addSource.invoke(w, "app/Main.java", APP);
        if (helperSource) {
            addSource.invoke(w, "app/Helper2.java", HELPER);
        }
        writerClass.getMethod("setMainClass", String.class).invoke(w, "app/Main");
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        writerClass.getMethod("write", java.io.OutputStream.class).invoke(w, bos);
        return InterpBundleReader.read(new ByteArrayInputStream(bos.toByteArray()));
    }

    @Test
    @DisplayName("library classes and their lambdas run without source; inner, anonymous and lambda classes share their outer's")
    void libraryWithoutSourceAccepted() throws Exception {
        InterpBundle b = build(compile(), true, true);
        assertTrue(b.isLibraryClass("lib/Helper"));
        assertFalse(b.isLibraryClass("app/Main"));
        assertTrue(b.findClass("app/Main$Inner") != null, "inner class is in the bundle");
    }

    @Test
    @DisplayName("a project class without source is refused, and named")
    void projectClassWithoutSourceRefused() throws Exception {
        final Path dir = compile();
        IOException e = assertThrows(IOException.class, () -> build(dir, true, false));
        assertTrue(e.getMessage().indexOf("app.Helper2") >= 0, e.getMessage());
        assertFalse(e.getMessage().indexOf("app.Main") >= 0, e.getMessage());
    }

    @Test
    @DisplayName("an unmarked third-party class without source is refused")
    void unmarkedLibraryRefused() throws Exception {
        final Path dir = compile();
        IOException e = assertThrows(IOException.class, () -> build(dir, false, true));
        assertTrue(e.getMessage().indexOf("lib.Helper") >= 0, e.getMessage());
    }
}
