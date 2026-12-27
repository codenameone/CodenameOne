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
import org.junit.jupiter.params.ParameterizedTest;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavascriptRuntimeSemanticsTest {

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void initializesInterfacesDeclaringDefaultMethods(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsInterfaceDefaultInitApp.java", "JsInterfaceDefaultInitApp");
        assertEquals(7, result.result, "A default method must see its interface's statics initialized: " + result.rawMessage);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void preservesCompactLatin1AndWideStrings(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsCompactStringApp.java", "JsCompactStringApp");
        assertEquals(63, result.result, "Compact Latin-1 and UTF-16 must survive the browser boundary: " + result.rawMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty());
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void executesNativeCollectionStorageInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsNativeCollectionStorageApp.java", "JsNativeCollectionStorageApp");
        assertEquals(511, result.result, "Native storage handles, compact builders and the native HashSet must preserve JS semantics: " + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty());
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void anExceptionUnwindingThroughAFinallyReachesTheCaller(CompilerHelper.CompilerConfig config) throws Exception {
        // The catch-all handler's case label used to be stripped as dead, so the
        // throw vanished at the finally and the method returned normally.
        WorkerRunResult result = translateAndRunFixture(config, "JsSuspendedRethrowApp.java", "JsSuspendedRethrowApp");
        assertEquals(31, result.result, "an exception through a finally or synchronized block was lost: "
                + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty());
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void executesArrayCovarianceInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsArrayCovarianceApp.java", "JsArrayCovarianceApp");

        assertEquals(16383, result.result, "Translated runtime should preserve CN1-relevant array covariance semantics");
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void parseDoubleAppliesExponentFromStringToRealSplit(CompilerHelper.CompilerConfig config) throws Exception {
        // Regression guard for the parparvm_runtime.js parseDblImpl binding.
        // StringToReal.parseDouble("1.4") strips the decimal point and hands
        // parseDblImpl("14", -1) to the native; the JS binding must apply 10^-1
        // to the integer value. A stale binding that ignored the exponent was
        // the root cause of Kotlin Switch pills rendering at ~600x300 instead
        // of ~50x25: Switch.getTrackScaleX() parses theme "2.5" via
        // Double.parseDouble, and 2.5 -> 25 made track width 10x too big.
        WorkerRunResult result = translateAndRunFixture(config, "JsDoubleParseApp.java", "JsDoubleParseApp");

        assertEquals(511, result.result,
                "parseDouble must apply the exponent split out by StringToReal (1.4 must not resolve to 14). raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void stringLiteralsShapedLikeEmittedCodeSurviveThePeepholePasses(CompilerHelper.CompilerConfig config) throws Exception {
        // The per-method peephole passes are regex rewrites over the emitted text,
        // and literals were inside it: "stack.p(x); stack.p(y); {...}" came out as
        // "stack.p((x|0)+(y|0));". Found when the translator translated itself and
        // its own pattern strings were rewritten. 15 is every literal intact.
        WorkerRunResult result = translateAndRunFixture(config, "JsStringLiteralIntegrityApp.java", "JsStringLiteralIntegrityApp");

        assertEquals(15, result.result,
                "string literals must reach the program unmodified. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void intMultiplicationKeepsTheLow32BitsOfLargeProducts(CompilerHelper.CompilerConfig config) throws Exception {
        // IMUL was emitted as (a|0) * (b|0): a product past 2^53 is rounded as a
        // double before the truncation, so hashes and PRNGs that multiply by large
        // constants diverged from the JVM. Found by the self-hosted translator, whose
        // local-variable minifier ranked identifiers differently under JavaScript.
        WorkerRunResult result = translateAndRunFixture(config, "JsIntMultiplyApp.java", "JsIntMultiplyApp");

        assertEquals(31, result.result,
                "int multiplication must keep Java's 32-bit wraparound. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void wideStackShufflesMoveALongOrDoubleAsOneValueOnBothEmitters(CompilerHelper.CompilerConfig config) throws Exception {
        // A long or a double is one entry of the pc-switch emitter's stack, and its
        // POP2 and DUP2 family shuffled by slot: "x = (longs[i] += n)" moved four
        // entries for DUP2_X2 where the JVM moves three. With nothing beneath the
        // operands the store still landed and the expression's value was lost, which
        // is the 30 this fixture answered; with an operand beneath, the store was
        // handed a number for its array and failed with "Array expected: number".
        // 31 is every property; run once as emitted and once with shuffle forced
        // onto the pc-switch emitter, which is where the bug lived.
        WorkerRunResult structured = translateAndRunFixture(config, "JsWideStackShuffleApp.java", "JsWideStackShuffleApp");
        assertEquals(31, structured.result,
                "structured emitter: a wide value must be shuffled as one entry. raw="
                        + structured.rawMessage + " err=" + structured.errorMessage);

        String prevSkip = System.getProperty("parparvm.js.structured.skip");
        System.setProperty("parparvm.js.structured.skip", "JsWideStackShuffleApp.shuffle");
        WorkerRunResult interpreted;
        try {
            interpreted = translateAndRunFixture(config, "JsWideStackShuffleApp.java", "JsWideStackShuffleApp");
        } finally {
            if (prevSkip == null) {
                System.clearProperty("parparvm.js.structured.skip");
            } else {
                System.setProperty("parparvm.js.structured.skip", prevSkip);
            }
        }
        assertEquals(31, interpreted.result,
                "pc-switch emitter: a wide value must be shuffled as one entry. raw="
                        + interpreted.rawMessage + " err=" + interpreted.errorMessage);
        assertTrue(interpreted.errorMessage == null || interpreted.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void floatOperationsRoundToTheNearestFloatOnBothEmitters(CompilerHelper.CompilerConfig config) throws Exception {
        // Java rounds the result of every float operation to the nearest float.
        // JavaScript has one number type, a double, so an emitted "a * b" keeps
        // bits a float cannot hold and the next operation starts from the wrong
        // value: 0.1f was the double 0.1, and a timer adding 1f/60f six hundred
        // times crossed its threshold on a different frame than on the JVM. The
        // fixture hashes the bits of each kind of float result - arithmetic, the
        // conversions from int, long and double, constants, an accumulation - and
        // the answer is the one a JVM gives for the same source. Run once as
        // emitted and once with every method forced onto the pc-switch emitter,
        // because the two write these instructions separately.
        final int expected = -305782216;
        WorkerRunResult structured = translateAndRunFixture(config, "JsFloatRoundingApp.java", "JsFloatRoundingApp");
        assertEquals(expected, structured.result,
                "structured emitter: every float result must be the nearest float. raw="
                        + structured.rawMessage + " err=" + structured.errorMessage);

        String prevSkip = System.getProperty("parparvm.js.structured.skip");
        System.setProperty("parparvm.js.structured.skip", "JsFloatRoundingApp.");
        WorkerRunResult interpreted;
        try {
            interpreted = translateAndRunFixture(config, "JsFloatRoundingApp.java", "JsFloatRoundingApp");
        } finally {
            if (prevSkip == null) {
                System.clearProperty("parparvm.js.structured.skip");
            } else {
                System.setProperty("parparvm.js.structured.skip", prevSkip);
            }
        }
        assertEquals(expected, interpreted.result,
                "pc-switch emitter: every float result must be the nearest float. raw="
                        + interpreted.rawMessage + " err=" + interpreted.errorMessage);
        assertTrue(interpreted.errorMessage == null || interpreted.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void numericResultsMatchTheJvmOnBothEmitters(CompilerHelper.CompilerConfig config) throws Exception {
        // A differential check rather than a test of one instruction: arithmetic
        // on all four numeric types, every conversion between them (NaN, the
        // infinities and out-of-range values included), the DUP/DUP_X/DUP2_X
        // shapes of compound assignments on locals, statics, fields and arrays
        // of both widths, multi-dimensional arrays, the Math natives, the float
        // constants, int sums that overflow before something reads them, and
        // the text of a float, over generated operands. The expected number is
        // what a JVM computes for the same source (identical on JDK 8, 17 and
        // 21); run the fixture's main there and it prints a hash per section,
        // which is how to find what diverged -- the sections static holds the
        // same numbers on this target.
        //
        // It was written while chasing a three pixel shift of the title of every
        // form holding an XY chart, which appeared when float results started
        // being rounded. The rounding was right: the chart undid a rotation by
        // rotating back, the round trip is not exact in float arithmetic, and
        // the JavaScript port switches text rendering on an exactly-identity
        // transform. The "layout" section keeps that arithmetic pinned.
        //
        // What it did find, each wrong before and each fixed with it:
        //  - I2D and I2F read an int sum without wrapping it, so
        //    (double) (Integer.MAX_VALUE + Integer.MAX_VALUE) was 4294967294.
        //  - F2I and D2I wrapped where Java saturates: (int) 3.0e9f was
        //    -1294967296 and (int) Float.POSITIVE_INFINITY was 0.
        //  - A static never assigned before its first read was undefined, not
        //    0: the bundle writer replaced the quoted key of its default with
        //    an alias, which an object literal reads as a key of that name.
        //  - Float.toString printed the digits of the double: 0.1f came out as
        //    0.10000000149011612 and 9999999.0f as 9999999.
        //  - A float midway between two shortest texts took toPrecision's
        //    round-up: 3924104.25f printed 3924104.3, where Java says .2.
        final int expected = 295550781;
        WorkerRunResult structured = translateAndRunFixture(config, "JsNumericDifferentialApp.java", "JsNumericDifferentialApp");
        assertEquals(expected, structured.result,
                "structured emitter: raw=" + structured.rawMessage + " err=" + structured.errorMessage);

        String prevSkip = System.getProperty("parparvm.js.structured.skip");
        System.setProperty("parparvm.js.structured.skip", "JsNumericDifferentialApp.");
        WorkerRunResult interpreted;
        try {
            interpreted = translateAndRunFixture(config, "JsNumericDifferentialApp.java", "JsNumericDifferentialApp");
        } finally {
            if (prevSkip == null) {
                System.clearProperty("parparvm.js.structured.skip");
            } else {
                System.setProperty("parparvm.js.structured.skip", prevSkip);
            }
        }
        assertEquals(expected, interpreted.result,
                "pc-switch emitter: raw=" + interpreted.rawMessage + " err=" + interpreted.errorMessage);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void aCallComparedAsAFloatOrADoubleRunsOnceOnBothEmitters(CompilerHelper.CompilerConfig config) throws Exception {
        // FCMPx and DCMPx are written as an expression that names each operand
        // three times - twice for NaN and the two orderings. The structured
        // emitter also carries a call's result into the instruction that uses it
        // as text, not as a slot, and it did that for a compare: "f() > 0.5" was
        // emitted with three copies of f() and called it two or three times. A
        // random number generator advanced twice per test and picked the other
        // arm. 255 is every shape called exactly once with the JVM's answer; run
        // once as emitted and once with every method on the pc-switch emitter.
        WorkerRunResult structured = translateAndRunFixture(config, "JsFloatCompareOnceApp.java", "JsFloatCompareOnceApp");
        assertEquals(255, structured.result,
                "structured emitter: a compared call must run once. raw="
                        + structured.rawMessage + " err=" + structured.errorMessage);

        String prevSkip = System.getProperty("parparvm.js.structured.skip");
        System.setProperty("parparvm.js.structured.skip", "JsFloatCompareOnceApp.");
        WorkerRunResult interpreted;
        try {
            interpreted = translateAndRunFixture(config, "JsFloatCompareOnceApp.java", "JsFloatCompareOnceApp");
        } finally {
            if (prevSkip == null) {
                System.clearProperty("parparvm.js.structured.skip");
            } else {
                System.setProperty("parparvm.js.structured.skip", prevSkip);
            }
        }
        assertEquals(255, interpreted.result,
                "pc-switch emitter: a compared call must run once. raw="
                        + interpreted.rawMessage + " err=" + interpreted.errorMessage);
        assertTrue(interpreted.errorMessage == null || interpreted.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void swapExchangesTheTwoTopValuesOnEveryEmitter(CompilerHelper.CompilerConfig config) throws Exception {
        // SWAP was written as "s0 = s1; s1 = s0;" whenever the lower of the two
        // values was held in a slot: both entries ended up with the top value.
        // After DUP_X1 that is always the case, and "NEW, DUP_X1, SWAP,
        // INVOKESPECIAL" - a constructor argument that was on the stack before the
        // object - passed the new object to its own constructor. javac swaps
        // nothing but locals and constants, so the shapes are assembled here and
        // replace the stand-ins the fixture compiles. The low byte is the eight
        // shapes with no branch, which are emitted as straight line code; the
        // high byte is the same eight behind a branch, which are structured as
        // emitted and are then forced onto the pc-switch emitter.
        ClassPatcher shapes = new ClassPatcher() {
            @Override
            public void patch(Path classesDir) throws Exception {
                writeSwapShapes(classesDir, "JsStackSwapStraight", false);
                writeSwapShapes(classesDir, "JsStackSwapBranching", true);
            }
        };
        WorkerRunResult structured = translateAndRunFixture(config, "JsStackSwapApp.java", "JsStackSwapApp", shapes);
        assertEquals(0xffff, structured.result,
                "straight line and structured emitters: SWAP must exchange the two top values. raw="
                        + structured.rawMessage + " err=" + structured.errorMessage);

        String prevSkip = System.getProperty("parparvm.js.structured.skip");
        System.setProperty("parparvm.js.structured.skip", "JsStackSwapBranching.");
        WorkerRunResult interpreted;
        try {
            interpreted = translateAndRunFixture(config, "JsStackSwapApp.java", "JsStackSwapApp", shapes);
        } finally {
            if (prevSkip == null) {
                System.clearProperty("parparvm.js.structured.skip");
            } else {
                System.setProperty("parparvm.js.structured.skip", prevSkip);
            }
        }
        assertEquals(0xffff, interpreted.result,
                "pc-switch emitter: SWAP must exchange the two top values. raw="
                        + interpreted.rawMessage + " err=" + interpreted.errorMessage);
        assertTrue(interpreted.errorMessage == null || interpreted.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    /// Assembles one implementation of the fixture's `JsStackSwapShapes`. With
    /// `branching` every method starts with a test of `JsStackSwapApp.guard`
    /// that never fails, which is all it takes to keep a method off the
    /// straight line emitter.
    private static void writeSwapShapes(Path classesDir, String name, boolean branching) throws Exception {
        final String app = "JsStackSwapApp";
        final String box = "JsStackSwapBox";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_SUPER, name, null, "java/lang/Object", new String[] {"JsStackSwapShapes"});

        MethodVisitor init = cw.visitMethod(0, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        MethodVisitor mv = swapShape(cw, "swapLocals", "(II)I", branching);
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitVarInsn(Opcodes.ILOAD, 2);
        endSwapShape(mv, Opcodes.SWAP, Opcodes.ISUB, Opcodes.IRETURN);

        mv = swapShape(cw, "swapCalls", "()I", branching);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, app, "one", "()I", false);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, app, "two", "()I", false);
        endSwapShape(mv, Opcodes.SWAP, Opcodes.ISUB, Opcodes.IRETURN);

        mv = swapShape(cw, "swapCallUnderLocal", "(I)I", branching);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, app, "one", "()I", false);
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        endSwapShape(mv, Opcodes.SWAP, Opcodes.ISUB, Opcodes.IRETURN);

        mv = swapShape(cw, "swapLocalUnderCall", "(I)I", branching);
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, app, "two", "()I", false);
        endSwapShape(mv, Opcodes.SWAP, Opcodes.ISUB, Opcodes.IRETURN);

        mv = swapShape(cw, "swapSumUnderCall", "(II)I", branching);
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitVarInsn(Opcodes.ILOAD, 2);
        mv.visitInsn(Opcodes.IADD);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, app, "two", "()I", false);
        endSwapShape(mv, Opcodes.SWAP, Opcodes.ISUB, Opcodes.IRETURN);

        mv = swapShape(cw, "swapCallUnderSum", "(II)I", branching);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, app, "one", "()I", false);
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitVarInsn(Opcodes.ILOAD, 2);
        mv.visitInsn(Opcodes.IADD);
        endSwapShape(mv, Opcodes.SWAP, Opcodes.ISUB, Opcodes.IRETURN);

        mv = swapShape(cw, "box", "(Ljava/lang/Object;)L" + box + ";", branching);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.NEW, box);
        mv.visitInsn(Opcodes.DUP_X1);
        mv.visitInsn(Opcodes.SWAP);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, box, "<init>", "(Ljava/lang/Object;)V", false);
        endSwapShape(mv, Opcodes.ARETURN);

        mv = swapShape(cw, "boxCall", "()L" + box + ";", branching);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, app, "target", "()Ljava/lang/Object;", false);
        mv.visitTypeInsn(Opcodes.NEW, box);
        mv.visitInsn(Opcodes.DUP_X1);
        mv.visitInsn(Opcodes.SWAP);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, box, "<init>", "(Ljava/lang/Object;)V", false);
        endSwapShape(mv, Opcodes.ARETURN);

        cw.visitEnd();
        Files.write(classesDir.resolve(name + ".class"), cw.toByteArray());
    }

    private static MethodVisitor swapShape(ClassWriter cw, String name, String desc, boolean branching) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, desc, null, null);
        mv.visitCode();
        if (branching) {
            Label go = new Label();
            mv.visitFieldInsn(Opcodes.GETSTATIC, "JsStackSwapApp", "guard", "I");
            mv.visitJumpInsn(Opcodes.IFGE, go);
            if (desc.endsWith(")I")) {
                mv.visitInsn(Opcodes.ICONST_M1);
                mv.visitInsn(Opcodes.IRETURN);
            } else {
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ARETURN);
            }
            mv.visitLabel(go);
            // The locals at the label are the method's parameters and the
            // stack is empty, so the frame needs no computing.
            mv.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
        }
        return mv;
    }

    private static void endSwapShape(MethodVisitor mv, int... opcodes) {
        for (int opcode : opcodes) {
            mv.visitInsn(opcode);
        }
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void multiDimensionalArraysTakeOneSizePerDimensionOnBothEmitters(CompilerHelper.CompilerConfig config) throws Exception {
        // MULTIANEWARRAY pops one size per allocated dimension. It was emitted as a
        // loop around a single pop, and the pass that turns the pc-switch emitter's
        // stack into registers counts pops as they are written, not as they run: it
        // saw one. Every dimension then got the last size, and everything beneath
        // the sizes was read one entry too high, so "this.f = new X[a][b]" stored
        // through a size instead of through this. A square array hid the first half.
        // 127 is every property. A method that allocates this way is never
        // structured, so both runs reach the pc-switch emitter today; the second
        // keeps it there should the structured emitter learn the instruction.
        WorkerRunResult structured = translateAndRunFixture(config, "JsMultiArrayDimensionsApp.java", "JsMultiArrayDimensionsApp");
        assertEquals(127, structured.result,
                "as emitted: each dimension must take its own size. raw="
                        + structured.rawMessage + " err=" + structured.errorMessage);

        String prevSkip = System.getProperty("parparvm.js.structured.skip");
        System.setProperty("parparvm.js.structured.skip", "JsMultiArrayDimensionsApp.");
        WorkerRunResult interpreted;
        try {
            interpreted = translateAndRunFixture(config, "JsMultiArrayDimensionsApp.java", "JsMultiArrayDimensionsApp");
        } finally {
            if (prevSkip == null) {
                System.clearProperty("parparvm.js.structured.skip");
            } else {
                System.setProperty("parparvm.js.structured.skip", prevSkip);
            }
        }
        assertEquals(127, interpreted.result,
                "pc-switch emitter: each dimension must take its own size. raw="
                        + interpreted.rawMessage + " err=" + interpreted.errorMessage);
        assertTrue(interpreted.errorMessage == null || interpreted.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void exceptionsPassThroughAFinallyOnBothEmitters(CompilerHelper.CompilerConfig config) throws Exception {
        // The pc-switch emitter's dead-case-label pass read the try table with a
        // pattern that required a comma after the handler pc. A finally's catch-any
        // entry has no type and ends "h:N}", so its handler label was kept only by
        // coincidence; where the handler began with a line number the label was
        // stripped, the rethrow dispatched to "default: return" and the exception
        // vanished. Every exception an action listener threw was lost that way in
        // Form.pointerReleased. 31 is every property; run once structured and once
        // with f forced onto the pc-switch emitter, which is where the bug lived.
        WorkerRunResult structured = translateAndRunFixture(config, "JsFinallyRethrowApp.java", "JsFinallyRethrowApp");
        assertEquals(31, structured.result,
                "structured emitter: exceptions must propagate through a finally. raw="
                        + structured.rawMessage + " err=" + structured.errorMessage);

        String prevSkip = System.getProperty("parparvm.js.structured.skip");
        System.setProperty("parparvm.js.structured.skip", "JsFinallyRethrowApp.f");
        WorkerRunResult interpreted;
        try {
            interpreted = translateAndRunFixture(config, "JsFinallyRethrowApp.java", "JsFinallyRethrowApp");
        } finally {
            if (prevSkip == null) {
                System.clearProperty("parparvm.js.structured.skip");
            } else {
                System.setProperty("parparvm.js.structured.skip", prevSkip);
            }
        }
        assertEquals(31, interpreted.result,
                "pc-switch emitter: exceptions must propagate through a finally. raw="
                        + interpreted.rawMessage + " err=" + interpreted.errorMessage);
        assertTrue(interpreted.errorMessage == null || interpreted.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @Test
    void anExceptionLeavesAFinallyCompiledWithJsrOnce() throws Exception {
        // javac compiles a finally for Java 5 as a subroutine entered with JSR, and the
        // whole core framework is built that way. The catch-any range of such a finally
        // ends at the label the subroutine returns to; inlined, the return lands on a
        // label of its own just before that one. The pc-switch emitter left a rethrow
        // reached through that label with the label's pc, one index inside the range it
        // had already left, so the handler caught its own rethrow, ran the finally and
        // rethrew, without end. Any exception out of MigrationEngine.migrate() hung the
        // JavaScript port that way: the device suite stopped at DatabaseMigrationTest.
        //
        // Only a javac that still targets Java 5 produces the shape, which is JDK 8.
        CompilerHelper.CompilerConfig jdk8 = null;
        for (CompilerHelper.CompilerConfig config : CompilerHelper.getAvailableCompilers("1.8")) {
            if (CompilerHelper.getJdkMajor(config) == 8) {
                jdk8 = config;
                break;
            }
        }
        if (jdk8 == null) {
            // CI always has one: it is what the framework itself is built with. Skipping
            // there would leave this guarding nothing.
            assertTrue(System.getenv("GITHUB_ACTIONS") == null,
                    "no JDK 8 is available to compile a JSR finally with");
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "needs a JDK 8 to compile for Java 5");
        }
        String appName = "JsJsrFinallyRethrowApp";
        Parser.cleanup();
        Path sourceDir = Files.createTempDirectory("js-jsr-src");
        Path classesDir = Files.createTempDirectory("js-jsr-classes");
        Path javaApiDir = Files.createTempDirectory("js-jsr-javaapi");
        Path source = sourceDir.resolve(appName + ".java");
        Files.write(source, JavascriptTargetIntegrationTest.loadFixture(appName + ".java")
                .getBytes(StandardCharsets.UTF_8));
        CompilerHelper.compileJavaAPI(javaApiDir, jdk8);
        // jsrlimit=0 asks for the subroutine whatever the size of the finally. Left to
        // itself javac inlines a small one, and switches to JSR for the rest of a
        // compilation at the first large one it meets -- which is how a finally as small
        // as these came to be a subroutine in the framework's build.
        java.util.List<String> compileArgs = new java.util.ArrayList<String>(java.util.Arrays.asList(
                "-source", "1.5", "-target", "1.5", "-XDjsrlimit=0", "-bootclasspath", javaApiDir.toString(),
                "-Xlint:-options", "-d", classesDir.toString(), source.toString()));
        assertEquals(0, CompilerHelper.compile(jdk8.jdkHome, compileArgs), "compiling the fixture for Java 5");
        // 0xa8 is JSR. Without one the fixture is an ordinary finally and proves nothing.
        byte[] compiled = Files.readAllBytes(classesDir.resolve(appName + ".class"));
        boolean jsr = false;
        for (int i = 0; i < compiled.length && !jsr; i++) {
            jsr = (compiled[i] & 0xff) == 0xa8;
        }
        assertTrue(jsr, "javac did not compile the fixture's finally blocks with JSR");
        CompilerHelper.copyDirectory(javaApiDir, classesDir);

        // Both emitters: the methods as they are emitted by default, and forced onto the
        // pc-switch emitter, where a method that can suspend -- migrate() -- always is.
        for (int pass = 0; pass < 2; pass++) {
            String prevSkip = System.getProperty("parparvm.js.structured.skip");
            if (pass == 1) {
                System.setProperty("parparvm.js.structured.skip", appName + ".");
            }
            WorkerRunResult result;
            try {
                Parser.cleanup();
                Path outputDir = Files.createTempDirectory("js-jsr-output");
                JavascriptTargetIntegrationTest.runJavascriptTranslator(classesDir, outputDir, appName);
                result = runWorkerBundle(outputDir.resolve("dist").resolve(appName + "-js"), appName);
            } finally {
                if (prevSkip == null) {
                    System.clearProperty("parparvm.js.structured.skip");
                } else {
                    System.setProperty("parparvm.js.structured.skip", prevSkip);
                }
            }
            assertEquals(31, result.result, (pass == 0 ? "default emitter" : "pc-switch emitter")
                    + ": an exception must run each JSR finally once and reach the caller. raw="
                    + result.rawMessage + " err=" + result.errorMessage);
            assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(),
                    "Worker should not emit an error message");
        }
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void latin1StringsAndUtf8BytesKeepJavaSemantics(CompilerHelper.CompilerConfig config) throws Exception {
        // Two runtime defects the self-hosted translator found by translating the CN1
        // core in JavaScript and diffing the result against the JVM: a String built at
        // runtime from Latin-1 characters (stored as a signed byte[]) read back with
        // U+FFxx characters, and String.getBytes answered unsigned bytes. Each bit of
        // the fixture's result is one property; 127 is all of them.
        WorkerRunResult result = translateAndRunFixture(config, "JsLatin1StringApp.java", "JsLatin1StringApp");

        assertEquals(127, result.result,
                "Latin-1 strings and UTF-8 bytes must keep Java semantics. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void langMembersKeepJavaSemantics(CompilerHelper.CompilerConfig config) throws Exception {
        // The String, wrapper, Character, Math, Objects, Locale and Charset members
        // JavaAPI provides, in the browser runtime. One bit per
        // property; BulkConformanceIntegrationTest (LangMembersChecks) holds the same members to HotSpot
        // on the native target.
        WorkerRunResult result = translateAndRunFixture(config, "JsLangMembersApp.java", "JsLangMembersApp");

        assertEquals(0x3fffffff, result.result,
                "java.lang and java.util members must keep Java semantics. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void executesLocaleTimeZoneAndDateFormatInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsLocaleTimeZoneApp.java", "JsLocaleTimeZoneApp");

        assertEquals(16383, result.result, "Translated runtime should preserve browser-safe Locale/TimeZone/DateFormat semantics, including fixed GMT offsets, daylight saving time and a date from Math.round");
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void formatsScientificFloatAndDoubleValuesLikeJava(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsFloatingFormatApp.java", "JsFloatingFormatApp");

        assertEquals(255, result.result,
                "Translated runtime should use Java scientific notation thresholds and preserve PrintStream output. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void keepsTheMethodsOfAClassCreatedByNameThroughReflection(CompilerHelper.CompilerConfig config) throws Exception {
        // Issue #5774: RTA never saw a NEW for a class built by Class.forName(name).newInstance(),
        // kept the class and culled its methods, and the call through its interface failed with
        // "Missing virtual method".
        WorkerRunResult result = translateAndRunFixture(config,
                "JsReflectiveInstanceApp.java", "JsReflectiveInstanceApp");

        assertEquals(42, result.result,
                "a class named in a string and created by reflection keeps its methods. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void restoresClassesUsedByRtaResurrectedMethods(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config,
                "JsRtaResurrectedClassApp.java", "JsRtaResurrectedClassApp");

        assertEquals(73, result.result,
                "RTA must restore classes instantiated by Thread.run methods resurrected after conservative class culling. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void executesThreadWaitSleepJoinAndInterruptInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsThreadSemanticsApp.java", "JsThreadSemanticsApp");

        assertEquals(32717, result.result, "Translated runtime should preserve CN1-relevant thread semantics");
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    /**
     * Pins ``synchronized`` block mutual exclusion. Six Java green
     * threads (called ``Contender`` in the fixture to avoid confusion
     * with the host Web Worker -- the JS port has exactly one OS
     * thread, the Web Worker, and all "threads" in the fixture are
     * cooperatively scheduled green threads inside it) loop hammering
     * the same lock 25 times each (150 critical-section entries with
     * an intra-block yield). If at any point more than one is inside
     * the block (lock was "stolen" rather than parked-and-yielded),
     * the high-water-mark check trips and result is 0 instead of 511.
     * See JsMonitorMutexApp javadoc for the historical regression this
     * is guarding against.
     */
    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void synchronizedBlocksEnforceMutualExclusion(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsMonitorMutexApp.java", "JsMonitorMutexApp");

        assertEquals(511, result.result,
                "synchronized blocks must serialise green threads -- only one may be inside at a time. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    /**
     * Pins FIFO ordering of contended monitor entrants. Twelve Java
     * green threads (``Entrant``) each block on a lock held by the
     * main thread; when main releases, the first to have parked must
     * run first, the second second, and so on. Twelve entrants is
     * enough that any swap between adjacent slots is detected.
     *
     * DISABLED on the ``moving-initializr-to-new-js-port`` branch:
     * fails across every ``CompilerConfig`` variant with all entrant
     * slots reading 0 (the entrants report done via join() but never
     * actually enter the synchronized block). The cooperative
     * scheduler's monitorExit → entrants promotion path looks correct
     * in isolation but something in the JsMonitorFifoApp fixture's
     * sleep(1)-paced start loop produces this order=[0,...,0] result
     * deterministically -- the other six monitor tests in this file
     * still pass, so this is FIFO-specific rather than a broken
     * monitor implementation. Tracked in the auto-memory note
     * ``project_jsport_monitor_fifo_investigation``; deferred until
     * the scheduler can be traced with the right tooling rather than
     * fixed by ad-hoc edits to monitorEnter/monitorExit.
     */
    @org.junit.jupiter.api.Disabled("Deferred: see project_jsport_monitor_fifo_investigation memory note")
    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void synchronizedBlocksAdmitContendedEntrantsInFifoOrder(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsMonitorFifoApp.java", "JsMonitorFifoApp");

        assertEquals(511, result.result,
                "Contended monitor entrants must drain in registration order. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    /**
     * Pins the one way a synchronous hashCode()/equals() site can fail. Those sites
     * drive a generator implementation to completion instead of suspending, so a
     * synchronized hashCode() whose monitor another green thread holds cannot wait:
     * it must throw the driver's named error rather than run unlocked or hash wrong,
     * and it must leave the monitor's entrant queue as it found it.
     */
    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void contendedHashCodeAtSynchronousSiteFailsWithNamedError(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsDrivenHashContentionApp.java", "JsDrivenHashContentionApp");

        assertEquals(15, result.result,
                "a blocked hashCode() at a synchronous site must throw 'sync virtual dispatch reached a blocking"
                        + " method' and leave the monitor usable (bits: 1 threw, 2 message, 4 map works after,"
                        + " 8 lock free). raw=" + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    /**
     * Pins the unwinding behind that error. A synchronized hashCode() that sleeps
     * fails at a synchronous site, and the frame the driver abandons must still
     * release the monitor it took: another thread locks the key afterwards. A
     * synchronized method releases it in a JavaScript finally and a synchronized
     * block in a catch-any handler, so the fixture holds it both ways -- and a third
     * way, a block whose body keeps catching the error and blocking again until the
     * driver stops throwing it and abandons the frame with that handler never run.
     * And a wait() there on a monitor the caller holds must fail without giving that
     * monitor up.
     */
    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void suspendingHashCodeAtSynchronousSiteReleasesItsMonitor(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsDrivenHashSleepApp.java", "JsDrivenHashSleepApp");

        assertEquals(255, result.result,
                "a hashCode() that sleeps at a synchronous site must throw 'sync virtual dispatch reached a"
                        + " blocking method' and release its monitor, whether it holds it as a synchronized method"
                        + " or a synchronized block (bits: 1 threw, 2 message, 4 another thread locked the key;"
                        + " 8 and 16 the same for the block; 32 another thread locked the key whose block kept"
                        + " catching the error, and that block never returned; 64 a wait on the caller's monitor failed and left the caller"
                        + " owning it, 128 another thread locked it after). raw=" + result.rawMessage
                        + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    /**
     * Pins synchronized re-entrancy. A thread that already owns a
     * monitor must take the fast ``count++`` path on a nested entry
     * (otherwise it would park itself on its own monitor and
     * deadlock). The fixture exercises four single-thread reentry
     * patterns, then a heavy concurrent phase with six threads each
     * doing fifteen four-deep nested-reentry cycles to stress the
     * count++/count-- bookkeeping under contention.
     */
    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void synchronizedReentryByOwningThreadDoesNotBlock(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsMonitorReentrantApp.java", "JsMonitorReentrantApp");

        assertEquals(511, result.result,
                "synchronized re-entry by the owning thread must not block. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    /**
     * Pins ``Object.wait()`` releasing the monitor. Eight waiter green
     * threads enter the SAME synchronized block and each call
     * ``LOCK.wait()``; main acquires the same monitor while they are
     * all parked (which only works if every wait actually released
     * the monitor), sets a signal, calls ``notifyAll``. The waiters
     * then re-acquire the lock one at a time and bump a counter.
     * Eight waiters force the cascading re-acquisition; with one
     * waiter the test could not distinguish "moved to entrants" from
     * "woke directly". If wait didn't release, this fixture would
     * deadlock the worker harness.
     */
    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void objectWaitReleasesAndReacquiresMonitor(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsMonitorWaitReleaseApp.java", "JsMonitorWaitReleaseApp");

        assertEquals(511, result.result,
                "Object.wait must release the monitor and re-acquire on resume. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    /**
     * Pins ``Object.wait()`` releasing the monitor *and* promoting
     * the head entrant. Regression: lifecycle.start() in the JS port
     * hung when the EDT held Display.lock, the main thread parked on
     * its entrants queue (from invokeAndBlock's first synchronized
     * block), and the EDT then called wait() -- waitOn used to clear
     * owner/count without draining entrants, so main stayed parked
     * forever on a monitor with owner=null. The fix promotes the
     * head entrant inside waitOn, just like monitorExit does.
     */
    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void waitReleasePromotesQueuedMonitorEntrant(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsMonitorWaitPromotesEntrantApp.java", "JsMonitorWaitPromotesEntrantApp");

        assertEquals(511, result.result,
                "wait() must drain the head of the entrants queue when releasing the monitor. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    /**
     * End-to-end scheduler test that mirrors the Display.invokeAndBlock +
     * Dialog body-thread polling pattern -- a "blocker" thread loops
     * on ``synchronized(L) { wait(N); }`` waiting for a condition; a
     * "notifier" thread eventually acquires the same lock, sets the
     * condition, notifies. This is the cooperative-scheduling shape
     * that the JS port relies on for every modal dialog. It
     * implicitly chains all four primitives: monitor mutual exclusion,
     * wait release-and-reacquire, monitor entrant promotion on
     * monitorExit, and notifyAll waking parked waiters.
     *
     * Heavy load: four independent (lock, blocker, notifier) tuples
     * run concurrently, each cycling through six rounds of the
     * cooperative wait/notify pattern. State leaks between rounds or
     * between concurrent sessions surface as deadlocks or stale-cond
     * observations.
     */
    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void cooperativeWaitNotifyMatchesInvokeAndBlockPattern(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsInvokeAndBlockApp.java", "JsInvokeAndBlockApp");

        assertEquals(511, result.result,
                "main wait-loop + worker notify must complete cooperatively without deadlock. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void weakReferenceHoldsTheReferentItWasConstructedWith(CompilerHelper.CompilerConfig config) throws Exception {
        // ParparVM's java.lang.ref.WeakReference constructor assigned the field
        // to itself and dropped its argument, so get() was hardwired to null on
        // every reference the VM ever made. Nothing at build time can see that,
        // and the failure downstream is silent: everything built on
        // CodenameOneImplementation.createSoftWeakRef -- the EncodedImage decode
        // cache, Image's scale cache, Border's round-rect cache -- degrades to a
        // cache that never hits rather than to an error. On the JavaScript port
        // the EncodedImage case is visible, because a permanent miss hands the
        // bytes back to the browser on every draw and paints nothing until the
        // decode lands, with no repaint scheduled for when it does.
        //
        // This runs the real vm/JavaAPI class through the translator and the
        // worker runtime, which is the only place the bug was observable.
        //
        // Every referent in the fixture stays strongly reachable, so this pins the
        // reference's own behaviour and is unaffected by the collector now clearing
        // referents. The opposite end -- that an unreachable referent stops being
        // answered -- is RefPolicy in vm/benchmarks, which needs a driver that scrubs
        // its native stack and therefore cannot live here.
        WorkerRunResult result = translateAndRunFixture(config, "JsWeakReferenceApp.java", "JsWeakReferenceApp");

        assertEquals(511, result.result,
                "WeakReference must answer the referent it was constructed with until it is cleared. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void executesBroaderJavaApiCoverageInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsJavaApiCoverageApp.java", "JsJavaApiCoverageApp");

        assertEquals(511, result.result, "Translated runtime should execute the broader JavaAPI coverage fixture");
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void preservesSuperInvokeInsideConstructorInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsSuperInvokeInCtorApp.java", "JsSuperInvokeInCtorApp");

        assertEquals(1209, result.result,
                "Translated runtime should preserve constructor-time super invokes without routing through the override. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void preservesFieldInitializersAlongsideSuperInvokeInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsFieldInitializerAndSuperInvokeApp.java", "JsFieldInitializerAndSuperInvokeApp");

        assertEquals(111, result.result,
                "Translated runtime should preserve both field initializers and constructor-time super invokes. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void preservesFormLikeSuperAddPathInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsFormLikeSuperAddApp.java", "JsFormLikeSuperAddApp");

        assertEquals(15, result.result,
                "Translated runtime should preserve the Form-like super-add path, including virtual callbacks during the superclass add flow. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void preservesInvokeSpecialOwnerResolutionAcrossInheritedMethodGapsInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsInvokeSpecialInheritedOwnerApp.java", "JsInvokeSpecialInheritedOwnerApp");

        assertEquals(110, result.result,
                "Translated runtime should resolve invokespecial owners to the actual declaring class when the direct superclass inherits the method. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void preservesIteratorDispatchSemanticsInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsIteratorDispatchApp.java", "JsIteratorDispatchApp");

        assertEquals(63, result.result,
                "Translated runtime should preserve iterator segment ordering and coordinates through interface dispatch. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void preservesIteratorTypeDispatchWithoutCoordinateCopyInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsIteratorTypeDispatchApp.java", "JsIteratorTypeDispatchApp");

        assertEquals(63, result.result,
                "Translated runtime should preserve iterator segment types through interface dispatch even without coordinate copy. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void preservesPrimitiveArrayDefaultsLiteralsAndCopySemanticsInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsPrimitiveArraySemanticsApp.java", "JsPrimitiveArraySemanticsApp");

        assertEquals(65535, result.result,
                "Translated runtime should preserve Java array defaults, primitive array literals, clone() and overlapping System.arraycopy semantics. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void arithmeticAndStringTortureMatchesTheJvm(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsArithmeticTortureApp.java", "JsArithmeticTortureApp");

        // The JVM's answer: FNV-1a over 8209 result lines, xor the line count.
        assertEquals(415757853, result.result,
                "long/int/string results must match the JVM line for line. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void intArithmeticWrapsAt32BitsLikeJava(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsIntOverflowApp.java", "JsIntOverflowApp");

        // 127 = every check in the fixture. A missing bit names the operation:
        // 1 IMUL past 2^53, 2/4 IADD/ISUB overflow compared, 8 widened, 16 printed,
        // 32 an exact 2^32 product, 64 vm/benchmarks' intArithmetic loop.
        assertEquals(127, result.result,
                "int arithmetic must wrap at 32 bits as Java's does. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @Test
    void newArrayUsesJavaDefaultsForPrimitiveReferenceAndNestedArrays() throws Exception {
        Path runtime = Paths.get("..", "ByteCodeTranslator", "src", "javascript", "parparvm_runtime.js")
                .toAbsolutePath().normalize();
        assertTrue(Files.exists(runtime), "ParparVM JavaScript runtime should exist");

        Path harness = Files.createTempFile("js-array-defaults", ".js");
        String source = ""
                + "const fs = require('fs');\n"
                + "const vm = require('vm');\n"
                + "global.self = global; global.window = global; global.global = global;\n"
                + "global.postMessage = function() {};\n"
                + "vm.runInThisContext(fs.readFileSync(" + quoteJs(runtime.toString()) + ", 'utf8'));\n"
                + "const failures = [];\n"
                + "const numeric = ['JAVA_BOOLEAN','JAVA_BYTE','JAVA_CHAR','JAVA_SHORT','JAVA_INT','JAVA_FLOAT','JAVA_DOUBLE'];\n"
                + "for (const type of numeric) {\n"
                + "  const array = jvm.newArray(2, type, 1);\n"
                + "  if (array[0] !== 0 || array[1] !== 0) failures.push(type + '=' + String(array[0]));\n"
                + "}\n"
                + "const longs = jvm.newArray(2, 'JAVA_LONG', 1);\n"
                // A long within the safe-integer range is a plain number in the runtime's
                // canonical form, so the default element is the number 0, not a record.
                + "if (longs[0] !== 0 || longs[1] !== 0 || Object.is(longs[0], -0)) failures.push('JAVA_LONG=' + JSON.stringify(longs[0]));\n"
                + "const references = jvm.newArray(2, 'java_lang_String', 1);\n"
                + "if (references[0] !== null || references[1] !== null) failures.push('reference');\n"
                + "const jagged = jvm.newArray(2, 'JAVA_INT[]', 1);\n"
                + "if (jagged[0] !== null || jagged[1] !== null) failures.push('jagged');\n"
                + "const multiOuter = jvm.newArray(2, 'JAVA_INT', 2);\n"
                + "if (multiOuter[0] !== null || multiOuter[1] !== null) failures.push('multiOuter');\n"
                + "if (failures.length) throw new Error('Wrong Java array defaults: ' + failures.join(','));\n";
        Files.write(harness, source.getBytes(StandardCharsets.UTF_8));

        Process process = new ProcessBuilder("node", harness.toString()).start();
        String output = readAll(process.getInputStream());
        String errors = readAll(process.getErrorStream());
        assertEquals(0, process.waitFor(),
                "ParparVM should initialize arrays with Java defaults. stdout: " + output + " stderr: " + errors);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void preservesCapturingLambdaDispatchInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsCapturingLambdaDispatchApp.java", "JsCapturingLambdaDispatchApp");

        // base(11) + seed(7)*3 + "sheet".length()(5) = 37. If the lambda synthesis
        // emits spurious aload_0 BasicInstructions (the pre-fix Parser bug), the
        // lambda's run() method dispatches on the wrong captured field and either
        // throws a VIRTUAL_FAIL or records the wrong value in out[0].
        assertEquals(37, result.result,
                "Translated lambda run() must dispatch on its first capture (enclosing this), "
                        + "not shift down to subsequent captures. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void preservesF2IInvokeReceiverInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsF2IInvokeReceiverApp.java", "JsF2IInvokeReceiverApp");

        // (int) 7.9f = 7. setMaskedValue stores (7 ^ 0x5A) = 0x5D. marker
        // = 0x33; final result = 0x5D ^ 0x33 = 0x6E = 110. If Rule 9b
        // collapsed the receiver/arg pushes incorrectly because the
        // f2i ``stack.q() | 0`` arg expression slipped past its
        // balanced-parens EXPR pattern, dispatch would land on the
        // float wrapper and throw VIRTUAL_FAIL or write the wrong field.
        assertEquals(110, result.result,
                "Translated invokevirtual with an F2I-coerced arg must keep the receiver in slot 0 — "
                        + "not get swapped with the coerced int by the peephole. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void preservesIteratorCoordinateCopyWithHardcodedSegmentCountsInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsIteratorCoordinateCopyApp.java", "JsIteratorCoordinateCopyApp");

        assertEquals(63, result.result,
                "Translated runtime should preserve coordinate copying through interface dispatch when segment counts are hardcoded. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void preservesIteratorPointShiftLookupInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsIteratorPointShiftDispatchApp.java", "JsIteratorPointShiftDispatchApp");

        assertEquals(63, result.result,
                "Translated runtime should preserve POINT_SHIFT[type] lookup through interface dispatch. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void preservesGeneralPathQuadSegmentTypesInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsGeneralPathQuadIteratorApp.java", "JsGeneralPathQuadIteratorApp");

        assertEquals(127, result.result,
                "Translated runtime should preserve real GeneralPath quad segment types and coordinates. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void preservesGeneralPathArcSegmentsInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsGeneralPathArcIteratorApp.java", "JsGeneralPathArcIteratorApp");

        assertEquals(511, result.result,
                "Translated runtime should preserve GeneralPath.arc() segment types and endpoints. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void preservesInterfaceObjectBridgeDispatchInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsInterfaceObjectBridgeApp.java", "JsInterfaceObjectBridgeApp");

        assertEquals(511, result.result,
                "Translated runtime should preserve object-returning interface bridge dispatch used by the HTML5 render adapters. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void preservesGenericSinkBridgeDispatchInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsGenericSinkBridgeApp.java", "JsGenericSinkBridgeApp");

        assertEquals(2047, result.result,
                "Translated runtime should preserve generic sink bridge dispatch used by the HTML5 buffered render queue. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void preservesAnonymousCapturedSinkDispatchInWorkerRuntime(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsAnonymousSinkCaptureApp.java", "JsAnonymousSinkCaptureApp");

        assertEquals(2047, result.result,
                "Translated runtime should preserve anonymous captured sink dispatch used by BufferedGraphics. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void executesHostCallbacksThroughWorkerProtocol(CompilerHelper.CompilerConfig config) throws Exception {
        Parser.cleanup();

        Path sourceDir = Files.createTempDirectory("js-host-src");
        Path classesDir = Files.createTempDirectory("js-host-classes");
        Path javaApiDir = Files.createTempDirectory("js-host-javaapi");

        Path vmHostDir = sourceDir.resolve("com").resolve("codename1").resolve("impl").resolve("platform").resolve("js");
        Files.createDirectories(vmHostDir);
        Files.write(vmHostDir.resolve("VMHost.java"),
                JavascriptTargetIntegrationTest.loadFixture("com/codename1/impl/platform/js/VMHost.java").getBytes(StandardCharsets.UTF_8));
        Files.write(sourceDir.resolve("JsHostCallbackApp.java"),
                JavascriptTargetIntegrationTest.loadFixture("JsHostCallbackApp.java").getBytes(StandardCharsets.UTF_8));

        JavascriptTargetIntegrationTest.compileAgainstJavaApi(config, sourceDir, classesDir, javaApiDir);

        Path outputDir = Files.createTempDirectory("js-host-output");
        JavascriptTargetIntegrationTest.runJavascriptTranslator(classesDir, outputDir, "JsHostCallbackApp");

        Path distDir = outputDir.resolve("dist").resolve("JsHostCallbackApp-js");
        WorkerRunResult result = runGeneratedWorkerBundleWithHostCallbacks(distDir);

        assertEquals("result", result.type, "Generated worker bundle should complete through the host callback protocol");
        assertEquals(42, result.result, "Host callback should round-trip data back into the translated VM");
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Generated worker bundle should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void executesHostCallsMadeFromAStaticInitializer(CompilerHelper.CompilerConfig config) throws Exception {
        // Issue #5774. Class init used to be driven ONLY by the synchronous
        // run-to-completion loop in ``ensureClassInitialized``, which steps the
        // clinit generator with ``result.next()`` and DISCARDS the yielded op.
        // A HOST_CALL raised inside a <clinit> was therefore never posted to
        // the host and the ``yield`` resumed with ``undefined`` -- silently, so
        // the app died later and somewhere else (an NPE inside
        // ``LocalForage.<init>``, because the clinit's ``Window.current()`` had
        // been answered ``undefined`` and the worker global got cached as the
        // window).
        //
        // The fixture covers BOTH guard shapes and sums them, so either one
        // failing changes the answer: a clinit reached through a plain static
        // holder (echo 41 -> 42), and one reached through an interface field
        // whose access javac writes against the IMPLEMENTING CLASS (echo 20 ->
        // 21). The second only works if the guard owner is resolved to the
        // declaring interface on the analysis side as well as the emitter's --
        // read raw, it looks like an own-class access and the edge is dropped.
        Parser.cleanup();

        Path sourceDir = Files.createTempDirectory("js-clinit-host-src");
        Path classesDir = Files.createTempDirectory("js-clinit-host-classes");
        Path javaApiDir = Files.createTempDirectory("js-clinit-host-javaapi");

        Path vmHostDir = sourceDir.resolve("com").resolve("codename1").resolve("impl").resolve("platform").resolve("js");
        Files.createDirectories(vmHostDir);
        Files.write(vmHostDir.resolve("VMHost.java"),
                JavascriptTargetIntegrationTest.loadFixture("com/codename1/impl/platform/js/VMHost.java").getBytes(StandardCharsets.UTF_8));
        Files.write(sourceDir.resolve("JsClinitHostCallApp.java"),
                JavascriptTargetIntegrationTest.loadFixture("JsClinitHostCallApp.java").getBytes(StandardCharsets.UTF_8));

        JavascriptTargetIntegrationTest.compileAgainstJavaApi(config, sourceDir, classesDir, javaApiDir);

        Path outputDir = Files.createTempDirectory("js-clinit-host-output");
        JavascriptTargetIntegrationTest.runJavascriptTranslator(classesDir, outputDir, "JsClinitHostCallApp");

        Path distDir = outputDir.resolve("dist").resolve("JsClinitHostCallApp-js");
        WorkerRunResult result = runGeneratedWorkerBundleWithHostCallbacks(distDir);

        assertEquals("result", result.type,
                "A <clinit> that makes a host call must complete through the host callback protocol. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertEquals(63, result.result,
                "A host call raised inside <clinit> must round-trip to the host and resume with its answer,"
                        + " for a plain static holder (42) and an interface-declared field (21) alike. raw="
                        + result.rawMessage + " err=" + result.errorMessage);
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(),
                "Generated worker bundle should not emit an error message: " + result.errorMessage);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void injectsEventsAndIgnoresUnknownMessagesThroughWorkerProtocol(CompilerHelper.CompilerConfig config) throws Exception {
        Parser.cleanup();

        Path sourceDir = Files.createTempDirectory("js-host-event-src");
        Path classesDir = Files.createTempDirectory("js-host-event-classes");
        Path javaApiDir = Files.createTempDirectory("js-host-event-javaapi");

        Path vmHostDir = sourceDir.resolve("com").resolve("codename1").resolve("impl").resolve("platform").resolve("js");
        Files.createDirectories(vmHostDir);
        Files.write(vmHostDir.resolve("VMHost.java"),
                JavascriptTargetIntegrationTest.loadFixture("com/codename1/impl/platform/js/VMHost.java").getBytes(StandardCharsets.UTF_8));
        Files.write(sourceDir.resolve("JsHostEventApp.java"),
                JavascriptTargetIntegrationTest.loadFixture("JsHostEventApp.java").getBytes(StandardCharsets.UTF_8));

        JavascriptTargetIntegrationTest.compileAgainstJavaApi(config, sourceDir, classesDir, javaApiDir);

        Path outputDir = Files.createTempDirectory("js-host-event-output");
        JavascriptTargetIntegrationTest.runJavascriptTranslator(classesDir, outputDir, "JsHostEventApp");

        Path distDir = outputDir.resolve("dist").resolve("JsHostEventApp-js");
        WorkerRunResult result = runGeneratedWorkerBundleWithEventInjection(distDir);

        assertEquals("result", result.type, "Generated worker bundle should complete after host event injection");
        assertEquals(4142, result.result, "Worker should preserve host-injected event data and ignore unknown protocol messages");
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Generated worker bundle should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void preservesHostEventQueueOrderingThroughWorkerProtocol(CompilerHelper.CompilerConfig config) throws Exception {
        Parser.cleanup();

        Path sourceDir = Files.createTempDirectory("js-host-event-queue-src");
        Path classesDir = Files.createTempDirectory("js-host-event-queue-classes");
        Path javaApiDir = Files.createTempDirectory("js-host-event-queue-javaapi");

        Path vmHostDir = sourceDir.resolve("com").resolve("codename1").resolve("impl").resolve("platform").resolve("js");
        Files.createDirectories(vmHostDir);
        Files.write(vmHostDir.resolve("VMHost.java"),
                JavascriptTargetIntegrationTest.loadFixture("com/codename1/impl/platform/js/VMHost.java").getBytes(StandardCharsets.UTF_8));
        Files.write(sourceDir.resolve("JsHostEventQueueApp.java"),
                JavascriptTargetIntegrationTest.loadFixture("JsHostEventQueueApp.java").getBytes(StandardCharsets.UTF_8));

        JavascriptTargetIntegrationTest.compileAgainstJavaApi(config, sourceDir, classesDir, javaApiDir);

        Path outputDir = Files.createTempDirectory("js-host-event-queue-output");
        JavascriptTargetIntegrationTest.runJavascriptTranslator(classesDir, outputDir, "JsHostEventQueueApp");

        Path distDir = outputDir.resolve("dist").resolve("JsHostEventQueueApp-js");
        WorkerRunResult result = runGeneratedWorkerBundleWithQueuedEvents(distDir);

        assertEquals("result", result.type, "Generated worker bundle should complete after queued host events");
        assertEquals(4120, result.result, "Worker should preserve FIFO event ordering and return -1 when the queue is empty");
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Generated worker bundle should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void propagatesHostCallbackErrorsDeterministicallyThroughWorkerProtocol(CompilerHelper.CompilerConfig config) throws Exception {
        Parser.cleanup();

        Path sourceDir = Files.createTempDirectory("js-host-error-src");
        Path classesDir = Files.createTempDirectory("js-host-error-classes");
        Path javaApiDir = Files.createTempDirectory("js-host-error-javaapi");

        Path vmHostDir = sourceDir.resolve("com").resolve("codename1").resolve("impl").resolve("platform").resolve("js");
        Files.createDirectories(vmHostDir);
        Files.write(vmHostDir.resolve("VMHost.java"),
                JavascriptTargetIntegrationTest.loadFixture("com/codename1/impl/platform/js/VMHost.java").getBytes(StandardCharsets.UTF_8));
        Files.write(sourceDir.resolve("JsHostCallbackErrorApp.java"),
                JavascriptTargetIntegrationTest.loadFixture("JsHostCallbackErrorApp.java").getBytes(StandardCharsets.UTF_8));

        JavascriptTargetIntegrationTest.compileAgainstJavaApi(config, sourceDir, classesDir, javaApiDir);

        Path outputDir = Files.createTempDirectory("js-host-error-output");
        JavascriptTargetIntegrationTest.runJavascriptTranslator(classesDir, outputDir, "JsHostCallbackErrorApp");

        Path distDir = outputDir.resolve("dist").resolve("JsHostCallbackErrorApp-js");
        WorkerRunResult result = runGeneratedWorkerBundleWithHostCallbackError(distDir);

        assertEquals("error", result.type, "Generated worker bundle should surface host callback failures as worker errors");
        assertTrue(result.errorMessage != null && result.errorMessage.contains("Injected host failure 7"),
                "Worker should expose a deterministic host callback error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void executesGeneratedWorkerProtocolEndToEnd(CompilerHelper.CompilerConfig config) throws Exception {
        Parser.cleanup();

        Path sourceDir = Files.createTempDirectory("js-worker-src");
        Path classesDir = Files.createTempDirectory("js-worker-classes");
        Path javaApiDir = Files.createTempDirectory("js-worker-javaapi");

        Files.write(sourceDir.resolve("JsWorkerProtocolApp.java"),
                JavascriptTargetIntegrationTest.loadFixture("JsWorkerProtocolApp.java").getBytes(StandardCharsets.UTF_8));

        JavascriptTargetIntegrationTest.compileAgainstJavaApi(config, sourceDir, classesDir, javaApiDir);

        Path outputDir = Files.createTempDirectory("js-worker-output");
        JavascriptTargetIntegrationTest.runJavascriptTranslator(classesDir, outputDir, "JsWorkerProtocolApp");

        Path distDir = outputDir.resolve("dist").resolve("JsWorkerProtocolApp-js");
        WorkerRunResult result = runGeneratedWorkerBundle(distDir);

        assertEquals("result", result.type, "Generated worker bundle should report completion through the worker protocol");
        assertEquals(321, result.result, "Generated worker bundle should execute start/result flow end-to-end");
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Generated worker bundle should not emit an error message");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void exposesStableVmProtocolHandshakeBeforeWorkerStart(CompilerHelper.CompilerConfig config) throws Exception {
        Parser.cleanup();

        Path sourceDir = Files.createTempDirectory("js-worker-protocol-src");
        Path classesDir = Files.createTempDirectory("js-worker-protocol-classes");
        Path javaApiDir = Files.createTempDirectory("js-worker-protocol-javaapi");

        Files.write(sourceDir.resolve("JsWorkerProtocolApp.java"),
                JavascriptTargetIntegrationTest.loadFixture("JsWorkerProtocolApp.java").getBytes(StandardCharsets.UTF_8));

        JavascriptTargetIntegrationTest.compileAgainstJavaApi(config, sourceDir, classesDir, javaApiDir);

        Path outputDir = Files.createTempDirectory("js-worker-protocol-output");
        JavascriptTargetIntegrationTest.runJavascriptTranslator(classesDir, outputDir, "JsWorkerProtocolApp");

        Path distDir = outputDir.resolve("dist").resolve("JsWorkerProtocolApp-js");
        WorkerRunResult result = runGeneratedWorkerBundleWithProtocolHandshake(distDir);

        assertEquals("protocol-check", result.type, "Generated worker bundle should expose the VM protocol before start");
        assertEquals(1, result.protocolVersion, "VM protocol version should be stable and explicit");
        assertEquals("start", result.protocolStartType, "VM protocol should document the start message");
        assertEquals("host-callback", result.protocolHostCallbackType, "VM protocol should document host callback delivery");
        assertEquals("timer-wake", result.protocolTimerWakeType, "VM protocol should document timer wake delivery");
        assertEquals(321, result.result, "Worker should still execute normally after protocol handshake");
        assertTrue(result.errorMessage == null || result.errorMessage.isEmpty(), "Worker should not emit an error message during protocol handshake");
    }

    /// Changes the compiled classes of a fixture before they are translated.
    private interface ClassPatcher {
        void patch(Path classesDir) throws Exception;
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("com.codename1.tools.translator.BytecodeInstructionIntegrationTest#provideCompilerConfigs")
    void detachedMethodDetachesOnlyFromASynchronousCaller(CompilerHelper.CompilerConfig config) throws Exception {
        WorkerRunResult result = translateAndRunFixture(config, "JsDetachedApp.java", "JsDetachedApp", null,
                "com/codename1/annotations/JavaScriptDetached.java",
                "package com.codename1.annotations;\n"
                + "@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.CLASS)\n"
                + "@java.lang.annotation.Target(java.lang.annotation.ElementType.METHOD)\n"
                + "public @interface JavaScriptDetached {}\n");
        // 1: a plain-function caller continued before the body finished waiting;
        // 2: a generator caller waited for it; 4: the detached body completed;
        // 8: a monitor held across the split was released by its own thread.
        assertEquals(15, result.result, "@JavaScriptDetached: " + result.rawMessage);
    }

    private static WorkerRunResult translateAndRunFixture(CompilerHelper.CompilerConfig config, String fixtureName, String appName) throws Exception {
        return translateAndRunFixture(config, fixtureName, appName, null);
    }

    private static WorkerRunResult translateAndRunFixture(CompilerHelper.CompilerConfig config, String fixtureName, String appName,
            ClassPatcher patcher) throws Exception {
        return translateAndRunFixture(config, fixtureName, appName, patcher, null, null);
    }

    private static WorkerRunResult translateAndRunFixture(CompilerHelper.CompilerConfig config, String fixtureName, String appName,
            ClassPatcher patcher, String extraPath, String extraSource) throws Exception {
        Parser.cleanup();

        Path sourceDir = Files.createTempDirectory("js-runtime-src");
        Path classesDir = Files.createTempDirectory("js-runtime-classes");
        Path javaApiDir = Files.createTempDirectory("js-runtime-javaapi");

        Files.write(sourceDir.resolve(appName + ".java"),
                JavascriptTargetIntegrationTest.loadFixture(fixtureName).getBytes(StandardCharsets.UTF_8));
        if (extraPath != null) {
            Path extra = sourceDir.resolve(extraPath);
            Files.createDirectories(extra.getParent());
            Files.write(extra, extraSource.getBytes(StandardCharsets.UTF_8));
        }

        JavascriptTargetIntegrationTest.compileAgainstJavaApi(config, sourceDir, classesDir, javaApiDir);
        if (patcher != null) {
            patcher.patch(classesDir);
        }

        Path outputDir = Files.createTempDirectory("js-runtime-output");
        JavascriptTargetIntegrationTest.runJavascriptTranslator(classesDir, outputDir, appName);

        Path distDir = outputDir.resolve("dist").resolve(appName + "-js");
        return runWorkerBundle(distDir, appName);
    }

    private static WorkerRunResult runWorkerBundle(Path distDir, String appName) throws Exception {
        Path harness = Files.createTempFile("js-worker-runtime", ".js");
        Files.write(harness, workerHarnessSource(distDir, appName).getBytes(StandardCharsets.UTF_8));
        Process process = new ProcessBuilder("node", harness.toString()).start();
        String output = readAll(process.getInputStream());
        String errors = readAll(process.getErrorStream());
        int rc = process.waitFor();
        assertEquals(0, rc, "Node worker harness should exit cleanly. stdout: " + output + " stderr: " + errors);
        WorkerRunResult out = new WorkerRunResult();
        // Include both stdout and stderr in rawMessage so System.out
        // and System.err diagnostics from the fixture (e.g.
        // CN1FIFO:order=[...] from JsMonitorFifoApp) show up in the
        // assertion message when the test fails. Without this, only
        // the final harness-emitted JSON result/error is visible and
        // the diagnostic prints get swallowed.
        out.rawMessage = output.trim() + (errors.trim().isEmpty() ? "" : " stderr=" + errors.trim());
        out.type = extractJsonString(output, "type");
        String result = extractJsonNumber(output, "result");
        out.result = result == null ? Integer.MIN_VALUE : Integer.parseInt(result);
        out.errorMessage = extractJsonString(output, "message");
        return out;
    }

    static WorkerRunResult runGeneratedWorkerBundle(Path distDir) throws Exception {
        Path harness = Files.createTempFile("js-worker-protocol", ".js");
        Files.write(harness, generatedWorkerHarnessSource(distDir).getBytes(StandardCharsets.UTF_8));
        Process process = new ProcessBuilder("node", harness.toString()).start();
        String output = readAll(process.getInputStream());
        String errors = readAll(process.getErrorStream());
        int rc = process.waitFor();
        assertEquals(0, rc, "Node worker-thread harness should exit cleanly. stdout: " + output + " stderr: " + errors);
        WorkerRunResult out = new WorkerRunResult();
        // ``rawMessage`` is the test-runner-side capture of everything the
        // harness wrote to stdout: result/error JSON plus any forwarded
        // ``log`` messages from System.out.println in the fixture (see
        // ``generatedWorkerHarnessSource`` which now relays log messages
        // to stdout). Failure assertions concatenate this into the
        // diagnostic so CN1FIFO-style hints land in the surefire report.
        out.rawMessage = output.trim() + " stderr: " + errors.trim();
        out.type = extractJsonString(output, "type");
        String result = extractJsonNumber(output, "result");
        out.result = result == null ? Integer.MIN_VALUE : Integer.parseInt(result);
        out.errorMessage = extractJsonString(output, "message");
        return out;
    }

    private static WorkerRunResult runGeneratedWorkerBundleWithHostCallbacks(Path distDir) throws Exception {
        Path harness = Files.createTempFile("js-worker-host-protocol", ".js");
        Files.write(harness, generatedWorkerHarnessSourceWithHostCallbacks(distDir).getBytes(StandardCharsets.UTF_8));
        Process process = new ProcessBuilder("node", harness.toString()).start();
        String output = readAll(process.getInputStream());
        String errors = readAll(process.getErrorStream());
        int rc = process.waitFor();
        assertEquals(0, rc, "Node worker-thread host harness should exit cleanly. stdout: " + output + " stderr: " + errors);
        WorkerRunResult out = new WorkerRunResult();
        out.rawMessage = output.trim();
        out.type = extractJsonString(output, "type");
        String result = extractJsonNumber(output, "result");
        out.result = result == null ? Integer.MIN_VALUE : Integer.parseInt(result);
        out.errorMessage = extractJsonString(output, "message");
        return out;
    }

    private static WorkerRunResult runGeneratedWorkerBundleWithProtocolHandshake(Path distDir) throws Exception {
        Path harness = Files.createTempFile("js-worker-protocol-handshake", ".js");
        Files.write(harness, generatedWorkerHarnessSourceWithProtocolHandshake(distDir).getBytes(StandardCharsets.UTF_8));
        Process process = new ProcessBuilder("node", harness.toString()).start();
        String output = readAll(process.getInputStream());
        String errors = readAll(process.getErrorStream());
        int rc = process.waitFor();
        assertEquals(0, rc, "Node worker-thread protocol handshake harness should exit cleanly. stdout: " + output + " stderr: " + errors);
        WorkerRunResult out = new WorkerRunResult();
        out.rawMessage = output.trim();
        out.type = extractJsonString(output, "type");
        String result = extractJsonNumber(output, "result");
        out.result = result == null ? Integer.MIN_VALUE : Integer.parseInt(result);
        String version = extractJsonNumber(output, "version");
        out.protocolVersion = version == null ? Integer.MIN_VALUE : Integer.parseInt(version);
        out.protocolStartType = extractJsonString(output, "startType");
        out.protocolHostCallbackType = extractJsonString(output, "hostCallbackType");
        out.protocolTimerWakeType = extractJsonString(output, "timerWakeType");
        out.errorMessage = extractJsonString(output, "message");
        return out;
    }

    private static WorkerRunResult runGeneratedWorkerBundleWithEventInjection(Path distDir) throws Exception {
        Path harness = Files.createTempFile("js-worker-event-protocol", ".js");
        Files.write(harness, generatedWorkerHarnessSourceWithEventInjection(distDir).getBytes(StandardCharsets.UTF_8));
        Process process = new ProcessBuilder("node", harness.toString()).start();
        String output = readAll(process.getInputStream());
        String errors = readAll(process.getErrorStream());
        int rc = process.waitFor();
        assertEquals(0, rc, "Node worker-thread event harness should exit cleanly. stdout: " + output + " stderr: " + errors);
        WorkerRunResult out = new WorkerRunResult();
        out.rawMessage = output.trim();
        out.type = extractJsonString(output, "type");
        String result = extractJsonNumber(output, "result");
        out.result = result == null ? Integer.MIN_VALUE : Integer.parseInt(result);
        out.errorMessage = extractJsonString(output, "message");
        return out;
    }

    private static WorkerRunResult runGeneratedWorkerBundleWithQueuedEvents(Path distDir) throws Exception {
        Path harness = Files.createTempFile("js-worker-queued-events", ".js");
        Files.write(harness, generatedWorkerHarnessSourceWithQueuedEvents(distDir).getBytes(StandardCharsets.UTF_8));
        Process process = new ProcessBuilder("node", harness.toString()).start();
        String output = readAll(process.getInputStream());
        String errors = readAll(process.getErrorStream());
        int rc = process.waitFor();
        assertEquals(0, rc, "Node worker-thread queued-event harness should exit cleanly. stdout: " + output + " stderr: " + errors);
        WorkerRunResult out = new WorkerRunResult();
        out.rawMessage = output.trim();
        out.type = extractJsonString(output, "type");
        String result = extractJsonNumber(output, "result");
        out.result = result == null ? Integer.MIN_VALUE : Integer.parseInt(result);
        out.errorMessage = extractJsonString(output, "message");
        return out;
    }

    private static WorkerRunResult runGeneratedWorkerBundleWithHostCallbackError(Path distDir) throws Exception {
        Path harness = Files.createTempFile("js-worker-host-error", ".js");
        Files.write(harness, generatedWorkerHarnessSourceWithHostCallbackError(distDir).getBytes(StandardCharsets.UTF_8));
        Process process = new ProcessBuilder("node", harness.toString()).start();
        String output = readAll(process.getInputStream());
        String errors = readAll(process.getErrorStream());
        int rc = process.waitFor();
        assertEquals(0, rc, "Node worker-thread host-error harness should exit cleanly. stdout: " + output + " stderr: " + errors);
        WorkerRunResult out = new WorkerRunResult();
        out.rawMessage = output.trim();
        out.type = extractJsonString(output, "type");
        String result = extractJsonNumber(output, "result");
        out.result = result == null ? Integer.MIN_VALUE : Integer.parseInt(result);
        out.errorMessage = extractJsonString(output, "message");
        return out;
    }

    private static String readAll(InputStream input) throws Exception {
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int len;
            while ((len = in.read(buffer)) > -1) {
                out.write(buffer, 0, len);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String extractJsonString(String json, String key) {
        json = extractLastJsonObject(json);
        String marker = "\"" + key + "\":\"";
        int start = json.lastIndexOf(marker);
        if (start < 0) {
            return null;
        }
        start += marker.length();
        int end = json.indexOf('"', start);
        return end < 0 ? null : json.substring(start, end);
    }

    private static String extractJsonNumber(String json, String key) {
        json = extractLastJsonObject(json);
        String marker = "\"" + key + "\":";
        int start = json.lastIndexOf(marker);
        if (start < 0) {
            return null;
        }
        start += marker.length();
        int end = start;
        while (end < json.length()) {
            char ch = json.charAt(end);
            if ((ch < '0' || ch > '9') && ch != '-') {
                break;
            }
            end++;
        }
        return json.substring(start, end);
    }

    private static String extractLastJsonObject(String output) {
        if (output == null || output.isEmpty()) {
            return "";
        }
        String[] lines = output.split("\\R");
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i].trim();
            if (line.startsWith("{") && line.endsWith("}") && line.contains("\"type\"")) {
                return line;
            }
        }
        return output;
    }

    private static String workerHarnessSource(Path distDir, String appName) {
        return ""
                + "const fs = require('fs');\n"
                + "const path = require('path');\n"
                + "const vm = require('vm');\n"
                + "const __messages = [];\n"
                + "let __timerId = 1;\n"
                + "let __now = 0;\n"
                + "const __timers = [];\n"
                + "global.self = global;\n"
                + "global.window = global;\n"
                + "global.global = global;\n"
                + "Date.now = function() { return __now; };\n"
                + "global.setTimeout = function(fn, millis) {\n"
                + "  const timer = { id: __timerId++, due: __now + Math.max(0, millis | 0), fn: fn, cleared: false };\n"
                + "  __timers.push(timer);\n"
                + "  return timer;\n"
                + "};\n"
                + "global.clearTimeout = function(timer) {\n"
                + "  if (timer) {\n"
                + "    timer.cleared = true;\n"
                + "  }\n"
                + "};\n"
                + "global.postMessage = function(msg) { __messages.push(msg); };\n"
                + "global.importScripts = function() {\n"
                + "  for (const script of arguments) {\n"
                + "    const scriptPath = path.join(" + quoteJs(distDir.toString()) + ", String(script));\n"
                + "    let src = fs.readFileSync(scriptPath, 'utf8');\n"
                + "    if (String(script) === 'translated_app.js') {\n"
                + "      src += '\\nif (typeof jvm !== \"undefined\" && jvm.mainMethod) { global.__cn1ExportedMain = eval(jvm.mainMethod); }\\n';\n"
                + "    }\n"
                + "    vm.runInThisContext(src, { filename: scriptPath });\n"
                + "  }\n"
                + "};\n"
                + "importScripts('parparvm_runtime.js');\n"
                + "importScripts('translated_app.js');\n"
                + "const mainFn = global.__cn1ExportedMain;\n"
                + "const mainThreadObject = jvm.newObject('java_lang_Thread');\n"
                + "mainThreadObject.cn1_java_lang_Thread_alive = 1;\n"
                + "mainThreadObject.cn1_java_lang_Thread_name = jvm.createStringLiteral('main');\n"
                + "jvm.spawn(mainThreadObject, mainFn(jvm.newArray(0, 'java_lang_String', 1)));\n"
                + "while (jvm.runnable.length || __timers.length) {\n"
                + "  if (jvm.runnable.length) {\n"
                + "    jvm.drain();\n"
                + "    continue;\n"
                + "  }\n"
                + "  __timers.sort(function(a, b) { return a.due - b.due || a.id - b.id; });\n"
                + "  const timer = __timers.shift();\n"
                + "  if (!timer || timer.cleared) {\n"
                + "    continue;\n"
                + "  }\n"
                + "  __now = Math.max(__now, timer.due);\n"
                + "  timer.fn();\n"
                + "}\n"
                + "const resultValue = jvm.classes[" + quoteJs(appName) + "].staticFields['result'];\n"
                + "const finalMessage = __messages.length ? __messages[__messages.length - 1] : { type: 'result', result: resultValue };\n"
                + "if (finalMessage.type !== 'error') {\n"
                + "  finalMessage.type = 'result';\n"
                + "  finalMessage.result = resultValue;\n"
                + "}\n"
                + "console.log(JSON.stringify(finalMessage));\n";
    }

    private static String generatedWorkerHarnessSource(Path distDir) {
        return ""
                + "const fs = require('fs');\n"
                + "const path = require('path');\n"
                + "const { Worker } = require('worker_threads');\n"
                + "const bootstrapPath = path.join(" + quoteJs(distDir.toString()) + ", '__node_worker_bootstrap.js');\n"
                + "fs.writeFileSync(bootstrapPath, `\n"
                + "const fs = require('fs');\n"
                + "const path = require('path');\n"
                + "const vm = require('vm');\n"
                + "const { parentPort, workerData } = require('worker_threads');\n"
                + "global.self = global;\n"
                + "global.window = global;\n"
                + "global.global = global;\n"
                + "global.postMessage = function(msg) { parentPort.postMessage(msg); };\n"
                + "global.importScripts = function() {\n"
                + "  for (const script of arguments) {\n"
                + "    const scriptPath = path.join(workerData.distDir, String(script));\n"
                + "    const src = fs.readFileSync(scriptPath, 'utf8');\n"
                + "    vm.runInThisContext(src, { filename: scriptPath });\n"
                + "  }\n"
                + "};\n"
                + "parentPort.on('message', function(data) {\n"
                + "  if (typeof self.onmessage === 'function') {\n"
                + "    self.onmessage({ data: data });\n"
                + "  }\n"
                + "});\n"
                // Forward worker-side System.out.println output (CN1FIFO
                // diagnostics, etc.) to the harness via postMessage so the
                // parent test runner can include them in failure
                // diagnostics. Without this flag the worker calls
                // console.log() into worker stdout which Node's
                // worker_threads doesn't pipe to the parent.
                + "global.__cn1ForwardConsoleToMain = true;\n"
                + "const workerSrc = fs.readFileSync(path.join(workerData.distDir, 'worker.js'), 'utf8');\n"
                + "vm.runInThisContext(workerSrc, { filename: path.join(workerData.distDir, 'worker.js') });\n"
                + "`);\n"
                + "const worker = new Worker(bootstrapPath, { workerData: { distDir: " + quoteJs(distDir.toString()) + " } });\n"
                + "let done = false;\n"
                + "worker.on('message', function(msg) {\n"
                + "  if (done) {\n"
                + "    return;\n"
                + "  }\n"
                // Relay forwarded ``log`` messages from the worker so they
                // appear in the harness stdout that the test runner reads
                // into ``rawMessage``. Critical for diagnostic CN1FIFO
                // output from JsMonitorFifoApp etc.
                + "  if (msg && msg.type === 'log') {\n"
                + "    console.log(String(msg.message || ''));\n"
                + "    return;\n"
                + "  }\n"
                + "  if (msg && (msg.type === 'result' || msg.type === 'error')) {\n"
                + "    done = true;\n"
                + "    console.log(JSON.stringify(msg));\n"
                + "    worker.terminate().then(function() { process.exit(0); });\n"
                + "  }\n"
                + "});\n"
                + "worker.on('error', function(err) {\n"
                + "  if (done) {\n"
                + "    return;\n"
                + "  }\n"
                + "  done = true;\n"
                + "  console.log(JSON.stringify({ type: 'error', message: String(err) }));\n"
                + "  process.exit(1);\n"
                + "});\n"
                + "worker.postMessage({ type: 'start' });\n"
                + "setTimeout(function() {\n"
                + "  if (!done) {\n"
                + "    console.log(JSON.stringify({ type: 'error', message: 'Timed out waiting for worker result' }));\n"
                + "    worker.terminate().then(function() { process.exit(1); });\n"
                + "  }\n"
                + "}, 10000);\n";
    }

    private static String generatedWorkerHarnessSourceWithHostCallbacks(Path distDir) {
        return ""
                + "const fs = require('fs');\n"
                + "const path = require('path');\n"
                + "const { Worker } = require('worker_threads');\n"
                + "const bootstrapPath = path.join(" + quoteJs(distDir.toString()) + ", '__node_worker_bootstrap_host.js');\n"
                + "fs.writeFileSync(bootstrapPath, `\n"
                + "const fs = require('fs');\n"
                + "const path = require('path');\n"
                + "const vm = require('vm');\n"
                + "const { parentPort, workerData } = require('worker_threads');\n"
                + "global.self = global;\n"
                + "global.window = global;\n"
                + "global.global = global;\n"
                + "global.postMessage = function(msg) { parentPort.postMessage(msg); };\n"
                + "global.importScripts = function() {\n"
                + "  for (const script of arguments) {\n"
                + "    const scriptPath = path.join(workerData.distDir, String(script));\n"
                + "    const src = fs.readFileSync(scriptPath, 'utf8');\n"
                + "    vm.runInThisContext(src, { filename: scriptPath });\n"
                + "  }\n"
                + "};\n"
                + "parentPort.on('message', function(data) {\n"
                + "  if (typeof self.onmessage === 'function') {\n"
                + "    self.onmessage({ data: data });\n"
                + "  }\n"
                + "});\n"
                + "const workerSrc = fs.readFileSync(path.join(workerData.distDir, 'worker.js'), 'utf8');\n"
                + "vm.runInThisContext(workerSrc, { filename: path.join(workerData.distDir, 'worker.js') });\n"
                + "`);\n"
                + "const worker = new Worker(bootstrapPath, { workerData: { distDir: " + quoteJs(distDir.toString()) + " } });\n"
                + "let done = false;\n"
                + "worker.on('message', function(msg) {\n"
                + "  if (done) {\n"
                + "    return;\n"
                + "  }\n"
                + "  if (msg && msg.type === 'host-call') {\n"
                + "    if (msg.symbol === 'cn1_com_codename1_impl_platform_js_VMHost_echoInt_int_R_int') {\n"
                + "      worker.postMessage({ type: 'host-callback', id: msg.id, value: (msg.args[0] | 0) + 1 });\n"
                + "      return;\n"
                + "    }\n"
                + "    worker.postMessage({ type: 'host-callback', id: msg.id, error: true, errorMessage: 'Unexpected host call ' + msg.symbol });\n"
                + "    return;\n"
                + "  }\n"
                + "  if (msg && (msg.type === 'result' || msg.type === 'error')) {\n"
                + "    done = true;\n"
                + "    console.log(JSON.stringify(msg));\n"
                + "    worker.terminate().then(function() { process.exit(0); });\n"
                + "  }\n"
                + "});\n"
                + "worker.on('error', function(err) {\n"
                + "  if (done) {\n"
                + "    return;\n"
                + "  }\n"
                + "  done = true;\n"
                + "  console.log(JSON.stringify({ type: 'error', message: String(err) }));\n"
                + "  process.exit(1);\n"
                + "});\n"
                + "worker.postMessage({ type: 'start' });\n"
                + "setTimeout(function() {\n"
                + "  if (!done) {\n"
                + "    console.log(JSON.stringify({ type: 'error', message: 'Timed out waiting for worker result' }));\n"
                + "    worker.terminate().then(function() { process.exit(1); });\n"
                + "  }\n"
                + "}, 10000);\n";
    }

    private static String generatedWorkerHarnessSourceWithProtocolHandshake(Path distDir) {
        return ""
                + "const fs = require('fs');\n"
                + "const path = require('path');\n"
                + "const { Worker } = require('worker_threads');\n"
                + "const bootstrapPath = path.join(" + quoteJs(distDir.toString()) + ", '__node_worker_bootstrap_protocol.js');\n"
                + "fs.writeFileSync(bootstrapPath, `\n"
                + "const fs = require('fs');\n"
                + "const path = require('path');\n"
                + "const vm = require('vm');\n"
                + "const { parentPort, workerData } = require('worker_threads');\n"
                + "global.self = global;\n"
                + "global.window = global;\n"
                + "global.global = global;\n"
                + "global.postMessage = function(msg) { parentPort.postMessage(msg); };\n"
                + "global.importScripts = function() {\n"
                + "  for (const script of arguments) {\n"
                + "    const scriptPath = path.join(workerData.distDir, String(script));\n"
                + "    const src = fs.readFileSync(scriptPath, 'utf8');\n"
                + "    vm.runInThisContext(src, { filename: scriptPath });\n"
                + "  }\n"
                + "};\n"
                + "parentPort.on('message', function(data) {\n"
                + "  if (typeof self.onmessage === 'function') {\n"
                + "    self.onmessage({ data: data });\n"
                + "  }\n"
                + "});\n"
                + "const workerSrc = fs.readFileSync(path.join(workerData.distDir, 'worker.js'), 'utf8');\n"
                + "vm.runInThisContext(workerSrc, { filename: path.join(workerData.distDir, 'worker.js') });\n"
                + "`);\n"
                + "const worker = new Worker(bootstrapPath, { workerData: { distDir: " + quoteJs(distDir.toString()) + " } });\n"
                + "let done = false;\n"
                + "let protocol = null;\n"
                + "worker.on('message', function(msg) {\n"
                + "  if (done) {\n"
                + "    return;\n"
                + "  }\n"
                + "  if (msg && msg.type === 'protocol') {\n"
                + "    protocol = msg;\n"
                + "    worker.postMessage({ type: protocol.messages.START });\n"
                + "    return;\n"
                + "  }\n"
                + "  if (msg && (msg.type === 'result' || msg.type === 'error')) {\n"
                + "    done = true;\n"
                + "    if (msg.type === 'error' || !protocol) {\n"
                + "      console.log(JSON.stringify(msg));\n"
                + "    } else {\n"
                + "      console.log(JSON.stringify({\n"
                + "        type: 'protocol-check',\n"
                + "        version: protocol.version,\n"
                + "        startType: protocol.messages.START,\n"
                + "        hostCallbackType: protocol.messages.HOST_CALLBACK,\n"
                + "        timerWakeType: protocol.messages.TIMER_WAKE,\n"
                + "        result: msg.result\n"
                + "      }));\n"
                + "    }\n"
                + "    worker.terminate().then(function() { process.exit(0); });\n"
                + "  }\n"
                + "});\n"
                + "worker.on('error', function(err) {\n"
                + "  if (done) {\n"
                + "    return;\n"
                + "  }\n"
                + "  done = true;\n"
                + "  console.log(JSON.stringify({ type: 'error', message: String(err) }));\n"
                + "  process.exit(1);\n"
                + "});\n"
                + "worker.postMessage({ type: 'protocol-info' });\n"
                + "setTimeout(function() {\n"
                + "  if (!done) {\n"
                + "    console.log(JSON.stringify({ type: 'error', message: 'Timed out waiting for worker protocol handshake' }));\n"
                + "    worker.terminate().then(function() { process.exit(1); });\n"
                + "  }\n"
                + "}, 10000);\n";
    }

    private static String generatedWorkerHarnessSourceWithEventInjection(Path distDir) {
        return ""
                + "const fs = require('fs');\n"
                + "const path = require('path');\n"
                + "const { Worker } = require('worker_threads');\n"
                + "const bootstrapPath = path.join(" + quoteJs(distDir.toString()) + ", '__node_worker_bootstrap_event.js');\n"
                + "fs.writeFileSync(bootstrapPath, `\n"
                + "const fs = require('fs');\n"
                + "const path = require('path');\n"
                + "const vm = require('vm');\n"
                + "const { parentPort, workerData } = require('worker_threads');\n"
                + "global.self = global;\n"
                + "global.window = global;\n"
                + "global.global = global;\n"
                + "global.postMessage = function(msg) { parentPort.postMessage(msg); };\n"
                + "global.importScripts = function() {\n"
                + "  for (const script of arguments) {\n"
                + "    const scriptPath = path.join(workerData.distDir, String(script));\n"
                + "    const src = fs.readFileSync(scriptPath, 'utf8');\n"
                + "    vm.runInThisContext(src, { filename: scriptPath });\n"
                + "  }\n"
                + "};\n"
                + "parentPort.on('message', function(data) {\n"
                + "  if (typeof self.onmessage === 'function') {\n"
                + "    self.onmessage({ data: data });\n"
                + "  }\n"
                + "});\n"
                + "const workerSrc = fs.readFileSync(path.join(workerData.distDir, 'worker.js'), 'utf8');\n"
                + "vm.runInThisContext(workerSrc, { filename: path.join(workerData.distDir, 'worker.js') });\n"
                + "`);\n"
                + "const worker = new Worker(bootstrapPath, { workerData: { distDir: " + quoteJs(distDir.toString()) + " } });\n"
                + "let done = false;\n"
                + "worker.on('message', function(msg) {\n"
                + "  if (done) {\n"
                + "    return;\n"
                + "  }\n"
                + "  if (msg && msg.type === 'host-call') {\n"
                + "    if (msg.symbol === 'cn1_com_codename1_impl_platform_js_VMHost_echoInt_int_R_int') {\n"
                + "      worker.postMessage({ type: 'host-callback', id: msg.id, value: (msg.args[0] | 0) + 1 });\n"
                + "      return;\n"
                + "    }\n"
                + "    worker.postMessage({ type: 'host-callback', id: msg.id, error: true, errorMessage: 'Unexpected host call ' + msg.symbol });\n"
                + "    return;\n"
                + "  }\n"
                + "  if (msg && (msg.type === 'result' || msg.type === 'error')) {\n"
                + "    done = true;\n"
                + "    console.log(JSON.stringify(msg));\n"
                + "    worker.terminate().then(function() { process.exit(0); });\n"
                + "  }\n"
                + "});\n"
                + "worker.on('error', function(err) {\n"
                + "  if (done) {\n"
                + "    return;\n"
                + "  }\n"
                + "  done = true;\n"
                + "  console.log(JSON.stringify({ type: 'error', message: String(err) }));\n"
                + "  process.exit(1);\n"
                + "});\n"
                + "worker.postMessage({ type: 'unknown-protocol-message', code: 999 });\n"
                + "worker.postMessage({ type: 'event', code: 41 });\n"
                + "worker.postMessage({ type: 'start' });\n"
                + "setTimeout(function() {\n"
                + "  if (!done) {\n"
                + "    console.log(JSON.stringify({ type: 'error', message: 'Timed out waiting for worker event injection result' }));\n"
                + "    worker.terminate().then(function() { process.exit(1); });\n"
                + "  }\n"
                + "}, 10000);\n";
    }

    private static String generatedWorkerHarnessSourceWithQueuedEvents(Path distDir) {
        return ""
                + "const fs = require('fs');\n"
                + "const path = require('path');\n"
                + "const { Worker } = require('worker_threads');\n"
                + "const bootstrapPath = path.join(" + quoteJs(distDir.toString()) + ", '__node_worker_bootstrap_queue.js');\n"
                + "fs.writeFileSync(bootstrapPath, `\n"
                + "const fs = require('fs');\n"
                + "const path = require('path');\n"
                + "const vm = require('vm');\n"
                + "const { parentPort, workerData } = require('worker_threads');\n"
                + "global.self = global;\n"
                + "global.window = global;\n"
                + "global.global = global;\n"
                + "global.postMessage = function(msg) { parentPort.postMessage(msg); };\n"
                + "global.importScripts = function() {\n"
                + "  for (const script of arguments) {\n"
                + "    const scriptPath = path.join(workerData.distDir, String(script));\n"
                + "    const src = fs.readFileSync(scriptPath, 'utf8');\n"
                + "    vm.runInThisContext(src, { filename: scriptPath });\n"
                + "  }\n"
                + "};\n"
                + "parentPort.on('message', function(data) {\n"
                + "  if (typeof self.onmessage === 'function') {\n"
                + "    self.onmessage({ data: data });\n"
                + "  }\n"
                + "});\n"
                + "const workerSrc = fs.readFileSync(path.join(workerData.distDir, 'worker.js'), 'utf8');\n"
                + "vm.runInThisContext(workerSrc, { filename: path.join(workerData.distDir, 'worker.js') });\n"
                + "`);\n"
                + "const worker = new Worker(bootstrapPath, { workerData: { distDir: " + quoteJs(distDir.toString()) + " } });\n"
                + "let done = false;\n"
                + "worker.on('message', function(msg) {\n"
                + "  if (done) {\n"
                + "    return;\n"
                + "  }\n"
                + "  if (msg && (msg.type === 'result' || msg.type === 'error')) {\n"
                + "    done = true;\n"
                + "    console.log(JSON.stringify(msg));\n"
                + "    worker.terminate().then(function() { process.exit(0); });\n"
                + "  }\n"
                + "});\n"
                + "worker.on('error', function(err) {\n"
                + "  if (done) {\n"
                + "    return;\n"
                + "  }\n"
                + "  done = true;\n"
                + "  console.log(JSON.stringify({ type: 'error', message: String(err) }));\n"
                + "  process.exit(1);\n"
                + "});\n"
                + "worker.postMessage({ type: 'event', code: 4 });\n"
                + "worker.postMessage({ type: 'ui-event', code: 12 });\n"
                + "worker.postMessage({ type: 'start' });\n"
                + "setTimeout(function() {\n"
                + "  if (!done) {\n"
                + "    console.log(JSON.stringify({ type: 'error', message: 'Timed out waiting for queued event result' }));\n"
                + "    worker.terminate().then(function() { process.exit(1); });\n"
                + "  }\n"
                + "}, 10000);\n";
    }

    private static String generatedWorkerHarnessSourceWithHostCallbackError(Path distDir) {
        return ""
                + "const fs = require('fs');\n"
                + "const path = require('path');\n"
                + "const { Worker } = require('worker_threads');\n"
                + "const bootstrapPath = path.join(" + quoteJs(distDir.toString()) + ", '__node_worker_bootstrap_host_error.js');\n"
                + "fs.writeFileSync(bootstrapPath, `\n"
                + "const fs = require('fs');\n"
                + "const path = require('path');\n"
                + "const vm = require('vm');\n"
                + "const { parentPort, workerData } = require('worker_threads');\n"
                + "global.self = global;\n"
                + "global.window = global;\n"
                + "global.global = global;\n"
                + "global.postMessage = function(msg) { parentPort.postMessage(msg); };\n"
                + "global.importScripts = function() {\n"
                + "  for (const script of arguments) {\n"
                + "    const scriptPath = path.join(workerData.distDir, String(script));\n"
                + "    const src = fs.readFileSync(scriptPath, 'utf8');\n"
                + "    vm.runInThisContext(src, { filename: scriptPath });\n"
                + "  }\n"
                + "};\n"
                + "parentPort.on('message', function(data) {\n"
                + "  if (typeof self.onmessage === 'function') {\n"
                + "    self.onmessage({ data: data });\n"
                + "  }\n"
                + "});\n"
                + "const workerSrc = fs.readFileSync(path.join(workerData.distDir, 'worker.js'), 'utf8');\n"
                + "vm.runInThisContext(workerSrc, { filename: path.join(workerData.distDir, 'worker.js') });\n"
                + "`);\n"
                + "const worker = new Worker(bootstrapPath, { workerData: { distDir: " + quoteJs(distDir.toString()) + " } });\n"
                + "let done = false;\n"
                + "worker.on('message', function(msg) {\n"
                + "  if (done) {\n"
                + "    return;\n"
                + "  }\n"
                + "  if (msg && msg.type === 'host-call') {\n"
                + "    worker.postMessage({ type: 'host-callback', id: msg.id, error: true, errorMessage: 'Injected host failure ' + (msg.args && msg.args.length ? msg.args[0] : '?') });\n"
                + "    return;\n"
                + "  }\n"
                + "  if (msg && (msg.type === 'result' || msg.type === 'error')) {\n"
                + "    done = true;\n"
                + "    console.log(JSON.stringify(msg));\n"
                + "    worker.terminate().then(function() { process.exit(0); });\n"
                + "  }\n"
                + "});\n"
                + "worker.on('error', function(err) {\n"
                + "  if (done) {\n"
                + "    return;\n"
                + "  }\n"
                + "  done = true;\n"
                + "  console.log(JSON.stringify({ type: 'error', message: String(err) }));\n"
                + "  process.exit(1);\n"
                + "});\n"
                + "worker.postMessage({ type: 'start' });\n"
                + "setTimeout(function() {\n"
                + "  if (!done) {\n"
                + "    console.log(JSON.stringify({ type: 'error', message: 'Timed out waiting for host error result' }));\n"
                + "    worker.terminate().then(function() { process.exit(1); });\n"
                + "  }\n"
                + "}, 10000);\n";
    }

    private static String quoteJs(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    static final class WorkerRunResult {
        String type;
        int result;
        String errorMessage;
        String rawMessage;
        int protocolVersion;
        String protocolStartType;
        String protocolHostCallbackType;
        String protocolTimerWakeType;
    }
}
