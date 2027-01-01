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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Value semantics of both dialects: truth, arithmetic, comparison, conversion to text,
/// indexing and iteration.
final class Ops {
    private Ops() {
    }

    static boolean isNum(Object o) {
        return o instanceof Double || o instanceof Long;
    }

    static boolean truthy(Object v, boolean py) {
        if (v == null) {
            return false;
        }
        if (v instanceof Boolean) {
            return ((Boolean) v).booleanValue();
        }
        if (v instanceof Long) {
            return ((Long) v).longValue() != 0;
        }
        if (v instanceof Double) {
            double d = ((Double) v).doubleValue();
            // NaN is false in JavaScript only
            return d != 0 && (py || !Double.isNaN(d));
        }
        if (v instanceof String) {
            return ((String) v).length() > 0;
        }
        if (py) {
            if (v instanceof List) {
                return !((List<?>) v).isEmpty();
            }
            if (v instanceof Map) {
                return !((Map<?, ?>) v).isEmpty();
            }
            if (v instanceof Range) {
                return ((Range) v).size() > 0;
            }
        }
        return true;
    }

    /// A JavaScript number, or a Python float.
    static double toDouble(Object v, Ctx c, int line) {
        if (v instanceof Double) {
            return ((Double) v).doubleValue();
        }
        if (v instanceof Long) {
            return ((Long) v).longValue();
        }
        if (v instanceof Boolean) {
            return ((Boolean) v).booleanValue() ? 1 : 0;
        }
        if (c.py) {
            throw c.error("TypeError", "expected a number, got " + typeName(v, true), line);
        }
        if (v == null) {
            return 0;
        }
        if (v instanceof String) {
            return parseNumber(((String) v).trim());
        }
        return Double.NaN;
    }

