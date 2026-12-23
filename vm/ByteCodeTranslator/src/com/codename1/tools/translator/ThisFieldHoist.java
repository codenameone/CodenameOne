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

import com.codename1.tools.translator.bytecodes.Field;
import com.codename1.tools.translator.bytecodes.Instruction;
import com.codename1.tools.translator.classfile.Opcodes;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Reads loop-invariant object references once, at the top of a method with a loop, instead
/// of at every use: the final fields of `this`, and the object arguments the method never
/// reassigns. For an ARRAY it also caches the length and the element pointer.
///
/// Translated code is built with `-fno-strict-aliasing`, which the runtime needs. Under it
/// every store through a pointer may write anything, so in `for (...) xs[i] = ...;` clang
/// reloads `this->xs` (or the argument's frame slot), the array's `length` and its
/// `dataOffset` after every element store: three dependent loads in front of each access,
/// and a loop no vectorizer will touch -- `Arrays.fill(int[], int)` stored one element per
/// iteration behind those reloads. A C compiler cannot know the field is final or the slot
/// unwritten; the translator does. Measured on the game benchmark's step (a move loop, a
/// counting sort and a neighbour scan over seven final arrays, `Arrays.fill` on the grid),
/// `vm/benchmarks` GameStep: 1k entities 34 -> 21us, 5k 148 -> 124us, 20k 1050 -> 965us,
/// checksums identical.
///
/// Why a final field of `this` cannot change while the method runs: only a constructor of
/// the declaring class may write it, and [#recordFieldWrites] demotes any field some other
/// method writes (older class files, other compilers); a constructor of THIS object cannot
/// be running beneath one of its methods except on an object leaked mid-construction to
/// another thread, where the memory model already allows a read to see either value.
///
/// That holds even when the leaking thread hands over through a volatile, as in a worker
/// that spins on `ready` and only then reads `arr`, set by a constructor that published
/// `this` first and wrote `ready` last. Happens-before would order a NON-final field there,
/// and caching it across the volatile read would be wrong. A final field is the case the
/// memory model carves out. JLS 17.5 promises a final field's value only to a thread that
/// first sees the object after its constructor finishes, and its introduction gives
/// compilers "a great deal of freedom to move reads of final fields across synchronization
/// barriers and calls to arbitrary or unknown methods", and lets them keep the value "cached
/// in a register" where a non-final field would have to be reloaded. That is the passage
/// relied on here, not 17.5.3, whose permission to reorder covers only writes made outside
/// the constructor. So reading `arr` at the top of the worker's method, before the volatile,
/// is a behaviour the JLS allows, though not the one HotSpot shows: it reloads an instance
/// final at the use site. It is not something to fix by refusing every method that reads a
/// volatile or calls out: any call can read one, so that would refuse nearly every loop.
/// Natives write final fields only into objects they have just allocated (`String`'s
/// `count`), never into one Java code already holds. Why an argument cannot: the caller
/// ([BytecodeMethod]) offers only slots the raw bytecode never ASTOREs, and [#writesSlot]
/// re-checks the emitted text for any store or address-of. `this` and the argument stay in
/// their frame slots for the whole method, so a cached array stays reachable through them;
/// the collector does not move objects.
///
/// The text pass runs on the C the method's instructions emitted, so every form it does not
/// recognise keeps reading through the ordinary macros -- correct, merely without the cached
/// header. The forms it rewrites are the element macros, `CN1_ARRAY_LENGTH`, and the
/// temporaries blocks that check and index an array: `__cn1ArrayTmp` (stores and loads)
/// and `__cn1AjR` (an element compared in a loop condition, `q < cnt[c + 1]`). A null array
/// caches length 0, so every access takes the slow path, which re-validates on the real
/// array and throws exactly what it threw before.
final class ThisFieldHoist {
    private static final String THIS_ARG = "(__cn1ThisObject)";
    private static final String GETTER = "get_field_";

    /// Whether [#recordFieldWrites] ran for the classes being translated. Without it every
    /// final field would read as unwritten, so nothing is cached.
    private static boolean writesRecorded;

    private ThisFieldHoist() {
    }

    /// Whether [#recordFieldWrites] ran, i.e. whether [ByteCodeField#isWrittenOutsideConstructor]
    /// means anything yet.
    static boolean writesRecorded() {
        return writesRecorded;
    }

