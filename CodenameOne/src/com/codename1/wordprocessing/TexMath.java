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

/// LaTeX math to the math tree and back, for `TexFormat`.
///
/// Reads the common subset -- scripts, fractions, roots, n-ary operators with limits,
/// `left`/`right` delimiters, matrices, accents, text and the symbol names `MathLinear`
/// knows -- and writes a tree back as LaTeX that reads to the same tree. A command it does not
/// know is kept as a run holding the command, and is reported to the caller.
final class TexMath {
    private static final String[] FUNCTIONS = {"sin", "cos", "tan", "log", "ln", "exp", "lim",
        "max", "min", "det", "sup", "inf", "arg", "deg", "dim", "gcd", "ker", "sinh", "cosh",
        "tanh", "arcsin", "arccos", "arctan", "Pr"};
    private static final String[] DELIM_ENVS = {"pmatrix", "()", "bmatrix", "[]", "vmatrix", "||",
        "Bmatrix", "{}", "cases", "{ "};
    private static final String[] SPACING = {",", ";", ":", "!", " ", "quad", "qquad",
        "displaystyle", "textstyle", "limits", "nolimits"};

    private final String s;
    private int pos;
    private String unknown;

    private TexMath(String s) {
        this.s = s;
    }

    /// Parses LaTeX math.
    ///
    /// #### Parameters
    ///
    /// - `tex`: the math, without its delimiters
    /// - `unknown`: receives the first command not understood at index 0, or null
    ///
    /// #### Returns
    ///
    /// the tree
    static MathNode parse(String tex, String[] unknown) {
        TexMath m = new TexMath(tex);
        MathNode n = m.row((char) 0);
        if (unknown != null) {
            unknown[0] = m.unknown;
        }
        return n;
    }

    private MathNode row(char end) {
        List<MathNode> out = new ArrayList<MathNode>();
        while (pos < s.length()) {
            char c = s.charAt(pos);
            if (c == end) {
                pos++;
                break;
            }
            if (end == 0 && c == '}') {
                pos++;
                continue;
            }
            if (end == 'R' && s.startsWith("\\right", pos)) {
                break;
            }
            int before = pos;
            MathNode one = rowItem(out);
            if (one != null) {
                out.add(one);
            }
            if (pos == before) {
                pos++;
            }
        }
        return pack(out);
    }

    private static MathNode pack(List<MathNode> out) {
        return out.size() == 1 ? out.get(0) : MathNode.row(out.toArray(new MathNode[out.size()]));
    }

    private static MathNode script(MathNode base, boolean sup, MathNode script) {
        if (sup && base.kind == MathNode.SUB) {
            return new MathNode(MathNode.SUBSUP, null, new MathNode[] {base.child(0), base.child(1), script});
        }
        if (!sup && base.kind == MathNode.SUP) {
            return new MathNode(MathNode.SUBSUP, null, new MathNode[] {base.child(0), script, base.child(1)});
        }
        if (base.kind == MathNode.NARY) {
            MathNode lo = sup ? base.child(0) : script;
            MathNode hi = sup ? script : base.child(1);
            return new MathNode(MathNode.NARY, base.text, new MathNode[] {lo, hi, base.child(2)});
        }
        return new MathNode(sup ? MathNode.SUP : MathNode.SUB, null, new MathNode[] {base, script});
    }

    private MathNode nary(MathNode op) {
        MathNode n = op;
        skipSpace();
        while (pos < s.length() && (s.charAt(pos) == '^' || s.charAt(pos) == '_')) {
            boolean sup = s.charAt(pos) == '^';
            pos++;
            n = script(n, sup, atomOrEmpty());
            skipSpace();
        }
        if (pos < s.length() && s.charAt(pos) != '}' && s.charAt(pos) != '&' && s.charAt(pos) != ']'
                && !s.startsWith("\\\\", pos) && !s.startsWith("\\end{", pos)
                && !s.startsWith("\\right", pos)) {
            MathNode body = atomOrEmpty();
            skipSpace();
            while (pos < s.length() && (s.charAt(pos) == '^' || s.charAt(pos) == '_')) {
                boolean sup = s.charAt(pos) == '^';
                pos++;
                body = script(body, sup, atomOrEmpty());
                skipSpace();
            }
            n = new MathNode(MathNode.NARY, n.text, new MathNode[] {n.child(0), n.child(1), body});
        }
        return n;
    }

