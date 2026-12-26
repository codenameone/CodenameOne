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
package com.codename1.wordprocessing;

import java.util.ArrayList;
import java.util.List;

/// The linear format of an equation, a subset of UnicodeMath that also accepts the common LaTeX
/// spellings: `x^2`, `a_i`, `(a+b)/c`, `sqrt(x)`, `\sqrt[3]{x}`, `\frac{a}{b}`,
/// `\sum_(i=1)^n i`, `\int_0^1 f`, `\matrix(a&b@c&d)`, `\hat x`, `"normal text"` and symbol
/// names such as `\alpha` or `\infty`.
///
/// Parentheses around an operand of `/`, `^`, `_` and a root are grouping and are not drawn;
/// anywhere else they are delimiters. `format` writes the canonical form back, with symbols as
/// their characters, so that `parse(format(n))` equals `n`.
public final class MathLinear {
    static final int SQRT = 0x221a;
    static final int MATRIX = 0x25a0;
    static final int GROUP_OPEN = 0x3016;
    static final int GROUP_CLOSE = 0x3017;

    private static final String[] NAMES = {
        "alpha", "beta", "gamma", "delta", "epsilon", "zeta", "eta", "theta", "iota", "kappa",
        "lambda", "mu", "nu", "xi", "pi", "rho", "sigma", "tau", "upsilon", "phi", "chi", "psi",
        "omega", "Gamma", "Delta", "Theta", "Lambda", "Xi", "Pi", "Sigma", "Phi", "Psi", "Omega",
        "infty", "pm", "mp", "times", "div", "cdot", "le", "ge", "ne", "approx", "equiv", "to",
        "rightarrow", "leftarrow", "Rightarrow", "Leftrightarrow", "partial", "nabla", "in",
        "notin", "subset", "supset", "cup", "cap", "forall", "exists", "emptyset", "degree",
        "sum", "prod", "int", "iint", "iiint", "oint", "bigcup", "bigcap", "sqrt",
        "hat", "bar", "dot", "ddot", "tilde", "vec", "check"
    };

    private static final int[] CODES = {
        0x3b1, 0x3b2, 0x3b3, 0x3b4, 0x3b5, 0x3b6, 0x3b7, 0x3b8, 0x3b9, 0x3ba,
        0x3bb, 0x3bc, 0x3bd, 0x3be, 0x3c0, 0x3c1, 0x3c3, 0x3c4, 0x3c5, 0x3c6, 0x3c7, 0x3c8,
        0x3c9, 0x393, 0x394, 0x398, 0x39b, 0x39e, 0x3a0, 0x3a3, 0x3a6, 0x3a8, 0x3a9,
        0x221e, 0xb1, 0x2213, 0xd7, 0xf7, 0x22c5, 0x2264, 0x2265, 0x2260, 0x2248, 0x2261, 0x2192,
        0x2192, 0x2190, 0x21d2, 0x21d4, 0x2202, 0x2207, 0x2208,
        0x2209, 0x2282, 0x2283, 0x222a, 0x2229, 0x2200, 0x2203, 0x2205, 0xb0,
        0x2211, 0x220f, 0x222b, 0x222c, 0x222d, 0x222e, 0x22c3, 0x22c2, SQRT,
        0x302, 0x305, 0x307, 0x308, 0x303, 0x20d7, 0x30c
    };

    private final String s;
    private int pos;

    private MathLinear(String s) {
        this.s = s;
    }

    /// Parses linear text into a math tree.
    ///
    /// #### Parameters
    ///
    /// - `text`: the linear text; null reads as empty
    ///
    /// #### Returns
    ///
    /// the tree, never null
    public static MathNode parse(String text) {
        return new MathLinear(text == null ? "" : text).row(true);
    }

    /// The symbol names the parser knows, without their backslash, such as `alpha`.
    ///
    /// #### Returns
    ///
    /// a copy of the names
    public static String[] symbolNames() {
        String[] out = new String[NAMES.length];
        System.arraycopy(NAMES, 0, out, 0, NAMES.length);
        return out;
    }

    /// The character a symbol name stands for.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name, without its backslash
    ///
    /// #### Returns
    ///
    /// the character as a string, or null for an unknown name
    public static String symbol(String name) {
        for (int i = 0; i < NAMES.length; i++) {
            if (NAMES[i].equals(name)) {
                return String.valueOf((char) CODES[i]);
            }
        }
        return null;
    }

    static boolean isNary(int c) {
        return c == 0x2211 || c == 0x220f || c >= 0x222b && c <= 0x2230 || c == 0x22c2 || c == 0x22c3;
    }

