/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Scalar replacement folds a non-escaping primitive-only object into a C struct
 * local and rewrites its field reads into direct member accesses. Both halves of
 * that rewrite are pattern matches over an instruction list, and both used to be
 * matched in ways that ignored where the instructions actually sit:
 *
 * <ul>
 *   <li>the ALOAD/GETFIELD lookahead skipped every label, including branch
 *       targets, so a field read shared by two paths (a ternary receiver) was
 *       folded into one path's struct -- the other path then read the wrong
 *       object and left its receiver on the operand stack;</li>
 *   <li>the constructor and trivial-getter shape checks read another method's
 *       LIVE instruction list, which optimize() folds, so the decision depended
 *       on the order the classes happened to be parsed in.</li>
 * </ul>
 */
class ScalarReplacementTest {
    private static final String VALUE_CLASS = "com/example/SrValue";
    private static final String HOST_CLASS = "com/example/SrHost";

    @BeforeEach
    void cleanParser() {
        Parser.cleanup();
    }

    /**
     * {@code (c ? p : q).x} puts a branch target between "ALOAD q" and the
     * GETFIELD both paths run. That GETFIELD must survive as a real field read.
     */
    @Test
    void sharedFieldReadBehindAJoinIsNotFoldedIntoOneObject() throws Exception {
        for (boolean valueClassFirst : new boolean[]{true, false}) {
            Parser.cleanup();
            String ternary = cFunctionBody(translateHost(valueClassFirst), "_ternary___");
            assertTrue(ternary.contains("get_field_com_example_SrValue_x"),
                    "the field read shared by both ternary arms must stay a real GETFIELD, was:\n" + ternary);
            assertFalse(ternary.contains("scalar-replaced GETFIELD"),
                    "a GETFIELD reachable from two paths must not be folded into one path's struct, was:\n" + ternary);
        }
    }

    /**
     * Guards the test above against passing for the wrong reason: the pass must
     * still fire on the straight-line shapes it exists for, through a direct
     * field read and through a trivial getter.
     */
    @Test
    void straightLineAllocationsAreStillScalarReplaced() throws Exception {
        for (boolean valueClassFirst : new boolean[]{true, false}) {
            Parser.cleanup();
            String hostCode = translateHost(valueClassFirst);
            assertTrue(cFunctionBody(hostCode, "_simple___").contains("scalar-replaced GETFIELD"),
                    "a non-escaping allocation read through a field access should still be scalar replaced");
            assertTrue(cFunctionBody(hostCode, "_viaGetter___").contains("scalar-replaced GETFIELD"),
                    "a non-escaping allocation read through a trivial getter should still be scalar replaced");
        }
    }

    /**
     * {@code v.x = v.x + 1} is a field WRITE on a value object that never escapes. HotSpot's
     * escape analysis removes that allocation, and so must this pass: the write becomes a
     * store into the struct member.
     */
    @Test
    void fieldWritesAreScalarReplaced() throws Exception {
        for (boolean valueClassFirst : new boolean[]{true, false}) {
            Parser.cleanup();
            String written = cFunctionBody(translateHost(valueClassFirst), "_written___");
            assertTrue(written.contains("scalar-replaced PUTFIELD"),
                    "a PUTFIELD on a non-escaping value object should become a struct store, was:\n" + written);
            assertFalse(written.contains("__NEW_com_example_SrValue") || written.contains("CN1_FAST_NEW"),
                    "a written but non-escaping value object must not be allocated, was:\n" + written);
        }
    }

    /**
     * A scalar-replaced object is never allocated, so nothing ever collects it and its
     * {@code finalize()} would never run. HotSpot's escape analysis leaves a finalizable class
     * on the heap for the same reason; so must this pass, for reads and writes alike.
     */
    @Test
    void finalizableValueStaysOnTheHeap() throws Exception {
        String code = translateHost(true, true);
        for (String marker : new String[]{"_simple___", "_viaGetter___", "_written___"}) {
            String body = cFunctionBody(code, marker);
            assertFalse(body.contains("scalar-replaced"),
                    "a value object with a finalizer must stay a heap object, was:\n" + body);
        }
    }

