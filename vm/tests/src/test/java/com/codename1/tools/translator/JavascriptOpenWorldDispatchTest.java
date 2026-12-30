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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// In an open-world bundle (`JavascriptOpenWorld`) a method with one body today may get
/// another from a class that is loaded later, so a call to it has to be dispatched.
///
/// `Graphics.drawImage()` calls `DynamicImage.drawImageImpl()`, which one class of the
/// framework overrides. The site called that body directly, so a `DynamicImage` of an
/// application loaded into the bundle ran a body it does not have, on fields it does not
/// have, and failed with a `NullPointerException` whenever it was painted.
class JavascriptOpenWorldDispatchTest {
    private static final String SOURCE = String.join("\n",
            "public class OpenWorldApp {",
            "    static abstract class Shape {",
            "        abstract int area(int by);",
            "        final int fixed(int by) { return by * 3; }",
            "    }",
            "    static class Square extends Shape {",
            "        int area(int by) { return by * by; }",
            "    }",
            "    interface Sized { int width(int by); }",
            "    static class Wide implements Sized {",
            "        public final int width(int by) { return by + 7; }",
            "    }",
            "    static int across(Sized s, int by) { return s.width(by); }",
            "    static Sized sized = new Wide();",
            "    static class Row {",
            "        int size(int by) { return by + 2; }",
            "        int twice(int by) { return size(by) * 2; }",
            "    }",
            "    static int measure(Shape s, int by) { return s.area(by); }",
            "    static int still(Shape s, int by) { return s.fixed(by); }",
            "    static Shape shape = new Square();",
            "    static int result;",
            "    public static void main(String[] args) {",
            "        for (int i = 0; i < 3; i++) {",
            "            result += measure(shape, i) + still(shape, i) + across(sized, i) + new Row().twice(i);",
            "        }",
            "    }",
            "}",
            "");

    @Test
    void aMethodThatCanBeOverriddenLaterIsDispatched() throws Exception {
        String js = translate("OpenWorldApp_Shape");
        assertFalse(calls(js, "measure", "cn1_OpenWorldApp_Square_area"), "the one body there is was called directly:\n" + body(js, "measure"));
        assertTrue(calls(js, "still", "cn1_OpenWorldApp_Shape_fixed"), "a final method has no other body:\n" + body(js, "still"));
        assertFalse(calls(translate("OpenWorldApp_Sized"), "across", "cn1_OpenWorldApp_Wide_width"), "another class can implement the interface:\n" + body(js, "across"));
    }

    /// `ConversationList` calls its own `createRow()`, and nothing in the bundle extends it.
    /// A class like that was taken for a final one, so the rows of an application that
    /// overrides the method were never asked for.
    @Test
    void aClassThatNothingExtendsYetIsNotFinal() throws Exception {
        assertFalse(calls(translate("OpenWorldApp_Row"), "Row_twice", "cn1_OpenWorldApp_Row_size"), "an override that is loaded later would not be called");
        assertTrue(calls(translate(null), "Row_twice", "cn1_OpenWorldApp_Row_size"), "nothing can be added to this bundle");
    }

    @Test
    void aClosedBundleStillCallsTheOneBodyDirectly() throws Exception {
        String js = translate(null);
        assertTrue(calls(js, "measure", "cn1_OpenWorldApp_Square_area"), "nothing can be added to this bundle:\n" + body(js, "measure"));
    }

    private static boolean calls(String js, String method, String target) {
        return body(js, method).contains(target);
    }

    /// What `method` of the application was translated to.
    private static String body(String js, String method) {
        Matcher m = Pattern.compile("function\\*? cn1_OpenWorldApp_" + method + "_[^{]*\\{.*?\n\\}", Pattern.DOTALL).matcher(js);
        StringBuilder all = new StringBuilder();
        while (m.find()) {
            all.append(m.group()).append('\n');
        }
        assertTrue(all.length() > 0, method + " is not in the bundle");
        return all.toString();
    }

    private static String translate(String open) throws Exception {
        CompilerHelper.CompilerConfig config = null;
        for (String target : new String[] {"11", "17", "21", "25", "1.8"}) {
            for (CompilerHelper.CompilerConfig c : CompilerHelper.getAvailableCompilers(target)) {
                config = config == null && CompilerHelper.isJavaApiCompatible(c) ? c : config;
            }
        }
        assertTrue(config != null, "No JavaAPI-compatible compiler available");
        Path source = Files.createTempDirectory("open-world-src");
        Path classes = Files.createTempDirectory("open-world-classes");
        Files.write(source.resolve("OpenWorldApp.java"), SOURCE.getBytes(StandardCharsets.UTF_8));
        JavascriptTargetIntegrationTest.compileAgainstJavaApi(config, source, classes, Files.createTempDirectory("open-world-japi"));
        Path out = Files.createTempDirectory("open-world-out");
        Parser.cleanup();
        JavascriptOpenWorld.setPrefixes(open);
        try {
            JavascriptTargetIntegrationTest.runJavascriptTranslator(classes, out, "OpenWorldApp");
        } finally {
            JavascriptOpenWorld.setPrefixes(null);
        }
        List<Path> parts = new ArrayList<>();
        try (Stream<Path> files = Files.walk(out)) {
            files.filter(f -> f.getFileName().toString().startsWith("translated_app")).forEach(parts::add);
        }
        StringBuilder js = new StringBuilder();
        for (Path p : parts) {
            js.append(new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
        }
        return js.toString();
    }
}
