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
package com.codename1.tools.translator.bytecodes;

import com.codename1.tools.translator.ByteCodeClass;
import com.codename1.tools.translator.ByteCodeField;
import com.codename1.tools.translator.Parser;

import java.util.List;

/// A second evaluation of an expression that is already on the operand stack, standing in
/// for the `DUP2` of a compound array assignment.
///
/// javac compiles `a[i] += v` and `a[i]++` to `<a>; <i>; DUP2; xALOAD; <v>; op; xASTORE`.
/// `DUP2` copies operand-stack slots, so nothing downstream could fold it, and the whole
/// statement fell back to the in-memory operand stack -- every slot spilled, in the inner
/// loop of any counting sort, histogram or prefix sum. When both duplicated values are PURE
/// (see {@link #isPure}), evaluating them twice yields the same two values, so the `DUP2`
/// becomes a replay of each and the existing load and store folds turn the statement into
/// `a[i] = a[i] + v` in C, where the compiler merges the repeated address arithmetic.
///
/// The replay sits immediately after the originals (the instructions are adjacent, so no
/// branch target separates them) and before the right-hand side runs.
///
/// A field read is the hard case, because the C then names the getter twice and each is a
/// read of memory. A mutable field can change between them: another thread storing a new
/// array would have the statement load from one array and store into the other, `b[i] =
/// a[i] + v`, which no execution of the Java statement can do (it reads the field once).
/// Being final is not enough either. A final field changes once, from its default to its
/// value, and a thread that reaches the object before its constructor finishes can see
/// both -- `cnt[idx]++` loading `cnt[0]` and storing `cnt[5]`, or loading from the array
/// and then storing into null after the right-hand side has run. So a field read is
/// replayed only where the C reads it ONCE however often it is named: a final field of
/// `this` that [com.codename1.tools.translator.ThisFieldHoist] caches in a local at the top
/// of the method, which rewrites both occurrences to that local. The caller decides that
/// and makes the hoist happen (see `BytecodeMethod`); every other field read keeps the
/// `DUP2` and its single read.
public class ReplayExpression extends Instruction implements AssignableExpression {
    private final Instruction original;

    public ReplayExpression(Instruction original) {
        super(-2);
        this.original = original;
    }

    @Override
    public boolean assignTo(String varName, StringBuilder sb) {
        return ((AssignableExpression) original).assignTo(varName, sb);
    }

    @Override
    public void appendInstruction(StringBuilder b) {
        original.appendInstruction(b);
    }

    /// The form the method emitter calls, and the one that matters: when the load or the
    /// store does NOT fold (a right-hand side that is a statement, such as an unboxing
    /// call), the replay is printed as an operand-stack push. `BasicInstruction` -- every
    /// `ICONST_n` index -- implements only this overload, and the inherited one-argument
    /// form is empty, so forwarding just that one dropped the index push: `acc[0] +=
    /// i.intValue()` pushed array, 0, array and then loaded from the int 0 as if it were the
    /// array (a SIGSEGV at address 0x4, found by the gauntlet's FeMin).
    @Override
    public void appendInstruction(StringBuilder b, List<Instruction> l) {
        original.appendInstruction(b, l);
    }

    @Override
    public void addDependencies(List<String> dependencyList) {
        original.addDependencies(dependencyList);
    }

