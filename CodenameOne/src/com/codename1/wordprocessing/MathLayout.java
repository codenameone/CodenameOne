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

/// Lays a math tree out as boxes: glyphs at reduced sizes for scripts and limits, and strokes
/// for fraction bars and radicals. Coordinates are points, x from the box's left edge and y
/// from its baseline, positive downwards.
final class MathLayout {
    /// A positioned piece of text.
    static final class Glyph {
        final float x;
        final float y;
        final float width;
        final String text;
        final TextStyle style;

        Glyph(float x, float y, float width, String text, TextStyle style) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.text = text;
            this.style = style;
        }
    }

    /// A laid out node.
    static final class Box {
        float width;
        float ascent;
        float descent;
        final List<Glyph> glyphs = new ArrayList<Glyph>();
        final List<float[]> lines = new ArrayList<float[]>();

        void add(Box b, float dx, float dy) {
            for (int i = 0; i < b.glyphs.size(); i++) {
                Glyph g = b.glyphs.get(i);
                glyphs.add(new Glyph(g.x + dx, g.y + dy, g.width, g.text, g.style));
            }
            for (int i = 0; i < b.lines.size(); i++) {
                float[] l = b.lines.get(i);
                lines.add(new float[] {l[0] + dx, l[1] + dy, l[2], l[3]});
            }
            ascent = Math.max(ascent, b.ascent - dy);
            descent = Math.max(descent, b.descent + dy);
        }
    }

    private static final float SCRIPT = 0.7f;
    private final Measurer measurer;
    private final TextStyle base;
    private final boolean display;

    MathLayout(Measurer measurer, TextStyle base, boolean display) {
        this.measurer = measurer;
        this.base = base.withScript(TextStyle.BASELINE);
        this.display = display;
    }

    Box layout(MathNode n) {
        return node(n, base.size, display);
    }

    private static boolean italic(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= 0x3b1 && c <= 0x3c9;
    }

    private static boolean operator(String t) {
        if (t.length() != 1) {
            return false;
        }
        char c = t.charAt(0);
        return c == '+' || c == '-' || c == '=' || c == '<' || c == '>' || c == 0xb1 || c == 0xd7
                || c == 0xf7 || c == 0x2213 || c >= 0x2190 && c <= 0x21ff || c >= 0x2260 && c <= 0x2265
                || c == 0x2248 || c == 0x2208 || c == 0x2209 || c == 0x22c5;
    }

    private Box text(String t, float size, boolean upright) {
        Box b = new Box();
        float pad = operator(t) ? size * 0.22f : 0;
        float x = pad;
        int i = 0;
        while (i < t.length()) {
            boolean it = !upright && italic(t.charAt(i));
            int j = i + 1;
            while (j < t.length() && (!upright && italic(t.charAt(j))) == it) {
                j++;
            }
            String seg = t.substring(i, j);
            TextStyle st = base.withSize(size).withItalic(it || base.italic && upright);
            float w = measurer.width(seg, st);
            b.glyphs.add(new Glyph(x, 0, w, seg, st));
            b.ascent = Math.max(b.ascent, measurer.ascent(st));
            b.descent = Math.max(b.descent, measurer.descent(st));
            x += w;
            i = j;
        }
        if (t.length() == 0) {
            TextStyle st = base.withSize(size);
            b.ascent = measurer.ascent(st) * 0.7f;
        }
        b.width = x + pad;
        return b;
    }

    private Box node(MathNode n, float size, boolean disp) {
        switch (n.kind) {
            case MathNode.RUN:
                return text(n.text, size, false);
            case MathNode.TEXT:
                return text(n.text, size, true);
            case MathNode.FRAC:
                return fraction(n, size, disp);
            case MathNode.ROOT:
                return root(n, size);
            case MathNode.SUP:
            case MathNode.SUB:
            case MathNode.SUBSUP:
                return scripts(n, size, disp);
            case MathNode.NARY:
                return nary(n, size, disp);
            case MathNode.DELIM:
                return delim(n, size, disp);
            case MathNode.MATRIX:
                return matrix(n, size, disp);
            case MathNode.ACCENT:
                return accent(n, size, disp);
            default:
                return row(n, size, disp);
        }
    }

    private Box row(MathNode n, float size, boolean disp) {
        Box out = new Box();
        for (int i = 0; i < n.childCount(); i++) {
            Box b = node(n.child(i), size, disp);
            out.add(b, out.width, 0);
            out.width += b.width;
        }
        if (n.childCount() == 0) {
            out.ascent = measurer.ascent(base.withSize(size)) * 0.7f;
            out.width = size * 0.4f;
        }
        return out;
    }

    private float axis(float size) {
        return size * 0.3f;
    }

    private Box fraction(MathNode n, float size, boolean disp) {
        float s = disp ? size : Math.max(4, size * 0.85f);
        Box num = node(n.child(0), s, disp);
        Box den = node(n.child(1), s, disp);
        float gap = size * 0.12f;
        float w = Math.max(num.width, den.width) + size * 0.2f;
        float a = axis(size);
        Box out = new Box();
        out.add(num, (w - num.width) / 2, -a - gap - num.descent);
        out.add(den, (w - den.width) / 2, -a + gap + den.ascent);
        out.lines.add(new float[] {size * 0.05f, -a, w - size * 0.1f, 0});
        out.width = w;
        return out;
    }

    private Box root(MathNode n, float size) {
        Box body = node(n.child(0), size, false);
        Box out = new Box();
        float x = 0;
        if (!n.child(1).isEmpty()) {
            Box deg = node(n.child(1), size * 0.5f, false);
            out.add(deg, 0, -body.ascent * 0.45f);
            x = Math.max(0, deg.width - size * 0.25f);
        }
        float top = body.ascent + size * 0.12f;
        float sign = size * 0.5f;
        out.lines.add(new float[] {x, -top * 0.4f, sign * 0.3f, top * 0.4f + body.descent * 0.6f});
        out.lines.add(new float[] {x + sign * 0.3f, body.descent * 0.6f, sign * 0.4f, -top - body.descent * 0.6f});
        out.lines.add(new float[] {x + sign * 0.7f, -top, body.width + sign * 0.4f, 0});
        out.add(body, x + sign * 0.85f, 0);
        out.width = x + sign + body.width + size * 0.05f;
        out.ascent = Math.max(out.ascent, top + size * 0.05f);
        return out;
    }

    private Box scripts(MathNode n, float size, boolean disp) {
        Box b = node(n.child(0), size, disp);
        Box out = new Box();
        out.add(b, 0, 0);
        float s = Math.max(4, size * SCRIPT);
        float x = b.width + size * 0.03f;
        float w = 0;
        if (n.kind != MathNode.SUP) {
            Box sub = node(n.child(1), s, false);
            out.add(sub, x, Math.max(size * 0.25f, b.descent * 0.6f) + 0);
            w = sub.width;
        }
        if (n.kind != MathNode.SUB) {
            Box sup = node(n.child(n.kind == MathNode.SUP ? 1 : 2), s, false);
            out.add(sup, x, -Math.max(size * 0.4f, b.ascent - sup.ascent * 0.5f));
            w = Math.max(w, sup.width);
        }
        out.width = x + w;
        return out;
    }

    private Box nary(MathNode n, float size, boolean disp) {
        float opSize = size * (disp ? 1.6f : 1.25f);
        Box op = text(n.text, opSize, true);
        Box out = new Box();
        float s = Math.max(4, size * SCRIPT);
        Box sub = n.child(0).isEmpty() ? null : node(n.child(0), s, false);
        Box sup = n.child(1).isEmpty() ? null : node(n.child(1), s, false);
        float shift = opSize * 0.3f - axis(size);
        float x;
        if (disp && n.text.charAt(0) != 0x222b) {
            float w = Math.max(op.width, Math.max(sub == null ? 0 : sub.width, sup == null ? 0 : sup.width));
            out.add(op, (w - op.width) / 2, shift);
            if (sub != null) {
                out.add(sub, (w - sub.width) / 2, shift + op.descent + sub.ascent);
            }
            if (sup != null) {
                out.add(sup, (w - sup.width) / 2, shift - op.ascent * 0.8f - sup.descent);
            }
            x = w;
        } else {
            out.add(op, 0, shift);
            float w = 0;
            if (sub != null) {
                out.add(sub, op.width, shift + op.descent * 0.8f);
                w = sub.width;
            }
            if (sup != null) {
                out.add(sup, op.width, shift - op.ascent * 0.6f);
                w = Math.max(w, sup.width);
            }
            x = op.width + w;
        }
        x += size * 0.15f;
        Box body = node(n.child(2), size, disp);
        out.add(body, x, 0);
        out.width = x + body.width;
        return out;
    }

    private Box delim(MathNode n, float size, boolean disp) {
        Box content = node(n.child(0), size, disp);
        float a = axis(size);
        float half = Math.max(content.ascent - a, content.descent + a);
        float ds = Math.max(size, half * 2 / 1.05f);
        String open = n.text.length() > 0 ? n.text.substring(0, 1) : "(";
        String close = n.text.length() > 1 ? n.text.substring(1, 2) : ")";
        Box o = text(open, ds, true);
        Box c = text(close, ds, true);
        float shift = (o.ascent - o.descent) / 2 - a;
        Box out = new Box();
        out.add(o, 0, shift);
        out.add(content, o.width, 0);
        out.add(c, o.width + content.width, shift);
        out.width = o.width + content.width + c.width;
        return out;
    }

    private Box matrix(MathNode n, float size, boolean disp) {
        int cols = MathLinear.columns(n);
        int rows = (n.childCount() + cols - 1) / cols;
        Box[] cells = new Box[n.childCount()];
        float[] colW = new float[cols];
        float[] rowA = new float[rows];
        float[] rowD = new float[rows];
        for (int i = 0; i < cells.length; i++) {
            cells[i] = node(n.child(i), size, disp);
            colW[i % cols] = Math.max(colW[i % cols], cells[i].width);
            rowA[i / cols] = Math.max(rowA[i / cols], cells[i].ascent);
            rowD[i / cols] = Math.max(rowD[i / cols], cells[i].descent);
        }
        float gapX = size * 0.6f;
        float gapY = size * 0.2f;
        float total = 0;
        for (int r = 0; r < rows; r++) {
            total += rowA[r] + rowD[r] + (r > 0 ? gapY : 0);
        }
        Box out = new Box();
        float y = -total / 2 - axis(size);
        for (int r = 0; r < rows; r++) {
            y += rowA[r];
            float x = 0;
            for (int c = 0; c < cols; c++) {
                int i = r * cols + c;
                if (i < cells.length) {
                    out.add(cells[i], x + (colW[c] - cells[i].width) / 2, y);
                }
                x += colW[c] + gapX;
            }
            out.width = Math.max(out.width, x - gapX);
            y += rowD[r] + gapY;
        }
        return out;
    }

    private Box accent(MathNode n, float size, boolean disp) {
        Box b = node(n.child(0), size, disp);
        Box out = new Box();
        out.add(b, 0, 0);
        char c = n.text.length() > 0 ? n.text.charAt(0) : 0x302;
        float top = -b.ascent - size * 0.08f;
        float w = b.width;
        if (c == 0x305) {
            out.lines.add(new float[] {w * 0.1f, top, w * 0.8f, 0});
        } else if (c == 0x20d7) {
            out.lines.add(new float[] {w * 0.1f, top, w * 0.8f, 0});
            out.lines.add(new float[] {w * 0.9f, top, -size * 0.15f, -size * 0.1f});
            out.lines.add(new float[] {w * 0.9f, top, -size * 0.15f, size * 0.1f});
        } else if (c == 0x302 || c == 0x30c) {
            float h = c == 0x302 ? -size * 0.15f : size * 0.15f;
            float y0 = c == 0x302 ? top : top - size * 0.15f;
            out.lines.add(new float[] {w * 0.25f, y0, w * 0.25f, h});
            out.lines.add(new float[] {w * 0.5f, y0 + h, w * 0.25f, -h});
        } else {
            String mark = c == 0x303 ? "~" : c == 0x308 ? ".." : ".";
            Box m = text(mark, size * 0.8f, true);
            out.add(m, (w - m.width) / 2, top + m.descent);
        }
        out.ascent = Math.max(out.ascent, -top + size * 0.2f);
        out.width = w;
        return out;
    }
}
