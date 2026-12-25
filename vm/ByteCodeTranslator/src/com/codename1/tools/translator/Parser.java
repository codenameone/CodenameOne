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

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

import com.codename1.tools.translator.classfile.AnnotationVisitor;
import com.codename1.tools.translator.classfile.ClassReader;
import com.codename1.tools.translator.classfile.ClassVisitor;
import com.codename1.tools.translator.classfile.FieldVisitor;
import com.codename1.tools.translator.classfile.Handle;
import com.codename1.tools.translator.classfile.Label;
import com.codename1.tools.translator.classfile.MethodVisitor;
import com.codename1.tools.translator.classfile.Opcodes;
import com.codename1.tools.translator.classfile.Type;
import com.codename1.tools.translator.classfile.tree.AbstractInsnNode;
import com.codename1.tools.translator.classfile.tree.MethodNode;
import com.codename1.tools.translator.classfile.analysis.Analyzer;
import com.codename1.tools.translator.classfile.analysis.BasicInterpreter;
import com.codename1.tools.translator.classfile.analysis.BasicValue;
import com.codename1.tools.translator.classfile.analysis.Frame;
import com.codename1.tools.translator.bytecodes.BasicInstruction;
import com.codename1.tools.translator.bytecodes.Instruction;
import com.codename1.tools.translator.bytecodes.TypeInstruction;
import com.codename1.tools.translator.classfile.tree.JsrInliner;
import com.codename1.tools.translator.bytecodes.Invoke;

import com.codename1.tools.translator.bytecodes.LabelInstruction;

public class Parser extends ClassVisitor {
    private static final String DISABLE_DEBUG_INFO_ANNOTATION = "Lcom/codename1/annotations/DisableDebugInfo;";
    private static final String DISABLE_NULL_AND_ARRAY_BOUNDS_CHECKS_ANNOTATION =
            "Lcom/codename1/annotations/DisableNullChecksAndArrayBoundsChecks;";
    private static final String CONCRETE_ANNOTATION = "Lcom/codename1/annotations/Concrete;";
    private static final String ALLOCATION_ALLOWED_ANNOTATION = "Lcom/codename1/realtime/AllocationAllowed;";
    private static final String STACK_ALLOCATE_ANNOTATION = "Lcom/codename1/annotations/StackAllocate;";
    private static final String FUSED_ANNOTATION = "Lcom/codename1/annotations/Fused;";
    private ByteCodeClass cls;
    private String clsName;
    private static String[] nativeSources;
    private static List<ByteCodeClass> classes = new ArrayList<>();

    /// The closed world, for analyses that must resolve a callee body. An analysis that
    /// cannot find a body must answer conservatively rather than assume anything.
    static List<ByteCodeClass> getClasses() {
        return classes;
    }

    // ---- CLOSED-WORLD DEVIRTUALIZATION -----------------------------------
    // ParparVM compiles a closed world: after dead-code elimination the class
    // list is final, so an INVOKEVIRTUAL whose method has NO reachable override
    // below the static receiver type can be emitted as a DIRECT call to the
    // implementing class's C function -- removing the vtable load + indirect
    // branch AND letting ThinLTO inline it (a vtable-dispatched getter like
    // String.length()/HashMap.size() otherwise stays an opaque call in every
    // hot loop). The subclass index is (re)built lazily whenever the class list
    // changed; emission runs after the list is final.
    private static java.util.Map<String, java.util.List<ByteCodeClass>> cn1SubclassIndex;
    private static int cn1SubclassIndexSize = -1;
    private static int readingClassDepth;

    public static boolean isReadingClass() { return readingClassDepth != 0; }

    private static void cn1EnsureSubclassIndex() {
        if (cn1SubclassIndexSize == classes.size()) {
            return;
        }
        cn1SubclassIndex = new java.util.HashMap<String, java.util.List<ByteCodeClass>>();
        for (ByteCodeClass c : classes) {
            if (c.getBaseClass() != null) {
                String b = c.getBaseClass().replace('/', '_').replace('$', '_').replace('-', '_');
                java.util.List<ByteCodeClass> l = cn1SubclassIndex.get(b);
                if (l == null) {
                    l = new java.util.ArrayList<ByteCodeClass>();
                    cn1SubclassIndex.put(b, l);
                }
                l.add(c);
            }
        }
        cn1SubclassIndexSize = classes.size();
    }

    /**
     * TRUE when nothing live extends {@code clsName}, so an object is an instance of it
     * exactly when its class word IS that class.
     *
     * That distinction is worth a load. The general test reads the class word, then
     * reads classId out of it -- a SECOND load, dependent on the first -- and indexes
     * the type-test bitmap with it. Against a leaf, comparing the class word to the
     * class itself answers the same question with one load and no bitmap. Read beside
     * C2's output for the same test, that dependent load is most of the difference:
     * HotSpot compares the klass word directly because for it the klass IS the
     * identity, while we had been comparing ids.
     *
     * Only meaningful after the cull, because "nothing live extends it" is a statement
     * about the classes that survived. Interfaces are excluded: an interface is never a
     * class word.
     */
    /**
     * TRUE when a value whose static type is {@code clsName} could be a TAGGED immediate.
     *
     * CN1_CLASS_OF is not a field load when tagged values are compiled in: it masks the
     * pointer, tests the tag and selects between a proxy table entry and the object
     * before loading anything -- five instructions, on every virtual dispatch and every
     * class query. That work only ever finds something for a boxed Integer, Long,
     * Double, Float, Character or Short.
     *
     * A virtual thunk for class X only ever receives objects whose class is X or below,
     * so if no taggable class is assignable to X the test cannot fire and the class word
     * can be read straight out of the object. Derived from the hierarchy rather than
     * hardcoded, so a future tagged type is covered by adding it to CN1_TAGGABLE_CLASSES
     * alone.
     */
    public static synchronized boolean canReceiveTagged(String clsName) {
        if (cn1TaggedReachable == null) {
            cn1TaggedReachable = new java.util.HashSet<String>();
            for (String t : CN1_TAGGABLE_CLASSES) {
                cn1TaggedReachable.add(t);
                ByteCodeClass c = getClassObject(t);
                // Every supertype and interface of a taggable class can be the static
                // type of a tagged value: Object, Number, Comparable, Serializable.
                while (c != null) {
                    cn1TaggedReachable.add(c.getClsName());
                    if (c.getBaseInterfaces() != null) {
                        for (String i : c.getBaseInterfaces()) {
                            cn1TaggedReachable.add(i.replace('/', '_').replace('$', '_').replace('-', '_'));
                        }
                    }
                    String base = c.getBaseClass();
                    c = base == null ? null
                            : getClassObject(base.replace('/', '_').replace('$', '_').replace('-', '_'));
                }
            }
            // Belt and braces: a class we could not resolve must not become "safe".
            cn1TaggedReachable.add("java_lang_Object");
        }
        return cn1TaggedReachable.contains(clsName);
    }

    private static java.util.Set<String> cn1TaggedReachable;

    /** Classes a TAGGED immediate reports as its own -- see CN1_TAG_* in cn1_globals.h. */
    private static final java.util.Set<String> CN1_TAGGABLE_CLASSES =
            new java.util.HashSet<String>(java.util.Arrays.asList(
                    "java_lang_Integer", "java_lang_Long", "java_lang_Double",
                    "java_lang_Float", "java_lang_Character", "java_lang_Short"));

    public static synchronized boolean isLeafClass(String clsName) {
        ByteCodeClass c = getClassObject(clsName);
        if (c == null || c.isIsInterface() || c.isEliminated()) {
            return false;
        }
        // A BOXED type is final, so it is a leaf by the subclass test -- and the leaf
        // form is still wrong for it, because a tagged immediate IS an instance and has
        // no class word to compare. `Integer.valueOf(5) instanceof Integer` has to be
        // true. BoxEdge, HtTorture and InstanceOfT all caught this at once; the earlier
        // reasoning that "a tagged value's class is never a leaf anyone tests for" was
        // simply false, and final is exactly what these classes are.
        if (CN1_TAGGABLE_CLASSES.contains(clsName)) {
            return false;
        }
        // "No subclass" is a closed-world fact an interp-host build does not have: a
        // descriptor synthesized at run time for an interpreted subclass has its own
        // header index, so comparing the index against this class's would answer
        // false for an object that IS an instance. A final class stays a leaf.
        if (BytecodeMethod.keepsVirtualDispatch(c) && !c.isFinalClass()) {
            return false;
        }
        cn1EnsureSubclassIndex();
        java.util.List<ByteCodeClass> subs = cn1SubclassIndex.get(clsName);
        if (subs == null) {
            return true;
        }
        for (ByteCodeClass sub : subs) {
            if (!sub.isEliminated()) {
                return false;
            }
        }
        return true;
    }

    /**
     * If (name, desc) invoked virtually on {@code owner} has no reachable
     * override in any non-eliminated subclass, returns the mangled name of the
     * class whose non-abstract declaration implements it (owner or an
     * ancestor); otherwise null (the call must stay a vtable dispatch).
     */
    /* Memo for the devirtualization queries.
     *
     * These are asked once per call site PER ROUND of the dead code pass, which is
     * four passes over every method, and each answer walks a class cone. Uncached
     * that is not a small cost on the thing being measured: the translator is the
     * benchmark, so a more thorough analysis shows up directly as a slower run. It
     * measured at 162B instructions against 136B before the memo -- the analysis was
     * costing more than the better code it produced was saving.
     *
     * Cleared at the start of every round, because the answers depend on what has
     * been eliminated so far and that is exactly what each round changes. */
    private static final Map<String, java.util.List<ByteCodeClass>> cn1DevirtMemo =
            new HashMap<String, java.util.List<ByteCodeClass>>();
    private static final Map<String, java.util.List<ByteCodeClass>> cn1ConeMemo =
            new HashMap<String, java.util.List<ByteCodeClass>>();

    static void cn1InvalidateDevirtMemo() {
        cn1DevirtMemo.clear();
        cn1ConeMemo.clear();
    }

    /* Interface -> the reachable classes implementing it. Built once, the same way
     * and for the same reason as the subclass index: the devirtualizer asks this per
     * call site, and a scan of every class per site is quadratic on a real corpus. */
    private static java.util.Map<String, java.util.List<ByteCodeClass>> cn1ImplementorIndex;
    private static int cn1ImplementorIndexSize = -1;

    private static void cn1EnsureImplementorIndex() {
        if (cn1ImplementorIndex != null && cn1ImplementorIndexSize == classes.size()) {
            return;
        }
        cn1ImplementorIndex = new HashMap<String, java.util.List<ByteCodeClass>>();
        java.util.List<ByteCodeClass> interfaces = new java.util.ArrayList<ByteCodeClass>();
        for (ByteCodeClass c : classes) {
            if (c.isIsInterface()) {
                interfaces.add(c);
            }
        }
        for (ByteCodeClass c : classes) {
            if (c.isIsInterface() || c.isEliminated()) {
                continue;
            }
            for (ByteCodeClass i : interfaces) {
                if (c.doesImplement(i)) {
                    java.util.List<ByteCodeClass> l = cn1ImplementorIndex.get(i.getClsName());
                    if (l == null) {
                        l = new java.util.ArrayList<ByteCodeClass>();
                        cn1ImplementorIndex.put(i.getClsName(), l);
                    }
                    l.add(c);
                }
            }
        }
        cn1ImplementorIndexSize = classes.size();
    }

    /**
     * Every reachable implementation of {@code (name, desc)} reachable through an
     * INTERFACE call on {@code iface}: the declaring class of the method in each
     * class that implements the interface, plus the interface's own default
     * implementation when a class inherits it rather than declaring one.
     *
     * Interface dispatch is the most expensive call this VM makes -- a class id, a
     * map row, an offset, a vtable slot and then an indirect branch -- so a site with
     * a single reachable implementation is worth far more to resolve than a virtual
     * one, and INVOKEINTERFACE was not being resolved at all.
     *
     * @param iface the interface named by the call site
     * @param name method name
     * @param desc method descriptor
     * @return distinct implementing classes, or null when the interface is unknown
     */
    /**
     * The concrete, non-eliminated classes a receiver of static type {@code owner}
     * can actually be at run time.
     *
     * This, not the number of implementations, is what decides whether a site can be
     * dispatched by comparing class ids: the guard tests the RECEIVER's id, and
     * several receiver classes can share one inherited implementation.
     *
     * @param owner static receiver type, class or interface
     * @return concrete assignable classes, or null when the type is unknown
     */
    public static synchronized java.util.List<ByteCodeClass> concreteReceiverCone(ByteCodeClass owner) {
        if (owner == null) {
            return null;
        }
        java.util.List<ByteCodeClass> coneMemo = cn1ConeMemo.get(owner.getClsName());
        if (coneMemo != null) {
            return coneMemo;
        }
        java.util.List<ByteCodeClass> cone = new java.util.ArrayList<ByteCodeClass>(4);
        if (owner.isIsInterface()) {
            cn1EnsureImplementorIndex();
            java.util.List<ByteCodeClass> impls = cn1ImplementorIndex.get(owner.getClsName());
            if (impls != null) {
                for (ByteCodeClass c : impls) {
                    if (!c.isEliminated() && !c.isIsAbstract() && ByteCodeClass.mayBeInstantiated(c)) {
                        cone.add(c);
                    }
                }
            }
            cn1ConeMemo.put(owner.getClsName(), cone);
            return cone;
        }
        cn1EnsureSubclassIndex();
        java.util.ArrayDeque<ByteCodeClass> stack = new java.util.ArrayDeque<ByteCodeClass>();
        stack.add(owner);
        while (!stack.isEmpty()) {
            ByteCodeClass c = stack.pop();
            if (!c.isEliminated() && !c.isIsAbstract() && ByteCodeClass.mayBeInstantiated(c)) {
                cone.add(c);
            }
            java.util.List<ByteCodeClass> kids = cn1SubclassIndex.get(c.getClsName());
            if (kids != null) {
                stack.addAll(kids);
            }
        }
        cn1ConeMemo.put(owner.getClsName(), cone);
        return cone;
    }

    public static synchronized java.util.List<ByteCodeClass> resolveInterfaceTargets(
            ByteCodeClass iface, String name, String desc) {
        if (iface == null || !iface.isIsInterface()) {
            return null;
        }
        String memoKey = "I" + iface.getClsName() + '#' + name + desc;
        java.util.List<ByteCodeClass> memo = cn1DevirtMemo.get(memoKey);
        if (memo != null) {
            return memo;
        }
        cn1EnsureImplementorIndex();
        java.util.List<ByteCodeClass> impls = cn1ImplementorIndex.get(iface.getClsName());
        java.util.List<ByteCodeClass> targets = new java.util.ArrayList<ByteCodeClass>(4);
        if (impls != null) {
            for (ByteCodeClass c : impls) {
                // JVMS selection: see ByteCodeClass.selectVirtualDeclaringClass.
                ByteCodeClass d = ByteCodeClass.selectVirtualDeclaringClass(c, name, desc);
                if (d != null && !targets.contains(d)) {
                    targets.add(d);
                }
                if (d == null) {
                    // Inherited from the interface as a default method, or not found at
                    // all. Either way this receiver does not resolve to a class, so the
                    // site cannot be reduced to one target.
                    return null;
                }
            }
        }
        cn1DevirtMemo.put(memoKey, targets);
        return targets;
    }

    /**
     * Every reachable implementation of {@code (name, desc)} that a virtual call on
     * {@code owner} could land in -- the class hierarchy cone below the static type,
     * restricted to classes the dead code pass kept.
     *
     * resolveDevirtualizedOwner answers the same question but collapses it to
     * "exactly one, or give up". That throws away the case a closed world makes
     * cheap: a site with two or three possible targets does not need a vtable at
     * all, it needs a compare and a direct call, which the C compiler can then
     * inline through. Only the count of targets decides which, so the set is what
     * this returns.
     *
     * @param owner static receiver type
     * @param name method name
     * @param desc method descriptor
     * @return the implementing classes, or null when the receiver type is unknown
     */
    public static synchronized java.util.List<ByteCodeClass> resolveVirtualTargets(
            ByteCodeClass owner, String name, String desc) {
        if (owner == null) {
            return null;
        }
        String memoKey = owner.getClsName() + '#' + name + desc;
        java.util.List<ByteCodeClass> memo = cn1DevirtMemo.get(memoKey);
        if (memo != null) {
            return memo;
        }
        cn1EnsureSubclassIndex();
        java.util.List<ByteCodeClass> targets = new java.util.ArrayList<ByteCodeClass>(4);
        // The implementation inherited at or above the static type, which is what a
        // receiver of exactly that type runs.
        ByteCodeClass c = owner;
        while (c != null) {
            if (c.hasDeclaredNonAbstractMethod(name, desc)) {
                targets.add(c);
                break;
            }
            String b = c.getBaseClass();
            c = b == null ? null : getClassObject(b.replace('/', '_').replace('$', '_').replace('-', '_'));
        }
        // Plus every override below it.
        java.util.ArrayDeque<ByteCodeClass> stack = new java.util.ArrayDeque<ByteCodeClass>();
        java.util.List<ByteCodeClass> kids = cn1SubclassIndex.get(owner.getClsName());
        if (kids != null) {
            stack.addAll(kids);
        }
        while (!stack.isEmpty()) {
            ByteCodeClass k = stack.pop();
            if (!k.isEliminated() && k.hasDeclaredNonAbstractMethod(name, desc) && !targets.contains(k)) {
                targets.add(k);
            }
            kids = cn1SubclassIndex.get(k.getClsName());
            if (kids != null) {
                stack.addAll(kids);
            }
        }
        cn1DevirtMemo.put(memoKey, targets);
        return targets;
    }

    public static synchronized String resolveDevirtualizedOwner(ByteCodeClass owner, String name, String desc) {
        if (owner == null) {
            return null;
        }
        if (BytecodeMethod.keepsVirtualDispatch(owner) && !owner.isFinalClass()) {
            // "No reachable override" is a statement about the closed world,
            // and an interp-host build does not have one: interpreted
            // subclasses are synthesized at runtime and patch their overrides
            // into a copy of the parent's vtable. Devirtualizing here would
            // compile the call as a direct branch to the parent, so the
            // override would never be reached however correctly it was
            // installed.
            //
            // A class that is genuinely final in its class file is exempt --
            // nothing can subclass it, interpreted or not. That exemption is
            // load-bearing rather than an optimization: java.lang.Class is
            // final and is the one class ParparVM gives no vtable at all (see
            // ByteCodeClass's appendClassVFunctions), so a virtual call on it
            // has no symbol to link against.
            return null;
        }
        cn1EnsureSubclassIndex();
        // any subclass DECLARING the method (abstract or not) keeps it virtual
        java.util.ArrayDeque<ByteCodeClass> stack = new java.util.ArrayDeque<ByteCodeClass>();
        java.util.List<ByteCodeClass> kids = cn1SubclassIndex.get(owner.getClsName());
        if (kids != null) {
            stack.addAll(kids);
        }
        while (!stack.isEmpty()) {
            ByteCodeClass c = stack.pop();
            if (!c.isEliminated() && c.hasDeclaredMethod(name, desc)) {
                return null;
            }
            kids = cn1SubclassIndex.get(c.getClsName());
            if (kids != null) {
                stack.addAll(kids);
            }
        }
        // resolve the implementing declaration at or above the static type
        ByteCodeClass c = owner;
        while (c != null) {
            if (c.hasDeclaredNonAbstractMethod(name, desc)) {
                return c.getClsName();
            }
            String b = c.getBaseClass();
            if (b == null) {
                return null;
            }
            c = getClassObject(b.replace('/', '_').replace('$', '_').replace('-', '_'));
        }
        return null;
    }
    /**
     * The concrete Iterator class a for-each over this collection type will
     * really get, or null when that cannot be established with certainty.
     *
     * Two things have to hold. The collection's iterator() must have exactly one
     * reachable implementation -- resolveDevirtualizedOwner answers that -- and
     * that implementation must do nothing but allocate and return, so the class
     * it allocates is the class the caller receives. Anything else answers null
     * and the call site is left as the interface call it was.
     */
    public static synchronized String resolveConcreteIteratorType(ByteCodeClass owner) {
        String decl = resolveDevirtualizedOwner(owner, "iterator", "()Ljava/util/Iterator;");
        if (decl == null) {
            return null;
        }
        ByteCodeClass dc = getClassObject(Util.mangle(decl));
        if (dc == null) {
            return null;
        }
        for (BytecodeMethod m : dc.getMethods()) {
            if ("iterator".equals(m.getMethodName()) && "()Ljava/util/Iterator;".equals(m.getDesc())) {
                return m.allocatedReturnType();
            }
        }
        return null;
    }

    private static final MethodDependencyGraph dependencyGraph = new MethodDependencyGraph();
    private int lambdaCounter;
    private int stringConcatCounter;
    /// The simple name the InnerClasses attribute gives this class, which is
    /// what a record's toString starts with; null for a top-level class.
    private String innerSimpleName;
    /// The record helpers already added to this class, by name.
    private final Set<String> recordHelpers = new HashSet<>();
    public static void cleanup() {
        if ("true".equals(System.getProperty("cn1.iteratorCensus"))) {
            // Reported HERE rather than from the census itself: the census runs BEFORE
            // the pass that scopes the loops, so printing it there reports zero for both.
            System.out.println("[ITER] for-each intrinsified=" + BytecodeMethod.forEachIntrinsified
                    + " scoped=" + BytecodeMethod.stackIterScoped
                    + " refused=" + BytecodeMethod.stackIterRefused);
        }
        LocalReceiverTypes.clear();
        RuntimeLowering.cleanup();
        cn1SubclassIndex = null;
        cn1SubclassIndexSize = -1;
        nativeSources = null;
        classes.clear();
        IteratorEscape.resetCaches();
        LambdaCarriers.reset();
        ThisFieldHoist.reset();
        // classes is cleared in place (same List reference), so the name index's
        // (reference, size) guard cannot detect a subsequent same-size refill across
        // translation runs in the same JVM (e.g. the unit tests). Invalidate it here.
        classIndexMap = null;
        classIndexSource = null;
        classIndexSize = -1;
        dependencyGraph.clear();
        BytecodeMethod.setDependencyGraph(null);
        ByteCodeClass.cleanup();
        LabelInstruction.cleanup();
    }
    /**
     * Parses one class file from memory (incremental JavaScript translation, where
     * nothing is on disk). Returns the class; lambda classes synthesized while
     * reading it are added to the class list too.
     */
    static ByteCodeClass parseBytes(byte[] data) throws Exception {
        BytecodeMethod.setDependencyGraph(dependencyGraph);
        ClassReader r = new ClassReader(data);
        Parser p = new Parser();
        p.clsName = r.getClassName().replace('/', '_').replace('$', '_');
        p.cls = new ByteCodeClass(p.clsName, r.getClassName());
        readingClassDepth++;
        try {
            r.accept(p, ClassReader.EXPAND_FRAMES);
        } finally {
            readingClassDepth--;
        }
        classes.add(p.cls);
        return p.cls;
    }

    /** The parsed classes, in parse order (incremental JavaScript translation). */
    static List<ByteCodeClass> parsedClasses() {
        return classes;
    }

    /** Links each class to its base class and interfaces, as writeOutput does first. */
    static void linkHierarchy() {
        for (ByteCodeClass bc : classes) {
            if (bc.getClsName().equals("java_lang_Object")) {
                continue;
            }
            bc.setBaseClassObject(getClassByName(bc.getBaseClass()));
            List<ByteCodeClass> lst = new ArrayList<>();
            for (String s : bc.getBaseInterfaces()) {
                ByteCodeClass c = getClassByName(s);
                if (c != null) {
                    lst.add(c);
                }
            }
            bc.setBaseInterfacesObject(lst);
        }
    }

    /// Classes a library ships for the desktop JVM's agent mechanism alone. A JVM
    /// starts them from a jar manifest's Premain-Class/Agent-Class; nothing in the
    /// library calls them, and what they implement or install
    /// (java.lang.instrument.ClassFileTransformer, a sun.misc.Signal handler) does
    /// not exist on a device. Translated, they were dead C and two "no class
    /// definition" errors in every Kotlin build.
    private static final String[] JVM_AGENT_ONLY_PREFIXES = {
        // kotlinx-coroutines-core: the -javaagent entry of the coroutine debugger,
        // its class transformer and the lambda behind its SIGTRAP handler.
        "kotlinx/coroutines/debug/internal/AgentPremain",
    };

    static boolean isJvmAgentOnly(String internalName) {
        for (String prefix : JVM_AGENT_ONLY_PREFIXES) {
            if (internalName.equals(prefix) || internalName.startsWith(prefix + "$")) {
                return true;
            }
        }
        return false;
    }

