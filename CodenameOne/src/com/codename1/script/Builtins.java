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
package com.codename1.script;

import com.codename1.util.MathUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;

/// The library both dialects share: methods of strings, lists and maps, the global
/// functions, and the `math` and `json` modules.
@SuppressWarnings({"PMD.CyclomaticComplexity", "PMD.NcssCount", "PMD.CognitiveComplexity"})
final class Builtins {
    private static final Random RANDOM = new Random();

    private static final String[] JS_STRING = {"charAt", "charCodeAt", "indexOf", "lastIndexOf",
        "includes", "startsWith", "endsWith", "slice", "substring", "substr", "toUpperCase",
        "toLowerCase", "trim", "trimStart", "trimEnd", "split", "replace", "replaceAll",
        "repeat", "padStart", "padEnd", "concat", "toString"};
    private static final String[] PY_STRING = {"upper", "lower", "strip", "lstrip", "rstrip",
        "split", "join", "replace", "startswith", "endswith", "find", "rfind", "index", "count",
        "isdigit", "isalpha", "isspace", "isupper", "islower", "title", "capitalize", "format",
        "splitlines", "zfill", "ljust", "rjust"};
    private static final String[] JS_LIST = {"push", "pop", "shift", "unshift", "slice",
        "splice", "indexOf", "includes", "join", "map", "filter", "forEach", "reduce", "find",
        "findIndex", "some", "every", "concat", "reverse", "sort", "toString"};
    private static final String[] PY_LIST = {"append", "extend", "insert", "pop", "remove",
        "index", "count", "reverse", "sort", "copy", "clear"};
    private static final String[] PY_DICT = {"keys", "values", "items", "get", "pop", "update",
        "setdefault", "copy", "clear"};

    private Builtins() {
    }

    private static boolean in(String[] names, String n) {
        for (String s : names) {
            if (s.equals(n)) {
                return true;
            }
        }
        return false;
    }

    /// A built-in method bound to its receiver.
    static final class Method extends Callable {
        final Object self;
        final String name;
        final Ctx ctx;

        Method(Object self, String name, Ctx ctx) {
            this.self = self;
            this.name = name;
            this.ctx = ctx;
        }

        @Override
        Ctx home() {
            return ctx;
        }

        @Override
        Object invoke(Ctx c, Object receiver, Object[] args, String[] kn, Object[] kv,
                int line) {
            c.step(line);
            return callMethod(c, self, name, args, kn, kv, line);
        }

        @Override
        public String toString() {
            return "function " + name;
        }
    }

    /// A global function or a function of a module.
    static final class Fn extends Callable {
        final String name;
        final Ctx ctx;

        Fn(String name, Ctx ctx) {
            this.name = name;
            this.ctx = ctx;
        }

        @Override
        Ctx home() {
            return ctx;
        }

        @Override
        Object invoke(Ctx c, Object self, Object[] args, String[] kn, Object[] kv, int line) {
            c.step(line);
            return callGlobal(c, name, args, kn, kv, line);
        }

        @Override
        public String toString() {
            return "function " + name;
        }
    }

    /// An error constructor: `ValueError("x")`, `new Error("x")`.
    static final class ErrorType extends Callable {
        final String name;
        final Ctx ctx;

        ErrorType(String name, Ctx ctx) {
            this.name = name;
            this.ctx = ctx;
        }

        @Override
        Ctx home() {
            return ctx;
        }

        @Override
        Object invoke(Ctx c, Object self, Object[] args, String[] kn, Object[] kv, int line) {
            return new ScriptError(name, args.length > 0 ? Ops.toStr(args[0], c.py, c) : "");
        }
    }

    /// A namespace: JavaScript's `Math`, `JSON`, `Object`, `console`; Python's modules.
    static final class Module implements ScriptObject {
        final String name;
        final Ctx ctx;

        Module(String name, Ctx ctx) {
            this.name = name;
            this.ctx = ctx;
        }

        @Override
        public Object getMember(String n) {
            if ("Math".equals(name) || "math".equals(name)) {
                if ("PI".equals(n) || "pi".equals(n)) {
                    return Double.valueOf(Math.PI);
                }
                if ("E".equals(n) || "e".equals(n)) {
                    return Double.valueOf(Math.E);
                }
                if ("inf".equals(n)) {
                    return Double.valueOf(Double.POSITIVE_INFINITY);
                }
                if ("nan".equals(n)) {
                    return Double.valueOf(Double.NaN);
                }
            }
            String[] fns = functions(name);
            return fns != null && in(fns, n) ? new Fn(name + "." + n, ctx) : null;
        }

        @Override
        public boolean setMember(String n, Object value) {
            return false;
        }

        @Override
        public String toString() {
            return "<module '" + name + "'>";
        }
    }

    static String[] functions(String module) {
        if ("Math".equals(module)) {
            return new String[] {"abs", "floor", "ceil", "round", "max", "min", "pow", "sqrt",
                "sin", "cos", "tan", "atan", "atan2", "asin", "acos", "log", "log10", "exp",
                "random", "trunc", "sign", "hypot"};
        }
        if ("math".equals(module)) {
            return new String[] {"sqrt", "floor", "ceil", "pow", "log", "log10", "exp", "sin",
                "cos", "tan", "atan", "atan2", "asin", "acos", "fabs", "isnan", "isinf",
                "isfinite", "trunc", "hypot", "radians", "degrees"};
        }
        if ("JSON".equals(module)) {
            return new String[] {"stringify", "parse"};
        }
        if ("json".equals(module)) {
            return new String[] {"dumps", "loads"};
        }
        if ("random".equals(module)) {
            return new String[] {"random", "randint", "choice", "shuffle", "uniform"};
        }
        if ("Object".equals(module)) {
            return new String[] {"keys", "values", "entries", "assign"};
        }
        if ("Array".equals(module)) {
            return new String[] {"isArray", "from"};
        }
        if ("console".equals(module)) {
            return new String[] {"log", "error", "warn", "info"};
        }
        return null;
    }

    static final String[] JS_GLOBALS = {"String", "Number", "Boolean", "parseInt",
        "parseFloat", "isNaN", "isFinite", "print"};
    static final String[] PY_GLOBALS = {"print", "len", "range", "str", "int", "float", "bool",
        "abs", "min", "max", "sum", "sorted", "reversed", "enumerate", "zip", "round", "list",
        "dict", "tuple", "set", "isinstance", "any", "all", "map", "filter", "chr", "ord",
        "repr", "divmod", "pow", "type"};
    static final String[] PY_ERRORS = {"Exception", "BaseException", "ValueError", "TypeError",
        "KeyError", "IndexError", "ZeroDivisionError", "RuntimeError", "NameError",
        "AttributeError", "NotImplementedError", "AssertionError", "LookupError",
        "ArithmeticError", "StopIteration", "OverflowError", "RecursionError"};
    static final String[] JS_ERRORS = {"Error", "TypeError", "RangeError", "ReferenceError",
        "SyntaxError"};

    // ------------------------------------------------------------------ members