    static double parseNumber(String s) {
        if (s.length() == 0) {
            return 0;
        }
        try {
            if (s.startsWith("0x") || s.startsWith("0X")) {
                return digits(s.substring(2), 16);
            }
            if ("Infinity".equals(s) || "+Infinity".equals(s)) {
                return Double.POSITIVE_INFINITY;
            }
            if ("-Infinity".equals(s)) {
                return Double.NEGATIVE_INFINITY;
            }
            return isDecimal(s) ? Double.parseDouble(s) : Double.NaN;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /// The value of a run of digits, or NaN when a character is not one or there are none.
    static double digits(String s, int radix) {
        double v = 0;
        for (int i = 0; i < s.length(); i++) {
            int d = Character.digit(s.charAt(i), radix);
            if (d < 0) {
                return Double.NaN;
            }
            v = v * radix + d;
        }
        return s.length() == 0 ? Double.NaN : v;
    }

    /// Whether `s` is a decimal number as both languages write one. Java's own parser also
    /// takes `12f`, `12d` and hexadecimal floats.
    static boolean isDecimal(String s) {
        int i = s.length() > 0 && (s.charAt(0) == '-' || s.charAt(0) == '+') ? 1 : 0;
        int seen = 0;
        boolean dot = false;
        for (; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= '0' && ch <= '9') {
                seen++;
            } else if (ch == '.' && !dot) {
                dot = true;
            } else if ((ch == 'e' || ch == 'E') && seen > 0) {
                int e = i + 1;
                if (e < s.length() && (s.charAt(e) == '-' || s.charAt(e) == '+')) {
                    e++;
                }
                int from = e;
                while (e < s.length() && s.charAt(e) >= '0' && s.charAt(e) <= '9') {
                    e++;
                }
                return e > from && e == s.length();
            } else {
                return false;
            }
        }
        return seen > 0;
    }

    /// The 32 bit integer JavaScript's bitwise operators work on: the value modulo 2^32.
    static int toInt32(double d) {
        if (Double.isNaN(d) || Double.isInfinite(d)) {
            return 0;
        }
        return (int) (long) (Math.abs(d) < 9.2e18 ? d : d % 4294967296.0);
    }

    static boolean isPyInt(Object v) {
        return v instanceof Long || v instanceof Boolean;
    }

    static long toLong(Object v) {
        if (v instanceof Long) {
            return ((Long) v).longValue();
        }
        if (v instanceof Boolean) {
            return ((Boolean) v).booleanValue() ? 1 : 0;
        }
        if (v instanceof Double) {
            return (long) ((Double) v).doubleValue();
        }
        return 0;
    }

    static Object num(double d) {
        return Double.valueOf(d);
    }

    static Object add(Object a, Object b, Ctx c, int line) {
        if (c.py) {
            if (isPyInt(a) && isPyInt(b)) {
                return Long.valueOf(toLong(a) + toLong(b));
            }
            if (a instanceof String && b instanceof String) {
                chargeConcat(c, line, ((String) a).length() + (long) ((String) b).length());
                return (String) a + (String) b;
            }
            if (a instanceof List && b instanceof List) {
                chargeList(c, line, ((List<?>) a).size() + (long) ((List<?>) b).size());
                List<Object> r = new ArrayList<Object>((List<?>) a);
                r.addAll((List<?>) b);
                return r;
            }
            if (isNumeric(a) && isNumeric(b)) {
                return num(toDouble(a, c, line) + toDouble(b, c, line));
            }
            throw c.error("TypeError", "unsupported operand types for +: "
                    + typeName(a, true) + " and " + typeName(b, true), line);
        }
        if (a instanceof String || b instanceof String || !isPrimitive(a) || !isPrimitive(b)) {
            String x = toStr(a, false, c);
            String y = toStr(b, false, c);
            chargeConcat(c, line, x.length() + (long) y.length());
            return x + y;
        }
        return num(toDouble(a, c, line) + toDouble(b, c, line));
    }

    private static boolean isNumeric(Object o) {
        return isNum(o) || o instanceof Boolean;
    }

    private static boolean isPrimitive(Object o) {
        return o == null || o instanceof Boolean || isNum(o) || o instanceof String;
    }

    static Object arith(String op, Object a, Object b, Ctx c, int line) {
        if ("+".equals(op)) {
            return add(a, b, c, line);
        }
        if (c.py && "*".equals(op)) {
            if (a instanceof String && isPyInt(b)) {
                return repeat(c, line, (String) a, toLong(b));
            }
            if (b instanceof String && isPyInt(a)) {
                return repeat(c, line, (String) b, toLong(a));
            }
            if (a instanceof List && isPyInt(b)) {
                return repeatList(c, line, (List<?>) a, toLong(b));
            }
            if (b instanceof List && isPyInt(a)) {
                return repeatList(c, line, (List<?>) b, toLong(a));
            }
        }
        if (c.py && "%".equals(op) && a instanceof String) {
            return Builtins.percentFormat((String) a, b, c, line);
        }
        if (c.py && !(isNumeric(a) && isNumeric(b))) {
            throw c.error("TypeError", "unsupported operand types for " + op + ": "
                    + typeName(a, true) + " and " + typeName(b, true), line);
        }
        if (c.py && isPyInt(a) && isPyInt(b)) {
            long x = toLong(a);
            long y = toLong(b);
            if ("-".equals(op)) {
                return Long.valueOf(x - y);
            }
            if ("*".equals(op)) {
                return Long.valueOf(x * y);
            }
            if ("//".equals(op) || "%".equals(op)) {
                if (y == 0) {
                    throw c.error("ZeroDivisionError", "integer division or modulo by zero",
                            line);
                }
                if (y == -1) {
                    // MIN_VALUE / -1 traps on x86 under ParparVM, whose division is raw C
                    return "//".equals(op) ? Long.valueOf(-x) : Long.valueOf(0);
                }
                long q = x / y;
                if ((x % y != 0) && ((x < 0) != (y < 0))) {
                    q--;
                }
                return "//".equals(op) ? Long.valueOf(q) : Long.valueOf(x - q * y);
            }
            if ("**".equals(op) && y >= 0) {
                long r = 1;
                long base = x;
                for (long e = y; e > 0; e >>= 1) {
                    if ((e & 1) != 0) {
                        r *= base;
                    }
                    base *= base;
                }
                return Long.valueOf(r);
            }
            if (a instanceof Boolean && b instanceof Boolean && ("&".equals(op) || "|".equals(op)
                    || "^".equals(op))) {
                return Boolean.valueOf(("&".equals(op) ? x & y : "|".equals(op) ? x | y : x ^ y) != 0);
            }
            if ("&".equals(op)) {
                return Long.valueOf(x & y);
            }
            if ("|".equals(op)) {
                return Long.valueOf(x | y);
            }
            if ("^".equals(op)) {
                return Long.valueOf(x ^ y);
            }
            if ("<<".equals(op) || ">>".equals(op)) {
                if (y < 0) {
                    throw c.error("ValueError", "negative shift count", line);
                }
                // Java shifts by the count modulo 64
                if ("<<".equals(op)) {
                    return Long.valueOf(y > 63 ? 0 : x << y);
                }
                return Long.valueOf(x >> Math.min(y, 63));
            }
        }
        double x = toDouble(a, c, line);
        double y = toDouble(b, c, line);
        if ("-".equals(op)) {
            return num(x - y);
        }
        if ("*".equals(op)) {
            return num(x * y);
        }
        if ("/".equals(op)) {
            if (c.py && y == 0) {
                throw c.error("ZeroDivisionError", "division by zero", line);
            }
            return num(x / y);
        }
        if ("%".equals(op)) {
            if (c.py) {
                if (y == 0) {
                    throw c.error("ZeroDivisionError", "float modulo", line);
                }
                return num(x - Math.floor(x / y) * y);
            }
            return num(x % y);
        }
        if ("//".equals(op)) {
            if (y == 0) {
                throw c.error("ZeroDivisionError", "float floor division by zero", line);
            }
            return num(Math.floor(x / y));
        }
        if ("**".equals(op)) {
            if (c.py && x == 0 && y < 0) {
                throw c.error("ZeroDivisionError", "0.0 cannot be raised to a negative power", line);
            }
            double r = c.py ? pyPow(x, y) : MathUtil.pow(x, y);
            if (c.py && x < 0 && Double.isNaN(r) && !Double.isNaN(y)) {
                throw c.error("ValueError", "a negative number to a fractional power is complex,"
                        + " which is not supported", line);
            }
            return num(r);
        }
        if (c.py) {
            throw c.error("TypeError", "unsupported operand types for " + op + ": "
                    + typeName(a, true) + " and " + typeName(b, true), line);
        }
        int ix = toInt32(x);
        int iy = toInt32(y);
        if ("&".equals(op)) {
            return num(ix & iy);
        }
        if ("|".equals(op)) {
            return num(ix | iy);
        }
        if ("^".equals(op)) {
            return num(ix ^ iy);
        }
        if ("<<".equals(op)) {
            return num(ix << (iy & 31));
        }
        if (">>".equals(op)) {
            return num(ix >> (iy & 31));
        }
        if (">>>".equals(op)) {
            return num((((long) ix) & 0xffffffffL) >>> (iy & 31));
        }
        throw c.error("SyntaxError", "unknown operator " + op, line);
    }

    private static String repeat(Ctx c, int line, String s, long n) {
        if (s.length() == 0) {
            // costs nothing to charge, and would still go round the loop n times
            return "";
        }
        chargeRepeat(c, line, s.length(), n);
        StringBuilder sb = new StringBuilder();
        for (long i = 0; i < n; i++) {
            sb.append(s);
        }
        return sb.toString();
    }

    /// A concatenation copies both sides, so a loop doubling a string pays for what it builds:
    /// one step per thousand characters or elements, and a small result costs nothing extra.
    static void chargeConcat(Ctx c, int line, long size) {
        chargeText(c, line, size, size);
    }

    /// Pays for adding `added` characters to a text that is `total` long with them.
    static void chargeText(Ctx c, int line, long added, long total) {
        c.limitSize(total, line);
        c.made(added, line);
        if (added > 1024) {
            c.charge(added / 1024, line);
        }
    }

    /// Appends `s` to a text a script is building, paid for first.
    static void append(Ctx c, int line, StringBuilder sb, String s) {
        chargeText(c, line, s.length(), sb.length() + (long) s.length());
        sb.append(s);
    }

    /// Puts a value in a map, and pays for the entry when it is a new one.
    static void put(Ctx c, int line, Map<Object, Object> m, Object key, Object value) {
        int before = m.size();
        m.put(key, value);
        if (m.size() > before) {
            c.made(100, line);
        }
    }

    /// Python's power of two floats: 1 to any power is 1, and so is -1 to an infinite one,
    /// where IEEE 754 as JavaScript has it answers NaN.
    static double pyPow(double x, double y) {
        return x == 1 || x == -1 && Double.isInfinite(y) ? 1 : MathUtil.pow(x, y);
    }

    /// Pays for copying `size` list elements, before they are copied: one step for sixteen,
    /// as an element is a reference and not a character.
    static void chargeList(Ctx c, int line, long size) {
        c.limitSize(size, line);
        c.made(size * 8, line);
        c.charge(size / 16, line);
    }

    /// What a repeat builds is charged before it is built: the count is the script's.
    static void chargeRepeat(Ctx c, int line, int size, long n) {
        // cn1-rule: ChargesNothing - no copies or an empty text make nothing, and there is nothing to pay for
        if (n > 0 && size > 0) {
            c.charge(n > Long.MAX_VALUE / size ? Long.MAX_VALUE : n * size, line);
        }
    }

    /// Python's `l *= n`, which changes the list itself, as `+=` does.
    static void repeatInPlace(Ctx c, int line, List<Object> l, long n) {
        chargeRepeat(c, line, l.size(), n);
        if (n <= 0) {
            l.clear();
            return;
        }
        List<Object> once = new ArrayList<Object>(l);
        for (long i = 1; i < n && !once.isEmpty(); i++) {
            l.addAll(once);
        }
    }

    private static List<Object> repeatList(Ctx c, int line, List<?> l, long n) {
        chargeRepeat(c, line, l.size(), n);
        List<Object> r = new ArrayList<Object>();
        for (long i = 0; i < n && !l.isEmpty(); i++) {
            r.addAll(l);
        }
        return r;
    }

    /// Pays for the string objects of `count` pieces a text was cut into.
    static void chargePieces(Ctx c, int line, long count) {
        chargeList(c, line, count);
        c.made(count * 40, line);
    }

    static boolean equal(Object a, Object b, boolean strict, Ctx c, int line) {
        return equal(a, b, strict, c, line, 0);
    }

    /// Lists and dictionaries compare by content in Python, a step for each element: two
    /// small graphs that share their parts can have more paths to compare than time allows.
    private static boolean equal(Object a, Object b, boolean strict, Ctx c, int line, int nest) {
        boolean py = c.py;
        if (a == null || b == null) {
            return a == null && b == null;
        }
        if (isNumeric(a) && isNumeric(b) && (py || !strict
                || isNum(a) == isNum(b))) {
            if (!py && (a instanceof Boolean) != (b instanceof Boolean) && strict) {
                return false;
            }
            if (a instanceof Long && b instanceof Long) {
                return ((Long) a).longValue() == ((Long) b).longValue();
            }
            return dbl(a) == dbl(b);
        }
        if (!py && !strict) {
            if (a instanceof Boolean || b instanceof Boolean) {
                // `==` takes a boolean as the number 0 or 1 and compares again
                return equal(a instanceof Boolean ? num(dbl(a)) : a,
                        b instanceof Boolean ? num(dbl(b)) : b, false, c, line, nest);
            }
            if (isPrimitive(a) != isPrimitive(b)) {
                return equal(isPrimitive(a) ? a : toStr(a, false, c),
                        isPrimitive(b) ? b : toStr(b, false, c), false, c, line, nest);
            }
            if (isNum(a) && b instanceof String) {
                return dbl(a) == parseNumber(((String) b).trim());
            }
            if (isNum(b) && a instanceof String) {
                return dbl(b) == parseNumber(((String) a).trim());
            }
        }
        if (py && a instanceof List && b instanceof List) {
            List<?> x = (List<?>) a;
            List<?> y = (List<?>) b;
            if (x.size() != y.size()) {
                return false;
            }
            checkNest(nest, line);
            for (int i = 0; i < x.size(); i++) {
                if (!equalElement(x.get(i), y.get(i), c, line, nest + 1)) {
                    return false;
                }
            }
            return true;
        }
        if (py && a instanceof Map && b instanceof Map) {
            Map<?, ?> x = (Map<?, ?>) a;
            Map<?, ?> y = (Map<?, ?>) b;
            if (x.size() != y.size()) {
                return false;
            }
            checkNest(nest, line);
            for (Map.Entry<?, ?> e : x.entrySet()) {
                if (!y.containsKey(e.getKey())
                        || !equalElement(e.getValue(), y.get(e.getKey()), c, line, nest + 1)) {
                    return false;
                }
            }
            return true;
        }
        if (py && a instanceof Range && b instanceof Range) {
            Range x = (Range) a;
            Range y = (Range) b;
            return x.size() == y.size() && (x.size() == 0 || x.start == y.start
                    && (x.size() == 1 || x.step == y.step));
        }
        if (a instanceof String) {
            c.scan(((String) a).length(), line);
            return a.equals(b);
        }
        if (a instanceof Boolean || Builtins.isType(a)) {
            return a.equals(b);
        }
        return a == b; //NOPMD CompareObjectsWithEquals - objects compare by identity
    }

    /// Whether two elements are equal, as Python compares them inside a container: the same
    /// object is equal to itself without looking into it, a NaN included.
    private static boolean equalElement(Object a, Object b, Ctx c, int line, int nest) {
        c.charge(1, line);
        return a == b || equal(a, b, true, c, line, nest); //NOPMD CompareObjectsWithEquals - identity first, as Python
    }

    private static void checkNest(int nest, int line) {
        if (nest >= MAX_NEST) {
            throw new ScriptException("RecursionError: maximum recursion depth exceeded", line,
                    new ScriptError("RecursionError", "maximum recursion depth exceeded"));
        }
    }

    private static double dbl(Object o) {
        if (o instanceof Long) {
            return ((Long) o).longValue();
        }
        if (o instanceof Boolean) {
            return ((Boolean) o).booleanValue() ? 1 : 0;
        }
        return ((Double) o).doubleValue();
    }

    /// Negative, zero or positive; NaN comparisons answer `Integer.MIN_VALUE`.
    static int compare(Object a, Object b, Ctx c, int line) {
        return compare(a, b, c, line, 0);
    }

    private static int compare(Object a, Object b, Ctx c, int line, int nest) {
        if (a instanceof String && b instanceof String) {
            c.scan(Math.min(((String) a).length(), ((String) b).length()), line);
            return ((String) a).compareTo((String) b);
        }
        if (c.py && a instanceof List && b instanceof List) {
            List<?> x = (List<?>) a;
            List<?> y = (List<?>) b;
            checkNest(nest, line);
            for (int i = 0; i < x.size() && i < y.size(); i++) {
                // the first pair that is not equal decides, so equal pairs that have no
                // order, such as two Nones, are passed over
                if (!equalElement(x.get(i), y.get(i), c, line, nest + 1)) {
                    return compare(x.get(i), y.get(i), c, line, nest + 1);
                }
            }
            return x.size() - y.size();
        }
        if (c.py && !(isNumeric(a) && isNumeric(b))) {
            throw c.error("TypeError", "cannot compare " + typeName(a, true) + " and "
                    + typeName(b, true), line);
        }
        if (a instanceof Long && b instanceof Long) {
            long x = ((Long) a).longValue();
            long y = ((Long) b).longValue();
            return x < y ? -1 : x > y ? 1 : 0;
        }
        double x = toDouble(a, c, line);
        double y = toDouble(b, c, line);
        if (Double.isNaN(x) || Double.isNaN(y)) {
            return Integer.MIN_VALUE;
        }
        return x < y ? -1 : x > y ? 1 : 0;
    }

    static String typeName(Object v, boolean py) {
        if (v == null) {
            return py ? "NoneType" : "undefined";
        }
        if (v instanceof Boolean) {
            return py ? "bool" : "boolean";
        }
        if (v instanceof Long) {
            return py ? "int" : "number";
        }
        if (v instanceof Double) {
            return py ? "float" : "number";
        }
        if (v instanceof String) {
            return py ? "str" : "string";
        }
        if (v instanceof List) {
            return py ? "list" : "object";
        }
        if (v instanceof Map) {
            return py ? "dict" : "object";
        }
        if (v instanceof Range) {
            return "range";
        }
        if (v instanceof ScriptFunction) {
            return "function";
        }
        return "object";
    }

    static String numStr(double d, boolean py) {
        if (Double.isNaN(d)) {
            return py ? "nan" : "NaN";
        }
        if (Double.isInfinite(d)) {
            return d > 0 ? (py ? "inf" : "Infinity") : (py ? "-inf" : "-Infinity");
        }
        if (d == Math.floor(d) && Math.abs(d) < 1e15) {
            String s = Long.toString((long) d);
            if (py) {
                return (d == 0 && 1 / d < 0 ? "-" : "") + s + ".0";
            }
            return s;
        }
        int[] point = new int[1];
        String digits = digits(Math.abs(d), point);
        int n = digits.length();
        int p = point[0];
        StringBuilder sb = new StringBuilder(d < 0 ? "-" : "");
        if (p > (py ? 16 : 21) || p < (py ? -3 : -5)) {
            sb.append(digits.charAt(0));
            if (n > 1) {
                sb.append('.').append(digits.substring(1));
            }
            return sb.append(exponent(p - 1, py)).toString();
        }
        if (p <= 0) {
            sb.append("0.");
            zeros(sb, -p);
            return sb.append(digits).toString();
        }
        if (p < n) {
            return sb.append(digits.substring(0, p)).append('.').append(digits.substring(p)).toString();
        }
        sb.append(digits);
        zeros(sb, p - n);
        return py ? sb.append(".0").toString() : sb.toString();
    }

    private static void zeros(StringBuilder sb, int n) {
        for (int i = 0; i < n; i++) {
            sb.append('0');
        }
    }

    /// An exponent as the language writes it: `e+21`, and in Python at least two digits.
    static String exponent(int e, boolean py) {
        String s = Integer.toString(Math.abs(e));
        return (e < 0 ? "e-" : "e+") + (py && s.length() < 2 ? "0" : "") + s;
    }

    /// The significant digits Java prints `d` with, and in `point[0]` where the decimal point
    /// is: the value is `0.DIGITS * 10^point`. Java's own notation switches to an exponent
    /// at ten million, where neither language does.
    static String digits(double d, int[] point) {
        String s = Double.toString(d);
        int e = s.indexOf('E');
        int exp = 0;
        if (e >= 0) {
            exp = Integer.parseInt(s.charAt(e + 1) == '+' ? s.substring(e + 2) : s.substring(e + 1));
            s = s.substring(0, e);
        }
        int dot = s.indexOf('.');
        int whole = dot < 0 ? s.length() : dot;
        String all = dot < 0 ? s : s.substring(0, dot) + s.substring(dot + 1);
        int from = 0;
        while (from < all.length() - 1 && all.charAt(from) == '0') {
            from++;
        }
        int to = all.length();
        while (to > from + 1 && all.charAt(to - 1) == '0') {
            to--;
        }
        point[0] = whole - from + exp;
        return all.substring(from, to);
    }

    /// The string of a value for the host (a debugger view, an error message): nothing is
    /// charged to a running script.
    static String toStr(Object v, boolean py) {
        return toStr(v, py, null, null);
    }

    /// The string of a value as a running script asks for it. Writing a list or map is charged
    /// to `c` element by element: a list holding the same list twice at every level is tiny
    /// in memory and exponential to write.
    static String toStr(Object v, boolean py, Ctx c) {
        return toStr(v, py, c, null);
    }

    /// Charges one element written into a list's or map's string, and what it added.
    private static void chargeElement(Ctx c, StringBuilder sb, String written) {
        if (c != null) {
            c.charge(1, 0); // 0: the line of the last step
            chargeText(c, 0, written.length(), sb.length() + (long) written.length());
        }
    }

    /// How deep `toStr`, `repr` and the JSON writer go into nested lists and maps before the
    /// script gets a RecursionError, rather than the host's stack running out.
    static final int MAX_NEST = 1000;

    /// Whether `v` is being written further up: a list that holds itself is written once.
    /// `open` holds the containers being written, outermost first; a deeper one than
    /// [#MAX_NEST] ends the script.
    static boolean enter(List<Object> open, Object v) {
        for (Object o : open) {
            if (o == v) { //NOPMD CompareObjectsWithEquals - a cycle is the same object
                return false;
            }
        }
        if (open.size() >= MAX_NEST) {
            throw new ScriptException("RecursionError: maximum recursion depth exceeded", 0,
                    new ScriptError("RecursionError", "maximum recursion depth exceeded"));
        }
        open.add(v);
        return true;
    }

    private static String toStr(Object v, boolean py, Ctx c, List<Object> open) {
        if (v == null) {
            return py ? "None" : "null";
        }
        if (v instanceof String) {
            return (String) v;
        }
        if (v instanceof Boolean) {
            boolean b = ((Boolean) v).booleanValue();
            return py ? (b ? "True" : "False") : (b ? "true" : "false");
        }
        if (v instanceof Long) {
            return Long.toString(((Long) v).longValue());
        }
        if (v instanceof Double) {
            return numStr(((Double) v).doubleValue(), py);
        }
        if (v instanceof ScriptError) {
            ScriptError e = (ScriptError) v;
            return py ? e.message : e.toString();
        }
        if (py) {
            return repr(v, c, open);
        }
        if (v instanceof List) {
            if (open == null) {
                open = new ArrayList<Object>();
            }
            // as Array.prototype.join: an array met again inside itself joins as empty
            if (!enter(open, v)) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            List<?> l = (List<?>) v;
            for (int i = 0; i < l.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                Object o = l.get(i);
                if (o != null) {
                    String w = toStr(o, false, c, open);
                    chargeElement(c, sb, w);
                    sb.append(w);
                }
            }
            open.remove(open.size() - 1);
            return sb.toString();
        }
        if (v instanceof Map) {
            return "[object Object]";
        }
        return String.valueOf(v);
    }

    /// Python's repr.
    static String repr(Object v) {
        return repr(v, null, null);
    }

    /// Python's repr as a running script asks for it, charged as [#toStr(Object, boolean, Ctx)].
    static String repr(Object v, Ctx c) {
        return repr(v, c, null);
    }

    private static String repr(Object v, Ctx c, List<Object> open) {
        if (v instanceof String) {
            if (c != null) {
                chargeText(c, 0, ((String) v).length(), ((String) v).length());
            }
            String text = (String) v;
            return quote(text, text.indexOf('\'') >= 0 && text.indexOf('"') < 0 ? '"' : '\'');
        }
        if ((v instanceof List || v instanceof Map) && open == null) {
            open = new ArrayList<Object>();
        }
        if (v instanceof List) {
            // as Python: a list met again inside itself is written [...]
            if (!enter(open, v)) {
                return "[...]";
            }
            StringBuilder sb = new StringBuilder("[");
            List<?> l = (List<?>) v;
            for (int i = 0; i < l.size(); i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                String w = repr(l.get(i), c, open);
                chargeElement(c, sb, w);
                sb.append(w);
            }
            open.remove(open.size() - 1);
            return sb.append(']').toString();
        }
        if (v instanceof Map) {
            if (!enter(open, v)) {
                return "{...}";
            }
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                if (!first) {
                    sb.append(", ");
                }
                first = false;
                String w = repr(e.getKey(), c, open) + ": " + repr(e.getValue(), c, open);
                chargeElement(c, sb, w);
                sb.append(w);
            }
            open.remove(open.size() - 1);
            return sb.append('}').toString();
        }
        if (v instanceof Range) {
            Range r = (Range) v;
            return "range(" + r.start + ", " + r.stop + (r.step == 1 ? "" : ", " + r.step)
                    + ")";
        }
        if (v instanceof ScriptError) {
            ScriptError e = (ScriptError) v;
            return e.type + "(" + quote(e.message, '\'') + ")";
        }
        if (v instanceof Closure) {
            String n = ((Closure) v).name;
            return "<function " + (n == null ? "<lambda>" : n) + ">";
        }
        if (v == null || v instanceof Boolean || v instanceof Long || v instanceof Double) {
            return toStr(v, true, c, open);
        }
        // anything else ends here: toStr writes a Python value through repr, so handing it
        // back to toStr would recurse until the stack runs out
        return String.valueOf(v);
    }