    static void reset() {
        writesRecorded = false;
    }

    /// Marks every final instance field that a method other than a constructor of its own
    /// class writes, on the raw bytecode, before any rewrite has fused a PUTFIELD into text.
    static void recordFieldWrites(List<ByteCodeClass> classes) {
        writesRecorded = true;
        for (ByteCodeClass cls : classes) {
            for (BytecodeMethod m : cls.getMethods()) {
                List<Instruction> body = m.getInstructions();
                if (body == null) {
                    continue;
                }
                for (Instruction ins : body) {
                    if (!(ins instanceof Field) || ins.getOpcode() != Opcodes.PUTFIELD) {
                        continue;
                    }
                    Field f = (Field) ins;
                    ByteCodeField bf = resolve(Util.mangle(f.getOwner()), f.getFieldName());
                    if (bf == null || !bf.isFinal()) {
                        continue;
                    }
                    // A constructor's write is taken to be to `this` without checking the
                    // receiver. The JVM would also let a constructor write the final field of
                    // ANOTHER instance of its class, but no source this translator is fed can
                    // produce that: javac and kotlinc reject it, the Python transpiler emits
                    // Java source that javac compiles, and the C# transpiler emits no final
                    // instance fields at all (only static ones).
                    if (!m.isConstructor() || !bf.getClsName().equals(cls.getClsName())) {
                        bf.markWrittenOutsideConstructor();
                    }
                }
            }
        }
    }

    /// The instance field `name` as a GETFIELD on `owner` resolves it: the owner's own, else
    /// the nearest superclass's.
    static ByteCodeField resolve(String mangledOwner, String name) {
        for (ByteCodeClass c = Parser.getClassObject(mangledOwner); c != null; c = c.getBaseClassObject()) {
            for (ByteCodeField bf : c.getFields()) {
                if (!bf.isStaticField() && bf.getFieldName().equals(name)) {
                    return bf;
                }
            }
        }
        return null;
    }

    /// Rewrites the method body emitted into `b` from `start` on: the final fields of `this`
    /// when `thisClass` (the method's own class) is not null, and the object arguments in
    /// `argSlots` (frame slots the bytecode never stores to; `argArrays` says which are
    /// declared arrays). Does nothing unless the body has a loop: without one each read runs
    /// once anyway.
    /// `required` names the fields of `this` the method's compound array assignments replay
    /// (`ReplayExpression`), or is null: those are cached whether or not the method loops,
    /// because the replay names each one twice and only the cache makes that one read.
    static void apply(StringBuilder b, int start, String thisClass, int[] argSlots, boolean[] argArrays,
                      Set<String> required) {
        String body = b.substring(start);
        boolean loop = hasBackwardJump(body);
        if (!loop && required == null) {
            return;
        }
        StringBuilder decl = new StringBuilder();
        if (thisClass != null && writesRecorded) {
            body = hoistThisFields(body, decl, Parser.getClassObject(thisClass), loop ? null : required);
        }
        if (required != null) {
            for (String member : required) {
                if (body.indexOf(GETTER + member + THIS_ARG) >= 0) {
                    // BytecodeMethod.replayable accepted this replay because the hoist takes
                    // the field; if it did not, the C reads the field twice in one statement.
                    throw new IllegalStateException("ThisFieldHoist did not cache " + member
                            + ", which a compound array assignment in " + thisClass + " replays");
                }
            }
        }
        if (loop && argSlots != null) {
            for (int i = 0; i < argSlots.length; i++) {
                body = hoistArgument(body, decl, argSlots[i], argArrays[i]);
            }
        }
        if (decl.length() == 0) {
            return;
        }
        b.setLength(start);
        b.append(decl).append(body);
    }

