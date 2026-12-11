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

/// What the typed code the transpiler generates for a closed program calls.
///
/// In such code a value whose type the whole-program inference proved is
/// held unboxed: a float as a `double`, a bool as a `boolean`, an instance
/// of a compiled class as that Java class, with None as Java null. These
/// helpers convert at the edges with the generic code, and implement the
/// operations whose Python meaning is not the Java one. A conversion that
/// finds a value of another type means the inference was wrong; it raises
/// rather than letting a cast that is not checked on every port go through.
public final class Typed {
    /// A `while True` test javac cannot see as a constant: generated code
    /// after such a loop must not be "unreachable" to it.
    public static boolean yes = true;

    private Typed() {
    }

    /// The receiver of an attribute access, which raises for None.
    public static <T> T nz(T o, String attr) {
        if (o == null) {
            throw Py.attributeError("'NoneType' object has no attribute '" + attr + "'");
        }
        return o;
    }

    /// The failing half of an inline None check on reaching `attr`.
    public static <T> T nzf(String attr) {
        throw Py.attributeError("'NoneType' object has no attribute '" + attr + "'");
    }

    /// Subscripting None.
    public static PyList nzl(PyList l) {
        if (l == null) {
            throw Py.typeError("'NoneType' object is not subscriptable");
        }
        return l;
    }

    /// `o`, a new instance of a compiled class extending the builtin `t`,
    /// given what `t.__new__` makes of the constructor's arguments: their
    /// value, or for a mutable builtin an empty one when the class has an
    /// `__init__` of its own to fill it (see `PyType.newInstance`).
    public static <T extends PyInstance> T withBase(T o, PyType t, boolean ownInit, Object... args) {
        o.setBase(t.factory.create(t, BuiltinSubclass.mutable(t) && ownInit ? Py.NO_ARGS : args, Py.NO_KW));
        return o;
    }

    /// Whether `o` is one of `types`, and has its compiled layout.
    public static boolean laidOut(Object o, PyType... types) {
        for (PyType t : types) {
            if (o == t) { //NOPMD CompareObjectsWithEquals - identity is meant
                return t.hasLayout();
            }
        }
        return false;
    }

    public static Object box(Object o) {
        return o == null ? Py.NONE : o;
    }

    public static PyException mismatch(Object o) {
        // Reached when a value arrives by a path the compiler could not
        // see by name -- a computed setattr, a write through __dict__, a
        // method found with a computed getattr -- and is not of the type
        // every path it did see gives. Raised where the value is read.
        return Py.typeError("a value of type '" + Py.typeOf(o).name
                + "' reached compiled code through a computed attribute name, where every named use holds another type");
    }

    public static boolean asBool(Object o) {
        if (o == Py.TRUE) { //NOPMD CompareObjectsWithEquals - identity is meant
            return true;
        }
        if (o == Py.FALSE) { //NOPMD CompareObjectsWithEquals - identity is meant
            return false;
        }
        throw mismatch(o);
    }

    /// An int the compiler proved fits in 64 bits, as a `long`. Ints in
    /// that range are always held as a `Long`.
    public static long toLong(Object o) {
        if (o instanceof Long) {
            return ((Long) o).longValue();
        }
        if (o instanceof Boolean) {
            return ((Boolean) o).booleanValue() ? 1L : 0L;
        }
        throw mismatch(o);
    }

    private static final String[] CHARS = new String[256];

    /// The one-character string of code point `cp`, as iterating a string
    /// yields it: shared below 256, so a loop over Latin-1 text allocates
    /// nothing.
    public static String ch(int cp) {
        if (cp < 256) {
            String s = CHARS[cp];
            if (s == null) {
                // Through the copying constructor, which stores a char under
                // 256 as Latin-1 on ParparVM; String.valueOf(char) keeps the
                // char[] it makes, so every one-char str would be UTF-16 and
                // miss the VM's Latin-1 paths (join, codePointCount, hashing).
                s = new String(new char[] {(char) cp}, 0, 1);
                CHARS[cp] = s;
            }
            return s;
        }
        return new String(Character.toChars(cp));
    }

    /// `len(s)`: code points, which Java's UTF-16 length overcounts by one
    /// per surrogate pair.
    public static long slen(String s) {
        PyStr.Count last = PyStr.lastCount;
        if (last != null && last.s == s) { //NOPMD CompareObjectsWithEquals - identity is meant
            return s.length() - last.n;
        }
        // codePointCount counts a lone surrogate as one, as Python does, and
        // on ParparVM answers a Latin-1 string without reading it; a wide
        // string a decoder made has its count in PyStr's cache.
        int pairs = PyStr.cachedSurrogates(s);
        return pairs >= 0 ? s.length() - pairs : s.codePointCount(0, s.length());
    }

