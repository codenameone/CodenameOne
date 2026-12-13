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

import com.codename1.util.BigInteger;

/// The methods of the builtin types: `str.split`, `list.append`,
/// `dict.items` and the rest. Each receives the instance as `args[0]`.
final class TypeMethods {

    private TypeMethods() {
    }

    private static void def(PyType t, String name, PyBuiltin.Positional p) {
        t.define(name, PyBuiltin.method(t, name, p));
    }

    // Methods of a fixed arity take their receiver and arguments as Java
    // parameters: a call through an attribute site builds no argument array.
    // The array form stays for calls made with a spread or through
    // PyObject.call, and checks the count it was given.

    private static void def1(PyType t, String name, PyBuiltin.One f) {
        t.define(name, PyBuiltin.method(t, name, a -> {
            arity(name, a, 1);
            return f.call(a[0]);
        }).with1(f));
    }

    private static void def2(PyType t, String name, PyBuiltin.Two f) {
        t.define(name, PyBuiltin.method(t, name, a -> {
            arity(name, a, 2);
            return f.call(a[0], a[1]);
        }).with2(f));
    }

    private static void def3(PyType t, String name, PyBuiltin.Three f) {
        t.define(name, PyBuiltin.method(t, name, a -> {
            arity(name, a, 3);
            return f.call(a[0], a[1], a[2]);
        }).with3(f));
    }

    /// A method with optional trailing arguments: `p` takes every call, and
    /// `f1`..`f3` (each may be null) the calls of that many values, receiver
    /// included, without an array.
    private static void defOpt(PyType t, String name, PyBuiltin.Positional p, PyBuiltin.One f1,
            PyBuiltin.Two f2, PyBuiltin.Three f3) {
        PyBuiltin b = PyBuiltin.method(t, name, p);
        if (f1 != null) {
            b.with1(f1);
        }
        if (f2 != null) {
            b.with2(f2);
        }
        if (f3 != null) {
            b.with3(f3);
        }
        t.define(name, b);
    }

    /// `a` holds the receiver and `n - 1` arguments.
    static void arity(String name, Object[] a, int n) {
        // Extra arguments are ignored, as the array implementations these
        // replaced ignored them.
        if (a.length < n) {
            throw Py.typeError(name + "() takes " + (n == 1 ? "no arguments" : "exactly " + (n - 1)
                    + (n == 2 ? " argument" : " arguments")) + " (" + (a.length - 1) + " given)");
        }
    }

    private static void defKw(PyType t, String name, PyBuiltin.Impl p) {
        t.define(name, PyBuiltin.methodKw(t, name, p));
    }

    static void install() {
        installStr();
        installList();
        installTuple();
        installDict();
        installSet();
        installNumbers();
    }

    // ---- helpers ---------------------------------------------------------

    private static String s(Object o) {
        String v = PyStr.sv(o);
        if (v == null) {
            throw Py.typeError("descriptor requires a 'str' object but received a '" + Py.typeOf(o).name + "'");
        }
        return v;
    }

    private static String strArg(Object o, String fn) {
        String v = PyStr.sv(o);
        if (v == null) {
            throw Py.typeError(fn + " arg must be None or str, not " + Py.typeOf(o).name);
        }
        return v;
    }