    static String quote(String s, char q) {
        StringBuilder sb = new StringBuilder(s.length() + 2);
        sb.append(q);
        // cn1-rule: NotCharged - repr pays before it comes here, and without a Ctx no script is running
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == q || ch == '\\') {
                sb.append('\\').append(ch);
            } else if (ch == '\n') {
                sb.append("\\n");
            } else if (ch == '\t') {
                sb.append("\\t");
            } else if (ch == '\r') {
                sb.append("\\r");
            } else {
                sb.append(ch);
            }
        }
        return sb.append(q).toString();
    }

    /// A map key: JavaScript keys are strings; Python numbers that are equal are one key.
    static Object key(Object k, boolean py, Ctx c) {
        if (!py) {
            return toStr(k, false, c);
        }
        if (k instanceof Double) {
            double d = ((Double) k).doubleValue();
            // only a value a long holds exactly: a larger one saturates, and 1e20 and 2e20
            // would become one key
            if (d == Math.floor(d) && d >= -9.223372036854775808E18
                    && d < 9.223372036854775808E18) {
                return Long.valueOf((long) d);
            }
        }
        if (k instanceof Boolean) {
            return Long.valueOf(((Boolean) k).booleanValue() ? 1 : 0);
        }
        if (k instanceof List) {
            return listKey((List<?>) k, c, 0);
        }
        if (k instanceof Map) {
            throw c.error("TypeError", "unhashable type: 'dict'", c.lastLine);
        }
        return k;
    }

    /// A list as a dictionary key. A tuple is a list in this interpreter, so a list cannot be
    /// refused as CPython refuses it without refusing `d[(1, 2)]` too. The key is a copy
    /// instead: changing the list later cannot lose the entry, and making the copy is charged,
    /// which bounds the hashing Java then does on it.
    private static Object listKey(List<?> l, Ctx c, int nest) {
        checkNest(nest, c.lastLine);
        List<Object> copy = new ArrayList<Object>();
        for (Object o : l) {
            c.charge(1, 0);
            copy.add(o instanceof List ? listKey((List<?>) o, c, nest + 1) : key(o, true, c));
        }
        return copy;
    }

    static int index(Object idx, int size, Ctx c, int line, boolean wrap) {
        if (!isNumeric(idx)) {
            if (!c.py && idx instanceof String) {
                double d = parseNumber((String) idx);
                if (d == Math.floor(d)) {
                    return (int) d;
                }
                return -1;
            }
            throw c.error("TypeError", "indices must be integers, not " + typeName(idx, c.py),
                    line);
        }
        if (c.py && !isPyInt(idx)) {
            throw c.error("TypeError", "indices must be integers, not float", line);
        }
        double d = dbl(idx);
        if (d != Math.floor(d)) {
            // in JavaScript a[0.5] names a property, which no array has
            return -1;
        }
        long i = idx instanceof Long ? ((Long) idx).longValue() : (long) d;
        if (wrap && i < 0) {
            i += size;
        }
        return i < Integer.MIN_VALUE || i > Integer.MAX_VALUE ? -1 : (int) i;
    }

    static Object getIndex(Object o, Object idx, Ctx c, int line) {
        if (o instanceof List) {
            List<?> l = (List<?>) o;
            if (!c.py && !isNum(idx) && !(idx instanceof String && isIndexString((String) idx))) {
                return Builtins.member(o, toStr(idx, false, c), c, line);
            }
            int i = index(idx, l.size(), c, line, c.py);
            if (i < 0 || i >= l.size()) {
                if (c.py) {
                    throw c.error("IndexError", "list index out of range", line);
                }
                return null;
            }
            return l.get(i);
        }
        if (o instanceof String) {
            String s = (String) o;
            if (!c.py && !isNum(idx) && !(idx instanceof String && isIndexString((String) idx))) {
                return Builtins.member(o, toStr(idx, false, c), c, line);
            }
            int i = index(idx, s.length(), c, line, c.py);
            if (i < 0 || i >= s.length()) {
                if (c.py) {
                    throw c.error("IndexError", "string index out of range", line);
                }
                return null;
            }
            return String.valueOf(s.charAt(i));
        }
        if (o instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) o;
            Object k = key(idx, c.py, c);
            if (!m.containsKey(k)) {
                if (c.py) {
                    throw c.error("KeyError", repr(idx, c), line);
                }
                return null;
            }
            return m.get(k);
        }
        if (o instanceof Range) {
            Range r = (Range) o;
            long n = r.size();
            if (!isPyInt(idx)) {
                throw c.error("TypeError", "range indices must be integers, not "
                        + typeName(idx, true), line);
            }
            long i = toLong(idx);
            if (i < 0) {
                i += n;
            }
            if (i < 0 || i >= n) {
                throw c.error("IndexError", "range object index out of range", line);
            }
            return Long.valueOf(r.get(i));
        }
        if (o instanceof ScriptObject) {
            return c.engine.fromHost(((ScriptObject) o).getMember(toStr(idx, c.py, c)));
        }
        if (o == null) {
            throw c.error("TypeError", "cannot index " + typeName(null, c.py), line);
        }
        if (c.py) {
            throw c.error("TypeError", "'" + typeName(o, true) + "' object is not subscriptable",
                    line);
        }
        return null;
    }

    /// Whether a property name is an index written as JavaScript writes it: `"01"` is not.
    private static boolean isIndexString(String s) {
        if (s.length() == 0 || s.length() > 1 && s.charAt(0) == '0') {
            return false;
        }
        // cn1-rule: NotCharged - one look over the text, as hashing it for a map takes, and nobody is charged for
        // that
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    static void setIndex(Object o, Object idx, Object v, Ctx c, int line) {
        if (o instanceof List) {
            List<Object> l = (List<Object>) o;
            int i = index(idx, l.size(), c, line, c.py);
            if (c.py && (i < 0 || i >= l.size())) {
                throw c.error("IndexError", "list assignment index out of range", line);
            }
            if (i < 0) {
                return;
            }
            if (i >= l.size()) {
                // the gap is paid for before it is filled, as growing `length` is
                c.charge(i + 1L - l.size(), line);
            }
            while (l.size() <= i) {
                l.add(null);
            }
            l.set(i, v);
            return;
        }
        if (o instanceof Map) {
            put(c, line, (Map<Object, Object>) o, key(idx, c.py, c), v);
            return;
        }
        if (o instanceof ScriptObject) {
            if (!((ScriptObject) o).setMember(toStr(idx, c.py, c), c.engine.toHost(v))) {
                throw c.error("TypeError", "cannot assign " + toStr(idx, c.py, c), line);
            }
            return;
        }
        throw c.error("TypeError", "cannot assign into " + typeName(o, c.py), line);
    }

    /// The values a `for` loop visits.
    static List<Object> iterate(Object v, Ctx c, int line, boolean keys) {
        List<Object> out = new ArrayList<Object>();
        if (v instanceof List) {
            List<?> l = (List<?>) v;
            chargeList(c, line, l.size());
            if (keys) {
                for (int i = 0; i < l.size(); i++) {
                    out.add(String.valueOf(i));
                }
            } else {
                out.addAll(l);
            }
        } else if (v instanceof Map) {
            chargeList(c, line, ((Map<?, ?>) v).size());
            out.addAll(((Map<?, ?>) v).keySet());
        } else if (v instanceof String) {
            String s = (String) v;
            chargePieces(c, line, s.length());
            for (int i = 0; i < s.length(); i++) {
                out.add(keys ? (Object) String.valueOf(i) : String.valueOf(s.charAt(i)));
            }
        } else if (v instanceof Range) {
            Range r = (Range) v;
            long n = r.size();
            // made whole only here, so the steps are taken before the list is built
            c.charge(n, line);
            for (long i = 0; i < n; i++) {
                out.add(Long.valueOf(r.get(i)));
            }
        } else if (v != null || c.py) {
            throw c.error("TypeError", "'" + typeName(v, c.py) + "' object is not iterable",
                    line);
        }
        return out;
    }

    static boolean contains(Object container, Object item, Ctx c, int line) {
        if (container instanceof String) {
            if (!(item instanceof String)) {
                throw c.error("TypeError", "'in <string>' requires string as left operand",
                        line);
            }
            c.scan(((String) container).length(), line);
            return ((String) container).indexOf((String) item) >= 0;
        }
        if (container instanceof Map) {
            return ((Map<?, ?>) container).containsKey(key(item, c.py, c));
        }
        if (container instanceof List && !c.py) {
            // JavaScript's `in` asks for a property: an index or `length`, never a value
            if (isNum(item)) {
                double d = toDouble(item, c, line);
                return d >= 0 && d == Math.floor(d) && d < ((List<?>) container).size();
            }
            String k = toStr(item, false, c);
            if ("length".equals(k)) {
                return true;
            }
            double d = parseNumber(k);
            return d >= 0 && d == Math.floor(d) && d < ((List<?>) container).size()
                    && k.equals(numStr(d, false));
        }
        if (container instanceof List) {
            chargeList(c, line, ((List<?>) container).size());
            for (Object o : (List<?>) container) {
                if (o == item || equal(o, item, true, c, line)) { //NOPMD CompareObjectsWithEquals - identity first, as Python
                    return true;
                }
            }
            return false;
        }
        if (container instanceof Range) {
            Range r = (Range) container;
            if (!isNumeric(item)) {
                return false;
            }
            // arithmetic rather than a scan: `-1 in range(10**12)` must not walk the range
            long v;
            if (item instanceof Long) {
                v = ((Long) item).longValue();
            } else {
                double d = toDouble(item, c, line);
                if (d != Math.floor(d) || d < -9.223372036854775808E18
                        || d >= 9.223372036854775808E18) {
                    return false;
                }
                v = (long) d;
            }
            if (r.step > 0 ? v < r.start || v >= r.stop : v > r.start || v <= r.stop) {
                return false;
            }
            return r.steps(v);
        }
        if (container instanceof ScriptObject) {
            return ((ScriptObject) container).getMember(toStr(item, c.py, c)) != null;
        }
        throw c.error("TypeError", "argument of type '" + typeName(container, c.py)
                + "' is not iterable", line);
    }

    static Map<Object, Object> newMap() {
        return new LinkedHashMap<Object, Object>();
    }
}