    /// Int `o` modulo 2^64: its low 64 bits, as two's complement keeps them.
    public static long low64(Object o) {
        if (o instanceof PyInt) {
            return ((PyInt) o).toBig().longValue();
        }
        return toLong(o);
    }

    /// The ints typed functions returned in place of their `long` results
    /// (a big int, a bool, or a `Long.MIN_VALUE`, the marker itself), last
    /// returned on top. A stack rather than one slot so a caller may hold a
    /// result as its bare marker while it makes further calls, and take
    /// the object only on the slow path, in a method of its own: a ParparVM
    /// method with an object local pays for a stack frame on every call,
    /// the fast path included. Each marker is taken exactly once, the last
    /// first.
    private static final class Returned {
        Object[] items = new Object[8];
        int size;
    }

    /// Each thread's own stack, looked up only when the GIL changes hands.
    private static final ThreadLocal<Returned> RETURNED = new ThreadLocal<Returned>();

    /// The stack of the thread that holds the GIL. One thread runs Python at
    /// a time, so the stack is a static that [Gil] points at the new owner's
    /// as it takes the lock: a `try` and a big-int return were each a
    /// ThreadLocal lookup, which was a tenth of a loop that catches. Code that
    /// runs Python without ever taking the lock shares the first stack, which
    /// is right for the one thread such a program has.
    private static Returned current = new Returned();

    /// Points [#current] at the calling thread's stack: [Gil] calls it on
    /// every acquisition, while it holds the lock.
    static void adoptThread() {
        Returned r = RETURNED.get();
        if (r == null) {
            r = current.size == 0 && !adopted ? current : new Returned();
            adopted = true;
            RETURNED.set(r);
        }
        current = r;
    }

    /// Whether some thread has claimed the initial stack as its own.
    private static boolean adopted;

    private static Returned returned() {
        return current;
    }

    /// Returns int `o` from a typed function whose result is a `long`: the
    /// marker, with `o` left for the caller's `take`.
    public static long retBig(Object o) {
        Returned r = returned();
        if (r.size == r.items.length) {
            Object[] n = new Object[r.size * 2];
            System.arraycopy(r.items, 0, n, 0, r.size);
            r.items = n;
        }
        r.items[r.size++] = o;
        return Long.MIN_VALUE;
    }

    /// `retBig` for an int that may be a `Long` that fits.
    public static long retObj(Object o) {
        if (o instanceof Long) {
            long v = ((Long) o).longValue();
            if (v != Long.MIN_VALUE) {
                return v;
            }
        }
        return retBig(o);
    }

    /// The int behind the last `Long.MIN_VALUE` a typed function returned.
    public static Object take() {
        Returned r = returned();
        Object o = r.items[--r.size];
        r.items[r.size] = null;
        return o;
    }

    /// How many results are waiting to be taken: kept at the start of a
    /// `try`, for `untake`.
    public static int taken() {
        return current.size;
    }

    /// Drops the results an exception left untaken, back to `mark`: one
    /// raised between a call returning a marker and its caller taking it.
    public static void untake(int mark) {
        Returned r = current;
        while (r.size > mark) {
            r.items[--r.size] = null;
        }
    }

    /// A typed function's `long` result as an object.
    public static Object unret(long v) {
        return v != Long.MIN_VALUE ? Long.valueOf(v) : take();
    }

    public static double asFloat(Object o) {
        if (o instanceof Double) {
            return ((Double) o).doubleValue();
        }
        throw mismatch(o);
    }


    public static String asStr(Object o) {
        if (o instanceof String) {
            return (String) o;
        }
        if (o == Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
            return null;
        }
        throw mismatch(o);
    }

    public static PyList asList(Object o) {
        if (o instanceof PyList) {
            return (PyList) o;
        }
        if (o == Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
            return null;
        }
        throw mismatch(o);
    }

    /// `float(i)` of an int.
    public static double toFloat(Object i) {
        if (i instanceof Long) {
            return ((Long) i).longValue();
        }
        return Py.asDouble(i);
    }

    /// A range bound, which must fit a Java long here.
    public static long bound(Object i) {
        if (i instanceof Long) {
            return ((Long) i).longValue();
        }
        return Py.asLong(i);
    }