    /// An object argument lives in its frame slot, where the collector finds it, and the
    /// body reads it back from there at every use -- under `-fno-strict-aliasing` after
    /// every store, so `Arrays.fill(int[], int)` reloaded the slot, the length and the data
    /// pointer for each element and could never become a vector loop. A slot no ASTORE
    /// writes holds the same argument for the whole call, so it is read once. That leaves
    /// the argument exactly as reachable as before: in a framed method the slot is a precise
    /// root and stays assigned, and in a frameless one -- where the slot is a plain C array
    /// the optimizer may keep in registers -- the conservative stack scan finds the slot, the
    /// hoisted copy or the cached element pointer, which resolves to its array as an interior
    /// pointer. For an array argument the length and element pointer are cached too, exactly
    /// as for a final array field.
    private static String hoistArgument(String body, StringBuilder decl, int slot, boolean array) {
        String slotRef = "locals[" + slot + "].data.o";
        if (body.indexOf(slotRef) < 0 || writesSlot(body, slotRef)) {
            return body;
        }
        String local = "__cn1a_" + slot;
        body = body.replace(slotRef, local);
        decl.append("    JAVA_OBJECT ").append(local).append(" = ").append(slotRef).append(";\n");
        if (array) {
            body = cacheArrayHeader(body, decl, local);
        }
        return body;
    }

    /// True when the emitted body stores to the slot or takes its address. The raw bytecode
    /// had no ASTORE to it; this covers any later pass that writes the slot anyway.
    private static boolean writesSlot(String body, String slotRef) {
        for (int p = body.indexOf(slotRef); p >= 0; p = body.indexOf(slotRef, p + 1)) {
            if (p > 0 && body.charAt(p - 1) == '&') {
                return true;
            }
            int e = p + slotRef.length();
            while (e < body.length() && body.charAt(e) == ' ') {
                e++;
            }
            if (e < body.length() && body.charAt(e) == '='
                    && (e + 1 >= body.length() || body.charAt(e + 1) != '=')) {
                return true;
            }
        }
        return false;
    }

    /// Points the array accesses of `local` at a cached length and data pointer, declared
    /// in `decl`, when the body indexes it at all.
    private static String cacheArrayHeader(String body, StringBuilder decl, String local) {
        String rewritten = rewriteArrayAccess(body, local);
        // equals, not identity: whether String.replace returns its receiver when nothing
        // matched is up to the class library, and the translator also runs on ParparVM's.
        if (rewritten.equals(body)) {
            return body;
        }
        decl.append("    JAVA_INT ").append(local).append("_len = ").append(local)
                .append(" == JAVA_NULL ? 0 : ((JAVA_ARRAY)").append(local).append(")->length;\n");
        decl.append("    void* ").append(local).append("_data = ").append(local)
                .append(" == JAVA_NULL ? 0 : CN1_ARRAY_DATA(").append(local).append(");\n");
        return rewritten;
    }

    /// Caches every hoistable field of `this` the body reads, or only those in `only` when it
    /// is not null.
    private static String hoistThisFields(String body, StringBuilder decl, ByteCodeClass self, Set<String> only) {
        // The eligibility test saw no ASTORE 0 in the raw bytecode; this also covers any
        // later pass that reassigns the receiver slot.
        if (self == null || assignsReceiver(body)) {
            return body;
        }
        Map<String, ByteCodeField> hoisted = new LinkedHashMap<String, ByteCodeField>();
        for (int p = body.indexOf(GETTER); p >= 0; p = body.indexOf(GETTER, p + 1)) {
            if (p > 0 && isIdentChar(body.charAt(p - 1))) {
                continue;
            }
            int e = p + GETTER.length();
            while (e < body.length() && isIdentChar(body.charAt(e))) {
                e++;
            }
            if (!body.startsWith(THIS_ARG, e)) {
                continue;
            }
            String member = body.substring(p + GETTER.length(), e);
            if (hoisted.containsKey(member) || (only != null && !only.contains(member))) {
                continue;
            }
            ByteCodeField bf = hoistable(member, self);
            if (bf != null) {
                hoisted.put(member, bf);
            }
        }
        for (Map.Entry<String, ByteCodeField> en : hoisted.entrySet()) {
            String member = en.getKey();
            ByteCodeField bf = en.getValue();
            String local = "__cn1f_" + member;
            body = body.replace(GETTER + member + THIS_ARG, local);
            decl.append("    ").append(bf.getCDefinition()).append(' ').append(local).append(" = ")
                    .append(GETTER).append(member).append(THIS_ARG).append(";\n");
            if (bf.getDescriptor().startsWith("[")) {
                body = cacheArrayHeader(body, decl, local);
            }
        }
        return body;
    }

