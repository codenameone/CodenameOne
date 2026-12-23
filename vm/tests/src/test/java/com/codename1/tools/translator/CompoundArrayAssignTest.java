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

/// `a[i] op= v` compiles to `<a>; <i>; DUP2; xALOAD; <v>; op; xASTORE`. When both operands
/// are pure the translator replays them in place of the `DUP2`
/// (`bytecodes.ReplayExpression`), so the statement folds into one C assignment instead
/// of running on the operand stack. These pin when it may and may not.
class CompoundArrayAssignTest {
    private static final String HOST = "com/example/CaHost";

    @BeforeEach
    void cleanParser() {
        Parser.cleanup();
    }

    /// `cnt[i + 1] += cnt[i]` over a final field: no operand-stack DUP2 left, and the field
    /// read ONCE although the replay names it twice. The method has no loop, so this is the
    /// hoist the replay asks for rather than the one every loop gets: without it the load
    /// and the store each read `cnt`, and a thread that reaches the object while its
    /// constructor runs can see null for one and the array for the other.
    @Test
    void pureOperandsAreReplayed() throws Exception {
        String body = cFunctionBody(translate(), "_prefix___int(");
        assertFalse(body.contains("BC_DUP2"), "a[i+1] += a[i] must fold, was:\n" + body);
        assertTrue(body.contains("CN1_ARRAY_DATA"), "the store must be a direct element write, was:\n" + body);
        assertEquals(1, occurrences(body, "get_field_com_example_CaHost_cnt(__cn1ThisObject)"),
                "the replayed field must be read once, was:\n" + body);
    }

    /// The final field of ANOTHER object: nothing caches `h.cnt` for the method, so a
    /// replay would read it twice, and `h` may still be under construction on another
    /// thread. The duplicated value stays one read.
    @Test
    void finalFieldOfAnotherObjectIsNotReplayed() throws Exception {
        String body = cFunctionBody(translate(), "_bumpOther___com_example_CaHost_int(");
        assertTrue(body.contains("BC_DUP2"), "another object's final field must not be read twice, was:\n" + body);
    }

    /// Inside a constructor the final field is still being written, so even `this.cnt`
    /// is not read twice.
    @Test
    void finalFieldInItsConstructorIsNotReplayed() throws Exception {
        String body = cFunctionBody(translate(), "___INIT_____int(");
        assertTrue(body.contains("BC_DUP2"), "a constructor must not read its own final field twice, was:\n" + body);
    }

    /// A mutable array field can be replaced between the two reads by another thread, and
    /// the statement would then load from one array and store into the other. Not volatile
    /// is not enough: the duplicated value must stay one read.
    @Test
    void mutableFieldIsNotReplayed() throws Exception {
        String body = cFunctionBody(translate(), "_bumpMutable___int(");
        assertTrue(body.contains("BC_DUP2"), "a non-final array field must not be read twice, was:\n" + body);
    }

    /// A volatile array field can be replaced between the two reads by another thread,
    /// so the duplicated value must stay one read.
    @Test
    void volatileFieldIsNotReplayed() throws Exception {
        String body = cFunctionBody(translate(), "_bumpVolatile___int(");
        assertTrue(body.contains("BC_DUP2"), "a volatile array field must not be read twice, was:\n" + body);
    }

    /// An index that is itself an array element is not replayed: the scan only accepts
    /// locals, constants, arithmetic without division and reads of final fields.
    @Test
    void indexThatReadsAnArrayIsNotReplayed() throws Exception {
        String body = cFunctionBody(translate(), "_bumpIndirect___int(");
        assertTrue(body.contains("BC_DUP2"), "an array-element index must not be replayed, was:\n" + body);
    }

    /// Division can trap, so an index computed with one is not replayed either.
    @Test
    void indexWithDivisionIsNotReplayed() throws Exception {
        String body = cFunctionBody(translate(), "_bumpDiv___int(");
        assertTrue(body.contains("BC_DUP2"), "an index containing '/' must not be replayed, was:\n" + body);
    }

    private String translate() throws Exception {
        Path hostFile = writeHost();
        Parser.parse(hostFile.toFile());
        ByteCodeClass objectClass = new ByteCodeClass("java_lang_Object", "java/lang/Object");
        ByteCodeClass host = Parser.getClassObject("com_example_CaHost");
        host.setBaseClassObject(objectClass);
        host.setBaseInterfacesObject(Collections.<ByteCodeClass>emptyList());
        host.updateAllDependencies();
        List<ByteCodeClass> classes = Arrays.asList(objectClass, host);
        // As Parser does before any C is generated; without it no field counts as fixed.
        ThisFieldHoist.recordFieldWrites(classes);
        return host.generateCCode(classes);
    }