    private void skipSpace() {
        while (pos < s.length() && (s.charAt(pos) == ' ' || s.charAt(pos) == '\n'
                || s.charAt(pos) == '\t' || s.charAt(pos) == '\r')) {
            pos++;
        }
    }

    private static MathNode empty() {
        return MathNode.row(new MathNode[0]);
    }

    private MathNode atomOrEmpty() {
        MathNode a = atom();
        return a == null ? empty() : a;
    }

    private String braced() {
        skipSpace();
        if (pos >= s.length() || s.charAt(pos) != '{') {
            return "";
        }
        int close = TexFormat.matchBrace(s, pos);
        String t = s.substring(pos + 1, Math.min(close, s.length()));
        pos = Math.min(s.length(), close + 1);
        return t;
    }

    private MathNode atom() {
        skipSpace();
        if (pos >= s.length()) {
            return empty();
        }
        char c = s.charAt(pos);
        if (c == '{') {
            pos++;
            return row('}');
        }
        if (c != '\\') {
            pos++;
            return MathNode.run(String.valueOf(c));
        }
        pos++;
        if (pos >= s.length()) {
            return MathNode.run("\\");
        }
        char d = s.charAt(pos);
        if (!TexFormat.isLetter(d)) {
            pos++;
            if (d == '{' || d == '}' || d == '|' || d == '%' || d == '#' || d == '&' || d == '$' || d == '_') {
                return MathNode.run(String.valueOf(d));
            }
            if (d == '\\') {
                return MathNode.run("\\\\");
            }
            return null;
        }
        int st = pos;
        while (pos < s.length() && TexFormat.isLetter(s.charAt(pos))) {
            pos++;
        }
        return named(s.substring(st, pos));
    }

    private MathNode named(String name) {
        for (String sp : SPACING) {
            if (sp.equals(name)) {
                return null;
            }
        }
        if ("frac".equals(name) || "dfrac".equals(name) || "tfrac".equals(name)) {
            MathNode a = atomOrEmpty();
            MathNode b = atomOrEmpty();
            return new MathNode(MathNode.FRAC, null, new MathNode[] {a, b});
        }
        if ("sqrt".equals(name)) {
            MathNode deg = empty();
            skipSpace();
            if (pos < s.length() && s.charAt(pos) == '[') {
                pos++;
                deg = row(']');
            }
            return new MathNode(MathNode.ROOT, null, new MathNode[] {atomOrEmpty(), deg});
        }
        if ("text".equals(name) || "mathrm".equals(name) || "textrm".equals(name) || "mbox".equals(name)
                || "operatorname".equals(name)) {
            return new MathNode(MathNode.TEXT, braced(), new MathNode[0]);
        }
        if ("left".equals(name)) {
            String open = delimiter();
            MathNode body = row('R');
            String close = ")";
            if (s.startsWith("\\right", pos)) {
                pos += 6;
                close = delimiter();
            }
            return new MathNode(MathNode.DELIM, open + close, new MathNode[] {body});
        }
        if ("begin".equals(name)) {
            return matrix(braced());
        }
        for (String f : FUNCTIONS) {
            if (f.equals(name)) {
                return new MathNode(MathNode.TEXT, name, new MathNode[0]);
            }
        }
        String sym = MathLinear.symbol(name);
        if (sym != null) {
            int code = sym.charAt(0);
            if (MathLinear.isNary(code)) {
                return nary(new MathNode(MathNode.NARY, sym, new MathNode[] {empty(), empty(), empty()}));
            }
            if (MathLinear.isAccent(code)) {
                return new MathNode(MathNode.ACCENT, sym, new MathNode[] {atomOrEmpty()});
            }
            return MathNode.run(sym);
        }
        if ("ldots".equals(name) || "dots".equals(name)) {
            return MathNode.run(String.valueOf((char) 0x2026));
        }
        if ("cdots".equals(name)) {
            return MathNode.run(String.valueOf((char) 0x22ef));
        }
        if (unknown == null) {
            unknown = "\\" + name;
        }
        return MathNode.run("\\" + name);
    }

