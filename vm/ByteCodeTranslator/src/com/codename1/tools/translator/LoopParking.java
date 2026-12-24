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

import com.codename1.tools.translator.bytecodes.ArrayLoadExpression;
import com.codename1.tools.translator.bytecodes.BasicInstruction;
import com.codename1.tools.translator.bytecodes.CustomInvoke;
import com.codename1.tools.translator.bytecodes.Field;
import com.codename1.tools.translator.bytecodes.IInc;
import com.codename1.tools.translator.bytecodes.Instruction;
import com.codename1.tools.translator.bytecodes.Invoke;
import com.codename1.tools.translator.bytecodes.Jump;
import com.codename1.tools.translator.bytecodes.LabelInstruction;
import com.codename1.tools.translator.bytecodes.LineNumber;
import com.codename1.tools.translator.bytecodes.SwitchInstruction;
import com.codename1.tools.translator.bytecodes.TryCatch;
import com.codename1.tools.translator.bytecodes.VarOp;
import com.codename1.tools.translator.classfile.Label;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.codename1.tools.translator.classfile.Opcodes;

/**
 * Finds loops that may run with the thread parked for the collector (CN1_LOOP_PARK in
 * cn1_globals.h) and emits the park/resume bracket around them.
 *
 * ParparVM polls no safepoint on a loop back-edge, so a loop that allocates nothing
 * holds every collection until it returns. A loop that cannot change what the
 * collector sees needs no safepoint at all: it is parked once on entry and resumed on
 * every exit, which costs nothing per iteration. The rules are conservative -- an
 * instruction this class does not recognise disqualifies the loop:
 * <ul>
 * <li>only frameless methods: their frame lives on the C stack, which the collector
 *     signal-stops and scans at one instant; a framed method's loop writes the
 *     threadObjectStack the collector reads precisely while the loop runs;</li>
 * <li>no allocation, no invoke, no monitor, no athrow, no switch, no checkcast or
 *     instanceof, no string or class constant;</li>
 * <li>no static field access (it may run a class initializer);</li>
 * <li>no reference store (putfield of a reference, aastore, astore) and no reference
 *     loaded from the heap (getfield of a reference, aaload): the collector may have
 *     scanned this thread's stack already, so a reference first seen after that
 *     would be one it never marks;</li>
 * <li>a single entry -- fall-through into the loop's first instruction, or the one
 *     goto immediately before it -- and no exception handler or partial try range
 *     inside it.</li>
 * </ul>
 * Only the outermost qualifying loop of a nest is bracketed. Exits are a resume
 * before every return, a trampoline (resume, then goto) for every branch leaving the
 * loop, and a resume on fall-through past its end; an implicit exception resumes in
 * the runtime's throw helpers.
 *
 * {@code -Dparparvm.parkLoops=false} (or {@code PARPARVM_PARKLOOPS=false}) turns it
 * off; it exists for the A/B measurement, not as a runtime switch.
 */
final class LoopParking {
    static boolean enabled() {
        return !"false".equalsIgnoreCase(Util.getProperty("parparvm.parkLoops", "true"));
    }

    private static boolean debug() {
        return "true".equalsIgnoreCase(Util.getProperty("parparvm.parkLoops.debug", "false"));
    }

    /** One bracketed loop: instructions [entry, end], the park emitted before entry. */
    static final class Region {
        final int entry;
        final int end;
        final int id;
        final boolean fallsThrough;
        // Insertion order, which is the ascending instruction scan: the trampolines are
        // emitted by walking this map, and a HashMap walks in table order, which the JDK's
        // chained map and JavaAPI's open-addressed one do not share -- the self-hosted
        // translator would then emit a multi-exit loop's trampolines in another order and
        // fail verify-selfhost's byte-identical comparison.
        final Map<String, String> exits = new LinkedHashMap<String, String>();
        // CN1_LOOP_KEEP(ref); for every reference local the loop reads, emitted at
        // every exit. Filled when the region's entry is emitted.
        String keep = "";
        // Backward jumps inside the region whose cycle reaches no exit, return or
        // fall-through, so none of the keeps above: the keep goes on them too
        // (cycleKeeps). Filled with keep.
        java.util.Set<Integer> cycleKeeps = java.util.Collections.emptySet();
        // The C names of the reference locals the region reads, found at the
        // INSTRUCTION level by refCheck (every ALOAD, nested or not). keepAlive keeps
        // these whatever the rendered C looks like.
        final java.util.Set<String> refLocals = new java.util.TreeSet<String>();

        Region(int entry, int end, int id, boolean fallsThrough) {
            this.entry = entry;
            this.end = end;
            this.id = id;
            this.fallsThrough = fallsThrough;
        }

        String trampoline(String labelName) {
            return "cn1lp_" + id + "_" + labelName;
        }
    }

    private LoopParking() {
    }

    /** The regions to bracket, or an empty list. */
    static List<Region> find(BytecodeMethod method, List<Instruction> ins) {
        List<Region> out = new ArrayList<Region>();
        if (!enabled() || !method.isFrameless()) {
            return out;
        }
        Map<Label, Integer> labelAt = new HashMap<Label, Integer>();
        for (int i = 0; i < ins.size(); i++) {
            if (ins.get(i) instanceof LabelInstruction) {
                labelAt.put(((LabelInstruction) ins.get(i)).getLabel(), i);
            }
        }
        // Candidate loops: a jump back to an earlier label. Largest first, so the
        // outermost qualifying loop of a nest wins and the ones inside it are skipped.
        List<int[]> candidates = new ArrayList<int[]>();
        for (int j = 0; j < ins.size(); j++) {
            Label t = jumpTarget(ins.get(j));
            if (t != null && labelAt.containsKey(t) && labelAt.get(t) < j) {
                candidates.add(new int[]{labelAt.get(t), j});
            }
        }
        for (int a = 1; a < candidates.size(); a++) {
            for (int k = a; k > 0; k--) {
                int[] p = candidates.get(k - 1);
                int[] q = candidates.get(k);
                if (q[1] - q[0] > p[1] - p[0]) {
                    candidates.set(k - 1, q);
                    candidates.set(k, p);
                }
            }
        }
        int id = 0;
        for (int[] c : candidates) {
            int start = c[0];
            int end = c[1];
            boolean overlaps = false;
            for (Region r : out) {
                if (!(end < r.entry || start > r.end)) {
                    overlaps = true;
                }
            }
            if (overlaps) {
                continue;
            }
            Region r = qualify(method, ins, labelAt, start, end, id);
            if (r != null) {
                out.add(r);
                id++;
            }
        }
        return out;
    }