    /**
     * The receiver walk must accept only a PUTFIELD whose receiver IS the value object.
     * Storing the object itself somewhere is an escape and keeps the allocation.
     */
    @Test
    void valueStoredElsewhereStaysOnTheHeap() throws Exception {
        String code = translateHost(true);
        String stored = cFunctionBody(code, "_stored___");
        assertFalse(stored.contains("scalar-replaced"),
                "a value object stored into a static escapes and must stay a heap object, was:\n" + stored);
        // The same object as the VALUE of a PUTFIELD on another object. The PUTFIELD sits where
        // a field store on the value object would, so this is the case the receiver walk exists for.
        String inField = cFunctionBody(code, "_storedInField___");
        assertFalse(inField.contains("scalar-replaced"),
                "a value object stored into another object's field escapes and must stay a heap object, was:\n"
                        + inField);
    }

    /**
     * An argument reassigned on one path only: replacing its slot would have the other path
     * read and write a struct that was never initialized instead of the caller's object.
     */
    @Test
    void reassignedArgumentStaysOnTheHeap() throws Exception {
        String argument = cFunctionBody(translateHost(true), "_argument___");
        assertFalse(argument.contains("scalar-replaced"),
                "an argument slot holds the caller's object on the path that skips the store, was:\n" + argument);
    }

    /**
     * javac reuses a local slot once a variable's scope ends; an int stored into the slot the
     * value object used is a different C variable and must not cost the scalar replacement.
     */
    @Test
    void primitiveReuseOfTheSlotKeepsScalarReplacement() throws Exception {
        String reused = cFunctionBody(translateHost(true), "_reused___");
        assertTrue(reused.contains("NEW scalar-replaced"),
                "an ISTORE/ILOAD on the slot after the object's scope must not block scalar replacement, was:\n"
                        + reused);
    }

    /**
     * The value class carries the constructor and the getter whose shapes decide
     * whether the host's allocations are scalar replaced. Parsing it after the
     * host means it has already been optimized by the time the host is, so a
     * matcher that reads its live instruction list produces different output --
     * the same sources translating differently between two builds.
     */
    @Test
    void translationIsIndependentOfClassParseOrder() throws Exception {
        String valueFirst = translateHost(true);
        Parser.cleanup();
        String hostFirst = translateHost(false);

        assertEquals(withoutLabelNames(valueFirst), withoutLabelNames(hostFirst),
                "generated C must not depend on the order the classes were parsed in");
    }

    /**
     * Emitted C label names are derived from the ASM {@code Label} identity hash, so
     * they differ between two runs of the same input and carry no meaning. Everything
     * else in the output does.
     */
    private String withoutLabelNames(String code) {
        return code.replaceAll("label_L\\w+", "label_L");
    }

    /**
     * Parses the two classes in the requested order and returns the generated C
     * for the host class.
     */
    private String translateHost(boolean valueClassFirst) throws Exception {
        return translateHost(valueClassFirst, false);
    }

    private String translateHost(boolean valueClassFirst, boolean valueHasFinalizer) throws Exception {
        Path valueFile = writeValueClass(valueHasFinalizer);
        Path hostFile = writeHostClass();
        if (valueClassFirst) {
            Parser.parse(valueFile.toFile());
            Parser.parse(hostFile.toFile());
        } else {
            Parser.parse(hostFile.toFile());
            Parser.parse(valueFile.toFile());
        }

        ByteCodeClass objectClass = new ByteCodeClass("java_lang_Object", "java/lang/Object");
        ByteCodeClass value = Parser.getClassObject("com_example_SrValue");
        ByteCodeClass host = Parser.getClassObject("com_example_SrHost");
        for (ByteCodeClass cls : Arrays.asList(value, host)) {
            cls.setBaseClassObject(objectClass);
            cls.setBaseInterfacesObject(Collections.<ByteCodeClass>emptyList());
            cls.updateAllDependencies();
        }

        // generateCCode is what runs optimize(), so emitting in parse order is what
        // decides whether the host sees SrValue's ctor and getter raw or already
        // folded -- exactly the ordering the real translator walks.
        List<ByteCodeClass> classes = Arrays.asList(objectClass, value, host);
        if (valueClassFirst) {
            value.generateCCode(classes);
            return host.generateCCode(classes);
        }
        String hostCode = host.generateCCode(classes);
        value.generateCCode(classes);
        return hostCode;
    }