    // ---- ints ------------------------------------------------------------

    public static boolean lt(Object a, Object b) {
        if (a instanceof Long && b instanceof Long) {
            return ((Long) a).longValue() < ((Long) b).longValue();
        }
        return Py.isTrue(Py.lt(a, b));
    }

    public static boolean le(Object a, Object b) {
        if (a instanceof Long && b instanceof Long) {
            return ((Long) a).longValue() <= ((Long) b).longValue();
        }
        return Py.isTrue(Py.le(a, b));
    }

    public static boolean gt(Object a, Object b) {
        if (a instanceof Long && b instanceof Long) {
            return ((Long) a).longValue() > ((Long) b).longValue();
        }
        return Py.isTrue(Py.gt(a, b));
    }

    public static boolean ge(Object a, Object b) {
        if (a instanceof Long && b instanceof Long) {
            return ((Long) a).longValue() >= ((Long) b).longValue();
        }
        return Py.isTrue(Py.ge(a, b));
    }

    /// `x in c`, without the view a str container would otherwise allocate.
    public static boolean in(Object x, Object c) {
        if (c instanceof String && x instanceof String) {
            return ((String) c).indexOf((String) x) >= 0;
        }
        if (c instanceof PyDict) {
            return ((PyDict) c).contains(x);
        }
        return Py.obj(c).contains(x);
    }

    public static boolean eq(Object a, Object b) {
        if (a instanceof Long && b instanceof Long) {
            return ((Long) a).longValue() == ((Long) b).longValue();
        }
        return Py.eqBool(a, b);
    }

    // ---- floats ----------------------------------------------------------

    public static double div(double a, double b) {
        if (b == 0) {
            throw Py.zeroDivision("division by zero");
        }
        return a / b;
    }

    public static double floordiv(double a, double b) {
        return Py.asDouble(Py.floordiv(Double.valueOf(a), Double.valueOf(b)));
    }

    public static double mod(double a, double b) {
        return Py.asDouble(Py.mod(Double.valueOf(a), Double.valueOf(b)));
    }

    /// `a / b` of two ints.
    /// `x ** y` for two floats the transpiler proved has a real answer (an
    /// integral exponent, or a base that cannot be negative). The cases Python
    /// raises on, a zero base to a negative power and an overflow, go through
    /// the boxed operator so they raise as it does.
    public static double pow(double x, double y) {
        double r = Py.powd(x, y);
        if (!Double.isNaN(r) && !Double.isInfinite(r)) {
            return r;
        }
        Object o = Py.pow(Double.valueOf(x), Double.valueOf(y));
        if (o instanceof Double) {
            return ((Double) o).doubleValue();
        }
        throw Py.error(Py.TYPE_ERROR, "float ** float answered a complex");
    }

    public static double truediv(Object a, Object b) {
        return Py.asDouble(Py.truediv(a, b));
    }

    // ---- lists -----------------------------------------------------------

    public static Object get(PyList l, Object i) {
        nzl(l);
        if (i instanceof Long) {
            long k = ((Long) i).longValue();
            if (k >= 0 && k < l.size) {
                int[] n = l.ints;
                if (n != null) {
                    return Long.valueOf(n[(int) k]);
                }
                double[] f = l.floats;
                if (f != null) {
                    return Double.valueOf(f[(int) k]);
                }
                byte[] bl = l.bools;
                if (bl != null) {
                    return bl[(int) k] != 0 ? Py.TRUE : Py.FALSE;
                }
                return l.items[(int) k];
            }
        }
        return l.getItem(i);
    }

    public static double getF(PyList l, Object i) {
        nzl(l);
        double[] f = l.floats;
        if (f != null && i instanceof Long) {
            long k = ((Long) i).longValue();
            if (k >= 0 && k < l.size) {
                return f[(int) k];
            }
        }
        return asFloat(l.getItem(i));
    }

    public static void set(PyList l, Object i, Object v) {
        nzl(l);
        if (i instanceof Long) {
            long k = ((Long) i).longValue();
            if (k >= 0 && k < l.size) {
                int[] n = l.ints;
                if (n != null) {
                    if (v instanceof Long && PyList.fits(((Long) v).longValue())) {
                        n[(int) k] = (int) ((Long) v).longValue();
                        return;
                    }
                } else if (l.floats == null && l.bools == null) {
                    l.items[(int) k] = v;
                    return;
                }
            }
        }
        l.setItem(i, v);
    }

