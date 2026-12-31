/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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
package com.codename1.python.runtime;

import java.util.ArrayList;
import java.util.List;

/// A function defined in Python source.
///
/// The transpiler emits the body as a [Body] lambda that receives its
/// parameters already bound into a flat array, in declaration order:
/// positional parameters, then `*args` (a tuple), keyword-only parameters,
/// then `**kwargs` (a dict). Binding follows CPython's rules and messages.
public class PyFunction extends PyObject {

    /// The compiled body of a function.
    public interface Body {
        Object run(Object[] a);
    }

    // A function with only positional parameters (at most six, defaults
    // allowed) is also compiled to take them directly: the transpiler picks
    // the matching constructor, and a call with exactly that many positional
    // arguments then allocates no argument array.

    public interface Body0 {
        Object run();
    }

    public interface Body1 {
        Object run(Object a);
    }

    public interface Body2 {
        Object run(Object a, Object b);
    }

    public interface Body3 {
        Object run(Object a, Object b, Object c);
    }

    public interface Body4 {
        Object run(Object a, Object b, Object c, Object d);
    }

    public interface Body5 {
        Object run(Object a, Object b, Object c, Object d, Object e);
    }

    public interface Body6 {
        Object run(Object a, Object b, Object c, Object d, Object e, Object f);
    }

    public interface Body7 {
        Object run(Object a, Object b, Object c, Object d, Object e, Object f, Object g);
    }

    public interface Body8 {
        Object run(Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h);
    }

    public interface Body9 {
        Object run(Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i);
    }

    public interface Body10 {
        Object run(Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j);
    }

    public interface Body11 {
        Object run(Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j, Object k);
    }

    public interface Body12 {
        Object run(Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j, Object k, Object l);
    }

    public interface Body13 {
        Object run(Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j, Object k, Object l, Object m);
    }

    public interface Body14 {
        Object run(Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j, Object k, Object l, Object m, Object n);
    }

    /// A function whose body is one float expression of its parameters
    /// also has its value as a raw double: the arithmetic alone, for the
    /// parameter types the expression implies. It answers NaN for "not
    /// computed here" (other argument types, an int overflow, a zero
    /// divisor, or a NaN result), and the caller then makes the ordinary
    /// call. It reads nothing but its arguments and has no side effects, so
    /// trying it first is never observable.
    public interface PureD1 {
        double run(Object a);
    }

    public interface PureD2 {
        double run(Object a, Object b);
    }

    public interface PureD3 {
        double run(Object a, Object b, Object c);
    }

    public interface PureD4 {
        double run(Object a, Object b, Object c, Object d);
    }

    /// The same twin for int arguments a caller holds unboxed (a `range`
    /// loop index), so no argument is boxed to make the call. Same NaN
    /// contract.
    public interface PureL1 {
        double run(long a);
    }

    public interface PureL2 {
        double run(long a, long b);
    }

    /// [#bindDirect]'s "not this way"; never a Python value.
    private static final Object UNBOUND = new Object();

    /// What a `def` says about its parameters, the same for every function
    /// object the `def` makes: generated code keeps one per `def` in a
    /// static field, so a closure made per call carries one reference here
    /// in place of six fields. Never changed after construction.
    public static final class Sig {
        public final String name;
        final String[] params;
        final int positional;
        final boolean varArgs;
        final int kwOnly;
        final boolean varKw;

        public Sig(String name, String[] params, int positional, boolean varArgs, int kwOnly, boolean varKw) {
            this.name = name;
            this.params = params;
            this.positional = positional;
            this.varArgs = varArgs;
            this.kwOnly = kwOnly;
            this.varKw = varKw;
        }
    }

    public final Sig sig;
    final Object[] defaults;
    final Object[] kwDefaults;
    /// The generic entry, taking the bound argument array. For a function
    /// made from a fixed-arity body ([#arity] set) it is an adapter made
    /// on first use: most closures are only ever called through their
    /// typed body, and one made per closure was a second object per `def`.
    private Body body;
    /// N when [#entry] is a `BodyN` every fast path calls with N positional
    /// arguments, -1 otherwise. One byte in place of fifteen typed copies of
    /// the same reference: a function object is made per closure, and those
    /// fields were most of its size.
    byte arity = -1;
    /// What a `def` site knows that is the same for every function object
    /// it makes: one per site, shared ([#site]), so a closure made per call
    /// does not carry nine references nothing reads on a call. A write
    /// through any setter copies it first ([#metaW]).
    public static final class Meta {
        String qualname;
        Object module;
        Object doc;
        Body0 annotationThunk;
        String annotationTable;
        PyModule annotationModule;
        /// The `pure` bodies ([#pure]): a function may carry a double one
        /// (`PureD*`) and a long one (`PureL*`) together, so one slot each.
        Object pureD;
        Object pureL;
        /// See [PyFunction#constant(Object)].
        Object constant;

        Meta copy() {
            Meta m = new Meta();
            m.qualname = qualname;
            m.module = module;
            m.doc = doc;
            m.annotationThunk = annotationThunk;
            m.annotationTable = annotationTable;
            m.annotationModule = annotationModule;
            m.pureD = pureD;
            m.pureL = pureL;
            m.constant = constant;
            return m;
        }
    }

    private static final Meta NO_META = new Meta();
    private Meta meta;
    private boolean metaShared;

    /// The site data for reading; never null.
    private Meta metaR() {
        Meta m = meta;
        return m == null ? NO_META : m;
    }

    /// The site data for writing: this function's own copy.
    private Meta metaW() {
        Meta m = meta;
        if (m == null) {
            m = new Meta();
            meta = m;
        } else if (metaShared) {
            m = m.copy();
            meta = m; // NOPMD RestoreOutsideFinally - copy on write, not a restore
            metaShared = false;
        }
        return m;
    }

    /// Attaches the site data a `def` site shares between the functions it
    /// makes: `qualname` (null when it is the name) and `__module__`, kept
    /// in `cache[i]` on first use. In place of `qual(q).inModule(m)`, which
    /// gave every closure its own copy.
    public PyFunction site(Meta[] cache, int i, String q, Object module) {
        Meta m = cache[i];
        if (m == null || m.module != module) { //NOPMD CompareObjectsWithEquals - identity is meant
            m = new Meta();
            m.qualname = q;
            m.module = module;
            cache[i] = m;
        }
        meta = m;
        metaShared = true;
        return this;
    }

    /// A closure that is its own fixed-arity body: generated code extends
    /// `FnN` with the `run` the `def` compiles to, so a nested `def` or
    /// `lambda` evaluated per call is one object, not a function wrapping a
    /// separate body. Only for functions without keyword-only parameters,
    /// whose typed entry every fast path takes.
    public abstract static class Fn0 extends PyFunction implements Body0 {
        protected Fn0(String name, String[] params, int positional, boolean varArgs, int kwOnly,
                boolean varKw, Object[] defaults, Object[] kwDefaults) {
            this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults);
        }