    private static Region qualify(BytecodeMethod method, List<Instruction> ins, Map<Label, Integer> labelAt,
                                  int start, int end, int id) {
        String why = null;
        for (int i = start; i <= end && why == null; i++) {
            why = disqualifier(ins.get(i));
        }
        // Entry: the park goes before `entry`; nothing may enter the loop around it.
        int entry = start;
        int before = start - 1;
        while (before >= 0 && (ins.get(before) instanceof LineNumber)) {
            before--;
        }
        if (before >= 0 && ins.get(before) instanceof Jump && ins.get(before).getOpcode() == Opcodes.GOTO) {
            Integer t = labelAt.get(((Jump) ins.get(before)).getLabel());
            if (t != null && t > start && t <= end) {
                entry = before;
            }
        }
        for (int i = 0; i < ins.size() && why == null; i++) {
            if (i >= entry && i <= end) {
                continue;
            }
            Instruction x = ins.get(i);
            if (x instanceof SwitchInstruction) {
                SwitchInstruction s = (SwitchInstruction) x;
                if (inside(labelAt, s.getDefaultLabel(), entry, end)) {
                    why = "switch enters";
                }
                for (Label l : s.getLabels()) {
                    if (inside(labelAt, l, entry, end)) {
                        why = "switch enters";
                    }
                }
            } else if (x instanceof TryCatch) {
                TryCatch tc = (TryCatch) x;
                Integer s = labelAt.get(tc.getStart());
                Integer e = labelAt.get(tc.getEnd());
                Integer h = labelAt.get(tc.getHandler());
                if (s == null || e == null || h == null) {
                    why = "try range unresolved";
                } else if (h >= entry && h <= end) {
                    why = "handler inside";
                } else if (!(e <= entry || s >= end || (s <= entry && e >= end))) {
                    why = "partial try range";
                }
            } else {
                Label t = jumpTarget(x);
                if (t != null && inside(labelAt, t, entry, end)) {
                    why = "second entry";
                }
            }
        }
        java.util.Set<String> refLocals = new java.util.TreeSet<String>();
        if (why == null) {
            why = refCheck(method, ins, labelAt, entry, end, refLocals);
        }
        if (why == null) {
            boolean fallsThrough = !(ins.get(end) instanceof Jump && ins.get(end).getOpcode() == Opcodes.GOTO);
            Region r = new Region(entry, end, id, fallsThrough);
            r.refLocals.addAll(refLocals);
            for (int i = entry; i <= end; i++) {
                Label t = jumpTarget(ins.get(i));
                if (t != null && !inside(labelAt, t, entry, end)) {
                    r.exits.put(LabelInstruction.labelName(t), null);
                }
            }
            if (debug()) {
                System.out.println("[parkLoops] PARK " + method.getClsName() + "." + method.getMethodName()
                        + " [" + entry + "," + end + "] exits=" + r.exits.keySet() + " ft=" + fallsThrough);
            }
            return r;
        }
        if (debug()) {
            System.out.println("[parkLoops] skip " + method.getClsName() + "." + method.getMethodName()
                    + " [" + start + "," + end + "]: " + why);
        }
        return null;
    }

    private static boolean inside(Map<Label, Integer> labelAt, Label l, int from, int to) {
        Integer i = labelAt.get(l);
        return i != null && i >= from && i <= to;
    }

    static Label jumpTarget(Instruction x) {
        if (x instanceof Jump) {
            return ((Jump) x).getLabel();
        }
        if (x instanceof com.codename1.tools.translator.bytecodes.CustomJump) {
            return ((com.codename1.tools.translator.bytecodes.CustomJump) x).getLabel();
        }
        return null;
    }

    /** Null when the instruction may run parked, else why not. */
    static String disqualifier(Instruction x) {
        if (x instanceof LabelInstruction || x instanceof LineNumber || x instanceof IInc) {
            return null;
        }
        if (x instanceof TryCatch) {
            return "try range inside";
        }
        if (x instanceof Jump) {
            return x.getOpcode() == Opcodes.JSR ? "jsr" : null;
        }
        if (x instanceof VarOp) {
            switch (x.getOpcode()) {
                case Opcodes.ILOAD: case Opcodes.LLOAD: case Opcodes.FLOAD: case Opcodes.DLOAD:
                case Opcodes.ALOAD:
                case Opcodes.ISTORE: case Opcodes.LSTORE: case Opcodes.FSTORE: case Opcodes.DSTORE:
                    return null;
                default:
                    return "varop " + x.getOpcode();
            }
        }
        if (x instanceof Field) {
            Field f = (Field) x;
            if (f.getOpcode() != Opcodes.GETFIELD && f.getOpcode() != Opcodes.PUTFIELD) {
                return "static field";
            }
            if (f.isObject()) {
                return "reference field";
            }
            // Field.tryReduce fuses the receiver (and a PUTFIELD's value) into the
            // access, so `o.next.x` is ONE primitive GETFIELD whose target is the
            // reference GETFIELD `o.next`, and a fused value can be an invoke. Those
            // operands run inside the loop exactly as unfused ones would, so they
            // answer to the same rules. (refCheck's stack effect ignores fusion and
            // refuses such a loop too, but only by accident; this is the reason.)
            String w = f.getTargetOp() == null ? null : disqualifier(f.getTargetOp());
            if (w == null && f.getValueOp() != null) {
                w = disqualifier(f.getValueOp());
            }
            return w == null ? null : "fused operand: " + w;
        }
        if (x instanceof ArrayLoadExpression) {
            ArrayLoadExpression a = (ArrayLoadExpression) x;
            if (a.isObject()) {
                return "reference array load";
            }
            String w = disqualifier(a.getTargetArrayInstruction());
            if (w == null) {
                w = disqualifier(a.getIndexInstruction());
            }
            return w == null ? disqualifier(a.getLoadInstruction()) : w;
        }
        if (x instanceof com.codename1.tools.translator.bytecodes.CustomJump) {
            return safeCode(((com.codename1.tools.translator.bytecodes.CustomJump) x).getCustomCompareCode());
        }
        if (x instanceof com.codename1.tools.translator.bytecodes.CustomIntruction) {
            com.codename1.tools.translator.bytecodes.CustomIntruction c =
                    (com.codename1.tools.translator.bytecodes.CustomIntruction) x;
            String w = safeCode(c.getCode());
            return w == null ? safeCode(c.getComplexCode()) : w;
        }
        if (x != null && x.getClass() == BasicInstruction.class) {
            return basicOpcode(x.getOpcode()) ? null : "opcode " + x.getOpcode();
        }
        return "unrecognised " + (x == null ? "null" : x.getClass().getSimpleName());
    }

