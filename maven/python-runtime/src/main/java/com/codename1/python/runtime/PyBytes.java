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

/// Python's `bytes`, immutable.
public final class PyBytes extends PyObject {
    private static final String HEX_DIGITS = "0123456789abcdef";

    final byte[] value;

    public PyBytes(byte[] value) {
        this.value = value;
    }

    /// The empty and the one-byte values, shared as CPython shares them: a
    /// tokenizer's `s[j:j + 1]` (pdfminer's psparser, once per character)
    /// otherwise allocates a byte array and a bytes object every time.
    private static final PyBytes[] SMALL = new PyBytes[257];

    /// `v[lo:hi]` as a new bytes, or the shared value for zero or one byte.
    static PyBytes range(byte[] v, int lo, int hi) {
        int n = hi <= lo ? 0 : hi - lo;
        if (n <= 1) {
            int k = n == 0 ? 256 : v[lo] & 0xff;
            PyBytes b = SMALL[k];
            if (b == null) {
                b = new PyBytes(n == 0 ? new byte[0] : new byte[] {v[lo]});
                SMALL[k] = b;
            }
            return b;
        }
        byte[] out = new byte[n];
        System.arraycopy(v, lo, out, 0, n);
        return new PyBytes(out);
    }

    @Override
    public PyType type() {
        return Py.BYTES_TYPE;
    }

    public byte[] bytes() {
        byte[] r = new byte[value.length];
        System.arraycopy(value, 0, r, 0, r.length);
        return r;
    }

    @Override
    public Object toJava() {
        return bytes();
    }

    @Override
    public int len() {
        return value.length;
    }

    @Override
    public boolean isTrue() {
        return value.length != 0;
    }

    @Override
    public String repr() {
        boolean sq = false;
        boolean dq = false;
        for (byte x : value) {
            sq |= x == '\'';
            dq |= x == '"';
        }
        char q = sq && !dq ? '"' : '\'';
        StringBuilder sb = new StringBuilder("b");
        sb.append(q);
        for (byte e : value) {
            int c = e & 0xff;
            if (c == q || c == '\\') {
                sb.append('\\').append((char) c);
            } else if (c == '\n') {
                sb.append("\\n");
            } else if (c == '\r') {
                sb.append("\\r");
            } else if (c == '\t') {
                sb.append("\\t");
            } else if (c < 0x20 || c >= 0x7f) {
                sb.append("\\x");
                PyStr.hex(sb, c, 2);
            } else {
                sb.append((char) c);
            }
        }
        return sb.append(q).toString();
    }

    @Override
    public long hash() {
        long h = 0;
        for (byte e : value) {
            h = h * 31 + e;
        }
        return h;
    }

    /// The bytes of a bytes-like object (bytes, bytearray, memoryview), or
    /// null for anything else.
    static byte[] like(Object o) {
        if (o instanceof PyBytes) {
            return ((PyBytes) o).value;
        }
        if (o instanceof PyByteArray) {
            return ((PyByteArray) o).bytes();
        }
        if (o instanceof PyMemoryView) {
            return ((PyMemoryView) o).bytes();
        }
        return null;
    }

    /// An iterable of ints in range(0, 256), as bytes.
    static byte[] fromInts(Object o) {
        Object[] items = Py.toArray(o);
        byte[] r = new byte[items.length];
        for (int i = 0; i < items.length; i++) {
            if (!Py.isInt(items[i])) {
                throw Py.typeError("'" + Py.typeOf(items[i]).name + "' object cannot be interpreted as an integer");
            }
            long v = Py.asLong(items[i]);
            if (v < 0 || v > 255) {
                throw Py.valueError("byte must be in range(0, 256)");
            }
            r[i] = (byte) v;
        }
        return r;
    }

