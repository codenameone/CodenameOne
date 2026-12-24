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

import org.junit.jupiter.params.ParameterizedTest;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Runs scalar-replaced objects whose fields are written after construction, and compares
/// what they print with what a JVM prints. ScalarReplacementTest checks the C text; this
/// checks the C does the same thing as the Java.
///
/// caught() writes its struct inside a try region and reads it after the handler. ParparVM's
/// exceptions are setjmp/longjmp, and C leaves a non-volatile local changed after the setjmp
/// indeterminate after the longjmp, so the struct must be volatile there, as the ordinary
/// locals are. The build is Release on purpose: at -O0 every field lives in memory and a
/// non-volatile struct gives the right answer by accident. With the qualifier stripped from
/// this same C, the Release build printed "caught 48" where the JVM prints "caught 4501325".
///
/// compound() is the `a.n += x` form, whose DUP keeps the object on the heap today; it is
/// here so the comparison covers it if that ever changes.
public class ScalarReplacementIntegrationTest {

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideRuntimeCompilerConfigs")
    public void writtenFieldsKeepJavaSemantics(CompilerHelper.CompilerConfig config) throws Exception {
        Parser.cleanup();
        Path sourceDir = Files.createTempDirectory("scalar-replacement-sources");
        Path classesDir = Files.createTempDirectory("scalar-replacement-classes");
        Path javaFile = sourceDir.resolve("SrApp.java");
        Files.write(javaFile, appSource().getBytes(StandardCharsets.UTF_8));
        Path javaApiDir = Files.createTempDirectory("java-api-classes");
        assertTrue(CompilerHelper.isJavaApiCompatible(config),
                "JDK " + config.jdkVersion + " must target matching bytecode level for JavaAPI");
        CompilerHelper.compileJavaAPI(javaApiDir, config);

        List<String> compileArgs = new ArrayList<>();
        compileArgs.add("-source");
        compileArgs.add(config.targetVersion);
        compileArgs.add("-target");
        compileArgs.add(config.targetVersion);
        if (CompilerHelper.useClasspath(config)) {
            compileArgs.add("-classpath");
        } else {
            compileArgs.add("-Xlint:-options");
            compileArgs.add("-bootclasspath");
        }
        compileArgs.add(javaApiDir.toString());
        compileArgs.add("-d");
        compileArgs.add(classesDir.toString());
        compileArgs.add(javaFile.toString());
        assertEquals(0, CompilerHelper.compile(config.jdkHome, compileArgs), "compilation failed with " + config);
        CompilerHelper.copyDirectory(javaApiDir, classesDir);

        Path outputDir = Files.createTempDirectory("scalar-replacement-output");
        CleanTargetIntegrationTest.runTranslator(classesDir, outputDir, "SrApp");
        Path distDir = outputDir.resolve("dist");
        String generated = new String(Files.readAllBytes(distDir.resolve("SrApp-src").resolve("SrApp.c")),
                StandardCharsets.UTF_8);
        // Each run below only means something if the method was really scalar-replaced, with
        // its field writes going to the struct: otherwise it is a heap object and passes
        // whatever the transform does.
        for (String m : new String[] {"caught___int_1ARRAY_R_int", "bounce___float_float_R_float", "reuse___int_R_int"}) {
            String body = body(generated, "SrApp_" + m);
            assertTrue(body.contains("scalar-replaced PUTFIELD"), m + " writes no field of a scalar-replaced object:\n" + body);
        }
        // The method that catches keeps its struct volatile; one that does not, does not.
        assertTrue(body(generated, "SrApp_caught___int_1ARRAY_R_int").contains("volatile struct obj__"),
                "caught() writes its struct in a try region, so it must be volatile");
        assertTrue(!body(generated, "SrApp_bounce___float_float_R_float").contains("volatile struct obj__"),
                "bounce() catches nothing, so its struct must stay a plain local SROA can promote");
        // stored() puts the object in another object's field, so it escapes and must stay on
        // the heap.
        assertTrue(!body(generated, "SrApp_stored___SrApp_Box_R_int").contains("__cn1sr_"),
                "an object stored into another object's field was scalar-replaced");

        Path cmakeLists = distDir.resolve("CMakeLists.txt");
        CleanTargetIntegrationTest.replaceLibraryWithExecutableTarget(cmakeLists, "SrApp-src");
        Path buildDir = distDir.resolve("build");
        Files.createDirectories(buildDir);
        CleanTargetIntegrationTest.runCommand(Arrays.asList("cmake", "-S", distDir.toString(), "-B", buildDir.toString(),
                "-DCMAKE_C_COMPILER=clang", "-DCMAKE_OBJC_COMPILER=clang", "-DCMAKE_BUILD_TYPE=Release"), distDir);
        CleanTargetIntegrationTest.runCommand(Arrays.asList("cmake", "--build", buildDir.toString()), distDir);
        String out = CleanTargetIntegrationTest.runCommand(
                Arrays.asList(buildDir.resolve("SrApp").toString()), buildDir);
        // The same lines a JVM prints for this program.
        for (String line : new String[] {"caught 4501325", "compound 978", "bounce 19.5 10.5", "reuse 33", "stored 7"}) {
            assertTrue(out.contains(line), "missing '" + line + "' in:\n" + out);
        }
    }

