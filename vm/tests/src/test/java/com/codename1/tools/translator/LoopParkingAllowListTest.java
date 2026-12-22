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
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The calls a parked loop may contain are an explicit allow-list (LoopParking.SAFE_CALLS).
/// This holds the list to cn1_globals.h: every name must exist there, and none may be one
/// that allocates, runs Java, touches a monitor or reads a class object. Generated code
/// naming anything else must disqualify the loop.
class LoopParkingAllowListTest {
    private static final Set<String> C_WORDS = new HashSet<>(Arrays.asList("if", "while", "for", "return", "sizeof"));

    private static String header() throws Exception {
        Path p = Paths.get("../ByteCodeTranslator/src/cn1_globals.h");
        if (!Files.exists(p)) {
            p = Paths.get("vm/ByteCodeTranslator/src/cn1_globals.h");
        }
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    @Test
    void everyAllowedNameExistsAndIsPure() throws Exception {
        String h = header();
        for (String n : LoopParking.safeCalls()) {
            if (C_WORDS.contains(n)) {
                continue;
            }
            assertTrue(h.matches("(?s).*\\b" + n + "\\b.*"), n + " is not in cn1_globals.h");
            for (String bad : new String[]{"OBJECT", "STATIC", "monitor", "Monitor", "class__", "alloc", "Alloc",
                    "STRING", "throw", "invoke", "virtual"}) {
                assertTrue(n.indexOf(bad) < 0, n + " names " + bad);
            }
        }
    }

    @Test
    void unknownOrUnsafeCodeDisqualifies() {
        assertNull(LoopParking.safeCode("(JAVA_INT)CN1_ARRAY_ELEMENT_INT(olocals_1_, i) + BC_ISHL_EXPR(a, 3)"));
        String[] unsafe = {
            "__STATIC_INITIALIZER_com_x_Y(threadStateData)",
            "STRING_FROM_CONSTANT_POOL_OFFSET(12)",
            "monitorEnterBlock(threadStateData, o)",
            "x = ((JAVA_OBJECT)o)->__codenameOneParentClsReference == &class__java_lang_String",
            "CN1_ARRAY_ELEMENT_OBJECT(a, i)",
            "BC_NEWFANGLED_EXPR(a, b)",
            "CN1_ARRAY_ELEMENT_FUTURE(a, i)",
            "cn1SaturateToSomething(d)",
            "get_static_com_x_Y_f(threadStateData)",
        };
        for (String u : unsafe) {
            assertNotNull(LoopParking.safeCode(u), u);
        }
    }

    /// The resume goes before a `return` STATEMENT only: the word inside a string or
    /// char literal or a comment is left alone, and so is an identifier containing it.
    @Test
    void resumeSkipsLiteralsAndComments() {
        String in = "/* return here */ x = \"no return \\\" return\"; // return\n"
                + "c = 'r'; xreturn_ = 1; if (a) return 3;";
        String out = LoopParking.resumeBeforeReturn(in);
        assertEquals("/* return here */ x = \"no return \\\" return\"; // return\n"
                + "c = 'r'; xreturn_ = 1; if (a) for(CN1_LOOP_RESUME_EXPR(threadStateData);;) return 3;", out);
    }

    /// `o.next.x` reduces to ONE primitive GETFIELD whose fused receiver is the
    /// reference GETFIELD `o.next`: a reference loaded from the heap inside the loop,
    /// which a parked thread must never do. The disqualifier has to look through the
    /// fusion and name that, rather than pass the outer access because it is primitive.
    @Test
    void fusedReferenceReceiverDisqualifies() {
        java.util.List<com.codename1.tools.translator.bytecodes.Instruction> code =
                new java.util.ArrayList<com.codename1.tools.translator.bytecodes.Instruction>();
        code.add(new com.codename1.tools.translator.bytecodes.VarOp(
                com.codename1.tools.translator.classfile.Opcodes.ALOAD, 1));
        code.add(new com.codename1.tools.translator.bytecodes.Field(
                com.codename1.tools.translator.classfile.Opcodes.GETFIELD, "N", "next", "LN;"));
        code.add(new com.codename1.tools.translator.bytecodes.Field(
                com.codename1.tools.translator.classfile.Opcodes.GETFIELD, "N", "x", "I"));
        assertEquals(0, com.codename1.tools.translator.bytecodes.Field.tryReduce(code, 1), "o.next fuses");
        assertEquals(0, com.codename1.tools.translator.bytecodes.Field.tryReduce(code, 1), "o.next.x fuses");
        assertEquals(1, code.size());
        com.codename1.tools.translator.bytecodes.Field outer =
                (com.codename1.tools.translator.bytecodes.Field) code.get(0);
        assertFalse(outer.isObject());
        assertTrue(outer.getTargetOp() instanceof com.codename1.tools.translator.bytecodes.Field);
        assertEquals("fused operand: reference field", LoopParking.disqualifier(outer));

        // The same shape over a local receiver (`o.x`) is fine: only the fused operand
        // decides, not the fact that something was fused.
        java.util.List<com.codename1.tools.translator.bytecodes.Instruction> local =
                new java.util.ArrayList<com.codename1.tools.translator.bytecodes.Instruction>();
        local.add(new com.codename1.tools.translator.bytecodes.VarOp(
                com.codename1.tools.translator.classfile.Opcodes.ALOAD, 1));
        local.add(new com.codename1.tools.translator.bytecodes.Field(
                com.codename1.tools.translator.classfile.Opcodes.GETFIELD, "N", "x", "I"));
        assertEquals(0, com.codename1.tools.translator.bytecodes.Field.tryReduce(local, 1));
        assertNull(LoopParking.disqualifier(local.get(0)));
    }

    /// A label reached only after a GOTO is walked at depth 0; a back-edge reaching it
    /// later at another depth must refuse the loop, not pass unchecked.
    @Test
    void aBackEdgeToALabelWalkedAfterAGotoIsHeldToItsDepth() {
        com.codename1.tools.translator.classfile.Label l0 = new com.codename1.tools.translator.classfile.Label();
        com.codename1.tools.translator.classfile.Label l1 = new com.codename1.tools.translator.classfile.Label();
        com.codename1.tools.translator.classfile.Label l2 = new com.codename1.tools.translator.classfile.Label();
        java.util.List<com.codename1.tools.translator.bytecodes.Instruction> code =
                new java.util.ArrayList<com.codename1.tools.translator.bytecodes.Instruction>();
        code.add(new com.codename1.tools.translator.bytecodes.LabelInstruction(l0));
        code.add(new com.codename1.tools.translator.bytecodes.Jump(
                com.codename1.tools.translator.classfile.Opcodes.GOTO, l2));
        code.add(new com.codename1.tools.translator.bytecodes.LabelInstruction(l1));
        code.add(new com.codename1.tools.translator.bytecodes.Jump(
                com.codename1.tools.translator.classfile.Opcodes.GOTO, l2));
        code.add(new com.codename1.tools.translator.bytecodes.LabelInstruction(l2));
        code.add(new com.codename1.tools.translator.bytecodes.VarOp(
                com.codename1.tools.translator.classfile.Opcodes.ILOAD, 1));
        code.add(new com.codename1.tools.translator.bytecodes.Jump(
                com.codename1.tools.translator.classfile.Opcodes.GOTO, l1));
        java.util.Map<com.codename1.tools.translator.classfile.Label, Integer> labelAt =
                new java.util.HashMap<com.codename1.tools.translator.classfile.Label, Integer>();
        labelAt.put(l0, 0);
        labelAt.put(l1, 2);
        labelAt.put(l2, 4);
        assertEquals("stack depth mismatch", LoopParking.refCheck(null, code, labelAt, 0, code.size() - 1,
                new java.util.HashSet<String>()));
    }

    /// Fused code that reads the operand stack has a stack effect refCheck cannot
    /// state, so a loop containing it is not parked.
    @Test
    void stackTouchingCodeIsRecognised() {
        assertTrue(LoopParking.touchesStack("x = POP_OBJ();"));
        assertTrue(LoopParking.touchesStack("SP[-1].data.o"));
        assertTrue(LoopParking.touchesStack("PUSH_INT(ilocals_2_ + 1);"));
        assertFalse(LoopParking.touchesStack("ilocals_2_ = CN1_ARRAY_ELEMENT_INT(olocals_1_, ilocals_3_);"));
    }
}
