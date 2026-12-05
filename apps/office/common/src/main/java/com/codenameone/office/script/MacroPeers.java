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
package com.codenameone.office.script;

import com.codename1.impl.interp.InterpBacked;
import com.codename1.impl.interp.InterpMethod;
import com.codename1.impl.interp.InterpObject;
import com.codename1.impl.interp.InterpObjectFactory;
import com.codename1.impl.interp.InterpRuntime;

import java.util.Comparator;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BinaryOperator;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntBinaryOperator;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntFunction;
import java.util.function.ToLongFunction;
import java.util.function.UnaryOperator;

/// The host side of a macro's lambdas. A macro may not extend or implement a library
/// type, with one exception: the functional interfaces in [#PEERS], so that
/// `list.sort((a, b) -> ...)` and `office.defineFunction("NAME", args -> ...)` work.
/// Each has a hand-written peer that hands the call back to the interpreter; there is
/// no reflection, and any other supertype is refused as before.
final class MacroPeers implements InterpObjectFactory {
    /// The interfaces a macro's class may implement, most specific first: a lambda
    /// for `UnaryOperator` also implements `Function`, and one peer covers both.
    static final String[] PEERS = {
        "java/util/function/UnaryOperator",
        "java/util/function/BinaryOperator",
        "java/lang/Runnable",
        "java/util/Comparator",
        "java/util/function/Function",
        "java/util/function/BiFunction",
        "java/util/function/Supplier",
        "java/util/function/Consumer",
        "java/util/function/BiConsumer",
        "java/util/function/Predicate",
        "java/util/function/IntPredicate",
        "java/util/function/IntFunction",
        "java/util/function/IntUnaryOperator",
        "java/util/function/IntBinaryOperator",
        "java/util/function/ToIntFunction",
        "java/util/function/ToLongFunction",
        "java/util/function/ToDoubleFunction",
    };

    private static final String FN = "java/util/function/";

    private static final String O = "Ljava/lang/Object;";

    private InterpRuntime runtime;

    /// Sets the runtime that calls on a peer are dispatched to.
    void attach(InterpRuntime rt) {
        runtime = rt;
    }

    @Override
    public boolean canExtend(String hostSuperclassName) {
        return hostSuperclassName == null || "java/lang/Object".equals(hostSuperclassName);
    }

    @Override
    public String peerClassName(Object peer) {
        return peer instanceof Peer ? ((Peer) peer).iface : null;
    }

    @Override
    public Object createPeer(InterpObject object, String hostSuperclassName, String[] hostInterfaceNames,
                             String superConstructorDescriptor, Object[] superConstructorArgs) {
        if (!canExtend(hostSuperclassName) || hostInterfaceNames == null || hostInterfaceNames.length == 0) {
            throw refused(hostSuperclassName);
        }
        String chosen = null;
        for (String p : PEERS) {
            if (contains(hostInterfaceNames, p)) {
                chosen = p;
                break;
            }
        }
        if (chosen == null) {
            throw refused(hostInterfaceNames[0]);
        }
        for (String n : hostInterfaceNames) {
            if (!n.equals(chosen) && !covers(chosen, n)) {
                throw refused(n);
            }
        }
        return create(chosen, object);
    }

    private static IllegalStateException refused(String type) {
        return new IllegalStateException("Java macros cannot extend or implement "
                + (type == null ? "library classes" : type.replace('/', '.'))
                + "; a lambda may be a Runnable, Comparator, Function, BiFunction, UnaryOperator,"
                + " BinaryOperator, Supplier, Consumer, BiConsumer, Predicate, IntPredicate,"
                + " IntFunction, IntUnaryOperator, IntBinaryOperator, ToIntFunction,"
                + " ToLongFunction or ToDoubleFunction");
    }

    private static boolean contains(String[] a, String s) {
        for (String x : a) {
            if (s.equals(x)) {
                return true;
            }
        }
        return false;
    }

    private static boolean covers(String chosen, String other) {
        return "java/util/function/UnaryOperator".equals(chosen) && "java/util/function/Function".equals(other)
                || "java/util/function/BinaryOperator".equals(chosen)
                && "java/util/function/BiFunction".equals(other);
    }