    public static void setF(PyList l, Object i, double v) {
        nzl(l);
        double[] f = l.floats;
        if (f != null && i instanceof Long) {
            long k = ((Long) i).longValue();
            if (k >= 0 && k < l.size) {
                f[(int) k] = v;
                return;
            }
        }
        l.setItem(i, Double.valueOf(v));
    }

    /// `x % k` for `k` above zero: Python's remainder, which takes the
    /// divisor's sign.
    public static long imod(long x, long k) {
        long r = x % k;
        return r < 0 ? r + k : r;
    }

    /// `x % y`: Python's remainder, which takes the divisor's sign; a zero
    /// divisor raises ZeroDivisionError.
    public static long lmod(long x, long y) {
        if (y == 0) {
            throw Py.zeroDivision("integer modulo by zero");
        }
        long r = x % y;
        return r != 0 && (r ^ y) < 0 ? r + y : r;
    }

    /// `l[k]` with the index as a long.
    public static Object at(PyList l, long k) {
        nzl(l);
        if (k >= 0 && k < l.size && l.floats == null && l.bools == null) {
            int[] n = l.ints;
            return n != null ? Long.valueOf(n[(int) k]) : l.items[(int) k];
        }
        return get(l, Long.valueOf(k));
    }

    /// `len(l)` as a Java long; a missing list raises as `len` does.
    public static long llen(PyList l) {
        return l != null ? l.size : Py.len(Py.NONE);
    }

    public static Object len(PyList l) {
        return Long.valueOf(nzl(l).size);
    }

    /// Iterating over None.
    public static PyList iterable(PyList l) {
        if (l == null) {
            throw Py.typeError("'NoneType' object is not iterable");
        }
        return l;
    }

    /// Item `i` of a float list, `i` in range.
    public static double atF(PyList l, int i) {
        double[] f = l.floats;
        return f != null ? f[i] : asFloat(l.get(i));
    }

    public static PyList list(Object[] items) {
        return PyList.of(items);
    }

    /// `list(range(stop))`.
    public static PyList rangeList(Object stop) {
        return rangeList(Long.valueOf(0), stop, Long.valueOf(1));
    }

    /// `list(range(start, stop))`.
    public static PyList rangeList(Object start, Object stop) {
        return rangeList(start, stop, Long.valueOf(1));
    }

    /// `list(range(start, stop, step))`.
    public static PyList rangeList(Object start, Object stop, Object step) {
        long a = bound(start);
        long b = bound(stop);
        long c = bound(step);
        if (c == 0) {
            throw Py.valueError("range() arg 3 must not be zero");
        }
        PyList l = new PyList();
        if (c > 0) {
            for (long i = a; i < b; i += c) {
                l.append(Long.valueOf(i));
                if (b - i <= c) {
                    // The next step would pass the end (or overflow).
                    break;
                }
            }
        } else {
            for (long i = a; i > b; i += c) {
                l.append(Long.valueOf(i));
                if (c == Long.MIN_VALUE || i - b <= -c) {
                    break;
                }
            }
        }
        return l;
    }

    /// `list(l)`, a shallow copy.
    /// `list(x)` of any iterable, for typed code that knows nothing of `x`.
    public static PyList listOf(Object iterable) {
        PyList r = new PyList();
        r.extend(iterable);
        return r;
    }

    public static PyList copy(PyList l) {
        return iterable(l).getSlice(Py.NONE, Py.NONE, Py.NONE);
    }

    public static Object append(PyList l, Object v) {
        nzl(l).append(v);
        return Py.NONE;
    }

    /// `l.extend(other)` for two lists.
    /// `min(a, b)` where `f` is what the name `min` holds: the first of
    /// the smallest, compared as the builtin compares (`b < a`), with no
    /// argument array.
    public static Object min2(Object f, Object a, Object b) {
        if (f != Builtins.MIN) { //NOPMD CompareObjectsWithEquals - identity is meant
            return Py.call(f, a, b);
        }
        if (a instanceof Long && b instanceof Long) {
            return ((Long) b).longValue() < ((Long) a).longValue() ? b : a;
        }
        return Py.isTrue(Py.lt(b, a)) ? b : a;
    }