    static boolean isAccent(int c) {
        return c >= 0x300 && c <= 0x36f || c == 0x20d7;
    }

    static boolean isWordChar(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '.'
                || c >= 0x391 && c <= 0x3c9;
    }

    private static boolean isStop(char c) {
        return c == ')' || c == ']' || c == '}' || c == '&' || c == '@' || c == GROUP_CLOSE;
    }

    private char peek() {
        return pos < s.length() ? s.charAt(pos) : 0;
    }

    private void skipSpaces() {
        while (pos < s.length() && s.charAt(pos) == ' ') {
            pos++;
        }
    }

    private static MathNode collapse(List<MathNode> out) {
        if (out.size() == 1) {
            return out.get(0);
        }
        return MathNode.row(out.toArray(new MathNode[out.size()]));
    }

    private MathNode row(boolean top) {
        List<MathNode> out = new ArrayList<MathNode>();
        while (pos < s.length()) {
            char c = s.charAt(pos);
            if (c == ' ') {
                pos++;
            } else if (isStop(c)) {
                if (!top) {
                    break;
                }
                pos++;
                out.add(MathNode.run(String.valueOf(c)));
            } else if (c == '/' && !out.isEmpty()) {
                pos++;
                MathNode num = strip(out.remove(out.size() - 1));
                skipSpaces();
                MathNode den = strip(scripted());
                out.add(new MathNode(MathNode.FRAC, null, new MathNode[] {num, den}));
            } else {
                out.add(scripted());
            }
        }
        return collapse(out);
    }

    private static MathNode strip(MathNode n) {
        if (n.kind == MathNode.DELIM && ("()".equals(n.text) || "{}".equals(n.text))) {
            return n.child(0);
        }
        return n;
    }

    private MathNode scripted() {
        char c = peek();
        if (isNary(c)) {
            pos++;
            return nary(String.valueOf(c));
        }
        if (c == '\\') {
            int save = pos;
            String name = name();
            String sym = symbol(name);
            if (sym != null && isNary(sym.charAt(0))) {
                return nary(sym);
            }
            pos = save;
        }
        MathNode base = accented();
        MathNode sub = null;
        MathNode sup = null;
        while (true) {
            char d = peek();
            if (d == '_' && sub == null) {
                pos++;
                sub = strip(accented());
            } else if (d == '^' && sup == null) {
                pos++;
                sup = strip(accented());
            } else {
                break;
            }
        }
        if (sub != null && sup != null) {
            return new MathNode(MathNode.SUBSUP, null, new MathNode[] {base, sub, sup});
        }
        if (sub != null) {
            return new MathNode(MathNode.SUB, null, new MathNode[] {base, sub});
        }
        if (sup != null) {
            return new MathNode(MathNode.SUP, null, new MathNode[] {base, sup});
        }
        return base;
    }

    private MathNode nary(String op) {
        MathNode sub = MathNode.row(null);
        MathNode sup = MathNode.row(null);
        boolean seenSub = false;
        boolean seenSup = false;
        while (true) {
            char d = peek();
            if (d == '_' && !seenSub) {
                pos++;
                seenSub = true;
                sub = strip(accented());
            } else if (d == '^' && !seenSup) {
                pos++;
                seenSup = true;
                sup = strip(accented());
            } else {
                break;
            }
        }
        skipSpaces();
        MathNode body = pos >= s.length() || isStop(peek()) ? MathNode.row(null) : scripted();
        return new MathNode(MathNode.NARY, op, new MathNode[] {sub, sup, body});
    }

    private MathNode accented() {
        MathNode base = primary();
        while (pos < s.length() && isAccent(s.charAt(pos))) {
            base = new MathNode(MathNode.ACCENT, String.valueOf(s.charAt(pos)), new MathNode[] {base});
            pos++;
        }
        return base;
    }

    private String name() {
        pos++;
        int start = pos;
        while (pos < s.length() && (s.charAt(pos) >= 'a' && s.charAt(pos) <= 'z'
                || s.charAt(pos) >= 'A' && s.charAt(pos) <= 'Z')) {
            pos++;
        }
        return s.substring(start, pos);
    }

