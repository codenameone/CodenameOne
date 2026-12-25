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

import java.util.HashMap;
import java.util.Map;

/// The `builtins` module: the builtin functions, the constructors of the
/// builtin types, and the methods of `object` and `BaseException`.
///
/// The transpiler resolves a name that no enclosing scope assigns to the
/// matching public field here, so `len(x)` compiles to a direct reference to
/// [#LEN] rather than a dictionary lookup.
public final class Builtins {
    /// Where `print` writes. Replaceable, for tests and for apps that route
    /// output into the UI.
    public interface Output {
        void write(String s);
    }

    private static Output out = new Output() {
        @Override
        public void write(String s) {
            System.out.print(s);
        }
    };

    /// Writes to the platform output, past any replaced `sys.stdout`.
    static void writeOut(String s) {
        out.write(s);
    }

    static final Map<String, Object> NAMES = new HashMap<String, Object>();

    public static final PyBuiltin OBJECT_NEW = PyBuiltin.positional("__new__", a -> {
        if (a.length == 0 || !(a[0] instanceof PyType)) {
            throw Py.notATypeObject("object", a);
        }
        return ((PyType) a[0]).newInstance();
    }).with1(t -> {
        if (!(t instanceof PyType)) {
            throw Py.notATypeObject("object", new Object[] {t});
        }
        return ((PyType) t).newInstance();
    });
    /// Marks an optional argument that was not passed.
    private static final Object ABSENT = new PyStr("<absent>");
    public static final PyBuiltin OBJECT_INIT = PyBuiltin.positional("__init__", a -> Py.NONE).with1(a -> Py.NONE);

