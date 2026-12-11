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

/// The format-spec mini-language (`format()`, f-strings, `str.format`) and
/// printf-style `%` formatting.
///
/// Float conversions are computed from the exact binary value of the double,
/// so `f"{2.675:.2f}"` gives `2.67` exactly as CPython does; nothing here
/// depends on `String.format`, which the device class library lacks.
final class Formatting {

    private Formatting() {
    }

    /// A parsed `[[fill]align][sign][z][#][0][width][grouping][.precision][type]`.
    static final class Spec {
        char fill = ' ';
        char align;
        char sign = '-';
        boolean alt;
        boolean zero;
        int width = -1;
        char grouping;
        int precision = -1;
        char type;

        static Spec parse(String s) {
            Spec p = new Spec();
            int i = 0;
            int n = s.length();
            if (n >= 2 && "<>=^".indexOf(s.charAt(1)) >= 0) {
                p.fill = s.charAt(0);
                p.align = s.charAt(1);
                i = 2;
            } else if (n >= 1 && "<>=^".indexOf(s.charAt(0)) >= 0) {
                p.align = s.charAt(0);
                i = 1;
            }
            if (i < n && "+- ".indexOf(s.charAt(i)) >= 0) {
                p.sign = s.charAt(i++);
            }
            if (i < n && s.charAt(i) == 'z') {
                i++;
            }
            if (i < n && s.charAt(i) == '#') {
                p.alt = true;
                i++;
            }
            if (i < n && s.charAt(i) == '0') {
                p.zero = true;
                i++;
            }
            int w = 0;
            boolean hasW = false;
            while (i < n && Character.isDigit(s.charAt(i))) {
                w = w * 10 + (s.charAt(i++) - '0');
                hasW = true;
            }
            if (hasW) {
                p.width = w;
            }
            if (i < n && (s.charAt(i) == ',' || s.charAt(i) == '_')) {
                p.grouping = s.charAt(i++);
            }
            if (i < n && s.charAt(i) == '.') {
                i++;
                int pr = 0;
                boolean hasP = false;
                while (i < n && Character.isDigit(s.charAt(i))) {
                    pr = pr * 10 + (s.charAt(i++) - '0');
                    hasP = true;
                }
                if (!hasP) {
                    throw Py.valueError("Format specifier missing precision");
                }
                p.precision = pr;
            }
            if (i < n) {
                p.type = s.charAt(i++);
            }
            if (i != n) {
                throw Py.valueError("Invalid format specifier '" + s + "'");
            }
            if (p.zero && p.align == 0) {
                p.fill = '0';
                p.align = '=';
            }
            return p;
        }
    }

    private static PyException unknownCode(Spec p, Object v) {
        return Py.valueError("Unknown format code '" + p.type + "' for object of type '" + Py.typeOf(v).name + "'");
    }

    static String format(Object v, String spec) {
        if (v instanceof PyInstance) {
            Object m = Py.typeOf(v).lookup("__format__");
            if (m != null) {
                return Py.strValue(Py.obj(m).call2(v, Py.str(spec)), "__format__");
            }
            if (spec.length() == 0) {
                return Py.toStr(v);
            }
            if (((PyInstance) v).baseValue() != null) {
                // A subclass of a builtin formats as its value.
                v = ((PyInstance) v).baseValue();
            }
        }
        if (spec.length() == 0) {
            return Py.toStr(v);
        }
        Spec p = Spec.parse(spec);
        if (Py.isInt(v) && !(v instanceof PyBool && p.type == 0)) {
            if ((p.type == 0 || p.type == 'd' || p.type == 'x') && v instanceof Long
                    && ((Long) v).longValue() != Long.MIN_VALUE) {
                // A machine int: its digits straight from the long, where
                // formatInt would build a BigInteger for each one.
                long l = ((Long) v).longValue();
                boolean neg = l < 0;
                long a = neg ? -l : l;
                String digits = p.type == 'x' ? Long.toHexString(a) : Long.toString(a);
                if (p.grouping != 0) {
                    digits = group(digits, p.grouping, p.type == 'x' ? 4 : 3);
                }
                return pad(signOf(neg, p) + (p.type == 'x' && p.alt ? "0x" : ""), digits, p, '>');
            }
            if (p.type == 0 || "dboxXcn".indexOf(p.type) >= 0) {
                return formatInt(Py.intView(v), p);
            }
            if ("eEfFgG%".indexOf(p.type) < 0) {
                throw unknownCode(p, v);
            }
            return formatFloat(Py.asDouble(v), p);
        }
        if (Py.isFloat(v)) {
            if (p.type != 0 && "eEfFgGn%".indexOf(p.type) < 0) {
                throw unknownCode(p, v);
            }
            return formatFloat(Py.asDouble(v), p);
        }
        String s = Py.toStr(v);
        if (p.type != 0 && p.type != 's') {
            throw unknownCode(p, v);
        }
        if (p.precision >= 0 && s.length() > p.precision) {
            s = s.substring(0, p.precision);
        }
        return pad("", s, p, '<');
    }