        protected Fn0(Sig sig, Object[] defaults, Object[] kwDefaults) {
            super(sig, defaults, kwDefaults, (Body) null);
            arity = 0;
            entry = this;
        }
    }

    public abstract static class Fn1 extends PyFunction implements Body1 {
        protected Fn1(String name, String[] params, int positional, boolean varArgs, int kwOnly,
                boolean varKw, Object[] defaults, Object[] kwDefaults) {
            this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults);
        }

        protected Fn1(Sig sig, Object[] defaults, Object[] kwDefaults) {
            super(sig, defaults, kwDefaults, (Body) null);
            arity = 1;
            entry = this;
        }
    }

    public abstract static class Fn2 extends PyFunction implements Body2 {
        protected Fn2(String name, String[] params, int positional, boolean varArgs, int kwOnly,
                boolean varKw, Object[] defaults, Object[] kwDefaults) {
            this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults);
        }

        protected Fn2(Sig sig, Object[] defaults, Object[] kwDefaults) {
            super(sig, defaults, kwDefaults, (Body) null);
            arity = 2;
            entry = this;
        }
    }

    public abstract static class Fn3 extends PyFunction implements Body3 {
        protected Fn3(String name, String[] params, int positional, boolean varArgs, int kwOnly,
                boolean varKw, Object[] defaults, Object[] kwDefaults) {
            this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults);
        }

        protected Fn3(Sig sig, Object[] defaults, Object[] kwDefaults) {
            super(sig, defaults, kwDefaults, (Body) null);
            arity = 3;
            entry = this;
        }
    }

    public abstract static class Fn4 extends PyFunction implements Body4 {
        protected Fn4(String name, String[] params, int positional, boolean varArgs, int kwOnly,
                boolean varKw, Object[] defaults, Object[] kwDefaults) {
            this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults);
        }

        protected Fn4(Sig sig, Object[] defaults, Object[] kwDefaults) {
            super(sig, defaults, kwDefaults, (Body) null);
            arity = 4;
            entry = this;
        }
    }

    public abstract static class Fn5 extends PyFunction implements Body5 {
        protected Fn5(String name, String[] params, int positional, boolean varArgs, int kwOnly,
                boolean varKw, Object[] defaults, Object[] kwDefaults) {
            this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults);
        }

        protected Fn5(Sig sig, Object[] defaults, Object[] kwDefaults) {
            super(sig, defaults, kwDefaults, (Body) null);
            arity = 5;
            entry = this;
        }
    }

    public abstract static class Fn6 extends PyFunction implements Body6 {
        protected Fn6(String name, String[] params, int positional, boolean varArgs, int kwOnly,
                boolean varKw, Object[] defaults, Object[] kwDefaults) {
            this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults);
        }

        protected Fn6(Sig sig, Object[] defaults, Object[] kwDefaults) {
            super(sig, defaults, kwDefaults, (Body) null);
            arity = 6;
            entry = this;
        }
    }

    public abstract static class Fn7 extends PyFunction implements Body7 {
        protected Fn7(String name, String[] params, int positional, boolean varArgs, int kwOnly,
                boolean varKw, Object[] defaults, Object[] kwDefaults) {
            this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults);
        }

        protected Fn7(Sig sig, Object[] defaults, Object[] kwDefaults) {
            super(sig, defaults, kwDefaults, (Body) null);
            arity = 7;
            entry = this;
        }
    }

    public abstract static class Fn8 extends PyFunction implements Body8 {
        protected Fn8(String name, String[] params, int positional, boolean varArgs, int kwOnly,
                boolean varKw, Object[] defaults, Object[] kwDefaults) {
            this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults);
        }

        protected Fn8(Sig sig, Object[] defaults, Object[] kwDefaults) {
            super(sig, defaults, kwDefaults, (Body) null);
            arity = 8;
            entry = this;
        }
    }

    public abstract static class Fn9 extends PyFunction implements Body9 {
        protected Fn9(String name, String[] params, int positional, boolean varArgs, int kwOnly,
                boolean varKw, Object[] defaults, Object[] kwDefaults) {
            this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults);
        }

        protected Fn9(Sig sig, Object[] defaults, Object[] kwDefaults) {
            super(sig, defaults, kwDefaults, (Body) null);
            arity = 9;
            entry = this;
        }
    }

    public abstract static class Fn10 extends PyFunction implements Body10 {
        protected Fn10(String name, String[] params, int positional, boolean varArgs, int kwOnly,
                boolean varKw, Object[] defaults, Object[] kwDefaults) {
            this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults);
        }

        protected Fn10(Sig sig, Object[] defaults, Object[] kwDefaults) {
            super(sig, defaults, kwDefaults, (Body) null);
            arity = 10;
            entry = this;
        }
    }

    public abstract static class Fn11 extends PyFunction implements Body11 {
        protected Fn11(String name, String[] params, int positional, boolean varArgs, int kwOnly,
                boolean varKw, Object[] defaults, Object[] kwDefaults) {
            this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults);
        }

        protected Fn11(Sig sig, Object[] defaults, Object[] kwDefaults) {
            super(sig, defaults, kwDefaults, (Body) null);
            arity = 11;
            entry = this;
        }
    }

    public abstract static class Fn12 extends PyFunction implements Body12 {
        protected Fn12(String name, String[] params, int positional, boolean varArgs, int kwOnly,
                boolean varKw, Object[] defaults, Object[] kwDefaults) {
            this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults);
        }

        protected Fn12(Sig sig, Object[] defaults, Object[] kwDefaults) {
            super(sig, defaults, kwDefaults, (Body) null);
            arity = 12;
            entry = this;
        }
    }

    public abstract static class Fn13 extends PyFunction implements Body13 {
        protected Fn13(String name, String[] params, int positional, boolean varArgs, int kwOnly,
                boolean varKw, Object[] defaults, Object[] kwDefaults) {
            this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults);
        }

        protected Fn13(Sig sig, Object[] defaults, Object[] kwDefaults) {
            super(sig, defaults, kwDefaults, (Body) null);
            arity = 13;
            entry = this;
        }
    }

    public abstract static class Fn14 extends PyFunction implements Body14 {
        protected Fn14(String name, String[] params, int positional, boolean varArgs, int kwOnly,
                boolean varKw, Object[] defaults, Object[] kwDefaults) {
            this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults);
        }

        protected Fn14(Sig sig, Object[] defaults, Object[] kwDefaults) {
            super(sig, defaults, kwDefaults, (Body) null);
            arity = 14;
            entry = this;
        }
    }

    /// [#body], adapting the typed entry the first time it is asked for.
    private Body body() {
        Body x = body;
        if (x == null) {
            x = adapt();
            body = x;
        }
        return x;
    }

    private Body adapt() {
        final Object e = entry;
        switch (arity) {
            case 0:
                return (Object[] a) -> ((Body0) e).run();
            case 1:
                return (Object[] a) -> ((Body1) e).run(a[0]);
            case 2:
                return (Object[] a) -> ((Body2) e).run(a[0], a[1]);
            case 3:
                return (Object[] a) -> ((Body3) e).run(a[0], a[1], a[2]);
            case 4:
                return (Object[] a) -> ((Body4) e).run(a[0], a[1], a[2], a[3]);
            case 5:
                return (Object[] a) -> ((Body5) e).run(a[0], a[1], a[2], a[3], a[4]);
            case 6:
                return (Object[] a) -> ((Body6) e).run(a[0], a[1], a[2], a[3], a[4], a[5]);
            case 7:
                return (Object[] a) -> ((Body7) e).run(a[0], a[1], a[2], a[3], a[4], a[5], a[6]);
            case 8:
                return (Object[] a) -> ((Body8) e).run(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7]);
            case 9:
                return (Object[] a) -> ((Body9) e).run(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8]);
            case 10:
                return (Object[] a) -> ((Body10) e).run(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8], a[9]);
            case 11:
                return (Object[] a) -> ((Body11) e).run(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8], a[9], a[10]);
            case 12:
                return (Object[] a) -> ((Body12) e).run(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8], a[9], a[10], a[11]);
            case 13:
                return (Object[] a) -> ((Body13) e).run(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8], a[9], a[10], a[11], a[12]);
            case 14:
                return (Object[] a) -> ((Body14) e).run(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8], a[9], a[10], a[11], a[12], a[13]);
            default:
                throw new IllegalStateException("no body: " + sig.name);
        }
    }
    /// The fixed-arity body, read by generated code that enters a typed
    /// version of it directly: a body made for that implements the
    /// interface the call site tests for. Never changed after construction.
    public Object entry;
    /// The `__dict__` of the function object, created on first write.
    PyDict attrs;

    /// @param params every parameter name in binding order
    /// @param positional how many leading names are positional (or positional-or-keyword)
    /// @param varArgs whether `*args` follows the positional names
    /// @param kwOnly how many keyword-only names follow
    /// @param varKw whether `**kwargs` is last
    /// @param defaults defaults for the LAST `defaults.length` positional parameters
    /// @param kwDefaults defaults for keyword-only parameters, `null` entries where required
    public PyFunction(String name, String[] params, int positional, boolean varArgs, int kwOnly,
            boolean varKw, Object[] defaults, Object[] kwDefaults, Body body) {
        this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults, body);
    }

    public PyFunction(Sig sig, Object[] defaults, Object[] kwDefaults, Body body) {
        this.sig = sig;
        this.defaults = defaults;
        this.kwDefaults = kwDefaults;
        this.body = body;
    }

    public PyFunction(String name, String[] params, int positional, boolean varArgs, int kwOnly,
            boolean varKw, Object[] defaults, Object[] kwDefaults, Body0 b) {
        this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults, b);
    }

    public PyFunction(Sig sig, Object[] defaults, Object[] kwDefaults, Body0 b) {
        this(sig, defaults, kwDefaults,
                sig.kwOnly == 0 ? null : (Body) (Object[] a) -> b.run());
        if (sig.kwOnly == 0) {
            // A fixed-arity body is taken as N positional parameters by
            // every fast path; with keyword-only ones it is reached
            // through the bound array, or a call site bound at build time.
            arity = 0;
            entry = b;
        }
    }

    public PyFunction(String name, String[] params, int positional, boolean varArgs, int kwOnly,
            boolean varKw, Object[] defaults, Object[] kwDefaults, Body1 b) {
        this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults, b);
    }

    public PyFunction(Sig sig, Object[] defaults, Object[] kwDefaults, Body1 b) {
        this(sig, defaults, kwDefaults,
                sig.kwOnly == 0 ? null : (Body) (Object[] a) -> b.run(a[0]));
        if (sig.kwOnly == 0) {
            arity = 1;
            entry = b;
        }
    }

    public PyFunction(String name, String[] params, int positional, boolean varArgs, int kwOnly,
            boolean varKw, Object[] defaults, Object[] kwDefaults, Body2 b) {
        this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults, b);
    }

    public PyFunction(Sig sig, Object[] defaults, Object[] kwDefaults, Body2 b) {
        this(sig, defaults, kwDefaults,
                sig.kwOnly == 0 ? null : (Body) (Object[] a) -> b.run(a[0], a[1]));
        if (sig.kwOnly == 0) {
            arity = 2;
            entry = b;
        }
    }

    public PyFunction(String name, String[] params, int positional, boolean varArgs, int kwOnly,
            boolean varKw, Object[] defaults, Object[] kwDefaults, Body3 b) {
        this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults, b);
    }

    public PyFunction(Sig sig, Object[] defaults, Object[] kwDefaults, Body3 b) {
        this(sig, defaults, kwDefaults,
                sig.kwOnly == 0 ? null : (Body) (Object[] a) -> b.run(a[0], a[1], a[2]));
        if (sig.kwOnly == 0) {
            arity = 3;
            entry = b;
        }
    }

    public PyFunction(String name, String[] params, int positional, boolean varArgs, int kwOnly,
            boolean varKw, Object[] defaults, Object[] kwDefaults, Body4 b) {
        this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults, b);
    }

    public PyFunction(Sig sig, Object[] defaults, Object[] kwDefaults, Body4 b) {
        this(sig, defaults, kwDefaults,
                sig.kwOnly == 0 ? null : (Body) (Object[] a) -> b.run(a[0], a[1], a[2], a[3]));
        if (sig.kwOnly == 0) {
            arity = 4;
            entry = b;
        }
    }

    public PyFunction(String name, String[] params, int positional, boolean varArgs, int kwOnly,
            boolean varKw, Object[] defaults, Object[] kwDefaults, Body5 b) {
        this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults, b);
    }

    public PyFunction(Sig sig, Object[] defaults, Object[] kwDefaults, Body5 b) {
        this(sig, defaults, kwDefaults,
                sig.kwOnly == 0 ? null : (Body) (Object[] a) -> b.run(a[0], a[1], a[2], a[3], a[4]));
        if (sig.kwOnly == 0) {
            arity = 5;
            entry = b;
        }
    }

    public PyFunction(String name, String[] params, int positional, boolean varArgs, int kwOnly,
            boolean varKw, Object[] defaults, Object[] kwDefaults, Body6 b) {
        this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults, b);
    }

    public PyFunction(Sig sig, Object[] defaults, Object[] kwDefaults, Body6 b) {
        this(sig, defaults, kwDefaults,
                sig.kwOnly == 0 ? null : (Body) (Object[] a) -> b.run(a[0], a[1], a[2], a[3], a[4], a[5]));
        if (sig.kwOnly == 0) {
            arity = 6;
            entry = b;
        }
    }

    public PyFunction(String name, String[] params, int positional, boolean varArgs, int kwOnly,
            boolean varKw, Object[] defaults, Object[] kwDefaults, Body7 b) {
        this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults, b);
    }

    public PyFunction(Sig sig, Object[] defaults, Object[] kwDefaults, Body7 b) {
        this(sig, defaults, kwDefaults,
                sig.kwOnly == 0 ? null : (Body) (Object[] a) -> b.run(a[0], a[1], a[2], a[3], a[4], a[5], a[6]));
        if (sig.kwOnly == 0) {
            arity = 7;
            entry = b;
        }
    }

    public PyFunction(String name, String[] params, int positional, boolean varArgs, int kwOnly,
            boolean varKw, Object[] defaults, Object[] kwDefaults, Body8 b) {
        this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults, b);
    }

    public PyFunction(Sig sig, Object[] defaults, Object[] kwDefaults, Body8 b) {
        this(sig, defaults, kwDefaults,
                sig.kwOnly == 0 ? null : (Body) (Object[] a) -> b.run(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7]));
        if (sig.kwOnly == 0) {
            arity = 8;
            entry = b;
        }
    }

    public PyFunction(String name, String[] params, int positional, boolean varArgs, int kwOnly,
            boolean varKw, Object[] defaults, Object[] kwDefaults, Body9 b) {
        this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults, b);
    }

    public PyFunction(Sig sig, Object[] defaults, Object[] kwDefaults, Body9 b) {
        this(sig, defaults, kwDefaults,
                sig.kwOnly == 0 ? null : (Body) (Object[] a) -> b.run(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8]));
        if (sig.kwOnly == 0) {
            arity = 9;
            entry = b;
        }
    }

    public PyFunction(String name, String[] params, int positional, boolean varArgs, int kwOnly,
            boolean varKw, Object[] defaults, Object[] kwDefaults, Body10 b) {
        this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults, b);
    }

    public PyFunction(Sig sig, Object[] defaults, Object[] kwDefaults, Body10 b) {
        this(sig, defaults, kwDefaults,
                sig.kwOnly == 0 ? null : (Body) (Object[] a) -> b.run(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8], a[9]));
        if (sig.kwOnly == 0) {
            arity = 10;
            entry = b;
        }
    }

    public PyFunction(String name, String[] params, int positional, boolean varArgs, int kwOnly,
            boolean varKw, Object[] defaults, Object[] kwDefaults, Body11 b) {
        this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults, b);
    }

    public PyFunction(Sig sig, Object[] defaults, Object[] kwDefaults, Body11 b) {
        this(sig, defaults, kwDefaults,
                sig.kwOnly == 0 ? null : (Body) (Object[] a) -> b.run(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8], a[9], a[10]));
        if (sig.kwOnly == 0) {
            arity = 11;
            entry = b;
        }
    }

    public PyFunction(String name, String[] params, int positional, boolean varArgs, int kwOnly,
            boolean varKw, Object[] defaults, Object[] kwDefaults, Body12 b) {
        this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults, b);
    }

    public PyFunction(Sig sig, Object[] defaults, Object[] kwDefaults, Body12 b) {
        this(sig, defaults, kwDefaults,
                sig.kwOnly == 0 ? null : (Body) (Object[] a) -> b.run(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8], a[9], a[10], a[11]));
        if (sig.kwOnly == 0) {
            arity = 12;
            entry = b;
        }
    }

    public PyFunction(String name, String[] params, int positional, boolean varArgs, int kwOnly,
            boolean varKw, Object[] defaults, Object[] kwDefaults, Body13 b) {
        this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults, b);
    }

    public PyFunction(Sig sig, Object[] defaults, Object[] kwDefaults, Body13 b) {
        this(sig, defaults, kwDefaults,
                sig.kwOnly == 0 ? null : (Body) (Object[] a) -> b.run(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8], a[9], a[10], a[11], a[12]));
        if (sig.kwOnly == 0) {
            arity = 13;
            entry = b;
        }
    }

    public PyFunction(String name, String[] params, int positional, boolean varArgs, int kwOnly,
            boolean varKw, Object[] defaults, Object[] kwDefaults, Body14 b) {
        this(new Sig(name, params, positional, varArgs, kwOnly, varKw), defaults, kwDefaults, b);
    }

    public PyFunction(Sig sig, Object[] defaults, Object[] kwDefaults, Body14 b) {
        this(sig, defaults, kwDefaults,
                sig.kwOnly == 0 ? null : (Body) (Object[] a) -> b.run(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8], a[9], a[10], a[11], a[12], a[13]));
        if (sig.kwOnly == 0) {
            arity = 14;
            entry = b;
        }
    }

    @Override
    public Object call0() {
        if (arity == 0) {
            return ((Body0) entry).run();
        }
        return widen(0) ? fill(0, null, null, null, null, null) : call(Py.NO_ARGS, Py.NO_KW);
    }

    @Override
    public Object call1(Object a) {
        if (arity == 1) {
            return ((Body1) entry).run(a);
        }
        return widen(1) ? fill(1, a, null, null, null, null)
                : starOnly(1) ? star(1, a, null, null, null, null)
                : slotsFit(1) ? slotsCall(1, a, null, null, null, null) : call(ArgArrays.fallback(new Object[] {a}), Py.NO_KW);
    }

    @Override
    public Object call2(Object a, Object b) {
        if (arity == 2) {
            return ((Body2) entry).run(a, b);
        }
        return widen(2) ? fill(2, a, b, null, null, null)
                : starOnly(2) ? star(2, a, b, null, null, null)
                : slotsFit(2) ? slotsCall(2, a, b, null, null, null) : call(ArgArrays.fallback(new Object[] {a, b}), Py.NO_KW);
    }

    @Override
    public Object call3(Object a, Object b, Object c) {
        if (arity == 3) {
            return ((Body3) entry).run(a, b, c);
        }
        return widen(3) ? fill(3, a, b, c, null, null)
                : starOnly(3) ? star(3, a, b, c, null, null)
                : slotsFit(3) ? slotsCall(3, a, b, c, null, null) : call(ArgArrays.fallback(new Object[] {a, b, c}), Py.NO_KW);
    }

    @Override
    public Object call4(Object a, Object b, Object c, Object d) {
        if (arity == 4) {
            return ((Body4) entry).run(a, b, c, d);
        }
        return widen(4) ? fill(4, a, b, c, d, null)
                : starOnly(4) ? star(4, a, b, c, d, null)
                : slotsFit(4) ? slotsCall(4, a, b, c, d, null) : call(ArgArrays.fallback(new Object[] {a, b, c, d}), Py.NO_KW);
    }

    @Override
    public Object call5(Object a, Object b, Object c, Object d, Object e) {
        if (arity == 5) {
            return ((Body5) entry).run(a, b, c, d, e);
        }
        return widen(5) ? fill(5, a, b, c, d, e)
                : starOnly(5) ? star(5, a, b, c, d, e)
                : slotsFit(5) ? slotsCall(5, a, b, c, d, e) : call(ArgArrays.fallback(new Object[] {a, b, c, d, e}), Py.NO_KW);
    }

    @Override
    public Object call6(Object a, Object b, Object c, Object d, Object e, Object f) {
        return arity == 6 ? ((Body6) entry).run(a, b, c, d, e, f) : call(ArgArrays.fallback(new Object[] {a, b, c, d, e, f}), Py.NO_KW);
    }

    @Override
    public Object call7(Object a, Object b, Object c, Object d, Object e, Object f, Object g) {
        return arity == 7 ? ((Body7) entry).run(a, b, c, d, e, f, g) : call(ArgArrays.fallback(new Object[] {a, b, c, d, e, f, g}), Py.NO_KW);
    }

    @Override
    public Object call8(Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h) {
        return arity == 8 ? ((Body8) entry).run(a, b, c, d, e, f, g, h) : call(ArgArrays.fallback(new Object[] {a, b, c, d, e, f, g, h}), Py.NO_KW);
    }

    @Override
    public Object call9(Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i) {
        return arity == 9 ? ((Body9) entry).run(a, b, c, d, e, f, g, h, i) : call(ArgArrays.fallback(new Object[] {a, b, c, d, e, f, g, h, i}), Py.NO_KW);
    }

    @Override
    public Object call10(Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j) {
        return arity == 10 ? ((Body10) entry).run(a, b, c, d, e, f, g, h, i, j) : call(ArgArrays.fallback(new Object[] {a, b, c, d, e, f, g, h, i, j}), Py.NO_KW);
    }

    @Override
    public Object call11(Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j, Object k) {
        return arity == 11 ? ((Body11) entry).run(a, b, c, d, e, f, g, h, i, j, k) : call(ArgArrays.fallback(new Object[] {a, b, c, d, e, f, g, h, i, j, k}), Py.NO_KW);
    }

    @Override
    public Object call12(Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j, Object k, Object l) {
        return arity == 12 ? ((Body12) entry).run(a, b, c, d, e, f, g, h, i, j, k, l) : call(ArgArrays.fallback(new Object[] {a, b, c, d, e, f, g, h, i, j, k, l}), Py.NO_KW);
    }

    @Override
    public Object call13(Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j, Object k, Object l, Object m) {
        return arity == 13 ? ((Body13) entry).run(a, b, c, d, e, f, g, h, i, j, k, l, m) : call(ArgArrays.fallback(new Object[] {a, b, c, d, e, f, g, h, i, j, k, l, m}), Py.NO_KW);
    }

    @Override
    public Object call14(Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j, Object k, Object l, Object m, Object n) {
        return arity == 14 ? ((Body14) entry).run(a, b, c, d, e, f, g, h, i, j, k, l, m, n) : call(ArgArrays.fallback(new Object[] {a, b, c, d, e, f, g, h, i, j, k, l, m, n}), Py.NO_KW);
    }

    /// Whether a positional call with `n` arguments binds as `f(*args)` does:
    /// plain leading parameters and one `*args`, nothing keyword-only.
    private boolean starOnly(int n) {
        return sig.varArgs && sig.kwOnly == 0 && n >= sig.positional;
    }

    /// [#call] of `f(*args)` or `f(*args, **kwargs)` from a fixed-arity call
    /// with no keywords: the leading arguments go to their slots and the rest
    /// straight into the tuple, with no argument array built first and copied
    /// out of. `**kwargs` gets an empty dict, the shared one when the function
    /// never keeps it ([#kwShared]) -- a logger's `debug(msg, *args, **kwargs)`
    /// is this shape and is called once per token by a parser that logs.
    private Object star(int n, Object a, Object b, Object c, Object d, Object e) {
        Object[] slots = spareSlots;
        spareSlots = null;
        if (slots == null) {
            slots = new Object[sig.positional + (sig.varKw ? 2 : 1)];
        }
        if (sig.varKw) {
            slots[sig.positional + 1] = kwShared ? NO_KWARGS : new PyDict();
        }
        int rest = n - sig.positional;
        Object[] items = rest == 0 ? null : new Object[rest];
        for (int i = 0; i < n; i++) {
            Object v = i == 0 ? a : i == 1 ? b : i == 2 ? c : i == 3 ? d : e;
            if (i < sig.positional) {
                slots[i] = v;
            } else {
                items[i - sig.positional] = v;
            }
        }
        slots[sig.positional] = items == null ? PyTuple.EMPTY : new PyTuple(items);
        Object r = body().run(slots);
        spareSlots = clear(slots);
        return r;
    }

    /// Whether a positional call with `n` arguments binds as
    /// `f(a, b=1, **kwargs)` does when no keyword is passed: plain parameters,
    /// each one not given defaulted, and an empty `**kwargs`.
    /// Whether a positional call of `n` arguments binds with no keyword
    /// matching at all: the missing parameters all have defaults, a `*args`
    /// gets nothing, and every keyword-only parameter has a default. That is
    /// most of what reaches here -- `__init__(self, x, *, strict=False)`,
    /// sqlite-utils' `insert(self, record, pk=DEFAULT, ... )` with a dozen
    /// defaulted parameters, `table(self, name, **kwargs)` -- and building an
    /// argument array to hand [#call] was a new array per call for each.
    private boolean slotsFit(int n) {
        if (n > sig.positional || sig.positional - defaults.length > n) {
            return false;
        }
        for (int i = 0; i < sig.kwOnly; i++) {
            if (kwDefaults == null || kwDefaults[i] == null) {
                return false;
            }
        }
        return true;
    }

    /// [#call] of a [#slotsFit] call: the slots are this function's spare
    /// ones, laid out as [#bindArgs] lays them out and filled straight from
    /// the arguments and the defaults. `**kwargs` is an empty dict -- the
    /// shared one when the function never keeps it.
    private Object slotsCall(int n, Object a, Object b, Object c, Object d, Object e) {
        Object[] slots = spareSlots;
        spareSlots = null;
        if (slots == null) {
            slots = new Object[sig.positional + (sig.varArgs ? 1 : 0) + sig.kwOnly + (sig.varKw ? 1 : 0)];
        }
        for (int i = 0; i < sig.positional; i++) {
            slots[i] = pick(i, n, i == 0 ? a : i == 1 ? b : i == 2 ? c : i == 3 ? d : e);
        }
        int k = sig.positional;
        if (sig.varArgs) {
            slots[k++] = PyTuple.EMPTY;
        }
        for (int i = 0; i < sig.kwOnly; i++) {
            slots[k++] = kwDefaults[i];
        }
        if (sig.varKw) {
            slots[k] = kwShared ? NO_KWARGS : new PyDict();
        }
        Object r = body().run(slots);
        spareSlots = clear(slots);
        return r;
    }

    /// Whether a positional call with `n` arguments can go straight to the
    /// fixed-arity body by filling the rest from the defaults: a function of
    /// at most six plain parameters, every one past `n` defaulted. Most
    /// library functions are that shape (`match(self, string, pos=0)`), and
    /// binding them through `call` built a second argument array per call.
    private boolean widen(int n) {
        return n < sig.positional && sig.positional <= 6 && !sig.varArgs && sig.kwOnly == 0 && !sig.varKw
                && sig.positional - defaults.length <= n;
    }

    /// Parameter `i` of a call that passed `n` arguments: `v` when it was
    /// passed, its default otherwise.
    private Object pick(int i, int n, Object v) {
        return i < n ? v : defaults[i - (sig.positional - defaults.length)];
    }

    /// Runs the fixed-arity body with the first `n` of `a`..`e` and the
    /// defaults after them; `n` was checked by `widen`. A function built
    /// without a body of its own arity binds them through `call` as before.
    private Object fill(int n, Object a, Object b, Object c, Object d, Object e) {
        switch (sig.positional) {
            case 1:
                if (arity == 1) {
                    return ((Body1) entry).run(pick(0, n, a));
                }
                break;
            case 2:
                if (arity == 2) {
                    return ((Body2) entry).run(pick(0, n, a), pick(1, n, b));
                }
                break;
            case 3:
                if (arity == 3) {
                    return ((Body3) entry).run(pick(0, n, a), pick(1, n, b), pick(2, n, c));
                }
                break;
            case 4:
                if (arity == 4) {
                    return ((Body4) entry).run(pick(0, n, a), pick(1, n, b), pick(2, n, c), pick(3, n, d));
                }
                break;
            case 5:
                if (arity == 5) {
                    return ((Body5) entry).run(pick(0, n, a), pick(1, n, b), pick(2, n, c), pick(3, n, d), pick(4, n, e));
                }
                break;
            default:
                if (arity == 6) {
                    return ((Body6) entry).run(pick(0, n, a), pick(1, n, b), pick(2, n, c), pick(3, n, d), pick(4, n, e),
                            pick(5, n, null));
                }
                break;
        }
        Object[] args = new Object[n];
        Object[] given = {a, b, c, d, e};
        System.arraycopy(given, 0, args, 0, n);
        return call(args, Py.NO_KW);
    }

    public PyFunction pure(PureD1 p) {
        metaW().pureD = p;
        return this;
    }

    public PyFunction pure(PureD2 p) {
        metaW().pureD = p;
        return this;
    }

    public PyFunction pure(PureD3 p) {
        metaW().pureD = p;
        return this;
    }

    public PyFunction pure(PureD4 p) {
        metaW().pureD = p;
        return this;
    }

    public PyFunction pure(PureL1 p) {
        metaW().pureL = p;
        return this;
    }

    public PyFunction pure(PureL2 p) {
        metaW().pureL = p;
        return this;
    }

    double callL1(long a) {
        if (metaR().pureL instanceof PureL1) {
            return ((PureL1) metaR().pureL).run(a);
        }
        return metaR().pureD instanceof PureD1 ? ((PureD1) metaR().pureD).run(Long.valueOf(a)) : Double.NaN;
    }

    double callL2(long a, long b) {
        if (metaR().pureL instanceof PureL2) {
            return ((PureL2) metaR().pureL).run(a, b);
        }
        return metaR().pureD instanceof PureD2 ? ((PureD2) metaR().pureD).run(Long.valueOf(a), Long.valueOf(b)) : Double.NaN;
    }

    double callD1(Object a) {
        return metaR().pureD instanceof PureD1 ? ((PureD1) metaR().pureD).run(a) : Double.NaN;
    }

    double callD2(Object a, Object b) {
        return metaR().pureD instanceof PureD2 ? ((PureD2) metaR().pureD).run(a, b) : Double.NaN;
    }

    double callD3(Object a, Object b, Object c) {
        return metaR().pureD instanceof PureD3 ? ((PureD3) metaR().pureD).run(a, b, c) : Double.NaN;
    }

    double callD4(Object a, Object b, Object c, Object d) {
        return metaR().pureD instanceof PureD4 ? ((PureD4) metaR().pureD).run(a, b, c, d) : Double.NaN;
    }

    /// The common shape: positional parameters only, no defaults.
    public PyFunction(String name, String[] params, Body body) {
        this(name, params, params.length, false, 0, false, Py.NO_ARGS, null, body);
    }

    @Override
    public PyType type() {
        return Py.FUNCTION_TYPE;
    }

    @Override
    public Object bind(Object self) {
        return new PyMethod(self, this);
    }

    @Override
    public String repr() {
        return "<function " + sig.name + ">";
    }


    /// Attaches what `def` knows besides the code: the docstring and the
    /// annotations, which are built on first read of `__annotations__`.
    public static Object meta(Object fn, Object doc, Body0 annotations) {
        if (fn instanceof PyFunction) {
            PyFunction f = (PyFunction) fn;
            Meta m = f.metaW();
            m.doc = doc;
            m.annotationThunk = annotations;
        }
        return fn;
    }


    /// As [#meta(Object, Object, Body0)], the annotations a table.
    public static Object meta(Object fn, Object doc, PyModule module, String annotations) {
        if (fn instanceof PyFunction) {
            PyFunction f = (PyFunction) fn;
            Meta m = f.metaW();
            m.doc = doc;
            m.annotationTable = annotations;
            m.annotationModule = module;
        }
        return fn;
    }

    /// One annotation's value: `value`'s result, or `fallback` when
    /// evaluating it raises (an annotation the runtime cannot express, such
    /// as a generic alias it does not model, never fails the definition).
    public static Object annotation(Body0 value, Object fallback) {
        try {
            return value.run();
        } catch (PyException e) {
            return fallback;
        }
    }

    int kindFlags;


    /// Sets `__module__`, which pickle-free code still reads: `repr` of a
    /// class built by a decorator, `functools.wraps`, registries keyed by
    /// `f"{f.__module__}.{f.__qualname__}"`. Not `mod`: that is `%`.
    public PyFunction inModule(Object m) {
        metaW().module = m;
        return this;
    }

    /// Sets `__qualname__` where it is not just the name.
    public PyFunction qual(String q) {
        metaW().qualname = q;
        return this;
    }

    /// The bool this function answers whatever its one argument is, its
    /// body being nothing but `return True` or `return False`; null for
    /// any other. bs4's `Tag.__bool__`: a truth test of an instance reads
    /// it (PyType#truthConst) rather than calling the function.
    Object constant() {
        return metaR().constant;
    }

    /// Marks this function as one that only returns `value` (see
    /// [#constant]).
    public PyFunction constant(Object value) {
        metaW().constant = value;
        return this;
    }

    /// Marks a generator, coroutine or async generator function with the
    /// `co_flags` bit CPython gives it (0x20, 0x80, 0x200).
    public PyFunction kind(int flags) {
        kindFlags = flags;
        return this;
    }

    /// How many leading parameters are positional-only (before a `/`).
    int positionalOnly;

    /// Marks the first `n` parameters positional-only: a keyword argument
    /// with one of their names is refused, or goes to `**kwargs`.
    public PyFunction positionalOnly(int n) {
        positionalOnly = n;
        return this;
    }

    private String qn() {
        String q = metaR().qualname;
        return q != null ? q : sig.name;
    }

    @Override
    public Object getAttrOrNull(String attr) {
        if (attrs != null) {
            Object v = attrs.getOrNull(attr);
            if (v != null) {
                return v;
            }
        }
        switch (attr) {
            case "__name__":
                return sig.name;
            case "__qualname__":
                return qn();
            case "__doc__":
                return metaR().doc != null ? metaR().doc : Py.NONE;
            case "__module__":
                return metaR().module != null ? metaR().module : Py.NONE;
            case "__dict__":
                if (attrs == null) {
                    attrs = new PyDict();
                }
                return attrs;
            case "__defaults__":
                return defaults.length == 0 ? Py.NONE : PyTuple.of(defaults);
            case "__code__":
                return new PyCode(this);
            case "__kwdefaults__": {
                PyDict kd = new PyDict();
                int kwBase = sig.positional + (sig.varArgs ? 1 : 0);
                for (int p = 0; p < sig.kwOnly; p++) {
                    if (kwDefaults != null && kwDefaults[p] != null) {
                        kd.setItem(Py.str(sig.params[kwBase + p]), kwDefaults[p]);
                    }
                }
                return kd.len() == 0 ? Py.NONE : kd;
            }
            case "__annotations__":
                PyDict d = new PyDict();
                Meta am = metaR();
                if (am.annotationThunk != null || am.annotationTable != null) {
                    Object made = am.annotationTable != null
                            ? Annotations.build(am.annotationModule, am.annotationTable) : am.annotationThunk.run();
                    Object[] kv = made instanceof Object[] ? (Object[]) made : Py.NO_ARGS;
                    for (int i = 0; i < kv.length; i += 2) {
                        d.setItem(kv[i], kv[i + 1]);
                    }
                }
                setAttr("__annotations__", d);
                return d;
            default:
                return super.getAttrOrNull(attr);
        }
    }

    @Override
    public void setAttr(String attr, Object value) {
        if (attrs == null) {
            attrs = new PyDict();
        }
        attrs.setItem(attr, value);
    }

    /// `del f.name` of an attribute set on the function, as click does with
    /// the `__click_params__` its decorators collect.
    @Override
    public void delAttr(String attr) {
        if (attrs == null || !attrs.contains(attr)) {
            throw Py.attributeError("'function' object has no attribute '" + attr + "'");
        }
        attrs.delItem(attr);
    }

    @Override
    public Object call(Object[] args, String[] kwNames) {
        if (kwNames.length == 0 && !sig.varArgs && sig.kwOnly == 0 && !sig.varKw && args.length == sig.positional) {
            return body().run(args);
        }
        if (sig.varArgs && kwNames.length == 0 && sig.kwOnly == 0 && args.length >= sig.positional) {
            // f(*args) (or f(*args, **kwargs)) called positionally: the slots
            // are the leading arguments, one tuple of the rest and an empty
            // dict, with none of bindArgs' keyword matching.
            Object[] slots = spareSlots;
            spareSlots = null;
            if (slots == null) {
                slots = new Object[sig.positional + (sig.varKw ? 2 : 1)];
            }
            if (sig.varKw) {
                slots[sig.positional + 1] = kwShared ? NO_KWARGS : new PyDict();
            }
            System.arraycopy(args, 0, slots, 0, sig.positional);
            int rest = args.length - sig.positional;
            if (rest == 0) {
                slots[sig.positional] = PyTuple.EMPTY;
            } else {
                Object[] items = new Object[rest];
                System.arraycopy(args, sig.positional, items, 0, rest);
                slots[sig.positional] = new PyTuple(items);
            }
            Object r = body().run(slots);
            spareSlots = clear(slots);
            return r;
        }
        if (sig.positional <= 6 && !sig.varArgs && sig.kwOnly == 0 && !sig.varKw && args.length <= sig.positional) {
            Object r = bindDirect(args, kwNames);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        // One slot array per function, reused: every generated body copies
        // its slots into locals on entry (a generator into its fields when
        // it is made), so the array is free once run returns. A nested call
        // finds the spare taken and allocates its own; a throw just leaves
        // it taken. Python code here runs on one thread at a time.
        Object[] slots = spareSlots;
        spareSlots = null;
        if (slots == null) {
            slots = new Object[sig.positional + (sig.varArgs ? 1 : 0) + sig.kwOnly + (sig.varKw ? 1 : 0)];
        }
        Object r = body().run(bindArgs(slots, args, kwNames));
        spareSlots = clear(slots);
        return r;
    }

    /// True when a call of `n` arguments can bind in locals.
    private boolean direct(int n) {
        return sig.positional <= 14 && !sig.varArgs && sig.kwOnly == 0 && !sig.varKw && n <= sig.positional;
    }

    @Override
    public Object callKwF(String[] kwNames, Object a) {
        if (direct(1)) {
            Object r = bindDirect(1, kwNames, a, null, null, null, null, null, null, null, null, null, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        if (planned(1)) {
            Object r = bindPlanned(1, kwNames, a, null, null, null, null, null, null, null, null, null, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        return call(ArgArrays.fallback(new Object[] {a}), kwNames);
    }

    @Override
    public Object callKwF(String[] kwNames, Object a, Object b) {
        if (direct(2)) {
            Object r = bindDirect(2, kwNames, a, b, null, null, null, null, null, null, null, null, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        if (planned(2)) {
            Object r = bindPlanned(2, kwNames, a, b, null, null, null, null, null, null, null, null, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        return call(ArgArrays.fallback(new Object[] {a, b}), kwNames);
    }

    @Override
    public Object callKwF(String[] kwNames, Object a, Object b, Object c) {
        if (direct(3)) {
            Object r = bindDirect(3, kwNames, a, b, c, null, null, null, null, null, null, null, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        if (planned(3)) {
            Object r = bindPlanned(3, kwNames, a, b, c, null, null, null, null, null, null, null, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        return call(ArgArrays.fallback(new Object[] {a, b, c}), kwNames);
    }

    @Override
    public Object callKwF(String[] kwNames, Object a, Object b, Object c, Object d) {
        if (direct(4)) {
            Object r = bindDirect(4, kwNames, a, b, c, d, null, null, null, null, null, null, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        if (planned(4)) {
            Object r = bindPlanned(4, kwNames, a, b, c, d, null, null, null, null, null, null, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        return call(ArgArrays.fallback(new Object[] {a, b, c, d}), kwNames);
    }

    @Override
    public Object callKwF(String[] kwNames, Object a, Object b, Object c, Object d, Object e) {
        if (direct(5)) {
            Object r = bindDirect(5, kwNames, a, b, c, d, e, null, null, null, null, null, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        if (planned(5)) {
            Object r = bindPlanned(5, kwNames, a, b, c, d, e, null, null, null, null, null, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        return call(ArgArrays.fallback(new Object[] {a, b, c, d, e}), kwNames);
    }

    @Override
    public Object callKwF(String[] kwNames, Object a, Object b, Object c, Object d, Object e, Object f) {
        if (direct(6)) {
            Object r = bindDirect(6, kwNames, a, b, c, d, e, f, null, null, null, null, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        if (planned(6)) {
            Object r = bindPlanned(6, kwNames, a, b, c, d, e, f, null, null, null, null, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        return call(ArgArrays.fallback(new Object[] {a, b, c, d, e, f}), kwNames);
    }

    @Override
    public Object callKwF(String[] kwNames, Object a, Object b, Object c, Object d, Object e, Object f, Object g) {
        if (direct(7)) {
            Object r = bindDirect(7, kwNames, a, b, c, d, e, f, g, null, null, null, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        if (planned(7)) {
            Object r = bindPlanned(7, kwNames, a, b, c, d, e, f, g, null, null, null, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        return call(ArgArrays.fallback(new Object[] {a, b, c, d, e, f, g}), kwNames);
    }

    @Override
    public Object callKwF(String[] kwNames, Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h) {
        if (direct(8)) {
            Object r = bindDirect(8, kwNames, a, b, c, d, e, f, g, h, null, null, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        if (planned(8)) {
            Object r = bindPlanned(8, kwNames, a, b, c, d, e, f, g, h, null, null, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        return call(ArgArrays.fallback(new Object[] {a, b, c, d, e, f, g, h}), kwNames);
    }

    @Override
    public Object callKwF(String[] kwNames, Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i) {
        if (direct(9)) {
            Object r = bindDirect(9, kwNames, a, b, c, d, e, f, g, h, i, null, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        if (planned(9)) {
            Object r = bindPlanned(9, kwNames, a, b, c, d, e, f, g, h, i, null, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        return call(ArgArrays.fallback(new Object[] {a, b, c, d, e, f, g, h, i}), kwNames);
    }

    @Override
    public Object callKwF(String[] kwNames, Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j) {
        if (direct(10)) {
            Object r = bindDirect(10, kwNames, a, b, c, d, e, f, g, h, i, j, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        if (planned(10)) {
            Object r = bindPlanned(10, kwNames, a, b, c, d, e, f, g, h, i, j, null, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        return call(ArgArrays.fallback(new Object[] {a, b, c, d, e, f, g, h, i, j}), kwNames);
    }

    @Override
    public Object callKwF(String[] kwNames, Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j, Object k) {
        if (direct(11)) {
            Object r = bindDirect(11, kwNames, a, b, c, d, e, f, g, h, i, j, k, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        if (planned(11)) {
            Object r = bindPlanned(11, kwNames, a, b, c, d, e, f, g, h, i, j, k, null, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        return call(ArgArrays.fallback(new Object[] {a, b, c, d, e, f, g, h, i, j, k}), kwNames);
    }

    @Override
    public Object callKwF(String[] kwNames, Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j, Object k, Object l) {
        if (direct(12)) {
            Object r = bindDirect(12, kwNames, a, b, c, d, e, f, g, h, i, j, k, l, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        if (planned(12)) {
            Object r = bindPlanned(12, kwNames, a, b, c, d, e, f, g, h, i, j, k, l, null, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        return call(ArgArrays.fallback(new Object[] {a, b, c, d, e, f, g, h, i, j, k, l}), kwNames);
    }

    @Override
    public Object callKwF(String[] kwNames, Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j, Object k, Object l, Object m) {
        if (direct(13)) {
            Object r = bindDirect(13, kwNames, a, b, c, d, e, f, g, h, i, j, k, l, m, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        if (planned(13)) {
            Object r = bindPlanned(13, kwNames, a, b, c, d, e, f, g, h, i, j, k, l, m, null);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        return call(ArgArrays.fallback(new Object[] {a, b, c, d, e, f, g, h, i, j, k, l, m}), kwNames);
    }

    @Override
    public Object callKwF(String[] kwNames, Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j, Object k, Object l, Object m, Object n) {
        if (direct(14)) {
            Object r = bindDirect(14, kwNames, a, b, c, d, e, f, g, h, i, j, k, l, m, n);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        if (planned(14)) {
            Object r = bindPlanned(14, kwNames, a, b, c, d, e, f, g, h, i, j, k, l, m, n);
            if (r != UNBOUND) { //NOPMD CompareObjectsWithEquals - identity is meant
                return r;
            }
        }
        return call(ArgArrays.fallback(new Object[] {a, b, c, d, e, f, g, h, i, j, k, l, m, n}), kwNames);
    }

    /// True when a keyword call of `n` arguments can go through
    /// [#bindPlanned]: no `*args` or `**kwargs` to collect into.
    private boolean planned(int n) {
        return !sig.varArgs && (sig.varKw || n <= sig.positional + sig.kwOnly);
    }

    /// The slot of each name of the last keyword-name array [#bindPlanned]
    /// matched, keyword-only parameters included.
    /// The positional count the plan above was made for, and whether a call
    /// of that shape binds by the template alone: every keyword names a
    /// distinct parameter past the positional arguments, and every
    /// parameter without a default is given.
    /// The parameters with their defaults in place and null where there is
    /// none: a simple planned call copies it into the slots in one step,
    /// where filling each default in turn was most of binding a call to a
    /// function of many keyword-only parameters (hashlib.blake2b's twelve).
    /// The default arrays are final and never handed out, so it never goes
    /// stale.

    /// What keyword calls learn about this function: the planned binding of
    /// the last keyword set, the slot template and the seen-name caches.
    /// Kept out of line, made by the first keyword call: a function object
    /// is made per closure, and almost none is ever called with keywords.
    static final class KwCache {
        String[] plannedKw;
        int[] plannedSlots;
        int plannedPos = -1;
        boolean plannedSimple;
        Object[] template;
        String[] directKw0;
        int[] directSlots0;
        String[] directKw1;
        int[] directSlots1;
        String[][] seenKw;
        int[][] seenSlots;
        int seenNext;
        String[] pendingKw;
    }

    private KwCache kwCache;

    private KwCache kc() {
        KwCache k = kwCache;
        if (k == null) {
            k = new KwCache();
            kwCache = k;
        }
        return k;
    }

    private Object[] templateSlots() {
        Object[] t = kc().template;
        if (t == null) {
            int total = sig.positional + sig.kwOnly;
            int first = sig.positional - defaults.length;
            t = new Object[total];
            for (int p = 0; p < total; p++) {
                t[p] = p < sig.positional ? dflt(p, first) : kwDefaults == null ? null : kwDefaults[p - sig.positional];
            }
            kc().template = t;
        }
        return t;
    }

    /// Whether a call of `nPos` positional arguments and these keyword slots
    /// binds by the template ([KwCache#template]) alone (see [KwCache#plannedSimple]).
    private boolean simplePlan(int nPos, int[] kwSlots) {
        int total = sig.positional + sig.kwOnly;
        boolean[] given = new boolean[total];
        for (int i = 0; i < nPos; i++) {
            given[i] = true;
        }
        for (int slot : kwSlots) {
            if (slot < nPos || slot >= total || given[slot]) {
                return false;
            }
            given[slot] = true;
        }
        Object[] t = templateSlots();
        for (int p = 0; p < total; p++) {
            if (!given[p] && t[p] == null) {
                return false;
            }
        }
        return true;
    }

    /// A keyword call of a function [#direct] cannot take -- more than six
    /// parameters, or keyword-only ones: the `n` arguments go straight into
    /// the reused slot array, defaults fill the rest, and the array body
    /// runs. [#UNBOUND] before running anything when the call is not that
    /// simple (an unknown, repeated or positional-only keyword, a missing
    /// argument, a positional-only parameter named), and [#call] then binds
    /// and reports it exactly as before.
    private Object bindPlanned(int n, String[] kwNames, Object p0, Object p1, Object p2, Object p3, Object p4, Object p5, Object p6, Object p7, Object p8, Object p9, Object p10, Object p11, Object p12, Object p13) {
        int nPos = n - kwNames.length;
        if (nPos > sig.positional) {
            return UNBOUND;
        }
        int[] kwSlots;
        if (kwNames == kc().plannedKw) { //NOPMD CompareObjectsWithEquals - identity is meant
            kwSlots = kc().plannedSlots;
        } else {
            kwSlots = new int[kwNames.length];
            for (int i = 0; i < kwSlots.length; i++) {
                int slot = slotOf(kwNames[i]);
                if (slot < 0) {
                    for (int p = 0; p < sig.kwOnly; p++) {
                        if (sig.params[sig.positional + p].equals(kwNames[i])) {
                            slot = sig.positional + p;
                            break;
                        }
                    }
                }
                kwSlots[i] = slot;
            }
            kc().plannedKw = kwNames;
            kc().plannedSlots = kwSlots;
            kc().plannedPos = -1;
        }
        if (kc().plannedPos != nPos) {
            kc().plannedSimple = simplePlan(nPos, kwSlots);
            kc().plannedPos = nPos;
        }
        int total = sig.positional + sig.kwOnly;
        Object[] slots = spareSlots;
        spareSlots = null;
        if (slots == null) {
            slots = new Object[sig.varKw ? total + 1 : total];
        }
        if (kc().plannedSimple) {
            // Defaults in one copy, then the arguments over them; nothing left
            // to check, the plan having proved every slot given or defaulted.
            System.arraycopy(kc().template, 0, slots, 0, total);
            for (int i = 0; i < n; i++) {
                slots[i < nPos ? i : kwSlots[i - nPos]] = arg(i, p0, p1, p2, p3, p4, p5, p6, p7, p8, p9, p10, p11, p12, p13);
            }
            if (sig.varKw) {
                slots[total] = kwShared ? NO_KWARGS : new PyDict();
            }
            Object r = body().run(slots);
            spareSlots = clear(slots);
            return r;
        }
        // `**kwargs` (markdownify's `convert_a(self, el, text, **kwargs)`,
        // called per link): a keyword no parameter takes goes into the dict
        // in the slot after the keyword-only ones, where bindArgs puts it.
        PyDict extra = null;
        for (int i = 0; i < n; i++) {
            int slot = i < nPos ? i : kwSlots[i - nPos];
            if (slot < 0 && sig.varKw && i >= nPos) {
                if (extra == null) {
                    extra = new PyDict();
                }
                String k = kwNames[i - nPos];
                if (extra.getOrNull(k) != null) {
                    spareSlots = clear(slots);
                    return UNBOUND;
                }
                extra.setItem(k, arg(i, p0, p1, p2, p3, p4, p5, p6, p7, p8, p9, p10, p11, p12, p13));
                continue;
            }
            if (slot < 0 || slots[slot] != null) {
                spareSlots = clear(slots);
                return UNBOUND;
            }
            Object v;
            switch (i) {
                case 0:
                    v = p0;
                    break;
                case 1:
                    v = p1;
                    break;
                case 2:
                    v = p2;
                    break;
                case 3:
                    v = p3;
                    break;
                case 4:
                    v = p4;
                    break;
                case 5:
                    v = p5;
                    break;
                case 6:
                    v = p6;
                    break;
                case 7:
                    v = p7;
                    break;
                case 8:
                    v = p8;
                    break;
                case 9:
                    v = p9;
                    break;
                case 10:
                    v = p10;
                    break;
                case 11:
                    v = p11;
                    break;
                case 12:
                    v = p12;
                    break;
                default:
                    v = p13;
                    break;
            }
            slots[slot] = v;
        }
        int first = sig.positional - defaults.length;
        for (int p = 0; p < total; p++) {
            if (slots[p] == null) {
                Object v = p < sig.positional ? dflt(p, first) : kwDefaults == null ? null : kwDefaults[p - sig.positional];
                if (v == null) {
                    spareSlots = clear(slots);
                    return UNBOUND;
                }
                slots[p] = v;
            }
        }
        if (sig.varKw) {
            slots[total] = extra != null ? extra : kwShared ? NO_KWARGS : new PyDict();
        }
        Object r = body().run(slots);
        spareSlots = clear(slots);
        return r;
    }

    /// Argument `i` of `p0`..`p13`.
    private static Object arg(int i, Object p0, Object p1, Object p2, Object p3, Object p4, Object p5, Object p6, Object p7, Object p8, Object p9, Object p10, Object p11, Object p12, Object p13) {
        switch (i) {
            case 0:
                return p0;
            case 1:
                return p1;
            case 2:
                return p2;
            case 3:
                return p3;
            case 4:
                return p4;
            case 5:
                return p5;
            case 6:
                return p6;
            case 7:
                return p7;
            case 8:
                return p8;
            case 9:
                return p9;
            case 10:
                return p10;
            case 11:
                return p11;
            case 12:
                return p12;
            default:
                return p13;
        }
    }

    private Object[] spareSlots;

    /// Set when the body only ever passes its `**kwargs` on with `**` (a
    /// logger's `debug(msg, *args, **kwargs)`): a call without keywords then
    /// gets [#NO_KWARGS] rather than a new dict nobody can see, write or keep.
    /// The transpiler proves this; see `Emitter.kwForwardOnly`.
    private boolean kwShared;

    /// The empty `**kwargs` of a [#kwShared] function. Spreading it adds
    /// nothing, and a callee that collects keywords builds its own dict.
    static final PyDict NO_KWARGS = new PyDict();

    /// Marks the function [#kwShared].
    public PyFunction kwShared() {
        kwShared = true;
        return this;
    }

    /// The slot of each name of the last two keyword-name arrays
    /// [#bindDirect] matched. Every call site hoists its array into a static,
    /// so the same array arrives again and again: one identity check instead
    /// of a string comparison per keyword and parameter.

    private int[] directSlots(String[] kwNames) {
        if (kwNames == kc().directKw0) { //NOPMD CompareObjectsWithEquals - identity is meant
            return kc().directSlots0;
        }
        if (kwNames == kc().directKw1) { //NOPMD CompareObjectsWithEquals - identity is meant
            return kc().directSlots1;
        }
        int[] r = new int[kwNames.length];
        for (int i = 0; i < r.length; i++) {
            r[i] = slotOf(kwNames[i]);
        }
        kc().directKw1 = kc().directKw0;
        kc().directSlots1 = kc().directSlots0;
        kc().directKw0 = kwNames;
        kc().directSlots0 = r;
        return r;
    }

    /// The keyword-name arrays of the last few call sites that bound through
    /// [#bindArgs], and the slot each of their names goes to (-1 for a name
    /// that is no parameter).
    private static final int SEEN = 4;

    /// Nulls, copied over a slot array to empty it: one bulk copy, where a
    /// store per slot paid the collector's write barrier each. Up to 8 slots the
    /// stores measured cheaper than the bulk barrier's setup. Never written.
    private static final Object[] NULLS = new Object[64];

    private static Object[] clear(Object[] a) {
        if (a.length > 8 && a.length <= NULLS.length) {
            System.arraycopy(NULLS, 0, a, 0, a.length);
            return a;
        }
        for (int i = 0; i < a.length; i++) {
            a[i] = null;
        }
        return a;
    }

    /// A call to a function of at most 14 plain parameters, keywords
    /// included (`f(x, key=y)`, `f(**kw)`): the arguments are matched to
    /// parameters in locals and the fixed-arity body runs, so no second
    /// array is bound. [#UNBOUND] when the call is not that simple -- an
    /// unknown or repeated keyword, a missing argument, no body of this
    /// arity -- before running anything, and [#bindArgs] then reports the
    /// call exactly as before.
    private Object bindDirect(Object[] args, String[] kwNames) {
        int n = args.length;
        return bindDirect(n, kwNames, n > 0 ? args[0] : null, n > 1 ? args[1] : null, n > 2 ? args[2] : null, n > 3 ? args[3] : null, n > 4 ? args[4] : null, n > 5 ? args[5] : null, n > 6 ? args[6] : null, n > 7 ? args[7] : null, n > 8 ? args[8] : null, n > 9 ? args[9] : null, n > 10 ? args[10] : null, n > 11 ? args[11] : null, n > 12 ? args[12] : null, n > 13 ? args[13] : null);
    }

    /// [#bindDirect] for a function of at most four parameters called with
    /// at most four arguments -- `self.match(i, _known_rules=True)` in bs4's
    /// filter loop: four locals and one placement per argument instead of
    /// the fourteen-way form. Answers exactly what the general form does.
    private Object bindSmall(int n, String[] kwNames, Object p0, Object p1, Object p2, Object p3) {
        int nPos = n - kwNames.length;
        int[] kwSlots = kwNames.length == 0 ? null : directSlots(kwNames);
        Object x0 = null;
        Object x1 = null;
        Object x2 = null;
        Object x3 = null;
        for (int i = 0; i < n; i++) {
            int slot = i;
            if (i >= nPos) {
                slot = kwSlots[i - nPos];
            }
            if (slot < 0 || slot >= sig.positional) {
                // Too many arguments or no such parameter: bindArgs reports it.
                return UNBOUND;
            }
            Object v = i == 0 ? p0 : i == 1 ? p1 : i == 2 ? p2 : p3;
            if (slot == 0) {
                if (x0 != null) {
                    return UNBOUND;
                }
                x0 = v;
            } else if (slot == 1) {
                if (x1 != null) {
                    return UNBOUND;
                }
                x1 = v;
            } else if (slot == 2) {
                if (x2 != null) {
                    return UNBOUND;
                }
                x2 = v;
            } else {
                if (x3 != null) {
                    return UNBOUND;
                }
                x3 = v;
            }
        }
        int first = sig.positional - defaults.length;
        if (sig.positional >= 1 && x0 == null) {
            x0 = dflt(0, first);
        }
        if (sig.positional >= 2 && x1 == null) {
            x1 = dflt(1, first);
        }
        if (sig.positional >= 3 && x2 == null) {
            x2 = dflt(2, first);
        }
        if (sig.positional >= 4 && x3 == null) {
            x3 = dflt(3, first);
        }
        if (sig.positional > 0 && x0 == null || sig.positional > 1 && x1 == null || sig.positional > 2 && x2 == null
                || sig.positional > 3 && x3 == null) {
            return UNBOUND;
        }
        switch (sig.positional) {
            case 0:
                return arity == 0 ? ((Body0) entry).run() : UNBOUND;
            case 1:
                return arity == 1 ? ((Body1) entry).run(x0) : UNBOUND;
            case 2:
                return arity == 2 ? ((Body2) entry).run(x0, x1) : UNBOUND;
            case 3:
                return arity == 3 ? ((Body3) entry).run(x0, x1, x2) : UNBOUND;
            default:
                return arity == 4 ? ((Body4) entry).run(x0, x1, x2, x3) : UNBOUND;
        }
    }

    /// [#bindDirect] over the `n` arguments `p0`..`p13` themselves.
    private Object bindDirect(int n, String[] kwNames, Object p0, Object p1, Object p2, Object p3, Object p4, Object p5, Object p6, Object p7, Object p8, Object p9, Object p10, Object p11, Object p12, Object p13) {
        if (sig.positional <= 4 && n <= 4) {
            return bindSmall(n, kwNames, p0, p1, p2, p3);
        }
        int nPos = n - kwNames.length;
        int[] kwSlots = kwNames.length == 0 ? null : directSlots(kwNames);
        Object x0 = null;
        Object x1 = null;
        Object x2 = null;
        Object x3 = null;
        Object x4 = null;
        Object x5 = null;
        Object x6 = null;
        Object x7 = null;
        Object x8 = null;
        Object x9 = null;
        Object x10 = null;
        Object x11 = null;
        Object x12 = null;
        Object x13 = null;
        for (int i = 0; i < n; i++) {
            int slot = i;
            if (i >= nPos) {
                slot = kwSlots[i - nPos];
                if (slot < 0) {
                    return UNBOUND;
                }
            }
            Object v;
            switch (i) {
                case 0:
                    v = p0;
                    break;
                case 1:
                    v = p1;
                    break;
                case 2:
                    v = p2;
                    break;
                case 3:
                    v = p3;
                    break;
                case 4:
                    v = p4;
                    break;
                case 5:
                    v = p5;
                    break;
                case 6:
                    v = p6;
                    break;
                case 7:
                    v = p7;
                    break;
                case 8:
                    v = p8;
                    break;
                case 9:
                    v = p9;
                    break;
                case 10:
                    v = p10;
                    break;
                case 11:
                    v = p11;
                    break;
                case 12:
                    v = p12;
                    break;
                default:
                    v = p13;
                    break;
            }
            switch (slot) {
                case 0:
                    if (x0 != null) {
                        return UNBOUND;
                    }
                    x0 = v;
                    break;
                case 1:
                    if (x1 != null) {
                        return UNBOUND;
                    }
                    x1 = v;
                    break;
                case 2:
                    if (x2 != null) {
                        return UNBOUND;
                    }
                    x2 = v;
                    break;
                case 3:
                    if (x3 != null) {
                        return UNBOUND;
                    }
                    x3 = v;
                    break;
                case 4:
                    if (x4 != null) {
                        return UNBOUND;
                    }
                    x4 = v;
                    break;
                case 5:
                    if (x5 != null) {
                        return UNBOUND;
                    }
                    x5 = v;
                    break;
                case 6:
                    if (x6 != null) {
                        return UNBOUND;
                    }
                    x6 = v;
                    break;
                case 7:
                    if (x7 != null) {
                        return UNBOUND;
                    }
                    x7 = v;
                    break;
                case 8:
                    if (x8 != null) {
                        return UNBOUND;
                    }
                    x8 = v;
                    break;
                case 9:
                    if (x9 != null) {
                        return UNBOUND;
                    }
                    x9 = v;
                    break;
                case 10:
                    if (x10 != null) {
                        return UNBOUND;
                    }
                    x10 = v;
                    break;
                case 11:
                    if (x11 != null) {
                        return UNBOUND;
                    }
                    x11 = v;
                    break;
                case 12:
                    if (x12 != null) {
                        return UNBOUND;
                    }
                    x12 = v;
                    break;
                default:
                    if (x13 != null) {
                        return UNBOUND;
                    }
                    x13 = v;
                    break;
            }
        }
        int first = sig.positional - defaults.length;
        x0 = x0 != null || sig.positional < 1 ? x0 : dflt(0, first);
        x1 = x1 != null || sig.positional < 2 ? x1 : dflt(1, first);
        x2 = x2 != null || sig.positional < 3 ? x2 : dflt(2, first);
        x3 = x3 != null || sig.positional < 4 ? x3 : dflt(3, first);
        x4 = x4 != null || sig.positional < 5 ? x4 : dflt(4, first);
        x5 = x5 != null || sig.positional < 6 ? x5 : dflt(5, first);
        x6 = x6 != null || sig.positional < 7 ? x6 : dflt(6, first);
        x7 = x7 != null || sig.positional < 8 ? x7 : dflt(7, first);
        x8 = x8 != null || sig.positional < 9 ? x8 : dflt(8, first);
        x9 = x9 != null || sig.positional < 10 ? x9 : dflt(9, first);
        x10 = x10 != null || sig.positional < 11 ? x10 : dflt(10, first);
        x11 = x11 != null || sig.positional < 12 ? x11 : dflt(11, first);
        x12 = x12 != null || sig.positional < 13 ? x12 : dflt(12, first);
        x13 = x13 != null || sig.positional < 14 ? x13 : dflt(13, first);
        if (sig.positional > 0 && x0 == null || sig.positional > 1 && x1 == null || sig.positional > 2 && x2 == null ||
                sig.positional > 3 && x3 == null || sig.positional > 4 && x4 == null || sig.positional > 5 && x5 == null ||
                sig.positional > 6 && x6 == null || sig.positional > 7 && x7 == null || sig.positional > 8 && x8 == null ||
                sig.positional > 9 && x9 == null || sig.positional > 10 && x10 == null ||
                sig.positional > 11 && x11 == null || sig.positional > 12 && x12 == null || sig.positional > 13 && x13 == null) {
            return UNBOUND;
        }
        switch (sig.positional) {
            case 0:
                return arity == 0 ? ((Body0) entry).run() : UNBOUND;
            case 1:
                return arity == 1 ? ((Body1) entry).run(x0) : UNBOUND;
            case 2:
                return arity == 2 ? ((Body2) entry).run(x0, x1) : UNBOUND;
            case 3:
                return arity == 3 ? ((Body3) entry).run(x0, x1, x2) : UNBOUND;
            case 4:
                return arity == 4 ? ((Body4) entry).run(x0, x1, x2, x3) : UNBOUND;
            case 5:
                return arity == 5 ? ((Body5) entry).run(x0, x1, x2, x3, x4) : UNBOUND;
            case 6:
                return arity == 6 ? ((Body6) entry).run(x0, x1, x2, x3, x4, x5) : UNBOUND;
            case 7:
                return arity == 7 ? ((Body7) entry).run(x0, x1, x2, x3, x4, x5, x6) : UNBOUND;
            case 8:
                return arity == 8 ? ((Body8) entry).run(x0, x1, x2, x3, x4, x5, x6, x7) : UNBOUND;
            case 9:
                return arity == 9 ? ((Body9) entry).run(x0, x1, x2, x3, x4, x5, x6, x7, x8) : UNBOUND;
            case 10:
                return arity == 10 ? ((Body10) entry).run(x0, x1, x2, x3, x4, x5, x6, x7, x8, x9) : UNBOUND;
            case 11:
                return arity == 11 ? ((Body11) entry).run(x0, x1, x2, x3, x4, x5, x6, x7, x8, x9, x10) : UNBOUND;
            case 12:
                return arity == 12 ? ((Body12) entry).run(x0, x1, x2, x3, x4, x5, x6, x7, x8, x9, x10, x11) : UNBOUND;
            case 13:
                return arity == 13 ? ((Body13) entry).run(x0, x1, x2, x3, x4, x5, x6, x7, x8, x9, x10, x11, x12) : UNBOUND;
            default:
                return arity == 14 ? ((Body14) entry).run(x0, x1, x2, x3, x4, x5, x6, x7, x8, x9, x10, x11, x12, x13) : UNBOUND;
        }
    }

    /// The default of positional parameter `i`, or null when it has none.
    private Object dflt(int i, int first) {
        return i >= first ? defaults[i - first] : null;
    }

    /// The positional parameter named `k`, or -1. A positional-only one
    /// cannot be named, so [#bindArgs] reports or collects that keyword.
    private int slotOf(String k) {
        for (int p = positionalOnly; p < sig.positional; p++) {
            if (sig.params[p].equals(k)) {
                return p;
            }
        }
        return -1;
    }

    private boolean isPositionalOnly(String k) {
        for (int p = 0; p < positionalOnly; p++) {
            if (sig.params[p].equals(k)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> add(List<String> l, String n) {
        List<String> r = l == null ? new ArrayList<String>() : l;
        r.add(n);
        return r;
    }

    /// CPython's "missing 2 required positional arguments: 'a' and 'b'".
    private PyException missing(String kind, List<String> names) {
        StringBuilder sb = new StringBuilder(qn()).append("() missing ").append(names.size()).append(" required ")
                .append(kind).append(" argument").append(names.size() == 1 ? "" : "s").append(": ");
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) {
                sb.append(names.size() == 2 ? " and " : i == names.size() - 1 ? ", and " : ", ");
            }
            sb.append('\'').append(names.get(i)).append('\'');
        }
        return Py.typeError(sb.toString());
    }

    Object[] bindArgs(Object[] args, String[] kwNames) {
        return bindArgs(null, args, kwNames);
    }

    /// Binds into `reuse` when given (all null), or into a new array.
    private Object[] bindArgs(Object[] reuse, Object[] args, String[] kwNames) {
        int slots = sig.positional + (sig.varArgs ? 1 : 0) + sig.kwOnly + (sig.varKw ? 1 : 0);
        Object[] out = reuse != null ? reuse : new Object[slots];
        int nPos = args.length - kwNames.length;
        int copy = Math.min(nPos, sig.positional);
        System.arraycopy(args, 0, out, 0, copy);
        if (nPos > sig.positional) {
            if (!sig.varArgs) {
                int min = sig.positional - defaults.length;
                String takes = min == sig.positional ? String.valueOf(sig.positional) : "from " + min + " to " + sig.positional;
                throw Py.typeError(qn() + "() takes " + takes + " positional argument"
                        + (sig.positional == 1 && min == sig.positional ? "" : "s") + " but " + nPos
                        + (nPos == 1 ? " was" : " were") + " given");
            }
            Object[] rest = new Object[nPos - sig.positional];
            System.arraycopy(args, sig.positional, rest, 0, rest.length);
            out[sig.positional] = new PyTuple(rest);
        } else if (sig.varArgs) {
            out[sig.positional] = PyTuple.EMPTY;
        }
        PyDict kw = sig.varKw ? (kwShared && kwNames.length == 0 ? NO_KWARGS : new PyDict()) : null;
        int kwBase = sig.positional + (sig.varArgs ? 1 : 0);
        List<String> byKeyword = null;
        // Which slot each keyword names is the same every time one call site
        // calls: its names are one constant array. Matching them against the
        // parameters by text again was most of what binding a keyword call cost.
        int[] known = null;
        if (kwNames.length > 0 && kc().seenKw != null) {
            for (int c = 0; c < SEEN; c++) {
                if (kc().seenKw[c] == kwNames) { //NOPMD CompareObjectsWithEquals - identity is meant
                    known = kc().seenSlots[c];
                    break;
                }
            }
        }
        // Learnt at the second sight of an array: one built for a single call
        // (`f(**kw)`) never comes back, and must not push out those that do.
        int[] learnt = null;
        if (known == null && kwNames.length > 0) {
            if (kc().pendingKw == kwNames) { //NOPMD CompareObjectsWithEquals - identity is meant
                learnt = new int[kwNames.length];
            } else {
                kc().pendingKw = kwNames;
            }
        }
        for (int i = 0; i < kwNames.length; i++) {
            String k = kwNames[i];
            Object v = args[nPos + i];
            int slot = -1;
            if (known != null) {
                slot = known[i];
            } else {
                for (int p = positionalOnly; p < sig.positional; p++) {
                    if (sig.params[p].equals(k)) {
                        slot = p;
                        break;
                    }
                }
                if (slot < 0) {
                    for (int p = 0; p < sig.kwOnly; p++) {
                        if (sig.params[kwBase + p].equals(k)) {
                            slot = kwBase + p;
                            break;
                        }
                    }
                }
                if (learnt != null) {
                    learnt[i] = slot;
                }
            }
            if (slot < 0) {
                if (kw == null) {
                    if (isPositionalOnly(k)) {
                        byKeyword = add(byKeyword, k);
                        continue;
                    }
                    throw Py.typeError(qn() + "() got an unexpected keyword argument '" + k + "'");
                }
                kw.setItem(k, v);
                continue;
            }
            if (out[slot] != null) {
                throw Py.typeError(qn() + "() got multiple values for argument '" + k + "'");
            }
            out[slot] = v;
        }
        if (byKeyword != null) {
            StringBuilder sb = new StringBuilder();
            for (String n : byKeyword) {
                sb.append(sb.length() == 0 ? "" : ", ").append(n);
            }
            throw Py.typeError(qn() + "() got some positional-only arguments passed as keyword arguments: '"
                    + sb + "'");
        }
        if (learnt != null) {
            if (kc().seenKw == null) {
                kc().seenKw = new String[SEEN][];
                kc().seenSlots = new int[SEEN][];
            }
            kc().seenKw[kc().seenNext] = kwNames;
            kc().seenSlots[kc().seenNext] = learnt;
            kc().seenNext = (kc().seenNext + 1) % SEEN;
        }
        int firstDefault = sig.positional - defaults.length;
        List<String> missing = null;
        for (int p = 0; p < sig.positional; p++) {
            if (out[p] == null) {
                if (p >= firstDefault) {
                    out[p] = defaults[p - firstDefault];
                } else {
                    missing = add(missing, sig.params[p]);
                }
            }
        }
        if (missing != null) {
            throw missing("positional", missing);
        }
        for (int p = 0; p < sig.kwOnly; p++) {
            if (out[kwBase + p] == null) {
                Object d = kwDefaults == null ? null : kwDefaults[p];
                if (d == null) {
                    missing = add(missing, sig.params[kwBase + p]);
                } else {
                    out[kwBase + p] = d;
                }
            }
        }
        if (missing != null) {
            throw missing("keyword-only", missing);
        }
        if (sig.varKw) {
            out[slots - 1] = kw;
        }
        return out;
    }
}