    public static final Object PRINT = new PyBuiltin("print", (args, kw) -> {
        Args a = new Args("print", args, kw).check(Integer.MAX_VALUE, "sep", "end", "file", "flush");
        Object sepO = a.kw("sep");
        Object endO = a.kw("end");
        String sep = sepO == null || sepO == Py.NONE ? " " : Py.toStr(sepO); //NOPMD CompareObjectsWithEquals - identity is meant
        String end = endO == null || endO == Py.NONE ? "\n" : Py.toStr(endO); //NOPMD CompareObjectsWithEquals - identity is meant
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < a.npos; i++) {
            if (i > 0) {
                sb.append(sep);
            }
            sb.append(Py.toStr(args[i]));
        }
        sb.append(end);
        Object file = a.kw("file");
        if (file == null || file == Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
            // A program that replaced sys.stdout (contextlib.redirect_stdout)
            // prints there.
            file = StdModules.redirectedStdout();
        }
        if (file != null) {
            Py.callMethod(file, "write", Py.str(sb.toString()));
        } else {
            out.write(sb.toString());
        }
        Object flush = a.kw("flush");
        if (flush != null && Py.isTrue(flush)) {
            if (file != null) {
                Py.callMethod(file, "flush");
            } else {
                System.out.flush();
            }
        }
        return Py.NONE;
    });

    public static final Object LEN = PyBuiltin.unary("len", x -> PyInt.of(Py.len(x)));
    /// `object.__hash__`, which the object type reads without defining it.
    static final Object OBJECT_HASH = PyBuiltin.fixed1("__hash__", a0 -> Py.of((long) System.identityHashCode(a0)));

    public static final Object REPR = PyBuiltin.unary("repr", x -> Py.str(Py.toRepr(x)));
    public static final Object ASCII = PyBuiltin.unary("ascii", x -> Py.str(asciiOnly(Py.toRepr(x))));
    public static final Object HASH = PyBuiltin.unary("hash", x -> PyInt.of(Py.hashOf(x)));
    public static final Object ID = PyBuiltin.unary("id", x -> PyInt.of(System.identityHashCode(x)));
    public static final Object ABS = PyBuiltin.unary("abs", x -> abs(x));
    public static final Object CALLABLE = PyBuiltin.unary("callable", x -> Py.bool(isCallable(x)));
    public static final Object ITER = PyBuiltin.positional("iter", a -> iter(a)).with1(Py::iter);
    public static final Object NEXT = PyBuiltin.positional("next", a -> next(a))
            .with1(x -> next(x, null, false)).with2((x, d) -> next(x, d, true));
    public static final Object AITER = PyBuiltin.unary("aiter", x -> Py.callMethod(x, "__aiter__"));
    // anext with a default is an awaitable that answers the default on StopAsyncIteration; the
    // asyncio module supplies that wrapper, so the builtin covers the one-argument form.
    public static final Object ANEXT = PyBuiltin.unary("anext", x -> Py.callMethod(x, "__anext__"));
    public static final Object ORD = PyBuiltin.unary("ord", x -> ord(x));
    public static final Object CHR = PyBuiltin.positional("chr", a -> {
        long c = Py.asLong(one("chr", a));
        if (c < 0 || c > 0x10ffff) {
            throw Py.valueError("chr() arg not in range(0x110000)");
        }
        return Py.str(new String(Character.toChars((int) c)));
    });
    public static final Object HEX = PyBuiltin.unary("hex", x -> Py.str(Formatting.format(x, "#x")));
    public static final Object OCT = PyBuiltin.unary("oct", x -> Py.str(Formatting.format(x, "#o")));
    public static final Object BIN = PyBuiltin.unary("bin", x -> Py.str(Formatting.format(x, "#b")));
    public static final Object FORMAT = PyBuiltin.positional("format", a -> Py.format(a[0], a.length > 1 ? Py.toStr(a[1]) : ""));
    public static final Object DIVMOD = PyBuiltin.fixed2("divmod", (a0, a1) -> Py.tuple(Py.floordiv(a0, a1), Py.mod(a0, a1)));
    public static final Object POW = PyBuiltin.positional("pow", a -> pow(a));
    public static final Object ROUND = new PyBuiltin("round", (args, kw) -> round(new Args("round", args, kw).check(2, "number", "ndigits")))
            .withFixed(x -> round(x, Py.NONE), Builtins::round);
    /// What the body of a function the build removed is: it raises, with
    /// the message the build wrote for it.
    public static final Object CN1_REMOVED = PyBuiltin.fixed1("__cn1_removed__", a0 -> {
        throw Py.runtimeError(String.valueOf(a0));
    });
    /// What the body of a function the build replaced calls: the Java
    /// registered for its name, with the function's own arguments.
    public static final Object CN1_REPLACED = PyBuiltin.positional("__cn1_replaced__", a -> NativeModule.replaced(a));
    public static final Object ISINSTANCE = PyBuiltin.fixed2("isinstance", (a0, a1) -> Py.bool(Py.isinstance(a0, a1)))
            .with2((x, t) -> Py.bool(Py.isinstance(x, t)));
    public static final Object ISSUBCLASS = PyBuiltin.fixed2("issubclass", (a0, a1) -> Py.bool(issubclass(a0, a1)))
            .with2((x, t) -> Py.bool(issubclass(x, t)));
    public static final Object GETATTR = PyBuiltin.positional("getattr", a -> getattr(a))
            .with2((o, n) -> Py.obj(o).getAttr(Py.toStr(n)))
            .with3(Builtins::getattr3);
    public static final Object SETATTR = PyBuiltin.fixed3("setattr", (a0, a1, a2) -> {
        Py.obj(a0).setAttr(Py.toStr(a1), a2);
        return Py.NONE;
    });
    public static final Object HASATTR = PyBuiltin.fixed2("hasattr", (a0, a1) -> {
        try {
            return Py.bool(Py.obj(a0).getAttrOrNull(Py.toStr(a1)) != null);
        } catch (PyException e) {
            if (e.matches(Py.ATTRIBUTE_ERROR)) {
                return Py.FALSE;
            }
            throw e;
        }
    });
    public static final Object DELATTR = PyBuiltin.fixed2("delattr", (a0, a1) -> {
        Py.obj(a0).delAttr(Py.toStr(a1));
        return Py.NONE;
    });
    public static final Object VARS = PyBuiltin.unary("vars", x -> Py.obj(x).getAttr("__dict__"));
    public static final Object DIR = PyBuiltin.unary("dir", x -> dir(x));
    public static final Object SUM = new PyBuiltin("sum", (args, kw) -> sum(new Args("sum", args, kw).check(2, "start")));
    public static final Object MIN = new PyBuiltin("min", (args, kw) -> minMax("min", args, kw, true))
            .with1(x -> minMax1("min", x, true)).with2((x, y) -> Py.ltBool(y, x) ? y : x)
            .with3((x, y, z) -> {
                Object m = Py.ltBool(y, x) ? y : x;
                return Py.ltBool(z, m) ? z : m;
            })
            .with4((x, y, z, w) -> {
                Object m = Py.ltBool(y, x) ? y : x;
                m = Py.ltBool(z, m) ? z : m;
                return Py.ltBool(w, m) ? w : m;
            });
    public static final Object MAX = new PyBuiltin("max", (args, kw) -> minMax("max", args, kw, false))
            .with1(x -> minMax1("max", x, false)).with2((x, y) -> Py.ltBool(x, y) ? y : x)
            .with3((x, y, z) -> {
                Object m = Py.ltBool(x, y) ? y : x;
                return Py.ltBool(m, z) ? z : m;
            })
            .with4((x, y, z, w) -> {
                Object m = Py.ltBool(x, y) ? y : x;
                m = Py.ltBool(m, z) ? z : m;
                return Py.ltBool(m, w) ? w : m;
            });
    public static final Object ANY = PyBuiltin.positional("any", a -> any(one("any", a))).with1(Builtins::any);

    private static Object any(Object iterable) {
        Object it = Py.iter(iterable);
        if (it instanceof PyGenerator) {
            // A generator expression, the usual argument: stepped under ONE
            // handler (see PyList.extend), not a try per value.
            PyGenerator g = (PyGenerator) it;
            try {
                for (Object v = PyGenerator.loopNext(g); v != null; v = PyGenerator.loopNext(g)) {
                    if (Py.isTrue(v)) {
                        return Py.TRUE;
                    }
                }
            } catch (Throwable e) {
                throw PyGenerator.loopEscape(g, e);
            }
            return Py.FALSE;
        }
        for (Object v = Py.next(it); v != null; v = Py.next(it)) {
            if (Py.isTrue(v)) {
                return Py.TRUE;
            }
        }
        return Py.FALSE;
    }
    public static final Object ALL = PyBuiltin.positional("all", a -> all(one("all", a))).with1(Builtins::all);

    private static Object all(Object iterable) {
        Object it = Py.iter(iterable);
        if (it instanceof PyGenerator) {
            // A generator expression, the usual argument: stepped under ONE
            // handler (see PyList.extend), not a try per value.
            PyGenerator g = (PyGenerator) it;
            try {
                for (Object v = PyGenerator.loopNext(g); v != null; v = PyGenerator.loopNext(g)) {
                    if (!Py.isTrue(v)) {
                        return Py.FALSE;
                    }
                }
            } catch (Throwable e) {
                throw PyGenerator.loopEscape(g, e);
            }
            return Py.TRUE;
        }
        for (Object v = Py.next(it); v != null; v = Py.next(it)) {
            if (!Py.isTrue(v)) {
                return Py.FALSE;
            }
        }
        return Py.TRUE;
    }
    public static final Object SORTED = new PyBuiltin("sorted", (args, kw) -> {
        Args a = new Args("sorted", args, kw).check(1, "key", "reverse");
        PyList l = new PyList();
        l.extend(a.required(0, "iterable"));
        Object rev = a.kw("reverse");
        l.sort(a.kw("key"), rev != null && Py.isTrue(rev));
        return l;
    }).with1(x -> {
        PyList l = new PyList();
        l.extend(x);
        l.sort(null, false);
        return l;
    });
    public static final Object REVERSED = PyBuiltin.unary("reversed", x -> reversed(x));
    public static final Object ENUMERATE = new PyBuiltin("enumerate", (args, kw) -> {
        Args a = new Args("enumerate", args, kw).check(2, "iterable", "start");
        return enumerate(a.required(0, "iterable"), a.get(1, "start", PyInt.of(0)));
    }).with1(x -> enumerate(x, PyInt.of(0))).with2(Builtins::enumerate);

    private static Object enumerate(Object iterable, Object start) {
        final Object it = Py.iter(iterable);
        final Object[] n = {start};
        return new PyJavaIter(() -> {
            Object v = Py.next(it);
            if (v == null) {
                return null;
            }
            Object r = Py.tuple(n[0], v);
            n[0] = Py.add(n[0], PyInt.of(1));
            return r;
        });
    }
    public static final Object ZIP = new PyBuiltin("zip", (args, kw) -> {
        Args a = new Args("zip", args, kw).check(Integer.MAX_VALUE, "strict");
        Object strictT = a.kw("strict");
        if (a.npos > 0 && (strictT == null || !Py.isTrue(strictT))) {
            Object z = zipTuples(args, a.npos);
            if (z != null) {
                return z;
            }
        }
        final Object[] its = new Object[a.npos];
        for (int i = 0; i < its.length; i++) {
            its[i] = Py.iter(args[i]);
        }
        Object strictO = a.kw("strict");
        final boolean strict = strictO != null && Py.isTrue(strictO);
        return new PyJavaIter(() -> {
            if (its.length == 0) {
                return null;
            }
            Object[] row = new Object[its.length];
            for (int i = 0; i < its.length; i++) {
                row[i] = Py.next(its[i]);
                if (row[i] == null) {
                    if (strict) {
                        if (i > 0) {
                            throw Py.valueError("zip() argument " + (i + 1) + " is shorter than argument 1");
                        }
                        for (int j = 1; j < its.length; j++) {
                            if (Py.next(its[j]) != null) {
                                throw Py.valueError("zip() argument " + (j + 1) + " is longer than argument 1");
                            }
                        }
                    }
                    return null;
                }
            }
            return new PyTuple(row);
        });
    }).with2(Builtins::zip2);

    /// `zip(a, b)`, the usual call: the iterator alone, with none of the
    /// argument array and keyword binding of the general form. Pulls from
    /// `a` first, as that form does.
    private static Object zip2(Object x, Object y) {
        if ((x instanceof PyTuple || x instanceof PyList && x.getClass() == PyList.class) && y instanceof PyTuple) { //NOPMD CompareObjectsWithEquals - exactly list: a subclass may override __iter__
            return new PyJavaIter(new ZipSeq(x, ((PyTuple) y).arr()));
        }
        final Object i0 = Py.iter(x);
        final Object i1 = Py.iter(y);
        return new PyJavaIter(() -> {
            Object v0 = Py.next(i0);
            if (v0 == null) {
                return null;
            }
            Object v1 = Py.next(i1);
            return v1 == null ? null : Py.tuple(v0, v1);
        });
    }
    /// `zip(a, b)` of a tuple or list and a tuple: `dict(zip(keys, row))`,
    /// the way sqlite-utils makes every row a dict, reads the pairs straight
    /// out of it ([#drainInto]) rather than through a tuple for each. A list
    /// is read live, as its iterator reads it, so one that changes size while
    /// zipped ends where list iteration would.
    static final class ZipSeq implements PyJavaIter.Source {
        private final PyList list;
        private final Object[] keys;
        private final Object[] values;
        private int pos;

        ZipSeq(Object x, Object[] values) {
            this.list = x instanceof PyList ? (PyList) x : null;
            this.keys = x instanceof PyTuple ? ((PyTuple) x).arr() : null;
            this.values = values;
        }

        private Object key(int p) {
            if (keys != null) {
                return p < keys.length ? keys[p] : null;
            }
            return p < list.size() ? list.get(p) : null;
        }

        @Override
        public Object next() {
            int p = pos;
            if (p >= values.length) {
                return null;
            }
            Object k = key(p);
            if (k == null) {
                return null;
            }
            pos = p + 1;
            return Py.tuple(k, values[p]);
        }

        /// Stores every pair left into `d`, in order, as `d[k] = v` each.
        void drainInto(PyDict d) {
            for (int p = pos; p < values.length; p++) {
                Object k = key(p);
                if (k == null) {
                    break;
                }
                pos = p + 1;
                d.setItem(k, values[p]);
            }
        }
    }

    /// `zip(*rows)` over tuples, the transpose pdfplumber's merge_bboxes
    /// does per word: tuples cannot change, so each column is read by index,
    /// with no iterator per argument and no next() call per item. Null
    /// when any argument is not a tuple.
    private static Object zipTuples(Object[] args, int n) {
        final Object[][] cols = new Object[n][];
        int len = Integer.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            if (!(args[i] instanceof PyTuple)) {
                return null;
            }
            cols[i] = ((PyTuple) args[i]).arr();
            len = Math.min(len, cols[i].length);
        }
        final int end = len;
        final int[] pos = new int[1];
        return new PyJavaIter(() -> {
            int p = pos[0];
            if (p >= end) {
                return null;
            }
            pos[0] = p + 1;
            if (cols.length == 2) {
                return Py.tuple(cols[0][p], cols[1][p]);
            }
            Object[] row = new Object[cols.length];
            for (int i = 0; i < row.length; i++) {
                row[i] = cols[i][p];
            }
            return new PyTuple(row);
        });
    }

    public static final Object MAP = PyBuiltin.positional("map", a -> {
        if (a.length == 2) {
            return map1(a[0], a[1]);
        }
        if (a.length == 3) {
            return new MapIter(Py.obj(a[0]), new Feed(a[1]), new Feed(a[2]));
        }
        final Object f = a[0];
        final Object[] its = new Object[a.length - 1];
        for (int i = 0; i < its.length; i++) {
            its[i] = Py.iter(a[i + 1]);
        }
        return new PyJavaIter(() -> {
            Object[] row = new Object[its.length];
            for (int i = 0; i < its.length; i++) {
                row[i] = Py.next(its[i]);
                if (row[i] == null) {
                    return null;
                }
            }
            return Py.obj(f).call(row, Py.NO_KW);
        });
    }).with2(Builtins::map1).with3((a0, a1, a2) -> new MapIter(Py.obj(a0), new Feed(a1), new Feed(a2)));

    /// `map(f, iterable)`, the usual case: a one-argument call per item.
    private static Object map1(Object f, Object iterable) {
        return new MapIter(Py.obj(f), new Feed(iterable), null);
    }

    public static final Object FILTER = PyBuiltin.fixed2("filter", (a0, a1) ->
            new FilterIter(a0 == Py.NONE ? null : Py.obj(a0), new Feed(a1))); //NOPMD CompareObjectsWithEquals - identity is meant

    /// The source of a map or filter: a list or tuple read by index (a
    /// list's length read again each step, as its own iterator does), any
    /// other iterable through its iterator. No iterator object and no
    /// next() call per value for the usual list argument.
    static final class Feed {
        private final PyList list;
        private final Object[] arr;
        private final Object it;
        private int i;

        Feed(Object iterable) {
            if (iterable instanceof PyList) {
                list = (PyList) iterable;
                arr = null;
                it = null;
            } else if (iterable instanceof PyTuple) {
                list = null;
                arr = ((PyTuple) iterable).arr();
                it = null;
            } else {
                list = null;
                arr = null;
                it = Py.iter(iterable);
            }
        }

        Object next() {
            int k = i;
            if (list != null) {
                if (k >= list.size) {
                    return null;
                }
                i = k + 1;
                return list.get(k);
            }
            if (arr != null) {
                if (k >= arr.length) {
                    return null;
                }
                i = k + 1;
                return arr[k];
            }
            return Py.next(it);
        }
    }

    /// `map(f, a)` and `map(f, a, b)`: a call1 or call2 per item, no row array.
    static final class MapIter extends PyObject {
        private final PyObject fn;
        private final Feed a;
        private final Feed b;
        private boolean done;

        MapIter(PyObject fn, Feed a, Feed b) {
            this.fn = fn;
            this.a = a;
            this.b = b;
        }

        @Override
        public PyType type() {
            return Py.ITERATOR_TYPE;
        }

        @Override
        public Object iter() {
            return this;
        }

        @Override
        public Object next() {
            if (done) {
                return null;
            }
            Object x = a.next();
            if (x == null) {
                done = true;
                return null;
            }
            if (b == null) {
                return fn.call1(x);
            }
            Object y = b.next();
            if (y == null) {
                done = true;
                return null;
            }
            return fn.call2(x, y);
        }
    }

    /// `filter(f, iterable)`; `f` null for `filter(None, ...)`.
    static final class FilterIter extends PyObject {
        private final PyObject fn;
        private final Feed src;
        private boolean done;

        FilterIter(PyObject fn, Feed src) {
            this.fn = fn;
            this.src = src;
        }

        @Override
        public PyType type() {
            return Py.ITERATOR_TYPE;
        }

        @Override
        public Object iter() {
            return this;
        }

        @Override
        public Object next() {
            if (done) {
                return null;
            }
            final Feed s = src;
            final PyObject f = fn;
            for (Object v = s.next(); v != null; v = s.next()) {
                if (f == null ? Py.isTrue(v) : Py.isTrue(f.call1(v))) {
                    return v;
                }
            }
            done = true;
            return null;
        }
    }

    public static final Object SUPER = PyBuiltin.positional("super", a -> {
        if (a.length != 2 || !(a[0] instanceof PyType)) {
            throw Py.runtimeError("super(): no arguments");
        }
        return new PySuper((PyType) a[0], a[1]);
    });
    public static final Object INPUT = PyBuiltin.positional("input", a -> {
        PyTerminal t = PyTerminal.get();
        if (t == null) {
            throw Py.error(Py.OS_ERROR, "input() has no console on this platform");
        }
        String prompt = a.length > 0 ? Py.toStr(a[0]) : "";
        System.out.flush();
        int saved = Gil.release();
        String line = null;
        boolean cancelled = false;
        try {
            line = t.readLine(prompt);
        } catch (PyTerminal.Cancelled e) {
            // Raised below, once the GIL is held again.
            cancelled = true;
        } finally {
            Gil.restore(saved);
        }
        if (cancelled) {
            throw Py.error(Py.KEYBOARD_INTERRUPT, "");
        }
        if (line == null) {
            throw Py.error(Py.EOF_ERROR, "EOF when reading a line");
        }
        return Py.str(line);
    });

    private Builtins() {
    }

    /// Redirects `print`.
    public static void setOutput(Output o) {
        out = o;
    }

    /// Looks up a builtin by name, for `builtins.x` and `getattr(builtins, x)`.
    public static Object lookup(String name) {
        return NAMES.get(name);
    }

    // ---- installation ----------------------------------------------------

    static void install() {
        PyType o = Py.OBJECT_TYPE;
        o.define("__new__", OBJECT_NEW);
        o.define("__init__", OBJECT_INIT);
        o.define("__setattr__", PyBuiltin.positional("__setattr__", a -> {
            if (a[0] instanceof PyInstance) {
                ((PyInstance) a[0]).setAttrObject(Py.toStr(a[1]), a[2]);
            } else if (a[0] instanceof PyType) {
                // What a metaclass's super().__setattr__ reaches: store,
                // never back through the metaclass.
                ((PyType) a[0]).setAttrDirect(Py.toStr(a[1]), a[2]);
            } else {
                Py.obj(a[0]).setAttr(Py.toStr(a[1]), a[2]);
            }
            return Py.NONE;
        }).with3((self, name, value) -> {
            if (self instanceof PyInstance) {
                ((PyInstance) self).setAttrObject(Py.toStr(name), value);
            } else if (self instanceof PyType) {
                ((PyType) self).setAttrDirect(Py.toStr(name), value);
            } else {
                Py.obj(self).setAttr(Py.toStr(name), value);
            }
            return Py.NONE;
        }));
        o.define("__getattribute__", PyBuiltin.positional("__getattribute__", a -> {
            // The lookup without __getattr__: what a class's own
            // __getattribute__ or __getattr__ reaches for.
            String name = Py.toStr(a[1]);
            Object v = a[0] instanceof PyInstance ? ((PyInstance) a[0]).genericAttrOrNull(name)
                    : a[0] instanceof PyObject ? ((PyObject) a[0]).getAttrOrNull(name)
                    : Py.bindAttr(Py.typeOf(a[0]).lookup(name), a[0]);
            if (v == null) {
                throw Py.attributeError("'" + Py.typeOf(a[0]).name + "' object has no attribute '" + name + "'");
            }
            return v;
        }));
        // The reduction protocol's defaults are written in Python, in copyreg,
        // which pickle and copy import; object only forwards to them.
        o.define("__reduce_ex__", PyBuiltin.fixed2("__reduce_ex__", (a0, a1) -> Py.call(Py.importFrom(Py.importModule("copyreg"), "_reduce_ex"), a0, a1)));
        o.define("__reduce__", PyBuiltin.fixed1("__reduce__", a0 -> Py.call(Py.importFrom(Py.importModule("copyreg"), "_reduce"), a0)));
        o.define("__getstate__", PyBuiltin.fixed1("__getstate__", a0 -> Py.call(Py.importFrom(Py.importModule("copyreg"), "_getstate"), a0)));
        o.define("__delattr__", PyBuiltin.fixed2("__delattr__", (a0, a1) -> {
            if (a0 instanceof PyInstance) {
                ((PyInstance) a0).delAttrDirect(Py.toStr(a1));
            } else if (a0 instanceof PyType) {
                ((PyType) a0).delAttrDirect(Py.toStr(a1));
            } else {
                Py.obj(a0).delAttr(Py.toStr(a1));
            }
            return Py.NONE;
        }));
        o.define("__repr__", PyBuiltin.fixed1("__repr__", a0 -> Py.str("<" + Py.typeOf(a0).fullName()
                + " object at 0x" + Integer.toHexString(System.identityHashCode(a0)) + ">")));
        o.define("__str__", PyBuiltin.fixed1("__str__", a0 -> Py.str(Py.toRepr(a0))));
        installExceptions();
        installFactories();
        TypeMethods.install();
        PyGenerator.install();
        ExceptionGroups.install();
        BuiltinSubclass.install();
        PyBytes.install();
        PyComplex.install();
        PyByteArray.install();
        PyMemoryView.install();
        names();
    }

    /// BaseException's own `__init__` and `__new__`: a type that has both
    /// builds an instance from a message directly (`PyType.plainException`).
    static Object BASE_EXCEPTION_INIT; //NOPMD MutableStaticState - set once, at install
    static Object BASE_EXCEPTION_NEW; //NOPMD MutableStaticState - set once, at install

    private static void installExceptions() {
        PyType b = Py.BASE_EXCEPTION;
        BASE_EXCEPTION_INIT = PyBuiltin.method(b, "__init__", a -> {
            Object[] rest = new Object[a.length - 1];
            System.arraycopy(a, 1, rest, 0, rest.length);
            if (a[0] instanceof PyInstance) {
                ((PyInstance) a[0]).setAttrDirect("args", new PyTuple(rest));
            }
            return Py.NONE;
        });
        b.define("__init__", BASE_EXCEPTION_INIT);
        // Keyword arguments are accepted and ignored, as CPython's are: they
        // are for a subclass's __init__, and args holds the positional ones.
        BASE_EXCEPTION_NEW = new PyStaticMethod(new PyBuiltin("__new__", (all, kw) -> {
            Object[] a = all;
            if (kw.length > 0) {
                a = new Object[all.length - kw.length];
                System.arraycopy(all, 0, a, 0, a.length);
            }
            if (a.length == 0 || !(a[0] instanceof PyType)) {
                throw Py.notATypeObject("BaseException", a);
            }
            PyType t = (PyType) a[0];
            if (t == Py.OS_ERROR && a.length >= 3 && Py.isInt(a[1])) { //NOPMD CompareObjectsWithEquals - identity is meant
                // OSError(errno, strerror) is the subclass for that errno.
                t = osErrorFor(Py.asLong(a[1]));
            }
            PyInstance e = t.newInstance();
            Object[] rest = new Object[a.length - 1];
            System.arraycopy(a, 1, rest, 0, rest.length);
            e.setAttrDirect("args", new PyTuple(rest));
            return e;
        }));
        b.define("__new__", BASE_EXCEPTION_NEW);
        b.define("__str__", PyBuiltin.fixed1("__str__", a0 -> {
            Object[] args = exceptionArgs(a0);
            if (args.length == 0) {
                return Py.EMPTY_STR;
            }
            if (args.length == 1) {
                if (Py.typeOf(a0).isSubtype(Py.KEY_ERROR)) {
                    return Py.str(Py.toRepr(args[0]));
                }
                return Py.str(Py.toStr(args[0]));
            }
            return Py.str(new PyTuple(args).repr());
        }));
        b.define("__repr__", PyBuiltin.fixed1("__repr__", a0 -> {
            Object[] args = exceptionArgs(a0);
            String inner = args.length == 1 ? Py.toRepr(args[0]) : Py.joinRepr("", args, args.length, "");
            return Py.str(Py.typeOf(a0).name + "(" + inner + ")");
        }));
        installOsError();
        installUnicodeError(Py.UNICODE_DECODE_ERROR, "decode");
        installUnicodeError(Py.UNICODE_ENCODE_ERROR, "encode");
        b.define("with_traceback", PyBuiltin.fixed1("with_traceback", a0 -> a0));
        b.define("__cause__", Py.NONE);
        b.define("__context__", Py.NONE);
        b.define("__suppress_context__", Py.FALSE);
        b.define("__traceback__", Py.NONE);
        Py.STOP_ITERATION.define("value", new PyProperty(PyBuiltin.fixed1("value", a0 -> {
            Object[] args = exceptionArgs(a0);
            return args.length == 0 ? Py.NONE : args[0];
        }), null, null));
        Py.SYSTEM_EXIT.define("code", new PyProperty(PyBuiltin.fixed1("code", a0 -> systemExitCode(a0)),
                null, null));
    }

    /// `SystemExit.code`: None without arguments, the argument with one, the
    /// tuple of them with more.
    static Object systemExitCode(Object exc) {
        Object[] args = exceptionArgs(exc);
        if (args.length == 0) {
            return Py.NONE;
        }
        return args.length == 1 ? args[0] : new PyTuple(args);
    }

    /// OSError(errno, strerror[, filename[, winerror[, filename2]]]) keeps
    /// its parts as attributes, and `args` is just (errno, strerror).
    /// The errno numbers POSIX systems share; the ones that differ between
    /// Linux and Darwin (the socket errors, EAGAIN) stay plain OSError.
    private static PyType osErrorFor(long errno) {
        switch ((int) errno) {
            case 1:
            case 13:
                return Py.PERMISSION_ERROR;
            case 2:
                return Py.FILE_NOT_FOUND_ERROR;
            case 3:
                return Py.PROCESS_LOOKUP_ERROR;
            case 4:
                return Py.INTERRUPTED_ERROR;
            case 10:
                return Py.CHILD_PROCESS_ERROR;
            case 17:
                return Py.FILE_EXISTS_ERROR;
            case 20:
                return Py.NOT_A_DIRECTORY_ERROR;
            case 21:
                return Py.IS_A_DIRECTORY_ERROR;
            default:
                return Py.OS_ERROR;
        }
    }

    private static void installOsError() {
        PyType t = Py.OS_ERROR;
        t.define("__init__", PyBuiltin.method(t, "__init__", a -> {
            if (!(a[0] instanceof PyInstance)) {
                return Py.NONE;
            }
            PyInstance e = (PyInstance) a[0];
            int n = a.length - 1;
            Object[] args = new Object[n];
            System.arraycopy(a, 1, args, 0, n);
            Object none = Py.NONE;
            e.setAttrDirect("errno", n >= 2 && n <= 5 ? a[1] : none);
            e.setAttrDirect("strerror", n >= 2 && n <= 5 ? a[2] : none);
            e.setAttrDirect("filename", n >= 3 && n <= 5 ? a[3] : none);
            e.setAttrDirect("filename2", n == 5 ? a[5] : none);
            if (n >= 3 && n <= 5) {
                args = new Object[] {a[1], a[2]};
            }
            e.setAttrDirect("args", new PyTuple(args));
            return Py.NONE;
        }));
        t.define("__str__", PyBuiltin.fixed1("__str__", a0 -> {
            if (a0 instanceof PyInstance) {
                PyInstance e = (PyInstance) a0;
                Object errno = orNone(e.own("errno"));
                Object strerror = orNone(e.own("strerror"));
                Object filename = orNone(e.own("filename"));
                Object filename2 = orNone(e.own("filename2"));
                String head = "[Errno " + Py.toStr(errno) + "] " + Py.toStr(strerror);
                if (filename != Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
                    head += ": " + Py.toRepr(filename);
                    if (filename2 != Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
                        head += " -> " + Py.toRepr(filename2);
                    }
                    return Py.str(head);
                }
                if (errno != Py.NONE && strerror != Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
                    return Py.str(head);
                }
            }
            return Py.call(Py.BASE_EXCEPTION.lookup("__str__"), a0);
        }));
    }

    /// UnicodeDecodeError(encoding, object, start, end, reason) and its
    /// encode twin keep their parts as attributes, which a decoder that
    /// retries past the bad bytes reads (`e.start`), and format the message
    /// from them.
    private static void installUnicodeError(PyType t, String verb) {
        t.define("__init__", PyBuiltin.method(t, "__init__", a -> {
            if (!(a[0] instanceof PyInstance)) {
                return Py.NONE;
            }
            PyInstance e = (PyInstance) a[0];
            int n = a.length - 1;
            Object[] args = new Object[n];
            System.arraycopy(a, 1, args, 0, n);
            if (n == 5) {
                e.setAttrDirect("encoding", a[1]);
                e.setAttrDirect("object", a[2]);
                e.setAttrDirect("start", a[3]);
                e.setAttrDirect("end", a[4]);
                e.setAttrDirect("reason", a[5]);
            }
            e.setAttrDirect("args", new PyTuple(args));
            return Py.NONE;
        }));
        t.define("__str__", PyBuiltin.fixed1("__str__", a0 -> {
            if (a0 instanceof PyInstance && ((PyInstance) a0).own("reason") != null) {
                PyInstance e = (PyInstance) a0;
                long start = Py.asLong(e.own("start"));
                long end = Py.asLong(e.own("end"));
                String head = "'" + Py.toStr(e.own("encoding")) + "' codec can't " + verb + " ";
                Object obj = e.own("object");
                if (end == start + 1) {
                    byte[] raw = PyBytes.like(obj);
                    if (raw == null) {
                        String text = Py.toStr(obj);
                        int cp = text.codePointAt(Character.offsetByCodePoints(text, 0, (int) start));
                        head += "character '" + Codecs.escape(cp) + "'";
                    } else {
                        String h = Integer.toHexString(raw[(int) start] & 0xff);
                        head += "byte 0x" + (h.length() < 2 ? "0" + h : h);
                    }
                    head += " in position " + start;
                } else {
                    head += (PyBytes.like(obj) == null ? "characters" : "bytes") + " in position " + start + "-" + (end - 1);
                }
                return Py.str(head + ": " + Py.toStr(e.own("reason")));
            }
            return Py.call(Py.BASE_EXCEPTION.lookup("__str__"), a0);
        }));
    }

    static Object[] exceptionArgs(Object e) {
        Object args = ((PyInstance) e).own("args");
        return args instanceof PyTuple ? ((PyTuple) args).arr() : Py.NO_ARGS;
    }

    private static void installFactories() {
        Py.METHOD_TYPE.factory = (t, args, kw) -> {
            if (args.length != 2 || kw.length != 0) {
                throw Py.typeError("method expected 2 arguments, got " + args.length);
            }
            if (!isCallable(args[0])) {
                throw Py.typeError("first argument must be callable");
            }
            if (args[1] == Py.NONE) {
                throw Py.typeError("instance must not be None");
            }
            return new PyMethod(args[1], args[0]);
        };
        Py.INT_TYPE.factory = (t, args, kw) -> {
            Args a = new Args("int", args, kw).check(2, "base");
            Object x = a.get(0, "x", null);
            Object base = a.get(1, "base", null);
            if (x == null) {
                return PyInt.of(0);
            }
            if (base != null) {
                return PyInt.parse(intText(x, true), (int) Py.asLong(base), x);
            }
            return toInt(x);
        };
        Py.INT_TYPE.unary = Builtins::toInt;
        Py.STR_TYPE.unary = x -> Py.str(Py.toStr(x));
        Py.FLOAT_TYPE.unary = Builtins::toFloat;
        Py.BOOL_TYPE.unary = x -> Py.bool(Py.isTrue(x));
        // One-argument construction of the exact builtin types runs without
        // an argument array; the factories below take every other call.
        Py.TUPLE_TYPE.unary = x -> x instanceof PyTuple ? x : new PyTuple(Py.toArray(x));
        Py.LIST_TYPE.unary = x -> {
            PyList l = new PyList();
            l.extend(x);
            return l;
        };
        Py.DICT_TYPE.unary = x -> {
            PyDict d = new PyDict();
            d.update(x);
            return d;
        };
        Py.SET_TYPE.unary = x -> PySet.of(x, false);
        Py.FROZENSET_TYPE.unary = x -> PySet.of(x, true);
        Py.TYPE_TYPE.unary = Py::typeOf;
        Py.INT_TYPE.binary = (x, base) -> PyInt.parse(intText(x, true), (int) Py.asLong(base), x);
        Py.STR_TYPE.binary = (x, enc) -> {
            if (!(x instanceof PyBytes)) {
                throw Py.typeError("decoding to str: need a bytes-like object, " + Py.typeOf(x).name + " found");
            }
            return Py.str(Codecs.decodeKeep(((PyBytes) x).value, Py.toStr(enc), "strict"));
        };
        Py.RANGE_TYPE.unary = x -> new PyRange(0, Py.index(x), 1);
        Py.BOOL_TYPE.factory = (t, args, kw) -> Py.bool(args.length > 0 && Py.isTrue(args[0]));
        Py.FLOAT_TYPE.factory = (t, args, kw) -> args.length == 0 ? Py.ofFloat(0) : toFloat(args[0]);
        Py.STR_TYPE.factory = (t, args, kw) -> {
            Object[] p = Args.bind("str", args, kw, new String[] {"object", "encoding", "errors"},
                    new Object[] {Py.EMPTY_STR, ABSENT, ABSENT});
            if (p[1] == ABSENT && p[2] == ABSENT) {
                return Py.str(Py.toStr(p[0]));
            }
            if (!(p[0] instanceof PyBytes)) {
                throw Py.typeError("decoding to str: need a bytes-like object, " + Py.typeOf(p[0]).name + " found");
            }
            return Py.str(Codecs.decodeKeep(((PyBytes) p[0]).value, p[1] == ABSENT ? "utf-8" : Py.toStr(p[1]),
                    p[2] == ABSENT ? "strict" : Py.toStr(p[2])));
        };
        Py.LIST_TYPE.factory = (t, args, kw) -> {
            PyList l = new PyList();
            if (args.length > 0) {
                l.extend(args[0]);
            }
            return l;
        };
        Py.TUPLE_TYPE.factory = (t, args, kw) -> args.length == 0 ? PyTuple.EMPTY
                : args[0] instanceof PyTuple ? args[0] : new PyTuple(Py.toArray(args[0]));
        Py.DICT_TYPE.factory = (t, args, kw) -> {
            PyDict d = new PyDict();
            int npos = args.length - kw.length;
            if (npos > 0) {
                d.update(args[0]);
            }
            for (int i = 0; i < kw.length; i++) {
                d.setItem(Py.str(kw[i]), args[npos + i]);
            }
            return d;
        };
        Py.SET_TYPE.factory = (t, args, kw) -> args.length == 0 ? new PySet() : PySet.of(args[0], false);
        Py.FROZENSET_TYPE.factory = (t, args, kw) -> args.length == 0 ? new PySet(true) : PySet.of(args[0], true);
        Py.RANGE_TYPE.factory = (t, args, kw) -> {
            if (args.length == 1) {
                return new PyRange(0, Py.index(args[0]), 1);
            }
            if (args.length == 2) {
                return new PyRange(Py.index(args[0]), Py.index(args[1]), 1);
            }
            if (args.length == 3) {
                return new PyRange(Py.index(args[0]), Py.index(args[1]), Py.index(args[2]));
            }
            throw Py.typeError("range expected at most 3 arguments, got " + args.length);
        };
        Py.SLICE_TYPE.factory = (t, args, kw) -> {
            if (args.length == 1) {
                return new PySlice(null, args[0], null);
            }
            return new PySlice(args[0], args[1], args.length > 2 ? args[2] : null);
        };
        Py.TYPE_TYPE.factory = (t, args, kw) -> {
            if (args.length == 1 && kw.length == 0) {
                return Py.typeOf(args[0]);
            }
            if (args.length - kw.length != 3) {
                throw Py.typeError("type() takes 1 or 3 arguments");
            }
            Object[] bs = Py.toArray(args[1]);
            PyType[] bases = new PyType[bs.length];
            for (int i = 0; i < bs.length; i++) {
                if (!(bs[i] instanceof PyType)) {
                    throw Py.typeError("bases must be types");
                }
                bases[i] = (PyType) bs[i];
            }
            PyType w = PyType.winner(Py.TYPE_TYPE, bases);
            if (w != Py.TYPE_TYPE) { //NOPMD CompareObjectsWithEquals - identity is meant
                return w.call(args, kw);
            }
            return PyType.typeNew(Py.prepend(Py.TYPE_TYPE, args), kw);
        };
        Py.TYPE_TYPE.define("__new__", new PyStaticMethod(new PyBuiltin("__new__", PyType::typeNew)));
        Py.TYPE_TYPE.define("__call__", PyBuiltin.methodKw(Py.TYPE_TYPE, "__call__", (args, kw) -> {
            Object[] rest = new Object[args.length - 1];
            System.arraycopy(args, 1, rest, 0, rest.length);
            return ((PyType) args[0]).construct(rest, kw);
        }));
        Py.OBJECT_TYPE.define("__init_subclass__", new PyClassMethod(new PyBuiltin("__init_subclass__", (args, kw) -> {
            if (kw.length > 0) {
                String owner = args.length > 0 && args[0] instanceof PyType ? ((PyType) args[0]).name + "." : "";
                throw Py.typeError(owner + "__init_subclass__() takes no keyword arguments");
            }
            return Py.NONE;
        })));
        Py.PROPERTY_TYPE.factory = (t, args, kw) -> {
            Args a = new Args("property", args, kw).check(4, "fget", "fset", "fdel", "doc");
            return new PyProperty(a.get(0, "fget", null), a.get(1, "fset", null), a.get(2, "fdel", null));
        };
        // Callables expose __call__, so `type(f).__dict__` answers the way
        // collections.abc.Callable's check reads it.
        PyType[] callables = {Py.FUNCTION_TYPE, Py.BUILTIN_TYPE, Py.METHOD_TYPE};
        for (PyType callable : callables) {
            callable.define("__call__", new PyBuiltin("__call__", (args, kw) -> {
                Object[] rest = new Object[args.length - 1];
                System.arraycopy(args, 1, rest, 0, rest.length);
                return Py.obj(args[0]).call(rest, kw);
            }));
        }
        // The descriptor protocol, spelled out for code that asks for it by
        // name (enum and dataclasses tell members from methods this way).
        Py.PROPERTY_TYPE.define("__get__", PyBuiltin.positional("__get__", a -> {
            PyProperty p = property(a[0]);
            return a.length < 2 || a[1] == Py.NONE ? a[0] : p.get(a[1]);
        }));
        Py.PROPERTY_TYPE.define("__set__", PyBuiltin.fixed3("__set__", (a0, a1, a2) -> {
            property(a0).set(a1, a2);
            return Py.NONE;
        }));
        Py.PROPERTY_TYPE.define("__delete__", PyBuiltin.fixed2("__delete__", (a0, a1) -> {
            property(a0).delete(a1);
            return Py.NONE;
        }));
        // On the type rather than only on PyProperty, so an instance of a
        // property subclass has them too; a copy keeps the receiver's class.
        Py.PROPERTY_TYPE.define("getter", PyBuiltin.fixed2("getter", (a0, a1) -> {
            PyProperty p = property(a0);
            return propertyCopy(a0, a1, p.fset, p.fdel);
        }));
        Py.PROPERTY_TYPE.define("setter", PyBuiltin.fixed2("setter", (a0, a1) -> {
            PyProperty p = property(a0);
            return propertyCopy(a0, p.fget, a1, p.fdel);
        }));
        Py.PROPERTY_TYPE.define("deleter", PyBuiltin.fixed2("deleter", (a0, a1) -> {
            PyProperty p = property(a0);
            return propertyCopy(a0, p.fget, p.fset, a1);
        }));
        String[] parts = {"fget", "fset", "fdel"};
        for (int i = 0; i < parts.length; i++) {
            final int which = i;
            Py.PROPERTY_TYPE.define(parts[i], new PyProperty(PyBuiltin.positional(parts[i], a -> {
                PyProperty p = property(a[0]);
                Object v = which == 0 ? p.fget : which == 1 ? p.fset : p.fdel;
                return v == null ? Py.NONE : v;
            }), null, null));
        }
        PyType[] binders = {Py.FUNCTION_TYPE, Py.CLASSMETHOD_TYPE, Py.STATICMETHOD_TYPE};
        for (PyType binder : binders) {
            final PyType bt = binder;
            bt.define("__get__", PyBuiltin.positional("__get__", a -> {
                Object inst = a.length > 1 ? a[1] : Py.NONE;
                if (inst == Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
                    if (bt == Py.FUNCTION_TYPE) { //NOPMD CompareObjectsWithEquals - identity is meant
                        return a[0];
                    }
                    inst = a.length > 2 ? a[2] : Py.NONE;
                    if (inst == Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
                        return a[0];
                    }
                }
                return Py.bindAttr(a[0], inst);
            }));
        }
        Py.CLASSMETHOD_TYPE.factory = (t, args, kw) -> new PyClassMethod(args[0]);
        Py.STATICMETHOD_TYPE.factory = (t, args, kw) -> new PyStaticMethod(args[0]);
    }

    /// `type(self)(fget, fset, fdel)`: what getter, setter and deleter give.
    private static Object propertyCopy(Object self, Object fget, Object fset, Object fdel) {
        if (self instanceof PyProperty) {
            return new PyProperty(fget, fset, fdel);
        }
        return Py.call(Py.typeOf(self), fget == null ? Py.NONE : fget, fset == null ? Py.NONE : fset,
                fdel == null ? Py.NONE : fdel);
    }

    private static PyProperty property(Object o) {
        if (o instanceof PyInstance && ((PyInstance) o).baseValue() instanceof PyProperty) {
            // An instance of a property subclass.
            return (PyProperty) ((PyInstance) o).baseValue();
        }
        if (!(o instanceof PyProperty)) {
            throw Py.typeError("descriptor requires a 'property' object but received a '" + Py.typeOf(o).name + "'");
        }
        return (PyProperty) o;
    }

    private static void names() {
        PyType[] types = {Py.OBJECT_TYPE, Py.TYPE_TYPE, Py.INT_TYPE, Py.BOOL_TYPE, Py.FLOAT_TYPE, Py.COMPLEX_TYPE, Py.STR_TYPE, Py.BYTES_TYPE,
            Py.BYTEARRAY_TYPE, Py.MEMORYVIEW_TYPE,
            Py.LIST_TYPE, Py.TUPLE_TYPE, Py.DICT_TYPE, Py.SET_TYPE, Py.FROZENSET_TYPE, Py.RANGE_TYPE,
            Py.SLICE_TYPE, Py.PROPERTY_TYPE, Py.CLASSMETHOD_TYPE, Py.STATICMETHOD_TYPE,
            Py.BASE_EXCEPTION, Py.SYSTEM_EXIT, Py.KEYBOARD_INTERRUPT, Py.GENERATOR_EXIT, Py.EXCEPTION,
            Py.STOP_ITERATION, Py.ARITHMETIC_ERROR, Py.ZERO_DIVISION_ERROR, Py.OVERFLOW_ERROR,
            Py.ASSERTION_ERROR, Py.ATTRIBUTE_ERROR, Py.LOOKUP_ERROR, Py.INDEX_ERROR, Py.KEY_ERROR,
            Py.NAME_ERROR, Py.UNBOUND_LOCAL_ERROR, Py.RUNTIME_ERROR, Py.NOT_IMPLEMENTED_ERROR,
            Py.RECURSION_ERROR, Py.TYPE_ERROR, Py.VALUE_ERROR, Py.UNICODE_ERROR, Py.IMPORT_ERROR,
            Py.MODULE_NOT_FOUND_ERROR, Py.OS_ERROR, Py.FILE_NOT_FOUND_ERROR, Py.MEMORY_ERROR};
        for (PyType e : types) {
            NAMES.put(e.name, e);
        }
        for (PyType t : Py.EXCEPTION_TYPES) {
            NAMES.put(t.name, t);
        }
        // What the transpiler rewrites a `match` case into (see PyMatch).
        NAMES.put("__cn1_match__", PyBuiltin.fixed2("__cn1_match__", (a0, a1) -> PyMatch.match(a0, a1)));
        // What the transpiler rewrites `try: x = next(it) except
        // StopIteration:` into: no exception is raised when `next` is the
        // builtin, and one a shadowing `next` raises is caught here.
        NAMES.put("__cn1_stop__", NEXT_STOP);
        NAMES.put("__cn1_next_or_stop__", PyBuiltin.fixed2("__cn1_next_or_stop__", Builtins::nextOrStop));
        ExceptionGroups.names(NAMES);
        // open() is io.open, written in Python; the transpiler bundles `io`
        // into any program that mentions open.
        NAMES.put("open", new PyBuiltin("open", (args, kw) ->
                Py.obj(PyModule.load("io").getAttr("open")).call(args, kw)));
        NAMES.put("EnvironmentError", Py.OS_ERROR);
        NAMES.put("IOError", Py.OS_ERROR);
        NAMES.put("None", Py.NONE);
        NAMES.put("True", Py.TRUE);
        NAMES.put("False", Py.FALSE);
        NAMES.put("NotImplemented", Py.NOT_IMPLEMENTED);
        NAMES.put("Ellipsis", Py.ELLIPSIS);
        // True, as under CPython without -O: assert statements run.
        NAMES.put("__debug__", Py.TRUE);
        Object[] fns = {PRINT, LEN, REPR, ASCII, HASH, ID, ABS, CALLABLE, ITER, NEXT, ORD, CHR, HEX, OCT, BIN,
            FORMAT, DIVMOD, POW, ROUND, ISINSTANCE, ISSUBCLASS, GETATTR, SETATTR, HASATTR, DELATTR, VARS, DIR,
            SUM, MIN, MAX, ANY, ALL, SORTED, REVERSED, ENUMERATE, ZIP, MAP, FILTER, SUPER, INPUT, AITER, ANEXT,
            CN1_REMOVED, CN1_REPLACED};
        for (Object fn : fns) {
            NAMES.put(((PyBuiltin) fn).name, fn);
        }
        NAMES.put("EnvironmentError", Py.OS_ERROR);
        NAMES.put("IOError", Py.OS_ERROR);
    }

    // ---- implementations -------------------------------------------------

    private static Object one(String fn, Object[] a) {
        if (a.length != 1) {
            throw Py.typeError(fn + "() takes exactly one argument (" + a.length + " given)");
        }
        return a[0];
    }

    static Object toInt(Object x) {
        if (x instanceof PyBool) {
            return PyInt.of(((PyBool) x).value);
        }
        if (Py.isInt(x)) {
            return x;
        }
        if (Py.isFloat(x)) {
            double d = Py.asDouble(x);
            if (Double.isNaN(d)) {
                throw Py.valueError("cannot convert float NaN to integer");
            }
            if (Double.isInfinite(d)) {
                throw Py.overflowError("cannot convert float infinity to integer");
            }
            if (d > -9.2e18 && d < 9.2e18) {
                return PyInt.of((long) d);
            }
            return Py.mul(PyInt.parse(Formatting.fixed(Math.abs(d), 0), 10), PyInt.of(d < 0 ? -1 : 1));
        }
        if (x instanceof String || x instanceof PyBytes || x instanceof PyByteArray) {
            return PyInt.parse(intText(x, false), 10, x);
        }
        Object m = Py.typeOf(x).lookup("__int__");
        if (m == null) {
            m = Py.typeOf(x).lookup("__index__");
        }
        if (m != null) {
            return Py.obj(m).call1(x);
        }
        Object text = textBase(x);
        if (text != null) {
            return toInt(text);
        }
        throw Py.typeError("int() argument must be a string, a bytes-like object or a real number, not '"
                + Py.typeOf(x).name + "'");
    }

    /// The str, bytes or bytearray an instance of a subclass of one of them
    /// holds, which int(), float() and complex() parse as they parse the
    /// base value; null for anything else.
    static Object textBase(Object x) {
        if (x instanceof PyInstance) {
            Object b = ((PyInstance) x).baseValue();
            if (b instanceof String || b instanceof PyStr || b instanceof PyBytes || b instanceof PyByteArray) {
                return b;
            }
        }
        return null;
    }

    /// The text `int()` parses: a str, or the ASCII of a bytes-like value.
    private static String intText(Object value, boolean explicitBase) {
        Object text = textBase(value);
        Object x = text != null ? text : value;
        if (x instanceof String) {
            return (String) x;
        }
        if (x instanceof PyStr) {
            return ((PyStr) x).value;
        }
        byte[] b = x instanceof PyBytes || x instanceof PyByteArray ? PyBytes.like(x) : null;
        if (b == null) {
            if (explicitBase) {
                throw Py.typeError("int() can't convert non-string with explicit base");
            }
            throw Py.typeError("int() argument must be a string, a bytes-like object or a real number, not '"
                    + Py.typeOf(x).name + "'");
        }
        return Codecs.latin1(b, 0, b.length);
    }

    static Object toFloat(Object x) {
        if (Py.isFloat(x)) {
            return x;
        }
        if (Py.isInt(x)) {
            return Py.ofFloat(Py.asDouble(x));
        }
        Object text = textBase(x);
        if (text != null && Py.typeOf(x).lookup("__float__") == null) {
            return toFloat(text);
        }
        if (x instanceof String) {
            String raw = ((String) x).trim();
            String s = raw.replace("_", "");
            String l = TypeMethods.asciiLower(s);
            if ("nan".equals(l) || "+nan".equals(l) || "-nan".equals(l)) {
                return Py.ofFloat(Double.NaN);
            }
            if ("inf".equals(l) || "+inf".equals(l) || "infinity".equals(l) || "+infinity".equals(l)) {
                return Py.ofFloat(Double.POSITIVE_INFINITY);
            }
            if ("-inf".equals(l) || "-infinity".equals(l)) {
                return Py.ofFloat(Double.NEGATIVE_INFINITY);
            }
            // Python's grammar, checked here: a device's parseDouble may
            // accept more than the JDK's ("1+" parsed as 1.0 on ParparVM).
            if (decimalLiteral(raw)) {
                try {
                    return Py.ofFloat(Double.parseDouble(s));
                } catch (NumberFormatException e) {
                    // reported below with Python's message
                }
            }
            throw Py.valueError("could not convert string to float: " + Py.toRepr(x));
        }
        byte[] b = x instanceof PyStr ? null : PyBytes.like(x);
        if (b != null) {
            // float(b"1.5") parses the bytes as ASCII text.
            try {
                return toFloat(Codecs.latin1(b, 0, b.length));
            } catch (PyException e) {
                throw Py.valueError("could not convert string to float: " + Py.toRepr(x)); //NOPMD PreserveStackTrace - CPython's error has no cause
            }
        }
        return Py.ofFloat(Py.asDouble(x));
    }

    /// `[sign] (digits [. [digits]] | . digits) [e [sign] digits]`, where
    /// digits may hold single underscores between digits.
    static boolean decimalLiteral(String s) {
        int n = s.length();
        int i = 0;
        if (i < n && (s.charAt(i) == '+' || s.charAt(i) == '-')) {
            i++;
        }
        int d = digits(s, i);
        boolean any = d > i;
        i = d;
        if (i < n && s.charAt(i) == '.') {
            int f = digits(s, i + 1);
            any |= f > i + 1;
            i = f;
        }
        if (!any) {
            return false;
        }
        if (i < n && (s.charAt(i) == 'e' || s.charAt(i) == 'E')) {
            i++;
            if (i < n && (s.charAt(i) == '+' || s.charAt(i) == '-')) {
                i++;
            }
            int e = digits(s, i);
            if (e <= i) {
                return false;
            }
            i = e;
        }
        return i == n;
    }

    /// The end of a run of digits starting at `i` (`i` itself when there is
    /// none). An underscore not between two digits ends the run, and so is
    /// left over for the caller to reject.
    private static int digits(String s, int i) {
        int j = i;
        while (j < s.length()) {
            char c = s.charAt(j);
            if (c >= '0' && c <= '9') {
                j++;
            } else if (c == '_' && j > i && j + 1 < s.length() && s.charAt(j + 1) >= '0' && s.charAt(j + 1) <= '9') {
                j++;
            } else {
                break;
            }
        }
        return j;
    }

    private static Object abs(Object x) {
        if (x instanceof PyComplex) {
            return Py.ofFloat(PyComplex.abs((PyComplex) x));
        }
        if (Py.isFloat(x)) {
            return Py.ofFloat(Math.abs(Py.asDouble(x)));
        }
        if (Py.isInt(x)) {
            PyInt i = Py.intView(x);
            return i.isTrue() && Py.ltBool(i, PyInt.of(0)) ? i.neg() : PyInt.view(0).add(i);
        }
        Object m = Py.typeOf(x).lookup("__abs__");
        if (m == null) {
            throw Py.typeError("bad operand type for abs(): '" + Py.typeOf(x).name + "'");
        }
        return Py.obj(m).call1(x);
    }

    public static boolean isCallable(Object x) {
        // A Java method read off an object or class (`graph.fitToView`) is
        // callable too, and so stands for a Runnable or any other functional
        // interface a Java parameter takes (JavaBridge.isFunction).
        return x instanceof PyFunction || x instanceof PyBuiltin || x instanceof PyMethod || x instanceof PyType
                || x instanceof PyJavaMethod
                || x instanceof PyStaticMethod || x instanceof PyInstance && Py.typeOf(x).lookup("__call__") != null;
    }

    private static Object iter(Object[] a) {
        if (a.length == 2) {
            final Object f = a[0];
            final Object sentinel = a[1];
            return new PyJavaIter(() -> {
                Object v = Py.obj(f).call(Py.NO_ARGS, Py.NO_KW);
                return Py.eqBool(v, sentinel) ? null : v;
            });
        }
        return Py.iter(one("iter", a));
    }

    private static Object next(Object[] a) {
        return next(a[0], a.length > 1 ? a[1] : null, a.length > 1);
    }

    private static Object next(Object it, Object fallback, boolean hasFallback) {
        Object v = Py.next(it);
        if (v == null) {
            if (hasFallback) {
                return fallback;
            }
            throw exhausted(it);
        }
        return v;
    }

    /// The marker `__cn1_next_or_stop__` answers for an exhausted iterator.
    static final Object NEXT_STOP = new PyObject() {
        @Override
        public PyType type() {
            return Py.OBJECT_TYPE;
        }
    };

    /// `__cn1_next_or_stop__(f, it)`, which the desugared
    /// `try: x = next(it) except StopIteration:` calls; compiled code calls
    /// it directly, as the name cannot be rebound.
    public static Object nextOrStop(Object f, Object it) {
        if (f == NEXT) {
            Object v = Py.next(it);
            return v == null ? NEXT_STOP : v;
        }
        try {
            return Py.call(f, it);
        } catch (PyException e) {
            if (e.matches(Py.STOP_ITERATION)) {
                return NEXT_STOP;
            }
            throw e;
        }
    }

    /// The StopIteration `next(it)` raises once `it` is exhausted.
    static PyException exhausted(Object it) {
        if (it instanceof PyGenerator) {
            // A finished generator's StopIteration carries its return value.
            return PyGenerator.stopIteration(((PyGenerator) it).returned());
        }
        return new PyException(Py.STOP_ITERATION.call(Py.NO_ARGS, Py.NO_KW));
    }

    static Object ord(Object x) {
        if (x instanceof String) {
            // One code point is one char, or a surrogate pair: no count of
            // the whole string for what is nearly always one char.
            String s = (String) x;
            int n = s.length();
            if (n == 1) {
                return PyInt.of(s.charAt(0));
            }
            if (n == 2 && Character.isHighSurrogate(s.charAt(0)) && Character.isLowSurrogate(s.charAt(1))) {
                return PyInt.of(Character.toCodePoint(s.charAt(0), s.charAt(1)));
            }
        }
        if (!(x instanceof String) || PyStr.codePoints((String) x) != 1) {
            throw Py.typeError("ord() expected a character, but string of length "
                    + (x instanceof String ? PyStr.codePoints((String) x) : 0) + " found");
        }
        return PyInt.of(((String) x).codePointAt(0));
    }

    private static String asciiOnly(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            int c = s.codePointAt(i);
            if (c > 0xffff) {
                i++;
            }
            if (c < 128) {
                sb.append((char) c);
            } else if (c < 256) {
                sb.append("\\x");
                PyStr.hex(sb, c, 2);
            } else if (c < 0x10000) {
                sb.append("\\u");
                PyStr.hex(sb, c, 4);
            } else {
                sb.append("\\U");
                PyStr.hex(sb, c, 8);
            }
        }
        return sb.toString();
    }

    private static Object pow(Object[] a) {
        if (a.length == 3 && a[2] != Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
            PyInt base = Py.intView(toInt(a[0]));
            PyInt exp = Py.intView(toInt(a[1]));
            PyInt mod = Py.intView(toInt(a[2]));
            com.codename1.util.BigInteger m = mod.toBig();
            if (exp.toBig().signum() < 0) {
                return PyInt.of(base.toBig().modInverse(m).modPow(exp.toBig().negate(), m));
            }
            com.codename1.util.BigInteger r = base.toBig().modPow(exp.toBig(), m.abs());
            if (m.signum() < 0 && r.signum() != 0) {
                r = r.add(m);
            }
            return PyInt.of(r);
        }
        return Py.pow(a[0], a[1]);
    }

    private static Object round(Args a) {
        return round(a.required(0, "number"), a.get(1, "ndigits", Py.NONE));
    }

    private static Object round(Object x, Object nd) {
        if (x instanceof PyInstance) {
            Object m = Py.typeOf(x).lookup("__round__");
            if (m != null) {
                return nd == Py.NONE ? Py.obj(m).call1(x) : Py.obj(m).call2(x, nd); //NOPMD CompareObjectsWithEquals - identity is meant
            }
        }
        if (Py.isInt(x)) {
            if (nd == Py.NONE || Py.asLong(nd) >= 0) { //NOPMD CompareObjectsWithEquals - identity is meant
                return PyInt.view(0).add(x);
            }
            Object p = PyInt.view(10).pow(PyInt.of(-Py.asLong(nd)));
            Object half = Py.floordiv(p, PyInt.of(2));
            Object q = Py.floordiv(x, p);
            Object r = Py.mod(x, p);
            if (Py.ltBool(half, r) || Py.eqBool(r, half) && Py.isTrue(Py.mod(q, PyInt.of(2)))) {
                q = Py.add(q, PyInt.of(1));
            }
            return Py.mul(q, p);
        }
        double d = Py.asDouble(x);
        if (nd == Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
            double r = Math.rint(d);
            return toInt(Py.ofFloat(r));
        }
        long n = Py.asLong(nd);
        if (Double.isNaN(d) || Double.isInfinite(d) || d == 0) {
            return Py.ofFloat(d);
        }
        if (n >= 0) {
            if (n > 300) {
                return Py.ofFloat(d);
            }
            String s = Formatting.fixed(Math.abs(d), (int) n);
            double r = Double.parseDouble(s);
            return Py.ofFloat(d < 0 ? -r : r);
        }
        double p = Math.pow(10, -n);
        double r = Math.rint(d / p) * p;
        return Py.ofFloat(r);
    }

    private static boolean issubclass(Object c, Object t) {
        if (!(c instanceof PyType)) {
            throw Py.typeError("issubclass() arg 1 must be a class");
        }
        if (t instanceof PyTuple) {
            Object[] items = ((PyTuple) t).arr();
            for (Object item : items) {
                if (issubclass(c, item)) {
                    return true;
                }
            }
            return false;
        }
        if (t instanceof PyJavaClass) {
            return ((PyJavaClass) t).isSubclass((PyType) c);
        }
        if (!(t instanceof PyType)) {
            Object check = Py.typeOf(t).lookup("__subclasscheck__");
            if (check == null) {
                throw Py.typeError("issubclass() arg 2 must be a class, a tuple of classes, or a union");
            }
            return Py.isTrue(Py.call(check, t, c));
        }
        return ((PyType) t).subclassCheck((PyType) c);
    }

    private static Object getattr(Object[] a) {
        if (a.length == 3) {
            return getattr3(a[0], a[1], a[2]);
        }
        return Py.obj(a[0]).getAttr(Py.toStr(a[1]));
    }

    private static Object getattr3(Object o, Object name, Object dflt) {
        try {
            Object v = Py.obj(o).getAttrOrNull(Py.toStr(name));
            return v != null ? v : dflt;
        } catch (PyException e) {
            if (e.matches(Py.ATTRIBUTE_ERROR)) {
                return dflt;
            }
            throw e;
        }
    }

    private static Object dir(Object o) {
        PyList l = new PyList();
        if (o instanceof PyModule) {
            // A module lists its namespace, never its type's attributes.
            Object it = ((PyModule) o).globals().iter();
            for (Object k = Py.next(it); k != null; k = Py.next(it)) {
                l.append(k);
            }
            l.sort(null, false);
            return l;
        }
        java.util.Set<String> seen = new java.util.HashSet<String>();
        if (o instanceof PyInstance) {
            seen.addAll(java.util.Arrays.asList(((PyInstance) o).attributeNames()));
        }
        PyType t = o instanceof PyType ? (PyType) o : Py.typeOf(o);
        for (int i = 0; i < t.mro.length; i++) {
            seen.addAll(t.mro[i].dict.keySet());
        }
        for (String s : seen) {
            l.append(Py.str(s));
        }
        l.sort(null, false);
        return l;
    }

    private static Object sum(Args a) {
        Object src = a.required(0, "iterable");
        if (src instanceof PyRange && a.get(1, "start", null) == null) {
            // The values of a range are known: add them as longs, no iterator and
            // no box per value. An overflow is left to the general loop below,
            // which promotes to a big int from a fresh iterator.
            PyRange r = (PyRange) src;
            long n = r.length();
            long acc = 0;
            long v = r.start;
            boolean ok = true;
            for (long i = 0; i < n; i++) {
                long t = acc + v;
                if (((acc ^ t) & (v ^ t)) < 0) {
                    ok = false;
                    break;
                }
                acc = t;
                v += r.step;
            }
            if (ok) {
                return PyInt.of(acc);
            }
        }
        Object it = Py.iter(src);
        Object acc = a.get(1, "start", PyInt.of(0));
        if (acc instanceof String) {
            throw Py.typeError("sum() can't sum strings [use ''.join(seq) instead]");
        }
        // Integer runs stay in a long; floats use Neumaier summation as CPython 3.12 does.
        long ia = 0;
        boolean intMode = Py.isInt(acc) && !Py.intView(acc).isBig() && !(acc instanceof PyBool);
        if (intMode) {
            ia = Py.intView(acc).value;
        }
        double fs = 0;
        double fc = 0;
        boolean floatMode = false;
        for (Object v = Py.next(it); v != null; v = Py.next(it)) {
            if (intMode) {
                // A small int is a Long; read it as one. intView builds a PyInt per
                // value above the cache, which was most of what sum(range(n)) did.
                if (v instanceof Long) {
                    long b = ((Long) v).longValue();
                    long r = ia + b;
                    if (((ia ^ r) & (b ^ r)) >= 0) {
                        ia = r;
                        continue;
                    }
                }
                acc = PyInt.of(ia);
                intMode = false;
                if (Py.isFloat(v)) {
                    floatMode = true;
                    fs = Py.asDouble(acc);
                    fc = 0;
                }
            }
            if (floatMode) {
                if (Py.isFloat(v) || Py.isInt(v)) {
                    double x = Py.asDouble(v);
                    double t = fs + x;
                    if (Math.abs(fs) >= Math.abs(x)) {
                        fc += (fs - t) + x;
                    } else {
                        fc += (x - t) + fs;
                    }
                    fs = t;
                    continue;
                }
                acc = Py.ofFloat(fs + fc);
                floatMode = false;
            }
            if (Py.isFloat(acc) && Py.isFloat(v) && !floatMode) {
                floatMode = true;
                fs = Py.asDouble(acc);
                fc = 0;
                double x = Py.asDouble(v);
                double t = fs + x;
                fc += Math.abs(fs) >= Math.abs(x) ? (fs - t) + x : (x - t) + fs;
                fs = t;
                continue;
            }
            acc = Py.add(acc, v);
        }
        if (intMode) {
            return PyInt.of(ia);
        }
        if (floatMode) {
            return Py.ofFloat(fs + fc);
        }
        return acc;
    }

    /// `min(iterable)` / `max(iterable)` with no key or default.
    private static Object minMax1(String fn, Object iterable, boolean min) {
        Object[] items = null;
        int n = 0;
        if (iterable instanceof PyTuple) {
            items = ((PyTuple) iterable).arr();
            n = items.length;
        } else if (iterable instanceof PyList) {
            PyList l = (PyList) iterable;
            if (l.floats == null && l.ints == null && l.bools == null) {
                items = l.items;
                n = l.size;
            }
        }
        if (items != null && n > 0) {
            // A tuple or list is read in place, and two floats or two ints
            // compared as such: pdfplumber's merge_bboxes takes min and max
            // of each column of a word's character boxes.
            Object best = items[0];
            for (int i = 1; i < n; i++) {
                Object v = items[i];
                if (min ? less(v, best) : less(best, v)) {
                    best = v;
                }
            }
            return best;
        }
        Object it = Py.iter(iterable);
        Object best = Py.next(it);
        if (best == null) {
            throw Py.valueError(fn + "() iterable argument is empty");
        }
        for (Object v = Py.next(it); v != null; v = Py.next(it)) {
            if (min ? Py.ltBool(v, best) : Py.ltBool(best, v)) {
                best = v;
            }
        }
        return best;
    }

    /// `a < b` as a bool, directly for two floats or two ints.
    private static boolean less(Object a, Object b) {
        if (a instanceof Double && b instanceof Double) {
            return ((Double) a).doubleValue() < ((Double) b).doubleValue();
        }
        if (a instanceof Long && b instanceof Long) {
            return ((Long) a).longValue() < ((Long) b).longValue();
        }
        return Py.ltBool(a, b);
    }

    private static Object minMax(String fn, Object[] args, String[] kw, boolean min) {
        if (kw.length == 0 && args.length >= 2) {
            // min(a, b, ...) with no key: a straight scan over the arguments,
            // with no argument parsing, tuple or iterator. pdfminer's
            // apply_matrix_rect calls it four times per rectangle.
            Object best = args[0];
            for (int i = 1; i < args.length; i++) {
                Object v = args[i];
                if (min ? less(v, best) : less(best, v)) {
                    best = v;
                }
            }
            return best;
        }
        Args a = new Args(fn, args, kw).check(Integer.MAX_VALUE, "key", "default");
        Object key = a.kw("key");
        if (key == Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
            key = null;
        }
        Object def = a.kw("default");
        Object it;
        if (a.npos == 1) {
            it = Py.iter(args[0]);
        } else {
            if (def != null) {
                throw Py.typeError("Cannot specify a default for " + fn + "() with multiple positional arguments");
            }
            it = new PyTuple(a.positional()).iter();
        }
        Object best = null;
        Object bestKey = null;
        if (it instanceof PyGenerator) {
            // Stepped under one handler (see PyList.extend).
            PyGenerator g = (PyGenerator) it;
            try {
                for (Object v = PyGenerator.loopNext(g); v != null; v = PyGenerator.loopNext(g)) {
                    Object k = key == null ? v : Py.obj(key).call1(v);
                    if (best == null || (min ? Py.ltBool(k, bestKey) : Py.ltBool(bestKey, k))) {
                        best = v;
                        bestKey = k;
                    }
                }
            } catch (Throwable e) {
                throw PyGenerator.loopEscape(g, e);
            }
        } else {
            for (Object v = Py.next(it); v != null; v = Py.next(it)) {
                Object k = key == null ? v : Py.obj(key).call1(v);
                if (best == null || (min ? Py.ltBool(k, bestKey) : Py.ltBool(bestKey, k))) {
                    best = v;
                    bestKey = k;
                }
            }
        }
        if (best == null) {
            if (def != null) {
                return def;
            }
            throw Py.valueError(fn + "() iterable argument is empty");
        }
        return best;
    }

    private static Object reversed(Object seq) {
        Object m = Py.typeOf(seq).lookup("__reversed__");
        if (m != null) {
            return Py.obj(m).call1(seq);
        }
        if (seq instanceof PyInstance && ((PyInstance) seq).baseValue() != null) {
            // A subclass of a built-in reverses as its built-in value does.
            Object base = ((PyInstance) seq).baseValue();
            if (base instanceof PyDict || base instanceof PyList || base instanceof PyTuple) {
                return reversed(base);
            }
        }
        if (seq instanceof PyDict) {
            Object[] keys = ((PyDict) seq).keyArray();
            return reversedArray(keys);
        }
        if (seq instanceof PyList || seq instanceof PyTuple) {
            return reversedArray(Py.toArray(seq));
        }
        final Object s = seq;
        final int[] i = {Py.len(seq)};
        return new PyJavaIter(() -> i[0] <= 0 ? null : Py.obj(s).getItem(PyInt.of(--i[0])));
    }

    private static Object reversedArray(final Object[] items) {
        final int[] i = {items.length};
        return new PyJavaIter(() -> i[0] <= 0 ? null : items[--i[0]]);
    }

    /// An attribute an instance does not have, read as `None`.
    private static Object orNone(Object o) {
        return o == null ? Py.NONE : o;
    }

}