    private static String formatInt(PyInt v, Spec p) {
        BigInteger b = v.toBig();
        boolean neg = b.signum() < 0;
        BigInteger a = neg ? b.negate() : b;
        String digits;
        String prefix = "";
        switch (p.type) {
            case 'b':
                digits = a.toString(2);
                prefix = p.alt ? "0b" : "";
                break;
            case 'o':
                digits = a.toString(8);
                prefix = p.alt ? "0o" : "";
                break;
            case 'x':
                digits = a.toString(16);
                prefix = p.alt ? "0x" : "";
                break;
            case 'X':
                digits = upper(a.toString(16));
                prefix = p.alt ? "0X" : "";
                break;
            case 'c':
                return pad("", new String(Character.toChars((int) v.asLong())), p, '<');
            default:
                digits = a.toString();
                break;
        }
        if (p.grouping != 0) {
            digits = group(digits, p.grouping, p.type == 'b' || p.type == 'o' || p.type == 'x' || p.type == 'X' ? 4 : 3);
        }
        return pad(signOf(neg, p) + prefix, digits, p, '>');
    }

    static String upper(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            sb.append(c >= 'a' && c <= 'z' ? (char) (c - 32) : c);
        }
        return sb.toString();
    }

    private static String signOf(boolean neg, Spec p) {
        if (neg) {
            return "-";
        }
        return p.sign == '+' ? "+" : (p.sign == ' ' ? " " : "");
    }

    private static String group(String digits, char sep, int every) {
        int dot = digits.indexOf('.');
        String intPart = dot >= 0 ? digits.substring(0, dot) : digits;
        String rest = dot >= 0 ? digits.substring(dot) : "";
        StringBuilder sb = new StringBuilder();
        int n = intPart.length();
        for (int i = 0; i < n; i++) {
            if (i > 0 && (n - i) % every == 0) {
                sb.append(sep);
            }
            sb.append(intPart.charAt(i));
        }
        return sb.append(rest).toString();
    }

    private static String pad(String sign, String body, Spec p, char defaultAlign) {
        int len = sign.length() + body.length();
        if (p.width <= len) {
            return sign + body;
        }
        int fillN = p.width - len;
        StringBuilder sb = new StringBuilder(p.width);
        char align = p.align == 0 ? defaultAlign : p.align;
        switch (align) {
            case '<':
                sb.append(sign).append(body);
                repeat(sb, p.fill, fillN);
                break;
            case '^':
                repeat(sb, p.fill, fillN / 2);
                sb.append(sign).append(body);
                repeat(sb, p.fill, fillN - fillN / 2);
                break;
            case '=':
                sb.append(sign);
                repeat(sb, p.fill, fillN);
                sb.append(body);
                break;
            default:
                repeat(sb, p.fill, fillN);
                sb.append(sign).append(body);
                break;
        }
        return sb.toString();
    }

    private static void repeat(StringBuilder sb, char c, int n) {
        for (int i = 0; i < n; i++) {
            sb.append(c);
        }
    }

    // ---- floats ----------------------------------------------------------

    private static String formatFloat(double d, Spec p) {
        boolean neg = d < 0 || d == 0 && 1 / d < 0;
        double a = Math.abs(d);
        String body;
        char type = p.type;
        if (Double.isNaN(d) || Double.isInfinite(d)) {
            body = Double.isNaN(d) ? "nan" : "inf";
            if (type == 'F' || type == 'E' || type == 'G') {
                body = upper(body);
            }
            return pad(signOf(neg && !Double.isNaN(d), p), body, p, '>');
        }
        switch (type) {
            case 'f':
            case 'F':
                body = fixed(a, p.precision < 0 ? 6 : p.precision);
                if (p.alt && body.indexOf('.') < 0) {
                    body += ".";
                }
                break;
            case 'e':
            case 'E':
                body = exponent(a, p.precision < 0 ? 6 : p.precision, p.alt);
                if (type == 'E') {
                    body = upper(body);
                }
                break;
            case '%':
                body = fixed(a * 100, p.precision < 0 ? 6 : p.precision) + "%";
                break;
            case 'g':
            case 'G':
            case 'n':
                body = general(a, p.precision < 0 ? 6 : Math.max(1, p.precision), p.alt);
                if (type == 'G') {
                    body = upper(body);
                }
                break;
            default:
                if (p.precision >= 0) {
                    body = general(a, Math.max(1, p.precision), true);
                    body = trimGeneral(body, true);
                } else {
                    body = PyFloat.repr(a);
                }
                break;
        }
        if (p.grouping != 0) {
            int e = body.indexOf('e');
            body = e >= 0 ? group(body.substring(0, e), p.grouping, 3) + body.substring(e)
                    : group(body, p.grouping, 3);
        }
        return pad(signOf(neg, p), body, p, '>');
    }

    /// The exact decimal value of a non-negative finite double, as digits and
    /// the power of ten of the LAST digit.
    private static Object[] exact(double a) {
        if (a == 0) {
            return new Object[] {"0", Integer.valueOf(0)};
        }
        long bits = Double.doubleToLongBits(a);
        int exp = (int) ((bits >> 52) & 0x7ff);
        long mant = bits & 0xfffffffffffffL;
        if (exp == 0) {
            exp = 1;
        } else {
            mant |= 1L << 52;
        }
        exp -= 1075;
        BigInteger m = BigInteger.valueOf(mant);
        if (exp >= 0) {
            return new Object[] {m.shiftLeft(exp).toString(), Integer.valueOf(0)};
        }
        // m * 2^exp = m * 5^-exp / 10^-exp
        BigInteger scaled = m.multiply(BigInteger.valueOf(5).pow(-exp));
        return new Object[] {scaled.toString(), Integer.valueOf(exp)};
    }

    /// Rounds the digit string so its last digit has power `targetExp`
    /// (half to even on the exact value). Returns `{digits, lastExp}`.
    private static Object[] roundTo(String digits, int lastExp, int targetExp) {
        if (targetExp <= lastExp) {
            StringBuilder sb = new StringBuilder(digits);
            for (int i = targetExp; i < lastExp; i++) {
                sb.append('0');
            }
            return new Object[] {sb.toString(), Integer.valueOf(targetExp)};
        }
        int drop = targetExp - lastExp;
        if (drop > digits.length()) {
            return new Object[] {"0", Integer.valueOf(targetExp)};
        }
        String keep = digits.substring(0, digits.length() - drop);
        String gone = digits.substring(digits.length() - drop);
        boolean up;
        char first = gone.charAt(0);
        if (first > '5') {
            up = true;
        } else if (first < '5') {
            up = false;
        } else {
            boolean rest = false;
            for (int i = 1; i < gone.length(); i++) {
                if (gone.charAt(i) != '0') {
                    rest = true;
                    break;
                }
            }
            if (rest) {
                up = true;
            } else {
                int lastKeep = keep.length() == 0 ? 0 : keep.charAt(keep.length() - 1) - '0';
                up = (lastKeep & 1) == 1;
            }
        }
        if (keep.length() == 0) {
            keep = "0";
        }
        if (up) {
            keep = new BigInteger(keep).add(BigInteger.ONE).toString();
        }
        return new Object[] {keep, Integer.valueOf(targetExp)};
    }

    static String fixed(double a, int prec) {
        Object[] ex = exact(a);
        Object[] r = roundTo((String) ex[0], ((Integer) ex[1]).intValue(), -prec);
        String digits = (String) r[0];
        if (prec == 0) {
            return digits;
        }
        while (digits.length() <= prec) {
            digits = "0" + digits;
        }
        return digits.substring(0, digits.length() - prec) + "." + digits.substring(digits.length() - prec);
    }

    /// `{mantissaDigits (prec+1 of them), decimalExponent}` for `e` formatting.
    private static Object[] sci(double a, int prec) {
        if (a == 0) {
            StringBuilder z = new StringBuilder("0");
            for (int i = 0; i < prec; i++) {
                z.append('0');
            }
            return new Object[] {z.toString(), Integer.valueOf(0)};
        }
        Object[] ex = exact(a);
        String digits = (String) ex[0];
        int lastExp = ((Integer) ex[1]).intValue();
        int sigLen = digits.length();
        int lead = 0;
        while (lead < sigLen - 1 && digits.charAt(lead) == '0') {
            lead++;
        }
        digits = digits.substring(lead);
        int topExp = lastExp + digits.length() - 1;
        Object[] r = roundTo(digits, lastExp, topExp - prec);
        String d = (String) r[0];
        if (d.length() > prec + 1) {
            topExp++;
            d = d.substring(0, prec + 1);
        }
        return new Object[] {d, Integer.valueOf(topExp)};
    }

    static String exponent(double a, int prec, boolean alt) {
        Object[] s = sci(a, prec);
        String d = (String) s[0];
        int e = ((Integer) s[1]).intValue();
        StringBuilder sb = new StringBuilder();
        sb.append(d.charAt(0));
        if (prec > 0 || alt) {
            sb.append('.');
        }
        sb.append(d, 1, d.length());
        sb.append('e').append(e < 0 ? '-' : '+');
        int ae = Math.abs(e);
        if (ae < 10) {
            sb.append('0');
        }
        return sb.append(ae).toString();
    }

    static String general(double a, int prec, boolean alt) {
        int e;
        if (a == 0) {
            e = 0;
        } else {
            e = ((Integer) sci(a, prec - 1)[1]).intValue();
        }
        String body;
        if (e >= -4 && e < prec) {
            body = fixed(a, prec - 1 - e);
        } else {
            body = exponent(a, prec - 1, alt);
        }
        return trimGeneral(body, alt);
    }

    private static String trimGeneral(String body, boolean alt) {
        if (alt) {
            return body;
        }
        int e = body.indexOf('e');
        String mant = e >= 0 ? body.substring(0, e) : body;
        String tail = e >= 0 ? body.substring(e) : "";
        if (mant.indexOf('.') >= 0) {
            int end = mant.length();
            while (mant.charAt(end - 1) == '0') {
                end--;
            }
            if (mant.charAt(end - 1) == '.') {
                end--;
            }
            mant = mant.substring(0, end);
        }
        return mant + tail;
    }

    // ---- printf style ----------------------------------------------------

    /// `"lit %s lit %d" % (a, b)` with a literal format and a literal tuple,
    /// lowered by the transpiler: `lits` holds the text between the
    /// conversions (one more than there are values), `convs` one of `s`,
    /// `d` or `i` per value. The values arrive already evaluated, so the
    /// order matches CPython, and nothing parses the format at run time.
    public static String pct(String[] lits, String convs, Object a) {
        return lits[0] + conv(convs.charAt(0), a) + lits[1];
    }

    public static String pct(String[] lits, String convs, Object a, Object b) {
        return lits[0] + conv(convs.charAt(0), a) + lits[1] + conv(convs.charAt(1), b) + lits[2];
    }

    public static String pct(String[] lits, String convs, Object a, Object b, Object c) {
        return lits[0] + conv(convs.charAt(0), a) + lits[1] + conv(convs.charAt(1), b) + lits[2]
                + conv(convs.charAt(2), c) + lits[3];
    }

    public static String pct(String[] lits, String convs, Object a, Object b, Object c, Object d) {
        return lits[0] + conv(convs.charAt(0), a) + lits[1] + conv(convs.charAt(1), b) + lits[2]
                + conv(convs.charAt(2), c) + lits[3] + conv(convs.charAt(3), d) + lits[4];
    }

    /// One `%s`, `%d` or `%i` conversion of `v`, for the transpiler's
    /// concatenation of a literal format whose values are mostly typed.
    public static String conv1(char c, Object v) {
        return conv(c, v);
    }

    private static String conv(char c, Object v) {
        if (c == 's') {
            return v instanceof String ? (String) v : Py.toStr(v);
        }
        if (v instanceof Long) {
            return Long.toString(((Long) v).longValue());
        }
        // Anything else -- a bool, a big int, a float, a subclass -- as the
        // general path formats it, with its errors.
        return percent(c == 'd' ? "%d" : "%i", Py.tuple(v));
    }

    /// Appends `v` right-aligned in `width` columns, padded with zeros after the sign when
    /// `zero` is set and with spaces before it otherwise, as `%0Nd` and `%Nd` do.
    private static void padInt(StringBuilder sb, long v, int width, boolean zero) {
        String digits = v < 0 ? Long.toString(v).substring(1) : Long.toString(v);
        int len = digits.length() + (v < 0 ? 1 : 0);
        if (!zero) {
            for (int k = len; k < width; k++) {
                sb.append(' ');
            }
        }
        if (v < 0) {
            sb.append('-');
        }
        if (zero) {
            for (int k = len; k < width; k++) {
                sb.append('0');
            }
        }
        sb.append(digits);
    }

    /// `fmt % args` when every conversion is a bare `%s`, `%d`, `%i` or `%%` of a str or an
    /// int, as nearly every one is: formatted with nothing allocated but the result, which is
    /// what CPython allocates. Null for anything else, which the general path then formats --
    /// or reports, with the message Python gives.
    private static String percentSimple(String fmt, Object args) {
        Object[] items = null;
        int count;
        if (args instanceof PyTuple) {
            items = ((PyTuple) args).arr();
            count = items.length;
        } else if (args instanceof Long || args instanceof String) {
            count = 1;
        } else {
            return null;
        }
        // Local on purpose: ParparVM keeps a builder that does not escape on the stack,
        // unlocked, where a shared static one is locked on every append.
        // Sized from the arguments themselves: markdownify formats whole
        // converted subtrees (`'%s%s%s' % (prefix, text, suffix)`), and a
        // guess per argument grew -- and copied -- the buffer several times
        // on every one of them.
        int size = fmt.length();
        for (int k = 0; k < count; k++) {
            Object v = items == null ? args : items[k];
            size += v instanceof String ? ((String) v).length() : 20;
        }
        StringBuilder sb = new StringBuilder(size);
        int n = fmt.length();
        int ai = 0;
        int i = 0;
        while (i < n) {
            int pct = fmt.indexOf('%', i);
            if (pct < 0) {
                sb.append(fmt, i, n);
                break;
            }
            sb.append(fmt, i, pct);
            if (pct + 1 >= n) {
                return null;
            }
            char c = fmt.charAt(pct + 1);
            i = pct + 2;
            if (c == '%') {
                sb.append('%');
                continue;
            }
            if (c != 's' && c != 'd' && c != 'i' || ai >= count) {
                return null;
            }
            Object v = items == null ? args : items[ai];
            ai++;
            if (v instanceof Long) {
                // %s of an int is its str(), the same digits %d writes.
                sb.append(((Long) v).longValue());
            } else if (c == 's' && v instanceof String) {
                sb.append((String) v);
            } else {
                return null;
            }
        }
        if (ai != count) {
            return null;
        }
        return sb.toString();
    }

    static String percent(String fmt, Object args) {
        String simple = percentSimple(fmt, args);
        if (simple != null) {
            return simple;
        }
        return percent(fmt, args, false);
    }

    /// `fmt % args` for a bytes format (PEP 461): the format and every
    /// bytes-like value are latin-1 chars here, one char per byte, so the
    /// str formatter does the work and the result is encoded back.
    static PyBytes percentBytes(byte[] fmt, Object args) {
        return new PyBytes(latin1Bytes(percent(Codecs.latin1(fmt, 0, fmt.length), args, true)));
    }

    /// The chars of a latin-1 text as its bytes, one byte each.
    private static byte[] latin1Bytes(String s) {
        byte[] out = new byte[s.length()];
        for (int k = 0; k < out.length; k++) {
            out[k] = (byte) s.charAt(k);
        }
        return out;
    }

    /// The bytes `%s` and `%b` insert: a bytes-like value, or what its
    /// `__bytes__` answers. A str is refused, as CPython refuses it.
    private static String bytesArg(Object value) {
        byte[] b = PyBytes.like(value);
        if (b == null && !(value instanceof String)) {
            Object m = Py.obj(value).getAttrOrNull("__bytes__");
            if (m != null) {
                b = PyBytes.like(Py.call(m));
            }
        }
        if (b == null) {
            throw Py.typeError("%b requires a bytes-like object, or an object that implements __bytes__, not '"
                    + Py.typeOf(value).name + "'");
        }
        return Codecs.latin1(b, 0, b.length);
    }

    private static String percent(String fmt, Object args, boolean bytesMode) {
        Object[] items;
        PyDict mapping = null;
        if (args instanceof PyTuple) {
            items = ((PyTuple) args).arr();
        } else if (args instanceof PyInstance && ((PyInstance) args).baseValue() instanceof PyTuple) {
            // An instance of a tuple subclass (a namedtuple) is itself the argument tuple,
            // as in CPython: its items fill the conversions, never its repr.
            items = ((PyTuple) ((PyInstance) args).baseValue()).arr();
        } else {
            items = new Object[] {args};
            if (args instanceof PyDict) {
                mapping = (PyDict) args;
            }
        }
        int n = fmt.length();
        StringBuilder sb = new StringBuilder(n + 16 * items.length);
        int ai = 0;
        for (int i = 0; i < n; i++) {
            char c = fmt.charAt(i);
            if (c != '%') {
                // The literal run up to the next %, in one append: each append
                // takes the builder's lock.
                int pct = fmt.indexOf('%', i);
                int stop = pct < 0 ? n : pct;
                sb.append(fmt, i, stop);
                i = stop - 1;
                continue;
            }
            i++;
            if (i >= n) {
                throw Py.valueError("incomplete format");
            }
            // A bare %s, %d or %i of a str or an int, as nearly every one is:
            // appended directly. The general path below builds a spec string
            // for format() to parse again, and took ints through BigInteger.
            char quick = fmt.charAt(i);
            if ((quick == 's' || quick == 'd' || quick == 'i') && mapping == null && ai < items.length) {
                Object v = items[ai];
                // In a bytes format %s takes no int, so only %d and %i come here.
                if (v instanceof Long && !(bytesMode && quick == 's')) {
                    sb.append(((Long) v).longValue());
                    ai++;
                    continue;
                }
                if (quick == 's' && v instanceof String && !bytesMode) {
                    sb.append((String) v);
                    ai++;
                    continue;
                }
            }
            // %Nd and %0Nd of an int, the other common spelling (dates, ids): padded here
            // rather than through a spec string format() would parse again.
            if (mapping == null && ai < items.length && items[ai] instanceof Long) {
                int j = i;
                boolean zero = j < n && fmt.charAt(j) == '0';
                if (zero) {
                    j++;
                }
                int width = 0;
                while (j < n && j - i < 4 && fmt.charAt(j) >= '0' && fmt.charAt(j) <= '9') {
                    width = width * 10 + fmt.charAt(j++) - '0';
                }
                if (j < n && (fmt.charAt(j) == 'd' || fmt.charAt(j) == 'i')) {
                    padInt(sb, ((Long) items[ai]).longValue(), width, zero);
                    ai++;
                    i = j;
                    continue;
                }
            }
            Object value = null;
            if (fmt.charAt(i) == '(') {
                int close = fmt.indexOf(')', i);
                String key = fmt.substring(i + 1, close);
                if (mapping == null) {
                    throw Py.typeError("format requires a mapping");
                }
                // A bytes format names bytes keys: b"%(k)s" reads b"k".
                value = mapping.getItem(bytesMode ? new PyBytes(latin1Bytes(key)) : Py.str(key));
                i = close + 1;
            }
            StringBuilder spec = new StringBuilder();
            boolean left = false;
            while (i < n && "-+ #0".indexOf(fmt.charAt(i)) >= 0) {
                char f = fmt.charAt(i++);
                if (f == '-') {
                    left = true;
                } else {
                    spec.append(f == '0' && left ? "" : String.valueOf(f));
                }
            }
            StringBuilder width = new StringBuilder();
            while (i < n && (Character.isDigit(fmt.charAt(i)) || fmt.charAt(i) == '*')) {
                if (fmt.charAt(i) == '*') {
                    width.append(Py.asLong(items[ai++]));
                    i++;
                } else {
                    width.append(fmt.charAt(i++));
                }
            }
            String prec = "";
            if (i < n && fmt.charAt(i) == '.') {
                i++;
                StringBuilder pr = new StringBuilder(".");
                if (i < n && fmt.charAt(i) == '*') {
                    // `%.*f`: the precision is the next argument.
                    pr.append(Math.max(0, Py.asLong(items[ai++])));
                    i++;
                }
                while (i < n && Character.isDigit(fmt.charAt(i))) {
                    pr.append(fmt.charAt(i++));
                }
                if (pr.length() == 1) {
                    pr.append('0');
                }
                prec = pr.toString();
            }
            char conv = fmt.charAt(i);
            if (conv == '%') {
                sb.append('%');
                continue;
            }
            if (value == null) {
                if (ai >= items.length) {
                    throw Py.typeError("not enough arguments for format string");
                }
                value = items[ai++];
            }
            if (conv != 's' && conv != 'r' && conv != 'a' && value instanceof PyInstance
                    && ((PyInstance) value).baseValue() != null) {
                // A number conversion formats a subclass's value (an IntEnum).
                value = ((PyInstance) value).baseValue();
            }
            String flags = spec.toString();
            String align = left ? "<" : "";
            // printf-style padding right-justifies text too, unlike format().
            String textAlign = left ? "<" : ">";
            if (bytesMode && (conv == 's' || conv == 'b')) {
                sb.append(format(Py.str(bytesArg(value)), textAlign + width + prec));
                continue;
            }
            if (bytesMode && (conv == 'r' || conv == 'a')) {
                // %r is %a in a bytes format: repr() limited to ASCII.
                sb.append(format(Py.call(Builtins.ASCII, value), textAlign + width + prec));
                continue;
            }
            if (bytesMode && conv == 'c') {
                byte[] one = PyBytes.like(value);
                if (one != null && one.length == 1) {
                    sb.append((char) (one[0] & 0xff));
                } else if (Py.isInt(value) && Py.asLong(value) >= 0 && Py.asLong(value) < 256) {
                    sb.append((char) Py.asLong(value));
                } else {
                    throw Py.typeError("%c requires an integer in range(256) or a single byte");
                }
                continue;
            }
            switch (conv) {
                case 's':
                    sb.append(format(Py.str(Py.toStr(value)), textAlign + width + prec));
                    break;
                case 'r':
                case 'a':
                    sb.append(format(Py.str(Py.toRepr(value)), textAlign + width + prec));
                    break;
                case 'd':
                case 'i':
                case 'u': {
                    Object iv = Py.isFloat(value) ? PyInt.of((long) Py.asDouble(value)) : value;
                    if (!(Py.isInt(iv))) {
                        throw Py.typeError("%" + conv + " format: a real number is required, not " + Py.typeOf(value).name);
                    }
                    sb.append(format(iv, align + flags.replace("#", "") + width + "d"));
                    break;
                }
                case 'c':
                    sb.append(value instanceof String ? Py.toStr(value) : new String(Character.toChars((int) Py.asLong(value))));
                    break;
                default:
                    if ("xXo".indexOf(conv) >= 0) {
                        sb.append(format(value, align + flags + width + conv));
                    } else if ("eEfFgG".indexOf(conv) >= 0) {
                        sb.append(format(Py.ofFloat(Py.asDouble(value)), align + flags + width + prec + conv));
                    } else {
                        throw Py.valueError("unsupported format character '" + conv + "'");
                    }
                    break;
            }
        }
        if (ai < items.length && mapping == null) {
            throw Py.typeError("not all arguments converted during string formatting");
        }
        return sb.toString();
    }
}