    /// Locale-independent ASCII lower case.
    static String asciiLower(String s) {
        StringBuilder sb = null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                if (sb == null) {
                    sb = new StringBuilder(s);
                }
                sb.setCharAt(i, (char) (c + 32));
            }
        }
        return sb == null ? s : sb.toString();
    }

    /// `s` mapped by `m` when every char of it is Latin-1 and maps to one
    /// Latin-1 char (null otherwise): the string itself when nothing
    /// changes, else one byte array wrapped as a compact string. Never a
    /// StringBuilder, whose native append takes the builder lock per char,
    /// nor a char[], which a Latin-1 result does not need.
    private static String mapLatin1(String s, Unicode.Mapping m) {
        final short[] lat = m.latin1;
        final int n = s.length();
        int i = 0;
        while (i < n) {
            char c = s.charAt(i);
            if (c >= 256) {
                return null;
            }
            if (lat[c] != c) {
                break;
            }
            i++;
        }
        if (i == n) {
            return s;
        }
        byte[] out = new byte[n];
        for (int k = 0; k < i; k++) {
            out[k] = (byte) s.charAt(k);
        }
        while (i < n) {
            char c = s.charAt(i);
            if (c >= 256) {
                return null;
            }
            int d = lat[c];
            if (d < 0) {
                return null;
            }
            out[i] = (byte) d;
            i++;
        }
        return Codecs.latin1(out, 0, n);
    }

    /// Unicode case mapping per character, which (unlike
    /// `String.toLowerCase()`) does not depend on the device locale.
    static String mapCase(String s, int mode) {
        if (mode <= 1 || mode == 4) {
            String r = mapLatin1(s, mode == 0 ? Unicode.LOWER_MAP : mode == 1 ? Unicode.UPPER_MAP : Unicode.FOLD_MAP);
            if (r != null) {
                return r;
            }
        }
        StringBuilder sb = new StringBuilder(s.length());
        boolean prevCased = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (mode) {
                case 0:
                    Unicode.LOWER_MAP.append(sb, c);
                    break;
                case 1:
                    Unicode.UPPER_MAP.append(sb, c);
                    break;
                case 2:
                    if (Unicode.is(c, Unicode.UPPER)) {
                        Unicode.LOWER_MAP.append(sb, c);
                    } else if (Unicode.is(c, Unicode.LOWER)) {
                        Unicode.UPPER_MAP.append(sb, c);
                    } else {
                        sb.append(c);
                    }
                    break;
                case 3:
                    (prevCased ? Unicode.LOWER_MAP : Unicode.TITLE_MAP).append(sb, c);
                    prevCased = Unicode.is(c, Unicode.CASED);
                    break;
                default:
                    Unicode.FOLD_MAP.append(sb, c);
                    break;
            }
        }
        return sb.toString();
    }

    /// The words of `str.split()` one at a time, for a loop that only walks
    /// them: a str cannot change, so splitting lazily yields the same words
    /// as splitting first, without the list.
    static final class Words extends PyObject {
        private final String v;
        private int pos;

        Words(String v) {
            this.v = v;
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
            // The string and each character in locals, and no assignment inside
            // a loop condition: ParparVM keeps a condition's DUP/ISTORE on its
            // operand stack in memory, while plain locals stay in registers.
            final String s = v;
            final int n = s.length();
            int a = pos;
            while (a < n) {
                char c = s.charAt(a);
                if (c > ' ' && c < '\u0085' || !isSpace(c)) {
                    break;
                }
                a++;
            }
            if (a >= n) {
                pos = n;
                return null;
            }
            int b = a + 1;
            while (b < n) {
                char c = s.charAt(b);
                if (c <= ' ' && isSpace(c) || c >= '\u0085' && isSpace(c)) {
                    break;
                }
                b++;
            }
            pos = b;
            return s.substring(a, b);
        }
    }

    /// The pieces of `str.split(sep)` one at a time (see Words).
    static final class Pieces extends PyObject {
        private final String v;
        private final String sep;
        private int pos;

        Pieces(String v, String sep) {
            this.v = v;
            this.sep = sep;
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
            int a = pos;
            if (a < 0) {
                return null;
            }
            int b = v.indexOf(sep, a);
            if (b < 0) {
                pos = -1;
                return v.substring(a);
            }
            pos = b + sep.length();
            return v.substring(a, b);
        }
    }

    static boolean isSpace(char c) {
        if (c > ' ' && c < '\u0085') {
            return false;
        }
        return c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u000b' || c == '\u000c'
                || c == '\u001c' || c == '\u001d' || c == '\u001e' || c == '\u001f' || c == '\u0085'
                || Unicode.is(c, Unicode.SPACE);
    }

    static String strip(String v, Object chars, boolean left, boolean right) {
        int a = 0;
        int b = v.length();
        String cs = chars == null || chars == Py.NONE ? null : strArg(chars, "strip"); //NOPMD CompareObjectsWithEquals - identity is meant
        while (left && a < b && (cs == null ? isSpace(v.charAt(a)) : cs.indexOf(v.charAt(a)) >= 0)) {
            a++;
        }
        while (right && b > a && (cs == null ? isSpace(v.charAt(b - 1)) : cs.indexOf(v.charAt(b - 1)) >= 0)) {
            b--;
        }
        return v.substring(a, b);
    }

    static PyList split(String v, Object sepO, long max) {
        if (sepO == null || sepO == Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
            // One pass over a copy of the chars, the word bounds kept in
            // pairs; the printable ASCII test is inline, the rest calls out.
            int n = v.length();
            char[] cs = new char[n];
            v.getChars(0, n, cs, 0);
            int[] bounds = new int[16];
            int count = 0;
            int i = 0;
            while (i < n) {
                char c = cs[i];
                if ((c <= ' ' || c >= '\u0085') && isSpace(c)) {
                    i++;
                    continue;
                }
                if (max >= 0 && count == max) {
                    break;
                }
                int j = i + 1;
                while (j < n) {
                    char d = cs[j];
                    if ((d <= ' ' || d >= '\u0085') && isSpace(d)) {
                        break;
                    }
                    j++;
                }
                if (2 * count + 2 > bounds.length) {
                    int[] g = new int[bounds.length * 2];
                    System.arraycopy(bounds, 0, g, 0, bounds.length);
                    bounds = g;
                }
                bounds[2 * count] = i;
                bounds[2 * count + 1] = j;
                count++;
                i = j;
            }
            boolean rest = i < n;
            Object[] parts = new Object[count + (rest ? 1 : 0)];
            for (int k = 0; k < count; k++) {
                parts[k] = v.substring(bounds[2 * k], bounds[2 * k + 1]);
            }
            if (rest) {
                // `max` reached: the remainder as it is, trailing
                // whitespace kept, as CPython keeps it.
                parts[count] = v.substring(i);
            }
            return new PyList(parts);
        }
        PyList out = new PyList();
        String sep = strArg(sepO, "split");
        if (sep.length() == 0) {
            throw Py.valueError("empty separator");
        }
        int i = 0;
        while (max < 0 || out.size() < max) {
            int j = v.indexOf(sep, i);
            if (j < 0) {
                break;
            }
            out.append(Py.str(v.substring(i, j)));
            i = j + sep.length();
        }
        out.append(Py.str(v.substring(i)));
        return out;
    }

    private static PyList rsplit(String v, Object sepO, long max) {
        if (max < 0) {
            return split(v, sepO, max);
        }
        PyList rev = new PyList();
        if (sepO == null || sepO == Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
            int j = v.length();
            while (true) {
                while (j > 0 && isSpace(v.charAt(j - 1))) {
                    j--;
                }
                if (j <= 0) {
                    break;
                }
                if (rev.size() >= max) {
                    rev.append(Py.str(v.substring(0, j))); // leading whitespace kept, as in CPython
                    break;
                }
                int i = j;
                while (i > 0 && !isSpace(v.charAt(i - 1))) {
                    i--;
                }
                rev.append(Py.str(v.substring(i, j)));
                j = i;
            }
        } else {
            String sep = strArg(sepO, "rsplit");
            int j = v.length();
            while (rev.size() < max) {
                int i = v.lastIndexOf(sep, j - sep.length());
                if (i < 0) {
                    break;
                }
                rev.append(Py.str(v.substring(i + sep.length(), j)));
                j = i;
            }
            rev.append(Py.str(v.substring(0, j)));
        }
        rev.reverse();
        return rev;
    }

    /// Resolves the optional `start, end` arguments of find/count/startswith
    /// to UTF-16 offsets.
    ///
    /// Packed as `lo << 32 | hi` so that a call allocates nothing: a tokenizer
    /// calls `find(c, pos, end)` once per token. Bounds that are ints (or
    /// absent) on a string without surrogate pairs -- nearly every call -- are
    /// clamped here as slice indices clamp; anything else goes through
    /// [PySlice], which also raises for a bound that is not an index.
    /// `str.count(sub, start, end)`, counted in place: `_markupbase`
    /// counts the newlines of a window of the whole document on every
    /// tag, and a substring per call copied that window each time.
    private static Object count(Object a0, Object a1, Object a2, Object a3) {
        String self = s(a0);
        String sub = strArg(a1, "count");
        long r = range(self, a2, a3);
        int lo = lo(r);
        int hi = hi(r);
        if (hi < lo) {
            return PyInt.of(0);
        }
        int m = sub.length();
        if (m == 0) {
            return PyInt.of(self.codePointCount(lo, hi) + 1);
        }
        int n = 0;
        if (m == 1) {
            // Bounded by hand: indexOf would run on past `end` to the next
            // match, the whole rest of a document with no newline in it.
            char c = sub.charAt(0);
            for (int i = lo; i < hi; i++) {
                if (self.charAt(i) == c) {
                    n++;
                }
            }
            return PyInt.of(n);
        }
        for (int i = indexIn(self, sub, lo, hi); i >= 0; i = indexIn(self, sub, i + m, hi)) {
            n++;
        }
        return PyInt.of(n);
    }

    /// `str.replace(old, new, count)`; `a3` null when no count was passed.
    private static Object replace(Object a0, Object a1, Object a2, Object a3) {
        String v = s(a0);
        String old = strArg(a1, "replace");
        String nw = strArg(a2, "replace");
        long count = a3 != null ? Py.asLong(a3) : -1;
        if (count < 0) {
            if (old.length() == 0) {
                StringBuilder sb = new StringBuilder(nw);
                for (int i = 0; i < v.length(); i++) {
                    sb.append(v.charAt(i)).append(nw);
                }
                return Py.str(sb.toString());
            }
            return Py.str(v.replace(old, nw));
        }
        StringBuilder sb = new StringBuilder();
        int i = 0;
        for (long k = 0; k < count; k++) {
            int j = v.indexOf(old, i);
            if (j < 0) {
                break;
            }
            sb.append(v, i, j).append(nw);
            i = j + old.length();
            if (old.length() == 0) {
                if (i < v.length()) {
                    sb.append(v.charAt(i));
                }
                i++;
            }
        }
        if (i <= v.length()) {
            sb.append(v.substring(Math.min(i, v.length())));
        }
        return Py.str(sb.toString());
    }

    private static Object setdefault(Object a0, Object a1, Object a2) {
        PyDict self = d(a0);
        Object v = self.getOrNull(a1);
        if (v == null) {
            v = a2;
            self.setItem(a1, v);
        }
        return v;
    }

    private static long range(String self, Object[] a, int from) {
        return range(self, a.length > from ? a[from] : Py.NONE, a.length > from + 1 ? a[from + 1] : Py.NONE);
    }

    private static long range(String self, Object b0, Object b1) {
        boolean plain = PyStr.surrogates(self) == 0;
        int n = plain ? self.length() : PyStr.codePoints(self);
        long lo = b0 == Py.NONE ? 0 : bound(b0, n); //NOPMD CompareObjectsWithEquals - identity is meant
        long hi = b1 == Py.NONE ? n : Math.min(n, bound(b1, n)); //NOPMD CompareObjectsWithEquals - identity is meant
        if (lo > hi) {
            // A start past the end matches nothing, the empty string
            // included: "abc".find("", 5) is -1 where "abc"[5:] is "".
            return NOWHERE;
        }
        return plain ? pack((int) lo, (int) hi) : pack(PyStr.offset(self, (int) lo), PyStr.offset(self, (int) hi));
    }

    /// A window no needle is in, whatever its length: `hi - lo` is negative.
    private static final long NOWHERE = pack(1, 0);

    /// A start or end argument counted from the end when negative and held
    /// at zero below it. It is not held at `n` above it: only the end is.
    private static long bound(Object b, int n) {
        long v;
        if (b instanceof Long) {
            v = ((Long) b).longValue();
        } else if (b instanceof PyInt && ((PyInt) b).big != null) {
            // An int no long holds is past either end of any string.
            return ((PyInt) b).big.signum() < 0 ? 0 : Long.MAX_VALUE;
        } else if (Py.isInt(b) || b instanceof PyInstance) {
            v = Py.index(b);
        } else {
            // str.find and its kin word this as a slice bound does.
            throw Py.typeError("slice indices must be integers or None or have an __index__ method");
        }
        if (v < 0) {
            v += n;
            return v < 0 ? 0 : v;
        }
        return v;
    }

    private static long pack(int lo, int hi) {
        return ((long) lo << 32) | (hi & 0xFFFFFFFFL);
    }

    private static int lo(long r) {
        return (int) (r >>> 32);
    }

    private static int hi(long r) {
        return (int) r;
    }

    /// `find`/`rfind` over the whole string, as a code point index.
    static int findWhole(String v, String sub, boolean last) {
        int i = last ? v.lastIndexOf(sub) : v.indexOf(sub);
        return i < 0 ? -1 : PyStr.cpIndex(v, i);
    }

    /// The answer of `find` (-1 for a miss) or `index` (which raises).
    private static Object found(int i, boolean raise) {
        if (i < 0 && raise) {
            throw Py.valueError("substring not found");
        }
        return PyInt.of(i);
    }

    private static int find(String self, Object[] a, boolean last) {
        return findIn(self, strArg(a[1], "find"), range(self, a, 2), last);
    }

    /// `self.find(sub, b0, b1)` and its `rfind`, for typed code: the bounds
    /// as Python passed them, `None` for one left out.
    static int findIn(String self, String sub, Object b0, Object b1, boolean last) {
        return findIn(self, sub, range(self, b0, b1), last);
    }

    /// `self.startswith(c, b0, b1)` and its `endswith`, for typed code.
    static boolean affixIn(String self, String c, Object b0, Object b1, boolean start) {
        long r = range(self, b0, b1);
        return affixAt(self, lo(r), hi(r), c, start);
    }

    /// `self.find(sub, start)` and its `rfind`, the start an int that fits a
    /// `long`.
    static int findFrom(String self, String sub, long start, boolean last) {
        if (PyStr.surrogates(self) != 0) {
            return findIn(self, sub, Long.valueOf(start), Py.NONE, last);
        }
        int n = self.length();
        long lo = start < 0 ? Math.max(0, start + n) : start;
        return lo > n ? -1 : findIn(self, sub, pack((int) lo, n), last);
    }

    /// `self.startswith(c, start)` and its `endswith`, likewise.
    static boolean affixFrom(String self, String c, long start, boolean isStart) {
        if (PyStr.surrogates(self) != 0) {
            return affixIn(self, c, Long.valueOf(start), Py.NONE, isStart);
        }
        int n = self.length();
        long lo = start < 0 ? Math.max(0, start + n) : start;
        return lo <= n && affixAt(self, (int) lo, n, c, isStart);
    }

    /// Whether `v` is not empty and every char of it is of a class in `mask`.
    static boolean allOf(String v, int mask) {
        return all(v, mask);
    }

    private static int findIn(String self, String sub, long r, boolean last) {
        String v = self;
        if (hi(r) - lo(r) < sub.length()) {
            return -1;
        }
        int i = last ? lastIndexIn(v, sub, lo(r), hi(r)) : indexIn(v, sub, lo(r), hi(r));
        return i < 0 ? -1 : PyStr.cpIndex(self, i);
    }

    /// `sub` in `v[lo:hi]` (UTF-16 offsets), searching only that window as
    /// CPython does. `indexOf(sub, lo)` runs on to the end of `v` when the
    /// window has no hit, so a tokenizer calling `find(c, pos, end)` once per
    /// token over one large buffer was quadratic.
    static int indexIn(String v, String sub, int lo, int hi) {
        int m = sub.length();
        int last = hi - m;
        if (m == 0) {
            return lo <= hi ? lo : -1;
        }
        if (hi == v.length()) {
            // The window runs to the end: the native search is the same answer.
            return v.indexOf(sub, lo);
        }
        char first = sub.charAt(0);
        for (int i = lo; i <= last; i++) {
            if (v.charAt(i) == first && (m == 1 || v.regionMatches(i + 1, sub, 1, m - 1))) {
                return i;
            }
        }
        return -1;
    }

    /// The last `sub` in `v[lo:hi]`; never looks before `lo`.
    static int lastIndexIn(String v, String sub, int lo, int hi) {
        int m = sub.length();
        if (m == 0) {
            return lo <= hi ? hi : -1;
        }
        if (lo == 0) {
            // The window starts at 0: the native search is the same answer.
            return v.lastIndexOf(sub, hi - m);
        }
        char first = sub.charAt(0);
        for (int i = hi - m; i >= lo; i--) {
            if (v.charAt(i) == first && (m == 1 || v.regionMatches(i + 1, sub, 1, m - 1))) {
                return i;
            }
        }
        return -1;
    }

    private static boolean affix(String self, Object[] a, boolean start) {
        return affix(self, a[1], a.length > 2 ? a[2] : null, a.length > 3 ? a[3] : Py.NONE, start);
    }

    /// `self.startswith(c, b0, b1)` or `endswith`; `b0` null when neither
    /// bound was passed. Compared in place: no substring, and no offsets
    /// resolved unless a bound was given.
    private static boolean affix(String self, Object c, Object b0, Object b1, boolean start) {
        int lo = 0;
        int hi = self.length();
        if (b0 != null) {
            long r = range(self, b0, b1);
            lo = lo(r);
            hi = hi(r);
        }
        if (!(c instanceof PyTuple)) {
            return affixAt(self, lo, hi, strArg(c, start ? "startswith" : "endswith"), start);
        }
        for (Object cand : ((PyTuple) c).arr()) {
            if (affixAt(self, lo, hi, strArg(cand, start ? "startswith" : "endswith"), start)) {
                return true;
            }
        }
        return false;
    }

    private static boolean affixAt(String self, int lo, int hi, String c, boolean start) {
        int n = c.length();
        return hi - lo >= n && self.regionMatches(start ? lo : hi - n, c, 0, n);
    }

    private static Object pad(Object[] a, int mode) {
        return pad(a[0], a[1], a.length > 2 ? a[2] : null, mode);
    }

    private static Object pad(Object a0, Object a1, Object a2, int mode) {
        String v = s(a0);
        int width = (int) Py.asLong(a1);
        String fill = a2 != null ? strArg(a2, "fill") : " ";
        int n = PyStr.codePoints(v);
        if (width <= n) {
            return a0;
        }
        int total = width - n;
        int left = mode == 0 ? 0 : mode == 1 ? total : total / 2 + (total & width & 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < left; i++) {
            sb.append(fill);
        }
        sb.append(v);
        for (int i = left; i < total; i++) {
            sb.append(fill);
        }
        return Py.str(sb.toString());
    }

    /// True when `v` is not empty and every char has one of the `mask` bits.
    private static boolean all(String v, int mask) {
        if (v.length() == 0) {
            return false;
        }
        for (int i = 0; i < v.length(); i++) {
            if (!Unicode.is(v.charAt(i), mask)) {
                return false;
            }
        }
        return true;
    }

    /// `istitle`: an upper or titlecase char only after an uncased one, a
    /// lowercase char only after a cased one, and at least one cased char.
    private static boolean isTitle(String v) {
        boolean prevCased = false;
        boolean seen = false;
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            boolean lower = Unicode.is(c, Unicode.LOWER);
            if (Unicode.is(c, Unicode.CASED) && !lower) {
                if (prevCased) {
                    return false;
                }
                prevCased = true;
                seen = true;
            } else if (lower) {
                if (!prevCased) {
                    return false;
                }
                seen = true;
            } else {
                prevCased = false;
            }
        }
        return seen;
    }

    /// `isupper`/`islower`: at least one char has `want` and none has
    /// `against`; a titlecase letter is cased but neither, so it fails both.
    private static boolean cased(String v, int want, int against) {
        boolean seen = false;
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (Unicode.is(c, against)
                    || Unicode.is(c, Unicode.CASED) && !Unicode.is(c, Unicode.UPPER | Unicode.LOWER)) {
                return false;
            }
            seen |= Unicode.is(c, want);
        }
        return seen;
    }

    /// An instance of a str subclass joins as the str it carries, as in CPython
    /// (bs4's NavigableString is one).
    private static Object joinItem(Object v) {
        if (v instanceof PyInstance && ((PyInstance) v).baseValue() instanceof String) {
            return ((PyInstance) v).baseValue();
        }
        return v;
    }

    /// `sep.join(items)`; a list is read in place, without an iterator.
    /// Every path ends in the varargs String.join, which on ParparVM copies
    /// Latin-1 parts straight into one allocation: a str subclass item
    /// (bs4's NavigableString) is unwrapped to its value first, and an
    /// iterable is gathered into an array. A StringBuilder here took the
    /// builder lock twice per item.
    static String join(String sep, Object items) {
        if (items instanceof PyList) {
            PyList l = (PyList) items;
            int n = l.size;
            Object only = n == 1 ? l.get(0) : null;
            if (only instanceof String) {
                return (String) only;
            }
            if (n > 0 && (l.ints != null || l.floats != null || l.bools != null)) {
                // Unboxed numbers: the first item is already the error.
                joinPart(l.get(0), 0);
            }
            return joinArray(sep, l.items, n);
        }
        // The whole iterable first, then the type checks, as CPython's
        // PySequence_Fast does: a bad item leaves the iterator exhausted.
        Object[] raw = Py.toArray(items);
        int n = raw.length;
        if (n == 1 && raw[0] instanceof String) {
            return (String) raw[0];
        }
        return joinArray(sep, raw, n);
    }

    /// The first `n` of `src` joined; read straight from the array, the
    /// String test in line and the call only for a str subclass or an error.
    private static String joinArray(String sep, Object[] src, int n) {
        String[] parts = new String[n];
        for (int i = 0; i < n; i++) {
            Object v = src[i];
            if (v instanceof String) {
                parts[i] = (String) v;
            } else if (v instanceof PyInstance && ((PyInstance) v).baseValue() instanceof String) {
                parts[i] = (String) ((PyInstance) v).baseValue();
            } else {
                parts[i] = joinPart(v, i);
            }
        }
        return String.join(sep, parts);
    }

    private static String joinPart(Object v, int i) {
        if (v instanceof String) {
            return (String) v;
        }
        Object b = joinItem(v);
        if (!(b instanceof String)) {
            throw Py.typeError("sequence item " + i + ": expected str instance, " + Py.typeOf(b).name + " found");
        }
        return (String) b;
    }

    // A local builder on purpose: ParparVM keeps one that does not escape
    // on the stack, unlocked; a shared static one is locked on every append.

    private static void installStr() {
        PyType t = Py.STR_TYPE;
        def2(t, "join", (a0, a1) -> join(s(a0), a1));
        defKw(t, "split", (args, kw) -> {
            Args a = new Args("split", args, kw).check(3, "sep", "maxsplit");
            return split(s(args[0]), a.get(1, "sep", Py.NONE), Py.asLong(a.get(2, "maxsplit", PyInt.of(-1))));
        });
        defKw(t, "rsplit", (args, kw) -> {
            Args a = new Args("rsplit", args, kw).check(3, "sep", "maxsplit");
            return rsplit(s(args[0]), a.get(1, "sep", Py.NONE), Py.asLong(a.get(2, "maxsplit", PyInt.of(-1))));
        });
        defKw(t, "splitlines", (args, kw) -> {
            Args a = new Args("splitlines", args, kw).check(2, "keepends");
            boolean keep = Py.isTrue(a.get(1, "keepends", Py.FALSE));
            String v = s(args[0]);
            PyList out = new PyList();
            int i = 0;
            int start = 0;
            while (i < v.length()) {
                char c = v.charAt(i);
                if (c == '\n' || c == '\r' || c == '\u000b' || c == '\u000c' || c == '\u001c' || c == '\u001d'
                        || c == '\u001e' || c == '\u0085' || c == '\u2028' || c == '\u2029') {
                    int end = i;
                    i++;
                    if (c == '\r' && i < v.length() && v.charAt(i) == '\n') {
                        i++;
                    }
                    out.append(Py.str(v.substring(start, keep ? i : end)));
                    start = i;
                } else {
                    i++;
                }
            }
            if (start < v.length()) {
                out.append(Py.str(v.substring(start)));
            }
            return out;
        });
        defOpt(t, "strip", a -> Py.str(strip(s(a[0]), a.length > 1 ? a[1] : null, true, true)),
                a0 -> Py.str(strip(s(a0), null, true, true)), (a0, a1) -> Py.str(strip(s(a0), a1, true, true)), null);
        defOpt(t, "lstrip", a -> Py.str(strip(s(a[0]), a.length > 1 ? a[1] : null, true, false)),
                a0 -> Py.str(strip(s(a0), null, true, false)), (a0, a1) -> Py.str(strip(s(a0), a1, true, false)), null);
        defOpt(t, "rstrip", a -> Py.str(strip(s(a[0]), a.length > 1 ? a[1] : null, false, true)),
                a0 -> Py.str(strip(s(a0), null, false, true)), (a0, a1) -> Py.str(strip(s(a0), a1, false, true)), null);
        t.define("replace", PyBuiltin.method(t, "replace", a -> {
            if (a.length < 3) {
                throw Py.typeError("replace() takes at least 2 arguments (" + (a.length - 1) + " given)");
            }
            return replace(a[0], a[1], a[2], a.length > 3 ? a[3] : null);
        }).with3((a0, a1, a2) -> replace(a0, a1, a2, null)).with4(TypeMethods::replace));
        // The search family runs without an argument array for every
        // arity it takes: these are called per token by every parser.
        for (int k = 0; k < 2; k++) {
            final boolean st = k == 0;
            t.define(st ? "startswith" : "endswith", PyBuiltin.method(t, st ? "startswith" : "endswith",
                    a -> Py.bool(affix(s(a[0]), a, st)))
                    .with2((a0, a1) -> Py.bool(affix(s(a0), a1, null, Py.NONE, st)))
                    .with3((a0, a1, a2) -> Py.bool(affix(s(a0), a1, a2, Py.NONE, st)))
                    .with4((a0, a1, a2, a3) -> Py.bool(affix(s(a0), a1, a2, a3, st))));
        }
        for (int k = 0; k < 4; k++) {
            final boolean last = (k & 1) != 0;
            final boolean raise = k >= 2;
            String nm = (last ? "r" : "") + (raise ? "index" : "find");
            t.define(nm, PyBuiltin.method(t, nm, a -> found(find(s(a[0]), a, last), raise))
                    .with2((a0, a1) -> found(findIn(s(a0), strArg(a1, "find"), Py.NONE, Py.NONE, last), raise))
                    .with3((a0, a1, a2) -> found(findIn(s(a0), strArg(a1, "find"), a2, Py.NONE, last), raise))
                    .with4((a0, a1, a2, a3) -> found(findIn(s(a0), strArg(a1, "find"), a2, a3, last), raise)));
        }
        t.define("count", PyBuiltin.method(t, "count", a -> {
            if (a.length < 2 || a.length > 4) {
                throw Py.typeError("count() takes from 1 to 3 arguments (" + (a.length - 1) + " given)");
            }
            return count(a[0], a[1], a.length > 2 ? a[2] : Py.NONE, a.length > 3 ? a[3] : Py.NONE);
        }).with2((a0, a1) -> count(a0, a1, Py.NONE, Py.NONE)).with3((a0, a1, a2) -> count(a0, a1, a2, Py.NONE))
                .with4(TypeMethods::count));
        def1(t, "upper", a0 -> Py.str(mapCase(s(a0), 1)));
        def1(t, "lower", a0 -> Py.str(mapCase(s(a0), 0)));
        def1(t, "casefold", a0 -> Py.str(mapCase(s(a0), 4)));
        def1(t, "swapcase", a0 -> Py.str(mapCase(s(a0), 2)));
        def1(t, "title", a0 -> Py.str(mapCase(s(a0), 3)));
        def1(t, "capitalize", a0 -> {
            String v = s(a0);
            if (v.length() == 0) {
                return a0;
            }
            StringBuilder first = new StringBuilder();
            Unicode.TITLE_MAP.append(first, v.charAt(0));
            return Py.str(first.append(mapCase(v.substring(1), 0)).toString());
        });
        def1(t, "isdigit", a0 -> Py.bool(all(s(a0), Unicode.DIGIT)));
        def1(t, "isdecimal", a0 -> Py.bool(all(s(a0), Unicode.DECIMAL)));
        def1(t, "isnumeric", a0 -> Py.bool(all(s(a0), Unicode.NUMERIC)));
        def1(t, "isalpha", a0 -> Py.bool(all(s(a0), Unicode.ALPHA)));
        def1(t, "isalnum", a0 -> Py.bool(all(s(a0),
                Unicode.ALPHA | Unicode.DECIMAL | Unicode.DIGIT | Unicode.NUMERIC)));
        def1(t, "isspace", a0 -> Py.bool(all(s(a0), Unicode.SPACE)));
        def1(t, "isupper", a0 -> Py.bool(cased(s(a0), Unicode.UPPER, Unicode.LOWER)));
        def1(t, "islower", a0 -> Py.bool(cased(s(a0), Unicode.LOWER, Unicode.UPPER)));
        def1(t, "istitle", a0 -> Py.bool(isTitle(s(a0))));
        def1(t, "isprintable", a0 -> {
            String v = s(a0);
            for (int i = 0; i < v.length(); ) {
                int cp = v.codePointAt(i);
                if (!PyStr.isPrintable(cp)) {
                    return Py.FALSE;
                }
                i += Character.charCount(cp);
            }
            return Py.TRUE;
        });
        def1(t, "isascii", a0 -> {
            String v = s(a0);
            for (int i = 0; i < v.length(); i++) {
                if (v.charAt(i) > 127) {
                    return Py.FALSE;
                }
            }
            return Py.TRUE;
        });
        def1(t, "isidentifier", a0 -> {
            String v = s(a0);
            if (v.length() == 0 || !(Unicode.is(v.charAt(0), Unicode.ALPHA) || v.charAt(0) == '_')) {
                return Py.FALSE;
            }
            for (int i = 1; i < v.length(); i++) {
                if (!(Unicode.is(v.charAt(i), Unicode.ALPHA | Unicode.DECIMAL) || v.charAt(i) == '_')) {
                    return Py.FALSE;
                }
            }
            return Py.TRUE;
        });
        defOpt(t, "ljust", a -> pad(a, 0), null, (a0, a1) -> pad(a0, a1, null, 0), (a0, a1, a2) -> pad(a0, a1, a2, 0));
        defOpt(t, "rjust", a -> pad(a, 1), null, (a0, a1) -> pad(a0, a1, null, 1), (a0, a1, a2) -> pad(a0, a1, a2, 1));
        defOpt(t, "center", a -> pad(a, 2), null, (a0, a1) -> pad(a0, a1, null, 2), (a0, a1, a2) -> pad(a0, a1, a2, 2));
        def2(t, "zfill", (a0, a1) -> {
            String v = s(a0);
            int width = (int) Py.asLong(a1);
            if (v.length() >= width) {
                return a0;
            }
            String sign = v.length() > 0 && (v.charAt(0) == '-' || v.charAt(0) == '+') ? v.substring(0, 1) : "";
            StringBuilder sb = new StringBuilder(sign);
            for (int i = v.length(); i < width; i++) {
                sb.append('0');
            }
            return Py.str(sb.append(v.substring(sign.length())).toString());
        });
        def2(t, "partition", (a0, a1) -> {
            String v = s(a0);
            String sep = strArg(a1, "partition");
            int i = v.indexOf(sep);
            if (i < 0) {
                return PyTuple.of(a0, Py.EMPTY_STR, Py.EMPTY_STR);
            }
            return PyTuple.of(Py.str(v.substring(0, i)), a1, Py.str(v.substring(i + sep.length())));
        });
        def2(t, "rpartition", (a0, a1) -> {
            String v = s(a0);
            String sep = strArg(a1, "rpartition");
            int i = v.lastIndexOf(sep);
            if (i < 0) {
                return PyTuple.of(Py.EMPTY_STR, Py.EMPTY_STR, a0);
            }
            return PyTuple.of(Py.str(v.substring(0, i)), a1, Py.str(v.substring(i + sep.length())));
        });
        def2(t, "removeprefix", (a0, a1) -> {
            String v = s(a0);
            String p = strArg(a1, "removeprefix");
            return v.startsWith(p) ? Py.str(v.substring(p.length())) : a0;
        });
        def2(t, "removesuffix", (a0, a1) -> {
            String v = s(a0);
            String p = strArg(a1, "removesuffix");
            return p.length() > 0 && v.endsWith(p) ? Py.str(v.substring(0, v.length() - p.length())) : a0;
        });
        def(t, "expandtabs", a -> {
            String v = s(a[0]);
            int size = a.length > 1 ? (int) Py.asLong(a[1]) : 8;
            StringBuilder sb = new StringBuilder();
            int col = 0;
            for (int i = 0; i < v.length(); i++) {
                char c = v.charAt(i);
                if (c == '\t') {
                    int n = size <= 0 ? 0 : size - col % size;
                    for (int k = 0; k < n; k++) {
                        sb.append(' ');
                    }
                    col += n;
                } else {
                    sb.append(c);
                    col = c == '\n' || c == '\r' ? 0 : col + 1;
                }
            }
            return Py.str(sb.toString());
        });
        PyBuiltin format = PyBuiltin.methodKw(t, "format", (args, kw) -> {
            Object[] pos = new Object[args.length - kw.length - 1];
            System.arraycopy(args, 1, pos, 0, pos.length);
            PyDict named = kw.length == 0 ? null : new PyDict();
            for (int i = 0; i < kw.length; i++) {
                named.setItem(Py.str(kw[i]), args[args.length - kw.length + i]);
            }
            return Py.str(StrFormat.format(s(args[0]), pos, named));
        });
        // The positional calls, with no argument array per call: StrFormat
        // reads its arguments and keeps none of them, so they are lent.
        format.with1(a0 -> Py.str(StrFormat.format(s(a0), Py.NO_ARGS, null)));
        format.with2((a0, a1) -> {
            Object[] p = ArgArrays.take(1);
            p[0] = a1;
            String r = StrFormat.format(s(a0), p, null);
            ArgArrays.give(p);
            return Py.str(r);
        });
        format.with3((a0, a1, a2) -> {
            Object[] p = ArgArrays.take(2);
            p[0] = a1;
            p[1] = a2;
            String r = StrFormat.format(s(a0), p, null);
            ArgArrays.give(p);
            return Py.str(r);
        });
        format.with4((a0, a1, a2, a3) -> {
            Object[] p = ArgArrays.take(3);
            p[0] = a1;
            p[1] = a2;
            p[2] = a3;
            String r = StrFormat.format(s(a0), p, null);
            ArgArrays.give(p);
            return Py.str(r);
        });
        format.with5((a0, a1, a2, a3, a4) -> {
            Object[] p = ArgArrays.take(4);
            p[0] = a1;
            p[1] = a2;
            p[2] = a3;
            p[3] = a4;
            String r = StrFormat.format(s(a0), p, null);
            ArgArrays.give(p);
            return Py.str(r);
        });
        t.define("format", format);
        def2(t, "format_map", (a0, a1) -> Py.str(StrFormat.format(s(a0), Py.NO_ARGS, a1)));
        final PyBuiltin encode = PyBuiltin.methodKw(t, "encode", (a, kw) -> {
            // `s.encode()` and `s.encode("utf-8")`, bound without Args.
            if ((kw == null || kw.length == 0) && a.length <= 2 && a[0] instanceof String
                    && (a.length == 1 || a[1] instanceof String)) {
                return new PyBytes(Codecs.encodeShared((String) a[0], a.length == 1 ? "utf-8" : (String) a[1], "strict"));
            }
            Object[] p = Args.bind("encode", a, kw, new String[] {"self", "encoding", "errors"},
                    new Object[] {null, Py.str("utf-8"), Py.str("strict")});
            return new PyBytes(Codecs.encodeShared(s(p[0]), Py.toStr(p[1]), Py.toStr(p[2])));
        });
        // The same two calls without an argument array, for the method-call site.
        encode.with1(o -> new PyBytes(Codecs.encodeShared(s(o), "utf-8", "strict")));
        encode.with2((o, e) -> e instanceof String ? new PyBytes(Codecs.encodeShared(s(o), (String) e, "strict"))
                : encode.impl.call(new Object[] {o, e}, Py.NO_KW));
        t.define("encode", encode);
        def1(t, "__len__", a0 -> PyInt.of(Py.len(a0)));
        def2(t, "__contains__", (a0, a1) -> Py.bool(Py.obj(a0).contains(a1)));
        def2(t, "__getitem__", (a0, a1) -> Py.obj(a0).getItem(a1));
        t.define("maketrans", new PyStaticMethod(PyBuiltin.positional("maketrans", a -> {
            PyDict d = new PyDict();
            if (a.length == 1) {
                PyDict src = (PyDict) a[0];
                Object[] keys = src.keyArray();
                for (Object key : keys) {
                    Object k = key instanceof String ? PyInt.of(((String) key).codePointAt(0)) : key;
                    d.setItem(k, src.getItem(key));
                }
                return d;
            }
            String from = s(a[0]);
            String to = s(a[1]);
            for (int i = 0; i < from.length(); i++) {
                d.setItem(PyInt.of(from.charAt(i)), PyInt.of(to.charAt(i)));
            }
            if (a.length > 2) {
                String del = s(a[2]);
                for (int i = 0; i < del.length(); i++) {
                    d.setItem(PyInt.of(del.charAt(i)), Py.NONE);
                }
            }
            return d;
        })));
        def2(t, "translate", (a0, a1) -> {
            String v = s(a0);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < v.length(); i++) {
                int cp = v.codePointAt(i);
                if (cp > 0xffff) {
                    i++;
                }
                Object r;
                if (a1 instanceof PyDict && a1.getClass() == PyDict.class) {
                    // The usual table, from str.maketrans: most characters are not in
                    // it, and asking getItem raised a KeyError -- a filled-in stack
                    // trace -- for each of them. A dict subclass may define __missing__,
                    // so only the exact type is looked up directly.
                    r = ((PyDict) a1).getOrNull(PyInt.of(cp));
                    if (r == null) {
                        sb.appendCodePoint(cp);
                        continue;
                    }
                } else {
                    try {
                        r = Py.obj(a1).getItem(PyInt.of(cp));
                    } catch (PyException e) {
                        if (!e.matches(Py.LOOKUP_ERROR)) {
                            throw e;
                        }
                        sb.appendCodePoint(cp);
                        continue;
                    }
                }
                if (r == Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
                    continue;
                }
                if (Py.isInt(r)) {
                    sb.appendCodePoint((int) Py.asLong(r));
                } else {
                    sb.append(Py.toStr(r));
                }
            }
            return Py.str(sb.toString());
        });
    }

    // ---- list ------------------------------------------------------------

    private static PyList l(Object o) {
        if (!(o instanceof PyList)) {
            throw Py.typeError("descriptor requires a 'list' object but received a '" + Py.typeOf(o).name + "'");
        }
        return (PyList) o;
    }

    private static void installList() {
        PyType t = Py.LIST_TYPE;
        def2(t, "append", (a0, a1) -> {
            l(a0).append(a1);
            return Py.NONE;
        });
        def2(t, "extend", (a0, a1) -> {
            l(a0).extend(a1);
            return Py.NONE;
        });
        def3(t, "insert", (a0, a1, a2) -> {
            l(a0).insert(Py.index(a1), a2);
            return Py.NONE;
        });
        defOpt(t, "pop", a -> l(a[0]).pop(a.length > 1 ? Py.index(a[1]) : -1),
                a0 -> l(a0).pop(-1), (a0, a1) -> l(a0).pop(Py.index(a1)), null);
        def2(t, "remove", (a0, a1) -> {
            l(a0).remove(a1);
            return Py.NONE;
        });
        def2(t, "index", (a0, a1) -> PyInt.of(l(a0).index(a1)));
        def2(t, "count", (a0, a1) -> {
            PyList self = l(a0);
            int n = 0;
            for (int i = 0; i < self.size; i++) {
                if (Py.eqBool(self.get(i), a1)) {
                    n++;
                }
            }
            return PyInt.of(n);
        });
        defKw(t, "sort", (args, kw) -> {
            Args a = new Args("sort", args, kw).check(1, "key", "reverse");
            Object rev = a.kw("reverse");
            l(args[0]).sort(a.kw("key"), rev != null && Py.isTrue(rev));
            return Py.NONE;
        });
        def1(t, "reverse", a0 -> {
            l(a0).reverse();
            return Py.NONE;
        });
        def1(t, "clear", a0 -> {
            l(a0).clear();
            return Py.NONE;
        });
        def1(t, "copy", a0 -> new PyList(l(a0).toArray()));
        def1(t, "__len__", a0 -> PyInt.of(Py.len(a0)));
        def2(t, "__getitem__", (a0, a1) -> Py.obj(a0).getItem(a1));
        def3(t, "__setitem__", (a0, a1, a2) -> {
            Py.obj(a0).setItem(a1, a2);
            return Py.NONE;
        });
        def2(t, "__contains__", (a0, a1) -> Py.bool(Py.obj(a0).contains(a1)));
        def1(t, "__iter__", a0 -> Py.iter(a0));
    }

    private static void installTuple() {
        PyType t = Py.TUPLE_TYPE;
        def2(t, "count", (a0, a1) -> {
            Object[] items = ((PyTuple) a0).arr();
            int n = 0;
            for (Object item : items) {
                if (Py.eqBool(item, a1)) {
                    n++;
                }
            }
            return PyInt.of(n);
        });
        def2(t, "index", (a0, a1) -> {
            Object[] items = ((PyTuple) a0).arr();
            for (int i = 0; i < items.length; i++) {
                if (Py.eqBool(items[i], a1)) {
                    return PyInt.of(i);
                }
            }
            throw Py.valueError("tuple.index(x): x not in tuple");
        });
        def1(t, "__len__", a0 -> PyInt.of(Py.len(a0)));
        def2(t, "__getitem__", (a0, a1) -> Py.obj(a0).getItem(a1));
    }

    // ---- dict ------------------------------------------------------------

    private static PyDict d(Object o) {
        if (!(o instanceof PyDict)) {
            throw Py.typeError("descriptor requires a 'dict' object but received a '" + Py.typeOf(o).name + "'");
        }
        PyDict d = (PyDict) o;
        d.sync();
        return d;
    }

    private static void installDict() {
        PyType t = Py.DICT_TYPE;
        defOpt(t, "get", a -> {
            Object v = d(a[0]).getOrNull(a[1]);
            return v != null ? v : a.length > 2 ? a[2] : Py.NONE;
        }, null, (a0, a1) -> {
            Object v = d(a0).getOrNull(a1);
            return v != null ? v : Py.NONE;
        }, (a0, a1, a2) -> {
            Object v = d(a0).getOrNull(a1);
            return v != null ? v : a2;
        });
        def1(t, "keys", a0 -> new PyDictView(d(a0), 0));
        def1(t, "values", a0 -> new PyDictView(d(a0), 1));
        def1(t, "items", a0 -> new PyDictView(d(a0), 2));
        defOpt(t, "pop", a -> {
            Object v = d(a[0]).remove(a[1]);
            if (v == null) {
                if (a.length > 2) {
                    return a[2];
                }
                throw Py.keyError(a[1]);
            }
            return v;
        }, null, (a0, a1) -> {
            Object v = d(a0).remove(a1);
            if (v == null) {
                throw Py.keyError(a1);
            }
            return v;
        }, (a0, a1, a2) -> {
            Object v = d(a0).remove(a1);
            return v != null ? v : a2;
        });
        def(t, "popitem", a -> {
            PyDict self = d(a[0]);
            // An instance's __dict__ refills itself here; reading the
            // entries before that could answer a stale pair.
            self.sync();
            for (int i = self.used - 1; i >= 0; i--) {
                if (self.keys[i] != null) {
                    Object k = self.keys[i];
                    Object v = self.remove(k);
                    return PyTuple.of(k, v);
                }
            }
            throw Py.error(Py.KEY_ERROR, "popitem(): dictionary is empty");
        });
        defOpt(t, "setdefault", a -> setdefault(a[0], a[1], a.length > 2 ? a[2] : Py.NONE), null,
                (a0, a1) -> setdefault(a0, a1, Py.NONE), TypeMethods::setdefault);
        defKw(t, "update", (args, kw) -> {
            PyDict self = d(args[0]);
            int npos = args.length - kw.length;
            if (npos > 1) {
                self.update(args[1]);
            }
            for (int i = 0; i < kw.length; i++) {
                self.setItem(Py.str(kw[i]), args[npos + i]);
            }
            return Py.NONE;
        });
        def1(t, "clear", a0 -> {
            d(a0).clear();
            return Py.NONE;
        });
        def1(t, "copy", a0 -> d(a0).copy());
        t.define("fromkeys", new PyClassMethod(PyBuiltin.positional("fromkeys", a -> {
            PyDict r = new PyDict();
            Object v = a.length > 2 ? a[2] : Py.NONE;
            Object it = Py.iter(a[1]);
            for (Object k = Py.next(it); k != null; k = Py.next(it)) {
                r.setItem(k, v);
            }
            return r;
        })));
        def2(t, "__getitem__", (a0, a1) -> Py.obj(a0).getItem(a1));
        def3(t, "__setitem__", (a0, a1, a2) -> {
            Py.obj(a0).setItem(a1, a2);
            return Py.NONE;
        });
        def2(t, "__contains__", (a0, a1) -> Py.bool(Py.obj(a0).contains(a1)));
        def1(t, "__len__", a0 -> PyInt.of(Py.len(a0)));
        def1(t, "__iter__", a0 -> Py.iter(a0));
    }

    // ---- set -------------------------------------------------------------

    private static PySet st(Object o) {
        if (!(o instanceof PySet)) {
            throw Py.typeError("descriptor requires a 'set' object but received a '" + Py.typeOf(o).name + "'");
        }
        return (PySet) o;
    }

    private static void installSet() {
        PyType[] types = {Py.SET_TYPE, Py.FROZENSET_TYPE};
        for (PyType type : types) {
            PyType t = type;
            def(t, "union", a -> {
                PySet r = st(a[0]);
                for (int i = 1; i < a.length; i++) {
                    r = r.union(a[i]);
                }
                return r == a[0] ? r.copyAs(r.frozen) : r;
            });
            def(t, "intersection", a -> {
                PySet r = st(a[0]).copyAs(st(a[0]).frozen);
                for (int i = 1; i < a.length; i++) {
                    r = r.intersection(a[i]);
                }
                return r;
            });
            def(t, "difference", a -> {
                PySet r = st(a[0]).copyAs(st(a[0]).frozen);
                for (int i = 1; i < a.length; i++) {
                    r = r.difference(a[i]);
                }
                return r;
            });
            def2(t, "symmetric_difference", (a0, a1) -> st(a0).symmetricDifference(a1));
            def2(t, "issubset", (a0, a1) -> Py.bool(st(a0).isSubset(a1)));
            def2(t, "issuperset", (a0, a1) -> Py.bool(PySet.of(a1, true).isSubset(a0)));
            def2(t, "isdisjoint", (a0, a1) -> Py.bool(st(a0).intersection(a1).len() == 0));
            def1(t, "copy", a0 -> st(a0).copyAs(st(a0).frozen));
            def2(t, "__contains__", (a0, a1) -> Py.bool(Py.obj(a0).contains(a1)));
            def1(t, "__len__", a0 -> PyInt.of(Py.len(a0)));
        }
        PyType t = Py.SET_TYPE;
        def2(t, "add", (a0, a1) -> {
            st(a0).addItem(a1);
            return Py.NONE;
        });
        def2(t, "discard", (a0, a1) -> {
            st(a0).discard(a1);
            return Py.NONE;
        });
        def2(t, "remove", (a0, a1) -> {
            if (!st(a0).discard(a1)) {
                throw Py.keyError(a1);
            }
            return Py.NONE;
        });
        def1(t, "pop", a0 -> {
            return st(a0).pop();
        });
        def1(t, "clear", a0 -> {
            st(a0).clear();
            return Py.NONE;
        });
        def(t, "update", a -> {
            PySet self = st(a[0]);
            if (self.frozen) {
                throw Py.attributeError("'frozenset' object has no attribute 'update'");
            }
            for (int i = 1; i < a.length; i++) {
                self.update(a[i]);
            }
            return Py.NONE;
        });
        def2(t, "intersection_update", (a0, a1) -> {
            PySet self = st(a0);
            self.replaceWith(self.intersection(a1));
            return Py.NONE;
        });
        def2(t, "symmetric_difference_update", (a0, a1) -> {
            PySet self = st(a0);
            self.replaceWith(self.symmetricDifference(a1));
            return Py.NONE;
        });
        def2(t, "difference_update", (a0, a1) -> {
            PySet self = st(a0);
            Object it = Py.iter(a1);
            for (Object v = Py.next(it); v != null; v = Py.next(it)) {
                self.discard(v);
            }
            return Py.NONE;
        });
    }

    // ---- numbers ---------------------------------------------------------

    private static boolean little(Object order) {
        String o = Py.toStr(order);
        if ("little".equals(o)) {
            return true;
        }
        if ("big".equals(o)) {
            return false;
        }
        throw Py.valueError("byteorder must be either 'little' or 'big'");
    }

    private static byte[] toBytes(BigInteger v, long length, boolean little, boolean signed) {
        if (length < 0) {
            throw Py.valueError("length argument must be non-negative");
        }
        if (!signed && v.signum() < 0) {
            throw Py.error(Py.OVERFLOW_ERROR, "can't convert negative int to unsigned");
        }
        int bits = signed ? v.bitLength() + 1 : v.bitLength();
        if (bits > length * 8 && !(v.signum() == 0 && length == 0)) {
            throw Py.error(Py.OVERFLOW_ERROR, "int too big to convert");
        }
        byte[] two = v.toByteArray();
        byte[] r = new byte[(int) length];
        byte fill = (byte) (v.signum() < 0 ? 0xFF : 0);
        for (int i = 0; i < r.length; i++) {
            int src = two.length - 1 - i;
            byte bv = src >= 0 ? two[src] : fill;
            r[little ? i : r.length - 1 - i] = bv;
        }
        return r;
    }

    private static void installNumbers() {
        def(Py.INT_TYPE, "bit_length", a -> {
            if (a[0] instanceof Long) {
                long v = ((Long) a[0]).longValue();
                return PyInt.of(v == Long.MIN_VALUE ? 64 : 64 - Long.numberOfLeadingZeros(Math.abs(v)));
            }
            return PyInt.of(Py.intView(a[0]).toBig().abs().bitLength());
        });
        defKw(Py.INT_TYPE, "to_bytes", (args, kw) -> {
            Args a = new Args("to_bytes", args, kw).check(3, "length", "byteorder", "signed");
            return new PyBytes(toBytes(Py.intView(args[0]).toBig(), Py.asLong(a.get(1, "length", PyInt.of(1))),
                    little(a.get(2, "byteorder", Py.str("big"))), Py.isTrue(a.get(3, "signed", Py.FALSE))));
        });
        Py.INT_TYPE.define("from_bytes", new PyClassMethod(new PyBuiltin("from_bytes", (args, kw) -> {
            Args a = new Args("from_bytes", args, kw).check(3, "bytes", "byteorder", "signed");
            Object src = a.get(1, "bytes", null);
            byte[] b;
            if (src instanceof PyBytes) {
                b = ((PyBytes) src).value;
            } else {
                Object[] items = Py.toArray(src);
                b = new byte[items.length];
                for (int i = 0; i < b.length; i++) {
                    b[i] = (byte) Py.asLong(items[i]);
                }
            }
            if (little(a.get(2, "byteorder", Py.str("big")))) {
                byte[] r = new byte[b.length];
                for (int i = 0; i < b.length; i++) {
                    r[i] = b[b.length - 1 - i];
                }
                b = r;
            }
            BigInteger v = b.length == 0 ? BigInteger.ZERO
                    : Py.isTrue(a.get(3, "signed", Py.FALSE)) ? new BigInteger(b) : new BigInteger(1, b);
            Object cls = args[0];
            return cls == Py.INT_TYPE ? PyInt.of(v) : Py.call(cls, PyInt.of(v)); //NOPMD CompareObjectsWithEquals - identity is meant
        })));
        def(Py.INT_TYPE, "as_integer_ratio", a -> Py.tuple(a[0], PyInt.of(1)));
        def(Py.INT_TYPE, "is_integer", a -> Py.TRUE);
        def(Py.INT_TYPE, "bit_count", a -> PyInt.of(Py.intView(a[0]).toBig().abs().bitCount()));
        def(Py.INT_TYPE, "conjugate", a -> a[0]);
        prop(Py.INT_TYPE, "real", a -> a[0]);
        prop(Py.INT_TYPE, "imag", a -> PyInt.of(0));
        prop(Py.INT_TYPE, "numerator", a -> a[0]);
        prop(Py.INT_TYPE, "denominator", a -> PyInt.of(1));
        prop(Py.FLOAT_TYPE, "real", a -> a[0]);
        prop(Py.FLOAT_TYPE, "imag", a -> Py.ofFloat(0.0));
        def(Py.INT_TYPE, "__index__", a -> a[0]);
        def(Py.INT_TYPE, "__int__", a -> a[0]);
        def(Py.INT_TYPE, "__float__", a -> Py.ofFloat(Py.asDouble(a[0])));
        def(Py.FLOAT_TYPE, "is_integer", a -> {
            double v = Py.asDouble(a[0]);
            return Py.bool(!Double.isInfinite(v) && v == Math.floor(v));
        });
        def(Py.FLOAT_TYPE, "as_integer_ratio", a -> floatRatio(Py.asDouble(a[0])));
        def(Py.FLOAT_TYPE, "__float__", a -> a[0]);
        def(Py.FLOAT_TYPE, "__int__", a -> Builtins.toInt(a[0]));
        def(Py.FLOAT_TYPE, "conjugate", a -> a[0]);
    }

    private static void prop(PyType t, String name, PyBuiltin.Positional body) {
        t.define(name, new PyProperty(PyBuiltin.positional(name, body), null, null));
    }

    /// The exact fraction a double holds, in lowest terms.
    private static Object floatRatio(double v) {
        if (Double.isNaN(v)) {
            throw Py.valueError("cannot convert NaN to integer ratio");
        }
        if (Double.isInfinite(v)) {
            throw Py.error(Py.OVERFLOW_ERROR, "cannot convert Infinity to integer ratio");
        }
        long bits = Double.doubleToLongBits(v);
        int exp = (int) ((bits >> 52) & 0x7ff);
        long mant = bits & ((1L << 52) - 1);
        if (exp == 0) {
            exp = 1;
        } else {
            mant |= 1L << 52;
        }
        exp -= 1075;
        if (mant == 0) {
            return Py.tuple(PyInt.of(0), PyInt.of(1));
        }
        while ((mant & 1) == 0 && exp < 0) {
            mant >>= 1;
            exp++;
        }
        if (bits < 0) {
            mant = -mant;
        }
        if (exp >= 0) {
            return Py.tuple(PyInt.of(BigInteger.valueOf(mant).shiftLeft(exp)), PyInt.of(1));
        }
        return Py.tuple(PyInt.of(mant), PyInt.of(BigInteger.valueOf(1).shiftLeft(-exp)));
    }
}