    public static void parse(File sourceFile) throws Exception {
        if(ByteCodeTranslator.verbose) {
            System.out.println("Parsing: " + sourceFile.getAbsolutePath());
        }
        BytecodeMethod.setDependencyGraph(dependencyGraph);
        ClassReader r;
        try (InputStream in = new FileInputStream(sourceFile)) {
            r = new ClassReader(in);
        }
        if (RuntimeLowering.isReplacedStub(r.getClassName())) {
            // Regenerated from the inputs' service files once everything is parsed.
            return;
        }
        if (isJvmAgentOnly(r.getClassName())) {
            return;
        }
        Parser p = new Parser();
        
        p.clsName = r.getClassName().replace('/', '_').replace('$', '_').replace('-', '_');
        p.cls = new ByteCodeClass(p.clsName, r.getClassName());
        readingClassDepth++;
        try {
            r.accept(RuntimeLowering.adapt(p), ClassReader.EXPAND_FRAMES);
        } finally {
            readingClassDepth--;
        }
        
        classes.add(p.cls);
    }

    /// Writes a class the translator generates itself into a [ClassVisitor], as a
    /// class file would be read into one.
    interface SyntheticEmitter {
        void emit(ClassVisitor cv);
    }

    /// Parses a generated class exactly as [#parse(File)] parses one read from disk.
    static void parseSynthetic(String internalName, SyntheticEmitter emitter) {
        BytecodeMethod.setDependencyGraph(dependencyGraph);
        Parser p = new Parser();
        p.clsName = internalName.replace('/', '_').replace('$', '_').replace('-', '_');
        p.cls = new ByteCodeClass(p.clsName, internalName);
        readingClassDepth++;
        try {
            emitter.emit(p);
        } finally {
            readingClassDepth--;
        }
        classes.add(p.cls);
    }
    
    private static ByteCodeClass getClassByName(String name) {
        return classIndex().get(name.replace('/', '_').replace('$', '_').replace('-', '_'));
    }

    /**
     * Resolves a class by name and returns its post-{@link #writeOutput}
     * classOffset, or -1 if no class with that name exists. Used by the
     * on-device-debug side-table emitter to wire stable IDs into the
     * generated frame_info structs.
     */
    public static int getClassOffset(String name) {
        ByteCodeClass bc = getClassByName(name);
        return bc == null ? -1 : bc.getClassOffset();
    }

    /**
     * On-device-debug field-id allocator. Maps a (declaring-class, field-name)
     * pair to a stable int the device and proxy both use to address an
     * instance field. Field ids start at 1 — 0 is reserved as a "no-field"
     * sentinel so JDWP code can use 0 to mean "skip".
     *
     * IDs are persistent only within a single translator invocation; the
     * sidecar carries them so the proxy doesn't need to recompute the same
     * mapping.
     */
    private static final java.util.LinkedHashMap<String, Integer> fieldIdByKey = new java.util.LinkedHashMap<>();
    private static int nextFieldId = 1;

    public static int getOrAssignFieldId(String declClassMangled, String fieldName) {
        String key = declClassMangled + "." + fieldName;
        Integer id = fieldIdByKey.get(key);
        if (id != null) return id;
        id = nextFieldId++;
        fieldIdByKey.put(key, id);
        return id;
    }

    /**
     * Returns the JVM-style descriptor for a ByteCodeField — "I" for int,
     * "Lcom/example/Foo;" for object, "[I" for int[], etc. The translator
     * normally exposes underscore-mangled type names; this helper converts
     * to JVM form for JDWP wire compatibility.
     */
    public static String jvmDescriptorOf(ByteCodeField bf) {
        // The descriptor the class file declared, whenever there is one. The
        // reconstruction below is lossy: the mangled name has already folded
        // '$' and '/' into '_', so a nested type such as
        // Toolbar$BackCommandPolicy came back as Toolbar/BackCommandPolicy and
        // a pushed GETSTATIC naming the real descriptor found no field.
        String declared = bf.getDescriptor();
        if (declared != null && !declared.isEmpty()) {
            return declared;
        }
        StringBuilder sb = new StringBuilder();
        String rd = bf.getRuntimeDescriptor();
        // getRuntimeDescriptor returns either a JVM single-char (I/J/...)
        // or an underscore-mangled object type, possibly followed by "[]"
        // repeats for array dimensions.
        int arrayDims = 0;
        while (rd != null && rd.endsWith("[]")) {
            arrayDims++;
            rd = rd.substring(0, rd.length() - 2);
        }
        for (int i = 0; i < arrayDims; i++) sb.append('[');
        if (rd != null && rd.length() == 1 && "ZBSCIJFD".indexOf(rd.charAt(0)) >= 0) {
            sb.append(rd);
        } else if (rd != null && !rd.isEmpty()) {
            sb.append('L').append(rd.replace('_', '/')).append(';');
        } else {
            sb.append("Ljava/lang/Object;");
        }
        return sb.toString();
    }

    /**
     * Returns a JDWP-style modifier bitmask (PUBLIC=1, PRIVATE=2, STATIC=8,
     * FINAL=16, VOLATILE=64, TRANSIENT=128). We don't track protected/transient
     * — fields are reported as public unless flagged private.
     */
    public static int jdwpAccessFlagsOf(ByteCodeField bf) {
        int f = 0;
        if (bf.isPrivate()) f |= 0x0002; else f |= 0x0001;
        if (bf.isStaticField()) f |= 0x0008;
        if (bf.isFinal()) f |= 0x0010;
        if (bf.isVolatile()) f |= 0x0040;
        return f;
    }

