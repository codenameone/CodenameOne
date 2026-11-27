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
package com.codenameone.office.sync;

/// Converts the cell references of a formula between Excel's A1 form and a form
/// relative to the formula's own cell, `R[row offset]C[column offset]`. An absolute part
/// (`$B`, `$3`) stays absolute and is written `C2`, `R3` (one based).
///
/// Only references are touched: text in double quotes, quoted sheet names, and words
/// followed by `(` (function names such as `LOG10`) are copied as they are.
final class FormulaRefs {
    private static final int MAX_COL = 16384;
    private static final int MAX_ROW = 1048576;

    private FormulaRefs() {
    }

    /// A1 references to relative ones, for a formula in cell (`row`, `col`), zero based.
    static String toRelative(String f, int row, int col) {
        StringBuilder out = new StringBuilder(f.length() + 16);
        int i = 0;
        int n = f.length();
        while (i < n) {
            char ch = f.charAt(i);
            if (ch == '"' || ch == '\'') {
                i = copyQuoted(f, i, out);
                continue;
            }
            if (!startsWord(f, i)) {
                out.append(ch);
                i++;
                continue;
            }
            int j = i;
            boolean colAbs = false;
            if (f.charAt(j) == '$') {
                colAbs = true;
                j++;
            }
            int letters = j;
            while (j < n && isUpper(f.charAt(j))) {
                j++;
            }
            int lettersEnd = j;
            boolean rowAbs = false;
            if (j < n && f.charAt(j) == '$') {
                rowAbs = true;
                j++;
            }
            int digits = j;
            while (j < n && isDigit(f.charAt(j))) {
                j++;
            }
            boolean ref = lettersEnd > letters && lettersEnd - letters <= 3 && j > digits
                    && (j >= n || !isWordChar(f.charAt(j)) && f.charAt(j) != '(');
            int c = ref ? column(f.substring(letters, lettersEnd)) : 0;
            int r = ref ? Integer.parseInt(f.substring(digits, j)) : 0;
            if (!ref || c < 1 || c > MAX_COL || r < 1 || r > MAX_ROW) {
                // not a reference: copy the whole word
                int k = i;
                while (k < n && (isWordChar(f.charAt(k)) || f.charAt(k) == '$')) {
                    k++;
                }
                out.append(f, i, Math.max(k, i + 1));
                i = Math.max(k, i + 1);
                continue;
            }
            out.append('R');
            if (rowAbs) {
                out.append(r);
            } else {
                out.append('[').append(r - 1 - row).append(']');
            }
            out.append('C');
            if (colAbs) {
                out.append(c);
            } else {
                out.append('[').append(c - 1 - col).append(']');
            }
            i = j;
        }
        return out.toString();
    }

    /// Relative references back to A1, for a formula in cell (`row`, `col`).
    static String toA1(String f, int row, int col) {
        StringBuilder out = new StringBuilder(f.length());
        int i = 0;
        int n = f.length();
        while (i < n) {
            char ch = f.charAt(i);
            if (ch == '"' || ch == '\'') {
                i = copyQuoted(f, i, out);
                continue;
            }
            if (ch == 'R' && (i == 0 || !isWordChar(f.charAt(i - 1)))) {
                int[] rp = part(f, i + 1, row);
                if (rp.length > 0 && rp[2] < n && f.charAt(rp[2]) == 'C') {
                    int[] cp = part(f, rp[2] + 1, col);
                    if (cp.length > 0 && (cp[2] >= n || !isWordChar(f.charAt(cp[2])))) {
                        if (cp[1] == 1) {
                            out.append('$');
                        }
                        out.append(letters(cp[0]));
                        if (rp[1] == 1) {
                            out.append('$');
                        }
                        out.append(rp[0] + 1);
                        i = cp[2];
                        continue;
                    }
                }
            }
            out.append(ch);
            i++;
        }
        return out.toString();
    }

    /// Parses `[n]` (relative to `base`) or `n` (absolute, one based) at `i`: returns
    /// the zero based index, 1 when absolute, and the end position; empty when neither.
    private static int[] part(String f, int i, int base) {
        int n = f.length();
        boolean rel = i < n && f.charAt(i) == '[';
        int j = rel ? i + 1 : i;
        int start = j;
        if (rel && j < n && f.charAt(j) == '-') {
            j++;
        }
        while (j < n && isDigit(f.charAt(j))) {
            j++;
        }
        if (j == start || rel && (j >= n || f.charAt(j) != ']')) {
            return new int[0];
        }
        int v = Integer.parseInt(f.substring(start, j));
        if (rel) {
            return new int[] {base + v, 0, j + 1};
        }
        return new int[] {v - 1, 1, j};
    }

    private static int copyQuoted(String f, int i, StringBuilder out) {
        char q = f.charAt(i);
        out.append(q);
        int j = i + 1;
        while (j < f.length()) {
            char ch = f.charAt(j);
            out.append(ch);
            j++;
            if (ch == q) {
                if (j < f.length() && f.charAt(j) == q) {
                    out.append(q);
                    j++;
                } else {
                    break;
                }
            }
        }
        return j;
    }

    private static boolean startsWord(String f, int i) {
        char ch = f.charAt(i);
        return (ch == '$' || isUpper(ch)) && (i == 0 || !isWordChar(f.charAt(i - 1)) && f.charAt(i - 1) != '$');
    }

    private static boolean isUpper(char c) {
        return c >= 'A' && c <= 'Z';
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isWordChar(char c) {
        return isUpper(c) || isDigit(c) || c >= 'a' && c <= 'z' || c == '_' || c == '.';
    }

    private static int column(String letters) {
        int c = 0;
        for (int i = 0; i < letters.length(); i++) {
            c = c * 26 + letters.charAt(i) - 'A' + 1;
        }
        return c;
    }

    private static String letters(int col) {
        StringBuilder b = new StringBuilder();
        int c = col + 1;
        while (c > 0) {
            int m = (c - 1) % 26;
            b.insert(0, (char) ('A' + m));
            c = (c - 1) / 26;
        }
        return b.toString();
    }
}