    // Generated C that only reads locals, constants and primitive array/field data.
    // A call is an identifier followed by "("; only these are allowed. (No
    // java.util.regex: the translator must stay translatable against vm/JavaAPI.)
    private static final java.util.Set<String> SAFE_CALLS = new java.util.HashSet<String>(java.util.Arrays.asList(
            "JAVA_INT", "JAVA_LONG", "JAVA_BYTE", "JAVA_SHORT", "JAVA_CHAR", "JAVA_FLOAT", "JAVA_DOUBLE",
            "JAVA_BOOLEAN", "JAVA_ARRAY", "JAVA_ARRAY_BYTE", "JAVA_ARRAY_INT", "JAVA_ARRAY_LONG",
            "JAVA_ARRAY_CHAR", "JAVA_ARRAY_SHORT", "JAVA_ARRAY_FLOAT", "JAVA_ARRAY_DOUBLE",
            "JAVA_ARRAY_BOOLEAN", "CN1_ARRAY_ELEMENT_BYTE", "CN1_ARRAY_ELEMENT_INT",
            "CN1_ARRAY_ELEMENT_LONG", "CN1_ARRAY_ELEMENT_CHAR", "CN1_ARRAY_ELEMENT_SHORT",
            "CN1_ARRAY_ELEMENT_FLOAT", "CN1_ARRAY_ELEMENT_DOUBLE",
            "CHECK_ARRAY_ACCESS", "CN1_ARRAY_LENGTH", "cn1IntDiv", "cn1IntRem",
            "cn1LongDiv", "cn1LongRem", "BC_IDIV", "BC_IREM", "BC_LDIV", "BC_LREM", "sizeof",
            "if", "while", "for", "return",
            "BC_ISHL_EXPR", "BC_ISHR_EXPR", "BC_IUSHL_EXPR", "BC_IUSHR_EXPR",
            "BC_LSHL_EXPR", "BC_LSHR_EXPR", "BC_LUSHL_EXPR", "BC_LUSHR_EXPR",
            "CN1_ARRAY_ELEMENT_BYTE_NOCHK", "CN1_ARRAY_ELEMENT_CHAR_NOCHK", "CN1_ARRAY_ELEMENT_DOUBLE_NOCHK",
            "CN1_ARRAY_ELEMENT_FLOAT_NOCHK", "CN1_ARRAY_ELEMENT_INT_NOCHK", "CN1_ARRAY_ELEMENT_LONG_NOCHK",
            "CN1_ARRAY_ELEMENT_SHORT_NOCHK", "CN1_ARRAY_ELEMENT_RUN",
            "CN1_ARRAY_DATA", "cn1SaturateToInt", "cn1SaturateToLong"));

    // Identifier fragments that disqualify wherever they appear, call or not: a class
    // object (instanceof/checkcast compare against &class__X), a static initializer, a
    // string constant, a monitor. A call to any of them is already refused by the
    // allow-list; these also catch a bare reference that is not followed by "(".
    private static final String[] FORBIDDEN_WORDS = {
        "class__", "__STATIC_INITIALIZER", "STRING_FROM_CONSTANT_POOL", "monitor", "Monitor",
        "get_static_", "set_static_", "STATIC_FIELD_", "threadStateData->"
    };

    static String safeCode(String code) {
        if (code == null) {
            return null;
        }
        for (String w : FORBIDDEN_WORDS) {
            if (code.indexOf(w) >= 0) {
                return "word " + w;
            }
        }
        int n = code.length();
        for (int i = 0; i < n; i++) {
            if (code.charAt(i) != '(') {
                continue;
            }
            int e = i;
            while (e > 0 && code.charAt(e - 1) == ' ') {
                e--;
            }
            int b = e;
            while (b > 0 && isIdent(code.charAt(b - 1))) {
                b--;
            }
            if (b < e && !Character.isDigit(code.charAt(b)) && !safeCall(code.substring(b, e))) {
                return "call " + code.substring(b, e);
            }
        }
        return null;
    }

    // An explicit allow-list, never a prefix: a macro added to cn1_globals.h later is
    // refused until someone reads it and lists it here. LoopParkingTest fails when a
    // listed name is not a macro or function of cn1_globals.h, or is one that
    // allocates, calls into Java, touches a monitor or reads a class object.
    static boolean safeCall(String name) {
        return SAFE_CALLS.contains(name);
    }

    static java.util.Set<String> safeCalls() {
        return java.util.Collections.unmodifiableSet(SAFE_CALLS);
    }

    private static boolean isIdent(char c) {
        return c == '_' || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }

    private static boolean basicOpcode(int op) {
        switch (op) {
            case Opcodes.NOP: case Opcodes.ACONST_NULL:
            case Opcodes.ICONST_M1: case Opcodes.ICONST_0: case Opcodes.ICONST_1: case Opcodes.ICONST_2:
            case Opcodes.ICONST_3: case Opcodes.ICONST_4: case Opcodes.ICONST_5:
            case Opcodes.LCONST_0: case Opcodes.LCONST_1: case Opcodes.FCONST_0: case Opcodes.FCONST_1:
            case Opcodes.FCONST_2: case Opcodes.DCONST_0: case Opcodes.DCONST_1:
            case Opcodes.BIPUSH: case Opcodes.SIPUSH:
            case Opcodes.IALOAD: case Opcodes.LALOAD: case Opcodes.FALOAD: case Opcodes.DALOAD:
            case Opcodes.BALOAD: case Opcodes.CALOAD: case Opcodes.SALOAD:
            case Opcodes.IASTORE: case Opcodes.LASTORE: case Opcodes.FASTORE: case Opcodes.DASTORE:
            case Opcodes.BASTORE: case Opcodes.CASTORE: case Opcodes.SASTORE:
            case Opcodes.POP: case Opcodes.POP2: case Opcodes.DUP: case Opcodes.DUP_X1: case Opcodes.DUP_X2:
            case Opcodes.DUP2: case Opcodes.DUP2_X1: case Opcodes.DUP2_X2: case Opcodes.SWAP:
            case Opcodes.IADD: case Opcodes.LADD: case Opcodes.FADD: case Opcodes.DADD:
            case Opcodes.ISUB: case Opcodes.LSUB: case Opcodes.FSUB: case Opcodes.DSUB:
            case Opcodes.IMUL: case Opcodes.LMUL: case Opcodes.FMUL: case Opcodes.DMUL:
            case Opcodes.IDIV: case Opcodes.LDIV: case Opcodes.FDIV: case Opcodes.DDIV:
            case Opcodes.IREM: case Opcodes.LREM: case Opcodes.FREM: case Opcodes.DREM:
            case Opcodes.INEG: case Opcodes.LNEG: case Opcodes.FNEG: case Opcodes.DNEG:
            case Opcodes.ISHL: case Opcodes.LSHL: case Opcodes.ISHR: case Opcodes.LSHR:
            case Opcodes.IUSHR: case Opcodes.LUSHR: case Opcodes.IAND: case Opcodes.LAND:
            case Opcodes.IOR: case Opcodes.LOR: case Opcodes.IXOR: case Opcodes.LXOR:
            case Opcodes.I2L: case Opcodes.I2F: case Opcodes.I2D: case Opcodes.L2I: case Opcodes.L2F:
            case Opcodes.L2D: case Opcodes.F2I: case Opcodes.F2L: case Opcodes.F2D: case Opcodes.D2I:
            case Opcodes.D2L: case Opcodes.D2F: case Opcodes.I2B: case Opcodes.I2C: case Opcodes.I2S:
            case Opcodes.LCMP: case Opcodes.FCMPL: case Opcodes.FCMPG: case Opcodes.DCMPL: case Opcodes.DCMPG:
            case Opcodes.ARRAYLENGTH:
            case Opcodes.IRETURN: case Opcodes.LRETURN: case Opcodes.FRETURN: case Opcodes.DRETURN:
            case Opcodes.ARETURN: case Opcodes.RETURN:
                return true;
            default:
                return false;
        }
    }

    static boolean isReturn(Instruction x) {
        int op = x.getOpcode();
        return op >= Opcodes.IRETURN && op <= Opcodes.RETURN;
    }