    private Peer create(String iface, InterpObject o) {
        if ("java/util/function/UnaryOperator".equals(iface)) {
            return new Unary(this, o, iface);
        }
        if ("java/util/function/BinaryOperator".equals(iface)) {
            return new Binary(this, o, iface);
        }
        if ("java/lang/Runnable".equals(iface)) {
            return new Run(this, o, iface);
        }
        if ("java/util/Comparator".equals(iface)) {
            return new Compare(this, o, iface);
        }
        if ("java/util/function/Function".equals(iface)) {
            return new Fn(this, o, iface);
        }
        if ("java/util/function/BiFunction".equals(iface)) {
            return new BiFn(this, o, iface);
        }
        if ("java/util/function/Supplier".equals(iface)) {
            return new Supply(this, o, iface);
        }
        if ("java/util/function/Consumer".equals(iface)) {
            return new Consume(this, o, iface);
        }
        if ("java/util/function/BiConsumer".equals(iface)) {
            return new BiConsume(this, o, iface);
        }
        if ((FN + "Predicate").equals(iface)) {
            return new Test(this, o, iface);
        }
        if ((FN + "IntPredicate").equals(iface)) {
            return new IntTest(this, o, iface);
        }
        if ((FN + "IntFunction").equals(iface)) {
            return new IntFn(this, o, iface);
        }
        if ((FN + "IntUnaryOperator").equals(iface)) {
            return new IntUnary(this, o, iface);
        }
        if ((FN + "IntBinaryOperator").equals(iface)) {
            return new IntBinary(this, o, iface);
        }
        if ((FN + "ToIntFunction").equals(iface)) {
            return new ToInt(this, o, iface);
        }
        if ((FN + "ToLongFunction").equals(iface)) {
            return new ToLong(this, o, iface);
        }
        return new ToDouble(this, o, iface);
    }

    private static int asInt(Object v) {
        return v instanceof Number ? ((Number) v).intValue() : 0;
    }

    private static boolean asBoolean(Object v) {
        if (v instanceof Boolean) {
            return ((Boolean) v).booleanValue();
        }
        return v instanceof Number && ((Number) v).intValue() != 0;
    }

    /// A peer: the interpreted object it stands for and how to call into it.
    abstract static class Peer implements InterpBacked {
        private final MacroPeers owner;
        private final InterpObject object;
        final String iface;

        Peer(MacroPeers owner, InterpObject object, String iface) {
            this.owner = owner;
            this.object = object;
            this.iface = iface;
        }

        @Override
        public InterpObject getInterpObject() {
            return object;
        }

        final Object call(String name, String desc, Object[] args) {
            InterpMethod m = object.getType().resolve(name, desc);
            InterpRuntime rt = owner.runtime;
            if (m == null || rt == null) {
                throw new IllegalStateException(object.getType().getName() + " has no " + name + desc);
            }
            try {
                return rt.invoke(m, object, args);
            } catch (RuntimeException ex) {
                throw ex;
            } catch (Error ex) {
                throw ex;
            } catch (Throwable t) { //NOPMD AvoidCatchingThrowable - a macro's checked exception crosses a signature without throws
                throw new IllegalStateException(t.getMessage() == null ? t.toString() : t.getMessage(), t);
            }
        }
    }

    static final class Run extends Peer implements Runnable {
        Run(MacroPeers p, InterpObject o, String i) {
            super(p, o, i);
        }

        @Override
        public void run() {
            call("run", "()V", new Object[0]);
        }
    }

    @SuppressWarnings("rawtypes")
    static final class Compare extends Peer implements Comparator {
        Compare(MacroPeers p, InterpObject o, String i) {
            super(p, o, i);
        }

        @Override
        public int compare(Object a, Object b) {
            Object v = call("compare", "(" + O + O + ")I", new Object[] {a, b});
            return v instanceof Number ? ((Number) v).intValue() : 0;
        }
    }

    @SuppressWarnings("rawtypes")
    static class Fn extends Peer implements Function {
        Fn(MacroPeers p, InterpObject o, String i) {
            super(p, o, i);
        }

        @Override
        public Object apply(Object a) {
            return call("apply", "(" + O + ")" + O, new Object[] {a});
        }
    }

    @SuppressWarnings("rawtypes")
    static final class Unary extends Fn implements UnaryOperator {
        Unary(MacroPeers p, InterpObject o, String i) {
            super(p, o, i);
        }
    }