    private static String body(String generated, String function) {
        int start = generated.indexOf(function + "(CODENAME_ONE_THREAD_STATE");
        assertTrue(start >= 0, "no definition of " + function);
        String rest = generated.substring(start);
        return rest.substring(0, rest.indexOf("\n}"));
    }

    private static String appSource() {
        return "public class SrApp {\n"
                + "    static final class Acc { int n; long t; Acc(int n, long t) { this.n = n; this.t = t; } }\n"
                + "    static final class Vec { float x; float y; Vec(float x, float y) { this.x = x; this.y = y; } }\n"
                + "    static final class Box { Object ref; }\n"
                + "    static int caught(int[] xs) {\n"
                + "        Acc a = new Acc(0, 0L);\n"
                + "        try {\n"
                + "            for (int i = 0; i <= xs.length; i++) { a.n = a.n + xs[i]; a.t = a.t + i; }\n"
                + "        } catch (ArrayIndexOutOfBoundsException e) {\n"
                + "            a.n = a.n + 1000;\n"
                + "        }\n"
                + "        return a.n + (int) a.t * 100000;\n"
                + "    }\n"
                + "    static int compound(int[] xs) {\n"
                + "        Acc a = new Acc(1, 0L);\n"
                + "        try {\n"
                + "            for (int i = 0; i <= xs.length; i++) { a.n += xs[i]; }\n"
                + "        } catch (ArrayIndexOutOfBoundsException e) {\n"
                + "            a.n *= 3;\n"
                + "        }\n"
                + "        return a.n;\n"
                + "    }\n"
                + "    static float bounce(float x, float vx) {\n"
                + "        Vec p = new Vec(x, vx);\n"
                + "        if (p.x > 10) { p.y = -p.y; }\n"
                + "        p.x = p.x + p.y;\n"
                + "        return p.x * 2 + p.y;\n"
                + "    }\n"
                + "    static int reuse(int k) {\n"
                + "        int r;\n"
                + "        { Acc a = new Acc(k, 0L); a.n = a.n * 2; r = a.n; }\n"
                + "        { int z = r + 1; r = z * 3; }\n"
                + "        return r;\n"
                + "    }\n"
                + "    static int stored(Box b) {\n"
                + "        Acc s = new Acc(3, 0L);\n"
                + "        b.ref = s;\n"
                + "        s.n = 7;\n"
                + "        return ((Acc) b.ref).n;\n"
                + "    }\n"
                + "    public static void main(String[] args) {\n"
                + "        int[] xs = new int[10];\n"
                + "        for (int i = 0; i < xs.length; i++) { xs[i] = i * 7 + 1; }\n"
                + "        System.out.println(\"caught \" + caught(xs));\n"
                + "        System.out.println(\"compound \" + compound(xs));\n"
                + "        System.out.println(\"bounce \" + bounce(12f, 1.5f) + \" \" + bounce(3f, 1.5f));\n"
                + "        System.out.println(\"reuse \" + reuse(5));\n"
                + "        System.out.println(\"stored \" + stored(new Box()));\n"
                + "    }\n"
                + "}\n";
    }
}