    /// `max(a, b)`, as [#min2]: the first of the largest (`b > a`).
    public static Object max2(Object f, Object a, Object b) {
        if (f != Builtins.MAX) { //NOPMD CompareObjectsWithEquals - identity is meant
            return Py.call(f, a, b);
        }
        if (a instanceof Long && b instanceof Long) {
            return ((Long) b).longValue() > ((Long) a).longValue() ? b : a;
        }
        return Py.isTrue(Py.gt(b, a)) ? b : a;
    }

    /// `l.extend([a, b])`: appended in order, no list made for them.
    public static Object extend2(PyList l, Object a, Object b) {
        PyList n = nzl(l);
        n.append(a);
        n.append(b);
        return Py.NONE;
    }

    /// `l.extend([a, b, c])`, as [#extend2].
    public static Object extend3(PyList l, Object a, Object b, Object c) {
        PyList n = nzl(l);
        n.append(a);
        n.append(b);
        n.append(c);
        return Py.NONE;
    }

    public static Object extend(PyList l, PyList other) {
        nzl(l).extend(nzl(other));
        return Py.NONE;
    }

    /// `len(o)` where `f` is what the name `len` holds, for typed code,
    /// which takes the result to be an int as the builtin's is.
    /// `m.get(k)` for an int key: a dict answers without the call or a
    /// boxed key; anything else goes through `site`.
    public static Object dget(AttrSite site, Object m, long k) {
        if (m instanceof PyDict) {
            Object v = ((PyDict) m).getLong(k);
            return v != null ? v : Py.NONE;
        }
        return site.call1(m, Long.valueOf(k));
    }

    /// `m[k] = v` for an int key.
    /// `s.split()` / `s.split(sep)` on a str: a fresh list of strs.
    public static PyList split(String s, Object sep) {
        return TypeMethods.split(s, sep, -1);
    }

    /// `d[k]` on a dict the transpiler followed from a display: a plain
    /// `PyDict`, so a key that is not there raises KeyError, as the generic
    /// read does.
    public static Object dgetv(Object d, Object k) {
        // Checked: a dict a guarded field guesses may be anything, and a
        // cast does not fail on ParparVM.
        Object v = d instanceof PyDict ? ((PyDict) d).getOrNull(k) : null;
        return v != null ? v : Py.getitem(d, k);
    }

    /// `d.get(k, def)` on a plain `PyDict`: no attribute lookup, no call.
    public static Object dgetd(Object d, Object k, Object def) {
        if (!(d instanceof PyDict)) {
            return Py.callMethod(d, "get", k, def);
        }
        Object v = ((PyDict) d).getOrNull(k);
        return v != null ? v : def;
    }

    /// Where the next word of `s.split()` starts at or after `a`:
    /// `s.length()` when there is none. With [#wordEnd], a loop over the
    /// words that makes no list.
    public static int wordStart(String s, int a) {
        int n = s.length();
        while (a < n) {
            char c = s.charAt(a);
            if ((c <= ' ' || c >= '\u0085') && TypeMethods.isSpace(c)) {
                a++;
            } else {
                break;
            }
        }
        return a;
    }

    /// Where the word of `s.split()` starting at `a` ends.
    public static int wordEnd(String s, int a) {
        int n = s.length();
        int b = a + 1;
        while (b < n) {
            char c = s.charAt(b);
            if ((c <= ' ' || c >= '\u0085') && TypeMethods.isSpace(c)) {
                break;
            }
            b++;
        }
        return b;
    }

    /// The separator of `s.split(sep)` in a loop over the pieces.
    public static String splitSep(String sep) {
        if (sep.isEmpty()) {
            throw Py.valueError("empty separator");
        }
        return sep;
    }

    /// `d[k]` probed on a plain dict: the value, or [Py#MISS] -- never a
    /// [Py.Miss], since a plain dict raises no KeyError of its own.
    /// A probe of a value typed a dict that is not one: its answer, with a
    /// KeyError folded to [Py#MISS] as a plain dict's miss is.
    private static Object probeOf(Object r) {
        return r instanceof Py.Miss ? Py.MISS : r;
    }

    public static Object dprobe(Object d, long k) {
        if (!(d instanceof PyDict)) {
            return probeOf(Py.getitemOrMiss(d, Long.valueOf(k)));
        }
        Object v = ((PyDict) d).getLong(k);
        return v != null ? v : Py.MISS;
    }

    public static Object dprobe(Object d, Object k) {
        if (!(d instanceof PyDict)) {
            return probeOf(Py.getitemOrMiss(d, k));
        }
        Object v = ((PyDict) d).getOrNull(k);
        return v != null ? v : Py.MISS;
    }

