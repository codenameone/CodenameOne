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

/// ThisFieldHoist caches a final array field's length and element pointer for the whole
/// method. A null array caches length 0, so every access must still take the checked path
/// on the real array and throw what it always threw; an index past the end must still
/// throw; and a NON-final array field that a call replaces mid-loop must be re-read.
/// The generated C is checked too, so the run cannot pass because nothing was hoisted.
public class ThisFieldHoistIntegrationTest {

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideRuntimeCompilerConfigs")
    public void cachedArrayHeadersKeepJavaSemantics(CompilerHelper.CompilerConfig config) throws Exception {
        Parser.cleanup();
        Path sourceDir = Files.createTempDirectory("this-field-hoist-sources");
        Path classesDir = Files.createTempDirectory("this-field-hoist-classes");
        Path javaFile = sourceDir.resolve("HoistApp.java");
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

        Path outputDir = Files.createTempDirectory("this-field-hoist-output");
        CleanTargetIntegrationTest.runTranslator(classesDir, outputDir, "HoistApp");
        Path distDir = outputDir.resolve("dist");
        String generated = new String(Files.readAllBytes(distDir.resolve("HoistApp-src").resolve("HoistApp.c")),
                StandardCharsets.UTF_8);
        assertTrue(generated.contains("__cn1f_HoistApp_a_data"), "the final array was not hoisted");
        assertTrue(generated.contains("cn1_view_element_float("), "the float reads do not use the cached header");
        assertTrue(generated.contains("CN1_VIEW_LENGTH("), "a.length does not use the cached length");
        assertTrue(generated.contains("if (__builtin_expect((unsigned int)(__cn1AjR_i) >= (unsigned int)(__cn1f_HoistApp_a_len), 0))"),
                "an element compared in a loop condition is not checked against the cached length");
        assertTrue(!generated.contains("__cn1f_HoistApp_swap"), "the non-final field was hoisted");
        // subSum() reads a subclass's final array through a cast of this, which emits
        // nothing: it must stay where it is, or a plain HoistApp would read past its end.
        String subSum = generated.substring(generated.indexOf("HoistApp_subSum___R_int(CODENAME_ONE_THREAD_STATE"));
        subSum = subSum.substring(0, subSum.indexOf("\n}"));
        assertTrue(subSum.contains("get_field_HoistSub_extra(__cn1ThisObject)"),
                "subSum() must read the subclass field through this, or the check below proves nothing:\n" + subSum);
        assertTrue(!generated.contains("__cn1f_HoistSub_extra"), "a subclass field was hoisted into a base method");
        String argSum = generated.substring(generated.indexOf("HoistApp_argSum___int_1ARRAY_int_R_int(CODENAME_ONE_THREAD_STATE"));
        assertTrue(argSum.substring(0, argSum.indexOf("\n}")).contains("__cn1a_0_data"), "the array argument was not hoisted");
        // compound() is the stack path of a replayed compound assignment: the right-hand
        // side is an unboxing call, so the element load cannot fold and the replayed
        // operands are printed as pushes. Both conditions are needed for the run below to
        // mean anything -- no DUP2 (the operands were replayed) and an unfolded LALOAD.
        String compound = generated.substring(generated.indexOf("HoistApp_compound___java_lang_Integer_int_R_long(CODENAME_ONE_THREAD_STATE"));
        compound = compound.substring(0, compound.indexOf("\n}"));
        assertTrue(!compound.contains("BC_DUP2"), "the compound operands were not replayed:\n" + compound);
        assertTrue(compound.contains("/* LALOAD */"), "the replayed load folded, so the stack path is untested:\n" + compound);
        // replay() and bumpQ(): both right-hand sides change the index after the element is
        // read (an IINC, then a call that writes the field the index comes from); the run
        // checks that the load and the store still use the index from before the change.
        // replay()'s array is a final field and its index a local, so its DUP2 is replayed.
        // bumpQ()'s index is a mutable field, which a replay would read twice, so it keeps
        // the DUP2 and its one read.
        String replay = generated.substring(generated.indexOf("HoistApp_replay___R_java_lang_String(CODENAME_ONE_THREAD_STATE"));
        replay = replay.substring(0, replay.indexOf("\n}"));
        assertTrue(!replay.contains("BC_DUP2"), "the replay() operands were not replayed:\n" + replay);
        String bumpQ = generated.substring(generated.indexOf("HoistApp_bumpQ__(CODENAME_ONE_THREAD_STATE"));
        bumpQ = bumpQ.substring(0, bumpQ.indexOf("\n}"));
        assertTrue(bumpQ.contains("BC_DUP2"), "a mutable index field was replayed:\n" + bumpQ);

        Path cmakeLists = distDir.resolve("CMakeLists.txt");
        CleanTargetIntegrationTest.replaceLibraryWithExecutableTarget(cmakeLists, "HoistApp-src");
        Path buildDir = distDir.resolve("build");
        Files.createDirectories(buildDir);
        CleanTargetIntegrationTest.runCommand(Arrays.asList("cmake", "-S", distDir.toString(), "-B", buildDir.toString(),
                "-DCMAKE_C_COMPILER=clang", "-DCMAKE_OBJC_COMPILER=clang"), distDir);
        CleanTargetIntegrationTest.runCommand(Arrays.asList("cmake", "--build", buildDir.toString()), distDir);
        String out = CleanTargetIntegrationTest.runCommand(
                Arrays.asList(buildDir.resolve("HoistApp").toString()), buildDir);
        // The same lines a JVM prints for this program.
        for (String line : new String[] {"fill 135", "float 22.5", "len 135", "over aioobe", "writeOver aioobe 45", "cond 9", "condOver aioobe", "argSum 45", "argNull npe", "argOver aioobe", "argSwap 1466",
                "mutable 45035", "null npe", "nullWrite npe", "compound 671", "subSum 4 10", "replay 3 3 2 11 9 2"}) {
            assertTrue(out.contains(line), "missing '" + line + "' in:\n" + out);
        }
    }