    private MathNode primary() {
        if (pos >= s.length()) {
            return MathNode.row(null);
        }
        char c = s.charAt(pos);
        if (isStop(c)) {
            return MathNode.row(null);
        }
        if (c == '(' || c == '[' || c == '{') {
            pos++;
            MathNode content = row(false);
            char close = c == '(' ? ')' : c == '[' ? ']' : '}';
            while (pos < s.length() && (s.charAt(pos) == '&' || s.charAt(pos) == '@')) {
                pos++;
            }
            if (pos < s.length() && (s.charAt(pos) == ')' || s.charAt(pos) == ']' || s.charAt(pos) == '}')) {
                close = s.charAt(pos);
                pos++;
            } else if (pos < s.length() && s.charAt(pos) == GROUP_CLOSE) {
                pos++;
            }
            return new MathNode(MathNode.DELIM, String.valueOf(c) + close, new MathNode[] {content});
        }
        if (c == GROUP_OPEN) {
            pos++;
            MathNode content = row(false);
            if (peek() == GROUP_CLOSE) {
                pos++;
            }
            return content;
        }
        if (c == '"') {
            int end = s.indexOf('"', pos + 1);
            if (end < 0) {
                end = s.length();
            }
            String t = s.substring(pos + 1, end);
            pos = Math.min(s.length(), end + 1);
            return new MathNode(MathNode.TEXT, t, null);
        }
        if (c == '\\') {
            return escape();
        }
        if (c == SQRT) {
            pos++;
            return root();
        }
        if (c == MATRIX) {
            pos++;
            return matrix();
        }
        if (isWordChar(c)) {
            int start = pos;
            while (pos < s.length() && isWordChar(s.charAt(pos))) {
                pos++;
            }
            String word = s.substring(start, pos);
            if ("sqrt".equals(word) && peek() == '(') {
                return root();
            }
            return MathNode.run(word);
        }
        pos++;
        return MathNode.run(String.valueOf(c));
    }

    private MathNode escape() {
        String name = name();
        if (name.length() == 0) {
            if (pos < s.length()) {
                pos++;
                return MathNode.run(s.substring(pos - 1, pos));
            }
            return MathNode.run("\\");
        }
        if ("sqrt".equals(name)) {
            return root();
        }
        if ("frac".equals(name)) {
            skipSpaces();
            MathNode num = strip(accented());
            skipSpaces();
            MathNode den = strip(accented());
            return new MathNode(MathNode.FRAC, null, new MathNode[] {num, den});
        }
        if ("matrix".equals(name)) {
            return matrix();
        }
        if ("text".equals(name) || "mathrm".equals(name)) {
            skipSpaces();
            MathNode t = strip(primary());
            return new MathNode(MathNode.TEXT, format(t), null);
        }
        String sym = symbol(name);
        if (sym == null) {
            return MathNode.run("\\" + name);
        }
        char c = sym.charAt(0);
        if (isAccent(c)) {
            skipSpaces();
            return new MathNode(MathNode.ACCENT, sym, new MathNode[] {strip(accented())});
        }
        return MathNode.run(sym);
    }

    private MathNode root() {
        skipSpaces();
        MathNode degree = MathNode.row(null);
        MathNode base;
        if (peek() == '(') {
            pos++;
            base = row(false);
            if (peek() == '&') {
                pos++;
                degree = base;
                base = row(false);
            }
            if (peek() == ')') {
                pos++;
            }
        } else {
            if (peek() == '[') {
                pos++;
                degree = row(false);
                if (peek() == ']') {
                    pos++;
                }
            }
            base = strip(accented());
        }
        return new MathNode(MathNode.ROOT, null, new MathNode[] {base, degree});
    }

    private MathNode matrix() {
        skipSpaces();
        List<List<MathNode>> rows = new ArrayList<List<MathNode>>();
        List<MathNode> current = new ArrayList<MathNode>();
        rows.add(current);
        if (peek() != '(') {
            return MathNode.run(String.valueOf((char) MATRIX));
        }
        pos++;
        boolean more = true;
        while (more) {
            current.add(row(false));
            char d = peek();
            pos = Math.min(s.length(), pos + 1);
            more = d == '&' || d == '@';
            if (d == '@') {
                current = new ArrayList<MathNode>();
                rows.add(current);
            }
        }
        int cols = 1;
        for (List<MathNode> r : rows) {
            cols = Math.max(cols, r.size());
        }
        List<MathNode> cells = new ArrayList<MathNode>();
        for (List<MathNode> r : rows) {
            for (int j = 0; j < cols; j++) {
                cells.add(j < r.size() ? r.get(j) : MathNode.row(null));
            }
        }
        return new MathNode(MathNode.MATRIX, String.valueOf(cols), cells.toArray(new MathNode[cells.size()]));
    }

    // ------------------------------------------------------------------ formatting