    private static int occurrences(String s, String what) {
        int n = 0;
        for (int p = s.indexOf(what); p >= 0; p = s.indexOf(what, p + 1)) {
            n++;
        }
        return n;
    }

    private String cFunctionBody(String code, String marker) {
        int nameAt = code.indexOf(marker);
        assertTrue(nameAt >= 0, "generated code has no function matching " + marker + ":\n" + code);
        int start = code.indexOf('{', nameAt);
        int end = code.indexOf("\n}", start + 1);
        assertTrue(start >= 0 && end > start, "could not delimit the body of " + marker);
        return code.substring(start, end);
    }

    /// {@code class CaHost { final int[] cnt; volatile int[] vol; final int[] idx; int[] mut; ... }}
    private Path writeHost() throws Exception {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, HOST, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "cnt", "[I", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_VOLATILE, "vol", "[I", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "idx", "[I", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "mut", "[I", null, null).visitEnd();

        // void prefix(int i) { cnt[i + 1] += cnt[i]; }
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "prefix", "(I)V", null, null);
        mv.visitCode();
        field(mv, "cnt");
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IADD);
        mv.visitInsn(Opcodes.DUP2);
        mv.visitInsn(Opcodes.IALOAD);
        field(mv, "cnt");
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitInsn(Opcodes.IALOAD);
        mv.visitInsn(Opcodes.IADD);
        mv.visitInsn(Opcodes.IASTORE);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        // void bumpMutable(int i) { mut[i]++; }
        bump(cw, "bumpMutable", mv2 -> {
            field(mv2, "mut");
            mv2.visitVarInsn(Opcodes.ILOAD, 1);
        });
        // void bumpVolatile(int i) { vol[i]++; }
        bump(cw, "bumpVolatile", mv2 -> {
            field(mv2, "vol");
            mv2.visitVarInsn(Opcodes.ILOAD, 1);
        });
        // void bumpIndirect(int i) { cnt[idx[i]]++; }
        bump(cw, "bumpIndirect", mv2 -> {
            field(mv2, "cnt");
            field(mv2, "idx");
            mv2.visitVarInsn(Opcodes.ILOAD, 1);
            mv2.visitInsn(Opcodes.IALOAD);
        });
        // static void bumpOther(CaHost h, int i) { h.cnt[i]++; }
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "bumpOther", "(L" + HOST + ";I)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, HOST, "cnt", "[I");
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitInsn(Opcodes.DUP2);
        mv.visitInsn(Opcodes.IALOAD);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IADD);
        mv.visitInsn(Opcodes.IASTORE);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        // CaHost(int i) { cnt = new int[4]; cnt[i]++; }
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(I)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitInsn(Opcodes.ICONST_4);
        mv.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_INT);
        mv.visitFieldInsn(Opcodes.PUTFIELD, HOST, "cnt", "[I");
        field(mv, "cnt");
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitInsn(Opcodes.DUP2);
        mv.visitInsn(Opcodes.IALOAD);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IADD);
        mv.visitInsn(Opcodes.IASTORE);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        // void bumpDiv(int i) { cnt[i / 3]++; }
        bump(cw, "bumpDiv", mv2 -> {
            field(mv2, "cnt");
            mv2.visitVarInsn(Opcodes.ILOAD, 1);
            mv2.visitInsn(Opcodes.ICONST_3);
            mv2.visitInsn(Opcodes.IDIV);
        });

        cw.visitEnd();
        Path outputDir = Files.createTempDirectory("parparvm-compound-array");
        Path classFile = outputDir.resolve(HOST + ".class");
        Files.createDirectories(classFile.getParent());
        Files.write(classFile, cw.toByteArray());
        return classFile;
    }

    private interface Operands {
        void push(MethodVisitor mv);
    }

    /// `<operands>; DUP2; IALOAD; ICONST_1; IADD; IASTORE`, i.e. `a[i]++`.
    private void bump(ClassWriter cw, String name, Operands operands) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, "(I)V", null, null);
        mv.visitCode();
        operands.push(mv);
        mv.visitInsn(Opcodes.DUP2);
        mv.visitInsn(Opcodes.IALOAD);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IADD);
        mv.visitInsn(Opcodes.IASTORE);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private void field(MethodVisitor mv, String name) {
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, HOST, name, "[I");
    }
}