    /// Whether `o` is a plain dict, of no subclass: what a typed function
    /// taking a dict the transpiler followed may be entered with.
    public static boolean isDict(Object o) {
        return o != null && o.getClass() == PyDict.class;
    }

    public static void dset(Object m, long k, Object v) {
        if (m instanceof PyDict) {
            ((PyDict) m).setLong(k, v);
            return;
        }
        Py.setitem(m, Long.valueOf(k), v);
    }

    /// `set(o)` without the type's constructor dispatch, unless the name
    /// was rebound at run time.
    /// `set()`: an empty set, unless the name `set` was rebound.
    public static Object set(Object f) {
        if (f == Py.SET_TYPE) { //NOPMD CompareObjectsWithEquals - identity is meant
            return new PySet();
        }
        return Py.call(f);
    }

    public static Object set(Object f, Object o) {
        if (f == Py.SET_TYPE) { //NOPMD CompareObjectsWithEquals - identity is meant
            return PySet.of(o, false);
        }
        return Py.call(f, o);
    }

    public static long len(Object f, Object o) {
        if (f == Builtins.LEN) { //NOPMD CompareObjectsWithEquals - identity is meant
            if (o instanceof PyDict) {
                return ((PyDict) o).size();
            }
            return Py.len(o);
        }
        Object r = Py.call(f, o);
        if (r instanceof Long) {
            return ((Long) r).longValue();
        }
        throw Py.typeError("len was rebound to a function that does not return an int");
    }

    /// `l.extend([v] * n)`.
    public static Object extendRepeat(PyList l, Object v, Object n) {
        nzl(l).extendRepeat(v, Py.index(n));
        return Py.NONE;
    }

    /// `ord(s)`: TypeError unless `s` is one character.
    public static Object ord(String s) {
        return Builtins.ord(s);
    }

    /// `ord(s)` as a long, for what the inline one-char test left over: a
    /// surrogate pair, a longer string, or None (each raises as ord does).
    public static long lord(String s) {
        return ((Long) Builtins.ord(s == null ? (Object) Py.NONE : s)).longValue();
    }

    public static boolean truthy(String s) {
        return s != null && s.length() != 0;
    }

    public static boolean truthy(PyList l) {
        return l != null && l.size != 0;
    }

    public static String concat(String a, String b) {
        return a.concat(b);
    }

    public static Object abs(Object i) {
        if (i instanceof Long) {
            long v = ((Long) i).longValue();
            if (v != Long.MIN_VALUE) {
                return Long.valueOf(v < 0 ? -v : v);
            }
        }
        return Py.call(Builtins.lookup("abs"), i);
    }

    /// A None-typed value where a nullable one is expected.
    public static <T> T none(Object ignored) {
        return null;
    }

    /// An expression statement whose value is dropped.
    /// A typed function's read of a local that not every path binds: null
    /// is unbound, as no Python value is.
    /// The object half of a typed int local before it is first bound: a read
    /// that may come first checks for it with [#boundInt].
    public static final Object UNBOUND = new Object();

    /// The object half of a typed field no constructor is known to set,
    /// until something is stored in it: the field is absent. Typed code
    /// tests the object half against null, which this is not, so only the
    /// slow path ever meets it (see [#present]).
    public static final Object UNSET = new Object();

    /// The object half `b` of field `attr` of `recv` as a value: `b` itself,
    /// or, when the field was never set, what reading the attribute
    /// generically answers -- a class attribute, `__getattr__`, or
    /// AttributeError.
    public static Object present(Object b, Object recv, String attr) {
        return b != UNSET ? b : Py.getattr(recv, attr);
    }






    /// The object half `big` of int local `name`, raising UnboundLocalError
    /// while the local has never been bound.
    public static Object boundInt(Object big, String name) {
        if (big == UNBOUND) {
            throw Py.unboundLocal(name);
        }
        return big;
    }

    public static <T> T local(T v, String name) {
        if (v == null) {
            throw Py.unboundLocal(name);
        }
        return v;
    }

    public static void drop(Object ignored) {
    }

    /// `s.strip()`, `lstrip()` and `rstrip()` with no argument, on a str
    /// the transpiler knows is one.
    public static String strip(String s, boolean left, boolean right) {
        return TypeMethods.strip(s, null, left, right);
    }

    /// `s.strip(chars)` and its one-sided forms.
    public static String strip(String s, String chars, boolean left, boolean right) {
        return TypeMethods.strip(s, chars, left, right);
    }

