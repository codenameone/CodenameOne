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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// ThisFieldHoist reads a final field of `this` once at the top of a method with a loop,
/// and for an array its length and element pointer too. These pin which fields qualify:
/// a field some method other than a constructor writes, or one that is not final, must
/// keep being read at every use.
class ThisFieldHoistTest {
    private static final String HOST = "com/example/HfHost";
    private static final String SUB = "com/example/HfSub";

    @BeforeEach
    void cleanParser() {
        Parser.cleanup();
    }

    /// The positive control: a final array read in a loop is cached with its header.
    @Test
    void finalArrayInLoopIsCached() throws Exception {
        String body = cFunctionBody(translate(true), "_sumFinal___int_R_int(");
        assertTrue(body.contains("__cn1f_com_example_HfHost_arr_data"), "the final array must be cached, was:\n" + body);
        assertTrue(body.contains("cn1_view_element_int("), "its reads must use the cached header, was:\n" + body);
    }

    /// Another thread or a call may replace a non-final field between two iterations.
    @Test
    void nonFinalFieldIsNotCached() throws Exception {
        String body = cFunctionBody(translate(true), "_sumPlain___int_R_int(");
        assertFalse(body.contains("__cn1f_"), "a non-final field must not be cached, was:\n" + body);
    }

    /// javac never writes a final field outside a constructor, but other compilers and old
    /// class files may; such a field is treated as mutable.
    @Test
    void finalFieldWrittenOutsideConstructorIsNotCached() throws Exception {
        String body = cFunctionBody(translate(true), "_sumReassigned___int_R_int(");
        assertFalse(body.contains("__cn1f_"), "a final field written by reset() must not be cached, was:\n" + body);
    }

    /// A constructor writes the final fields this caches: `arr = new int[n]; for (...) arr[i] = i;`
    /// read at the top of the constructor would cache the field before its store, i.e. null, and
    /// every element store in the loop would go through the cached header of nothing.
    @Test
    void constructorIsLeftAlone() throws Exception {
        String body = cFunctionBody(translate(true), "HfHost___INIT_____int(");
        assertTrue(body.contains("get_field_com_example_HfHost_arr(__cn1ThisObject)"),
                "the constructor must read the field it just stored through this, was:\n" + body);
        assertFalse(body.contains("__cn1f_"), "a constructor must not cache a field it writes, was:\n" + body);
    }

    /// Without a loop every read happens once anyway.
    @Test
    void methodWithoutLoopIsLeftAlone() throws Exception {
        String body = cFunctionBody(translate(true), "_first___R_int(");
        assertFalse(body.contains("__cn1f_"), "a loop-free method must not be rewritten, was:\n" + body);
    }

    /// The writes are only known once recordFieldWrites has scanned every class, so a
    /// translation that skipped it caches nothing rather than trusting ACC_FINAL alone.
    @Test
    void nothingIsCachedWithoutTheWriteScan() throws Exception {
        String body = cFunctionBody(translate(false), "_sumFinal___int_R_int(");
        assertFalse(body.contains("__cn1f_"), "without the write scan nothing may be cached, was:\n" + body);
    }

    /// An array argument no ASTORE writes is read once, with its header.
    @Test
    void invariantArrayArgumentIsCached() throws Exception {
        String body = cFunctionBody(translate(true), "_argSum___int_1ARRAY_int_R_int(");
        assertTrue(body.contains("JAVA_OBJECT __cn1a_0 = locals[0].data.o;"), "the argument must be cached, was:\n" + body);
        assertTrue(body.contains("__cn1a_0_data"), "its reads must use the cached header, was:\n" + body);
    }

    /// `x = y;` inside the loop: the slot changes under the loop, so it must be re-read.
    @Test
    void reassignedArgumentIsNotCached() throws Exception {
        String body = cFunctionBody(translate(true), "_argReassigned___int_1ARRAY_int_1ARRAY_int_R_int(");
        assertFalse(body.contains("__cn1a_0"), "a reassigned argument must not be cached, was:\n" + body);
        assertTrue(body.contains("__cn1a_1"), "the other, untouched argument should still be, was:\n" + body);
    }

    /// `((Sub) this).sarr[i]` in a method of the base class: the cast emits nothing, so the
    /// read names `this`, but only a subclass instance has the field. Hoisted to the top of
    /// the method it would read past the end of every plain base instance.
    @Test
    void subclassFieldThroughCastIsNotCached() throws Exception {
        String code = translate(true);
        String body = cFunctionBody(code, "_subSum___int_R_int(");
        assertTrue(body.contains("get_field_com_example_HfSub_sarr(__cn1ThisObject)"),
                "the test must read the subclass field through this, was:\n" + body);
        assertFalse(body.contains("__cn1f_"), "a subclass field must not be cached in a base method, was:\n" + body);
        // The same field in the subclass's own method is the subclass's: that one may be cached.
        String own = cFunctionBody(code, "HfSub_ownSum___int_R_int(");
        assertTrue(own.contains("__cn1f_com_example_HfSub_sarr_data"), "the subclass's own read should be cached, was:\n" + own);
    }