    /// The field behind `get_field_<member>`, if caching it is sound: a final, non-volatile
    /// instance field nothing but its own class's constructors write, whose getter is the
    /// plain inline read, declared by `self` (the method's class) or one of its superclasses.
    /// `<member>` is `<owner>_<name>` with underscores on both sides, so every split is tried
    /// and an ambiguous one is left alone.
    ///
    /// The declaring class matters because the cast is gone by the time this runs: ParparVM's
    /// CHECKCAST emits nothing, so `if (this instanceof Sub) s += ((Sub) this).arr[i];` in a
    /// method of `Base` reads `get_field_Sub_arr(__cn1ThisObject)`. Where it stands, that read
    /// runs only for a `Sub`; hoisted to the top of the method it would run for every `Base`
    /// too, reading past the end of a smaller object and then through whatever it found
    /// there. A field of `self` or a superclass sits at the same offset in every object
    /// `this` can be, so reading it early reads the very value the loop would.
    static ByteCodeField hoistable(String member, ByteCodeClass self) {
        ByteCodeField found = null;
        for (int u = member.indexOf('_'); u > 0; u = member.indexOf('_', u + 1)) {
            String owner = member.substring(0, u);
            if (Parser.getClassObject(owner) == null) {
                continue;
            }
            ByteCodeField bf = resolve(owner, member.substring(u + 1));
            if (bf == null) {
                continue;
            }
            if (found != null && found != bf) {
                return null;
            }
            found = bf;
        }
        if (found == null || !found.isFinal() || found.isVolatile() || found.isWrittenOutsideConstructor()
                || !declaredBySelfOrSuper(found, self)) {
            return null;
        }
        // String.nsString is declared only for Objective-C translation units, and
        // Reference.referent's getter carries the collector's load barrier.
        if (ByteCodeClass.targetGuardFor(found.getClsName(), found.getFieldName()) != null
                || ("java_lang_ref_Reference".equals(found.getClsName()))) {
            return null;
        }
        return found;
    }

    /// Whether the body assigns `__cn1ThisObject` (VarOp's ASTORE 0). A comparison,
    /// `__cn1ThisObject == x`, is not an assignment: matching the text `__cn1ThisObject =`
    /// took every method that compares `this` out of the hoist.
    private static boolean assignsReceiver(String body) {
        String name = "__cn1ThisObject";
        for (int p = body.indexOf(name); p >= 0; p = body.indexOf(name, p + 1)) {
            if (p > 0 && isIdentChar(body.charAt(p - 1))) {
                continue;
            }
            int e = p + name.length();
            while (e < body.length() && body.charAt(e) == ' ') {
                e++;
            }
            if (e < body.length() && body.charAt(e) == '=' && (e + 1 >= body.length() || body.charAt(e + 1) != '=')) {
                return true;
            }
        }
        return false;
    }

    private static boolean declaredBySelfOrSuper(ByteCodeField f, ByteCodeClass self) {
        for (ByteCodeClass c = self; c != null; c = c.getBaseClassObject()) {
            if (c.getClsName().equals(f.getClsName())) {
                return true;
            }
        }
        return false;
    }

    private static final String[] TYPES = {"INT", "BYTE", "FLOAT", "DOUBLE", "LONG", "OBJECT", "SHORT", "CHAR"};
    // Spelled out: String.toLowerCase is locale sensitive, and the translator compiles
    // against vm/JavaAPI, which has no Locale to pass it.
    private static final String[] HELPERS = {"int", "byte", "float", "double", "long", "object", "short", "char"};

    /// Points the array accesses of `local` at its cached length and data. Returns `body`
    /// itself, unchanged, when there is none.
    private static String rewriteArrayAccess(String body, String local) {
        String out = body;
        String len = local + "_len";
        String data = local + "_data";
        for (int k = 0; k < TYPES.length; k++) {
            String t = TYPES[k];
            out = out.replace("CN1_ARRAY_ELEMENT_" + t + "(" + local + ", ",
                    "cn1_view_element_" + HELPERS[k] + "(threadStateData, "
                            + local + ", " + len + ", " + data + ", ");
            out = out.replace("CN1_ARRAY_ELEMENT_" + t + "_NOCHK(" + local + ", ",
                    "CN1_VIEW_NOCHK(JAVA_ARRAY_" + t + ", " + data + ", ");
        }
        out = out.replace("CN1_ARRAY_LENGTH(" + local + ")", "CN1_VIEW_LENGTH(" + local + ", " + len + ")");
        out = rewriteTempBlocks(out, local, len, data, "__cn1ArrayTmp", "__cn1IndexTmp");
        out = rewriteTempBlocks(out, local, len, data, "__cn1AjR_a", "__cn1AjR_i");
        return out.equals(body) ? body : out;
    }

