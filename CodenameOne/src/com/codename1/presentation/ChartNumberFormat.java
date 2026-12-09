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
package com.codename1.presentation;

import com.codename1.ui.chart.ValueFormatter;

/// A spreadsheet number format (`c:numFmt formatCode`) applied to chart labels: digit
/// placeholders, decimals, thousands grouping and scaling, percent, and literal text around the
/// number such as a currency sign. Only the first section of a format is used; colors,
/// conditions, dates and fractions are left out.
final class ChartNumberFormat implements ValueFormatter {
    private final String prefix;
    private final String suffix;
    private final int decimals;
    private final boolean grouping;
    private final boolean percent;
    private final int scaleThousands;

    private ChartNumberFormat(String prefix, String suffix, int decimals, boolean grouping,
            boolean percent, int scaleThousands) {
        this.prefix = prefix;
        this.suffix = suffix;
        this.decimals = decimals;
        this.grouping = grouping;
        this.percent = percent;
        this.scaleThousands = scaleThousands;
    }

    /// The format a code describes, or null for `General`, an empty code or one with no
    /// digit placeholder.
    static ChartNumberFormat parse(String code) {
        if (code == null || code.length() == 0 || code.length() > 256) {
            return null;
        }
        StringBuilder pre = new StringBuilder();
        StringBuilder suf = new StringBuilder();
        boolean digits = false;
        boolean afterPoint = false;
        boolean group = false;
        boolean pct = false;
        int dec = 0;
        int scale = 0;
        int n = code.length();
        for (int i = 0; i < n; i++) {
            char ch = code.charAt(i);
            StringBuilder lit = digits ? suf : pre;
            if (ch == ';') {
                break;
            }
            if (ch == '"') {
                int end = code.indexOf('"', i + 1);
                if (end < 0) {
                    end = n;
                }
                lit.append(code.substring(i + 1, end));
                i = end;
            } else if (ch == '\\' && i + 1 < n) {
                lit.append(code.charAt(++i));
            } else if (ch == '_' || ch == '*') {
                // padding to the width of the next character, or a fill: no text
                i++;
                if (ch == '_') {
                    lit.append(' ');
                }
            } else if (ch == '[') {
                int end = code.indexOf(']', i);
                if (end < 0) {
                    return null;
                }
                String in = code.substring(i + 1, end);
                if (in.length() > 1 && in.charAt(0) == '$') {
                    // a currency and locale tag: [$EUR-x] shows its symbol
                    int dash = in.indexOf('-');
                    lit.append(in.substring(1, dash < 0 ? in.length() : dash));
                }
                i = end;
            } else if (ch == '0' || ch == '#' || ch == '?') {
                if (digits && suf.length() > 0) {
                    // a literal between placeholders, such as a phone number's dash
                    return null;
                }
                digits = true;
                if (afterPoint) {
                    dec++;
                }
            } else if (ch == '.' && digits && !afterPoint && suf.length() == 0) {
                afterPoint = true;
            } else if (ch == ',' && digits && suf.length() == 0) {
                // a comma between placeholders groups thousands; one after the last scales
                if (i + 1 < n && isDigit(code.charAt(i + 1))) {
                    group = true;
                } else {
                    scale++;
                }
            } else if (ch == '%') {
                pct = true;
                lit.append('%');
            } else if (ch == 'E' || ch == 'e' || ch == '/' || ch == '@') {
                return null;
            } else {
                lit.append(ch);
            }
        }
        if (!digits) {
            return null;
        }
        return new ChartNumberFormat(pre.toString(), suf.toString(), Math.min(dec, 10), group,
                pct, Math.min(scale, 4));
    }

    private static boolean isDigit(char c) {
        return c == '0' || c == '#' || c == '?';
    }

    @Override
    public String format(double value, double step) {
        if (value != value || Double.isInfinite(value)) {
            return com.codename1.ui.chart.axis.Axis.formatNumber(value, 0);
        }
        double v = percent ? value * 100 : value;
        for (int i = 0; i < scaleThousands; i++) {
            v /= 1000;
        }
        boolean neg = v < 0;
        double abs = Math.abs(v);
        long pow = 1;
        for (int i = 0; i < decimals; i++) {
            pow *= 10;
        }
        if (abs * pow >= 9e15) {
            return prefix + com.codename1.ui.chart.axis.Axis.formatNumber(v, decimals) + suffix;
        }
        long scaled = Math.round(abs * pow);
        long whole = scaled / pow;
        long frac = scaled % pow;
        StringBuilder sb = new StringBuilder();
        if (neg && scaled != 0) {
            sb.append('-');
        }
        sb.append(prefix);
        String w = String.valueOf(whole);
        for (int i = 0; i < w.length(); i++) {
            if (grouping && i > 0 && (w.length() - i) % 3 == 0) {
                sb.append(',');
            }
            sb.append(w.charAt(i));
        }
        if (decimals > 0) {
            sb.append('.');
            String f = String.valueOf(frac);
            for (int i = f.length(); i < decimals; i++) {
                sb.append('0');
            }
            sb.append(f);
        }
        return sb.append(suffix).toString();
    }
}