    private String translate(boolean recordWrites) throws Exception {
        Path hostFile = writeHost();
        Parser.parse(hostFile.toFile());
        Parser.parse(writeSub().toFile());
        ByteCodeClass objectClass = new ByteCodeClass("java_lang_Object", "java/lang/Object");
        ByteCodeClass host = Parser.getClassObject("com_example_HfHost");
        host.setBaseClassObject(objectClass);
        host.setBaseInterfacesObject(Collections.<ByteCodeClass>emptyList());
        ByteCodeClass sub = Parser.getClassObject("com_example_HfSub");
        sub.setBaseClassObject(host);
        sub.setBaseInterfacesObject(Collections.<ByteCodeClass>emptyList());
        host.updateAllDependencies();
        sub.updateAllDependencies();
        List<ByteCodeClass> classes = Arrays.asList(objectClass, host, sub);
        if (recordWrites) {
            ThisFieldHoist.recordFieldWrites(classes);
        }
        return host.generateCCode(classes) + sub.generateCCode(classes);
    }

    private String cFunctionBody(String code, String marker) {
        int nameAt = code.indexOf(marker);
        assertTrue(nameAt >= 0, "generated code has no function matching " + marker + ":\n" + code);
        int start = code.indexOf('{', nameAt);
        int end = code.indexOf("\n}", start + 1);
        assertTrue(start >= 0 && end > start, "could not delimit the body of " + marker);
        return code.substring(start, end);
    }