    private String delimiter() {
        skipSpace();
        if (pos >= s.length()) {
            return " ";
        }
        char c = s.charAt(pos++);
        if (c == '.') {
            return " ";
        }
        if (c == '\\' && pos < s.length()) {
            char d = s.charAt(pos);
            if (!TexFormat.isLetter(d)) {
                pos++;
                return String.valueOf(d);
            }
            int st = pos;
            while (pos < s.length() && TexFormat.isLetter(s.charAt(pos))) {
                pos++;
            }
            String n = s.substring(st, pos);
            if ("langle".equals(n)) {
                return String.valueOf((char) 0x27e8);
            }
            if ("rangle".equals(n)) {
                return String.valueOf((char) 0x27e9);
            }
            return "|";
        }
        return String.valueOf(c);
    }

    private MathNode matrix(String env) {
        List<MathNode> cells = new ArrayList<MathNode>();
        List<Integer> rowEnds = new ArrayList<Integer>();
        int cols = 1;
        int col = 1;
        while (pos < s.length() && !s.startsWith("\\end{", pos)) {
            cells.add(cellRow());
            if (pos < s.length() && s.charAt(pos) == '&') {
                pos++;
                col++;
                cols = Math.max(cols, col);
            } else if (s.startsWith("\\\\", pos)) {
                pos += 2;
                rowEnds.add(Integer.valueOf(cells.size()));
                col = 1;
            }
        }
        rowEnds.add(Integer.valueOf(cells.size()));
        if (s.startsWith("\\end{", pos)) {
            int close = s.indexOf('}', pos);
            pos = close < 0 ? s.length() : close + 1;
        }
        List<MathNode> grid = new ArrayList<MathNode>();
        int from = 0;
        for (Integer end : rowEnds) {
            int e = end.intValue();
            if (e == from && !grid.isEmpty()) {
                continue;
            }
            for (int i = 0; i < cols; i++) {
                grid.add(from + i < e ? cells.get(from + i) : empty());
            }
            from = e;
        }
        MathNode m = new MathNode(MathNode.MATRIX, String.valueOf(cols), grid.toArray(new MathNode[grid.size()]));
        for (int i = 0; i < DELIM_ENVS.length; i += 2) {
            if (DELIM_ENVS[i].equals(env)) {
                return new MathNode(MathNode.DELIM, DELIM_ENVS[i + 1], new MathNode[] {m});
            }
        }
        return m;
    }

    private MathNode cellRow() {
        List<MathNode> out = new ArrayList<MathNode>();
        while (pos < s.length() && s.charAt(pos) != '&' && !s.startsWith("\\\\", pos)
                && !s.startsWith("\\end{", pos)) {
            int before = pos;
            MathNode one = rowItem(out);
            if (one != null) {
                out.add(one);
            }
            if (pos == before) {
                pos++;
            }
        }
        return pack(out);
    }

    private MathNode rowItem(List<MathNode> out) {
        char c = s.charAt(pos);
        if (c == ' ' || c == '\n' || c == '\t' || c == '\r') {
            pos++;
            return null;
        }
        if (c == '^' || c == '_') {
            pos++;
            MathNode base = out.isEmpty() ? empty() : out.remove(out.size() - 1);
            return script(base, c == '^', atomOrEmpty());
        }
        return atom();
    }

    // ------------------------------------------------------------------ writing

    /// Writes a math tree as LaTeX.
    ///
    /// #### Parameters
    ///
    /// - `n`: the tree
    ///
    /// #### Returns
    ///
    /// the LaTeX, without delimiters
    static String write(MathNode n) {
        StringBuilder b = new StringBuilder();
        write(b, n);
        return b.toString().trim();
    }