    /// The statements that copy the array into a temporary before checking and indexing it
    /// -- `__cn1ArrayTmp`/`__cn1IndexTmp` (BytecodeMethod's xASTORE fold,
    /// ArrayLoadExpression's temporaries form) and `__cn1AjR_a`/`__cn1AjR_i` (an element
    /// compared in a loop condition, ArrayLoadExpression.emitDiverging): inside the block,
    /// the check runs only off the cached bound and the element is addressed through the
    /// cached data pointer. The covariance-checked OBJECT store is left as it is.
    private static String rewriteTempBlocks(String body, String local, String len, String data, String arr, String idx) {
        String marker = "JAVA_OBJECT " + arr + " = " + local + ";";
        int p = body.indexOf(marker);
        if (p < 0) {
            return body;
        }
        String outOfRange = "__builtin_expect((unsigned int)(" + idx + ") >= (unsigned int)(" + len + "), 0)";
        StringBuilder out = new StringBuilder(body.length() + 256);
        int copied = 0;
        while (p >= 0) {
            int end = blockEnd(body, p);
            if (end < 0) {
                break;
            }
            String blk = body.substring(p, end);
            String pair = arr + ", " + idx;
            blk = blk.replace("CN1_ARRAY_CHECK_DIVERGE(" + pair + ",",
                    "if (" + outOfRange + ") CN1_ARRAY_CHECK_DIVERGE(" + pair + ",");
            blk = blk.replace("CHECK_ARRAY_ACCESS_WITH_ARGS(" + pair + ");",
                    "if (" + outOfRange + ") CHECK_ARRAY_ACCESS_WITH_ARGS(" + pair + ");");
            blk = blk.replace("CN1_ARRAY_DATA((JAVA_ARRAY)" + arr + ")", data);
            for (String t : TYPES) {
                if ("OBJECT".equals(t)) {
                    continue;
                }
                String set = "CN1_SET_ARRAY_ELEMENT_" + t + "(" + pair + ", __cn1ValueTmp);";
                blk = blk.replace(set, "if (" + outOfRange + ") { " + set + " } else { ((JAVA_ARRAY_" + t + "*) "
                        + data + ")[" + idx + "] = __cn1ValueTmp; }");
            }
            out.append(body, copied, p).append(blk);
            copied = end;
            p = body.indexOf(marker, end);
        }
        out.append(body, copied, body.length());
        return out.toString();
    }

    /// The offset just past the `}` closing the block that `from` sits in, or -1. Skips
    /// string and character literals and comments, which may hold braces.
    private static int blockEnd(String s, int from) {
        int depth = 1;
        int i = from;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                i++;
                while (i < n && s.charAt(i) != c) {
                    if (s.charAt(i) == '\\') {
                        i++;
                    }
                    i++;
                }
            } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                int e = s.indexOf("*/", i + 2);
                if (e < 0) {
                    return -1;
                }
                i = e + 1;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i + 1;
                }
            }
            i++;
        }
        return -1;
    }

    /// Whether some `goto label_X;` follows the `label_X:` it names.
    private static boolean hasBackwardJump(String body) {
        Map<String, Integer> defined = new HashMap<String, Integer>();
        for (int p = body.indexOf("label_"); p >= 0; p = body.indexOf("label_", p + 1)) {
            if (p > 0 && isIdentChar(body.charAt(p - 1))) {
                continue;
            }
            int e = p + "label_".length();
            while (e < body.length() && isIdentChar(body.charAt(e))) {
                e++;
            }
            String name = body.substring(p, e);
            if (e < body.length() && body.charAt(e) == ':' && (e + 1 >= body.length() || body.charAt(e + 1) != ':')) {
                defined.put(name, Integer.valueOf(p));
            } else if (p >= 5 && body.startsWith("goto ", p - 5) && defined.containsKey(name)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isIdentChar(char c) {
        return Character.isJavaIdentifierPart(c);
    }
}