    /**
     * Emits the on-device-debug symbol table, gzip-compressed, as a generated
     * C source ({@code cn1_debug_symbols.c}) that links straight into the
     * iOS binary. The device serves it to the desktop debug proxy on demand
     * (CMD_GET_SYMBOLS) so the proxy never needs a local file — which is what
     * makes on-device debugging work for cloud builds (Windows/Linux), where
     * the translator ran on the build server and no sidecar ever reaches the
     * developer's machine.
     *
     * The uncompressed payload is the same line-based ASCII the proxy's
     * SymbolTable parses:
     *   version &lt;n&gt;
     *   class   &lt;classId&gt; &lt;clsName&gt; &lt;sourceFile&gt; &lt;superId&gt; &lt;jvmName&gt;
     *   method  &lt;methodId&gt; &lt;classId&gt; &lt;methodName&gt; &lt;desc&gt; &lt;isStatic&gt;
     *   line    &lt;methodId&gt; &lt;sourceLine&gt;
     *   var     &lt;methodId&gt; &lt;slot&gt; &lt;name&gt; &lt;desc&gt;
     *   field   &lt;classId&gt; &lt;fieldId&gt; &lt;name&gt; &lt;desc&gt; &lt;access&gt;
     */
    private static void writeSymbolSidecar(File outputDirectory) throws IOException {
        java.io.ByteArrayOutputStream raw = new java.io.ByteArrayOutputStream(1 << 20);
        try (Writer w = new OutputStreamWriter(raw, "UTF-8")) {
            w.write("version\t1\n");
            for (ByteCodeClass bc : classes) {
                String src = bc.getSourceFile();
                if (src == null) {
                    src = "";
                }
                w.write(classSymbolRow(bc, src));
            }
            // Array class rows, for the device runtime only. A pushed
            // `String[].class` arrives as the descriptor `[Ljava/lang/String;`,
            // and without a row naming it the lookup fails and the class
            // literal raises NoClassDefFoundError for a type the app certainly
            // has. The ids are the ones cn1_array_N_id_ defines, computed the
            // same way: a fixed start, 100 reserved for primitive arrays, then
            // three ranks per class in class order.
            //
            // Three is a ParparVM constraint: every reference-array id in the
            // AOT build is packed into three slots per class, `cn1_array_1_id_X`
            // through `cn1_array_3_id_X`, and cn1_globals.m arithmetic (see
            // `castImpl`) leans on that fixed step. Extending it means widening
            // that layout across the whole runtime and every C symbol that
            // names a rank-3 array. Pushed code using a rank 4+ array
            // (`String[][][][]`, exceptionally rare in practice) resolves the
            // outer descriptor to class id -1 and falls back to an untyped
            // Object[] cascade -- functional, but reflection on the outer type
            // reports Object[] rather than the source array type. Kept as a
            // known limitation until ParparVM's array layout is generalised.
            if (BytecodeMethod.isInterpHost()) {
                int arrayStart = classes.size() + 1;
                // The 100 reserved slots between arrayStart and arrayStart+100
                // are the primitive-array ids `cn1_array_N_id_JAVA_TYPE`
                // defines in cn1_globals.h -- rank 1..3 for each of the eight
                // primitives, laid out four slots per primitive. Pushed code
                // evaluating a primitive-array literal like `int[].class` uses
                // the LDC descriptor `[I`, and iOS resolves it only through
                // this sidecar; without these rows classIds never sees `[I`
                // and the otherwise-valid literal raises NoClassDefFoundError.
                String[] primNames  = { "JAVA_BOOLEAN", "JAVA_CHAR", "JAVA_BYTE", "JAVA_SHORT",
                                        "JAVA_INT", "JAVA_LONG", "JAVA_FLOAT", "JAVA_DOUBLE" };
                char[]   primLetter = { 'Z', 'C', 'B', 'S', 'I', 'J', 'F', 'D' };
                for (int p = 0; p < primNames.length; p++) {
                    int base = arrayStart + p * 4;
                    for (int rank = 1; rank <= 3; rank++) {
                        StringBuilder brackets = new StringBuilder();
                        for (int i = 0; i < rank; i++) {
                            brackets.append('[');
                        }
                        w.write("class\t" + (base + rank) + "\tarray" + rank + "__" + primNames[p]
                                + "\t\t-1\t" + brackets + primLetter[p] + "\t\n");
                    }
                }
                int arrayId = arrayStart + 100;
                for (ByteCodeClass bc : classes) {
                    String jvmName = bc.getOriginalClassName();
                    if (jvmName == null || jvmName.isEmpty()) {
                        jvmName = bc.getClsName().replace('_', '/');
                    }
                    String element = "L" + jvmName + ";";
                    for (int rank = 1; rank <= 3; rank++) {
                        // Ids follow the class-id header exactly: one per rank that
                        // emitsArrayClass answers for (a scoped build seeds only the
                        // scoped classes), none otherwise.
                        if (!ByteCodeClass.emitsArrayClass(bc.getClsName(), rank)) {
                            continue;
                        }
                        StringBuilder brackets = new StringBuilder();
                        for (int i = 0; i < rank; i++) {
                            brackets.append('[');
                        }
                        // A distinct mangled name, or a consumer keyed by that
                        // column would map the class's own name to the array's
                        // id -- the last row wins -- and lose the class.
                        w.write("class\t" + arrayId + "\tarray" + rank + "__" + bc.getClsName()
                                + "\t\t-1\t" + brackets + element + "\t\n");
                        arrayId++;
                    }
                }
            }
            // Emit instance-field metadata so the proxy can answer JDWP
            // ClassType.Fields / FieldsWithGeneric without a device round-trip,
            // and so ObjectReference.GetValues knows what (type, declaring class)
            // each fieldId resolves to. We list inherited fields under each
            // class that physically stores them — JDWP expects a class's
            // Fields response to include only its own declarations, but
            // listing inherited fields too keeps single-table lookup cheap on
            // the proxy side; the proxy filters to "declared here" itself.
            for (ByteCodeClass bc : classes) {
                int classId = bc.getClassOffset();
                if (!InterpHostScope.classInScope(bc)) continue;
                for (ByteCodeField bf : bc.getFields()) {
                    if (bf.isStaticField()) continue;
                    int fid = getOrAssignFieldId(bc.getClsName(), bf.getFieldName());
                    String desc = jvmDescriptorOf(bf);
                    int access = jdwpAccessFlagsOf(bf);
                    w.write("field\t" + classId + "\t" + fid
                            + "\t" + bf.getFieldName()
                            + "\t" + desc
                            + "\t" + access + "\n");
                }
            }
            // Static fields, for the device runtime only. The debugger reads
            // statics over its own command path and does not need these; the
            // interpreter does, because a pushed GETSTATIC arrives as a name
            // with nothing to resolve it against. Rows are separate from
            // "field" because a static has no offset -- it is reached through
            // the generated accessor registered under the same id.
            if (BytecodeMethod.isInterpHost()) {
                for (ByteCodeClass bc : classes) {
                    int classId = bc.getClassOffset();
                    if (!InterpHostScope.classInScope(bc)) continue;
                    for (ByteCodeField bf : bc.getFields()) {
                        if (!bf.isStaticField()) continue;
                        int fid = getOrAssignFieldId(bc.getClsName(), bf.getFieldName());
                        w.write("sfield\t" + classId + "\t" + fid
                                + "\t" + bf.getFieldName()
                                + "\t" + jvmDescriptorOf(bf)
                                + "\t" + jdwpAccessFlagsOf(bf) + "\n");
                    }
                }
            }
            // Device runtime host build only: publish the vtable layout so the
            // on-device interpreter can synthesise a subclass at runtime --
            // malloc a clazz, memcpy the parent's vtable, then patch the slots
            // the interpreted class overrides. Without this the runtime has no
            // way to know which slot corresponds to, say, Component.paint.
            //
            // Rows are emitted only for methods this class DECLARES or
            // overrides, mirroring exactly what __INIT_VTABLE_<cls> patches.
            // Emitting inherited slots too would be O(classes x hierarchy
            // depth) -- Component alone has hundreds of virtual methods
            // inherited by every widget. The runtime resolves an inherited
            // method's slot by walking up the superclass chain, which it has to
            // be able to do regardless.
            if (BytecodeMethod.isInterpHost()) {
                for (ByteCodeClass bc : classes) {
                    if (bc.isIsInterface() || bc.virtualMethodList == null
                            || !InterpHostScope.classInScope(bc)) {
                        continue;
                    }
                    int classId = bc.getClassOffset();
                    // Slot count is the full inherited-through table size --
                    // that is the allocation size a synthetic vtable needs.
                    w.write("vtsize\t" + classId + "\t" + bc.virtualMethodList.size() + "\n");
                    for (int slot = 0; slot < bc.virtualMethodList.size(); slot++) {
                        BytecodeMethod bm = bc.virtualMethodList.get(slot);
                        if (!bm.getClsName().equals(bc.getClsName())) {
                            continue;
                        }
                        w.write("vtable\t" + classId + "\t" + slot
                                + "\t" + bm.getMethodOffset() + "\n");
                    }
                }
            }
            for (ByteCodeClass bc : classes) {
                int classId = bc.getClassOffset();
                for (BytecodeMethod m : bc.getMethods()) {
                    if (m.isEliminated() || !InterpHostScope.methodInScope(bc, m)) {
                        continue;
                    }
                    String desc = m.getDesc();
                    if (desc == null) {
                        desc = "";
                    }
                    // Extended method row: classId, name, desc, isStatic,
                    // isPrivate. Older proxies that only know 4 or 5 columns
                    // ignore the tail because the parser slices with
                    // `split("\t", -1)` and size-checks before reading; the
                    // device runtime's interface dispatch needs both flags to
                    // filter out methods Java does not inherit through an
                    // interface, so a static or private interface member with
                    // the same descriptor as another interface's default
                    // cannot be picked over the default.
                    w.write("method\t" + m.getMethodOffset() + "\t" + classId
                            + "\t" + m.getMethodName()
                            + "\t" + desc
                            + "\t" + (m.isStatic() ? "1" : "0")
                            + "\t" + (m.isPrivate() ? "1" : "0") + "\n");
                    Set<Integer> lines = new TreeSet<>();
                    for (com.codename1.tools.translator.bytecodes.Instruction ins : m.getInstructions()) {
                        if (ins instanceof com.codename1.tools.translator.bytecodes.LineNumber) {
                            lines.add(((com.codename1.tools.translator.bytecodes.LineNumber)ins).getLine());
                        }
                    }
                    for (Integer line : lines) {
                        w.write("line\t" + m.getMethodOffset() + "\t" + line + "\n");
                    }
                    // Local variables, each with the source-line range it is in
                    // scope for so the IDE only asks for slots that are live.
                    // 0/0 means "always live" — a local with no scope in the
                    // class file, or one the translator synthesised from a
                    // store opcode. Taken in the same deterministic order the
                    // device's own side-table uses.
                    java.util.List<com.codename1.tools.translator.bytecodes.LocalVariable> vars =
                            m.debugVarEntries();
                    java.util.List<int[]> scopes = m.debugVarScopes(vars);
                    for (int vi = 0; vi < vars.size(); vi++) {
                        com.codename1.tools.translator.bytecodes.LocalVariable lv = vars.get(vi);
                        int[] scope = scopes.get(vi);
                        w.write("var\t" + m.getMethodOffset()
                                + "\t" + lv.getIndex()
                                + "\t" + lv.getOrigName()
                                + "\t" + lv.getDesc()
                                + "\t" + scope[0]
                                + "\t" + scope[1] + "\n");
                    }
                }
            }
        }

        // gzip the payload — symbol tables are large and highly repetitive,
        // so this keeps the debug binary's footprint modest.
        byte[] gz = DebugSymbolCompressor.gzip(raw);

        // Compiled into the project like any other generated unit when
        // cn1.onDeviceDebug is on, so it needs provenance for the same reason they do.
        ByteCodeTranslator.sourceManifest.recordGenerated("cn1_debug_symbols.c");
        File f = new File(outputDirectory, "cn1_debug_symbols.c");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(f), "UTF-8")) {
            w.write("/* Auto-generated by the Codename One iOS translator. Do not edit.\n");
            w.write(" * On-device-debug symbol table (gzip-compressed), streamed to the\n");
            w.write(" * desktop debug proxy over CMD_GET_SYMBOLS. */\n");
            // cn1_globals.h carries the CN1_ON_DEVICE_DEBUG #define (flipped on
            // by the builder for debug builds); include it so the guard below
            // actually sees the macro rather than silently compiling to nothing.
            w.write("#include \"cn1_globals.h\"\n");
            w.write("#ifdef CN1_ON_DEVICE_DEBUG\n");
            w.write("static const unsigned char cn1_debug_symbols_gz[] = {\n");
            for (int i = 0; i < gz.length; i++) {
                if ((i & 15) == 0) {
                    w.write("    ");
                }
                w.write("0x");
                int b = gz[i] & 0xff;
                w.write(Util.hexDigit(b >> 4));
                w.write(Util.hexDigit(b & 0xf));
                w.write(',');
                w.write((i & 15) == 15 ? '\n' : ' ');
            }
            w.write("\n};\n");
            w.write("static const int cn1_debug_symbols_gz_len = " + gz.length + ";\n");
            w.write("const unsigned char* cn1_debug_symbols_data(void) { return cn1_debug_symbols_gz; }\n");
            w.write("int cn1_debug_symbols_length(void) { return cn1_debug_symbols_gz_len; }\n");
            w.write("#endif\n");
        }
        if (ByteCodeTranslator.verbose) {
            System.out.println("Wrote on-device-debug symbol blob: " + f.getAbsolutePath()
                    + " (" + gz.length + " gz bytes, " + raw.size() + " raw)");
        }
    }

    /**
     * Builds a symbol-table class row while retaining both ParparVM's mangled
     * identifier and the original JVM internal name. The latter is required
     * for JDWP signatures because mangling maps both {@code '/'} and
     * {@code '$'} to {@code '_'}, making anonymous and inner classes
     * impossible to reconstruct reliably in the debugger proxy.
     */
    static String classSymbolRow(ByteCodeClass bc, String sourceFile) {
        int superId = -1;
        if (bc.getBaseClassObject() != null) {
            superId = bc.getBaseClassObject().getClassOffset();
        }
        String jvmName = bc.getOriginalClassName();
        if (jvmName == null || jvmName.isEmpty()) {
            // Defensive compatibility for synthetic ByteCodeClass instances
            // that predate original-name tracking.
            jvmName = bc.getClsName().replace('_', '/');
        }
        // Interfaces as a comma-separated seventh column. The device runtime
        // resolves a call by walking up from the receiver's class, and a default
        // method lives on an interface -- `new ArrayList().sort(c)` reaches
        // java/util/List.sort, which no superclass of ArrayList declares. A
        // reader that only knows about superclasses answers "no such method"
        // for a method the app plainly has.
        StringBuilder ifaces = new StringBuilder();
        if (bc.getBaseInterfacesObject() != null) {
            for (ByteCodeClass iface : bc.getBaseInterfacesObject()) {
                if (iface == null) {
                    continue;
                }
                if (ifaces.length() > 0) {
                    ifaces.append(',');
                }
                ifaces.append(iface.getClassOffset());
            }
        }
        // An eighth column: whether this interface declares a default method.
        // JLS 12.4.1 initializes an interface when a class implementing it is
        // initialized only if it declares one, and the device runtime cannot
        // tell from anything else in this table -- a method row carries name,
        // descriptor and staticness, not access flags. Without it the iOS
        // linker had nothing to act on and left the ordering to first use.
        boolean declaresDefault = false;
        if (bc.isIsInterface()) {
            for (BytecodeMethod m : bc.getMethods()) {
                // Not private: an interface may declare a private helper with
                // a body from JDK 9 onwards, and that is not a default method
                // -- marking it as one initializes the interface earlier than
                // Java does.
                if (!m.isStatic() && !m.isAbstract() && !m.isPrivate() && !m.isEliminated()
                        && !"__CLINIT__".equals(m.getMethodName())
                        && !"<clinit>".equals(m.getMethodName())) {
                    declaresDefault = true;
                    break;
                }
            }
        }
        return "class\t" + bc.getClassOffset() + "\t" + bc.getClsName()
                + "\t" + sourceFile + "\t" + superId + "\t" + jvmName
                + "\t" + ifaces + "\t" + (declaresDefault ? "1" : "0") + "\n";
    }
    
    private static void appendClassOffset(ByteCodeClass bc, List<Integer> clsIds) {
        if(bc.getBaseClassObject() != null) {
            if(!clsIds.contains(bc.getBaseClassObject().getClassOffset())) {
                clsIds.add(bc.getBaseClassObject().getClassOffset());
                appendClassOffset(bc.getBaseClassObject(), clsIds);
            }
        }
        if(bc.getBaseInterfacesObject() != null) {
            for(ByteCodeClass c : bc.getBaseInterfacesObject()) {
                if(c != null && !clsIds.contains(c.getClassOffset())) {
                    clsIds.add(c.getClassOffset());
                    if(c.getBaseClassObject() != null) {
                        appendClassOffset(c, clsIds);
                    }
                }
            }
        }
    }

    // Inverted index over the native sources for O(1) "is this symbol referenced
    // by native code" queries (see NativeSymbolIndex). Built lazily and cached
    // against the nativeSources array identity, mirroring the per-method memo in
    // BytecodeMethod.isMethodUsedByNative.
    private static NativeSymbolIndex nativeSymbolIndex;
    private static String[] nativeSymbolIndexSources;
    public static NativeSymbolIndex getNativeSymbolIndex(String[] nativeSources) {
        if (nativeSymbolIndex == null || nativeSymbolIndexSources != nativeSources) {
            nativeSymbolIndex = new NativeSymbolIndex(nativeSources);
            nativeSymbolIndexSources = nativeSources;
        }
        return nativeSymbolIndex;
    }

    private static final ArrayList<String> constantPool = new ArrayList<>();
    // Index of constantPool, so addToConstantPool does not have to scan it.
    //
    // The list stays the source of truth -- writeOutput emits it in order and the
    // emitted indices are positions in it -- and this only answers "where is s", the
    // question ArrayList.indexOf was answering with a String.equals against every
    // entry already interned. On a self-hosting translation the pool holds ~200k
    // strings and that scan was the single largest cost on the mutator thread:
    // String.equals 11.2%, the iterator 10.3%, indexOf 6.2% and ArrayList.get 5.1%
    // of samples, all of it here.
    private static final Map<String, Integer> constantPoolIndex = new HashMap<String, Integer>();

    /* Constant-time instanceof.
     *
     * instanceofFunction resolves a test by walking classInstanceOf[runtimeClassId],
     * the class's supertype list, until it finds the tested type or the -1 sentinel.
     * That is O(number of supertypes) on a path a real translation takes hundreds of
     * millions of times, and it is a pointer chase, so every step is a dependent load
     * the CPU cannot overlap.
     *
     * A closed world does not have to do that. The type on the right of an instanceof
     * is a compile-time constant, and across a whole application only a couple of
     * hundred distinct types are ever tested against -- 252 over a 5,326 class corpus.
     * So each tested type gets a dense bit index here, and each class gets a bitmap of
     * the tested types it is an instance of. The test is then a load, a shift and an
     * and, with no call and no loop, which is what a JIT emits for the same check.
     *
     * Array types keep the old path: classInstanceOf is indexed by ordinary class ids
     * only, array ids live above cn1_array_start_offset, and instanceofFunction already
     * handles them separately before it reaches the scan.
     *
     * Iteration order over classes and their instructions is deterministic, so the
     * indices are stable -- the self-hosting gate compares emitted C byte for byte. */
    private static final LinkedHashMap<String, Integer> typeTestIds = new LinkedHashMap<String, Integer>();

    /**
     * Dense bitmap index of a type tested by instanceof, or -1 when this type is not
     * tested anywhere and therefore has no bit.
     *
     * @param actualType mangled class name as TypeInstruction spells it
     * @return the bit index, or -1
     */
    /* Long.toHexString does not exist in vm/JavaAPI, and the translator has to
     * compile against it to self-host, so the 64-bit rows are formatted here. */
    private static String unsignedHex(long v) {
        if(v == 0) {
            return "0";
        }
        char[] digits = new char[16];
        int at = 16;
        while(v != 0) {
            int nib = (int)(v & 0xf);
            digits[--at] = (char)(nib < 10 ? ('0' + nib) : ('a' + nib - 10));
            v >>>= 4;
        }
        return new String(digits, at, 16 - at);
    }

    public static int typeTestIndex(String actualType) {
        Integer i = typeTestIds.get(actualType);
        return i == null ? -1 : i.intValue();
    }

    /**
     * Assigns a bit index to every class an instanceof tests against. Runs before any
     * code is emitted, because the emitter bakes the index into the call site.
     */
    private static void collectTypeTests() {
        typeTestIds.clear();
        for(ByteCodeClass bc : classes) {
            for(BytecodeMethod bm : bc.getMethods()) {
                if(bm.isEliminated()) {
                    continue;
                }
                for(Instruction i : bm.getInstructions()) {
                    if(!(i instanceof TypeInstruction)) {
                        continue;
                    }
                    String t = ((TypeInstruction)i).instanceofTargetClass();
                    if(t != null && !typeTestIds.containsKey(t)) {
                        typeTestIds.put(t, Integer.valueOf(typeTestIds.size()));
                    }
                }
            }
        }
    }
    
    // Name -> class index, replacing the O(N) linear scans that getClassObject /
    // getClassByName / ByteCodeClass.findClass used to do. Those run per dependency
    // per class during the dead-code cull, so the scans were O(N^2) per pass.
    // Rebuilt lazily when `classes` changes. `classes` is only ever reassigned (new
    // reference) or grown in place via add()/cleared -- it is never mutated to a
    // same-reference, same-size, different-content state -- so the (reference, size)
    // pair uniquely identifies its state and makes this self-correcting.
    private static HashMap<String, ByteCodeClass> classIndexMap;
    private static List<ByteCodeClass> classIndexSource;
    private static int classIndexSize;
    private static HashMap<String, ByteCodeClass> classIndex() {
        if (classIndexMap == null || classIndexSource != classes || classIndexSize != classes.size()) {
            HashMap<String, ByteCodeClass> m = new HashMap<String, ByteCodeClass>(classes.size() * 2);
            for (ByteCodeClass cls : classes) {
                // first-wins, matching the old "return the first match" linear scan
                if (!m.containsKey(cls.getClsName())) {
                    m.put(cls.getClsName(), cls);
                }
            }
            classIndexMap = m;
            classIndexSource = classes;
            classIndexSize = classes.size();
        }
        return classIndexMap;
    }

    /**
     * Whether any method in the program calls {@code cls.method} (by name, any
     * signature). Answers before the cull too: a class that is merely loaded -- named
     * by code that will itself be culled -- has no callers of its factory.
     */
    static boolean hasCallers(String cls, String method) {
        ByteCodeClass c = getClassObject(cls);
        if (c == null) {
            return false;
        }
        for (BytecodeMethod m : c.getMethods()) {
            if (method.equals(m.getMethodName()) && !m.isEliminated()) {
                for (BytecodeMethod caller : dependencyGraph.getCallers(m.getLookupSignature())) {
                    if (!caller.isEliminated() && caller != m) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static ByteCodeClass getClassObject(String name) {
        return classIndex().get(name);
    }
    
    /**
     * Adds the given string to the hardcoded constant pool strings returns the offset in the pool
     */
    public static int addToConstantPool(String s) {
        Integer existing = constantPoolIndex.get(s);
        if(existing != null) {
            return existing.intValue();
        }
        int index = constantPool.size();
        constantPool.add(s);
        constantPoolIndex.put(s, Integer.valueOf(index));
        return index;
    }
    
    
    
    private static void generateClassAndMethodIndexHeader(File outputDirectory) throws Exception {
        int classOffset = 0;
        int methodOffset = 0;
        ArrayList<BytecodeMethod> methods = new ArrayList<>();
        for(ByteCodeClass bc : classes) {
            bc.setClassOffset(classOffset);
            classOffset++;
            
            methodOffset = bc.updateMethodOffsets(methodOffset);
            methods.addAll(bc.getMethods());
        }
        
        StringBuilder bld = new StringBuilder();
        StringBuilder bldM = new StringBuilder();
        bldM.append("#include \"cn1_class_method_index.h\"\n");
        bldM.append("#include \"cn1_globals.h\"\n\n");
        bld.append("#ifndef __CN1_CLASS_METHOD_INDEX_H__\n#define __CN1_CLASS_METHOD_INDEX_H__\n\n");
        
        
        bld.append("// maps to offsets in the constant pool below\nextern int classNameLookup[];\n");
        bldM.append("// maps to offsets in the constant pool below\nint classNameLookup[] = {");
        boolean first = true;
        for(ByteCodeClass bc : classes) {
            if(first) {
                bldM.append("\n    ");
            } else {
                bldM.append(",\n    ");
            }
            first = false;
            bldM.append(addToConstantPool(bc.getClsName().replace('_', '.')));
        }
        bldM.append("};\n\n");
        
        for(ByteCodeClass bc : classes) {
            bld.append("#define cn1_class_id_");
            bld.append(bc.getClsName());
            bld.append(" ");
            bld.append(bc.getClassOffset());
            bld.append("\n");
        }
        
        int arrayId = classes.size() + 1;
        
        bld.append("#define cn1_array_start_offset ");
        bld.append(arrayId);
        bld.append("\n");
        
        // leave space for primitive arrays
        arrayId += 100;
        
        // An id only for an array class the program has (ByteCodeClass.emitsArrayClass, the
        // same test that decides whether its descriptor is written); the descriptor is the
        // macro's only reader. Three ids for every class put a program of 16,706 classes
        // past the 16-bit object header index (a large Python application with its dependencies, translated whole).
        //
        // The ids are therefore NOT a function of the class id any more, and
        // instanceofFunction used to compute an array's dimension and element class from
        // its id by arithmetic. cn1RefArrayComponent replaces that: indexed by an array id
        // less the first reference array id, it holds the id of the element type -- a class
        // id for one dimension, the array of one dimension fewer otherwise. That array
        // always has an id, because emitsArrayClass is true for every dimension below a
        // used one.
        StringBuilder components = new StringBuilder();
        for(ByteCodeClass bc : classes) {
            String n = bc.getClsName();
            int below = bc.getClassOffset();
            for (int dim = 1; dim <= 3; dim++) {
                if (!ByteCodeClass.emitsArrayClass(n.replace('/', '_').replace('$', '_').replace('-', '_'), dim)) {
                    // Nothing deeper may have an id either, or its element would have none.
                    below = -1;
                    continue;
                }
                if (below < 0) {
                    throw new IllegalStateException("Array class of dimension " + dim + " of " + n
                            + " has no element array class");
                }
                components.append(below).append(", ");
                below = arrayId;
                bld.append("#define cn1_array_").append(dim).append("_id_");
                bld.append(n);
                bld.append(" ");
                bld.append(arrayId);
                bld.append("\n");
                arrayId++;
            }
        }

        // THE HIGHEST CLASS ID THIS TRANSLATION CAN PRODUCE, emitted rather than guessed.
        // Anything sizing a per-class-id table needs this bound, and the only previous way
        // to spell it was to name a class and hope it was last: the heap histogram sized
        // its tables with cn1_array_3_id_java_util_Vector, which stops existing the moment
        // an application does not reach java.util.Vector, so that diagnostic failed to
        // compile on any app that culls it. arrayId is one past the last id handed out,
        // so the last valid id is arrayId - 1. Nothing consumes this yet -- the histogram
        // that needed it was deleted as superseded -- and it is emitted anyway because the
        // NEXT per-class-id table wants a bound that is a fact rather than a guess.
        bld.append("#define cn1_max_class_id ");
        bld.append(arrayId - 1);
        bld.append("\n");
        // Object-header class indices of the two java.lang.String twins, after every
        // array id's index (see cn1ClazzById and cn1InitStringTwin).
        bld.append("#define cn1_header_index_java_lang_String_i8 ").append(arrayId + 1).append("\n");
        bld.append("#define cn1_header_index_java_lang_String_i16 ").append(arrayId + 2).append("\n");

        bld.append("\n\n");

        bld.append("// maps to offsets in the constant pool below\nextern int methodNameLookup[];\n");
        bldM.append("// maps to offsets in the constant pool below\nint methodNameLookup[] = {");
        first = true;
        for(BytecodeMethod m : methods) {
            if(first) {
                bldM.append("\n    ");
            } else {
                bldM.append(",\n    ");
            }
            first = false;
            bldM.append(addToConstantPool(m.getMethodName()));
        }
        bldM.append("};\n\n");
        
        // Dense bit index of every type an instanceof tests against, keyed by the id
        // rather than the name so the per-class rows below can be filled straight from
        // the supertype list appendClassOffset already produces.
        HashMap<Integer, Integer> denseByOffset = new HashMap<Integer, Integer>();
        for(Map.Entry<String, Integer> e : typeTestIds.entrySet()) {
            ByteCodeClass tc = getClassByName(e.getKey());
            if(tc != null) {
                denseByOffset.put(Integer.valueOf(tc.getClassOffset()), e.getValue());
            }
        }
        int typeTestWords = (typeTestIds.size() + 63) / 64;
        if(typeTestWords == 0) {
            // An application with no instanceof at all still has to emit a valid array.
            typeTestWords = 1;
        }
        long[][] typeTestRows = new long[classes.size()][typeTestWords];

        ArrayList<Integer> instances = new ArrayList<>();
        int counter = 0;
        for(ByteCodeClass bc : classes) {
            bldM.append("int classInstanceOfArr");
            bldM.append(counter);
            bldM.append("[] = {");
            appendClassOffset(bc, instances);
            
            for(Integer i : instances) {
                bldM.append(i);
                bldM.append(", ");
            }

            // Same row the scan would have walked, precomputed. The class is an
            // instance of itself, which the scan never sees because instanceofFunction
            // answers the identity case before it reaches the list.
            long[] row = typeTestRows[counter];
            Integer selfDense = denseByOffset.get(Integer.valueOf(bc.getClassOffset()));
            if(selfDense != null) {
                row[selfDense.intValue() >> 6] |= 1L << (selfDense.intValue() & 63);
            }
            for(Integer i : instances) {
                Integer d = denseByOffset.get(i);
                if(d != null) {
                    row[d.intValue() >> 6] |= 1L << (d.intValue() & 63);
                }
            }

            counter++;
            instances.clear();
            bldM.append("-1};\n");
        }

        bld.append("#define CN1_TYPETEST_WORDS ");
        bld.append(typeTestWords);
        bld.append("\n#define CN1_TYPETEST_ROWS ");
        bld.append(classes.size());
        bld.append("\nextern const unsigned long long cn1TypeTestBits[];\n");
        bldM.append("\n// Bit d of row c is set when class c is an instance of the type\n");
        bldM.append("// holding dense index d. See Parser.typeTestIds.\n");
        bldM.append("const unsigned long long cn1TypeTestBits[] = {");
        for(int r = 0 ; r < typeTestRows.length ; r++) {
            bldM.append("\n    ");
            for(int w = 0 ; w < typeTestWords ; w++) {
                bldM.append("0x");
                bldM.append(unsignedHex(typeTestRows[r][w]));
                bldM.append("ULL, ");
            }
        }
        bldM.append("\n};\n\n");
        bld.append("extern int *classInstanceOf[];\n");
        bldM.append("int *classInstanceOf[");
        bldM.append(classes.size());
        bldM.append("] = {");
        first = true;
        int classCount = classes.size();
        for(counter = 0 ; counter < classCount ; counter++) {
            if(first) {
                bldM.append("\n    ");
            } else {
                bldM.append(",\n    ");
            }
            first = false;
            bldM.append("classInstanceOfArr");
            bldM.append(counter);
        }
        bldM.append("};\n\n");
        
        bld.append("#define CN1_CONSTANT_POOL_SIZE ");
        bld.append(constantPool.size());
        bld.append("\n\nextern const char * const constantPool[];\n");

        bldM.append("\n\nconst char * const constantPool[] = {\n");
        first = true;
        int offset = 0;
        for(String con : constantPool) {
            if(first) {
                bldM.append("\n    \"");
            } else {
                bldM.append(",\n    \"");
            }
            first = false;            
            try {
                bldM.append(encodeString(con));
            } catch(Throwable t) {
                t.printStackTrace();
                System.out.println("Error writing the constant pool string: '" + con + "'");
                System.exit(1);
            }
            bldM.append("\" /* ");
            bldM.append(offset);
            offset++;
            bldM.append(" */");
        }
        bldM.append("};\n\nint classListSize = ");
        bldM.append(classes.size());
        bldM.append(";\n");

        for(ByteCodeClass bc : classes) {
            bldM.append("extern struct clazz class__");
            bldM.append(bc.getClsName().replace('/', '_').replace('$', '_').replace('-', '_'));
            bldM.append(";\n");
        }
        // cn1ClazzById: the object header's class INDEX (classId + 1) -> descriptor, for
        // every class and every array class this program has. Index 0 is "no class".
        // The index is 16 bits wide (CN1_OBJ_HEADER_FIELDS); refuse a program whose
        // numbering does not fit rather than wrap an id onto another class.
        // The two java.lang.String twins (cn1InitStringTwin) share String's classId and take
        // the two indices after every array id.
        int maxId = arrayId + 2;
        if (maxId > 0xFFFF) {
            throw new IllegalStateException("Too many classes for the 16-bit object header class "
                    + "index: " + classes.size() + " classes need ids up to " + maxId
                    + " (limit 65535)");
        }
        String[] primitives = {"JAVA_BOOLEAN", "JAVA_CHAR", "JAVA_BYTE", "JAVA_SHORT", "JAVA_INT",
                "JAVA_LONG", "JAVA_FLOAT", "JAVA_DOUBLE"};
        for (ByteCodeClass bc : classes) {
            String n = bc.getClsName().replace('/', '_').replace('$', '_').replace('-', '_');
            for (int dim = 1; dim <= 3; dim++) {
                if (ByteCodeClass.emitsArrayClass(n, dim)) {
                    bldM.append("extern struct clazz class_array").append(dim).append("__").append(n).append(";\n");
                }
            }
        }
        bldM.append("extern struct clazz ClazzClazz;\n");
        // Read by instanceofFunction; the trailing entry keeps the array non-empty.
        bldM.append("const int cn1RefArrayComponent[] = {").append(components).append("0};\n");
        // STATIC ENTRIES ONLY FOR OBJECTS NOBODY STAMPS. Every other entry is written the
        // first time an object of that class is stamped (cn1ObjSetClass), so the table no
        // longer references every class descriptor -- a reference that kept each class's
        // constructor, mark function and methods alive through the link. What stays static
        // is what exists without a stamp: class objects (their headers are compile-time
        // constants), the String twins and the tagged boxes' proxies (the same), and the
        // primitive arrays, whose descriptors name no element class and so pin nothing.
        // Sized for every index, so a stamp can fill any of them.
        // An interp-host build keeps a block of indices past the last class for
        // descriptors synthesized at run time (an interpreted subclass gets a copy of
        // its parent's clazz with its own vtable). A copy that kept the parent's index
        // would round-trip through the 16-bit object header back to the PARENT, and
        // every virtual call on it would dispatch through the parent's vtable.
        int dynamicIndices = BytecodeMethod.isInterpHost() ? 1024 : 0;
        bldM.append("\n\nstruct clazz* cn1ClazzById[").append(maxId + 1 + dynamicIndices).append("] = {\n    [0] = 0");
        String[] alwaysPresent = {"java_lang_Class", "java_lang_Object", "java_lang_String",
                "java_lang_Integer", "java_lang_Long", "java_lang_Double", "java_lang_Float",
                "java_lang_Character", "java_lang_Short"};
        for (ByteCodeClass bc : classes) {
            String n = bc.getClsName().replace('/', '_').replace('$', '_').replace('-', '_');
            if (java.util.Arrays.asList(alwaysPresent).contains(n)) {
                bldM.append(",\n    [cn1_class_id_").append(n).append(" + 1] = &class__").append(n);
            }
        }
        for (String p : primitives) {
            for (int dim = 1; dim <= 3; dim++) {
                bldM.append(",\n    [cn1_array_").append(dim).append("_id_").append(p)
                        .append(" + 1] = &class_array").append(dim).append("__").append(p);
            }
        }
        // The runtime's descriptor for class objects (nativeMethods.m), classId
        // cn1_array_start_offset -- an id no array takes.
        bldM.append(",\n    [cn1_array_start_offset + 1] = &ClazzClazz");
        bldM.append(",\n    [cn1_header_index_java_lang_String_i8] = &class__java_lang_String_i8");
        bldM.append(",\n    [cn1_header_index_java_lang_String_i16] = &class__java_lang_String_i16");
        bldM.append("};\nconst int cn1ClazzByIdCount = ").append(maxId + 1 + dynamicIndices).append(";\n");
        if (dynamicIndices > 0) {
            bldM.append("const int cn1ClazzByIdFirstDynamic = ").append(maxId + 1).append(";\n");
        }

        bldM.append("\n\nstruct clazz* classesList[] = {");
        first = true;
        for(ByteCodeClass bc : classes) {
            if(first) {
                bldM.append("\n    ");
            } else {
                bldM.append(",\n    ");
            }
            first = false;
            bldM.append("    &class__");
            bldM.append(bc.getClsName().replace('/', '_').replace('$', '_').replace('-', '_'));
        }
        bldM.append("};\n\n\n");
        
        // generate the markStatics method
        for(ByteCodeClass bc : classes) {
            bc.appendStaticFieldsExtern(bldM);
        }        
        // Eager class initialization: see ByteCodeClass.isEagerInitEligible. Emitted
        // here because this is the one generated file that lists every class.
        bldM.append("\n\n");
        for(ByteCodeClass bc : classes) {
            if(bc.isEagerInitEligible()) {
                bldM.append("extern CN1_CLINIT_ATTR void __STATIC_INITIALIZER_").append(bc.getClsName())
                    .append("(CODENAME_ONE_THREAD_STATE);\n");
            }
        }
        // Two phases. Classes with no <clinit> only build tables and run first, before
        // anything else in initConstantPool. Classes with a PURE <clinit> run Java --
        // they allocate arrays and read string literals -- so they run once the
        // constant pool is published, still before any other Java.
        bldM.append("void cn1EagerInitClasses(CODENAME_ONE_THREAD_STATE) {\n");
        for(ByteCodeClass bc : classes) {
            if(bc.isEagerInitEligible() && !bc.hasClinit()) {
                bldM.append("    __STATIC_INITIALIZER_").append(bc.getClsName()).append("(threadStateData);\n");
            }
        }
        bldM.append("}\n");
        bldM.append("void cn1EagerInitPureClasses(CODENAME_ONE_THREAD_STATE) {\n");
        for(ByteCodeClass bc : classes) {
            if(bc.isEagerInitEligible() && bc.hasClinit()) {
                bldM.append("    cn1RunEagerInitializer(threadStateData, __STATIC_INITIALIZER_").append(bc.getClsName())
                    .append(", \"").append(bc.getClsName()).append("\");\n");
            }
        }
        bldM.append("}\n");
        bldM.append("\n\nextern int recursionKey;\nvoid markStatics(CODENAME_ONE_THREAD_STATE) {\n    recursionKey++;\n");
        for(ByteCodeClass bc : classes) {
            bc.appendStaticFieldsMark(bldM);
        }        
        bldM.append("}\n\n");
        
        
        bld.append("\n\n#endif // __CN1_CLASS_METHOD_INDEX_H__\n");        
        
        FileOutputStream fos = new FileOutputStream(new File(outputDirectory, "cn1_class_method_index.h"));
        fos.write(bld.toString().getBytes(StandardCharsets.UTF_8));
        fos.close();
        ByteCodeTranslator.sourceManifest.recordGenerated("cn1_class_method_index.h");
        fos = new FileOutputStream(new File(outputDirectory, "cn1_class_method_index.m"));
        fos.write(bldM.toString().getBytes(StandardCharsets.UTF_8));
        fos.close();
        ByteCodeTranslator.sourceManifest.recordGenerated("cn1_class_method_index.m");
    }
    
    private static String encodeString(String con) {
        String str = con.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
        return encodeStringSlashU(str);
    }
    
    private static String encodeStringSlashU(String str) {
        int len = str.length();
        char[] chr = str.toCharArray();
        for(int iter = 0 ; iter < len ; iter++) {
            char c = chr[iter];
            if(c > 127 || c < 32) {
                // needs encoding... Verify there are no more characters to encode
                StringBuilder d = new StringBuilder();
                for(int internal = 0 ; internal < len ; internal++) {
                    c = chr[internal];
                    if(c > 127 || c < 32) {
                        d.append("~~u");
                        d.append(fourChars(Integer.toHexString(c)));
                    } else {
                        d.append(c);
                    }
                }
                return d.toString();
            }
        }
        return str;
    }
    
    private static String fourChars(String s) {
        switch(s.length()) {
            case 1: 
                return "000" + s;
            case 2: 
                return "00" + s;
            case 3: 
                return "0" + s;
        }
        return s;
    }
    
    public static void writeOutput(File outputDirectory) throws Exception {
        // Field updaters and service providers: classes generated from what the parse
        // found, which every later pass has to see as if they had been read.
        RuntimeLowering.writeSynthetics(outputDirectory);
        // Must run before anything is emitted: the instanceof call sites bake the
        // dense bit index in, so the assignment has to exist before the first one.
        collectTypeTests();
    
        if(ByteCodeTranslator.verbose) {
            System.out.println("outputDirectory is: " + outputDirectory.getAbsolutePath() );
        }
        if(ByteCodeClass.getMainClass()==null){
			System.out.println("Error main class is not defined. The main class name is expected to have a public static void main(String[]) method and it is assumed to reside in the com.package.name directory");
			System.exit(1);
		}
        String file = "Unknown File";
        List<ByteCodeClass> javascriptClassPool = ByteCodeTranslator.output
                == ByteCodeTranslator.OutputType.OUTPUT_TYPE_JAVASCRIPT
                ? new ArrayList<ByteCodeClass>(classes) : null;
        try {
            for(ByteCodeClass bc : classes) {
                // special case for an object
                if(bc.getClsName().equals("java_lang_Object")) {
                    continue;
                }
                file = bc.getClsName();
                bc.setBaseClassObject(getClassByName(bc.getBaseClass()));
                List<ByteCodeClass> lst = new ArrayList<>();
                for(String s : bc.getBaseInterfaces()) {
					ByteCodeClass byteCode = getClassByName(s);
					if(byteCode == null){
					  System.out.println("Error while working with the class: " + s+" file:"+file+" no class definition");
					} else {
						lst.add(getClassByName(s));
					}
                }
                bc.setBaseInterfacesObject(lst);
            }
            boolean foundNewUnitTests = true;
            while (foundNewUnitTests) {
                foundNewUnitTests = false;
                for (ByteCodeClass bc : classes) {
                    if (!bc.isUnitTest() && bc.getBaseClassObject() != null && bc.getBaseClassObject().isUnitTest()) {
                        bc.setIsUnitTest(true);
                        foundNewUnitTests = true;
                    }
                }
            }

            // load the native sources (including user native code)
            // We need to load native sources before we clear any unmarked classes
            // because a native source may be the only thing referencing a class,
            // and the class may be purged before it even has a shot.
            readNativeFiles(outputDirectory);
            // Snapshot the project's native sources BEFORE the per-class .c/.h are
            // written into the same directory: what is here now is exactly the
            // hand-written and builder-injected code the verifier has to judge, with
            // none of the translator's own output to confuse it.
            List<File> handWrittenNativeSources =
                    NativeSignatureVerifier.listNativeSources(outputDirectory);

            for(ByteCodeClass bc : classes) {
                file = bc.getClsName();
                bc.updateAllDependencies();
            }
            int neliminated = 0;
            InterpHostScope.prepare(classes);
            if (BytecodeMethod.isInterpHost() && !InterpHostScope.isScoped()) {
                // Device runtime host build: keep every class. The reachability
                // graph is rooted in the host app's own code, but the code that
                // actually matters hasn't been written yet -- it gets pushed
                // from a developer's machine at runtime and may call any part
                // of the API. Culling here would produce an app that works
                // until someone's pushed program touches a class the host
                // itself never mentions.
                //
                // The method-level cull below is already disabled, because
                // interpHost forces optimizerOn off (see BytecodeMethod).
                neliminated += eliminateMethodsReferencingAbsentClasses();
                // Recompute after the pass: a class's #include list is derived
                // from its surviving methods' dependencies, so without this the
                // class would still include the header of the absent class
                // whose only reference we just removed.
                for (ByteCodeClass bc : classes) {
                    file = bc.getClsName();
                    bc.updateAllDependencies();
                }
                // Mark everything without culling anything. Marking is what
                // populates the constant pool, whose size is fixed in the index
                // header before any class is emitted -- see markAll.
                ByteCodeClass.markAll(classes, nativeSources);
                if (ByteCodeTranslator.verbose) {
                    System.out.println("Interp host build: retaining all "
                            + classes.size() + " classes (dead code elimination disabled)");
                }
            } else {
                ByteCodeClass.markDependencies(classes, nativeSources);
                if (InterpHostScope.isScoped()) {
                    // Scoped interp host: the classes the interpreter may call are roots,
                    // everything else is culled as in an ordinary build.
                    ByteCodeClass.markScopedRoots(classes);
                }
                Set<ByteCodeClass> unmarked = new HashSet<>(classes);
                classes = ByteCodeClass.clearUnmarked(classes);
                classes.forEach(unmarked::remove);
                for (ByteCodeClass removedClass : unmarked) {
                    removedClass.setEliminated(true);
                    neliminated++;
                }
            }
            // On the raw bytecode, before any fusion pass below rewrites instructions:
            // see ByteCodeClass.isEagerInitEligible.
            ByteCodeClass.computeInitReferences(classes);
            // Until computeInstantiated runs below, every class counts as instantiated.
            ByteCodeClass.resetInstantiated();
            ByteCodeClass.computePureClinits(classes);
            // Real-time tasks must not allocate in steady state. Raw bytecode again, and
            // before anything can drop or rewrite the instructions it looks for.
            RealtimeAllocationVerifier.run(classes);
            // Also on the raw bytecode, where every field access is still a plain
            // GETFIELD/PUTFIELD: see DeadFieldElimination. Not for the JavaScript target
            // (its own field model), and not under on-device debugging, whose sidecar
            // shows every field the source declares.
            if (BytecodeMethod.optimizerOn
                    && ByteCodeTranslator.output != ByteCodeTranslator.OutputType.OUTPUT_TYPE_JAVASCRIPT
                    && !BytecodeMethod.isInterpHost()
                    && !"true".equalsIgnoreCase(Util.getProperty("cn1.onDeviceDebug", "false"))) {
                DeadFieldElimination.run(classes, nativeSources);
            }

            // Fuse all-String StringBuilder concat chains into String.cn1ConcatN
            // BEFORE the cull, not during code generation.
            //
            // The cull decides what to keep from the dependency graph, and the graph
            // is only told about a call when the instruction is added. A rewrite that
            // runs later -- inside BytecodeMethod.optimize(), which happens during
            // generateCCode -- inserts calls to methods the cull has already deleted,
            // and a deleted method is emitted as `return 0;`. That is not a build
            // error: the rewritten call silently answered null, java.io.File got a
            // null path, and the translator died in File.getParentFile with a SIGSEGV
            // nowhere near the rewrite. Running here, the references exist before
            // anything is eliminated. See BytecodeMethod.lowerIteratorCalls.
            if (BytecodeMethod.optimizerOn) {
                LocalReceiverTypes.resolveFactories(getNativeSymbolIndex(nativeSources));
                iteratorStackCensus();
                for (ByteCodeClass ownershipClass : classes) {
                    for (BytecodeMethod method : ownershipClass.getMethods()) method.analyzeBuilderOwnership();
                }
                for (ByteCodeClass ownershipClass : classes) {
                    for (BytecodeMethod method : ownershipClass.getMethods()) method.freezeBuilderOwnership();
                }
                // A loop of its own, and before the one below: a frame-exit retirement
                // candidate is decided by reading the bodies of the methods called on
                // the object, so EVERY body has to be raw while ANY candidate is
                // decided. See BytecodeMethod.freezeRetireCandidates.
                if (ByteCodeTranslator.output != ByteCodeTranslator.OutputType.OUTPUT_TYPE_JAVASCRIPT) {
                    // Also on raw bodies: which final fields some method other than a
                    // constructor writes, so ThisFieldHoist never caches one of them.
                    ThisFieldHoist.recordFieldWrites(classes);
                    for (ByteCodeClass retireCls : classes) {
                        for (BytecodeMethod retireMtd : retireCls.getMethods()) {
                            retireMtd.freezeRetireCandidates();
                        }
                    }
                }
                for (ByteCodeClass fuseCls : classes) {
                    for (BytecodeMethod fuseMtd : fuseCls.getMethods()) {
                        // These rewrites preserve local-stack semantics but introduce
                        // instructions outside the raw-bytecode eligibility whitelist.
                        // Prove the frame requirement before replacing that bytecode.
                        fuseMtd.freezeFramelessEligibility();
                        // BEFORE lowerIteratorCalls, which retypes the very calls this
                        // recognises: after it they are INVOKEVIRTUAL on the concrete
                        // iterator and the for-each shape no longer matches.
                        // The C intrinsic first: it removes the iterator entirely where
                        // it applies, so a buffer offer would be dead weight there.
                        if (ByteCodeTranslator.output != ByteCodeTranslator.OutputType.OUTPUT_TYPE_JAVASCRIPT) {
                            fuseMtd.fuseStreams();
                            fuseMtd.intrinsifyForEach();
                            fuseMtd.markStackIterators();
                        }
                        fuseMtd.lowerIteratorCalls();
                        fuseMtd.elideToCharArrayScans();
                    }
                }
            }

            // loop over methods and start eliminating the body of unused methods
            if (BytecodeMethod.optimizerOn) {
                if(ByteCodeTranslator.verbose) {
                    System.out.println("Optimizer On: Removing unused methods and classes...");
                }
                Date now = new Date();
                neliminated += eliminateUnusedMethods();
                Date later = new Date();
                long dif = later.getTime()-now.getTime();
                if(ByteCodeTranslator.verbose) {
                    System.out.println("unused Method cull removed "+neliminated+" methods in "+(dif/1000)+" seconds");
                }
                // What the cull left because something "calls" it, but nothing reachable
                // does: dead cycles and long dead chains. See ReachabilityCull. The C
                // targets only -- JavaScript runs its own, stricter RTA below.
                // -Dcn1.reachabilityCull=false restores the cull's answer alone.
                if (ByteCodeTranslator.output != ByteCodeTranslator.OutputType.OUTPUT_TYPE_JAVASCRIPT
                        && !"false".equalsIgnoreCase(Util.getProperty("cn1.reachabilityCull", "true"))) {
                    long reachStart = System.currentTimeMillis();
                    int unreachable = ReachabilityCull.run(classes, dependencyGraph, nativeSources, nativeHeaders);
                    // Drop the classes that no longer have a caller, and whatever their
                    // removal leaves without one.
                    int followUp = unreachable > 0 ? eliminateUnusedMethods(true, 0) : 0;
                    neliminated += unreachable + followUp;
                    if (ByteCodeTranslator.verbose) {
                        System.out.println("reachability cull removed " + unreachable + " methods (+" + followUp
                                + " after the class cull) in " + (System.currentTimeMillis() - reachStart) + " ms");
                    }
                }
            }

            // JavaScript-target-only Rapid Type Analysis pass. Runs AFTER
            // the existing desc.name-keyed culler so we start from an
            // already-pruned class list. RTA only eliminates additional
            // methods the conservative graph considered "used" because
            // some OTHER class with the same name+desc was invoked; it
            // never resurrects methods the earlier pass removed. Gated
            // on OUTPUT_TYPE_JAVASCRIPT because the iOS runtime relies on
            // different dispatch mechanics and may break under stricter
            // reachability.
            // Unconditionally, and BEFORE the RTA decision: the suspension
            // analysis below reads what RTA published, and skipping RTA must
            // mean "no information", not "the previous application's answer".
            if (ByteCodeTranslator.output == ByteCodeTranslator.OutputType.OUTPUT_TYPE_JAVASCRIPT) {
                JavascriptReachability.resetExportedFacts();
            }
            // The C targets keep the conservative culler's answer for what is EMITTED, but
            // the dispatch switches take RTA's instantiated set to decide which receivers
            // get a direct arm: see ByteCodeClass.computeInstantiated. After the method
            // cull, so the analysis starts from what survived it.
            // -Dcn1.dispatchRta=false skips it, leaving every class a candidate for an arm.
            if (BytecodeMethod.optimizerOn
                    && ByteCodeTranslator.output != ByteCodeTranslator.OutputType.OUTPUT_TYPE_JAVASCRIPT
                    && !"false".equalsIgnoreCase(Util.getProperty("cn1.dispatchRta", "true"))) {
                ByteCodeClass.computeInstantiated(classes, nativeSources);
                // Cones memoised earlier counted every class as instantiated.
                cn1InvalidateDevirtMemo();
            }
            // In open-world output RTA treats every kept class and method as a root
            // (JavascriptReachability.seedRoots), so it still prunes the rest and still
            // keeps what only JavaScript calls (JSO callbacks, timer handlers).
            if (BytecodeMethod.optimizerOn
                    && ByteCodeTranslator.output == ByteCodeTranslator.OutputType.OUTPUT_TYPE_JAVASCRIPT
                    && System.getProperty("parparvm.js.rta.off") == null) {
                Date rtaStart = new Date();
                int rtaEliminated = JavascriptReachability.run(
                        classes, javascriptClassPool, nativeSources);
                Date rtaEnd = new Date();
                long rtaDif = rtaEnd.getTime() - rtaStart.getTime();
                if (ByteCodeTranslator.verbose) {
                    System.out.println("JS RTA pass removed " + rtaEliminated + " additional methods in "
                            + (rtaDif / 1000) + " seconds");
                }
                neliminated += rtaEliminated;
            }

            // Unsupported instructions in dead library methods are harmless.
            // Diagnose surviving methods before optimizers/code generators see
            // the incomplete instruction stream for an unsupported bootstrap.
            for (ByteCodeClass bc : classes) {
                if (!bc.isEliminated()) {
                    for (BytecodeMethod method : bc.getMethods()) method.verifySupportedBootstraps();
                }
            }

            // JavaScript-target-only suspension analysis: decide which
            // surviving methods can be emitted as plain ``function``
            // (no generator allocation / no yield*) vs which must stay
            // as ``function*``. Must run after RTA so eliminated
            // methods don't pollute the analysis.
            if (ByteCodeTranslator.output == ByteCodeTranslator.OutputType.OUTPUT_TYPE_JAVASCRIPT) {
                Date suspStart = new Date();
                int syncCount = JavascriptSuspensionAnalysis.run(classes, outputDirectory);
                Date suspEnd = new Date();
                if (ByteCodeTranslator.verbose) {
                    System.out.println("JS suspension analysis: " + syncCount
                            + " methods classified synchronous in "
                            + ((suspEnd.getTime() - suspStart.getTime()) / 1000) + " seconds");
                }
            }

            if (ByteCodeTranslator.output == ByteCodeTranslator.OutputType.OUTPUT_TYPE_JAVASCRIPT) {
                JavascriptBundleWriter.write(outputDirectory, classes);
            } else {
                // Opt-in (CN1_NATIVE_VERIFY / -Dparparvm.nativeVerify), and a no-op
                // otherwise: before a line of C is emitted, every native method that
                // survived into this program must have an implementation the
                // generated code can actually call. The JavaScript target has its
                // own registry (JavascriptNativeRegistry) and reports its own
                // missing natives, so it is not run through this.
                verifyNativeMethods(handWrittenNativeSources);

                // Interp-host builds emit and register a rank 1--3 array clazz
                // for every host class, matching the class rows the symbol
                // sidecar already advertises. Without this a pushed program's
                // `new HostType[1]` or `HostType[].class` would resolve to an
                // id whose registry entry is absent -- classObjectById returns
                // null and newObjectArray falls back to Object[]. Seeded here,
                // once, so every gate downstream (getArrayClazz, the array
                // struct emission loop, the extern block, the vtable
                // initializer, the id-to-clazz registration) sees a matching
                // arrayTypes entry. No-op outside interp-host.
                //
                // It must run BEFORE generateClassAndMethodIndexHeader: that
                // header defines cn1_array_N_id_X only where emitsArrayClass
                // says the array exists, and emitsArrayClass reads arrayTypes.
                // Seeded after it, every class file emitted a class_arrayN__X
                // descriptor naming an id the header never defined, and an
                // interp-host build failed in the C compiler
                // (InterpHostVtableSynthesisIntegrationTest).
                ByteCodeClass.seedInterpHostArrayTypes(classes);

                generateClassAndMethodIndexHeader(outputDirectory);
                RuntimeLowering.pruneCulledSynthetics(outputDirectory);

                boolean concatenate = "true".equals(Util.getProperty("concatenateFiles", "false"));
                ConcatenatingFileOutputStream cos = concatenate ? new ConcatenatingFileOutputStream(outputDirectory) : null;

                for(ByteCodeClass bc : classes) {
                    file = bc.getClsName();
                    writeFile(bc, outputDirectory, cos);
                }
                if (cos != null) cos.realClose();

                if (BytecodeMethod.isOnDeviceDebug()) {
                    writeSymbolSidecar(outputDirectory);
                }
            }
        } catch(NativeSignatureVerifier.VerificationFailedException t) {
            // Not a translation failure: the report above already says exactly which
            // native methods are wrong and what to write instead. Naming whichever
            // class the loop happened to be on, and dumping a stack into the build
            // log, would bury it.
            throw t;
        } catch(Throwable t) {
            System.out.println("Error while working with the class: " + file);
            t.printStackTrace();
            if(t instanceof Exception) {
                throw (Exception)t;
            }
            // Errors (notably OutOfMemoryError while emitting a very large
            // bundle) previously fell through here, so the translator exited
            // 0 with a half-written dist (e.g. parparvm_runtime.js but no
            // worker.js / translated_app.js). Rethrow so the caller fails
            // loudly instead of shipping a truncated app bundle.
            if(t instanceof Error) {
                throw (Error)t;
            }
            throw new RuntimeException(t);
        }
        finally { cleanup(); }
    }
    
    private static void readNativeFiles(File outputDirectory) throws IOException {
        nativeHeaders = null;
        File[] mFiles = Util.listFiles(outputDirectory, file ->
                file.getName().endsWith(".m") || file.getName().endsWith("." + ByteCodeTranslator.output.extension()));
        if(mFiles == null) {
            return;
        }
        nativeSources = new String[mFiles.length];
        int size = 0;
        if(ByteCodeTranslator.verbose) {
            System.out.println(mFiles.length + " native files");
        }
        for(int iter = 0 ; iter < mFiles.length ; iter++) { 
        	FileInputStream fi = new FileInputStream(mFiles[iter]);
            DataInputStream di = new DataInputStream(fi);
            int len = (int)mFiles[iter].length();
            size += len;
            byte[] dat = new byte[len];
            di.readFully(dat);
            fi.close();
            nativeSources[iter] = new String(dat, StandardCharsets.UTF_8);
        }
        if(ByteCodeTranslator.verbose) {
            System.out.println("Native files total "+(size/1024)+"K");
        }
        // The hand-written headers, for ReachabilityCull's allocation scan: runtime headers
        // allocate classes no bytecode names (cn1_globals.h creates NullPointerException,
        // ClassCastException, OutOfMemoryError...). Only hand-written ones are here yet --
        // the generated class headers are written after the cull.
        File[] hFiles = Util.listFiles(outputDirectory, file -> file.getName().endsWith(".h"));
        nativeHeaders = new String[hFiles == null ? 0 : hFiles.length];
        for (int iter = 0; iter < nativeHeaders.length; iter++) {
            byte[] dat = new byte[(int) hFiles[iter].length()];
            FileInputStream hi = new FileInputStream(hFiles[iter]);
            new DataInputStream(hi).readFully(dat);
            hi.close();
            nativeHeaders[iter] = new String(dat, StandardCharsets.UTF_8);
        }
        // Every reader of these arrays asks "does the C side name this", so they see the
        // natives as the compiler will: without a feature the builder left switched off.
        // See NativeFeatureFilter.
        if (NativeFeatureFilter.enabled()) {
            long filterStart = System.currentTimeMillis();
            String[][] filtered = NativeFeatureFilter.filterAll(nativeSources, nativeHeaders);
            nativeSources = filtered[0];
            nativeHeaders = filtered[1];
            if (ByteCodeTranslator.verbose) {
                System.out.println("native feature filter in " + (System.currentTimeMillis() - filterStart) + " ms");
            }
        }
    }

    private static String[] nativeHeaders;

    /**
     * Fails the translation when a native method that survived into this program has
     * no C implementation, or has one whose prototype the generated call site would
     * not match.
     *
     * <p><b>Does nothing unless asked.</b> {@code -Dparparvm.nativeVerify} or
     * {@code CN1_NATIVE_VERIFY} has to select {@code strict} or {@code warn}; the
     * default is off, so an app that builds today keeps building even if it carries
     * a native declaration nobody implements. Codename One's CI sets the environment
     * variable for the whole job, which is where the check actually runs.</p>
     *
     * <p>When it does run it covers EVERY native method of every surviving class,
     * not just the ones the dead-code pass kept: a native method is kept alive
     * precisely by its symbol appearing in the native sources (see
     * {@link BytecodeMethod#isMethodUsedByNative}), so a misspelled implementation
     * makes the method look unused and it is dropped. Keying the check on "survived
     * elimination" would therefore skip exactly the methods it exists to catch.</p>
     *
     * @param handWrittenNativeSources the project's native sources as they were
     *        before the translator wrote its own C into the same directory
     */
    private static void verifyNativeMethods(List<File> handWrittenNativeSources) throws IOException {
        NativeSignatureVerifier.Mode mode = NativeSignatureVerifier.mode();
        if (mode == NativeSignatureVerifier.Mode.OFF) {
            return;
        }
        List<NativeSignatureVerifier.Signature> required =
                new ArrayList<NativeSignatureVerifier.Signature>();
        for (ByteCodeClass bc : classes) {
            for (BytecodeMethod m : bc.getMethods()) {
                if (m.isNative()) {
                    required.add(m.getNativeSignature());
                }
            }
        }
        if (required.isEmpty()) {
            return;
        }
        NativeSignatureVerifier.SourceIndex index = new NativeSignatureVerifier.SourceIndex(
                handWrittenNativeSources, NativeSignatureVerifier.bundledRuntimeSources());
        List<NativeSignatureVerifier.Problem> problems =
                NativeSignatureVerifier.verify(required, index);
        if (problems.isEmpty()) {
            if (ByteCodeTranslator.verbose) {
                System.out.println("Native signature check: " + required.size()
                        + " native method(s) verified against " + index.size()
                        + " C definition(s).");
            }
            return;
        }
        // Warnings are collapsed to one line here on purpose: they are near-miss C
        // functions nothing calls, which in an app build almost always live in a port
        // or a cn1lib the app author did not write. Listing them in full would bury
        // the errors that ARE theirs. scripts/check-native-signatures.sh prints them.
        int fatal = NativeSignatureVerifier.report(problems, mode,
                required.size() + " native methods", false);
        if (fatal > 0) {
            throw new NativeSignatureVerifier.VerificationFailedException(
                    "Native signature check failed: " + fatal
                    + " native method(s) have no callable C implementation."
                    + " Fix the names listed above, or set parparvm.nativeVerify /"
                    + " CN1_NATIVE_VERIFY to 'warn' to downgrade this to a warning.");
        }
    }

    private static int eliminateUnusedMethods() {
        return(eliminateUnusedMethods(false, 0));
    }

    private static int eliminateUnusedMethods(boolean forceFound, int depth) {
        int nfound = cullMethods();
        nfound += cullClasses(nfound>0 || forceFound, depth);
        return(nfound);
    }

    private static int cullMethods() {
        cn1InvalidateDevirtMemo();
        int nfound = 0;
        for(ByteCodeClass bc : classes) {
            bc.unmark();
            // java.lang.Object (no base class) is the dispatch root and stays whole. An
            // interface is culled like a class, but only for the methods with a body --
            // default and static ones -- since an abstract method has nothing to remove.
            // Skipping interfaces outright kept every default method alive, and through
            // it everything the body references: a default Collection.stream() put the
            // whole stream implementation into every native application.
            if(bc.getBaseClass() == null && !bc.isIsInterface()) {
                continue;
            }
            // Open-world output: every method of a kept class may be called by code
            // translated later, which no call graph here can see.
            if(JavascriptOpenWorld.keepsClass(bc.getClsName())) {
                continue;
            }
            for(BytecodeMethod mtd : bc.getMethods()) {
                if(bc.isIsInterface() && mtd.isAbstract() && !mtd.isStatic()) {
                    continue;
                }
                // Pure-Java twins that the JS runtime's bindNative delegates call
                // (getImpl/putImpl/toStringImpl/valueOfHeap...): no bytecode call
                // site exists, so without this keep they would be culled and the
                // JS delegation would throw ReferenceError. Kept on all targets --
                // the C natives use some of them as fallbacks too.
                if(JavascriptNativeRegistry.isRuntimeDelegateTarget(bc.getClsName(), mtd.getMethodName())) {
                    continue;
                }
                if(mtd.isEliminated() || mtd.isMain() || mtd.getMethodName().equals("__CLINIT__") || mtd.getMethodName().equals("finalize") || mtd.isNative()) {
                    if (!mtd.isEliminated() && mtd.getMethodName().contains("yield")) {
                        if(ByteCodeTranslator.verbose) {
                            System.out.println("Not eliminating method ");
                            System.out.println("main="+mtd.isMain()+", isNative="+mtd.isNative());
                        }
                    }
                    continue;
                }
                // Preserve virtual-root methods of java.lang.Object when
                // on-device-debug is on. jdb's `print` formats objects by
                // calling Object.toString, and a debugger user can ask to
                // invoke equals/hashCode/etc. without a static call site
                // to keep their body alive on its own.
                if (BytecodeMethod.isOnDeviceDebug()
                        && "java_lang_Object".equals(bc.getClsName())
                        && !mtd.isStatic()) {
                    continue;
                }
                // Scoped interp host: the interpreter calls a bound method through its
                // thunk, by name, so it is a root whatever the call graph says.
                if (InterpHostScope.isBoundRoot(bc, mtd)) {
                    continue;
                }

                if(!isMethodUsed(mtd, bc)) {
                    if(isMethodUsedByBaseClassOrInterface(mtd, bc)) {
                        continue;
                    }
                    mtd.setEliminated(true);
                    dependencyGraph.removeMethod(mtd);
                    nfound++;
                }
            }

        }
        return nfound;
    }

    private static boolean isMethodUsedByBaseClassOrInterface(BytecodeMethod mtd, ByteCodeClass cls) {
        boolean b = checkMethodUsedByBaseClassOrInterface(mtd, cls.getBaseClassObject());
        if(b) {
            return true;
        }
        for(ByteCodeClass bc : cls.getBaseInterfacesObject()) {
            b = checkMethodUsedByBaseClassOrInterface(mtd, bc);
            if(b) {
                return true;
            }
        }
        return false;
    }

    private static boolean checkMethodUsedByBaseClassOrInterface(BytecodeMethod mtd, ByteCodeClass cls) {
        if(cls == null) {
            return false;
        }
        if(cls.getBaseInterfacesObject() != null) {
            for(ByteCodeClass bc : cls.getBaseInterfacesObject()) {
                for(BytecodeMethod m :  bc.getMethods()) {
                    if (m.isEliminated()) continue;
                    if(m.getMethodName().equals(mtd.getMethodName())) {
                        if (isMethodUsed(m, bc)) {
                            return true;
                        }
                        break;
                    }
                }
            }
        }
        for(BytecodeMethod m :  cls.getMethods()) {
            if (m.isEliminated()) continue;
            if(m.getMethodName().equals(mtd.getMethodName())) {
                if(isMethodUsed(m, cls)) {
                    return true;
                }
                break;
            }
        }
        return false;
    }

    private static int cullClasses(boolean found, int depth) {
        if(ByteCodeTranslator.verbose) {
            System.out.println("cullClasses()");
        }
        if(found && depth < 4) {
            for(ByteCodeClass bc : classes) {
                bc.updateAllDependencies();
            }   

            ByteCodeClass.markDependencies(classes, nativeSources);
            List<ByteCodeClass> tmp = ByteCodeClass.clearUnmarked(classes);

            // 2nd pass to mark classes as eliminated so that we can propagate down to each
            // method of the class to mark it eliminated so that virtual methods
            // aren't included later on when writing virtual methods
            // LinkedHashSet, not HashSet: ByteCodeClass overrides neither equals nor
            // hashCode, so a HashSet here iterates in identity-hash order. Elimination
            // is greedy and monotone -- isMethodUsed treats an already-eliminated
            // caller as no caller -- so with a cycle in the call graph the ORDER
            // decides which member of the cycle survives. Two runtimes hash
            // identities differently and culled different methods from the same
            // input; translating the translator with itself is what exposed it.
            Set<ByteCodeClass> removedClasses = new LinkedHashSet<>(classes);
            tmp.forEach(removedClasses::remove);
            int nfound = 0;
            for (ByteCodeClass cls : removedClasses) {
                nfound += cls.setEliminated(true);
                dependencyGraph.removeClass(cls.getClsName());
            }
            classes = tmp;
            return nfound + eliminateUnusedMethods(nfound > 0, depth + 1);
        }

        // Note: We may still have a lot of classes that are kept around solely because
        // they implement an interface that is used.
        // We should try to remove such classes
        return 0;
    }
    

    
    private static boolean isMethodUsed(BytecodeMethod m, ByteCodeClass cls) {
        if (!m.isEliminated() && m.isMethodUsedByNative(nativeSources, cls)) {
            return true;
        }
        // A scoped interp-host declaration is called by the interpreter through its
        // thunk, which no call graph shows; counting it as used keeps its overrides
        // (isMethodUsedByBaseClassOrInterface) for the thunk's virtual_ dispatch.
        if (!m.isEliminated() && InterpHostScope.isBoundRoot(cls, m)) {
            return true;
        }
        java.util.Collection<BytecodeMethod> callers = dependencyGraph.getCallers(m.getLookupSignature());
        for (BytecodeMethod caller : callers) {
            if(caller.isEliminated() || caller == m) {
                continue;
            }
            if(caller.isMethodUsed(m)) {
                return true;
            }
        }
        return false;
    }

    private static void writeFile(ByteCodeClass cls, File outputDir, ConcatenatingFileOutputStream writeBufferInstead) throws Exception {
        OutputStream outMain =
                // isApple(), not == OUTPUT_TYPE_IOS: the native macOS target emits
                // the same Objective-C into the same concatenated buffer, and
                // comparing against the iOS constant alone would silently drop
                // it back to one file per class.
                writeBufferInstead != null && ByteCodeTranslator.output.isApple() ?
                        writeBufferInstead :
                        new FileOutputStream(new File(outputDir, cls.getClsName() + "." + ByteCodeTranslator.output.extension()));

        if (outMain instanceof ConcatenatingFileOutputStream) {
            ((ConcatenatingFileOutputStream)outMain).beginNextFile(cls.getClsName());
        } else {
            // Only the one-file-per-class case has a file name worth recording. Under
            // concatenation the classes are bucketed into concatenated_<n> and the
            // provenance of an individual class is genuinely gone by the time the
            // compiler sees it; the manifest says so by simply not naming these.
            ByteCodeTranslator.sourceManifest.recordGenerated(
                    cls.getClsName() + "." + ByteCodeTranslator.output.extension());
        }
        if (ByteCodeTranslator.output == ByteCodeTranslator.OutputType.OUTPUT_TYPE_JAVASCRIPT) {
            outMain.write(cls.generateJavascriptCode(classes).getBytes(StandardCharsets.UTF_8));
            outMain.close();
        } else {
            outMain.write(cls.generateCCode(classes).getBytes(StandardCharsets.UTF_8));
            outMain.close();

            // we also need to write the header file for C outputs
            String headerName = cls.getClsName() + ".h";
            try(FileOutputStream outHeader = new FileOutputStream(new File(outputDir, headerName))) {
                outHeader.write(cls.generateCHeader().getBytes(StandardCharsets.UTF_8));
            }
            // The header is per-class even when the bodies are concatenated, so it is
            // always recordable -- and it is where a good share of the generated-code
            // diagnostics land, since every class that depends on this one includes it.
            ByteCodeTranslator.sourceManifest.recordGenerated(headerName);
        }
    }
    
    /**
     * Eliminates method bodies that reference a class the translation set does
     * not contain. Only used by an interp-host build.
     *
     * <p>"Keep everything" cannot be taken literally, because the runtime
     * itself does not compile under it. {@code java.lang.Throwable} declares
     * {@code printStackTrace(PrintWriter)}, and ParparVM's JavaAPI has no
     * {@code java.io.PrintWriter} at all — the reference has always dangled and
     * ordinary builds never notice because the method is unreachable and the
     * unused-method cull removes it first. With that cull off, the method
     * survives, its class emits {@code #include "java_io_PrintWriter.h"}, and
     * the build fails on a header that was never generated.</p>
     *
     * <p>So the real invariant is "keep everything that is actually
     * translatable". A method whose operands name an absent class could never
     * have been called anyway: there is no such class on the device, so no
     * pushed program can reach it either.</p>
     *
     * @return the number of methods eliminated
     */
    private static int eliminateMethodsReferencingAbsentClasses() {
        Set<String> present = new HashSet<>();
        for (ByteCodeClass bc : classes) {
            present.add(bc.getClsName());
        }
        int eliminated = 0;
        for (ByteCodeClass bc : classes) {
            for (BytecodeMethod m : bc.getMethods()) {
                if (m.isEliminated()) {
                    continue;
                }
                String reason = null;
                for (String dep : m.getDependentClasses()) {
                    if (!present.contains(dep)) {
                        reason = "absent class " + dep;
                        break;
                    }
                }
                if (reason == null) {
                    reason = unresolvableMemberOf(m);
                }
                if (reason != null) {
                    failIfLoadBearing(bc, m, reason);
                    m.setEliminated(true);
                    eliminated++;
                    if (ByteCodeTranslator.verbose) {
                        System.out.println("Interp host build: eliminating "
                                + bc.getClsName() + "." + m.getMethodName()
                                + " -- references " + reason);
                    }
                }
            }
        }
        return eliminated;
    }

    /**
     * Classes whose methods must never be stubbed out.
     *
     * <p>Everything else in an interp-host build can lose a method safely: it
     * was unreachable, or it belongs to a corner of the JDK the device does not
     * have. These are different. They are the device runtime itself, and a
     * stubbed method here does not fail -- it succeeds, quietly, doing
     * nothing.</p>
     */
    private static boolean isLoadBearingForInterp(String clsName) {
        return clsName.startsWith("com_codename1_impl_interp_")
                || clsName.startsWith("com_codename1_impl_ios_InterpIOS");
    }

    /**
     * Refuses to eliminate a method the device runtime is built on.
     *
     * <p>This exists because of a specific failure that cost real time and gave
     * no signal at all. A single call to {@code java.lang.reflect.Array
     * .getLength} -- a method ParparVM's {@code Array} does not have -- made
     * {@code InterpRuntime.run} unresolvable, so the pass eliminated it. The
     * interpreter's main loop became an empty function. Every pushed program
     * then "ran" instantly and reported success while executing none of its
     * bytecode, and nothing anywhere said otherwise.</p>
     *
     * <p>A build failure naming the method and the missing member is worth far
     * more than a working build that does nothing, so this throws.</p>
     */
    private static void failIfLoadBearing(ByteCodeClass bc, BytecodeMethod m, String reason) {
        if (!isLoadBearingForInterp(bc.getClsName())) {
            return;
        }
        throw new IllegalStateException(
                "interp-host build cannot stub " + bc.getClsName() + "." + m.getMethodName()
                + ": it references " + reason + ", and this class is the device runtime itself. "
                + "Eliminating it would produce an app that reports every pushed program as "
                + "successful while running none of it. Either add the missing member to "
                + "vm/JavaAPI, or rewrite the method to avoid it.");
    }

    /**
     * Describes the first member this method references that does not exist in
     * the translation set, or null if every reference resolves.
     *
     * <p>The class-level check above is not enough. ParparVM's JavaAPI is a
     * subset at <em>member</em> granularity too: {@code java.util.Locale} is
     * present but has no {@code ROOT}, {@code java.lang.String} is present but
     * has no {@code toLowerCase(Locale)}. Kotlin's stdlib calls both. An
     * ordinary build never notices because the calling method is unreachable
     * and the unused-method cull drops it; with that cull off the method is
     * emitted and the C references a function no header ever declares.</p>
     *
     * <p>Resolution walks the superclass chain and interfaces, so an inherited
     * member counts as present. When the owner cannot be resolved at all the
     * reference is left alone: that is either a class the class-level check
     * already caught, or an array/primitive pseudo-owner this does not model.</p>
     */
    private static String unresolvableMemberOf(BytecodeMethod m) {
        for (Instruction ins : m.getInstructions()) {
            if (ins instanceof Invoke) {
                Invoke inv = (Invoke) ins;
                ByteCodeClass owner = getClassObject(mangle(inv.getOwner()));
                if (owner == null || inv.getOwner().startsWith("[")) {
                    continue;
                }
                // The parser rewrites <init>/<clinit> to __INIT__/__CLINIT__ on
                // the method it stores, while the invoke instruction keeps the
                // JVM spelling. Comparing the two directly makes every
                // constructor call look unresolvable, which would stub out
                // every method that does `new X()`.
                String name = inv.getName();
                if ("<init>".equals(name)) {
                    name = "__INIT__";
                } else if ("<clinit>".equals(name)) {
                    name = "__CLINIT__";
                }
                BytecodeMethod target = findMethodInHierarchy(owner, name, inv.getDesc(),
                        new HashSet<String>());
                if (target == null) {
                    return "absent method " + mangle(inv.getOwner()) + "."
                            + inv.getName() + inv.getDesc();
                }
                // A static/instance disagreement is as fatal as an absent
                // method: the emitted call passes the wrong number of
                // arguments, which the C compiler rejects. ParparVM's JavaAPI
                // has real cases -- java.util.regex.Matcher.quoteReplacement is
                // declared as an instance method where the JDK specifies it
                // static, so any javac/kotlinc-compiled INVOKESTATIC against it
                // cannot be translated.
                boolean callIsStatic = inv.getOpcode() == com.codename1.tools.translator.classfile.Opcodes.INVOKESTATIC;
                if (callIsStatic != target.isStatic()) {
                    return (callIsStatic ? "static call to instance method "
                                         : "instance call to static method ")
                            + mangle(inv.getOwner()) + "." + inv.getName() + inv.getDesc();
                }
            } else if (ins instanceof com.codename1.tools.translator.bytecodes.Field) {
                com.codename1.tools.translator.bytecodes.Field f =
                        (com.codename1.tools.translator.bytecodes.Field) ins;
                ByteCodeClass owner = getClassObject(mangle(f.getOwner()));
                if (owner == null || f.getOwner().startsWith("[")) {
                    continue;
                }
                if (!declaresFieldInHierarchy(owner, f.getFieldName(), new HashSet<String>())) {
                    return "absent field " + mangle(f.getOwner()) + "." + f.getFieldName();
                }
            }
        }
        return null;
    }

    private static String mangle(String internalName) {
        return internalName.replace('/', '_').replace('$', '_');
    }

    private static BytecodeMethod findMethodInHierarchy(ByteCodeClass bc, String name, String desc,
                                                        Set<String> seen) {
        while (bc != null && seen.add(bc.getClsName())) {
            BytecodeMethod declared = bc.findDeclaredMethod(name, desc);
            if (declared != null) {
                return declared;
            }
            for (String iface : bc.getBaseInterfaces()) {
                ByteCodeClass ic = getClassObject(mangle(iface));
                if (ic != null) {
                    BytecodeMethod m = findMethodInHierarchy(ic, name, desc, seen);
                    if (m != null) {
                        return m;
                    }
                }
            }
            bc = bc.getBaseClassObject();
        }
        return null;
    }

    private static boolean declaresFieldInHierarchy(ByteCodeClass bc, String name, Set<String> seen) {
        while (bc != null && seen.add(bc.getClsName())) {
            for (ByteCodeField bf : bc.getFields()) {
                if (bf.getFieldName().equals(name)) {
                    return true;
                }
            }
            for (String iface : bc.getBaseInterfaces()) {
                ByteCodeClass ic = getClassObject(mangle(iface));
                if (ic != null && declaresFieldInHierarchy(ic, name, seen)) {
                    return true;
                }
            }
            bc = bc.getBaseClassObject();
        }
        return false;
    }

    public Parser() {
        super();
    }

    @Override
    public void visitEnd() {
        super.visitEnd(); 
    }

    @Override
    public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
        BytecodeMethod mtd = new BytecodeMethod(clsName, access, name, desc, signature, exceptions);
        cls.addMethod(mtd);
        // Tee the (post-JSR-inlined) bytecode into a MethodNode so visitEnd can run
        // ASM frame analysis to resolve category-2-aware DUP/POP2 forms. The wrapper
        // sits INSIDE the JsrInliner, so the MethodNode it feeds matches the
        // instruction stream BytecodeMethod is built from. Parser's own ClassVisitor
        // has no delegate writer (super.visitMethod returns null), so routing the
        // MethodNode as the wrapper's delegate loses nothing.
        MethodNode analysisNode = new MethodNode(access, name, desc);
        MethodVisitorWrapper wrapper = new MethodVisitorWrapper(analysisNode, mtd);
        wrapper.dupAnalysisOwner = clsName;
        wrapper.dupAnalysisNode = analysisNode;
        return new JsrInliner(wrapper, access, name, desc);
    }

    // Category-sensitive stack opcodes: their correct operand-stack-ENTRY shuffle
    // depends on whether the operands are category-2 (long/double), because the JS
    // backend models a long/double as ONE entry while the JVM defines these in slots.
    private static boolean isCategorySensitiveStackOp(int op) {
        return op == Opcodes.DUP2 || op == Opcodes.DUP2_X1 || op == Opcodes.DUP2_X2
                || op == Opcodes.DUP_X2 || op == Opcodes.POP2;
    }

    /**
     * Runs ASM frame analysis over the parsed MethodNode and stamps each
     * category-sensitive DUP/POP2 ``BasicInstruction`` with its resolved
     * entry-form (see {@link BasicInstruction#setDupForm}). On any analysis
     * failure the forms are left unset and the emitter uses its legacy
     * (category-1-assuming) path -- i.e. no worse than before.
     */
    private static void resolveDupForms(String owner, MethodNode mn, BytecodeMethod mtd,
            Frame<? extends com.codename1.tools.translator.classfile.analysis.Value>[] existingFrames) {
        if (owner == null || mn == null || mn.instructions == null || mn.instructions.size() == 0) {
            return;
        }
        boolean needsForms = false;
        for (AbstractInsnNode instruction = mn.instructions.getFirst(); instruction != null; instruction = instruction.getNext()) {
            if (isCategorySensitiveStackOp(instruction.getOpcode())) { needsForms = true; break; }
        }
        if (!needsForms) return;
        Frame<? extends com.codename1.tools.translator.classfile.analysis.Value>[] frames = existingFrames;
        if (frames == null) {
            try {
                frames = new Analyzer<BasicValue>(new BasicInterpreter()).analyze(owner, mn);
            } catch (com.codename1.tools.translator.classfile.analysis.AnalyzerException error) {
                return;
            }
        }
        // Decisions for category-sensitive ops, in linear (parse) order.
        List<int[]> decisions = new ArrayList<int[]>();
        AbstractInsnNode[] insns = mn.instructions.toArray();
        for (int i = 0; i < insns.length; i++) {
            int op = insns[i].getOpcode();
            if (!isCategorySensitiveStackOp(op)) {
                continue;
            }
            decisions.add(dupForm(op, frames[i]));
        }
        // Stamp the matching ParparVM BasicInstructions, in the same linear order.
        // The dup/pop2 sequence is identical between the ASM node and the
        // BytecodeMethod (both built from the same post-JSR stream), so they zip
        // 1:1. Stamping the instruction object (not a positional queue) keeps the
        // form correct even though the structured emitter later reorders blocks.
        int di = 0;
        for (Instruction instr : mtd.getInstructions()) {
            if (!(instr instanceof BasicInstruction) || !isCategorySensitiveStackOp(instr.getOpcode())) {
                continue;
            }
            if (di >= decisions.size()) {
                break;
            }
            int[] form = decisions.get(di++);
            if (form != null) {
                ((BasicInstruction) instr).setDupForm(form[0], form[1]);
            }
        }
    }

    /**
     * Resolves a category-sensitive stack opcode into entry terms given the frame
     * BEFORE it. Returns {nDup, nSkip} for the DUP family (duplicate the top nDup
     * entries, reinsert beneath the next nSkip), or {entriesToPop, -1} for POP2.
     * Returns null when the frame is unavailable (unreachable code).
     * ASM analysis frames model a long/double as ONE stack entry with size 2.
     */
    private static int[] dupForm(int op, Frame<? extends com.codename1.tools.translator.classfile.analysis.Value> f) {
        if (f == null) {
            return null;
        }
        int sp = f.getStackSize();
        if (sp < 1) {
            return null;
        }
        boolean topWide = f.getStack(sp - 1).getSize() == 2;
        switch (op) {
            case Opcodes.POP2:
                return new int[]{ topWide ? 1 : 2, -1 };
            case Opcodes.DUP2:
                return topWide ? new int[]{1, 0} : new int[]{2, 0};
            case Opcodes.DUP2_X1:
                return topWide ? new int[]{1, 1} : new int[]{2, 1};
            case Opcodes.DUP_X2: {
                // Top is category-1; skip one entry if the value below is category-2.
                boolean belowWide = sp >= 2 && f.getStack(sp - 2).getSize() == 2;
                return belowWide ? new int[]{1, 1} : new int[]{1, 2};
            }
            case Opcodes.DUP2_X2:
                if (topWide) {
                    boolean belowWide = sp >= 2 && f.getStack(sp - 2).getSize() == 2;
                    return belowWide ? new int[]{1, 1} : new int[]{1, 2};
                } else {
                    // Top two entries are category-1; skip one entry if the value
                    // beneath them is category-2.
                    boolean belowWide = sp >= 3 && f.getStack(sp - 3).getSize() == 2;
                    return belowWide ? new int[]{2, 1} : new int[]{2, 2};
                }
            default:
                return null;
        }
    }

    @Override
    public FieldVisitor visitField(int access, String name, String desc, String signature, Object value) {
        ByteCodeField fld = new ByteCodeField(clsName, access, name, desc, signature, value);
        cls.addField(fld);
        return new FieldVisitorWrapper(super.visitField(access, name, desc, signature, value));
    }

    @Override
    public void visitInnerClass(String name, String outerName, String innerName, int access) {
        if(name.equals(cls.getOriginalClassName())) {
            cls.setIsAnonymous(innerName==null);
            innerSimpleName = innerName;
        }
        super.visitInnerClass(name, outerName, innerName, access); 
    }



    @Override
    public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
        if (STACK_ALLOCATE_ANNOTATION.equals(desc)) {
            cls.setStackAllocatable(true);
            return new AnnotationVisitorWrapper(super.visitAnnotation(desc, visible));
        }
        if (FUSED_ANNOTATION.equals(desc)) {
            cls.setFused(true);
            return new AnnotationVisitorWrapper(super.visitAnnotation(desc, visible));
        }
        if (CONCRETE_ANNOTATION.equals(desc)) {
            return new AnnotationVisitorWrapper(super.visitAnnotation(desc, visible)) {
                private String defaultConcrete;
                private String winConcrete;
                private String linuxConcrete;
                private String macConcrete;

                @Override
                public void visit(String name, Object value) {
                    if ("name".equals(name) && value instanceof String) {
                        defaultConcrete = (String) value;
                    } else if ("win".equals(name) && value instanceof String) {
                        winConcrete = (String) value;
                    } else if ("linux".equals(name) && value instanceof String) {
                        linuxConcrete = (String) value;
                    } else if ("mac".equals(name) && value instanceof String) {
                        macConcrete = (String) value;
                    }
                    super.visit(name, value);
                }

                @Override
                public void visitEnd() {
                    // Pick the concrete implementation for the active translation
                    // target: the native Windows build uses @Concrete.win(), the
                    // native Linux build uses @Concrete.linux(), the native macOS
                    // build uses @Concrete.mac(), every other target uses
                    // @Concrete.name() (the iOS pipeline). When building
                    // Windows/Linux/macOS and no win()/linux()/mac() is given,
                    // leave the concrete unset so the portable base class is
                    // translated instead of pulling in the absent iOS class.
                    //
                    // macOS is the one target that may legitimately name an
                    // iOS class here: it shares the Apple native binding classes
                    // with the iOS port, so e.g. IOSSimd is the correct mac()
                    // value even though it lives in com.codename1.impl.ios.
                    String target = ByteCodeClass.getConcreteTarget();
                    String concrete;
                    if ("win".equals(target)) {
                        concrete = winConcrete;
                    } else if ("linux".equals(target)) {
                        concrete = linuxConcrete;
                    } else if ("mac".equals(target)) {
                        concrete = macConcrete;
                    } else {
                        concrete = defaultConcrete;
                    }
                    if (concrete != null && concrete.length() > 0) {
                        cls.setConcreteClass(concrete.replace('.', '/'));
                    }
                    super.visitEnd();
                }
            };
        }
        return new AnnotationVisitorWrapper(super.visitAnnotation(desc, visible));
    }

    @Override
    public void visitOuterClass(String owner, String name, String desc) {
        super.visitOuterClass(owner, name, desc); 
    }

    @Override
    public void visitSource(String source, String debug) {
        cls.setSourceFile(source);
        super.visitSource(source, debug); 
    }

    @Override
    public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
        cls.setBaseClass(superName);
        cls.setBaseInterfaces(interfaces);
        if((access & Opcodes.ACC_ABSTRACT) == Opcodes.ACC_ABSTRACT) {
            cls.setIsAbstract(true);
        }
        if((access & Opcodes.ACC_INTERFACE) == Opcodes.ACC_INTERFACE) {
            cls.setIsInterface(true);
        }
        if((access & Opcodes.ACC_ANNOTATION) == Opcodes.ACC_ANNOTATION) {
            cls.setIsAnnotation(true);
        }
        if((access & Opcodes.ACC_SYNTHETIC) == Opcodes.ACC_SYNTHETIC) {
            cls.setIsSynthetic(true);
        }
        
        if((access & Opcodes.ACC_FINAL) == Opcodes.ACC_FINAL) {
            cls.setFinalClass(true);
        }
        if ("com/codename1/testing/UnitTest".equals(superName) || "com/codename1/testing/AbstractTest".equals(superName)) {
            cls.setIsUnitTest(true);
        }
        // A constant with a body (JXCollapsiblePane.Direction.LEFT { ... }) compiles
        // to a subclass that also carries ACC_ENUM but has no $VALUES of its own;
        // Class.isEnum() is false for it on the JVM. Treating it as an enum gave it
        // a valueOf that could only answer null, and a warning per such constant.
        if ((access & Opcodes.ACC_ENUM) == Opcodes.ACC_ENUM && "java/lang/Enum".equals(superName)) {
            cls.setIsEnum(true);
        }
        super.visit(version, access, name, signature, superName, interfaces); 
    }    
    
    class MethodVisitorWrapper extends MethodVisitor {
        private final BytecodeMethod mtd;
        String dupAnalysisOwner;
        MethodNode dupAnalysisNode;
        // One entry per invokedynamic in this method, in visit order: the synthetic
        // lambda class it becomes, or null for an indy that is not a lambda (string
        // concat). The analysis below walks a SEPARATE MethodNode whose nodes are not
        // the ones visited here, so position is what ties the two together.
        final java.util.List<String> indyLambdas = new java.util.ArrayList<String>();
        // A lambda cannot be invoked through a local before it is created, so a SAM
        // call only becomes worth analysing once one has been seen in this method.
        // This keeps the dataflow off the overwhelming majority of methods.
        boolean sawLambdaIndy;
        final java.util.Map<com.codename1.tools.translator.classfile.tree.AbstractInsnNode, com.codename1.tools.translator.bytecodes.Invoke> flowInvokes =
                new java.util.IdentityHashMap<com.codename1.tools.translator.classfile.tree.AbstractInsnNode, com.codename1.tools.translator.bytecodes.Invoke>();
        // Every virtual call, for JavascriptTypeFlow's receiver facts.
        final java.util.Map<com.codename1.tools.translator.classfile.tree.AbstractInsnNode, com.codename1.tools.translator.bytecodes.Invoke> typeFlowInvokes =
                new java.util.IdentityHashMap<com.codename1.tools.translator.classfile.tree.AbstractInsnNode, com.codename1.tools.translator.bytecodes.Invoke>();
        // StringBuilder allocations and calls, for JavascriptBuilderFusion.
        final java.util.Map<com.codename1.tools.translator.classfile.tree.AbstractInsnNode, com.codename1.tools.translator.bytecodes.Instruction> builderNodes =
                new java.util.IdentityHashMap<com.codename1.tools.translator.classfile.tree.AbstractInsnNode, com.codename1.tools.translator.bytecodes.Instruction>();
        public MethodVisitorWrapper(MethodVisitor mv, BytecodeMethod mtd) {
            super(mv);
            this.mtd = mtd;
        }

        @Override
        public void visitEnd() {
            super.visitEnd();
            // LEVER B: snapshot the plans that must be read off the RAW instruction
            // list now, before optimize() (run later, per-class) folds the PUTFIELDs.
            mtd.computeRawMethodPlans();
            Frame<? extends com.codename1.tools.translator.classfile.analysis.Value>[] flowFrames = BytecodeMethod.optimizerOn
                    ? LocalReceiverTypes.capture(dupAnalysisOwner, dupAnalysisNode, flowInvokes, mtd,
                            indyLambdas) : null;
            if (ByteCodeTranslator.output == ByteCodeTranslator.OutputType.OUTPUT_TYPE_JAVASCRIPT) {
                JavascriptTypeFlow.capture(dupAnalysisOwner, dupAnalysisNode, typeFlowInvokes, mtd, indyLambdas);
            }
            typeFlowInvokes.clear();
            if (ByteCodeTranslator.output == ByteCodeTranslator.OutputType.OUTPUT_TYPE_JAVASCRIPT && !builderNodes.isEmpty()) {
                mtd.setJsBuilderFusion(JavascriptBuilderFusion.analyze(dupAnalysisOwner, dupAnalysisNode, builderNodes));
            }
            builderNodes.clear();
            resolveDupForms(dupAnalysisOwner, dupAnalysisNode, mtd, flowFrames);
            flowInvokes.clear();
            indyLambdas.clear();
            sawLambdaIndy = false;
            dupAnalysisNode = null;
        }

        @Override
        public void visitMaxs(int maxStack, int maxLocals) {
            mtd.setMaxes(maxStack, maxLocals);
            super.visitMaxs(maxStack, maxLocals); 
        }

        @Override
        public void visitLineNumber(int line, Label start) {
            mtd.addDebugInfo(line);
            super.visitLineNumber(line, start); 
        }


        @Override
        public void visitLocalVariable(String name, String desc, String signature, Label start, Label end, int index) {
            mtd.addLocalVariable(name, desc, signature, start, end, index);
            super.visitLocalVariable(name, desc, signature, start, end, index); 
        }


        @Override
        public void visitTryCatchBlock(Label start, Label end, Label handler, String type) {
            mtd.addTryCatchBlock(start, end, handler, type);
            super.visitTryCatchBlock(start, end, handler, type); 
        }


        @Override
        public void visitMultiANewArrayInsn(String desc, int dims) {
            mtd.addMultiArray(desc, dims);
            super.visitMultiANewArrayInsn(desc, dims); 
        }

        @Override
        public void visitLookupSwitchInsn(Label dflt, int[] keys, Label[] labels) {
            mtd.addSwitch(dflt, keys, labels);
            super.visitLookupSwitchInsn(dflt, keys, labels); 
        }

        @Override
        public void visitTableSwitchInsn(int min, int max, Label dflt, Label... labels) {
            int[] keys = new int[labels.length];
            int counter = min;
            for(int iter = 0 ; iter < keys.length ; iter++) {
                keys[iter] = counter;
                counter++;
            }
            mtd.addSwitch(dflt, keys, labels);
            super.visitTableSwitchInsn(min, max, dflt, labels); 
        }

        @Override
        public void visitIincInsn(int var, int increment) {
            mtd.addIInc(var, increment);
            super.visitIincInsn(var, increment); 
        }

        @Override
        public void visitLdcInsn(Object cst) {
            if (cst instanceof com.codename1.tools.translator.classfile.ConstantDynamic) {
                mtd.unsupportedBootstrap("dynamic constant "
                        + ((com.codename1.tools.translator.classfile.ConstantDynamic) cst).getName());
            } else {
                mtd.addLdc(cst);
            }
            super.visitLdcInsn(cst); 
        }

        @Override
        public void visitLabel(Label label) {
            mtd.addLabel(label);
            super.visitLabel(label); 
        }

        @Override
        public void visitJumpInsn(int opcode, Label label) {
            mtd.addJump(opcode, label);
            super.visitJumpInsn(opcode, label); 
        }

        /**
         * A record's equals, hashCode or toString. javac does not write these out:
         * each is an invokedynamic of java.lang.runtime.ObjectMethods, a bootstrap
         * this runtime does not have, so a record of any kind failed translation
         * -- a transfer object shared with a server included. The call is replaced
         * with one to a static helper holding what ObjectMethods would build: the
         * components compared, hashed (31 * h + each, as the JDK does) and printed
         * as Name[a=1, b=x]. Float and double components are compared and hashed by
         * their bits with every NaN made the canonical one, which is what the JDK's
         * Float.floatToIntBits and Double.doubleToLongBits answer; the native
         * conversions keep a NaN's payload, so they are not asked. The arguments
         * are the record class, the component names and one getter handle per
         * component. Answers false, leaving the call unsupported, for a shape
         * javac does not emit.
         */
        private boolean recordMethod(String name, String desc, Object[] bsmArgs) {
            if (bsmArgs == null || bsmArgs.length < 2 || !(bsmArgs[0] instanceof Type)) {
                return false;
            }
            String owner = ((Type) bsmArgs[0]).getInternalName();
            List<Handle> getters = new ArrayList<>();
            for (int i = 2; i < bsmArgs.length; i++) {
                if (!(bsmArgs[i] instanceof Handle) || ((Handle) bsmArgs[i]).getTag() != Opcodes.H_GETFIELD) {
                    return false;
                }
                getters.add((Handle) bsmArgs[i]);
            }
            String helperName = "cn1$record$" + name;
            boolean equals = "equals".equals(name) && ("(L" + owner + ";Ljava/lang/Object;)Z").equals(desc);
            boolean hash = "hashCode".equals(name) && ("(L" + owner + ";)I").equals(desc);
            boolean text = "toString".equals(name) && ("(L" + owner + ";)Ljava/lang/String;").equals(desc);
            if (!equals && !hash && !text) {
                return false;
            }
            if (recordHelpers.add(helperName)) {
                BytecodeMethod helper = new BytecodeMethod(clsName,
                        Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC, helperName, desc, null, null);
                cls.addMethod(helper);
                if (equals) {
                    Label no = new Label();
                    helper.addVariableOperation(Opcodes.ALOAD, 1);
                    helper.addTypeInstruction(Opcodes.INSTANCEOF, owner);
                    helper.addJump(Opcodes.IFEQ, no);
                    for (Handle g : getters) {
                        if ("F".equals(g.getDesc()) || "D".equals(g.getDesc())) {
                            recordBits(helper, owner, g, 0);
                            recordBits(helper, owner, g, 1);
                            if ("D".equals(g.getDesc())) {
                                helper.addInstruction(Opcodes.LCMP);
                                helper.addJump(Opcodes.IFNE, no);
                            } else {
                                helper.addJump(Opcodes.IF_ICMPNE, no);
                            }
                        } else {
                            recordComponent(helper, owner, g, 0);
                            recordComponent(helper, owner, g, 1);
                            helper.addInvoke(Opcodes.INVOKESTATIC, "java/util/Objects", "equals",
                                    "(Ljava/lang/Object;Ljava/lang/Object;)Z", false);
                            helper.addJump(Opcodes.IFEQ, no);
                        }
                    }
                    helper.addInstruction(Opcodes.ICONST_1);
                    helper.addInstruction(Opcodes.IRETURN);
                    helper.addLabel(no);
                    helper.addInstruction(Opcodes.ICONST_0);
                    helper.addInstruction(Opcodes.IRETURN);
                    helper.setMaxes(8, 2);
                } else if (hash) {
                    helper.addInstruction(Opcodes.ICONST_0);
                    for (Handle g : getters) {
                        helper.addInstruction(Opcodes.BIPUSH, 31);
                        helper.addInstruction(Opcodes.IMUL);
                        if ("Z".equals(g.getDesc())) {
                            // Boolean.hashCode without a branch: 1237 - 6 * value.
                            helper.addInstruction(Opcodes.SIPUSH, 1237);
                            helper.addVariableOperation(Opcodes.ALOAD, 0);
                            helper.addField(cls, Opcodes.GETFIELD, owner, g.getName(), "Z");
                            helper.addInstruction(Opcodes.BIPUSH, 6);
                            helper.addInstruction(Opcodes.IMUL);
                            helper.addInstruction(Opcodes.ISUB);
                        } else if ("F".equals(g.getDesc())) {
                            recordBits(helper, owner, g, 0);
                        } else if ("D".equals(g.getDesc())) {
                            recordBits(helper, owner, g, 0);
                            helper.addInstruction(Opcodes.DUP2);
                            helper.addInstruction(Opcodes.BIPUSH, 32);
                            helper.addInstruction(Opcodes.LUSHR);
                            helper.addInstruction(Opcodes.LXOR);
                            helper.addInstruction(Opcodes.L2I);
                        } else {
                            recordComponent(helper, owner, g, 0);
                            helper.addInvoke(Opcodes.INVOKESTATIC, "java/util/Objects", "hashCode",
                                    "(Ljava/lang/Object;)I", false);
                        }
                        helper.addInstruction(Opcodes.IADD);
                    }
                    helper.addInstruction(Opcodes.IRETURN);
                    helper.setMaxes(8, 1);
                } else {
                    String simple = innerSimpleName != null ? innerSimpleName
                            : owner.substring(owner.lastIndexOf('/') + 1);
                    helper.addTypeInstruction(Opcodes.NEW, "java/lang/StringBuilder");
                    helper.addInstruction(Opcodes.DUP);
                    helper.addLdc(simple + "[");
                    helper.addInvoke(Opcodes.INVOKESPECIAL, "java/lang/StringBuilder", "<init>", "(Ljava/lang/String;)V", false);
                    boolean first = true;
                    for (Handle g : getters) {
                        helper.addLdc((first ? "" : ", ") + g.getName() + "=");
                        helper.addInvoke(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                                "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);
                        recordComponent(helper, owner, g, 0);
                        helper.addInvoke(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                                "(Ljava/lang/Object;)Ljava/lang/StringBuilder;", false);
                        first = false;
                    }
                    helper.addLdc("]");
                    helper.addInvoke(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                            "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);
                    helper.addInvoke(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "toString",
                            "()Ljava/lang/String;", false);
                    helper.addInstruction(Opcodes.ARETURN);
                    helper.setMaxes(8, 1);
                }
            }
            mtd.addInvoke(Opcodes.INVOKESTATIC, clsName, helperName, desc, false);
            return true;
        }

        /** Pushes a record component, boxed when it is a primitive, read from local `local`. */
        private void recordComponent(BytecodeMethod helper, String owner, Handle getter, int local) {
            helper.addVariableOperation(Opcodes.ALOAD, local);
            if (local != 0) {
                // Guarded by the INSTANCEOF the equals helper starts with.
                helper.addTypeInstruction(Opcodes.CHECKCAST, owner);
            }
            helper.addField(cls, Opcodes.GETFIELD, owner, getter.getName(), getter.getDesc());
            String wrapper;
            switch (getter.getDesc().charAt(0)) {
                case 'Z': wrapper = "Boolean"; break;
                case 'B': wrapper = "Byte"; break;
                case 'C': wrapper = "Character"; break;
                case 'S': wrapper = "Short"; break;
                case 'I': wrapper = "Integer"; break;
                case 'J': wrapper = "Long"; break;
                case 'F': wrapper = "Float"; break;
                case 'D': wrapper = "Double"; break;
                default: return;
            }
            helper.addInvoke(Opcodes.INVOKESTATIC, "java/lang/" + wrapper, "valueOf",
                    "(" + getter.getDesc() + ")Ljava/lang/" + wrapper + ";", false);
        }

        /** Pushes a float or double component's canonical bits, an int or a long. */
        private void recordBits(BytecodeMethod helper, String owner, Handle getter, int local) {
            boolean isDouble = "D".equals(getter.getDesc());
            String bitsName = isDouble ? "cn1$recordDoubleBits" : "cn1$recordFloatBits";
            String bitsDesc = isDouble ? "(D)J" : "(F)I";
            if (recordHelpers.add(bitsName)) {
                BytecodeMethod bits = new BytecodeMethod(clsName,
                        Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC, bitsName, bitsDesc, null, null);
                cls.addMethod(bits);
                Label notNaN = new Label();
                int load = isDouble ? Opcodes.DLOAD : Opcodes.FLOAD;
                bits.addVariableOperation(load, 0);
                bits.addVariableOperation(load, 0);
                bits.addInstruction(isDouble ? Opcodes.DCMPL : Opcodes.FCMPL);
                bits.addJump(Opcodes.IFEQ, notNaN);
                if (isDouble) {
                    bits.addLdc(Long.valueOf(0x7ff8000000000000L));
                    bits.addInstruction(Opcodes.LRETURN);
                } else {
                    bits.addLdc(Integer.valueOf(0x7fc00000));
                    bits.addInstruction(Opcodes.IRETURN);
                }
                bits.addLabel(notNaN);
                bits.addVariableOperation(load, 0);
                bits.addInvoke(Opcodes.INVOKESTATIC, isDouble ? "java/lang/Double" : "java/lang/Float",
                        isDouble ? "doubleToLongBits" : "floatToIntBits", bitsDesc, false);
                bits.addInstruction(isDouble ? Opcodes.LRETURN : Opcodes.IRETURN);
                bits.setMaxes(4, 2);
            }
            helper.addVariableOperation(Opcodes.ALOAD, local);
            if (local != 0) {
                helper.addTypeInstruction(Opcodes.CHECKCAST, owner);
            }
            helper.addField(cls, Opcodes.GETFIELD, owner, getter.getName(), getter.getDesc());
            helper.addInvoke(Opcodes.INVOKESTATIC, clsName, bitsName, bitsDesc, false);
        }

        @Override
        public void visitInvokeDynamicInsn(String name, String desc, Handle bsm, Object... bsmArgs) {
            super.visitInvokeDynamicInsn(name, desc, bsm, bsmArgs);
            indyLambdas.add(null);
            if (bsm.getTag() != Opcodes.H_INVOKESTATIC || bsm.isInterface()) {
                mtd.unsupportedBootstrap(bsm.getOwner() + "." + bsm.getName());
                return;
            }
            if ("java/lang/runtime/ObjectMethods".equals(bsm.getOwner()) && "bootstrap".equals(bsm.getName())
                    && recordMethod(name, desc, bsmArgs)) {
                return;
            }
            if ("java/lang/invoke/StringConcatFactory".equals(bsm.getOwner()) &&
                ("makeConcatWithConstants".equals(bsm.getName()) || "makeConcat".equals(bsm.getName()))) {

                Type invokedType = Type.getMethodType(desc);
                if (!Type.getObjectType("java/lang/String").equals(invokedType.getReturnType())) {
                    return;
                }

                String helperName = "cn1$concat$" + (stringConcatCounter++);
                BytecodeMethod helper = new BytecodeMethod(clsName, Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC, helperName, desc, null, null);
                cls.addMethod(helper);

                // FAST PATH: when every argument is already String-typed (the common interpolation /
                // a + b + c shape), build the result compactly in one pass via String.cn1ConcatN
                // instead of the char[]-backed StringBuilder -- which decodes each compact byte[] arg
                // to char on append and re-encodes to byte in toString, over a 2-byte/char scratch
                // buffer (4 allocations + 2 conversions per concat). cn1ConcatN is 2 allocations and
                // no conversion. Only for 2..5 total parts (constants + args); anything else, or a
                // non-String arg, falls through to the general StringBuilder helper below.
                boolean cn1AllStringArgs = invokedType.getArgumentTypes().length > 0;
                for (Type at : invokedType.getArgumentTypes()) {
                    if (at.getSort() != Type.OBJECT || !"java/lang/String".equals(at.getInternalName())) {
                        cn1AllStringArgs = false;
                        break;
                    }
                }
                if (cn1AllStringArgs) {
                    // Ordered parts: a String means "literal/constant -> LDC", an Integer means
                    // "arg at that local -> ALOAD". Empty literals are dropped.
                    List<Object> cn1Parts = new ArrayList<>();
                    Type[] cn1Ats = invokedType.getArgumentTypes();
                    if ("makeConcat".equals(bsm.getName())) {
                        int li = 0;
                        for (Type at : cn1Ats) { cn1Parts.add(Integer.valueOf(li)); li += at.getSize(); }
                    } else {
                        String rcp = bsmArgs != null && bsmArgs.length > 0 ? String.valueOf(bsmArgs[0]) : "";
                        List<String> csts = new ArrayList<>();
                        if (bsmArgs != null) {
                            for (int i = 1; i < bsmArgs.length; i++) csts.add(String.valueOf(bsmArgs[i]));
                        }
                        int ci = 0, li = 0, ai = 0;
                        StringBuilder lit = new StringBuilder();
                        for (int i = 0; i < rcp.length(); i++) {
                            char ch = rcp.charAt(i);
                            if (ch == '\u0001') {
                                if (lit.length() > 0) { cn1Parts.add(lit.toString()); lit.setLength(0); }
                                if (ai < cn1Ats.length) { cn1Parts.add(Integer.valueOf(li)); li += cn1Ats[ai++].getSize(); }
                            } else if (ch == '\u0002') {
                                if (lit.length() > 0) { cn1Parts.add(lit.toString()); lit.setLength(0); }
                                if (ci < csts.size()) cn1Parts.add(csts.get(ci++));
                            } else {
                                lit.append(ch);
                            }
                        }
                        if (lit.length() > 0) cn1Parts.add(lit.toString());
                        while (ai < cn1Ats.length) { cn1Parts.add(Integer.valueOf(li)); li += cn1Ats[ai++].getSize(); }
                    }
                    int cn1N = cn1Parts.size();
                    if (cn1N >= 2 && cn1N <= 5) {
                        for (Object p : cn1Parts) {
                            if (p instanceof String) {
                                helper.addLdc((String) p);
                            } else {
                                helper.addVariableOperation(Opcodes.ALOAD, ((Integer) p).intValue());
                            }
                        }
                        StringBuilder cn1Sig = new StringBuilder("(");
                        for (int k = 0; k < cn1N; k++) cn1Sig.append("Ljava/lang/String;");
                        cn1Sig.append(")Ljava/lang/String;");
                        helper.addInvoke(Opcodes.INVOKESTATIC, "java/lang/String", "cn1Concat" + cn1N, cn1Sig.toString(), false);
                        helper.addInstruction(Opcodes.ARETURN);
                        int cn1MaxLocal = 0;
                        for (Type t : cn1Ats) cn1MaxLocal += t.getSize();
                        helper.setMaxes(cn1N + 1, cn1MaxLocal + 2);
                        mtd.addInvoke(Opcodes.INVOKESTATIC, clsName, helperName, desc, false);
                        return;
                    }
                }

                // Pre-size the StringBuilder from the recipe literals + per-argument length
                // estimates so the common-case concat never grows its char[] (each growth is
                // a fresh array + arraycopy). Over-estimates are harmless; under-estimates
                // (e.g. a long String arg) still grow correctly.
                int cn1Cap = 0;
                if ("makeConcatWithConstants".equals(bsm.getName())) {
                    String rcp = bsmArgs != null && bsmArgs.length > 0 ? String.valueOf(bsmArgs[0]) : "";
                    for (int ci = 0; ci < rcp.length(); ci++) {
                        char rc = rcp.charAt(ci);
                        if (rc != 0x0001 && rc != 0x0002) cn1Cap++; // skip arg/const markers
                    }
                    if (bsmArgs != null) {
                        for (int ci = 1; ci < bsmArgs.length; ci++) cn1Cap += String.valueOf(bsmArgs[ci]).length();
                    }
                }
                for (Type at : invokedType.getArgumentTypes()) {
                    switch (at.getSort()) {
                        case Type.LONG: cn1Cap += 20; break;
                        case Type.DOUBLE: cn1Cap += 24; break;
                        case Type.FLOAT: cn1Cap += 15; break;
                        case Type.BOOLEAN: cn1Cap += 5; break;
                        case Type.CHAR: cn1Cap += 1; break;
                        case Type.OBJECT: case Type.ARRAY: cn1Cap += 16; break;
                        default: cn1Cap += 11; break; // int/short/byte
                    }
                }
                if (cn1Cap < 16) cn1Cap = 16; else if (cn1Cap > 8192) cn1Cap = 8192;
                helper.addTypeInstruction(Opcodes.NEW, "java/lang/StringBuilder");
                helper.addInstruction(Opcodes.DUP);
                helper.addInstruction(Opcodes.SIPUSH, cn1Cap);
                helper.addInvoke(Opcodes.INVOKESPECIAL, "java/lang/StringBuilder", "<init>", "(I)V", false);

                Type[] argTypes = invokedType.getArgumentTypes();
                int maxLocal = 0;
                for (Type t : argTypes) {
                    maxLocal += t.getSize();
                }

                int localIndex = 0;
                int argIndex = 0;
                if ("makeConcat".equals(bsm.getName())) {
                    for (Type argType : argTypes) {
                        appendConcatArgument(helper, argType, localIndex);
                        localIndex += argType.getSize();
                    }
                } else {
                    String recipe = bsmArgs != null && bsmArgs.length > 0 ? String.valueOf(bsmArgs[0]) : "";
                    List<String> constants = new ArrayList<>();
                    if (bsmArgs != null) {
                        for (int i = 1; i < bsmArgs.length; i++) {
                            constants.add(String.valueOf(bsmArgs[i]));
                        }
                    }
                    int constantIndex = 0;
                    StringBuilder literal = new StringBuilder();
                    for (int i = 0; i < recipe.length(); i++) {
                        char ch = recipe.charAt(i);
                        if (ch == '\u0001') {
                            appendConcatLiteral(helper, literal);
                            literal.setLength(0);
                            if (argIndex < argTypes.length) {
                                Type argType = argTypes[argIndex++];
                                appendConcatArgument(helper, argType, localIndex);
                                localIndex += argType.getSize();
                            }
                        } else if (ch == '\u0002') {
                            appendConcatLiteral(helper, literal);
                            literal.setLength(0);
                            if (constantIndex < constants.size()) {
                                appendConcatLiteral(helper, constants.get(constantIndex++));
                            }
                        } else {
                            literal.append(ch);
                        }
                    }
                    appendConcatLiteral(helper, literal);
                    while (argIndex < argTypes.length) {
                        Type argType = argTypes[argIndex++];
                        appendConcatArgument(helper, argType, localIndex);
                        localIndex += argType.getSize();
                    }
                }

                helper.addInvoke(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "toString", "()Ljava/lang/String;", false);
                helper.addInstruction(Opcodes.ARETURN);
                helper.setMaxes(16, maxLocal + 2);

                mtd.addInvoke(Opcodes.INVOKESTATIC, clsName, helperName, desc, false);
                return;
            }

            if ("java/lang/invoke/LambdaMetafactory".equals(bsm.getOwner()) &&
                ("metafactory".equals(bsm.getName()) || "altMetafactory".equals(bsm.getName()))) {
                if (ByteCodeTranslator.output != ByteCodeTranslator.OutputType.OUTPUT_TYPE_JAVASCRIPT
                        && lowerToCarrier(name, desc, bsm, bsmArgs)) {
                    return;
                }

                // 1. Generate a unique class name for the lambda
                String lambdaClassName = clsName + "_lambda_" + (lambdaCounter++);
                indyLambdas.set(indyLambdas.size() - 1, lambdaClassName);
                sawLambdaIndy = true;

                // 2. Create the ByteCodeClass for the lambda
                ByteCodeClass lambdaClass = new ByteCodeClass(lambdaClassName, lambdaClassName.replace('_', '/'));
                lambdaClass.setBaseClass("java/lang/Object");

                // The interface implemented is the return type of the invokedynamic descriptor
                Type invokedType = Type.getMethodType(desc);
                Type interfaceType = invokedType.getReturnType();
                lambdaClass.setBaseInterfaces(new String[]{interfaceType.getInternalName()});

                // 3. Add fields for captured arguments
                Type[] capturedArgs = invokedType.getArgumentTypes();
                for (int i = 0; i < capturedArgs.length; i++) {
                    String fieldName = "arg$" + (i + 1);
                    String fieldDesc = capturedArgs[i].getDescriptor();
                    ByteCodeField field = new ByteCodeField(lambdaClassName, Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, fieldName, fieldDesc, null, null);
                    lambdaClass.addField(field);
                }

                // 4. Add Constructor
                StringBuilder ctorDesc = new StringBuilder("(");
                for (Type t : capturedArgs) {
                    ctorDesc.append(t.getDescriptor());
                }
                ctorDesc.append(")V");

                BytecodeMethod ctor = new BytecodeMethod(lambdaClassName, Opcodes.ACC_PUBLIC, "<init>", ctorDesc.toString(), null, null);
                lambdaClass.addMethod(ctor);

                // Constructor body (we need to generate instructions manually)
                // ALOAD 0
                // INVOKESPECIAL java/lang/Object.<init>
                // ... assign fields ...
                // RETURN

                // NOTE: do NOT also emit `addInstruction(Opcodes.ALOAD)` here.
                // `addVariableOperation(Opcodes.ALOAD, 0)` is the canonical aload_0.
                // Emitting both produces a BasicInstruction with opcode=ALOAD and value=0
                // that the C backend (iOS) silently ignores but the JavaScript backend
                // translates as a real `push locals[0]`. The extra push corrupts the
                // operand stack simulation: invokespecial/putfield/invokevirtual then
                // pop from the wrong positions, producing method calls with the wrong
                // target and shifted arguments (e.g. lambda `run()` ending up invoking
                // its captured method on the captured Form rather than on the
                // enclosing `this`, surfacing as VIRTUAL_FAIL missing_interface_default_method).
                ctor.addVariableOperation(Opcodes.ALOAD, 0);
                ctor.addInvoke(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);

                int varIndex = 1;
                for (int i = 0; i < capturedArgs.length; i++) {
                    ctor.addVariableOperation(Opcodes.ALOAD, 0); // this

                    Type t = capturedArgs[i];
                    int opcode = t.getOpcode(Opcodes.ILOAD); // correct load opcode for type
                    ctor.addVariableOperation(opcode, varIndex);
                    varIndex += t.getSize();

                    String fieldName = "arg$" + (i + 1);
                    ctor.addField(lambdaClass, Opcodes.PUTFIELD, lambdaClassName, fieldName, t.getDescriptor());
                }
                ctor.addInstruction(Opcodes.RETURN);
                ctor.setMaxes(varIndex + 1, varIndex); // Approximate maxes


                // 5. Implement the interface method
                Type samMethodType = (Type) bsmArgs[0];
                Handle implMethod = (Handle) bsmArgs[1];

                // Name from invokedynamic
                String samMethodDesc = samMethodType.getDescriptor(); // Signature from BSM arg 0

                BytecodeMethod interfaceMethod = new BytecodeMethod(lambdaClassName, Opcodes.ACC_PUBLIC, name, samMethodDesc, null, null);
                lambdaClass.addMethod(interfaceMethod);

                // Method Body:
                // Load captured arguments from fields
                // Load method arguments
                // Invoke implMethod
                // Return result

                // Determine how the implementation method is invoked up front:
                // we need to know whether it has an implicit receiver (an
                // instance call consumes the first captured arg as `this`)
                // before we can line captured/SAM args up against the target
                // parameter types for adaptation.
                boolean isCtorRef = (implMethod.getTag() == Opcodes.H_NEWINVOKESPECIAL);
                int invokeOpcode;
                switch (implMethod.getTag()) {
                    case Opcodes.H_INVOKESTATIC: invokeOpcode = Opcodes.INVOKESTATIC; break;
                    case Opcodes.H_INVOKEVIRTUAL: invokeOpcode = Opcodes.INVOKEVIRTUAL; break;
                    case Opcodes.H_INVOKEINTERFACE: invokeOpcode = Opcodes.INVOKEINTERFACE; break;
                    case Opcodes.H_INVOKESPECIAL:
                    case Opcodes.H_NEWINVOKESPECIAL:
                        invokeOpcode = Opcodes.INVOKESPECIAL; break;
                    default:
                        invokeOpcode = Opcodes.INVOKESTATIC;
                        break;// Fallback
                }
                boolean instanceCall = !isCtorRef &&
                        (invokeOpcode == Opcodes.INVOKEVIRTUAL ||
                         invokeOpcode == Opcodes.INVOKEINTERFACE ||
                         invokeOpcode == Opcodes.INVOKESPECIAL);

                // The values the implementation invocation consumes, in order:
                // the receiver (for instance calls) followed by the declared
                // parameter types. LambdaMetafactory adapts each captured/SAM
                // argument to the matching target type (box, unbox, widen or
                // cast) -- e.g. a SAM that hands us a Double bound to a method
                // taking a primitive double must unbox via doubleValue(). We
                // must replicate that here; loading the SAM args verbatim and
                // invoking the impl method directly emits a C call that passes a
                // JAVA_OBJECT where a primitive (or vice versa) is expected and
                // fails to compile in the generated Xcode project.
                Type[] implArgTypes = Type.getArgumentTypes(implMethod.getDesc());
                Type[] targetTypes = new Type[(instanceCall ? 1 : 0) + implArgTypes.length];
                int tIdx = 0;
                if (instanceCall) {
                    targetTypes[tIdx++] = Type.getObjectType(implMethod.getOwner());
                }
                for (Type t : implArgTypes) {
                    targetTypes[tIdx++] = t;
                }
                Type[] samArgs = samMethodType.getArgumentTypes();
                // Defensive: only adapt when our model of the consumed values
                // matches the values we push (captured + SAM args). If it does
                // not we fall back to the verbatim load/invoke below.
                boolean adapt = targetTypes.length == capturedArgs.length + samArgs.length;

                // Handle Constructor Reference (special case)
                if (isCtorRef) {
                    interfaceMethod.addTypeInstruction(Opcodes.NEW, implMethod.getOwner());
                    interfaceMethod.addInstruction(Opcodes.DUP);
                }

                // Load captured args
                // Same caveat as the constructor: do not also emit addInstruction(Opcodes.ALOAD).
                int targetIndex = 0;
                for (int i = 0; i < capturedArgs.length; i++) {
                    interfaceMethod.addVariableOperation(Opcodes.ALOAD, 0);
                    String fieldName = "arg$" + (i + 1);
                    interfaceMethod.addField(lambdaClass, Opcodes.GETFIELD, lambdaClassName, fieldName, capturedArgs[i].getDescriptor());
                    if (adapt) {
                        adaptLambdaType(interfaceMethod, capturedArgs[i], targetTypes[targetIndex]);
                    }
                    targetIndex++;
                }

                // Load method args
                int localIndex = 1;
                for (Type t : samArgs) {
                    interfaceMethod.addVariableOperation(t.getOpcode(Opcodes.ILOAD), localIndex);
                    localIndex += t.getSize();
                    if (adapt) {
                        adaptLambdaType(interfaceMethod, t, targetTypes[targetIndex]);
                    }
                    targetIndex++;
                }

                // Invoke implMethod
                if (isCtorRef) {
                    interfaceMethod.addInvoke(Opcodes.INVOKESPECIAL, implMethod.getOwner(), implMethod.getName(), implMethod.getDesc(), false);
                } else {
                    interfaceMethod.addInvoke(invokeOpcode, implMethod.getOwner(), implMethod.getName(), implMethod.getDesc(), implMethod.isInterface());
                }

                // Adapt the value left on the stack by the implementation method
                // to the SAM's return type (unbox/box/widen/cast, or pop for a
                // void SAM), then return per the SAM descriptor.
                Type returnType = samMethodType.getReturnType();
                Type implReturnType = isCtorRef ? Type.getObjectType(implMethod.getOwner()) : Type.getReturnType(implMethod.getDesc());
                adaptLambdaType(interfaceMethod, implReturnType, returnType);
                interfaceMethod.addInstruction(returnType.getOpcode(Opcodes.IRETURN));
                interfaceMethod.setMaxes(20, 20); // Approximation


                // 6. Add static factory method
                String factoryMethodName = "lambda$factory";
                // The desc of invokedynamic is (CapturedArgs)Interface.

                // We want factory to be (CapturedArgs)LambdaClass (to match NEW output but wrapped)
                // Actually, replacing invokedynamic with INVOKESTATIC means the return type on stack should match
                // what invokedynamic promised, which is the Interface.
                // Our factory returns LambdaClass, which implements Interface. So it's assignment compatible.
                // However, the method signature in C needs to return an object pointer anyway.

                // Let's make the factory return the class type explicitly in signature
                String factoryRetType = "L" + lambdaClassName + ";";
                String actualFactoryDesc = desc.substring(0, desc.lastIndexOf(')') + 1) + factoryRetType;

                BytecodeMethod factory = new BytecodeMethod(lambdaClassName, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, factoryMethodName, actualFactoryDesc, null, null);
                lambdaClass.addMethod(factory);
                if (ByteCodeTranslator.output == ByteCodeTranslator.OutputType.OUTPUT_TYPE_JAVASCRIPT) {
                    JavascriptTypeFlow.summariseLambda(lambdaClassName, ctor, factory, interfaceMethod, capturedArgs,
                            isCtorRef ? Opcodes.INVOKESPECIAL : invokeOpcode, implMethod.getOwner(),
                            implMethod.getName(), implMethod.getDesc(), isCtorRef);
                }

                if (capturedArgs.length == 0) {
                    // A LAMBDA THAT CAPTURES NOTHING HAS NO DISTINGUISHABLE INSTANCES, so
                    // it is allocated ONCE instead of on every evaluation.
                    //
                    // The class has no instance fields at all in this case -- the fields
                    // above are the captures -- so two instances differ in nothing a
                    // program can observe: not state, not behaviour. Identity is the only
                    // thing, and the JLS explicitly declines to guarantee it here (a
                    // lambda expression need not produce a new object; the JDK's own
                    // LambdaMetafactory caches non-capturing instances for exactly this
                    // reason). So the factory hands back a shared instance.
                    //
                    // Measured on the self-hosting corpus: 4 of 6 lambda classes capture
                    // nothing. This costs no analysis -- "declares no instance fields" is
                    // known here, at the point the class is synthesised -- and it is the
                    // only allocation removal in the collections plan that needs neither
                    // an escape analysis nor a receiver type.
                    //
                    // Lazily, and deliberately WITHOUT a lock. A race can construct two
                    // instances and publish one; the loser is garbage and nothing can tell
                    // which won, because the instances are indistinguishable. The field is
                    // written with PUTSTATIC, whose generated setter carries the write
                    // barrier, so the publish is safe for the collector.
                    ByteCodeField cache = new ByteCodeField(lambdaClassName,
                            Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "cn1Instance",
                            factoryRetType, null, null);
                    lambdaClass.addField(cache);

                    Label haveIt = new Label();
                    factory.addField(lambdaClass, Opcodes.GETSTATIC, lambdaClassName, "cn1Instance", factoryRetType);
                    factory.addInstruction(Opcodes.DUP);
                    factory.addJump(Opcodes.IFNONNULL, haveIt);
                    factory.addInstruction(Opcodes.POP);
                    factory.addTypeInstruction(Opcodes.NEW, lambdaClassName);
                    factory.addInstruction(Opcodes.DUP);
                    factory.addInvoke(Opcodes.INVOKESPECIAL, lambdaClassName, "<init>", ctorDesc.toString(), false);
                    factory.addInstruction(Opcodes.DUP);
                    factory.addField(lambdaClass, Opcodes.PUTSTATIC, lambdaClassName, "cn1Instance", factoryRetType);
                    factory.addLabel(haveIt);
                    factory.addInstruction(Opcodes.ARETURN);
                    factory.setMaxes(4, 0);
                } else {
                    factory.addTypeInstruction(Opcodes.NEW, lambdaClassName);
                    factory.addInstruction(Opcodes.DUP);

                    // Load factory arguments (captured args)
                    localIndex = 0; // Static method
                    for (Type t : capturedArgs) {
                        factory.addVariableOperation(t.getOpcode(Opcodes.ILOAD), localIndex);
                        localIndex += t.getSize();
                    }

                    factory.addInvoke(Opcodes.INVOKESPECIAL, lambdaClassName, "<init>", ctorDesc.toString(), false);
                    factory.addInstruction(Opcodes.ARETURN);
                    factory.setMaxes(localIndex + 2, localIndex);
                }

                // 7. Register the new class
                classes.add(lambdaClass);

                // 8. Replace invokedynamic with INVOKESTATIC to factory
                mtd.addInvoke(Opcodes.INVOKESTATIC, lambdaClassName, factoryMethodName, actualFactoryDesc, false);
                ((com.codename1.tools.translator.bytecodes.Invoke)mtd.getInstructions().get(mtd.getInstructions().size() - 1)).setLambdaSam(interfaceMethod);

                return;
            }

            mtd.unsupportedBootstrap(bsm.getOwner() + "." + bsm.getName());
        }

        /**
         * Emits the box / unbox / widen / cast instructions LambdaMetafactory
         * inserts when adapting a value of type {@code from} to type {@code to}
         * (e.g. when a method reference's parameter or return type differs from
         * the functional interface's). A no-op when the types already match.
         */
        /**
         * Lowers a lambda to a shared carrier that calls javac's own method, or a
         * bridge in this class when the C types differ; see {@link LambdaCarriers}.
         * Answers false, leaving the class-per-lambda path, for
         * an altMetafactory that asks for marker interfaces or bridge methods.
         */
        private boolean lowerToCarrier(String name, String desc, Handle bsm, Object[] bsmArgs) {
            if ("altMetafactory".equals(bsm.getName())) {
                if (bsmArgs.length < 4 || !(bsmArgs[3] instanceof Integer)
                        || (((Integer) bsmArgs[3]).intValue() & ~1) != 0) {
                    return false;
                }
            }
            Type invokedType = Type.getMethodType(desc);
            Type[] captured = invokedType.getArgumentTypes();
            Type samType = (Type) bsmArgs[0];
            Handle implMethod = (Handle) bsmArgs[1];
            String shape = LambdaCarriers.shape(captured);
            ByteCodeClass carrier = LambdaCarriers.carrier(invokedType.getReturnType().getInternalName(),
                    name, samType.getDescriptor(), shape, classes);
            String carrierName = carrier.getClsName();
            int n = lambdaCounter++;

            Type[] samArgs = samType.getArgumentTypes();
            boolean isCtorRef = implMethod.getTag() == Opcodes.H_NEWINVOKESPECIAL;
            int invokeOpcode;
            switch (implMethod.getTag()) {
                case Opcodes.H_INVOKEVIRTUAL: invokeOpcode = Opcodes.INVOKEVIRTUAL; break;
                case Opcodes.H_INVOKEINTERFACE: invokeOpcode = Opcodes.INVOKEINTERFACE; break;
                case Opcodes.H_INVOKESPECIAL:
                case Opcodes.H_NEWINVOKESPECIAL: invokeOpcode = Opcodes.INVOKESPECIAL; break;
                default: invokeOpcode = Opcodes.INVOKESTATIC; break;
            }
            boolean instanceCall = !isCtorRef && invokeOpcode != Opcodes.INVOKESTATIC;
            Type[] implArgTypes = Type.getArgumentTypes(implMethod.getDesc());
            Type[] targetTypes = new Type[(instanceCall ? 1 : 0) + implArgTypes.length];
            int tIdx = 0;
            if (instanceCall) {
                targetTypes[tIdx++] = Type.getObjectType(implMethod.getOwner());
            }
            for (Type t : implArgTypes) {
                targetTypes[tIdx++] = t;
            }
            Type returnType = samType.getReturnType();
            Type implReturnType = isCtorRef ? Type.getObjectType(implMethod.getOwner())
                    : Type.getReturnType(implMethod.getDesc());

            // fn is javac's own method when its C signature is already
            // fn(captures..., arguments...): a static method of this class, or a
            // lambda body of this class (private, so a direct, non-virtual C function)
            // taking `this`. Another class's method could be translated to a macro or
            // an intrinsic with no address, so it goes through a bridge.
            boolean direct = !isCtorRef && targetTypes.length == captured.length + samArgs.length
                    && LambdaCarriers.cType(implReturnType).equals(LambdaCarriers.cType(returnType))
                    && Util.mangle(implMethod.getOwner()).equals(clsName)
                    && (invokeOpcode == Opcodes.INVOKESTATIC
                        || (implMethod.getName().startsWith("lambda$")
                            && (invokeOpcode == Opcodes.INVOKESPECIAL || invokeOpcode == Opcodes.INVOKEVIRTUAL)));
            for (int i = 0; direct && i < targetTypes.length; i++) {
                String have = i < captured.length ? LambdaCarriers.kindCType(shape.charAt(i))
                        : LambdaCarriers.cType(samArgs[i - captured.length]);
                direct = have.equals(LambdaCarriers.cType(targetTypes[i]));
            }
            String fnOwner;
            String fnName;
            String fnDesc;
            if (direct) {
                fnOwner = implMethod.getOwner();
                fnName = implMethod.getName();
                fnDesc = implMethod.getDesc();
            } else {
                // A bridge with the carrier's convention that adapts and calls on.
                StringBuilder bridgeDesc = new StringBuilder("(");
                for (int i = 0; i < captured.length; i++) {
                    bridgeDesc.append(LambdaCarriers.fieldDesc(shape.charAt(i)));
                }
                for (Type t : samArgs) {
                    bridgeDesc.append(t.getDescriptor());
                }
                bridgeDesc.append(')').append(returnType.getDescriptor());
                fnOwner = clsName;
                fnName = "cn1fnBridge" + n;
                fnDesc = bridgeDesc.toString();
                BytecodeMethod bridge = new BytecodeMethod(clsName, Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC
                        | Opcodes.ACC_SYNTHETIC, fnName, fnDesc, null, null);
                cls.addMethod(bridge);
                boolean adapt = targetTypes.length == captured.length + samArgs.length;
                if (isCtorRef) {
                    bridge.addTypeInstruction(Opcodes.NEW, implMethod.getOwner());
                    bridge.addInstruction(Opcodes.DUP);
                }
                int local = 0;
                int targetIndex = 0;
                for (int i = 0; i < captured.length; i++) {
                    char kind = shape.charAt(i);
                    Type stored = Type.getType(LambdaCarriers.fieldDesc(kind));
                    bridge.addVariableOperation(stored.getOpcode(Opcodes.ILOAD), local);
                    local += stored.getSize();
                    if (kind == 'O' && !"java/lang/Object".equals(captured[i].getInternalName())) {
                        bridge.addTypeInstruction(Opcodes.CHECKCAST, captured[i].getInternalName());
                    }
                    if (adapt) {
                        adaptLambdaType(bridge, captured[i], targetTypes[targetIndex]);
                    }
                    targetIndex++;
                }
                for (Type t : samArgs) {
                    bridge.addVariableOperation(t.getOpcode(Opcodes.ILOAD), local);
                    local += t.getSize();
                    if (adapt) {
                        adaptLambdaType(bridge, t, targetTypes[targetIndex]);
                    }
                    targetIndex++;
                }
                bridge.addInvoke(invokeOpcode, implMethod.getOwner(), implMethod.getName(), implMethod.getDesc(),
                        !isCtorRef && implMethod.isInterface());
                adaptLambdaType(bridge, implReturnType, returnType);
                bridge.addInstruction(returnType.getOpcode(Opcodes.IRETURN));
                bridge.setMaxes(20, local);
            }

            String carrierDesc = "L" + carrierName + ";";
            String factoryName = "cn1fnNew" + n;
            String factoryDesc = desc.substring(0, desc.lastIndexOf(')') + 1) + carrierDesc;
            BytecodeMethod factory = new BytecodeMethod(clsName, Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC
                    | Opcodes.ACC_SYNTHETIC, factoryName, factoryDesc, null, null);
            cls.addMethod(factory);
            Label haveIt = null;
            String cacheName = "cn1fnInstance" + n;
            if (captured.length == 0) {
                // Indistinguishable instances: allocate once (see the class-per-lambda
                // path below for why this needs no lock).
                cls.addField(new ByteCodeField(clsName, Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC
                        | Opcodes.ACC_SYNTHETIC, cacheName, carrierDesc, null, null));
                haveIt = new Label();
                factory.addField(cls, Opcodes.GETSTATIC, clsName, cacheName, carrierDesc);
                factory.addInstruction(Opcodes.DUP);
                factory.addJump(Opcodes.IFNONNULL, haveIt);
                factory.addInstruction(Opcodes.POP);
            }
            factory.addTypeInstruction(Opcodes.NEW, carrierName);
            factory.addInstruction(Opcodes.DUP);
            factory.addInvoke(Opcodes.INVOKESPECIAL, carrierName, "<init>", "()V", false);
            factory.addInstruction(Opcodes.DUP);
            factory.addRawInstruction(new LambdaCarriers.FunctionAddress(fnOwner, fnName, fnDesc));
            factory.addField(carrier, Opcodes.PUTFIELD, carrierName, "fn", "J");
            int arg = 0;
            for (int i = 0; i < captured.length; i++) {
                factory.addInstruction(Opcodes.DUP);
                factory.addVariableOperation(captured[i].getOpcode(Opcodes.ILOAD), arg);
                arg += captured[i].getSize();
                factory.addField(carrier, Opcodes.PUTFIELD, carrierName, "c" + i,
                        LambdaCarriers.fieldDesc(shape.charAt(i)));
            }
            if (haveIt != null) {
                factory.addInstruction(Opcodes.DUP);
                factory.addField(cls, Opcodes.PUTSTATIC, clsName, cacheName, carrierDesc);
                factory.addLabel(haveIt);
            }
            factory.addInstruction(Opcodes.ARETURN);
            factory.setMaxes(6, arg);
            mtd.addInvoke(Opcodes.INVOKESTATIC, clsName, factoryName, factoryDesc, false);
            com.codename1.tools.translator.bytecodes.Invoke site =
                    (com.codename1.tools.translator.bytecodes.Invoke) mtd.getInstructions().get(mtd.getInstructions().size() - 1);
            site.setLambdaSam(LambdaCarriers.sam(carrier, name, samType.getDescriptor()));
            site.setLambdaCarrier(carrierName, new com.codename1.tools.translator.bytecodes.Invoke(
                    Opcodes.INVOKESTATIC, fnOwner, fnName, fnDesc, false));
            return true;
        }

        private void adaptLambdaType(BytecodeMethod m, Type from, Type to) {
            if (from.equals(to)) {
                return;
            }
            int toSort = to.getSort();
            int fromSort = from.getSort();
            if (toSort == Type.VOID) {
                if (fromSort != Type.VOID) {
                    m.addInstruction(from.getSize() == 2 ? Opcodes.POP2 : Opcodes.POP);
                }
                return;
            }
            if (fromSort == Type.VOID) {
                return; // nothing on the stack to adapt
            }
            boolean toRef = toSort == Type.OBJECT || toSort == Type.ARRAY;
            boolean fromRef = fromSort == Type.OBJECT || fromSort == Type.ARRAY;

            if (!toRef && fromRef) {
                // unbox: cast to the wrapper (when the source is Object/Number
                // rather than the exact wrapper) then invoke its xxxValue()
                String wrapper = wrapperType(toSort);
                if (wrapper == null) {
                    return;
                }
                if (!wrapper.equals(from.getInternalName())) {
                    m.addTypeInstruction(Opcodes.CHECKCAST, wrapper);
                }
                m.addInvoke(Opcodes.INVOKEVIRTUAL, wrapper, unboxMethod(toSort), "()" + to.getDescriptor(), false);
                return;
            }
            if (toRef && !fromRef) {
                // box via Wrapper.valueOf(primitive); the boxed wrapper is
                // assignment compatible with the reference target by contract
                String wrapper = wrapperType(fromSort);
                if (wrapper == null) {
                    return;
                }
                m.addInvoke(Opcodes.INVOKESTATIC, wrapper, "valueOf", "(" + from.getDescriptor() + ")L" + wrapper + ";", false);
                return;
            }
            if (!toRef && !fromRef) {
                emitPrimitiveConversion(m, from, to);
                return;
            }
            // both references: narrow with a checkcast (generic erasure)
            if (!"java/lang/Object".equals(to.getInternalName())) {
                m.addTypeInstruction(Opcodes.CHECKCAST, to.getInternalName());
            }
        }

        private void emitPrimitiveConversion(BytecodeMethod m, Type from, Type to) {
            int t = to.getSort();
            int f = from.getSort();
            // byte/short/char/boolean live as int on the operand stack
            int fc = (f == Type.BOOLEAN || f == Type.BYTE || f == Type.SHORT || f == Type.CHAR) ? Type.INT : f;
            switch (t) {
                case Type.LONG:
                    if (fc == Type.INT) m.addInstruction(Opcodes.I2L);
                    else if (fc == Type.FLOAT) m.addInstruction(Opcodes.F2L);
                    else if (fc == Type.DOUBLE) m.addInstruction(Opcodes.D2L);
                    return;
                case Type.FLOAT:
                    if (fc == Type.INT) m.addInstruction(Opcodes.I2F);
                    else if (fc == Type.LONG) m.addInstruction(Opcodes.L2F);
                    else if (fc == Type.DOUBLE) m.addInstruction(Opcodes.D2F);
                    return;
                case Type.DOUBLE:
                    if (fc == Type.INT) m.addInstruction(Opcodes.I2D);
                    else if (fc == Type.LONG) m.addInstruction(Opcodes.L2D);
                    else if (fc == Type.FLOAT) m.addInstruction(Opcodes.F2D);
                    return;
                case Type.INT:
                case Type.BYTE:
                case Type.SHORT:
                case Type.CHAR:
                case Type.BOOLEAN:
                    // bring the source down to int first, then narrow if needed
                    if (fc == Type.LONG) m.addInstruction(Opcodes.L2I);
                    else if (fc == Type.FLOAT) m.addInstruction(Opcodes.F2I);
                    else if (fc == Type.DOUBLE) m.addInstruction(Opcodes.D2I);
                    if (t == Type.BYTE) m.addInstruction(Opcodes.I2B);
                    else if (t == Type.SHORT) m.addInstruction(Opcodes.I2S);
                    else if (t == Type.CHAR) m.addInstruction(Opcodes.I2C);
                    return;
                default:
                    return;
            }
        }

        private String wrapperType(int sort) {
            switch (sort) {
                case Type.BOOLEAN: return "java/lang/Boolean";
                case Type.BYTE: return "java/lang/Byte";
                case Type.CHAR: return "java/lang/Character";
                case Type.SHORT: return "java/lang/Short";
                case Type.INT: return "java/lang/Integer";
                case Type.LONG: return "java/lang/Long";
                case Type.FLOAT: return "java/lang/Float";
                case Type.DOUBLE: return "java/lang/Double";
                default: return null;
            }
        }

        private String unboxMethod(int sort) {
            switch (sort) {
                case Type.BOOLEAN: return "booleanValue";
                case Type.BYTE: return "byteValue";
                case Type.CHAR: return "charValue";
                case Type.SHORT: return "shortValue";
                case Type.INT: return "intValue";
                case Type.LONG: return "longValue";
                case Type.FLOAT: return "floatValue";
                case Type.DOUBLE: return "doubleValue";
                default: return null;
            }
        }

        private void appendConcatLiteral(BytecodeMethod targetMethod, CharSequence literal) {
            if (literal == null || literal.length() == 0) {
                return;
            }
            targetMethod.addLdc(literal.toString());
            targetMethod.addInvoke(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append", "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);
        }

        private void appendConcatArgument(BytecodeMethod targetMethod, Type argType, int localIndex) {
            targetMethod.addVariableOperation(argType.getOpcode(Opcodes.ILOAD), localIndex);
            String appendDesc;
            switch (argType.getSort()) {
                case Type.BOOLEAN:
                    appendDesc = "(Z)Ljava/lang/StringBuilder;";
                    break;
                case Type.CHAR:
                    appendDesc = "(C)Ljava/lang/StringBuilder;";
                    break;
                case Type.BYTE:
                case Type.SHORT:
                case Type.INT:
                    appendDesc = "(I)Ljava/lang/StringBuilder;";
                    break;
                case Type.LONG:
                    appendDesc = "(J)Ljava/lang/StringBuilder;";
                    break;
                case Type.FLOAT:
                    appendDesc = "(F)Ljava/lang/StringBuilder;";
                    break;
                case Type.DOUBLE:
                    appendDesc = "(D)Ljava/lang/StringBuilder;";
                    break;
                case Type.OBJECT:
                    if ("java/lang/String".equals(argType.getInternalName())) {
                        appendDesc = "(Ljava/lang/String;)Ljava/lang/StringBuilder;";
                    } else {
                        appendDesc = "(Ljava/lang/Object;)Ljava/lang/StringBuilder;";
                    }
                    break;
                case Type.ARRAY:
                default:
                    appendDesc = "(Ljava/lang/Object;)Ljava/lang/StringBuilder;";
                    break;
            }
            targetMethod.addInvoke(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append", appendDesc, false);
        }

        @Override
        public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
            mtd.addInvoke(opcode, owner, name, desc, itf);
            super.visitMethodInsn(opcode, owner, name, desc, itf);
            if ("java/lang/StringBuilder".equals(owner)) {
                recordBuilderNode(true);
            }
            if (dupAnalysisNode != null
                    && (opcode == Opcodes.INVOKEVIRTUAL || opcode == Opcodes.INVOKEINTERFACE)
                    && ByteCodeTranslator.output == ByteCodeTranslator.OutputType.OUTPUT_TYPE_JAVASCRIPT) {
                java.util.List<com.codename1.tools.translator.bytecodes.Instruction> body = mtd.getInstructions();
                com.codename1.tools.translator.bytecodes.Instruction last = body.get(body.size() - 1);
                if (last instanceof com.codename1.tools.translator.bytecodes.Invoke) {
                    typeFlowInvokes.put(dupAnalysisNode.instructions.getLast(),
                            (com.codename1.tools.translator.bytecodes.Invoke) last);
                }
            }
            if (dupAnalysisNode != null && (LocalReceiverTypes.isCandidate(opcode, owner, name, desc)
                    || sawLambdaIndy && LocalReceiverTypes.isLambdaCandidate(opcode))) {
                java.util.List<com.codename1.tools.translator.bytecodes.Instruction> body = mtd.getInstructions();
                flowInvokes.put(dupAnalysisNode.instructions.getLast(),
                        (com.codename1.tools.translator.bytecodes.Invoke) body.get(body.size() - 1));
            }
        }

        @Override
        public void visitFieldInsn(int opcode, String owner, String name, String desc) {
            mtd.addField(cls, opcode, owner, name, desc);
            super.visitFieldInsn(opcode, owner, name, desc); 
        }

        @Override
        public void visitTypeInsn(int opcode, String type) {
            mtd.addTypeInstruction(opcode, type);
            super.visitTypeInsn(opcode, type); 
            if (opcode == Opcodes.NEW && "java/lang/StringBuilder".equals(type)) {
                recordBuilderNode(false);
            }
        }

        /// Pairs the node just teed into the MethodNode with the instruction just added,
        /// when that instruction is of the expected kind (an intrinsic may add another).
        private void recordBuilderNode(boolean invoke) {
            com.codename1.tools.translator.classfile.tree.MethodNode node = dupAnalysisNode;
            if (node == null || ByteCodeTranslator.output != ByteCodeTranslator.OutputType.OUTPUT_TYPE_JAVASCRIPT) {
                return;
            }
            java.util.List<com.codename1.tools.translator.bytecodes.Instruction> body = mtd.getInstructions();
            if (body.isEmpty()) {
                return;
            }
            com.codename1.tools.translator.bytecodes.Instruction last = body.get(body.size() - 1);
            if (invoke ? last instanceof com.codename1.tools.translator.bytecodes.Invoke
                    : last instanceof com.codename1.tools.translator.bytecodes.TypeInstruction) {
                builderNodes.put(node.instructions.getLast(), last);
            }
        }

        @Override
        public void visitVarInsn(int opcode, int var) {
            mtd.addVariableOperation(opcode, var);
            super.visitVarInsn(opcode, var); 
        }

        @Override
        public void visitIntInsn(int opcode, int operand) {
            mtd.addVariableOperation(opcode, operand);
            super.visitIntInsn(opcode, operand); 
        }

        @Override
        public void visitInsn(int opcode) {
            mtd.addInstruction(opcode);
            super.visitInsn(opcode); 
        }


        @Override
        public void visitCode() {
            super.visitCode(); 
        }


        @Override
        public AnnotationVisitor visitParameterAnnotation(int parameter, String desc, boolean visible) {
            if (mv == null) return null;
            return new AnnotationVisitorWrapper(super.visitParameterAnnotation(parameter, desc, visible));
        }


        @Override
        public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
            if ("Lcom/codename1/html5/js/JSBody;".equals(desc) || "Lorg/teavm/jso/JSBody;".equals(desc)) {
                return new JSBodyAnnotationVisitor(mtd);
            }
            if (JavascriptSuspensionAnalysis.DETACHED_ANNOTATION.equals(desc)) {
                mtd.markJavascriptDetached();
            }
            if (DISABLE_DEBUG_INFO_ANNOTATION.equals(desc)) {
                mtd.setDisableDebugInfo(true);
            } else if (DISABLE_NULL_AND_ARRAY_BOUNDS_CHECKS_ANNOTATION.equals(desc)) {
                mtd.setDisableNullAndArrayBoundsChecks(true);
            } else if (ALLOCATION_ALLOWED_ANNOTATION.equals(desc)) {
                mtd.setAllocationAllowed(true);
            }
            if (mv == null) return null;
            return new AnnotationVisitorWrapper(super.visitAnnotation(desc, visible));
        }

        @Override
        public AnnotationVisitor visitAnnotationDefault() {
            if (mv == null) return null;
            return new AnnotationVisitorWrapper(super.visitAnnotationDefault());
        }

        @Override
        public void visitParameter(String name, int access) {
            super.visitParameter(name, access); 
        }    
        
        
    }
    
    static class FieldVisitorWrapper extends FieldVisitor {

        public FieldVisitorWrapper(FieldVisitor fv) {
            super(fv);
        }

        @Override
        public void visitEnd() {
            super.visitEnd(); 
        }



        @Override
        public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
            return super.visitAnnotation(desc, visible); 
        }
        
    }
    
    static class AnnotationVisitorWrapper extends AnnotationVisitor {

        public AnnotationVisitorWrapper(AnnotationVisitor av) {
            super(av);
        }

        @Override
        public void visitEnd() {
            super.visitEnd(); 
        }

        @Override
        public AnnotationVisitor visitArray(String name) {
            if (av == null) return null;
            return super.visitArray(name); 
        }

        @Override
        public AnnotationVisitor visitAnnotation(String name, String desc) {
            if (av == null) return null;
            return super.visitAnnotation(name, desc); 
        }

        @Override
        public void visitEnum(String name, String desc, String value) {
            super.visitEnum(name, desc, value); 
        }

        @Override
        public void visit(String name, Object value) {
            super.visit(name, value); 
        }
        
        
    
    }

    static class JSBodyAnnotationVisitor extends AnnotationVisitor {
        private final BytecodeMethod method;
        private String script;
        private java.util.List<String> params = new java.util.ArrayList<>();

        public JSBodyAnnotationVisitor(BytecodeMethod method) {
            super();
            this.method = method;
        }

        @Override
        public void visit(String name, Object value) {
            if ("script".equals(name)) {
                script = (String) value;
            }
            super.visit(name, value);
        }

        @Override
        public AnnotationVisitor visitArray(String name) {
            if ("params".equals(name)) {
                return new AnnotationVisitor() {
                    @Override
                    public void visit(String name, Object value) {
                        params.add((String) value);
                    }
                };
            }
            return super.visitArray(name);
        }

        @Override
        public void visitEnd() {
            if (script != null) {
                method.setJsBodyScript(script);
                method.setJsBodyParams(params.toArray(new String[0]));
            }
            super.visitEnd();
        }
    }

    /// -Dcn1.iteratorCensus=true: report which Iterator implementations could live in the
    /// caller's stack frame, and why the rest could not.
    ///
    /// Round 23 established that the iterator universe is closed and ours -- 33 of 34
    /// implementations are java.util classes, every one of them a parent reference plus a
    /// handful of primitives. That makes a uniform stack buffer possible, but only for
    /// classes whose instances provably cannot outlive the loop. Three conditions have to
    /// hold together, and this census measures all three:
    ///
    ///   1. `this` does not escape any method of the iterator class, its constructor
    ///      included -- a ctor that registers itself with its parent is the obvious way an
    ///      iterator outlives the frame;
    ///   2. at every site that allocates one, the new object does not escape that method
    ///      except by being returned -- which covers an iterator() that caches what it
    ///      hands out;
    ///   3. the for-each site's own slot does not escape, which the indexed lowering
    ///      already proves separately.
    ///
    /// Printed rather than assumed because the mechanism is only as sound as this set, and
    /// a class silently dropping out of it is a performance regression that no gate would
    /// otherwise report.
    /// Classes whose instances may live in the caller's stack frame, by mangled name.
    /// COMPUTED, never listed: a hand-written set goes stale the moment someone edits an
    /// iterator, and the failure would be a dangling pointer rather than a compile error.
    private static final java.util.Set<String> stackIterClasses = new java.util.HashSet<String>();

    public static boolean isStackIterator(String mangledClsName) {
        return stackIterClasses.contains(mangledClsName);
    }

    /// Do all of these callees keep `this` to themselves? The precise form of the
    /// receiver check: only the methods a site ACTUALLY invokes on the tracked object
    /// matter, not every method the class happens to declare.
    ///
    /// WHAT "CHECKED ON ITS OWN" HAS TO MEAN.
    ///
    /// The escape walk lets the tracked object be a receiver because the callee is
    /// examined separately, and frame-exit retirement stamps the object dead on the
    /// strength of that examination. A wrong yes is not a missed optimization: a
    /// retired object that is still reachable only from a thread's roots is not
    /// re-marked (the root scan refuses a reference whose mark reads as already
    /// reclaimed), so the next sweep frees it under its user. Four ways the answer
    /// used to be yes without the body that runs ever having been read, each of
    /// which emitted a retirement for a live object:
    ///
    ///   1. A NATIVE callee has no bytecode, so the walk saw an empty method and
    ///      found nothing wrong with it. `Thread.start()` is native and hands its
    ///      receiver to a new thread: `Thread t = new Thread(r); t.start();` with
    ///      `t` kept in a local retired the Thread object of a running thread, and
    ///      `Thread.finalize()` then freed that thread's native state while it was
    ///      executing on it. An ABSTRACT callee is the same empty body.
    ///   2. The call site names the method by the receiver's STATIC type. What runs
    ///      is the override in the object's own class, which the static name does
    ///      not lead to. The allocation site knows the exact class -- it is the
    ///      operand of the NEW -- so virtual calls are resolved from there.
    ///   3. The callee's own calls on `this` were recorded by its walk and then
    ///      dropped: `void publish() { register(); }` read as keeping `this`
    ///      whatever `register` did. They are followed now, against the same exact
    ///      class, because `this` in the callee is the same object.
    ///   4. A callee that could not be found answered no already, and still does.
    ///
    /// `exactClass` is the class named by the NEW whose object is being retired.
    static boolean calleesKeepThis(String exactClass, List<String> calls,
            Map<String, Boolean> memo) {
        for (int i = 0; i < calls.size(); i++) {
            if (!calleeKeepsThis(exactClass, calls.get(i), memo)) {
                return false;
            }
        }
        return true;
    }

    /// One callee, and everything it in turn calls on `this`.
    ///
    /// A callee already being examined further up this same query answers yes for
    /// now. That is sound and not a shortcut: "nothing reachable from here leaks
    /// `this`" is refuted only by an actual leaking instruction, every method on a
    /// cycle has its own body walked exactly once, and one refusal anywhere fails the
    /// whole query. The provisional yes must therefore never outlive the query, which
    /// is why the memo is created per allocation site and is not a field.
    private static boolean calleeKeepsThis(String exactClass, String call,
            Map<String, Boolean> memo) {
        Boolean cached = memo.get(call);
        if (cached != null) {
            return cached.booleanValue();
        }
        memo.put(call, Boolean.TRUE);
        boolean safe = false;
        BytecodeMethod m = resolveReceiverCall(exactClass, call);
        // An unresolved callee, or one with no body, answers NO: an unknown body is
        // an unchecked body.
        if (m != null && !m.isNative() && !m.isAbstract()
                && IteratorEscape.thisEscapes(m) == IteratorEscape.SAFE) {
            // Copied before recursing: the list belongs to the last walk and the
            // next thisEscapes call clears it.
            List<String> inner = new ArrayList<String>(IteratorEscape.receiverCalls);
            safe = true;
            for (int i = 0; i < inner.size(); i++) {
                if (!calleeKeepsThis(exactClass, inner.get(i), memo)) {
                    safe = false;
                    break;
                }
            }
        }
        memo.put(call, Boolean.valueOf(safe));
        return safe;
    }

    /// The method a recorded receiver call actually runs, or null when that cannot
    /// be established.
    ///
    /// `call` is owner.name+desc as IteratorEscape recorded it, prefixed with
    /// IteratorEscape.EXACT_CALL for an INVOKESPECIAL. That one is not dispatched: it
    /// runs the method of the class it names (a constructor, a private method, a
    /// `super.` call), found there or inherited from above it. Everything else is
    /// dispatched on the object, so the search starts at the object's own class and
    /// the first declaration going up the superclass chain is the one that runs.
    ///
    /// A default method inherited from an interface is found by neither search and
    /// answers null, which the caller reads as no.
    private static BytecodeMethod resolveReceiverCall(String exactClass, String call) {
        boolean exact = call.startsWith(IteratorEscape.EXACT_CALL);
        String key = exact ? call.substring(IteratorEscape.EXACT_CALL.length()) : call;
        int dot = key.indexOf('.');
        if (dot < 0) {
            return null;
        }
        String rest = key.substring(dot + 1);
        int paren = rest.indexOf('(');
        if (paren < 0) {
            return null;
        }
        String name = rest.substring(0, paren);
        // BytecodeMethod renames <init> to __INIT__ (see BytecodeMethod:902). Without
        // this the constructor never resolves, and since EVERY new is followed by
        // INVOKESPECIAL <init> on the receiver, every site answers "unsafe" -- which is
        // exactly how the first cut of this check reported ZERO retirable sites.
        if ("<init>".equals(name)) {
            name = "__INIT__";
        }
        String desc = rest.substring(paren);
        if (!exact) {
            // A private method is never overridden, yet class files from Java 11 on
            // call one with INVOKEVIRTUAL (nestmates). Searching from the object's
            // class would find a subclass's unrelated method of the same name and
            // check the wrong body, so the owner's private method wins.
            ByteCodeClass owner = getClassByName(key.substring(0, dot).replace('.', '_'));
            if (owner != null) {
                for (BytecodeMethod m : owner.getMethods()) {
                    if (m.isPrivate() && m.getMethodName().equals(name) && desc.equals(m.getDesc())) {
                        return m;
                    }
                }
            }
        }
        String start = exact ? key.substring(0, dot) : exactClass;
        // Bounded so that a malformed hierarchy cannot spin here.
        for (int depth = 0; start != null && depth < 256; depth++) {
            ByteCodeClass c = getClassByName(start.replace('.', '_'));
            if (c == null) {
                return null;    // not in this closed world
            }
            for (BytecodeMethod m : c.getMethods()) {
                if (m.getMethodName().equals(name) && desc.equals(m.getDesc())) {
                    return m;
                }
            }
            if ("__INIT__".equals(name)) {
                return null;    // a constructor is never inherited
            }
            start = c.getBaseClass();
        }
        return null;
    }

    static void iteratorStackCensus() {
        boolean verbose = "true".equals(System.getProperty("cn1.iteratorCensus"));
        int total = 0, safeClasses = 0, leakThis = 0, unknownThis = 0;
        int sites = 0, safeSites = 0, leakSites = 0, unknownSites = 0;
        StringBuilder rejected = new StringBuilder();
        StringBuilder accepted = new StringBuilder();
        // Index allocating methods once. Scanning every instruction separately for
        // every iterator implementation makes this pass proportional to their
        // product, even though each NEW names exactly one class.
        Map<String, List<BytecodeMethod>> allocations = new HashMap<String, List<BytecodeMethod>>();
        for (ByteCodeClass c : classes) {
            if (implementsIterator(c)) {
                allocations.put(IteratorEscape.mangle(c.getClsName()), new ArrayList<BytecodeMethod>());
            }
        }
        for (ByteCodeClass c : classes) {
            for (BytecodeMethod m : c.getMethods()) {
                for (Instruction instruction : m.getInstructions()) {
                    if (instruction instanceof TypeInstruction && instruction.getOpcode() == Opcodes.NEW) {
                        List<BytecodeMethod> methods = allocations.get(IteratorEscape.mangle(
                                ((TypeInstruction) instruction).getTypeName()));
                        // A method is one analysis site even if it allocates the
                        // same iterator more than once. Methods are visited contiguously.
                        if (methods != null && (methods.isEmpty() || methods.get(methods.size() - 1) != m)) {
                            methods.add(m);
                        }
                    }
                }
            }
        }
        for (ByteCodeClass c : classes) {
            if (!implementsIterator(c)) {
                continue;
            }
            total++;
            int worst = IteratorEscape.SAFE;
            String why = null;
            String reason = "";
            for (BytecodeMethod m : c.getMethods()) {
                int r = IteratorEscape.thisEscapes(m);
                if (r != IteratorEscape.SAFE && worst == IteratorEscape.SAFE) {
                    worst = r;
                    why = m.getMethodName();
                    // Captured HERE: lastReason is overwritten by every later method, so
                    // reading it after the loop names the wrong instruction.
                    reason = IteratorEscape.lastReason;
                }
            }
            boolean eligible = worst == IteratorEscape.SAFE;
            if (worst == IteratorEscape.SAFE) {
                safeClasses++;
            } else if (worst == IteratorEscape.ESCAPES) {
                leakThis++;
                rejected.append("    ").append(c.getClsName()).append(" -- this escapes in ")
                        .append(why).append("\n");
            } else {
                unknownThis++;
                rejected.append("    ").append(c.getClsName()).append(" -- unanalysable ")
                        .append(why).append(": ").append(reason).append("\n");
            }
            // Every site that allocates this iterator, anywhere in the closed world.
            String mangled = IteratorEscape.mangle(c.getClsName());
            for (BytecodeMethod m : allocations.get(mangled)) {
                sites++;
                int r = IteratorEscape.newEscapes(m, mangled);
                if (r != IteratorEscape.SAFE) {
                    // ONE leaking site disqualifies the whole class. The buffer is
                    // taken by class, not by site -- __NEW_X cannot tell which caller
                    // it is serving -- so eligibility must hold everywhere the class
                    // is allocated, not merely at the sites we like.
                    eligible = false;
                }
                if (r == IteratorEscape.SAFE) {
                    safeSites++;
                    accepted.append("    OK ").append(m.getClsName()).append(".")
                            .append(m.getMethodName()).append(" -> ")
                            .append(c.getClsName()).append("\n");
                } else if (r == IteratorEscape.ESCAPES) {
                    leakSites++;
                    rejected.append("    site ").append(m.getClsName()).append(".")
                            .append(m.getMethodName()).append(" leaks a ")
                            .append(c.getClsName()).append("\n");
                } else {
                    unknownSites++;
                    rejected.append("    site ").append(m.getClsName()).append(".")
                            .append(m.getMethodName()).append(" unanalysable for ")
                            .append(c.getClsName()).append(": ")
                            .append(IteratorEscape.lastReason).append("\n");
                }
            }
            if (eligible) {
                stackIterClasses.add(mangled);
            }
        }
        if (!verbose) {
            return;
        }
        System.out.println("[ITER] Iterator implementations=" + total
                + " thisSafe=" + safeClasses + " thisEscapes=" + leakThis
                + " unanalysable=" + unknownThis);
        System.out.println("[ITER] allocation sites=" + sites
                + " safe=" + safeSites + " escaping=" + leakSites
                + " unanalysable=" + unknownSites);
        System.out.println("[ITER] stack-eligible classes=" + stackIterClasses.size());
        System.out.println("[ITER] eligible set=" + stackIterClasses);
        if (accepted.length() > 0) {
            System.out.println("[ITER] eligible allocation sites:");
            System.out.print(accepted);
        }
        if (rejected.length() > 0) {
            System.out.println("[ITER] refusals:");
            System.out.print(rejected);
        }
    }

    private static boolean implementsIterator(ByteCodeClass c) {
        for (ByteCodeClass w = c; w != null; w = w.getBaseClassObject()) {
            for (String i : w.getBaseInterfaces()) {
                String n = IteratorEscape.mangle(i);
                if ("java_util_Iterator".equals(n) || "java_util_ListIterator".equals(n)
                        || "java_util_Enumeration".equals(n)) {
                    return true;
                }
            }
        }
        return false;
    }

}