    /// `s.find(sub)` and `s.rfind(sub)` over the whole string.
    public static long find(String s, String sub, boolean last) {
        return TypeMethods.findWhole(s, sub, last);
    }

    /// `s[i]` of a str: the one character there, counted in code points
    /// and from the end when negative.
    /// How many surrogate pairs `s` holds, for [#sat(String, long, int)].
    public static int surr(String s) {
        return PyStr.surrogates(s);
    }

    /// [#sat(String, long)] with the pair count of `s` already known: a
    /// local bound once and read by index in a loop (html.parser's
    /// `rawdata[k]`) counts them once per binding, not once per read.
    public static String sat(String s, long i, int surrogates) {
        if (surrogates == 0 && i >= 0 && i < s.length()) {
            return ch(s.charAt((int) i));
        }
        return asStr(Py.getitem(s, Long.valueOf(i)));
    }

    /// `s[i] in t`: the char searched for in place when `s` holds no
    /// surrogate pair, so no one-char string is made or looked up.
    public static boolean inAt(String t, String s, long i, int surrogates) {
        if (surrogates == 0 && i >= 0 && i < s.length()) {
            return t.indexOf(s.charAt((int) i)) >= 0;
        }
        return t.indexOf(sat(s, i, surrogates)) >= 0;
    }

    /// `s[i] == c` for a one-char str `c` that is not half of a pair.
    public static boolean charIs(String s, long i, int surrogates, char c) {
        if (surrogates == 0 && i >= 0 && i < s.length()) {
            return s.charAt((int) i) == c;
        }
        return sat(s, i, surrogates).equals(String.valueOf(c));
    }

    public static String sat(String s, long i) {
        int len = s.length();
        if (i >= 0 && i < len) {
            // PyStr's last entry read in place: a lexer's s[i] per character
            // otherwise paid two calls deep for the same identity test.
            PyStr.Count last = PyStr.lastCount;
            if (last != null && last.s == s && last.n == 0) { //NOPMD CompareObjectsWithEquals - identity is meant
                char c = s.charAt((int) i);
                String r = c < 256 ? CHARS[c] : null;
                if (r != null) {
                    return r;
                }
                return ch(c);
            }
        }
        if (i >= 0 && i < len && PyStr.surrogates(s) == 0) {
            return ch(s.charAt((int) i));
        }
        return asStr(Py.getitem(s, Long.valueOf(i)));
    }

    /// `s.find(sub, start, end)` and `s.rfind(sub, start, end)`; a bound left
    /// out is `Py.NONE`.
    public static long find(String s, String sub, Object start, Object end, boolean last) {
        return TypeMethods.findIn(s, sub, start, end, last);
    }

    /// `s.startswith(sub, start, end)` and `s.endswith(sub, start, end)`.
    public static boolean affix(String s, String sub, Object start, Object end, boolean startsWith) {
        return TypeMethods.affixIn(s, sub, start, end, startsWith);
    }

    /// `s.find(sub, start)` and `s.rfind(sub, start)`.
    public static long find(String s, String sub, long start, boolean last) {
        return TypeMethods.findFrom(s, sub, start, last);
    }

    /// `s.startswith(sub, start)` and `s.endswith(sub, start)`.
    public static boolean affix(String s, String sub, long start, boolean startsWith) {
        return TypeMethods.affixFrom(s, sub, start, startsWith);
    }

    /// `s.isspace()` and the other tests of every character, by name.
    public static boolean isAll(String s, int kind) {
        switch (kind) {
            case 0:
                return TypeMethods.allOf(s, Unicode.SPACE);
            case 1:
                return TypeMethods.allOf(s, Unicode.DIGIT);
            case 2:
                return TypeMethods.allOf(s, Unicode.DECIMAL);
            case 3:
                return TypeMethods.allOf(s, Unicode.NUMERIC);
            case 4:
                return TypeMethods.allOf(s, Unicode.ALPHA);
            default:
                return TypeMethods.allOf(s, Unicode.ALPHA | Unicode.DECIMAL | Unicode.DIGIT | Unicode.NUMERIC);
        }
    }

    /// `s.replace(old, new)` with no count.
    public static String replace(String v, String old, String nw) {
        if (old.length() == 0) {
            StringBuilder sb = new StringBuilder(nw);
            for (int i = 0; i < v.length(); i++) {
                sb.append(v.charAt(i)).append(nw);
            }
            return sb.toString();
        }
        return v.replace(old, nw);
    }

