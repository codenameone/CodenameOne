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

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What `JavascriptIncremental` emits is loaded on its own into a VM that is already
/// running (the browser IDE preview and the Playground), so it may call only what it
/// defines or what the host exports.
///
/// The bundle writer gives a class allocated inside a loop an allocation function,
/// `cn1_<class>___NEW__`, and defines those functions once in the bundle's tail. An
/// incremental translation has no tail: it used to name the function at the site and
/// define it nowhere, so the first loop that allocated an application DTO or a
/// `BorderLayout` failed in the preview with "cn1_..___NEW__ is not defined", after
/// compiling cleanly.
///
/// The bundle also caches a string literal read inside a loop in `_Lc[n]`, an array the
/// whole VM shares. An incremental translation numbers those slots from 0 as the host's
/// own translation did, so a loop reading "Yoga class" was handed whatever text the host
/// had cached at that index, and nothing failed.
class JavascriptIncrementalLoopTest {

    private static final String SOURCE = String.join("\n",
            "package inc;",
            "public class Maker {",
            "    static final class Holder {",
            "        int value;",
            "        Holder(int value) { this.value = value; }",
            "    }",
            "    public static Object[] make(int n) {",
            "        Object[] out = new Object[n];",
            "        for (int i = 0; i < n; i++) {",
            "            out[i] = new Holder(i);",
            "        }",
            "        return out;",
            "    }",
            "    public static Object[] makeHostObjects(int n) {",
            "        Object[] out = new Object[n];",
            "        for (int i = 0; i < n; i++) {",
            "            out[i] = new StringBuilder();",
            "        }",
            "        return out;",
            "    }",
            "    public static Object[] makeText(int n) {",
            "        Object[] out = new Object[n];",
            "        for (int i = 0; i < n; i++) {",
            "            out[i] = \"Yoga class\";",
            "        }",
            "        return out;",
            "    }",
            "}",
            "");

    /// The translation of SOURCE, which is all these tests read.
    private static String js;
    /// The same with `Maker`, and not `Maker.Holder`, left as it was generated.
    private static String plain;

    @BeforeAll
    static void translate() throws Exception {
        js = translateMaker(Collections.<String>emptySet());
        plain = translateMaker(Collections.singleton("inc/Maker"));
    }

    @Test
    void anAllocationInALoopCallsNoFunctionOnlyTheBundleTailDefines() {
        assertTrue(js.contains("_O(\"inc_Maker_Holder\")"), "the application class is not allocated in the loop:\n" + js);
        assertTrue(js.contains("_O(\"java_lang_StringBuilder\")"), "the host class is not allocated in the loop:\n" + js);
        assertFalse(js.contains("___NEW__"), "an allocation function is called and defined nowhere:\n" + js);
    }

    @Test
    void aLiteralInALoopStaysOutOfTheHostsLiteralSlots() {
        assertTrue(js.contains("_L(\"Yoga class\")"), "the loop's literal was not translated:\n" + js);
        assertFalse(js.contains("_Lc["), "a literal slot is shared with the host's own literals:\n" + js);
    }

    /// Leaving a class unoptimized trades its speed for the time the text passes take. It
    /// must still define and name everything the optimized one does.
    @Test
    void anUnoptimizedClassDefinesTheSameFunctions() {
        assertFalse(js.equals(plain), "the class was optimized all the same");
        assertEquals(definitions(js), definitions(plain));
        assertFalse(plain.contains("___NEW__"), "an allocation function is called and defined nowhere:\n" + plain);
        assertFalse(plain.contains("_Lc["), "a literal slot is shared with the host's own literals:\n" + plain);
    }

    /// One method can be left out by name: a long one that runs once, in a class whose others
    /// are worth optimizing.
    @Test
    void oneMethodIsLeftUnoptimized() throws Exception {
        String one = translateMaker(Collections.singleton("inc/Maker#make"));
        assertFalse(one.equals(js), "the method was optimized all the same");
        assertFalse(one.equals(plain), "the rest of the class was left out as well");
        assertEquals(definitions(js), definitions(one));
    }

    private static Set<String> definitions(String translation) {
        Set<String> names = new TreeSet<>();
        Matcher m = Pattern.compile("function\\*?\\s+(cn1_inc_\\w+)").matcher(translation);
        while (m.find()) {
            names.add(m.group(1));
        }
        assertFalse(names.isEmpty(), "no function of the application was found:\n" + translation);
        return names;
    }

    /// What a translation keeps of the one before must not show in what comes out.
    @Test
    void translatedAgainItIsTheSame() throws Exception {
        String first = translateMaker(Collections.<String>emptySet());
        assertEquals(first, again.call());
        assertEquals(first, again.call());
    }

    private static java.util.concurrent.Callable<String> again;

    private static String translateMaker(Set<String> unoptimized) throws Exception {
        CompilerHelper.CompilerConfig config = selectCompiler();
        assertNotNull(config, "No JavaAPI-compatible compiler available");
        Path javaApiDir = Files.createTempDirectory("incremental-alloc-japi");
        CompilerHelper.compileJavaAPI(javaApiDir, config);

        Path sourceDir = Files.createTempDirectory("incremental-alloc-src");
        Path classesDir = Files.createTempDirectory("incremental-alloc-classes");
        Path source = sourceDir.resolve("Maker.java");
        Files.write(source, SOURCE.getBytes(StandardCharsets.UTF_8));
        List<String> args = new ArrayList<>();
        args.add("-source");
        args.add(config.targetVersion);
        args.add("-target");
        args.add(config.targetVersion);
        args.add(CompilerHelper.useClasspath(config) ? "-classpath" : "-bootclasspath");
        args.add(javaApiDir.toString());
        args.add("-d");
        args.add(classesDir.toString());
        args.add(source.toString());
        assertEquals(0, CompilerHelper.compile(config.jdkHome, args), CompilerHelper.getLastErrorLog());

        Map<String, byte[]> user = new LinkedHashMap<>();
        try (Stream<Path> files = Files.walk(classesDir)) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".class"))::iterator) {
                String name = classesDir.relativize(p).toString().replace('\\', '/');
                user.put(name.substring(0, name.length() - ".class".length()), Files.readAllBytes(p));
            }
        }
        again = () -> JavascriptIncremental.translate(user, name -> {
            try {
                Path p = javaApiDir.resolve(name + ".class");
                return Files.exists(p) ? Files.readAllBytes(p) : null;
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }, unoptimized);
        return again.call();
    }

    private static CompilerHelper.CompilerConfig selectCompiler() {
        for (String target : new String[] {"11", "17", "21", "25", "1.8"}) {
            for (CompilerHelper.CompilerConfig config : CompilerHelper.getAvailableCompilers(target)) {
                if (CompilerHelper.isJavaApiCompatible(config)) {
                    return config;
                }
            }
        }
        return null;
    }
}
