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

import com.codename1.tools.translator.bytecodes.IInc;
import com.codename1.tools.translator.bytecodes.Instruction;
import com.codename1.tools.translator.bytecodes.Invoke;
import com.codename1.tools.translator.bytecodes.Jump;
import com.codename1.tools.translator.bytecodes.LabelInstruction;
import com.codename1.tools.translator.bytecodes.VarOp;
import com.codename1.tools.translator.classfile.Label;
import com.codename1.tools.translator.classfile.Opcodes;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Which loops of a backend build test for the end of a virtual thread's turn
/// (LoopParking.sliceHeads): those that can run long and hold more than arithmetic.
class LoopSliceTest {
    private static Set<Integer> heads(Instruction... code) {
        List<Instruction> all = Arrays.asList(code);
        return LoopParking.sliceHeads("demo_Work", "run", "(I)I", all);
    }

    private static Set<Integer> at(Integer... indices) {
        return new HashSet<>(Arrays.asList(indices));
    }

    private static Instruction call(String owner, String name, String desc) {
        return new Invoke(Opcodes.INVOKESTATIC, owner, name, desc, false);
    }

    private static Instruction load() {
        return new VarOp(Opcodes.ILOAD, 0);
    }

    @Test
    void aLoopThatOnlyComputesIsLeftAlone() {
        Label head = new Label();
        assertEquals(Collections.<Integer>emptySet(), heads(new LabelInstruction(head), new IInc(0, -1), load(),
                new Jump(Opcodes.IFGT, head)));
    }

    @Test
    void aLoopThatCallsTests() {
        Label head = new Label();
        assertEquals(at(1), heads(load(), new LabelInstruction(head), call("demo/Work", "step", "()V"), load(),
                new Jump(Opcodes.IFGT, head)));
    }

    @Test
    void ofNestedLoopsTheOuterTests() {
        Label outer = new Label();
        Label inner = new Label();
        assertEquals(at(0), heads(new LabelInstruction(outer), new LabelInstruction(inner), new IInc(1, -1), load(),
                new Jump(Opcodes.IFGT, inner), load(), new Jump(Opcodes.IFGT, outer)));
    }

    @Test
    void aSecondJumpBackIsNotAnInnerLoop() {
        Label head = new Label();
        assertEquals(Collections.<Integer>emptySet(), heads(new LabelInstruction(head), load(),
                new Jump(Opcodes.IFEQ, head), new IInc(0, -1), load(), new Jump(Opcodes.IFGT, head)));
    }

    @Test
    void aMethodThatCallsItselfTestsWhereItStarts() {
        assertEquals(at(0), heads(load(), call("demo/Work", "run", "(I)I")));
        assertEquals(Collections.<Integer>emptySet(), heads(load(), call("demo/Work", "run", "(J)I")));
        assertEquals(Collections.<Integer>emptySet(), heads(load(), call("demo/Other", "run", "(I)I")));
    }
}