    /// `s.count(sub)` over the whole string.
    public static long count(String v, String sub) {
        if (sub.length() == 0) {
            return PyStr.codePoints(v) + 1;
        }
        long n = 0;
        for (int i = v.indexOf(sub); i >= 0; i = v.indexOf(sub, i + sub.length())) {
            n++;
        }
        return n;
    }

    /// `s.lower()` (mode 0) and `s.upper()` (mode 1).
    public static String mapCase(String s, int mode) {
        return TypeMethods.mapCase(s, mode);
    }

    /// `d[k] = d.get(k, dflt) + inc` where `k` is `s[a:b]` case-mapped by
    /// `mode` (-1 none, 0 lower, 1 upper): a word a split loop found, never
    /// made into a str unless the dict must store it.
    public static void dictCountRegion(Object d, String s, int a, int b, int mode, Object dflt, Object inc) {
        if (d instanceof PyDict && d.getClass() == PyDict.class && ((PyDict) d).type() == Py.DICT_TYPE //NOPMD CompareObjectsWithEquals - exact class and type identity are meant
                && ((PyDict) d).countRegion(s, a, b, mode, inc)) {
            return;
        }
        String k = s.substring(a, b);
        Py.dictCount(d, mode < 0 ? k : TypeMethods.mapCase(k, mode), dflt, inc);
    }

    /// What a dict loop raises when the body changed the dict's size.
    public static PyException dictChanged() {
        return Py.runtimeError("dictionary changed size during iteration");
    }

    /// `len(s[a:b])`.
    public static long slenRegion(String s, int a, int b) {
        return s.codePointCount(a, b);
    }

    /// `sep.join(items)`.
    public static String join(String sep, Object items) {
        return TypeMethods.join(sep, items);
    }

    /// `s[a:b:c]` on a str the transpiler knows is one.
    public static String slice(String s, Object a, Object b, Object c) {
        Object r = Py.getslice(s, a, b, c);
        return r instanceof String ? (String) r : String.valueOf(r);
    }

    /// `s[a:b]` with int bounds held as longs: `aw` / `bw`, when not
    /// null, is the bound's real value (a big int, a bool) and `a` / `b`
    /// are ignored.
    public static String sliceL(String s, long a, Object aw, long b, Object bw) {
        int n = s.length();
        if (aw != null || bw != null || PyStr.surrogates(s) != 0) {
            // A big int or bool bound, or a string whose code points are not
            // its chars: the generic slice.
            return slice(s, aw != null ? aw : Long.valueOf(a), bw != null ? bw : b == Long.MAX_VALUE ? Py.NONE
                    : Long.valueOf(b), Py.NONE);
        }
        int i = Py.clampSlice(a, n);
        int j = b == Long.MAX_VALUE ? n : Py.clampSlice(b, n);
        return j <= i ? "" : i == 0 && j == n ? s : s.substring(i, j);
    }

    /// `s.encode(enc, errors)` on a str; a null encoding or handler is the
    /// default. The result may share its array with the bytes `s` was
    /// decoded from (see `Codecs.encodeShared`).
    public static Object encode(String s, String enc, String errors) {
        return new PyBytes(Codecs.encodeShared(s, enc == null ? "utf-8" : enc, errors == null ? "strict" : errors));
    }

    /// `b.decode(enc, errors)` on a value the transpiler typed as bytes; a
    /// null encoding or handler is the default. Anything else (only a
    /// rebinding the inference cannot see) takes the method call.
    public static String decode(Object b, String enc, String errors) {
        String e = enc == null ? "utf-8" : enc;
        String h = errors == null ? "strict" : errors;
        if (b instanceof PyBytes) {
            return Codecs.decodeKeep(((PyBytes) b).value, e, h);
        }
        return Py.toStr(Py.callMethod(b, "decode", e, h));
    }

    /// `b[i]` on a value the transpiler typed as bytes: the byte as an int.
    public static long bat(Object b, long i) {
        if (b instanceof PyBytes) {
            byte[] v = ((PyBytes) b).value;
            long k = i < 0 ? i + v.length : i;
            if (k >= 0 && k < v.length) {
                return v[(int) k] & 0xff;
            }
        }
        return toLong(Py.getitem(b, Long.valueOf(i)));
    }

    /// `fmt % args` for a str format and a tuple of values.
    public static String format(String fmt, Object args) {
        Object r = Py.mod(fmt, args);
        return r instanceof String ? (String) r : Py.toStr(r);
    }
}