    static Object member(Object o, String name, Ctx c, int line) {
        if (o == null) {
            throw c.py ? c.error("AttributeError", "'NoneType' object has no attribute '"
                    + name + "'", line)
                    : c.error("TypeError", "Cannot read properties of null (reading '"
                    + name + "')", line);
        }
        if (o instanceof ScriptObject) {
            Object v = c.engine.fromHost(((ScriptObject) o).getMember(name));
            if (v == null && c.py && !(o instanceof ScriptError)) {
                throw c.error("AttributeError", "object has no attribute '" + name + "'", line);
            }
            return v;
        }
        if (o instanceof String) {
            if (!c.py && "length".equals(name)) {
                return Ops.num(((String) o).length());
            }
            if (in(c.py ? PY_STRING : JS_STRING, name)) {
                return new Method(o, name, c);
            }
        } else if (o instanceof List) {
            if (!c.py && "length".equals(name)) {
                return Ops.num(((List<?>) o).size());
            }
            if (in(c.py ? PY_LIST : JS_LIST, name)) {
                return new Method(o, name, c);
            }
        } else if (o instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) o;
            if (!c.py) {
                if (m.containsKey(name)) {
                    return m.get(name);
                }
                return "hasOwnProperty".equals(name) ? new Method(o, name, c) : null;
            }
            if (in(PY_DICT, name)) {
                return new Method(o, name, c);
            }
        } else if (o instanceof Double && !c.py) {
            if ("toFixed".equals(name) || "toString".equals(name)) {
                return new Method(o, name, c);
            }
        }
        if (c.py) {
            throw c.error("AttributeError", "'" + Ops.typeName(o, true)
                    + "' object has no attribute '" + name + "'", line);
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    static void setMember(Object o, String name, Object v, Ctx c, int line) {
        if (o instanceof ScriptObject) {
            if (!((ScriptObject) o).setMember(name, c.engine.toHost(v))) {
                throw c.error(c.py ? "AttributeError" : "TypeError", "cannot assign " + name,
                        line);
            }
            return;
        }
        if (!c.py && o instanceof Map) {
            ((Map<Object, Object>) o).put(name, v);
            return;
        }
        if (!c.py && o instanceof List && "length".equals(name)) {
            List<Object> l = (List<Object>) o;
            double d = Ops.toDouble(v, c, line);
            // checked before the list changes, so a rejected length leaves it whole
            if (!(d >= 0 && d == Math.floor(d) && d <= 4294967295.0)) {
                throw c.error("RangeError", "Invalid array length", line);
            }
            long n = (long) d;
            // growth is paid for before it is allocated, as a repeat is
            if (n > l.size()) {
                c.charge(n - l.size(), line);
            }
            while (l.size() > n) {
                l.remove(l.size() - 1);
            }
            while (l.size() < n) {
                l.add(null);
            }
            return;
        }
        throw c.error(c.py ? "AttributeError" : "TypeError", "cannot set property " + name
                + " of " + Ops.typeName(o, c.py), line);
    }

    // ------------------------------------------------------------------ helpers

    private static Object arg(Object[] a, int i) {
        return i < a.length ? a[i] : null;
    }

    private static String str(Object[] a, int i, Ctx c) {
        return Ops.toStr(arg(a, i), c.py, c);
    }

    private static int integer(Object[] a, int i, int def, Ctx c, int line) {
        if (i >= a.length || a[i] == null) {
            return def;
        }
        double d = Ops.toDouble(a[i], c, line);
        if (Double.isNaN(d)) {
            return 0;
        }
        return d > Integer.MAX_VALUE ? Integer.MAX_VALUE : d < Integer.MIN_VALUE
                ? Integer.MIN_VALUE : (int) d;
    }

    private static Object call(Ctx c, Object f, int line, Object... args) {
        return Node.Call.invoke(c, f, null, args, null, null, line, "callback");
    }

    /// Clamps a JavaScript slice bound.
    private static int bound(Object[] a, int i, int def, int len, Ctx c, int line) {
        int v = integer(a, i, def, c, line);
        if (v < 0) {
            v += len;
        }
        return v < 0 ? 0 : v > len ? len : v;
    }

    static String replaceAll(String s, String from, String to) {
        if (from.length() == 0) {
            return s;
        }
        StringBuilder sb = new StringBuilder();
        int at = 0;
        for (int i = s.indexOf(from); i >= 0; i = s.indexOf(from, at)) {
            sb.append(s.substring(at, i)).append(to);
            at = i + from.length();
        }
        return sb.append(s.substring(at)).toString();
    }

    /// `replaceAll` as a script calls it, paid for by what it builds.
    private static String replaceAll(Ctx c, int line, String s, String from, String to) {
        if (from.length() == 0) {
            return s;
        }
        long found = 0;
        for (int i = s.indexOf(from); i >= 0; i = s.indexOf(from, i + from.length())) {
            found++;
        }
        Ops.chargeConcat(c, line, s.length() + found * (to.length() - from.length()));
        return replaceAll(s, from, to);
    }

    static List<Object> split(String s, String sep, int max) {
        List<Object> out = new ArrayList<Object>();
        if (sep == null) {
            int i = 0;
            while (i < s.length()) {
                while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
                    i++;
                }
                if (i >= s.length()) {
                    break;
                }
                int j = i;
                while (j < s.length() && !Character.isWhitespace(s.charAt(j))) {
                    j++;
                }
                if (max >= 0 && out.size() == max) {
                    out.add(s.substring(i));
                    return out;
                }
                out.add(s.substring(i, j));
                i = j;
            }
            return out;
        }
        if (sep.length() == 0) {
            for (int i = 0; i < s.length(); i++) {
                out.add(String.valueOf(s.charAt(i)));
            }
            return out;
        }
        int at = 0;
        for (int i = s.indexOf(sep); i >= 0 && (max < 0 || out.size() < max);
                i = s.indexOf(sep, at)) {
            out.add(s.substring(at, i));
            at = i + sep.length();
        }
        out.add(s.substring(at));
        return out;
    }

    private static String strip(String s, String chars, boolean left, boolean right) {
        int a = 0;
        int b = s.length();
        while (left && a < b && (chars == null ? Character.isWhitespace(s.charAt(a))
                : chars.indexOf(s.charAt(a)) >= 0)) {
            a++;
        }
        while (right && b > a && (chars == null ? Character.isWhitespace(s.charAt(b - 1))
                : chars.indexOf(s.charAt(b - 1)) >= 0)) {
            b--;
        }
        return s.substring(a, b);
    }

    private static String pad(Ctx c, int line, String s, int n, String fill, boolean start) {
        if (fill.length() == 0 || s.length() >= n) {
            return s;
        }
        // as repeat: the padding is paid for in steps before it is allocated
        Ops.chargeRepeat(c, line, 1, n - s.length());
        StringBuilder p = new StringBuilder();
        while (p.length() < n - s.length()) {
            p.append(fill);
        }
        p.setLength(n - s.length());
        return start ? p + s : s + p;
    }