    /** The text of the first generated C function whose name contains {@code marker}. */
    private String cFunctionBody(String code, String marker) {
        int nameAt = code.indexOf(marker);
        assertTrue(nameAt >= 0, "generated code has no function matching " + marker + ":\n" + code);
        int start = code.indexOf('{', nameAt);
        int end = code.indexOf("\n}", start + 1);
        assertTrue(start >= 0 && end > start, "could not delimit the body of " + marker);
        return code.substring(start, end);
    }

    /** {@code final class SrValue { int x; SrValue(int) ; int getX(); }}, and {@code finalize()} if asked. */
    private Path writeValueClass(boolean withFinalizer) throws Exception {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER,
                VALUE_CLASS, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC, "x", "I", null, null).visitEnd();

        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(I)V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ILOAD, 1);
        init.visitFieldInsn(Opcodes.PUTFIELD, VALUE_CLASS, "x", "I");
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(2, 2);
        init.visitEnd();

        MethodVisitor getX = cw.visitMethod(Opcodes.ACC_PUBLIC, "getX", "()I", null, null);
        getX.visitCode();
        getX.visitVarInsn(Opcodes.ALOAD, 0);
        getX.visitFieldInsn(Opcodes.GETFIELD, VALUE_CLASS, "x", "I");
        getX.visitInsn(Opcodes.IRETURN);
        getX.visitMaxs(1, 1);
        getX.visitEnd();

        if (withFinalizer) {
            MethodVisitor fin = cw.visitMethod(Opcodes.ACC_PROTECTED, "finalize", "()V", null, null);
            fin.visitCode();
            fin.visitInsn(Opcodes.RETURN);
            fin.visitMaxs(0, 1);
            fin.visitEnd();
        }

        cw.visitEnd();
        return writeClassFile(VALUE_CLASS, cw);
    }

    /**
     * {@code simple(v)} and {@code viaGetter(v)} are the straight-line shapes the
     * pass targets; {@code ternary(c)} is javac's lowering of
     * {@code return (c ? new SrValue(1) : new SrValue(2)).x;} -- the GETFIELD sits
     * behind a join both arms branch into.
     */
    private Path writeHostClass() throws Exception {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER,
                HOST_CLASS, null, "java/lang/Object", null);

        MethodVisitor simple = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "simple", "(I)I", null, null);
        simple.visitCode();
        newValue(simple, Opcodes.ILOAD, 0);
        simple.visitVarInsn(Opcodes.ASTORE, 1);
        simple.visitVarInsn(Opcodes.ALOAD, 1);
        simple.visitFieldInsn(Opcodes.GETFIELD, VALUE_CLASS, "x", "I");
        simple.visitInsn(Opcodes.IRETURN);
        simple.visitMaxs(3, 2);
        simple.visitEnd();

        MethodVisitor viaGetter = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "viaGetter", "(I)I", null, null);
        viaGetter.visitCode();
        newValue(viaGetter, Opcodes.ILOAD, 0);
        viaGetter.visitVarInsn(Opcodes.ASTORE, 1);
        viaGetter.visitVarInsn(Opcodes.ALOAD, 1);
        viaGetter.visitMethodInsn(Opcodes.INVOKEVIRTUAL, VALUE_CLASS, "getX", "()I", false);
        viaGetter.visitInsn(Opcodes.IRETURN);
        viaGetter.visitMaxs(3, 2);
        viaGetter.visitEnd();

        // int written(int v) { SrValue s = new SrValue(v); s.x = s.x + 1; return s.x; }
        MethodVisitor written = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "written", "(I)I", null, null);
        written.visitCode();
        newValue(written, Opcodes.ILOAD, 0);
        written.visitVarInsn(Opcodes.ASTORE, 1);
        written.visitVarInsn(Opcodes.ALOAD, 1);
        written.visitVarInsn(Opcodes.ALOAD, 1);
        written.visitFieldInsn(Opcodes.GETFIELD, VALUE_CLASS, "x", "I");
        written.visitInsn(Opcodes.ICONST_1);
        written.visitInsn(Opcodes.IADD);
        written.visitFieldInsn(Opcodes.PUTFIELD, VALUE_CLASS, "x", "I");
        written.visitVarInsn(Opcodes.ALOAD, 1);
        written.visitFieldInsn(Opcodes.GETFIELD, VALUE_CLASS, "x", "I");
        written.visitInsn(Opcodes.IRETURN);
        written.visitMaxs(4, 2);
        written.visitEnd();

        // int stored(int v) { SrValue s = new SrValue(v); sink = s; return s.x; }
        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "sink", "Ljava/lang/Object;", null, null).visitEnd();
        MethodVisitor stored = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "stored", "(I)I", null, null);
        stored.visitCode();
        newValue(stored, Opcodes.ILOAD, 0);
        stored.visitVarInsn(Opcodes.ASTORE, 1);
        stored.visitVarInsn(Opcodes.ALOAD, 1);
        stored.visitFieldInsn(Opcodes.PUTSTATIC, HOST_CLASS, "sink", "Ljava/lang/Object;");
        stored.visitVarInsn(Opcodes.ALOAD, 1);
        stored.visitFieldInsn(Opcodes.GETFIELD, VALUE_CLASS, "x", "I");
        stored.visitInsn(Opcodes.IRETURN);
        stored.visitMaxs(3, 2);
        stored.visitEnd();

        // int storedInField(SrHost h, int v) { SrValue s = new SrValue(v); h.ref = s; return s.x; }
        cw.visitField(Opcodes.ACC_PUBLIC, "ref", "Ljava/lang/Object;", null, null).visitEnd();
        MethodVisitor inField = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "storedInField", "(L" + HOST_CLASS + ";I)I", null, null);
        inField.visitCode();
        newValue(inField, Opcodes.ILOAD, 1);
        inField.visitVarInsn(Opcodes.ASTORE, 2);
        inField.visitVarInsn(Opcodes.ALOAD, 0);
        inField.visitVarInsn(Opcodes.ALOAD, 2);
        inField.visitFieldInsn(Opcodes.PUTFIELD, HOST_CLASS, "ref", "Ljava/lang/Object;");
        inField.visitVarInsn(Opcodes.ALOAD, 2);
        inField.visitFieldInsn(Opcodes.GETFIELD, VALUE_CLASS, "x", "I");
        inField.visitInsn(Opcodes.IRETURN);
        inField.visitMaxs(3, 3);
        inField.visitEnd();

        // int reused(int v) { { SrValue s = new SrValue(v); r = s.x; } int k = r + 2; return k; }
        // with s and k sharing slot 1, as javac allocates them.
        MethodVisitor reused = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "reused", "(I)I", null, null);
        reused.visitCode();
        newValue(reused, Opcodes.ILOAD, 0);
        reused.visitVarInsn(Opcodes.ASTORE, 1);
        reused.visitVarInsn(Opcodes.ALOAD, 1);
        reused.visitFieldInsn(Opcodes.GETFIELD, VALUE_CLASS, "x", "I");
        reused.visitVarInsn(Opcodes.ISTORE, 2);
        reused.visitVarInsn(Opcodes.ILOAD, 2);
        reused.visitInsn(Opcodes.ICONST_2);
        reused.visitInsn(Opcodes.IADD);
        reused.visitVarInsn(Opcodes.ISTORE, 1);
        reused.visitVarInsn(Opcodes.ILOAD, 1);
        reused.visitInsn(Opcodes.IRETURN);
        reused.visitMaxs(3, 3);
        reused.visitEnd();

        // int argument(boolean c, SrValue p) { if (c) p = new SrValue(1); p.x = p.x + 1; return p.x; }
        // One store to the slot and no read before it in instruction order, but the slot is an
        // argument, assigned on entry: with c false every use is the caller's object.
        MethodVisitor argument = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "argument", "(ZL" + VALUE_CLASS + ";)I", null, null);
        Label keep = new Label();
        argument.visitCode();
        argument.visitVarInsn(Opcodes.ILOAD, 0);
        argument.visitJumpInsn(Opcodes.IFEQ, keep);
        newValueConst(argument, Opcodes.ICONST_1);
        argument.visitVarInsn(Opcodes.ASTORE, 1);
        argument.visitLabel(keep);
        argument.visitVarInsn(Opcodes.ALOAD, 1);
        argument.visitVarInsn(Opcodes.ALOAD, 1);
        argument.visitFieldInsn(Opcodes.GETFIELD, VALUE_CLASS, "x", "I");
        argument.visitInsn(Opcodes.ICONST_1);
        argument.visitInsn(Opcodes.IADD);
        argument.visitFieldInsn(Opcodes.PUTFIELD, VALUE_CLASS, "x", "I");
        argument.visitVarInsn(Opcodes.ALOAD, 1);
        argument.visitFieldInsn(Opcodes.GETFIELD, VALUE_CLASS, "x", "I");
        argument.visitInsn(Opcodes.IRETURN);
        argument.visitMaxs(3, 2);
        argument.visitEnd();

        MethodVisitor ternary = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "ternary", "(Z)I", null, null);
        Label elseArm = new Label();
        Label join = new Label();
        ternary.visitCode();
        newValueConst(ternary, Opcodes.ICONST_1);
        ternary.visitVarInsn(Opcodes.ASTORE, 1);
        newValueConst(ternary, Opcodes.ICONST_2);
        ternary.visitVarInsn(Opcodes.ASTORE, 2);
        ternary.visitVarInsn(Opcodes.ILOAD, 0);
        ternary.visitJumpInsn(Opcodes.IFEQ, elseArm);
        ternary.visitVarInsn(Opcodes.ALOAD, 1);
        ternary.visitJumpInsn(Opcodes.GOTO, join);
        ternary.visitLabel(elseArm);
        ternary.visitVarInsn(Opcodes.ALOAD, 2);
        ternary.visitLabel(join);
        ternary.visitFieldInsn(Opcodes.GETFIELD, VALUE_CLASS, "x", "I");
        ternary.visitInsn(Opcodes.IRETURN);
        ternary.visitMaxs(3, 3);
        ternary.visitEnd();

        cw.visitEnd();
        return writeClassFile(HOST_CLASS, cw);
    }

    private void newValue(MethodVisitor mv, int loadOpcode, int slot) {
        mv.visitTypeInsn(Opcodes.NEW, VALUE_CLASS);
        mv.visitInsn(Opcodes.DUP);
        mv.visitVarInsn(loadOpcode, slot);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, VALUE_CLASS, "<init>", "(I)V", false);
    }

    private void newValueConst(MethodVisitor mv, int constOpcode) {
        mv.visitTypeInsn(Opcodes.NEW, VALUE_CLASS);
        mv.visitInsn(Opcodes.DUP);
        mv.visitInsn(constOpcode);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, VALUE_CLASS, "<init>", "(I)V", false);
    }

    private Path writeClassFile(String internalName, ClassWriter cw) throws Exception {
        Path outputDir = Files.createTempDirectory("parparvm-scalar-replacement");
        Path classFile = outputDir.resolve(internalName + ".class");
        Files.createDirectories(classFile.getParent());
        Files.write(classFile, cw.toByteArray());
        return classFile;
    }
}
