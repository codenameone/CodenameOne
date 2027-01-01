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
            Object[] a = args;
            String[] names = kn;
            if (c.py) {
                String kind = self instanceof String ? "str." : self instanceof List ? "list."
                        : "dict.";
                a = bind(c, kind + name, args, kn, kv, line);
                names = a == args ? kn : null; //NOPMD CompareObjectsWithEquals - bind made a new array
            }
            return callMethod(c, self, name, a, names, kv, line);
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
            Object[] a = c.py ? bind(c, name, args, kn, kv, line) : args;
            return callGlobal(c, name, a, a == args ? kn : null, kv, line); //NOPMD CompareObjectsWithEquals - bind made a new array
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Fn && ((Fn) o).name.equals(name);
        }

        @Override
        public int hashCode() {
            return name.hashCode();
        }

        @Override
        public String toString() {
            return ctx.py && in(TYPES, name) ? "<class '" + name + "'>" : "function " + name;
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
            if (kn != null) {
                throw c.error("TypeError", name + "() takes no keyword arguments", line);
            }
            return new ScriptError(name, args.length > 0 ? Ops.toStr(args[0], c.py, c) : "");
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof ErrorType && ((ErrorType) o).name.equals(name);
        }

        @Override
        public int hashCode() {
            return name.hashCode();
        }

        @Override
        public String toString() {
            return ctx.py ? "<class '" + name + "'>" : "function " + name;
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

    /// What `type` answers for a value: the function of that name, or a name alone.
    static final String[] TYPES = {"str", "int", "float", "bool", "list", "dict", "tuple", "set",
        "range", "NoneType", "function", "object"};

    /// The parameters of Python's built-in functions and methods, in order. One that is not
    /// here takes any number of arguments, or keywords of its own that its code reads. `*`
    /// starts the parameters given by keyword only, `_` marks one that has no keyword and `?`
    /// one that can be left out.
    private static final String[] SIGNATURES = {
        "len:_o", "range:_a,_b?,_c?", "str:object?", "repr:_o", "int:_x?,base?", "float:_x?", "bool:_x?",
        "abs:_x", "sum:_i,start?", "reversed:_i", "enumerate:iterable,start?",
        "round:number,ndigits?", "list:_i?", "tuple:_i?", "set:_i?", "isinstance:_o,_t", "type:_o",
        "any:_i", "all:_i", "map:_f,_i", "filter:_f,_i", "chr:_i", "ord:_c", "divmod:_a,_b",
        "pow:base,exp", "json.dumps:obj,*,indent,sort_keys", "json.loads:s",
        "random.random:", "random.randint:a,b", "random.uniform:a,b", "random.choice:seq",
        "random.shuffle:x",
        "str.upper:", "str.lower:", "str.strip:_c?", "str.lstrip:_c?", "str.rstrip:_c?",
        "str.split:sep?,maxsplit?", "str.splitlines:", "str.join:_i", "str.replace:_o,_n,count?",
        "str.startswith:_p,_s?,_e?", "str.endswith:_p,_s?,_e?", "str.find:_s,_s?,_e?",
        "str.index:_s,_s?,_e?", "str.rfind:_s,_s?,_e?", "str.count:_s,_s?,_e?", "str.isdigit:",
        "str.isalpha:", "str.isspace:", "str.isupper:", "str.islower:", "str.title:",
        "str.capitalize:", "str.zfill:_w", "str.ljust:_w,_f?", "str.rjust:_w,_f?",
        "list.append:_o", "list.extend:_i", "list.insert:_i,_o", "list.pop:_i?", "list.remove:_o",
        "list.index:_o,_s?,_e?", "list.count:_o", "list.reverse:",
        "list.copy:", "list.clear:", "dict.keys:", "dict.values:", "dict.items:", "dict.get:_k,_d?",
        "dict.pop:_k,_d?", "dict.setdefault:_k,_d?", "dict.copy:", "dict.clear:"};

    /// The arguments of a Python built-in as its code reads them, by position: a keyword moves
    /// to its parameter's place, and what the function does not take is an error, as it is for
    /// a function of the script. Ignoring one would give a wrong answer without a word.
    static Object[] bind(Ctx c, String name, Object[] args, String[] kn, Object[] kv, int line) {
        String found = null;
        for (int i = 0; i < SIGNATURES.length && found == null; i++) {
            String s = SIGNATURES[i];
            if (s.length() > name.length() && s.charAt(name.length()) == ':' && s.startsWith(name)) {
                found = s.substring(name.length() + 1);
            }
        }
        if (found == null) {
            String[] known = "print".equals(name) ? new String[] {"sep", "end", "flush"}
                    : "sorted".equals(name) || "list.sort".equals(name) ? new String[] {"key", "reverse"}
                    : "min".equals(name) || "max".equals(name) ? new String[] {"key", "default"}
                    : "dict".equals(name) || "dict.update".equals(name) || "str.format".equals(name)
                    ? null : new String[0];
            for (int i = 0; known != null && kn != null && i < kn.length; i++) {
                if (!in(known, kn[i])) {
                    throw unexpected(c, name, kn[i], line);
                }
            }
            return args;
        }
        // cn1-rule: UnpaidOverload - the text is our own signature of the function, not the script's
        List<Object> names = found.length() == 0 ? new ArrayList<Object>() : split(found, ",", -1);
        int only = names.indexOf("*");
        if (only >= 0) {
            names.remove(only);
        }
        int most = only >= 0 ? only : names.size();
        int least = 0;
        // cn1-rule: NotCharged - the text is our own signature of the function, not the script's
        for (int i = 0; i < names.size(); i++) {
            String n = (String) names.get(i);
            if (n.endsWith("?")) {
                names.set(i, n.substring(0, n.length() - 1));
            } else if (i < most) {
                least = i + 1;
            }
        }
        if (args.length > most) {
            throw c.error("TypeError", name + "() takes at most " + most + " arguments ("
                    + args.length + " given)", line);
        }
        if (kn == null || kn.length == 0) {
            if (args.length < least) {
                throw missing(c, name, (String) names.get(args.length), line);
            }
            return args;
        }
        // cn1-rule: NotCharged - the text is our own signature of the function, not the script's
        for (int i = args.length; i < least; i++) {
            if (!in(kn, (String) names.get(i))) {
                throw missing(c, name, (String) names.get(i), line);
            }
        }
        Object[] all = new Object[names.size()];
        System.arraycopy(args, 0, all, 0, args.length);
        int size = args.length;
        for (int i = 0; i < kn.length; i++) {
            int at = kn[i].startsWith("_") ? -1 : names.indexOf(kn[i]);
            if (at < 0) {
                throw unexpected(c, name, kn[i], line);
            }
            if (at < args.length) {
                throw c.error("TypeError", name + "() got multiple values for argument '" + kn[i]
                        + "'", line);
            }
            all[at] = kv[i];
            size = Math.max(size, at + 1);
        }
        Object[] out = new Object[size];
        System.arraycopy(all, 0, out, 0, size);
        return out;
    }

    private static ScriptException missing(Ctx c, String name, String parameter, int line) {
        return c.error("TypeError", name + "() is missing a required argument"
                + (parameter.startsWith("_") ? "" : ": '" + parameter + "'"), line);
    }

    private static ScriptException unexpected(Ctx c, String name, String keyword, int line) {
        return c.error("TypeError", name + "() got an unexpected keyword argument '" + keyword
                + "'", line);
    }

    /// Whether `o` is a built-in function or type, which are equal by name.
    static boolean isType(Object o) {
        return o instanceof Fn || o instanceof ErrorType;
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
        "ArithmeticError", "StopIteration", "OverflowError", "RecursionError", "UnboundLocalError"};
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
            if ("__name__".equals(name) && o instanceof Callable) {
                return o instanceof Fn ? ((Fn) o).name : o instanceof ErrorType
                        ? ((ErrorType) o).name : o instanceof Closure ? ((Closure) o).name
                        : ((Method) o).name;
            }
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
            Ops.put(c, line, (Map<Object, Object>) o, name, v);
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
            return replaceFirst(c, line, s, from, to, -1);
        }
        c.scan(s.length(), line);
        long found = 0;
        for (int i = s.indexOf(from); i >= 0; i = s.indexOf(from, i + from.length())) {
            found++;
        }
        Ops.chargeConcat(c, line, s.length() + found * (to.length() - from.length()));
        return replaceAll(s, from, to);
    }

    /// `split` as a script calls it: the text is read through, and each piece is a string.
    private static List<Object> split(Ctx c, int line, String s, String sep, int max) {
        Ops.chargeText(c, line, s.length(), s.length());
        if (sep != null && sep.length() == 0) {
            Ops.chargePieces(c, line, s.length());
        } else {
            long pieces = 1;
            char first = sep == null ? ' ' : sep.charAt(0);
            for (int i = 0; i < s.length(); i++) {
                if (sep == null ? Character.isWhitespace(s.charAt(i)) : s.charAt(i) == first) {
                    pieces++;
                }
            }
            Ops.chargePieces(c, line, pieces);
        }
        return split(s, sep, max);
    }

    /// A text method that reads its receiver through, and whose result is no longer than it.
    private static void read(Ctx c, int line, String s) {
        Ops.chargeText(c, line, s.length(), s.length());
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
            // cn1-rule: NotCharged - the overload with a Ctx pays before it comes here, and bind splits our own
            // signatures
            for (int i = 0; i < s.length(); i++) {
                out.add(String.valueOf(s.charAt(i)));
            }
            return out;
        }
        int at = 0;
        // cn1-rule: NotCharged - the overload with a Ctx pays before it comes here, and bind splits our own
        // signatures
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
            // never more of `fill` than is needed, as only the padding is paid for
            int left = n - s.length() - p.length();
            p.append(fill.length() <= left ? fill : fill.substring(0, left));
        }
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
            c.charge(1, line);
            Ops.chargeText(c, line, added, sb.length() + (long) added);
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
            return mapMethod(c, (Map<Object, Object>) self, name, a, kn, kv, line);
        }
        if (self instanceof Double) {
            double d = ((Double) self).doubleValue();
            if ("toFixed".equals(name)) {
                int digits = integer(a, 0, 0, c, line);
                if (digits < 0 || digits > 100) {
                    throw c.error("RangeError", "toFixed() digits must be between 0 and 100", line);
                }
                // as JavaScript: from 1e21 up the number keeps its exponent form
                if (Math.abs(d) >= 1e21) {
                    return Ops.numStr(d, false);
                }
                return fixed(d, digits, false);
            }
            int radix = integer(a, 0, 10, c, line);
            if (radix < 2 || radix > 36) {
                throw c.error("RangeError", "toString() radix must be between 2 and 36", line);
            }
            return radix == 10 || Double.isNaN(d) || Double.isInfinite(d)
                    ? Ops.toStr(self, false, c) : radixStr(d, radix);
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
        digits = Math.max(0, Math.min(MAX_DIGITS, digits));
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

    /// A number in another base, with as many digits after the point as tell it from its
    /// neighbours.
    private static String radixStr(double value, int radix) {
        double d = Math.abs(value);
        double whole = Math.floor(d);
        double rest = d - whole;
        StringBuilder sb = new StringBuilder();
        while (whole >= 9007199254740992.0) {
            // the last digits of a number this large are not known: JavaScript writes zeros
            whole /= radix;
            sb.append('0');
        }
        do {
            double digit = whole % radix;
            sb.append(Character.forDigit((int) digit, radix));
            whole = (whole - digit) / radix;
        } while (whole > 0);
        if (value < 0) {
            sb.append('-');
        }
        sb.reverse();
        if (rest > 0) {
            sb.append('.');
            // half the distance to the next double: digits below it say nothing
            // (which underflows for the smallest numbers, and the digits then never ended)
            double unit = Math.max(Double.MIN_VALUE,
                    (Double.longBitsToDouble(Double.doubleToLongBits(d) + 1) - d) / 2);
            do {
                rest *= radix;
                unit *= radix;
                int digit = (int) rest;
                rest -= digit;
                if (rest + unit > 1 && (rest > 0.5 || rest == 0.5 && (digit & 1) == 1)) {
                    // rounds up, carrying through digits that are already the highest
                    while (digit == radix - 1 && sb.charAt(sb.length() - 1) != '.') {
                        digit = Character.digit(sb.charAt(sb.length() - 1), radix);
                        sb.setLength(sb.length() - 1);
                    }
                    digit++;
                    rest = 0;
                }
                sb.append(Character.forDigit(digit, radix));
            } while (rest >= unit);
        }
        return sb.toString();
    }

    /// `x` as `DIGITS` with `digits` of them and the exponent of the first in `exp[0]`,
    /// rounded half to even on the exact value.
    private static String significant(double x, int digits, int[] exp) {
        if (x == 0) {
            exp[0] = 0;
            StringBuilder zero = new StringBuilder();
            for (int i = 0; i < digits; i++) {
                zero.append('0');
            }
            return zero.toString();
        }
        int[] point = new int[1];
        boolean power = "1".equals(Ops.digits(x, point));
        int e = point[0] - 1;
        String s;
        if (e < digits) {
            s = scaledDigits(x, digits - 1 - e, true);
            // 1e-7 is a little less than it is written as: 9.99999999999999954e-8
            String below = power ? scaledDigits(x, digits - e, true) : "";
            if (below.length() == digits) {
                e--;
                s = below;
            }
        } else {
            // more digits before the point than are asked for: the exact ones are rounded
            double whole = Math.floor(x);
            String all = scaledDigits(whole, 0, true);
            e = all.length() - 1;
            char next = all.charAt(digits);
            boolean more = x > whole;
            for (int i = digits + 1; i < all.length() && !more; i++) {
                more = all.charAt(i) != '0';
            }
            boolean up = next > '5' || next == '5' && (more || (all.charAt(digits - 1) & 1) == 1);
            char[] c = all.substring(0, digits).toCharArray();
            for (int i = digits - 1; up && i >= 0; i--) {
                up = c[i] == '9';
                c[i] = up ? '0' : (char) (c[i] + 1);
            }
            s = up ? "1" + new String(c) : new String(c);
        }
        if (s.length() > digits) {
            // 9.99 rounded up to 10.0
            s = s.substring(0, digits);
            e++;
        }
        exp[0] = e;
        return s;
    }

    /// `d` in exponent form with `precision` digits after the point.
    private static String scientific(double d, int precision, boolean alternate) {
        int[] exp = new int[1];
        String s = significant(Math.abs(d), precision + 1, exp);
        return (Double.doubleToLongBits(d) < 0 ? "-" : "") + s.charAt(0)
                + (precision > 0 ? "." + s.substring(1) : alternate ? "." : "") + Ops.exponent(exp[0], true);
    }

    /// Python's `g`: `precision` significant digits, in exponent form when the exponent is
    /// below -4 or from `limit` up, without trailing zeros unless `alternate` keeps them.
    private static String general(double d, int precision, int limit, boolean alternate) {
        int[] exp = new int[1];
        String s = significant(Math.abs(d), precision, exp);
        int n = s.length();
        while (!alternate && n > 1 && s.charAt(n - 1) == '0') {
            n--;
        }
        s = s.substring(0, n);
        StringBuilder sb = new StringBuilder(Double.doubleToLongBits(d) < 0 ? "-" : "");
        int e = exp[0];
        if (e < -4 || e >= limit) {
            sb.append(s.charAt(0));
            if (n > 1 || alternate) {
                sb.append('.').append(s.substring(1));
            }
            return sb.append(Ops.exponent(e, true)).toString();
        }
        if (e < 0) {
            sb.append("0.");
            // cn1-rule: NotCharged - a number has at most 100 digits here
            for (int i = -1; i > e; i--) {
                sb.append('0');
            }
            return sb.append(s).toString();
        }
        // cn1-rule: NotCharged - a number has at most 100 digits here
        for (int i = 0; i < Math.max(n, e + 1); i++) {
            if (i == e + 1) {
                sb.append('.');
            }
            sb.append(i < n ? s.charAt(i) : '0');
        }
        if (alternate && n <= e + 1) {
            sb.append('.');
        }
        return sb.toString();
    }

    /// The most digits after the point that are written, which is as far as a double has any.
    private static final int MAX_DIGITS = 1074;
    private static final int LIMB = 1000000000;

    /// `x * 10^digits` rounded half up (half to even with `halfEven`), as decimal digits,
    /// computed exactly. A double is
    /// `m * 2^e` with an integer `m`, and the scaled value does not fit a long once
    /// `digits` is large (`(100).toFixed(20)`), so the arithmetic runs on base 10^9 limbs,
    /// least significant first. 37 limbs hold twice the
    /// largest double, and each nine digits asked for take one more.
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
        int[] n = new int[37 + digits / 9 + 1];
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
        // cn1-rule: NotCharged - upper and lower paid to read the text, and the other texts are numbers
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

    /// A Python start or end argument: from the end when negative, and held to the text.
    private static int clip(Object[] a, int i, int def, int len, Ctx c, int line) {
        if (arg(a, i) != null) {
            pyInt(c, a[i], line);
        }
        return bound(a, i, def, len, c, line);
    }

    /// The replacement text for the match of `length` characters at `at`: `$&` is the match,
    /// `$` and a backquote or quote what is before or after it, and `$$` a dollar sign.
    private static String expand(Ctx c, int line, String to, String s, int at, int length) {
        if (to.indexOf('$') < 0) {
            return to;
        }
        StringBuilder sb = new StringBuilder();
        // cn1-rule: NotCharged - what is made here is at least half as long, and the caller pays for it
        for (int i = 0; i < to.length(); i++) {
            char n = i + 1 < to.length() ? to.charAt(i + 1) : 0;
            if (to.charAt(i) != '$' || "$&`'".indexOf(n) < 0) {
                sb.append(to.charAt(i));
                continue;
            }
            i++;
            Ops.append(c, line, sb, n == '$' ? "$" : n == '&' ? s.substring(at, at + length)
                    : n == '`' ? s.substring(0, at) : s.substring(at + length));
        }
        return sb.toString();
    }

    private static String piece(Ctx c, int line, String s, int from, int to) {
        Ops.chargeText(c, line, to - from, to - from);
        return s.substring(from, to);
    }

    /// Python's `replace`, at most `max` times when it is not negative.
    private static String replaceFirst(Ctx c, int line, String s, String from, String to, int max) {
        if (max < 0 && from.length() > 0) {
            return replaceAll(c, line, s, from, to);
        }
        // an empty `from` is found before every character and at the end
        read(c, line, s);
        StringBuilder sb = new StringBuilder();
        int at = 0;
        for (int n = 0; max < 0 || n < max; n++) {
            int i = from.length() == 0 ? n : s.indexOf(from, at);
            if (i < 0 || i > s.length()) {
                break;
            }
            sb.append(s.substring(at, i));
            Ops.append(c, line, sb, to);
            at = i + from.length();
        }
        return sb.append(s.substring(at)).toString();
    }

    private static Object stringMethod(Ctx c, String s, String name, Object[] a, String[] kn,
            Object[] kv, int line) {
        int len = s.length();
        if (c.py) {
            if ("upper".equals(name)) {
                read(c, line, s);
                return caseOf(s, true);
            }
            if ("lower".equals(name)) {
                read(c, line, s);
                return caseOf(s, false);
            }
            if ("strip".equals(name) || "lstrip".equals(name) || "rstrip".equals(name)) {
                read(c, line, s);
                String chars = arg(a, 0) == null ? null : str(a, 0, c);
                return strip(s, chars, !"rstrip".equals(name), !"lstrip".equals(name));
            }
            if ("split".equals(name)) {
                if ("".equals(arg(a, 0))) {
                    throw c.error("ValueError", "empty separator", line);
                }
                return split(c, line, s, arg(a, 0) == null ? null : str(a, 0, c), integer(a, 1, -1, c,
                        line));
            }
            if ("splitlines".equals(name)) {
                List<Object> l = split(c, line, replaceAll(c, line, s, "\r\n", "\n"), "\n", -1);
                if (!l.isEmpty() && "".equals(l.get(l.size() - 1))) {
                    l.remove(l.size() - 1);
                }
                return l;
            }
            if ("join".equals(name)) {
                return join(Ops.iterate(arg(a, 0), c, line, false), s, c, line);
            }
            if ("replace".equals(name)) {
                return replaceFirst(c, line, s, str(a, 0, c), str(a, 1, c), integer(a, 2, -1, c, line));
            }
            if ("startswith".equals(name) || "endswith".equals(name)) {
                int from = clip(a, 1, 0, len, c, line);
                int to = clip(a, 2, len, len, c, line);
                List<?> any = arg(a, 0) instanceof List ? (List<?>) a[0]
                        : Collections.singletonList(str(a, 0, c));
                for (Object o : any) {
                    String w = Ops.toStr(o, true, c);
                    int at = "startswith".equals(name) ? from : to - w.length();
                    if (at >= from && at + w.length() <= to && s.startsWith(w, at)) {
                        return Boolean.TRUE;
                    }
                }
                return Boolean.FALSE;
            }
            if ("find".equals(name) || "index".equals(name) || "rfind".equals(name)
                    || "count".equals(name)) {
                String sub = str(a, 0, c);
                int from = clip(a, 1, 0, len, c, line);
                int to = clip(a, 2, len, len, c, line);
                boolean beyond = arg(a, 1) != null && Ops.toDouble(a[1], c, line) > len || from > to;
                if ("count".equals(name)) {
                    c.scan(to - from, line);
                    if (sub.length() == 0) {
                        return Long.valueOf(beyond ? 0 : to - from + 1L);
                    }
                    int n = 0;
                    for (int i = s.indexOf(sub, from); i >= 0 && i + sub.length() <= to;
                            i = s.indexOf(sub, i + sub.length())) {
                        n++;
                    }
                    return Long.valueOf(n);
                }
                int i;
                if (beyond || sub.length() > to - from) {
                    i = -1;
                } else if ("rfind".equals(name)) {
                    i = s.lastIndexOf(sub, to - sub.length());
                    c.scan(to - Math.max(i, 0), line);
                    i = i < from ? -1 : i;
                } else {
                    i = s.indexOf(sub, from);
                    c.scan((i < 0 ? len : i) - from, line);
                    i = i + sub.length() > to ? -1 : i;
                }
                if (i < 0 && "index".equals(name)) {
                    throw c.error("ValueError", "substring not found", line);
                }
                return Long.valueOf(i);
            }
            if ("isdigit".equals(name) || "isalpha".equals(name) || "isspace".equals(name)
                    || "isupper".equals(name) || "islower".equals(name)) {
                if (len == 0) {
                    return Boolean.FALSE;
                }
                c.scan(len, line);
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
                read(c, line, s);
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
            if ("indexOf".equals(name) || "includes".equals(name)) {
                int from = Math.max(0, Math.min(len, integer(a, 1, 0, c, line)));
                int i = s.indexOf(str(a, 0, c), from);
                c.scan((i < 0 ? len : i) - from, line);
                return "includes".equals(name) ? (Object) Boolean.valueOf(i >= 0) : Ops.num(i);
            }
            if ("lastIndexOf".equals(name)) {
                boolean end = arg(a, 1) == null || Double.isNaN(Ops.toDouble(a[1], c, line));
                int from = end ? len : Math.max(0, integer(a, 1, len, c, line));
                int i = s.lastIndexOf(str(a, 0, c), from);
                c.scan(Math.min(from, len) - Math.max(i, 0), line);
                return Ops.num(i);
            }
            if ("startsWith".equals(name)) {
                int from = Math.max(0, Math.min(len, integer(a, 1, 0, c, line)));
                return Boolean.valueOf(s.startsWith(str(a, 0, c), from));
            }
            if ("endsWith".equals(name)) {
                String w = str(a, 0, c);
                int to = Math.max(0, Math.min(len, integer(a, 1, len, c, line)));
                return Boolean.valueOf(to >= w.length() && s.startsWith(w, to - w.length()));
            }
            if ("slice".equals(name)) {
                int from = bound(a, 0, 0, len, c, line);
                int to = bound(a, 1, len, len, c, line);
                return piece(c, line, s, from, Math.max(from, to));
            }
            if ("substring".equals(name)) {
                int from = Math.max(0, Math.min(len, integer(a, 0, 0, c, line)));
                int to = Math.max(0, Math.min(len, integer(a, 1, len, c, line)));
                return piece(c, line, s, Math.min(from, to), Math.max(from, to));
            }
            if ("substr".equals(name)) {
                int from = bound(a, 0, 0, len, c, line);
                int n = Math.max(0, integer(a, 1, len - from, c, line));
                return piece(c, line, s, from, from + Math.min(len - from, n));
            }
            if ("toUpperCase".equals(name)) {
                read(c, line, s);
                return caseOf(s, true);
            }
            if ("toLowerCase".equals(name)) {
                read(c, line, s);
                return caseOf(s, false);
            }
            if ("trim".equals(name) || "trimStart".equals(name) || "trimEnd".equals(name)) {
                read(c, line, s);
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
                    l = split(c, line, s, str(a, 0, c), -1);
                }
                while (l.size() > limit) {
                    l.remove(l.size() - 1);
                }
                return l;
            }
            if ("replace".equals(name)) {
                String from = str(a, 0, c);
                int i = s.indexOf(from);
                c.scan(i < 0 ? len : i, line);
                if (i < 0) {
                    return s;
                }
                String to = arg(a, 1) instanceof ScriptFunction
                        ? Ops.toStr(call(c, a[1], line, from, Ops.num(i), s), false, c)
                        : expand(c, line, str(a, 1, c), s, i, from.length());
                Ops.chargeConcat(c, line, s.length() + (long) to.length());
                return s.substring(0, i) + to + s.substring(i + from.length());
            }
            if ("replaceAll".equals(name)) {
                boolean made = arg(a, 1) instanceof ScriptFunction;
                if (made || str(a, 1, c).indexOf('$') >= 0) {
                    String from = str(a, 0, c);
                    read(c, line, s);
                    StringBuilder sb = new StringBuilder();
                    int at = 0;
                    int i = s.indexOf(from);
                    while (i >= 0 && i <= len) {
                        sb.append(s.substring(at, i));
                        Ops.append(c, line, sb, made
                                ? Ops.toStr(call(c, a[1], line, from, Ops.num(i), s), false, c)
                                : expand(c, line, str(a, 1, c), s, i, from.length()));
                        at = i + from.length();
                        i = from.length() == 0 ? i + 1 : s.indexOf(from, at);
                    }
                    return sb.append(s.substring(at)).toString();
                }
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
                c.scan(l.size(), line);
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
                c.scan(l.size() - i, line);
                return l.remove(i);
            }
            if ("remove".equals(name) || "index".equals(name)) {
                boolean index = "index".equals(name);
                int to = index ? clip(a, 2, l.size(), l.size(), c, line) : l.size();
                for (int i = index ? clip(a, 1, 0, l.size(), c, line) : 0; i < to && i < l.size(); i++) {
                    paced(c, i, line);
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
                c.charge(l.size() / 16, line);
                for (Object o : l) {
                    if (Ops.equal(o, arg(a, 0), true, c, line)) {
                        n++;
                    }
                }
                return Long.valueOf(n);
            }
            if ("reverse".equals(name)) {
                c.scan(l.size() * 4L, line);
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
                c.scan(l.size(), line);
                return l.isEmpty() ? null : l.remove(0);
            }
            if ("unshift".equals(name)) {
                c.scan(l.size() + (long) a.length, line);
                l.addAll(0, java.util.Arrays.asList(a));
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
                Ops.chargeList(c, line, l.size() - from);
                List<Object> removed = new ArrayList<Object>(l.subList(from, from + n));
                // written once: taking elements out one at a time moves the rest every time
                List<Object> tail = new ArrayList<Object>(l.subList(from + n, l.size()));
                while (l.size() > from) {
                    l.remove(l.size() - 1);
                }
                for (int i = 2; i < a.length; i++) {
                    l.add(a[i]);
                }
                l.addAll(tail);
                return removed;
            }
            if ("indexOf".equals(name) || "includes".equals(name)) {
                for (int i = bound(a, 1, 0, l.size(), c, line); i < l.size(); i++) {
                    paced(c, i, line);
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
                c.scan(l.size() * 4L, line);
                Collections.reverse(l);
                return l;
            }
            if ("sort".equals(name)) {
                final Object f = arg(a, 0);
                chargeSort(c, line, l.size());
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
                        return Double.isNaN(d) ? 0 : Double.compare(d, 0);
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

    /// A step for sixteen elements looked at, so that a search in a long list is paid for as
    /// far as it goes.
    private static void paced(Ctx c, int i, int line) {
        if ((i & 15) == 15) {
            c.charge(1, line);
        }
    }

    /// Pays for the comparisons of a sort, which nothing else counts when they compare numbers.
    private static void chargeSort(Ctx c, int line, int n) {
        int rounds = 1;
        for (int i = n; i > 1; i >>= 1) {
            rounds++;
        }
        c.charge((long) n * rounds / 8, line);
    }

    static void sortPy(final Ctx c, List<Object> l, final Object key, boolean reverse,
            final int line) {
        chargeSort(c, line, l.size());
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

    /// Adds to `m` what `dict` and `update` take: a dictionary or pairs, and keywords.
    private static void merge(Ctx c, Map<Object, Object> m, Object from, String[] kn, Object[] kv,
            int line) {
        if (from instanceof Map) {
            Ops.chargeList(c, line, ((Map<?, ?>) from).size() * 9L);
            m.putAll((Map<?, ?>) from);
        } else if (from != null) {
            for (Object p : Ops.iterate(from, c, line, false)) {
                List<Object> pair = Ops.iterate(p, c, line, false);
                if (pair.size() != 2) {
                    throw c.error("ValueError", "dictionary update sequence element has length "
                            + pair.size() + "; 2 is required", line);
                }
                Ops.put(c, line, m, Ops.key(pair.get(0), true, c), pair.get(1));
            }
        }
        if (kn != null) {
            for (int i = 0; i < kn.length; i++) {
                Ops.put(c, line, m, kn[i], kv[i]);
            }
        }
    }

    private static Object mapMethod(Ctx c, Map<Object, Object> m, String name, Object[] a,
            String[] kn, Object[] kv, int line) {
        if ("hasOwnProperty".equals(name)) {
            return Boolean.valueOf(m.containsKey(Ops.key(arg(a, 0), false, c)));
        }
        if ("keys".equals(name)) {
            Ops.chargeList(c, line, m.size());
            return new ArrayList<Object>(m.keySet());
        }
        if ("values".equals(name)) {
            Ops.chargeList(c, line, m.size());
            return new ArrayList<Object>(m.values());
        }
        if ("items".equals(name)) {
            Ops.chargeList(c, line, m.size() * 8L);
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
                Ops.put(c, line, m, k, arg(a, 1));
            }
            return m.get(k);
        }
        if ("update".equals(name)) {
            if (a.length > 1) {
                throw c.error("TypeError", "update expected at most 1 argument, got " + a.length, line);
            }
            merge(c, m, arg(a, 0), kn, kv, line);
            return null;
        }
        if ("copy".equals(name)) {
            Ops.chargeList(c, line, m.size() * 9L);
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
                    Ops.append(c, line, sb, sep == null ? " " : Ops.toStr(sep, c.py, c));
                }
                Ops.append(c, line, sb, Ops.toStr(a[i], c.py, c));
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
                boolean minus = t.startsWith("-");
                String body = minus || t.startsWith("+") ? t.substring(1) : t;
                char kind = body.length() > 2 && body.charAt(0) == '0' ? body.charAt(1) : 0;
                int named = kind == 'x' || kind == 'X' ? 16 : kind == 'o' || kind == 'O' ? 8
                        : kind == 'b' || kind == 'B' ? 2 : 0;
                if (named != 0 && (base == named || base == 0)) {
                    t = (minus ? "-" : "") + body.substring(2);
                    base = named;
                } else if (base == 0) {
                    base = 10;
                }
                if (base < 2 || base > 36) {
                    throw c.error("ValueError", "int() base must be >= 2 and <= 36, or 0", line);
                }
                try {
                    return Long.valueOf(Long.parseLong(replaceAll(c, line, t, "_", ""), base));
                } catch (NumberFormatException e) {
                    throw c.error("ValueError", "invalid literal for int(): " + Ops.repr(o, c), //NOPMD PreserveStackTrace - script error replaces it
                            line);
                }
            }
            if (a.length == 0) {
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
            if (!fitsLong(d)) {
                throw notWhole(c, d, line);
            }
            return Long.valueOf((long) d);
        }
        if ("float".equals(name)) {
            Object o = arg(a, 0);
            if (o instanceof String) {
                read(c, line, (String) o);
                String t = strip((String) o, null, true, true);
                if ("inf".equalsIgnoreCase(t) || "infinity".equalsIgnoreCase(t)
                        || "+inf".equalsIgnoreCase(t)) {
                    return Double.valueOf(Double.POSITIVE_INFINITY);
                }
                if ("-inf".equalsIgnoreCase(t) || "-infinity".equalsIgnoreCase(t)) {
                    return Double.valueOf(Double.NEGATIVE_INFINITY);
                }
                if ("nan".equalsIgnoreCase(t)) {
                    return Double.valueOf(Double.NaN);
                }
                if (!Ops.isDecimal(t)) {
                    throw c.error("ValueError", "could not convert string to float: "
                            + Ops.repr(o, c), line);
                }
                return Double.valueOf(Double.parseDouble(t));
            }
            return Double.valueOf(a.length == 0 ? 0 : Ops.toDouble(o, c, line));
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
                paced(c, i, line);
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
                c.made(56, line);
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
                Ops.chargeList(c, line, 4L + ls.size());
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
            if (a.length > 1) {
                throw c.error("TypeError", "dict expected at most 1 argument, got " + a.length, line);
            }
            merge(c, m, arg(a, 0), kn, kv, line);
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
                String n = ty instanceof Fn ? ((Fn) ty).name : "";
                // tuples and sets are lists here
                if (n.equals(actual) || "int".equals(n) && "bool".equals(actual)
                        || "list".equals(actual) && ("tuple".equals(n) || "set".equals(n))) {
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
            Object o = arg(a, 0);
            return o instanceof ScriptError ? new ErrorType(((ScriptError) o).type, c)
                    : new Fn(Ops.typeName(o, true), c);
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
            long p = pyInt(c, arg(a, 0), line);
            if (p < 0 || p > 0x10FFFF) {
                throw c.error("ValueError", "chr() arg not in range(0x110000)", line);
            }
            return character(p);
        }
        if ("ord".equals(name)) {
            String s = str(a, 0, c);
            if (s.length() == 2 && s.charAt(0) >= 0xD800 && s.charAt(0) < 0xDC00
                    && s.charAt(1) >= 0xDC00 && s.charAt(1) < 0xE000) {
                return Long.valueOf(0x10000 + ((s.charAt(0) - 0xD800L) << 10) + s.charAt(1) - 0xDC00);
            }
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
            if (!Ops.isPyInt(v) && !fitsLong(d)) {
                throw notWhole(c, d, line);
            }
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
        if (Ops.isPyInt(v)) {
            return Long.valueOf(roundWhole(c, Ops.toLong(v), n, line));
        }
        if (n < -308 && !Double.isNaN(d) && !Double.isInfinite(d)) {
            // the scale would not fit a double, and half of it is more than any that does
            return Double.valueOf(d < 0 || 1 / d < 0 ? -0.0 : 0.0);
        }
        double scale = MathUtil.pow(10, -Math.max(n, -308));
        double q = d / scale;
        double r = Double.isNaN(d) || Double.isInfinite(d) ? d
                : Math.abs(q) >= 9007199254740992.0 ? d : roundHalfEven(q) * scale;
        return Double.valueOf(r);
    }

    /// An integer rounded to `-n` zeros, ties to even, in whole numbers: a double has no
    /// room for the digits that decide it past 2^53.
    private static long roundWhole(Ctx c, long v, long n, int line) {
        if (n < -19) {
            return 0;
        }
        if (n == -19) {
            // 10^19 does not fit, though half of it does
            if (v <= 5000000000000000000L && v >= -5000000000000000000L) {
                return 0;
            }
            throw c.error("OverflowError", "integer too large for 64 bits", line);
        }
        long scale = 1;
        for (long i = n; i < 0; i++) {
            scale *= 10;
        }
        long q = v / scale;
        long twice = Math.abs(v % scale) * 2;
        if (twice > scale || twice == scale && (q & 1) != 0) {
            q += v < 0 ? -1 : 1;
        }
        if (q > Long.MAX_VALUE / scale || q < Long.MIN_VALUE / scale) {
            throw c.error("OverflowError", "integer too large for 64 bits", line);
        }
        return q * scale;
    }

    /// Whether `d` has a whole part an integer can hold. A cast would answer the largest one
    /// for what does not, which looks like a result.
    private static boolean fitsLong(double d) {
        return d >= -9223372036854775808.0 && d < 9223372036854775808.0;
    }

    private static ScriptException notWhole(Ctx c, double d, int line) {
        if (!Double.isNaN(d) && !Double.isInfinite(d)) {
            return c.error("OverflowError", "float too large for a 64 bit integer", line);
        }
        return c.error(Double.isNaN(d) ? "ValueError" : "OverflowError",
                "cannot convert float " + (Double.isNaN(d) ? "NaN" : "infinity") + " to integer", line);
    }

    private static String character(long p) {
        if (p < 0x10000) {
            return String.valueOf((char) p);
        }
        return new StringBuilder().append((char) (0xD800 + ((p - 0x10000) >> 10)))
                .append((char) (0xDC00 + ((p - 0x10000) & 0x3FF))).toString();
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
            c.scan(s.length(), line);
            if (s.startsWith("Infinity") || s.startsWith("+Infinity") || s.startsWith("-Infinity")) {
                return Ops.num(s.charAt(0) == '-' ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY);
            }
            int end = 0;
            while (end < s.length() && ("0123456789.eE+-".indexOf(s.charAt(end)) >= 0)) {
                end++;
            }
            // the longest prefix that is a number: past it come at most a second sign, point or
            // exponent, so the end is found going forward instead of trying every length
            int good = 0;
            boolean dot = false;
            boolean digit = false;
            for (int i = 0; i < end; i++) {
                char ch = s.charAt(i);
                if (ch >= '0' && ch <= '9') {
                    digit = true;
                    good = i + 1;
                } else if (ch == '.' && !dot) {
                    dot = true;
                } else if ((ch == 'e' || ch == 'E') && digit) {
                    int e = i + 1;
                    if (e < end && (s.charAt(e) == '-' || s.charAt(e) == '+')) {
                        e++;
                    }
                    while (e < end && s.charAt(e) >= '0' && s.charAt(e) <= '9') {
                        good = ++e;
                    }
                    break;
                } else if (i > 0 || ch == '.' || ch == 'e' || ch == 'E') {
                    break;
                }
            }
            return Ops.num(good == 0 ? Double.NaN : Double.parseDouble(s.substring(0, good)));
        }
        if ("parseInt".equals(name)) {
            String s = strip(str(a, 0, c), null, true, true);
            int radix = integer(a, 1, 0, c, line);
            boolean guess = radix == 0 || radix == 16;
            radix = radix == 0 ? 10 : radix;
            if (radix < 2 || radix > 36) {
                return Ops.num(Double.NaN);
            }
            boolean neg = s.startsWith("-");
            if (neg || s.startsWith("+")) {
                s = s.substring(1);
            }
            if (guess && (s.startsWith("0x") || s.startsWith("0X"))) {
                s = s.substring(2);
                radix = 16;
            }
            c.scan(s.length(), line);
            int i = 0;
            while (i < s.length() && s.charAt(i) < 0x80 && Character.digit(s.charAt(i), radix) >= 0) {
                i++;
            }
            String run = s.substring(0, i);
            // Java's decimal parser rounds once; adding up digits rounds at each of them
            double v = radix == 10 && i > 0 ? Double.parseDouble(run) : Ops.digits(run, radix);
            return Ops.num(neg ? -v : v);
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
                Ops.append(c, line, sb, a[i] instanceof Map || a[i] instanceof List
                        ? Json.write(a[i], c) : Ops.toStr(a[i], false, c));
            }
            c.engine.print(sb.toString(), "", false);
            return null;
        }
        if ("JSON".equals(module) || "json".equals(module)) {
            if (!c.py && arg(a, 1) != null) {
                // refused, as leaving it out would write or read the wrong values
                throw c.error("TypeError", "JSON." + fn + " takes no replacer or reviver here", line);
            }
            if ("stringify".equals(fn) || "dumps".equals(fn)) {
                if (!c.py && arg(a, 0) instanceof ScriptFunction) {
                    return null; // undefined, as for any value JSON has no form for
                }
                Object indent = arg(a, c.py ? 1 : 2);
                String level = null;
                if (indent instanceof String) {
                    level = (String) indent;
                } else if (indent != null) {
                    int n = Math.max(0, Math.min(c.py ? 100 : 10, integer(a, c.py ? 1 : 2, 0, c, line)));
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < n; i++) {
                        sb.append(' ');
                    }
                    level = sb.toString();
                }
                if (!c.py && "".equals(level)) {
                    level = null;
                }
                return Json.write(arg(a, 0), c, level, c.py && Ops.truthy(arg(a, 2), true));
            }
            String text = str(a, 0, c);
            // the values made are at most half as many as the characters read
            Ops.chargePieces(c, line, text.length() / 2);
            try {
                return Json.read(text, c.py);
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
                        Ops.chargeList(c, line, ((Map<?, ?>) a[i]).size() * 9L);
                        target.putAll((Map<Object, Object>) a[i]);
                    }
                }
                return target;
            }
            if (!(o instanceof Map)) {
                return new ArrayList<Object>();
            }
            return mapMethod(c, (Map<Object, Object>) o, "entries".equals(fn) ? "items" : fn,
                    new Object[0], null, null, line);
        }
        if ("Array".equals(module)) {
            if ("isArray".equals(fn)) {
                return Boolean.valueOf(arg(a, 0) instanceof List);
            }
            List<Object> l;
            if (arg(a, 0) instanceof Map) {
                // `{length: n}` with its elements under their numbers
                Map<?, ?> from = (Map<?, ?>) a[0];
                double n = Math.floor(Ops.toDouble(from.get("length"), c, line));
                Ops.chargeRepeat(c, line, 1, (long) n);
                l = new ArrayList<Object>();
                for (int i = 0; i < n; i++) {
                    l.add(from.get(String.valueOf(i)));
                }
            } else {
                l = Ops.iterate(arg(a, 0), c, line, false);
            }
            for (int i = 0; arg(a, 1) != null && i < l.size(); i++) {
                l.set(i, call(c, a[1], line, l.get(i), Ops.num(i)));
            }
            return l;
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
            if ("choice".equals(fn) && arg(a, 0) instanceof List && !((List<?>) a[0]).isEmpty()) {
                return ((List<?>) a[0]).get(RANDOM.nextInt(((List<?>) a[0]).size()));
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
        if ("hypot".equals(fn)) {
            return Ops.num(hypot(c, a, line));
        }
        double x = Ops.toDouble(arg(a, 0), c, line);
        double y = a.length > 1 ? Ops.toDouble(a[1], c, line) : 0;
        if ("floor".equals(fn) || "ceil".equals(fn) || "trunc".equals(fn)) {
            double r = "floor".equals(fn) ? Math.floor(x) : "ceil".equals(fn) ? Math.ceil(x)
                    : x < 0 ? Math.ceil(x) : Math.floor(x);
            if (py && !Ops.isPyInt(a[0]) && !fitsLong(r)) {
                throw notWhole(c, r, line);
            }
            return py ? (Object) Long.valueOf(Ops.isPyInt(a[0]) ? Ops.toLong(a[0]) : (long) r) : Ops.num(r);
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
        if (py && ("sqrt".equals(fn) && x < 0
                || ("log".equals(fn) || "log10".equals(fn)) && (x <= 0 || a.length > 1 && y <= 0)
                || ("asin".equals(fn) || "acos".equals(fn)) && (x < -1 || x > 1)
                || ("sin".equals(fn) || "cos".equals(fn) || "tan".equals(fn)) && Double.isInfinite(x))) {
            throw c.error("ValueError", "math domain error", line);
        }
        double r;
        if ("abs".equals(fn) || "fabs".equals(fn)) {
            r = Math.abs(x);
        } else if ("round".equals(fn)) {
            r = Math.floor(x + 0.5);
        } else if ("pow".equals(fn)) {
            r = c.py ? Ops.pyPow(x, y) : MathUtil.pow(x, y);
            if (c.py && (x == 0 && y < 0 || x < 0 && Double.isNaN(r) && !Double.isNaN(y))) {
                throw c.error("ValueError", "math domain error", line);
            }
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
        } else if ("radians".equals(fn)) {
            r = Math.toRadians(x);
        } else if ("degrees".equals(fn)) {
            r = Math.toDegrees(x);
        } else {
            throw c.error("TypeError", fn + " is not a function", line);
        }
        return Ops.num(r);
    }

    /// The length of a vector of any number of coordinates.
    private static double hypot(Ctx c, Object[] a, int line) {
        double sum = 0;
        double max = 0;
        boolean infinite = false;
        for (Object o : a) {
            double d = Math.abs(Ops.toDouble(o, c, line));
            infinite |= Double.isInfinite(d);
            max = Math.max(max, d);
            sum += d * d;
        }
        if (infinite) {
            // whatever the others are, once they are known to be numbers
            return Double.POSITIVE_INFINITY;
        }
        if (max > 0 && (Double.isInfinite(sum) || sum < 1e-290)) {
            // the squares do not fit a double, though the length does
            sum = 0;
            for (Object o : a) {
                double d = Ops.toDouble(o, c, line) / max;
                sum += d * d;
            }
            return max * Math.sqrt(sum);
        }
        return Math.sqrt(sum);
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
            Ops.chargeText(c, line, sliceSize(a, b, st), sliceSize(a, b, st));
            if (st == 1) {
                return a < b ? s.substring(a, b) : "";
            }
            StringBuilder sb = new StringBuilder();
            for (long i = a; st > 0 ? i < b : i > b; i = sliceNext(i, st, b)) {
                sb.append(s.charAt((int) i));
            }
            return sb.toString();
        }
        List<?> l = (List<?>) o;
        Ops.chargeList(c, line, sliceSize(a, b, st));
        List<Object> out = new ArrayList<Object>();
        for (long i = a; st > 0 ? i < b : i > b; i = sliceNext(i, st, b)) {
            out.add(l.get((int) i));
        }
        return out;
    }

    private static long sliceSize(long a, long b, long st) {
        if (st > 0 ? a >= b : a <= b) {
            return 0;
        }
        return st > 0 ? (b - a - 1) / st + 1 : (b - a + 1) / st + 1;
    }

    /// Python's `del l[a:b:step]`.
    @SuppressWarnings("unchecked")
    static void deleteSlice(Object o, Object lo, Object hi, Object step, Ctx c, int line) {
        if (!(o instanceof List)) {
            throw c.error("TypeError", "'" + Ops.typeName(o, true)
                    + "' object does not support item deletion", line);
        }
        List<Object> l = (List<Object>) o;
        int len = l.size();
        long st = step == null ? 1 : pyInt(c, step, line);
        if (st == 0) {
            throw c.error("ValueError", "slice step cannot be zero", line);
        }
        int a = sliceBound(lo, st > 0 ? 0 : len - 1, len, st, c, line);
        int b = sliceBound(hi, st > 0 ? len : -1, len, st, c, line);
        Ops.chargeList(c, line, len);
        boolean[] gone = new boolean[len];
        for (long i = a; st > 0 ? i < b : i > b; i = sliceNext(i, st, b)) {
            gone[(int) i] = true;
        }
        List<Object> kept = new ArrayList<Object>();
        for (int i = 0; i < len; i++) {
            if (!gone[i]) {
                kept.add(l.get(i));
            }
        }
        l.clear();
        l.addAll(kept);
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
        if (spec.length() > 1 && "<>^=".indexOf(spec.charAt(1)) >= 0) {
            fill = spec.charAt(0);
            align = spec.charAt(1);
            i = 2;
        } else if (spec.length() > 0 && "<>^=".indexOf(spec.charAt(0)) >= 0) {
            align = spec.charAt(0);
            i = 1;
        }
        boolean plus = false;
        boolean space = false;
        boolean minus = i < spec.length() && spec.charAt(i) == '-';
        boolean fromSpec = align == '=';
        if (i < spec.length() && "+- ".indexOf(spec.charAt(i)) >= 0) {
            plus = spec.charAt(i) == '+';
            space = spec.charAt(i) == ' ';
            i++;
        }
        boolean alternate = i < spec.length() && spec.charAt(i) == '#';
        if (alternate) {
            i++;
        }
        if (i < spec.length() && spec.charAt(i) == '0') {
            // fills with zeros where the spec names no fill, after the sign unless it is aligned
            if (align == 0 || spec.charAt(0) == align && (spec.length() < 2 || spec.charAt(1) != align)) {
                fill = '0';
            }
            align = align != 0 ? align : v instanceof String ? '<' : '=';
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
        char type = i < spec.length() ? spec.charAt(i++) : 0;
        if (i < spec.length()) {
            throw c.error("ValueError", "Invalid format specifier " + Ops.repr(spec, c), line);
        }
        String body;
        boolean numeric = Ops.isNum(v);
        boolean number = numeric || v instanceof Boolean;
        if (type != 0 && ("bcdoxXeEfFgG%s".indexOf(type) < 0
                || (type == 's' ? number : "eEfFgG%".indexOf(type) >= 0 ? !number : !Ops.isPyInt(v)))) {
            throw c.error("ValueError", "Unknown format code '" + type + "' for object of type '"
                    + Ops.typeName(v, true) + "'", line);
        }
        // what has no meaning for the kind of value is refused, as leaving it out would format
        // the value another way than the script says
        String kind = type == 0 ? "" : String.valueOf(type);
        boolean asInteger = Ops.isPyInt(v) && (type == 0 && (numeric || spec.length() > 0)
                || type != 0 && "bcdoxX".indexOf(type) >= 0);
        if (precision >= 0 && asInteger) {
            throw c.error("ValueError", "Precision not allowed in integer format specifier", line);
        }
        if (comma && (type == 's' || type != 0 && "bcoxX".indexOf(type) >= 0 || v instanceof String)) {
            throw c.error("ValueError", "Cannot specify ',' with '" + (kind.length() == 0 ? "s" : kind)
                    + "'.", line);
        }
        if (type == 'c' && (alternate || plus || space || minus)) {
            throw c.error("ValueError", "Sign or alternate form not allowed with integer format"
                    + " specifier 'c'", line);
        }
        if (v instanceof String && (alternate || plus || space || minus || align == '=' && fromSpec)) {
            throw c.error("ValueError", (align == '=' ? "'=' alignment" : alternate ? "Alternate form (#)"
                    : "Sign") + " not allowed in string format specifier", line);
        }
        double value = number ? Ops.toDouble(v, c, line) : 0;
        boolean special = Double.isNaN(value) || Double.isInfinite(value);
        if (precision > 100 && "eEgG".indexOf(type) >= 0) {
            throw c.error("ValueError", "Too many decimal digits in format string", line);
        }
        if (special) {
            body = Ops.numStr(value, true) + (type == '%' ? "%" : "");
        } else if (type == 'e' || type == 'E') {
            body = scientific(value, precision < 0 ? 6 : precision, alternate);
        } else if (type == 'g' || type == 'G' || numeric && type == 0 && precision >= 0) {
            int p = precision < 0 ? 6 : Math.min(100, Math.max(1, precision));
            // without a type a float keeps a digit after the point, and leaves room for it
            body = general(value, p, type == 0 ? p - 1 : p, alternate);
            if (type == 0 && body.endsWith(".")) {
                body += "0";
            } else if (type == 0 && body.indexOf('.') < 0 && body.indexOf('e') < 0) {
                body += ".0";
            }
            if (comma) {
                body = groups(body);
            }
        } else if (type == 'c') {
            long p = Ops.toLong(v);
            if (p < 0 || p > 0x10FFFF) {
                throw c.error("OverflowError", "%c arg not in range(0x110000)", line);
            }
            body = character(p);
        } else if (type == 'f' || type == 'F' || type == '%') {
            double d = Ops.toDouble(v, c, line);
            if (type == '%') {
                d *= 100;
            }
            if (precision > MAX_DIGITS) {
                throw c.error("ValueError", "precision too big", line);
            }
            c.charge(Math.max(0, precision), line);
            body = fixed(d, precision < 0 ? 6 : precision, true) + (alternate && precision == 0 ? "." : "");
            if (comma) {
                body = groups(body);
            }
            if (type == '%') {
                body += "%";
            }
        } else if (type == 'd' || number && type == 0 && (comma || v instanceof Boolean && spec.length() > 0)) {
            body = Ops.isPyInt(v) ? Long.toString(Ops.toLong(v)) : Ops.toStr(v, c.py, c);
            if (comma) {
                body = groups(body);
            }
        } else if (type == 'x' || type == 'X' || type == 'b' || type == 'o') {
            long n = Ops.toLong(v);
            int radix = type == 'b' ? 2 : type == 'o' ? 8 : 16;
            body = Long.toString(n, radix);
            if (alternate) {
                String mark = type == 'b' ? "0b" : type == 'o' ? "0o" : "0x";
                body = n < 0 ? "-" + mark + body.substring(1) : mark + body;
            }
        } else {
            body = Ops.toStr(v, c.py, c);
            if (precision >= 0 && body.length() > precision) {
                body = body.substring(0, precision);
            }
        }
        if (type == 0 && alternate && numeric && body.indexOf('e') > 0 && body.indexOf('.') < 0) {
            body = body.substring(0, body.indexOf('e')) + "." + body.substring(body.indexOf('e'));
        }
        if (type == 'X' || type == 'E' || type == 'G') {
            body = caseOf(body, true);
        }
        if ((plus || space) && number && !body.startsWith("-")) {
            body = (plus ? "+" : " ") + body;
        }
        if (comma && fill == '0' && align == '=' && !special && number) {
            // the zeros are part of the number, and are grouped with it
            int sign = body.length() > 0 && "-+ ".indexOf(body.charAt(0)) >= 0 ? 1 : 0;
            String percent = body.endsWith("%") ? "%" : "";
            // cn1-rule: UnpaidOverload - the text is a number, of a few hundred digits at most
            String digits = replaceAll(body.substring(sign, body.length() - percent.length()), ",", "");
            Ops.chargeRepeat(c, line, 1, width - body.length());
            StringBuilder zeros = new StringBuilder();
            int point = digits.indexOf('.');
            int exponent = Math.max(digits.indexOf('e'), digits.indexOf('E'));
            int whole = point >= 0 ? point : exponent >= 0 ? exponent : digits.length();
            // the sign's place is counted apart; what is left is the fraction and a percent
            int others = body.length() - sign - whole - (whole - 1) / 3;
            while (sign + others + whole + (whole - 1) / 3 < width) {
                zeros.append('0');
                whole++;
            }
            return body.substring(0, sign) + groups(zeros + digits) + percent;
        }
        if (body.length() >= width) {
            return body;
        }
        if (align == 0) {
            align = number ? '>' : '<';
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
        boolean prefixed = alternate && type != 0 && "bxXo".indexOf(type) >= 0;
        if (align == '=' && body.length() > 0 && "-+ ".indexOf(body.charAt(0)) >= 0) {
            int at = prefixed ? 3 : 1;
            return body.substring(0, at) + p + body.substring(at);
        }
        if (align == '=' && prefixed) {
            return body.substring(0, 2) + p + body.substring(2);
        }
        return p + body;
    }

    /// `%8.3d`: an integer with at least so many digits, padded with spaces to a width.
    private static String wholeDigits(Object v, String sign, boolean mark, String size, char type,
            boolean left, boolean zero, Ctx c, int line) {
        int width = 0;
        int digits = 0;
        int dot = size.indexOf('.');
        // cn1-rule: NotCharged - the digits are part of a format, which was paid for as a whole
        for (int i = 0; i < size.length(); i++) {
            if (i < dot) {
                width = decimal(width, size.charAt(i));
            } else if (i > dot && size.charAt(i) != '.') {
                digits = decimal(digits, size.charAt(i));
            }
        }
        boolean minus = Ops.toLong(v) < 0;
        String plain = formatSpec(v, String.valueOf(type), c, line);
        String body = minus ? plain.substring(1) : plain;
        Ops.chargeRepeat(c, line, 1, Math.max(digits, width));
        StringBuilder sb = new StringBuilder(minus ? "-" : sign);
        if (mark && type != 'd') {
            sb.append('0').append(type);
        }
        if (zero && !left) {
            digits = Math.max(digits, width - sb.length());
        }
        for (int i = body.length(); i < digits; i++) {
            sb.append('0');
        }
        return formatSpec(sb.append(body).toString(), (left ? "<" : ">") + (width == 0 ? "" : String.valueOf(width)),
                c, line);
    }

    private static String groups(String num) {
        int start = num.startsWith("-") ? 1 : 0;
        int dot = num.indexOf('.');
        int e = Math.max(num.indexOf('e'), num.indexOf('E'));
        int end = dot >= 0 ? dot : e >= 0 ? e : num.length();
        StringBuilder sb = new StringBuilder(num.substring(0, start));
        // cn1-rule: NotCharged - the text is a number, and zeros put before it were paid for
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
        // cn1-rule: NotCharged - the name is part of a format, which was paid for as a whole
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
        read(c, line, s);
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
        Map<?, ?> named = args instanceof Map ? (Map<?, ?>) args : null;
        List<Object> a;
        if (args instanceof List) {
            a = Ops.iterate(args, c, line, false);
        } else {
            a = new ArrayList<Object>();
            a.add(args);
        }
        Ops.chargeText(c, line, s.length(), s.length());
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch != '%') {
                sb.append(ch);
                continue;
            }
            int j = i + 1;
            String key = null;
            if (j < s.length() && s.charAt(j) == '(') {
                int close = s.indexOf(')', j);
                if (close < 0) {
                    throw c.error("ValueError", "incomplete format key", line);
                }
                key = s.substring(j + 1, close);
                j = close + 1;
            }
            boolean left = false;
            boolean zero = false;
            boolean mark = false;
            String sign = "";
            for (; j < s.length() && "-+ 0#".indexOf(s.charAt(j)) >= 0; j++) {
                char flag = s.charAt(j);
                left |= flag == '-';
                zero |= flag == '0';
                mark |= flag == '#';
                if (flag == '+' || flag == ' ' && sign.length() == 0) {
                    sign = String.valueOf(flag);
                }
            }
            int start = j;
            while (j < s.length() && "0123456789.".indexOf(s.charAt(j)) >= 0) {
                j++;
            }
            if (j >= s.length()) {
                throw c.error("ValueError", "incomplete format", line);
            }
            char t = s.charAt(j);
            i = j;
            if (t == '%') {
                sb.append('%');
                continue;
            }
            Object v;
            if (key != null) {
                if (named == null) {
                    throw c.error("TypeError", "format requires a mapping", line);
                }
                if (!named.containsKey(key)) {
                    throw c.error("KeyError", Ops.repr(key, c), line);
                }
                v = named.get(key);
            } else {
                if (n >= a.size()) {
                    throw c.error("TypeError", "not enough arguments for format string", line);
                }
                v = a.get(n++);
            }
            String size = s.substring(start, j);
            if (t == 's' || t == 'r' || t == 'c' && v instanceof String) {
                Ops.append(c, line, sb, formatSpec(t == 'r' ? Ops.repr(v, c) : Ops.toStr(v, true, c),
                        (left ? "<" : ">") + size, c, line));
                continue;
            }
            if (!Ops.isNum(v) && !(v instanceof Boolean)) {
                throw c.error("TypeError", "%" + t + " format: a real number is required, not "
                        + Ops.typeName(v, true), line);
            }
            if (t == 'd' || t == 'i' || t == 'u') {
                double d = Ops.toDouble(v, c, line);
                if (!Ops.isPyInt(v) && !fitsLong(d)) {
                    throw notWhole(c, d, line);
                }
                v = Long.valueOf(Ops.toLong(v));
                t = 'd';
            }
            if (Ops.isPyInt(v) && "dxXo".indexOf(t) >= 0 && size.indexOf('.') >= 0) {
                // a precision is how many digits an integer has at least
                Ops.append(c, line, sb, wholeDigits(v, sign, mark, size, t, left, zero, c, line));
                continue;
            }
            Ops.append(c, line, sb, formatSpec(v, (left ? "<" : "") + sign
                    + (mark && t != 'd' ? "#" : "")
                    + (zero && !left ? "0" : "") + size + t, c, line));
        }
        if (n < a.size() && named == null) {
            throw c.error("TypeError", "not all arguments converted during string formatting", line);
        }
        return sb.toString();
    }
}