    private Path writeHost() throws Exception {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, HOST, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "arr", "[I", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "plain", "[I", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "reassigned", "[I", null, null).visitEnd();

        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        for (String f : new String[] {"arr", "plain", "reassigned"}) {
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitIntInsn(Opcodes.BIPUSH, 8);
            init.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_INT);
            init.visitFieldInsn(Opcodes.PUTFIELD, HOST, f, "[I");
        }
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        // `HfHost(int n) { arr = ...; plain = ...; reassigned = ...; for (int i = 0; i < n; i++) arr[i] = i; }`
        MethodVisitor sized = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(I)V", null, null);
        sized.visitCode();
        sized.visitVarInsn(Opcodes.ALOAD, 0);
        sized.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        for (String f : new String[] {"arr", "plain", "reassigned"}) {
            sized.visitVarInsn(Opcodes.ALOAD, 0);
            sized.visitVarInsn(Opcodes.ILOAD, 1);
            sized.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_INT);
            sized.visitFieldInsn(Opcodes.PUTFIELD, HOST, f, "[I");
        }
        Label sizedTop = new Label();
        Label sizedEnd = new Label();
        sized.visitInsn(Opcodes.ICONST_0);
        sized.visitVarInsn(Opcodes.ISTORE, 2);
        sized.visitLabel(sizedTop);
        sized.visitVarInsn(Opcodes.ILOAD, 2);
        sized.visitVarInsn(Opcodes.ILOAD, 1);
        sized.visitJumpInsn(Opcodes.IF_ICMPGE, sizedEnd);
        sized.visitVarInsn(Opcodes.ALOAD, 0);
        sized.visitFieldInsn(Opcodes.GETFIELD, HOST, "arr", "[I");
        sized.visitVarInsn(Opcodes.ILOAD, 2);
        sized.visitVarInsn(Opcodes.ILOAD, 2);
        sized.visitInsn(Opcodes.IASTORE);
        sized.visitIincInsn(2, 1);
        sized.visitJumpInsn(Opcodes.GOTO, sizedTop);
        sized.visitLabel(sizedEnd);
        sized.visitInsn(Opcodes.RETURN);
        sized.visitMaxs(0, 0);
        sized.visitEnd();

        MethodVisitor reset = cw.visitMethod(Opcodes.ACC_PUBLIC, "reset", "()V", null, null);
        reset.visitCode();
        reset.visitVarInsn(Opcodes.ALOAD, 0);
        reset.visitInsn(Opcodes.ICONST_1);
        reset.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_INT);
        reset.visitFieldInsn(Opcodes.PUTFIELD, HOST, "reassigned", "[I");
        reset.visitInsn(Opcodes.RETURN);
        reset.visitMaxs(0, 0);
        reset.visitEnd();

        sumLoop(cw, "sumFinal", HOST, "arr", false);
        sumLoop(cw, "sumPlain", HOST, "plain", false);
        sumLoop(cw, "sumReassigned", HOST, "reassigned", false);
        sumLoop(cw, "subSum", SUB, "sarr", true);

        argLoop(cw, "argSum", "([II)I", false);
        argLoop(cw, "argReassigned", "([I[II)I", true);

        MethodVisitor first = cw.visitMethod(Opcodes.ACC_PUBLIC, "first", "()I", null, null);
        first.visitCode();
        first.visitVarInsn(Opcodes.ALOAD, 0);
        first.visitFieldInsn(Opcodes.GETFIELD, HOST, "arr", "[I");
        first.visitInsn(Opcodes.ICONST_0);
        first.visitInsn(Opcodes.IALOAD);
        first.visitInsn(Opcodes.IRETURN);
        first.visitMaxs(0, 0);
        first.visitEnd();

        cw.visitEnd();
        return writeClass(HOST, cw);
    }

    /// `class HfSub extends HfHost { final int[] sarr = new int[8]; int ownSum(int n) {...} }`
    private Path writeSub() throws Exception {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, SUB, null, HOST, null);
        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "sarr", "[I", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, HOST, "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitIntInsn(Opcodes.BIPUSH, 8);
        init.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_INT);
        init.visitFieldInsn(Opcodes.PUTFIELD, SUB, "sarr", "[I");
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        sumLoop(cw, "ownSum", SUB, "sarr", false);
        cw.visitEnd();
        return writeClass(SUB, cw);
    }

    private Path writeClass(String name, ClassWriter cw) throws Exception {
        Path outputDir = Files.createTempDirectory("parparvm-this-field-hoist");
        Path classFile = outputDir.resolve(name + ".class");
        Files.createDirectories(classFile.getParent());
        Files.write(classFile, cw.toByteArray());
        return classFile;
    }

    /// `static int f(int[] x[, int[] y], int n) { int s = 0; for (int i = 0; i < n; i++) {
    /// [x = y;] s += x[i]; } return s; }`
    private void argLoop(ClassWriter cw, String name, String desc, boolean reassign) {
        int n = reassign ? 2 : 1;
        int s = n + 1;
        int i = n + 2;
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, desc, null, null);
        mv.visitCode();
        Label top = new Label();
        Label end = new Label();
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitVarInsn(Opcodes.ISTORE, s);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitVarInsn(Opcodes.ISTORE, i);
        mv.visitLabel(top);
        mv.visitVarInsn(Opcodes.ILOAD, i);
        mv.visitVarInsn(Opcodes.ILOAD, n);
        mv.visitJumpInsn(Opcodes.IF_ICMPGE, end);
        if (reassign) {
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitVarInsn(Opcodes.ASTORE, 0);
            // Read the untouched argument too, so the test can see it still cached.
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitVarInsn(Opcodes.ILOAD, i);
            mv.visitInsn(Opcodes.IALOAD);
            mv.visitVarInsn(Opcodes.ILOAD, s);
            mv.visitInsn(Opcodes.IADD);
            mv.visitVarInsn(Opcodes.ISTORE, s);
        }
        mv.visitVarInsn(Opcodes.ILOAD, s);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ILOAD, i);
        mv.visitInsn(Opcodes.IALOAD);
        mv.visitInsn(Opcodes.IADD);
        mv.visitVarInsn(Opcodes.ISTORE, s);
        mv.visitIincInsn(i, 1);
        mv.visitJumpInsn(Opcodes.GOTO, top);
        mv.visitLabel(end);
        mv.visitVarInsn(Opcodes.ILOAD, s);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /// `int s = 0; for (int i = 0; i < n; i++) s += this.<field>[i]; return s;`, or with
    /// `((<owner>) this).<field>[i]` when `cast`.
    private void sumLoop(ClassWriter cw, String name, String owner, String field, boolean cast) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, "(I)I", null, null);
        mv.visitCode();
        Label top = new Label();
        Label end = new Label();
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitVarInsn(Opcodes.ISTORE, 2);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitVarInsn(Opcodes.ISTORE, 3);
        mv.visitLabel(top);
        mv.visitVarInsn(Opcodes.ILOAD, 3);
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitJumpInsn(Opcodes.IF_ICMPGE, end);
        mv.visitVarInsn(Opcodes.ILOAD, 2);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        if (cast) {
            mv.visitTypeInsn(Opcodes.CHECKCAST, owner);
        }
        mv.visitFieldInsn(Opcodes.GETFIELD, owner, field, "[I");
        mv.visitVarInsn(Opcodes.ILOAD, 3);
        mv.visitInsn(Opcodes.IALOAD);
        mv.visitInsn(Opcodes.IADD);
        mv.visitVarInsn(Opcodes.ISTORE, 2);
        mv.visitIincInsn(3, 1);
        mv.visitJumpInsn(Opcodes.GOTO, top);
        mv.visitLabel(end);
        mv.visitVarInsn(Opcodes.ILOAD, 2);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }
}