    /// Joins `l` with `sep`, charged as `toStr` charges a list: one step per element plus
    /// one per thousand characters it adds, before they are added, so a list holding one
    /// large string many times stops at the step limit instead of filling the heap.
    static String join(List<?> l, String sep, Ctx c, int line) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < l.size(); i++) {
            Object o = l.get(i);
            if (c.py && !(o instanceof String)) {
                throw c.error("TypeError", "sequence item " + i + ": expected str instance, "
                        + Ops.typeName(o, true) + " found", line);
            }
            String w = o == null ? "" : Ops.toStr(o, c.py, c);
            int added = w.length() + (i > 0 ? sep.length() : 0);
            c.charge(1 + added / 1024, line);
            if (i > 0) {
                sb.append(sep);
            }
            sb.append(w);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ methods

    @SuppressWarnings("unchecked")
    static Object callMethod(Ctx c, Object self, String name, Object[] a, String[] kn,
            Object[] kv, int line) {
        if (self instanceof String) {
            return stringMethod(c, (String) self, name, a, kn, kv, line);
        }
        if (self instanceof List) {
            return listMethod(c, (List<Object>) self, name, a, kn, kv, line);
        }
        if (self instanceof Map) {
            return mapMethod(c, (Map<Object, Object>) self, name, a, line);
        }
        if (self instanceof Double) {
            double d = ((Double) self).doubleValue();
            if ("toFixed".equals(name)) {
                int digits = integer(a, 0, 0, c, line);
                // as JavaScript: from 1e21 up the number keeps its exponent form
                if (Math.abs(d) >= 1e21) {
                    return Ops.numStr(d, false);
                }
                return fixed(d, digits, false);
            }
            return Ops.toStr(self, false, c);
        }
        throw c.error("TypeError", name + " is not a function", line);
    }

    /// `d` with `digits` decimals. An exact tie rounds half up for JavaScript's `toFixed`
    /// and half to even for Python (`py`), whose `0.125` formats as `0.12`. A negative value
    /// that rounds to zero keeps its sign in both; negative zero keeps it only in Python, as
    /// `(-0).toFixed(2)` is `0.00`.
    static String fixed(double d, int digits, boolean py) {
        if (Double.isNaN(d) || Double.isInfinite(d)) {
            return Ops.numStr(d, false);
        }
        digits = Math.max(0, Math.min(20, digits));
        boolean neg = py ? Double.doubleToLongBits(d) < 0 : d < 0;
        String s = scaledDigits(Math.abs(d), digits, py);
        if (digits > 0) {
            while (s.length() <= digits) {
                s = "0" + s;
            }
            s = s.substring(0, s.length() - digits) + "." + s.substring(s.length() - digits);
        }
        return neg ? "-" + s : s;
    }

    private static final int LIMB = 1000000000;

    /// `x * 10^digits` rounded half up (half to even with `halfEven`), as decimal digits,
    /// computed exactly. A double is
    /// `m * 2^e` with an integer `m`, and the scaled value does not fit a long once
    /// `digits` is large (`(100).toFixed(20)`), so the arithmetic runs on base 10^9 limbs,
    /// least significant first. 40 limbs hold the largest double times 10^20.
    private static String scaledDigits(double x, int digits, boolean halfEven) {
        long bits = Double.doubleToLongBits(x);
        int biased = (int) ((bits >> 52) & 0x7ff);
        long m = bits & 0xfffffffffffffL;
        if (biased == 0) {
            biased = 1;
        } else {
            m |= 1L << 52;
        }
        int e = biased - 1075;
        int[] n = new int[40];
        n[0] = (int) (m % LIMB);
        n[1] = (int) (m / LIMB);
        for (int i = 0; i < digits; i++) {
            limbMul(n, 10);
        }
        if (e >= 0) {
            for (int i = 0; i < e; i++) {
                limbMul(n, 2);
            }
        } else {
            // floor(2v) by halving one time fewer, then (floor(2v) + 1) / 2 = floor(v + 1/2)
            // the value is an exact tie when no halving drops a bit and floor(2v) is odd
            boolean exact = true;
            for (int i = 0; i < -e - 1; i++) {
                exact &= (n[0] & 1) == 0;
                if (!limbHalve(n)) {
                    break;
                }
            }
            boolean tie = exact && (n[0] & 1) == 1;
            limbMul(n, 1, 1);
            limbHalve(n);
            if (halfEven && tie && (n[0] & 1) == 1) {
                // n is odd, so its lowest limb is at least one: no borrow
                n[0]--;
            }
        }
        int top = n.length - 1;
        while (top > 0 && n[top] == 0) {
            top--;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(n[top]);
        for (int i = top - 1; i >= 0; i--) {
            String part = Integer.toString(n[i]);
            for (int k = part.length(); k < 9; k++) {
                sb.append('0');
            }
            sb.append(part);
        }
        return sb.toString();
    }

    private static void limbMul(int[] n, int k) {
        limbMul(n, k, 0);
    }

    /// `n = n * k + add`.
    private static void limbMul(int[] n, int k, int add) {
        long carry = add;
        for (int i = 0; i < n.length; i++) {
            long v = (long) n[i] * k + carry;
            n[i] = (int) (v % LIMB);
            carry = v / LIMB;
        }
    }

    /// `n = n / 2`, rounding down; false once `n` is zero, when halving changes nothing.
    private static boolean limbHalve(int[] n) {
        long rem = 0;
        boolean any = false;
        for (int i = n.length - 1; i >= 0; i--) {
            long v = rem * LIMB + n[i];
            n[i] = (int) (v / 2);
            rem = v % 2;
            any |= n[i] != 0;
        }
        return any;
    }

    /// A string in upper or lower case, character by character. JavaScript's
    /// `toUpperCase` and Python's `upper` do not depend on the locale, and
    /// `String.toUpperCase` does: on a Turkish device it turns `i` into a dotted capital.
    ///
    /// Two characters do not map one to one, and are special cased as both languages do:
    /// a sharp s upper cases to `SS`, and a capital sigma lower cases to the final sigma
    /// where it ends a word (it follows a cased letter and no cased letter follows it).
    ///
    /// The rest of Unicode's special casing (ligatures, the dotted capital I, combining marks
    /// around a sigma) is left out on purpose: the device class library maps one character to
    /// one, and a table of the others would ship in every application for text that a script
    /// in a formula or a macro does not fold.
    static String caseOf(String s, boolean upper) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (upper && ch == '\u00df') {
                sb.append("SS");
            } else if (!upper && ch == '\u03a3') {
                boolean finalSigma = i > 0 && cased(s.charAt(i - 1))
                        && (i + 1 >= s.length() || !cased(s.charAt(i + 1)));
                sb.append(finalSigma ? '\u03c2' : '\u03c3');
            } else {
                sb.append(upper ? Character.toUpperCase(ch) : Character.toLowerCase(ch));
            }
        }
        return sb.toString();
    }

    private static boolean cased(char ch) {
        return Character.isUpperCase(ch) || Character.isLowerCase(ch);
    }

    private static Object stringMethod(Ctx c, String s, String name, Object[] a, String[] kn,
            Object[] kv, int line) {
        int len = s.length();
        if (c.py) {
            if ("upper".equals(name)) {
                return caseOf(s, true);
            }
            if ("lower".equals(name)) {
                return caseOf(s, false);
            }
            if ("strip".equals(name) || "lstrip".equals(name) || "rstrip".equals(name)) {
                String chars = arg(a, 0) == null ? null : str(a, 0, c);
                return strip(s, chars, !"rstrip".equals(name), !"lstrip".equals(name));
            }
            if ("split".equals(name)) {
                return split(s, arg(a, 0) == null ? null : str(a, 0, c), integer(a, 1, -1, c,
                        line));
            }
            if ("splitlines".equals(name)) {
                List<Object> l = split(replaceAll(s, "\r\n", "\n"), "\n", -1);
                if (!l.isEmpty() && "".equals(l.get(l.size() - 1))) {
                    l.remove(l.size() - 1);
                }
                return l;
            }
            if ("join".equals(name)) {
                return join(Ops.iterate(arg(a, 0), c, line, false), s, c, line);
            }
            if ("replace".equals(name)) {
                return replaceAll(c, line, s, str(a, 0, c), str(a, 1, c));
            }
            if ("startswith".equals(name)) {
                return Boolean.valueOf(s.startsWith(str(a, 0, c)));
            }
            if ("endswith".equals(name)) {
                return Boolean.valueOf(s.endsWith(str(a, 0, c)));
            }
            if ("find".equals(name) || "index".equals(name)) {
                int i = s.indexOf(str(a, 0, c));
                if (i < 0 && "index".equals(name)) {
                    throw c.error("ValueError", "substring not found", line);
                }
                return Long.valueOf(i);
            }
            if ("rfind".equals(name)) {
                return Long.valueOf(s.lastIndexOf(str(a, 0, c)));
            }
            if ("count".equals(name)) {
                String sub = str(a, 0, c);
                if (sub.length() == 0) {
                    return Long.valueOf(len + 1);
                }
                int n = 0;
                for (int i = s.indexOf(sub); i >= 0; i = s.indexOf(sub, i + sub.length())) {
                    n++;
                }
                return Long.valueOf(n);
            }
            if ("isdigit".equals(name) || "isalpha".equals(name) || "isspace".equals(name)
                    || "isupper".equals(name) || "islower".equals(name)) {
                if (len == 0) {
                    return Boolean.FALSE;
                }
                boolean cased = false;
                for (int i = 0; i < len; i++) {
                    char ch = s.charAt(i);
                    boolean ok;
                    if ("isdigit".equals(name)) {
                        ok = ch >= '0' && ch <= '9';
                    } else if ("isalpha".equals(name)) {
                        ok = Character.isUpperCase(ch) || Character.isLowerCase(ch);
                    } else if ("isspace".equals(name)) {
                        ok = Character.isWhitespace(ch);
                    } else {
                        boolean up = Character.isUpperCase(ch);
                        boolean low = Character.isLowerCase(ch);
                        cased |= up || low;
                        ok = "isupper".equals(name) ? !low : !up;
                    }
                    if (!ok) {
                        return Boolean.FALSE;
                    }
                }
                return Boolean.valueOf(cased || "isdigit".equals(name) || "isalpha".equals(name)
                        || "isspace".equals(name));
            }
            if ("title".equals(name) || "capitalize".equals(name)) {
                StringBuilder sb = new StringBuilder(len);
                boolean start = true;
                for (int i = 0; i < len; i++) {
                    char ch = s.charAt(i);
                    boolean letter = Character.isUpperCase(ch) || Character.isLowerCase(ch);
                    sb.append(start ? Character.toUpperCase(ch) : Character.toLowerCase(ch));
                    start = "title".equals(name) && !letter;
                }
                return sb.toString();
            }
            if ("format".equals(name)) {
                return format(s, a, kn, kv, c, line);
            }
            if ("zfill".equals(name)) {
                int n = integer(a, 0, 0, c, line);
                boolean sign = len > 0 && (s.charAt(0) == '-' || s.charAt(0) == '+');
                String body = sign ? s.substring(1) : s;
                String p = pad(c, line, body, n - (sign ? 1 : 0), "0", true);
                return sign ? s.charAt(0) + p : p;
            }
            if ("ljust".equals(name) || "rjust".equals(name)) {
                String fill = arg(a, 1) == null ? " " : str(a, 1, c);
                return pad(c, line, s, integer(a, 0, 0, c, line), fill, "rjust".equals(name));
            }
        } else {
            if ("charAt".equals(name)) {
                int i = integer(a, 0, 0, c, line);
                return i >= 0 && i < len ? String.valueOf(s.charAt(i)) : "";
            }
            if ("charCodeAt".equals(name)) {
                int i = integer(a, 0, 0, c, line);
                return i >= 0 && i < len ? Ops.num(s.charAt(i)) : Ops.num(Double.NaN);
            }
            if ("indexOf".equals(name)) {
                return Ops.num(s.indexOf(str(a, 0, c), Math.max(0, integer(a, 1, 0, c, line))));
            }
            if ("lastIndexOf".equals(name)) {
                return Ops.num(s.lastIndexOf(str(a, 0, c)));
            }
            if ("includes".equals(name)) {
                return Boolean.valueOf(s.indexOf(str(a, 0, c)) >= 0);
            }
            if ("startsWith".equals(name)) {
                return Boolean.valueOf(s.startsWith(str(a, 0, c)));
            }
            if ("endsWith".equals(name)) {
                return Boolean.valueOf(s.endsWith(str(a, 0, c)));
            }
            if ("slice".equals(name)) {
                int from = bound(a, 0, 0, len, c, line);
                int to = bound(a, 1, len, len, c, line);
                return from < to ? s.substring(from, to) : "";
            }
            if ("substring".equals(name)) {
                int from = Math.max(0, Math.min(len, integer(a, 0, 0, c, line)));
                int to = Math.max(0, Math.min(len, integer(a, 1, len, c, line)));
                return s.substring(Math.min(from, to), Math.max(from, to));
            }
            if ("substr".equals(name)) {
                int from = bound(a, 0, 0, len, c, line);
                int n = Math.max(0, integer(a, 1, len - from, c, line));
                return s.substring(from, Math.min(len, from + n));
            }
            if ("toUpperCase".equals(name)) {
                return caseOf(s, true);
            }
            if ("toLowerCase".equals(name)) {
                return caseOf(s, false);
            }
            if ("trim".equals(name) || "trimStart".equals(name) || "trimEnd".equals(name)) {
                return strip(s, null, !"trimEnd".equals(name), !"trimStart".equals(name));
            }
            if ("split".equals(name)) {
                // JavaScript's limit caps how many pieces come back, and the rest is dropped:
                // unlike Python's maxsplit, the remainder is not appended
                long limit = 4294967295L;
                if (arg(a, 1) != null) {
                    double d = Ops.toDouble(a[1], c, line);
                    if (Double.isNaN(d) || Double.isInfinite(d)) {
                        limit = 0;
                    } else {
                        double t = (d < 0 ? Math.ceil(d) : Math.floor(d)) % 4294967296.0;
                        limit = (long) (t < 0 ? t + 4294967296.0 : t);
                    }
                }
                List<Object> l;
                if (arg(a, 0) == null) {
                    l = new ArrayList<Object>();
                    l.add(s);
                } else {
                    l = split(s, str(a, 0, c), -1);
                }
                while (l.size() > limit) {
                    l.remove(l.size() - 1);
                }
                return l;
            }
            if ("replace".equals(name)) {
                String from = str(a, 0, c);
                int i = s.indexOf(from);
                if (i < 0) {
                    return s;
                }
                String to = arg(a, 1) instanceof ScriptFunction
                        ? Ops.toStr(call(c, a[1], line, from), false) : str(a, 1, c);
                Ops.chargeConcat(c, line, s.length() + (long) to.length());
                return s.substring(0, i) + to + s.substring(i + from.length());
            }
            if ("replaceAll".equals(name)) {
                return replaceAll(c, line, s, str(a, 0, c), str(a, 1, c));
            }
            if ("repeat".equals(name)) {
                StringBuilder sb = new StringBuilder();
                int times = integer(a, 0, 0, c, line);
                Ops.chargeRepeat(c, line, s.length(), times);
                for (int i = len == 0 ? 0 : times; i > 0; i--) {
                    sb.append(s);
                }
                return sb.toString();
            }
            if ("padStart".equals(name) || "padEnd".equals(name)) {
                String fill = arg(a, 1) == null ? " " : str(a, 1, c);
                return pad(c, line, s, integer(a, 0, 0, c, line), fill, "padStart".equals(name));
            }
            if ("concat".equals(name)) {
                StringBuilder sb = new StringBuilder(s);
                for (Object o : a) {
                    Ops.append(c, line, sb, Ops.toStr(o, false, c));
                }
                return sb.toString();
            }
            if ("toString".equals(name)) {
                return s;
            }
        }
        throw c.error("TypeError", name + " is not a function", line);
    }

    private static Object listMethod(final Ctx c, List<Object> l, String name, Object[] a,
            String[] kn, Object[] kv, final int line) {
        if (c.py) {
            if ("append".equals(name)) {
                l.add(arg(a, 0));
                return null;
            }
            if ("extend".equals(name)) {
                List<Object> more = Ops.iterate(arg(a, 0), c, line, false);
                c.limitSize(l.size() + (long) more.size(), line);
                l.addAll(more);
                return null;
            }
            if ("insert".equals(name)) {
                int i = integer(a, 0, 0, c, line);
                if (i < 0) {
                    i += l.size();
                }
                l.add(Math.max(0, Math.min(l.size(), i)), arg(a, 1));
                return null;
            }
            if ("pop".equals(name)) {
                if (l.isEmpty()) {
                    throw c.error("IndexError", "pop from empty list", line);
                }
                int i = integer(a, 0, l.size() - 1, c, line);
                if (i < 0) {
                    i += l.size();
                }
                if (i < 0 || i >= l.size()) {
                    throw c.error("IndexError", "pop index out of range", line);
                }
                return l.remove(i);
            }
            if ("remove".equals(name) || "index".equals(name)) {
                for (int i = 0; i < l.size(); i++) {
                    if (Ops.equal(l.get(i), arg(a, 0), true, c, line)) {
                        if ("remove".equals(name)) {
                            l.remove(i);
                            return null;
                        }
                        return Long.valueOf(i);
                    }
                }
                throw c.error("ValueError", Ops.repr(arg(a, 0), c) + " is not in list", line);
            }
            if ("count".equals(name)) {
                long n = 0;
                for (Object o : l) {
                    if (Ops.equal(o, arg(a, 0), true, c, line)) {
                        n++;
                    }
                }
                return Long.valueOf(n);
            }
            if ("reverse".equals(name)) {
                Collections.reverse(l);
                return null;
            }
            if ("sort".equals(name)) {
                sortPy(c, l, Callable.kw(kn, kv, "key"),
                        Ops.truthy(Callable.kw(kn, kv, "reverse"), true), line);
                return null;
            }
            if ("copy".equals(name)) {
                Ops.chargeList(c, line, l.size());
                return new ArrayList<Object>(l);
            }
            if ("clear".equals(name)) {
                l.clear();
                return null;
            }
        } else {
            if ("push".equals(name)) {
                for (Object o : a) {
                    l.add(o);
                }
                return Ops.num(l.size());
            }
            if ("pop".equals(name)) {
                return l.isEmpty() ? null : l.remove(l.size() - 1);
            }
            if ("shift".equals(name)) {
                return l.isEmpty() ? null : l.remove(0);
            }
            if ("unshift".equals(name)) {
                for (int i = a.length - 1; i >= 0; i--) {
                    l.add(0, a[i]);
                }
                return Ops.num(l.size());
            }
            if ("slice".equals(name)) {
                int from = bound(a, 0, 0, l.size(), c, line);
                int to = bound(a, 1, l.size(), l.size(), c, line);
                Ops.chargeList(c, line, Math.max(0, to - from));
                return from < to ? new ArrayList<Object>(l.subList(from, to))
                        : new ArrayList<Object>();
            }
            if ("splice".equals(name)) {
                int from = bound(a, 0, 0, l.size(), c, line);
                int n = Math.max(0, Math.min(l.size() - from, integer(a, 1, l.size() - from, c,
                        line)));
                List<Object> removed = new ArrayList<Object>(l.subList(from, from + n));
                for (int i = 0; i < n; i++) {
                    l.remove(from);
                }
                for (int i = 2; i < a.length; i++) {
                    l.add(from + i - 2, a[i]);
                }
                return removed;
            }
            if ("indexOf".equals(name) || "includes".equals(name)) {
                for (int i = 0; i < l.size(); i++) {
                    if (Ops.equal(l.get(i), arg(a, 0), true, c, line)) {
                        return "includes".equals(name) ? (Object) Boolean.TRUE : Ops.num(i);
                    }
                }
                return "includes".equals(name) ? (Object) Boolean.FALSE : Ops.num(-1);
            }
            if ("join".equals(name)) {
                return join(l, arg(a, 0) == null ? "," : str(a, 0, c), c, line);
            }
            if ("toString".equals(name)) {
                return Ops.toStr(l, false, c);
            }
            if ("map".equals(name) || "filter".equals(name) || "forEach".equals(name)
                    || "find".equals(name) || "findIndex".equals(name) || "some".equals(name)
                    || "every".equals(name)) {
                Object f = arg(a, 0);
                List<Object> out = new ArrayList<Object>();
                // as JavaScript: the length is fixed when the call starts, and each value is
                // read just before its turn, so a callback's changes are seen
                int n = l.size();
                for (int i = 0; i < n && i < l.size(); i++) {
                    Object v = l.get(i);
                    Object r = call(c, f, line, v, Ops.num(i), l);
                    boolean t = Ops.truthy(r, false);
                    if ("map".equals(name)) {
                        out.add(r);
                    } else if ("filter".equals(name) && t) {
                        out.add(v);
                    } else if ("find".equals(name) && t) {
                        return v;
                    } else if ("findIndex".equals(name) && t) {
                        return Ops.num(i);
                    } else if ("some".equals(name) && t) {
                        return Boolean.TRUE;
                    } else if ("every".equals(name) && !t) {
                        return Boolean.FALSE;
                    }
                }
                while ("map".equals(name) && out.size() < n) {
                    // the callback shortened the array; the result keeps the first length
                    out.add(null);
                }
                if ("map".equals(name) || "filter".equals(name)) {
                    return out;
                }
                if ("findIndex".equals(name)) {
                    return Ops.num(-1);
                }
                if ("some".equals(name)) {
                    return Boolean.FALSE;
                }
                if ("every".equals(name)) {
                    return Boolean.TRUE;
                }
                return null;
            }
            if ("reduce".equals(name)) {
                Object f = arg(a, 0);
                int i = 0;
                Object acc;
                if (a.length > 1) {
                    acc = a[1];
                } else {
                    if (l.isEmpty()) {
                        throw c.error("TypeError", "Reduce of empty array with no initial value",
                                line);
                    }
                    acc = l.get(0);
                    i = 1;
                }
                int n = l.size();
                for (; i < n && i < l.size(); i++) {
                    acc = call(c, f, line, acc, l.get(i), Ops.num(i), l);
                }
                return acc;
            }
            if ("concat".equals(name)) {
                long size = l.size();
                for (Object o : a) {
                    size += o instanceof List ? ((List<?>) o).size() : 1;
                }
                Ops.chargeList(c, line, size);
                List<Object> out = new ArrayList<Object>(l);
                for (Object o : a) {
                    if (o instanceof List) {
                        out.addAll((List<?>) o);
                    } else {
                        out.add(o);
                    }
                }
                return out;
            }
            if ("reverse".equals(name)) {
                Collections.reverse(l);
                return l;
            }
            if ("sort".equals(name)) {
                final Object f = arg(a, 0);
                sort(l, new Comparator<Object>() {
                    @Override
                    public int compare(Object x, Object y) {
                        if (x == null || y == null) {
                            return x == null ? (y == null ? 0 : 1) : -1;
                        }
                        if (f == null) {
                            return Ops.toStr(x, false, c).compareTo(Ops.toStr(y, false, c));
                        }
                        double d = Ops.toDouble(call(c, f, line, x, y), c, line);
                        return Double.compare(d, 0);
                    }
                });
                return l;
            }
        }
        throw c.error(c.py ? "AttributeError" : "TypeError", name + " is not a function", line);
    }

    /// A stable merge sort. `Collections.sort` checks that a comparator is consistent and
    /// throws an `IllegalArgumentException` when it is not, and here the comparator is a
    /// script: `sort(() => Math.random() - 0.5)` has to end with the list in some order.
    /// The list is written once, at the end, so a comparator that changes it cannot break it.
    private static <T> void sort(List<T> l, Comparator<? super T> by) {
        List<T> from = new ArrayList<T>(l);
        List<T> to = new ArrayList<T>(l);
        int n = from.size();
        for (long width = 1; width < n; width *= 2) {
            for (long lo = 0; lo < n; lo += 2 * width) {
                int mid = (int) Math.min(n, lo + width);
                int end = (int) Math.min(n, lo + 2 * width);
                int i = (int) lo;
                int j = mid;
                for (int k = i; k < end; k++) {
                    boolean left = i < mid && (j >= end || by.compare(from.get(i), from.get(j)) <= 0);
                    to.set(k, left ? from.get(i++) : from.get(j++));
                }
            }
            List<T> t = from;
            from = to;
            to = t;
        }
        l.clear();
        l.addAll(from);
    }

    static void sortPy(final Ctx c, List<Object> l, final Object key, boolean reverse,
            final int line) {
        final List<Object> keys = new ArrayList<Object>(l.size());
        // a copy: the key function may change the list, which is written whole at the end
        List<Object> items = new ArrayList<Object>(l);
        for (Object o : items) {
            keys.add(key == null ? o : call(c, key, line, o));
        }
        Integer[] order = new Integer[items.size()];
        for (int i = 0; i < order.length; i++) {
            order[i] = Integer.valueOf(i);
        }
        List<Integer> idx = new ArrayList<Integer>();
        for (Integer i : order) {
            idx.add(i);
        }
        // the direction goes into the comparison, not a reversal afterwards: the sort is
        // stable, so equal keys keep their order in both directions, as in Python
        final boolean rev = reverse;
        sort(idx, new Comparator<Integer>() {
            @Override
            public int compare(Integer x, Integer y) {
                Object kx = keys.get(x.intValue());
                Object ky = keys.get(y.intValue());
                return rev ? Ops.compare(ky, kx, c, line) : Ops.compare(kx, ky, c, line);
            }
        });
        List<Object> sorted = new ArrayList<Object>(items.size());
        for (Integer i : idx) {
            sorted.add(items.get(i.intValue()));
        }
        l.clear();
        l.addAll(sorted);
    }

    private static Object mapMethod(Ctx c, Map<Object, Object> m, String name, Object[] a,
            int line) {
        if ("hasOwnProperty".equals(name)) {
            return Boolean.valueOf(m.containsKey(Ops.key(arg(a, 0), false, c)));
        }
        if ("keys".equals(name)) {
            return new ArrayList<Object>(m.keySet());
        }
        if ("values".equals(name)) {
            return new ArrayList<Object>(m.values());
        }
        if ("items".equals(name)) {
            List<Object> out = new ArrayList<Object>();
            for (Map.Entry<Object, Object> e : m.entrySet()) {
                List<Object> p = new ArrayList<Object>(2);
                p.add(e.getKey());
                p.add(e.getValue());
                out.add(p);
            }
            return out;
        }
        if ("get".equals(name)) {
            Object k = Ops.key(arg(a, 0), true, c);
            return m.containsKey(k) ? m.get(k) : arg(a, 1);
        }
        if ("pop".equals(name)) {
            Object k = Ops.key(arg(a, 0), true, c);
            if (m.containsKey(k)) {
                return m.remove(k);
            }
            if (a.length > 1) {
                return a[1];
            }
            throw c.error("KeyError", Ops.repr(arg(a, 0), c), line);
        }
        if ("setdefault".equals(name)) {
            Object k = Ops.key(arg(a, 0), true, c);
            if (!m.containsKey(k)) {
                m.put(k, arg(a, 1));
            }
            return m.get(k);
        }
        if ("update".equals(name)) {
            if (arg(a, 0) instanceof Map) {
                m.putAll((Map<?, ?>) a[0]);
            }
            return null;
        }
        if ("copy".equals(name)) {
            Map<Object, Object> n = Ops.newMap();
            n.putAll(m);
            return n;
        }
        if ("clear".equals(name)) {
            m.clear();
            return null;
        }
        throw c.error("AttributeError", name, line);
    }

    // ------------------------------------------------------------------ globals

    @SuppressWarnings("unchecked")
    static Object callGlobal(Ctx c, String name, Object[] a, String[] kn, Object[] kv,
            int line) {
        int dot = name.indexOf('.');
        if (dot > 0) {
            return moduleFunction(c, name.substring(0, dot), name.substring(dot + 1), a, line);
        }
        if ("print".equals(name)) {
            StringBuilder sb = new StringBuilder();
            Object sep = Callable.kw(kn, kv, "sep");
            for (int i = 0; i < a.length; i++) {
                if (i > 0) {
                    sb.append(sep == null ? " " : Ops.toStr(sep, c.py, c));
                }
                sb.append(Ops.toStr(a[i], c.py, c));
            }
            Object end = Callable.kw(kn, kv, "end");
            if (end != null) {
                String e = Ops.toStr(end, true, c);
                c.engine.print(sb.toString(), e.endsWith("\n") ? e.substring(0, e.length() - 1)
                        : e, !e.endsWith("\n"));
            } else {
                c.engine.print(sb.toString(), "", false);
            }
            return null;
        }
        if (!c.py) {
            return jsGlobal(c, name, a, line);
        }
        if ("len".equals(name)) {
            Object o = arg(a, 0);
            if (o instanceof String) {
                return Long.valueOf(((String) o).length());
            }
            if (o instanceof List) {
                return Long.valueOf(((List<?>) o).size());
            }
            if (o instanceof Map) {
                return Long.valueOf(((Map<?, ?>) o).size());
            }
            if (o instanceof Range) {
                return Long.valueOf(((Range) o).size());
            }
            throw c.error("TypeError", "object of type '" + Ops.typeName(o, true)
                    + "' has no len()", line);
        }
        if ("range".equals(name)) {
            long start = 0;
            long stop;
            long step = 1;
            if (a.length == 1) {
                stop = pyInt(c, a[0], line);
            } else {
                start = pyInt(c, arg(a, 0), line);
                stop = pyInt(c, arg(a, 1), line);
                if (a.length > 2) {
                    step = pyInt(c, a[2], line);
                }
            }
            if (step == 0) {
                throw c.error("ValueError", "range() arg 3 must not be zero", line);
            }
            Range r = new Range(start, stop, step);
            if (!r.countable()) {
                throw c.error("OverflowError", "range has too many values", line);
            }
            return r;
        }
        if ("str".equals(name)) {
            return a.length == 0 ? "" : Ops.toStr(a[0], true, c);
        }
        if ("repr".equals(name)) {
            return Ops.repr(arg(a, 0), c);
        }
        if ("int".equals(name)) {
            Object o = arg(a, 0);
            if (o instanceof String) {
                String t = strip((String) o, null, true, true);
                int base = integer(a, 1, 10, c, line);
                try {
                    return Long.valueOf(Long.parseLong(replaceAll(t, "_", ""), base));
                } catch (NumberFormatException e) {
                    throw c.error("ValueError", "invalid literal for int(): " + Ops.repr(o, c), //NOPMD PreserveStackTrace - script error replaces it
                            line);
                }
            }
            if (o == null) {
                return Long.valueOf(0);
            }
            // an int is already one; going through a double would round it past 2^53
            if (o instanceof Long) {
                return o;
            }
            if (o instanceof Boolean) {
                return Long.valueOf(((Boolean) o).booleanValue() ? 1 : 0);
            }
            double d = Ops.toDouble(o, c, line);
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                throw c.error("ValueError", "cannot convert float to integer", line);
            }
            return Long.valueOf((long) d);
        }
        if ("float".equals(name)) {
            Object o = arg(a, 0);
            if (o instanceof String) {
                String t = strip((String) o, null, true, true);
                if ("inf".equals(t) || "infinity".equals(t)) {
                    return Double.valueOf(Double.POSITIVE_INFINITY);
                }
                if ("-inf".equals(t)) {
                    return Double.valueOf(Double.NEGATIVE_INFINITY);
                }
                if ("nan".equals(t)) {
                    return Double.valueOf(Double.NaN);
                }
                try {
                    return Double.valueOf(Double.parseDouble(t));
                } catch (NumberFormatException e) {
                    throw c.error("ValueError", "could not convert string to float: " //NOPMD PreserveStackTrace - script error replaces it
                            + Ops.repr(o, c), line);
                }
            }
            return Double.valueOf(o == null ? 0 : Ops.toDouble(o, c, line));
        }
        if ("bool".equals(name)) {
            return Boolean.valueOf(Ops.truthy(arg(a, 0), true));
        }
        if ("abs".equals(name)) {
            Object o = arg(a, 0);
            if (Ops.isPyInt(o)) {
                return Long.valueOf(Math.abs(Ops.toLong(o)));
            }
            return Double.valueOf(Math.abs(Ops.toDouble(o, c, line)));
        }
        if ("min".equals(name) || "max".equals(name)) {
            List<Object> items = a.length == 1 ? Ops.iterate(a[0], c, line, false)
                    : java.util.Arrays.asList(a);
            Object key = Callable.kw(kn, kv, "key");
            if (items.isEmpty()) {
                if (kn != null && has(kn, "default")) {
                    return Callable.kw(kn, kv, "default");
                }
                throw c.error("ValueError", name + "() arg is an empty sequence", line);
            }
            Object best = items.get(0);
            Object bestKey = key == null ? best : call(c, key, line, best);
            for (int i = 1; i < items.size(); i++) {
                Object v = items.get(i);
                Object k = key == null ? v : call(c, key, line, v);
                int r = Ops.compare(k, bestKey, c, line);
                if ("min".equals(name) ? r < 0 : r > 0) {
                    best = v;
                    bestKey = k;
                }
            }
            return best;
        }
        if ("sum".equals(name)) {
            Object acc = a.length > 1 ? a[1] : Long.valueOf(0);
            for (Object o : Ops.iterate(arg(a, 0), c, line, false)) {
                acc = Ops.add(acc, o, c, line);
            }
            return acc;
        }
        if ("sorted".equals(name)) {
            List<Object> l = Ops.iterate(arg(a, 0), c, line, false);
            sortPy(c, l, Callable.kw(kn, kv, "key"),
                    Ops.truthy(Callable.kw(kn, kv, "reverse"), true), line);
            return l;
        }
        if ("reversed".equals(name)) {
            List<Object> l = Ops.iterate(arg(a, 0), c, line, false);
            Collections.reverse(l);
            return l;
        }
        if ("enumerate".equals(name)) {
            List<Object> out = new ArrayList<Object>();
            long i = a.length > 1 ? pyInt(c, a[1], line) : 0;
            for (Object o : Ops.iterate(arg(a, 0), c, line, false)) {
                List<Object> p = new ArrayList<Object>(2);
                p.add(Long.valueOf(i++));
                p.add(o);
                out.add(p);
            }
            return out;
        }
        if ("zip".equals(name)) {
            List<List<Object>> ls = new ArrayList<List<Object>>();
            int n = Integer.MAX_VALUE;
            for (Object o : a) {
                List<Object> l = Ops.iterate(o, c, line, false);
                ls.add(l);
                n = Math.min(n, l.size());
            }
            List<Object> out = new ArrayList<Object>();
            for (int i = 0; i < n && !ls.isEmpty(); i++) {
                List<Object> t = new ArrayList<Object>();
                for (List<Object> l : ls) {
                    t.add(l.get(i));
                }
                out.add(t);
            }
            return out;
        }
        if ("round".equals(name)) {
            return round(c, arg(a, 0), arg(a, 1), line);
        }
        if ("list".equals(name) || "tuple".equals(name) || "set".equals(name)) {
            List<Object> l = a.length == 0 ? new ArrayList<Object>()
                    : Ops.iterate(a[0], c, line, false);
            if ("set".equals(name)) {
                // by key rather than by looking through the list for each value, which took
                // quadratic time that no step paid for
                Map<Object, Object> seen = Ops.newMap();
                for (Object o : l) {
                    Object k = Ops.key(o, true, c);
                    if (!seen.containsKey(k)) {
                        seen.put(k, o);
                    }
                }
                return new ArrayList<Object>(seen.values());
            }
            return l;
        }
        if ("dict".equals(name)) {
            Map<Object, Object> m = Ops.newMap();
            if (arg(a, 0) instanceof Map) {
                m.putAll((Map<Object, Object>) a[0]);
            } else if (arg(a, 0) != null) {
                for (Object p : Ops.iterate(a[0], c, line, false)) {
                    List<Object> kvp = Ops.iterate(p, c, line, false);
                    if (kvp.size() != 2) {
                        throw c.error("ValueError", "dictionary update sequence element has length "
                                + kvp.size() + "; 2 is required", line);
                    }
                    m.put(Ops.key(kvp.get(0), true, c), kvp.get(1));
                }
            }
            if (kn != null) {
                for (int i = 0; i < kn.length; i++) {
                    m.put(kn[i], kv[i]);
                }
            }
            return m;
        }
        if ("isinstance".equals(name)) {
            Object t = arg(a, 1);
            List<Object> types = t instanceof List ? (List<Object>) t : null;
            if (types == null) {
                types = new ArrayList<Object>();
                types.add(t);
            }
            String actual = Ops.typeName(arg(a, 0), true);
            for (Object ty : types) {
                if (ty instanceof Fn && (((Fn) ty).name.equals(actual)
                        || "int".equals(((Fn) ty).name) && "bool".equals(actual))) {
                    return Boolean.TRUE;
                }
                if (ty instanceof ErrorType && arg(a, 0) instanceof ScriptError
                        && ((ScriptError) a[0]).isA(((ErrorType) ty).name)) {
                    return Boolean.TRUE;
                }
            }
            return Boolean.FALSE;
        }
        if ("type".equals(name)) {
            return "<class '" + Ops.typeName(arg(a, 0), true) + "'>";
        }
        if ("any".equals(name) || "all".equals(name)) {
            boolean any = "any".equals(name);
            for (Object o : Ops.iterate(arg(a, 0), c, line, false)) {
                if (Ops.truthy(o, true) == any) {
                    return Boolean.valueOf(any);
                }
            }
            return Boolean.valueOf(!any);
        }
        if ("map".equals(name) || "filter".equals(name)) {
            List<Object> out = new ArrayList<Object>();
            Object f = arg(a, 0);
            for (Object o : Ops.iterate(arg(a, 1), c, line, false)) {
                if ("map".equals(name)) {
                    out.add(call(c, f, line, o));
                } else if (f == null ? Ops.truthy(o, true) : Ops.truthy(call(c, f, line, o),
                        true)) {
                    out.add(o);
                }
            }
            return out;
        }
        if ("chr".equals(name)) {
            return String.valueOf((char) pyInt(c, arg(a, 0), line));
        }
        if ("ord".equals(name)) {
            String s = str(a, 0, c);
            if (s.length() != 1) {
                throw c.error("TypeError", "ord() expected a character", line);
            }
            return Long.valueOf(s.charAt(0));
        }
        if ("divmod".equals(name)) {
            List<Object> out = new ArrayList<Object>();
            out.add(Ops.arith("//", arg(a, 0), arg(a, 1), c, line));
            out.add(Ops.arith("%", arg(a, 0), arg(a, 1), c, line));
            return out;
        }
        if ("pow".equals(name)) {
            return Ops.arith("**", arg(a, 0), arg(a, 1), c, line);
        }
        throw c.error("NameError", "name '" + name + "' is not defined", line);
    }

    private static boolean has(String[] a, String n) {
        for (String s : a) {
            if (n.equals(s)) {
                return true;
            }
        }
        return false;
    }

    /// Python's `round`. With digits it rounds the exact value of the double, as its
    /// formatting does: 2.675 is a little under 2.675, so it rounds to 2.67.
    private static Object round(Ctx c, Object v, Object digits, int line) {
        double d = Ops.toDouble(v, c, line);
        if (digits == null) {
            return Ops.isPyInt(v) ? Long.valueOf(Ops.toLong(v)) : Long.valueOf(roundHalfEven(d));
        }
        long n = pyInt(c, digits, line);
        if (n >= 0) {
            if (Ops.isPyInt(v)) {
                return Long.valueOf(Ops.toLong(v));
            }
            // past twenty digits, or from 2^53 up, rounding to a fraction changes nothing
            if (Double.isNaN(d) || Double.isInfinite(d) || n > 20 || Math.abs(d) >= 9007199254740992.0) {
                return Double.valueOf(d);
            }
            return Double.valueOf(Double.parseDouble(fixed(d, (int) n, true)));
        }
        double scale = MathUtil.pow(10, -Math.max(n, -400));
        double q = d / scale;
        double r = Double.isNaN(d) || Double.isInfinite(d) ? d
                : Math.abs(q) >= 9007199254740992.0 ? d : roundHalfEven(q) * scale;
        return Ops.isPyInt(v) ? (Object) Long.valueOf((long) r) : Double.valueOf(r);
    }

    static long roundHalfEven(double d) {
        double f = Math.floor(d);
        double diff = d - f;
        if (diff > 0.5) {
            return (long) f + 1;
        }
        if (diff < 0.5) {
            return (long) f;
        }
        long lf = (long) f;
        return lf % 2 == 0 ? lf : lf + 1;
    }

    private static long pyInt(Ctx c, Object o, int line) {
        if (!Ops.isPyInt(o)) {
            throw c.error("TypeError", "'" + Ops.typeName(o, true)
                    + "' object cannot be interpreted as an integer", line);
        }
        return Ops.toLong(o);
    }

    @SuppressWarnings("unchecked")
    private static Object jsGlobal(Ctx c, String name, Object[] a, int line) {
        if ("String".equals(name)) {
            return a.length == 0 ? "" : Ops.toStr(a[0], false, c);
        }
        if ("Number".equals(name)) {
            return Ops.num(a.length == 0 ? 0 : Ops.toDouble(a[0], c, line));
        }
        if ("Boolean".equals(name)) {
            return Boolean.valueOf(Ops.truthy(arg(a, 0), false));
        }
        if ("parseFloat".equals(name)) {
            String s = strip(str(a, 0, c), null, true, true);
            int end = 0;
            while (end < s.length() && ("0123456789.eE+-".indexOf(s.charAt(end)) >= 0)) {
                end++;
            }
            for (int e = end; e > 0; e--) {
                double d = Ops.parseNumber(s.substring(0, e));
                if (!Double.isNaN(d)) {
                    return Ops.num(d);
                }
            }
            return Ops.num(Double.NaN);
        }
        if ("parseInt".equals(name)) {
            String s = strip(str(a, 0, c), null, true, true);
            int radix = integer(a, 1, 10, c, line);
            boolean neg = s.startsWith("-");
            if (neg || s.startsWith("+")) {
                s = s.substring(1);
            }
            if ((radix == 16 || arg(a, 1) == null) && (s.startsWith("0x") || s.startsWith("0X"))) {
                s = s.substring(2);
                radix = 16;
            }
            long v = 0;
            int i = 0;
            for (; i < s.length(); i++) {
                int d = Character.digit(s.charAt(i), radix);
                if (d < 0) {
                    break;
                }
                v = v * radix + d;
            }
            return i == 0 ? Ops.num(Double.NaN) : Ops.num(neg ? -v : v);
        }
        if ("isNaN".equals(name)) {
            return Boolean.valueOf(Double.isNaN(Ops.toDouble(arg(a, 0), c, line)));
        }
        if ("isFinite".equals(name)) {
            double d = Ops.toDouble(arg(a, 0), c, line);
            return Boolean.valueOf(!Double.isNaN(d) && !Double.isInfinite(d));
        }
        throw c.error("ReferenceError", name + " is not defined", line);
    }

    @SuppressWarnings("unchecked")
    private static Object moduleFunction(Ctx c, String module, String fn, Object[] a,
            int line) {
        if ("console".equals(module)) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < a.length; i++) {
                if (i > 0) {
                    sb.append(' ');
                }
                sb.append(a[i] instanceof Map || a[i] instanceof List ? Json.write(a[i], c)
                        : Ops.toStr(a[i], false, c));
            }
            c.engine.print(sb.toString(), "", false);
            return null;
        }
        if ("JSON".equals(module) || "json".equals(module)) {
            if ("stringify".equals(fn) || "dumps".equals(fn)) {
                if (!c.py && arg(a, 0) instanceof ScriptFunction) {
                    return null; // undefined, as for any value JSON has no form for
                }
                return Json.write(arg(a, 0), c);
            }
            try {
                return Json.read(str(a, 0, c), c.py);
            } catch (IllegalArgumentException e) {
                throw c.error(c.py ? "ValueError" : "SyntaxError", e.getMessage(), line); //NOPMD PreserveStackTrace - script error replaces it
            }
        }
        if ("Object".equals(module)) {
            Object o = arg(a, 0);
            if ("assign".equals(fn)) {
                Map<Object, Object> target = (Map<Object, Object>) (o instanceof Map ? o
                        : Ops.newMap());
                for (int i = 1; i < a.length; i++) {
                    if (a[i] instanceof Map) {
                        target.putAll((Map<Object, Object>) a[i]);
                    }
                }
                return target;
            }
            if (!(o instanceof Map)) {
                return new ArrayList<Object>();
            }
            return mapMethod(c, (Map<Object, Object>) o, "entries".equals(fn) ? "items" : fn,
                    new Object[0], line);
        }
        if ("Array".equals(module)) {
            if ("isArray".equals(fn)) {
                return Boolean.valueOf(arg(a, 0) instanceof List);
            }
            return Ops.iterate(arg(a, 0), c, line, false);
        }
        if ("random".equals(module)) {
            if ("random".equals(fn)) {
                return Double.valueOf(RANDOM.nextDouble());
            }
            if ("uniform".equals(fn)) {
                double lo = Ops.toDouble(arg(a, 0), c, line);
                double hi = Ops.toDouble(arg(a, 1), c, line);
                return Double.valueOf(lo + (hi - lo) * RANDOM.nextDouble());
            }
            if ("randint".equals(fn)) {
                long lo = pyInt(c, arg(a, 0), line);
                long hi = pyInt(c, arg(a, 1), line);
                return Long.valueOf(lo + (long) (RANDOM.nextDouble() * (hi - lo + 1)));
            }
            List<Object> l = Ops.iterate(arg(a, 0), c, line, false);
            if ("choice".equals(fn)) {
                if (l.isEmpty()) {
                    throw c.error("IndexError", "Cannot choose from an empty sequence", line);
                }
                return l.get(RANDOM.nextInt(l.size()));
            }
            if (arg(a, 0) instanceof List) {
                List<Object> target = (List<Object>) a[0];
                for (int i = target.size() - 1; i > 0; i--) {
                    int j = RANDOM.nextInt(i + 1);
                    Object t = target.get(i);
                    target.set(i, target.get(j));
                    target.set(j, t);
                }
            }
            return null;
        }
        return math(c, module, fn, a, line);
    }

    private static Object math(Ctx c, String module, String fn, Object[] a, int line) {
        boolean py = "math".equals(module);
        if ("max".equals(fn) || "min".equals(fn)) {
            double r = "max".equals(fn) ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
            for (Object o : a) {
                double d = Ops.toDouble(o, c, line);
                if (Double.isNaN(d)) {
                    return Ops.num(Double.NaN);
                }
                r = "max".equals(fn) ? Math.max(r, d) : Math.min(r, d);
            }
            return Ops.num(r);
        }
        if ("random".equals(fn)) {
            return Ops.num(RANDOM.nextDouble());
        }
        double x = Ops.toDouble(arg(a, 0), c, line);
        double y = a.length > 1 ? Ops.toDouble(a[1], c, line) : 0;
        if ("floor".equals(fn) || "ceil".equals(fn) || "trunc".equals(fn)) {
            double r = "floor".equals(fn) ? Math.floor(x) : "ceil".equals(fn) ? Math.ceil(x)
                    : x < 0 ? Math.ceil(x) : Math.floor(x);
            return py ? (Object) Long.valueOf((long) r) : Ops.num(r);
        }
        if ("isnan".equals(fn)) {
            return Boolean.valueOf(Double.isNaN(x));
        }
        if ("isinf".equals(fn)) {
            return Boolean.valueOf(Double.isInfinite(x));
        }
        if ("isfinite".equals(fn)) {
            return Boolean.valueOf(!Double.isNaN(x) && !Double.isInfinite(x));
        }
        if (py && ("sqrt".equals(fn) && x < 0 || "log".equals(fn) && x <= 0)) {
            throw c.error("ValueError", "math domain error", line);
        }
        double r;
        if ("abs".equals(fn) || "fabs".equals(fn)) {
            r = Math.abs(x);
        } else if ("round".equals(fn)) {
            r = Math.floor(x + 0.5);
        } else if ("pow".equals(fn)) {
            r = MathUtil.pow(x, y);
        } else if ("sqrt".equals(fn)) {
            r = Math.sqrt(x);
        } else if ("sin".equals(fn)) {
            r = Math.sin(x);
        } else if ("cos".equals(fn)) {
            r = Math.cos(x);
        } else if ("tan".equals(fn)) {
            r = Math.tan(x);
        } else if ("atan".equals(fn)) {
            r = MathUtil.atan(x);
        } else if ("atan2".equals(fn)) {
            r = MathUtil.atan2(x, y);
        } else if ("asin".equals(fn)) {
            r = MathUtil.asin(x);
        } else if ("acos".equals(fn)) {
            r = MathUtil.acos(x);
        } else if ("log".equals(fn)) {
            r = a.length > 1 ? MathUtil.log(x) / MathUtil.log(y) : MathUtil.log(x);
        } else if ("log10".equals(fn)) {
            r = MathUtil.log10(x);
        } else if ("exp".equals(fn)) {
            r = MathUtil.exp(x);
        } else if ("sign".equals(fn)) {
            r = x > 0 ? 1 : x < 0 ? -1 : x;
        } else if ("hypot".equals(fn)) {
            r = Math.sqrt(x * x + y * y);
        } else if ("radians".equals(fn)) {
            r = Math.toRadians(x);
        } else if ("degrees".equals(fn)) {
            r = Math.toDegrees(x);
        } else {
            throw c.error("TypeError", fn + " is not a function", line);
        }
        return Ops.num(r);
    }

    // ------------------------------------------------------------------ slicing, formats

    static Object slice(Object o, Object lo, Object hi, Object step, Ctx c, int line) {
        int len;
        if (o instanceof String) {
            len = ((String) o).length();
        } else if (o instanceof List) {
            len = ((List<?>) o).size();
        } else {
            throw c.error("TypeError", "'" + Ops.typeName(o, true) + "' object is not "
                    + "subscriptable", line);
        }
        // long throughout: an index plus a step near 2^31 would wrap an int
        long st = step == null ? 1 : pyInt(c, step, line);
        if (st == 0) {
            throw c.error("ValueError", "slice step cannot be zero", line);
        }
        int a = sliceBound(lo, st > 0 ? 0 : len - 1, len, st, c, line);
        int b = sliceBound(hi, st > 0 ? len : -1, len, st, c, line);
        if (o instanceof String) {
            String s = (String) o;
            StringBuilder sb = new StringBuilder();
            for (long i = a; st > 0 ? i < b : i > b; i = sliceNext(i, st, b)) {
                sb.append(s.charAt((int) i));
            }
            return sb.toString();
        }
        List<?> l = (List<?>) o;
        List<Object> out = new ArrayList<Object>();
        for (long i = a; st > 0 ? i < b : i > b; i = sliceNext(i, st, b)) {
            out.add(l.get((int) i));
        }
        return out;
    }

    /// The next slice index, or the end when the step passes it: `i + st` itself can
    /// overflow a long when the step is near 2^63.
    private static long sliceNext(long i, long st, long end) {
        if (st > 0) {
            return st >= end - i ? end : i + st;
        }
        return st <= end - i ? end : i + st;
    }

    private static int sliceBound(Object v, int def, int len, long step, Ctx c, int line) {
        if (v == null) {
            return def;
        }
        long i = pyInt(c, v, line);
        if (i < 0) {
            i += len;
        }
        if (step > 0) {
            return (int) Math.max(0, Math.min(len, i));
        }
        return (int) Math.max(-1, Math.min(len - 1, i));
    }

    /// `n` with one more digit, or the largest int: a width out of range must stay a large
    /// width, which the padding charge refuses, and not wrap into a small one.
    private static int decimal(int n, char digit) {
        long v = n * 10L + digit - '0';
        return v > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) v;
    }

    /// A Python format spec: `[[fill]align][sign][,][width][.precision][type]`.
    static String formatSpec(Object v, String spec, Ctx c, int line) {
        int i = 0;
        char fill = ' ';
        char align = 0;
        if (spec.length() > 1 && "<>^".indexOf(spec.charAt(1)) >= 0) {
            fill = spec.charAt(0);
            align = spec.charAt(1);
            i = 2;
        } else if (spec.length() > 0 && "<>^".indexOf(spec.charAt(0)) >= 0) {
            align = spec.charAt(0);
            i = 1;
        }
        boolean plus = false;
        if (i < spec.length() && (spec.charAt(i) == '+' || spec.charAt(i) == '-')) {
            plus = spec.charAt(i) == '+';
            i++;
        }
        if (i < spec.length() && spec.charAt(i) == '0' && align == 0) {
            fill = '0';
            align = '=';
            i++;
        }
        int width = 0;
        while (i < spec.length() && spec.charAt(i) >= '0' && spec.charAt(i) <= '9') {
            width = decimal(width, spec.charAt(i++));
        }
        boolean comma = false;
        if (i < spec.length() && spec.charAt(i) == ',') {
            comma = true;
            i++;
        }
        int precision = -1;
        if (i < spec.length() && spec.charAt(i) == '.') {
            i++;
            precision = 0;
            while (i < spec.length() && spec.charAt(i) >= '0' && spec.charAt(i) <= '9') {
                precision = decimal(precision, spec.charAt(i++));
            }
        }
        char type = i < spec.length() ? spec.charAt(i) : 0;
        String body;
        boolean numeric = Ops.isNum(v);
        if (type == 'f' || type == '%' || numeric && precision >= 0 && type == 0) {
            double d = Ops.toDouble(v, c, line);
            if (type == '%') {
                d *= 100;
            }
            body = fixed(d, precision < 0 ? 6 : precision, true);
            if (comma) {
                body = groups(body);
            }
            if (type == '%') {
                body += "%";
            }
        } else if (type == 'd' || numeric && comma) {
            body = Ops.isPyInt(v) ? Long.toString(Ops.toLong(v)) : Ops.toStr(v, c.py, c);
            if (comma) {
                body = groups(body);
            }
        } else if (type == 'x' || type == 'X' || type == 'b' || type == 'o') {
            long n = Ops.toLong(v);
            int radix = type == 'b' ? 2 : type == 'o' ? 8 : 16;
            body = Long.toString(n, radix);
            if (type == 'X') {
                body = caseOf(body, true);
            }
        } else if (type == 'e') {
            body = Ops.toStr(v, c.py, c);
        } else {
            body = Ops.toStr(v, c.py, c);
            if (precision >= 0 && body.length() > precision) {
                body = body.substring(0, precision);
            }
        }
        if (plus && numeric && !body.startsWith("-")) {
            body = "+" + body;
        }
        if (body.length() >= width) {
            return body;
        }
        if (align == 0) {
            align = numeric ? '>' : '<';
        }
        Ops.chargeRepeat(c, line, 1, width - body.length());
        StringBuilder p = new StringBuilder();
        for (int k = body.length(); k < width; k++) {
            p.append(fill);
        }
        if (align == '<') {
            return body + p;
        }
        if (align == '^') {
            int half = p.length() / 2;
            return p.substring(0, half) + body + p.substring(half);
        }
        if (align == '=' && (body.startsWith("-") || body.startsWith("+"))) {
            return body.charAt(0) + p.toString() + body.substring(1);
        }
        return p + body;
    }

    private static String groups(String num) {
        int start = num.startsWith("-") ? 1 : 0;
        int dot = num.indexOf('.');
        int end = dot < 0 ? num.length() : dot;
        StringBuilder sb = new StringBuilder(num.substring(0, start));
        for (int i = start; i < end; i++) {
            if (i > start && (end - i) % 3 == 0) {
                sb.append(',');
            }
            sb.append(num.charAt(i));
        }
        return sb.append(num.substring(end)).toString();
    }

    /// The value a `format` field names: the next argument, one by number, or a keyword's.
    private static Object field(String name, int auto, Object[] a, String[] kn, Object[] kv,
            Ctx c, int line) {
        int idx = name.length() == 0 ? auto : 0;
        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);
            if (ch < '0' || ch > '9') {
                if (kn != null && has(kn, name)) {
                    return Callable.kw(kn, kv, name);
                }
                throw c.error("KeyError", Ops.repr(name, c), line);
            }
            idx = decimal(idx, ch);
        }
        if (idx >= a.length) {
            throw c.error("IndexError", "Replacement index " + idx + " out of range", line);
        }
        return a[idx];
    }

    /// `"{} and {name}".format(...)` with positional and named fields and format specs.
    static String format(String s, Object[] a, String[] kn, Object[] kv, Ctx c, int line) {
        StringBuilder sb = new StringBuilder();
        int auto = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '{' && i + 1 < s.length() && s.charAt(i + 1) == '{') {
                sb.append('{');
                i++;
            } else if (ch == '}' && i + 1 < s.length() && s.charAt(i + 1) == '}') {
                sb.append('}');
                i++;
            } else if (ch == '{') {
                int end = s.indexOf('}', i);
                if (end < 0) {
                    throw c.error("ValueError", "Single '{' encountered in format string", line);
                }
                String field = s.substring(i + 1, end);
                String spec = null;
                int colon = field.indexOf(':');
                if (colon >= 0) {
                    spec = field.substring(colon + 1);
                    field = field.substring(0, colon);
                }
                boolean repr = field.endsWith("!r");
                if (repr || field.endsWith("!s")) {
                    field = field.substring(0, field.length() - 2);
                }
                Object v = field(field, auto, a, kn, kv, c, line);
                if (field.length() == 0) {
                    auto++;
                }
                if (repr) {
                    v = Ops.repr(v, c);
                }
                Ops.append(c, line, sb, spec == null ? Ops.toStr(v, true, c)
                        : formatSpec(v, spec, c, line));
                i = end;
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    /// `"%s is %d" % (a, b)`.
    static String percentFormat(String s, Object args, Ctx c, int line) {
        List<Object> a;
        if (args instanceof List) {
            a = Ops.iterate(args, c, line, false);
        } else {
            a = new ArrayList<Object>();
            a.add(args);
        }
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch != '%' || i + 1 >= s.length()) {
                sb.append(ch);
                continue;
            }
            int j = i + 1;
            while (j < s.length() && "0123456789.-+".indexOf(s.charAt(j)) >= 0) {
                j++;
            }
            if (j >= s.length()) {
                sb.append(s.substring(i));
                break;
            }
            char t = s.charAt(j);
            String flags = s.substring(i + 1, j);
            if (t == '%') {
                sb.append('%');
            } else {
                if (n >= a.size()) {
                    throw c.error("TypeError", "not enough arguments for format string", line);
                }
                Object v = a.get(n++);
                String spec = flags.startsWith("-") ? "<" + flags.substring(1) : flags;
                if (t == 's') {
                    Ops.append(c, line, sb, formatSpec(Ops.toStr(v, true, c), spec, c, line));
                } else if (t == 'r') {
                    Ops.append(c, line, sb, Ops.repr(v, c));
                } else if (t == 'i') {
                    Ops.append(c, line, sb, formatSpec(v, spec + "d", c, line));
                } else {
                    Ops.append(c, line, sb, formatSpec(v, spec + t, c, line));
                }
            }
            i = j;
        }
        return sb.toString();
    }
}