    private static boolean isFunction(String name) {
        for (String f : FUNCTIONS) {
            if (f.equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static void write(StringBuilder b, MathNode n) {
        switch (n.kind) {
            case MathNode.ROW:
                for (int i = 0; i < n.childCount(); i++) {
                    write(b, n.child(i));
                }
                break;
            case MathNode.RUN:
                if (n.text.length() > 1 && n.text.charAt(0) == '\\') {
                    b.append(n.text).append(' ');
                } else {
                    for (int i = 0; i < n.text.length(); i++) {
                        symbol(b, n.text.charAt(i));
                    }
                }
                break;
            case MathNode.TEXT:
                if (isFunction(n.text)) {
                    b.append('\\').append(n.text).append(' ');
                } else {
                    b.append("\\text{").append(n.text).append('}');
                }
                break;
            case MathNode.FRAC:
                b.append("\\frac");
                braced(b, n.child(0));
                braced(b, n.child(1));
                break;
            case MathNode.ROOT:
                b.append("\\sqrt");
                if (!n.child(1).isEmpty()) {
                    b.append('[');
                    write(b, n.child(1));
                    b.append(']');
                }
                braced(b, n.child(0));
                break;
            case MathNode.SUP:
            case MathNode.SUB:
            case MathNode.SUBSUP:
                braced(b, n.child(0));
                if (n.kind != MathNode.SUP) {
                    b.append('_');
                    braced(b, n.child(1));
                }
                if (n.kind != MathNode.SUB) {
                    b.append('^');
                    braced(b, n.child(n.kind == MathNode.SUP ? 1 : 2));
                }
                break;
            case MathNode.NARY:
                symbol(b, n.text.length() > 0 ? n.text.charAt(0) : 0x2211);
                b.append('_');
                braced(b, n.child(0));
                b.append('^');
                braced(b, n.child(1));
                braced(b, n.child(2));
                break;
            case MathNode.DELIM:
                b.append("\\left");
                delim(b, n.text.length() > 0 ? n.text.charAt(0) : '(');
                b.append(' ');
                write(b, n.child(0));
                b.append("\\right");
                delim(b, n.text.length() > 1 ? n.text.charAt(1) : ')');
                break;
            case MathNode.MATRIX: {
                int cols = MathLinear.columns(n);
                b.append("\\begin{matrix}");
                for (int i = 0; i < n.childCount(); i++) {
                    if (i > 0) {
                        b.append(i % cols == 0 ? " \\\\ " : " & ");
                    }
                    write(b, n.child(i));
                }
                b.append("\\end{matrix}");
                break;
            }
            case MathNode.ACCENT:
                symbol(b, n.text.length() > 0 ? n.text.charAt(0) : 0x302);
                braced(b, n.child(0));
                break;
            default:
                b.append(n.text);
                break;
        }
    }

    private static void delim(StringBuilder b, char c) {
        if (c == ' ') {
            b.append('.');
        } else if (c == '{' || c == '}') {
            b.append('\\').append(c);
        } else if (c == 0x27e8) {
            b.append("\\langle ");
        } else if (c == 0x27e9) {
            b.append("\\rangle ");
        } else {
            b.append(c);
        }
    }

    private static void braced(StringBuilder b, MathNode n) {
        b.append('{');
        write(b, n);
        b.append('}');
    }

    private static void symbol(StringBuilder b, int c) {
        if (c == '{' || c == '}' || c == '%' || c == '#' || c == '$') {
            b.append('\\').append((char) c);
            return;
        }
        if (c == 0x2026) {
            b.append("\\ldots ");
            return;
        }
        if (c == 0x22ef) {
            b.append("\\cdots ");
            return;
        }
        if (c > 127) {
            String[] names = MathLinear.symbolNames();
            for (String name : names) {
                String sym = MathLinear.symbol(name);
                if (sym != null && sym.charAt(0) == c) {
                    b.append('\\').append(name).append(' ');
                    return;
                }
            }
        }
        b.append((char) c);
    }
}
