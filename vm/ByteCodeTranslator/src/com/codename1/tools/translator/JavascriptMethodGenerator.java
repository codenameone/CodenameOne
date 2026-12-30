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

import com.codename1.tools.translator.bytecodes.BasicInstruction;
import com.codename1.tools.translator.bytecodes.Field;
import com.codename1.tools.translator.bytecodes.IInc;
import com.codename1.tools.translator.bytecodes.Instruction;
import com.codename1.tools.translator.bytecodes.Invoke;
import com.codename1.tools.translator.bytecodes.Jump;
import com.codename1.tools.translator.bytecodes.LabelInstruction;
import com.codename1.tools.translator.bytecodes.Ldc;
import com.codename1.tools.translator.bytecodes.LineNumber;
import com.codename1.tools.translator.bytecodes.LocalVariable;
import com.codename1.tools.translator.bytecodes.MultiArray;
import com.codename1.tools.translator.bytecodes.SwitchInstruction;
import com.codename1.tools.translator.bytecodes.TryCatch;
import com.codename1.tools.translator.bytecodes.TypeInstruction;
import com.codename1.tools.translator.bytecodes.VarOp;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.codename1.tools.translator.classfile.Label;
import com.codename1.tools.translator.classfile.Opcodes;
import com.codename1.tools.translator.classfile.Type;

final class JavascriptMethodGenerator {
    /**
     * Mangled identifiers (and their {@code __impl} variants) of every native
     * method emitted this translation run. The JS<->worker bridge overrides
     * natives by their exact global name, so {@link JavascriptBundleWriter}'s
     * identifier minifier must never rename these. Populated during emission.
     */
    static final java.util.Set<String> NATIVE_METHOD_IDENTIFIERS = new java.util.HashSet<String>();

    /**
     * Identifiers of the pure-Java twins the runtime's bindNative fast paths
     * delegate to (getImpl/putImpl/toStringImpl/valueOfHeap...). The runtime
     * calls them as BARE identifiers (not string literals), so the bundle
     * writer's literal-token scan never sees them -- without this set the
     * identifier minifier renames the definitions and the runtime's canonical
     * references dangle (ReferenceError: cn1_java_lang_Integer_valueOfHeap...
     * is not defined, observed as the JS suite dying inside UIManager's
     * clinit before a single screenshot was produced). Populated during
     * emission, like NATIVE_METHOD_IDENTIFIERS.
     */
    static final java.util.Set<String> RUNTIME_DELEGATE_IDENTIFIERS = new java.util.HashSet<String>();

    // Global class-name to ByteCodeClass index, used by appendFieldInstruction
    // to resolve a getfield/putfield instruction's class reference (the
    // "current receiver type" from the bytecode's Fieldref) to the actual
    // class that declares the field. Java bytecode allows the reference
    // to name any accessible class on the receiver's hierarchy — the JVM
    // resolves it at link time by walking up from there — but the
    // translator was emitting the unresolved owner as the property
    // prefix, producing ``target["cn1_<subclass>_<field>"]`` reads on
    // fields declared on an ancestor. Under the identifier mangler those
    // two prefixes pick up unrelated mangled forms, so the runtime
    // property read misses (returns undefined) and the next field access
    // blows up with "Cannot read properties of undefined".
    //
    // We rebuild this map at the start of every bundle generation so
    // resolution sees the fully loaded class graph, not a partial view.
    private static volatile Map<String, ByteCodeClass> classIndex = null;
    // Set of ``className + '\0' + fieldName`` pairs that any reachable
    // method references via GETSTATIC or PUTSTATIC. Populated by
    // ``setClassIndex`` (after the RTA / suspension analyses are done)
    // and consulted by the class-def emitter to elide static field
    // entries that nobody ever reads. Typical win: the FontImage
    // material-icon constant table (~2.2k entries, 60 KiB) where
    // Initializr only touches a handful of icons.
    private static volatile java.util.Set<String> referencedStaticFields = null;
    // Instance-field counterpart to ``referencedStaticFields``: set
    // of ``className + '\0' + fieldName`` pairs reached by a
    // GETFIELD / PUTFIELD somewhere in the bundle. Consulted by the
    // instance-field emitter (``f:[...]``) to skip entries no code
    // reads or writes.
    private static volatile java.util.Set<String> referencedInstanceFields = null;
    // Dispatch IDs referenced by at least one INVOKEVIRTUAL /
    // INVOKEINTERFACE somewhere in the reachable code. Methods
    // whose (name+sig) doesn't appear here don't need a
    // methods-map entry — they're invoked only via
    // INVOKESPECIAL / INVOKESTATIC direct calls, which use the
    // class-specific function identifier at the call site, not
    // the class's ``methods`` table.
    private static volatile java.util.Set<String> referencedDispatchIds = null;
    // Monomorphic-devirtualization map: dispatch id (class-free
    // name+desc) -> the single concrete implementation's JS function
    // identifier, for dispatch ids that have EXACTLY ONE concrete
    // surviving implementation across the whole program. A virtual call
    // to such an id can only ever resolve to that one body (an override
    // would be a second concrete impl -> not monomorphic), so the
    // emitter calls the impl directly via the ``_dv*`` / ``_dw*`` helper
    // family (which preserves the null-receiver NPE and the
    // drive-once semantics of ``_v*`` / ``_w*`` but skips the
    // dispatch-id string lookup). Because a fully-devirtualized id is
    // no longer counted in ``referencedDispatchIds``, its ``m:``
    // methods-map entry is pruned and its now-unreferenced dispatch-id
    // string drops out of the ``_q`` hoist table -- the bulk of the
    // win. JSO-bridge types are excluded (they dispatch host-side via
    // the m: map). Kill switch: ``-Dparparvm.js.devirt.off``.
    private static volatile java.util.Map<String, String> monomorphicDispatch = null;
    // Dispatch id -> whether the SINGLE implementation ``monomorphicDispatch``
    // resolves it to is suspending.
    //
    // A devirtualized call site names its target directly, so its ``yield*``
    // must follow that target and NOT the signature-wide answer. Those two
    // used to be the same thing; once a call site is resolved against its
    // receiver they are not, and a signature that is suspending SOMEWHERE can
    // devirtualize here to a plain function -- which made ``_dv*`` do
    // ``yield*`` on a non-generator and throw "is not iterable" out of
    // BytecodeTranslatorRegressionTest.
    private static volatile java.util.Map<String, Boolean> monomorphicSuspending = null;
    // The class whose method is currently being emitted. Used by
    // ``appendInterpreterEnsureClassInitialized`` to elide
    // ``_I("X")`` when ``X`` is the containing class or one of
    // its ancestors — those are guaranteed to be already initialized
    // by the JVM spec before any method on ``currentEmissionClass``
    // runs. Set at the start of each ``appendMethod`` call and cleared
    // at the end.
    private static ByteCodeClass currentEmissionClass = null;
    // Name of the clinit function for the class currently being
    // emitted, or ``null`` if this class has no clinit. Captured at
    // method-emission time and consumed by the subsequent
    // ``_Z({...})`` emission so the clinit is attached via a ``c:``
    // property on the class def instead of a separate post-Z
    // ``jvm.classes["cls"].clinit = $fn`` statement (which used to
    // run before the class def with the new method-first emission
    // order, causing a "Cannot set properties of undefined"
    // TypeError).
    private static String currentClassClinitFn = null;
    // True when the method currently being emitted is a generator
    // (``function*``). Consumed by ``classInitGuard`` to decide whether a
    // class-init guard may be emitted as the suspending ``yield* _Ig("X")``
    // form. A ``yield*`` inside a plain ``function`` is a SyntaxError, so
    // this flag -- not a guess -- is what gates the rewrite. Set alongside
    // ``currentEmissionClass`` and cleared with it.
    private static boolean currentEmissionMethodSuspending = false;

    private JavascriptMethodGenerator() {
    }

    // Memoises classNeedsInitialization(); keyed on the sanitized class name.
    // Cleared whenever classIndex changes so a stale run can't leak. Plain maps:
    // the translator is single threaded.
    private static final Map<String, Boolean> classNeedsInitCache = new java.util.HashMap<String, Boolean>();

    // Memoises classClinitCanSuspend(); keyed on the sanitized class name.
    private static final Map<String, Boolean> classClinitSuspendCache = new java.util.HashMap<String, Boolean>();

    static void setClassIndex(List<ByteCodeClass> allClasses) {
        classNeedsInitCache.clear();
        classClinitSuspendCache.clear();
        if (allClasses == null) {
            classIndex = null;
            referencedStaticFields = null;
            return;
        }
        HashMap<String, ByteCodeClass> index = new HashMap<String, ByteCodeClass>();
        for (ByteCodeClass c : allClasses) {
            if (c != null && c.getClsName() != null) {
                index.put(c.getClsName(), c);
            }
        }
        classIndex = index;
        // Scan every reachable method's bytecode for field ops and
        // record the (owner, fieldName) pairs each one touches. The
        // class-def emitter consults the resulting sets to omit
        // static / instance field entries nobody references. A
        // field that's only WRITTEN (by its declaring ``<clinit>``
        // or a constructor) but never READ is still considered
        // referenced — the write itself is retained, and ripping
        // the field out of the metadata would break that assignment
        // at runtime.
        //
        // Instance fields get a small walk-up-the-hierarchy step
        // too: a subclass access ``GETFIELD <subclass>.field``
        // resolves to the field's declaring ancestor. Instead of
        // doing the resolve here at collect time (which would
        // duplicate logic from ``resolveFieldOwner``), we populate
        // the set with the raw declared owner AND every ancestor
        // that has a field by the same name. Over-approximation is
        // safe: we never accidentally drop a referenced field.
        // Monomorphic-devirtualization map must be computed BEFORE the
        // dispatch-reference scan so that scan can skip ids that will be
        // devirtualized (and thus need no m: entry / dispatch-id string).
        monomorphicSuspending = new java.util.HashMap<String, Boolean>();
        java.util.Map<String, String> monoDispatch = computeMonomorphicDispatch(allClasses, index);
        monomorphicDispatch = monoDispatch;

        java.util.Set<String> fieldRefs = new java.util.HashSet<String>();
        java.util.Set<String> instanceRefs = new java.util.HashSet<String>();
        java.util.Set<String> dispatchRefs = new java.util.HashSet<String>();
        for (ByteCodeClass c : allClasses) {
            if (c == null) continue;
            for (BytecodeMethod m : c.getMethods()) {
                if (m == null || m.isEliminated()) continue;
                List<Instruction> insns = m.getInstructions();
                if (insns == null) continue;
                for (Instruction instr : insns) {
                    if (instr instanceof com.codename1.tools.translator.bytecodes.Invoke) {
                        int op = instr.getOpcode();
                        if (op == Opcodes.INVOKEVIRTUAL || op == Opcodes.INVOKEINTERFACE) {
                            com.codename1.tools.translator.bytecodes.Invoke inv =
                                    (com.codename1.tools.translator.bytecodes.Invoke) instr;
                            String did = JavascriptNameUtil.dispatchMethodIdentifier(inv.getName(), inv.getDesc());
                            // A monomorphic id is devirtualized at every call
                            // site (direct ``_dv*`` / ``_dw*`` call), so it
                            // never participates in runtime virtual dispatch
                            // and needs no m: entry. Leaving it out of
                            // dispatchRefs is what prunes the entry + drops
                            // the dispatch-id string.
                            if (!monoDispatch.containsKey(did)) {
                                dispatchRefs.add(did);
                            }
                        }
                    }
                    if (instr instanceof com.codename1.tools.translator.bytecodes.Field) {
                        int op = instr.getOpcode();
                        com.codename1.tools.translator.bytecodes.Field f =
                                (com.codename1.tools.translator.bytecodes.Field) instr;
                        String owner = JavascriptNameUtil.sanitizeClassName(f.getOwner());
                        String name = f.getFieldName();
                        if (op == Opcodes.GETSTATIC || op == Opcodes.PUTSTATIC) {
                            fieldRefs.add(owner + "\0" + name);
                        } else if (op == Opcodes.GETFIELD || op == Opcodes.PUTFIELD) {
                            // Walk declared owner + every superclass /
                            // interface that declares a field by this
                            // name. Keeps the reference alive on the
                            // actual declaring class even when the
                            // access uses a subclass owner.
                            String current = owner;
                            while (current != null) {
                                instanceRefs.add(current + "\0" + name);
                                ByteCodeClass currentCls = index.get(current);
                                if (currentCls == null) break;
                                String base = currentCls.getBaseClass();
                                current = base == null ? null : JavascriptNameUtil.sanitizeClassName(base);
                            }
                        }
                    }
                }
            }
        }
        // JSO bridge methods are dispatched from the host (JS) at
        // runtime, NOT via INVOKEVIRTUAL / INVOKEINTERFACE in the
        // bundle — the worker yields a host-bridge call, the host
        // looks up the dispatch id on the receiver wrapper's m: map,
        // and round-trips back through ``worker-callback``. The scan
        // above only sees bytecode-visible call sites, so SAM impls
        // like ``LocalForage$1.callback`` would be skipped by
        // ``appendPrimaryRegistration`` (which gates the m: entry on
        // ``referencedDispatchIds``) even though RTA un-elimination
        // kept the function body alive. Without the m: entry the
        // host-side dispatch lookup misses and the calling Java
        // thread deadlocks on the corresponding wait/notify pair.
        // Tag every method on a JSO bridge type as referenced so the
        // entry survives. TimerHandler and AnimationFrameCallback are also
        // host-dispatched @JSFunctor interfaces rather than JSObject
        // subtypes; retain their SAM slots for timers and requestAnimationFrame.
        for (ByteCodeClass c : allClasses) {
            if (c == null || (!isJsoBridgeType(c, index)
                    && !"com_codename1_html5_js_browser_TimerHandler".equals(c.getClsName())
                    && !"com_codename1_html5_js_browser_AnimationFrameCallback".equals(c.getClsName()))) continue;
            for (BytecodeMethod m : c.getMethods()) {
                if (m == null || m.isStatic()) continue;
                String name = m.getMethodName();
                String desc = m.getSignature();
                if (name == null || desc == null) continue;
                if ("__INIT__".equals(name) || "__CLINIT__".equals(name)) continue;
                dispatchRefs.add(JavascriptNameUtil.dispatchMethodIdentifier(name, desc));
            }
        }
        referencedStaticFields = fieldRefs;
        referencedInstanceFields = instanceRefs;
        referencedDispatchIds = dispatchRefs;
        if (JavascriptOpenWorld.isEnabled() || JavascriptIncremental.isActive()) {
            // Code translated later reads fields and dispatches ids nothing here does:
            // emit every entry (null = no filtering).
            referencedStaticFields = null;
            referencedInstanceFields = null;
            referencedDispatchIds = null;
        }
        if (System.getProperty("parparvm.js.devirtdiag") != null) {
            emitDevirtDiagnostics(allClasses, index);
        }
    }

    /**
     * Build the dispatch-id -> single-impl-function map (see
     * {@link #monomorphicDispatch}). A dispatch id qualifies iff it has
     * exactly one concrete (non-abstract, non-native, non-eliminated)
     * instance-method body across all surviving classes, and that body
     * is not on a JSO-bridge type. Native / JSO impls force the id
     * out (host-bound / host-dispatched). Returns an empty map when the
     * kill switch ``-Dparparvm.js.devirt.off`` is set.
     */
    private static java.util.Map<String, String> computeMonomorphicDispatch(
            List<ByteCodeClass> allClasses, Map<String, ByteCodeClass> index) {
        java.util.Map<String, Boolean> suspendingByDispatchId = monomorphicSuspending;
        java.util.Map<String, String> result = new java.util.HashMap<String, String>();
        // "Declared exactly once program-wide" is unknowable when more of the program
        // arrives later (open world), or when most of it is not in view (incremental).
        if (System.getProperty("parparvm.js.devirt.off") != null || JavascriptOpenWorld.isEnabled()
                || JavascriptIncremental.isActive()) {
            return result;
        }
        // Soundness requires the "declared exactly once program-wide"
        // rule, NOT merely "one surviving concrete body". A subclass
        // override that RTA pruned (because it judged the override
        // unreachable) leaves a single concrete body behind, but an
        // instance of that subclass still dispatches the inherited /
        // base body at runtime -- so counting only non-eliminated
        // concrete methods can wrongly call the base impl on a subtype
        // receiver (observed: a devirtualized hasFocus()/predicate
        // returning the wrong value steered Component.getStyle() down a
        // null-returning branch -> NPE in getInnerHeight). So count
        // EVERY declaration of a name+desc across ALL classes
        // (concrete, abstract, native, eliminated, interface); a
        // dispatch id is devirtualizable only when its signature is
        // declared in exactly one class, and that one declaration is a
        // concrete non-native non-JSO instance method.
        java.util.Map<String, Integer> declCount = new java.util.HashMap<String, Integer>();
        for (ByteCodeClass c : allClasses) {
            if (c == null) continue;
            for (BytecodeMethod m : c.getMethods()) {
                if (m == null || m.isStatic() || m.isConstructor()) continue;
                String name = m.getMethodName();
                String desc = m.getSignature();
                if (name == null || desc == null) continue;
                if ("__INIT__".equals(name) || "__CLINIT__".equals(name)) continue;
                String did = JavascriptNameUtil.dispatchMethodIdentifier(name, desc);
                Integer cur = declCount.get(did);
                declCount.put(did, cur == null ? 1 : cur + 1);
            }
        }
        for (ByteCodeClass c : allClasses) {
            if (c == null) continue;
            boolean jso = isJsoBridgeType(c, index);
            for (BytecodeMethod m : c.getMethods()) {
                if (m == null || m.isEliminated() || m.isStatic() || m.isAbstract()
                        || m.isConstructor() || m.isNative()) {
                    continue;
                }
                if (jso) continue;
                String name = m.getMethodName();
                String desc = m.getSignature();
                if (name == null || desc == null) continue;
                if ("__INIT__".equals(name) || "__CLINIT__".equals(name)) continue;
                String did = JavascriptNameUtil.dispatchMethodIdentifier(name, desc);
                Integer total = declCount.get(did);
                if (total != null && total == 1) {
                    result.put(did, jsMethodIdentifier(c, m));
                    suspendingByDispatchId.put(did, Boolean.valueOf(m.isJavascriptSuspending()));
                }
            }
        }
        // Host-dispatched methods must keep their m: entry: the JS bridge
        // (port.js / runtime) resolves them via
        // ``jvm.resolveVirtual(recv.__class, dispatchId)`` or
        // ``classDef.methods[id]`` -- NOT by an in-bundle INVOKEVIRTUAL --
        // so pruning the entry breaks host dispatch ("Missing virtual
        // method ... on ..."). Exclude every dispatch id the bridge
        // references, either as a literal ``cn1_s_*`` string or derived
        // from a referenced full ``cn1_<class>_<method>_<sig>`` id (strip
        // the longest matching class prefix, mirroring the runtime's
        // overrideMethodMaps). The screenshot-runner callbacks
        // (Cn1ssDeviceRunner.awaitTestCompletion / finalizeTest), event
        // handlers, toString/getMessage etc. all flow through here.
        java.util.Set<String> bridge = JavascriptBundleWriter.collectBridgeReferencedCn1Tokens();
        for (String t : bridge) {
            if (t == null) continue;
            if (t.startsWith("cn1_s_")) {
                result.remove(t);
            } else if (t.startsWith("cn1_")) {
                String stripped = t.endsWith("__impl") ? t.substring(0, t.length() - 6) : t;
                String best = null;
                for (String clsName : index.keySet()) {
                    String prefix = "cn1_" + clsName + "_";
                    if (stripped.startsWith(prefix)
                            && (best == null || clsName.length() > best.length())) {
                        best = clsName;
                    }
                }
                if (best != null) {
                    result.remove("cn1_s_" + stripped.substring(("cn1_" + best + "_").length()));
                }
            }
        }
        return result;
    }

    /**
     * One-shot sizing diagnostic (``-Dparparvm.js.devirtdiag``) for the
     * two architecture-preserving density levers. Prints, to stderr:
     * (1) virtual call sites whose dispatch-id has exactly one concrete
     * surviving implementation across the whole program -- the
     * monomorphic-devirtualization-eligible sites, which could drop the
     * runtime ``_v*(t,"id")`` resolution and (when no polymorphic use
     * remains) the dispatch-id string from the table; (2) trivial
     * synchronous method bodies (field getter / setter / const return)
     * -- inline candidates that would remove the whole function def plus
     * its call ceremony. Cost: a tally pass; emits nothing unless the
     * property is set.
     */
    private static void emitDevirtDiagnostics(List<ByteCodeClass> allClasses, Map<String, ByteCodeClass> index) {
        // concrete-impl count per dispatch-id (name+desc), and virtual
        // call-site count per dispatch-id.
        java.util.Map<String, Integer> implCount = new java.util.HashMap<String, Integer>();
        java.util.Map<String, Integer> callSites = new java.util.HashMap<String, Integer>();
        int virtualCallSites = 0;
        int trivialGetters = 0, trivialSetters = 0, trivialConst = 0;
        long trivialBytesEst = 0;
        for (ByteCodeClass c : allClasses) {
            if (c == null) continue;
            for (BytecodeMethod m : c.getMethods()) {
                if (m == null || m.isEliminated()) continue;
                String name = m.getMethodName();
                String desc = m.getSignature();
                if (name != null && desc != null
                        && !"__INIT__".equals(name) && !"__CLINIT__".equals(name)
                        && !m.isStatic()) {
                    String did = JavascriptNameUtil.dispatchMethodIdentifier(name, desc);
                    Integer cur = implCount.get(did);
                    implCount.put(did, cur == null ? 1 : cur + 1);
                }
                List<Instruction> insns = m.getInstructions();
                if (insns == null) continue;
                int kind = trivialBodyKind(insns);
                if (kind == 1) { trivialGetters++; trivialBytesEst += 40; }
                else if (kind == 2) { trivialSetters++; trivialBytesEst += 45; }
                else if (kind == 3) { trivialConst++; trivialBytesEst += 30; }
                for (Instruction instr : insns) {
                    if (instr instanceof com.codename1.tools.translator.bytecodes.Invoke) {
                        int op = instr.getOpcode();
                        if (op == Opcodes.INVOKEVIRTUAL || op == Opcodes.INVOKEINTERFACE) {
                            com.codename1.tools.translator.bytecodes.Invoke inv =
                                    (com.codename1.tools.translator.bytecodes.Invoke) instr;
                            String did = JavascriptNameUtil.dispatchMethodIdentifier(inv.getName(), inv.getDesc());
                            Integer cur = callSites.get(did);
                            callSites.put(did, cur == null ? 1 : cur + 1);
                            virtualCallSites++;
                        }
                    }
                }
            }
        }
        int monoSites = 0, monoDispatchIds = 0;
        for (java.util.Map.Entry<String, Integer> e : callSites.entrySet()) {
            Integer impls = implCount.get(e.getKey());
            if (impls != null && impls == 1) {
                monoSites += e.getValue();
                monoDispatchIds++;
            }
        }
        System.err.println("[devirtdiag] virtual call sites total=" + virtualCallSites
                + " monomorphic-eligible=" + monoSites
                + " (over " + monoDispatchIds + " single-impl dispatch-ids)");
        System.err.println("[devirtdiag] inline candidates: getters=" + trivialGetters
                + " setters=" + trivialSetters + " const=" + trivialConst
                + " ~" + (trivialBytesEst / 1024) + "KB of trivial bodies");
    }

    /** 0=not trivial, 1=getter (ALOAD0;GETFIELD;xRETURN), 2=setter, 3=const return. */
    private static int trivialBodyKind(List<Instruction> insns) {
        java.util.List<Instruction> ops = new java.util.ArrayList<Instruction>();
        for (Instruction i : insns) {
            if (i instanceof com.codename1.tools.translator.bytecodes.LabelInstruction
                    || i instanceof com.codename1.tools.translator.bytecodes.LineNumber
                    || i instanceof com.codename1.tools.translator.bytecodes.LocalVariable) {
                continue;
            }
            ops.add(i);
        }
        if (ops.size() == 3
                && isVarOp(ops.get(0), Opcodes.ALOAD)
                && ops.get(1) instanceof com.codename1.tools.translator.bytecodes.Field
                && ops.get(1).getOpcode() == Opcodes.GETFIELD
                && isReturn(ops.get(2))) {
            return 1;
        }
        if (ops.size() == 4
                && isVarOp(ops.get(0), Opcodes.ALOAD)
                && (ops.get(1) instanceof com.codename1.tools.translator.bytecodes.VarOp)
                && ops.get(2) instanceof com.codename1.tools.translator.bytecodes.Field
                && ops.get(2).getOpcode() == Opcodes.PUTFIELD
                && ops.get(3).getOpcode() == Opcodes.RETURN) {
            return 2;
        }
        if (ops.size() == 2 && isReturn(ops.get(1))) {
            int op0 = ops.get(0).getOpcode();
            if (op0 == Opcodes.ACONST_NULL || (op0 >= Opcodes.ICONST_M1 && op0 <= Opcodes.DCONST_1)
                    || ops.get(0) instanceof com.codename1.tools.translator.bytecodes.Ldc) {
                return 3;
            }
        }
        return 0;
    }

    private static boolean isVarOp(Instruction i, int opcode) {
        return i instanceof com.codename1.tools.translator.bytecodes.VarOp && i.getOpcode() == opcode;
    }

    private static boolean isReturn(Instruction i) {
        int op = i.getOpcode();
        return op == Opcodes.IRETURN || op == Opcodes.LRETURN || op == Opcodes.FRETURN
                || op == Opcodes.DRETURN || op == Opcodes.ARETURN;
    }

    /**
     * True if {@code cls}'s ancestry contains
     * ``com_codename1_html5_js_JSObject`` (transitively via
     * baseClass / interfaces). Mirrors the same walk
     * ``JavascriptReachability.isJsoBridgeType`` /
     * ``JavascriptBundleWriter.isJsoBridgeClass`` use; here we
     * consult the local class index so we can flag every method on
     * a JSO bridge type as runtime-referenced (the host invokes them
     * via the JSO bridge, not via bytecode visible to the
     * INVOKEVIRTUAL / INVOKEINTERFACE scan above).
     */
    /// The method's fused StringBuilder instructions, or null unless EVERY one of them
    /// is in the body being emitted: a site fused at one instruction and not at the
    /// next would hand a box to a real StringBuilder call.
    private static Map<Instruction, Integer> presentBuilderFusion(BytecodeMethod method, List<Instruction> instructions) {
        Map<Instruction, Integer> fusion = method.getJsBuilderFusion();
        if (fusion == null) {
            return null;
        }
        int present = 0;
        for (Instruction instruction : instructions) {
            if (fusion.containsKey(instruction)) {
                present++;
            }
        }
        return present == fusion.size() ? fusion : null;
    }

    /// {@code sN} or {@code lN}: a name that can be read twice with no effect.
    private static boolean isSlotOrLocal(String expression) {
        if (expression.length() < 2 || (expression.charAt(0) != 's' && expression.charAt(0) != 'l')) {
            return false;
        }
        for (int i = 1; i < expression.length(); i++) {
            if (!Character.isDigit(expression.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /// A call on a fused StringBuilder (JavascriptBuilderFusion): the box's text is
    /// a JavaScript string, and every alias of the builder is the same box.
    private static boolean appendFusedBuilderInvoke(StringBuilder out, int kind, StraightLineContext ctx) {
        switch (kind) {
            case JavascriptBuilderFusion.INIT_EMPTY:
                ctx.pop();
                return true;
            case JavascriptBuilderFusion.INIT_STRING: {
                String text = ctx.pop();
                String box = ctx.pop();
                out.append(ctx.flushPendingFieldReads());
                // new StringBuilder(null) throws, as text.length() does in the Java constructor.
                out.append("  ").append(box).append(".__sbv = jvm.toNativeString(_nn(").append(text).append("));\n");
                return true;
            }
            case JavascriptBuilderFusion.TO_STRING: {
                String box = ctx.pop();
                out.append("  ").append(ctx.push("jvm.newJavaString(" + box + ".__sbv)")).append(";\n");
                return true;
            }
            case JavascriptBuilderFusion.LENGTH: {
                String box = ctx.pop();
                out.append("  ").append(ctx.push(box + ".__sbv.length")).append(";\n");
                return true;
            }
            default:
                break;
        }
        String value = ctx.pop();
        String box = ctx.pop();
        String text;
        switch (kind) {
            case JavascriptBuilderFusion.APPEND_STRING:
                // null appends "null". A String holding its native text is read
                // directly: the call costs stringBuilding 8%.
                text = isSlotOrLocal(value)
                        ? "(" + value + " != null && " + value + ".__nativeString != null ? " + value
                                + ".__nativeString : jvm.toNativeString(" + value + "))"
                        : "jvm.toNativeString(" + value + ")";
                break;
            case JavascriptBuilderFusion.APPEND_INT:
                text = "(" + value + " | 0)";
                break;
            case JavascriptBuilderFusion.APPEND_CHAR:
                text = "String.fromCharCode(" + value + ")";
                break;
            case JavascriptBuilderFusion.APPEND_BOOLEAN:
                text = "(" + value + " ? \"true\" : \"false\")";
                break;
            case JavascriptBuilderFusion.APPEND_LONG:
                text = "_LtoStr(" + value + ")";
                break;
            default:
                throw new IllegalStateException("Unknown fused StringBuilder call " + kind);
        }
        out.append(ctx.flushPendingFieldReads());
        out.append("  ").append(box).append(".__sbv += ").append(text).append(";\n");
        // append returns its receiver.
        out.append("  ").append(ctx.push(box)).append(";\n");
        return true;
    }

    private static volatile java.util.Set<String> bridgeNamedTokens;

    /// Every cn1_ token the runtime and bridge JavaScript names: methods it binds or
    /// calls, fields it reads and writes.
    private static java.util.Set<String> bridgeNamedTokens() {
        java.util.Set<String> named = bridgeNamedTokens;
        if (named == null) {
            named = new java.util.HashSet<String>(JavascriptBundleWriter.collectBridgeReferencedCn1Tokens());
            bridgeNamedTokens = named;
        }
        return named;
    }

    /// The field access a call can be replaced with on this target, or null. On top of
    /// the C backend's proof: never a method the runtime or bridge JS names (bindNative
    /// can replace its body, or the host looks it up), never on a JSObject bridge type,
    /// and a static fold only when the field lives in the method's own class, so the
    /// call's class initialization is the field read's.
    static Field jsInlinableFieldAccess(Invoke invoke) {
        Field f = invoke.asInlinableFieldAccess();
        if (f == null) {
            return null;
        }
        Map<String, ByteCodeClass> idx = classIndex;
        if (idx == null) {
            return null;
        }
        String owner = JavascriptNameUtil.sanitizeClassName(invoke.getOwner());
        ByteCodeClass ownerCls = idx.get(owner);
        if (ownerCls == null || isJsoBridgeType(ownerCls, idx)) {
            return null;
        }
        if (f.getOpcode() == Opcodes.GETSTATIC
                && !owner.equals(JavascriptNameUtil.sanitizeClassName(f.getOwner()))) {
            return null;
        }
        java.util.Set<String> named = bridgeNamedTokens();
        String did = JavascriptNameUtil.dispatchMethodIdentifier(invoke.getName(), invoke.getDesc());
        if (named.contains(did)) {
            return null;
        }
        for (ByteCodeClass c = ownerCls; c != null; c = c.getBaseClassObject()) {
            String id = JavascriptNameUtil.methodIdentifier(c.getClsName(), invoke.getName(), invoke.getDesc());
            if (named.contains(id) || named.contains(id + "__impl")
                    || NATIVE_METHOD_IDENTIFIERS.contains(id)) {
                return null;
            }
        }
        return f;
    }

    private static boolean isJsoBridgeType(ByteCodeClass cls, Map<String, ByteCodeClass> idx) {
        java.util.Set<String> seen = new java.util.HashSet<String>();
        java.util.Deque<ByteCodeClass> stack = new java.util.ArrayDeque<ByteCodeClass>();
        stack.push(cls);
        while (!stack.isEmpty()) {
            ByteCodeClass current = stack.pop();
            if (current == null || !seen.add(current.getClsName())) continue;
            if ("com_codename1_html5_js_JSObject".equals(current.getClsName())) return true;
            String base = current.getBaseClass();
            if (base != null) {
                ByteCodeClass baseObj = idx.get(JavascriptNameUtil.sanitizeClassName(base));
                if (baseObj != null) stack.push(baseObj);
            }
            List<String> ifaces = current.getBaseInterfaces();
            if (ifaces != null) {
                for (String iface : ifaces) {
                    ByteCodeClass ifaceObj = idx.get(JavascriptNameUtil.sanitizeClassName(iface));
                    if (ifaceObj != null) stack.push(ifaceObj);
                }
            }
        }
        return false;
    }

    /**
     * Walk up the class hierarchy rooted at the declared owner and
     * return the first non-abstract, non-eliminated method matching
     * the invoke's name + descriptor. Used by the emitter to decide
     * whether a direct (invokestatic / invokespecial) call should be
     * wrapped in ``yield*``: if the resolved target is flagged
     * synchronous, the call site emits a plain function call; if it
     * suspends, the call site emits ``yield* target(...)`` and the
     * caller is itself suspending. Returns null for virtual /
     * interface dispatches (resolution is runtime-only) and for
     * unresolvable targets (caller treats those as suspending for
     * safety — matches the conservative default on
     * {@link BytecodeMethod#isJavascriptSuspending}).
     */
    private static BytecodeMethod resolveDirectInvokeTarget(Invoke invoke) {
        int op = invoke.getOpcode();
        if (op != Opcodes.INVOKESTATIC && op != Opcodes.INVOKESPECIAL) {
            return null;
        }
        Map<String, ByteCodeClass> idx = classIndex;
        if (idx == null || invoke.getOwner() == null) {
            return null;
        }
        String name = invoke.getName();
        String normalizedName;
        if ("<init>".equals(name)) {
            normalizedName = "__INIT__";
        } else if ("<clinit>".equals(name)) {
            normalizedName = "__CLINIT__";
        } else {
            normalizedName = name;
        }
        String desc = invoke.getDesc();
        String current = JavascriptNameUtil.sanitizeClassName(invoke.getOwner());
        java.util.HashSet<String> visited = new java.util.HashSet<String>();
        while (current != null && visited.add(current)) {
            ByteCodeClass cls = idx.get(current);
            if (cls == null) {
                return null;
            }
            for (BytecodeMethod m : cls.getMethods()) {
                if (m.isEliminated() || m.isAbstract()) {
                    continue;
                }
                if (normalizedName.equals(m.getMethodName()) && desc.equals(m.getSignature())) {
                    return m;
                }
            }
            String base = cls.getBaseClass();
            current = base == null ? null : JavascriptNameUtil.sanitizeClassName(base);
        }
        // A ``super`` call can land on an INTERFACE DEFAULT METHOD: the
        // superclass chain declares nothing, and the JVM (like the runtime's
        // resolveVirtual) then searches the interfaces. Walking only the
        // extends chain returned null here, and a null direct target is
        // treated as suspending -- so the emitter wrote ``yield*`` in front of
        // a default method that is emitted as a plain function, which is
        // exactly "yield* ... is not iterable". Harmless while every default
        // was suspending anyway; live the moment call sites resolve against
        // their receiver.
        BytecodeMethod viaInterface = resolveThroughInterfaces(idx,
                JavascriptNameUtil.sanitizeClassName(invoke.getOwner()), normalizedName, desc);
        if (viaInterface != null) {
            return viaInterface;
        }
        return null;
    }

    /**
     * Breadth-first search of the interface hierarchy above {@code owner} for
     * a concrete (default) {@code name + desc}, mirroring the order
     * {@code jvm.resolveVirtual} uses: superclasses first, then interfaces.
     */
    private static BytecodeMethod resolveThroughInterfaces(Map<String, ByteCodeClass> idx,
            String owner, String name, String desc) {
        java.util.ArrayDeque<String> pending = new java.util.ArrayDeque<String>();
        java.util.HashSet<String> seen = new java.util.HashSet<String>();
        String current = owner;
        while (current != null && seen.add(current)) {
            ByteCodeClass cls = idx.get(current);
            if (cls == null) {
                break;
            }
            if (cls.getBaseInterfaces() != null) {
                for (String iface : cls.getBaseInterfaces()) {
                    pending.add(JavascriptNameUtil.sanitizeClassName(iface));
                }
            }
            String base = cls.getBaseClass();
            current = base == null ? null : JavascriptNameUtil.sanitizeClassName(base);
        }
        java.util.HashSet<String> visitedIfaces = new java.util.HashSet<String>();
        while (!pending.isEmpty()) {
            String ifaceName = pending.poll();
            if (ifaceName == null || !visitedIfaces.add(ifaceName)) {
                continue;
            }
            ByteCodeClass iface = idx.get(ifaceName);
            if (iface == null) {
                continue;
            }
            for (BytecodeMethod m : iface.getMethods()) {
                if (m.isEliminated() || m.isAbstract()) {
                    continue;
                }
                if (name.equals(m.getMethodName()) && desc.equals(m.getSignature())) {
                    return m;
                }
            }
            if (iface.getBaseInterfaces() != null) {
                for (String up : iface.getBaseInterfaces()) {
                    pending.add(JavascriptNameUtil.sanitizeClassName(up));
                }
            }
        }
        return null;
    }

    /**
     * True when a {@code synchronized} method must emit its (yielding)
     * monitor enter/exit. A synchronized method only needs the monitor
     * when it is actually classified suspending: the JS suspension
     * analysis seeds {@code synchronized} as suspending by default, but
     * may clear a method to synchronous when its monitor is provably
     * uncontended (single-threaded green-thread model: the body never
     * yields while holding the monitor, so it runs atomically and no
     * other thread can be holding the lock). A cleared method is emitted
     * as a plain {@code function} that runs straight through, so its
     * monitor is redundant -- skip it rather than emit a {@code yield*}
     * that a non-generator cannot perform.
     */
    private static boolean emitsMonitor(BytecodeMethod method) {
        return method.isSynchronizedMethod() && method.isJavascriptSuspending();
    }

    /// The monitor enter for the method being emitted. Only a generator emits one
    /// (a monitor makes its method suspending), and it parks on a contended
    /// monitor with ``yield* _me``.
    private static String monitorEnterCall(String target) {
        return "yield* _me(" + target + ")";
    }

    /**
     * True when the given invoke's callee is (or must be conservatively
     * treated as) suspending. Virtual / interface dispatches go through
     * {@code cn1_iv*} which is a generator, so they are always
     * suspending from the emitter's perspective. Unresolved direct
     * dispatches default to suspending as a safety net — the
     * {@link BytecodeMethod#isJavascriptSuspending} flag itself
     * defaults to {@code true} for the same reason.
     */
    /**
     * Whether a call site that has been DEVIRTUALIZED to {@code dispatchId}
     * must be emitted suspending.
     *
     * Follows the single implementation rather than the signature: ``_dv*``
     * calls that implementation directly, so a signature-wide "suspending"
     * would put ``yield*`` in front of a plain function.
     */
    /// A virtual call site's direct target, as {function id, "1" if it suspends}, or null.
    ///
    /// monomorphicDispatch only devirtualizes a signature declared ONCE in the whole
    /// program, which almost nothing is: Integer.intValue() shares its signature with
    /// every Number, HashMap.get(Object) with every Map. Every such call went through
    /// cn1_ivResolve -- a methods-map probe per call -- even where the receiver's type
    /// leaves one possible body: a final class, or a cone in which RTA sees one
    /// instantiated implementation. This asks the suspension analysis's own dispatch
    /// model for that body (DispatchModel.directTarget), so the direct call and the
    /// site's classification come from one answer. The m: entry stays: only
    /// monomorphicDispatch prunes it, and the bridge can still dispatch through it.
    /// Kill switch: -Dparparvm.js.sitedevirt.off.
    private static String[] siteDirectTarget(Invoke invoke, String receiver) {
        if (invoke == null || System.getProperty("parparvm.js.sitedevirt.off") != null) {
            return null;
        }
        JavascriptSuspensionAnalysis.DispatchModel model = JavascriptSuspensionAnalysis.exportedDispatchModel;
        Map<String, ByteCodeClass> idx = classIndex;
        if (model == null || idx == null) {
            return null;
        }
        BytecodeMethod m = null;
        String exactOwner = exactLocalType(receiver);
        if (exactOwner != null) {
            m = model.exactTarget(exactOwner, invoke.getName(), invoke.getDesc());
            // The site was classified from the declared type's cone, which holds this
            // body; a generator body at a site classified synchronous would need a drive.
            if (m != null && m.isJavascriptSuspending() && !isInvokeSuspending(invoke)) {
                m = null;
            }
        }
        if (m == null) {
            m = model.directTarget(invoke.getOwner(), invoke.getName(), invoke.getDesc());
            // Type flow can classify the site synchronous where the cone's one body is
            // a generator (the body is unreachable from here); a direct call would then
            // hand back the raw generator, so leave it to the driving dispatcher.
            if (m != null && m.isJavascriptSuspending() && !isInvokeSuspending(invoke)) {
                m = null;
            }
        }
        if (m == null) {
            return null;
        }
        ByteCodeClass c = idx.get(m.getClsName());
        if (c == null || isJsoBridgeType(c, idx)) {
            return null;
        }
        return new String[]{jsMethodIdentifier(c, m), m.isJavascriptSuspending() ? "1" : "0"};
    }

    private static boolean isDevirtualizedInvokeSuspending(String dispatchId, boolean signatureAnswer) {
        java.util.Map<String, Boolean> known = monomorphicSuspending;
        if (known == null) {
            return signatureAnswer;
        }
        Boolean target = known.get(dispatchId);
        return target == null ? signatureAnswer : target.booleanValue();
    }

    /// A direct call from a generator to a detached method (see
    /// `appendDetachedMethod`) runs its body in place with `yield*`, so a
    /// thread that can wait still waits; only a synchronous caller detaches.
    private static boolean isDetachedBodyCall(Invoke invoke) {
        if (!currentEmissionMethodSuspending) {
            return false;
        }
        BytecodeMethod m;
        if (invoke.getOpcode() == Opcodes.INVOKESPECIAL) {
            m = resolveDirectInvokeTarget(invoke);
        } else if (invoke.getOpcode() == Opcodes.INVOKEVIRTUAL) {
            // javac 11+ calls a private method with invokevirtual (nestmates);
            // it still has exactly one target, so it is called directly here.
            m = privateTarget(invoke);
        } else {
            return false;
        }
        return m != null && m.isJavascriptDetachedBody() && !m.isJavascriptSuspending();
    }

    private static BytecodeMethod privateTarget(Invoke invoke) {
        Map<String, ByteCodeClass> idx = classIndex;
        ByteCodeClass cls = idx == null || invoke.getOwner() == null ? null
                : idx.get(JavascriptNameUtil.sanitizeClassName(invoke.getOwner()));
        if (cls == null) {
            return null;
        }
        for (BytecodeMethod m : cls.getMethods()) {
            if (m.isPrivate() && !m.isStatic() && !m.isEliminated()
                    && invoke.getName().equals(m.getMethodName()) && invoke.getDesc().equals(m.getSignature())) {
                return m;
            }
        }
        return null;
    }

    private static boolean isInvokeSuspending(Invoke invoke) {
        int op = invoke.getOpcode();
        if (op == Opcodes.INVOKEVIRTUAL || op == Opcodes.INVOKEINTERFACE) {
            // Ask the analysis about THIS call site, receiver type included.
            // Keying on the bare signature -- which is what this did, and what
            // the whole JS backend still does for its runtime dispatch ids --
            // means one blocking ``run()V`` anywhere makes every ``run()V``
            // call site in the program a suspension point.
            //
            // The answer MUST match the one the analysis used when it decided
            // whether the ENCLOSING method is a generator, so both sides go
            // through the same DispatchModel rather than reimplementing the
            // rule; a ``yield*`` emitted into a plain ``function`` is a JS
            // SyntaxError, not a subtle mistake.
            JavascriptSuspensionAnalysis.DispatchModel model =
                    JavascriptSuspensionAnalysis.exportedDispatchModel;
            if (model != null) {
                return model.isDispatchSuspending(invoke);
            }
            // Analysis disabled (-Dparparvm.js.suspension.off): unchanged
            // historical behaviour.
            java.util.Set<String> suspendingSigs = JavascriptSuspensionAnalysis.exportedSuspendingSigs;
            if (suspendingSigs == null) {
                return true;
            }
            String sig = invoke.getName() + invoke.getDesc();
            return suspendingSigs.contains(sig);
        }
        // Direct calls go through the analysis's resolver too. Resolving them
        // here independently is what let a ``super`` call to an interface
        // default be "suspending" at the call site and synchronous in the
        // method containing it -- a ``yield*`` inside a plain ``function``,
        // i.e. ``ReferenceError: yield is not defined``.
        JavascriptSuspensionAnalysis.DispatchModel direct =
                JavascriptSuspensionAnalysis.exportedDispatchModel;
        if (direct != null) {
            return direct.isDirectSuspending(invoke.getOwner(), invoke.getName(), invoke.getDesc());
        }
        BytecodeMethod target = resolveDirectInvokeTarget(invoke);
        return target == null || target.isJavascriptSuspending();
    }

    private static String resolveFieldOwner(String owner, String fieldName) {
        Map<String, ByteCodeClass> idx = classIndex;
        if (idx == null || owner == null || fieldName == null) {
            return owner;
        }
        // ByteCodeClass stores names in the translator's sanitized form
        // (underscored), but callers may hand us either the sanitized
        // name or the raw JVM-style ``java/util/HashMap``. Normalise to
        // the sanitized form before every lookup, and also apply the
        // same normalisation when following ``getBaseClass()`` — it
        // returns the JVM-style reference the class reader saw.
        String current = JavascriptNameUtil.sanitizeClassName(owner);
        while (current != null) {
            ByteCodeClass cls = idx.get(current);
            if (cls == null) {
                return current;
            }
            for (ByteCodeField f : cls.getFields()) {
                if (!f.isStaticField() && fieldName.equals(f.getFieldName())) {
                    return current;
                }
            }
            String base = cls.getBaseClass();
            current = base == null ? null : JavascriptNameUtil.sanitizeClassName(base);
        }
        return JavascriptNameUtil.sanitizeClassName(owner);
    }

    /**
     * Resolves the bytecode Fieldref owner of a STATIC field to the
     * class/interface that actually DECLARES it, mirroring JVM field
     * resolution (JVMS 5.4.3.2): search the named class, then its
     * superinterfaces, then its superclass, recursively. Required because
     * static fields are stored in {@code _S[<declaringClass>]} and their
     * {@code <clinit>} is keyed on the declaring class, while javac is free to
     * name any subtype through which the field is accessed as the Fieldref
     * owner (e.g. {@code DeflaterEngine.COMPR_FUNC} for {@code COMPR_FUNC}
     * declared on the interface {@code DeflaterConstants}). Falls back to the
     * sanitized raw owner when the field can't be located (unknown class, or
     * a runtime-only field), preserving prior behaviour.
     */
    private static String resolveStaticFieldOwner(String owner, String fieldName) {
        return resolveStaticFieldOwner(owner, fieldName, classIndex);
    }

    /**
     * As {@link #resolveStaticFieldOwner(String, String)}, but with the class
     * lookup supplied. {@code classIndex} is only populated at EMIT time (see
     * {@link #setClassIndex}), so {@link JavascriptSuspensionAnalysis} -- which
     * runs before it and has to reach the same answer -- passes its own index.
     */
    static String resolveStaticFieldOwner(String owner, String fieldName, Map<String, ByteCodeClass> idx) {
        return JavascriptNameUtil.resolveStaticFieldOwner(owner, fieldName, idx);
    }

    /**
     * True when {@code _I(className)} (ensureClassInitialized) can have any
     * observable effect: the class or one of its supertypes (superclass or a
     * transitive superinterface) has an explicit {@code <clinit>} or deferred
     * static-field initialization. When false the guard is pure overhead — the
     * runtime helper walks the hierarchy, finds no clinit, and returns — so the
     * emitter can omit it entirely. This mirrors TeaVM, which only guards
     * init-bearing classes (a hellocodenameone build emits ~90 guards; ParparVM
     * emitted ~8900 because it guarded unconditionally). Over-approximates
     * (returns {@code true}) for unknown classes / hierarchy cycles so a needed
     * guard is never dropped; static fields themselves are default-initialised
     * at {@code defineClass} time, so a clinit-less class is safe to read
     * without a guard.
     */
    private static boolean classNeedsInitialization(String className) {
        Map<String, ByteCodeClass> idx = classIndex;
        if (className == null || idx == null) {
            return true;
        }
        String start = JavascriptNameUtil.sanitizeClassName(className);
        Boolean cached = classNeedsInitCache.get(start);
        if (cached != null) {
            return cached;
        }
        boolean needs = false;
        java.util.Set<String> seen = new java.util.HashSet<String>();
        java.util.Deque<String> stack = new java.util.ArrayDeque<String>();
        stack.push(start);
        while (!stack.isEmpty()) {
            String cur = stack.pop();
            if (cur == null || !seen.add(cur)) {
                continue;
            }
            ByteCodeClass cls = idx.get(cur);
            if (cls == null) {
                needs = true;            // unknown class -> keep the guard
                break;
            }
            if (hasExplicitClinit(cls) || hasDeferredStaticInitialization(cls)) {
                needs = true;
                break;
            }
            String base = cls.getBaseClass();
            if (base != null) {
                stack.push(JavascriptNameUtil.sanitizeClassName(base));
            }
            if (cls.getBaseInterfaces() != null) {
                for (String iface : cls.getBaseInterfaces()) {
                    stack.push(JavascriptNameUtil.sanitizeClassName(iface));
                }
            }
        }
        classNeedsInitCache.put(start, needs);
        return needs;
    }

    /**
     * True when initializing {@code className} can SUSPEND -- i.e. its
     * {@code <clinit>} (or one in its supertype chain) was emitted as a
     * generator, so driving it can produce a {@code HOST_CALL} / sleep / wait.
     *
     * <p>Class init is normally driven synchronously by {@code _I(...)}, whose
     * run-to-completion loop steps the clinit generator with
     * {@code result.next()} and DISCARDS whatever it yields. For a host call
     * that means the message is never posted and the {@code yield} resumes with
     * {@code undefined} -- which the JSO bridge turns into a Java null with no
     * error anywhere. Issue #5774 died that way: an app's {@code SystemFont}
     * clinit read a preference, {@code Window.current()} answered
     * {@code undefined}, and the NPE surfaced inside
     * {@code LocalForage.<init>} with nothing in the message to connect it back.
     *
     * <p>When this returns true the emitter uses {@code yield* _Ig("X")}
     * instead, which drives the clinit on the real trampoline.
     * {@link JavascriptSuspensionAnalysis} records the same guard as a call
     * edge into that {@code <clinit>}, so the method holding it is classified
     * suspending and the {@code yield*} is legal -- the two sides MUST agree
     * here, since a {@code yield*} inside a plain {@code function} is a
     * SyntaxError rather than a subtle bug. Keep this walk and
     * {@code JavascriptSuspensionAnalysis.addClinitEdges} identical: self,
     * superclass chain and interfaces, with the same own-class/ancestor
     * elisions.
     *
     * <p>The emitter ALSO gates on the enclosing method actually being a
     * generator, and that is what keeps the disagreement harmless rather than
     * fatal. It is a real gate, not decoration: the analysis deliberately
     * records no edge for the own-class guard in a static method's wrapper
     * (see the note in {@code propagate}), so such a method can be synchronous
     * while this walk says its clinit suspends. Emitting the plain {@code _I}
     * there is a missed optimisation; emitting {@code yield*} would not parse.
     *
     * <p>An unknown class answers {@code false}, NOT {@code true}. The
     * conservative direction here is the opposite of
     * {@link #classNeedsInitialization}: an unnecessary guard is free, but an
     * unnecessary {@code yield*} is a SyntaxError whenever the analysis --
     * which records no edge for a class it cannot see either -- left the
     * method synchronous. Nothing is lost: a clinit we cannot read is a clinit
     * we cannot prove suspends.
     */
    private static boolean classClinitCanSuspend(String className) {
        // Kill-switch shared with JavascriptSuspensionAnalysis: with the edges
        // off the analysis never escalates a method for a clinit, so the
        // emitter must not emit ``yield*`` for one either.
        if (System.getProperty("parparvm.js.clinitedge.off") != null) {
            return false;
        }
        Map<String, ByteCodeClass> idx = classIndex;
        if (className == null || idx == null) {
            return false;
        }
        String start = JavascriptNameUtil.sanitizeClassName(className);
        Boolean cached = classClinitSuspendCache.get(start);
        if (cached != null) {
            return cached;
        }
        boolean suspends = false;
        java.util.Set<String> seen = new java.util.HashSet<String>();
        java.util.Deque<String> stack = new java.util.ArrayDeque<String>();
        stack.push(start);
        while (!stack.isEmpty()) {
            String cur = stack.pop();
            if (cur == null || !seen.add(cur)) {
                continue;
            }
            ByteCodeClass cls = idx.get(cur);
            if (cls == null) {
                continue;                // unknown -> the analysis skips it too
            }
            if (hasSuspendingClinit(cls)) {
                suspends = true;
                break;
            }
            String base = cls.getBaseClass();
            if (base != null) {
                stack.push(JavascriptNameUtil.sanitizeClassName(base));
            }
            if (cls.getBaseInterfaces() != null) {
                for (String iface : cls.getBaseInterfaces()) {
                    stack.push(JavascriptNameUtil.sanitizeClassName(iface));
                }
            }
        }
        classClinitSuspendCache.put(start, suspends);
        return suspends;
    }

    /**
     * True when {@code cls} declares a {@code <clinit>} that the suspension
     * analysis classified as suspending. A class with no explicit clinit can
     * still get the synthetic one from
     * {@link #appendSyntheticClinitIfNeeded}, but that only assigns string
     * constants to static fields and can never suspend.
     */
    private static boolean hasSuspendingClinit(ByteCodeClass cls) {
        for (BytecodeMethod method : cls.getMethods()) {
            if (!method.isEliminated() && "__CLINIT__".equals(method.getMethodName())) {
                return method.isJavascriptSuspending();
            }
        }
        return false;
    }

    /**
     * Renders the class-initialization guard for {@code owner} at
     * {@code indent}, choosing the suspending form only where it is both legal
     * (the enclosing method is a generator) and needed (the clinit chain can
     * suspend). See {@link #classClinitCanSuspend}.
     */
    /**
     * The class whose {@code <clinit>} guard this instruction produces, or
     * {@code null} when it produces none. THE ONE implementation of that
     * question: the emitter places the guards and
     * {@link JavascriptSuspensionAnalysis} records each one as a call edge into
     * that clinit, and the two must name the SAME class or the analysis elides
     * an edge the emitter then emits a guard for.
     *
     * <p>Resolving the owner is the whole point. A {@code Fieldref} / static
     * {@code Methodref} may name any accessible subtype rather than the
     * declaring class -- javac writes {@code C.X} for a field {@code X} that an
     * interface {@code C} implements declares -- and the emitter resolves that
     * (see {@link #resolveStaticFieldOwner} / {@link #resolveDirectInvokeOwner})
     * because {@code _S} and the clinit are both keyed on the declaring class.
     * An analysis reading the RAW owner sees {@code C}, decides the access is
     * to the caller's own class, and drops the edge -- while the emitter guards
     * the interface. The method then stays synchronous and its guard runs on
     * the run-to-completion path, which is exactly the #5774 failure the edges
     * exist to prevent.
     *
     * @param idx class lookup; the analysis passes its own because
     *            {@code classIndex} is not populated until emit time.
     */
    static String classInitGuardOwner(Instruction instr, Map<String, ByteCodeClass> idx) {
        int op = instr.getOpcode();
        if (instr instanceof Field) {
            if (op != Opcodes.GETSTATIC && op != Opcodes.PUTSTATIC) {
                return null;
            }
            Field field = (Field) instr;
            return resolveStaticFieldOwner(field.getOwner(), field.getFieldName(), idx);
        }
        if (instr instanceof Invoke) {
            if (op != Opcodes.INVOKESTATIC) {
                return null;
            }
            // resolveDirectInvokeOwner answers null for a null owner, and
            // sanitizeClassName dereferences what it is given. Callers already
            // treat null as "no guard here", so hand them that rather than an
            // NPE out of the analysis pass.
            String invokeOwner = resolveDirectInvokeOwner((Invoke) instr);
            return invokeOwner == null ? null : JavascriptNameUtil.sanitizeClassName(invokeOwner);
        }
        if (instr instanceof TypeInstruction) {
            // NEW names a concrete class outright -- nothing to resolve -- but
            // ``_O`` initializes it through the SYNCHRONOUS driver, so the site
            // still needs the guard (and therefore the edge).
            return op == Opcodes.NEW
                    ? JavascriptNameUtil.runtimeTypeName(((TypeInstruction) instr).getTypeName())
                    : null;
        }
        return null;
    }

    private static String classInitGuard(String owner, boolean suspendingContext, String indent) {
        if (suspendingContext && classClinitCanSuspend(owner)) {
            return indent + "yield* _Ig(\"" + owner + "\");\n";
        }
        return indent + "_I(\"" + owner + "\");\n";
    }

    static String generateClassJavascript(ByteCodeClass cls, List<ByteCodeClass> allClasses) {
        // Populate the resolution index lazily on first call and keep it
        // alive for the rest of the generation pass. The size check is
        // not enough to detect a fresh translator run: when test
        // harnesses (Parser.cleanup() between fixtures) feed the same
        // total class count from a different ByteCodeClass instance
        // set, the stale index points at the previous run's classes —
        // which can be missing methods that only the new instances
        // have (e.g. javac 17+ enum ``$values()`` synthetics emitted by
        // the second compile but not the first). Rebuild whenever the
        // index doesn't already contain the EXACT class instance we're
        // about to emit, which catches both "first time" and "swapped
        // list" without iterating the full list on every call.
        if (classIndex == null || classIndex.size() != (allClasses == null ? 0 : allClasses.size())
                || (cls != null && classIndex.get(cls.getClsName()) != cls)) {
            setClassIndex(allClasses);
        }
        StringBuilder out = new StringBuilder();
        // Collects virtual-method registrations (primary + aliases) so the
        // whole class can be attached via a single ``_M("cls",{...})``
        // call at the end. Per-method ``jvm.addVirtualMethod(...)`` emits
        // were previously 62% of the bundle — ~190k call sites at ~90
        // bytes each. Batching drops each entry to ``$methodId,`` (5
        // bytes via ES2015 property shorthand) or ``$ancestorId:$fn,``
        // (~12 bytes for ancestor aliases).
        StringBuilder regs = new StringBuilder();
        StringBuilder methodsOut = new StringBuilder();
        // Emit function declarations FIRST (they hoist), then the
        // ``_Z({...})`` class def with the methods map attached
        // inline. Saves the ``,_M("cls",...)`` separate-call
        // boilerplate per class. The class def also carries the
        // clinit function name (``c:$fn``) so the old inline
        // ``jvm.classes["cls"].clinit = $fn`` assignment — which
        // ran between emission and ``_Z`` — is no longer needed.
        currentClassClinitFn = null;
        for (BytecodeMethod method : cls.getMethods()) {
            if (method.isNative() || method.isAbstract() || method.isEliminated()) {
                continue;
            }
            if (JavascriptNativeRegistry.isRuntimeDelegateTarget(cls.getClsName(), method.getMethodName())) {
                String delegateId = jsMethodIdentifier(cls, method);
                RUNTIME_DELEGATE_IDENTIFIERS.add(delegateId);
                RUNTIME_DELEGATE_IDENTIFIERS.add(delegateId + "__impl");
            }
            appendMethod(methodsOut, regs, cls, method);
        }
        for (BytecodeMethod method : cls.getMethods()) {
            if (!method.isNative() || method.isEliminated()) {
                continue;
            }
            // Record native method identifiers so the bundle-writer's identifier
            // minifier never renames them: the JS<->worker bridge overrides natives
            // by reassigning the global of their exact name (and the constructed
            // name+"__impl" static body) at runtime -- a renamed native stub would
            // bypass its override. The translator's own isNative() knowledge is the
            // authoritative source (more reliable than scanning runtime JS text).
            String nativeId = jsMethodIdentifier(cls, method);
            NATIVE_METHOD_IDENTIFIERS.add(nativeId);
            NATIVE_METHOD_IDENTIFIERS.add(nativeId + "__impl");
            if (!appendTranslatedDelegate(methodsOut, cls, method)) {
                appendNativeStubIfNeeded(methodsOut, cls, method);
            }
            if (!method.isStatic() && !method.isConstructor()) {
                String jsMethodName = jsMethodIdentifier(cls, method);
                String dispatchId = JavascriptNameUtil.dispatchMethodIdentifier(method.getMethodName(), method.getSignature());
                appendPrimaryRegistration(regs, dispatchId, jsMethodName);
            }
        }
        appendSyntheticClinitIfNeeded(methodsOut, cls);

        out.append("// ").append(cls.getClsName()).append("\n");
        out.append(methodsOut);
        appendClassRegistration(out, cls, allClasses, regs, currentClassClinitFn);
        currentClassClinitFn = null;
        return out.toString();
    }

    /**
     * Append an object-literal entry for one of this class's declared
     * methods. The map key is a class-free ``dispatchId`` so every class
     * that implements the same Java method stores under the same key —
     * this lets ``resolveVirtual``'s inheritance walk resolve inherited
     * methods directly on the ancestor's table without the child class
     * needing to re-register them. The value is the per-class function
     * identifier. Both sides mangle independently but in lockstep with
     * call sites.
     */
    private static void appendPrimaryRegistration(StringBuilder regs, String dispatchId, String functionId) {
        // Virtual-dispatch RTA: if no reachable INVOKEVIRTUAL /
        // INVOKEINTERFACE in the bundle resolves to this
        // dispatchId, skip the entry. The method's body is still
        // emitted (INVOKESPECIAL / INVOKESTATIC call sites use
        // ``functionId`` directly), but it doesn't need a slot in
        // the virtual-dispatch table. ~50% of Initializr's methods
        // fit this bucket (private / package-private helpers that
        // never participate in virtual dispatch).
        java.util.Set<String> dispatchRefs = referencedDispatchIds;
        if (dispatchRefs != null && !dispatchRefs.contains(dispatchId)) {
            return;
        }
        if (regs.length() > 0) {
            regs.append(',');
        }
        regs.append(dispatchId).append(':').append(functionId);
    }

    /**
     * Append an object-literal entry that points an ancestor method id
     * (or any id that differs from the backing function's identifier)
     * at a specific function. Emits ``$ancestorId:$implFn`` — the
     * impl is a bareword reference, which works because we wrap the
     * entire methods object in a deferred thunk (see
     * ``flushRegistrations``). The thunk isn't evaluated until first
     * virtual dispatch, by which time every translated_app_N.js chunk
     * has loaded and all ``function*`` declarations are attached to
     * globalThis.
     */
    private static void appendAliasRegistration(StringBuilder regs, String methodId, String implMethodId) {
        if (regs.length() > 0) {
            regs.append(',');
        }
        regs.append(methodId).append(':').append(implMethodId);
    }

    private static void flushRegistrations(StringBuilder out, ByteCodeClass cls, StringBuilder regs) {
        if (regs.length() == 0) {
            return;
        }
        // Emit the methods object directly. The historical ``()=>(...)``
        // thunk deferred evaluation to the first virtual dispatch so
        // forward references to functions declared in LATER chunks
        // still resolved. With the post-RTA Initializr bundle now
        // fitting in a single ``translated_app.js`` file, every
        // referenced function is hoisted onto the worker globalThis
        // before ``_M`` runs at top level — no thunk needed. Each
        // saved thunk is ``()=>(`` + ``)`` = 5 chars × ~600 classes.
        // Kill-switch ``parparvm.js.mthunk.keep`` restores the thunk
        // form for debugging.
        if (System.getProperty("parparvm.js.mthunk.keep") != null) {
            out.append("_M(\"").append(cls.getClsName()).append("\",()=>({").append(regs).append("}));\n");
        } else {
            out.append("_M(\"").append(cls.getClsName()).append("\",{").append(regs).append("});\n");
        }
    }

    private static void appendClassRegistration(StringBuilder out, ByteCodeClass cls, List<ByteCodeClass> allClasses) {
        appendClassRegistration(out, cls, allClasses, null, null);
    }

    private static void appendClassRegistration(StringBuilder out, ByteCodeClass cls, List<ByteCodeClass> allClasses, StringBuilder methodsMap, String clinitFn) {
        // Property names are the single-char short forms the runtime
        // reads: n=name, b=baseClass, i=interfaces, A=isAbstract, I=isInterface,
        // a=assignableTo, f=instanceFields, s=staticFields. Each class
        // was previously ~60 chars of property-name overhead (``name:``,
        // ``baseClass:``, ``interfaces:``, ``assignableTo:``,
        // ``instanceFields:``, ``staticFields:``); collapsing to
        // single chars saves ~60 chars × 1590 classes ≈ 95 KiB.
        out.append("_Z({\n");
        // Full class name goes into ``n:`` — runtime uses this for
        // both ``def.name`` and the auto-populate of ``assignableTo``.
        out.append("  n: \"").append(cls.getClsName()).append("\",\n");
        // ``b:`` omitted entirely when the class directly extends
        // ``java_lang_Object`` — runtime defaults to Object. Saves
        // 7-8 chars × ~1200 leaf classes. ``b:null`` stays explicit
        // for the Object class itself (so defineClass knows not to
        // chase a parent).
        String baseClass = cls.getBaseClass();
        if (baseClass == null) {
            out.append("  b: null,\n");
        } else if (!"java_lang_Object".equals(JavascriptNameUtil.sanitizeClassName(baseClass))) {
            out.append("  b: \"").append(JavascriptNameUtil.sanitizeClassName(baseClass)).append("\",\n");
        }
        // else: base is Object, emit nothing; runtime defaults to it.
        boolean first;
        if (!cls.getBaseInterfaces().isEmpty()) {
            out.append("  i: [");
            first = true;
            for (String iface : cls.getBaseInterfaces()) {
                if (!first) {
                    out.append(", ");
                }
                first = false;
                out.append("\"").append(JavascriptNameUtil.sanitizeClassName(iface)).append("\"");
            }
            out.append("],\n");
        }
        if (cls.isIsInterface()) {
            out.append("  I: 1,\n");
            // ``D`` marks an interface that declares a default (non-abstract,
            // non-static) method. JVMS 5.5 initializes such an interface along
            // with any class implementing it, and the runtime relies on this
            // flag to do so: the default method's body reads the interface's
            // own statics without an init guard (see
            // defaultMethodInterfacesToInit in parparvm_runtime.js).
            for (BytecodeMethod m : cls.getMethods()) {
                if (!m.isAbstract() && !m.isStatic() && !m.isEliminated()) {
                    out.append("  D: 1,\n");
                    break;
                }
            }
        }
        if (cls.isIsAbstract()) {
            out.append("  A: 1,\n");
        }
        appendAssignableTypes(out, cls, allClasses);
        // Instance fields used to serialize as
        //   {owner:"$X",name:"hour",desc:"$je",prop:"$Ne"}
        // per field — ~50 chars each, 4k fields across Initializr. We
        // now emit a 2-element tuple ``[prop, desc]``. ``owner`` and
        // ``name`` were only consulted by the runtime's fallback
        // ``prop || fieldProperty(owner,name)``; that fallback is
        // dead because the emitter always writes a concrete ``prop``.
        // Omit ``instanceFields`` / ``staticFields`` when empty. The
        // runtime's ``defineClass`` defaults a missing ``instanceFields``
        // to ``[]`` and missing ``staticFields`` to ``{}``. Leaf-only
        // classes and interfaces often have neither, so omitting
        // these saves ~30 chars per such class.
        boolean hasInstanceField = false;
        boolean hasStaticField = false;
        for (ByteCodeField field : cls.getFields()) {
            if (field.isStaticField()) hasStaticField = true;
            else hasInstanceField = true;
        }
        if (hasInstanceField) {
            // Field-level RTA for instance fields: skip entries no
            // reachable code reads or writes. Missing fields cause
            // GETFIELD-on-fresh-object to see ``undefined`` instead
            // of the Java default (0 / null); the RTA covers only
            // fields with ZERO references, so the missing default
            // can never be observed.
            //
            // Packed encoding: ``f: "$a|$b:I|$c"`` — fields separated
            // by ``|``, primitive type descriptors tacked onto the
            // field name with ``:`` (reference fields drop the
            // suffix entirely). Runtime ``initInstanceFields``
            // splits on ``|`` / ``:`` — same number of branches, but
            // ~14 KiB shorter on the wire compared to the prior
            // ``[["$a"],["$b","I"],["$c"]]`` tuple-array form.
            java.util.Set<String> refs = referencedInstanceFields;
            StringBuilder packed = new StringBuilder();
            boolean anyEmitted = false;
            for (ByteCodeField field : cls.getFields()) {
                if (field.isStaticField()) {
                    continue;
                }
                if (refs != null
                        && !refs.contains(cls.getClsName() + "\0" + field.getFieldName())) {
                    continue;
                }
                if (anyEmitted) {
                    packed.append('|');
                }
                anyEmitted = true;
                String desc = field.getRuntimeDescriptor();
                packed.append(JavascriptNameUtil.fieldProperty(field.getClsName(), field.getFieldName()));
                if (desc != null && !desc.isEmpty() && isPrimitiveDescriptor(desc)) {
                    packed.append(':').append(desc);
                }
            }
            if (anyEmitted) {
                out.append("  f: \"").append(packed).append("\",\n");
            }
        }
        if (hasStaticField) {
            // Track whether any surviving field needs to be emitted;
            // if every static field is unreferenced, skip the ``s``
            // map entirely so we don't ship an empty ``s:{}``.
            java.util.Set<String> refs = referencedStaticFields;
            StringBuilder staticBuf = new StringBuilder();
            boolean anyEmitted = false;
            for (ByteCodeField field : cls.getFields()) {
                if (!field.isStaticField()) {
                    continue;
                }
                // Field-level RTA: if no reachable method performs a
                // GETSTATIC / PUTSTATIC against this (owner, field),
                // nothing can ever observe or mutate its value —
                // skip the entry. Java ``public static final``
                // constants compile to a ``ConstantValue`` attribute
                // plus a JVM-fabricated clinit PUTSTATIC; eliminating
                // both the PUTSTATIC and the map slot for unused
                // constants is safe because no later code reads them.
                // Kept references are everything else: fields that
                // somebody somewhere in the surviving bundle touches.
                if (refs != null
                        && !refs.contains(cls.getClsName() + "\0" + field.getFieldName())) {
                    continue;
                }
                if (anyEmitted) {
                    staticBuf.append(", ");
                }
                anyEmitted = true;
                staticBuf.append("\"").append(field.getFieldName()).append("\": ")
                        .append(renderStaticFieldInitialValue(field));
            }
            if (anyEmitted) {
                out.append("  s: {").append(staticBuf).append("},\n");
            }
        }
        // ``m:`` inline-methods map — consolidates the prior
        // ``_M("cls",{...})`` call into the class def, saving the
        // per-class ``,_M("cls",`` prefix (~6-10 chars × 612 classes
        // ≈ 5 KiB). Runtime ``defineClass`` treats ``def.m`` the
        // same way ``jvm.m`` used to — applies entries via
        // ``applyMethodMap`` at registration time.
        if (methodsMap != null && methodsMap.length() > 0) {
            out.append("  m: {").append(methodsMap).append("},\n");
        }
        // ``c:`` inlines the clinit function reference — used to be
        // a separate ``jvm.classes["cls"].clinit = $fn`` statement.
        // Consolidating it here lets us emit methods first (so their
        // ``function*`` declarations hoist) with the ``_Z({...})``
        // class def following, without the clinit attachment trying
        // to write to a not-yet-registered ``jvm.classes["cls"]``.
        //
        // ``t:`` inlines the no-arg constructor function reference.
        // Without this, the runtime's reflective ``Class.newInstance()``
        // and ``jvm.createException()`` paths build the lookup string
        // as ``"cn1_" + def.name + "___INIT__"`` and read
        // ``global[...]`` — but ``def.name`` is the *mangled* short
        // class symbol (e.g. ``$cm`` for MenuBar) while the actual
        // ``cn1_<class>___INIT__`` global was renamed by the mangler
        // to a different short-form symbol. The lookup never matches
        // anything and ``newInstance`` returns an object whose
        // constructor never ran. That's how every reflectively-created
        // Component (most commonly
        // ``laf.getMenuBarClass().newInstance()`` in
        // ``Form.installMenuBar``) ends up with ``bounds == null`` and
        // trips an NPE the first time pointer-event hit-testing calls
        // ``getX()``. Emit the ctor as a direct function reference so
        // the runtime can store it on the classDef and skip the broken
        // string-concat path.
        BytecodeMethod noArgCtor = findNoArgConstructor(cls);
        boolean hasClinit = (clinitFn != null);
        boolean hasNoArgCtor = (noArgCtor != null);
        if (hasClinit) {
            out.append("  c: ").append(clinitFn);
            if (hasNoArgCtor) {
                out.append(",");
            }
            out.append("\n");
        }
        if (hasNoArgCtor) {
            out.append("  t: ").append(jsMethodIdentifier(cls, noArgCtor)).append("\n");
        }
        // ``methods`` and ``classObject`` are always populated/
        // overwritten by the runtime (defineClass creates the
        // methods map and classObject; _M() adds entries). Emitting
        // the explicit placeholders wastes ~28 chars × 1590 classes.
        out.append("});\n");
    }

    private static void appendAssignableTypes(StringBuilder out, ByteCodeClass cls, List<ByteCodeClass> allClasses) {
        // ``a:{...}`` used to enumerate the full transitive closure
        // of every type this class is assignable to — self, every
        // base class, every interface (plus their bases and parent
        // interfaces). That meant ~40-60 repeating class names per
        // class × 1.5k classes ≈ 62 KiB of duplicated name strings.
        // We now emit ONLY the class's own name; ``defineClass`` on
        // the runtime side unions in the parent / interface sets
        // (both already registered by the time the child's
        // ``defineClass`` runs, since base classes are always
        // emitted before their subclasses).
        //
        // Kill-switch ``parparvm.js.assignableto.full`` restores the
        // historical full emission if a future host calls
        // ``defineClass`` on a class whose ancestors haven't been
        // registered yet.
        if (System.getProperty("parparvm.js.assignableto.full") != null) {
            List<String> assignableTypes = new java.util.ArrayList<String>();
            collectAssignableTypes(cls, allClasses, assignableTypes);
            out.append("  a: {");
            for (int i = 0; i < assignableTypes.size(); i++) {
                if (i > 0) {
                    out.append(", ");
                }
                out.append("\"").append(assignableTypes.get(i)).append("\":1");
            }
            out.append("},\n");
            return;
        }
        // Default: emit nothing. ``defineClass`` treats a missing
        // ``a:`` key the same way as ``a:1`` — auto-populate the
        // assignableTo union from the base-class + interfaces
        // metadata already on the def.
    }

    private static void collectAssignableTypes(ByteCodeClass cls, List<ByteCodeClass> allClasses, List<String> out) {
        addAssignableType(out, JavascriptNameUtil.runtimeTypeName(cls.getClsName()));
        addAssignableType(out, "java_lang_Object");
        collectAssignableTypesFromBase(cls.getBaseClass(), allClasses, out);
        for (String iface : cls.getBaseInterfaces()) {
            collectAssignableTypesFromBase(iface, allClasses, out);
        }
    }

    private static void collectAssignableTypesFromBase(String className, List<ByteCodeClass> allClasses, List<String> out) {
        String normalized = JavascriptNameUtil.runtimeTypeName(className);
        if (normalized == null || containsType(out, normalized)) {
            return;
        }
        addAssignableType(out, normalized);
        ByteCodeClass base = findClass(normalized, allClasses);
        if (base == null) {
            return;
        }
        collectAssignableTypesFromBase(base.getBaseClass(), allClasses, out);
        for (String iface : base.getBaseInterfaces()) {
            collectAssignableTypesFromBase(iface, allClasses, out);
        }
    }

    private static void addAssignableType(List<String> out, String className) {
        if (className != null && !containsType(out, className)) {
            out.add(className);
        }
    }

    private static boolean containsType(List<String> types, String className) {
        for (int i = 0; i < types.size(); i++) {
            if (className.equals(types.get(i))) {
                return true;
            }
        }
        return false;
    }

    private static ByteCodeClass findClass(String className, List<ByteCodeClass> allClasses) {
        for (int i = 0; i < allClasses.size(); i++) {
            ByteCodeClass candidate = allClasses.get(i);
            if (className.equals(candidate.getClsName())) {
                return candidate;
            }
        }
        return null;
    }

    private static String renderStaticConstant(ByteCodeField field) {
        Object value = field.getValue();
        if (value instanceof String) {
            return "_L(\"" + JavascriptNameUtil.escapeJs((String) value) + "\")";
        }
        if (value instanceof Boolean) {
            return ((Boolean) value).booleanValue() ? "1" : "0";
        }
        if (value instanceof Long) {
            return javascriptLongLiteral((Long) value);
        }
        if (value instanceof Number) {
            return value.toString();
        }
        return JavascriptNameUtil.defaultValue(field.getRuntimeDescriptor());
    }

    private static String renderStaticFieldInitialValue(ByteCodeField field) {
        if (requiresDeferredStaticInitialization(field)) {
            return JavascriptNameUtil.defaultValue(field.getRuntimeDescriptor());
        }
        return field.getValue() == null ? JavascriptNameUtil.defaultValue(field.getRuntimeDescriptor()) : renderStaticConstant(field);
    }

    private static boolean requiresDeferredStaticInitialization(ByteCodeField field) {
        return field.getValue() instanceof String;
    }

    private static boolean hasDeferredStaticInitialization(ByteCodeClass cls) {
        for (ByteCodeField field : cls.getFields()) {
            if (field.isStaticField() && requiresDeferredStaticInitialization(field)) {
                return true;
            }
        }
        return false;
    }

    private static void appendDeferredStaticFieldInitialization(StringBuilder out, ByteCodeClass cls) {
        for (ByteCodeField field : cls.getFields()) {
            if (!field.isStaticField() || !requiresDeferredStaticInitialization(field)) {
                continue;
            }
            // ``_S["cls"]["field"]`` is the same ~20-char win as at
            // GETSTATIC / PUTSTATIC sites; these deferred-init
            // statements are emitted inside clinit bodies where the
            // verbose ``jvm.classes[...].staticFields[...]`` form used
            // to dominate the wire size.
            out.append("  _S[\"").append(cls.getClsName()).append("\"][\"")
                    .append(field.getFieldName()).append("\"] = ").append(renderStaticConstant(field)).append(";\n");
        }
    }

    private static boolean hasExplicitClinit(ByteCodeClass cls) {
        for (BytecodeMethod method : cls.getMethods()) {
            if (!method.isEliminated() && "__CLINIT__".equals(method.getMethodName())) {
                return true;
            }
        }
        return false;
    }

    private static void appendSyntheticClinitIfNeeded(StringBuilder out, ByteCodeClass cls) {
        if (!hasDeferredStaticInitialization(cls) || hasExplicitClinit(cls)) {
            return;
        }
        String fn = "cn1_" + cls.getClsName() + "___CLINIT___deferred";
        out.append("function* ").append(fn).append("(){\n");
        appendDeferredStaticFieldInitialization(out, cls);
        out.append("  return null;\n");
        out.append("}\n");
        currentClassClinitFn = fn;
    }

    private static void appendMethod(StringBuilder out, StringBuilder regs, ByteCodeClass cls, BytecodeMethod method) {
        currentEmissionClass = cls;
        try {
            // Emit into a local buffer so we can run a peephole pass
            // over the assembled method body before flushing to the
            // real output. The peephole collapses common push/pop
            // dataflow patterns the emitter can't see across
            // instructions (e.g., ALOAD + GETFIELD ≈ push X.Y).
            StringBuilder methodOut = new StringBuilder();
            if (method.isJavascriptDetachedBody() && !method.isJavascriptSuspending()) {
                appendDetachedMethod(methodOut, regs, cls, method);
            } else {
                appendMethodImpl(methodOut, regs, cls, method);
            }
            if (JavascriptIncremental.isUnoptimized(cls.getClsName(), method.getMethodName())) {
                out.append(methodOut);
            } else {
                out.append(JavascriptIncremental.isActive() ? rewrittenBefore(methodOut) : applyMethodPeephole(methodOut));
            }
        } finally {
            currentEmissionClass = null;
            currentEmissionMethodSuspending = false;
        }
    }

    /// `@JavaScriptDetached` with a body that can wait: the body is emitted as the
    /// generator `<name>__det`, and `<name>` -- the identifier every caller and the
    /// dispatch table use -- is a plain function that runs it through `cn1_detach`,
    /// synchronously until it really waits and on a new green thread after that.
    private static void appendDetachedMethod(StringBuilder out, StringBuilder regs, ByteCodeClass cls, BytecodeMethod method) {
        String name = jsMethodIdentifier(cls, method);
        String bodyName = name + "__det";
        StringBuilder body = new StringBuilder();
        method.setJavascriptSuspending(true);
        try {
            appendMethodImpl(body, regs, cls, method);
        } finally {
            method.setJavascriptSuspending(false);
        }
        String header = "function* " + name + "(";
        int at = body.indexOf(header);
        if (at < 0) {
            throw new IllegalStateException("@JavaScriptDetached body not emitted as a generator: " + name);
        }
        body.replace(at, at + header.length(), "function* " + bodyName + "(");
        out.append(body);
        StringBuilder params = new StringBuilder("__cn1ThisObject");
        for (int i = 0; i < method.getArguments().size(); i++) {
            params.append(", __cn1Arg").append(i + 1);
        }
        out.append("function ").append(name).append("(").append(params).append("){\n")
                .append("  cn1_detach(").append(bodyName).append("(").append(params).append("));\n")
                .append("  return null;\n}\n");
    }

    /**
     * Peephole pass over an emitted method body. Collapses common
     * stack-dataflow patterns the per-instruction emitter can't see:
     *
     * <ul>
     * <li>{@code stack.p(X),stack.p(stack.q().$F)} → {@code stack.p(X.$F)}
     *     — push value, pop-and-getfield → push X.$F. ~2.9k sites.</li>
     * </ul>
     *
     * Each rewrite keeps running until no further match, since the
     * collapsed form can itself chain with a subsequent getfield
     * (``.p(X.$F),.p(.q().$G)`` → ``.p(X.$F.$G)``).
     */
    /**
     * {@code s.replaceAll(regex, replacement)} through the translator's own regex
     * engine, which behaves the same on every host -- a self-hosted translator's
     * class library has no regex.
     */
    private static String rx(String s, String regex, String replacement) {
        return com.codename1.tools.translator.regex.Pattern.replaceAll(s, regex, replacement);
    }

    /** {@code s.split(regex)}, through the translator's own regex engine. */
    private static String[] split(String s, String regex) {
        return com.codename1.tools.translator.regex.Pattern.compile(regex).split(s);
    }

    /**
     * Applies a virtual-dispatch collapse rule in BOTH spellings: the
     * generator form ({@code yield* cn1_iv<N>(...)}) and the synchronous
     * form ({@code cn1_ivs<N>(...)}) that the emitter selects when the
     * CHA proved the signature non-suspending. The sync variant is derived
     * textually -- {@code yield\* cn1_iv} → {@code cn1_ivs} in the pattern
     * and {@code yield* cn1_iv} → {@code cn1_ivs} in the replacement --
     * which introduces no capture groups, so group numbering is identical
     * across both applications.
     */
    private static String applyVirtualRule(String s, String pattern, String replacement) {
        // (1) suspending + (2) sync, quoted dispatch-id forms (_v* / _w*).
        s = rx(s, pattern, replacement);
        s = rx(s, 
                pattern.replace("yield\\* _v", "_w"),
                replacement.replace("yield* _v", "_w"));
        // (3) suspending + (4) sync, MONOMORPHIC-DEVIRT forms (_dv* / _dw*).
        // Devirtualized call sites pass the impl FUNCTION (a bareword) as
        // the 2nd argument instead of a quoted dispatch-id, so they don't
        // match the _v*/_w* peephole shapes above and would otherwise stay
        // uncollapsed (the operand-push fold is lost -> ~90KB on a real
        // app). Derive the devirt rule from the suspending rule by (a)
        // swapping the helper prefix ``_v`` -> ``_dv`` and (b) swapping the
        // quoted dispatch-id capture ``"([^"]+)"`` for a bareword capture
        // ``([\w$]+)`` in the pattern, and un-quoting the corresponding
        // ``"$N"`` emit in the replacement. Group numbering is preserved
        // (the bareword swap keeps exactly one capture in the same spot),
        // so ``$N`` back-references still resolve. Only rules that actually
        // contain a quoted dispatch-id capture get a meaningful variant;
        // others produce a pattern that simply never matches.
        if (pattern.contains("\"([^\"]+)\"")) {
            String dvPattern = pattern
                    .replace("yield\\* _v", "yield\\* _dv")
                    .replace("\"([^\"]+)\"", "([\\w$]+)");
            String dvReplacement = rx(replacement
                    .replace("yield* _v", "yield* _dv"),
                    "\"(\\$\\d+)\"", "$1");
            s = rx(s, dvPattern, dvReplacement);
            s = rx(s, 
                    dvPattern.replace("yield\\* _dv", "_dw"),
                    dvReplacement.replace("yield* _dv", "_dw"));
            // _dn is _dw without the generator drive; same argument shape.
            s = rx(s,
                    dvPattern.replace("yield\\* _dv", "_dn"),
                    dvReplacement.replace("yield* _dv", "_dn"));
        }
        return s;
    }

    /**
     * Runs the text passes over a method body with the program's string literals
     * held out of reach.
     *
     * <p>The passes are regex rewrites over the emitted JavaScript, and a Java
     * string literal is emitted INSIDE that text as {@code _L("...")}. A literal
     * whose content happens to look like emitted code -- the translator's own
     * peephole patterns are exactly that, so self-hosting tripped on it first --
     * was rewritten along with the code around it, silently changing the string
     * the program sees. Each literal is replaced by {@code _L(n)}, an index into a
     * per-method table, for the duration of the passes and restored afterwards.
     * {@code _L(n)} is still a parenthesised call, so every pass treats it as the
     * same kind of operand it treated the literal as.
     */
    private static String applyMethodPeephole(CharSequence body) {
        List<String> literals = new ArrayList<String>();
        String masked = maskStringLiterals(body, literals);
        String rewritten = applyMethodPeepholeUnmasked(masked);
        return literals.isEmpty() ? rewritten : unmaskStringLiterals(rewritten, literals);
    }

    /** What the methods of the last incremental translation became, and what those of this one do. */
    private static Map<String, String> rewrittenLast = new HashMap<String, String>();
    private static Map<String, String> rewrittenNow = new HashMap<String, String>();

    /**
     * Begins an incremental translation. An editor translates the same classes again after each change, and most of
     * their methods are the ones of the time before.
     */
    static void nextIncrement() {
        rewrittenLast = rewrittenNow;
        rewrittenNow = new HashMap<String, String>();
    }

    /** The peepholes read nothing but the text they are given, so the same text becomes the same again. */
    private static String rewrittenBefore(CharSequence body) {
        String was = body.toString();
        String is = rewrittenLast.get(was);
        if (is == null) {
            is = applyMethodPeephole(was);
        }
        rewrittenNow.put(was, is);
        return is;
    }

    private static final String LITERAL_OPEN = "_L(\"";

    static String maskStringLiterals(CharSequence body, List<String> literals) {
        String text = body.toString();
        int at = text.indexOf(LITERAL_OPEN);
        if (at < 0) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length());
        int copied = 0;
        while (at >= 0) {
            int i = at + LITERAL_OPEN.length();
            // Find the closing quote, stepping over escapes; escapeJs never leaves a
            // raw quote inside.
            while (i < text.length() && text.charAt(i) != '"') {
                i += text.charAt(i) == '\\' ? 2 : 1;
            }
            if (i + 1 >= text.length() || text.charAt(i + 1) != ')') {
                // Not the shape the emitter writes; leave the rest untouched.
                break;
            }
            out.append(text, copied, at).append("_L(").append(literals.size()).append(')');
            literals.add(text.substring(at, i + 2));
            copied = i + 2;
            at = text.indexOf(LITERAL_OPEN, copied);
        }
        out.append(text, copied, text.length());
        return out.toString();
    }

    static String unmaskStringLiterals(String text, List<String> literals) {
        StringBuilder out = new StringBuilder(text.length() + 64);
        int copied = 0;
        int at = text.indexOf("_L(");
        while (at >= 0) {
            int i = at + 3;
            int index = 0;
            boolean digits = false;
            while (i < text.length() && text.charAt(i) >= '0' && text.charAt(i) <= '9') {
                index = index * 10 + (text.charAt(i) - '0');
                digits = true;
                i++;
            }
            if (digits && i < text.length() && text.charAt(i) == ')' && index < literals.size()) {
                out.append(text, copied, at).append(literals.get(index));
                copied = i + 1;
            }
            at = text.indexOf("_L(", at + 3);
        }
        out.append(text, copied, text.length());
        return out.toString();
    }

    private static String applyMethodPeepholeUnmasked(String body) {
        String s = body;
        // Safe-strip has already elided pc advances between adjacent
        // non-throwing instructions, so ALOAD + GETFIELD collapse to
        // two consecutive ``stack.p(...)`` expressions separated by
        // whitespace inside a single case block.
        //
        // push X; pop+getfield Y  ≡  push X.Y
        //   ``stack.p(X) stack.p(stack.q()["$prop"])``
        // →  ``stack.p(X["$prop"])``
        //
        // Chained GETFIELDs collapse further (e.g. ``push X; .$a; .$b``
        // → ``push X[$a][$b]``) because the rewritten RHS still
        // matches the pattern. Iterate until no more matches.
        //
        // X is conservatively captured as a short expression shape:
        // identifier + optional bracket accesses. Anything more
        // complicated (parens, commas, operators) bails out to the
        // literal push.
        String prev;
        do {
            prev = s;
            // Field-name tokens at this pre-mangle stage look like
            // ``cn1_java_lang_String_value`` (long ``cn1_*`` form).
            // The mangler later rewrites them to ``$...``. We match
            // the raw form here and preserve the quoted string so
            // both sides of the substitution stay intact.
            //
            // Rule 1: ALOAD + GETFIELD → inline field access.
            //   stack.p(X); stack.p(stack.q()["F"])  →  stack.p(X["F"])
            // Chained field accesses collapse via iteration (the
            // rewritten form with ``X["F"]`` matches the pattern for
            // the next GETFIELD).
            s = rx(s, 
                    "stack\\.p\\(([a-zA-Z_\\$][\\w\\$]*(?:\\[\\d+\\])*(?:\\[\"[\\w\\$]+\"\\])*)\\);?\\s*stack\\.p\\(stack\\.q\\(\\)\\[\"([\\w\\$]+)\"\\]\\)",
                    "stack.p($1[\"$2\"])");
            // Rule 2: ALOAD + const + PUTFIELD → inline field store.
            //   stack.p(T); stack.p(V); { let v=stack.q(); stack.q()["F"]=v; pc=N; break; }
            //     → T["F"]=V; pc=N; break;
            // Value shape is conservative: simple identifier, literal
            // number, ``jvm.classes...`` expr, or another simple
            // identifier[prop] access.
            s = rx(s, 
                    "stack\\.p\\(([a-zA-Z_\\$][\\w\\$]*(?:\\[\\d+\\])*(?:\\[\"[\\w\\$]+\"\\])*)\\);?\\s*stack\\.p\\(([^,;(){}]+)\\);?\\s*\\{\\s*let v = stack\\.q\\(\\);\\s*stack\\.q\\(\\)\\[\"([\\w\\$]+)\"\\] = v;\\s*(pc = \\d+; break;)\\s*\\}",
                    "$1[\"$3\"] = $2; $4");
            // Rule 3: ALOAD + ASTORE → locals[M] = locals[N].
            //   stack.p(X); locals[N] = stack.q();
            //     → locals[N] = X;
            s = rx(s, 
                    "stack\\.p\\(([a-zA-Z_\\$][\\w\\$]*(?:\\[\\d+\\])*)\\);?\\s*locals\\[(\\d+)\\] = stack\\.q\\(\\);",
                    "locals[$2] = $1;");
            // Rule 4: IADD/ISUB/IAND/IOR/IXOR with int-coercion (IMUL is Rule 4b).
            //   stack.p(X); stack.p(Y);
            //   { let b = stack.q(); let a = stack.q(); stack.p((a|0) OP (b|0)); }
            //     → stack.p(((X)|0) OP ((Y)|0));
            // Conservative X/Y shape to avoid runaway matches.
            s = rx(s, 
                    "stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*\\{\\s*let b = stack\\.q\\(\\);\\s*let a = stack\\.q\\(\\);\\s*stack\\.p\\(\\(a\\|0\\)\\s*([+\\-*&|\\^])\\s*\\(b\\|0\\)\\);\\s*\\}",
                    "stack.p(($1|0)$3($2|0));");
            // Rule 4b: IMUL, the same fold for its Math.imul form.
            //   stack.p(X); stack.p(Y);
            //   { let b = stack.q(); let a = stack.q(); stack.p(Math.imul(a, b)); }
            //     -> stack.p(Math.imul(X, Y));
            s = rx(s,
                    "stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*\\{\\s*let b = stack\\.q\\(\\);\\s*let a = stack\\.q\\(\\);\\s*stack\\.p\\(Math\\.imul\\(a, b\\)\\);\\s*\\}",
                    "stack.p(Math.imul($1, $2));");
            // Rule 5: LADD/LSUB/LMUL/FADD/FSUB/FMUL/DADD/DSUB/DMUL
            // plus LAND/LOR/LXOR (no int-coercion form).
            //   stack.p(X); stack.p(Y);
            //   { let b = stack.q(); let a = stack.q(); stack.p(a OP b); }
            //     → stack.p((X) OP (Y));
            s = rx(s, 
                    "stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*\\{\\s*let b = stack\\.q\\(\\);\\s*let a = stack\\.q\\(\\);\\s*stack\\.p\\(a\\s*([+\\-*&|\\^])\\s*b\\);\\s*\\}",
                    "stack.p(($1)$3($2));");
            // Rule 5f: the same fold for the rounded float forms, FADD, FSUB,
            // FMUL, FDIV and FREM. The rounding stays around the operation.
            s = rx(s,
                    "stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*\\{\\s*let b = stack\\.q\\(\\);\\s*let a = stack\\.q\\(\\);\\s*stack\\.p\\(Math\\.fround\\(a\\s*([+\\-*/%])\\s*b\\)\\);\\s*\\}",
                    "stack.p(Math.fround(($1)$3($2)));");
            // Rule 5b: ISHL/ISHR with (b & 31) shift-distance mask.
            //   stack.p(X); stack.p(Y);
            //   { let b=stack.q(); let a=stack.q(); stack.p((a|0) OP (b & 31)); }
            //     → stack.p(((X)|0) OP ((Y) & 31));
            s = rx(s, 
                    "stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*\\{\\s*let b = stack\\.q\\(\\);\\s*let a = stack\\.q\\(\\);\\s*stack\\.p\\(\\(a\\|0\\)\\s*(<<|>>)\\s*\\(b & 31\\)\\);\\s*\\}",
                    "stack.p(($1|0)$3(($2) & 31));");
            // Rule 5c: IUSHR with ((a >>> (b & 31)) | 0) canonicalisation.
            s = rx(s, 
                    "stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*\\{\\s*let b = stack\\.q\\(\\);\\s*let a = stack\\.q\\(\\);\\s*stack\\.p\\(\\(a >>> \\(b & 31\\)\\) \\| 0\\);\\s*\\}",
                    "stack.p((($1) >>> (($2) & 31)) | 0);");
            // Rule 6: DUP preceded by a push — duplicate the value.
            //   stack.p(X); stack.p(stack[stack.length - 1]);
            //     → stack.p(X); stack.p(X);
            // Simpler yet: we can't do ``X`` twice if X has side
            // effects (e.g. a function call), so restrict to simple
            // identifiers and bracket accesses.
            s = rx(s, 
                    "stack\\.p\\(([a-zA-Z_\\$][\\w\\$]*(?:\\[\\d+\\])*(?:\\[\"[\\w\\$]+\"\\])*)\\);?\\s*stack\\.p\\(stack\\[stack\\.length - 1\\]\\);",
                    "stack.p($1); stack.p($1);");
            // Rule 7: inline 0-arg virtual dispatch when the target
            // was just pushed.
            //   stack.p(T); stack.p(yield* _v0(stack.q(), "mid"));
            //     → stack.p(yield* _v0(T, "mid"));
            // T restricted to simple identifier+index shape.
            s = applyVirtualRule(s,
                    "stack\\.p\\(([a-zA-Z_\\$][\\w\\$]*(?:\\[\\d+\\])*(?:\\[\"[\\w\\$]+\"\\])*)\\);?\\s*stack\\.p\\(yield\\* _v0\\(stack\\.q\\(\\), \"([^\"]+)\"\\)\\);",
                    "stack.p(yield* _v0($1, \"$2\"));");
            // Rule 8: inline 1-arg virtual dispatch when target+arg
            // were just pushed.
            //   stack.p(T); stack.p(A);
            //   { let __arg0 = stack.q(); stack.p(yield* _v1(stack.q(), "mid", __arg0)); pc = N; break; }
            //     → stack.p(yield* _v1(T, "mid", A)); pc = N; break;
            s = applyVirtualRule(s,
                    "stack\\.p\\(([a-zA-Z_\\$][\\w\\$]*(?:\\[\\d+\\])*(?:\\[\"[\\w\\$]+\"\\])*)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*\\{ let __arg0 = stack\\.q\\(\\); stack\\.p\\(yield\\* _v1\\(stack\\.q\\(\\), \"([^\"]+)\", __arg0\\)\\); (pc = \\d+; break;) \\}",
                    "stack.p(yield* _v1($1, \"$3\", $2)); $4");
            // Rule 8b: extended arg pattern allowing ONE level of
            // balanced parens inside the arg push — captures common
            // shapes like ``_L("...")``, ``_O("...")``, ``_F(N)``,
            // ``$fn(x)`` that the restrictive Rule 8 skips. The target
            // push still requires the simple identifier/bracket shape
            // so the rewrite stays safe. 2-level nested calls (e.g.
            // ``yield* $fn(stack.q())``) stay on the slow path.
            //
            // The negative lookahead ``(?!stack\.q\()`` rejects EXPR
            // shapes that include a stack pop (``stack.q()|0`` from
            // F2I/I2B/I2C/I2S/L2I/D2I etc.). Such pops consume the
            // FIRST push, so the rule's invariant — that the call
            // block's outer ``stack.q()`` will pop the second push —
            // no longer holds, and inlining would emit the receiver
            // and arg in swapped slots. (Reproduced as
            // setBgTransparency((int) f) → "Missing virtual method on
            // float" in Toolbar.show*SidemenuImpl.)
            s = applyVirtualRule(s,
                    "stack\\.p\\(([a-zA-Z_\\$][\\w\\$]*(?:\\[\\d+\\])*(?:\\[\"[\\w\\$]+\"\\])*)\\);?\\s*stack\\.p\\(((?:(?!stack\\.q\\()[^;{}()]|\\([^()]*\\))+)\\);?\\s*\\{ let __arg0 = stack\\.q\\(\\); stack\\.p\\(yield\\* _v1\\(stack\\.q\\(\\), \"([^\"]+)\", __arg0\\)\\); (pc = \\d+; break;) \\}",
                    "stack.p(yield* _v1($1, \"$3\", $2)); $4");
            // Rule 9: same as Rule 8 but for void return.
            s = applyVirtualRule(s,
                    "stack\\.p\\(([a-zA-Z_\\$][\\w\\$]*(?:\\[\\d+\\])*(?:\\[\"[\\w\\$]+\"\\])*)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*\\{ let __arg0 = stack\\.q\\(\\); yield\\* _v1\\(stack\\.q\\(\\), \"([^\"]+)\", __arg0\\); (pc = \\d+; break;) \\}",
                    "yield* _v1($1, \"$3\", $2); $4");
            // Rule 9b: extended arg — balanced-parens variant of Rule 9.
            // See Rule 8b for the ``(?!stack\.q\()`` lookahead rationale.
            s = applyVirtualRule(s,
                    "stack\\.p\\(([a-zA-Z_\\$][\\w\\$]*(?:\\[\\d+\\])*(?:\\[\"[\\w\\$]+\"\\])*)\\);?\\s*stack\\.p\\(((?:(?!stack\\.q\\()[^;{}()]|\\([^()]*\\))+)\\);?\\s*\\{ let __arg0 = stack\\.q\\(\\); yield\\* _v1\\(stack\\.q\\(\\), \"([^\"]+)\", __arg0\\); (pc = \\d+; break;) \\}",
                    "yield* _v1($1, \"$3\", $2); $4");
            // Rule 10: 2-arg virtual with target + two args all pushed.
            //   stack.p(T); stack.p(A0); stack.p(A1);
            //   { let __arg1 = stack.q(); let __arg0 = stack.q(); stack.p(yield* _v2(stack.q(), "mid", __arg0, __arg1)); pc = N; break; }
            //     → stack.p(yield* _v2(T, "mid", A0, A1)); pc = N; break;
            s = applyVirtualRule(s,
                    "stack\\.p\\(([a-zA-Z_\\$][\\w\\$]*(?:\\[\\d+\\])*(?:\\[\"[\\w\\$]+\"\\])*)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*\\{ let __arg1 = stack\\.q\\(\\); let __arg0 = stack\\.q\\(\\); stack\\.p\\(yield\\* _v2\\(stack\\.q\\(\\), \"([^\"]+)\", __arg0, __arg1\\)\\); (pc = \\d+; break;) \\}",
                    "stack.p(yield* _v2($1, \"$4\", $2, $3)); $5");
            // Rule 10c: 2-arg virtual with balanced-parens args.
            // See Rule 8b for the ``(?!stack\.q\()`` lookahead rationale.
            s = applyVirtualRule(s,
                    "stack\\.p\\(([a-zA-Z_\\$][\\w\\$]*(?:\\[\\d+\\])*(?:\\[\"[\\w\\$]+\"\\])*)\\);?\\s*stack\\.p\\(((?:(?!stack\\.q\\()[^;{}()]|\\([^()]*\\))+)\\);?\\s*stack\\.p\\(((?:(?!stack\\.q\\()[^;{}()]|\\([^()]*\\))+)\\);?\\s*\\{ let __arg1 = stack\\.q\\(\\); let __arg0 = stack\\.q\\(\\); stack\\.p\\(yield\\* _v2\\(stack\\.q\\(\\), \"([^\"]+)\", __arg0, __arg1\\)\\); (pc = \\d+; break;) \\}",
                    "stack.p(yield* _v2($1, \"$4\", $2, $3)); $5");
            // Rule 11: 0-arg INVOKESPECIAL with inline target.
            //   stack.p(T); stack.p(yield* $ctor(stack.q())); pc = N; break;
            //     → stack.p(yield* $ctor(T)); pc = N; break;
            // Also the sync (no yield*) variant.
            s = rx(s, 
                    "stack\\.p\\(([a-zA-Z_\\$][\\w\\$]*(?:\\[\\d+\\])*(?:\\[\"[\\w\\$]+\"\\])*)\\);?\\s*stack\\.p\\((yield\\* )?([a-zA-Z_\\$][\\w\\$]*)\\(stack\\.q\\(\\)\\)\\);",
                    "stack.p($2$3($1));");
            // Rule 12: 0-arg INVOKESTATIC with inline arg.
            //   stack.p(A); stack.p(yield* $fn(stack.q())); pc = N; break;
            //     → stack.p(yield* $fn(A));
            // (Already covered by Rule 11's shape since INVOKESTATIC
            // 1-arg looks identical.)
            // Rule 13: straight-line slot value-propagation.
            //   sN = EXPR; sN = sN["$prop"];
            //     → sN = EXPR["$prop"];
            // Chains further through iteration (sN=X; sN=sN.a; sN=sN.b
            // → sN=X.a.b). Matches only simple slot-to-slot flow where
            // the next statement reads and writes the SAME slot.
            // ``yield*`` binds the whole postfix expression, so fusing a
            // subscript onto a ``yield* f(...)`` result MUST parenthesise:
            // ``s0 = yield* f()["p"]`` subscripts the GENERATOR OBJECT
            // (undefined) and throws "yield* undefined is not iterable" at
            // runtime -- this killed the invokeAndBlock thread-pool loop
            // (RunnableWrapper.run case 4) and wedged every waiter.
            s = rx(s, 
                    "(\\s+s(\\d+) = )(yield\\*? [^;]+);\\s+s\\2 = s\\2(\\[\"[\\w\\$]+\"\\]);",
                    "$1($3)$4;");
            s = rx(s, 
                    "(\\s+s(\\d+) = )((?:(?!yield)[^;])+);\\s+s\\2 = s\\2(\\[\"[\\w\\$]+\"\\]);",
                    "$1$3$4;");
            // Rule 14: straight-line slot-to-return chain.
            //   sN = EXPR; return sN;
            //     → return EXPR;
            // The trailing slot assignment is dead — the return
            // consumes the value directly.
            s = rx(s, 
                    "\\s+s(\\d+) = ([^;]+);\\s+return s\\1;",
                    "\n  return $2;");
            // Rule 14b: straight-line slot propagation into a same-slot
            // function call (covers the common INVOKEVIRTUAL /
            // INVOKEINTERFACE / INVOKESTATIC shape where the result
            // overwrites the slot that supplied the receiver/first
            // argument).
            //   sN = EXPR;
            //   sN = yield* fn(sN, extra-args);
            //     → sN = yield* fn(EXPR, extra-args);
            // EXPR is conservatively a simple identifier / field
            // access / bracket path so we don't duplicate a call-site
            // or ``yield*`` across the substitution.
            s = rx(s, 
                    "(\\s+s(\\d+) = )([a-zA-Z_\\$][\\w\\$]*(?:\\[\\d+\\]|\\[\"[\\w\\$]+\"\\]|\\.\\$?[\\w]+)*);\\s+s\\2 = ((?:yield\\* )?[\\w\\$]+(?:\\.[\\w\\$]+)*)\\(s\\2((?:, [^)]*)?)\\);",
                    "$1$4($3$5);");
            // Rule 14c: same as 14b but the wrapping statement
            // doesn't reassign — it's a bare call (void method).
            //   sN = EXPR;
            //   fn(sN, ...);    or   yield* fn(sN, ...);
            // → fn(EXPR, ...);
            // Only safe when sN has no LATER reads — conservatively
            // this rewrite assumes the next statement is the final
            // use, which is a common straight-line shape. Skipping
            // for now to avoid risk; Rule 14b covers the clear case
            // where the slot is overwritten.
            // Rule 15: 3-arg virtual with target + three args all pushed.
            //   stack.p(T); stack.p(A0); stack.p(A1); stack.p(A2);
            //   { let __arg2=q; let __arg1=q; let __arg0=q; stack.p(yield* _v3(q, "mid", __arg0, __arg1, __arg2)); pc=N; break; }
            //     → stack.p(yield* _v3(T, "mid", A0, A1, A2)); pc=N; break;
            s = applyVirtualRule(s,
                    "stack\\.p\\(([a-zA-Z_\\$][\\w\\$]*(?:\\[\\d+\\])*(?:\\[\"[\\w\\$]+\"\\])*)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*\\{ let __arg2 = stack\\.q\\(\\); let __arg1 = stack\\.q\\(\\); let __arg0 = stack\\.q\\(\\); stack\\.p\\(yield\\* _v3\\(stack\\.q\\(\\), \"([^\"]+)\", __arg0, __arg1, __arg2\\)\\); (pc = \\d+; break;) \\}",
                    "stack.p(yield* _v3($1, \"$5\", $2, $3, $4)); $6");
            // Rule 15b: void-return variant of Rule 15.
            s = applyVirtualRule(s,
                    "stack\\.p\\(([a-zA-Z_\\$][\\w\\$]*(?:\\[\\d+\\])*(?:\\[\"[\\w\\$]+\"\\])*)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*\\{ let __arg2 = stack\\.q\\(\\); let __arg1 = stack\\.q\\(\\); let __arg0 = stack\\.q\\(\\); yield\\* _v3\\(stack\\.q\\(\\), \"([^\"]+)\", __arg0, __arg1, __arg2\\); (pc = \\d+; break;) \\}",
                    "yield* _v3($1, \"$5\", $2, $3, $4); $6");
            // Rule 16: 4-arg virtual with target + four args all pushed.
            s = applyVirtualRule(s,
                    "stack\\.p\\(([a-zA-Z_\\$][\\w\\$]*(?:\\[\\d+\\])*(?:\\[\"[\\w\\$]+\"\\])*)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*\\{ let __arg3 = stack\\.q\\(\\); let __arg2 = stack\\.q\\(\\); let __arg1 = stack\\.q\\(\\); let __arg0 = stack\\.q\\(\\); stack\\.p\\(yield\\* _v4\\(stack\\.q\\(\\), \"([^\"]+)\", __arg0, __arg1, __arg2, __arg3\\)\\); (pc = \\d+; break;) \\}",
                    "stack.p(yield* _v4($1, \"$6\", $2, $3, $4, $5)); $7");
            // Rule 16b: void-return variant of Rule 16.
            s = applyVirtualRule(s,
                    "stack\\.p\\(([a-zA-Z_\\$][\\w\\$]*(?:\\[\\d+\\])*(?:\\[\"[\\w\\$]+\"\\])*)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*\\{ let __arg3 = stack\\.q\\(\\); let __arg2 = stack\\.q\\(\\); let __arg1 = stack\\.q\\(\\); let __arg0 = stack\\.q\\(\\); yield\\* _v4\\(stack\\.q\\(\\), \"([^\"]+)\", __arg0, __arg1, __arg2, __arg3\\); (pc = \\d+; break;) \\}",
                    "yield* _v4($1, \"$6\", $2, $3, $4, $5); $7");
            // Rule 10b: void-return variant of Rule 10 (2-arg virtual).
            s = applyVirtualRule(s,
                    "stack\\.p\\(([a-zA-Z_\\$][\\w\\$]*(?:\\[\\d+\\])*(?:\\[\"[\\w\\$]+\"\\])*)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*\\{ let __arg1 = stack\\.q\\(\\); let __arg0 = stack\\.q\\(\\); yield\\* _v2\\(stack\\.q\\(\\), \"([^\"]+)\", __arg0, __arg1\\); (pc = \\d+; break;) \\}",
                    "yield* _v2($1, \"$4\", $2, $3); $5");
            // Rule 18: collapse the straight-line call-result temp.
            //   { let __result = <call-expr>; X = __result; }
            //     → X = <call-expr>;
            // The temp is created and consumed in the same block with
            // exactly one use, and a JS assignment fully evaluates its
            // RHS before the store, so the rewrite cannot change
            // semantics even when X also appears inside the call
            // expression (``b = yield* _v0(b, ...)``). This is the
            // single largest scaffolding pattern in the straight-line
            // emitter's output (one per non-void invocation).
            s = rx(s, 
                    "\\{\\s*let __result = ((?:yield\\* )?[^;]+);\\s*([\\w\\$]+(?:\\[\\d+\\])?) = __result;\\s*\\}",
                    "$2 = $1;");
            // Rule 18b: identity copy-pair.
            //   X = Y;  Y = X;     →  X = Y;
            // The second statement re-stores Y's own value.
            s = rx(s, 
                    "(\\s)([\\w\\$]+) = ([\\w\\$]+);\\s+\\3 = \\2;",
                    "$1$2 = $3;");
            // Rule 17: array load (AALOAD/IALOAD/BALOAD/CALOAD/SALOAD)
            // with inlined array + index pushes.
            //   stack.p(A); stack.p(I);
            //   { let idx=stack.q(); let arr=stack.q(); stack.p(_A(arr, idx)); pc=N; break; }
            //     → stack.p(_A(A, I)); pc=N; break;
            // _A can throw (AIOOBE / NPE) so we retain the pc advance.
            s = rx(s, 
                    "stack\\.p\\(([^;(){},]+)\\);?\\s*stack\\.p\\(([^;(){},]+)\\);?\\s*\\{ let idx = stack\\.q\\(\\); let arr = stack\\.q\\(\\); stack\\.p\\(_A\\(arr, idx\\)\\); (pc = \\d+; break;) \\}",
                    "stack.p(_A($1, $2)); $3");
        } while (!prev.equals(s));
        // Post-pass: drop straight-line slot / local declarations
        // (``let sN;`` / ``let lN;``) whose name is never referenced
        // elsewhere in the method body. Rule 13 / 14 and the
        // slot-propagation rewrites above often eliminate the only
        // remaining use of a slot, leaving its bare declaration as
        // dead bytes. Each dead decl is ~8 chars.
        s = removeDeadLetDecls(s);
        // Compress ``stack[stack.length - 1]`` (DUP-style peek) to
        // ``stack.t()``. The runtime adds
        // ``Array.prototype.t = function(){return this[this.length-1];}``
        // alongside the existing ``.p``/``.q`` push/pop helpers.
        // ~10 chars saved per occurrence; 3k+ occurrences in the
        // Initializr build = ~30 KiB raw.
        s = rx(s, "stack\\[stack\\.length - 1\\]", "stack.t()");
        // Post-pass: strip ``case N:`` labels that aren't actually
        // jump targets (no ``pc=N`` writes them anywhere in the body
        // and they're not a try/catch handler / start / end pc, and
        // they're not the entry case 0). About 30% of the case
        // labels in our switch+pc emit are dead -- 40k+ instances on
        // Initializr's translated_app.js (~340 KB raw / ~30 KB gz).
        //
        // Why does the translator emit them at all? ``computeJumpTargets``
        // adds ``i+1`` to the target set for non-throwing-checked
        // instructions so the switch+pc emit doesn't accidentally
        // drop their body via ``!isTarget && !blockOpen`` -> continue.
        // The result is a label at every "could-throw" boundary. By
        // the time we get here all the bodies have been emitted, so
        // the labels themselves are pure overhead.
        s = stripDeadCaseLabels(s);
        // Collapse ``pc = N; break } case N: {`` immediate-jump
        // sequences when N is set in exactly one place. The runtime
        // does ``set pc, exit switch, re-enter switch via for(;;),
        // dispatch to case N`` — a no-op when N is the immediately
        // following case and nothing else jumps there. Saves
        // ``pc = N; break } case N: {`` (≈18 chars) per match.
        // esbuild --minify-syntax already collapses many of these,
        // but only when the case body is empty / pure-comment;
        // ours aren't, so esbuild leaves them. We do it here.
        s = collapseUniqueImmediateCaseFallthrough(s);
        // Final pass: shorten the per-method local registers ``stack``
        // → ``S`` and ``locals`` → ``L``. They appear ~210k times
        // (stack.p / stack.q / locals[N] / let stack=… / let locals=…)
        // in the Initializr translated_app.js — renaming to single
        // chars saves ~1.1 MiB raw of identifier bytes (~13% of the
        // generated JS) before brotli, and ~120 KiB after. The peephole
        // rules above all operate on the long names so they keep firing
        // unchanged; the rename runs strictly after every other peephole
        // has finished. Strings (``"..."`` / ``'...'``) are excluded so
        // theme-key literals containing the word ``stack`` survive.
        s = shortenStackAndLocals(s);
        // Final size pass: merge consecutive ``S.p(X),S.p(Y)`` into
        // ``S.p(X,Y)``. ``Array.prototype.push(...args)`` pushes
        // every argument in order, so multi-arg push is
        // semantically identical to a comma-sequence of single
        // pushes (X is fully evaluated before Y in both forms).
        // Conservative shape: each push arg captured as
        // ``[^,(){}]+`` -- bails if the arg contains a comma or
        // any bracket. That excludes ``yield*$fn(a,b)`` / ``L[0]``
        // etc., but matches the simpler literal / identifier /
        // dot-property pushes. Iterate so 3+ chains collapse to a
        // single multi-arg call.
        // The translator's per-instruction emit puts each push on
        // its own statement, so the body shape we see at this
        // point is ``S.p(X);\n  S.p(Y);`` (newline + indent
        // between pushes), not ``S.p(X),S.p(Y)``. Esbuild
        // collapses ``;`` to ``,`` later. We do the merge here so
        // the pre-minify text already carries the multi-arg push,
        // which then survives any further peephole and esbuild
        // passes intact.
        String prevS;
        do {
            prevS = s;
            // Simple-arg variadic merge. We do NOT merge when the
            // second push is a ``yield*`` -- that would defer the
            // first push past a yield boundary, which moves the
            // first arg's value out of the worker's stack while a
            // potential exception thrown from the yielded callee
            // is being unwound. ``_E(__cn1TryCatch, pc, err, S)``
            // dispatches catch handlers using the current depth of
            // ``S``; missing one entry breaks the handler's stack
            // expectation and surfaces as a NullPointerException
            // deep in the resume path. Keep yields out of the
            // multi-arg push merge.
            s = rx(s, "S\\.p\\(([^,(){}]+)\\)\\s*[;,]\\s*S\\.p\\(([^,(){}]+)\\)",
                    "S.p($1,$2)");
        } while (!prevS.equals(s));
        // Replace the locals frame array with named locals.
        // ``let L = _F(N, T, A1, A2, ...)`` is the switch+pc
        // prelude; uses are ``L[0]``, ``L[1]``, etc. Each ``L[i]``
        // is 4 chars; replacing with ``l<i>`` (e.g. ``l3``) saves
        // ~2 chars per access. Initializr has ~80k accesses, so
        // ~160 KiB raw savings. The straight-line emission path
        // already uses named ``l0, l1, ...`` locals, so we're
        // bringing the switch+pc emit in line with it.
        s = renameLocalsArrayToNamedLocals(s);
        // Collapse ``S.p(yield*X(args)),l<N>=S.q()`` into a direct
        // ``l<N>=yield*X(args)``. The push-yield-pop sequence is
        // a JVM ASTORE following an INVOKESPECIAL/INVOKEVIRTUAL
        // -- after collapse merged the case bodies, the push and
        // pop end up adjacent in the same case, but the existing
        // peephole rules (which target receiver+arg setup pre-
        // call) don't recognize this post-call shape. Saves ~6
        // chars per match. Conservative: arg list captured as
        // either a balanced single-paren group or no inner
        // parens, so calls whose args contain other generator
        // invocations (``yield*$Y(...)`` nested inside) fall out.
        // Iterates so chained patterns collapse fully.
        // Pre-minify, the per-instruction emit puts each statement
        // on its own line with leading whitespace, so the boundary
        // between the push-yield call and the next pop-store is
        // ``;\n        `` (or post-collapse: ``;`` between merged
        // case bodies). Match flexibly so the regex fires both
        // pre- and post-merge.
        // Collapse ``S.p(X); return S.q();`` -> ``return X;``.
        // JVM IRETURN/ARETURN-after-push emits a push immediately
        // followed by a pop-and-return; net effect is just
        // ``return X``. ~2,000 sites on Initializr; ~10 chars
        // saved per match. esbuild --minify-syntax later
        // transforms our intermediate form into ``return
        // S.p(X),S.q()`` via comma-sequence shortcut, but
        // collapsing here happens BEFORE that and produces a
        // shorter ``return X`` directly.
        do {
            prevS = s;
            s = rx(s, 
                    "S\\.p\\(([^,(){}]+)\\)\\s*;\\s*return\\s+S\\.q\\(\\)",
                    "return $1");
        } while (!prevS.equals(s));
        do {
            prevS = s;
            // Function name allowed shapes: ``cn1_<long>`` (pre-
            // mangler) or ``$<short>`` (post-mangler). Mangler is
            // a Python script that runs AFTER the translator, so
            // at this point we always see the cn1_<long> form, but
            // accept either to be future-proof.
            s = rx(s, 
                    "S\\.p\\((yield\\*\\s*[\\w$]+\\((?:[^()]|\\([^()]*\\))*\\))\\)\\s*[,;]\\s*l(\\d+)\\s*=\\s*S\\.q\\(\\)",
                    "l$2=$1");
        } while (!prevS.equals(s));
        // Final structural change: replace the dynamic ``S`` array
        // (``S.p(X)`` / ``S.q()`` push/pop) with named registers
        // ``s0, s1, ...``. The translator emits an interpreter loop
        // whose stack is unbounded but bytecode verifier guarantees
        // a UNIQUE stack depth at the entry to every case label.
        // We forward-propagate that depth from ``case 0`` and rewrite
        // each case body to use the absolute slot number as a register
        // name. Saves ~2 chars per push and ~3 per pop -- on the order
        // of ~250 KiB raw on the Initializr bundle -- and gives esbuild
        // / engines more leverage to coalesce reads. Bails on methods
        // with try-catch (``_E`` operates on the live ``S`` array) and
        // anything whose textual shape doesn't fit the expected
        // ``case N: { ... }`` block emit.
        s = rewriteStackToRegisters(s);
        // Strip the wrapping ``{ ... }`` around case bodies that don't
        // declare any block-scoped binding. The translator always emits
        // ``case N: { body }`` so it can wrap ``let v = ...; ...`` /
        // ``let _0 = ...; ...`` sub-blocks for ASTORE and arg-marshalling
        // sequences without scope leakage. After
        // ``rewriteStackToRegisters`` collapses S.p/S.q to register
        // assignments, many cases reduce to ``s<N>=...; pc=M; break;``
        // -- no ``let`` at the case-body level, so the wrapping block is
        // pure overhead. esbuild keeps the braces because the body
        // contains a ``break`` statement which it doesn't recognize as
        // safe to unwrap. We strip them here.
        s = stripUnneededCaseBraces(s);
        // Strip dead ``{pc=N;break}`` blocks that follow an
        // unconditional ``return`` or ``throw``. JavaC emits a synthetic
        // GOTO at the end of every switch-case body whose statements
        // return -- our per-instruction emit faithfully translates that
        // GOTO into a ``{pc=N;break;}`` trailer, which the JS engine
        // (and Firefox / Chrome devtools) report as ``unreachable code
        // after return statement``. Strip those trailers so the bundle
        // doesn't ship dead bytes AND so the fold passes below see a
        // clean pc-reference graph (a pc-bump inside a dead block was
        // previously counted as a live target and blocked legal folds).
        s = stripDeadCodeAfterTerminator(s);
        // Inline unique-source goto chains. After register-rewrite +
        // brace-strip, many switch+pc methods boil down to chains of
        // ``case M: ..., pc=N; break;`` → ``case N: ...; pc=Q; break;``
        // where each ``pc=N`` reference is the ONLY one in the method.
        // The case label is then pure overhead — we can move case N's
        // body inline at the source and drop the label entirely. The
        // existing ``collapseUniqueImmediateCaseFallthrough`` only
        // handled IMMEDIATELY adjacent cases (and its post-rewrite
        // pattern no longer matches, since brace-strip removed the
        // ``}`` between break and the next case label). This pass
        // handles non-adjacent forward gotos and iterates to fixed
        // point, dissolving entire linear chains.
        s = inlineUniqueSourceCases(s);
        // The translator emits ``function*?<name>(T, A1, A2){let l0=T,
        // l1=A1, l2=A2, ...;`` — i.e., the params are named after the
        // shortened ``__cn1This`` / ``__cn1Arg<N>`` aliases (T and AN)
        // and then the prelude copies them into named locals lN. JS
        // function params are themselves local bindings, so naming the
        // params lN directly lets us drop the copy entirely. Saves
        // ~3-5 chars per arg per method.
        s = renameParamsToLocals(s);
        // After all the structural folds, many methods reduce to a
        // single ``case 0:`` with a body that terminates and has no
        // ``pc=`` references. The surrounding ``for(;;) switch(pc) {
        // case 0: BODY default:return }`` wrapper is then redundant
        // dispatch -- the for-loop iterates exactly once before BODY
        // terminates. Strip the wrapper.
        s = stripSingleCaseSwitchWrapper(s);
        // FINAL pass: rename per-method local identifiers to single-
        // letter aliases. Saves ~300+ KiB raw on Initializr because
        // ``s0``, ``s1``, ``l0``, ``pc`` etc. account for the bulk of
        // identifier bytes — TeaVM uses ``a``, ``b``, ``c`` etc. for
        // the same purpose. esbuild's ``--minify-identifiers`` would
        // also rename them but renames TOP-LEVEL too, breaking
        // cross-file dispatch (our $XX short-form names are referenced
        // from parparvm_runtime.js / port.js). A per-method local-only
        // rewrite avoids that.
        s = renameLocalsToShortAliases(s);
        // Re-run the dead-code-after-terminator strip. inlineUniqueSourceCases
        // can fold a body containing a return into a position whose source
        // case still had a trailing ``{pc=N;break}`` tail (the synthetic
        // GOTO JavaC emits at end-of-switch). The first pass didn't see
        // the dead block because the return came from a DIFFERENT case at
        // that point; after the fold the return and dead block are adjacent
        // siblings. Cheap pass to run again.
        s = stripDeadCodeAfterTerminator(s);
        return s;
    }


    /**
     * Find ``let L=_F(N,arg0,arg1,...);`` (or with whitespace)
     * and convert to named local-variable declarations
     * ``let l0=arg0,l1=arg1,...,lN-1;``. Then replace every
     * ``L[i]`` access in the body with ``l<i>``. Per-method --
     * only fires for methods that emitted the full switch+pc
     * locals frame; straight-line methods don't have ``_F`` and
     * already use named locals.
     */
    private static String renameLocalsArrayToNamedLocals(String body) {
        // Try the _F prelude first: ``let L=_F(N, T, A1, A2, ...);``
        com.codename1.tools.translator.regex.Pattern letL = com.codename1.tools.translator.regex.Pattern.compile(
                "let\\s+L\\s*=\\s*_F\\s*\\(\\s*(\\d+)\\s*((?:,[^,()]+)*)\\s*\\)\\s*;");
        com.codename1.tools.translator.regex.Matcher m = letL.matcher(body);
        if (!m.find()) {
            // Fall back to the _N prelude (long/double-arg methods):
            //   ``let L=_N(N); ...; L[0]=T; L[1]=A1; L[2]=null; L[3]=A2; ...``
            // The L[i]=expr; assignments aren't comma-listed; they
            // appear as separate statements right after the _N call
            // (interleaved with ``let S=[];`` and ``let pc=0;`` --
            // the assignments themselves are contiguous though).
            return renameLocalsNPrelude(body);
        }
        int totalSize;
        try {
            totalSize = Integer.parseInt(m.group(1));
        } catch (NumberFormatException e) {
            return body;
        }
        if (totalSize <= 0 || totalSize > 256) {
            // Sanity bound: avoid pathological sizes.
            return body;
        }
        // Collect comma-separated args (group(2) starts with leading
        // comma if present).
        java.util.List<String> args = new java.util.ArrayList<String>();
        String tail = m.group(2);
        if (tail != null && !tail.isEmpty()) {
            // Skip leading comma, then split on `,` -- args are
            // captured as ``[^,()]`` so they have no commas/parens.
            String[] parts = split(tail.substring(1), ",");
            for (String p : parts) {
                args.add(p.trim());
            }
        }
        // Build the replacement: declarations for slots 0..totalSize-1.
        StringBuilder repl = new StringBuilder();
        repl.append("let ");
        for (int i = 0; i < totalSize; i++) {
            if (i > 0) {
                repl.append(",");
            }
            repl.append("l").append(i);
            if (i < args.size()) {
                repl.append("=").append(args.get(i));
            }
        }
        repl.append(";");
        // Replace the matched ``let L=_F(...);`` and rewrite L[i] in
        // the rest of the body. We do NOT touch L[i] inside string
        // literals; the walker tracks string state to be safe.
        StringBuilder out = new StringBuilder(body.length());
        out.append(body, 0, m.start());
        out.append(repl);
        int rest = m.end();
        char inString = 0;
        for (int i = rest; i < body.length(); ) {
            char c = body.charAt(i);
            if (inString != 0) {
                out.append(c);
                if (c == '\\' && i + 1 < body.length()) {
                    out.append(body.charAt(i + 1));
                    i += 2; continue;
                }
                if (c == inString) inString = 0;
                i++; continue;
            }
            if (c == '"' || c == '\'' || c == '`') {
                out.append(c);
                inString = c;
                i++; continue;
            }
            // Match ``L[<digits>]`` -- ensure we're not inside a
            // larger identifier (``XL[0]`` shouldn't be touched,
            // though that pattern shouldn't occur here).
            if (c == 'L' && i + 1 < body.length() && body.charAt(i + 1) == '[') {
                if (i == rest || !isIdentPart(body.charAt(i - 1))) {
                    int end = i + 2;
                    int numStart = end;
                    while (end < body.length() && Character.isDigit(body.charAt(end))) {
                        end++;
                    }
                    if (end > numStart && end < body.length() && body.charAt(end) == ']') {
                        out.append('l').append(body, numStart, end);
                        i = end + 1;
                        continue;
                    }
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    /**
     * Variant for methods using the _N(N) prelude (double/long
     * arguments). The emit shape is
     *   ``let L=_N(N);let S=[];let pc=0;L[0]=T;L[1]=A1; ...``
     * Match the ``let L=_N(N);`` and the run of ``L[i]=expr;``
     * statements that follow (interleaved with the ``let S=[]``
     * / ``let pc=0`` lines), then rewrite to a single
     * ``let l0=T,l1=A1,l2,l3,...`` named-local declaration.
     * Gracefully bails if the shape doesn't fully match.
     */
    private static String renameLocalsNPrelude(String body) {
        com.codename1.tools.translator.regex.Pattern letN = com.codename1.tools.translator.regex.Pattern.compile(
                "let\\s+L\\s*=\\s*_N\\s*\\(\\s*(\\d+)\\s*\\)\\s*;");
        com.codename1.tools.translator.regex.Matcher m = letN.matcher(body);
        if (!m.find()) {
            return body;
        }
        int totalSize;
        try {
            totalSize = Integer.parseInt(m.group(1));
        } catch (NumberFormatException e) {
            return body;
        }
        if (totalSize <= 0 || totalSize > 256) {
            return body;
        }
        // Walk forward from the match end, collecting any
        // ``L[i]=expr;`` statements (and skipping over the
        // intervening ``let S=[];`` / ``let pc=0;`` lines).
        java.util.Map<Integer, String> initExprs = new java.util.HashMap<Integer, String>();
        int scanPos = m.end();
        com.codename1.tools.translator.regex.Pattern lAssign = com.codename1.tools.translator.regex.Pattern.compile(
                "L\\[(\\d+)\\]\\s*=\\s*([^;]+);");
        com.codename1.tools.translator.regex.Pattern letPrelude = com.codename1.tools.translator.regex.Pattern.compile(
                "\\s*let\\s+S\\s*=\\s*\\[\\s*\\]\\s*;|\\s*let\\s+pc\\s*=\\s*0\\s*;|\\s+");
        while (scanPos < body.length()) {
            com.codename1.tools.translator.regex.Matcher pre = letPrelude.matcher(body).region(scanPos, body.length());
            pre.useAnchoringBounds(true);
            if (pre.lookingAt()) {
                scanPos = pre.end();
                continue;
            }
            com.codename1.tools.translator.regex.Matcher la = lAssign.matcher(body).region(scanPos, body.length());
            la.useAnchoringBounds(true);
            if (la.lookingAt()) {
                int idx;
                try {
                    idx = Integer.parseInt(la.group(1));
                } catch (NumberFormatException nfe) {
                    break;
                }
                if (idx < 0 || idx >= totalSize) break;
                String expr = la.group(2).trim();
                // Don't overwrite an earlier assignment for the
                // same slot -- we only inline the FIRST.
                if (!initExprs.containsKey(idx)) {
                    initExprs.put(idx, expr);
                }
                scanPos = la.end();
                continue;
            }
            break;
        }
        if (initExprs.isEmpty()) {
            return body;
        }
        // Build merged decl ``let l0=expr0,l1=expr1,...,lN-1;``
        // where slots without an init expression decl with no value.
        StringBuilder repl = new StringBuilder();
        repl.append("let ");
        for (int i = 0; i < totalSize; i++) {
            if (i > 0) repl.append(",");
            repl.append("l").append(i);
            String expr = initExprs.get(i);
            if (expr != null) {
                repl.append("=").append(expr);
            }
        }
        repl.append(";");

        // Replace the matched ``let L=_N(N);`` and consume the
        // assignment statements + intermixed prelude lines we
        // walked over. The ``let S=[];`` / ``let pc=0;`` are
        // re-emitted before the merged decl so they're still in
        // scope.
        StringBuilder out = new StringBuilder(body.length());
        out.append(body, 0, m.start());
        out.append("let S=[];let pc=0;");
        out.append(repl);

        // Now rewrite L[i] → l<i> in the rest of the body, skipping
        // string literals.
        char inString = 0;
        for (int i = scanPos; i < body.length(); ) {
            char c = body.charAt(i);
            if (inString != 0) {
                out.append(c);
                if (c == '\\' && i + 1 < body.length()) {
                    out.append(body.charAt(i + 1));
                    i += 2; continue;
                }
                if (c == inString) inString = 0;
                i++; continue;
            }
            if (c == '"' || c == '\'' || c == '`') {
                out.append(c);
                inString = c;
                i++; continue;
            }
            if (c == 'L' && i + 1 < body.length() && body.charAt(i + 1) == '[') {
                if (i == scanPos || !isIdentPart(body.charAt(i - 1))) {
                    int end = i + 2;
                    int numStart = end;
                    while (end < body.length() && Character.isDigit(body.charAt(end))) {
                        end++;
                    }
                    if (end > numStart && end < body.length() && body.charAt(end) == ']') {
                        out.append('l').append(body, numStart, end);
                        i = end + 1;
                        continue;
                    }
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    /**
     * Rename whole-word ``stack`` → ``S``, ``locals`` → ``L``,
     * ``__cn1ThisObject`` → ``T``, and ``__cn1Arg<N>`` → ``A<N>`` in
     * a method body, skipping string literals and comments. All four
     * identifiers are emitter-private — they appear only in
     * ``appendMethodImpl`` (and a couple of straight-line setup
     * helpers that share the same name space) — so a per-method
     * rename is safe. Strings (``"..."`` / ``'...'`` / template
     * literals) are tracked so theme-key strings or mangled
     * symbol-table literals like ``"$T"`` / ``"$A2"`` are preserved.
     *
     * Per-method savings on the Initializr translated_app.js
     * (post-esbuild minify):
     *   - stack / locals: ~1.3 MiB raw, ~120 KiB gzip
     *   - __cn1ThisObject / __cn1Arg<N>: ~660 KiB raw, ~70 KiB gzip
     */
    private static String shortenStackAndLocals(String body) {
        int len = body.length();
        if (len == 0) {
            return body;
        }
        StringBuilder out = new StringBuilder(len);
        int i = 0;
        char inString = 0;
        boolean inLineComment = false;
        boolean inBlockComment = false;
        while (i < len) {
            char c = body.charAt(i);
            if (inLineComment) {
                out.append(c);
                if (c == '\n') {
                    inLineComment = false;
                }
                i++;
                continue;
            }
            if (inBlockComment) {
                out.append(c);
                if (c == '*' && i + 1 < len && body.charAt(i + 1) == '/') {
                    out.append(body.charAt(i + 1));
                    i += 2;
                    inBlockComment = false;
                    continue;
                }
                i++;
                continue;
            }
            if (inString != 0) {
                out.append(c);
                if (c == '\\' && i + 1 < len) {
                    out.append(body.charAt(i + 1));
                    i += 2;
                    continue;
                }
                if (c == inString) {
                    inString = 0;
                }
                i++;
                continue;
            }
            if (c == '"' || c == '\'' || c == '`') {
                out.append(c);
                inString = c;
                i++;
                continue;
            }
            if (c == '/' && i + 1 < len) {
                char nx = body.charAt(i + 1);
                if (nx == '/') {
                    out.append(c).append(nx);
                    i += 2;
                    inLineComment = true;
                    continue;
                }
                if (nx == '*') {
                    out.append(c).append(nx);
                    i += 2;
                    inBlockComment = true;
                    continue;
                }
            }
            if ((c == 's' || c == 'l' || c == '_') && isIdentStart(body, i)) {
                int end = i + 1;
                while (end < len && isIdentPart(body.charAt(end))) {
                    end++;
                }
                String word = body.substring(i, end);
                if ("stack".equals(word)) {
                    out.append('S');
                } else if ("locals".equals(word)) {
                    out.append('L');
                } else if ("__cn1ThisObject".equals(word)) {
                    out.append('T');
                } else if (word.length() > 7
                        && word.charAt(0) == '_'
                        && word.charAt(1) == '_'
                        && word.startsWith("__cn1Arg")
                        && allDigits(word, 8)) {
                    // ``__cn1Arg<N>`` → ``A<N>``. Only collapse when
                    // the suffix is purely numeric so we don't catch
                    // hypothetical future names like ``__cn1ArgList``.
                    out.append('A').append(word, 8, word.length());
                } else if (word.length() > 5
                        && word.charAt(0) == '_'
                        && word.charAt(1) == '_'
                        && word.startsWith("__arg")
                        && allDigits(word, 5)) {
                    // ``__arg<N>`` (used inside invoke peephole arg
                    // blocks) -> ``_<N>``. ~25k decl + use sites,
                    // each saves 4 chars (``__arg0`` 6 -> ``_0`` 2).
                    // Distinct from ``__cn1Arg<N>`` (parameter names
                    // at function-scope) handled above.
                    out.append('_').append(word, 5, word.length());
                } else {
                    out.append(word);
                }
                i = end;
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    private static boolean isIdentStart(String body, int i) {
        if (i > 0) {
            char prev = body.charAt(i - 1);
            if (Character.isLetterOrDigit(prev) || prev == '_' || prev == '$') {
                return false;
            }
        }
        return true;
    }

    private static boolean allDigits(String s, int from) {
        if (from >= s.length()) {
            return false;
        }
        for (int k = from; k < s.length(); k++) {
            char ch = s.charAt(k);
            if (ch < '0' || ch > '9') {
                return false;
            }
        }
        return true;
    }

    private static boolean isIdentPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }

    /**
     * Strip ``case N:`` labels from a method body when N is never set
     * via ``pc=N`` AND isn't a try/catch boundary AND isn't the
     * entry case 0. About 30% of the case labels in the switch+pc
     * emit fall into this category — they exist solely because
     * ``computeJumpTargets`` adds ``i+1`` to the target set for
     * non-throwing-checked instructions to keep their bodies from
     * being eliminated, but the resulting label has no real
     * dispatcher pointing at it. By the time we run this post-pass
     * the body has already been emitted, so the labels are pure
     * overhead.
     *
     * Operates only inside the ``switch(pc){ ... default:return}``
     * block; everything outside that scope passes through verbatim.
     * Tracks string state so values like ``_L("case 5:")`` aren't
     * mistakenly stripped (none should be in mangled output, but
     * the walker is cheap insurance).
     */
    private static String stripDeadCaseLabels(String body) {
        // Find the switch(pc){ ... } region. We expect exactly one
        // such block per method body; the case+pc emit is gated on
        // the method needing the interpreter so methods that took
        // the straight-line path don't enter this scope.
        // Translator emits ``switch (pc) {`` (with whitespace);
        // post-peephole rules collapse to ``switch(pc){``. Match
        // either form so this pass works pre- and post-peephole.
        int switchOpen = body.indexOf("switch (pc) {");
        int searchOffset;
        if (switchOpen >= 0) {
            searchOffset = switchOpen + "switch (pc) ".length();
        } else {
            switchOpen = body.indexOf("switch(pc){");
            if (switchOpen < 0) {
                return body;
            }
            searchOffset = switchOpen + "switch(pc)".length();
        }
        int blockOpen = body.indexOf('{', searchOffset);
        if (blockOpen < 0) {
            return body;
        }
        // Brace-balance to find the closing }
        int depth = 1, j = blockOpen + 1;
        char inString = 0;
        while (j < body.length() && depth > 0) {
            char c = body.charAt(j);
            if (inString != 0) {
                if (c == '\\' && j + 1 < body.length()) { j += 2; continue; }
                if (c == inString) { inString = 0; }
            } else if (c == '"' || c == '\'' || c == '`') {
                inString = c;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) break;
            }
            j++;
        }
        if (depth != 0) {
            return body;
        }
        String prefix = body.substring(0, blockOpen + 1);
        String region = body.substring(blockOpen + 1, j);
        String suffix = body.substring(j);

        // Collect every integer that's a real jump target inside the region.
        // Sources:
        //   - ``pc=<expr>`` writes; we extract every digit run from the RHS
        //     so ternaries like ``pc=cond?A:B`` contribute both A and B.
        //   - ``__cn1TryCatch`` table entries ``{s:N,e:M,h:K,t:"..."}``
        //     above the switch — those are part of the prefix, but
        //     handler pcs land in the region's case dispatch via
        //     ``pc=handler`` set by exception unwind, so we already
        //     pick them up via the pc=expr scan. Try-range start/end
        //     pcs in the table can ALSO be reached only via fall-through
        //     within the case run, so they don't strictly need their
        //     own case label — but the runtime's findExceptionHandler
        //     reads pc from the frame and dispatches, so handler pcs
        //     must remain. The pc=expr scan covers the dispatch path.
        java.util.Set<String> liveTargets = new java.util.HashSet<String>();
        // Initial entry pc -- ``pc=0`` is set in the prelude's
        // ``let pc=0`` so case 0 is always reachable.
        liveTargets.add("0");
        // Also scan ``__cn1TryCatch`` table from the prefix for
        // {s:N,e:M,h:K...} so handler / range pcs aren't dropped. The
        // pattern must NOT require anything after the handler: a
        // catch-any entry (every ``finally``) has no ``t:`` and ends
        // ``h:K}``. Requiring ``h:K,`` once left those handlers to
        // survive only by coincidence -- when the handler's first real
        // instruction followed a no-op (a line number) its ``case K:``
        // was stripped, ``_E`` dispatched to the switch's
        // ``default:return``, and the exception passing through the
        // finally vanished (Form.pointerReleased ate every exception an
        // action listener threw).
        com.codename1.tools.translator.regex.Matcher tryRangesPrefix = com.codename1.tools.translator.regex.Pattern.compile(
                "\\{s:(\\d+),e:(\\d+),h:(\\d+)").matcher(prefix);
        while (tryRangesPrefix.find()) {
            liveTargets.add(tryRangesPrefix.group(3));
        }
        com.codename1.tools.translator.regex.Matcher tryRanges = com.codename1.tools.translator.regex.Pattern.compile(
                "\\{s:(\\d+),e:(\\d+),h:(\\d+)").matcher(region);
        while (tryRanges.find()) {
            liveTargets.add(tryRanges.group(3));
        }
        // Match both ``pc=N`` (post-peephole/inline) and ``pc = N``
        // (pre-peephole emission with whitespace). Capture
        // everything up to the next statement terminator (``;`` or
        // closing brace) and let ``digitRun`` pluck out the integer
        // values. We DON'T stop at ``)`` because expressions like
        // ``pc = S.q() == null ? 79 : 57`` would truncate at the
        // ``S.q()`` call's close-paren and miss the real target
        // numerals. Over-marking integer literals from other parts
        // of the same expression (e.g. method args) is safe — it
        // just means we keep an unused case label, never strip a
        // live one.
        com.codename1.tools.translator.regex.Matcher pcWrites = com.codename1.tools.translator.regex.Pattern.compile(
                "pc\\s*=\\s*([^;}]+)").matcher(region);
        com.codename1.tools.translator.regex.Pattern digitRun = com.codename1.tools.translator.regex.Pattern.compile("\\d+");
        while (pcWrites.find()) {
            String rhs = pcWrites.group(1);
            com.codename1.tools.translator.regex.Matcher digits = digitRun.matcher(rhs);
            while (digits.find()) {
                liveTargets.add(digits.group());
            }
        }

        // Now strip ``case N:`` labels not in liveTargets, but ONLY
        // at the top level of the outer switch(pc) -- i.e. brace
        // depth == 0 relative to the region. Java ``switch`` statements
        // in user code are emitted as a NESTED switch inside a case
        // body (``let __switchValue = stack.q()|0; switch(__switchValue)
        // { case 5: pc=12; break; ... }``), and those nested case
        // labels match user values, NOT pc -- they must NOT be
        // touched. Multi-label chains like ``case 5:case 6:case 7:
        // {...}`` are processed label-by-label; if 6 is dead but 5
        // and 7 are live we keep ``case 5:case 7:{...}``. Preserve
        // ``default:`` always.
        StringBuilder out = new StringBuilder(region.length());
        int i = 0;
        char rInString = 0;
        int braceDepth = 0; // 0 == outer switch(pc) body level
        while (i < region.length()) {
            char c = region.charAt(i);
            if (rInString != 0) {
                out.append(c);
                if (c == '\\' && i + 1 < region.length()) {
                    out.append(region.charAt(i + 1));
                    i += 2; continue;
                }
                if (c == rInString) rInString = 0;
                i++; continue;
            }
            if (c == '"' || c == '\'' || c == '`') {
                out.append(c);
                rInString = c;
                i++; continue;
            }
            if (c == '{') {
                out.append(c);
                braceDepth++;
                i++; continue;
            }
            if (c == '}') {
                out.append(c);
                braceDepth--;
                i++; continue;
            }
            // Only consider case labels at the top level of the
            // outer switch. Nested user switches live at depth >= 1.
            if (braceDepth == 0 && region.startsWith("case ", i)) {
                int end = i + 5;
                int numStart = end;
                while (end < region.length() && Character.isDigit(region.charAt(end))) {
                    end++;
                }
                if (end > numStart && end < region.length() && region.charAt(end) == ':') {
                    String num = region.substring(numStart, end);
                    int after = end + 1;
                    if (!liveTargets.contains(num)) {
                        i = after;
                        continue;
                    }
                    out.append(region, i, after);
                    i = after;
                    continue;
                }
            }
            out.append(c);
            i++;
        }
        return prefix + out + suffix;
    }

    /**
     * Collapse ``pc = N; break } case N: {`` (or the post-peephole
     * ``pc=N;break}case N:{``) into a single ``;`` when ``pc = N``
     * appears only at this one site in the method body. The runtime
     * sets pc, exits the switch, re-iterates the for(;;), and
     * dispatches back to ``case N:`` -- a no-op when no other code
     * path reaches case N. Saves ~18 chars per match.
     *
     * Conservative: only fires when (a) the source pc value matches
     * the destination case label, (b) the case has a body (``case
     * N: { ... }`` shape, not bare ``case N:``), and (c) the same
     * integer appears exactly once after ``pc = `` / ``pc=``
     * elsewhere in the method body. esbuild --minify-syntax catches
     * empty-body case fall-throughs but won't merge case bodies
     * across yields, so most of our hits are residual.
     */
    private static String collapseUniqueImmediateCaseFallthrough(String body) {
        int switchOpen = body.indexOf("switch (pc) {");
        int searchOffset;
        if (switchOpen >= 0) {
            searchOffset = switchOpen + "switch (pc) ".length();
        } else {
            switchOpen = body.indexOf("switch(pc){");
            if (switchOpen < 0) {
                return body;
            }
            searchOffset = switchOpen + "switch(pc)".length();
        }
        int blockOpen = body.indexOf('{', searchOffset);
        if (blockOpen < 0) {
            return body;
        }
        int depth = 1, j = blockOpen + 1;
        char inString = 0;
        while (j < body.length() && depth > 0) {
            char c = body.charAt(j);
            if (inString != 0) {
                if (c == '\\' && j + 1 < body.length()) { j += 2; continue; }
                if (c == inString) inString = 0;
            } else if (c == '"' || c == '\'' || c == '`') {
                inString = c;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) break;
            }
            j++;
        }
        if (depth != 0) return body;
        String prefix = body.substring(0, blockOpen + 1);
        String region = body.substring(blockOpen + 1, j);
        String suffix = body.substring(j);

        // Count occurrences of every digit literal that appears as
        // a target in any ``pc = <expr>`` write. Critical: a
        // ``pc = cond ? 5 : 3`` expression sets pc to 5 OR 3, so
        // both are reached -- if we only counted direct ``pc=N``
        // assignments we'd undercount and incorrectly collapse a
        // case that's still reachable via a ternary, producing a
        // runtime NPE (default:return falls off the case dispatch).
        // ``[^;}]+`` matches up to the next statement terminator
        // (``)`` is allowed inside the RHS so calls like
        // ``S.q() == null`` don't truncate); then digit-run
        // extraction grabs every integer literal mentioned.
        java.util.Map<String, Integer> pcCount = new java.util.HashMap<String, Integer>();
        com.codename1.tools.translator.regex.Matcher pcWrites = com.codename1.tools.translator.regex.Pattern.compile(
                "pc\\s*=\\s*([^;}]+)").matcher(region);
        com.codename1.tools.translator.regex.Pattern digitRun = com.codename1.tools.translator.regex.Pattern.compile("\\d+");
        while (pcWrites.find()) {
            String rhs = pcWrites.group(1);
            com.codename1.tools.translator.regex.Matcher digits = digitRun.matcher(rhs);
            while (digits.find()) {
                String num = digits.group();
                Integer prev = pcCount.get(num);
                pcCount.put(num, prev == null ? 1 : prev + 1);
            }
        }

        // Apply: ``pc = N; break; } case N: {`` (and the no-space
        // variant). The trailing ``{`` opens a new case body that
        // we want to merge with the prior one, so we just replace
        // the whole stretch with ``;``. This collapses two case
        // bodies into one syntactically.
        com.codename1.tools.translator.regex.Pattern pat = com.codename1.tools.translator.regex.Pattern.compile(
                "pc\\s*=\\s*(\\d+)\\s*;\\s*break\\s*;?\\s*\\}\\s*case\\s+(\\d+)\\s*:\\s*\\{");
        com.codename1.tools.translator.regex.Matcher m = pat.matcher(region);
        StringBuilder out = new StringBuilder(region.length());
        int last = 0;
        while (m.find()) {
            String src = m.group(1);
            String dst = m.group(2);
            if (!src.equals(dst)) continue;
            Integer count = pcCount.get(src);
            if (count == null || count != 1) continue;
            out.append(region, last, m.start());
            // Replace with empty (just falls through into the body
            // that came after ``case N: {``).
            last = m.end();
        }
        if (last == 0) return body;
        out.append(region, last, region.length());
        return prefix + out + suffix;
    }


    /**
     * Scan ``body`` for ``let (s|l)N;`` declarations and drop any
     * whose identifier doesn't appear anywhere else. The check uses a
     * word-boundary regex so ``l1`` doesn't accidentally match inside
     * ``l10``, ``locals1``, or similar. Runs once after the fixed-
     * point peephole pass — dropping a decl can't enable further
     * rewrites, so one pass suffices.
     */
    private static String removeDeadLetDecls(String body) {
        com.codename1.tools.translator.regex.Pattern declPattern = com.codename1.tools.translator.regex.Pattern.compile(
                "  let ([sl]\\d+);\\n");
        com.codename1.tools.translator.regex.Matcher m = declPattern.matcher(body);
        StringBuilder out = new StringBuilder(body.length());
        int last = 0;
        while (m.find()) {
            String ident = m.group(1);
            // Count word-boundary occurrences of ``ident`` in the
            // WHOLE body (not just post-decl): a later assignment
            // might reassign the slot without reading, in which case
            // the decl is still dead. Any use (read or write)
            // elsewhere keeps the decl alive.
            int count = countWholeIdentifier(body, ident);
            // The decl itself contributes one occurrence; anything
            // else means the slot is used.
            if (count > 1) {
                continue;
            }
            out.append(body, last, m.start());
            last = m.end();
        }
        if (last == 0) {
            return body;
        }
        out.append(body, last, body.length());
        return out.toString();
    }

    private static int countWholeIdentifier(String body, String ident) {
        int count = 0;
        int from = 0;
        int len = ident.length();
        while ((from = body.indexOf(ident, from)) >= 0) {
            char before = from > 0 ? body.charAt(from - 1) : ' ';
            int endIdx = from + len;
            char after = endIdx < body.length() ? body.charAt(endIdx) : ' ';
            boolean leftOk = !Character.isLetterOrDigit(before) && before != '_' && before != '$';
            boolean rightOk = !Character.isLetterOrDigit(after) && after != '_' && after != '$';
            if (leftOk && rightOk) {
                count++;
            }
            from += len;
        }
        return count;
    }

    private static void appendMethodImpl(StringBuilder out, StringBuilder regs, ByteCodeClass cls, BytecodeMethod method) {
        List<Instruction> instructions = method.getInstructions();
        Map<Label, Integer> labelToIndex = buildLabelMap(instructions);
        currentLoopNewSites = loopNewSites(instructions, labelToIndex);
        currentExactLocals = exactLocals(method, instructions);
        String jsMethodName = jsMethodIdentifier(cls, method);
        String jsMethodBodyName = jsMethodBodyIdentifier(cls, method);
        boolean wrappedStaticMethod = isWrappedStaticMethod(method);
        // Suspension flag drives whether the method is emitted as a
        // generator (``function*``) or a plain sync function. Only sync
        // methods can be invoked without the ``yield*`` ceremony, so a
        // mis-classification toward sync would break runtime dispatch.
        // The classifier conservatively defaults to suspending, so this
        // flag is only false when the analysis has proven the body
        // cannot yield the cooperative scheduler.
        boolean methodSuspending = method.isJavascriptSuspending();
        currentEmissionMethodSuspending = methodSuspending;
        String fnKeyword = methodSuspending ? "function* " : "function ";
        out.append(fnKeyword).append(wrappedStaticMethod ? jsMethodBodyName : jsMethodName).append("(");
        boolean first = true;
        if (!method.isStatic()) {
            out.append("__cn1ThisObject");
            first = false;
        }
        List<ByteCodeMethodArg> arguments = method.getArguments();
        for (int i = 0; i < arguments.size(); i++) {
            if (!first) {
                out.append(", ");
            }
            first = false;
            out.append("__cn1Arg").append(i + 1);
        }
        out.append("){\n");
        if (!wrappedStaticMethod && method.isStatic() && !"__CLINIT__".equals(method.getMethodName())
                && classNeedsInitialization(cls.getClsName())) {
            out.append(classInitGuard(cls.getClsName(), methodSuspending, "  "));
        }
        if ("__CLINIT__".equals(method.getMethodName())) {
            appendDeferredStaticFieldInitialization(out, cls);
        }
        if (appendStraightLineMethodBody(out, regs, cls, method, instructions, wrappedStaticMethod ? jsMethodBodyName : jsMethodName, labelToIndex)) {
            if (wrappedStaticMethod && shouldEmitStaticWrapper(method)) {
                appendWrappedStaticMethod(out, cls, method, jsMethodName, jsMethodBodyName);
            }
            return;
        }
        // Both per-method caches are gone now: the virtual-dispatch
        // cache moved to a global ``resolvedVirtualCache`` keyed on
        // className|methodId (see ``jvm.resolveVirtual``), and the
        // class-init cache was dropped because
        // ``jvm.ensureClassInitialized`` already early-returns on its
        // own ``cls.initialized`` flag. The booleans are hard-coded
        // here so the legacy ``appendInstruction(...,
        // usesClassInitCache, usesVirtualDispatchCache)`` signatures
        // don't need cascading edits.
        boolean usesClassInitCache = false;
        boolean usesVirtualDispatchCache = false;
        // Compact frame setup: ``_F(N, thisOrNull, arg1, arg2, ...)``
        // returns a size-N locals array with consecutive slots
        // pre-populated. Saves ~15-30 chars per method vs the previous
        // form of ``_N(N)`` + separate ``locals[i] = ...`` lines.
        // For methods with long/double arguments the extra slot they
        // consume stays as the default ``null`` from ``jvm.aN`` — no
        // special padding needed because the corresponding ``__cn1ArgK``
        // is still the long/double value, and the next ``__cn1ArgK+1``
        // lands at ``localIndex + 2`` via the emitter below. We pass
        // ``null`` in the skipped slot when a long/double arg is
        // present so positional args after it line up correctly.
        boolean hasDoubleOrLong = false;
        for (int i = 0; i < arguments.size(); i++) {
            if (arguments.get(i).isDoubleOrLong()) { hasDoubleOrLong = true; break; }
        }
        if (hasDoubleOrLong) {
            // Keep the explicit-slot emission for long/double-bearing
            // methods so slot layout stays correct without complicating
            // jvm.fr.
            out.append("  let locals = _N(").append(Math.max(1, method.getMaxLocals())).append(");\n");
            out.append("  let stack = [];\n");
            out.append("  let pc = 0;\n");
            if (!method.isStatic()) {
                out.append("  locals[0] = __cn1ThisObject;\n");
            }
            int localIndex = method.isStatic() ? 0 : 1;
            for (int i = 0; i < arguments.size(); i++) {
                out.append("  locals[").append(localIndex).append("] = __cn1Arg").append(i + 1).append(";\n");
                localIndex++;
                if (arguments.get(i).isDoubleOrLong()) {
                    localIndex++;
                }
            }
        } else {
            out.append("  let locals = _F(").append(Math.max(1, method.getMaxLocals()));
            if (!method.isStatic()) {
                out.append(",__cn1ThisObject");
            }
            for (int i = 0; i < arguments.size(); i++) {
                out.append(",__cn1Arg").append(i + 1);
            }
            out.append(");\n");
            out.append("  let stack = [];\n");
            out.append("  let pc = 0;\n");
        }
        // Only emit the exception-dispatch scaffolding when the method
        // actually has a try/catch block. Many simple methods have no
        // exception table, in which case the ``const __cn1TryCatch =
        // []; ... try { switch (pc) { ... } } catch (__cn1Error) {
        // const __handler = jvm.findExceptionHandler(__cn1TryCatch,
        // pc, __cn1Error); if (!__handler) throw __cn1Error; ... }``
        // wrapper is pure overhead (~200 bytes/method, ~5-6 MiB total
        // across an app the size of Initializr). When it is omitted,
        // uncaught JS throws propagate naturally up through the
        // generator's ``yield*`` chain — identical observable
        // semantics without the boilerplate.
        //
        // Kill-switch: flip ``parparvm.js.tryelide.off`` to always
        // emit the wrapper (matches the historical emission).
        boolean forceTryWrapper = System.getProperty("parparvm.js.tryelide.off") != null;
        boolean hasTryCatch = forceTryWrapper || methodHasTryCatch(instructions);
        if (hasTryCatch) {
            appendTryCatchTable(out, instructions, labelToIndex);
        }
        // Cooperative budget yield. ON by default; opt out with
        // ``parparvm.js.preemptYield=0``. Every generator-method invocation
        // checks ``_Yc()`` (counter-amortised wall-clock test against
        // ``__cn1TickStartedAt``) and yields ``_Yv = {op:"sleep",millis:0}``
        // when the budget is exceeded.
        //
        // Without it, a long synchronous stretch (the Initializr's boot-time
        // layout/JSO work on worker-local wrappers) runs as ONE drain step:
        // the worker's event loop starves for tens of seconds, host events
        // queue, the heartbeat stops, and the canvas pointer-events restore
        // handler never runs -- observed as "loads really slowly and ignores
        // drags". The historical overhead concern is largely mooted by the
        // sync-dispatch CHA: hot leaf methods are now plain functions that
        // never reach this check.
        //
        // Sync (non-generator) methods skip this -- they cannot yield.
        if (methodSuspending && !"__CLINIT__".equals(method.getMethodName())
                && !"0".equals(Util.systemProperty("parparvm.js.preemptYield", "1"))) {
            out.append("  if(_Yc())yield _Yv;\n");
        }
        if (emitsMonitor(method)) {
            out.append("  let __cn1Monitor = ").append(method.isStatic() ? "jvm.getClassObject(\"" + cls.getClsName() + "\")" : "__cn1ThisObject").append(";\n");
            // ``yield* _me(...)`` lets the calling green thread park if
            // the monitor is contended; the non-contended case is a
            // fast no-yield. See parparvm_runtime.js ``_me`` /
            // ``monitorEnter``.
            out.append("  ").append(monitorEnterCall("__cn1Monitor")).append(";\n");
            out.append("  try {\n");
        }
        out.append("  while (true) {\n");
        if (hasTryCatch) {
            out.append("    try {\n");
        }
        out.append("    switch (pc) {\n");
        // Merge sequential non-branch-target instructions into a single
        // case block. Each instruction ordinarily emits its body with a
        // trailing ``pc = N+1; break;`` to leave the switch and let the
        // outer ``while(true)`` re-enter at pc N+1. When the next
        // instruction isn't a jump target and isn't itself a branch,
        // we can drop that tail and rely on JS switch fall-through to
        // execute the next instruction's body in the same dispatch
        // iteration. For a typical Initializr method body (long runs of
        // stack / local / field / invoke ops punctuated by occasional
        // jumps), this collapses hundreds of per-case ``pc = N+1;
        // break;`` tails and their closing braces into a single block.
        // Kill-switch for the case-merge optimization. When set, every
        // non-no-op instruction emits its own ``case N: { ... }`` with
        // a real ``pc = N+1; break;`` tail — the pre-merge emission
        // shape. Flip via the JVM system property
        // ``parparvm.js.merge.off``.
        boolean mergeCases = System.getProperty("parparvm.js.merge.off") == null;
        java.util.Set<Integer> jumpTargets = mergeCases
                ? computeJumpTargets(instructions, labelToIndex)
                : java.util.Collections.<Integer>emptySet();
        boolean blockOpen = false;
        // True when the previous emission was a bare ``case N:`` label
        // for a no-op instruction (line number, local var, try/catch
        // range marker, label). The next substantive instruction must
        // open a real block — it supplies the executable body for that
        // no-op label, and control reaches it only via switch
        // fall-through (so it's not in ``jumpTargets`` and would
        // otherwise be elided as dead code).
        boolean pendingBareLabel = false;
        for (int i = 0; i < instructions.size(); i++) {
            Instruction instruction = instructions.get(i);
            // When merging is disabled, treat every non-no-op PC as a
            // jump target so each instruction gets its own
            // self-contained case block.
            boolean isTarget = !mergeCases || i == 0 || jumpTargets.contains(i);
            if (!mergeCases) {
                // Pre-merge path: every non-no-op instruction emits a
                // fully-closed ``case N: { body }`` block with its own
                // pc advance, matching the historical emission.
                if (isPcSkippableNoOp(instruction) && i + 1 < instructions.size()) {
                    out.append("      case ").append(i).append(":\n");
                    continue;
                }
                out.append("      case ").append(i).append(": {\n");
                appendInstruction(out, method, instructions, labelToIndex, instruction, i, usesClassInitCache, usesVirtualDispatchCache);
                out.append("      }\n");
                continue;
            }
            if (isPcSkippableNoOp(instruction) && i + 1 < instructions.size()) {
                // Emit just the case label — fall through into the next
                // instruction's block (which supplies the executable
                // body). If a ``{`` block is currently open, close it
                // first so the case label is syntactically at switch
                // scope rather than inside a previous block.
                if (blockOpen) {
                    out.append("      }\n");
                    blockOpen = false;
                }
                // The bare ``case i:`` label is only reachable if
                // something branches to pc=i (jumpTargets contains i),
                // or if pc starts at i (i == 0). Line numbers and local
                // var range markers are never branch targets, so their
                // labels are dead code. Dropping them still sets
                // pendingBareLabel so the next real instruction opens
                // its own case block — preceding case labels (kept or
                // elided) simply fall through to that block.
                if (i == 0 || jumpTargets.contains(i)) {
                    out.append("      case ").append(i).append(":\n");
                }
                pendingBareLabel = true;
                continue;
            }
            // SAFE STRIP: drop the trailing ``pc = N+1; break;`` when
            // the current instruction is PROVABLY non-throwing AND the
            // next pc isn't a branch target. A general strip is
            // unsafe — if the later instruction in the merged block
            // throws, the frame's pc would still reference the
            // earlier one and exception dispatch might pick the wrong
            // try-range. But when the earlier instruction cannot
            // throw AT ALL (pure stack/local/compute ops, no memory
            // access), conflating its pc with the next is harmless.
            boolean nextIsNewBlock = i + 1 >= instructions.size() || jumpTargets.contains(i + 1);
            boolean isTerminal = isTerminatingInstruction(instruction);
            boolean strip = !isTerminal && !nextIsNewBlock && isNonThrowingInstruction(instruction);
            if (isTarget || pendingBareLabel) {
                if (blockOpen) {
                    out.append("      }\n");
                    blockOpen = false;
                }
                out.append("      case ").append(i).append(": {\n");
                // Pin pc to this block's instruction index BEFORE the
                // body runs. When prior bare-case labels (line numbers,
                // try-range markers) fell through into this block, the
                // pc variable still holds whichever case label the
                // enclosing switch entered on. That's fine for normal
                // control flow — the body's trailing ``pc = N+1; break``
                // overwrites pc before the next switch dispatch — but
                // fatal for exception handling: a throw mid-body invokes
                // ``_E(table, pc, err, ...)`` with the stale entry pc,
                // and findExceptionHandler skips the (otherwise matching)
                // try-range entry whose [s, e) interval starts at a
                // later pc than the bare-case label. Surfaced as
                // InterruptedException uncaught when Thread.sleep
                // threw inside a method whose try-range began past the
                // first merged label. ~7 chars per case block; the
                // correctness win outweighs the size hit.
                if (mergeCases && hasExceptionHandlers(method) && needsPcPin(instructions, i)) {
                    out.append("        pc = ").append(i).append(";\n");
                }
                blockOpen = true;
                pendingBareLabel = false;
            } else if (!blockOpen) {
                continue;
            }
            if (strip) {
                StringBuilder buf = new StringBuilder();
                appendInstruction(buf, method, instructions, labelToIndex, instruction, i, usesClassInitCache, usesVirtualDispatchCache);
                out.append(stripTrailingPcAdvance(buf.toString(), i + 1));
            } else {
                appendInstruction(out, method, instructions, labelToIndex, instruction, i, usesClassInitCache, usesVirtualDispatchCache);
            }
            if ((isTerminal || nextIsNewBlock || !strip) && blockOpen) {
                out.append("      }\n");
                blockOpen = false;
            }
        }
        if (blockOpen) {
            out.append("      }\n");
            blockOpen = false;
        }
        // ``default:return`` guards against a pc landing on an
        // instruction index that the emission loop elided. That
        // happens whenever a throwing instruction's ``pc = i + 1;
        // break;`` tail targets a no-op (LineNumber, LocalVariable
        // range marker) whose bare ``case i+1:`` was dropped by the
        // dead-label elision pass: without a matching ``case``
        // arm, the enclosing ``while (true) switch(pc)`` loop spins
        // on the same pc forever. Keeping the explicit default
        // costs ~14 chars × ~3k methods ≈ 42 KiB but buys a clean
        // method exit in that corner case. Kill-switch
        // ``parparvm.js.defaultreturn.off`` skips the default for
        // experimental builds that also arrange for every pc tail
        // to land on a real label.
        if (System.getProperty("parparvm.js.defaultreturn.off") != null) {
            out.append("    }\n");
        } else {
            out.append("      default:return}\n");
        }
        if (hasTryCatch) {
            // ``_E`` (runtime helper) wraps the repeated catch-block
            // boilerplate: find the matching handler, rethrow if none,
            // otherwise reset the stack to hold the pending exception
            // and return the handler pc. Per-method cost drops from
            // ~150 chars of inlined catch plumbing to ~30 chars.
            out.append("    } catch (__cn1Error) { pc = _E(__cn1TryCatch, pc, __cn1Error, stack); }\n");
        }
        out.append("  }\n");
        if (emitsMonitor(method)) {
            out.append("  } finally {\n");
            out.append("    _mx(__cn1Monitor);\n");
            out.append("  }\n");
        }
        out.append("}\n");
        if (wrappedStaticMethod && shouldEmitStaticWrapper(method)) {
            appendWrappedStaticMethod(out, cls, method, jsMethodName, jsMethodBodyName);
        }
        if ("__CLINIT__".equals(method.getMethodName())) {
            currentClassClinitFn = wrappedStaticMethod ? jsMethodBodyName : jsMethodName;
        }
        if (!method.isStatic() && !method.isConstructor()) {
            String dispatchId = JavascriptNameUtil.dispatchMethodIdentifier(method.getMethodName(), method.getSignature());
            appendPrimaryRegistration(regs, dispatchId, jsMethodName);
        }
    }

    private static boolean isWrappedStaticMethod(BytecodeMethod method) {
        return method.isStatic() && !"__CLINIT__".equals(method.getMethodName());
    }

    /**
     * Non-native static methods have their body emitted as
     * ``$name__impl`` AND a public wrapper ``$name`` that did
     * ``_I(className); return yield* $name__impl(args)``. Every
     * INVOKESTATIC callsite that the emitter produces calls
     * ``$name__impl`` directly (after its own ``_I`` elision logic),
     * so the wrapper has no in-bundle callers. The only reason to
     * keep it is NATIVE static methods, where the ``__impl`` name
     * doesn't exist and the wrapper IS the entry point. Skip the
     * wrapper for non-native statics entirely. Kill-switch
     * ``parparvm.js.staticwrapper.keep`` restores the old behaviour.
     */
    private static boolean shouldEmitStaticWrapper(BytecodeMethod method) {
        // The wrapper is the CANONICAL global-scope name for a
        // static method: runtime / port.js code that references the
        // method by its unsuffixed identifier (``cn1_Cls_m_sig``)
        // relies on it — most importantly ``jvm.setMain`` looks up
        // ``global[cn1_<mainCls>_main_...]`` to obtain the generator
        // factory at boot. Eliding the wrapper for non-native
        // statics saved ~88 KiB after mangling but broke the main
        // entry point and any @JSBody / bindNative overlay that
        // resolves methods through the unsuffixed name. Keep the
        // wrapper for every non-clinit static; the extra bytes are
        // worth the boot-time correctness guarantee.
        //
        // Kill-switch ``parparvm.js.staticwrapper.elide`` re-enables
        // the (aggressive, risky) elision for experimentation.
        if (System.getProperty("parparvm.js.staticwrapper.elide") != null) {
            return method.isNative();
        }
        return true;
    }

    private static void appendWrappedStaticMethod(StringBuilder out, ByteCodeClass cls, BytecodeMethod method, String wrapperName, String bodyName) {
        // Wrapper matches the body's suspension. If the body is sync,
        // the wrapper can be sync too — ``jvm.ensureClassInitialized``
        // runs the clinit generator to completion synchronously and
        // then returns, so the wrapper never yields on that call.
        boolean suspending = method.isJavascriptSuspending();
        out.append(suspending ? "function* " : "function ").append(wrapperName).append("(");
        appendMethodParameters(out, method);
        out.append("){\n");
        if (classNeedsInitialization(cls.getClsName())) {
            out.append(classInitGuard(cls.getClsName(), suspending, "  "));
        }
        out.append("  return ").append(suspending ? "yield* " : "").append(bodyName).append("(");
        appendMethodParameterArguments(out, method);
        out.append(");\n");
        out.append("}\n");
    }

    private static void appendMethodParameters(StringBuilder out, BytecodeMethod method) {
        boolean first = true;
        if (!method.isStatic()) {
            out.append("__cn1ThisObject");
            first = false;
        }
        List<ByteCodeMethodArg> arguments = method.getArguments();
        for (int i = 0; i < arguments.size(); i++) {
            if (!first) {
                out.append(", ");
            }
            first = false;
            out.append("__cn1Arg").append(i + 1);
        }
    }

    private static void appendMethodParameterArguments(StringBuilder out, BytecodeMethod method) {
        boolean first = true;
        if (!method.isStatic()) {
            out.append("__cn1ThisObject");
            first = false;
        }
        List<ByteCodeMethodArg> arguments = method.getArguments();
        for (int i = 0; i < arguments.size(); i++) {
            if (!first) {
                out.append(", ");
            }
            first = false;
            out.append("__cn1Arg").append(i + 1);
        }
    }

    private static void appendInheritedMethodAliases(StringBuilder out, StringBuilder regs, ByteCodeClass cls) {
        Map<String, BytecodeMethod> inherited = new LinkedHashMap<String, BytecodeMethod>();
        collectInheritedMethodAliases(cls.getBaseClassObject(), inherited, new HashSet<ByteCodeClass>());
        List<ByteCodeClass> baseInterfaces = cls.getBaseInterfacesObject();
        if (baseInterfaces != null) {
            for (ByteCodeClass iface : baseInterfaces) {
                collectInheritedMethodAliases(iface, inherited, new HashSet<ByteCodeClass>());
            }
        }
        for (BytecodeMethod method : inherited.values()) {
            if (method == null || method.isConstructor() || method.isAbstract() || method.isEliminated()) {
                continue;
            }
            if (declaresMethod(cls, method.getMethodName(), method.getSignature())) {
                continue;
            }
            String aliasName = JavascriptNameUtil.methodIdentifier(cls.getClsName(), method.getMethodName(), method.getSignature());
            String targetName = JavascriptNameUtil.methodIdentifier(method.getClsName(), method.getMethodName(), method.getSignature());
            if (aliasName.equals(targetName)) {
                continue;
            }
            // An inherited-method bridge used to be emitted as a
            // forwarding wrapper ``function* cn1_Child_m(args) { return
            // yield* cn1_Parent_m(args); }`` plus a methods-map entry
            // registering ``cn1_Child_m`` on the child's virtual table.
            // ~60k such bridges accounted for ~3 MiB of Initializr's
            // translated JS. Direct-by-name call sites never reach
            // these bridges: ``resolveDirectInvokeOwner`` walks the
            // hierarchy for INVOKESTATIC/INVOKESPECIAL and emits the
            // actual declaring class's identifier. That leaves only
            // the methods-map lookup used by virtual dispatch — and
            // that lookup is happy with a plain alias entry
            // ``cn1_Child_m: cn1_Parent_m`` pointing at the upstream
            // impl. So we skip the wrapper function entirely and
            // emit an alias registration instead. Both names are
            // mangled independently but in lockstep with call sites,
            // so the alias resolves correctly under mangling.
            if (!method.isStatic()) {
                appendAliasRegistration(regs, aliasName, targetName);
            }
        }
    }

    /**
     * Register cls under every ancestor method id its concrete methods
     * satisfy. Without these aliases the runtime would depend on
     * {@code methodTail} / {@code remappedMethodId} — which reconstruct
     * method ids by concatenating class names with literal method
     * suffixes at runtime — to dispatch interface or base-class method
     * calls to cls's implementing method. That reconstruction works
     * only while method ids are the verbose translator-owned
     * ``cn1_&lt;class&gt;_&lt;method&gt;`` form. When the cross-file
     * identifier mangler rewrites those ids to short ``$a`` tokens,
     * the ancestor's id and cls's id pick up unrelated mangled forms,
     * so runtime concatenation of the ancestor class + unmangled tail
     * no longer matches the mangled key in the methods table and the
     * dispatch either fails ("Missing virtual method") or silently
     * resolves to the ancestor's own impl — breaking polymorphism.
     *
     * Emitting explicit {@code addVirtualMethod(cls, ancestorId, fn)}
     * pairs here lets {@code resolveVirtual}'s direct-lookup branch
     * succeed before any remapping is attempted, regardless of
     * whether the ids are mangled (both sides move in lockstep).
     *
     * We cover BOTH base-class overrides and interface implementations
     * in a single pass: the ancestor walk visits the full class +
     * interface hierarchy reachable from cls, including interfaces
     * inherited transitively via base classes and parent interfaces.
     */
    private static void appendInterfaceMethodAliases(StringBuilder regs, ByteCodeClass cls) {
        if (cls.isIsInterface()) {
            return;
        }
        // Resolvable = every (name+sig) whose ``cn1_<cls>_<m>`` is
        // guaranteed to exist as a function at load time:
        //   (a) cls declares the method concretely (appendMethod /
        //       appendNativeStubIfNeeded emits the function body),
        //   (b) cls does NOT declare the method but inherits a
        //       concrete impl from a base class or interface default
        //       method, and appendInheritedMethodAliases mirrors that
        //       impl under cls's prefix via a wrapper function.
        //
        // We include inherited-resolvable methods so that a concrete
        // subclass dispatches correctly even for method ids declared
        // abstractly in an intermediate ancestor whose own base class
        // provides the impl: in that case the intermediate can't emit
        // the alias (it doesn't declare the method concretely) and the
        // concrete base can't either (the intermediate isn't in its
        // ancestor chain), so the concrete subclass has to register
        // the mapping on its own methods table.
        Set<String> resolvable = new HashSet<String>();
        for (BytecodeMethod method : cls.getMethods()) {
            if (method == null || method.isAbstract() || method.isEliminated() || method.isConstructor() || method.isStatic()) {
                continue;
            }
            resolvable.add(method.getMethodName() + method.getSignature());
        }
        Map<String, BytecodeMethod> inherited = new LinkedHashMap<String, BytecodeMethod>();
        collectInheritedMethodAliases(cls.getBaseClassObject(), inherited, new HashSet<ByteCodeClass>());
        List<ByteCodeClass> directInterfaces = cls.getBaseInterfacesObject();
        if (directInterfaces != null) {
            for (ByteCodeClass iface : directInterfaces) {
                collectInheritedMethodAliases(iface, inherited, new HashSet<ByteCodeClass>());
            }
        }
        for (Map.Entry<String, BytecodeMethod> entry : inherited.entrySet()) {
            BytecodeMethod method = entry.getValue();
            if (method == null || method.isConstructor() || method.isAbstract() || method.isEliminated() || method.isStatic()) {
                continue;
            }
            // Only inherited methods that appendInheritedMethodAliases
            // actually generated a wrapper for — i.e. ones cls does not
            // declare itself. Otherwise cn1_<cls>_<m> is either cls's
            // own concrete declaration (handled above) or an abstract
            // declaration that has no function body to reference.
            if (declaresMethod(cls, method.getMethodName(), method.getSignature())) {
                continue;
            }
            resolvable.add(method.getMethodName() + method.getSignature());
        }

        Set<ByteCodeClass> visited = new HashSet<ByteCodeClass>();
        Set<String> emitted = new HashSet<String>();
        Deque<ByteCodeClass> pending = new ArrayDeque<ByteCodeClass>();
        // Enqueue the full ancestor set: every base class (except cls
        // itself — cls's own ids are emitted by appendMethod) and every
        // interface reachable from cls or any of its base classes.
        // Parent interfaces are enumerated inside the loop body so the
        // walk covers transitive interface inheritance too.
        ByteCodeClass baseWalk = cls.getBaseClassObject();
        while (baseWalk != null) {
            pending.add(baseWalk);
            List<ByteCodeClass> interfaces = baseWalk.getBaseInterfacesObject();
            if (interfaces != null) {
                for (ByteCodeClass iface : interfaces) {
                    if (iface != null) {
                        pending.add(iface);
                    }
                }
            }
            baseWalk = baseWalk.getBaseClassObject();
        }
        if (directInterfaces != null) {
            for (ByteCodeClass iface : directInterfaces) {
                if (iface != null) {
                    pending.add(iface);
                }
            }
        }
        while (!pending.isEmpty()) {
            ByteCodeClass ancestor = pending.pop();
            if (ancestor == null || ancestor == cls || !visited.add(ancestor)) {
                continue;
            }
            // A method id may legitimately be built from any ancestor in
            // cls's hierarchy, not just the ancestor that declares the
            // method. Java's ``invokevirtual X.m`` encodes X's name into
            // the method id regardless of which ancestor of X actually
            // declares m — so e.g. an ``invokevirtual AbstractList.size``
            // emits ``cn1_java_util_AbstractList_size`` even though size
            // is declared abstract on AbstractCollection. Collect every
            // method reachable from this ancestor (via its own
            // declarations or transitive inheritance) so we emit the
            // alias on cls for any id a call site might produce.
            Set<String> accessible = new HashSet<String>();
            collectAccessibleMethods(ancestor, accessible, new HashSet<ByteCodeClass>());
            String ancestorClassName = ancestor.getClsName();
            for (BytecodeMethod ownMethod : cls.getMethods()) {
                if (ownMethod == null || ownMethod.isAbstract() || ownMethod.isEliminated()
                        || ownMethod.isConstructor() || ownMethod.isStatic()) {
                    continue;
                }
                String name = ownMethod.getMethodName();
                String signature = ownMethod.getSignature();
                if (!resolvable.contains(name + signature) || !accessible.contains(name + signature)) {
                    continue;
                }
                String ancestorMethodId = JavascriptNameUtil.methodIdentifier(ancestorClassName, name, signature);
                String implMethodId = JavascriptNameUtil.methodIdentifier(cls.getClsName(), name, signature);
                if (ancestorMethodId.equals(implMethodId) || !emitted.add(ancestorMethodId)) {
                    continue;
                }
                appendAliasRegistration(regs, ancestorMethodId, implMethodId);
            }
            // Inherited resolvable methods: cls doesn't declare them,
            // but inherits them from a base class or interface default.
            // Previously ``appendInheritedMethodAliases`` emitted a
            // forwarding wrapper under cls's prefix and we pointed the
            // ancestor alias at that wrapper. The wrapper is gone now
            // — we point the ancestor alias directly at the method's
            // upstream declaring class's impl (``method.getClsName()``
            // via methodIdentifier), skipping cls's prefix entirely.
            for (Map.Entry<String, BytecodeMethod> entry : inherited.entrySet()) {
                BytecodeMethod method = entry.getValue();
                if (method == null || method.isConstructor() || method.isAbstract() || method.isEliminated()
                        || method.isStatic()) {
                    continue;
                }
                String name = method.getMethodName();
                String signature = method.getSignature();
                if (declaresMethod(cls, name, signature)) {
                    continue;
                }
                if (!resolvable.contains(name + signature) || !accessible.contains(name + signature)) {
                    continue;
                }
                String ancestorMethodId = JavascriptNameUtil.methodIdentifier(ancestorClassName, name, signature);
                String upstreamMethodId = JavascriptNameUtil.methodIdentifier(method.getClsName(), name, signature);
                if (ancestorMethodId.equals(upstreamMethodId) || !emitted.add(ancestorMethodId)) {
                    continue;
                }
                appendAliasRegistration(regs, ancestorMethodId, upstreamMethodId);
            }
            List<ByteCodeClass> parents = ancestor.getBaseInterfacesObject();
            if (parents != null) {
                for (ByteCodeClass parent : parents) {
                    if (parent != null) {
                        pending.push(parent);
                    }
                }
            }
        }
    }

    private static void collectAccessibleMethods(ByteCodeClass owner, Set<String> out, Set<ByteCodeClass> visited) {
        if (owner == null || !visited.add(owner)) {
            return;
        }
        for (BytecodeMethod method : owner.getMethods()) {
            if (method == null || method.isConstructor() || method.isEliminated() || method.isStatic()) {
                continue;
            }
            out.add(method.getMethodName() + method.getSignature());
        }
        collectAccessibleMethods(owner.getBaseClassObject(), out, visited);
        List<ByteCodeClass> parents = owner.getBaseInterfacesObject();
        if (parents != null) {
            for (ByteCodeClass parent : parents) {
                collectAccessibleMethods(parent, out, visited);
            }
        }
    }

    private static void collectInheritedMethodAliases(ByteCodeClass owner, Map<String, BytecodeMethod> out, Set<ByteCodeClass> visited) {
        if (owner == null || !visited.add(owner)) {
            return;
        }
        for (BytecodeMethod method : owner.getMethods()) {
            if (method == null || method.isConstructor() || method.isAbstract() || method.isEliminated()) {
                continue;
            }
            String key = method.getMethodName() + method.getSignature();
            if (!out.containsKey(key)) {
                out.put(key, method);
            }
        }
        collectInheritedMethodAliases(owner.getBaseClassObject(), out, visited);
        List<ByteCodeClass> baseInterfaces = owner.getBaseInterfacesObject();
        if (baseInterfaces != null) {
            for (ByteCodeClass iface : baseInterfaces) {
                collectInheritedMethodAliases(iface, out, visited);
            }
        }
    }

    private static boolean declaresMethod(ByteCodeClass cls, String name, String signature) {
        for (BytecodeMethod method : cls.getMethods()) {
            if (method.getMethodName().equals(name) && signature.equals(method.getSignature())) {
                return true;
            }
        }
        return false;
    }

    private static boolean appendStraightLineMethodBody(StringBuilder out, StringBuilder regs, ByteCodeClass cls, BytecodeMethod method,
            List<Instruction> instructions, String jsMethodName, Map<Label, Integer> labelToIndex) {
        boolean plain = isStraightLineEligible(method, instructions);
        try {
            StringBuilder setup = new StringBuilder();
            StringBuilder instructionBody = new StringBuilder();
            StringBuilder body = new StringBuilder();
            StraightLineContext ctx = new StraightLineContext(method.getMaxLocals(), method.getMaxStack());
            // The containing class (and every ancestor) is guaranteed
            // to be initialized by the time any method on ``cls``
            // runs. Pre-seed the straight-line emitter's
            // ``initializedClasses`` set so ``jvm.eI`` emissions for
            // these classes are elided — mirrors the logic in
            // ``appendInterpreterEnsureClassInitialized`` for the
            // switch-based emission path.
            ByteCodeClass walk = cls;
            int hops = 0;
            while (walk != null && hops++ < 64) {
                ctx.initializedClasses.add(walk.getClsName());
                walk = walk.getBaseClassObject();
            }
            ctx.captureInitializedClassesSeed();
            ctx.builderFusion = presentBuilderFusion(method, instructions);
            if (!method.isStatic()) {
                setup.append("  let l0 = __cn1ThisObject;\n");
                ctx.localsInitialized[0] = true;
                ctx.localsUsed[0] = true;
            }
            List<ByteCodeMethodArg> arguments = method.getArguments();
            int localIndex = method.isStatic() ? 0 : 1;
            for (int i = 0; i < arguments.size(); i++) {
                setup.append("  let l").append(localIndex).append(" = __cn1Arg").append(i + 1).append(";\n");
                ctx.localsInitialized[localIndex] = true;
                ctx.localsUsed[localIndex] = true;
                localIndex++;
                if (arguments.get(i).isDoubleOrLong()) {
                    localIndex++;
                }
            }
            if (plain) {
                for (int i = 0; i < instructions.size(); i++) {
                    Instruction instruction = instructions.get(i);
                    if (!appendStraightLineInstruction(instructionBody, method, instructions, i, ctx)) {
                        return false;
                    }
                }
            } else if (!appendStructuredInstructionBody(instructionBody, method, instructions, labelToIndex, ctx)) {
                return false;
            } else if (!structuredBodyIsWellFormed(instructionBody.toString())) {
                // The region machinery produced structurally invalid JS
                // (mispaired braces / severed try) -- fall back to the
                // interpreter rather than ship a file esbuild can't parse.
                if (System.getProperty("parparvm.js.trydiag") != null) {
                    System.err.println("[trydiag] MALFORMED " + cls.getClsName() + "." + method.getMethodName()
                            + method.getSignature());
                    try {
                        Util.writeUtf8(
                                new java.io.File("/tmp/cn1-malformed-" + cls.getClsName() + "." + method.getMethodName() + ".js"),
                                instructionBody.toString());
                    } catch (java.io.IOException | RuntimeException dumpFailure) {
                        // diagnostics only -- report and continue
                        System.err.println("[trydiag] dump failed: " + dumpFailure);
                    }
                }
                return false;
            } else {
                String dump = System.getProperty("parparvm.js.structured.dump");
                if (dump != null && !dump.isEmpty()
                        && (cls.getClsName() + "." + method.getMethodName()).contains(dump)) {
                    try {
                        Util.writeUtf8(
                                new java.io.File("/tmp/cn1-dump-" + cls.getClsName() + "." + method.getMethodName()
                                        + "_" + Integer.toHexString(method.getSignature().hashCode()) + ".js"),
                                instructionBody.toString());
                    } catch (java.io.IOException | RuntimeException dumpFailure) {
                        // diagnostics only -- report and continue
                        System.err.println("[trydiag] dump failed: " + dumpFailure);
                    }
                }
            }
            body.append(setup);
            // Stack slots and ``used but not arg-initialized`` locals
            // are always written before they're read (bytecode-verifier
            // invariant + no branches in a straight-line body), so the
            // initial ``= null`` is dead ceremony. ``let sN;`` /
            // ``let lN;`` saves 7 chars per declaration × ~5-10 per
            // method × ~1k straight-line methods ≈ 30-70 KiB.
            for (int i = 0; i < method.getMaxLocals(); i++) {
                if (!ctx.localsInitialized[i] && ctx.localsUsed[i]) {
                    body.append("  let l").append(i).append(";\n");
                }
            }
            for (int i = 0; i < ctx.getMaxObservedStack(); i++) {
                body.append("  let s").append(i).append(";\n");
            }
            // Cooperative budget yield -- straight-line / structured
            // variant. The preamble lets the scheduler preempt
            // long-running cooperative code so the worker event loop
            // breathes (the boot-loop 90s-freeze fix). A method whose CFG
            // has NO back-edge does bounded work and returns promptly --
            // it cannot itself starve the loop, and if it's hot its
            // caller's loop carries the preemption -- so the preamble is
            // emitted ONLY for methods that contain a loop (back-edge).
            // The known starvation bug was a spinning LOOP, not recursion
            // (infinite recursion stack-overflows rather than hangs), so
            // this is safe against it. Plain straight-line bodies (no
            // jumps) never have a back-edge. Kill switch
            // ``parparvm.js.preemptYield=0`` disables entirely;
            // ``parparvm.js.preemptYield.allmethods=1`` restores the
            // emit-everywhere behaviour for comparison.
            if (method.isJavascriptSuspending() && !"__CLINIT__".equals(method.getMethodName())
                    && !"0".equals(Util.systemProperty("parparvm.js.preemptYield", "1"))
                    && (methodHasBackEdge(instructions, labelToIndex)
                        || "1".equals(System.getProperty("parparvm.js.preemptYield.allmethods")))) {
                body.append("  if(_Yc())yield _Yv;\n");
            }
            if (emitsMonitor(method)) {
                body.append("  let __cn1Monitor = ").append(method.isStatic() ? "jvm.getClassObject(\"" + cls.getClsName() + "\")" : "__cn1ThisObject").append(";\n");
                body.append("  ").append(monitorEnterCall("__cn1Monitor")).append(";\n");
                body.append("  try {\n");
            }
            body.append(instructionBody);
            if (emitsMonitor(method)) {
                body.append("  } finally {\n");
                body.append("    _mx(__cn1Monitor);\n");
                body.append("  }\n");
            }
            out.append(body);
            out.append("}\n");
            if ("__CLINIT__".equals(method.getMethodName())) {
                currentClassClinitFn = jsMethodName;
            }
            if (!method.isStatic() && !method.isConstructor()) {
                String dispatchId = JavascriptNameUtil.dispatchMethodIdentifier(method.getMethodName(), method.getSignature());
                appendPrimaryRegistration(regs, dispatchId, jsMethodName);
            }
            return true;
        } catch (IllegalStateException ex) {
            if (ex.getMessage() != null && ex.getMessage().startsWith("Straight-line JS lowering")) {
                return false;
            }
            throw ex;
        }
    }

    /**
     * Word-boundary containment check — matches ``ident`` exactly so
     * ``l1`` doesn't accidentally match inside ``l10``, ``locals1``,
     * or similar. Used to decide whether a straight-line slot/local
     * declaration is dead after peephole rewrites.
     */
    private static boolean containsWholeIdentifier(String body, String ident) {
        int from = 0;
        int len = ident.length();
        while ((from = body.indexOf(ident, from)) >= 0) {
            char before = from > 0 ? body.charAt(from - 1) : ' ';
            int endIdx = from + len;
            char after = endIdx < body.length() ? body.charAt(endIdx) : ' ';
            boolean leftOk = !Character.isLetterOrDigit(before) && before != '_' && before != '$';
            boolean rightOk = !Character.isLetterOrDigit(after) && after != '_' && after != '$';
            if (leftOk && rightOk) {
                return true;
            }
            from += len;
        }
        return false;
    }

    /**
     * Structured body generation for methods whose CFG is acyclic-forward
     * (if/else diamonds, early returns -- no loops, switches or exception
     * tables): forward jumps become ``break B<n>;`` out of labeled blocks,
     * eliminating the ``for(;;)switch(pc)`` state machine, its ``case``
     * labels and ``pc = N; break;`` transitions, and letting these bodies
     * share the straight-line deferred-expression lowering. Writes only the
     * instruction body (the caller owns setup/declarations/wrapper) and
     * returns false to fall back to the interpreter on anything unsupported,
     * on a stack-depth mismatch at a merge point, or past the block budget.
     */
    private static int structuredSwitchOrdinal = 0;

    /**
     * Structured-emission bail helper: returns false, and when the
     * ``parparvm.js.trydiag`` property is set prints WHY a method
     * containing an exception table fell back to the interpreter
     * (tagged with the bail site's source line). Temporary tuning
     * aid for the try/catch structuring rollout; zero cost unless
     * the property is set.
     */
    private static boolean _sb(BytecodeMethod method, List<Instruction> instructions, String why) {
        if (System.getProperty("parparvm.js.trydiag") != null) {
            boolean hasTry = false;
            for (int i = 0; i < instructions.size(); i++) {
                if (instructions.get(i) instanceof TryCatch) {
                    hasTry = true;
                    break;
                }
            }
            if (hasTry) {
                System.err.println("[trydiag] " + why + " "
                        + (currentEmissionClass != null ? currentEmissionClass.getClsName() : "?")
                        + "." + method.getMethodName());
            }
        }
        return false;
    }

    /**
     * Emission-time structural validation of a generated method body:
     * simulates the JS block structure ({@code {}} nesting plus
     * {@code try}/{@code catch}/{@code finally} pairing) the same way a
     * parser would, skipping string literals. The structured emitter's
     * region machinery has had label-ownership/close-ordering defects
     * that produced syntactically invalid JS; because the build's
     * esbuild pass reports such breakage only as a WARNING and ships
     * the file unminified, an invalid method must never leave the
     * translator. A method whose body fails this check falls back to
     * the interpreter (and is reported under {@code parparvm.js.trydiag}).
     */
    static boolean structuredBodyIsWellFormed(String body) {
        // 'T' = open try block, 'C' = open catch/finally block, 'B' = any other block
        java.util.ArrayDeque<Character> stack = new java.util.ArrayDeque<Character>();
        int n = body.length();
        int i = 0;
        while (i < n) {
            char c = body.charAt(i);
            if (c == '"' || c == '\'') {
                char quote = c;
                i++;
                while (i < n) {
                    char d = body.charAt(i);
                    if (d == '\\') {
                        i += 2;
                        continue;
                    }
                    if (d == quote) {
                        break;
                    }
                    i++;
                }
                i++;
                continue;
            }
            if (c == '{') {
                // look back for the keyword introducing this block
                int j = i - 1;
                while (j >= 0 && Character.isWhitespace(body.charAt(j))) {
                    j--;
                }
                char kind = 'B';
                if (j >= 2 && body.charAt(j) == 'y' && body.charAt(j - 1) == 'r' && body.charAt(j - 2) == 't'
                        && (j < 3 || !Character.isLetterOrDigit(body.charAt(j - 3)))) {
                    kind = 'T';
                } else if (j >= 0 && body.charAt(j) == ')') {
                    // could be catch(...) { -- check the word before the parens
                    int k = j;
                    int depth = 0;
                    while (k >= 0) {
                        char d = body.charAt(k);
                        if (d == ')') depth++;
                        else if (d == '(') { depth--; if (depth == 0) break; }
                        k--;
                    }
                    k--;
                    while (k >= 0 && Character.isWhitespace(body.charAt(k))) k--;
                    if (k >= 4 && body.regionMatches(k - 4, "catch", 0, 5)) {
                        kind = 'C';
                    }
                } else if (j >= 6 && body.regionMatches(j - 6, "finally", 0, 7)) {
                    kind = 'C';
                }
                stack.push(kind);
                i++;
                continue;
            }
            if (c == '}') {
                if (stack.isEmpty()) {
                    return false;
                }
                char kind = stack.pop();
                // a try block's close must be followed by catch or finally
                int j = i + 1;
                while (j < n && Character.isWhitespace(body.charAt(j))) {
                    j++;
                }
                boolean catchNext = j + 5 <= n && body.regionMatches(j, "catch", 0, 5);
                boolean finallyNext = j + 7 <= n && body.regionMatches(j, "finally", 0, 7);
                if (kind == 'T' && !catchNext && !finallyNext) {
                    return false;
                }
                if (kind != 'T' && (catchNext || finallyNext)) {
                    return false;
                }
                i++;
                continue;
            }
            i++;
        }
        return stack.isEmpty();
    }

    /**
     * True when a branch from {@code fromBlock} to {@code toBlock} crosses
     * INTO some try region's span {@code [start, endExcl)} from outside it.
     * Such a branch cannot be expressed with the structured emission's
     * label placement (the target label sits inside the ``try {`` block,
     * out of scope at the source), so the method must fall back to the
     * interpreter.
     */
    private static boolean branchEntersTryRegion(java.util.List<long[]> trySpans, int fromBlock, int toBlock) {
        for (long[] s : trySpans) {
            // strictly INSIDE: a branch to the region's START block is
            // ordinary try entry and is routed through a pre-try P label
            // (mirroring loop pre-headers), so it is allowed here.
            boolean toIn = "0".equals(System.getProperty("parparvm.js.structured.pretry"))
                    ? (toBlock >= s[0] && toBlock < s[1])
                    : (toBlock > s[0] && toBlock < s[1]);
            boolean fromIn = fromBlock >= s[0] && fromBlock < s[1];
            if (toIn && !fromIn) {
                return true;
            }
        }
        return false;
    }

    private static boolean appendStructuredInstructionBody(StringBuilder bodyOut, BytecodeMethod method,
            List<Instruction> instructions, Map<Label, Integer> labelToIndex, StraightLineContext ctx) {
        if (emitsMonitor(method) || labelToIndex == null) {
            return _sb(method, instructions, "L2919");
        }
        // Bisection knob: comma-separated substrings matched against
        // ``<class>.<method>``; matches fall back to the interpreter.
        String skip = System.getProperty("parparvm.js.structured.skip");
        if (skip != null && !skip.isEmpty()) {
            String id = (currentEmissionClass != null ? currentEmissionClass.getClsName() : "?")
                    + "." + method.getMethodName();
            for (String part : split(skip, ",")) {
                if (!part.isEmpty() && id.contains(part)) {
                    return _sb(method, instructions, "SKIP_KNOB");
                }
            }
        }
        boolean hasJump = false;
        for (int i = 0; i < instructions.size(); i++) {
            Instruction instruction = instructions.get(i);
            if (instruction instanceof MultiArray) {
                return _sb(method, instructions, "L2925");
            }
            if (instruction instanceof Jump || instruction instanceof SwitchInstruction
                    || instruction instanceof TryCatch) {
                hasJump = true;
            }
            if (instruction instanceof BasicInstruction) {
                int opcode = ((BasicInstruction) instruction).getOpcode();
                if (opcode == Opcodes.MONITORENTER || opcode == Opcodes.MONITOREXIT) {
                    // ``_me`` can yield the cooperative scheduler, so a
                    // monitor in a sync-classified body has nowhere to
                    // suspend -- that combination stays interpreted
                    // (the interpreter has the same constraint, so it
                    // should never occur; bail defensively).
                    // Kill switch: parparvm.js.structured.monitors=0.
                    if (!method.isJavascriptSuspending()
                            || "0".equals(System.getProperty("parparvm.js.structured.monitors"))) {
                        return _sb(method, instructions, "L2934");
                    }
                }
            }
        }
        if (!hasJump) {
            return _sb(method, instructions, "L2939");
        }
        java.util.List<BasicBlock> blocks = buildBasicBlocks(instructions, labelToIndex);
        // 256 covers the try/catch-heavy long tail (the largest
        // CN1 methods sit around ~200 blocks); beyond that the
        // emission-time nesting checks get quadratic-ish and the
        // interpreter fallback is fine for the rare giant.
        int structuredBudget = Util.integerProperty("parparvm.js.structured.maxblocks", 256);
        if (structuredBudget <= 0 || blocks.size() > structuredBudget) {
            return _sb(method, instructions, "L2948");
        }
        // Natural-loop regions: every back-edge must target a single header h,
        // with the region [h, lastBackSource] properly nested against every
        // other region, and no forward jump may enter a region anywhere but
        // its header (irreducible flow bails to the interpreter).
        java.util.TreeMap<Integer, Integer> loopEnd = new java.util.TreeMap<Integer, Integer>();
        for (int i = 0; i < blocks.size(); i++) {
            for (int x : blocks.get(i).succs) {
                if (x <= i) {
                    Integer cur = loopEnd.get(x);
                    if (cur == null || cur < i) {
                        loopEnd.put(x, i);
                    }
                }
            }
        }
        // Debug bisection: parparvm.js.structured.loopskip=K,M structures a
        // loop-containing method only when hash(name)%M != K.
        boolean hasSwitchInstr = false;
        for (int i = 0; i < instructions.size(); i++) {
            if (instructions.get(i) instanceof SwitchInstruction) {
                hasSwitchInstr = true;
                break;
            }
        }
        String swKeep = System.getProperty("parparvm.js.structured.switchkeep");
        if (hasSwitchInstr) {
            Integer swMax = Util.integerProperty("parparvm.js.structured.switchmax");
            if (swMax != null) {
                int ord = ++structuredSwitchOrdinal;
                if (ord > swMax) {
                    return _sb(method, instructions, "L2980");
                }
                System.err.println("[structured-switch-ordinal] " + ord + " " + method.getMethodName() + method.getSignature());
            }
            if ("0".equals(Util.systemProperty("parparvm.js.structured.switch", "1"))) {
                return _sb(method, instructions, "L2985");
            }
            if (swKeep != null) {
                int comma = swKeep.indexOf(',');
                int k = Integer.parseInt(swKeep.substring(0, comma));
                int mm = Integer.parseInt(swKeep.substring(comma + 1));
                int hh = (method.getMethodName() + method.getSignature()).hashCode() & 0x7fffffff;
                if (hh % mm != k) {
                    return _sb(method, instructions, "L2993");
                }
                System.err.println("[structured-switchkeep] " + method.getMethodName() + method.getSignature());
            }
        }
        String onlySpec = System.getProperty("parparvm.js.structured.looponly");
        if (onlySpec != null && !loopEndProbeEmpty(instructions, labelToIndex)
                && !(method.getMethodName() + method.getSignature()).contains(onlySpec)) {
            return _sb(method, instructions, "L3001");
        }
        String keepSpec = System.getProperty("parparvm.js.structured.loopkeep");
        if (keepSpec != null && !loopEndProbeEmpty(instructions, labelToIndex)) {
            int comma = keepSpec.indexOf(',');
            int k = Integer.parseInt(keepSpec.substring(0, comma));
            int mm = Integer.parseInt(keepSpec.substring(comma + 1));
            int hh = (method.getMethodName() + method.getSignature()).hashCode() & 0x7fffffff;
            if (hh % mm != k) {
                return _sb(method, instructions, "L3010");
            }
            System.err.println("[structured-loopkeep] " + method.getMethodName() + method.getSignature());
        }
        int loopSpanBudget = Util.integerProperty("parparvm.js.structured.maxloopspan", 256);
        for (java.util.Map.Entry<Integer, Integer> r : loopEnd.entrySet()) {
            if (r.getValue() - r.getKey() + 1 > loopSpanBudget) {
                return _sb(method, instructions, "L3017");
            }
        }
        for (java.util.Map.Entry<Integer, Integer> a : loopEnd.entrySet()) {
            for (java.util.Map.Entry<Integer, Integer> c : loopEnd.entrySet()) {
                int h1 = a.getKey(), e1 = a.getValue(), h2 = c.getKey(), e2 = c.getValue();
                if (h1 < h2 && h2 <= e1 && e2 > e1) {
                    return _sb(method, instructions, "L3024"); // partial overlap
                }
            }
        }
        for (int i = 0; i < blocks.size(); i++) {
            for (int x : blocks.get(i).succs) {
                if (x > i) {
                    for (java.util.Map.Entry<Integer, Integer> r : loopEnd.entrySet()) {
                        if (x > r.getKey() && x <= r.getValue() && (i < r.getKey() || i > r.getValue())) {
                            return _sb(method, instructions, "L3033"); // jump into a loop body from outside
                        }
                    }
                }
            }
        }
        java.util.Map<Integer, Integer> startToBlock = new java.util.HashMap<Integer, Integer>();
        for (int b = 0; b < blocks.size(); b++) {
            startToBlock.put(blocks.get(b).start, b);
        }
        // Exception ranges: group handlers per (startBlock, endBlock) range in
        // table order (JVM semantics: first matching entry wins). Structured
        // form requires block-aligned ranges that nest properly with each
        // other and with loop regions, handlers outside their own range.
        java.util.LinkedHashMap<Long, java.util.List<int[]>> tryRanges = new java.util.LinkedHashMap<Long, java.util.List<int[]>>();
        java.util.List<String> tryTypes = new java.util.ArrayList<String>();
        // Loop headers reached by a FORWARD branch (jump, switch case, or
        // catch dispatch) need a pre-header label P<h> closing right
        // before the for(;;) opens -- structuredGoto emits ``break P<h>``
        // for those.
        java.util.TreeSet<Integer> preHeaderTargets = new java.util.TreeSet<Integer>();
        for (int i = 0; i < instructions.size(); i++) {
            Instruction instruction = instructions.get(i);
            if (!(instruction instanceof TryCatch)) {
                continue;
            }
            TryCatch tc = (TryCatch) instruction;
            Integer sI = tc.getStart() == null ? null : labelToIndex.get(tc.getStart());
            Integer eI = tc.getEnd() == null ? null : labelToIndex.get(tc.getEnd());
            Integer hI = tc.getHandler() == null ? null : labelToIndex.get(tc.getHandler());
            Integer sB = sI == null ? null : startToBlock.get(sI);
            Integer eB = eI == null ? null : startToBlock.get(eI);
            Integer hB = hI == null ? null : startToBlock.get(hI);
            if (sB != null && hB != null && eB != null && sB.equals(hB) && eB == sB + 1
                    && tc.getType() == null
                    && !"0".equals(System.getProperty("parparvm.js.structured.selfentry"))) {
                // javac's self-protecting cleanup entry ([h, x) -> h, type
                // any): it guards the synchronized handler's own
                // ``monitorexit; athrow`` against a throwing monitorexit by
                // re-dispatching to itself -- which would loop forever if it
                // ever fired. Our ``_mx`` only throws for unowned monitors
                // (impossible for compiler-balanced blocks), so the entry is
                // unreachable; skip it instead of bailing the whole method.
                continue;
            }
            if (sB == null || eB == null || hB == null || eB <= sB || (hB >= sB && hB < eB)) {
                return _sb(method, instructions, "L3062"
                        + ":s" + (sB == null ? "?" : sB) + ":e" + (eB == null ? "?" : eB)
                        + ":h" + (hB == null ? "?" : hB)
                        + ":t" + (tc.getType() == null ? "any" : "typed")); // not block aligned / handler inside its range
            }
            long key = ((long) sB << 32) | (eB & 0xffffffffL);
            java.util.List<int[]> hs = tryRanges.get(key);
            if (hs == null) {
                hs = new java.util.ArrayList<int[]>();
                tryRanges.put(key, hs);
            }
            hs.add(new int[]{ hB, tryTypes.size() });
            tryTypes.add(tc.getType() == null ? null : JavascriptNameUtil.runtimeTypeName(tc.getType()));
        }
        // Start blocks of every try region: forward branches to one are
        // ordinary try entry, expressed as ``break P<start>`` against a
        // pre-try label closing right before the ``try {`` opens.
        java.util.TreeSet<Integer> tryStarts = new java.util.TreeSet<Integer>();
        for (Long key : tryRanges.keySet()) {
            tryStarts.add((int) (key >> 32));
        }
        // Catch dispatch is a forward branch too: register pre-labels for
        // handlers that are loop headers or try starts.
        for (java.util.Map.Entry<Long, java.util.List<int[]>> tr : tryRanges.entrySet()) {
            int eIncl = (int) (tr.getKey() & 0xffffffffL) - 1;
            for (int[] h : tr.getValue()) {
                if (h[0] > eIncl && (loopEnd.containsKey(h[0]) || tryStarts.contains(h[0]))) {
                    preHeaderTargets.add(h[0]);
                }
            }
        }
        // nesting: try-vs-try and try-vs-loop must not partially overlap
        java.util.List<int[]> regionList = new java.util.ArrayList<int[]>();
        for (java.util.Map.Entry<Integer, Integer> r : loopEnd.entrySet()) {
            regionList.add(new int[]{ r.getKey(), r.getValue() });
        }
        for (Long key : tryRanges.keySet()) {
            regionList.add(new int[]{ (int) (key >> 32), (int) (key & 0xffffffffL) - 1 });
        }
        for (int[] r1 : regionList) {
            for (int[] r2 : regionList) {
                if (r1[0] < r2[0] && r2[0] <= r1[1] && r2[1] > r1[1]) {
                    return _sb(method, instructions, "L3084");
                }
            }
        }
        java.util.TreeSet<Integer> targets = new java.util.TreeSet<Integer>();
        for (java.util.Map.Entry<Long, java.util.List<int[]>> tr : tryRanges.entrySet()) {
            int eIncl = (int) (tr.getKey() & 0xffffffffL) - 1;
            for (int[] h : tr.getValue()) {
                // Handlers are goto targets for the catch dispatch -- except
                // ones routed through a pre-try P label (forward dispatch to
                // another try's start): those must NOT get a B label, or the
                // target close at the handler block severs the try it opens.
                if (h[0] > eIncl && tryStarts.contains(h[0]) && !loopEnd.containsKey(h[0])) {
                    continue;
                }
                targets.add(h[0]);
            }
        }
        // Jump/switch targets, with try-boundary validation: a target's
        // label lives lexically INSIDE the ``try {`` of any region that
        // contains it, so a branch whose source is OUTSIDE that region
        // cannot reach the label (JS label scoping) -- the emitted
        // ``break B<t>`` would be a SyntaxError. This includes branches
        // to the region's start block (its label opens after ``try {``,
        // unlike loop headers which get a pre-header P label). Bail to
        // the interpreter on any outside->inside branch.
        java.util.List<long[]> trySpans = new java.util.ArrayList<long[]>();
        for (Long key : tryRanges.keySet()) {
            trySpans.add(new long[]{ (int) (key >> 32), (int) (key & 0xffffffffL) });
        }
        // Catch dispatch is emitted at the region's close (lexically at
        // its last block): it too must not branch INTO a different try.
        for (int ti = 0; ti < trySpans.size(); ti++) {
            for (int[] h : tryRanges.get((((long) trySpans.get(ti)[0]) << 32) | (trySpans.get(ti)[1] & 0xffffffffL))) {
                if (branchEntersTryRegion(trySpans, (int) trySpans.get(ti)[1] - 1, h[0])) {
                    return _sb(method, instructions, "TRY_ENTER_H");
                }
            }
        }
        int srcBlock = 0;
        for (int i = 0; i < instructions.size(); i++) {
            while (srcBlock + 1 < blocks.size() && i >= blocks.get(srcBlock).end) {
                srcBlock++;
            }
            Instruction instruction = instructions.get(i);
            if (instruction instanceof Jump) {
                Integer t = labelToIndex.get(((Jump) instruction).getLabel());
                Integer tb = t == null ? null : startToBlock.get(t);
                if (tb == null) {
                    return _sb(method, instructions, "L3100");
                }
                if (branchEntersTryRegion(trySpans, srcBlock, tb)) {
                    return _sb(method, instructions, "TRY_ENTER");
                }
                if (tryStarts.contains(tb) && !loopEnd.containsKey(tb) && tb > srcBlock) {
                    // pre-try entry: P label only, no B label (a target close
                    // at the try start would sever the enclosing block)
                    preHeaderTargets.add(tb);
                } else {
                    targets.add(tb);
                    if (tb > srcBlock && loopEnd.containsKey(tb)) {
                        preHeaderTargets.add(tb);
                    }
                }
            } else if (instruction instanceof SwitchInstruction) {
                SwitchInstruction sw = (SwitchInstruction) instruction;
                java.util.List<Label> swLabels = new java.util.ArrayList<Label>();
                if (sw.getDefaultLabel() != null) {
                    swLabels.add(sw.getDefaultLabel());
                }
                if (sw.getLabels() != null) {
                    swLabels.addAll(java.util.Arrays.asList(sw.getLabels()));
                }
                for (Label l : swLabels) {
                    Integer t = l == null ? null : labelToIndex.get(l);
                    Integer tb = t == null ? null : startToBlock.get(t);
                    if (tb == null) {
                        return _sb(method, instructions, "L3116");
                    }
                    if (branchEntersTryRegion(trySpans, srcBlock, tb)) {
                        return _sb(method, instructions, "TRY_ENTER_SW");
                    }
                    if (tryStarts.contains(tb) && !loopEnd.containsKey(tb) && tb > srcBlock) {
                        preHeaderTargets.add(tb);
                    } else {
                        targets.add(tb);
                        if (tb > srcBlock && loopEnd.containsKey(tb)) {
                            preHeaderTargets.add(tb);
                        }
                    }
                }
            }
        }
        // (preHeaderTargets is populated above from actual forward
        // branches; plain fall-through into a loop header needs no
        // pre-header label, and creating one anyway broke close/open
        // pairing when a try region opened at the header itself.)
        // Labeled blocks must nest WITH the loop structure: a target inside a
        // loop region opens its label right after that loop's for(;;) brace,
        // not at the function top (otherwise the target's close brace would
        // sever the for). ownerOf(t) = innermost loop region containing t
        // (header excluded -- the header IS the loop), or -1 for the root.
        // Region model spanning loops AND try-ranges for label ownership and
        // open/close ordering. Key = start*100000+endIncl (unique per region;
        // a loop and a try sharing exact bounds is impossible since the try
        // end is exclusive-aligned to a leader after the loop's back edge).
        java.util.List<long[]> openByStart = new java.util.ArrayList<long[]>(); // {start, endIncl, isTry, tryKeyIdx}
        java.util.List<Long> tryKeys = new java.util.ArrayList<Long>(tryRanges.keySet());
        for (java.util.Map.Entry<Integer, Integer> r : loopEnd.entrySet()) {
            openByStart.add(new long[]{ r.getKey(), r.getValue(), 0, -1 });
        }
        for (int ti = 0; ti < tryKeys.size(); ti++) {
            long key = tryKeys.get(ti);
            openByStart.add(new long[]{ (int) (key >> 32), (int) (key & 0xffffffffL) - 1, 1, ti });
        }
        java.util.Map<Integer, java.util.List<Integer>> ownedLabels = new java.util.HashMap<Integer, java.util.List<Integer>>();
        for (int t : targets) {
            if (loopEnd.containsKey(t)) {
                continue; // headers use the loop's own label / pre-header label
            }
            // innermost region containing t = smallest span; -1 = function root.
            int owner = -1;
            long bestSpan = Long.MAX_VALUE;
            for (long[] r : openByStart) {
                long lo = r[0], hi = r[1];
                boolean inside = r[2] == 1 ? (t >= lo && t <= hi) : (t > lo && t <= hi);
                // strict < keeps the first match on ties, so equal-span
                // tries must win explicitly (the try nests INSIDE the loop
                // on an exact-span tie -- see the opens sort).
                if (inside && ((hi - lo) < bestSpan || ((hi - lo) == bestSpan && r[2] == 1))) {
                    bestSpan = hi - lo;
                    owner = (int) (r[2] == 1 ? -2 - r[3] : lo); // tries encode as -2-tryIdx
                }
            }
            java.util.List<Integer> list = ownedLabels.get(owner);
            if (list == null) {
                list = new java.util.ArrayList<Integer>();
                ownedLabels.put(owner, list);
            }
            list.add(t);
        }
        // Pre-header labels belong to the header's OWN owner region --
        // the innermost LOOP OR TRY containing the header. Considering
        // only loops here put a P label at function top when the loop
        // sat inside a try: the P's close (fired at loop-header entry)
        // then paired with the ``try {`` brace instead, severing it
        // (observed as esbuild ``Expected "finally"``).
        java.util.Map<Integer, java.util.List<Integer>> ownedPre = new java.util.HashMap<Integer, java.util.List<Integer>>();
        for (int t : preHeaderTargets) {
            int owner = -1;
            long bestSpan = Long.MAX_VALUE;
            for (long[] r : openByStart) {
                long lo = r[0], hi = r[1];
                // strictly t > lo for BOTH kinds: a pre-label wraps code
                // BEFORE its block, so a region starting AT t cannot own it.
                boolean inside = t > lo && t <= hi;
                if (inside && (hi - lo) < bestSpan) {
                    bestSpan = hi - lo;
                    owner = (int) (r[2] == 1 ? -2 - r[3] : lo);
                }
            }
            java.util.List<Integer> list = ownedPre.get(owner);
            if (list == null) {
                list = new java.util.ArrayList<Integer>();
                ownedPre.put(owner, list);
            }
            list.add(t);
        }
        appendRegionLabels(bodyOut, ownedLabels.get(-1), ownedPre.get(-1));
        int[] entrySp = new int[blocks.size()];
        java.util.Arrays.fill(entrySp, -1);
        boolean reachable = true;
        for (int b = 0; b < blocks.size(); b++) {
            BasicBlock block = blocks.get(b);
            boolean emitDeadBlock = false;
            if (preHeaderTargets.contains(b)) {
                bodyOut.append("  }\n");
                // try-start pre-targets are NOT in ``targets`` (no B label),
                // so the stack-depth phi check happens here. Loop headers
                // re-validate in the loopOpensHere branch; idempotent.
                if (entrySp[b] >= 0) {
                    if (reachable && ctx.sp != entrySp[b]) {
                        return _sb(method, instructions, "PRE_SP");
                    }
                    if (!reachable) {
                        ctx.sp = entrySp[b];
                        ctx.clearPendings();
                        ctx.resetInitializedClasses();
                        reachable = true;
                    }
                }
            }
            // Open every region starting at this block, outermost (largest
            // endIncl) first; each open is followed by the labels it owns so
            // the brace structure nests with breaks/continues.
            java.util.List<long[]> opens = new java.util.ArrayList<long[]>();
            for (long[] r : openByStart) {
                if (r[0] == b) {
                    opens.add(r);
                }
            }
            // Outermost (largest endIncl) first. A try CAN share both
            // bounds with a loop (try/finally wrapping exactly the loop
            // body, e.g. GeneralPath.toString) -- on that tie the try is
            // consistently the INNER region: loop opens first here, try
            // closes first below, and label ownership prefers the try.
            java.util.Collections.sort(opens, (x, y) -> {
                int c = Long.compare(y[1], x[1]);
                return c != 0 ? c : Long.compare(x[2], y[2]);
            });
            boolean loopOpensHere = loopEnd.containsKey(b);
            if (loopOpensHere) {
                if (targets.contains(b) && entrySp[b] >= 0) {
                    if (reachable && ctx.sp != entrySp[b]) {
                        return _sb(method, instructions, "L3213");
                    }
                    ctx.sp = entrySp[b];
                } else if (!reachable) {
                    return _sb(method, instructions, "L3217");
                }
                ctx.clearPendings();
                ctx.resetInitializedClasses();
                reachable = true;
                if (entrySp[b] < 0) {
                    entrySp[b] = ctx.sp;
                }
            } else if (targets.contains(b)) {
                // Close this target's labeled block BEFORE any region opening
                // here, so a try{ opening at a merge point nests inside the
                // newly entered scope rather than being severed by the close.
                bodyOut.append("  }\n");
                if (entrySp[b] >= 0) {
                    if (reachable && ctx.sp != entrySp[b]) {
                        return _sb(method, instructions, "L3232");
                    }
                    ctx.sp = entrySp[b];
                } else if (!reachable) {
                    return _sb(method, instructions, "L3236");
                }
                ctx.clearPendings();
                ctx.resetInitializedClasses();
                reachable = true;
            } else if (!reachable && opens.isEmpty()) {
                // Dead straight-line block: emit nothing for its
                // instructions, but DO fall through to the region-close
                // scan below -- a try/loop region whose last block is
                // unreachable still needs its ``} catch``/``}`` emitted,
                // or the brace structure is severed (observed as
                // ``Expected "finally" but found "B6"`` from esbuild).
                emitDeadBlock = true;
            } else if (!reachable) {
                return _sb(method, instructions, "L3244"); // region opens at an unreachable block -- bail
            }
            for (long[] r : opens) {
                if (r[2] == 1) {
                    bodyOut.append("  try {\n");
                    appendRegionLabels(bodyOut, ownedLabels.get((int) (-2 - r[3])), ownedPre.get((int) (-2 - r[3])));
                } else {
                    bodyOut.append("  B").append(b).append(": for(;;) {\n");
                    appendRegionLabels(bodyOut, ownedLabels.get(b), ownedPre.get(b));
                }
            }
            for (int i = block.start; !emitDeadBlock && i < block.end; i++) {
                Instruction instruction = instructions.get(i);
                if (instruction instanceof Jump) {
                    Jump jump = (Jump) instruction;
                    Integer t = labelToIndex.get(jump.getLabel());
                    int tb = startToBlock.get(t);
                    String cond = structuredJumpCondition(jump.getOpcode(), ctx);
                    if (cond == null && jump.getOpcode() != Opcodes.GOTO) {
                        return _sb(method, instructions, "L3263");
                    }
                    bodyOut.append(ctx.flushAllPending());
                    if (entrySp[tb] < 0) {
                        entrySp[tb] = ctx.sp;
                    } else if (entrySp[tb] != ctx.sp) {
                        return _sb(method, instructions, "L3269");
                    }
                    String go = structuredGoto(tb, b, loopEnd, tryStarts);
                    if (jump.getOpcode() == Opcodes.GOTO) {
                        if (tb != b + 1) {
                            bodyOut.append("  ").append(go).append(";\n");
                        }
                        if (i == block.end - 1) {
                            reachable = (tb == b + 1);
                        }
                    } else {
                        bodyOut.append("  if (").append(cond).append(") ").append(go).append(";\n");
                    }
                    continue;
                }
                if (instruction instanceof SwitchInstruction) {
                    SwitchInstruction sw = (SwitchInstruction) instruction;
                    String sel = ctx.pop();
                    bodyOut.append(ctx.flushAllPending());
                    bodyOut.append("  switch ((").append(sel).append(")|0) {\n");
                    int[] keys = sw.getKeys();
                    Label[] swl = sw.getLabels();
                    for (int ki = 0; swl != null && ki < swl.length; ki++) {
                        Integer t = swl[ki] == null ? null : labelToIndex.get(swl[ki]);
                        int tb = startToBlock.get(t);
                        if (entrySp[tb] < 0) {
                            entrySp[tb] = ctx.sp;
                        } else if (entrySp[tb] != ctx.sp) {
                            return _sb(method, instructions, "L3297");
                        }
                        int key = (keys != null && ki < keys.length) ? keys[ki] : ki;
                        bodyOut.append("  case ").append(key).append(": ")
                               .append(structuredGoto(tb, b, loopEnd, tryStarts)).append(";\n");
                    }
                    Integer dT = sw.getDefaultLabel() == null ? null : labelToIndex.get(sw.getDefaultLabel());
                    int db = startToBlock.get(dT);
                    if (entrySp[db] < 0) {
                        entrySp[db] = ctx.sp;
                    } else if (entrySp[db] != ctx.sp) {
                        return _sb(method, instructions, "L3308");
                    }
                    bodyOut.append("  default: ").append(structuredGoto(db, b, loopEnd, tryStarts)).append(";\n  }\n");
                    if (i == block.end - 1) {
                        reachable = false;
                    }
                    continue;
                }
                if (!appendStraightLineInstruction(bodyOut, method, instructions, i, ctx)) {
                    return _sb(method, instructions, "L3317");
                }
                if (isTerminatingInstruction(instruction) && i == block.end - 1) {
                    reachable = false;
                }
            }
            // Close every region ending at this block, innermost (largest
            // start) first; loop closes synthesize the bottom break, try
            // closes emit the catch dispatch chain.
            java.util.List<long[]> closing = new java.util.ArrayList<long[]>();
            for (long[] r : openByStart) {
                if (r[1] == b) {
                    closing.add(r);
                }
            }
            // Innermost (largest start) first; on an exact-span tie the
            // try closes before the loop (mirror of the open order above).
            java.util.Collections.sort(closing, (x, y) -> {
                int c = Long.compare(y[0], x[0]);
                return c != 0 ? c : Long.compare(y[2], x[2]);
            });
            for (long[] reg : closing) {
                if (reg[2] == 1) {
                    if (reachable) {
                        bodyOut.append(ctx.flushAllPending());
                    }
                    long key = tryKeys.get((int) reg[3]);
                    // the catch writes the exception into s0 -- make sure the
                    // slot is declared even if normal flow never uses it
                    if (ctx.maxObservedStack < 1) {
                        ctx.maxObservedStack = 1;
                    }
                    bodyOut.append("  } catch(__e) {\n");
                    for (int[] hdl : tryRanges.get(key)) {
                        int hB = hdl[0];
                        String type = tryTypes.get(hdl[1]);
                        if (entrySp[hB] < 0) {
                            entrySp[hB] = 1;
                        } else if (entrySp[hB] != 1) {
                            return _sb(method, instructions, "L3351");
                        }
                        bodyOut.append("  { const __t = _Ex(__e, ")
                               .append(type == null ? "null" : "\"" + type + "\"")
                               .append("); if (__t !== null) { s0 = __t; ")
                               .append(structuredGoto(hB, b, loopEnd, tryStarts)).append("; } }\n");
                    }
                    bodyOut.append("  throw __e;\n  }\n");
                    // control continues after the catch only via try-body
                    // fallthrough; reachable is unchanged.
                    ctx.clearPendings();
                    ctx.resetInitializedClasses();
                    continue;
                }
                int h = (int) reg[0];
                boolean bottomBreak = reachable;
                if (bottomBreak) {
                    // Falling off the bottom of for(;;) would loop; exit instead.
                    bodyOut.append(ctx.flushAllPending());
                    bodyOut.append("  break B").append(h).append(";\n");
                }
                bodyOut.append("  }\n");
                // Right after the for(;;) close, control arrives ONLY via the
                // synthesized bottom break (jumps from inside the loop to
                // later blocks use those blocks' own labels). Without one,
                // this point is unreachable until the next labeled target.
                reachable = bottomBreak;
                ctx.clearPendings();
                ctx.resetInitializedClasses();
            }
            if (reachable && b + 1 < blocks.size() && targets.contains(b + 1) && !loopEnd.containsKey(b + 1)) {
                bodyOut.append(ctx.flushAllPending());
                if (entrySp[b + 1] < 0) {
                    entrySp[b + 1] = ctx.sp;
                } else if (entrySp[b + 1] != ctx.sp) {
                    return _sb(method, instructions, "L3386");
                }
            }
        }
        return true;
    }

    private static boolean loopEndProbeEmpty(List<Instruction> instructions, Map<Label, Integer> labelToIndex) {
        java.util.List<BasicBlock> blocks = buildBasicBlocks(instructions, labelToIndex);
        for (int i = 0; i < blocks.size(); i++) {
            for (int x : blocks.get(i).succs) {
                if (x <= i) {
                    return false;
                }
            }
        }
        return true;
    }

    /** break/continue statement reaching block tb from block b. */
    private static String structuredGoto(int tb, int b, java.util.TreeMap<Integer, Integer> loopEnd,
            java.util.TreeSet<Integer> tryStarts) {
        if (loopEnd.containsKey(tb) && tb <= b) {
            return "continue B" + tb;   // back edge to enclosing loop header
        }
        if (loopEnd.containsKey(tb)) {
            return "break P" + tb;      // forward entry to a loop's top
        }
        if (tryStarts.contains(tb) && tb > b) {
            return "break P" + tb;      // forward entry at a try region's start
        }
        return "break B" + tb;
    }

    /** Open the labeled blocks owned by one region, deepest target first
     * (B-labels for plain forward targets, P-labels for pre-header entries),
     * interleaved in descending block order so closes pop in block order. */
    private static void appendRegionLabels(StringBuilder bodyOut,
            java.util.List<Integer> labels, java.util.List<Integer> preLabels) {
        java.util.TreeMap<Integer, String> merged = new java.util.TreeMap<Integer, String>();
        if (labels != null) {
            for (int t : labels) {
                merged.put(t, "B");
            }
        }
        if (preLabels != null) {
            for (int t : preLabels) {
                merged.put(t, "P");
            }
        }
        for (java.util.Map.Entry<Integer, String> e : merged.descendingMap().entrySet()) {
            bodyOut.append("  ").append(e.getValue()).append(e.getKey()).append(": {\n");
        }
    }

    /** JS condition for a conditional jump opcode, popping its operands. */
    private static String structuredJumpCondition(int opcode, StraightLineContext ctx) {
        switch (opcode) {
            case Opcodes.GOTO: return null;
            case Opcodes.IFEQ: return "(" + ctx.pop() + "|0) == 0";
            case Opcodes.IFNE: return "(" + ctx.pop() + "|0) != 0";
            case Opcodes.IFLT: return "(" + ctx.pop() + "|0) < 0";
            case Opcodes.IFLE: return "(" + ctx.pop() + "|0) <= 0";
            case Opcodes.IFGT: return "(" + ctx.pop() + "|0) > 0";
            case Opcodes.IFGE: return "(" + ctx.pop() + "|0) >= 0";
            case Opcodes.IFNULL: return ctx.pop() + " == null";
            case Opcodes.IFNONNULL: return ctx.pop() + " != null";
            case Opcodes.IF_ICMPEQ: { String b = ctx.pop(), a = ctx.pop(); return "(" + a + "|0) == (" + b + "|0)"; }
            case Opcodes.IF_ICMPNE: { String b = ctx.pop(), a = ctx.pop(); return "(" + a + "|0) != (" + b + "|0)"; }
            case Opcodes.IF_ICMPLT: { String b = ctx.pop(), a = ctx.pop(); return "(" + a + "|0) < (" + b + "|0)"; }
            case Opcodes.IF_ICMPLE: { String b = ctx.pop(), a = ctx.pop(); return "(" + a + "|0) <= (" + b + "|0)"; }
            case Opcodes.IF_ICMPGT: { String b = ctx.pop(), a = ctx.pop(); return "(" + a + "|0) > (" + b + "|0)"; }
            case Opcodes.IF_ICMPGE: { String b = ctx.pop(), a = ctx.pop(); return "(" + a + "|0) >= (" + b + "|0)"; }
            case Opcodes.IF_ACMPEQ: { String b = ctx.pop(), a = ctx.pop(); return a + " === " + b; }
            case Opcodes.IF_ACMPNE: { String b = ctx.pop(), a = ctx.pop(); return a + " !== " + b; }
            default: return null;
        }
    }

    private static boolean isStraightLineEligible(BytecodeMethod method, List<Instruction> instructions) {
        if (emitsMonitor(method)) {
            return false;
        }
        // ATHROW is straight-line-friendly: we just emit ``throw
        // stack.q();`` and anything past it is dead. The earlier
        // exclusion was conservative; allowing it lets many simple
        // ``throw new Foo(msg)`` methods skip the full switch/case
        // interpreter scaffolding.
        //
        // Jump / SwitchInstruction / TryCatch / MultiArray still
        // require the interpreter because they either branch or
        // implement a runtime exception table the straight-line
        // emitter has no place to hang.
        //
        // MONITORENTER/EXIT also need the interpreter so the stack
        // entry that holds the monitor can be tracked across the
        // implicit ``pc`` progression.
        for (int i = 0; i < instructions.size(); i++) {
            Instruction instruction = instructions.get(i);
            if (instruction instanceof Jump || instruction instanceof SwitchInstruction || instruction instanceof TryCatch
                    || instruction instanceof MultiArray) {
                return false;
            }
            if (instruction instanceof BasicInstruction) {
                int opcode = ((BasicInstruction) instruction).getOpcode();
                if (opcode == Opcodes.MONITORENTER || opcode == Opcodes.MONITOREXIT) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean appendStraightLineInstruction(StringBuilder out, BytecodeMethod method,
            List<Instruction> instructions, int index, StraightLineContext ctx) {
        Instruction instruction = instructions.get(index);
        if (instruction instanceof LabelInstruction || instruction instanceof LineNumber || instruction instanceof LocalVariable) {
            return true;
        }
        if (instruction instanceof TryCatch) {
            // Exception-table marker, not executable code. The structured
            // emitter consumed the whole table up front (tryRanges) and
            // bails before reaching here when any entry is unsupported;
            // plain straight-line bodies can't contain one (the eligibility
            // scan rejects methods with exception tables).
            return true;
        }
        if (instruction instanceof BasicInstruction) {
            return appendStraightLineBasicInstruction(out, method, (BasicInstruction) instruction, ctx);
        }
        if (instruction instanceof VarOp) {
            return appendStraightLineVarInstruction(out, (VarOp) instruction, ctx);
        }
        if (instruction instanceof IInc) {
            IInc iinc = (IInc) instruction;
            ctx.localsUsed[iinc.getVar()] = true;
            // IINC writes the local exactly like the store opcodes do: any
            // deferred pending read of lN (or a field path based on it) must
            // materialise BEFORE the increment, or expressions like
            // ``data[off + i++]`` read the post-increment value (observed as
            // the UTF-8 decoder skipping byte 0 and wedging boot).
            out.append(ctx.flushPendingLocal(iinc.getVar()));
            out.append("  l").append(iinc.getVar()).append(" = ((l").append(iinc.getVar()).append(" || 0) + ")
                    .append(iinc.getAmount()).append(") | 0;\n");
            return true;
        }
        if (instruction instanceof Ldc) {
            return appendStraightLineLdcInstruction(out, (Ldc) instruction, ctx);
        }
        if (instruction instanceof TypeInstruction) {
            return appendStraightLineTypeInstruction(out, (TypeInstruction) instruction, ctx);
        }
        if (instruction instanceof Field) {
            return appendStraightLineFieldInstruction(out, (Field) instruction, ctx, false);
        }
        if (instruction instanceof Invoke) {
            return appendStraightLineInvokeInstruction(out, (Invoke) instruction, instructions, index, ctx);
        }
        return false;
    }

    // Category-aware DUP emission. The JVM dup opcodes are defined over operand
    // stack SLOTS (a long/double occupies two), but the JS backend models a
    // long/double as a SINGLE stack entry. ASM frame analysis (Parser) resolves
    // each dup into ENTRY terms: duplicate the top ``nDup`` entries and reinsert
    // the copy beneath the next ``nSkip`` entries. This covers all category-1
    // and category-2 forms of DUP2/DUP2_X1/DUP2_X2/DUP_X2 uniformly.
    //
    // Without this, e.g. ``totalIn = totalOut = 0L`` (a dup2_x1 of a long over a
    // ref) was emitted with the category-1 three-value shuffle, swapping object
    // and value on the second store -- so the field never got written.
    private static void emitDup(StringBuilder out, StraightLineContext ctx, int nDup, int nSkip) {
        int total = nDup + nSkip;
        String[] temps = new String[total];
        // temps[0] = topmost value (first popped).
        for (int i = 0; i < total; i++) {
            String v = ctx.pop();
            String t = ctx.nextTemp("__dup");
            out.append("  let ").append(t).append(" = ").append(v).append(";\n");
            temps[i] = t;
        }
        // Bottom copy of the duplicated entries (restore original bottom->top order).
        for (int i = nDup - 1; i >= 0; i--) {
            out.append("  ").append(ctx.push(temps[i])).append(";\n");
        }
        // The skipped entries, in original order.
        for (int i = total - 1; i >= nDup; i--) {
            out.append("  ").append(ctx.push(temps[i])).append(";\n");
        }
        // Top copy of the duplicated entries.
        for (int i = nDup - 1; i >= 0; i--) {
            out.append("  ").append(ctx.push(temps[i])).append(";\n");
        }
    }

    private static boolean appendStraightLineBasicInstruction(StringBuilder out, BytecodeMethod method, BasicInstruction instruction,
            StraightLineContext ctx) {
        switch (instruction.getOpcode()) {
            case Opcodes.NOP:
                return true;
            case Opcodes.ACONST_NULL:
                out.append("  ").append(ctx.push("null")).append(";\n");
                return true;
            case Opcodes.ICONST_M1:
                out.append("  ").append(ctx.push("-1")).append(";\n");
                return true;
            case Opcodes.ICONST_0:
            case Opcodes.ICONST_1:
            case Opcodes.ICONST_2:
            case Opcodes.ICONST_3:
            case Opcodes.ICONST_4:
            case Opcodes.ICONST_5:
                out.append("  ").append(ctx.push(Integer.toString(instruction.getOpcode() - Opcodes.ICONST_0))).append(";\n");
                return true;
            // A long in the safe range is a plain number, so 0L and 1L are the literals
            // rather than the runtime's _L0/_L1 constants. Reading a top-level const is a
            // context-slot load V8 does not fold here: an accumulator seeded from one
            // (`long s = 0; for (...) s += a[i];`) is typed as any number and every
            // _Ladd in the loop keeps its type tests -- 2.5x slower in node on
            // arraySequential's reduction than the same loop seeded with 0.
            case Opcodes.LCONST_0:
                out.append("  ").append(ctx.push("0")).append(";\n");
                return true;
            case Opcodes.LCONST_1:
                out.append("  ").append(ctx.push("1")).append(";\n");
                return true;
            case Opcodes.FCONST_0:
            case Opcodes.DCONST_0:
                out.append("  ").append(ctx.push("0.0")).append(";\n");
                return true;
            case Opcodes.FCONST_1:
            case Opcodes.DCONST_1:
                out.append("  ").append(ctx.push("1.0")).append(";\n");
                return true;
            case Opcodes.FCONST_2:
                out.append("  ").append(ctx.push("2.0")).append(";\n");
                return true;
            case Opcodes.BIPUSH:
            case Opcodes.SIPUSH:
                out.append("  ").append(ctx.push(Integer.toString(instruction.getValue()))).append(";\n");
                return true;
            case Opcodes.ILOAD:
            case Opcodes.LLOAD:
            case Opcodes.FLOAD:
            case Opcodes.DLOAD:
            case Opcodes.ALOAD:
                ctx.localsUsed[instruction.getValue()] = true;
                out.append("  ").append(ctx.push("l" + instruction.getValue())).append(";\n");
                return true;
            case Opcodes.ISTORE:
            case Opcodes.LSTORE:
            case Opcodes.FSTORE:
            case Opcodes.DSTORE:
            case Opcodes.ASTORE:
                ctx.localsUsed[instruction.getValue()] = true;
                out.append(ctx.flushPendingLocal(instruction.getValue()));
                out.append("  l").append(instruction.getValue()).append(" = ").append(ctx.pop()).append(";\n");
                return true;
            case Opcodes.POP:
                ctx.pop();
                return true;
            case Opcodes.POP2:
                // POP2 pops two SLOTS: one category-2 value (long/double) or two
                // category-1 values. The JS backend models a long/double as ONE
                // entry, so popping a fixed two entries discards an extra value
                // when the top is category-2. getDupNDup() carries the resolved
                // entry count (1 or 2) from ASM frame analysis; -1 = legacy.
                if (instruction.getDupNDup() >= 0) {
                    for (int i = 0; i < instruction.getDupNDup(); i++) {
                        ctx.pop();
                    }
                    return true;
                }
                ctx.pop();
                ctx.pop();
                return true;
            case Opcodes.DUP: {
                String value = ctx.peek(0);
                String temp = ctx.nextTemp("__dup");
                out.append("  let ").append(temp).append(" = ").append(value).append(";\n");
                out.append("  ").append(ctx.push(temp)).append(";\n");
                return true;
            }
            case Opcodes.DUP_X1: {
                String v1 = ctx.pop();
                String v2 = ctx.pop();
                String t1 = ctx.nextTemp("__dup");
                String t2 = ctx.nextTemp("__dup");
                out.append("  let ").append(t1).append(" = ").append(v1).append(";\n");
                out.append("  let ").append(t2).append(" = ").append(v2).append(";\n");
                out.append("  ").append(ctx.push(t1)).append(";\n");
                out.append("  ").append(ctx.push(t2)).append(";\n");
                out.append("  ").append(ctx.push(t1)).append(";\n");
                return true;
            }
            case Opcodes.DUP_X2: {
                if (instruction.getDupNDup() >= 0) {
                    emitDup(out, ctx, instruction.getDupNDup(), instruction.getDupNSkip());
                    return true;
                }
                String v1 = ctx.pop();
                String v2 = ctx.pop();
                String v3 = ctx.pop();
                String t1 = ctx.nextTemp("__dup");
                String t2 = ctx.nextTemp("__dup");
                String t3 = ctx.nextTemp("__dup");
                out.append("  let ").append(t1).append(" = ").append(v1).append(";\n");
                out.append("  let ").append(t2).append(" = ").append(v2).append(";\n");
                out.append("  let ").append(t3).append(" = ").append(v3).append(";\n");
                out.append("  ").append(ctx.push(t1)).append(";\n");
                out.append("  ").append(ctx.push(t3)).append(";\n");
                out.append("  ").append(ctx.push(t2)).append(";\n");
                out.append("  ").append(ctx.push(t1)).append(";\n");
                return true;
            }
            case Opcodes.DUP2: {
                if (instruction.getDupNDup() >= 0) {
                    emitDup(out, ctx, instruction.getDupNDup(), instruction.getDupNSkip());
                    return true;
                }
                String v1 = ctx.pop();
                String v2 = ctx.pop();
                String t1 = ctx.nextTemp("__dup");
                String t2 = ctx.nextTemp("__dup");
                out.append("  let ").append(t1).append(" = ").append(v1).append(";\n");
                out.append("  let ").append(t2).append(" = ").append(v2).append(";\n");
                out.append("  ").append(ctx.push(t2)).append(";\n");
                out.append("  ").append(ctx.push(t1)).append(";\n");
                out.append("  ").append(ctx.push(t2)).append(";\n");
                out.append("  ").append(ctx.push(t1)).append(";\n");
                return true;
            }
            case Opcodes.DUP2_X1: {
                if (instruction.getDupNDup() >= 0) {
                    emitDup(out, ctx, instruction.getDupNDup(), instruction.getDupNSkip());
                    return true;
                }
                String v1 = ctx.pop();
                String v2 = ctx.pop();
                String v3 = ctx.pop();
                String t1 = ctx.nextTemp("__dup");
                String t2 = ctx.nextTemp("__dup");
                String t3 = ctx.nextTemp("__dup");
                out.append("  let ").append(t1).append(" = ").append(v1).append(";\n");
                out.append("  let ").append(t2).append(" = ").append(v2).append(";\n");
                out.append("  let ").append(t3).append(" = ").append(v3).append(";\n");
                out.append("  ").append(ctx.push(t2)).append(";\n");
                out.append("  ").append(ctx.push(t1)).append(";\n");
                out.append("  ").append(ctx.push(t3)).append(";\n");
                out.append("  ").append(ctx.push(t2)).append(";\n");
                out.append("  ").append(ctx.push(t1)).append(";\n");
                return true;
            }
            case Opcodes.DUP2_X2: {
                if (instruction.getDupNDup() >= 0) {
                    emitDup(out, ctx, instruction.getDupNDup(), instruction.getDupNSkip());
                    return true;
                }
                String v1 = ctx.pop();
                String v2 = ctx.pop();
                String v3 = ctx.pop();
                String v4 = ctx.pop();
                String t1 = ctx.nextTemp("__dup");
                String t2 = ctx.nextTemp("__dup");
                String t3 = ctx.nextTemp("__dup");
                String t4 = ctx.nextTemp("__dup");
                out.append("  let ").append(t1).append(" = ").append(v1).append(";\n");
                out.append("  let ").append(t2).append(" = ").append(v2).append(";\n");
                out.append("  let ").append(t3).append(" = ").append(v3).append(";\n");
                out.append("  let ").append(t4).append(" = ").append(v4).append(";\n");
                out.append("  ").append(ctx.push(t2)).append(";\n");
                out.append("  ").append(ctx.push(t1)).append(";\n");
                out.append("  ").append(ctx.push(t4)).append(";\n");
                out.append("  ").append(ctx.push(t3)).append(";\n");
                out.append("  ").append(ctx.push(t2)).append(";\n");
                out.append("  ").append(ctx.push(t1)).append(";\n");
                return true;
            }
            case Opcodes.SWAP: {
                String v1 = ctx.pop();
                String v2 = ctx.pop();
                if (!ctx.lastPopWasPending) {
                    // The lower value lives in the very slot the first push
                    // below assigns, so it has to be read out before that:
                    // "s0 = s1; s1 = s0;" left both entries holding the top
                    // value, and the swap was lost. No Java compiler writes
                    // SWAP over two computed values, which is how this stood.
                    String saved = ctx.nextTemp("__dup");
                    out.append("  let ").append(saved).append(" = ").append(v2).append(";\n");
                    v2 = saved;
                }
                out.append("  ").append(ctx.push(v1)).append(";\n");
                out.append("  ").append(ctx.push(v2)).append(";\n");
                return true;
            }
            // Wrapped on the way out too: a sum left past int32 becomes a heap
            // double in V8, and an array or local that once held one stays
            // double-typed (arraySequential measured 3x slower without it).
            case Opcodes.IADD:
                return emitBinary(out, ctx, "(((%s|0) + (%s|0)) | 0)");
            case Opcodes.ISUB:
                return emitBinary(out, ctx, "(((%s|0) - (%s|0)) | 0)");
            case Opcodes.IMUL:
                // Math.imul, never (a|0) * (b|0): a product past 2^53 is rounded
                // as a double before |0 truncates it, so 0x7fffffff * 0x7fffffff
                // came out 0 instead of 1 -- every hash, PRNG and checksum that
                // multiplies by a large constant diverged from the JVM. imul
                // applies ToInt32 to its operands exactly as |0 did.
                return emitBinary(out, ctx, "Math.imul(%s, %s)");
            case Opcodes.LADD:
                return emitBinary(out, ctx, "_Ladd(%s, %s)");
            // A float result is rounded to the nearest float, as the JVM does
            // after every float operation. JavaScript computes in double
            // precision, and the bits a float cannot hold would otherwise be
            // carried into the next operation. Double results are left alone.
            case Opcodes.FADD:
                return emitBinary(out, ctx, "Math.fround(%s + %s)");
            case Opcodes.DADD:
                return emitBinary(out, ctx, "(%s + %s)");
            case Opcodes.LSUB:
                return emitBinary(out, ctx, "_Lsub(%s, %s)");
            case Opcodes.FSUB:
                return emitBinary(out, ctx, "Math.fround(%s - %s)");
            case Opcodes.DSUB:
                return emitBinary(out, ctx, "(%s - %s)");
            case Opcodes.LMUL:
                return emitBinary(out, ctx, "_Lmul(%s, %s)");
            case Opcodes.FMUL:
                return emitBinary(out, ctx, "Math.fround(%s * %s)");
            case Opcodes.DMUL:
                return emitBinary(out, ctx, "(%s * %s)");
            case Opcodes.IDIV:
                return emitBinary(out, ctx, "_Id(%s, %s)");
            case Opcodes.LDIV:
                return emitBinary(out, ctx, "_Ldiv(%s, %s)");
            case Opcodes.FDIV:
                return emitBinary(out, ctx, "Math.fround(%s / %s)");
            case Opcodes.DDIV:
                return emitBinary(out, ctx, "(%s / %s)");
            case Opcodes.IREM:
                return emitBinary(out, ctx, "_Ir(%s, %s)");
            case Opcodes.LREM:
                return emitBinary(out, ctx, "_Lrem(%s, %s)");
            case Opcodes.FREM:
                return emitBinary(out, ctx, "Math.fround(%s %% %s)");
            case Opcodes.DREM:
                return emitBinary(out, ctx, "(%s %% %s)");
            case Opcodes.INEG:
                return emitUnary(out, ctx, "-(%s|0)");
            case Opcodes.LNEG:
                return emitUnary(out, ctx, "_Lneg(%s)");
            // FNEG needs no rounding: it flips the sign bit, and the negation
            // of a float is a float.
            case Opcodes.FNEG:
            case Opcodes.DNEG:
                return emitUnary(out, ctx, "-%s");
            case Opcodes.ISHL:
                return emitBinary(out, ctx, "((%s|0) << (%s & 31))");
            case Opcodes.LSHL:
                return emitBinary(out, ctx, "_Lshl(%s, %s)");
            case Opcodes.ISHR:
                return emitBinary(out, ctx, "((%s|0) >> (%s & 31))");
            case Opcodes.LSHR:
                return emitBinary(out, ctx, "_Lshr(%s, %s)");
            case Opcodes.IUSHR:
                return emitBinary(out, ctx, "((%s >>> (%s & 31)) | 0)");
            case Opcodes.LUSHR:
                return emitBinary(out, ctx, "_Lushr(%s, %s)");
            case Opcodes.IAND:
                return emitBinary(out, ctx, "((%s|0) & (%s|0))");
            case Opcodes.LAND:
                return emitBinary(out, ctx, "_Land(%s, %s)");
            case Opcodes.IOR:
                return emitBinary(out, ctx, "((%s|0) | (%s|0))");
            case Opcodes.LOR:
                return emitBinary(out, ctx, "_Lor(%s, %s)");
            case Opcodes.IXOR:
                return emitBinary(out, ctx, "((%s|0) ^ (%s|0))");
            case Opcodes.LXOR:
                return emitBinary(out, ctx, "_Lxor(%s, %s)");
            case Opcodes.I2L:
                return emitUnary(out, ctx, "(%s | 0)");
            // A long reaches a float in one rounding, which is not what
            // rounding its double would give; the runtime's _Ll2f does that.
            case Opcodes.L2F:
                return emitUnary(out, ctx, "_Ll2f(%s)");
            case Opcodes.L2D:
                return emitUnary(out, ctx, "_Ll2d(%s)");
            // An int above 2^24 and most doubles are not floats.
            //
            // The int conversions also wrap their operand with |0. IADD, ISUB
            // and INEG leave a sum past 2^31 as it is and every instruction
            // that reads an int wraps it on the way in; a conversion to float
            // or double is such a reader, and without the wrap
            // (double) (Integer.MAX_VALUE + 1) was 2147483648.0 where Java
            // says -2147483648.0, and (float) -Integer.MIN_VALUE was positive.
            case Opcodes.I2F:
                return emitUnary(out, ctx, "Math.fround(%s|0)");
            case Opcodes.D2F:
                return emitUnary(out, ctx, "Math.fround(%s)");
            case Opcodes.I2D:
                return emitUnary(out, ctx, "(%s|0)");
            case Opcodes.F2D:
                return true;
            case Opcodes.I2B:
                return emitUnary(out, ctx, "((%s << 24) >> 24)");
            case Opcodes.I2C:
                return emitUnary(out, ctx, "(%s & 65535)");
            case Opcodes.I2S:
                return emitUnary(out, ctx, "((%s << 16) >> 16)");
            case Opcodes.L2I:
                return emitUnary(out, ctx, "_Ll2i(%s)");
            // Java saturates: (int) 3.0e9 is Integer.MAX_VALUE and
            // (int) Float.POSITIVE_INFINITY is too. "x | 0" wraps instead,
            // modulo 2^32, so the first was -1294967296 and the second 0.
            // The runtime's _d2i clamps before it truncates.
            case Opcodes.F2I:
            case Opcodes.D2I:
                return emitUnary(out, ctx, "_d2i(%s)");
            case Opcodes.F2L:
            case Opcodes.D2L:
                return emitUnary(out, ctx, "_Ld2l(%s)");
            case Opcodes.LCMP:
                return emitBinary(out, ctx, "_Lcmp(%s, %s)");
            case Opcodes.FCMPL:
            case Opcodes.DCMPL:
                return emitBinary(out, ctx, "((isNaN(%s) || isNaN(%s)) ? -1 : (%s < %s ? -1 : (%s > %s ? 1 : 0)))", true);
            case Opcodes.FCMPG:
            case Opcodes.DCMPG:
                return emitBinary(out, ctx, "((isNaN(%s) || isNaN(%s)) ? 1 : (%s < %s ? -1 : (%s > %s ? 1 : 0)))", true);
            case Opcodes.IRETURN:
            case Opcodes.ARETURN:
            case Opcodes.LRETURN:
            case Opcodes.FRETURN:
            case Opcodes.DRETURN:
                out.append("  return ").append(ctx.pop()).append(";\n");
                return true;
            case Opcodes.RETURN:
                out.append("  return null;\n");
                return true;
            case Opcodes.ATHROW:
                out.append("  throw ").append(ctx.pop()).append(";\n");
                return true;
            case Opcodes.MONITORENTER: {
                // ``_me`` may yield (contended monitor / cooperative
                // hand-off), so this opcode only reaches here in
                // suspending bodies (the eligibility scan bails sync
                // ones). Pending field reads materialise first: the
                // enter is a synchronization point and another green
                // thread may have run since they were deferred.
                String target = ctx.pop();
                out.append(ctx.flushPendingFieldReads());
                out.append("  ").append(monitorEnterCall(target)).append(";\n");
                return true;
            }
            case Opcodes.MONITOREXIT: {
                String target = ctx.pop();
                out.append(ctx.flushPendingFieldReads());
                out.append("  _mx(").append(target).append(");\n");
                return true;
            }
            case Opcodes.ARRAYLENGTH:
                return emitUnary(out, ctx, "%s.length");
            case Opcodes.AALOAD:
            case Opcodes.IALOAD:
            case Opcodes.LALOAD:
            case Opcodes.FALOAD:
            case Opcodes.DALOAD:
            case Opcodes.BALOAD:
            case Opcodes.CALOAD:
            case Opcodes.SALOAD: {
                String idx = ctx.pop();
                String arr = ctx.pop();
                java.util.Set<Instruction> hotArraySites = currentLoopNewSites;
                if (hotArraySites != null && hotArraySites.contains(instruction)
                        && isPureOperand(arr) && isPureOperand(idx)) {
                    // The bounds test as a statement and the load as a plain element read.
                    // Through _A the load is one site shared by every array access in the
                    // program -- int, double and reference arrays alike -- so its feedback
                    // is megamorphic in any real application. The failing case still goes
                    // through _A, which throws exactly what it always did (a null array is
                    // a NullPointerException, a bad index ArrayIndexOutOfBoundsException).
                    // A statement rather than `ok ? a[i] : _A(a, i)`: the conditional merges
                    // an unboxed element with _A's tagged result and boxes every load. In
                    // headless Chrome on an 8M-element int reduction: shared _A 98ms, the
                    // conditional 212ms, this form 38ms, a bare `a[i]` 27ms.
                    out.append("  if(").append(arr).append("==null||").append(idx).append(">>>0>=")
                            .append(arr).append(".length)_A(").append(arr).append(",").append(idx).append(");\n");
                    out.append("  ").append(ctx.push(arr + "[" + idx + "]")).append(";\n");
                    return true;
                }
                out.append("  ").append(ctx.push("_A(" + arr + ", " + idx + ")")).append(";\n");
                return true;
            }
            case Opcodes.AASTORE:
            case Opcodes.IASTORE:
            case Opcodes.LASTORE:
            case Opcodes.FASTORE:
            case Opcodes.DASTORE:
            case Opcodes.BASTORE:
            case Opcodes.CASTORE:
            case Opcodes.SASTORE: {
                String value = ctx.pop();
                String idx = ctx.pop();
                String arr = ctx.pop();
                java.util.Set<Instruction> hotArraySites = currentLoopNewSites;
                if (hotArraySites != null && hotArraySites.contains(instruction)
                        && isPureOperand(arr) && isPureOperand(idx)) {
                    // As for the loads above, inside loops only. The value is evaluated once on either branch,
                    // after the array and index, as Java evaluates it.
                    out.append("  if(").append(arr).append("==null||").append(idx).append(">>>0>=")
                            .append(arr).append(".length)_T(").append(arr).append(",").append(idx).append(",")
                            .append(value).append(");else ").append(arr).append("[").append(idx).append("]=")
                            .append(value).append(";\n");
                    return true;
                }
                out.append("  _T(").append(arr).append(", ").append(idx).append(", ").append(value).append(");\n");
                return true;
            }
            default:
                return false;
        }
    }

    private static boolean emitBinary(StringBuilder out, StraightLineContext ctx, String format) {
        return emitBinary(out, ctx, format, false);
    }

    private static boolean emitBinary(StringBuilder out, StraightLineContext ctx, String format, boolean repeatedArgs) {
        String b = ctx.pop();
        boolean bPending = ctx.lastPopWasPending;
        boolean bField = ctx.lastPopHadField;
        String a = ctx.pop();
        boolean aPending = ctx.lastPopWasPending;
        boolean aField = ctx.lastPopHadField;
        String expr;
        if (repeatedArgs) {
            // The format names each operand three times, and an operand can
            // be a deferred expression rather than a slot: canDeferInvokeResult
            // lets a call's result ride into a compare, so "f() > 0.5" was
            // written with three copies of the call and ran f up to three
            // times. Anything that is not a bare local or a literal is settled
            // in the slot it would have occupied, the left operand first, and
            // the format names the slot.
            if (aPending && !StraightLineContext.isDeferrable(a)) {
                out.append("  s").append(ctx.sp).append(" = ").append(a).append(";\n");
                a = "s" + ctx.sp;
            }
            if (bPending && !StraightLineContext.isDeferrable(b)) {
                out.append("  s").append(ctx.sp + 1).append(" = ").append(b).append(";\n");
                b = "s" + (ctx.sp + 1);
            }
            expr = String.format(format, a, b, a, b, a, b);
        } else {
            expr = String.format(format, a, b);
        }
        if (aPending && bPending && !repeatedArgs) {
            out.append("  ").append(ctx.pushComposite(expr, aField || bField)).append(";\n");
        } else {
            out.append("  ").append(ctx.push(expr)).append(";\n");
        }
        return true;
    }

    /// The JavaScript literal of a float constant. `Float.toString` is the
    /// shortest decimal that names the float among floats - "0.1" - and
    /// JavaScript reads that as the double nearest 0.1, which is a different
    /// number. The double a float widens to is exact, and its own shortest
    /// decimal reads back as that same double. NaN and the infinities print as
    /// the names JavaScript gives them.
    private static String floatLiteral(Float value) {
        return Double.toString(value.doubleValue());
    }

    private static boolean emitUnary(StringBuilder out, StraightLineContext ctx, String format) {
        String value = ctx.pop();
        boolean vPending = ctx.lastPopWasPending;
        boolean vField = ctx.lastPopHadField;
        String expr = String.format(format, value);
        if (vPending) {
            out.append("  ").append(ctx.pushComposite(expr, vField)).append(";\n");
        } else {
            out.append("  ").append(ctx.push(expr)).append(";\n");
        }
        return true;
    }

    private static boolean appendStraightLineVarInstruction(StringBuilder out, VarOp instruction, StraightLineContext ctx) {
        switch (instruction.getOpcode()) {
            case Opcodes.BIPUSH:
            case Opcodes.SIPUSH:
                out.append("  ").append(ctx.push(Integer.toString(instruction.getIndex()))).append(";\n");
                return true;
            case Opcodes.NEWARRAY: {
                String size = ctx.pop();
                out.append("  ").append(ctx.push("_j(" + size + ", \"" + primitiveArrayType(instruction.getIndex()) + "\", 1)")).append(";\n");
                return true;
            }
            case Opcodes.ILOAD:
            case Opcodes.LLOAD:
            case Opcodes.FLOAD:
            case Opcodes.DLOAD:
            case Opcodes.ALOAD:
                ctx.localsUsed[instruction.getIndex()] = true;
                out.append("  ").append(ctx.push("l" + instruction.getIndex())).append(";\n");
                return true;
            case Opcodes.ISTORE:
            case Opcodes.LSTORE:
            case Opcodes.FSTORE:
            case Opcodes.DSTORE:
            case Opcodes.ASTORE:
                ctx.localsUsed[instruction.getIndex()] = true;
                out.append(ctx.flushPendingLocal(instruction.getIndex()));
                out.append("  l").append(instruction.getIndex()).append(" = ").append(ctx.pop()).append(";\n");
                return true;
            default:
                return false;
        }
    }

    private static boolean appendStraightLineLdcInstruction(StringBuilder out, Ldc instruction, StraightLineContext ctx) {
        Object value = instruction.getValue();
        if (value instanceof String) {
            String literal = "_L(\"" + JavascriptNameUtil.escapeJs((String) value) + "\")";
            java.util.Set<Instruction> loopSites = currentLoopNewSites;
            // Not in an incremental translation: _Lc is one array for the whole VM and this
            // translator numbers its slots from 0, as the one that built the host did, so
            // the loop would read the host's text or leave its own for the host to read.
            if (loopSites != null && loopSites.contains(instruction) && !JavascriptIncremental.isActive()) {
                // A literal read in a loop keeps its String in a slot of its own. _L looks
                // the text up in the literal table on every read -- a dictionary lookup
                // over every literal in the program (4,675 in the transpiled gallery),
                // repeated per iteration. Outside loops the lookup runs once and the
                // slot's ~20 bytes would not pay for themselves.
                String slot = "_Lc[" + literalCacheSlot((String) value) + "]";
                literal = "(" + slot + "||(" + slot + "=" + literal + "))";
            }
            out.append("  ").append(ctx.push(literal)).append(";\n");
            return true;
        }
        if (value instanceof Long) {
            out.append("  ").append(ctx.push(javascriptLongLiteral((Long) value))).append(";\n");
            return true;
        }
        if (value instanceof Float) {
            out.append("  ").append(ctx.push(floatLiteral((Float) value))).append(";\n");
            return true;
        }
        if (value instanceof Integer || value instanceof Double) {
            out.append("  ").append(ctx.push(value.toString())).append(";\n");
            return true;
        }
        if (value instanceof Type) {
            Type type = (Type) value;
            if (type.getSort() == Type.OBJECT) {
                out.append("  ").append(ctx.push("jvm.getClassObject(\"" + JavascriptNameUtil.sanitizeClassName(type.getInternalName()) + "\")")).append(";\n");
                return true;
            }
            if (type.getSort() == Type.ARRAY) {
                out.append("  ").append(ctx.push(arrayClassObjectExpression(type))).append(";\n");
                return true;
            }
        }
        return false;
    }

    /**
     * Expression yielding the {@code java.lang.Class} object for an array
     * class literal (e.g. {@code byte[].class}, {@code String[].class}). The
     * bytecode is {@code ldc} of an {@code ARRAY}-sort {@link Type}, which the
     * OBJECT-only path above does not cover. {@code jvm.getArrayClass} lazily
     * creates and caches the array class under the same name array instances
     * use ({@code JAVA_BYTE[]}, {@code java_lang_String[]}), so the literal and
     * {@code someArray.getClass()} resolve to the identical class object.
     */
    private static String arrayClassObjectExpression(Type type) {
        Type element = type.getElementType();
        String componentToken;
        if (element.getSort() == Type.OBJECT) {
            componentToken = JavascriptNameUtil.sanitizeClassName(element.getInternalName());
        } else {
            componentToken = primitiveComponentToken(element);
        }
        return "jvm.getArrayClass(\"" + componentToken + "\", " + type.getDimensions() + ").classObject";
    }

    /** Maps a primitive array element {@link Type} to its runtime {@code JAVA_*} token. */
    private static String primitiveComponentToken(Type element) {
        switch (element.getSort()) {
            case Type.BOOLEAN:
                return "JAVA_BOOLEAN";
            case Type.CHAR:
                return "JAVA_CHAR";
            case Type.BYTE:
                return "JAVA_BYTE";
            case Type.SHORT:
                return "JAVA_SHORT";
            case Type.INT:
                return "JAVA_INT";
            case Type.LONG:
                return "JAVA_LONG";
            case Type.FLOAT:
                return "JAVA_FLOAT";
            case Type.DOUBLE:
                return "JAVA_DOUBLE";
            default:
                throw new IllegalArgumentException("Unsupported primitive array element type " + element);
        }
    }

    private static boolean appendStraightLineTypeInstruction(StringBuilder out, TypeInstruction instruction, StraightLineContext ctx) {
        String typeName = JavascriptNameUtil.runtimeTypeName(instruction.getTypeName());
        switch (instruction.getOpcode()) {
            case Opcodes.NEW:
                if (ctx.builderKind(instruction) == JavascriptBuilderFusion.NEW) {
                    // A fused StringBuilder: a box around its text. Nothing of the
                    // class is touched, so there is no initializer to run.
                    out.append("  ").append(ctx.push("{__sbv: \"\"}")).append(";\n");
                    return true;
                }
                // ``_O`` initializes the class itself, but only through the
                // SYNCHRONOUS driver. Emit the guard ahead of it so a
                // suspending <clinit> runs on the trampoline; ``_O``'s own
                // call then finds the class initialized and returns. (#5774)
                appendStraightLineEnsureClassInitialized(out, ctx, typeName);
                out.append("  ").append(ctx.push(newObjectExpression(typeName, instruction))).append(";\n");
                return true;
            case Opcodes.ANEWARRAY: {
                String size = ctx.pop();
                out.append("  ").append(ctx.push("_j(" + size + ", \"" + typeName + "\", 1)")).append(";\n");
                return true;
            }
            case Opcodes.CHECKCAST: {
                String value = ctx.peek(0);
                appendDirectCheckCast(out, "  ", value, typeName, "throw new Error(\"ClassCastException\")");
                return true;
            }
            case Opcodes.INSTANCEOF: {
                String value = ctx.pop();
                out.append("  ").append(ctx.push(directInstanceOfExpression(value, typeName) + " ? 1 : 0")).append(";\n");
                return true;
            }
            default:
                return false;
        }
    }

    /**
     * Primitive class literals ({@code int.class}, {@code double.class}, ...)
     * compile to {@code getstatic <Wrapper>.TYPE}. The wrapper {@code TYPE}
     * fields are declared in the JavaAPI as {@code TYPE = int.class}, which is
     * self-referential -- so on the JavaScript backend the field initialises to
     * null and {@code int.class} comes back null (and any primitive {@code Class}
     * a caller does reach has {@code isPrimitive()==false}). Map any read of a
     * wrapper {@code TYPE} field directly to the runtime's interned primitive
     * {@code Class} object, which carries {@code isPrimitive=true}. This also
     * fixes the wrapper's own clinit ({@code TYPE = int.class}) so the field
     * itself ends up holding the correct primitive class. Returns the JS
     * expression, or null when (owner, field) is not a wrapper {@code TYPE}.
     */
    private static String primitiveTypeClassExpression(String owner, String fieldName) {
        if (!"TYPE".equals(fieldName)) {
            return null;
        }
        String token;
        switch (owner) {
            case "java_lang_Integer":   token = "JAVA_INT"; break;
            case "java_lang_Long":      token = "JAVA_LONG"; break;
            case "java_lang_Double":    token = "JAVA_DOUBLE"; break;
            case "java_lang_Float":     token = "JAVA_FLOAT"; break;
            case "java_lang_Byte":      token = "JAVA_BYTE"; break;
            case "java_lang_Short":     token = "JAVA_SHORT"; break;
            case "java_lang_Character": token = "JAVA_CHAR"; break;
            case "java_lang_Boolean":   token = "JAVA_BOOLEAN"; break;
            default: return null;
        }
        return "_primClass(\"" + token + "\")";
    }

    private static boolean appendStraightLineFieldInstruction(StringBuilder out, Field field, StraightLineContext ctx,
                                                             boolean folded) {
        String rawOwner = field.getOwner();
        String fieldName = field.getFieldName();
        String instanceOwner = resolveFieldOwner(rawOwner, fieldName);
        // Static fields live in ``_S[<declaringClass>]`` and their clinit is
        // keyed on the declaring class, so the bytecode's Fieldref owner must be
        // resolved to the class/interface that actually DECLARES the static field
        // (javac may name any accessible subtype as the owner -- e.g.
        // ``DeflaterEngine.COMPR_FUNC`` for a field declared on the interface
        // ``DeflaterConstants``). The JVM resolves this; we must too, walking
        // superclasses AND superinterfaces, else GETSTATIC reads the wrong ``_S``
        // slot (undefined) and ``_I`` initializes the wrong class.
        String owner = resolveStaticFieldOwner(rawOwner, fieldName);
        String propertyName = JavascriptNameUtil.fieldProperty(instanceOwner, fieldName);
        switch (field.getOpcode()) {
            case Opcodes.GETSTATIC: {
                String primExpr = primitiveTypeClassExpression(owner, fieldName);
                if (primExpr != null) {
                    out.append("  ").append(ctx.push(primExpr)).append(";\n");
                    return true;
                }
                appendStraightLineEnsureClassInitialized(out, ctx, owner);
                out.append("  ").append(ctx.push("_S[\"" + owner + "\"][\"" + fieldName + "\"]")).append(";\n");
                return true;
            }
            case Opcodes.PUTSTATIC: {
                appendStraightLineEnsureClassInitialized(out, ctx, owner);
                String value = ctx.pop();
                out.append(ctx.flushPendingFieldReads());
                out.append("  _S[\"").append(owner).append("\"][\"").append(fieldName).append("\"] = ")
                        .append(value).append(";\n");
                return true;
            }
            case Opcodes.GETFIELD: {
                String target = ctx.pop();
                // A folded getter replaced an invoke, and an invoke on null throws a
                // Java NPE; a bare property read would throw a JS TypeError instead,
                // which no Java catch for NullPointerException sees.
                if (folded) {
                    target = "_nn(" + target + ")";
                }
                out.append("  ").append(ctx.push(target + "[\"" + propertyName + "\"]")).append(";\n");
                return true;
            }
            case Opcodes.PUTFIELD: {
                String value = ctx.pop();
                String target = ctx.pop();
                if (folded) {
                    // Same as the folded getter above: a Java NPE, not a TypeError.
                    target = "_nn(" + target + ")";
                }
                out.append(ctx.flushPendingFieldReads());
                out.append("  ").append(target).append("[\"").append(propertyName).append("\"] = ").append(value).append(";\n");
                return true;
            }
            default:
                return false;
        }
    }

    private static void appendStraightLineEnsureClassInitialized(StringBuilder out, StraightLineContext ctx, String owner) {
        if (!classNeedsInitialization(owner)) {
            return;
        }
        if (ctx.initializedClasses.add(owner)) {
            out.append(classInitGuard(owner, currentEmissionMethodSuspending, "  "));
        }
    }

    /**
     * True when the value-returning invoke at {@code index} may be DEFERRED
     * as an expression (executed at its consumption site) instead of
     * materialised into a slot. Sound iff every instruction between the call
     * and the consumption of its value is pure and reorder-safe relative to
     * the call: local loads, constants (incl. interned-string LDC -- the
     * intern-table touch is unobservable), and pure arithmetic / compare /
     * convert ops. Field/static/array reads are excluded (the deferred call
     * may write them), as are other invokes, monitors, jumps into the window
     * and stack-shuffling DUP/POP forms. The scan tracks the virtual stack
     * depth of the call's value; consumption by a store / return / putfield
     * / array-store / jump-condition / further composition ends the window.
     */
    private static boolean canDeferInvokeResult(List<Instruction> instructions, int index) {
        int depth = 0; // our value sits at relative depth 0 from the top
        for (int i = index + 1; i < instructions.size() && i < index + 10; i++) {
            Instruction in = instructions.get(i);
            if (in instanceof LabelInstruction || in instanceof LineNumber || in instanceof LocalVariable) {
                continue;
            }
            int op = in.getOpcode();
            if (in instanceof VarOp || in instanceof Ldc) {
                if (op >= Opcodes.ILOAD && op <= Opcodes.ALOAD || op == Opcodes.BIPUSH || op == Opcodes.SIPUSH
                        || in instanceof Ldc) {
                    depth++;
                    continue;
                }
                if (op >= Opcodes.ISTORE && op <= Opcodes.ASTORE) {
                    return depth == 0; // consumed by the store (or bail)
                }
                return false;
            }
            if (in instanceof BasicInstruction) {
                // pure const pushes
                if (op >= Opcodes.ACONST_NULL && op <= Opcodes.DCONST_1) {
                    depth++;
                    continue;
                }
                // pure binary arithmetic / shifts / compares: pop 2 push 1
                if (op >= Opcodes.IADD && op <= Opcodes.DREM
                        || op >= Opcodes.ISHL && op <= Opcodes.LXOR
                        || op >= Opcodes.LCMP && op <= Opcodes.DCMPG) {
                    if (depth == 0) {
                        depth = 0; // our value folds into the composite; result is the new top
                        continue;
                    }
                    if (depth == 1) {
                        depth = 0; // we are the deeper operand of the fold
                        continue;
                    }
                    depth -= 1;
                    continue;
                }
                // pure unary / conversions: pop 1 push 1
                if (op >= Opcodes.INEG && op <= Opcodes.DNEG
                        || op >= Opcodes.I2L && op <= Opcodes.I2S) {
                    continue;
                }
                if (op >= Opcodes.IRETURN && op <= Opcodes.ARETURN) {
                    return depth == 0;
                }
                return false;
            }
            if (in instanceof Jump) {
                // consumed inside the branch condition only if on top
                int jop = in.getOpcode();
                if (jop != Opcodes.GOTO && depth <= 1) {
                    return true;
                }
                return false;
            }
            return false;
        }
        return false;
    }

    private static boolean appendStraightLineInvokeInstruction(StringBuilder out, Invoke invoke,
            List<Instruction> instructions, int index, StraightLineContext ctx) {
        // Trivial getters and setters, folded to the field access they perform:
        // the C backend's fold (Invoke.asInlinableFieldAccess), which proves the
        // target monomorphic and reads its RAW body -- JS bodies are never
        // rewritten in place, so the verdict cannot depend on emission order. The
        // field op has the call's exact stack effect and dereferences the same
        // receiver; the receiver goes through _nn so a null one throws a Java
        // NullPointerException rather than a JS TypeError.
        int builderKind = ctx.builderKind(invoke);
        if (builderKind != 0) {
            return appendFusedBuilderInvoke(out, builderKind, ctx);
        }
        Field folded = jsInlinableFieldAccess(invoke);
        if (folded != null) {
            return appendStraightLineFieldInstruction(out, folded, ctx, true);
        }
        String declaredOwner = invoke.getOwner();
        String directOwner = resolveDirectInvokeOwner(invoke);
        String owner = JavascriptNameUtil.sanitizeClassName(directOwner);
        String methodOwner = (invoke.getOpcode() == Opcodes.INVOKEVIRTUAL || invoke.getOpcode() == Opcodes.INVOKEINTERFACE)
                ? declaredOwner
                : directOwner;
        String methodId = JavascriptNameUtil.methodIdentifier(methodOwner, invoke.getName(), invoke.getDesc());
        String methodBodyId = jsStaticMethodBodyIdentifier(methodOwner, invoke.getName(), invoke.getDesc());
        List<String> args = JavascriptNameUtil.argumentTypes(invoke.getDesc());
        boolean hasReturn = invoke.getDesc().charAt(invoke.getDesc().length() - 1) != 'V';
        String[] argValues = new String[args.size()];
        for (int i = args.size() - 1; i >= 0; i--) {
            argValues[i] = ctx.pop();
        }
        String target = null;
        switch (invoke.getOpcode()) {
            case Opcodes.INVOKEVIRTUAL:
            case Opcodes.INVOKEINTERFACE:
            case Opcodes.INVOKESPECIAL:
                target = ctx.pop();
                break;
            case Opcodes.INVOKESTATIC:
                break;
            default:
                return false;
        }
        // Field-read barrier: pendings consumed as args of THIS call
        // evaluate inside the call statement (correct order); any other
        // pending field read must materialise BEFORE the call, which may
        // mutate the field it reads.
        out.append(ctx.flushPendingFieldReads());
        if ((invoke.getOpcode() == Opcodes.INVOKEVIRTUAL || invoke.getOpcode() == Opcodes.INVOKEINTERFACE)
                && !isDetachedBodyCall(invoke)) {
            // Straight-line INVOKEVIRTUAL / INVOKEINTERFACE: emit one cn1_iv*
            // helper call instead of __classDef/resolveVirtual boilerplate.
            // See appendCompactVirtualDispatch for the shared emission rules.
            // Uses the class-free dispatch id so the runtime walk in
            // ``resolveVirtual`` handles inheritance without per-class alias
            // entries.
            String dispatchId = JavascriptNameUtil.dispatchMethodIdentifier(invoke.getName(), invoke.getDesc());
            boolean suspending = isInvokeSuspending(invoke);
            if (hasReturn) {
                if (canDeferInvokeResult(instructions, index)) {
                    // Monomorphic devirtualization (see appendCompactVirtualDispatch):
                    // direct ``_dv*`` / ``_dw*`` call to the single impl when known.
                    String monoImpl = monomorphicDispatch == null ? null : monomorphicDispatch.get(dispatchId);
                    // A devirtualized site follows its TARGET, not the signature.
                    boolean devSuspending = monoImpl != null
                            ? isDevirtualizedInvokeSuspending(dispatchId, suspending) : suspending;
                    if (monoImpl == null) {
                        String[] direct = siteDirectTarget(invoke, target);
                        if (direct != null) {
                            monoImpl = direct[0];
                            devSuspending = "1".equals(direct[1]);
                        }
                    }
                    // A generator target at a site classified synchronous (see
                    // JavascriptSuspensionAnalysis.isDrivenSignature) is driven.
                    boolean devDriven = monoImpl != null && devSuspending && !suspending;
                    if (devDriven) {
                        devSuspending = false;
                    }
                    // _dn: a direct call to a synchronous body needs no generator
                    // drive (see _dn0 in parparvm_runtime.js).
                    String devBase = monoImpl != null ? (devDriven ? "_dw" : devSuspending ? "_dv" : "_dn") : (suspending ? "_v" : "_w");
                    String devSecond = monoImpl != null ? monoImpl : ("\"" + dispatchId + "\"");
                    StringBuilder callExpr = new StringBuilder();
                    if ("_dn".equals(devBase) && argsArePure(argValues)) {
                        // A direct call V8 can see at the site: `impl(_nn(t), ...)`. Through
                        // _dn* the body is a parameter of a helper every direct call in the
                        // program shares, so the inner call's feedback is megamorphic, the
                        // body is not inlined, and the receiver escapes into it -- a `new`
                        // whose fields are read through getters is allocated for real. On
                        // valueEscape's shape that is 7ms against 107ms in node. The null
                        // check moves ahead of the arguments, which is only unobservable
                        // when they are pure (locals and constants), so only then.
                        callExpr.append("(").append(monoImpl).append("(_nn(").append(target).append(")");
                        for (int ai = 0; ai < argValues.length; ai++) {
                            callExpr.append(", ").append(argValues[ai]);
                        }
                        callExpr.append("))");
                        out.append("  ").append(ctx.pushComposite(callExpr.toString(), false)).append(";\n");
                        return true;
                    }
                    callExpr.append(devSuspending ? "(yield* " : "(").append(devBase)
                            .append(argValues.length <= 4 ? String.valueOf(argValues.length) : "N")
                            .append("(").append(target).append(", ").append(devSecond);
                    if (argValues.length > 4) {
                        callExpr.append(", [");
                        for (int ai = 0; ai < argValues.length; ai++) {
                            if (ai > 0) callExpr.append(", ");
                            callExpr.append(argValues[ai]);
                        }
                        callExpr.append("]");
                    } else {
                        for (int ai = 0; ai < argValues.length; ai++) {
                            callExpr.append(", ").append(argValues[ai]);
                        }
                    }
                    callExpr.append("))");
                    out.append("  ").append(ctx.pushComposite(callExpr.toString(), false)).append(";\n");
                } else {
                    out.append("  {\n");
                    appendCompactVirtualDispatch(out, "    ", dispatchId, argValues.length, true, target, false, argValues, suspending, invoke);
                    out.append("    ").append(ctx.push("__result")).append(";\n");
                    out.append("  }\n");
                }
            } else {
                appendCompactVirtualDispatch(out, "  ", dispatchId, argValues.length, false, target, false, argValues, suspending, invoke);
            }
            return true;
        }
        if (invoke.getOpcode() == Opcodes.INVOKESTATIC) {
            appendStraightLineEnsureClassInitialized(out, ctx, owner);
        }
        // For INVOKESTATIC, pick between the public wrapper and the
        // ``__impl`` body at emit time based on whether the target is
        // native. Non-native statics have a real ``__impl`` function
        // (the body we want to call directly, skipping the wrapper's
        // redundant ``jvm.eI`` — the interpreter already emitted one
        // above). Native statics only have the public wrapper (their
        // ``__impl`` name isn't declared), so calling that is the
        // only safe option. Previously emitted
        // ``typeof X==="function"?X:Y`` (~30 chars) at every site; now
        // either ``methodBodyId`` or ``methodId`` directly.
        String invokedName = invoke.getOpcode() == Opcodes.INVOKESTATIC
                ? (isInvokeTargetNative(invoke) ? methodId : methodBodyId)
                : methodId;
        // Sync targets are invoked directly; generator targets keep the
        // ``yield*`` ceremony so the cooperative scheduler can interleave
        // them with other threads.
        String yieldPrefix = isInvokeSuspending(invoke) ? "yield* " : "";
        if (isDetachedBodyCall(invoke)) {
            invokedName = methodId + "__det";
            yieldPrefix = "yield* ";
        }
        if (JavascriptIncremental.isExternal(JavascriptNameUtil.sanitizeClassName(methodOwner))) {
            // Incremental translation: whether the host function is a generator is not
            // known here; its adapter drives either kind (see JavascriptIncremental).
            invokedName = JavascriptIncremental.adapterFor(methodId);
            yieldPrefix = "yield* ";
        }
        if (hasReturn && canDeferInvokeResult(instructions, index)) {
            StringBuilder callExpr = new StringBuilder();
            callExpr.append("(").append(yieldPrefix).append(invokedName).append("(");
            boolean firstArg = true;
            if (target != null) {
                callExpr.append(target);
                firstArg = false;
            }
            for (int ai = 0; ai < argValues.length; ai++) {
                if (!firstArg) {
                    callExpr.append(", ");
                }
                firstArg = false;
                callExpr.append(argValues[ai]);
            }
            callExpr.append("))");
            out.append("  ").append(ctx.pushComposite(callExpr.toString(), false)).append(";\n");
            return true;
        }
        if (hasReturn) {
            out.append("  { let __result = ").append(yieldPrefix).append(invokedName).append("(");
        } else {
            out.append("  { ").append(yieldPrefix).append(invokedName).append("(");
        }
        appendInvocationArgumentExpressions(out, target, argValues);
        out.append(");");
        if (hasReturn) {
            out.append(" ").append(ctx.push("__result")).append(";");
        }
        out.append(" }\n");
        return true;
    }

    private static void appendInvocationArgumentExpressions(StringBuilder out, String target, String[] args) {
        boolean first = true;
        if (target != null) {
            out.append(target);
            first = false;
        }
        for (int i = 0; i < args.length; i++) {
            if (!first) {
                out.append(", ");
            }
            first = false;
            out.append(args[i]);
        }
    }

    private static final class StraightLineContext {
        private final boolean[] localsInitialized;
        private final boolean[] localsUsed;
        private final Set<String> initializedClasses;
        // Snapshot of ``initializedClasses`` taken after the
        // always-sound seeding (containing class + ancestors).
        // ``_I`` elision via ``initializedClasses`` is only sound
        // while the earlier emission DOMINATES the later site, which
        // holds inside one basic block but not across merge points --
        // an ``_I`` emitted in one conditional arm must not elide the
        // ``_I`` in a sibling arm. The structured walk calls
        // ``resetInitializedClasses()`` at every block entry where it
        // already clears pendings, restoring this seed.
        private final Set<String> initializedClassesSeed;
        private int sp;
        private int maxObservedStack;
        private int nextTempId;
        // Fused StringBuilder instructions (JavascriptBuilderFusion), or null.
        private Map<Instruction, Integer> builderFusion;

        private int builderKind(Instruction instruction) {
            if (builderFusion == null) {
                return 0;
            }
            Integer kind = builderFusion.get(instruction);
            return kind == null ? 0 : kind.intValue();
        }

        private StraightLineContext(int maxLocals, int maxStack) {
            this.localsInitialized = new boolean[Math.max(1, maxLocals)];
            this.localsUsed = new boolean[Math.max(1, maxLocals)];
            this.initializedClasses = new HashSet<String>();
            this.initializedClassesSeed = new HashSet<String>();
            this.sp = 0;
            this.maxObservedStack = 0;
            this.nextTempId = 0;
        }

        // Deferred-expression lowering: pushes of PURE, re-readable
        // expressions (numeric/null constants and bare local reads) do
        // not materialise an ``sN = expr;`` statement -- the expression
        // itself is recorded and substituted at the consuming site. This
        // is the stack-to-expression collapse the regex peepholes cannot
        // do safely (they lack liveness): ``sN = l3; l4 = sN;`` becomes
        // ``l4 = l3;`` at EMISSION time. Locals are only mutable via
        // ISTORE/IINC inside a straight-line block (JS calls cannot touch
        // caller locals), so the single invalidation hook is
        // flushPendingLocal() called before those writes.
        private String[] pendingExpr = new String[8];
        private boolean[] pendingIsField = new boolean[8];
        // True when the most recent pop() returned a deferred (pure) pending
        // rather than a slot name -- consumed by the composite-expression
        // builder in emitBinary/emitUnary.
        private boolean lastPopWasPending;
        private boolean lastPopHadField;

        private static boolean isDeferrable(String expression) {
            if (expression == null || expression.isEmpty()) {
                return false;
            }
            if ("null".equals(expression) || "true".equals(expression) || "false".equals(expression)) {
                return true;
            }
            char c0 = expression.charAt(0);
            if (c0 == 'l') {
                for (int i = 1; i < expression.length(); i++) {
                    if (!Character.isDigit(expression.charAt(i))) {
                        return false;
                    }
                }
                return expression.length() > 1;
            }
            // numeric literal (int/float, optional sign / n-suffix for longs)
            int start = (c0 == '-') ? 1 : 0;
            if (start >= expression.length()) {
                return false;
            }
            for (int i = start; i < expression.length(); i++) {
                char c = expression.charAt(i);
                if (!Character.isDigit(c) && c != '.' && c != 'n' && c != 'e' && c != 'E' && c != '-' && c != '+') {
                    return false;
                }
            }
            return true;
        }

        private String push(String expression) {
            if (sp >= pendingExpr.length) {
                String[] grown = new String[pendingExpr.length * 2 + sp];
                System.arraycopy(pendingExpr, 0, grown, 0, pendingExpr.length);
                pendingExpr = grown;
            }
            boolean fieldRead = isDeferrableFieldRead(expression);
            if (isDeferrable(expression) || fieldRead) {
                if (sp >= pendingIsField.length) {
                    boolean[] grown = new boolean[pendingExpr.length];
                    System.arraycopy(pendingIsField, 0, grown, 0, pendingIsField.length);
                    pendingIsField = grown;
                }
                pendingIsField[sp] = fieldRead;
                pendingExpr[sp++] = expression;
                if (sp > maxObservedStack) {
                    maxObservedStack = sp;
                }
                // Caller appends ";" -- an empty statement esbuild drops.
                return "";
            }
            pendingExpr[sp] = null;
            // A deferred invoke (pushComposite from the call sites that
            // canDeferInvokeResult admits) can name slots ABOVE its own as
            // arguments: ``s0 = call(s0, s1)`` is held as pending s0 and s1 is
            // free again. A materialised push into that slot would then
            // overwrite an argument before the call reads it -- as in
            // ``Long.divideUnsigned(a, b) == 14L``, where the long literal is
            // not deferrable and became ``s1 = _Llit(14, 0)`` ahead of the
            // call. Evaluate any such pending first; nothing between the call
            // and here has side effects, so this is the order the bytecode has.
            String prelude = flushPendingReading("s" + sp);
            String slot = "s" + sp++;
            if (sp > maxObservedStack) {
                maxObservedStack = sp;
            }
            return prelude + slot + " = " + expression;
        }

        /// Materialise every pending below the top whose expression reads
        /// ``slot``. Returns the statements to emit, each ending in a newline.
        private String flushPendingReading(String slot) {
            StringBuilder prelude = null;
            for (int i = 0; i < sp; i++) {
                if (pendingExpr[i] != null && containsWord(pendingExpr[i], slot)) {
                    if (prelude == null) {
                        prelude = new StringBuilder();
                    }
                    prelude.append("s").append(i).append(" = ").append(pendingExpr[i]).append(";\n  ");
                    pendingExpr[i] = null;
                    pendingIsField[i] = false;
                }
            }
            return prelude == null ? "" : prelude.toString();
        }

        private String pop() {
            sp--;
            if (sp < 0) {
                throw new IllegalStateException("Straight-line JS lowering stack underflow");
            }
            if (pendingExpr[sp] != null) {
                String expr = pendingExpr[sp];
                lastPopWasPending = true;
                lastPopHadField = pendingIsField[sp];
                pendingExpr[sp] = null;
                pendingIsField[sp] = false;
                return expr;
            }
            lastPopWasPending = false;
            lastPopHadField = false;
            return "s" + sp;
        }

        /// SSA-lite composite building: defer a PURE expression composed from
        /// two popped pendings instead of materialising a slot, so chains
        /// like ``s0=l1[f]; s1=s0+l2; l3=s1*4`` collapse to
        /// ``l3=((l1[f]+l2)*4)``. Only pending operands compose (a slot-name
        /// operand at index >= our position could be overwritten by a later
        /// push before consumption); the field flag propagates so the call /
        /// field-write barriers still flush; a length cap bounds re-evaluation
        /// cost from DUP-family re-reads and pathological nesting.
        private String pushComposite(String expr, boolean hasField) {
            if (expr.length() > 120) {
                return push(expr);
            }
            if (sp >= pendingExpr.length) {
                String[] grown = new String[pendingExpr.length * 2 + sp];
                System.arraycopy(pendingExpr, 0, grown, 0, pendingExpr.length);
                pendingExpr = grown;
            }
            if (sp >= pendingIsField.length) {
                boolean[] grown = new boolean[pendingExpr.length];
                System.arraycopy(pendingIsField, 0, grown, 0, pendingIsField.length);
                pendingIsField = grown;
            }
            pendingIsField[sp] = hasField;
            pendingExpr[sp++] = expr;
            if (sp > maxObservedStack) {
                maxObservedStack = sp;
            }
            return "";
        }

        private String peek(int depth) {
            int index = sp - 1 - depth;
            if (index < 0) {
                throw new IllegalStateException("Straight-line JS lowering stack underflow");
            }
            // Constants / local reads are pure, so a peek (DUP family)
            // can re-evaluate them at every use site.
            if (pendingExpr[index] != null) {
                return pendingExpr[index];
            }
            return "s" + index;
        }

        /// Instance/static field reads off a simple base are deferrable
        /// BETWEEN mutation barriers: every invoke, PUTFIELD and PUTSTATIC
        /// in the straight-line emitter calls flushPendingFieldReads()
        /// first, so a deferred read can never float across a write that
        /// could change its value. One hop only -- re-evaluation stays a
        /// single property access.
        private static boolean isDeferrableFieldRead(String expression) {
            if (expression == null || expression.length() < 6 || expression.charAt(expression.length() - 1) != ']') {
                return false;
            }
            int br = expression.indexOf("[\"");
            if (br < 0 || expression.indexOf(']') != expression.length() - 1
                    || expression.indexOf("[\"", br + 1) >= 0) {
                return false;
            }
            String base = expression.substring(0, br);
            if (base.charAt(0) != 'l' || base.length() < 2) {
                return false;
            }
            for (int i = 1; i < base.length(); i++) {
                if (!Character.isDigit(base.charAt(i))) {
                    return false;
                }
            }
            // body must be a quoted identifier: ["name"]
            for (int i = br + 2; i < expression.length() - 2; i++) {
                char c = expression.charAt(i);
                if (!Character.isLetterOrDigit(c) && c != '_' && c != '$') {
                    return false;
                }
            }
            return true;
        }

        /// Materialise every pending FIELD read into its slot. Called
        /// before any statement that could mutate a field (calls, field
        /// writes). Returns prelude statements to emit.
        private String flushPendingFieldReads() {
            StringBuilder prelude = new StringBuilder();
            for (int i = 0; i < sp; i++) {
                if (pendingExpr[i] != null && pendingIsField[i]) {
                    prelude.append("  s").append(i).append(" = ").append(pendingExpr[i]).append(";\n");
                    pendingExpr[i] = null;
                    pendingIsField[i] = false;
                }
            }
            return prelude.toString();
        }

        /// True when ``word`` appears in ``expr`` NOT followed/preceded by an
        /// identifier character (so l1 does not match l12 or al1).
        private static boolean containsWord(String expr, String word) {
            int from = 0;
            int wl = word.length();
            while (true) {
                int at = expr.indexOf(word, from);
                if (at < 0) {
                    return false;
                }
                boolean leftOk = at == 0 || !isIdentCharCtx(expr.charAt(at - 1));
                int end = at + wl;
                boolean rightOk = end >= expr.length() || !isIdentCharCtx(expr.charAt(end));
                if (leftOk && rightOk) {
                    return true;
                }
                from = at + 1;
            }
        }

        private static boolean isIdentCharCtx(char c) {
            return Character.isLetterOrDigit(c) || c == '_' || c == '$';
        }

        /// Materialise EVERY pending expression into its slot. Required at
        /// control-flow boundaries in the structured emitter: a value
        /// deferred on one path must exist in its slot when paths merge.
        /// Drop every pending expression WITHOUT materialising. Used when
        /// entering a jump-target block: all inbound paths flushed their
        /// pendings into slots before jumping/falling through, but a path
        /// that ended in a return/throw may have left stale pendings below
        /// sp that would otherwise shadow the real slot values at the merge.
        private void clearPendings() {
            for (int i = 0; i < pendingExpr.length; i++) {
                pendingExpr[i] = null;
                if (i < pendingIsField.length) {
                    pendingIsField[i] = false;
                }
            }
        }

        /// Capture the always-sound ``_I`` elision seed (containing
        /// class + ancestors). Called once after seeding, before any
        /// instruction is emitted.
        private void captureInitializedClassesSeed() {
            initializedClassesSeed.clear();
            initializedClassesSeed.addAll(initializedClasses);
        }

        /// Drop every ``_I`` elision entry that doesn't hold by the
        /// JVM-spec guarantee. Called at merge-point / handler /
        /// loop-header entry, where an entry added on one incoming
        /// path no longer dominates the code that follows.
        private void resetInitializedClasses() {
            initializedClasses.clear();
            initializedClasses.addAll(initializedClassesSeed);
        }

        private String flushAllPending() {
            StringBuilder prelude = new StringBuilder();
            for (int i = 0; i < sp; i++) {
                if (pendingExpr[i] != null) {
                    prelude.append("  s").append(i).append(" = ").append(pendingExpr[i]).append(";\n");
                    pendingExpr[i] = null;
                    pendingIsField[i] = false;
                }
            }
            return prelude.toString();
        }

        /// Materialise any pending reads of local ``lN`` into their real
        /// slots BEFORE a write to that local. Returns the prelude
        /// statements to emit (empty when nothing was pending).
        private String flushPendingLocal(int localIndex) {
            String name = "l" + localIndex;
            StringBuilder prelude = new StringBuilder();
            for (int i = 0; i < sp; i++) {
                if (pendingExpr[i] != null && containsWord(pendingExpr[i], name)) {
                    prelude.append("  s").append(i).append(" = ").append(pendingExpr[i]).append(";\n");
                    pendingExpr[i] = null;
                    pendingIsField[i] = false;
                }
            }
            return prelude.toString();
        }

        private int getMaxObservedStack() {
            return maxObservedStack;
        }

        private String nextTemp(String prefix) {
            return prefix + (nextTempId++);
        }
    }

    private static void appendTryCatchTable(StringBuilder out, List<Instruction> instructions, Map<Label, Integer> labelToIndex) {
        // Short property names (s/e/h/t for start/end/handler/type)
        // save ~15 chars per entry × ~700 entries ≈ 10 KiB. Runtime
        // ``findExceptionHandler`` / ``_E`` read the short names
        // directly.
        out.append("  let __cn1TryCatch = [");
        boolean first = true;
        for (int i = 0; i < instructions.size(); i++) {
            Instruction instruction = instructions.get(i);
            if (!(instruction instanceof TryCatch)) {
                continue;
            }
            TryCatch tryCatch = (TryCatch) instruction;
            if (!first) {
                out.append(", ");
            }
            first = false;
            out.append("{s:").append(resolveLabelIndex(labelToIndex, tryCatch.getStart(), "try start"));
            out.append(",e:").append(resolveLabelIndex(labelToIndex, tryCatch.getEnd(), "try end"));
            out.append(",h:").append(resolveLabelIndex(labelToIndex, tryCatch.getHandler(), "try handler"));
            if (tryCatch.getType() != null) {
                out.append(",t:\"").append(JavascriptNameUtil.runtimeTypeName(tryCatch.getType())).append("\"");
            }
            out.append("}");
        }
        out.append("];\n");
    }

    /**
     * Locate the no-arg ``<init>`` constructor on this class, if one
     * survives RTA. Used by {@link #appendClassRegistration} to attach
     * a direct function reference to the class def under ``t:`` so
     * reflective construction (``Class.newInstance()``,
     * ``jvm.createException()``) doesn't have to reconstruct the
     * mangled global name from a string concat that no longer matches
     * after the post-translation identifier mangler runs.
     */
    private static BytecodeMethod findNoArgConstructor(ByteCodeClass cls) {
        for (BytecodeMethod method : cls.getMethods()) {
            if (!"__INIT__".equals(method.getMethodName())) {
                continue;
            }
            if (method.isEliminated() || method.isAbstract() || method.isNative()) {
                continue;
            }
            // Empty parameter list = ``()V`` descriptor. ``isStatic`` is
            // always false for ``<init>`` (constructors aren't static).
            if (method.getArguments() == null || method.getArguments().isEmpty()) {
                return method;
            }
        }
        return null;
    }

    private static String jsMethodIdentifier(ByteCodeClass cls, BytecodeMethod method) {
        return JavascriptNameUtil.methodIdentifier(cls.getClsName(), method.getMethodName(), method.getSignature());
    }

    private static String jsMethodBodyIdentifier(ByteCodeClass cls, BytecodeMethod method) {
        if (isWrappedStaticMethod(method)) {
            return jsStaticMethodBodyIdentifier(cls.getClsName(), method.getMethodName(), method.getSignature());
        }
        return jsMethodIdentifier(cls, method);
    }

    private static String jsStaticMethodBodyIdentifier(String owner, String name, String desc) {
        return JavascriptNameUtil.methodIdentifier(owner, name, desc) + "__impl";
    }

/// Emits a native the JavaScript target implements by calling its pure-Java twin
/// (JavascriptNativeRegistry.TRANSLATED_DELEGATES), and answers whether it did. The
/// native is a plain function exactly when the twin is: the suspension analysis
/// records the call as an edge, so a suspending twin always makes the native
/// suspending. The reverse cannot be emitted -- a synchronous body cannot yield*
/// into a generator -- and would mean the analysis and the emitter disagree, so it
/// fails the translation rather than producing a native that returns a generator.
private static boolean appendTranslatedDelegate(StringBuilder out, ByteCodeClass cls, BytecodeMethod method) {
        String twinName = JavascriptNativeRegistry.translatedDelegateTwin(cls.getClsName(), method);
        if (twinName == null) {
            return false;
        }
        BytecodeMethod twin = null;
        for (BytecodeMethod candidate : cls.getMethods()) {
            if (!candidate.isEliminated() && !candidate.isNative()
                    && twinName.equals(candidate.getMethodName())
                    && method.getSignature().equals(candidate.getSignature())
                    && method.isStatic() == candidate.isStatic()) {
                twin = candidate;
                break;
            }
        }
        if (twin == null) {
            throw new IllegalStateException("JavaScript delegate twin " + cls.getClsName() + "." + twinName
                    + method.getSignature() + " of native " + method.getMethodName() + " is missing");
        }
        boolean suspending = method.isJavascriptSuspending();
        boolean twinSuspending = twin.isJavascriptSuspending();
        if (twinSuspending && !suspending) {
            throw new IllegalStateException("native " + cls.getClsName() + "." + method.getMethodName()
                    + " was classified synchronous but its twin " + twinName + " suspends");
        }
        String twinFn = twin.isStatic() && !shouldEmitStaticWrapper(twin)
                ? jsMethodBodyIdentifier(cls, twin) : jsMethodIdentifier(cls, twin);
        out.append(suspending ? "function* " : "function ").append(jsMethodIdentifier(cls, method)).append("(");
        appendMethodParameters(out, method);
        out.append("){\n");
        if (twin.isStatic() && !shouldEmitStaticWrapper(twin) && classNeedsInitialization(cls.getClsName())) {
            out.append(classInitGuard(cls.getClsName(), suspending, "  "));
        }
        out.append("  return ").append(twinSuspending ? "yield* " : "").append(twinFn).append("(");
        appendMethodParameters(out, method);
        out.append(");\n}\n");
        return true;
    }

private static void appendNativeStubIfNeeded(StringBuilder out, ByteCodeClass cls, BytecodeMethod method) {
        String jsMethodName = jsMethodIdentifier(cls, method);
        if (method.isJsBodyMethod()) {
            appendJsBodyMethod(out, cls, method, jsMethodName);
        } else {
            JavascriptNativeRegistry.NativeCategory category = JavascriptNativeRegistry.categoryFor(jsMethodName);
            if (category == JavascriptNativeRegistry.NativeCategory.RUNTIME_IMPLEMENTED) {
                return;
            }
            String reason = JavascriptNativeRegistry.unsupportedReason(jsMethodName);
            out.append("if (typeof ").append(jsMethodName).append(" === \"undefined\") {\n");
            out.append("  ").append(jsMethodName).append(" = function*(");
            boolean first = true;
            if (!method.isStatic()) {
                out.append("__cn1ThisObject");
                first = false;
            }
            List<ByteCodeMethodArg> arguments = method.getArguments();
            for (int i = 0; i < arguments.size(); i++) {
                if (!first) {
                    out.append(", ");
                }
                first = false;
                out.append("__cn1Arg").append(i + 1);
            }
            out.append(") { ");
            if (category == JavascriptNativeRegistry.NativeCategory.HOST_HOOK) {
                out.append("return yield jvm.invokeHostNative(\"").append(jsMethodName).append("\", [");
                boolean firstArg = true;
                if (!method.isStatic()) {
                    out.append("__cn1ThisObject");
                    firstArg = false;
                }
                for (int i = 0; i < arguments.size(); i++) {
                    if (!firstArg) {
                        out.append(", ");
                    }
                    firstArg = false;
                    out.append("__cn1Arg").append(i + 1);
                }
                out.append("]);");
            } else {
                out.append("throw new Error(\"");
                if (reason == null) {
                    out.append("Missing javascript native method ").append(jsMethodName);
                } else {
                    out.append(JavascriptNameUtil.escapeJs(reason));
                }
                out.append("\");");
            }
            out.append(" };\n");
            out.append("}\n");
        }
    }

private static void appendJsBodyMethod(StringBuilder out, ByteCodeClass cls, BytecodeMethod method, String jsMethodName) {
        String script = method.getJsBodyScript();
        String[] params = method.getJsBodyParams();
        ByteCodeMethodArg returnType = method.getReturnType();
        boolean isVoid = returnType == null || returnType.isVoid();
        
        out.append("if (typeof ").append(jsMethodName).append(" === \"undefined\") {\n");
        out.append("  ").append(jsMethodName).append(" = function*(");
        
        java.util.List<ByteCodeMethodArg> arguments = method.getArguments();
        int paramOffset = 0;
        boolean first = true;
        
        if (!method.isStatic()) {
            out.append("__cn1ThisObject");
            first = false;
            paramOffset = 1;
        }
        
        for (int i = 0; i < arguments.size(); i++) {
            if (!first) {
                out.append(", ");
            }
            first = false;
            out.append("__cn1Arg").append(i + 1);
        }
        out.append(") {\n");
        
        out.append("    ");
        
        if (params != null && params.length > 0) {
            for (int i = 0; i < params.length; i++) {
                String paramName = params[i];
                int argIndex = paramOffset + i;
                ByteCodeMethodArg argType = i < arguments.size() ? arguments.get(i) : null;
                if (argType != null && argType.isObject()
                        && argType.getArrayDimensions() == 0
                        && "java_lang_String".equals(argType.getTypeName())) {
                    // A java.lang.String argument must reach the hand-written
                    // JSBody script as a REAL JS string. jvm.unwrapJsValue only
                    // unwraps ``__jsValue`` holders, so a Java String instance
                    // passed straight through arrives as an object: the script
                    // then sees "[object Object]" and every use of it -- a
                    // property lookup (``u[part]``), an === comparison, string
                    // concatenation -- silently misbehaves. (This is what made
                    // HTML5Implementation.mainLocationPart("origin") return ""
                    // and, in turn, Display.getProperty("browser.window.location.
                    // origin") answer empty.) Null stays null rather than
                    // becoming the literal "null" that toNativeString yields.
                    out.append("let ").append(paramName).append(" = __cn1Arg").append(argIndex + 1)
                       .append(" == null ? null : jvm.toNativeString(__cn1Arg").append(argIndex + 1).append("); ");
                } else if (argType != null && argType.isObject()) {
                    out.append("let ").append(paramName).append(" = jvm.unwrapJsValue(__cn1Arg").append(argIndex + 1).append("); ");
                } else {
                    out.append("let ").append(paramName).append(" = __cn1Arg").append(argIndex + 1).append("; ");
                }
            }
            out.append("\n    ");
        }
        
        if (!isVoid) {
            out.append("let __jsBodyResult = (function() { ").append(script).append(" }).call(this);\n");
            String returnTypeName = returnType.getTypeName();
            String jsReturnType;
            if (returnTypeName != null) {
                jsReturnType = JavascriptNameUtil.sanitizeClassName(returnTypeName);
            } else {
                PrimitiveType primitiveType = returnType.getPrimitiveType();
                if (primitiveType == PrimitiveType.INT) {
                    jsReturnType = "int";
                } else if (primitiveType == PrimitiveType.LONG) {
                    jsReturnType = "long";
                } else if (primitiveType == PrimitiveType.DOUBLE) {
                    jsReturnType = "double";
                } else if (primitiveType == PrimitiveType.FLOAT) {
                    jsReturnType = "float";
                } else if (primitiveType == PrimitiveType.BOOLEAN) {
                    jsReturnType = "boolean";
                } else if (primitiveType == PrimitiveType.BYTE) {
                    jsReturnType = "byte";
                } else if (primitiveType == PrimitiveType.SHORT) {
                    jsReturnType = "short";
                } else if (primitiveType == PrimitiveType.CHAR) {
                    jsReturnType = "char";
                } else {
                    jsReturnType = "java_lang_Object";
                }
            }
            out.append("    return jvm.wrapJsResult(__jsBodyResult, \"").append(jsReturnType).append("\");\n");
        } else {
            out.append(script).append("\n");
        }
        
        out.append("  }\n");
        out.append("}\n");
    }

    /**
     * Instructions that don't emit any meaningful JS on their own — they're
     * debug/metadata bytecode nodes that translate to a plain PC increment.
     * Callers elide the per-instruction case block for these and let the
     * switch fall through to the next real instruction's body. See the
     * emission loop in appendMethodJavaScript for the rationale.
     */
    private static boolean methodHasTryCatch(List<Instruction> instructions) {
        for (int i = 0; i < instructions.size(); i++) {
            if (instructions.get(i) instanceof TryCatch) {
                return true;
            }
        }
        return false;
    }

    private static boolean isPcSkippableNoOp(Instruction instruction) {
        return instruction instanceof LabelInstruction
                || instruction instanceof LineNumber
                || instruction instanceof LocalVariable
                || instruction instanceof TryCatch;
    }

    /**
     * Collect every instruction index that might be branched to. That
     * includes explicit {@link Jump} / {@link SwitchInstruction}
     * targets, the instruction following any branch or throw (the
     * fall-through PC for conditional jumps and a re-entry point that
     * incoming gotos may target even after an unconditional branch),
     * exception-handler starts, and every label referenced by the
     * method's try/catch table. Any index NOT in this set can be
     * reached only by fall-through inside the switch, so its case
     * label is purely decorative and a preceding ``pc = i; break;``
     * may be omitted.
     */
    private static java.util.Set<Integer> computeJumpTargets(List<Instruction> instructions, Map<Label, Integer> labelToIndex) {
        java.util.Set<Integer> targets = new java.util.HashSet<Integer>();
        for (int i = 0; i < instructions.size(); i++) {
            Instruction instr = instructions.get(i);
            if (instr instanceof Jump) {
                Label target = ((Jump) instr).getLabel();
                Integer idx = target == null ? null : labelToIndex.get(target);
                if (idx != null) {
                    targets.add(idx);
                }
                // Conditional jumps fall through to ``i+1`` when the
                // predicate is false, so ``i+1`` must be a real case
                // label. For ``GOTO`` (the unconditional branch in
                // this family), control leaves the basic block via
                // the target label and reaches ``i+1`` only if some
                // OTHER instruction branches there — in which case
                // that other instruction already adds it. JSR/RET are
                // kept conservatively on the ``always add i+1`` path
                // because subroutine return semantics are trickier.
                if (instr.getOpcode() != Opcodes.GOTO && i + 1 < instructions.size()) {
                    targets.add(i + 1);
                }
            } else if (instr instanceof SwitchInstruction) {
                SwitchInstruction sw = (SwitchInstruction) instr;
                Label dflt = sw.getDefaultLabel();
                if (dflt != null) {
                    Integer idx = labelToIndex.get(dflt);
                    if (idx != null) {
                        targets.add(idx);
                    }
                }
                Label[] labels = sw.getLabels();
                if (labels != null) {
                    for (Label label : labels) {
                        Integer idx = label == null ? null : labelToIndex.get(label);
                        if (idx != null) {
                            targets.add(idx);
                        }
                    }
                }
                if (i + 1 < instructions.size()) {
                    targets.add(i + 1);
                }
            } else if (instr instanceof TryCatch) {
                TryCatch tc = (TryCatch) instr;
                Integer start = tc.getStart() == null ? null : labelToIndex.get(tc.getStart());
                Integer end = tc.getEnd() == null ? null : labelToIndex.get(tc.getEnd());
                Integer handler = tc.getHandler() == null ? null : labelToIndex.get(tc.getHandler());
                if (start != null) targets.add(start);
                if (end != null) targets.add(end);
                if (handler != null) targets.add(handler);
            } else if (instr instanceof BasicInstruction) {
                int op = instr.getOpcode();
                if (op == Opcodes.ATHROW || op == Opcodes.RETURN || op == Opcodes.IRETURN
                        || op == Opcodes.LRETURN || op == Opcodes.FRETURN || op == Opcodes.DRETURN
                        || op == Opcodes.ARETURN) {
                    if (i + 1 < instructions.size()) {
                        targets.add(i + 1);
                    }
                }
            }
            // Any non-terminal instruction whose emission keeps its
            // ``pc = i + 1; break;`` tail implicitly jumps to ``i+1``.
            // Safe-strip only elides that tail for non-throwing
            // instructions, so throwing non-terminal ops (ANEWARRAY,
            // NEW, CHECKCAST, INVOKE*, GETFIELD, PUTSTATIC, IDIV, …)
            // always leave a runtime pc-jump to ``i+1``. Without this
            // marker the case-merge pass assumes ``i+1`` is dead code
            // and drops the instruction there — producing a switch
            // whose body targets a missing case label and silently
            // falls through to ``default:return``.
            if (!(instr instanceof Jump) && !(instr instanceof SwitchInstruction)
                    && !(instr instanceof LabelInstruction) && !(instr instanceof LineNumber)
                    && !(instr instanceof LocalVariable) && !(instr instanceof TryCatch)
                    && !isTerminatingInstruction(instr) && !isNonThrowingInstruction(instr)
                    && i + 1 < instructions.size()) {
                targets.add(i + 1);
            }
        }
        return targets;
    }

    /**
     * True for instructions that write their own {@code pc = ...;
     * break;} tail (or otherwise transfer control without the
     * translator's standard ``pc = index + 1; break;`` suffix). These
     * cannot participate in case-merging because stripping a tail
     * that isn't there corrupts their control flow.
     */
    private static boolean hasExceptionHandlers(BytecodeMethod method) {
        List<Instruction> insns = method.getInstructions();
        if (insns == null) {
            return false;
        }
        for (Instruction instr : insns) {
            if (instr instanceof TryCatch) {
                return true;
            }
        }
        return false;
    }

    /**
     * True when the case block at {@code blockStart} contains at least
     * one instruction that can throw (i.e. needs an accurate {@code pc}
     * for {@link findExceptionHandler} dispatch). Pure no-op /
     * non-throwing blocks don't need the pin and we save the bytes.
     */
    private static boolean needsPcPin(List<Instruction> instructions, int blockStart) {
        for (int j = blockStart; j < instructions.size(); j++) {
            Instruction instr = instructions.get(j);
            // ATHROW ends a block, and it is also the one terminating
            // instruction whose pc is read: the handler for what it throws
            // is chosen by where it is. It used to be answered "no pin" with
            // the returns, so a rethrow reached through a bare label kept
            // that label's pc. The finally javac compiles with JSR -- every
            // class built for Java 5, which is all of the core framework --
            // ends its catch-any range at the label the subroutine returns
            // to, and the inlined return lands on a label of its own just
            // before it: one index inside the range the rethrow has left.
            // The rethrow was caught by the handler it came from, which ran
            // the finally and rethrew, for ever. Any exception through
            // MigrationEngine.migrate() hung the application that way.
            if (instr instanceof BasicInstruction && instr.getOpcode() == Opcodes.ATHROW) {
                return true;
            }
            if (instr instanceof Jump || instr instanceof SwitchInstruction
                    || isTerminatingInstruction(instr)) {
                return false;
            }
            if (!isNonThrowingInstruction(instr)) {
                return true;
            }
            // Stop scanning once we hit something that obviously
            // ends the block — non-throwing terminating ops won't
            // benefit from a pc pin anyway.
        }
        return false;
    }

    /**
     * A basic block: a maximal straight-line instruction range [start, end)
     * with successor block indices. Consumed by the structured
     * (labeled-break) emitter that replaces the switch(pc) state machine for
     * acyclic-forward CFGs.
     */
    static final class BasicBlock {
        final int start;
        int end;
        final java.util.List<Integer> succs = new java.util.ArrayList<Integer>();
        BasicBlock(int start) { this.start = start; }
    }

    /** Partition into basic blocks and wire successor edges. */
    static java.util.List<BasicBlock> buildBasicBlocks(List<Instruction> instructions, Map<Label, Integer> labelToIndex) {
        int n = instructions.size();
        boolean[] leader = new boolean[n + 1];
        if (n > 0) {
            leader[0] = true;
        }
        for (int i = 0; i < n; i++) {
            Instruction instr = instructions.get(i);
            if (instr instanceof Jump) {
                Integer t = labelToIndex.get(((Jump) instr).getLabel());
                if (t != null && t < n) {
                    leader[t] = true;
                }
                if (i + 1 < n) {
                    leader[i + 1] = true;
                }
            } else if (instr instanceof SwitchInstruction) {
                SwitchInstruction sw = (SwitchInstruction) instr;
                if (sw.getDefaultLabel() != null) {
                    Integer d = labelToIndex.get(sw.getDefaultLabel());
                    if (d != null && d < n) { leader[d] = true; }
                }
                if (sw.getLabels() != null) {
                    for (Label l : sw.getLabels()) {
                        Integer d = l == null ? null : labelToIndex.get(l);
                        if (d != null && d < n) { leader[d] = true; }
                    }
                }
                if (i + 1 < n) { leader[i + 1] = true; }
            } else if (instr instanceof TryCatch) {
                TryCatch tc = (TryCatch) instr;
                for (Label l : new Label[]{ tc.getStart(), tc.getEnd(), tc.getHandler() }) {
                    Integer d = l == null ? null : labelToIndex.get(l);
                    if (d != null && d < n) { leader[d] = true; }
                }
            } else if (isTerminatingInstruction(instr) && i + 1 < n) {
                leader[i + 1] = true;
            }
        }
        java.util.List<BasicBlock> blocks = new java.util.ArrayList<BasicBlock>();
        java.util.Map<Integer, Integer> startToBlock = new java.util.HashMap<Integer, Integer>();
        BasicBlock cur = null;
        for (int i = 0; i < n; i++) {
            if (leader[i] || cur == null) {
                if (cur != null) { cur.end = i; }
                cur = new BasicBlock(i);
                startToBlock.put(i, blocks.size());
                blocks.add(cur);
            }
        }
        if (cur != null) { cur.end = n; }
        for (BasicBlock b : blocks) {
            Instruction last = b.end > b.start ? instructions.get(b.end - 1) : null;
            boolean addFallThrough = true;
            if (last instanceof Jump) {
                Integer t = labelToIndex.get(((Jump) last).getLabel());
                if (t != null && startToBlock.containsKey(t)) {
                    b.succs.add(startToBlock.get(t));
                }
                if (last.getOpcode() == Opcodes.GOTO) {
                    addFallThrough = false;
                }
            } else if (last instanceof SwitchInstruction) {
                SwitchInstruction sw = (SwitchInstruction) last;
                if (sw.getDefaultLabel() != null) {
                    Integer d = labelToIndex.get(sw.getDefaultLabel());
                    if (d != null && startToBlock.containsKey(d)) { b.succs.add(startToBlock.get(d)); }
                }
                if (sw.getLabels() != null) {
                    for (Label l : sw.getLabels()) {
                        Integer d = l == null ? null : labelToIndex.get(l);
                        if (d != null && startToBlock.containsKey(d)) { b.succs.add(startToBlock.get(d)); }
                    }
                }
                addFallThrough = false;
            } else if (last != null && isTerminatingInstruction(last)) {
                addFallThrough = false;
            }
            if (addFallThrough && startToBlock.containsKey(b.end)) {
                b.succs.add(startToBlock.get(b.end));
            }
        }
        return blocks;
    }

    /**
     * True when the method's control-flow graph contains a back-edge
     * (a loop). Used to decide whether the cooperative-preemption
     * preamble is needed: only loop-bearing methods can spin long
     * enough to starve the worker event loop. Returns false for plain
     * straight-line bodies (no jumps) and acyclic-forward structured
     * bodies. Conservative on parse failure (returns true) so a method
     * we can't analyse keeps its preamble.
     */
    private static boolean methodHasBackEdge(List<Instruction> instructions, Map<Label, Integer> labelToIndex) {
        if (labelToIndex == null) {
            return true;
        }
        boolean anyJump = false;
        for (Instruction instr : instructions) {
            if (instr instanceof Jump || instr instanceof SwitchInstruction) {
                anyJump = true;
                break;
            }
        }
        if (!anyJump) {
            return false; // no branches -> straight line -> no loop
        }
        try {
            java.util.List<BasicBlock> blocks = buildBasicBlocks(instructions, labelToIndex);
            return !isAcyclicForward(blocks);
        } catch (RuntimeException analysisFailed) {
            return true;
        }
    }

    /** True when every edge goes to a strictly later block (no loops). */
    static boolean isAcyclicForward(java.util.List<BasicBlock> blocks) {
        for (int i = 0; i < blocks.size(); i++) {
            for (int x : blocks.get(i).succs) {
                if (x <= i) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isTerminatingInstruction(Instruction instruction) {
        if (instruction instanceof Jump || instruction instanceof SwitchInstruction) {
            return true;
        }
        if (instruction instanceof BasicInstruction) {
            int op = instruction.getOpcode();
            return op == Opcodes.ATHROW
                    || op == Opcodes.RETURN
                    || op == Opcodes.IRETURN
                    || op == Opcodes.LRETURN
                    || op == Opcodes.FRETURN
                    || op == Opcodes.DRETURN
                    || op == Opcodes.ARETURN;
        }
        return false;
    }

    /**
     * True when the instruction cannot throw any exception — i.e.
     * merging it into a preceding case block without advancing pc
     * preserves exception-dispatch semantics. If a later instruction
     * in the same case block throws, the frame's pc still points at
     * the earlier non-throwing op; but since that earlier op couldn't
     * have thrown anything itself, the handler lookup at the earlier
     * pc resolves to the same handler as the lookup at the later pc
     * (the active try/catch set is the same throughout a basic block
     * — try/catch start/end boundaries are already in jumpTargets, so
     * nextIsNewBlock=true at those points and strip is suppressed).
     *
     * <p>Conservative: only pure-compute opcodes (local var load/store,
     * stack manipulation, integer / float arithmetic without divide,
     * integer widening, boolean comparisons, INSTANCEOF, IINC) are
     * marked non-throwing. Anything that touches memory
     * (GETFIELD/PUTFIELD, array ops), invokes a method, checks a
     * cast, divides, throws, enters/exits a monitor, or triggers
     * class init is considered throwing.
     */
    private static boolean isPrimitiveDescriptor(String desc) {
        if (desc.length() == 1 && "ZCBSIFJD".indexOf(desc) >= 0) {
            return true;
        }
        return desc.startsWith("JAVA_") && !desc.contains("[]");
    }

    private static boolean isNonThrowingInstruction(Instruction instruction) {
        if (instruction instanceof Jump || instruction instanceof SwitchInstruction
                || instruction instanceof Invoke || instruction instanceof Field
                || instruction instanceof TypeInstruction || instruction instanceof MultiArray) {
            return false;
        }
        if (instruction instanceof VarOp || instruction instanceof IInc || instruction instanceof Ldc) {
            return true;
        }
        if (instruction instanceof BasicInstruction) {
            int op = instruction.getOpcode();
            switch (op) {
                case Opcodes.NOP:
                case Opcodes.ACONST_NULL:
                case Opcodes.ICONST_M1:
                case Opcodes.ICONST_0:
                case Opcodes.ICONST_1:
                case Opcodes.ICONST_2:
                case Opcodes.ICONST_3:
                case Opcodes.ICONST_4:
                case Opcodes.ICONST_5:
                case Opcodes.LCONST_0:
                case Opcodes.LCONST_1:
                case Opcodes.FCONST_0:
                case Opcodes.FCONST_1:
                case Opcodes.FCONST_2:
                case Opcodes.DCONST_0:
                case Opcodes.DCONST_1:
                case Opcodes.BIPUSH:
                case Opcodes.SIPUSH:
                case Opcodes.POP:
                case Opcodes.POP2:
                case Opcodes.DUP:
                case Opcodes.DUP_X1:
                case Opcodes.DUP_X2:
                case Opcodes.DUP2:
                case Opcodes.DUP2_X1:
                case Opcodes.DUP2_X2:
                case Opcodes.SWAP:
                case Opcodes.IADD:
                case Opcodes.LADD:
                case Opcodes.FADD:
                case Opcodes.DADD:
                case Opcodes.ISUB:
                case Opcodes.LSUB:
                case Opcodes.FSUB:
                case Opcodes.DSUB:
                case Opcodes.IMUL:
                case Opcodes.LMUL:
                case Opcodes.FMUL:
                case Opcodes.DMUL:
                case Opcodes.FDIV:
                case Opcodes.DDIV:
                case Opcodes.FREM:
                case Opcodes.DREM:
                case Opcodes.INEG:
                case Opcodes.LNEG:
                case Opcodes.FNEG:
                case Opcodes.DNEG:
                case Opcodes.ISHL:
                case Opcodes.LSHL:
                case Opcodes.ISHR:
                case Opcodes.LSHR:
                case Opcodes.IUSHR:
                case Opcodes.LUSHR:
                case Opcodes.IAND:
                case Opcodes.LAND:
                case Opcodes.IOR:
                case Opcodes.LOR:
                case Opcodes.IXOR:
                case Opcodes.LXOR:
                case Opcodes.I2L:
                case Opcodes.I2F:
                case Opcodes.I2D:
                case Opcodes.L2I:
                case Opcodes.L2F:
                case Opcodes.L2D:
                case Opcodes.F2I:
                case Opcodes.F2L:
                case Opcodes.F2D:
                case Opcodes.D2I:
                case Opcodes.D2L:
                case Opcodes.D2F:
                case Opcodes.I2B:
                case Opcodes.I2C:
                case Opcodes.I2S:
                case Opcodes.LCMP:
                case Opcodes.FCMPL:
                case Opcodes.FCMPG:
                case Opcodes.DCMPL:
                case Opcodes.DCMPG:
                    return true;
                default:
                    return false;
            }
        }
        return false;
    }

    /**
     * Strip a trailing {@code pc = <nextIndex>; break;} from an
     * instruction's emitted body. The pattern is emitted by every
     * non-branch, non-throw sub-emitter (basic ops, locals, fields,
     * invokes, multi-array, etc.) and always uses the literal
     * advance to ``nextIndex``. We match the exact sub-string with
     * surrounding whitespace so the strip is unambiguous — the
     * instruction's own code can legitimately contain the words
     * ``pc``/``break`` for unrelated reasons (diagnostics, bridge
     * emission) and we don't want to hit those.
     */
    private static String stripTrailingPcAdvance(String body, int nextIndex) {
        String pattern = "pc = " + nextIndex + "; break;";
        int idx = body.lastIndexOf(pattern);
        if (idx < 0) {
            return body;
        }
        int end = idx + pattern.length();
        // Also swallow a trailing newline so the next instruction's
        // body starts cleanly on a fresh line.
        if (end < body.length() && body.charAt(end) == '\n') {
            end++;
        }
        // And any same-line whitespace preceding the tail so we don't
        // leave a row of dangling spaces.
        int stripStart = idx;
        while (stripStart > 0 && (body.charAt(stripStart - 1) == ' ' || body.charAt(stripStart - 1) == '\t')) {
            stripStart--;
        }
        return body.substring(0, stripStart) + body.substring(end);
    }

    private static Map<Label, Integer> buildLabelMap(List<Instruction> instructions) {
        Map<Label, Integer> out = new HashMap<Label, Integer>();
        for (int i = 0; i < instructions.size(); i++) {
            Instruction instruction = instructions.get(i);
            if (instruction instanceof LabelInstruction) {
                out.put(((LabelInstruction) instruction).getLabel(), Integer.valueOf(i));
            }
        }
        return out;
    }

    private static void appendInstruction(StringBuilder out, BytecodeMethod method, List<Instruction> allInstructions,
            Map<Label, Integer> labelToIndex, Instruction instruction, int index, boolean usesClassInitCache,
            boolean usesVirtualDispatchCache) {
        if (instruction instanceof LabelInstruction || instruction instanceof LineNumber || instruction instanceof LocalVariable
                || instruction instanceof TryCatch) {
            out.append("        pc = ").append(index + 1).append("; break;\n");
            return;
        }
        if (instruction instanceof BasicInstruction) {
            appendBasicInstruction(out, method, (BasicInstruction) instruction, index);
            return;
        }
        if (instruction instanceof VarOp) {
            appendVarInstruction(out, (VarOp) instruction, index);
            return;
        }
        if (instruction instanceof IInc) {
            IInc iinc = (IInc) instruction;
            out.append("        locals[").append(iinc.getVar()).append("] = (locals[").append(iinc.getVar())
                    .append("] || 0) + ").append(iinc.getAmount()).append(";\n");
            out.append("        pc = ").append(index + 1).append("; break;\n");
            return;
        }
        if (instruction instanceof Ldc) {
            appendLdcInstruction(out, (Ldc) instruction, index);
            return;
        }
        if (instruction instanceof TypeInstruction) {
            appendTypeInstruction(out, (TypeInstruction) instruction, index);
            return;
        }
        if (instruction instanceof Field) {
            appendFieldInstruction(out, (Field) instruction, index, usesClassInitCache);
            return;
        }
        if (instruction instanceof Jump) {
            appendJumpInstruction(out, (Jump) instruction, labelToIndex, index);
            return;
        }
        if (instruction instanceof Invoke) {
            appendInvokeInstruction(out, (Invoke) instruction, index, usesClassInitCache, usesVirtualDispatchCache);
            return;
        }
        if (instruction instanceof SwitchInstruction) {
            appendSwitchInstruction(out, (SwitchInstruction) instruction, labelToIndex, index);
            return;
        }
        if (instruction instanceof MultiArray) {
            appendMultiArrayInstruction(out, (MultiArray) instruction, index);
            return;
        }
        throw new IllegalArgumentException("Unsupported instruction type in javascript output: "
                + instruction.getClass().getName() + " for " + method.getMethodIdentifier());
    }

    private static void appendMultiArrayInstruction(StringBuilder out, MultiArray instruction, int index) {
        String desc = instruction.getDesc();
        int totalDimensions = arrayDescriptorDimensions(desc);
        String componentType = arrayDescriptorComponent(desc);
        int allocatedDimensions = instruction.getDimensionsToAllocate();
        // One pop is written out per allocated dimension, last dimension first,
        // and never a loop around a single pop. rewriteStackToRegisters() turns
        // this text into register reads by counting the pops it can see: a loop
        // that ran one pop N times was one pop to it, so every dimension read the
        // same register and each operand beneath the sizes was taken one entry
        // too high -- "this.f = new X[a][b]" stored through a size.
        out.append("        {");
        for (int i = allocatedDimensions - 1; i >= 0; i--) {
            out.append(" let __dim").append(i).append(" = stack.q() | 0;");
        }
        out.append(" stack.p(jvm.newMultiArray([");
        for (int i = 0; i < totalDimensions; i++) {
            if (i > 0) {
                out.append(", ");
            }
            // A dimension the instruction leaves unallocated ("new int[3][]") is
            // -1, which is where the runtime stops descending.
            if (i < allocatedDimensions) {
                out.append("__dim").append(i);
            } else {
                out.append("-1");
            }
        }
        out.append("], \"").append(componentType).append("\", ")
                .append(totalDimensions).append(")); pc = ").append(index + 1).append("; break; }\n");
    }

    private static int arrayDescriptorDimensions(String desc) {
        int dimensions = 0;
        while (dimensions < desc.length() && desc.charAt(dimensions) == '[') {
            dimensions++;
        }
        return dimensions;
    }

    private static String arrayDescriptorComponent(String desc) {
        int dimensions = arrayDescriptorDimensions(desc);
        char kind = desc.charAt(dimensions);
        if (kind == 'L') {
            return JavascriptNameUtil.sanitizeClassName(desc.substring(dimensions + 1, desc.length() - 1));
        }
        switch (kind) {
            case 'Z':
                return "JAVA_BOOLEAN";
            case 'C':
                return "JAVA_CHAR";
            case 'F':
                return "JAVA_FLOAT";
            case 'D':
                return "JAVA_DOUBLE";
            case 'B':
                return "JAVA_BYTE";
            case 'S':
                return "JAVA_SHORT";
            case 'I':
                return "JAVA_INT";
            case 'J':
                return "JAVA_LONG";
            default:
                throw new IllegalArgumentException("Unsupported MULTIANEWARRAY descriptor " + desc);
        }
    }

    private static void appendSwitchInstruction(StringBuilder out, SwitchInstruction instruction, Map<Label, Integer> labelToIndex, int index) {
        out.append("        let __switchValue = stack.q() | 0;\n");
        out.append("        switch (__switchValue) {\n");
        int[] keys = instruction.getKeys();
        Label[] labels = instruction.getLabels();
        for (int i = 0; i < keys.length; i++) {
            out.append("          case ").append(keys[i]).append(": pc = ")
                    .append(resolveLabelIndex(labelToIndex, labels[i], "switch case")).append("; break;\n");
        }
        Label defaultLabel = instruction.getDefaultLabel();
        if (defaultLabel != null) {
            out.append("          default: pc = ").append(resolveLabelIndex(labelToIndex, defaultLabel, "switch default")).append("; break;\n");
        } else {
            out.append("          default: pc = ").append(index + 1).append("; break;\n");
        }
        out.append("        }\n");
        out.append("        break;\n");
    }

    private static int resolveLabelIndex(Map<Label, Integer> labelToIndex, Label label, String context) {
        Integer target = labelToIndex.get(label);
        if (target == null) {
            throw new IllegalStateException("Missing label target for " + context + " in JS backend");
        }
        return target.intValue();
    }

    // The category-aware form of POP2 and the DUP family for the interpreter
    // emitter, the counterpart of emitDup above. A long or double is ONE entry
    // of this emitter's stack, so the slot-based shuffles below it are right
    // only when every operand is category 1: a DUP_X2 over a long moved three
    // entries where the JVM moves two, and the store that followed was handed a
    // number where it expected its array. Parser resolves the real shape from
    // the frames; when it could not, the instruction is unstamped and the
    // category-1 shuffle is still what runs.
    private static boolean appendResolvedStackShuffle(StringBuilder out, BasicInstruction instruction, int index) {
        int nDup = instruction.getDupNDup();
        if (nDup < 0) {
            return false;
        }
        int opcode = instruction.getOpcode();
        if (opcode == Opcodes.POP2) {
            out.append("        ");
            for (int i = 0; i < nDup; i++) {
                out.append("stack.q(); ");
            }
            out.append("pc = ").append(index + 1).append("; break;\n");
            return true;
        }
        if (opcode != Opcodes.DUP_X2 && opcode != Opcodes.DUP2 && opcode != Opcodes.DUP2_X1
                && opcode != Opcodes.DUP2_X2) {
            return false;
        }
        int total = nDup + instruction.getDupNSkip();
        out.append("        {");
        // v1 is the topmost entry.
        for (int i = 1; i <= total; i++) {
            out.append(" let v").append(i).append(" = stack.q();");
        }
        for (int i = nDup; i >= 1; i--) {
            out.append(" stack.p(v").append(i).append(");");
        }
        for (int i = total; i > nDup; i--) {
            out.append(" stack.p(v").append(i).append(");");
        }
        for (int i = nDup; i >= 1; i--) {
            out.append(" stack.p(v").append(i).append(");");
        }
        out.append(" pc = ").append(index + 1).append("; break; }\n");
        return true;
    }

    private static void appendBasicInstruction(StringBuilder out, BytecodeMethod method, BasicInstruction instruction, int index) {
        if (appendResolvedStackShuffle(out, instruction, index)) {
            return;
        }
        switch (instruction.getOpcode()) {
            case Opcodes.NOP:
                out.append("        pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.ACONST_NULL:
                out.append("        stack.p(null); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.ICONST_M1:
                out.append("        stack.p(-1); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.ICONST_0:
            case Opcodes.ICONST_1:
            case Opcodes.ICONST_2:
            case Opcodes.ICONST_3:
            case Opcodes.ICONST_4:
            case Opcodes.ICONST_5:
                out.append("        stack.p(").append(instruction.getOpcode() - Opcodes.ICONST_0).append("); pc = ")
                        .append(index + 1).append("; break;\n");
                return;
            case Opcodes.LCONST_0:
                out.append("        stack.p(0); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.LCONST_1:
                out.append("        stack.p(1); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.FCONST_0:
            case Opcodes.DCONST_0:
                out.append("        stack.p(0.0); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.FCONST_1:
            case Opcodes.DCONST_1:
                out.append("        stack.p(1.0); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.FCONST_2:
                out.append("        stack.p(2.0); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.BIPUSH:
            case Opcodes.SIPUSH:
                out.append("        stack.p(").append(instruction.getValue()).append("); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.ILOAD:
            case Opcodes.LLOAD:
            case Opcodes.FLOAD:
            case Opcodes.DLOAD:
            case Opcodes.ALOAD:
                out.append("        stack.p(locals[").append(instruction.getValue()).append("]); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.ISTORE:
            case Opcodes.LSTORE:
            case Opcodes.FSTORE:
            case Opcodes.DSTORE:
            case Opcodes.ASTORE:
                out.append("        locals[").append(instruction.getValue()).append("] = stack.q(); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.POP:
                out.append("        stack.q(); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.POP2:
                out.append("        stack.q(); stack.q(); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.DUP:
                out.append("        stack.p(stack[stack.length - 1]); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.DUP_X1:
                out.append("        { let v1 = stack.q(); let v2 = stack.q(); stack.p(v1); stack.p(v2); stack.p(v1); pc = ")
                        .append(index + 1).append("; break; }\n");
                return;
            case Opcodes.DUP_X2:
                out.append("        { let v1 = stack.q(); let v2 = stack.q(); let v3 = stack.q(); stack.p(v1); stack.p(v3); stack.p(v2); stack.p(v1); pc = ")
                        .append(index + 1).append("; break; }\n");
                return;
            case Opcodes.DUP2:
                out.append("        { let v1 = stack.q(); let v2 = stack.q(); stack.p(v2); stack.p(v1); stack.p(v2); stack.p(v1); pc = ")
                        .append(index + 1).append("; break; }\n");
                return;
            case Opcodes.DUP2_X1:
                out.append("        { let v1 = stack.q(); let v2 = stack.q(); let v3 = stack.q(); stack.p(v2); stack.p(v1); stack.p(v3); stack.p(v2); stack.p(v1); pc = ")
                        .append(index + 1).append("; break; }\n");
                return;
            case Opcodes.DUP2_X2:
                out.append("        { let v1 = stack.q(); let v2 = stack.q(); let v3 = stack.q(); let v4 = stack.q(); stack.p(v2); stack.p(v1); stack.p(v4); stack.p(v3); stack.p(v2); stack.p(v1); pc = ")
                        .append(index + 1).append("; break; }\n");
                return;
            case Opcodes.SWAP:
                out.append("        { let v1 = stack.q(); let v2 = stack.q(); stack.p(v1); stack.p(v2); pc = ")
                        .append(index + 1).append("; break; }\n");
                return;
            case Opcodes.IADD:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p((a|0) + (b|0)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.ISUB:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p((a|0) - (b|0)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.IMUL:
                // Math.imul: see the structured IMUL above.
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(Math.imul(a, b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.LADD:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(_Ladd(a, b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.LSUB:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(_Lsub(a, b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.LMUL:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(_Lmul(a, b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            // Float results are rounded to the nearest float here exactly as
            // in the straight-line emitter above; see the note on FADD there.
            case Opcodes.FADD:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(Math.fround(a + b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.DADD:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(a + b); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.FSUB:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(Math.fround(a - b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.DSUB:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(a - b); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.FMUL:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(Math.fround(a * b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.DMUL:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(a * b); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.IDIV:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(_Id(a, b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.LDIV:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(_Ldiv(a, b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.FDIV:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(Math.fround(a / b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.DDIV:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(a / b); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.IREM:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(_Ir(a, b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.LREM:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(_Lrem(a, b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.FREM:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(Math.fround(a % b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.DREM:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(a % b); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.INEG:
                out.append("        stack.p(-(stack.q()|0)); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.LNEG:
                out.append("        stack.p(_Lneg(stack.q())); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.FNEG:
            case Opcodes.DNEG:
                out.append("        stack.p(-stack.q()); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.ISHL:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p((a|0) << (b & 31)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.LSHL:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(_Lshl(a, b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.ISHR:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p((a|0) >> (b & 31)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.LSHR:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(_Lshr(a, b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.IUSHR:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p((a >>> (b & 31)) | 0); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.LUSHR:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(_Lushr(a, b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.IAND:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p((a|0) & (b|0)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.LAND:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(_Land(a, b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.IOR:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p((a|0) | (b|0)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.LOR:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(_Lor(a, b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.IXOR:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p((a|0) ^ (b|0)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.LXOR:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(_Lxor(a, b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.I2L:
                out.append("        stack.p(_Li2l(stack.q())); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.F2D:
                out.append("        pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.D2F:
                out.append("        stack.p(Math.fround(stack.q())); pc = ").append(index + 1).append("; break;\n");
                return;
            // |0: see the structured I2F and I2D above.
            case Opcodes.I2F:
                out.append("        stack.p(Math.fround(stack.q()|0)); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.I2B:
                out.append("        stack.p((stack.q() << 24) >> 24); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.I2C:
                out.append("        stack.p(stack.q() & 65535); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.I2S:
                out.append("        stack.p((stack.q() << 16) >> 16); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.L2I:
                out.append("        stack.p(_Ll2i(stack.q())); pc = ").append(index + 1).append("; break;\n");
                return;
            // _d2i saturates: see the structured F2I and D2I above.
            case Opcodes.F2I:
            case Opcodes.D2I:
                out.append("        stack.p(_d2i(stack.q())); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.L2F:
                out.append("        stack.p(_Ll2f(stack.q())); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.L2D:
                out.append("        stack.p(_Ll2d(stack.q())); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.F2L:
            case Opcodes.D2L:
                out.append("        stack.p(_Ld2l(stack.q())); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.I2D:
                out.append("        stack.p(stack.q()|0); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.LCMP:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p(_Lcmp(a, b)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.FCMPL:
            case Opcodes.DCMPL:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p((isNaN(a) || isNaN(b)) ? -1 : (a < b ? -1 : (a > b ? 1 : 0))); pc = ")
                        .append(index + 1).append("; break; }\n");
                return;
            case Opcodes.FCMPG:
            case Opcodes.DCMPG:
                out.append("        { let b = stack.q(); let a = stack.q(); stack.p((isNaN(a) || isNaN(b)) ? 1 : (a < b ? -1 : (a > b ? 1 : 0))); pc = ")
                        .append(index + 1).append("; break; }\n");
                return;
            case Opcodes.IRETURN:
            case Opcodes.ARETURN:
            case Opcodes.LRETURN:
            case Opcodes.FRETURN:
            case Opcodes.DRETURN:
                out.append("        return stack.q();\n");
                return;
            case Opcodes.ATHROW:
                out.append("        throw stack.q();\n");
                return;
            case Opcodes.RETURN:
                // Void RETURN — emit ``return`` without ``null``. Java
                // callers of void methods ignore the return value.
                out.append("        return;\n");
                return;
            case Opcodes.ARRAYLENGTH:
                out.append("        { let arr = stack.q(); stack.p(arr.length); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.AALOAD:
            case Opcodes.IALOAD:
            case Opcodes.LALOAD:
            case Opcodes.FALOAD:
            case Opcodes.DALOAD:
            case Opcodes.BALOAD:
            case Opcodes.CALOAD:
            case Opcodes.SALOAD:
                out.append("        { let idx = stack.q(); let arr = stack.q(); stack.p(_A(arr, idx)); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.AASTORE:
            case Opcodes.IASTORE:
            case Opcodes.LASTORE:
            case Opcodes.FASTORE:
            case Opcodes.DASTORE:
            case Opcodes.BASTORE:
            case Opcodes.CASTORE:
            case Opcodes.SASTORE:
                out.append("        { let value = stack.q(); let idx = stack.q(); let arr = stack.q(); _T(arr, idx, value); pc = ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.MONITORENTER:
                out.append("        ").append(monitorEnterCall("stack.q()")).append("; pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.MONITOREXIT:
                out.append("        _mx(stack.q()); pc = ").append(index + 1).append("; break;\n");
                return;
            default:
                throw new IllegalArgumentException("Unsupported basic opcode " + instruction.getOpcode()
                        + " in " + method.getMethodIdentifier());
        }
    }

    private static void appendVarInstruction(StringBuilder out, VarOp instruction, int index) {
        switch (instruction.getOpcode()) {
            case Opcodes.BIPUSH:
            case Opcodes.SIPUSH:
                out.append("        stack.p(").append(instruction.getIndex()).append("); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.NEWARRAY:
                out.append("        stack.p(_j(stack.q(), \"")
                        .append(primitiveArrayType(instruction.getIndex())).append("\", 1)); pc = ")
                        .append(index + 1).append("; break;\n");
                return;
            case Opcodes.ILOAD:
            case Opcodes.LLOAD:
            case Opcodes.FLOAD:
            case Opcodes.DLOAD:
            case Opcodes.ALOAD:
                out.append("        stack.p(locals[").append(instruction.getIndex()).append("]); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.ISTORE:
            case Opcodes.LSTORE:
            case Opcodes.FSTORE:
            case Opcodes.DSTORE:
            case Opcodes.ASTORE:
                out.append("        locals[").append(instruction.getIndex()).append("] = stack.q(); pc = ").append(index + 1).append("; break;\n");
                return;
            default:
                throw new IllegalArgumentException("Unsupported var opcode " + instruction.getOpcode());
        }
    }

    private static String primitiveArrayType(int operand) {
        switch (operand) {
            case Opcodes.T_BOOLEAN:
                return "JAVA_BOOLEAN";
            case Opcodes.T_CHAR:
                return "JAVA_CHAR";
            case Opcodes.T_FLOAT:
                return "JAVA_FLOAT";
            case Opcodes.T_DOUBLE:
                return "JAVA_DOUBLE";
            case Opcodes.T_BYTE:
                return "JAVA_BYTE";
            case Opcodes.T_SHORT:
                return "JAVA_SHORT";
            case Opcodes.T_INT:
                return "JAVA_INT";
            case Opcodes.T_LONG:
                return "JAVA_LONG";
            default:
                throw new IllegalArgumentException("Unsupported NEWARRAY operand " + operand);
        }
    }

    private static void appendLdcInstruction(StringBuilder out, Ldc instruction, int index) {
        Object value = instruction.getValue();
        if (value instanceof String) {
            out.append("        stack.p(_L(\"")
                    .append(JavascriptNameUtil.escapeJs((String) value)).append("\")); pc = ").append(index + 1).append("; break;\n");
            return;
        }
        if (value instanceof Long) {
            out.append("        stack.p(").append(javascriptLongLiteral((Long) value))
                    .append("); pc = ").append(index + 1).append("; break;\n");
            return;
        }
        if (value instanceof Float) {
            out.append("        stack.p(").append(floatLiteral((Float) value)).append("); pc = ").append(index + 1).append("; break;\n");
            return;
        }
        if (value instanceof Integer || value instanceof Double) {
            out.append("        stack.p(").append(value.toString()).append("); pc = ").append(index + 1).append("; break;\n");
            return;
        }
        if (value instanceof Type) {
            Type type = (Type) value;
            if (type.getSort() == Type.OBJECT) {
                out.append("        stack.p(jvm.getClassObject(\"").append(JavascriptNameUtil.sanitizeClassName(type.getInternalName()))
                        .append("\")); pc = ").append(index + 1).append("; break;\n");
                return;
            }
            if (type.getSort() == Type.ARRAY) {
                out.append("        stack.p(").append(arrayClassObjectExpression(type))
                        .append("); pc = ").append(index + 1).append("; break;\n");
                return;
            }
        }
        throw new IllegalArgumentException("Unsupported ldc constant in javascript backend: " + value);
    }

    private static void appendTypeInstruction(StringBuilder out, TypeInstruction instruction, int index) {
        String typeName = JavascriptNameUtil.runtimeTypeName(instruction.getTypeName());
        switch (instruction.getOpcode()) {
            case Opcodes.NEW:
                // See the straight-line NEW case: ``_O`` only ever drives a
                // clinit synchronously, so the guard goes first. (#5774)
                appendInterpreterEnsureClassInitialized(out, typeName, false);
                out.append("        stack.p(").append(newObjectExpression(typeName, instruction)).append("); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.ANEWARRAY:
                out.append("        stack.p(_j(stack.q(), \"").append(typeName)
                        .append("\", 1)); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.CHECKCAST:
                // Peek TOS and run the cast check inline — no temp let
                // binding or extra braces. ``_C`` evaluates its first
                // argument exactly once (standard JS semantics), so
                // reading ``stack[stack.length - 1]`` here produces the
                // same value the next instruction will pop.
                out.append("        _C(stack[stack.length - 1], \"").append(typeName).append("\"); pc = ")
                        .append(index + 1).append("; break;\n");
                return;
            case Opcodes.INSTANCEOF:
                // Inline: pop directly into the ``_D`` (instanceOf)
                // call, push the boolean-as-int result. Same eval
                // order as the old let-binding form, ~15 chars
                // shorter per call site.
                out.append("        stack.p(").append(directInstanceOfExpression("stack.q()", typeName))
                        .append(" ? 1 : 0); pc = ").append(index + 1).append("; break;\n");
                return;
            default:
                throw new IllegalArgumentException("Unsupported type opcode " + instruction.getOpcode());
        }
    }

    private static void appendDirectCheckCast(StringBuilder out, String indent, String valueExpression, String typeName, String failureStatement) {
        // CHECKCAST used to expand to ~280 chars of inline type-check
        // boilerplate per call site (null guard, assignableTo lookup,
        // enhanceJsWrapper fallback, second assignableTo lookup, throw).
        // ~2200 call sites in Initializr, ~300 KiB total. Factored into
        // a single ``_C(value, typeName)`` helper in the runtime
        // that encodes the same sequence and throws ClassCastException
        // on failure; emitted call site collapses to ~30 chars.
        // ``failureStatement`` is always the ClassCastException throw
        // — the only caller that ever passes anything else is dead
        // code; we encode it in the helper directly.
        out.append(indent).append("_C(").append(valueExpression).append(", \"").append(typeName).append("\");\n");
    }

    private static String directInstanceOfExpression(String valueExpression, String typeName) {
        // ``jvm.iO`` (instanceOf) encodes the ~110-char inline chain
        // as a helper call, halving call-site size across ~360
        // INSTANCEOF sites. Returns 1/0 directly so emission doesn't
        // need to wrap the result in a ``? 1 : 0`` ternary.
        return "_D(" + valueExpression + ", \"" + typeName + "\")";
    }

    private static void appendFieldInstruction(StringBuilder out, Field field, int index, boolean usesStaticFieldInitCache) {
        String rawOwner = field.getOwner();
        String fieldName = field.getFieldName();
        // Resolve the bytecode's class reference to the actual declaring
        // class so the emitted ``target["cn1_<declaring>_<field>"]`` access
        // stays aligned with the prop the translator emitted on the
        // declaring class's classDef.instanceFields entry. Without this,
        // reads against a subclass receiver access a never-set property
        // and come back undefined under mangling (initFieldAliases sets
        // up the alias under the verbose ``cn1_<subclass>_...`` key,
        // which mangling rewrites inconsistently).
        String instanceOwner = resolveFieldOwner(rawOwner, fieldName);
        // Static fields live in ``_S[<declaringClass>]`` and their clinit is
        // keyed on the declaring class, so the bytecode's Fieldref owner must be
        // resolved to the class/interface that actually DECLARES the static field
        // (javac may name any accessible subtype as the owner -- e.g.
        // ``DeflaterEngine.COMPR_FUNC`` for a field declared on the interface
        // ``DeflaterConstants``). The JVM resolves this; we must too, walking
        // superclasses AND superinterfaces, else GETSTATIC reads the wrong ``_S``
        // slot (undefined) and ``_I`` initializes the wrong class.
        String owner = resolveStaticFieldOwner(rawOwner, fieldName);
        String propertyName = JavascriptNameUtil.fieldProperty(instanceOwner, fieldName);
        switch (field.getOpcode()) {
            case Opcodes.GETSTATIC: {
                String primExpr = primitiveTypeClassExpression(owner, fieldName);
                if (primExpr != null) {
                    out.append("        stack.p(").append(primExpr).append("); pc = ")
                            .append(index + 1).append("; break;\n");
                    return;
                }
                appendInterpreterEnsureClassInitialized(out, owner, usesStaticFieldInitCache);
                // ``_S["owner"]["fieldName"]`` (runtime-maintained
                // per-class staticFields map) is ~18 chars shorter per
                // call site than the equivalent
                // ``jvm.classes["owner"].staticFields["fieldName"]``
                // expansion; the map is populated at defineClass time.
                out.append("        stack.p(_S[\"").append(owner).append("\"][\"")
                        .append(fieldName).append("\"]); pc = ").append(index + 1).append("; break;\n");
                return;
            }
            case Opcodes.PUTSTATIC:
                appendInterpreterEnsureClassInitialized(out, owner, usesStaticFieldInitCache);
                out.append("        _S[\"").append(owner).append("\"][\"").append(fieldName)
                        .append("\"] = stack.q(); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.GETFIELD:
                // Inline: evaluate pop() first, then field access. Same
                // NPE semantics as the previous ``{const t=pop();
                // push(t[prop])}`` form but shorter after minification
                // (~10 chars saved per site × ~5k GETFIELDs).
                out.append("        stack.p(stack.q()[\"").append(propertyName)
                        .append("\"]); pc = ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.PUTFIELD:
                // Capture value first, then use a block-scoped temp for
                // target so the emitted form stays readable under
                // minification while still popping in stack order.
                out.append("        { let v = stack.q(); stack.q()[\"").append(propertyName)
                        .append("\"] = v; pc = ").append(index + 1).append("; break; }\n");
                return;
            default:
                throw new IllegalArgumentException("Unsupported field opcode " + field.getOpcode());
        }
    }

    private static void appendInterpreterEnsureClassInitialized(StringBuilder out, String owner, boolean usesStaticFieldInitCache) {
        // Skip ``_I("owner")`` when ``owner`` is the class we're
        // currently emitting a method for — or any of its ancestors.
        // The JVM spec guarantees a class's supertypes are initialized
        // before the class itself, which in turn is initialized before
        // any of its methods can run, so both are already live by the
        // time this method body executes. ~30% of the 7.7k ``jvm.eI``
        // sites resolve to the containing class or its ancestors.
        if (!classNeedsInitialization(owner)) {
            return;
        }
        if (isClassAlreadyInitializedForCurrentEmission(owner)) {
            return;
        }
        out.append(classInitGuard(owner, currentEmissionMethodSuspending, "        "));
    }

    private static boolean isClassAlreadyInitializedForCurrentEmission(String owner) {
        ByteCodeClass cls = currentEmissionClass;
        if (cls == null || owner == null) {
            return false;
        }
        String target = JavascriptNameUtil.sanitizeClassName(owner);
        ByteCodeClass walk = cls;
        int hops = 0;
        while (walk != null && hops++ < 64) {
            if (target.equals(walk.getClsName())) {
                return true;
            }
            walk = walk.getBaseClassObject();
        }
        return false;
    }

    private static boolean hasClassInitSensitiveAccess(List<Instruction> instructions) {
        for (Instruction instruction : instructions) {
            if (instruction instanceof Field) {
                int opcode = instruction.getOpcode();
                if (opcode == Opcodes.GETSTATIC || opcode == Opcodes.PUTSTATIC) {
                    return true;
                }
            }
            if (instruction instanceof Invoke && instruction.getOpcode() == Opcodes.INVOKESTATIC) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasVirtualDispatchAccess(List<Instruction> instructions) {
        for (Instruction instruction : instructions) {
            if (instruction instanceof Invoke) {
                int opcode = instruction.getOpcode();
                if (opcode == Opcodes.INVOKEVIRTUAL || opcode == Opcodes.INVOKEINTERFACE) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void appendJumpInstruction(StringBuilder out, Jump jump, Map<Label, Integer> labelToIndex, int index) {
        Integer target = labelToIndex.get(jump.getLabel());
        if (target == null) {
            throw new IllegalStateException("Missing label target for jump in JS backend");
        }
        switch (jump.getOpcode()) {
            case Opcodes.GOTO:
                out.append("        pc = ").append(target.intValue()).append("; break;\n");
                return;
            case Opcodes.IFEQ:
                out.append("        pc = ((stack.q()|0) == 0) ? ").append(target.intValue()).append(" : ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.IFNE:
                out.append("        pc = ((stack.q()|0) != 0) ? ").append(target.intValue()).append(" : ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.IFLT:
                out.append("        pc = ((stack.q()|0) < 0) ? ").append(target.intValue()).append(" : ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.IFLE:
                out.append("        pc = ((stack.q()|0) <= 0) ? ").append(target.intValue()).append(" : ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.IFGT:
                out.append("        pc = ((stack.q()|0) > 0) ? ").append(target.intValue()).append(" : ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.IFGE:
                out.append("        pc = ((stack.q()|0) >= 0) ? ").append(target.intValue()).append(" : ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.IFNULL:
                out.append("        pc = (stack.q() == null) ? ").append(target.intValue()).append(" : ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.IFNONNULL:
                out.append("        pc = (stack.q() != null) ? ").append(target.intValue()).append(" : ").append(index + 1).append("; break;\n");
                return;
            case Opcodes.IF_ICMPEQ:
                out.append("        { let b = stack.q(); let a = stack.q(); pc = ((a|0) == (b|0)) ? ").append(target.intValue()).append(" : ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.IF_ICMPNE:
                out.append("        { let b = stack.q(); let a = stack.q(); pc = ((a|0) != (b|0)) ? ").append(target.intValue()).append(" : ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.IF_ICMPLT:
                out.append("        { let b = stack.q(); let a = stack.q(); pc = ((a|0) < (b|0)) ? ").append(target.intValue()).append(" : ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.IF_ICMPLE:
                out.append("        { let b = stack.q(); let a = stack.q(); pc = ((a|0) <= (b|0)) ? ").append(target.intValue()).append(" : ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.IF_ICMPGT:
                out.append("        { let b = stack.q(); let a = stack.q(); pc = ((a|0) > (b|0)) ? ").append(target.intValue()).append(" : ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.IF_ICMPGE:
                out.append("        { let b = stack.q(); let a = stack.q(); pc = ((a|0) >= (b|0)) ? ").append(target.intValue()).append(" : ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.IF_ACMPEQ:
                out.append("        { let b = stack.q(); let a = stack.q(); pc = (a === b) ? ").append(target.intValue()).append(" : ").append(index + 1).append("; break; }\n");
                return;
            case Opcodes.IF_ACMPNE:
                out.append("        { let b = stack.q(); let a = stack.q(); pc = (a !== b) ? ").append(target.intValue()).append(" : ").append(index + 1).append("; break; }\n");
                return;
            default:
                throw new IllegalArgumentException("Unsupported jump opcode " + jump.getOpcode());
        }
    }

    private static void appendInvokeInstruction(StringBuilder out, Invoke invoke, int index, boolean usesClassInitCache,
            boolean usesVirtualDispatchCache) {
        String declaredOwner = invoke.getOwner();
        String directOwner = resolveDirectInvokeOwner(invoke);
        String owner = JavascriptNameUtil.sanitizeClassName(directOwner);
        String methodOwner = (invoke.getOpcode() == Opcodes.INVOKEVIRTUAL || invoke.getOpcode() == Opcodes.INVOKEINTERFACE)
                ? declaredOwner
                : directOwner;
        String methodId = JavascriptNameUtil.methodIdentifier(methodOwner, invoke.getName(), invoke.getDesc());
        // Virtual / interface dispatch uses a class-free ``dispatch`` id
        // so every class that implements a given Java method stores it
        // under the same key. The runtime's hierarchy walk in
        // ``resolveVirtual`` handles inheritance without the translator
        // emitting explicit alias entries — which used to account for
        // ~25% of Initializr's translated JS.
        String dispatchId = JavascriptNameUtil.dispatchMethodIdentifier(invoke.getName(), invoke.getDesc());
        String methodBodyId = jsStaticMethodBodyIdentifier(methodOwner, invoke.getName(), invoke.getDesc());
        List<String> args = JavascriptNameUtil.argumentTypes(invoke.getDesc());
        boolean hasReturn = invoke.getDesc().charAt(invoke.getDesc().length() - 1) != 'V';
        int argCount = args.size();
        switch (invoke.getOpcode()) {
            case Opcodes.INVOKESTATIC:
            case Opcodes.INVOKESPECIAL:
                break;
            case Opcodes.INVOKEVIRTUAL:
            case Opcodes.INVOKEINTERFACE:
                break;
            default:
                throw new IllegalArgumentException("Unsupported invoke opcode " + invoke.getOpcode());
        }

        if ((invoke.getOpcode() == Opcodes.INVOKEVIRTUAL || invoke.getOpcode() == Opcodes.INVOKEINTERFACE)
                && !isDetachedBodyCall(invoke)) {
            // CHA verdict for this call site: a sync signature uses the
            // non-generator ``cn1_ivs*`` family with no ``yield*`` (so a
            // method whose every virtual call is sync can itself be a plain
            // ``function``); a suspending signature keeps ``yield* cn1_iv*``.
            boolean susp = isInvokeSuspending(invoke);
            // Monomorphic devirtualization (interpreter inline arity 0-4
            // path). Mirrors appendCompactVirtualDispatch: a single-impl
            // dispatch id calls the impl directly via ``_dv*`` / ``_dw*``
            // (impl fn bareword as 2nd arg) instead of the string lookup.
            // CRITICAL: this path MUST devirtualize whenever the id was
            // pruned from the virtual-dispatch table (m: entry dropped by
            // referencedDispatchIds), or the string-based _v*/_w* call
            // would resolve to a now-missing m: entry ("Missing virtual
            // method ...").
            String monoImpl = monomorphicDispatch == null ? null : monomorphicDispatch.get(dispatchId);
            // A devirtualized site follows its TARGET, exactly as the
            // straight-line and compact paths do. This one was left reading
            // the call site's signature-wide verdict, so a complex method --
            // one emitted through the interpreter rather than structured --
            // could still ``yield*`` a plain function or drive a generator
            // synchronously at precisely the sites this map exists for.
            boolean siteSusp = susp;
            if (monoImpl != null) {
                susp = isDevirtualizedInvokeSuspending(dispatchId, susp);
            } else {
                String[] direct = siteDirectTarget(invoke, null);
                if (direct != null) {
                    monoImpl = direct[0];
                    susp = "1".equals(direct[1]);
                }
            }
            boolean driven = monoImpl != null && susp && !siteSusp;
            if (driven) {
                susp = false;
            }
            String iv = monoImpl != null ? (driven ? "_dw" : susp ? "_dv" : "_dn") : (susp ? "_v" : "_w");
            String ivSecond = monoImpl != null ? monoImpl : ("\"" + dispatchId + "\"");
            String yk = susp ? "yield* " : "";
            // Fast path for 0-arg virtual dispatch: inline the
            // target pop into the iv0 call. Pops TOS inside the
            // invoke's arg list, so the full block collapses to a
            // single statement — saves ~25 chars × thousands of
            // call sites.
            if (argCount == 0) {
                if (hasReturn) {
                    out.append("        stack.p(").append(yk).append(iv).append("0(stack.q(), ").append(ivSecond).append("));\n");
                } else {
                    out.append("        ").append(yk).append(iv).append("0(stack.q(), ").append(ivSecond).append(");\n");
                }
                out.append("        pc = ").append(index + 1).append("; break;\n");
                return;
            }
            if (argCount == 1) {
                out.append("        { let __arg0 = stack.q(); ");
                if (hasReturn) {
                    out.append("stack.p(").append(yk).append(iv).append("1(stack.q(), ").append(ivSecond).append(", __arg0));");
                } else {
                    out.append(yk).append(iv).append("1(stack.q(), ").append(ivSecond).append(", __arg0);");
                }
                out.append(" pc = ").append(index + 1).append("; break; }\n");
                return;
            }
            if (argCount == 2) {
                out.append("        { let __arg1 = stack.q(); let __arg0 = stack.q(); ");
                if (hasReturn) {
                    out.append("stack.p(").append(yk).append(iv).append("2(stack.q(), ").append(ivSecond).append(", __arg0, __arg1));");
                } else {
                    out.append(yk).append(iv).append("2(stack.q(), ").append(ivSecond).append(", __arg0, __arg1);");
                }
                out.append(" pc = ").append(index + 1).append("; break; }\n");
                return;
            }
            if (argCount == 3) {
                out.append("        { let __arg2 = stack.q(); let __arg1 = stack.q(); let __arg0 = stack.q(); ");
                if (hasReturn) {
                    out.append("stack.p(").append(yk).append(iv).append("3(stack.q(), ").append(ivSecond).append(", __arg0, __arg1, __arg2));");
                } else {
                    out.append(yk).append(iv).append("3(stack.q(), ").append(ivSecond).append(", __arg0, __arg1, __arg2);");
                }
                out.append(" pc = ").append(index + 1).append("; break; }\n");
                return;
            }
            if (argCount == 4) {
                out.append("        { let __arg3 = stack.q(); let __arg2 = stack.q(); let __arg1 = stack.q(); let __arg0 = stack.q(); ");
                if (hasReturn) {
                    out.append("stack.p(").append(yk).append(iv).append("4(stack.q(), ").append(ivSecond).append(", __arg0, __arg1, __arg2, __arg3));");
                } else {
                    out.append(yk).append(iv).append("4(stack.q(), ").append(ivSecond).append(", __arg0, __arg1, __arg2, __arg3);");
                }
                out.append(" pc = ").append(index + 1).append("; break; }\n");
                return;
            }
            // Virtual-dispatch call site for arity ≥ 2. We used to
            // emit ~15 lines of inline __classDef lookup +
            // resolveVirtual fallback + per-method cache around
            // every INVOKEVIRTUAL / INVOKEINTERFACE; the
            // ``cn1_iv2..cn1_iv4 / cn1_ivN`` helpers collapse that
            // into one call with the same fast-path / fallback
            // semantics.
            out.append("        {\n");
            appendInvocationArgumentBindings(out, argCount, "          ", "stack.q()");
            out.append("          let __target = stack.q();\n");
            appendCompactVirtualDispatch(out, "          ", dispatchId, argCount, hasReturn, "__target", true, isInvokeSuspending(invoke));
            out.append("          pc = ").append(index + 1).append("; break;\n");
            out.append("        }\n");
            return;
        }

        // For INVOKESTATIC, pick between the public wrapper and the
        // ``__impl`` body at emit time based on whether the target is
        // native. Non-native statics have a real ``__impl`` function
        // (the body we want to call directly, skipping the wrapper's
        // redundant ``jvm.eI`` — the interpreter already emitted one
        // above). Native statics only have the public wrapper (their
        // ``__impl`` name isn't declared), so calling that is the
        // only safe option. Previously emitted
        // ``typeof X==="function"?X:Y`` (~30 chars) at every site; now
        // either ``methodBodyId`` or ``methodId`` directly.
        String invokedName = invoke.getOpcode() == Opcodes.INVOKESTATIC
                ? (isInvokeTargetNative(invoke) ? methodId : methodBodyId)
                : methodId;
        String interpYieldPrefix = isInvokeSuspending(invoke) ? "yield* " : "";
        if (isDetachedBodyCall(invoke)) {
            invokedName = methodId + "__det";
            interpYieldPrefix = "yield* ";
        }
        if (JavascriptIncremental.isExternal(JavascriptNameUtil.sanitizeClassName(methodOwner))) {
            invokedName = JavascriptIncremental.adapterFor(methodId);
            interpYieldPrefix = "yield* ";
        }
        // Fast path for 0-arg + static invoke: eI(), call, push. No
        // arg bindings needed, no ``let __target`` (INVOKESTATIC
        // doesn't consume a receiver from the stack).
        if (argCount == 0 && invoke.getOpcode() == Opcodes.INVOKESPECIAL) {
            // INVOKESPECIAL 0-arg (mostly constructor calls where the
            // class has already been new'd): pop target, call as
            // non-virtual.
            if (hasReturn) {
                out.append("        stack.p(").append(interpYieldPrefix).append(invokedName).append("(stack.q()));\n");
            } else {
                out.append("        ").append(interpYieldPrefix).append(invokedName).append("(stack.q());\n");
            }
            out.append("        pc = ").append(index + 1).append("; break;\n");
            return;
        }
        if (argCount == 0 && invoke.getOpcode() == Opcodes.INVOKESTATIC) {
            appendInterpreterEnsureClassInitialized(out, owner, usesClassInitCache);
            if (hasReturn) {
                out.append("        stack.p(").append(interpYieldPrefix).append(invokedName).append("());\n");
            } else {
                out.append("        ").append(interpYieldPrefix).append(invokedName).append("();\n");
            }
            out.append("        pc = ").append(index + 1).append("; break;\n");
            return;
        }
        // Fast path for 1-arg INVOKESPECIAL: pop arg (preserve eval
        // order via let), inline target pop.
        if (argCount == 1 && invoke.getOpcode() == Opcodes.INVOKESPECIAL) {
            out.append("        { let __arg0 = stack.q(); ");
            if (hasReturn) {
                out.append("stack.p(").append(interpYieldPrefix).append(invokedName).append("(stack.q(), __arg0));");
            } else {
                out.append(interpYieldPrefix).append(invokedName).append("(stack.q(), __arg0);");
            }
            out.append(" pc = ").append(index + 1).append("; break; }\n");
            return;
        }
        // Fast path for 1-arg INVOKESTATIC: eI(), pop arg, call.
        if (argCount == 1 && invoke.getOpcode() == Opcodes.INVOKESTATIC) {
            appendInterpreterEnsureClassInitialized(out, owner, usesClassInitCache);
            if (hasReturn) {
                out.append("        stack.p(").append(interpYieldPrefix).append(invokedName).append("(stack.q()));\n");
            } else {
                out.append("        ").append(interpYieldPrefix).append(invokedName).append("(stack.q());\n");
            }
            out.append("        pc = ").append(index + 1).append("; break;\n");
            return;
        }
        // Fast path for 2-arg INVOKESPECIAL.
        if (argCount == 2 && invoke.getOpcode() == Opcodes.INVOKESPECIAL) {
            out.append("        { let __arg1 = stack.q(); let __arg0 = stack.q(); ");
            if (hasReturn) {
                out.append("stack.p(").append(interpYieldPrefix).append(invokedName).append("(stack.q(), __arg0, __arg1));");
            } else {
                out.append(interpYieldPrefix).append(invokedName).append("(stack.q(), __arg0, __arg1);");
            }
            out.append(" pc = ").append(index + 1).append("; break; }\n");
            return;
        }
        // Fast path for 2-arg INVOKESTATIC.
        if (argCount == 2 && invoke.getOpcode() == Opcodes.INVOKESTATIC) {
            appendInterpreterEnsureClassInitialized(out, owner, usesClassInitCache);
            out.append("        { let __arg1 = stack.q(); ");
            if (hasReturn) {
                out.append("stack.p(").append(interpYieldPrefix).append(invokedName).append("(stack.q(), __arg1));");
            } else {
                out.append(interpYieldPrefix).append(invokedName).append("(stack.q(), __arg1);");
            }
            out.append(" pc = ").append(index + 1).append("; break; }\n");
            return;
        }
        out.append("        {\n");
        appendInvocationArgumentBindings(out, argCount, "          ", "stack.q()");
        if (invoke.getOpcode() != Opcodes.INVOKESTATIC) {
            out.append("          let __target = stack.q();\n");
        } else {
            appendInterpreterEnsureClassInitialized(out, owner, usesClassInitCache);
        }
        if (hasReturn) {
            out.append("          let __result = ").append(interpYieldPrefix).append(invokedName).append("(");
        } else {
            out.append("          ").append(interpYieldPrefix).append(invokedName).append("(");
        }
        appendInvocationArguments(out, invoke.getOpcode() != Opcodes.INVOKESTATIC, argCount);
        out.append(");\n");
        if (hasReturn) {
            out.append("          stack.p(__result);\n");
        }
        out.append("          pc = ").append(index + 1).append("; break;\n");
        out.append("        }\n");
    }

    private static void appendInvocationArguments(StringBuilder out, boolean includeTarget, int argCount) {
        boolean first = true;
        if (includeTarget) {
            out.append("__target");
            first = false;
        }
        for (int i = 0; i < argCount; i++) {
            if (!first) {
                out.append(", ");
            }
            first = false;
            out.append("__arg").append(i);
        }
    }

    private static void appendInvocationArgumentBindings(StringBuilder out, int argCount, String indent, String sourceExpression) {
        for (int i = argCount - 1; i >= 0; i--) {
            out.append(indent).append("let __arg").append(i).append(" = ").append(sourceExpression).append(";\n");
        }
    }

    /**
     * Emit a virtual-dispatch invocation using the cn1_iv* helpers in
     * parparvm_runtime.js. Replaces ~15 lines of inline boilerplate with one
     * helper call and saves ~500 bytes per call site (on Initializr: ~14 MiB
     * of translated_app.js was this one pattern). The helpers preserve the
     * original semantics: target.__classDef.methods fast-path, then
     * jvm.resolveVirtual fallback which owns a class-wide cache.
     *
     * @param out             Output builder.
     * @param indent          Leading whitespace for the emitted statement.
     * @param methodId        Resolved method identifier string.
     * @param argCount        Number of non-receiver arguments on the stack.
     * @param hasReturn       Whether the method returns a value (must be pushed).
     * @param targetExpr      Expression evaluating to the receiver.
     * @param argsFromStack   If true, call-site already bound stack values to
     *                        __arg0..__arg{N-1}. If false, argValues provides
     *                        the arg expressions directly (straight-line path).
     */
    private static void appendCompactVirtualDispatch(StringBuilder out, String indent, String methodId,
            int argCount, boolean hasReturn, String targetExpr, boolean argsFromStack, boolean suspending) {
        appendCompactVirtualDispatch(out, indent, methodId, argCount, hasReturn, targetExpr, argsFromStack, null, suspending);
    }

    /**
     * @param suspending  CHA verdict for the dispatched signature. When true the
     *                    call goes through the generator family
     *                    ({@code yield* cn1_iv*}) so a blocking override can
     *                    suspend the cooperative scheduler. When false the
     *                    analysis proved every impl is synchronous, so we emit
     *                    the synchronous family ({@code cn1_ivs*}, no
     *                    {@code yield*}) -- this is what allows a caller that
     *                    makes only non-suspending virtual calls to itself be a
     *                    plain {@code function}.
     */
    private static void appendCompactVirtualDispatch(StringBuilder out, String indent, String methodId,
            int argCount, boolean hasReturn, String targetExpr, boolean argsFromStack, String[] argExpressions,
            boolean suspending) {
        appendCompactVirtualDispatch(out, indent, methodId, argCount, hasReturn, targetExpr, argsFromStack,
                argExpressions, suspending, null);
    }

    private static void appendCompactVirtualDispatch(StringBuilder out, String indent, String methodId,
            int argCount, boolean hasReturn, String targetExpr, boolean argsFromStack, String[] argExpressions,
            boolean suspending, Invoke invoke) {
        // Monomorphic devirtualization: a dispatch id with exactly one
        // concrete impl resolves to that body for any receiver, so call
        // it directly through the ``_dv*`` / ``_dw*`` family (impl
        // function passed by reference instead of the dispatch-id
        // string looked up at runtime). Preserves the null-receiver NPE
        // and drive-once semantics; the second argument becomes the
        // (bareword) impl function id, not a quoted dispatch id.
        java.util.Map<String, String> mono = monomorphicDispatch;
        String monoImpl = mono == null ? null : mono.get(methodId);
        // Devirtualized: follow the TARGET's suspending-ness, not the
        // signature's -- see isDevirtualizedInvokeSuspending.
        boolean siteSuspending = suspending;
        if (monoImpl != null) {
            suspending = isDevirtualizedInvokeSuspending(methodId, suspending);
        } else {
            String[] direct = siteDirectTarget(invoke, targetExpr);
            if (direct != null) {
                monoImpl = direct[0];
                suspending = "1".equals(direct[1]);
            }
        }
        boolean driven = monoImpl != null && suspending && !siteSuspending;
        if (driven) {
            suspending = false;
        }
        String base = monoImpl != null ? (driven ? "_dw" : suspending ? "_dv" : "_dn") : (suspending ? "_v" : "_w");
        // The second helper argument: bareword impl fn for devirt, else
        // the quoted dispatch-id string.
        String secondArg = monoImpl != null ? monoImpl : ("\"" + methodId + "\"");
        String yieldKw = suspending ? "yield* " : "";
        String helper;
        boolean variadic = false;
        switch (argCount) {
            case 0: helper = base + "0"; break;
            case 1: helper = base + "1"; break;
            case 2: helper = base + "2"; break;
            case 3: helper = base + "3"; break;
            case 4: helper = base + "4"; break;
            default:
                helper = base + "N";
                variadic = true;
                break;
        }
        if ("_dn".equals(base) && !argsFromStack && argsArePure(argExpressions == null ? new String[0] : argExpressions)) {
            // The site-visible direct call, as in the straight-line invoke: see the
            // comment there.
            out.append(indent);
            if (hasReturn) {
                out.append("let __result = ");
            }
            out.append(monoImpl).append("(_nn(").append(targetExpr).append(")");
            for (int i = 0; i < argCount; i++) {
                out.append(", ").append(argExpressions[i]);
            }
            out.append(");\n");
            return;
        }
        out.append(indent);
        if (hasReturn && argsFromStack) {
            out.append("stack.p(").append(yieldKw).append(helper).append("(").append(targetExpr).append(", ").append(secondArg);
        } else if (hasReturn) {
            out.append("let __result = ").append(yieldKw).append(helper).append("(").append(targetExpr).append(", ").append(secondArg);
        } else {
            out.append(yieldKw).append(helper).append("(").append(targetExpr).append(", ").append(secondArg);
        }
        if (variadic) {
            out.append(", [");
            for (int i = 0; i < argCount; i++) {
                if (i > 0) out.append(", ");
                out.append(argsFromStack ? ("__arg" + i) : argExpressions[i]);
            }
            out.append("]");
        } else {
            for (int i = 0; i < argCount; i++) {
                out.append(", ").append(argsFromStack ? ("__arg" + i) : argExpressions[i]);
            }
        }
        out.append(")");
        if (hasReturn && argsFromStack) {
            out.append(");\n");
        } else {
            out.append(";\n");
        }
    }

    private static String staticInvocationTargetExpression(String methodId, String methodBodyId) {
        return "typeof " + methodBodyId + "==\"function\"?" + methodBodyId + ":" + methodId;
    }

    /**
     * True when the method targeted by an INVOKESTATIC is declared
     * native — i.e. only the public wrapper exists at runtime and
     * ``methodBodyId`` refers to an undefined identifier. Used to
     * skip the ``typeof X==='function'?X:Y`` runtime check at call
     * sites when the translator can tell statically whether the body
     * exists.
     */
    private static boolean isInvokeTargetNative(Invoke invoke) {
        String owner = invoke.getOwner();
        if (owner == null) {
            return false;
        }
        String sanitized = JavascriptNameUtil.sanitizeClassName(owner);
        ByteCodeClass cls = Parser.getClassObject(sanitized);
        BytecodeMethod resolved = resolveStaticMethodOnHierarchy(cls, invoke.getName(), invoke.getDesc());
        return resolved != null && resolved.isNative();
    }

    private static BytecodeMethod resolveStaticMethodOnHierarchy(ByteCodeClass cls, String name, String desc) {
        if (cls == null) {
            return null;
        }
        List<BytecodeMethod> methods = cls.getMethods();
        if (methods != null) {
            for (BytecodeMethod method : methods) {
                if (method.isStatic()
                        && method.getMethodName().equals(name)
                        && desc.equals(method.getSignature())) {
                    return method;
                }
            }
        }
        return resolveStaticMethodOnHierarchy(cls.getBaseClassObject(), name, desc);
    }

    private static String resolveDirectInvokeOwner(Invoke invoke) {
        String owner = invoke.getOwner();
        if (owner == null) {
            return null;
        }
        if (invoke.getOpcode() == Opcodes.INVOKESTATIC) {
            ByteCodeClass ownerClass = Parser.getClassObject(owner.replace('/', '_').replace('$', '_').replace('-', '_'));
            String resolvedOwner = findActualStaticOwner(ownerClass, invoke.getName(), invoke.getDesc());
            return resolvedOwner != null ? resolvedOwner : owner;
        }
        if (invoke.getOpcode() == Opcodes.INVOKESPECIAL
                && !"<init>".equals(invoke.getName())
                && !"<clinit>".equals(invoke.getName())) {
            String resolvedOwner = Util.resolveInvokeSpecialOwner(owner, invoke.getName(), invoke.getDesc());
            return resolvedOwner != null ? resolvedOwner : owner;
        }
        return owner;
    }

    private static String findActualStaticOwner(ByteCodeClass ownerClass, String name, String desc) {
        if (ownerClass == null) {
            return null;
        }
        List<BytecodeMethod> methods = ownerClass.getMethods();
        if (methods != null) {
            for (BytecodeMethod method : methods) {
                if (method.isStatic()
                        && method.getMethodName().equals(name)
                        && desc.equals(method.getSignature())) {
                    return ownerClass.getOriginalClassName();
                }
            }
        }
        return findActualStaticOwner(ownerClass.getBaseClassObject(), name, desc);
    }

    /**
     * Rename per-method local identifiers (function params, ``lN``
     * locals, ``sN`` registers, ``pc``) to single-letter aliases.
     * Operates on the WHOLE function body — header + body. Skips
     * string literals.
     *
     * Design constraints:
     * 1. Only renames LOCAL identifiers (params + things declared in
     *    inner ``let`` / ``var`` statements). Top-level / cross-file
     *    names (``$XX``, ``_T``, ``_O``, runtime helpers) stay intact.
     * 2. Avoids 1-char names already used by inner block-let
     *    temporaries (``b``, ``a``, ``v``, ``arr``, etc.).
     * 3. Sorted by usage frequency — most-referenced local gets the
     *    shortest available alias.
     * 4. JS reserved words (``in``, ``do``, ``if``, etc.) excluded.
     *
     * If a method has more distinct identifiers than free 1-char
     * aliases, only the most-used ones get renamed; the rest stay
     * 2-char.
     */
    private static String renameLocalsToShortAliases(String body) {
        if (!body.startsWith("function")) {
            return body;
        }
        // Step 1: collect every ``lN``, ``sN``, ``pc``, plus function
        // params, plus identifiers we should AVOID using as targets
        // (inner let-block temporaries, JS keywords, runtime helper
        // names appearing in the body).
        Map<String, Integer> usage = new HashMap<String, Integer>();
        Set<String> reserved = new HashSet<String>();
        Set<String> renameTargets = new HashSet<String>();

        // Walk the body once to populate. Use char-level scanning with
        // string-literal awareness.
        int i = 0;
        int len = body.length();
        while (i < len) {
            char ch = body.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0) {
                    return body;
                }
                i = end + 1;
                continue;
            }
            if (Character.isLetter(ch) || ch == '_' || ch == '$') {
                int idStart = i;
                int j = i + 1;
                while (j < len && isIdentPart(body.charAt(j))) {
                    j++;
                }
                String ident = body.substring(idStart, j);
                // Classify:
                //  * lN, sN, pc → rename target. Track usage.
                //  * Other 1-char identifier (inner let-block temp) →
                //    add to ``reserved`` so we don't pick it as alias.
                //  * Multi-char (e.g., yield, function, return,
                //    __cn1Error, $xx) → ignored.
                if (isMethodLocalToRename(ident)) {
                    renameTargets.add(ident);
                    Integer prev = usage.get(ident);
                    usage.put(ident, prev == null ? 1 : prev + 1);
                } else if (ident.length() == 1
                        && (Character.isLetter(ident.charAt(0))
                                || ident.charAt(0) == '_'
                                || ident.charAt(0) == '$')) {
                    reserved.add(ident);
                }
                i = j;
                continue;
            }
            i++;
        }
        if (renameTargets.isEmpty()) {
            return body;
        }
        // Step 2: build alias pool. Single-letter ASCII alpha minus
        // reserved minus JS keywords minus single-letter identifiers
        // that look like our rename targets (none of l/s/p — wait,
        // our rename targets are multi-char, so the single chars
        // ``l``, ``s``, ``p`` are FREE unless used elsewhere).
        List<String> pool = new ArrayList<String>();
        String alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
        Set<String> jsKeywords = new HashSet<String>();
        for (String kw : new String[] {"in", "do", "if", "of"}) {
            jsKeywords.add(kw);
        }
        for (int k = 0; k < alphabet.length(); k++) {
            String c = String.valueOf(alphabet.charAt(k));
            if (reserved.contains(c) || jsKeywords.contains(c)) {
                continue;
            }
            pool.add(c);
        }
        if (pool.isEmpty()) {
            return body;
        }
        // Step 3: assign aliases. Sort targets by usage count (descending).
        List<String> targetsSorted = new ArrayList<String>(renameTargets);
        targetsSorted.sort(new java.util.Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                int ua = usage.get(a);
                int ub = usage.get(b);
                if (ua != ub) {
                    return Integer.compare(ub, ua);
                }
                return a.compareTo(b);
            }
        });
        Map<String, String> renameMap = new HashMap<String, String>();
        int poolIdx = 0;
        for (String target : targetsSorted) {
            if (poolIdx >= pool.size()) {
                break;
            }
            String alias = pool.get(poolIdx++);
            // Only rename if the alias is shorter than the target.
            // (lN where N has 2+ digits is already ≥3 chars; ``a`` is
            // worth it. Single-char target like ``c`` doesn't win.)
            if (alias.length() < target.length()) {
                renameMap.put(target, alias);
            }
        }
        if (renameMap.isEmpty()) {
            return body;
        }
        // Step 4: apply rename. Walk body, replace whole-identifier
        // occurrences of any key in renameMap with its mapped alias.
        StringBuilder out = new StringBuilder(body.length());
        i = 0;
        while (i < len) {
            char ch = body.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0) {
                    return body;
                }
                out.append(body, i, end + 1);
                i = end + 1;
                continue;
            }
            if (Character.isLetter(ch) || ch == '_' || ch == '$') {
                int idStart = i;
                int j = i + 1;
                while (j < len && isIdentPart(body.charAt(j))) {
                    j++;
                }
                String ident = body.substring(idStart, j);
                String alias = renameMap.get(ident);
                if (alias != null) {
                    out.append(alias);
                } else {
                    out.append(ident);
                }
                i = j;
                continue;
            }
            out.append(ch);
            i++;
        }
        return out.toString();
    }

    /**
     * Identify identifiers that are method-local rename targets:
     * ``lN`` (locals), ``sN`` (registers), ``pc`` (program counter).
     * Excludes single-char vars (``l``, ``s`` alone), and ensures
     * the suffix is digits only.
     */
    private static boolean isMethodLocalToRename(String ident) {
        if ("pc".equals(ident)) {
            return true;
        }
        if (ident.length() < 2) {
            return false;
        }
        char first = ident.charAt(0);
        if (first != 'l' && first != 's') {
            return false;
        }
        for (int i = 1; i < ident.length(); i++) {
            if (!Character.isDigit(ident.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Strip the ``for(;;) switch(pc) { case 0: BODY default:return }``
     * wrapper for methods that fold down to a single case with a
     * terminating body and no ``pc=`` references. After all folds,
     * such a method's body runs straight through and the dispatch loop
     * just gets in the way.
     *
     * Pre-strip:
     *
     *   let l0=...,l1=...,...,pc=0;
     *   for(;;)switch(pc){case 0: BODY default:return}
     *
     * Post-strip:
     *
     *   let l0=...,l1=...,...;
     *   BODY
     *
     * Bails:
     *   * Method has try/catch (the ``try { switch ... } catch
     *     (__cn1Error) { ... }`` wrapper is meaningful).
     *   * Synchronized methods (the ``try { ... } finally {
     *     _mx(__cn1Monitor); }`` wraps the switch).
     *   * BODY has any ``pc=`` reference (would dangle outside switch).
     *   * BODY contains ``break`` outside any nested switch / loop —
     *     unreachable code should have been stripped already, but if
     *     the body's terminator is ``pc=N; break``, ``break`` outside
     *     a switch is a SyntaxError.
     *   * BODY doesn't terminate cleanly.
     */
    private static String stripSingleCaseSwitchWrapper(String body) {
        if (body.indexOf("__cn1TryCatch") >= 0) {
            return body;
        }
        if (body.indexOf("__cn1Monitor") >= 0) {
            return body;
        }
        // Find the ``for(;;)switch(pc){case 0:...default:return}``
        // wrapper. Accept both compact (post-mangler) and spaced shapes.
        String[] kws = {
                "for(;;)switch(pc){case 0:",
                "for(;;) switch(pc){case 0:",
                "for(;;)switch(pc){ case 0:",
                "for(;;) switch(pc){ case 0:",
                "while (true) {\n    switch (pc) {\n      case 0:",
                "while (true) {\n  switch (pc) {\n    case 0:"
        };
        int wrapperStart = -1;
        String matchedKw = null;
        for (String kw : kws) {
            int p = body.indexOf(kw);
            if (p >= 0) {
                wrapperStart = p;
                matchedKw = kw;
                break;
            }
        }
        if (wrapperStart < 0) {
            return body;
        }
        int bodyStart = wrapperStart + matchedKw.length();
        // Find the closing ``}`` of the for-switch wrapper. We need the
        // outermost ``}`` matching the ``for(;;)switch(pc){`` block. For
        // the compact form, that's the brace after ``default:return``.
        // For the spaced form there's an outer brace for the while {}
        // and an inner one for the switch {}. Easiest: locate
        // ``default:return`` within the wrapper and capture
        // ``BODY`` as the text up to it.
        int defaultPos = body.indexOf("default:return", bodyStart);
        if (defaultPos < 0) {
            return body;
        }
        // BODY is bodyStart .. defaultPos. Verify there are no other
        // ``case <digits>:`` labels in BODY (single-case requirement).
        if (containsAnotherCaseLabel(body, bodyStart, defaultPos)) {
            return body;
        }
        // Verify BODY has no ``pc=`` references at any depth.
        if (containsPcAssignment(body, bodyStart, defaultPos)) {
            return body;
        }
        // Verify BODY has no ``break`` outside a nested ``switch`` /
        // ``while`` / ``for``. The case body can have a trailing
        // outer-switch ``break`` that the for-switch wrapper's
        // dispatch loop swallows, but once the wrapper is stripped the
        // break would be a SyntaxError. Bail rather than guess which
        // breaks to drop.
        if (containsDanglingBreak(body, bodyStart, defaultPos)) {
            return body;
        }
        // BODY must terminate.
        String bodyContent = body.substring(bodyStart, defaultPos);
        if (!bodyTerminates(bodyContent)) {
            return body;
        }
        // Find end of the wrapper: ``default:return}`` followed by
        // either ``}`` (compact: switch close) or whitespace/newlines
        // and ``}\n  }`` (spaced: switch close, then while close).
        int wrapperEnd;
        if (matchedKw.startsWith("for(;;)")) {
            // Compact: ``default:return}`` -- one closing brace.
            int afterDefault = defaultPos + "default:return".length();
            if (afterDefault < body.length() && body.charAt(afterDefault) == '}') {
                wrapperEnd = afterDefault + 1;
            } else {
                return body;
            }
        } else {
            // Spaced: ``default:return}\n  }\n``. Find the two closing
            // braces.
            int afterDefault = defaultPos + "default:return".length();
            // skip optional ``;``
            if (afterDefault < body.length() && body.charAt(afterDefault) == ';') {
                afterDefault++;
            }
            // First close: switch
            if (afterDefault >= body.length() || body.charAt(afterDefault) != '}') {
                return body;
            }
            int p = afterDefault + 1;
            while (p < body.length() && Character.isWhitespace(body.charAt(p))) {
                p++;
            }
            // Second close: while
            if (p >= body.length() || body.charAt(p) != '}') {
                return body;
            }
            wrapperEnd = p + 1;
        }
        // Find the ``,pc=0`` (or ``;\n  let pc = 0;``) preceding the
        // wrapper so we can drop it -- the body no longer needs the pc
        // variable.
        int letPcDrop = findAndStripPcDecl(body, 0, wrapperStart);
        if (letPcDrop < 0) {
            return body;
        }
        // Reassemble: everything up to letPcDrop (with the pc decl
        // removed) + body content + everything after wrapperEnd.
        StringBuilder out = new StringBuilder(body.length());
        // Section 1: 0 .. letPcDrop start (encoded by the result)
        // findAndStripPcDecl returns the index where the pc decl ENDS;
        // we use it together with a separate "where it starts"... let
        // me redesign this helper to return the modified prefix
        // directly.
        out.append(stripPcDecl(body, 0, wrapperStart));
        // Section 2: BODY
        out.append(bodyContent);
        // Section 3: text after the wrapper
        out.append(body, wrapperEnd, body.length());
        return out.toString();
    }

    /**
     * Stub used by stripSingleCaseSwitchWrapper to indicate failure.
     * Return -1 to signal "couldn't find pc decl, bail."
     */
    private static int findAndStripPcDecl(String body, int from, int to) {
        // Confirm there's some ``pc=0`` or ``pc = 0`` in [from, to).
        int p = body.indexOf("pc=0", from);
        if (p < 0 || p >= to) {
            p = body.indexOf("pc = 0", from);
        }
        if (p < 0 || p >= to) {
            return -1;
        }
        return p;
    }

    /**
     * Strip the ``,pc=0`` from a let decl in body[from..to). Handles
     * both ``let l0=T,...,pc=0;`` and ``let pc=0;`` (standalone)
     * variants. Returns the stripped prefix string.
     */
    private static String stripPcDecl(String body, int from, int to) {
        // Look for ``,pc=0`` or ``,pc = 0`` followed by either ``;`` or
        // ``,`` (more decls follow).
        int searchEnd = to;
        // Compact: ``,pc=0;`` or ``,pc=0,``
        int p = body.indexOf(",pc=0", from);
        if (p >= 0 && p < searchEnd) {
            int after = p + 5;
            if (after < to && (body.charAt(after) == ';' || body.charAt(after) == ',')) {
                // Strip ",pc=0"
                StringBuilder sb = new StringBuilder();
                sb.append(body, from, p);
                sb.append(body, p + 5, to);
                return sb.toString();
            }
        }
        // Compact at start of let: ``let pc=0;``
        int q = body.indexOf("let pc=0;", from);
        if (q >= 0 && q < searchEnd) {
            StringBuilder sb = new StringBuilder();
            sb.append(body, from, q);
            sb.append(body, q + 9, to);
            return sb.toString();
        }
        // Spaced: ``let pc = 0;``
        int r = body.indexOf("let pc = 0;", from);
        if (r >= 0 && r < searchEnd) {
            StringBuilder sb = new StringBuilder();
            sb.append(body, from, r);
            sb.append(body, r + 11, to);
            return sb.toString();
        }
        // Spaced: ``,pc = 0``
        int s = body.indexOf(",pc = 0", from);
        if (s >= 0 && s < searchEnd) {
            int after = s + 7;
            if (after < to && (body.charAt(after) == ';' || body.charAt(after) == ',')) {
                StringBuilder sb = new StringBuilder();
                sb.append(body, from, s);
                sb.append(body, s + 7, to);
                return sb.toString();
            }
        }
        // Couldn't strip -- return original prefix.
        return body.substring(from, to);
    }

    /**
     * Check whether body[from..to) contains any ``case <digits>:``
     * label at top level (paren / brace / bracket / string-aware).
     */
    private static boolean containsAnotherCaseLabel(String body, int from, int to) {
        int parenDepth = 0;
        int braceDepth = 0;
        int bracketDepth = 0;
        for (int i = from; i < to; i++) {
            char ch = body.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0 || end >= to) {
                    return true;
                }
                i = end;
                continue;
            }
            if (ch == '(') { parenDepth++; continue; }
            if (ch == ')') { parenDepth--; continue; }
            if (ch == '{') { braceDepth++; continue; }
            if (ch == '}') { braceDepth--; continue; }
            if (ch == '[') { bracketDepth++; continue; }
            if (ch == ']') { bracketDepth--; continue; }
            if (parenDepth == 0 && braceDepth == 0 && bracketDepth == 0) {
                if (ch == 'c' && body.startsWith("case", i)
                        && (i == 0 || !isIdentPart(body.charAt(i - 1)))
                        && i + 4 < to && (Character.isWhitespace(body.charAt(i + 4))
                                || Character.isDigit(body.charAt(i + 4)))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Check whether body[from..to) contains a ``break`` keyword that
     * isn't enclosed by a nested ``switch`` / ``while`` / ``for`` /
     * ``do`` block. Such a break would target the for-switch wrapper
     * we're about to strip and turn into a SyntaxError.
     *
     * Approximate: track an enclosing-loop counter via keyword
     * detection. ``switch`` / ``while`` / ``for`` / ``do`` followed
     * (eventually) by a ``{`` opens an enclosing scope; the matching
     * ``}`` closes it. Inside ``{ ... }`` blocks that don't start with
     * one of those keywords (let-scoping blocks), breaks STILL target
     * the nearest enclosing loop / switch — i.e., they don't escape a
     * generic ``{...}`` block. We model that by tracking which braces
     * correspond to loop/switch openers.
     */
    private static boolean containsDanglingBreak(String body, int from, int to) {
        // Stack: each entry is the loop/switch nesting depth at which
        // a brace opens. We push true when ``{`` follows a
        // switch/while/for/do keyword, false otherwise.
        java.util.Deque<Boolean> braceStack = new java.util.ArrayDeque<Boolean>();
        boolean expectLoopBrace = false;
        for (int i = from; i < to; i++) {
            char ch = body.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0 || end >= to) {
                    return true;
                }
                i = end;
                continue;
            }
            if (Character.isWhitespace(ch)) {
                continue;
            }
            // Detect keywords (whole identifier).
            if ((ch == 's' || ch == 'w' || ch == 'f' || ch == 'd')
                    && (i == 0 || !isIdentPart(body.charAt(i - 1)))) {
                if (body.startsWith("switch", i) && i + 6 < to && !isIdentPart(body.charAt(i + 6))) {
                    expectLoopBrace = true;
                    i += 5;
                    continue;
                }
                if (body.startsWith("while", i) && i + 5 < to && !isIdentPart(body.charAt(i + 5))) {
                    expectLoopBrace = true;
                    i += 4;
                    continue;
                }
                if (body.startsWith("for", i) && i + 3 < to && !isIdentPart(body.charAt(i + 3))) {
                    expectLoopBrace = true;
                    i += 2;
                    continue;
                }
                if (body.startsWith("do", i) && i + 2 < to && !isIdentPart(body.charAt(i + 2))) {
                    expectLoopBrace = true;
                    i += 1;
                    continue;
                }
            }
            if (ch == '{') {
                braceStack.push(expectLoopBrace);
                expectLoopBrace = false;
                continue;
            }
            if (ch == '}') {
                if (!braceStack.isEmpty()) {
                    braceStack.pop();
                }
                continue;
            }
            // ``break`` outside any loop/switch brace is dangling.
            if (ch == 'b' && body.startsWith("break", i)
                    && (i == 0 || !isIdentPart(body.charAt(i - 1)))
                    && i + 5 < to && !isIdentPart(body.charAt(i + 5))) {
                boolean inLoopOrSwitch = false;
                for (Boolean b : braceStack) {
                    if (Boolean.TRUE.equals(b)) {
                        inLoopOrSwitch = true;
                        break;
                    }
                }
                if (!inLoopOrSwitch) {
                    return true;
                }
                i += 4;
                continue;
            }
            // Reset expectLoopBrace if non-whitespace, non-paren char.
            // We allow ``switch (cond) {`` so we accept ``(`` between
            // keyword and ``{``.
            if (ch != '(' && ch != ')') {
                // Only reset if we hit something that's neither part of
                // ``switch (...)`` / ``for (...)`` etc.
                // Conservative: only reset on ``;`` or ``}``.
                if (ch == ';') {
                    expectLoopBrace = false;
                }
            }
        }
        return false;
    }

    /**
     * Check whether body[from..to) contains any ``pc<ws>=`` assignment
     * (whole-identifier ``pc``, paren / brace / bracket / string-aware).
     */
    private static boolean containsPcAssignment(String body, int from, int to) {
        for (int i = from; i < to; i++) {
            char ch = body.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0 || end >= to) {
                    return true;
                }
                i = end;
                continue;
            }
            if (ch == 'p' && i + 1 < to && body.charAt(i + 1) == 'c'
                    && (i == 0 || !isIdentPart(body.charAt(i - 1)))
                    && i + 2 < to && !isIdentPart(body.charAt(i + 2))) {
                int p = i + 2;
                while (p < to && Character.isWhitespace(body.charAt(p))) {
                    p++;
                }
                if (p < to && body.charAt(p) == '='
                        && (p + 1 >= to || body.charAt(p + 1) != '=')) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Skip the param-to-local copy prelude by naming the function
     * parameters directly as ``l0, l1, ...``. Pre-rename, the translator
     * emits:
     *
     *   function*?<name>(T, A1, A2){let l0=T,l1=A1,l2=A2,l3,l4;...}
     *
     * Post-rename:
     *
     *   function*?<name>(l0, l1, l2){let l3,l4;...}
     *
     * Saves ~3-5 chars per arg per method. ``T`` is the short alias for
     * ``__cn1ThisObject`` (instance methods); ``A<N>`` for
     * ``__cn1Arg<N>``. Both only appear in the param list and the let
     * prelude after all earlier rename passes, so a textual substitution
     * is safe within the function body.
     *
     * Bails:
     *   * Unrecognized prelude shape (e.g., long/double argument
     *     interleaving that breaks the consecutive ``l<i>=A<i>``
     *     mapping)
     *   * Wrapper functions (no ``let l0=...`` prelude — body is a
     *     pass-through ``return yield* impl(args)``)
     *   * Synchronized methods that emit ``let __cn1Monitor`` before
     *     the locals frame
     */
    private static String renameParamsToLocals(String body) {
        if (!body.startsWith("function")) {
            return body;
        }
        // Bail on synchronized methods. The translator emits
        // ``let __cn1Monitor = T;`` (or ``= jvm.getClassObject(...)``
        // for static synchronized) AFTER the locals prelude — that ``T``
        // would dangle if we renamed the function param away from T.
        // We could rename T → l0 in that decl too, but it's a small
        // population (~200 methods) and skipping is safer.
        if (body.indexOf("__cn1Monitor") >= 0) {
            return body;
        }
        // Skip ``function`` keyword and optional ``*``.
        int p = 8;
        while (p < body.length() && Character.isWhitespace(body.charAt(p))) {
            p++;
        }
        if (p < body.length() && body.charAt(p) == '*') {
            p++;
            while (p < body.length() && Character.isWhitespace(body.charAt(p))) {
                p++;
            }
        }
        // Function name.
        int nameStart = p;
        while (p < body.length() && (isIdentPart(body.charAt(p)))) {
            p++;
        }
        if (p == nameStart) {
            return body;
        }
        while (p < body.length() && Character.isWhitespace(body.charAt(p))) {
            p++;
        }
        if (p >= body.length() || body.charAt(p) != '(') {
            return body;
        }
        int paramOpen = p;
        int paramClose = body.indexOf(')', paramOpen);
        if (paramClose < 0) {
            return body;
        }
        // No params? Nothing to do.
        String paramListRaw = body.substring(paramOpen + 1, paramClose);
        if (paramListRaw.trim().isEmpty()) {
            return body;
        }
        String[] paramsRaw = split(paramListRaw, ",");
        List<String> params = new ArrayList<String>();
        for (String pr : paramsRaw) {
            String t = pr.trim();
            if (t.isEmpty()) {
                return body;
            }
            // Verify each is ``T`` or ``A\d+``. Other shapes mean we
            // already touched this method or the rename pass didn't
            // run; bail.
            if (!t.equals("T") && !com.codename1.tools.translator.regex.Pattern.matches("A\\d+", t)) {
                return body;
            }
            params.add(t);
        }
        // Find ``{`` opening the body.
        int braceOpen = body.indexOf('{', paramClose);
        if (braceOpen < 0) {
            return body;
        }
        // Find the let prelude.
        int letPos = braceOpen + 1;
        while (letPos < body.length() && Character.isWhitespace(body.charAt(letPos))) {
            letPos++;
        }
        if (!body.startsWith("let ", letPos) && !body.startsWith("let\t", letPos)
                && !body.startsWith("let\n", letPos)) {
            return body;
        }
        int decStart = letPos + 4;
        while (decStart < body.length() && Character.isWhitespace(body.charAt(decStart))) {
            decStart++;
        }
        // Walk the prelude collecting ``l<idx>`` or ``l<idx>=<paramName>`` decls.
        List<int[]> declParsed = new ArrayList<int[]>();
        // Each entry: [localIdx, kind] where kind = 0 (unassigned), 1 (=T), 2+i (=A<i>).
        // For the rebuild we also need the literal RHS.
        Map<Integer, String> assignment = new HashMap<Integer, String>();
        Set<Integer> declaredLocals = new java.util.LinkedHashSet<Integer>();
        int q = decStart;
        while (q < body.length()) {
            // Parse ``l<digits>``
            if (body.charAt(q) != 'l') {
                return body;
            }
            int idxStart = q + 1;
            int idxEnd = idxStart;
            while (idxEnd < body.length() && Character.isDigit(body.charAt(idxEnd))) {
                idxEnd++;
            }
            if (idxEnd == idxStart) {
                return body;
            }
            int localIdx = Integer.parseInt(body.substring(idxStart, idxEnd));
            if (declaredLocals.contains(localIdx)) {
                return body; // duplicate
            }
            declaredLocals.add(localIdx);
            int after = idxEnd;
            while (after < body.length() && Character.isWhitespace(body.charAt(after))) {
                after++;
            }
            if (after < body.length() && body.charAt(after) == '=') {
                // Has assignment. Parse RHS.
                int rhsStart = after + 1;
                while (rhsStart < body.length() && Character.isWhitespace(body.charAt(rhsStart))) {
                    rhsStart++;
                }
                int rhsEnd = rhsStart;
                if (rhsEnd < body.length() && body.charAt(rhsEnd) == 'T') {
                    rhsEnd++;
                } else if (rhsEnd < body.length() && body.charAt(rhsEnd) == 'A') {
                    rhsEnd++;
                    while (rhsEnd < body.length() && Character.isDigit(body.charAt(rhsEnd))) {
                        rhsEnd++;
                    }
                    if (rhsEnd == rhsStart + 1) {
                        return body;
                    }
                } else {
                    return body;
                }
                String rhs = body.substring(rhsStart, rhsEnd);
                assignment.put(localIdx, rhs);
                q = rhsEnd;
            } else {
                q = after;
            }
            while (q < body.length() && Character.isWhitespace(body.charAt(q))) {
                q++;
            }
            if (q >= body.length()) {
                return body;
            }
            if (body.charAt(q) == ',') {
                q++;
                while (q < body.length() && Character.isWhitespace(body.charAt(q))) {
                    q++;
                }
                continue;
            }
            if (body.charAt(q) == ';') {
                break;
            }
            return body;
        }
        if (q >= body.length() || body.charAt(q) != ';') {
            return body;
        }
        int preludeEnd = q + 1;
        // Verify every param has an assignment.
        Map<String, Integer> paramToLocal = new HashMap<String, Integer>();
        for (Map.Entry<Integer, String> e : assignment.entrySet()) {
            paramToLocal.put(e.getValue(), e.getKey());
        }
        for (String pName : params) {
            if (!paramToLocal.containsKey(pName)) {
                return body;
            }
        }
        // Build new param list (rename to l<idx>).
        StringBuilder newParams = new StringBuilder();
        for (int i = 0; i < params.size(); i++) {
            if (i > 0) {
                newParams.append(",");
            }
            newParams.append("l").append(paramToLocal.get(params.get(i)));
        }
        // Build new prelude: ONLY the unused locals (those without an
        // assignment), preserving original declaration order.
        StringBuilder newPrelude = new StringBuilder();
        boolean firstUnused = true;
        for (Integer idx : declaredLocals) {
            if (assignment.containsKey(idx)) {
                continue;
            }
            if (firstUnused) {
                newPrelude.append("let ");
                firstUnused = false;
            } else {
                newPrelude.append(",");
            }
            newPrelude.append("l").append(idx);
        }
        if (!firstUnused) {
            newPrelude.append(";");
        }
        // Defensive: scan the body AFTER the prelude for any reference
        // to ``T`` or ``A<N>`` (one of the param names). After all
        // earlier rename passes, these names should only appear in the
        // function param list and the prelude — but synchronized
        // methods also write ``let __cn1Monitor = T`` (pre-existing
        // bail above), and unusual emit shapes might place them
        // elsewhere. If we'd dangle a reference, bail.
        if (containsParamReference(body, preludeEnd, body.length(), params)) {
            return body;
        }
        // Reassemble: function ... ( + newParams + ) ... { + newPrelude + body-after-prelude
        StringBuilder out = new StringBuilder(body.length());
        out.append(body, 0, paramOpen + 1);
        out.append(newParams);
        out.append(body, paramClose, braceOpen + 1);
        out.append(newPrelude);
        out.append(body, preludeEnd, body.length());
        return out.toString();
    }

    /**
     * Scan a region for whole-identifier references to any of the
     * supplied param names. Used by ``renameParamsToLocals`` as a
     * post-prelude safety check. Skips occurrences inside string
     * literals.
     */
    private static boolean containsParamReference(String body, int from, int to, List<String> params) {
        Set<String> set = new HashSet<String>(params);
        for (int i = from; i < to; i++) {
            char ch = body.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0 || end >= to) {
                    return true;
                }
                i = end;
                continue;
            }
            // Look for identifier start: T or A<digit>
            if (ch == 'T' || ch == 'A') {
                char before = i > 0 ? body.charAt(i - 1) : ' ';
                if (Character.isLetterOrDigit(before) || before == '_' || before == '$') {
                    continue;
                }
                int idEnd = i + 1;
                while (idEnd < to && isIdentPart(body.charAt(idEnd))) {
                    idEnd++;
                }
                String ident = body.substring(i, idEnd);
                if (set.contains(ident)) {
                    return true;
                }
                i = idEnd - 1;
            }
        }
        return false;
    }

    /**
     * Inline unique-source goto chains in the post-register-rewrite,
     * post-brace-strip switch+pc body. Iteratively folds:
     *
     *   case M: STMTS, pc=N; break; ... case N: BODY
     *
     * into:
     *
     *   case M: STMTS; BODY      (case N's label removed)
     *
     * when ``pc=N`` (or its mention in any ``pc=...`` RHS, including
     * ternary branches) appears in EXACTLY ONE place in the entire
     * method body. Iterating to fixed point dissolves linear chains
     * fully — three hops collapse into a single case body, and the
     * intermediate case labels disappear.
     *
     * Bails:
     *   * ``__cn1TryCatch`` methods (the ``_E`` dispatcher relies on
     *     pc indices matching the try-catch table)
     *   * Backward gotos (target case label appears textually BEFORE
     *     the source) — those are loops; folding would copy the body
     *     above the source which is fine, but tracking it correctly
     *     requires more care than the forward case
     *   * Cases whose body contains a top-level ``let`` / ``const`` /
     *     ``function`` / ``class`` declaration — moving the body up
     *     into another case's scope could collide with sibling cases
     */
    private static String inlineUniqueSourceCases(String body) {
        if (body.indexOf("__cn1TryCatch") >= 0) {
            return body;
        }
        int swPos = body.indexOf("switch(pc){");
        int swKwLen = "switch(pc){".length();
        if (swPos < 0) {
            swPos = body.indexOf("switch (pc) {");
            swKwLen = "switch (pc) {".length();
            if (swPos < 0) {
                return body;
            }
        }
        int swOpen = swPos + swKwLen - 1;
        if (swOpen >= body.length() || body.charAt(swOpen) != '{') {
            return body;
        }
        int swClose = matchBrace(body, swOpen);
        if (swClose < 0) {
            return body;
        }
        String prefix = body.substring(0, swOpen + 1);
        String region = body.substring(swOpen + 1, swClose);
        String suffix = body.substring(swClose);
        // PERF: this inline-goto fold is a pure SIZE optimization and is
        // super-linear -- each pass calls findSimpleGotoSource() (a full O(regionLen)
        // scan) for every unique-source case, and the whole region string is rebuilt
        // per fold, so cost is ~O(folds * cases * regionLen). On the largest generated
        // state-machine methods this single peephole dominated JS codegen (profiled:
        // ~1266s of a ~1310s translation -> ~21 of 22 min). It never affects
        // correctness, only bundle size, so skip it once a method's switch body grows
        // past a budget: the few huge methods stay slightly larger but the translation
        // is an order of magnitude faster. Tunable via -Dparparvm.js.inlineFold.maxRegion
        // (chars; <=0 disables the cap and restores unconditional folding).
        int foldMaxRegion = Util.integerProperty("parparvm.js.inlineFold.maxRegion", 4000);
        if (foldMaxRegion > 0 && region.length() > foldMaxRegion) {
            return prefix + region + suffix;
        }
        int iter = 0;
        while (iter++ < 200) {
            String next = applyOneInlineFold(region);
            if (next == null) {
                break;
            }
            region = next;
        }
        return prefix + region + suffix;
    }

    /**
     * One iteration of {@link #inlineUniqueSourceCases}. Returns a new
     * region with one fold applied, or null if no foldable target was
     * found.
     */
    private static String applyOneInlineFold(String region) {
        List<int[]> cases = parseCases(region, 0, region.length());
        if (cases == null || cases.isEmpty()) {
            return null;
        }
        // Count pc=<digits> references per integer. A ``pc=cond?A:B``
        // RHS counts BOTH A and B as potential targets (the ternary
        // sets pc to one of them at runtime). We extract every digit
        // run from each ``pc=...`` RHS.
        Map<Integer, Integer> pcCount = new HashMap<Integer, Integer>();
        countPcReferences(region, 0, region.length(), pcCount);
        // Index: label → case-list index for fast lookup.
        Map<Integer, Integer> labelToIdx = new HashMap<Integer, Integer>();
        for (int i = 0; i < cases.size(); i++) {
            labelToIdx.put(cases.get(i)[0], i);
        }
        // Look for a foldable simple-goto: a ``pc=<literal>`` where the
        // literal is unique-source AND the source RHS is exactly that
        // literal (not a ternary). The source statement must be
        // ``pc=N;break;`` (with optional whitespace).
        for (int i = 0; i < cases.size(); i++) {
            int[] c = cases.get(i);
            int targetLabel = c[0];
            if (targetLabel == 0) {
                continue;
            }
            Integer cnt = pcCount.get(targetLabel);
            if (cnt == null || cnt != 1) {
                continue;
            }
            // Locate the unique pc=<targetLabel> reference. We scan the
            // region for ``pc<ws>=<ws><digits>`` shapes; the unique
            // reference is the only one whose digit literal equals
            // targetLabel. Reject ternary RHS shapes (``pc=cond?A:B``)
            // — those are conditionals, not simple gotos.
            int[] srcRange = findSimpleGotoSource(region, targetLabel);
            if (srcRange == null) {
                continue;
            }
            int srcStart = srcRange[0];
            int srcEnd = srcRange[1];
            // Forward only: the case-N entry in cases[] should be at a
            // textual position AFTER srcEnd. If targetCase is BEFORE
            // srcStart, this is a backward (loop) goto -- skip.
            int caseLabelStart = c[3];
            int caseBodyEnd = c[2];
            if (caseLabelStart < srcEnd) {
                continue;
            }
            // Reject if case body has a top-level block-scoped
            // declaration -- inlining could collide with sibling-case
            // declarations sharing the switch's scope.
            int bs = c[1];
            int be = c[2];
            String caseBody = region.substring(bs, be);
            if (caseBodyHasBlockDeclaration(caseBody)) {
                continue;
            }
            // Build replacement region.
            //
            //  Forward layout:
            //      [0 .. srcStart) [pc=N;break;] [srcEnd .. caseLabelStart) [case N: BODY] [caseBodyEnd .. end)
            //  After fold:
            //      [0 .. srcStart) BODY          [srcEnd .. caseLabelStart)                  [caseBodyEnd .. end)
            //
            //  If srcStart is preceded by ``,`` (part of a comma-
            //  expression in the source case body), convert that
            //  trailing comma into a ``;`` so ``return`` / ``throw``
            //  in the inlined body parses as a fresh statement rather
            //  than a comma operator (which is a syntax error for
            //  ``return X``).
            StringBuilder out = new StringBuilder(region.length());
            int charBefore = srcStart > 0 ? region.charAt(srcStart - 1) : ' ';
            if (charBefore == ',') {
                out.append(region, 0, srcStart - 1);
                out.append(';');
            } else {
                out.append(region, 0, srcStart);
            }
            out.append(caseBody);
            out.append(region, srcEnd, caseLabelStart);
            out.append(region, caseBodyEnd, region.length());
            return out.toString();
        }
        // Ternary fold: ``pc=COND?A:B;break;`` where both A and B are
        // unique-source AND have terminating bodies → ``if(COND){bodyA}
        // else{bodyB}``. Drops case A and case B labels.
        int[] ternary = findTernaryFoldCandidate(region, pcCount, labelToIdx, cases);
        if (ternary != null) {
            int srcStart = ternary[0];
            int srcEnd = ternary[1];
            int condStart = ternary[2];
            int condEnd = ternary[3];
            int caseAIdx = ternary[4];
            int caseBIdx = ternary[5];
            int[] caseA = cases.get(caseAIdx);
            int[] caseB = cases.get(caseBIdx);
            String cond = region.substring(condStart, condEnd).trim();
            String bodyA = region.substring(caseA[1], caseA[2]).trim();
            String bodyB = region.substring(caseB[1], caseB[2]).trim();
            // Strip leading whitespace / comma from bodies.
            bodyA = stripLeadingTerminators(bodyA);
            bodyB = stripLeadingTerminators(bodyB);
            StringBuilder repl = new StringBuilder(region.length());
            int charBefore2 = srcStart > 0 ? region.charAt(srcStart - 1) : ' ';
            if (charBefore2 == ',') {
                repl.append(region, 0, srcStart - 1);
                repl.append(';');
            } else {
                repl.append(region, 0, srcStart);
            }
            repl.append("if(").append(cond).append("){").append(bodyA).append("}else{").append(bodyB).append("}");
            // After srcEnd: emit the rest of the region, skipping case A
            // and case B label regions.
            int aStart = caseA[3];
            int aEnd = caseA[2];
            int bStart = caseB[3];
            int bEnd = caseB[2];
            int[][] skips;
            if (aStart < bStart) {
                skips = new int[][] {{aStart, aEnd}, {bStart, bEnd}};
            } else {
                skips = new int[][] {{bStart, bEnd}, {aStart, aEnd}};
            }
            int cursor = srcEnd;
            for (int[] skip : skips) {
                if (skip[0] < cursor) {
                    // Skip range overlaps already-emitted text; bail.
                    return null;
                }
                repl.append(region, cursor, skip[0]);
                cursor = skip[1];
            }
            repl.append(region, cursor, region.length());
            return repl.toString();
        }
        // Multi-incoming small-body duplication: when a case has 2 or
        // 3 incoming branches, all of them simple ``pc=N;break;`` (no
        // ternary), all forward, and the body is small enough that
        // duplicating saves bytes vs keeping the case label, inline
        // the body at each source and drop the case.
        //
        // Per-occurrence cost model: the case label costs
        // {@code "case N:".length()} bytes; each incoming
        // {@code pc=N;break;} costs about 11 bytes. Inlining replaces
        // every {@code pc=N;break;} with the body text (length B) and
        // drops the case label. For N incomings we save
        // {@code labelCost + N*sourceLen - N*B} bytes total -- so
        // N=2 is profitable when B is comfortably below the typical
        // {@code pc=NN;break;} length, N=3 even more so.
        for (int i = 0; i < cases.size(); i++) {
            int[] c = cases.get(i);
            int targetLabel = c[0];
            if (targetLabel == 0) {
                continue;
            }
            Integer cnt = pcCount.get(targetLabel);
            // Allow up to 6 incoming branches; the byte-savings gate
            // below filters anything where duplication doesn't pay
            // off. The 6 ceiling is a guardrail against pathological
            // hub cases (a single tiny body with hundreds of incoming
            // refs would still pass the size gate but blow up parse
            // time at runtime).
            if (cnt == null || cnt < 2 || cnt > 6) {
                continue;
            }
            int bs = c[1];
            int be = c[2];
            int caseLabelStart = c[3];
            String caseBody = region.substring(bs, be);
            if (caseBodyHasBlockDeclaration(caseBody)) {
                continue;
            }
            String bodyForDup = stripLeadingTerminators(caseBody);
            // Skip if body is empty (would just remove the case
            // label at each goto source -- already handled by other
            // passes when terminating).
            if (bodyForDup.isEmpty()) {
                continue;
            }
            // Skip when body starts with ``case`` / ``default``
            // (parser quirk: empty fall-through cases shouldn't be
            // duplicated as their textual body bleeds into the next
            // case label).
            if (bodyForDup.startsWith("case ") || bodyForDup.startsWith("default")) {
                continue;
            }
            List<int[]> sources = findAllSimpleGotoSources(region, targetLabel);
            if (sources == null || sources.size() != cnt) {
                // Some incoming refs aren't plain ``pc=N;break;``
                // (e.g. one is a ternary RHS) -- can't fold them all.
                continue;
            }
            // Forward only: every source must come textually before
            // the case label. Backward gotos are loop heads and
            // duplicating them would change semantics.
            boolean allForward = true;
            int totalSrcLen = 0;
            for (int[] s : sources) {
                if (s[1] > caseLabelStart) {
                    allForward = false;
                    break;
                }
                totalSrcLen += (s[1] - s[0]);
            }
            if (!allForward) {
                continue;
            }
            int caseSpan = be - caseLabelStart;
            int oldBytes = totalSrcLen + caseSpan;
            int newBytes = sources.size() * bodyForDup.length();
            if (newBytes >= oldBytes) {
                continue;
            }
            // Build replacement: walk forward, emit prefix up to each
            // source (rewriting trailing ``,`` to ``;`` so a
            // statement-shaped body like ``return X`` parses), inline
            // the body at the source, then emit the rest -- skipping
            // the case label/body range when we get there.
            StringBuilder out = new StringBuilder(region.length());
            int cursor = 0;
            for (int[] s : sources) {
                int srcStart = s[0];
                int srcEnd = s[1];
                int charBefore = srcStart > 0 ? region.charAt(srcStart - 1) : ' ';
                if (charBefore == ',') {
                    out.append(region, cursor, srcStart - 1);
                    out.append(';');
                } else {
                    out.append(region, cursor, srcStart);
                }
                out.append(bodyForDup);
                cursor = srcEnd;
            }
            if (cursor > caseLabelStart) {
                // A source range overlaps the case label -- shouldn't
                // happen for forward-only sources but bail safely.
                continue;
            }
            out.append(region, cursor, caseLabelStart);
            out.append(region, be, region.length());
            return out.toString();
        }
        return null;
    }

    /**
     * Like {@link #findSimpleGotoSource} but accumulates every
     * matching {@code pc=<targetLabel>;break;} statement instead of
     * stopping at the first. Returns null if any reference to the
     * label does NOT match the simple-goto shape (e.g. it appears
     * inside a ternary {@code pc=cond?A:B;break;} RHS) -- in that
     * case the multi-incoming fold can't safely dispatch every
     * incoming, since one source has no straight {@code pc=N;break;}
     * to substitute.
     */
    private static List<int[]> findAllSimpleGotoSources(String region, int targetLabel) {
        List<int[]> out = new ArrayList<int[]>();
        int i = 0;
        int len = region.length();
        while (i < len) {
            char ch = region.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(region, i);
                if (end < 0) {
                    return null;
                }
                i = end + 1;
                continue;
            }
            if (ch == 'p' && i + 1 < len && region.charAt(i + 1) == 'c'
                    && (i == 0 || !isIdentPart(region.charAt(i - 1)))
                    && i + 2 < len && !isIdentPart(region.charAt(i + 2))) {
                int p = i + 2;
                while (p < len && Character.isWhitespace(region.charAt(p))) {
                    p++;
                }
                if (p < len && region.charAt(p) == '='
                        && (p + 1 >= len || region.charAt(p + 1) != '=')) {
                    int rhsStart = p + 1;
                    int rhsEnd = findStatementEnd(region, rhsStart, len);
                    if (rhsEnd < 0) {
                        return null;
                    }
                    int t = rhsStart;
                    while (t < rhsEnd && Character.isWhitespace(region.charAt(t))) {
                        t++;
                    }
                    int numStart = t;
                    while (t < rhsEnd && Character.isDigit(region.charAt(t))) {
                        t++;
                    }
                    int numEnd = t;
                    int afterDigits = t;
                    while (t < rhsEnd && Character.isWhitespace(region.charAt(t))) {
                        t++;
                    }
                    if (numStart < numEnd && t == rhsEnd) {
                        int n = Integer.parseInt(region.substring(numStart, numEnd));
                        if (n == targetLabel) {
                            int q = rhsEnd;
                            if (q < len && region.charAt(q) == ';') {
                                q++;
                                while (q < len && Character.isWhitespace(region.charAt(q))) {
                                    q++;
                                }
                                if (q + 4 < len && region.startsWith("break", q)
                                        && (q + 5 >= len || !isIdentPart(region.charAt(q + 5)))) {
                                    int afterBreak = q + 5;
                                    if (afterBreak < len && region.charAt(afterBreak) == ';') {
                                        afterBreak++;
                                    }
                                    out.add(new int[] {i, afterBreak});
                                    i = afterBreak;
                                    continue;
                                }
                            }
                        } else if (afterDigits == rhsEnd) {
                            // Plain ``pc=<otherLiteral>;`` -- not our
                            // target, skip past and keep scanning.
                            i = rhsEnd;
                            continue;
                        }
                    }
                    // RHS isn't a plain literal (e.g. ternary). If
                    // the RHS *mentions* targetLabel as one of its
                    // ternary branches, the multi-incoming fold
                    // can't substitute the body here cleanly --
                    // signal that to the caller.
                    String rhs = region.substring(rhsStart, rhsEnd);
                    if (containsLabelLiteral(rhs, targetLabel)) {
                        return null;
                    }
                    i = rhsEnd;
                    continue;
                }
            }
            i++;
        }
        return out;
    }

    /**
     * Returns true when the (whitespace-trimmed) {@code pc=...} RHS
     * mentions the integer literal {@code label} at top level --
     * indicating a non-simple goto (typically a ternary branch). We
     * scan for ``<digits>`` runs not preceded or followed by another
     * digit so {@code 12} doesn't match a {@code 1} target inside it.
     */
    private static boolean containsLabelLiteral(String rhs, int label) {
        String needle = Integer.toString(label);
        int idx = 0;
        while ((idx = rhs.indexOf(needle, idx)) >= 0) {
            char prev = idx > 0 ? rhs.charAt(idx - 1) : ' ';
            int afterIdx = idx + needle.length();
            char next = afterIdx < rhs.length() ? rhs.charAt(afterIdx) : ' ';
            if (!Character.isDigit(prev) && !Character.isDigit(next)) {
                return true;
            }
            idx = afterIdx;
        }
        return false;
    }

    /**
     * Strip a leading comma or semicolon from a case body string. Used
     * by the ternary fold to clean up bodies that start with a stray
     * separator from the post-brace-strip emit.
     */
    private static String stripLeadingTerminators(String s) {
        int i = 0;
        while (i < s.length() && (s.charAt(i) == ',' || s.charAt(i) == ';' || Character.isWhitespace(s.charAt(i)))) {
            i++;
        }
        return s.substring(i);
    }

    /**
     * Find a ternary pc-set whose two targets are both unique-source
     * AND have terminating bodies. Returns ``[srcStart, srcEnd,
     * condStart, condEnd, caseAIdx, caseBIdx]`` or null.
     *
     * Source shape: ``pc=COND?A:B;break;`` where A and B are integer
     * literals at the top level of the RHS (after ``?`` / ``:``
     * respectively), and the source statement ends with ``;break;``.
     *
     * Forward only: both target cases must appear textually AFTER the
     * source. Body must terminate (return / throw / pc=...;break) and
     * have no top-level ``let`` / ``const`` / ``function`` / ``class``.
     */
    private static int[] findTernaryFoldCandidate(String region,
            Map<Integer, Integer> pcCount, Map<Integer, Integer> labelToIdx, List<int[]> cases) {
        int i = 0;
        int len = region.length();
        while (i < len) {
            char ch = region.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(region, i);
                if (end < 0) {
                    return null;
                }
                i = end + 1;
                continue;
            }
            if (ch == 'p' && i + 1 < len && region.charAt(i + 1) == 'c'
                    && (i == 0 || !isIdentPart(region.charAt(i - 1)))
                    && i + 2 < len && !isIdentPart(region.charAt(i + 2))) {
                int p = i + 2;
                while (p < len && Character.isWhitespace(region.charAt(p))) {
                    p++;
                }
                if (p < len && region.charAt(p) == '='
                        && (p + 1 >= len || region.charAt(p + 1) != '=')) {
                    int rhsStart = p + 1;
                    int rhsEnd = findStatementEnd(region, rhsStart, len);
                    if (rhsEnd < 0) {
                        return null;
                    }
                    // Look for ternary structure: top-level ``?`` and ``:``
                    int qPos = findTopLevel(region, rhsStart, rhsEnd, '?');
                    int cPos = qPos < 0 ? -1 : findTopLevel(region, qPos + 1, rhsEnd, ':');
                    if (qPos > 0 && cPos > qPos) {
                        // Parse A (after ?, before :)
                        int aStart = qPos + 1;
                        while (aStart < cPos && Character.isWhitespace(region.charAt(aStart))) {
                            aStart++;
                        }
                        int aEnd = aStart;
                        while (aEnd < cPos && Character.isDigit(region.charAt(aEnd))) {
                            aEnd++;
                        }
                        int afterA = aEnd;
                        while (afterA < cPos && Character.isWhitespace(region.charAt(afterA))) {
                            afterA++;
                        }
                        int bStart = cPos + 1;
                        while (bStart < rhsEnd && Character.isWhitespace(region.charAt(bStart))) {
                            bStart++;
                        }
                        int bEnd = bStart;
                        while (bEnd < rhsEnd && Character.isDigit(region.charAt(bEnd))) {
                            bEnd++;
                        }
                        int afterB = bEnd;
                        while (afterB < rhsEnd && Character.isWhitespace(region.charAt(afterB))) {
                            afterB++;
                        }
                        if (aStart < aEnd && afterA == cPos && bStart < bEnd && afterB == rhsEnd) {
                            int A = Integer.parseInt(region.substring(aStart, aEnd));
                            int B = Integer.parseInt(region.substring(bStart, bEnd));
                            // Verify followed by ``;break;``
                            int q = rhsEnd;
                            if (q < len && region.charAt(q) == ';') {
                                q++;
                                while (q < len && Character.isWhitespace(region.charAt(q))) {
                                    q++;
                                }
                                if (q + 4 < len && region.startsWith("break", q)
                                        && (q + 5 >= len || !isIdentPart(region.charAt(q + 5)))) {
                                    int afterBreak = q + 5;
                                    if (afterBreak < len && region.charAt(afterBreak) == ';') {
                                        afterBreak++;
                                    }
                                    // Verify A and B are unique-source AND
                                    // both labels exist in cases.
                                    Integer countA = pcCount.get(A);
                                    Integer countB = pcCount.get(B);
                                    Integer idxA = labelToIdx.get(A);
                                    Integer idxB = labelToIdx.get(B);
                                    if (countA != null && countA == 1
                                            && countB != null && countB == 1
                                            && idxA != null && idxB != null
                                            && A != B) {
                                        int[] caseA = cases.get(idxA);
                                        int[] caseB = cases.get(idxB);
                                        // Forward only: both cases AFTER source.
                                        if (caseA[3] >= afterBreak && caseB[3] >= afterBreak) {
                                            // Bodies must not have top-level let.
                                            String bA = region.substring(caseA[1], caseA[2]);
                                            String bB = region.substring(caseB[1], caseB[2]);
                                            if (!caseBodyHasBlockDeclaration(bA)
                                                    && !caseBodyHasBlockDeclaration(bB)
                                                    && bodyTerminates(bA)
                                                    && bodyTerminates(bB)) {
                                                // condStart = rhsStart (after =) trimmed of leading ws
                                                int condStart = rhsStart;
                                                while (condStart < qPos && Character.isWhitespace(region.charAt(condStart))) {
                                                    condStart++;
                                                }
                                                int condEnd = qPos;
                                                while (condEnd > condStart && Character.isWhitespace(region.charAt(condEnd - 1))) {
                                                    condEnd--;
                                                }
                                                return new int[] {i, afterBreak, condStart, condEnd, idxA, idxB};
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    i = rhsEnd;
                    continue;
                }
            }
            i++;
        }
        return null;
    }

    /**
     * Find the first occurrence of ``ch`` at top level (paren / brace
     * / bracket depth zero, not in a string literal) in
     * ``region[from..to)``. Returns -1 if not found.
     */
    private static int findTopLevel(String region, int from, int to, char ch) {
        int parenDepth = 0;
        int braceDepth = 0;
        int bracketDepth = 0;
        for (int i = from; i < to; i++) {
            char c = region.charAt(i);
            if (c == '"' || c == '\'') {
                int end = skipStringLiteral(region, i);
                if (end < 0 || end >= to) {
                    return -1;
                }
                i = end;
                continue;
            }
            if (c == '(') { parenDepth++; continue; }
            if (c == ')') { parenDepth--; continue; }
            if (c == '{') { braceDepth++; continue; }
            if (c == '}') { braceDepth--; continue; }
            if (c == '[') { bracketDepth++; continue; }
            if (c == ']') { bracketDepth--; continue; }
            if (c == ch && parenDepth == 0 && braceDepth == 0 && bracketDepth == 0) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Determine whether a case body terminates control flow on every
     * exit -- ends with ``return`` / ``throw`` / ``pc=...; break``.
     * Conservative: the body must end with such a terminator (after
     * trailing whitespace / semicolon). If the last top-level statement
     * is a ``{...}`` block, recursively check the block's contents —
     * ``case 5: STMTS; { let v = ...; pc=N; break; }`` is a perfectly
     * valid terminator (the ``break`` exits the switch even from
     * inside a nested block).
     */
    private static boolean bodyTerminates(String body) {
        return bodyTerminatesRange(body, 0, body.length());
    }

    private static boolean bodyTerminatesRange(String body, int start, int endIn) {
        int end = endIn;
        // Trim trailing whitespace and stray ``;``.
        while (end > start) {
            char c = body.charAt(end - 1);
            if (Character.isWhitespace(c) || c == ';') {
                end--;
            } else {
                break;
            }
        }
        if (end == start) {
            return false;
        }
        // If the body ends with ``}`` (a nested block), recurse into
        // that block's contents.
        if (body.charAt(end - 1) == '}') {
            // Find the matching ``{``.
            int depth = 0;
            int innerEnd = end - 1;
            int innerStart = -1;
            for (int i = end - 1; i >= start; i--) {
                char c = body.charAt(i);
                if (c == '"' || c == '\'') {
                    // Crude reverse scan; skip back to opening quote.
                    int j = i - 1;
                    while (j >= start && body.charAt(j) != c) {
                        j--;
                    }
                    i = j;
                    continue;
                }
                if (c == '}') {
                    depth++;
                } else if (c == '{') {
                    depth--;
                    if (depth == 0) {
                        innerStart = i;
                        break;
                    }
                }
            }
            if (innerStart >= 0) {
                // Recurse on the inner contents.
                if (bodyTerminatesRange(body, innerStart + 1, innerEnd)) {
                    return true;
                }
                // The nested block doesn't terminate — but the outer
                // body might still have a terminator after a previous
                // statement. Walk back from innerStart looking for an
                // earlier ``return`` / ``throw`` / ``break``... but
                // that would mean the nested block is unreachable, an
                // unusual shape we don't need to optimise.
            }
            return false;
        }
        // Look for ``break`` at the end.
        if (end - 5 >= start && body.startsWith("break", end - 5)
                && (end - 5 == start || !isIdentPart(body.charAt(end - 6)))) {
            return true;
        }
        // ``return X`` or ``return``: scan back for the keyword. Use a
        // simple heuristic: split on top-level ``;`` and check the last
        // top-level statement.
        int lastSemi = findLastTopLevelSemicolon(body, start, end);
        int stmtStart = lastSemi < 0 ? start : lastSemi + 1;
        while (stmtStart < end && Character.isWhitespace(body.charAt(stmtStart))) {
            stmtStart++;
        }
        if (stmtStart + 6 <= end && body.startsWith("return", stmtStart)
                && (stmtStart + 6 == end || !isIdentPart(body.charAt(stmtStart + 6)))) {
            return true;
        }
        if (stmtStart + 5 <= end && body.startsWith("throw", stmtStart)
                && (stmtStart + 5 == end || !isIdentPart(body.charAt(stmtStart + 5)))) {
            return true;
        }
        return false;
    }

    /**
     * Find the last top-level ``;`` in ``s[from..to)`` (paren / brace /
     * bracket / string-aware). Returns -1 if none.
     */
    private static int findLastTopLevelSemicolon(String s, int from, int to) {
        int parenDepth = 0;
        int braceDepth = 0;
        int bracketDepth = 0;
        int last = -1;
        for (int i = from; i < to; i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                int end = skipStringLiteral(s, i);
                if (end < 0 || end >= to) {
                    return last;
                }
                i = end;
                continue;
            }
            if (c == '(') { parenDepth++; continue; }
            if (c == ')') { parenDepth--; continue; }
            if (c == '{') { braceDepth++; continue; }
            if (c == '}') { braceDepth--; continue; }
            if (c == '[') { bracketDepth++; continue; }
            if (c == ']') { bracketDepth--; continue; }
            if (c == ';' && parenDepth == 0 && braceDepth == 0 && bracketDepth == 0) {
                last = i;
            }
        }
        return last;
    }

    /**
     * Count every digit literal appearing as a target on the RHS of
     * ``pc = <expr>`` in the region. A ``pc = cond ? A : B`` RHS
     * counts both A and B; this gives the upper bound on incoming
     * branches per case label, which is the count we need to decide
     * whether a label is unique-source.
     */
    private static void countPcReferences(String region, int from, int to, Map<Integer, Integer> out) {
        int i = from;
        while (i < to) {
            char ch = region.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(region, i);
                if (end < 0 || end >= to) {
                    return;
                }
                i = end + 1;
                continue;
            }
            if (ch == 'p' && i + 1 < to && region.charAt(i + 1) == 'c'
                    && (i == 0 || !isIdentPart(region.charAt(i - 1)))
                    && i + 2 < to && !isIdentPart(region.charAt(i + 2))) {
                int p = i + 2;
                while (p < to && Character.isWhitespace(region.charAt(p))) {
                    p++;
                }
                if (p < to && region.charAt(p) == '=' && (p + 1 >= to || region.charAt(p + 1) != '=')) {
                    int rhsStart = p + 1;
                    int rhsEnd = findStatementEnd(region, rhsStart, to);
                    if (rhsEnd < 0) {
                        return;
                    }
                    countDigitLiteralsInRhs(region, rhsStart, rhsEnd, out);
                    i = rhsEnd;
                    continue;
                }
            }
            i++;
        }
    }

    /**
     * Pull integer literals out of a ``pc=<expr>`` RHS, accounting for
     * nesting. We only count digits at top level OR after ``?`` / ``:``
     * tokens (the ternary branch slots). Digits nested inside parens
     * (``<0`` style comparisons) are operands, not branch targets.
     */
    private static void countDigitLiteralsInRhs(String region, int from, int to, Map<Integer, Integer> out) {
        int parenDepth = 0;
        int braceDepth = 0;
        int bracketDepth = 0;
        boolean expectingTarget = false;
        boolean sawTernary = false;
        int i = from;
        while (i < to) {
            char ch = region.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(region, i);
                if (end < 0 || end >= to) {
                    return;
                }
                i = end + 1;
                continue;
            }
            if (ch == '(') { parenDepth++; i++; continue; }
            if (ch == ')') { parenDepth--; i++; continue; }
            if (ch == '{') { braceDepth++; i++; continue; }
            if (ch == '}') { braceDepth--; i++; continue; }
            if (ch == '[') { bracketDepth++; i++; continue; }
            if (ch == ']') { bracketDepth--; i++; continue; }
            boolean topLevel = parenDepth == 0 && braceDepth == 0 && bracketDepth == 0;
            if (topLevel && (ch == '?' || ch == ':')) {
                expectingTarget = true;
                sawTernary = true;
                i++;
                continue;
            }
            if (topLevel && Character.isWhitespace(ch)) {
                i++;
                continue;
            }
            if (topLevel && expectingTarget && Character.isDigit(ch)
                    && (i == from || !isIdentPart(region.charAt(i - 1)))) {
                int numStart = i;
                while (i < to && Character.isDigit(region.charAt(i))) {
                    i++;
                }
                int label = Integer.parseInt(region.substring(numStart, i));
                Integer prev = out.get(label);
                out.put(label, prev == null ? 1 : prev + 1);
                expectingTarget = false;
                continue;
            }
            if (topLevel) {
                expectingTarget = false;
            }
            i++;
        }
        // Single-target case (no ternary): the entire RHS is one
        // integer literal.
        if (!sawTernary) {
            int parenDepth2 = 0;
            int braceDepth2 = 0;
            int bracketDepth2 = 0;
            int j = from;
            while (j < to) {
                char ch = region.charAt(j);
                if (ch == '"' || ch == '\'') {
                    int end = skipStringLiteral(region, j);
                    if (end < 0 || end >= to) {
                        return;
                    }
                    j = end + 1;
                    continue;
                }
                if (ch == '(') { parenDepth2++; j++; continue; }
                if (ch == ')') { parenDepth2--; j++; continue; }
                if (ch == '{') { braceDepth2++; j++; continue; }
                if (ch == '}') { braceDepth2--; j++; continue; }
                if (ch == '[') { bracketDepth2++; j++; continue; }
                if (ch == ']') { bracketDepth2--; j++; continue; }
                boolean topLevel2 = parenDepth2 == 0 && braceDepth2 == 0 && bracketDepth2 == 0;
                if (topLevel2 && Character.isDigit(ch)
                        && (j == from || !isIdentPart(region.charAt(j - 1)))) {
                    int numStart = j;
                    while (j < to && Character.isDigit(region.charAt(j))) {
                        j++;
                    }
                    int label = Integer.parseInt(region.substring(numStart, j));
                    Integer prev = out.get(label);
                    out.put(label, prev == null ? 1 : prev + 1);
                    return;
                }
                j++;
            }
        }
    }

    /**
     * Find the unique simple-goto source for a target label. Returns
     * ``[srcStart, srcEnd)`` covering the ``pc=N;break;`` (or
     * ``pc = N; break;``) literal, or null if:
     *   - no occurrence of ``pc=N`` exists,
     *   - the unique occurrence isn't a simple goto (e.g., it's a
     *     ternary branch), or
     *   - the occurrence isn't followed by ``break;``.
     */
    private static int[] findSimpleGotoSource(String region, int targetLabel) {
        int i = 0;
        int len = region.length();
        while (i < len) {
            char ch = region.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(region, i);
                if (end < 0) {
                    return null;
                }
                i = end + 1;
                continue;
            }
            if (ch == 'p' && i + 1 < len && region.charAt(i + 1) == 'c'
                    && (i == 0 || !isIdentPart(region.charAt(i - 1)))
                    && i + 2 < len && !isIdentPart(region.charAt(i + 2))) {
                int p = i + 2;
                while (p < len && Character.isWhitespace(region.charAt(p))) {
                    p++;
                }
                if (p < len && region.charAt(p) == '='
                        && (p + 1 >= len || region.charAt(p + 1) != '=')) {
                    int rhsStart = p + 1;
                    int rhsEnd = findStatementEnd(region, rhsStart, len);
                    if (rhsEnd < 0) {
                        return null;
                    }
                    // Trim leading whitespace from rhs.
                    int t = rhsStart;
                    while (t < rhsEnd && Character.isWhitespace(region.charAt(t))) {
                        t++;
                    }
                    // Check if RHS is exactly ``<digits>`` (no ternary,
                    // no parens, no anything else).
                    int numStart = t;
                    while (t < rhsEnd && Character.isDigit(region.charAt(t))) {
                        t++;
                    }
                    int numEnd = t;
                    while (t < rhsEnd && Character.isWhitespace(region.charAt(t))) {
                        t++;
                    }
                    if (numStart < numEnd && t == rhsEnd) {
                        int n = Integer.parseInt(region.substring(numStart, numEnd));
                        if (n == targetLabel) {
                            // Confirm followed by ``;break;``.
                            int q = rhsEnd;
                            if (q < len && region.charAt(q) == ';') {
                                q++;
                                while (q < len && Character.isWhitespace(region.charAt(q))) {
                                    q++;
                                }
                                if (q + 4 < len && region.startsWith("break", q)
                                        && (q + 5 >= len || !isIdentPart(region.charAt(q + 5)))) {
                                    int afterBreak = q + 5;
                                    if (afterBreak < len && region.charAt(afterBreak) == ';') {
                                        afterBreak++;
                                    }
                                    return new int[] {i, afterBreak};
                                }
                            }
                        }
                    }
                    i = rhsEnd;
                    continue;
                }
            }
            i++;
        }
        return null;
    }

    /**
     * Walk the post-rewriter body and strip ``case N: { ... }`` wrapping
     * braces when the body doesn't declare any block-scoped binding
     * (``let`` / ``const`` / ``function`` / ``class``). The body becomes
     * a sequence of statements directly following the case label, which
     * is legal switch-statement shape in JS.
     *
     * Conservative: only strips when the case body has NO ``let``,
     * ``const``, ``function``, or ``class`` token at any depth. Inner
     * ``let v = ...`` inside an inner ``{...}`` block is fine for scope
     * reasons but for safety we keep the wrapping braces if they wrap
     * any inner declaration that the wrapping was actually keeping out
     * of the outer switch scope.
     *
     * Pre-mangler bodies still have whitespace (multi-line case body),
     * so we accept either dense (``case N:{...}``) or spaced
     * (``case N: {\n        ... }\n      ``) forms.
     */
    private static String stripUnneededCaseBraces(String body) {
        // Find each ``case <digits>:`` followed by an optional newline /
        // whitespace and an opening ``{``. If the matching ``}`` is the
        // case-body close (followed by another ``case`` / ``default`` /
        // end-of-switch), and the body has no ``let`` / ``const`` /
        // ``function`` / ``class`` declaration, drop the braces.
        StringBuilder out = new StringBuilder(body.length());
        int i = 0;
        int len = body.length();
        while (i < len) {
            // Skip strings -- preserve verbatim.
            char ch = body.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0) {
                    out.append(body, i, len);
                    return out.toString();
                }
                out.append(body, i, end + 1);
                i = end + 1;
                continue;
            }
            // Look for ``case `` (not preceded by an identifier char).
            if (ch == 'c' && body.startsWith("case", i)
                    && (i == 0 || !isIdentPart(body.charAt(i - 1)))
                    && i + 4 < len && Character.isWhitespace(body.charAt(i + 4))) {
                int p = i + 4;
                while (p < len && Character.isWhitespace(body.charAt(p))) {
                    p++;
                }
                int numStart = p;
                while (p < len && Character.isDigit(body.charAt(p))) {
                    p++;
                }
                if (p == numStart) {
                    out.append(ch);
                    i++;
                    continue;
                }
                while (p < len && Character.isWhitespace(body.charAt(p))) {
                    p++;
                }
                if (p >= len || body.charAt(p) != ':') {
                    out.append(ch);
                    i++;
                    continue;
                }
                // We have ``case <digits> :``. Look for the body's ``{``.
                int afterColon = p + 1;
                int q = afterColon;
                while (q < len && Character.isWhitespace(body.charAt(q))) {
                    q++;
                }
                if (q >= len || body.charAt(q) != '{') {
                    // Bare label -- emit verbatim.
                    out.append(body, i, afterColon);
                    i = afterColon;
                    continue;
                }
                int closeBrace = matchBrace(body, q);
                if (closeBrace < 0) {
                    out.append(body, i, afterColon);
                    i = afterColon;
                    continue;
                }
                String caseBody = body.substring(q + 1, closeBrace);
                if (caseBodyHasBlockDeclaration(caseBody)) {
                    out.append(body, i, closeBrace + 1);
                    i = closeBrace + 1;
                    continue;
                }
                // Strip the wrapping ``{`` and ``}``. Emit
                // ``case <N>:`` then the inner body.
                out.append(body, i, afterColon);
                out.append(' ');
                out.append(caseBody);
                i = closeBrace + 1;
                continue;
            }
            out.append(ch);
            i++;
        }
        return out.toString();
    }

    /**
     * Scan the case body text for a top-level ``let`` / ``const`` /
     * ``function`` / ``class`` token. ``let`` inside an inner ``{...}``
     * block doesn't disqualify the outer braces — JS scope already
     * isolates it via the inner block.
     */
    private static boolean caseBodyHasBlockDeclaration(String body) {
        int braceDepth = 0;
        int parenDepth = 0;
        int bracketDepth = 0;
        int len = body.length();
        for (int i = 0; i < len; i++) {
            char c = body.charAt(i);
            if (c == '"' || c == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0) {
                    return true;
                }
                i = end;
                continue;
            }
            if (c == '{') { braceDepth++; continue; }
            if (c == '}') { braceDepth--; continue; }
            if (c == '(') { parenDepth++; continue; }
            if (c == ')') { parenDepth--; continue; }
            if (c == '[') { bracketDepth++; continue; }
            if (c == ']') { bracketDepth--; continue; }
            if (braceDepth != 0 || parenDepth != 0 || bracketDepth != 0) {
                continue;
            }
            // Top-level only: check for declaration keywords.
            if (c == 'l' && body.startsWith("let", i)
                    && (i == 0 || !isIdentPart(body.charAt(i - 1)))
                    && i + 3 < len && !isIdentPart(body.charAt(i + 3))) {
                return true;
            }
            if (c == 'c' && body.startsWith("const", i)
                    && (i == 0 || !isIdentPart(body.charAt(i - 1)))
                    && i + 5 < len && !isIdentPart(body.charAt(i + 5))) {
                return true;
            }
            if (c == 'c' && body.startsWith("class", i)
                    && (i == 0 || !isIdentPart(body.charAt(i - 1)))
                    && i + 5 < len && !isIdentPart(body.charAt(i + 5))) {
                return true;
            }
            if (c == 'f' && body.startsWith("function", i)
                    && (i == 0 || !isIdentPart(body.charAt(i - 1)))
                    && i + 8 < len && !isIdentPart(body.charAt(i + 8))) {
                return true;
            }
        }
        return false;
    }

    // -----------------------------------------------------------------
    // Register-based rewrite of the switch+pc interpreter body.
    //
    // The straight-line emitter (appendStraightLineMethodBody) already
    // uses named ``s0, s1, ...`` registers because it has a static
    // depth tracker. Methods that branch fall back to the dynamic ``S``
    // array; this pass moves those onto registers too by computing
    // entry depths via forward propagation across cases (the JVM
    // verifier guarantees uniqueness, so propagation either succeeds
    // cleanly or we bail).
    //
    // Bail conditions:
    //  * try/catch -- ``_E(__cn1TryCatch, pc, err, S)`` reads the live
    //    array to push the exception into slot 0 of the catch frame.
    //  * Couldn't find the ``let S = [];`` / ``switch (pc) {`` shape.
    //  * ``S`` escapes the switch in a context other than push/pop/peek
    //    (e.g., passed to a runtime helper that takes the array).
    //  * Verifier disagreement (two paths converge on a case at
    //    different depths) or stack underflow during simulation.
    // -----------------------------------------------------------------
    private static String rewriteStackToRegisters(String body) {
        // Kill-switch for the register rewrite. Set
        // ``-Dparparvm.js.regs.off=1`` to skip the pass entirely; useful
        // for bisecting failures and measuring the pass's contribution
        // independent of other peephole work.
        if (System.getProperty("parparvm.js.regs.off") != null) {
            return body;
        }
        if (body.indexOf("__cn1TryCatch") >= 0) {
            return body;
        }
        // ``S`` must only appear as ``S.p(``, ``S.q()``, ``S.t()`` or
        // in the ``let S = [];`` / ``let S=[];`` initializer. Anything
        // else (``S.length``, ``S[idx]``, ``foo(S)``) means we'd
        // mistranslate the body.
        if (containsForeignStackUse(body)) {
            return body;
        }
        int letSIdx;
        int letSLen;
        int probe = body.indexOf("let S = [];");
        if (probe >= 0) {
            letSIdx = probe;
            letSLen = "let S = [];".length();
        } else {
            probe = body.indexOf("let S=[];");
            if (probe < 0) {
                return body;
            }
            letSIdx = probe;
            letSLen = "let S=[];".length();
        }
        int swKw = body.indexOf("switch", letSIdx);
        if (swKw < 0) {
            return body;
        }
        int swOpen = body.indexOf('{', swKw);
        if (swOpen < 0) {
            return body;
        }
        int swClose = matchBrace(body, swOpen);
        if (swClose < 0) {
            return body;
        }
        List<int[]> cases = parseCases(body, swOpen + 1, swClose);
        if (cases == null || cases.isEmpty()) {
            return body;
        }
        Map<Integer, Integer> labelToIdx = new HashMap<Integer, Integer>();
        for (int i = 0; i < cases.size(); i++) {
            labelToIdx.put(cases.get(i)[0], i);
        }
        Integer caseZeroIdx = labelToIdx.get(0);
        if (caseZeroIdx == null) {
            return body;
        }
        int n = cases.size();
        int[] entryDepths = new int[n];
        java.util.Arrays.fill(entryDepths, -1);
        entryDepths[caseZeroIdx] = 0;
        // Per-case analysis is pure (deterministic given the body
        // text), so cache the result so the fixed-point loop doesn't
        // re-walk every case body each iteration.
        CaseAnalysis[] analyses = new CaseAnalysis[n];
        // Iteratively propagate entry depths to fixed point.
        boolean changed;
        int iter = 0;
        do {
            changed = false;
            if (iter++ > 200) {
                return body;
            }
            for (int i = 0; i < n; i++) {
                if (entryDepths[i] < 0) {
                    continue;
                }
                if (analyses[i] == null) {
                    int[] c = cases.get(i);
                    CaseAnalysis a = analyzeCase(body, c[1], c[2], entryDepths[i]);
                    if (a == null) {
                        return body;
                    }
                    analyses[i] = a;
                } else if (analyses[i].entryDepth != entryDepths[i]) {
                    int[] c = cases.get(i);
                    CaseAnalysis a = analyzeCase(body, c[1], c[2], entryDepths[i]);
                    if (a == null) {
                        return body;
                    }
                    analyses[i] = a;
                }
                CaseAnalysis a = analyses[i];
                for (int j = 0; j < a.branchCount; j++) {
                    int target = a.branchTargets[j];
                    int depth = a.branchDepths[j];
                    Integer tgtIdx = labelToIdx.get(target);
                    if (tgtIdx == null) {
                        // Branch target has no matching ``case`` label
                        // in the parsed switch body. The translator can
                        // emit ``{ pc=N; break; }`` blocks pointing at
                        // pruned/never-emitted PCs (e.g., a dangling
                        // continuation after a return) — at runtime
                        // these fall through to ``default:return``.
                        // Skip recording; do NOT bail on the whole
                        // method.
                        continue;
                    }
                    if (entryDepths[tgtIdx] < 0) {
                        entryDepths[tgtIdx] = depth;
                        changed = true;
                    } else if (entryDepths[tgtIdx] != depth) {
                        return body;
                    }
                }
                if (a.fallsThrough && i + 1 < n) {
                    int next = i + 1;
                    if (entryDepths[next] < 0) {
                        entryDepths[next] = a.exitDepth;
                        changed = true;
                    } else if (entryDepths[next] != a.exitDepth) {
                        return body;
                    }
                }
            }
        } while (changed);
        // Safety: every case in the parsed list MUST have a known entry
        // depth. If any case wasn't reached by propagation, leaving its
        // body verbatim would break the runtime — the surrounding
        // ``let S = []`` is about to be replaced with named registers,
        // so any ``S.p()`` / ``S.q()`` left inside the unreachable
        // case's body would reference an undefined identifier the
        // first time runtime dispatch lands there. Bail conservatively.
        for (int i = 0; i < n; i++) {
            if (entryDepths[i] < 0) {
                // Only ignore unreachable cases whose body has no S
                // references (e.g., empty bare-case labels) -- those
                // are safe to keep verbatim. Cases with S.p / S.q
                // contents that we never reached force a bail.
                int[] c = cases.get(i);
                if (caseBodyHasStackRef(body, c[1], c[2])) {
                    return body;
                }
            }
        }
        // Rewrite each reachable case body using its computed entry
        // depth. Unreachable cases (still ``-1``) survive verbatim --
        // they can't execute but may carry a label that some emit
        // path references; safer to leave intact than strip.
        StringBuilder out = new StringBuilder(body.length());
        int last = 0;
        int globalMaxSlot = -1;
        for (int i = 0; i < n; i++) {
            int[] c = cases.get(i);
            int bs = c[1];
            int be = c[2];
            out.append(body, last, bs);
            int entry = entryDepths[i];
            if (entry < 0) {
                out.append(body, bs, be);
            } else {
                CaseRewrite r = rewriteCaseBody(body, bs, be, entry);
                if (r == null) {
                    return body;
                }
                out.append(r.text);
                if (r.maxSlot > globalMaxSlot) {
                    globalMaxSlot = r.maxSlot;
                }
            }
            last = be;
        }
        out.append(body, last, body.length());
        String result = out.toString();
        // Replace ``let S = [];`` with ``let s0,s1,...,sN;``. If the
        // method actually never observes a stack slot (e.g., empty
        // method that just returns), drop the declaration entirely.
        StringBuilder regDecl = new StringBuilder();
        if (globalMaxSlot >= 0) {
            regDecl.append("let ");
            for (int i = 0; i <= globalMaxSlot; i++) {
                if (i > 0) {
                    regDecl.append(",");
                }
                regDecl.append("s").append(i);
            }
            regDecl.append(";");
        }
        int idx = result.indexOf("let S = [];");
        int len = "let S = [];".length();
        if (idx < 0) {
            idx = result.indexOf("let S=[];");
            len = "let S=[];".length();
        }
        if (idx >= 0) {
            result = result.substring(0, idx) + regDecl.toString() + result.substring(idx + len);
        }
        return result;
    }

    /**
     * Check whether the case body contains any S.p / S.q / S.t reference
     * that would be broken if the surrounding ``let S = []`` is replaced
     * with named registers but this case body isn't rewritten. Used to
     * decide whether to bail on the rewrite when an "unreachable" case
     * is left verbatim.
     */
    private static boolean caseBodyHasStackRef(String body, int from, int to) {
        for (int i = from; i < to; i++) {
            char ch = body.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0 || end >= to) {
                    return true;
                }
                i = end;
                continue;
            }
            if (ch == 'S' && i + 2 < to && body.charAt(i + 1) == '.') {
                char before = i > 0 ? body.charAt(i - 1) : ' ';
                if (Character.isLetterOrDigit(before) || before == '_' || before == '$') {
                    continue;
                }
                char op = body.charAt(i + 2);
                if (op == 'p' || op == 'q' || op == 't') {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Conservative check: flag any ``S`` reference that isn't ``S.p(``,
     * ``S.q()``, ``S.t()``, or part of the ``let S = []`` initializer.
     * The body is per-method, so ``S`` shouldn't escape to a helper.
     * Returning true forces ``rewriteStackToRegisters`` to bail.
     */
    private static boolean containsForeignStackUse(String body) {
        int len = body.length();
        for (int i = 0; i < len; i++) {
            char ch = body.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0) {
                    return true;
                }
                i = end;
                continue;
            }
            if (ch != 'S') {
                continue;
            }
            char before = i > 0 ? body.charAt(i - 1) : ' ';
            if (Character.isLetterOrDigit(before) || before == '_' || before == '$') {
                continue;
            }
            int j = i + 1;
            char nx = j < len ? body.charAt(j) : ' ';
            if (nx == '.') {
                if (j + 2 < len) {
                    char op = body.charAt(j + 1);
                    char paren = body.charAt(j + 2);
                    if ((op == 'p' || op == 'q' || op == 't') && paren == '(') {
                        // Recognized stack op; advance past ``S.x(``.
                        i = j + 2;
                        continue;
                    }
                }
                // ``S.length``, ``S.foo`` -- foreign use.
                return true;
            }
            if (nx == '[' || nx == '(') {
                // ``S[idx]`` or ``S(args)`` -- foreign use.
                return true;
            }
            if (nx == ' ' || nx == '=') {
                // ``S = ...`` is the initializer; check.
                int k = j;
                while (k < len && body.charAt(k) == ' ') {
                    k++;
                }
                if (k < len && body.charAt(k) == '=') {
                    // ``S = [...]`` initializer is fine, swallow up to
                    // the terminating ``;``.
                    int semi = body.indexOf(';', k);
                    if (semi < 0) {
                        return true;
                    }
                    i = semi;
                    continue;
                }
                return true;
            }
            // Other punctuation following ``S`` (``,`` / ``)`` etc.) is
            // a bare identifier reference -- foreign.
            return true;
        }
        return false;
    }

    /**
     * Like {@link #findStatementEnd} but only stops at ``;`` / ``}`` /
     * ``)`` -- not at top-level ``,``. Used for return/throw expression
     * bodies where the comma operator is part of the expression, not a
     * statement terminator. Returns the index of the stopping char, or
     * {@code to} if we ran off the end without finding one.
     */
    private static int findExpressionStatementEnd(String body, int from, int to) {
        int parenDepth = 0;
        int braceDepth = 0;
        int bracketDepth = 0;
        for (int i = from; i < to; i++) {
            char ch = body.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0 || end >= to) {
                    return -1;
                }
                i = end;
                continue;
            }
            if (ch == '(') {
                parenDepth++;
            } else if (ch == ')') {
                if (parenDepth == 0) {
                    return i;
                }
                parenDepth--;
            } else if (ch == '{') {
                braceDepth++;
            } else if (ch == '}') {
                if (braceDepth == 0) {
                    return i;
                }
                braceDepth--;
            } else if (ch == '[') {
                bracketDepth++;
            } else if (ch == ']') {
                bracketDepth--;
            } else if (ch == ';' && parenDepth == 0 && braceDepth == 0 && bracketDepth == 0) {
                return i;
            }
        }
        return to;
    }

    /**
     * Walk the per-method body and strip ``{ <assign>; break; }`` blocks
     * that follow an unconditional ``return`` or ``throw``. The block's
     * contents are statically unreachable -- JavaC inserts these synthetic
     * GOTO tails at the end of switch-case bodies that return -- so the
     * trailing brace block ships dead bytes AND inflates the pc-reference
     * count for the target label, blocking later case-merge / fold passes
     * from collapsing chains whose only "live" reference is the dead one.
     *
     * Conservative: only strips a single balanced ``{...}`` block whose
     * contents are exactly ``<ident> = <expr>; break;``. Anything more
     * complex (function calls, multiple statements, control flow inside
     * the block) is left untouched.
     */
    private static String stripDeadCodeAfterTerminator(String body) {
        int len = body.length();
        if (len == 0) {
            return body;
        }
        StringBuilder out = new StringBuilder(len);
        int i = 0;
        while (i < len) {
            char ch = body.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0) {
                    out.append(body, i, len);
                    return out.toString();
                }
                out.append(body, i, end + 1);
                i = end + 1;
                continue;
            }
            int kwLen = 0;
            if (ch == 'r' && body.startsWith("return", i)
                    && (i == 0 || !isIdentPart(body.charAt(i - 1)))
                    && (i + 6 >= len || !isIdentPart(body.charAt(i + 6)))) {
                kwLen = 6;
            } else if (ch == 't' && body.startsWith("throw", i)
                    && (i == 0 || !isIdentPart(body.charAt(i - 1)))
                    && (i + 5 >= len || !isIdentPart(body.charAt(i + 5)))) {
                kwLen = 5;
            }
            if (kwLen == 0) {
                out.append(ch);
                i++;
                continue;
            }
            // Emit the keyword.
            out.append(body, i, i + kwLen);
            i += kwLen;
            // Find the end of the return/throw statement. We need
            // ``findReturnStatementEnd`` (not ``findStatementEnd``)
            // because the return expression frequently uses the comma
            // operator (``return a = X, b = Y, c;``) and the generic
            // ``findStatementEnd`` stops at the first top-level ``,``,
            // which would slice the return expression apart and leave
            // the rest in place. The return statement is terminated by
            // ``;``, ``}``, ``)``, or end-of-input; any other terminator
            // (none of these) means we can't safely strip.
            int stmtEnd = findExpressionStatementEnd(body, i, len);
            if (stmtEnd < 0 || stmtEnd >= len) {
                out.append(body, i, len);
                return out.toString();
            }
            // Emit the statement body (including the terminator char).
            out.append(body, i, stmtEnd + 1);
            i = stmtEnd + 1;
            if (body.charAt(stmtEnd) != ';') {
                continue;
            }
            // Peek past whitespace for an opening ``{``.
            int peek = i;
            while (peek < len && Character.isWhitespace(body.charAt(peek))) {
                peek++;
            }
            if (peek >= len || body.charAt(peek) != '{') {
                continue;
            }
            int closeBrace = matchBrace(body, peek);
            if (closeBrace < 0 || closeBrace >= len) {
                continue;
            }
            String inner = body.substring(peek + 1, closeBrace);
            if (!isDeadPcBumpBlock(inner)) {
                continue;
            }
            // Skip the dead block (and any whitespace leading up to it).
            i = closeBrace + 1;
        }
        return out.toString();
    }

    /**
     * True when ``inner`` (the trimmed-ish contents of a ``{...}`` block)
     * consists of exactly one assignment statement followed by a
     * ``break;``. Used by {@link #stripDeadCodeAfterTerminator} to gate
     * which trailing blocks are safe to drop.
     */
    private static boolean isDeadPcBumpBlock(String inner) {
        int len = inner.length();
        int i = 0;
        while (i < len && Character.isWhitespace(inner.charAt(i))) {
            i++;
        }
        // Expect an identifier (the assignment LHS).
        int identStart = i;
        while (i < len && isIdentPart(inner.charAt(i))) {
            i++;
        }
        if (i == identStart) {
            return false;
        }
        while (i < len && Character.isWhitespace(inner.charAt(i))) {
            i++;
        }
        if (i >= len || inner.charAt(i) != '=') {
            return false;
        }
        // Avoid ``==`` / ``=>``.
        if (i + 1 < len && (inner.charAt(i + 1) == '=' || inner.charAt(i + 1) == '>')) {
            return false;
        }
        // Find the assignment terminator (top-level ``;``).
        int rhsEnd = findStatementEnd(inner, i + 1, len);
        if (rhsEnd < 0 || rhsEnd >= len || inner.charAt(rhsEnd) != ';') {
            return false;
        }
        int p = rhsEnd + 1;
        while (p < len && Character.isWhitespace(inner.charAt(p))) {
            p++;
        }
        if (!inner.startsWith("break", p)) {
            return false;
        }
        int afterBreak = p + 5;
        if (afterBreak < len && isIdentPart(inner.charAt(afterBreak))) {
            // ``breakX`` is not ``break``.
            return false;
        }
        while (afterBreak < len && Character.isWhitespace(inner.charAt(afterBreak))) {
            afterBreak++;
        }
        if (afterBreak < len && inner.charAt(afterBreak) == ';') {
            afterBreak++;
        }
        while (afterBreak < len && Character.isWhitespace(inner.charAt(afterBreak))) {
            afterBreak++;
        }
        return afterBreak == len;
    }

    /**
     * Find matching ``}`` for the ``{`` at ``open``. Tracks string
     * literals so braces inside ``"...\}..."`` don't confuse us. Returns
     * the matching ``}`` index, or -1 if mismatched.
     */
    private static int matchBrace(String body, int open) {
        int depth = 0;
        int len = body.length();
        for (int i = open; i < len; i++) {
            char ch = body.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0) {
                    return -1;
                }
                i = end;
                continue;
            }
            if (ch == '{') {
                depth++;
            } else if (ch == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    /**
     * Skip past a JS string literal starting at ``start`` (``"``/``'``).
     * Returns the index of the closing quote, or -1 if unterminated.
     * Handles backslash escapes.
     */
    private static int skipStringLiteral(String body, int start) {
        char quote = body.charAt(start);
        int len = body.length();
        int i = start + 1;
        while (i < len) {
            char ch = body.charAt(i);
            if (ch == '\\') {
                i += 2;
                continue;
            }
            if (ch == quote) {
                return i;
            }
            i++;
        }
        return -1;
    }

    /**
     * Parse case labels inside a switch body. Returns a list of
     * ``[label, bodyStart, bodyEnd]`` triples in textual order. The body
     * range ``[bodyStart, bodyEnd)`` is the executable region for the
     * case -- for ``case N: {...}`` it's ``{...}`` inclusive; for a bare
     * ``case N:`` (line-number marker) the range is empty (start == end).
     * Returns null if anything looks malformed (e.g., a ``default``
     * label whose body would shift positions).
     */
    private static List<int[]> parseCases(String body, int from, int to) {
        List<int[]> result = new ArrayList<int[]>();
        int i = from;
        while (i < to) {
            // Skip whitespace.
            while (i < to && Character.isWhitespace(body.charAt(i))) {
                i++;
            }
            if (i >= to) {
                break;
            }
            if (body.charAt(i) == '}') {
                break;
            }
            // Expect ``case <digits> :``.
            if (body.startsWith("case", i)) {
                int caseLabelStart = i;
                int p = i + 4;
                while (p < to && Character.isWhitespace(body.charAt(p))) {
                    p++;
                }
                int numStart = p;
                while (p < to && Character.isDigit(body.charAt(p))) {
                    p++;
                }
                if (p == numStart) {
                    return null;
                }
                int label;
                try {
                    label = Integer.parseInt(body.substring(numStart, p));
                } catch (NumberFormatException ex) {
                    return null;
                }
                while (p < to && Character.isWhitespace(body.charAt(p))) {
                    p++;
                }
                if (p >= to || body.charAt(p) != ':') {
                    return null;
                }
                p++;
                // Skip whitespace after `:`.
                int afterColon = p;
                while (p < to && Character.isWhitespace(body.charAt(p))) {
                    p++;
                }
                if (p < to && body.charAt(p) == '{') {
                    // The translator may emit ``case N: { body1 } { body2 }``
                    // shapes when consecutive instructions each open their
                    // own block but neither sets pc / breaks. Treat all
                    // dangling ``{...}`` blocks following this case label
                    // (until the next ``case`` / ``default`` / end-of-
                    // switch) as part of this case's body.
                    int closeBrace = matchBrace(body, p);
                    if (closeBrace < 0 || closeBrace > to) {
                        return null;
                    }
                    int bodyEnd = closeBrace + 1;
                    int q = bodyEnd;
                    while (q < to) {
                        while (q < to && Character.isWhitespace(body.charAt(q))) {
                            q++;
                        }
                        if (q >= to) {
                            break;
                        }
                        if (body.charAt(q) == '{') {
                            int innerClose = matchBrace(body, q);
                            if (innerClose < 0 || innerClose > to) {
                                return null;
                            }
                            bodyEnd = innerClose + 1;
                            q = bodyEnd;
                            continue;
                        }
                        // ``case`` / ``default`` / ``}`` — stop extending.
                        break;
                    }
                    result.add(new int[] {label, p, bodyEnd, caseLabelStart});
                    i = bodyEnd;
                } else if (p < to && (body.startsWith("case", p) || body.startsWith("default", p))) {
                    // Bare ``case N:`` immediately followed by another
                    // case label or default — empty body, fall-through.
                    result.add(new int[] {label, afterColon, afterColon, caseLabelStart});
                    i = afterColon;
                } else {
                    // Post-brace-strip: ``case N: STMTS`` (no surrounding
                    // braces). The body extends until the next ``case``
                    // / ``default`` / closing ``}``. Track paren / brace
                    // / bracket / string nesting so we don't trip on
                    // ``case`` keywords appearing inside string literals
                    // or nested blocks.
                    int bodyEnd = findUnbracedCaseEnd(body, afterColon, to);
                    result.add(new int[] {label, afterColon, bodyEnd, caseLabelStart});
                    i = bodyEnd;
                }
                continue;
            }
            if (body.startsWith("default", i)) {
                // ``default:return}`` or similar -- end of meaningful
                // body. We don't rewrite default arms; stop here.
                break;
            }
            return null;
        }
        return result;
    }

    /**
     * Find where an unbraced case body ends — at the next ``case`` /
     * ``default`` keyword at top level, or at the closing ``}`` of the
     * surrounding switch. Tracks paren / brace / bracket / string
     * nesting so a ``case`` keyword nested inside (e.g.) an inner
     * switch isn't mistaken for the outer-case end marker.
     */
    private static int findUnbracedCaseEnd(String body, int from, int to) {
        int parenDepth = 0;
        int braceDepth = 0;
        int bracketDepth = 0;
        int i = from;
        while (i < to) {
            char ch = body.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0 || end >= to) {
                    return to;
                }
                i = end + 1;
                continue;
            }
            if (ch == '(') { parenDepth++; i++; continue; }
            if (ch == ')') { parenDepth--; i++; continue; }
            if (ch == '{') { braceDepth++; i++; continue; }
            if (ch == '}') { braceDepth--; i++; continue; }
            if (ch == '[') { bracketDepth++; i++; continue; }
            if (ch == ']') { bracketDepth--; i++; continue; }
            if (parenDepth == 0 && braceDepth == 0 && bracketDepth == 0) {
                if (ch == 'c' && body.startsWith("case", i)
                        && (i == 0 || !isIdentPart(body.charAt(i - 1)))
                        && i + 4 < to
                        && (Character.isWhitespace(body.charAt(i + 4))
                                || Character.isDigit(body.charAt(i + 4)))) {
                    return i;
                }
                if (ch == 'd' && body.startsWith("default", i)
                        && (i == 0 || !isIdentPart(body.charAt(i - 1)))
                        && i + 7 < to && !isIdentPart(body.charAt(i + 7))) {
                    return i;
                }
            }
            i++;
        }
        return to;
    }

    /**
     * Holds the per-case analysis result: max slot referenced, the exit
     * stack depth (when the case falls through to the next), and the
     * branch table (each ``pc=N;break`` records a target label and the
     * stack depth at that point).
     */
    private static final class CaseAnalysis {
        int entryDepth;
        int exitDepth;
        boolean fallsThrough;
        int maxSlot;
        int branchCount;
        int[] branchTargets;
        int[] branchDepths;
    }

    private static final class CaseRewrite {
        String text;
        int maxSlot;
    }

    /**
     * Walk a case body, simulating stack push/pop/peek operations to
     * compute exit depth and branch-target depths. Returns null on bail
     * conditions: stack underflow, malformed S.p arglist, or anything
     * we can't parse cleanly. Verifies parens balance and ignores
     * occurrences inside string literals.
     */
    private static CaseAnalysis analyzeCase(String body, int from, int to, int entryDepth) {
        CaseAnalysis a = new CaseAnalysis();
        a.entryDepth = entryDepth;
        a.maxSlot = entryDepth - 1; // before this case, slots 0..entry-1 already in use
        a.branchTargets = new int[8];
        a.branchDepths = new int[8];
        a.branchCount = 0;
        int[] depthHolder = new int[] {entryDepth};
        int[] maxSlotHolder = new int[] {a.maxSlot};
        boolean[] terminatesHolder = new boolean[] {false};
        if (!walkSimulate(body, from, to, depthHolder, maxSlotHolder, a, terminatesHolder)) {
            return null;
        }
        a.maxSlot = maxSlotHolder[0];
        a.exitDepth = depthHolder[0];
        a.fallsThrough = !terminatesHolder[0];
        return a;
    }

    /**
     * Walk-and-simulate worker shared by analyzeCase. Returns false on
     * bail. Mutates depthHolder[0] / maxSlotHolder[0] / terminatesHolder[0]
     * and appends branches to the analysis.
     */
    private static boolean walkSimulate(String body, int from, int to, int[] depthHolder,
            int[] maxSlotHolder, CaseAnalysis a, boolean[] terminatesHolder) {
        int i = from;
        while (i < to) {
            char ch = body.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0 || end >= to) {
                    return false;
                }
                i = end + 1;
                continue;
            }
            // Detect ``S.p(`` / ``S.q()`` / ``S.t()`` (S preceded by
            // non-identifier char so we don't match ``cn1Frame``-style
            // suffixes).
            if (ch == 'S' && i + 2 < to && body.charAt(i + 1) == '.') {
                char before = i > 0 ? body.charAt(i - 1) : ' ';
                if (!Character.isLetterOrDigit(before) && before != '_' && before != '$') {
                    char op = body.charAt(i + 2);
                    if (op == 'p' && i + 3 < to && body.charAt(i + 3) == '(') {
                        // S.p(EXPR1, EXPR2, ...) -- each top-level comma
                        // separates an argument; each argument pushes
                        // one slot.
                        int closeParen = matchPushParen(body, i + 3, to);
                        if (closeParen < 0) {
                            return false;
                        }
                        int argStart = i + 4;
                        int p = argStart;
                        int parenDepth = 0;
                        while (p < closeParen) {
                            char c2 = body.charAt(p);
                            if (c2 == '"' || c2 == '\'') {
                                int e = skipStringLiteral(body, p);
                                if (e < 0 || e >= closeParen) {
                                    return false;
                                }
                                p = e + 1;
                                continue;
                            }
                            if (c2 == '(') {
                                parenDepth++;
                                p++;
                                continue;
                            }
                            if (c2 == ')') {
                                parenDepth--;
                                p++;
                                continue;
                            }
                            if (c2 == ',' && parenDepth == 0) {
                                // Process argStart..p as one push expr.
                                if (!walkSimulate(body, argStart, p, depthHolder, maxSlotHolder, a, terminatesHolder)) {
                                    return false;
                                }
                                int slot = depthHolder[0];
                                if (slot > maxSlotHolder[0]) {
                                    maxSlotHolder[0] = slot;
                                }
                                depthHolder[0]++;
                                argStart = p + 1;
                                p = argStart;
                                continue;
                            }
                            // S.p / S.q / S.t inside the arg expression
                            // are handled by the recursive walkSimulate.
                            p++;
                        }
                        // Last arg (or only arg).
                        if (argStart < closeParen) {
                            if (!walkSimulate(body, argStart, closeParen, depthHolder, maxSlotHolder, a, terminatesHolder)) {
                                return false;
                            }
                            int slot = depthHolder[0];
                            if (slot > maxSlotHolder[0]) {
                                maxSlotHolder[0] = slot;
                            }
                            depthHolder[0]++;
                        }
                        i = closeParen + 1;
                        continue;
                    }
                    if (op == 'q' && i + 4 < to && body.charAt(i + 3) == '(' && body.charAt(i + 4) == ')') {
                        if (depthHolder[0] <= 0) {
                            return false;
                        }
                        depthHolder[0]--;
                        i += 5;
                        continue;
                    }
                    if (op == 't' && i + 4 < to && body.charAt(i + 3) == '(' && body.charAt(i + 4) == ')') {
                        if (depthHolder[0] <= 0) {
                            return false;
                        }
                        // Peek doesn't change depth; slot used = depth-1
                        int slot = depthHolder[0] - 1;
                        if (slot > maxSlotHolder[0]) {
                            maxSlotHolder[0] = slot;
                        }
                        i += 5;
                        continue;
                    }
                }
            }
            // ``pc = N`` followed by ``;break`` records a branch.
            if (ch == 'p' && i + 1 < to && body.charAt(i + 1) == 'c'
                    && (i == 0 || !isIdentPart(body.charAt(i - 1)))) {
                int p = i + 2;
                while (p < to && Character.isWhitespace(body.charAt(p))) {
                    p++;
                }
                if (p < to && body.charAt(p) == '=') {
                    // It's a ``pc=`` assignment. Scan for the rhs and
                    // determine if it's literal-N (then branch) or
                    // ternary/expr (which also resolves to N at run
                    // time but contains S.q operations we still need
                    // to simulate). Walk the expression up to the
                    // terminator (`;` or end of statement) and record
                    // any literal targets we can statically derive.
                    p++;
                    // Walk RHS, accumulating until we hit a top-level
                    // ``;``. Record S.q/S.p effects via recursion.
                    int rhsStart = p;
                    int rhsEnd = findStatementEnd(body, p, to);
                    if (rhsEnd < 0) {
                        return false;
                    }
                    // Simulate stack effects inside RHS first.
                    if (!walkSimulate(body, rhsStart, rhsEnd, depthHolder, maxSlotHolder, a, terminatesHolder)) {
                        return false;
                    }
                    // Extract literal targets from RHS textually.
                    extractBranchTargets(body, rhsStart, rhsEnd, depthHolder[0], a);
                    i = rhsEnd;
                    continue;
                }
            }
            // ``return``, ``throw``: terminating.
            if ((ch == 'r' && body.startsWith("return", i)
                    && (i == 0 || !isIdentPart(body.charAt(i - 1)))
                    && (i + 6 >= to || !isIdentPart(body.charAt(i + 6))))
                    || (ch == 't' && body.startsWith("throw", i)
                            && (i == 0 || !isIdentPart(body.charAt(i - 1)))
                            && (i + 5 >= to || !isIdentPart(body.charAt(i + 5))))) {
                int kwLen = ch == 'r' ? 6 : 5;
                int rhsStart = i + kwLen;
                int rhsEnd = findStatementEnd(body, rhsStart, to);
                if (rhsEnd < 0) {
                    return false;
                }
                if (!walkSimulate(body, rhsStart, rhsEnd, depthHolder, maxSlotHolder, a, terminatesHolder)) {
                    return false;
                }
                terminatesHolder[0] = true;
                i = rhsEnd;
                continue;
            }
            // ``break`` exits the enclosing switch -- no syntactic fall-
            // through to the next case label. (Translated emit only uses
            // ``break`` to terminate ``pc=N;break`` sequences and bare
            // case-body terminators; we never emit nested loops in case
            // bodies, so a top-level ``break`` always means "end of case".)
            if (ch == 'b' && body.startsWith("break", i)
                    && (i == 0 || !isIdentPart(body.charAt(i - 1)))
                    && (i + 5 >= to || !isIdentPart(body.charAt(i + 5)))) {
                terminatesHolder[0] = true;
                i += 5;
                continue;
            }
            // Recurse into nested ``{...}`` blocks (``let v = S.q();``
            // wrapped in a let-scoping block).
            if (ch == '{') {
                int closeBrace = matchBrace(body, i);
                if (closeBrace < 0 || closeBrace >= to) {
                    return false;
                }
                if (!walkSimulate(body, i + 1, closeBrace, depthHolder, maxSlotHolder, a, terminatesHolder)) {
                    return false;
                }
                i = closeBrace + 1;
                continue;
            }
            i++;
        }
        return true;
    }

    /**
     * Find the index of the matching ``)`` for the ``(`` at ``openIdx``.
     * Tracks string literals. Returns the close-paren index, or -1.
     */
    private static int matchPushParen(String body, int openIdx, int to) {
        int depth = 0;
        for (int i = openIdx; i < to; i++) {
            char ch = body.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0 || end >= to) {
                    return -1;
                }
                i = end;
                continue;
            }
            if (ch == '(') {
                depth++;
            } else if (ch == ')') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    /**
     * Find the end of a statement starting at ``from`` -- the matching
     * top-level ``;`` or ``,`` or ``}`` (whichever closes the
     * statement). Tracks paren / brace / bracket / string nesting.
     */
    private static int findStatementEnd(String body, int from, int to) {
        int parenDepth = 0;
        int braceDepth = 0;
        int bracketDepth = 0;
        for (int i = from; i < to; i++) {
            char ch = body.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0 || end >= to) {
                    return -1;
                }
                i = end;
                continue;
            }
            if (ch == '(') {
                parenDepth++;
            } else if (ch == ')') {
                if (parenDepth == 0) {
                    return i;
                }
                parenDepth--;
            } else if (ch == '{') {
                braceDepth++;
            } else if (ch == '}') {
                if (braceDepth == 0) {
                    return i;
                }
                braceDepth--;
            } else if (ch == '[') {
                bracketDepth++;
            } else if (ch == ']') {
                bracketDepth--;
            } else if (ch == ';' && parenDepth == 0 && braceDepth == 0 && bracketDepth == 0) {
                return i;
            } else if (ch == ',' && parenDepth == 0 && braceDepth == 0 && bracketDepth == 0) {
                return i;
            }
        }
        return to;
    }

    /**
     * Pull literal branch targets (``digits``) out of a ``pc = ...``
     * RHS. The translator only emits two shapes:
     *
     *   pc = N                      (single literal target)
     *   pc = COND ? A : B           (ternary with literal A and B)
     *
     * We walk the RHS at TOP LEVEL only -- digit literals nested
     * inside parens (e.g., ``<0``, ``& 31``) are operands of the
     * condition expression, not branch targets. After top-level
     * ``?`` and ``:`` we expect a literal target; otherwise the
     * whole RHS (trimmed) should reduce to a literal.
     */
    private static void extractBranchTargets(String body, int from, int to, int depth, CaseAnalysis a) {
        int parenDepth = 0;
        int braceDepth = 0;
        int bracketDepth = 0;
        boolean expectingTarget = false;
        boolean sawTernaryOp = false;
        int i = from;
        while (i < to) {
            char ch = body.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0 || end >= to) {
                    return;
                }
                i = end + 1;
                continue;
            }
            if (ch == '(') { parenDepth++; i++; continue; }
            if (ch == ')') { parenDepth--; i++; continue; }
            if (ch == '{') { braceDepth++; i++; continue; }
            if (ch == '}') { braceDepth--; i++; continue; }
            if (ch == '[') { bracketDepth++; i++; continue; }
            if (ch == ']') { bracketDepth--; i++; continue; }
            boolean topLevel = parenDepth == 0 && braceDepth == 0 && bracketDepth == 0;
            if (topLevel && (ch == '?' || ch == ':')) {
                expectingTarget = true;
                sawTernaryOp = true;
                i++;
                continue;
            }
            if (topLevel && Character.isWhitespace(ch)) {
                i++;
                continue;
            }
            if (topLevel && expectingTarget && Character.isDigit(ch)
                    && (i == from || !isIdentPart(body.charAt(i - 1)))) {
                int numStart = i;
                while (i < to && Character.isDigit(body.charAt(i))) {
                    i++;
                }
                int label = Integer.parseInt(body.substring(numStart, i));
                addBranch(a, label, depth);
                expectingTarget = false;
                continue;
            }
            if (topLevel) {
                expectingTarget = false;
            }
            i++;
        }
        // Single-target shape: ``pc = N`` (no ternary). Find the only
        // top-level digit literal in the RHS.
        if (!sawTernaryOp) {
            int parenDepth2 = 0;
            int braceDepth2 = 0;
            int bracketDepth2 = 0;
            int j = from;
            while (j < to) {
                char ch = body.charAt(j);
                if (ch == '"' || ch == '\'') {
                    int end = skipStringLiteral(body, j);
                    if (end < 0 || end >= to) {
                        return;
                    }
                    j = end + 1;
                    continue;
                }
                if (ch == '(') { parenDepth2++; j++; continue; }
                if (ch == ')') { parenDepth2--; j++; continue; }
                if (ch == '{') { braceDepth2++; j++; continue; }
                if (ch == '}') { braceDepth2--; j++; continue; }
                if (ch == '[') { bracketDepth2++; j++; continue; }
                if (ch == ']') { bracketDepth2--; j++; continue; }
                boolean topLevel2 = parenDepth2 == 0 && braceDepth2 == 0 && bracketDepth2 == 0;
                if (topLevel2 && Character.isDigit(ch)
                        && (j == from || !isIdentPart(body.charAt(j - 1)))) {
                    int numStart = j;
                    while (j < to && Character.isDigit(body.charAt(j))) {
                        j++;
                    }
                    int label = Integer.parseInt(body.substring(numStart, j));
                    addBranch(a, label, depth);
                    return;
                }
                j++;
            }
        }
    }

    private static void addBranch(CaseAnalysis a, int target, int depth) {
        for (int j = 0; j < a.branchCount; j++) {
            if (a.branchTargets[j] == target) {
                return;
            }
        }
        if (a.branchCount == a.branchTargets.length) {
            int[] nt = new int[a.branchCount * 2];
            int[] nd = new int[a.branchCount * 2];
            System.arraycopy(a.branchTargets, 0, nt, 0, a.branchCount);
            System.arraycopy(a.branchDepths, 0, nd, 0, a.branchCount);
            a.branchTargets = nt;
            a.branchDepths = nd;
        }
        a.branchTargets[a.branchCount] = target;
        a.branchDepths[a.branchCount] = depth;
        a.branchCount++;
    }

    /**
     * Rewrite a case body using the given entry depth. Walks the body
     * char-by-char, replacing S.p(EXPR) with sN=EXPR (where N is
     * computed dynamically) and S.q()/S.t() with sN.
     */
    private static CaseRewrite rewriteCaseBody(String body, int from, int to, int entryDepth) {
        StringBuilder out = new StringBuilder(to - from);
        int[] depthHolder = new int[] {entryDepth};
        int[] maxSlotHolder = new int[] {entryDepth - 1};
        if (!rewriteSpan(body, from, to, depthHolder, maxSlotHolder, out)) {
            return null;
        }
        CaseRewrite r = new CaseRewrite();
        r.text = out.toString();
        r.maxSlot = maxSlotHolder[0];
        return r;
    }

    /**
     * Recursive textual rewrite worker. Mirrors ``walkSimulate`` but
     * emits transformed text. Returns false on bail.
     */
    private static boolean rewriteSpan(String body, int from, int to, int[] depthHolder,
            int[] maxSlotHolder, StringBuilder out) {
        int i = from;
        while (i < to) {
            char ch = body.charAt(i);
            if (ch == '"' || ch == '\'') {
                int end = skipStringLiteral(body, i);
                if (end < 0 || end >= to) {
                    return false;
                }
                out.append(body, i, end + 1);
                i = end + 1;
                continue;
            }
            if (ch == 'S' && i + 2 < to && body.charAt(i + 1) == '.') {
                char before = i > 0 ? body.charAt(i - 1) : ' ';
                if (!Character.isLetterOrDigit(before) && before != '_' && before != '$') {
                    char op = body.charAt(i + 2);
                    if (op == 'p' && i + 3 < to && body.charAt(i + 3) == '(') {
                        int closeParen = matchPushParen(body, i + 3, to);
                        if (closeParen < 0) {
                            return false;
                        }
                        // Split args by top-level commas. For each arg,
                        // emit ``s<depth>=<rewritten arg>;`` (using ``,``
                        // separator so chained pushes inside an
                        // expression stay as a comma-sequence — important
                        // for ``return S.p(X),S.q()`` patterns).
                        int argStart = i + 4;
                        int p = argStart;
                        int parenDepth = 0;
                        boolean firstArg = true;
                        while (p < closeParen) {
                            char c2 = body.charAt(p);
                            if (c2 == '"' || c2 == '\'') {
                                int e = skipStringLiteral(body, p);
                                if (e < 0 || e >= closeParen) {
                                    return false;
                                }
                                p = e + 1;
                                continue;
                            }
                            if (c2 == '(') {
                                parenDepth++;
                                p++;
                                continue;
                            }
                            if (c2 == ')') {
                                parenDepth--;
                                p++;
                                continue;
                            }
                            if (c2 == ',' && parenDepth == 0) {
                                if (!firstArg) {
                                    out.append(',');
                                }
                                if (!emitPushArg(body, argStart, p, depthHolder, maxSlotHolder, out)) {
                                    return false;
                                }
                                firstArg = false;
                                argStart = p + 1;
                                p = argStart;
                                continue;
                            }
                            p++;
                        }
                        // Last arg (or only arg).
                        if (argStart < closeParen) {
                            if (!firstArg) {
                                out.append(',');
                            }
                            if (!emitPushArg(body, argStart, closeParen, depthHolder, maxSlotHolder, out)) {
                                return false;
                            }
                        }
                        i = closeParen + 1;
                        continue;
                    }
                    if (op == 'q' && i + 4 < to && body.charAt(i + 3) == '(' && body.charAt(i + 4) == ')') {
                        if (depthHolder[0] <= 0) {
                            return false;
                        }
                        depthHolder[0]--;
                        out.append('s').append(depthHolder[0]);
                        i += 5;
                        continue;
                    }
                    if (op == 't' && i + 4 < to && body.charAt(i + 3) == '(' && body.charAt(i + 4) == ')') {
                        if (depthHolder[0] <= 0) {
                            return false;
                        }
                        int slot = depthHolder[0] - 1;
                        if (slot > maxSlotHolder[0]) {
                            maxSlotHolder[0] = slot;
                        }
                        out.append('s').append(slot);
                        i += 5;
                        continue;
                    }
                }
            }
            if (ch == '{') {
                int closeBrace = matchBrace(body, i);
                if (closeBrace < 0 || closeBrace >= to) {
                    return false;
                }
                out.append('{');
                if (!rewriteSpan(body, i + 1, closeBrace, depthHolder, maxSlotHolder, out)) {
                    return false;
                }
                out.append('}');
                i = closeBrace + 1;
                continue;
            }
            out.append(ch);
            i++;
        }
        return true;
    }

    /**
     * Emit one push-argument expression: rewrite the RHS recursively
     * (so any nested S.q shows up inline with the right slot index)
     * and then append ``s<depth>=<rhs>``, advancing depth.
     */
    private static boolean emitPushArg(String body, int from, int to, int[] depthHolder,
            int[] maxSlotHolder, StringBuilder out) {
        StringBuilder rhs = new StringBuilder(to - from);
        if (!rewriteSpan(body, from, to, depthHolder, maxSlotHolder, rhs)) {
            return false;
        }
        int slot = depthHolder[0];
        if (slot > maxSlotHolder[0]) {
            maxSlotHolder[0] = slot;
        }
        out.append('s').append(slot).append('=').append(rhs);
        depthHolder[0]++;
        return true;
    }
    /// The JavaScript expression for a long constant, in the runtime's canonical form
    /// (see the long section of parparvm_runtime.js): a plain number literal when the
    /// value is a safe integer, which is what the runtime's own helpers return for it,
    /// and an _Llit(lowInt, highInt) record otherwise. Emitting _Llit for every
    /// constant cost a call per evaluation, inside loops included. A negative number
    /// is parenthesized so it cannot merge with an operator it is spliced after.
    static String javascriptLongLiteral(long value) {
        final long maxSafe = 9007199254740991L;
        if (value >= -maxSafe && value <= maxSafe) {
            return value < 0 ? "(" + value + ")" : Long.toString(value);
        }
        return "_Llit(" + ((int) value) + ", " + ((int) (value >>> 32)) + ")";
    }

    /// Classes a translated ``new`` allocates through a per-class allocation function
    /// (see newObjectExpression), in first-use order; appendAllocationFunctions emits them.
    static final java.util.LinkedHashSet<String> ALLOCATION_FUNCTION_CLASSES = new java.util.LinkedHashSet<String>();

    /// Field property names written as bare object-literal keys by the allocation
    /// functions. JavascriptBundleWriter.minifyGeneratedIdentifiers renames whole tokens,
    /// so one of these that happened to spell a generated function name (a field
    /// ``done`` beside a method ``void done()``) would be renamed with it; it excludes them.
    static final java.util.Set<String> ALLOCATION_FUNCTION_KEYS = new java.util.HashSet<String>();

    static void resetAllocationFunctions() {
        ALLOCATION_FUNCTION_CLASSES.clear();
        ALLOCATION_FUNCTION_KEYS.clear();
    }

    /// The expression a translated ``new typeName`` allocates with.
    ///
    /// jvm.newObject builds an object by walking a cached field list and assigning each
    /// default through a computed key. V8 cannot see through that: the allocation is a
    /// call it will not inline and the stores are keyed, so every ``new`` in a loop
    /// allocates for real. Measured in node on the valueEscape shape (allocate, read two
    /// fields, drop), 8M iterations: 220-250ms through the generic path, 14ms for a
    /// function returning a literal with the field names as literal keys -- V8 inlines it
    /// and removes the allocation, as it does for dart2js's own output -- and ~80ms with
    /// the same keys computed.
    ///
    /// So a class gets its own allocation function returning exactly that literal. Not
    /// for a Throwable, whose construction has to capture the stack (jvm.newObject does);
    /// not for an abstract class or an interface, which bytecode cannot instantiate; not
    /// when any class on the chain is unknown here, since the field list would be
    /// incomplete; and not under -Dparparvm.js.manglefields=1, which renames field names
    /// only where they appear as quoted strings. The class-initialization guard the NEW
    /// site already emits (appendStraightLineEnsureClassInitialized) is what runs a
    /// static initializer; newObject's own check only mattered for a class without one.
    static String newObjectExpression(String typeName, Instruction site) {
        java.util.Set<Instruction> loopSites = currentLoopNewSites;
        boolean hot = BOXED_TYPES.contains(typeName) || (loopSites != null && loopSites.contains(site));
        if (!hot || !allocationFunctionEligible(typeName)) {
            return "_O(\"" + typeName + "\")";
        }
        ALLOCATION_FUNCTION_CLASSES.add(typeName);
        return allocationFunctionName(typeName) + "()";
    }

    /// The NEW, array load and array store instructions of the method being emitted that sit
    /// inside a loop -- between a
    /// backward branch and its target -- or null. Only those get an allocation function.
    /// The function's win is V8 removing, or at least cheaply building, an allocation it
    /// sees many times; a ``new`` that runs once per call -- a listener, a UI component, a
    /// lambda -- gains nothing from it, and on the transpiled Flutter gallery giving every
    /// ``new`` one cost ~1MB of executable code (2,979 functions). An allocation reached
    /// from a loop only through a call (Integer.valueOf's ``new Integer``) is not
    /// covered; that is the price of keeping the bundle size.
    private static java.util.Set<Instruction> currentLoopNewSites;

    /// True when evaluating every argument can neither throw nor have an effect -- local
    /// reads and literals -- so a null check may run before them without changing what
    /// a program can observe.
    private static boolean argsArePure(String[] args) {
        for (int i = 0; i < args.length; i++) {
            if (!StraightLineContext.isDeferrable(args[i]) && !isStackSlotName(args[i])) {
                return false;
            }
        }
        return true;
    }

    /// A local, a stack slot or a literal: re-reading it costs nothing and cannot throw.
    private static boolean isPureOperand(String expr) {
        return StraightLineContext.isDeferrable(expr) || isStackSlotName(expr);
    }

    private static boolean isStackSlotName(String expr) {
        if (expr == null || expr.length() < 2 || expr.charAt(0) != 's') {
            return false;
        }
        for (int i = 1; i < expr.length(); i++) {
            if (!Character.isDigit(expr.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static final Map<String, Integer> LITERAL_CACHE_SLOTS = new HashMap<String, Integer>();

    /// The `_Lc` index of a string literal read inside a loop: one slot per distinct text.
    private static synchronized int literalCacheSlot(String text) {
        Integer slot = LITERAL_CACHE_SLOTS.get(text);
        if (slot == null) {
            slot = Integer.valueOf(LITERAL_CACHE_SLOTS.size());
            LITERAL_CACHE_SLOTS.put(text, slot);
        }
        return slot.intValue();
    }

    /// Local slots of the method being emitted whose class is known exactly, or null.
    private static Map<Integer, String> currentExactLocals;


    /// The slots every store to which is ``new X(...)`` -- an ASTORE right after the
    /// ``X.<init>`` call -- mapped to X; parameters, whose first value comes from the
    /// caller, never qualify. A virtual call on such a local reaches X's own body however
    /// many overrides the declared type has elsewhere in the program: a ``new HashMap()``
    /// in an application that also has a LinkedHashMap. CHA answers that site with a
    /// lookup by name on every call; this answers it with a direct call.
    ///
    /// The ASTORE must follow the ``<init>`` with nothing between them but line and
    /// variable metadata. A label would mean another path reaches the store, and the value
    /// that path brings is unknown.
    private static Map<Integer, String> exactLocals(BytecodeMethod method, List<Instruction> instructions) {
        if (System.getProperty("parparvm.js.exactlocals.off") != null) {
            return null;
        }
        int firstLocal = method.isStatic() ? 0 : 1;
        for (ByteCodeMethodArg arg : method.getArguments()) {
            char q = arg.getQualifier();
            firstLocal += (q == 'l' || q == 'd') ? 2 : 1;
        }
        Map<Integer, String> exact = null;
        java.util.Set<Integer> rejected = null;
        for (int i = 0; i < instructions.size(); i++) {
            Instruction ins = instructions.get(i);
            if (!(ins instanceof VarOp)) {
                continue;
            }
            int op = ins.getOpcode();
            if (op < Opcodes.ISTORE || op > Opcodes.ASTORE) {
                continue;
            }
            Integer slot = Integer.valueOf(((VarOp) ins).getIndex());
            String type = null;
            if (op == Opcodes.ASTORE && slot.intValue() >= firstLocal) {
                int p = i - 1;
                while (p >= 0 && (instructions.get(p) instanceof LineNumber
                        || instructions.get(p) instanceof LocalVariable)) {
                    p--;
                }
                if (p >= 0 && instructions.get(p) instanceof Invoke) {
                    Invoke init = (Invoke) instructions.get(p);
                    if (init.getOpcode() == Opcodes.INVOKESPECIAL && "<init>".equals(init.getName())) {
                        type = init.getOwner();
                    }
                }
            }
            if (rejected != null && rejected.contains(slot)) {
                continue;
            }
            String known = exact == null ? null : exact.get(slot);
            if (type == null || (known != null && !known.equals(type))) {
                if (rejected == null) {
                    rejected = new HashSet<Integer>();
                }
                rejected.add(slot);
                if (exact != null) {
                    exact.remove(slot);
                }
                continue;
            }
            if (exact == null) {
                exact = new HashMap<Integer, String>();
            }
            exact.put(slot, type);
        }
        return exact == null || exact.isEmpty() ? null : exact;
    }

    /// The exact class of a receiver expression that is a plain local read, or null.
    private static String exactLocalType(String receiver) {
        Map<Integer, String> exact = currentExactLocals;
        if (exact == null || receiver == null || receiver.length() < 2 || receiver.charAt(0) != 'l') {
            return null;
        }
        int slot = 0;
        for (int i = 1; i < receiver.length(); i++) {
            char c = receiver.charAt(i);
            if (c < '0' || c > '9' || i > 6) {
                return null;
            }
            slot = slot * 10 + (c - '0');
        }
        return exact.get(Integer.valueOf(slot));
    }

    /// The boxed types. Their instances are allocated in their own valueOf factories, never
    /// in the loop that autoboxes, so the in-loop rule never sees them -- yet boxing is the
    /// commonest allocation a loop does (hashMapChurn spent 21% of its time building
    /// Integers through jvm.newObject). Eight one-field classes, so the cost is a few hundred
    /// bytes in any bundle.
    private static final java.util.Set<String> BOXED_TYPES = new java.util.HashSet<String>(java.util.Arrays.asList(
            "java_lang_Integer", "java_lang_Long", "java_lang_Double", "java_lang_Float",
            "java_lang_Short", "java_lang_Character", "java_lang_Byte", "java_lang_Boolean"));

    private static java.util.Set<Instruction> loopNewSites(List<Instruction> instructions,
            Map<Label, Integer> labelToIndex) {
        java.util.Set<Instruction> out = java.util.Collections.newSetFromMap(
                new java.util.IdentityHashMap<Instruction, Boolean>());
        if (instructions == null) {
            return out;
        }
        boolean[] inLoop = null;
        for (int i = 0; i < instructions.size(); i++) {
            Instruction in = instructions.get(i);
            java.util.List<Label> targets = new java.util.ArrayList<Label>(2);
            if (in instanceof Jump) {
                targets.add(((Jump) in).getLabel());
            } else if (in instanceof com.codename1.tools.translator.bytecodes.CustomJump) {
                targets.add(((com.codename1.tools.translator.bytecodes.CustomJump) in).getLabel());
            } else if (in instanceof SwitchInstruction) {
                SwitchInstruction sw = (SwitchInstruction) in;
                targets.add(sw.getDefaultLabel());
                if (sw.getLabels() != null) {
                    targets.addAll(java.util.Arrays.asList(sw.getLabels()));
                }
            }
            for (Label target : targets) {
                Integer t = target == null ? null : labelToIndex.get(target);
                if (t != null && t.intValue() <= i) {
                    if (inLoop == null) {
                        inLoop = new boolean[instructions.size()];
                    }
                    for (int k = t.intValue(); k <= i; k++) {
                        inLoop[k] = true;
                    }
                }
            }
        }
        if (inLoop == null) {
            return out;
        }
        for (int i = 0; i < instructions.size(); i++) {
            Instruction in = instructions.get(i);
            if (!inLoop[i]) {
                continue;
            }
            int op = in.getOpcode();
            // NEW for allocation functions; the array loads and stores for the inline
            // bounds test (appendStraightLine's xALOAD / xASTORE), which costs ~30 bytes a
            // site and so is spent only where it repeats.
            if ((in instanceof TypeInstruction && op == Opcodes.NEW)
                    || (in instanceof Ldc && ((Ldc) in).getValue() instanceof String)
                    || (op >= Opcodes.IALOAD && op <= Opcodes.SALOAD)
                    || (op >= Opcodes.IASTORE && op <= Opcodes.SASTORE)) {
                out.add(in);
            }
        }
        return out;
    }

    static String allocationFunctionName(String className) {
        return "cn1_" + className + "___NEW__";
    }

    private static boolean allocationFunctionEligible(String typeName) {
        // An incremental translation (the browser IDE preview, the Playground) is loaded
        // on its own into a running VM and has no bundle tail: appendAllocationFunctions
        // is the bundle writer's alone, so a function named here would be defined nowhere
        // and the loop would fail with "not defined" (JavascriptIncrementalLoopTest).
        if (JavascriptIncremental.isActive()
                || "1".equals(System.getProperty("parparvm.js.manglefields"))
                || System.getProperty("parparvm.js.allocfn.off") != null) {
            return false;
        }
        Map<String, ByteCodeClass> idx = classIndex;
        if (idx == null) {
            return false;
        }
        ByteCodeClass cls = idx.get(typeName);
        if (cls == null || cls.isIsAbstract() || cls.isIsInterface()) {
            return false;
        }
        java.util.Set<String> seen = new java.util.HashSet<String>();
        java.util.Set<String> refs = referencedInstanceFields;
        int fields = 0;
        for (ByteCodeClass c = cls; c != null; ) {
            if (!seen.add(c.getClsName()) || "java_lang_Throwable".equals(c.getClsName())) {
                return false;
            }
            for (ByteCodeField field : c.getFields()) {
                if (!field.isStaticField()
                        && (refs == null || refs.contains(c.getClsName() + "\0" + field.getFieldName()))) {
                    fields++;
                }
            }
            if (fields > ALLOCATION_FUNCTION_MAX_FIELDS) {
                return false;
            }
            String base = c.getBaseClass();
            if (base == null) {
                return true;
            }
            c = idx.get(JavascriptNameUtil.sanitizeClassName(base));
            if (c == null) {
                return false;
            }
        }
        return true;
    }

    /// The widest class that gets an allocation function. A literal lists every
    /// inherited field, so its size grows with the class hierarchy, and the win it buys
    /// -- V8 removing an allocation that never escapes -- is for small value objects in
    /// loops, not a UI component with sixty inherited fields, whose construction is
    /// dominated by its constructor anyway. On the transpiled Flutter gallery, 63 classes
    /// with 64 or more fields were a third of the functions' 1.8MB; nothing measured here
    /// allocates a class wider than eight.
    static final int ALLOCATION_FUNCTION_MAX_FIELDS = 16;

    /// Emits the allocation function of every class newObjectExpression handed out. Runs
    /// after every class has been generated, and its output goes after every class
    /// registration, so each function can capture its classDef once at load. The identity
    /// starts at 0 and is assigned on first use by the runtime's identityHash: see the
    /// note on cn1Ids in parparvm_runtime.js.
    ///
    /// The property order is newObject's -- __class, __classDef, __id, __monitor, then the
    /// instance fields base class first, each class's in declaration order, filtered by the
    /// same field-level RTA the class's ``f:`` list uses -- so an object built by either
    /// path has the same shape. Keys are bare identifiers, each after a comma AND a space:
    /// the bundle writer's string hoisting rewrites a ``,KEY:`` with no space into a
    /// computed ``,[alias]:`` key, which is the slow case measured above.
    static void appendAllocationFunctions(StringBuilder out) {
        if (ALLOCATION_FUNCTION_CLASSES.isEmpty()) {
            return;
        }
        Map<String, ByteCodeClass> idx = classIndex;
        int ordinal = 0;
        for (String className : ALLOCATION_FUNCTION_CLASSES) {
            java.util.List<ByteCodeClass> chain = new java.util.ArrayList<ByteCodeClass>();
            for (ByteCodeClass c = idx.get(className); c != null; ) {
                chain.add(0, c);
                String base = c.getBaseClass();
                c = base == null ? null : idx.get(JavascriptNameUtil.sanitizeClassName(base));
            }
            // Numbered, not named after the class: the name is written twice per class,
            // and a fully qualified one is ~60 bytes the minifier never touches (it only
            // renames cn1_ tokens). $Ad is a prefix nothing else emits.
            String defVar = "$Ad" + Integer.toString(ordinal++, 36);
            out.append("const ").append(defVar).append(" = _Od(\"").append(className).append("\");\n");
            out.append("function ").append(allocationFunctionName(className)).append("(){\n");
            // No __id or __monitor slot: both are added on first use (identityHash,
            // monitorEnter), and two slots on every object cost objectAllocation 14%.
            out.append("return {__class: \"").append(className).append("\", __classDef: ").append(defVar);
            java.util.Set<String> refs = referencedInstanceFields;
            for (ByteCodeClass c : chain) {
                for (ByteCodeField field : c.getFields()) {
                    if (field.isStaticField()) {
                        continue;
                    }
                    String prop = JavascriptNameUtil.fieldProperty(field.getClsName(), field.getFieldName());
                    // A field only the runtime touches (StringBuilder's count, value,
                    // capacity, wide) is still declared: added later, each was a hidden
                    // class transition on every object of the class.
                    if (refs != null && !refs.contains(c.getClsName() + "\0" + field.getFieldName())
                            && !bridgeNamedTokens().contains(prop)) {
                        continue;
                    }
                    ALLOCATION_FUNCTION_KEYS.add(prop);
                    String desc = field.getRuntimeDescriptor();
                    boolean primitive = desc != null && !desc.isEmpty() && isPrimitiveDescriptor(desc);
                    out.append(", ").append(prop).append(": ").append(primitive ? "0" : "null");
                }
            }
            out.append("};\n}\n");
        }
    }

}