    private static String appSource() {
        return "public class HoistApp {\n"
                + "    final int n;\n"
                + "    final int[] a;\n"
                + "    final float[] f;\n"
                + "    int[] swap;\n"
                + "    final long[] acc = new long[8];\n"
                + "    final int[] ic = {5, 6, 9};\n"
                + "    HoistApp(int n, boolean nul) {\n"
                + "        this.n = n; a = nul ? null : new int[n]; f = new float[n]; swap = new int[n];\n"
                + "    }\n"
                + "    int fill() { int s = 0; for (int i = 0; i < n; i++) { a[i] = i * 3; s += a[i]; } return s; }\n"
                + "    float fl() { float s = 0; for (int i = 0; i < n; i++) { f[i] = i * 0.5f; s += f[i]; } return s; }\n"
                + "    int len() { int s = 0; for (int i = 0; i < a.length; i++) { s += a[i]; } return s; }\n"
                + "    int over() { int s = 0; for (int i = 0; i <= n; i++) { s += a[i]; } return s; }\n"
                + "    void writeOver() { for (int i = 0; i <= n; i++) { a[i] = i; } }\n"
                + "    int sum() { int s = 0; for (int i = 0; i < n; i++) { s += a[i]; } return s; }\n"
                + "    void nullWrite() { for (int i = 0; i < n; i++) { a[i] = i; } }\n"
                + "    int cond() { int s = 0; for (int q = 0; q < a[n - 1]; q++) { s++; } return s; }\n"
                + "    int condOver() { int s = 0; for (int q = 0; q < a[n]; q++) { s++; } return s; }\n"
                + "    void replace() { swap = new int[n]; }\n"
                + "    static int argSum(int[] x, int n) { int s = 0; for (int i = 0; i < n; i++) { s += x[i]; } return s; }\n"
                + "    static int argSwap(int[] x, int[] y) {\n"
                + "        int s = 0;\n"
                + "        for (int i = 0; i < x.length; i++) { if (i == 5) { x = y; } s += x[i]; }\n"
                + "        return s;\n"
                + "    }\n"
                + "    int mutable() {\n"
                + "        int s = 0;\n"
                + "        for (int i = 0; i < n; i++) { if (i == n / 2) { replace(); } swap[i] = i; s += swap[i]; }\n"
                + "        int t = 0;\n"
                + "        for (int i = 0; i < n; i++) { t += swap[i]; }\n"
                + "        return s * 1000 + t;\n"
                + "    }\n"
                + "    int subSum() {\n"
                + "        int s = 0;\n"
                + "        for (int i = 0; i < 4; i++) { if (this instanceof HoistSub) { s += ((HoistSub) this).extra[i]; } else { s++; } }\n"
                + "        return s;\n"
                + "    }\n"
                + "    int idx = 1;\n"
                + "    int bump() { idx = 2; return 5; }\n"
                + "    final int[] r = {1, 2, 3, 4};\n"
                + "    final int[] q = {5, 6, 9};\n"
                + "    void bumpQ() { q[idx] += bump(); }\n"
                + "    String replay() {\n"
                + "        int i = 1;\n"
                + "        r[i] += i++;\n"
                + "        bumpQ();\n"
                + "        return r[1] + \" \" + r[2] + \" \" + i + \" \" + q[1] + \" \" + q[2] + \" \" + idx;\n"
                + "    }\n"
                + "    long compound(Integer v, int k) {\n"
                + "        acc[0] += v.intValue(); acc[k] += v.intValue(); acc[6] += v.intValue();\n"
                + "        ic[2] -= v.intValue(); ic[k] *= 3;\n"
                + "        return (acc[0] + acc[k] + acc[6]) * 31 + ic[2] + ic[k];\n"
                + "    }\n"
                + "    public static void main(String[] args) {\n"
                + "        HoistApp h = new HoistApp(10, false);\n"
                + "        System.out.println(\"fill \" + h.fill());\n"
                + "        System.out.println(\"float \" + h.fl());\n"
                + "        System.out.println(\"len \" + h.len());\n"
                + "        try { h.over(); System.out.println(\"over none\"); }\n"
                + "        catch (ArrayIndexOutOfBoundsException e) { System.out.println(\"over aioobe\"); }\n"
                + "        try { h.writeOver(); System.out.println(\"writeOver none\"); }\n"
                + "        catch (ArrayIndexOutOfBoundsException e) { System.out.println(\"writeOver aioobe \" + h.sum()); }\n"
                + "        System.out.println(\"cond \" + h.cond());\n"
                + "        try { h.condOver(); System.out.println(\"condOver none\"); }\n"
                + "        catch (ArrayIndexOutOfBoundsException e) { System.out.println(\"condOver aioobe\"); }\n"
                + "        System.out.println(\"mutable \" + h.mutable());\n"
                + "        System.out.println(\"argSum \" + argSum(h.a, 10));\n"
                + "        try { argSum(null, 3); System.out.println(\"argNull none\"); }\n"
                + "        catch (NullPointerException e) { System.out.println(\"argNull npe\"); }\n"
                + "        try { argSum(h.a, 11); System.out.println(\"argOver none\"); }\n"
                + "        catch (ArrayIndexOutOfBoundsException e) { System.out.println(\"argOver aioobe\"); }\n"
                + "        int[] big = new int[12];\n"
                + "        for (int i = 0; i < 12; i++) { big[i] = 200 + i; }\n"
                + "        System.out.println(\"argSwap \" + argSwap(h.a, big));\n"
                + "        System.out.println(\"compound \" + h.compound(Integer.valueOf(7), 1));\n"
                + "        System.out.println(\"subSum \" + h.subSum() + \" \" + new HoistSub().subSum());\n"
                + "        System.out.println(\"replay \" + h.replay());\n"
                + "        HoistApp z = new HoistApp(4, true);\n"
                + "        try { z.sum(); System.out.println(\"null none\"); }\n"
                + "        catch (NullPointerException e) { System.out.println(\"null npe\"); }\n"
                + "        try { z.nullWrite(); System.out.println(\"nullWrite none\"); }\n"
                + "        catch (NullPointerException e) { System.out.println(\"nullWrite npe\"); }\n"
                + "    }\n"
                + "}\n"
                + "class HoistSub extends HoistApp {\n"
                + "    final int[] extra = {1, 2, 3, 4};\n"
                + "    HoistSub() { super(4, false); }\n"
                + "}\n";
    }
}