    /// True when evaluating `e` a second time, immediately after the first, is
    /// indistinguishable from duplicating its value: the C text names only locals,
    /// arguments, `this`, integer constants, arithmetic and reads of `this`'s fields that
    /// are fixed once their object is constructed. Any other call -- which could allocate,
    /// throw or have a side effect -- fails it, and so does a read of a mutable field,
    /// volatile or not, which another thread may change between the two.
    ///
    /// Each field read it accepts is added to `thisFieldReads` as its `<cls>_<field>`
    /// member, and is only sound if the caller then makes the C read that field once (see
    /// the class comment). With `thisFieldReads` null no field read is accepted.
    public static boolean isPure(Instruction e, List<String> thisFieldReads) {
        if (!(e instanceof AssignableExpression)) {
            return false;
        }
        StringBuilder sb = new StringBuilder();
        if (!((AssignableExpression) e).assignTo(null, sb)) {
            return false;
        }
        // The expressions annotate themselves with C comments (`1 /* ICONST_1 */`); drop them.
        // By hand: the translator must translate itself, and java.util.regex is a stub there.
        String s = stripComments(sb.toString()).trim();
        if (s.length() == 0 || s.length() > 400) {
            return false;
        }
        int n = s.length();
        int i = 0;
        while (i < n) {
            char c = s.charAt(i);
            if (Character.isJavaIdentifierStart(c)) {
                int j = i + 1;
                while (j < n && Character.isJavaIdentifierPart(s.charAt(j))) {
                    j++;
                }
                String id = s.substring(i, j);
                int k = j;
                while (k < n && s.charAt(k) == ' ') {
                    k++;
                }
                boolean call = k < n && s.charAt(k) == '(';
                if (call) {
                    // Only `get_field_<member>(__cn1ThisObject)`, spelled exactly as the hoist
                    // rewrites it; any other receiver is a read the hoist cannot cache.
                    if (thisFieldReads == null || !id.startsWith("get_field_") || mayChange(id)
                            || !s.startsWith(THIS_RECEIVER, k)) {
                        return false;
                    }
                    thisFieldReads.add(id.substring("get_field_".length()));
                } else if (!isLocalName(id)) {
                    return false;
                }
                i = j;
            } else if (Character.isDigit(c)) {
                int j = i + 1;
                // cn1-rule: NameWithoutUnderscore - this is a number in C, which has no underscore in it
                while (j < n && (Character.isLetterOrDigit(s.charAt(j)))) {
                    j++;
                }
                i = j;
            } else if ("+-*()<>&|^ ".indexOf(c) >= 0) {
                i++;
            } else {
                // '/', '%' (they can trap on zero), '=', '[', ',', '?', '.', quotes...
                return false;
            }
        }
        return true;
    }

    private static final String THIS_RECEIVER = "(__cn1ThisObject)";

    private static boolean isLocalName(String id) {
        if ("__cn1ThisObject".equals(id)) {
            return true;
        }
        if (id.startsWith("__cn1Arg")) {
            return true;
        }
        // [ilfd]locals_<digits>_
        if (id.length() < 9 || "ilfd".indexOf(id.charAt(0)) < 0 || !id.startsWith("locals_", 1)
                || id.charAt(id.length() - 1) != '_') {
            return false;
        }
        for (int i = 8; i < id.length() - 1; i++) {
            if (id.charAt(i) < '0' || id.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }

    private static String stripComments(String s) {
        StringBuilder out = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            if (s.startsWith("/*", i)) {
                int end = s.indexOf("*/", i + 2);
                if (end < 0) {
                    // Unterminated: leave the '/' in place, which fails the scan.
                    out.append(s.substring(i));
                    break;
                }
                out.append(' ');
                i = end + 2;
            } else {
                out.append(s.charAt(i));
                i++;
            }
        }
        return out.toString();
    }

    /// `get_field_<cls>_<f>`: finds the class by trying each split point and walks its
    /// superclasses for the field. Unknown answers "may change", i.e. not replayable.
    private static boolean mayChange(String id) {
        String rest = id.substring("get_field_".length());
        for (int p = rest.indexOf('_'); p > 0; p = rest.indexOf('_', p + 1)) {
            ByteCodeClass cls = Parser.getClassObject(rest.substring(0, p));
            if (cls == null) {
                continue;
            }
            String f = rest.substring(p + 1);
            for (ByteCodeClass c = cls; c != null; c = c.getBaseClassObject()) {
                for (ByteCodeField bf : c.getFields()) {
                    if (!bf.isStaticField() && bf.getFieldName().equals(f)) {
                        return !bf.isFixedAfterConstruction();
                    }
                }
            }
        }
        return true;
    }
}