    /// Writes a math tree as canonical linear text.
    ///
    /// #### Parameters
    ///
    /// - `n`: the tree
    ///
    /// #### Returns
    ///
    /// the linear text
    public static String format(MathNode n) {
        StringBuilder b = new StringBuilder();
        write(b, n);
        return b.toString();
    }

    static int columns(MathNode m) {
        int cols = 0;
        for (int i = 0; i < m.text.length(); i++) {
            char c = m.text.charAt(i);
            if (c < '0' || c > '9') {
                return 1;
            }
            cols = cols * 10 + (c - '0');
            if (cols > 1000) {
                return 1;
            }
        }
        return Math.max(1, cols);
    }

    private static void write(StringBuilder b, MathNode n) {
        switch (n.kind) {
            case MathNode.ROW:
                for (int i = 0; i < n.childCount(); i++) {
                    int mark = b.length();
                    write(b, n.child(i));
                    if (mark > 0 && b.length() > mark && isWordChar(b.charAt(mark - 1))
                            && isWordChar(b.charAt(mark))) {
                        b.insert(mark, ' ');
                    }
                }
                break;
            case MathNode.TEXT:
                b.append('"').append(n.text).append('"');
                break;
            case MathNode.FRAC:
                operand(b, n.child(0));
                b.append('/');
                operand(b, n.child(1));
                break;
            case MathNode.ROOT:
                b.append((char) SQRT).append('(');
                if (!n.child(1).isEmpty()) {
                    write(b, n.child(1));
                    b.append('&');
                }
                write(b, n.child(0));
                b.append(')');
                break;
            case MathNode.SUP:
            case MathNode.SUB:
            case MathNode.SUBSUP:
                base(b, n.child(0));
                if (n.kind != MathNode.SUP) {
                    b.append('_');
                    operand(b, n.child(1));
                }
                if (n.kind != MathNode.SUB) {
                    b.append('^');
                    operand(b, n.child(n.kind == MathNode.SUP ? 1 : 2));
                }
                break;
            case MathNode.NARY:
                b.append(n.text);
                if (!n.child(0).isEmpty()) {
                    b.append('_');
                    operand(b, n.child(0));
                }
                if (!n.child(1).isEmpty()) {
                    b.append('^');
                    operand(b, n.child(1));
                }
                if (!n.child(2).isEmpty()) {
                    b.append(' ');
                    MathNode body = n.child(2);
                    if (body.kind == MathNode.ROW || body.kind == MathNode.FRAC) {
                        b.append((char) GROUP_OPEN);
                        write(b, body);
                        b.append((char) GROUP_CLOSE);
                    } else {
                        write(b, body);
                    }
                }
                break;
            case MathNode.DELIM:
                b.append(n.text.length() > 0 ? n.text.charAt(0) : '(');
                write(b, n.child(0));
                b.append(n.text.length() > 1 ? n.text.charAt(1) : ')');
                break;
            case MathNode.MATRIX: {
                int cols = columns(n);
                b.append((char) MATRIX).append('(');
                for (int i = 0; i < n.childCount(); i++) {
                    if (i > 0) {
                        b.append(i % cols == 0 ? '@' : '&');
                    }
                    write(b, n.child(i));
                }
                b.append(')');
                break;
            }
            case MathNode.ACCENT:
                base(b, n.child(0));
                b.append(n.text);
                break;
            default:
                b.append(n.text);
                break;
        }
    }

    private static boolean simple(MathNode n) {
        switch (n.kind) {
            case MathNode.RUN:
                if (n.text.length() == 1) {
                    return !isStop(n.text.charAt(0)) && n.text.charAt(0) != ' ';
                }
                for (int i = 0; i < n.text.length(); i++) {
                    if (!isWordChar(n.text.charAt(i))) {
                        return false;
                    }
                }
                return n.text.length() > 0;
            case MathNode.TEXT:
            case MathNode.ROOT:
            case MathNode.MATRIX:
                return true;
            case MathNode.ACCENT:
                return simple(n.child(0));
            case MathNode.DELIM:
                return !"()".equals(n.text) && !"{}".equals(n.text);
            default:
                return false;
        }
    }

    private static void operand(StringBuilder b, MathNode n) {
        if (simple(n)) {
            write(b, n);
        } else {
            b.append('(');
            write(b, n);
            b.append(')');
        }
    }

    private static void base(StringBuilder b, MathNode n) {
        if (simple(n) || n.kind == MathNode.DELIM) {
            write(b, n);
        } else {
            b.append((char) GROUP_OPEN);
            write(b, n);
            b.append((char) GROUP_CLOSE);
        }
    }
}