    @SuppressWarnings("rawtypes")
    static class BiFn extends Peer implements BiFunction {
        BiFn(MacroPeers p, InterpObject o, String i) {
            super(p, o, i);
        }

        @Override
        public Object apply(Object a, Object b) {
            return call("apply", "(" + O + O + ")" + O, new Object[] {a, b});
        }
    }

    @SuppressWarnings("rawtypes")
    static final class Binary extends BiFn implements BinaryOperator {
        Binary(MacroPeers p, InterpObject o, String i) {
            super(p, o, i);
        }
    }

    @SuppressWarnings("rawtypes")
    static final class Supply extends Peer implements Supplier {
        Supply(MacroPeers p, InterpObject o, String i) {
            super(p, o, i);
        }

        @Override
        public Object get() {
            return call("get", "()" + O, new Object[0]);
        }
    }

    @SuppressWarnings("rawtypes")
    static final class Consume extends Peer implements Consumer {
        Consume(MacroPeers p, InterpObject o, String i) {
            super(p, o, i);
        }

        @Override
        public void accept(Object a) {
            call("accept", "(" + O + ")V", new Object[] {a});
        }
    }

    @SuppressWarnings("rawtypes")
    static final class BiConsume extends Peer implements BiConsumer {
        BiConsume(MacroPeers p, InterpObject o, String i) {
            super(p, o, i);
        }

        @Override
        public void accept(Object a, Object b) {
            call("accept", "(" + O + O + ")V", new Object[] {a, b});
        }
    }

    @SuppressWarnings("rawtypes")
    static final class Test extends Peer implements Predicate {
        Test(MacroPeers p, InterpObject o, String i) {
            super(p, o, i);
        }

        @Override
        public boolean test(Object a) {
            Object v = call("test", "(" + O + ")Z", new Object[] {a});
            if (v instanceof Boolean) {
                return ((Boolean) v).booleanValue();
            }
            return v instanceof Number && ((Number) v).intValue() != 0;
        }
    }

    static final class IntTest extends Peer implements IntPredicate {
        IntTest(MacroPeers p, InterpObject o, String i) {
            super(p, o, i);
        }

        @Override
        public boolean test(int a) {
            return asBoolean(call("test", "(I)Z", new Object[] {Integer.valueOf(a)}));
        }
    }

    @SuppressWarnings("rawtypes")
    static final class IntFn extends Peer implements IntFunction {
        IntFn(MacroPeers p, InterpObject o, String i) {
            super(p, o, i);
        }

        @Override
        public Object apply(int a) {
            return call("apply", "(I)" + O, new Object[] {Integer.valueOf(a)});
        }
    }

    static final class IntUnary extends Peer implements IntUnaryOperator {
        IntUnary(MacroPeers p, InterpObject o, String i) {
            super(p, o, i);
        }

        @Override
        public int applyAsInt(int a) {
            return asInt(call("applyAsInt", "(I)I", new Object[] {Integer.valueOf(a)}));
        }
    }

    static final class IntBinary extends Peer implements IntBinaryOperator {
        IntBinary(MacroPeers p, InterpObject o, String i) {
            super(p, o, i);
        }

        @Override
        public int applyAsInt(int a, int b) {
            return asInt(call("applyAsInt", "(II)I", new Object[] {Integer.valueOf(a), Integer.valueOf(b)}));
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    static final class ToInt extends Peer implements ToIntFunction {
        ToInt(MacroPeers p, InterpObject o, String i) {
            super(p, o, i);
        }

        @Override
        public int applyAsInt(Object a) {
            return asInt(call("applyAsInt", "(" + O + ")I", new Object[] {a}));
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    static final class ToLong extends Peer implements ToLongFunction {
        ToLong(MacroPeers p, InterpObject o, String i) {
            super(p, o, i);
        }

        @Override
        public long applyAsLong(Object a) {
            Object v = call("applyAsLong", "(" + O + ")J", new Object[] {a});
            return v instanceof Number ? ((Number) v).longValue() : 0L;
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    static final class ToDouble extends Peer implements ToDoubleFunction {
        ToDouble(MacroPeers p, InterpObject o, String i) {
            super(p, o, i);
        }

        @Override
        public double applyAsDouble(Object a) {
            Object v = call("applyAsDouble", "(" + O + ")D", new Object[] {a});
            return v instanceof Number ? ((Number) v).doubleValue() : 0d;
        }
    }
}
