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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.tools.translator.bytecodes.Instruction;
import org.junit.jupiter.api.Test;
import com.codename1.tools.translator.classfile.Label;
import org.objectweb.asm.Opcodes;

/// The bounds proof for a single access dominated by its own guard,
/// `if (k >= 0 && k < a.length) ... a[k] ...` -- the shape a translated Python
/// subscript takes. Locals: 0 = k (int), 1 = a (Object[]), 2 = v.
class BoundsGuardProofTest {

    private static BytecodeMethod method() {
        BytecodeMethod m = new BytecodeMethod("Example", Opcodes.ACC_STATIC, "sample",
                "(I[Ljava/lang/Object;Ljava/lang/Object;)V", null, null);
        m.setMaxes(4, 3);
        return m;
    }

    private static void guard(BytecodeMethod m, Label skip, boolean nonNegative) {
        if (nonNegative) {
            m.addVariableOperation(Opcodes.ILOAD, 0);
            m.addJump(Opcodes.IFLT, skip);
        }
        m.addVariableOperation(Opcodes.ILOAD, 0);
        m.addVariableOperation(Opcodes.ALOAD, 1);
        m.addInstruction(Opcodes.ARRAYLENGTH);
        m.addJump(Opcodes.IF_ICMPGE, skip);
    }

    /// a[k] = v; a[k];
    private static void accesses(BytecodeMethod m) {
        m.addVariableOperation(Opcodes.ALOAD, 1);
        m.addVariableOperation(Opcodes.ILOAD, 0);
        m.addVariableOperation(Opcodes.ALOAD, 2);
        m.addInstruction(Opcodes.AASTORE);
        m.addVariableOperation(Opcodes.ALOAD, 1);
        m.addVariableOperation(Opcodes.ILOAD, 0);
        m.addInstruction(Opcodes.AALOAD);
        m.addInstruction(Opcodes.POP);
    }

    private static Instruction find(BytecodeMethod m, int opcode) {
        for (Instruction i : m.getInstructions()) {
            if (i.getOpcode() == opcode) {
                return i;
            }
        }
        throw new AssertionError("no " + opcode);
    }

    private static void assertProven(BytecodeMethod m, boolean proven) {
        m.analyzeBoundsChecks();
        if (proven) {
            assertTrue(find(m, Opcodes.AASTORE).isBoundsSafe(), "store under the guard is in range");
            assertTrue(find(m, Opcodes.AALOAD).isBoundsSafe(), "load under the guard is in range");
        } else {
            assertFalse(find(m, Opcodes.AASTORE).isBoundsSafe(), "store must keep its check");
            assertFalse(find(m, Opcodes.AALOAD).isBoundsSafe(), "load must keep its check");
        }
    }

    @Test
    void guardedAccessesAreProven() {
        BytecodeMethod m = method();
        Label skip = new Label();
        guard(m, skip, true);
        accesses(m);
        m.addLabel(skip);
        m.addInstruction(Opcodes.RETURN);
        assertProven(m, true);
    }

    @Test
    void withoutTheNonNegativeTestNothingIsProven() {
        BytecodeMethod m = method();
        Label skip = new Label();
        guard(m, skip, false);
        accesses(m);
        m.addLabel(skip);
        m.addInstruction(Opcodes.RETURN);
        assertProven(m, false);
    }

    @Test
    void aWriteOfTheIndexEndsTheProof() {
        BytecodeMethod m = method();
        Label skip = new Label();
        guard(m, skip, true);
        m.addInstruction(Opcodes.ICONST_5);
        m.addVariableOperation(Opcodes.ISTORE, 0);
        accesses(m);
        m.addLabel(skip);
        m.addInstruction(Opcodes.RETURN);
        assertProven(m, false);
    }

    @Test
    void aWriteOfTheArrayEndsTheProof() {
        BytecodeMethod m = method();
        Label skip = new Label();
        guard(m, skip, true);
        m.addVariableOperation(Opcodes.ALOAD, 2);
        m.addTypeInstruction(Opcodes.CHECKCAST, "[Ljava/lang/Object;");
        m.addVariableOperation(Opcodes.ASTORE, 1);
        accesses(m);
        m.addLabel(skip);
        m.addInstruction(Opcodes.RETURN);
        assertProven(m, false);
    }

    @Test
    void aJumpFromBeforeTheGuardEndsTheProof() {
        BytecodeMethod m = method();
        Label skip = new Label();
        Label mid = new Label();
        m.addVariableOperation(Opcodes.ALOAD, 2);
        m.addJump(Opcodes.IFNULL, mid);
        guard(m, skip, true);
        m.addLabel(mid);
        accesses(m);
        m.addLabel(skip);
        m.addInstruction(Opcodes.RETURN);
        assertProven(m, false);
    }

    @Test
    void aJumpBackFromPastAWriteEndsTheProof() {
        BytecodeMethod m = method();
        Label skip = new Label();
        Label mid = new Label();
        guard(m, skip, true);
        m.addLabel(mid);
        accesses(m);
        m.addInstruction(Opcodes.ICONST_5);
        m.addVariableOperation(Opcodes.ISTORE, 0);
        m.addJump(Opcodes.GOTO, mid);
        m.addLabel(skip);
        m.addInstruction(Opcodes.RETURN);
        assertProven(m, false);
    }

    @Test
    void aJumpWithinTheRegionKeepsTheProof() {
        // A value expression with a branch in it (`c ? x : y`) jumps inside the
        // region. The load after it is still proven: the jump starts and ends
        // inside the region. The store is not, only because the walk from a store
        // back to its array and index stops at a branch (bceStoreValueBase); a
        // producer that wants the store proven evaluates such a value first.
        BytecodeMethod m = method();
        Label skip = new Label();
        Label other = new Label();
        Label join = new Label();
        guard(m, skip, true);
        m.addVariableOperation(Opcodes.ALOAD, 1);
        m.addVariableOperation(Opcodes.ILOAD, 0);
        m.addVariableOperation(Opcodes.ALOAD, 2);
        m.addJump(Opcodes.IFNULL, other);
        m.addVariableOperation(Opcodes.ALOAD, 2);
        m.addJump(Opcodes.GOTO, join);
        m.addLabel(other);
        m.addVariableOperation(Opcodes.ALOAD, 1);
        m.addLabel(join);
        m.addInstruction(Opcodes.AASTORE);
        m.addVariableOperation(Opcodes.ALOAD, 1);
        m.addVariableOperation(Opcodes.ILOAD, 0);
        m.addInstruction(Opcodes.AALOAD);
        m.addInstruction(Opcodes.POP);
        m.addLabel(skip);
        m.addInstruction(Opcodes.RETURN);
        m.analyzeBoundsChecks();
        assertFalse(find(m, Opcodes.AASTORE).isBoundsSafe(), "the store's value is not walked across a branch");
        assertTrue(find(m, Opcodes.AALOAD).isBoundsSafe(), "the load after the branch is in range");
    }
}