    static boolean same(byte[] a, byte[] b) {
        if (a.length != b.length) {
            return false;
        }
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) {
                return false;
            }
        }
        return true;
    }

    /// Unsigned lexicographic order.
    static int compare(byte[] a, byte[] b) {
        int n = Math.min(a.length, b.length);
        for (int i = 0; i < n; i++) {
            int d = (a[i] & 0xff) - (b[i] & 0xff);
            if (d != 0) {
                return d;
            }
        }
        return a.length - b.length;
    }

    static int indexOf(byte[] hay, byte[] needle) {
        for (int i = 0; i + needle.length <= hay.length; i++) {
            if (matchesAt(hay, i, needle)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean matchesAt(byte[] hay, int i, byte[] needle) {
        for (int j = 0; j < needle.length; j++) {
            if (hay[i + j] != needle[j]) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean contains(Object x) {
        byte[] b = like(x);
        if (b != null) {
            return indexOf(value, b) >= 0;
        }
        if (!Py.isInt(x)) {
            throw Py.typeError("a bytes-like object is required, not '" + Py.typeOf(x).name + "'");
        }
        long v = Py.asLong(x);
        if (v < 0 || v > 255) {
            throw Py.valueError("byte must be in range(0, 256)");
        }
        for (byte e : value) {
            if ((e & 0xff) == v) {
                return true;
            }
        }
        return false;
    }

    @Override
    public Object eq(Object o) {
        byte[] b = like(o);
        return b == null ? null : Py.bool(same(value, b));
    }

    @Override
    public Object lt(Object o) {
        byte[] b = like(o);
        return b == null ? null : Py.bool(compare(value, b) < 0);
    }

    @Override
    public Object le(Object o) {
        byte[] b = like(o);
        return b == null ? null : Py.bool(compare(value, b) <= 0);
    }

    @Override
    public Object gt(Object o) {
        byte[] b = like(o);
        return b == null ? null : Py.bool(compare(value, b) > 0);
    }

    @Override
    public Object ge(Object o) {
        byte[] b = like(o);
        return b == null ? null : Py.bool(compare(value, b) >= 0);
    }

    @Override
    public Object mul(Object o) {
        if (!(Py.isInt(o))) {
            return null;
        }
        long n = Math.max(0, Py.asLong(o));
        byte[] r = new byte[(int) (value.length * n)];
        PyList.repeat(value, r, value.length, r.length);
        return new PyBytes(r);
    }

    @Override
    public Object rmul(Object o) {
        return mul(o);
    }

    @Override
    public Object add(Object o) {
        byte[] b = like(o);
        if (b == null) {
            // Concatenation, not addition: only a class of the program's
            // own may still answer through __radd__.
            if (o instanceof PyInstance) {
                return null;
            }
            throw Py.typeError("can't concat " + Py.typeOf(o).name + " to bytes");
        }
        byte[] r = new byte[value.length + b.length];
        System.arraycopy(value, 0, r, 0, value.length);
        System.arraycopy(b, 0, r, value.length, b.length);
        return new PyBytes(r);
    }

    @Override
    public Object getItem(Object key) {
        if (key instanceof PySlice) {
            int[] r = ((PySlice) key).indices(value.length);
            int n = PySlice.length(r);
            if (r[2] == 1) {
                // A plain slice is one block copy, not a checked store per element.
                return range(value, r[0], r[0] + n);
            }
            byte[] out = new byte[n];
            for (int i = 0, j = r[0]; i < n; i++, j += r[2]) {
                out[i] = value[j];
            }
            return new PyBytes(out);
        }
        long i = Py.subscript(key);
        if (i < 0) {
            i += value.length;
        }
        if (i < 0 || i >= value.length) {
            throw Py.indexError("index out of range");
        }
        return PyInt.of(value[(int) i] & 0xff);
    }

    @Override
    public Object iter() {
        return new PyIter(value.length) {
            @Override
            Object at(int i) {
                return PyInt.of(value[i] & 0xff);
            }
        };
    }

    /// `v.hex()`: two digits a byte, straight from the table (the general
    /// digit writer measures how many digits each value needs first).
    /// Measured against ASCII bytes made a str by `new String(byte[])`: the
    /// constructor's charset handling cost more than the appends. Measured again
    /// against a byte table and `new String(out, 0, n, "ISO-8859-1")`: slower
    /// still on ParparVM -- every store into the result was bounds checked and
    /// the decode copied once more -- where the builder's appends are inlined.
    static String hexOf(byte[] v) {
        StringBuilder sb = new StringBuilder(v.length * 2);
        for (byte x : v) {
            sb.append(HEX_DIGITS.charAt(x >> 4 & 15)).append(HEX_DIGITS.charAt(x & 15));
        }
        return sb.toString();
    }

    static void install() {
        final PyBuiltin decode = PyBuiltin.methodKw(Py.BYTES_TYPE, "decode", (a, kw) -> {
            // `b.decode()` and `b.decode("utf-8")`, bound without Args.
            if ((kw == null || kw.length == 0) && a.length <= 2 && a[0] instanceof PyBytes
                    && (a.length == 1 || a[1] instanceof String)) {
                return Codecs.decodeKeep(((PyBytes) a[0]).value, a.length == 1 ? "utf-8" : (String) a[1], "strict");
            }
            Object[] p = Args.bind("decode", a, kw, new String[] {"self", "encoding", "errors"},
                    new Object[] {null, Py.str("utf-8"), Py.str("strict")});
            return Py.str(Codecs.decodeKeep(((PyBytes) p[0]).value, Py.toStr(p[1]), Py.toStr(p[2])));
        });
        // `b.decode()` and `b.decode("utf-8")` once more, without an argument array: the
        // method-call site hands a builtin its receiver and argument directly.
        decode.with1(b -> b instanceof PyBytes ? Codecs.decodeKeep(((PyBytes) b).value, "utf-8", "strict")
                : decode.impl.call(new Object[] {b}, Py.NO_KW));
        decode.with2((b, e) -> b instanceof PyBytes && e instanceof String
                ? Codecs.decodeKeep(((PyBytes) b).value, (String) e, "strict")
                : decode.impl.call(new Object[] {b, e}, Py.NO_KW));
        Py.BYTES_TYPE.define("decode", decode);
        PyBuiltin hex = PyBuiltin.methodKw(Py.BYTES_TYPE, "hex", (args, kw) -> {
            Object[] p = Args.bind("hex", args, kw, new String[] {"self", "sep", "bytes_per_sep"},
                    new Object[] {null, Py.NONE, PyInt.of(1)});
            byte[] v = self(p[0]).value;
            String sep = null;
            if (p[1] != Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
                byte[] sb = like(p[1]);
                sep = sb == null ? Py.toStr(p[1]) : sb.length == 1 ? String.valueOf((char) (sb[0] & 0xff)) : "--";
                if (sep.length() != 1) {
                    throw Py.valueError("sep must be length 1.");
                }
                if (sep.charAt(0) > 127) {
                    throw Py.valueError("sep must be ASCII.");
                }
            }
            long per = Py.asLong(p[2]);
            int group = (int) Math.min(Math.abs(per), Integer.MAX_VALUE);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < v.length; i++) {
                if (sep != null && group > 0 && i > 0) {
                    // A positive count groups from the right, a negative one from the left.
                    boolean boundary = per > 0 ? (v.length - i) % group == 0 : i % group == 0;
                    if (boundary) {
                        sb.append(sep);
                    }
                }
                PyStr.hex(sb, v[i] & 0xff, 2);
            }
            return Py.str(sb.toString());
        });
        // `b.hex()`, as every hexdigest() asks it: no separator to bind, so no
        // argument arrays and no defaults built per call.
        hex.with1(b -> Py.str(hexOf(self(b).value)));
        Py.BYTES_TYPE.define("hex", hex);
        installLatin1Delegates();
        Py.BYTES_TYPE.define("fromhex", new PyClassMethod(PyBuiltin.fixed2("fromhex", (a0, a1) -> {
            String h = Py.toStr(a1);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            int i = 0;
            while (i < h.length()) {
                char c = h.charAt(i);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    i++;
                    continue;
                }
                int hi = Character.digit(c, 16);
                int lo = i + 1 < h.length() ? Character.digit(h.charAt(i + 1), 16) : -1;
                if (hi < 0 || lo < 0) {
                    throw Py.valueError("non-hexadecimal number found in fromhex() arg at position "
                            + (hi < 0 ? i : i + 1));
                }
                out.write(hi * 16 + lo);
                i += 2;
            }
            return new PyBytes(out.toByteArray());
        })));
        Py.BYTES_TYPE.define("upper", PyBuiltin.method1(Py.BYTES_TYPE, "upper", a0 -> asciiCase((PyBytes) a0, true)));
        Py.BYTES_TYPE.define("lower", PyBuiltin.method1(Py.BYTES_TYPE, "lower", a0 -> asciiCase((PyBytes) a0, false)));
        Py.BYTES_TYPE.define("isdigit", PyBuiltin.method1(Py.BYTES_TYPE, "isdigit", a0 -> Py.bool(allAscii((PyBytes) a0, "0123456789"))));
        Py.BYTES_TYPE.define("isalpha", PyBuiltin.method1(Py.BYTES_TYPE, "isalpha", a0 -> Py.bool(allAscii((PyBytes) a0, LETTERS))));
        Py.BYTES_TYPE.define("isalnum", PyBuiltin.method1(Py.BYTES_TYPE, "isalnum", a0 -> Py.bool(allAscii((PyBytes) a0, LETTERS + "0123456789"))));
        Py.BYTES_TYPE.define("isspace", PyBuiltin.method1(Py.BYTES_TYPE, "isspace", a0 -> Py.bool(allAscii((PyBytes) a0, " \t\n\r\u000b\f"))));
        installAsciiText();
        Py.BYTES_TYPE.factory = (t, args, kw) -> args.length == 0 ? new PyBytes(new byte[0]) : fromOne(t, args[0]);
        Py.BYTES_TYPE.unary = x -> fromOne(Py.BYTES_TYPE, x);
    }

    /// `t(x)` for bytes or a subclass `t`.
    static Object fromOne(PyType t, Object x) {
        {
            if (x instanceof String) {
                return new PyBytes(Utf8.encode(((String) x)));
            }
            if (Py.isInt(x)) {
                return new PyBytes(new byte[(int) Py.asLong(x)]);
            }
            if (x instanceof PyBytes && t == Py.BYTES_TYPE) { //NOPMD CompareObjectsWithEquals - identity is meant
                // bytes(b) is b: it cannot change. Hashing and I/O code calls
                // this on every buffer it is handed.
                return x;
            }
            if (x instanceof PyJavaObject && ((PyJavaObject) x).value instanceof byte[]) {
                // A Java byte[] (a digest, a signature) is signed only in how
                // Java reads it; its bits are the bytes.
                return new PyBytes(((byte[]) ((PyJavaObject) x).value).clone());
            }
            if (x instanceof PyByteArray) {
                return new PyBytes(((PyByteArray) x).bytes());
            }
            if (x instanceof PyMemoryView) {
                return new PyBytes(((PyMemoryView) x).bytes().clone());
            }
            Object[] items = Py.toArray(x);
            byte[] r = new byte[items.length];
            for (int i = 0; i < items.length; i++) {
                long v = Py.asLong(items[i]);
                if (v < 0 || v > 255) {
                    throw Py.valueError("bytes must be in range(0, 256)");
                }
                r[i] = (byte) v;
            }
            return new PyBytes(r);
        }
    }

    private static boolean isUpper(int c) {
        return c >= 'A' && c <= 'Z';
    }

    private static boolean isLower(int c) {
        return c >= 'a' && c <= 'z';
    }

    private static PyBytes self(Object o) {
        if (!(o instanceof PyBytes)) {
            throw Py.typeError("descriptor requires a 'bytes' object but received a '" + Py.typeOf(o).name + "'");
        }
        return (PyBytes) o;
    }

    /// The case and translation methods, which see only ASCII letters.
    private static void installAsciiText() {
        PyType t = Py.BYTES_TYPE;
        t.define("maketrans", new PyStaticMethod(PyBuiltin.positional("maketrans", a -> {
            if (a.length != 2) {
                throw Py.typeError("maketrans expected 2 arguments, got " + a.length);
            }
            byte[] from = like(a[0]);
            byte[] to = like(a[1]);
            if (from == null || to == null) {
                throw Py.typeError("a bytes-like object is required, not '"
                        + Py.typeOf(from == null ? a[0] : a[1]).name + "'");
            }
            if (from.length != to.length) {
                throw Py.valueError("maketrans arguments must have same length");
            }
            byte[] table = new byte[256];
            for (int i = 0; i < 256; i++) {
                table[i] = (byte) i;
            }
            for (int i = 0; i < from.length; i++) {
                table[from[i] & 0xff] = to[i];
            }
            return new PyBytes(table);
        })));
        t.define("translate", PyBuiltin.methodKw(t, "translate", (args, kw) -> {
            Object[] p = Args.bind("translate", args, kw, new String[] {"self", "table", "delete"},
                    new Object[] {null, null, new PyBytes(new byte[0])});
            byte[] v = self(p[0]).value;
            byte[] table = null;
            if (p[1] != Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
                table = like(p[1]);
                if (table == null) {
                    throw Py.typeError("a bytes-like object is required, not '" + Py.typeOf(p[1]).name + "'");
                }
                if (table.length != 256) {
                    throw Py.valueError("translation table must be 256 characters long");
                }
            }
            byte[] del = like(p[2]);
            if (del == null) {
                throw Py.typeError("a bytes-like object is required, not '" + Py.typeOf(p[2]).name + "'");
            }
            boolean[] drop = new boolean[256];
            for (byte e : del) {
                drop[e & 0xff] = true;
            }
            byte[] out = new byte[v.length];
            int n = 0;
            for (byte el : v) {
                int c = el & 0xff;
                if (!drop[c]) {
                    out[n++] = table == null ? el : table[c];
                }
            }
            if (n != out.length) {
                byte[] cut = new byte[n];
                System.arraycopy(out, 0, cut, 0, n);
                out = cut;
            }
            return new PyBytes(out);
        }));
        t.define("isascii", PyBuiltin.method1(t, "isascii", a0 -> {
            byte[] v = self(a0).value;
            for (byte e : v) {
                if (e < 0) {
                    return Py.FALSE;
                }
            }
            return Py.TRUE;
        }));
        t.define("islower", PyBuiltin.method1(t, "islower", a0 -> Py.bool(cased(self(a0).value, false))));
        t.define("isupper", PyBuiltin.method1(t, "isupper", a0 -> Py.bool(cased(self(a0).value, true))));
        t.define("istitle", PyBuiltin.method1(t, "istitle", a0 -> {
            byte[] v = self(a0).value;
            boolean cased = false;
            boolean prevCased = false;
            for (byte e : v) {
                int c = e & 0xff;
                if (isUpper(c)) {
                    if (prevCased) {
                        return Py.FALSE;
                    }
                    prevCased = true;
                    cased = true;
                } else if (isLower(c)) {
                    if (!prevCased) {
                        return Py.FALSE;
                    }
                    prevCased = true;
                    cased = true;
                } else {
                    prevCased = false;
                }
            }
            return Py.bool(cased);
        }));
        t.define("swapcase", PyBuiltin.method1(t, "swapcase", a0 -> {
            byte[] v = self(a0).value;
            byte[] r = new byte[v.length];
            for (int i = 0; i < v.length; i++) {
                int c = v[i] & 0xff;
                r[i] = (byte) (isUpper(c) ? c + 32 : isLower(c) ? c - 32 : c);
            }
            return new PyBytes(r);
        }));
        t.define("capitalize", PyBuiltin.method1(t, "capitalize", a0 -> {
            byte[] v = self(a0).value;
            byte[] r = new byte[v.length];
            for (int i = 0; i < v.length; i++) {
                int c = v[i] & 0xff;
                if (i == 0) {
                    r[i] = (byte) (isLower(c) ? c - 32 : c);
                } else {
                    r[i] = (byte) (isUpper(c) ? c + 32 : c);
                }
            }
            return new PyBytes(r);
        }));
        t.define("title", PyBuiltin.method1(t, "title", a0 -> {
            byte[] v = self(a0).value;
            byte[] r = new byte[v.length];
            boolean prevCased = false;
            for (int i = 0; i < v.length; i++) {
                int c = v[i] & 0xff;
                if (isLower(c)) {
                    r[i] = (byte) (prevCased ? c : c - 32);
                    prevCased = true;
                } else if (isUpper(c)) {
                    r[i] = (byte) (prevCased ? c + 32 : c);
                    prevCased = true;
                } else {
                    r[i] = (byte) c;
                    prevCased = false;
                }
            }
            return new PyBytes(r);
        }));
    }

    /// Whether `v` has a cased letter and every one is upper (or lower) case.
    private static boolean cased(byte[] v, boolean upper) {
        boolean any = false;
        for (byte e : v) {
            int c = e & 0xff;
            if (upper ? isLower(c) : isUpper(c)) {
                return false;
            }
            if (isUpper(c) || isLower(c)) {
                any = true;
            }
        }
        return any;
    }

    private static final String LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

    /// The str methods whose bytes versions behave identically on a Latin-1
    /// view of the bytes (one char per byte); their results map back.
    private static final String[] LATIN1_DELEGATES = {"strip", "lstrip", "rstrip", "split", "rsplit", "startswith",
        "endswith", "find", "rfind", "index", "rindex", "count", "replace", "join", "partition", "rpartition",
        "removeprefix", "removesuffix", "splitlines", "center", "ljust", "rjust", "zfill", "expandtabs"};

    private static void installLatin1Delegates() {
        for (String e : LATIN1_DELEGATES) {
            final String name = e;
            final int search = searchKind(name);
            Py.BYTES_TYPE.define(name, PyBuiltin.methodKw(Py.BYTES_TYPE, name, (args, kw) -> {
                if (search != 0 && args.length >= 2 && args.length <= 4 && kw.length == 0) {
                    Object r = searched(search, args);
                    if (r != null) {
                        return r;
                    }
                }
                Object[] mapped = new Object[args.length];
                for (int k = 0; k < args.length; k++) {
                    Object v = args[k];
                    if ("join".equals(name) && k == 1 && !(v instanceof PyBytes)) {
                        // Any iterable of bytes: materialise it so each item maps.
                        v = new PyList(Py.toArray(v));
                    }
                    mapped[k] = toLatin1(v);
                }
                Object m = Py.STR_TYPE.lookup(name);
                return fromLatin1(Py.obj(m).call(mapped, kw));
            }));
        }
    }

    /// Which of the searches [#searched] answers `name` is, 0 for none of them.
    private static int searchKind(String name) {
        if ("startswith".equals(name)) {
            return 1;
        }
        if ("endswith".equals(name)) {
            return 2;
        }
        if ("find".equals(name)) {
            return 3;
        }
        if ("rfind".equals(name)) {
            return 4;
        }
        if ("count".equals(name)) {
            return 5;
        }
        return 0;
    }

    /// A search of one bytes value for another, with no range, done on the bytes
    /// themselves; null for any other call, which goes the long way. That way maps
    /// the whole receiver to text first, so testing how a file starts
    /// (`data.startswith(b"%PDF-")`, and a type sniffer asks that a dozen times)
    /// copied the file twice per question.
    ///
    /// The optional start and end are taken as slice bounds, the way CPython's
    /// `ADJUST_INDICES` takes them. A tokenizer scans a buffer with
    /// `data.find(b">>", pos)`; that form used to copy the whole buffer to text
    /// on every call, which made scanning a file quadratic in its size.
    private static Object searched(int kind, Object[] args) {
        byte[] h = like(args[0]);
        if (h == null) {
            return null;
        }
        Object arg = args[1];
        int lo = 0;
        int hi = h.length;
        if (args.length > 2) {
            long[] r = window(h.length, args);
            if (r.length == 0) {
                return null;
            }
            lo = (int) r[0];
            hi = (int) r[1];
            if (lo > h.length) {
                // Past the end: nothing is found, not even an empty needle.
                return kind <= 2 ? Py.FALSE : kind == 5 ? PyInt.of(0) : PyInt.of(-1);
            }
        }
        if (kind >= 3 && arg instanceof Long) {
            long v = ((Long) arg).longValue();
            if (v < 0 || v > 255) {
                return null;
            }
            arg = new PyBytes(new byte[] {(byte) v});
        }
        if (lo != 0 || hi != h.length) {
            return searchedIn(kind, h, lo, hi, arg);
        }
        if (kind <= 2 && arg instanceof PyTuple) {
            Object[] each = ((PyTuple) arg).arr();
            for (Object one : each) {
                if (like(one) == null) {
                    return null;
                }
            }
            for (Object one : each) {
                byte[] n = like(one);
                if (matchesAt(h, n, kind == 1 ? 0 : h.length - n.length)) {
                    return Py.TRUE;
                }
            }
            return Py.FALSE;
        }
        byte[] n = like(arg);
        if (n == null) {
            return null;
        }
        if (kind == 1) {
            return Py.bool(matchesAt(h, n, 0));
        }
        if (kind == 2) {
            return Py.bool(matchesAt(h, n, h.length - n.length));
        }
        if (n.length == 0) {
            return null;
        }
        if (kind == 3) {
            for (int i = 0; i + n.length <= h.length; i++) {
                if (h[i] == n[0] && matchesAt(h, n, i)) {
                    return PyInt.of(i);
                }
            }
            return PyInt.of(-1);
        }
        if (kind == 4) {
            for (int i = h.length - n.length; i >= 0; i--) {
                if (h[i] == n[0] && matchesAt(h, n, i)) {
                    return PyInt.of(i);
                }
            }
            return PyInt.of(-1);
        }
        int count = 0;
        int i = 0;
        while (i + n.length <= h.length) {
            if (h[i] == n[0] && matchesAt(h, n, i)) {
                count++;
                i += n.length;
            } else {
                i++;
            }
        }
        return PyInt.of(count);
    }

    /// The start and end of a ranged search, clamped as slice bounds except that
    /// a start past the end is kept so the caller can answer it; empty when
    /// either is neither an int nor None.
    private static final long[] NO_WINDOW = new long[0];

    private static long[] window(int len, Object[] args) {
        long lo = 0;
        long hi = len;
        Object a = args[2];
        if (a instanceof Long) {
            lo = ((Long) a).longValue();
            if (lo < 0) {
                lo = Math.max(0, lo + len);
            }
        } else if (a != Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
            return NO_WINDOW;
        }
        if (args.length > 3) {
            Object b = args[3];
            if (b instanceof Long) {
                hi = ((Long) b).longValue();
                hi = hi < 0 ? Math.max(0, hi + len) : Math.min(hi, len);
            } else if (b != Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
                return NO_WINDOW;
            }
        }
        return new long[] {lo, hi};
    }

    /// [#searched] over `h[lo:hi]`, `lo` at most the length; null for what it
    /// leaves to the long way (a tuple of prefixes, an empty needle).
    private static Object searchedIn(int kind, byte[] h, int lo, int hi, Object arg) {
        byte[] n = like(arg);
        if (n == null || n.length == 0) {
            return null;
        }
        if (kind == 1) {
            return Py.bool(hi - lo >= n.length && matchesAt(h, n, lo));
        }
        if (kind == 2) {
            return Py.bool(hi - lo >= n.length && matchesAt(h, n, hi - n.length));
        }
        if (kind == 3) {
            byte first = n[0];
            for (int i = lo; i + n.length <= hi; i++) {
                if (h[i] == first && matchesAt(h, n, i)) {
                    return PyInt.of(i);
                }
            }
            return PyInt.of(-1);
        }
        if (kind == 4) {
            for (int i = hi - n.length; i >= lo; i--) {
                if (h[i] == n[0] && matchesAt(h, n, i)) {
                    return PyInt.of(i);
                }
            }
            return PyInt.of(-1);
        }
        int count = 0;
        int i = lo;
        while (i + n.length <= hi) {
            if (h[i] == n[0] && matchesAt(h, n, i)) {
                count++;
                i += n.length;
            } else {
                i++;
            }
        }
        return PyInt.of(count);
    }

    private static boolean matchesAt(byte[] h, byte[] n, int at) {
        if (at < 0 || at + n.length > h.length) {
            return false;
        }
        for (int i = 0; i < n.length; i++) {
            if (h[at + i] != n[i]) {
                return false;
            }
        }
        return true;
    }

    private static Object toLatin1(Object o) {
        byte[] v = like(o);
        if (v != null) {
            return Codecs.latin1(v, 0, v.length);
        }
        if (o instanceof String) {
            throw Py.typeError("a bytes-like object is required, not 'str'");
        }
        if (o instanceof PyTuple || o instanceof PyList) {
            Object[] items = Py.toArray(o);
            Object[] r = new Object[items.length];
            for (int i = 0; i < items.length; i++) {
                r[i] = toLatin1(items[i]);
            }
            return o instanceof PyTuple ? new PyTuple(r) : new PyList(r);
        }
        return o;
    }

    private static Object fromLatin1(Object o) {
        if (o instanceof String) {
            String s = ((String) o);
            byte[] b = new byte[s.length()];
            for (int i = 0; i < b.length; i++) {
                b[i] = (byte) s.charAt(i);
            }
            return new PyBytes(b);
        }
        if (o instanceof PyTuple || o instanceof PyList) {
            Object[] items = Py.toArray(o);
            Object[] r = new Object[items.length];
            for (int i = 0; i < items.length; i++) {
                r[i] = fromLatin1(items[i]);
            }
            return o instanceof PyTuple ? new PyTuple(r) : new PyList(r);
        }
        return o;
    }

    private static Object asciiCase(PyBytes b, boolean upper) {
        byte[] r = new byte[b.value.length];
        for (int i = 0; i < r.length; i++) {
            byte c = b.value[i];
            if (upper && c >= 'a' && c <= 'z') {
                c = (byte) (c - 32);
            } else if (!upper && c >= 'A' && c <= 'Z') {
                c = (byte) (c + 32);
            }
            r[i] = c;
        }
        return new PyBytes(r);
    }

    private static boolean allAscii(PyBytes b, String set) {
        if (b.value.length == 0) {
            return false;
        }
        for (int i = 0; i < b.value.length; i++) {
            if (set.indexOf((char) (b.value[i] & 0xff)) < 0) {
                return false;
            }
        }
        return true;
    }
}