    /** Points every exit label the emitted jump names at the region's trampoline. */
    static String redirect(Region r, String emitted) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        int n = emitted.length();
        while (i < n) {
            int k = emitted.indexOf("label_", i);
            if (k < 0 || (k > 0 && isIdent(emitted.charAt(k - 1)))) {
                if (k < 0) {
                    sb.append(emitted, i, n);
                    break;
                }
                sb.append(emitted, i, k + 6);
                i = k + 6;
                continue;
            }
            int e = k + 6;
            while (e < n && isIdent(emitted.charAt(e))) {
                e++;
            }
            String name = emitted.substring(k + 6, e);
            sb.append(emitted, i, k);
            sb.append(r.exits.containsKey(name) ? r.trampoline(name) : "label_" + name);
            i = e;
        }
        return sb.toString();
    }

    static String resumeBeforeReturn(String text) {
        return resumeBeforeReturn(text, "");
    }

    static String resumeBeforeReturn(String text, String keep) {
        StringBuilder sb = new StringBuilder();
        int n = text.length();
        int i = 0;
        while (i < n) {
            char c = text.charAt(i);
            // Never rewrite inside a string or char literal or a comment: a `return`
            // there is not a statement (a rendered String constant or a /* ... */ note
            // carrying the word would otherwise get a resume spliced into it).
            int skip = -1;
            if (c == '"' || c == '\'') {
                skip = i + 1;
                while (skip < n && text.charAt(skip) != c) {
                    skip += text.charAt(skip) == '\\' ? 2 : 1;
                }
                skip = Math.min(n, skip + 1);
            } else if (c == '/' && i + 1 < n && text.charAt(i + 1) == '*') {
                int e = text.indexOf("*/", i + 2);
                skip = e < 0 ? n : e + 2;
            } else if (c == '/' && i + 1 < n && text.charAt(i + 1) == '/') {
                int e = text.indexOf('\n', i + 2);
                skip = e < 0 ? n : e;
            }
            if (skip >= 0) {
                sb.append(text, i, skip);
                i = skip;
                continue;
            }
            int e = i + 6;
            if (c == 'r' && text.startsWith("return", i) && (i == 0 || !isIdent(text.charAt(i - 1)))
                    && (e >= n || !isIdent(text.charAt(e)))) {
                if (keep.length() == 0) {
                    sb.append("for(CN1_LOOP_RESUME_EXPR(threadStateData);;) ");
                } else {
                    // A statement expression keeps it ONE statement under an unbraced if.
                    sb.append("for(({ ").append(keep).append("CN1_LOOP_RESUME_EXPR(threadStateData); });;) ");
                }
                sb.append("return");
                i = e;
                continue;
            }
            // Copy a whole identifier at once, so "xreturn" is never split.
            int k = i + 1;
            if (isIdent(c)) {
                while (k < n && isIdent(text.charAt(k))) {
                    k++;
                }
            }
            sb.append(text, i, k);
            i = k;
        }
        return sb.toString();
    }

    /**
     * Whether loops give the virtual thread running them a chance to end its turn. Asked
     * for by backend builds, where one host thread runs many connections and a handler
     * that computed for a second held all of them (issue 6524). Nothing else has virtual
     * threads, and nothing else pays for the test.
     */
    static boolean slicesTurns() {
        return "true".equalsIgnoreCase(Util.getProperty("cn1.virtualThreadSlices", "false"));
    }

    /**
     * The loop heads -- labels a later instruction jumps back to -- that test for the end
     * of the turn. A loop that only computes on its own, with no loop, call or allocation
     * in it, is left alone: the test would cost it vectorization, and it is the loop
     * around it, or its caller's, that runs long. A method that calls itself needs no loop
     * to run long, and tests where it starts.
     */
    static java.util.Set<Integer> sliceHeads(String owner, String name, String desc,
            List<Instruction> ins) {
        java.util.Set<Integer> heads = new java.util.HashSet<Integer>();
        for (Instruction x : ins) {
            if (calls(x, owner, desc + "." + name)) {
                heads.add(0);
                break;
            }
        }
        Map<Label, Integer> labelAt = new HashMap<Label, Integer>();
        for (int i = 0; i < ins.size(); i++) {
            if (ins.get(i) instanceof LabelInstruction) {
                labelAt.put(((LabelInstruction) ins.get(i)).getLabel(), i);
            }
        }
        List<int[]> loops = new ArrayList<int[]>();
        for (int j = 0; j < ins.size(); j++) {
            Label t = jumpTarget(ins.get(j));
            if (t != null && labelAt.containsKey(t) && labelAt.get(t) < j) {
                loops.add(new int[]{labelAt.get(t), j});
            }
        }
        for (int[] loop : loops) {
            boolean leaf = true;
            for (int i = loop[0]; leaf && i <= loop[1]; i++) {
                leaf = disqualifier(ins.get(i)) == null;
            }
            for (int[] other : loops) {
                // A second jump back to the same head is a continue, not a loop inside.
                leaf &= other[0] <= loop[0] || other[1] > loop[1];
            }
            if (!leaf) {
                heads.add(loop[0]);
            }
        }
        return heads;
    }

    private static boolean calls(Instruction x, String owner, String method) {
        String to = x instanceof Invoke ? ((Invoke) x).getOwner()
                : x instanceof CustomInvoke ? ((CustomInvoke) x).getOwner() : null;
        return to != null && method.equals(x.getMethodUsed()) && owner.equals(Util.mangle(to));
    }

    /** Emits instruction i of the method, with the park bracket around regions. */
    static void emit(List<Region> regions, List<Instruction> ins, int i, StringBuilder b) {
        Region r = null;
        for (Region x : regions) {
            if (i >= x.entry && i <= x.end) {
                r = x;
            }
        }
        Instruction x = ins.get(i);
        if (r == null) {
            x.appendInstruction(b, ins);
            return;
        }
        if (i == r.entry) {
            r.keep = keepAlive(r, ins);
            r.cycleKeeps = cycleKeeps(r, ins);
            b.append("    CN1_LOOP_PARK(threadStateData); /* parked loop ").append(r.id).append(" */\n");
        }
        // Render, then point exit branches at the trampolines and resume before every
        // return. A return is found in the TEXT, because the optimizer fuses some into
        // other instructions ("if(...) return ...;"); `for(resume;;) return v;` is one
        // statement, so it stays correct under an unbraced if.
        StringBuilder tmp = new StringBuilder();
        x.appendInstruction(tmp, ins);
        String text = tmp.toString();
        if (!r.exits.isEmpty() && jumpTarget(x) != null) {
            text = redirect(r, text);
        }
        if (r.keep.length() > 0 && (r.cycleKeeps.contains(i)
                || (i == r.end && r.exits.isEmpty() && !r.fallsThrough))) {
            // No exit and no fall-through: the loop leaves only by a throw (an index or a
            // null check inside it), so there is no exit for keepAlive's uses. Use the
            // locals on the back-edge instead, which every iteration passes. It still emits
            // no instruction; it only keeps each object pointer in a register. An inner
            // cycle of an exiting loop can be the same (cycleKeeps).
            b.append("    ").append(r.keep).append('\n');
        }
        b.append(resumeBeforeReturn(text, r.keep));
        if (i == r.end) {
            if (r.fallsThrough) {
                b.append("    ").append(r.keep).append("CN1_LOOP_RESUME(threadStateData);\n");
            }
            if (!r.exits.isEmpty()) {
                b.append("    goto cn1lp_").append(r.id).append("_done;\n");
                for (String l : r.exits.keySet()) {
                    b.append(r.trampoline(l)).append(": ").append(r.keep).append("CN1_LOOP_RESUME(threadStateData); goto label_")
                            .append(l).append(";\n");
                }
                b.append("cn1lp_").append(r.id).append("_done: ;\n");
            }
        }
    }

    /// The backward jumps inside a region, other than its own back-edge, from which no
    /// keep is reachable: `for (k...) { if (c) { for (;;) { s += a[i++]; } } ... }`
    /// leaves its inner cycle only by the index check's throw, so from inside that
    /// cycle no path reaches the outer loop's exits, and nothing there uses `a`: clang
    /// may then hold only a pointer into its data, as for a loop with no exit at all.
    ///
    /// Every cycle in a list of instructions contains a backward jump, so a keep on
    /// each such jump that reaches no keep covers every cycle that needs one. A loop
    /// whose inner cycles reach an exit -- every ordinary nest -- gets none, and its
    /// output is unchanged. A region holds no switch, no throw and no reference store
    /// (disqualifier), so its control flow is jumps, returns and fall-through, and its
    /// reference locals are never reassigned: reaching a use is being live. An edge
    /// this misses (a return fused into another instruction) only adds a keep.
    static java.util.Set<Integer> cycleKeeps(Region r, List<Instruction> ins) {
        Map<Label, Integer> at = new HashMap<Label, Integer>();
        for (int i = r.entry; i <= r.end; i++) {
            if (ins.get(i) instanceof LabelInstruction) {
                at.put(((LabelInstruction) ins.get(i)).getLabel(), i);
            }
        }
        int n = r.end - r.entry + 1;
        boolean[] reaches = new boolean[n];
        for (int i = r.entry; i <= r.end; i++) {
            Label t = jumpTarget(ins.get(i));
            reaches[i - r.entry] = (t != null && !at.containsKey(t)) || isReturn(ins.get(i))
                    || (i == r.end && (r.fallsThrough || r.exits.isEmpty()));
        }
        for (boolean changed = true; changed; ) {
            changed = false;
            for (int i = r.end; i >= r.entry; i--) {
                if (reaches[i - r.entry]) {
                    continue;
                }
                Instruction x = ins.get(i);
                Label t = jumpTarget(x);
                boolean goes = t != null && at.containsKey(t) && reaches[at.get(t) - r.entry];
                boolean falls = !(x instanceof Jump && x.getOpcode() == Opcodes.GOTO) && i < r.end;
                if (goes || (falls && reaches[i + 1 - r.entry])) {
                    reaches[i - r.entry] = true;
                    changed = true;
                }
            }
        }
        java.util.Set<Integer> out = new java.util.TreeSet<Integer>();
        for (int i = r.entry; i < r.end; i++) {
            Label t = jumpTarget(ins.get(i));
            if (t != null && at.containsKey(t) && at.get(t) <= i && !reaches[i - r.entry]) {
                out.add(i);
            }
        }
        return out;
    }

    /// The reference locals a region reads, as CN1_LOOP_KEEP statements for its exits.
    ///
    /// Why: while parked the collector finds the loop's arrays only by scanning the
    /// stopped thread's registers and stack conservatively. Interior pointers resolve
    /// to their array (cn1ConservativeResolve maps BiBOP slots and large-object
    /// extents, and an array's data is inline in its block), but clang's loop
    /// strength reduction may keep nothing but a pointer one past the data
    /// (`end + negative index`), or a vectorizer-biased one, and then drop the
    /// object pointer as dead. For a temporary -- `hash(fresh(n))` -- that pointer is
    /// the only root, and the array is swept mid-loop. Using every reference local
    /// at every exit makes the object pointer LIVE for the whole loop (each path out
    /// reads it), so it sits in a register or a spill slot the scan covers. It costs
    /// nothing per iteration; the asm emits no instruction. Rendering the region's
    /// instructions twice is safe: they are all side-effect-free expressions (that is
    /// what qualified them).
    static String keepAlive(Region r, List<Instruction> ins) {
        StringBuilder tmp = new StringBuilder();
        for (int i = r.entry; i <= r.end; i++) {
            ins.get(i).appendInstruction(tmp, ins);
        }
        String t = tmp.toString();
        java.util.Set<String> names = new java.util.TreeSet<String>();
        int k = 0;
        while ((k = t.indexOf("olocals_", k)) >= 0) {
            int e = k + 8;
            while (e < t.length() && Character.isDigit(t.charAt(e))) {
                e++;
            }
            boolean word = (k == 0 || !isIdent(t.charAt(k - 1))) && e > k + 8 && e < t.length()
                    && t.charAt(e) == '_' && (e + 1 >= t.length() || !isIdent(t.charAt(e + 1)));
            if (word) {
                names.add(t.substring(k, e + 1));
            }
            k = e;
        }
        // A frameless method keeps its reference arguments in locals[N].data.o, a stack
        // array the optimizer is free to promote to registers -- so it needs the same.
        k = 0;
        while ((k = t.indexOf("locals[", k)) >= 0) {
            int e = k + 7;
            while (e < t.length() && Character.isDigit(t.charAt(e))) {
                e++;
            }
            if ((k == 0 || !isIdent(t.charAt(k - 1))) && e > k + 7 && t.startsWith("].data.o", e)
                    && (e + 8 >= t.length() || !isIdent(t.charAt(e + 8)))) {
                names.add(t.substring(k, e + 8));
            }
            k = e;
        }
        if (t.indexOf("__cn1ThisObject") >= 0) {
            names.add("__cn1ThisObject");
        }
        names.addAll(r.refLocals);
        StringBuilder sb = new StringBuilder();
        for (String n : names) {
            sb.append("CN1_LOOP_KEEP(").append(n).append("); ");
        }
        return sb.toString();
    }

    /// Fail-closed proof that every reference the region reads is a local keepAlive
    /// keeps. Null when proven (and `out` holds those locals' C names), else why not.
    ///
    /// The only reference producers a qualifying region contains are ALOADs (a
    /// reference field or array load, a call, an Ldc and ASTORE all disqualify), and no
    /// local is reassigned inside it. So a reference the region reads is a kept local
    /// unless it was already on the OPERAND STACK when the loop was entered -- a
    /// temporary the C may hold only as a derived pointer, which the conservative scan
    /// cannot resolve once clang drops the object pointer. That is what this proves
    /// absent: it walks the region in operand-stack WORDS from an empty stack, and an
    /// instruction that consumes a word nobody in the region pushed refuses the loop.
    /// Anything whose stack effect it cannot state (optimizer-fused code that touches
    /// the stack, an opcode not listed) refuses too, rather than being assumed safe.
    static String refCheck(BytecodeMethod method, List<Instruction> ins, Map<Label, Integer> labelAt,
                           int entry, int end, java.util.Set<String> out) {
        Map<Label, Integer> depthAt = new HashMap<Label, Integer>();
        int depth = 0;
        boolean live = true;
        for (int i = entry; i <= end; i++) {
            Instruction x = ins.get(i);
            if (x instanceof LabelInstruction) {
                Label l = ((LabelInstruction) x).getLabel();
                Integer d = depthAt.get(l);
                if (!live) {
                    depth = d == null ? 0 : d;
                    live = true;
                } else if (d != null && d != depth) {
                    return "stack depth mismatch";
                }
                // Recorded, so a back-edge reaching this label later is held to the depth
                // walked here. A label reached only after a GOTO is taken at depth 0, and
                // without this a back-edge arriving at another depth went unchecked.
                depthAt.put(l, depth);
                continue;
            }
            if (!live) {
                continue;
            }
            int[] eff = stackEffect(x, out);
            if (eff == null) {
                return "stack effect unknown";
            }
            if (depth < eff[0]) {
                return "reads a stack value from before the loop";
            }
            depth += eff[1];
            Label t = jumpTarget(x);
            if (t != null && inside(labelAt, t, entry, end)) {
                Integer d = depthAt.get(t);
                if (d != null && d != depth) {
                    return "stack depth mismatch";
                }
                depthAt.put(t, depth);
            }
            if ((x instanceof Jump && x.getOpcode() == Opcodes.GOTO) || isReturn(x)) {
                live = false;
            }
        }
        return null;
    }

    /// {words needed, net change} for one instruction, adding the reference locals it
    /// reads to `refs`; null when not known.
    private static int[] stackEffect(Instruction x, java.util.Set<String> refs) {
        if (x instanceof LineNumber || x instanceof IInc) {
            return new int[]{0, 0};
        }
        if (x instanceof VarOp) {
            VarOp v = (VarOp) x;
            switch (x.getOpcode()) {
                case Opcodes.ALOAD:
                    refs.add(localName(v));
                    return new int[]{0, 1};
                case Opcodes.ILOAD: case Opcodes.FLOAD:
                    return new int[]{0, 1};
                case Opcodes.LLOAD: case Opcodes.DLOAD:
                    return new int[]{0, 2};
                case Opcodes.ISTORE: case Opcodes.FSTORE:
                    return new int[]{1, -1};
                case Opcodes.LSTORE: case Opcodes.DSTORE:
                    return new int[]{2, -2};
                default:
                    return null;
            }
        }
        if (x instanceof ArrayLoadExpression) {
            ArrayLoadExpression a = (ArrayLoadExpression) x;
            if (!pureOperand(a.getTargetArrayInstruction(), refs) || !pureOperand(a.getIndexInstruction(), refs)) {
                return null;
            }
            int op = a.getLoadInstruction() == null ? -1 : a.getLoadInstruction().getOpcode();
            return new int[]{0, op == Opcodes.LALOAD || op == Opcodes.DALOAD ? 2 : 1};
        }
        if (x instanceof Field) {
            String d = ((Field) x).getDesc();
            int w = "J".equals(d) || "D".equals(d) ? 2 : 1;
            return x.getOpcode() == Opcodes.GETFIELD ? new int[]{1, w - 1} : new int[]{1 + w, -1 - w};
        }
        if (x instanceof Jump) {
            switch (x.getOpcode()) {
                case Opcodes.GOTO:
                    return new int[]{0, 0};
                case Opcodes.IFEQ: case Opcodes.IFNE: case Opcodes.IFLT: case Opcodes.IFGE:
                case Opcodes.IFGT: case Opcodes.IFLE: case Opcodes.IFNULL: case Opcodes.IFNONNULL:
                    return new int[]{1, -1};
                case Opcodes.IF_ICMPEQ: case Opcodes.IF_ICMPNE: case Opcodes.IF_ICMPLT:
                case Opcodes.IF_ICMPGE: case Opcodes.IF_ICMPGT: case Opcodes.IF_ICMPLE:
                case Opcodes.IF_ACMPEQ: case Opcodes.IF_ACMPNE:
                    return new int[]{2, -2};
                default:
                    return null;
            }
        }
        if (x instanceof com.codename1.tools.translator.bytecodes.CustomJump) {
            // A fused compare: its operands are inline expressions, unless it reads
            // the stack, which this cannot account for.
            String c = ((com.codename1.tools.translator.bytecodes.CustomJump) x).getCustomCompareCode();
            return touchesStack(c) ? null : collect(c, refs, new int[]{0, 0});
        }
        if (x instanceof com.codename1.tools.translator.bytecodes.CustomIntruction) {
            // Fused code is a self-contained statement only when it touches no stack.
            com.codename1.tools.translator.bytecodes.CustomIntruction c =
                    (com.codename1.tools.translator.bytecodes.CustomIntruction) x;
            if (touchesStack(c.getCode()) || touchesStack(c.getComplexCode())) {
                return null;
            }
            collect(c.getComplexCode(), refs, null);
            return collect(c.getCode(), refs, new int[]{0, 0});
        }
        if (x != null && x.getClass() == BasicInstruction.class) {
            return basicEffect(x.getOpcode());
        }
        return null;
    }

    // An operand rendered inline (no stack traffic of its own).
    private static boolean pureOperand(Instruction x, java.util.Set<String> refs) {
        if (x == null) {
            return false;
        }
        if (x instanceof VarOp) {
            int op = x.getOpcode();
            if (op == Opcodes.ALOAD) {
                refs.add(localName((VarOp) x));
                return true;
            }
            return op == Opcodes.ILOAD || op == Opcodes.LLOAD || op == Opcodes.FLOAD || op == Opcodes.DLOAD;
        }
        if (x instanceof com.codename1.tools.translator.bytecodes.CustomIntruction) {
            com.codename1.tools.translator.bytecodes.CustomIntruction c =
                    (com.codename1.tools.translator.bytecodes.CustomIntruction) x;
            if (touchesStack(c.getCode()) || touchesStack(c.getComplexCode())) {
                return false;
            }
            collect(c.getCode(), refs, null);
            collect(c.getComplexCode(), refs, null);
            return true;
        }
        if (x.getClass() == BasicInstruction.class) {
            int[] e = basicEffect(x.getOpcode());
            return e != null && e[0] == 0 && x.getOpcode() != Opcodes.ACONST_NULL;
        }
        return false;
    }

    static String localName(VarOp v) {
        BytecodeMethod m = v.getMethod();
        if (m != null && !m.isStatic() && v.getIndex() == 0) {
            return "__cn1ThisObject";
        }
        if (m != null && m.isBarebone()) {
            return "olocals_" + v.getIndex() + "_";
        }
        return "locals[" + v.getIndex() + "].data.o";
    }

    // True when generated C reads or writes the operand stack. Identifier based.
    static boolean touchesStack(String code) {
        if (code == null) {
            return false;
        }
        int n = code.length();
        for (int i = 0; i < n; i++) {
            if (!isIdent(code.charAt(i)) || (i > 0 && isIdent(code.charAt(i - 1)))) {
                continue;
            }
            int e = i;
            while (e < n && isIdent(code.charAt(e))) {
                e++;
            }
            String w = code.substring(i, e);
            if (w.equals("SP") || w.equals("stack") || w.startsWith("POP_") || w.startsWith("PEEK_")
                    || w.startsWith("PUSH_") || w.startsWith("BC_ALOAD") || w.startsWith("BC_DUP")
                    || w.equals("BC_SWAP") || w.equals("BC_ARRAYLENGTH")) {
                return true;
            }
            i = e - 1;
        }
        return false;
    }

    // Adds the recognised reference-local names fused code names; returns `r`.
    private static int[] collect(String code, java.util.Set<String> refs, int[] r) {
        if (code == null) {
            return r;
        }
        int k = 0;
        while ((k = code.indexOf("olocals_", k)) >= 0) {
            int e = k + 8;
            while (e < code.length() && Character.isDigit(code.charAt(e))) {
                e++;
            }
            if ((k == 0 || !isIdent(code.charAt(k - 1))) && e > k + 8 && e < code.length() && code.charAt(e) == '_'
                    && (e + 1 >= code.length() || !isIdent(code.charAt(e + 1)))) {
                refs.add(code.substring(k, e + 1));
            }
            k = e;
        }
        k = 0;
        while ((k = code.indexOf("locals[", k)) >= 0) {
            int e = k + 7;
            while (e < code.length() && Character.isDigit(code.charAt(e))) {
                e++;
            }
            if ((k == 0 || !isIdent(code.charAt(k - 1))) && e > k + 7 && code.startsWith("].data.o", e)) {
                refs.add(code.substring(k, e + 8));
            }
            k = e;
        }
        if (code.indexOf("__cn1ThisObject") >= 0) {
            refs.add("__cn1ThisObject");
        }
        return r;
    }

    private static int[] basicEffect(int op) {
        switch (op) {
            case Opcodes.NOP:
                return new int[]{0, 0};
            case Opcodes.ACONST_NULL:
            case Opcodes.ICONST_M1: case Opcodes.ICONST_0: case Opcodes.ICONST_1: case Opcodes.ICONST_2:
            case Opcodes.ICONST_3: case Opcodes.ICONST_4: case Opcodes.ICONST_5:
            case Opcodes.FCONST_0: case Opcodes.FCONST_1: case Opcodes.FCONST_2:
            case Opcodes.BIPUSH: case Opcodes.SIPUSH:
                return new int[]{0, 1};
            case Opcodes.LCONST_0: case Opcodes.LCONST_1: case Opcodes.DCONST_0: case Opcodes.DCONST_1:
                return new int[]{0, 2};
            case Opcodes.IALOAD: case Opcodes.FALOAD: case Opcodes.BALOAD: case Opcodes.CALOAD: case Opcodes.SALOAD:
                return new int[]{2, -1};
            case Opcodes.LALOAD: case Opcodes.DALOAD:
                return new int[]{2, 0};
            case Opcodes.IASTORE: case Opcodes.FASTORE: case Opcodes.BASTORE: case Opcodes.CASTORE:
            case Opcodes.SASTORE:
                return new int[]{3, -3};
            case Opcodes.LASTORE: case Opcodes.DASTORE:
                return new int[]{4, -4};
            case Opcodes.POP:
                return new int[]{1, -1};
            case Opcodes.POP2:
                return new int[]{2, -2};
            case Opcodes.DUP:
                return new int[]{1, 1};
            case Opcodes.DUP_X1:
                return new int[]{2, 1};
            case Opcodes.DUP_X2:
                return new int[]{3, 1};
            case Opcodes.DUP2:
                return new int[]{2, 2};
            case Opcodes.DUP2_X1:
                return new int[]{3, 2};
            case Opcodes.DUP2_X2:
                return new int[]{4, 2};
            case Opcodes.SWAP:
                return new int[]{2, 0};
            case Opcodes.IADD: case Opcodes.ISUB: case Opcodes.IMUL: case Opcodes.IDIV: case Opcodes.IREM:
            case Opcodes.ISHL: case Opcodes.ISHR: case Opcodes.IUSHR: case Opcodes.IAND: case Opcodes.IOR:
            case Opcodes.IXOR: case Opcodes.FADD: case Opcodes.FSUB: case Opcodes.FMUL: case Opcodes.FDIV:
            case Opcodes.FREM: case Opcodes.FCMPL: case Opcodes.FCMPG:
                return new int[]{2, -1};
            case Opcodes.LADD: case Opcodes.LSUB: case Opcodes.LMUL: case Opcodes.LDIV: case Opcodes.LREM:
            case Opcodes.LAND: case Opcodes.LOR: case Opcodes.LXOR: case Opcodes.DADD: case Opcodes.DSUB:
            case Opcodes.DMUL: case Opcodes.DDIV: case Opcodes.DREM:
                return new int[]{4, -2};
            case Opcodes.LSHL: case Opcodes.LSHR: case Opcodes.LUSHR:
                return new int[]{3, -1};
            case Opcodes.LCMP: case Opcodes.DCMPL: case Opcodes.DCMPG:
                return new int[]{4, -3};
            case Opcodes.INEG: case Opcodes.FNEG: case Opcodes.I2F: case Opcodes.F2I:
            case Opcodes.I2B: case Opcodes.I2C: case Opcodes.I2S: case Opcodes.ARRAYLENGTH:
                return new int[]{1, 0};
            case Opcodes.LNEG: case Opcodes.DNEG: case Opcodes.L2D: case Opcodes.D2L:
                return new int[]{2, 0};
            case Opcodes.I2L: case Opcodes.I2D: case Opcodes.F2L: case Opcodes.F2D:
                return new int[]{1, 1};
            case Opcodes.L2I: case Opcodes.L2F: case Opcodes.D2I: case Opcodes.D2F:
                return new int[]{2, -1};
            case Opcodes.IRETURN: case Opcodes.FRETURN: case Opcodes.ARETURN:
                return new int[]{1, -1};
            case Opcodes.LRETURN: case Opcodes.DRETURN:
                return new int[]{2, -2};
            case Opcodes.RETURN:
                return new int[]{0, 0};
            default:
                return null;
        }
    }
}
