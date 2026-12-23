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
package com.codenameone.devruntime;

import com.codename1.python.transpiler.ast.Node;
import com.codename1.python.transpiler.parser.Parser;

import java.util.ArrayList;
import java.util.List;

/// The Python console: one cell at a time, with the names earlier cells
/// defined still there.
///
/// A program here is translated to classes and run by the interpreter; the
/// interpreter cannot add classes to a program that is running, and a
/// translated module keeps its globals in fields of its own class. So a cell
/// is run by **replaying**: every cell accepted so far runs again first, with
/// what it prints discarded, and then the new one, whose last expression, if
/// it ends with one, is echoed as the interactive interpreter echoes it. A
/// cell that fails is not kept. What a replayed cell does besides printing
/// (a form it shows, a file it writes) happens again; the console says so.
final class IdeRepl {
    /// The module the console runs; the project's own modules stay
    /// importable beside it.
    static final String MODULE = "cn1_repl";
    static final String PATH = MODULE + ".py";

    private final List<String> accepted = new ArrayList<String>();
    /// The line of the last [#program(String)] where its new cell starts.
    private int cellStart = 1;

    /// The cells kept so far, oldest first.
    List<String> cells() {
        return new ArrayList<String>(accepted);
    }

    void accept(String cell) {
        accepted.add(cell);
    }

    void clear() {
        accepted.clear();
    }

    /// The module that runs `cell` after the accepted ones. Throws the
    /// parser's `PythonSyntaxError` when `cell` does not parse, so the
    /// mistake is reported in the cell's own lines.
    String program(String cell) {
        StringBuilder b = new StringBuilder();
        // The helpers the console itself calls are captured before any cell
        // runs, so a cell that rebinds print, repr or len changes its own
        // code and not the echo. Output is muted through one forwarding
        // stream that stays usable: a cell that did `from sys import stdout`
        // during replay holds the forwarder, which writes again once the new
        // cell starts.
        b.append("import sys as _cn1_sys\n")
                .append("_cn1_print = print\n")
                .append("_cn1_repr = repr\n")
                .append("_cn1_len = len\n")
                .append("class _Cn1Out:\n")
                .append("    def __init__(self, out):\n")
                .append("        self.out = out\n")
                .append("        self.muted = True\n")
                .append("    def write(self, s):\n")
                .append("        if self.muted:\n")
                .append("            return _cn1_len(s)\n")
                .append("        return self.out.write(s)\n")
                .append("    def flush(self):\n")
                .append("        if not self.muted:\n")
                .append("            self.out.flush()\n")
                .append("    def isatty(self):\n")
                .append("        return self.out.isatty()\n")
                .append("    def fileno(self):\n")
                .append("        return self.out.fileno()\n")
                .append("_cn1_out = _Cn1Out(_cn1_sys.stdout)\n")
                .append("_cn1_sys.stdout = _cn1_out\n");
        for (String c : accepted) {
            b.append(c);
            if (!c.endsWith("\n")) {
                b.append('\n');
            }
        }
        // A replayed cell that raises skips this line; the runtime drops
        // that sys module when the next program starts (PyModule.resetAll),
        // so the mute never outlives the failed run.
        b.append("_cn1_out.muted = False\n");
        cellStart = lineCount(b) + 1;
        b.append(echoed(cell));
        return b.toString();
    }

    /// The line of the new cell that line `programLine` of the last program
    /// is, or 0 when it is in the replayed cells before it. Past the split of
    /// an echoed last expression it is two lines high; close enough to find.
    int cellLine(int programLine) {
        int l = programLine - cellStart + 1;
        return l < 1 ? 0 : l;
    }

    private static int lineCount(CharSequence s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '\n') {
                n++;
            }
        }
        return n;
    }

    /// `cell` with its last statement, when that is an expression, assigned
    /// and printed as `repr` unless it is None. The statement runs to the end
    /// of the cell, so it starts at its line and column and takes the rest.
    static String echoed(String cell) {
        Node.Module m = Parser.parse(cell, PATH);
        if (m.body.isEmpty() || !(m.body.get(m.body.size() - 1) instanceof Node.ExprStmt)) {
            return cell.endsWith("\n") ? cell : cell + "\n";
        }
        Node last = m.body.get(m.body.size() - 1);
        int start = offsetOf(cell, last.line, last.col);
        String expr = withoutTrailingSemicolon(cell.substring(start));
        // Parentheses let the expression span lines as written; the newline
        // before the closing one keeps a trailing comment from eating it.
        // At a line start the expression stays on its own line number, so
        // cellLine still maps an error in it; after a `;` it moves down one.
        String head = cell.substring(0, start);
        boolean lineStart = head.length() == 0 || head.endsWith("\n");
        return head + (lineStart ? "" : "\n") + "_cn1_value = (" + expr + "\n)\n"
                + "if _cn1_value is not None:\n"
                + "    _cn1_print(_cn1_repr(_cn1_value))\n";
    }

    /// `expr` without the `;` the parser allows after a last statement
    /// (`1;`), which inside the parentheses would not parse. A comment after
    /// it is kept. The node has no end position, so this scans `expr` from
    /// its start, where no string is open, tracking strings (triple-quoted
    /// ones across lines too) and comments: the `;` dropped is the last one
    /// outside both with nothing but blanks and comments after it, so
    /// `["a;#b"]` keeps its semicolon.
    static String withoutTrailingSemicolon(String expr) {
        int semi = -1;
        int n = expr.length();
        int i = 0;
        while (i < n) {
            char c = expr.charAt(i);
            if (c == '#') {
                while (i < n && expr.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '"' || c == '\'') {
                semi = -1;
                boolean triple = i + 2 < n && expr.charAt(i + 1) == c && expr.charAt(i + 2) == c;
                i += triple ? 3 : 1;
                while (i < n) {
                    char d = expr.charAt(i);
                    if (d == '\\') {
                        i += 2;
                    } else if (d == c && (!triple || i + 2 < n && expr.charAt(i + 1) == c
                            && expr.charAt(i + 2) == c)) {
                        i += triple ? 3 : 1;
                        break;
                    } else if (d == '\n' && !triple) {
                        break;
                    } else {
                        i++;
                    }
                }
            } else {
                if (c == ';') {
                    semi = i;
                } else if (c > ' ') {
                    semi = -1;
                }
                i++;
            }
        }
        return semi < 0 ? expr : expr.substring(0, semi) + " " + expr.substring(semi + 1);
    }

    /// The offset of 1-based `line` and `col` (the parser's positions) in `text`.
    private static int offsetOf(String text, int line, int col) {
        int off = 0;
        for (int l = 1; l < line; l++) {
            int nl = text.indexOf('\n', off);
            if (nl < 0) {
                return text.length();
            }
            off = nl + 1;
        }
        return Math.min(text.length(), off + Math.max(0, col - 1));
    }
}
