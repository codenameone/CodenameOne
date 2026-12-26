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

import com.codename1.impl.office.Rgb;
import com.codename1.presentation.ChartSpec;
import com.codename1.presentation.ShapeGeometry;
import com.codename1.ui.geom.GeneralPath;
import com.codename1.ui.geom.PathIterator;

import java.util.ArrayList;
import java.util.List;

/// The editable source of a composite drawing: a SmartArt diagram, a chart or an ink drawing.
/// A `DrawingShape` carrying one (see `DrawingShape#graphic`) is painted from the marks this
/// source produces, and every format stores the source beside the drawing so it re-opens
/// editable.
///
/// - **SmartArt**: `style` is the layout (`list`, `process`, `cycle`, `hierarchy`,
///   `pyramid`), `color` the colour set and `body` a bullet outline, one item per line, each
///   leading tab one level deeper.
/// - **Chart**: `style` is the type (a `ChartElement` kind or `ChartSpec.COMBO`), `title` its title and
///   `body` a small table: tab separated cells, the first row naming the series and every
///   other row a category and its values. Flag `LEGEND` shows a legend, `LABELS` the values.
/// - **Ink**: `body` holds the strokes, one per line: tool, color, width, then `x,y` points in
///   points from the drawing's top left corner.
///
/// Instances are immutable; every `with` method returns a changed copy.
public final class DrawingGraphic {
    /// The SmartArt kind.
    public static final String SMART_ART = "smartart";
    /// The chart kind.
    public static final String CHART = "chart";
    /// The ink kind.
    public static final String INK = "ink";
    /// The group kind: drawings moved and sized as one.
    public static final String GROUP = "group";
    /// The chart flag that shows a legend.
    public static final int LEGEND = 1;
    /// The chart flag that shows each value.
    public static final int LABELS = 2;
    /// The chart flag that stacks the series (see `ChartSpec#STACKED`).
    public static final int STACKED = 4;
    /// The chart flag that stacks the series as shares of each category's total.
    public static final int PERCENT_STACKED = 8;
    /// The chart flags' trendline field: `ChartSpec`'s `TREND_*` constant shifted by
    /// `TREND_SHIFT`, its moving average period by `PERIOD_SHIFT`.
    public static final int TREND_SHIFT = 4;
    /// Chart flag: a combo chart's line series sit on a secondary value axis.
    public static final int SECONDARY = 64;
    /// The shift of the trendline's moving average period in the chart flags.
    public static final int PERIOD_SHIFT = 8;
    /// The pen ink tool.
    public static final String PEN = "pen";
    /// The pencil ink tool, a thinner and lighter stroke.
    public static final String PENCIL = "pencil";
    /// The highlighter ink tool, broad and translucent.
    public static final String HIGHLIGHTER = "highlighter";

    private static final int[][] COLOR_SETS = {
        {0x4472c4},
        {0x4472c4, 0xed7d31, 0xa5a5a5, 0xffc000, 0x5b9bd5, 0x70ad47},
        {0x70ad47, 0x548235, 0xa9d18e},
        {0xed7d31, 0xc55a11, 0xf4b183},
        {0x7f7f7f, 0x595959, 0xbfbfbf}};

    /// What this is: `SMART_ART`, `CHART` or `INK`.
    public final String kind;
    /// The SmartArt layout or the chart type; empty for ink.
    public final String style;
    /// The SmartArt colour set, an index into the sets the layouts paint with.
    public final int color;
    /// The chart flags, `LEGEND` and `LABELS`.
    public final int flags;
    /// The chart title.
    public final String title;
    /// The outline, the data table or the strokes.
    public final String body;

    /// The DOCX SmartArt parts this diagram was read from, written back unchanged while the
    /// diagram is; every `with` method makes a copy without them. Set once, by the reader,
    /// before the instance is handed out.
    SmartArtParts docxParts;

    private DrawingGraphic(String kind, String style, int color, int flags, String title,
            String body) {
        this.kind = SMART_ART.equals(kind) || CHART.equals(kind) || GROUP.equals(kind) ? kind : INK;
        this.style = style == null ? "" : style;
        this.color = Math.max(0, Math.min(COLOR_SETS.length - 1, color));
        this.flags = flags & (LEGEND | LABELS | STACKED | PERCENT_STACKED | SECONDARY
                | 3 << TREND_SHIFT                | 0xff << PERIOD_SHIFT);
        this.title = title == null ? "" : title;
        this.body = body == null ? "" : body;
    }

    /// A SmartArt diagram.
    ///
    /// #### Parameters
    ///
    /// - `layout`: `list`, `process`, `cycle`, `hierarchy` or `pyramid`
    ///
    /// - `colors`: the colour set, 0 to `colorSetCount() - 1`
    ///
    /// - `outline`: one item per line, each leading tab one level deeper
    ///
    /// #### Returns
    ///
    /// the diagram
    public static DrawingGraphic smartArt(String layout, int colors, String outline) {
        return new DrawingGraphic(SMART_ART, knownLayout(layout), colors, 0, "", outline);
    }

    /// A chart.
    ///
    /// #### Parameters
    ///
    /// - `type`: a `ChartElement` kind or `ChartSpec.COMBO`
    ///
    /// - `title`: its title, or empty
    ///
    /// - `data`: the table, tab separated, the first row naming the series
    ///
    /// - `flags`: `LEGEND`, `LABELS` and the rest of `flagsOf`'s options
    ///
    /// #### Returns
    ///
    /// the chart
    public static DrawingGraphic chart(String type, String title, String data, int flags) {
        return new DrawingGraphic(CHART, knownType(type), 0, flags, title, data);
    }

    /// An ink drawing with no strokes yet.
    ///
    /// #### Returns
    ///
    /// the drawing
    public static DrawingGraphic ink() {
        return new DrawingGraphic(INK, "", 0, 0, "", "");
    }

    /// A group of drawings, each at an offset from the group's top left corner. `boxes` holds
    /// four values per member: x, y, width and height in points. A member that is itself a
    /// group keeps its own members.
    ///
    /// #### Parameters
    ///
    /// - `members`: the drawings, at least two
    ///
    /// - `boxes`: x, y, width and height of each, in points
    ///
    /// #### Returns
    ///
    /// the group
    public static DrawingGraphic group(DrawingShape[] members, float[] boxes) {
        if (members == null || boxes == null || members.length < 2
                || boxes.length != members.length * 4) {
            throw new IllegalArgumentException("A group needs two members and a box for each");
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < members.length; i++) {
            if (i > 0) {
                b.append('\n');
            }
            for (int k = 0; k < 4; k++) {
                b.append(boxes[i * 4 + k]).append(' ');
            }
            memberEscape(b, members[i].nativeValue());
            b.append(' ');
            String extra = members[i].extraValue();
            memberEscape(b, extra == null ? "-" : extra);
        }
        return new DrawingGraphic(GROUP, "", 0, 0, "", b.toString());
    }

    /// Whether this is a group of drawings.
    ///
    /// #### Returns
    ///
    /// true for `GROUP`
    public boolean isGroup() {
        return GROUP.equals(kind);
    }

    /// The members of a group, in drawing order; empty for any other kind.
    ///
    /// #### Returns
    ///
    /// the drawings
    public List<DrawingShape> members() {
        List<DrawingShape> out = new ArrayList<DrawingShape>();
        readMembers(out, new ArrayList<float[]>());
        return out;
    }

    /// The boxes of a group's members: x, y, width and height in points, four per member.
    ///
    /// #### Returns
    ///
    /// the boxes; empty for any other kind
    public float[] memberBoxes() {
        List<float[]> boxes = new ArrayList<float[]>();
        readMembers(new ArrayList<DrawingShape>(), boxes);
        float[] out = new float[boxes.size() * 4];
        for (int i = 0; i < boxes.size(); i++) {
            System.arraycopy(boxes.get(i), 0, out, i * 4, 4);
        }
        return out;
    }

    private static void memberEscape(StringBuilder b, String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') {
                b.append("\\\\");
            } else if (c == ' ') {
                b.append("\\s");
            } else if (c == '\n') {
                b.append("\\n");
            } else {
                b.append(c);
            }
        }
    }

    private static String memberUnescape(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char e = s.charAt(++i);
                b.append(e == 's' ? ' ' : e == 'n' ? '\n' : e);
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    private void readMembers(List<DrawingShape> shapes, List<float[]> boxes) {
        if (!isGroup()) {
            return;
        }
        int start = 0;
        while (start < body.length()) {
            int end = body.indexOf('\n', start);
            if (end < 0) {
                end = body.length();
            }
            readMember(body.substring(start, end), shapes, boxes);
            start = end + 1;
        }
    }

    private static void readMember(String line, List<DrawingShape> shapes, List<float[]> boxes) {
        String[] f = new String[6];
        int n = 0;
        int start = 0;
        while (n < 6 && start <= line.length()) {
            int end = line.indexOf(' ', start);
            if (end < 0) {
                end = line.length();
            }
            f[n++] = line.substring(start, end);
            start = end + 1;
        }
        if (n < 6) {
            return;
        }
        float[] box = new float[4];
        try {
            for (int k = 0; k < 4; k++) {
                box[k] = Float.parseFloat(f[k]);
            }
        } catch (NumberFormatException e) {
            return;
        }
        DrawingShape s = DrawingShape.fromNative(memberUnescape(f[4]));
        if (s == null || box[2] <= 0 || box[3] <= 0) {
            return;
        }
        String extra = memberUnescape(f[5]);
        shapes.add("-".equals(extra) ? s : s.withExtra(extra));
        boxes.add(box);
    }

    // a member's own marks, then its outline and its text, moved to its box
    private void groupMarks(List<Mark> out, float scale) {
        List<DrawingShape> shapes = new ArrayList<DrawingShape>();
        List<float[]> boxes = new ArrayList<float[]>();
        readMembers(shapes, boxes);
        for (int i = 0; i < shapes.size(); i++) {
            DrawingShape s = shapes.get(i);
            float[] b = boxes.get(i);
            float x = b[0] * scale;
            float y = b[1] * scale;
            float w = b[2] * scale;
            float h = b[3] * scale;
            int first = out.size();
            if (s.graphic != null) {
                for (Mark m : s.graphic.marks(b[2], b[3], scale)) {
                    if (m.path != null) {
                        m.path = moved(m.path, x, y);
                    }
                    m.tx += x;
                    m.ty += y;
                    out.add(m);
                }
            }
            boolean filled = s.fill >= 0 && !s.isLine();
            if (filled || s.line >= 0) {
                GeneralPath p = moved(ShapeGeometry.path(s.geometry,
                        Math.max(1, w), Math.max(1, h)), x, y);
                shape(out, p, filled ? s.fill : -1, s.line, Math.max(0.5f, s.lineWidth) * scale);
            }
            if (s.text.length() > 0) {
                text(out, s.text, x, y, w, h, s.textSize * scale, s.textColor);
            }
            if (s.rotation != 0) {
                // a member's own rotation turns its marks about the member's center
                double a = s.rotation * Math.PI / 180;
                float cos = (float) Math.cos(a);
                float sin = (float) Math.sin(a);
                float cx = x + w / 2;
                float cy = y + h / 2;
                for (int k = first; k < out.size(); k++) {
                    Mark m = out.get(k);
                    if (m.path != null) {
                        m.path = turned(m.path, cx, cy, cos, sin);
                    }
                    float dx = m.tx - cx;
                    float dy = m.ty - cy;
                    m.tx = cx + dx * cos - dy * sin;
                    m.ty = cy + dx * sin + dy * cos;
                }
            }
        }
    }

    // a path turned about a center, cos and sin being the clockwise angle's in screen axes
    static GeneralPath turned(GeneralPath p, float cx, float cy, float cos, float sin) {
        GeneralPath out = new GeneralPath();
        PathIterator it = p.getPathIterator();
        float[] c = new float[6];
        while (!it.isDone()) {
            int t = it.currentSegment(c);
            int pts = t == PathIterator.SEG_MOVETO || t == PathIterator.SEG_LINETO ? 1
                    : t == PathIterator.SEG_QUADTO ? 2 : t == PathIterator.SEG_CUBICTO ? 3 : 0;
            for (int k = 0; k < pts; k++) {
                float dx = c[k * 2] - cx;
                float dy = c[k * 2 + 1] - cy;
                c[k * 2] = cx + dx * cos - dy * sin;
                c[k * 2 + 1] = cy + dx * sin + dy * cos;
            }
            if (t == PathIterator.SEG_MOVETO) {
                out.moveTo(c[0], c[1]);
            } else if (t == PathIterator.SEG_LINETO) {
                out.lineTo(c[0], c[1]);
            } else if (t == PathIterator.SEG_QUADTO) {
                out.quadTo(c[0], c[1], c[2], c[3]);
            } else if (t == PathIterator.SEG_CUBICTO) {
                out.curveTo(c[0], c[1], c[2], c[3], c[4], c[5]);
            } else {
                out.closePath();
            }
            it.next();
        }
        return out;
    }

    private static GeneralPath moved(GeneralPath p, float dx, float dy) {
        GeneralPath out = new GeneralPath();
        PathIterator it = p.getPathIterator();
        float[] c = new float[6];
        while (!it.isDone()) {
            int t = it.currentSegment(c);
            if (t == PathIterator.SEG_MOVETO) {
                out.moveTo(c[0] + dx, c[1] + dy);
            } else if (t == PathIterator.SEG_LINETO) {
                out.lineTo(c[0] + dx, c[1] + dy);
            } else if (t == PathIterator.SEG_QUADTO) {
                out.quadTo(c[0] + dx, c[1] + dy, c[2] + dx, c[3] + dy);
            } else if (t == PathIterator.SEG_CUBICTO) {
                out.curveTo(c[0] + dx, c[1] + dy, c[2] + dx, c[3] + dy, c[4] + dx, c[5] + dy);
            } else {
                out.closePath();
            }
            it.next();
        }
        return out;
    }

    /// The number of SmartArt colour sets.
    ///
    /// #### Returns
    ///
    /// the count
    public static int colorSetCount() {
        return COLOR_SETS.length;
    }

    private static String knownLayout(String s) {
        return "process".equals(s) || "cycle".equals(s) || "hierarchy".equals(s)
                || "pyramid".equals(s) ? s : "list";
    }

    private static String knownType(String s) {
        String[] all = {"bar", "line", "pie", "area", "doughnut", "scatter", "bubble", "radar",
            "histogram", ChartSpec.COMBO};
        for (String k : all) {
            if (k.equals(s)) {
                return k;
            }
        }
        return "column";
    }

    /// True for SmartArt.
    ///
    /// #### Returns
    ///
    /// whether this is a diagram
    public boolean isSmartArt() {
        return SMART_ART.equals(kind);
    }

    /// True for a chart.
    ///
    /// #### Returns
    ///
    /// whether this is a chart
    public boolean isChart() {
        return CHART.equals(kind);
    }

    /// True for ink.
    ///
    /// #### Returns
    ///
    /// whether this is ink
    public boolean isInk() {
        return INK.equals(kind);
    }

    /// A copy with another layout or chart type.
    ///
    /// #### Parameters
    ///
    /// - `value`: the layout or type
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingGraphic withStyle(String value) {
        return new DrawingGraphic(kind, isChart() ? knownType(value) : isSmartArt()
                ? knownLayout(value) : "", color, flags, title, body);
    }

    /// A copy with another colour set.
    ///
    /// #### Parameters
    ///
    /// - `value`: the set
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingGraphic withColor(int value) {
        return new DrawingGraphic(kind, style, value, flags, title, body);
    }

    /// A copy with a flag on or off.
    ///
    /// #### Parameters
    ///
    /// - `flag`: `LEGEND` or `LABELS`
    ///
    /// - `on`: whether it is set
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingGraphic withFlag(int flag, boolean on) {
        return new DrawingGraphic(kind, style, color, on ? flags | flag : flags & ~flag, title,
                body);
    }

    /// A copy with another title.
    ///
    /// #### Parameters
    ///
    /// - `value`: the title
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingGraphic withTitle(String value) {
        return new DrawingGraphic(kind, style, color, flags, value, body);
    }

    /// A copy with another outline, table or set of strokes.
    ///
    /// #### Parameters
    ///
    /// - `value`: the body
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingGraphic withBody(String value) {
        return new DrawingGraphic(kind, style, color, flags, title, value);
    }

    // ------------------------------------------------------------------ outline

    /// The lines of the body.
    ///
    /// #### Returns
    ///
    /// the lines, never empty for a non-empty body
    public List<String> lines() {
        List<String> out = new ArrayList<String>();
        if (body.length() == 0) {
            return out;
        }
        int start = 0;
        while (true) {
            int nl = body.indexOf('\n', start);
            out.add(nl < 0 ? body.substring(start) : body.substring(start, nl));
            if (nl < 0) {
                return out;
            }
            start = nl + 1;
        }
    }

    private static String join(List<String> lines) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                b.append('\n');
            }
            b.append(lines.get(i));
        }
        return b.toString();
    }

    private static int level(String line) {
        int n = 0;
        while (n < line.length() && line.charAt(n) == '\t') {
            n++;
        }
        return n;
    }

    /// A copy with a new outline item after line `after`, at that line's level.
    ///
    /// #### Parameters
    ///
    /// - `after`: the line, or -1 to add at the end
    ///
    /// - `text`: the item's text
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingGraphic withItem(int after, String text) {
        List<String> l = lines();
        int at = after < 0 || after >= l.size() ? l.size() - 1 : after;
        StringBuilder b = new StringBuilder();
        int lv = at < 0 ? 0 : level(l.get(at));
        for (int i = 0; i < lv; i++) {
            b.append('\t');
        }
        b.append(text == null ? "" : text);
        l.add(at + 1, b.toString());
        return withBody(join(l));
    }

    /// A copy without outline line `line`; the lines nested under it move up one level.
    ///
    /// #### Parameters
    ///
    /// - `line`: the line
    ///
    /// #### Returns
    ///
    /// the copy, or this when there is no such line
    public DrawingGraphic withoutItem(int line) {
        List<String> l = lines();
        if (line < 0 || line >= l.size()) {
            return this;
        }
        int lv = level(l.get(line));
        l.remove(line);
        for (int i = line; i < l.size() && level(l.get(i)) > lv; i++) {
            l.set(i, l.get(i).substring(1));
        }
        return withBody(join(l));
    }

    /// A copy with the text of outline line `line` replaced, keeping its level.
    ///
    /// #### Parameters
    ///
    /// - `line`: the line
    ///
    /// - `text`: the new text; tabs and line breaks become spaces
    ///
    /// #### Returns
    ///
    /// the copy, or this when there is no such line
    public DrawingGraphic withItemText(int line, String text) {
        List<String> l = lines();
        if (line < 0 || line >= l.size()) {
            return this;
        }
        StringBuilder b = new StringBuilder();
        int lv = level(l.get(line));
        for (int i = 0; i < lv; i++) {
            b.append('\t');
        }
        String t = text == null ? "" : text;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            b.append(c == '\t' || c == '\n' || c == '\r' ? ' ' : c);
        }
        l.set(line, b.toString());
        return withBody(join(l));
    }

    /// A copy with line `line` one level shallower (`delta` -1) or deeper (`delta` 1). The
    /// first line never goes deeper than level 0, and no line more than one level below the
    /// one above it.
    ///
    /// #### Parameters
    ///
    /// - `line`: the line
    ///
    /// - `delta`: -1 to promote, 1 to demote
    ///
    /// #### Returns
    ///
    /// the copy, or this when the line cannot move
    public DrawingGraphic withLevel(int line, int delta) {
        List<String> l = lines();
        if (line < 0 || line >= l.size()) {
            return this;
        }
        String s = l.get(line);
        int lv = level(s);
        int max = line == 0 ? 0 : level(l.get(line - 1)) + 1;
        int want = Math.max(0, Math.min(max, lv + delta));
        if (want == lv) {
            return this;
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < want; i++) {
            b.append('\t');
        }
        l.set(line, b.append(s.substring(lv)).toString());
        return withBody(join(l));
    }

    // ------------------------------------------------------------------ ink

    /// A copy with one more stroke.
    ///
    /// #### Parameters
    ///
    /// - `tool`: `PEN`, `PENCIL` or `HIGHLIGHTER`
    ///
    /// - `rgb`: its color
    ///
    /// - `width`: its width in points
    ///
    /// - `points`: x and y pairs, in points from the drawing's top left corner
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingGraphic withStroke(String tool, int rgb, float width, float[] points) {
        StringBuilder b = new StringBuilder(body);
        if (b.length() > 0) {
            b.append('\n');
        }
        b.append(PENCIL.equals(tool) || HIGHLIGHTER.equals(tool) ? tool : PEN).append(' ')
                .append(Rgb.hex(rgb)).append(' ').append(num(width));
        for (int i = 0; i + 1 < points.length; i += 2) {
            b.append(' ').append(num(points[i])).append(',').append(num(points[i + 1]));
        }
        return withBody(b.toString());
    }

    /// One ink stroke.
    public static final class InkStroke {
        /// The tool.
        public final String tool;
        /// Its color.
        public final int color;
        /// Its width in points.
        public final float width;
        /// Its x and y pairs.
        public final float[] points;

        InkStroke(String tool, int color, float width, float[] points) {
            this.tool = tool;
            this.color = color;
            this.width = width;
            this.points = points;
        }
    }

    /// The strokes of an ink drawing.
    ///
    /// #### Returns
    ///
    /// the strokes, in the order they were drawn
    public List<InkStroke> strokes() {
        List<InkStroke> out = new ArrayList<InkStroke>();
        for (String line : lines()) {
            List<String> t = tokens(line, ' ');
            if (t.size() < 3) {
                continue;
            }
            float[] pts = new float[(t.size() - 3) * 2];
            int n = 0;
            for (int i = 3; i < t.size(); i++) {
                String p = t.get(i);
                int comma = p.indexOf(',');
                if (comma > 0) {
                    pts[n++] = parse(p.substring(0, comma));
                    pts[n++] = parse(p.substring(comma + 1));
                }
            }
            float[] exact = new float[n];
            System.arraycopy(pts, 0, exact, 0, n);
            out.add(new InkStroke(t.get(0), DrawingShape.parseHex(t.get(1), 0), parse(t.get(2)),
                    exact));
        }
        return out;
    }

    private DrawingGraphic withStrokes(List<InkStroke> keep) {
        DrawingGraphic g = withBody("");
        for (InkStroke s : keep) {
            g = g.withStroke(s.tool, s.color, s.width, s.points);
        }
        return g;
    }

    /// A copy without every stroke that passes within `radius` of a point: the eraser.
    ///
    /// #### Parameters
    ///
    /// - `x`: the point, in points
    ///
    /// - `y`: the point, in points
    ///
    /// - `radius`: how near counts
    ///
    /// #### Returns
    ///
    /// the copy
    public DrawingGraphic erase(float x, float y, float radius) {
        List<InkStroke> keep = new ArrayList<InkStroke>();
        for (InkStroke s : strokes()) {
            boolean hit = false;
            for (int i = 0; i + 1 < s.points.length && !hit; i += 2) {
                float dx = s.points[i] - x;
                float dy = s.points[i + 1] - y;
                hit = dx * dx + dy * dy <= radius * radius;
            }
            if (!hit) {
                keep.add(s);
            }
        }
        return withStrokes(keep);
    }

    /// The strokes lying wholly inside a rectangle, the lasso's selection, or the strokes
    /// outside it when `inside` is false.
    ///
    /// #### Parameters
    ///
    /// - `x0`: the rectangle, in points
    ///
    /// - `y0`: the rectangle
    ///
    /// - `x1`: the rectangle
    ///
    /// - `y1`: the rectangle
    ///
    /// - `inside`: which side to keep
    ///
    /// #### Returns
    ///
    /// an ink drawing of those strokes
    public DrawingGraphic lasso(float x0, float y0, float x1, float y1, boolean inside) {
        List<InkStroke> keep = new ArrayList<InkStroke>();
        for (InkStroke s : strokes()) {
            boolean in = s.points.length > 0;
            for (int i = 0; i + 1 < s.points.length && in; i += 2) {
                in = s.points[i] >= Math.min(x0, x1) && s.points[i] <= Math.max(x0, x1)
                        && s.points[i + 1] >= Math.min(y0, y1) && s.points[i + 1] <= Math.max(y0, y1);
            }
            if (in == inside) {
                keep.add(s);
            }
        }
        return withStrokes(keep);
    }

    /// The total number of points in every stroke, the length of a replay.
    ///
    /// #### Returns
    ///
    /// the count
    public int pointCount() {
        int n = 0;
        for (InkStroke s : strokes()) {
            n += s.points.length / 2;
        }
        return n;
    }

    /// The drawing as it stood after its first `points` points: one frame of a replay.
    ///
    /// #### Parameters
    ///
    /// - `points`: how many points to keep
    ///
    /// #### Returns
    ///
    /// the partial drawing
    public DrawingGraphic replay(int points) {
        List<InkStroke> keep = new ArrayList<InkStroke>();
        int left = points;
        for (InkStroke s : strokes()) {
            if (left <= 0) {
                break;
            }
            int n = Math.min(left, s.points.length / 2);
            float[] part = new float[n * 2];
            System.arraycopy(s.points, 0, part, 0, n * 2);
            keep.add(new InkStroke(s.tool, s.color, s.width, part));
            left -= n;
        }
        return withStrokes(keep);
    }

    /// Recognizes a rough hand drawn stroke as a shape: a nearly straight stroke is a `line`,
    /// a closed stroke whose points hug its bounding box a `rect`, any other closed stroke an
    /// `ellipse`.
    ///
    /// #### Parameters
    ///
    /// - `points`: x and y pairs
    ///
    /// #### Returns
    ///
    /// a `ShapeGeometry` name, or null when the stroke is too short or open and curved
    public static String recognize(float[] points) {
        int n = points.length / 2;
        if (n < 2) {
            return null;
        }
        float[] b = bounds(points);
        float w = b[2] - b[0];
        float h = b[3] - b[1];
        float big = Math.max(w, h);
        if (big <= 0) {
            return null;
        }
        float dx = points[0] - points[n * 2 - 2];
        float dy = points[1] - points[n * 2 - 1];
        boolean closed = dx * dx + dy * dy <= 0.09f * (w * w + h * h);
        if (!closed) {
            return Math.min(w, h) <= 0.2f * big ? "line" : null;
        }
        if (Math.min(w, h) <= 0.1f * big) {
            return "line";
        }
        // the mean distance of a point from the nearest edge of the box, against its size
        float sum = 0;
        for (int i = 0; i < n; i++) {
            float x = points[i * 2];
            float y = points[i * 2 + 1];
            sum += Math.min(Math.min(x - b[0], b[2] - x), Math.min(y - b[1], b[3] - y));
        }
        return sum / n <= 0.025f * Math.min(w, h) ? "rect" : "ellipse";
    }

    /// The bounding box of points, as left, top, right, bottom.
    ///
    /// #### Parameters
    ///
    /// - `points`: x and y pairs
    ///
    /// #### Returns
    ///
    /// the box
    public static float[] bounds(float[] points) {
        float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        for (int i = 0; i + 1 < points.length; i += 2) {
            b[0] = Math.min(b[0], points[i]);
            b[1] = Math.min(b[1], points[i + 1]);
            b[2] = Math.max(b[2], points[i]);
            b[3] = Math.max(b[3], points[i + 1]);
        }
        return b;
    }

    // ------------------------------------------------------------------ chart data

    /// This chart in the vocabulary every office editor shares, drawn by the same
    /// `com.codename1.ui.chart.Chart` as a sheet's and a slide's charts.
    ///
    /// #### Returns
    ///
    /// the spec, or null when this is not a chart
    public ChartSpec toChartSpec() {
        if (!isChart()) {
            return null;
        }
        List<List<String>> t = table();
        List<String> head = t.isEmpty() ? new ArrayList<String>() : t.get(0);
        int series = Math.max(1, head.size() - 1);
        int cats = Math.max(0, t.size() - 1);
        String[] names = new String[series];
        for (int s = 0; s < series; s++) {
            names[s] = s + 1 < head.size() ? head.get(s + 1) : "Series " + (s + 1);
        }
        String[] labels = new String[cats];
        double[][] v = new double[series][cats];
        for (int c = 0; c < cats; c++) {
            List<String> row = t.get(c + 1);
            labels[c] = row.isEmpty() ? "" : row.get(0);
            for (int s = 0; s < series; s++) {
                v[s][c] = s + 1 < row.size() ? parse(row.get(s + 1)) : 0;
            }
        }
        int grouping = (flags & PERCENT_STACKED) != 0 ? ChartSpec.PERCENT_STACKED
                : (flags & STACKED) != 0 ? ChartSpec.STACKED : ChartSpec.STANDARD;
        return new ChartSpec(style).setData(labels, names, v).setTitle(title)
                .setLegend((flags & LEGEND) != 0).setDataLabels((flags & LABELS) != 0)
                .setGrouping(grouping)
                .setTrendline((flags >> TREND_SHIFT) & 3, (flags >> PERIOD_SHIFT) & 0xff)
                .setSecondaryAxis((flags & SECONDARY) != 0);
    }

    /// A chart graphic carrying a spec's kind, title, data and options: the inverse of
    /// `toChartSpec`, which is how a chart part read from a Word document becomes editable.
    ///
    /// #### Parameters
    ///
    /// - `spec`: the chart
    ///
    /// #### Returns
    ///
    /// the graphic
    public static DrawingGraphic fromChartSpec(ChartSpec spec) {
        StringBuilder b = new StringBuilder();
        String[] names = spec.getSeriesNames();
        String[] cats = spec.getCategories();
        double[][] v = spec.getValues();
        int n = names == null ? 0 : names.length;
        for (int s = 0; s < n; s++) {
            b.append('\t').append(names[s] == null ? "" : names[s]);
        }
        int count = cats == null ? 0 : cats.length;
        for (int c = 0; c < count; c++) {
            b.append('\n').append(cats[c] == null ? "" : cats[c]);
            for (int s = 0; s < n; s++) {
                b.append('\t');
                if (v != null && s < v.length && v[s] != null && c < v[s].length) {
                    double d = v[s][c];
                    b.append(d == Math.floor(d) && Math.abs(d) < 1e15 ? String.valueOf((long) d)
                            : String.valueOf(d));
                }
            }
        }
        return chart(spec.getKind(), spec.getTitle(), b.toString(), flagsOf(spec));
    }

    /// The chart flags that carry a spec's options.
    ///
    /// #### Parameters
    ///
    /// - `spec`: the options
    ///
    /// #### Returns
    ///
    /// the flags to build a chart with
    public static int flagsOf(ChartSpec spec) {
        int f = (spec.isLegend() ? LEGEND : 0) | (spec.isDataLabels() ? LABELS : 0);
        f |= spec.getGrouping() == ChartSpec.STACKED ? STACKED
                : spec.getGrouping() == ChartSpec.PERCENT_STACKED ? PERCENT_STACKED : 0;
        f |= (spec.getTrendline() & 3) << TREND_SHIFT;
        // the period means something only to a moving average, and is what the editor writes
        // there alone: a spec always carries one (2 by default), so writing it for every
        // trendline made a chart read back from DOCX unequal to the one written
        if (spec.getTrendline() == ChartSpec.TREND_MOVING_AVERAGE) {
            f |= Math.min(0xff, spec.getTrendPeriod()) << PERIOD_SHIFT;
        }
        // only a combo chart has a second value axis, and only a combo writes one to a chart
        // part; kept for another kind, the flag made its DOCX read back unequal
        if (spec.isSecondaryAxis() && ChartSpec.COMBO.equals(spec.getKind())) {
            f |= SECONDARY;
        }
        return f;
    }

    /// The chart table as rows of cells.
    ///
    /// #### Returns
    ///
    /// the rows, the first naming the series
    public List<List<String>> table() {
        List<List<String>> out = new ArrayList<List<String>>();
        for (String line : lines()) {
            out.add(tokensKeepEmpty(line, '\t'));
        }
        return out;
    }

    private static List<String> tokens(String s, char sep) {
        List<String> out = new ArrayList<String>();
        for (String t : tokensKeepEmpty(s, sep)) {
            if (t.length() > 0) {
                out.add(t);
            }
        }
        return out;
    }

    private static List<String> tokensKeepEmpty(String s, char sep) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        while (true) {
            int i = s.indexOf(sep, start);
            out.add(i < 0 ? s.substring(start) : s.substring(start, i));
            if (i < 0) {
                return out;
            }
            start = i + 1;
        }
    }

    private static float parse(String s) {
        try {
            float f = Float.parseFloat(s.trim());
            return Float.isNaN(f) || Float.isInfinite(f) ? 0 : f;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static String num(float f) {
        int r = Math.round(f * 10);
        if (r % 10 == 0) {
            return String.valueOf(r / 10);
        }
        return (r < 0 ? "-" : "") + Math.abs(r) / 10 + "." + Math.abs(r) % 10;
    }

    // ------------------------------------------------------------------ storage

    /// The source as one line, safe in any attribute: `kind|style|color|flags|title|body`,
    /// with backslash, bar, tab and newline escaped.
    ///
    /// #### Returns
    ///
    /// the encoded source
    public String encode() {
        return kind + "|" + style + "|" + color + "|" + flags + "|" + escape(title) + "|"
                + escape(body);
    }

    /// Reads `encode`'s output.
    ///
    /// #### Parameters
    ///
    /// - `s`: the encoded source
    ///
    /// #### Returns
    ///
    /// the source, or null when `s` is not one
    public static DrawingGraphic decode(String s) {
        if (s == null) {
            return null;
        }
        List<String> f = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char e = s.charAt(++i);
                cur.append(e == 'n' ? '\n' : e == 't' ? '\t' : e);
            } else if (c == '|') {
                f.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        f.add(cur.toString());
        if (f.size() != 6 || !(SMART_ART.equals(f.get(0)) || CHART.equals(f.get(0))
                || INK.equals(f.get(0)) || GROUP.equals(f.get(0)))) {
            return null;
        }
        try {
            return new DrawingGraphic(f.get(0), f.get(1), Integer.parseInt(f.get(2)),
                    Integer.parseInt(f.get(3)), f.get(4), f.get(5));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String escape(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' || c == '|') {
                b.append('\\').append(c);
            } else if (c == '\n') {
                b.append("\\n");
            } else if (c == '\t') {
                b.append("\\t");
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    /// Plain text of the drawing for a reader that cannot draw it: the outline, the table or
    /// nothing.
    String plainText() {
        if (isGroup()) {
            StringBuilder b = new StringBuilder();
            for (DrawingShape s : members()) {
                if (s.text.length() > 0) {
                    b.append(b.length() > 0 ? "\n" : "").append(s.text);
                }
            }
            return b.toString();
        }
        return isInk() ? "" : (title.length() > 0 ? title + "\n" : "") + body;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof DrawingGraphic && encode().equals(((DrawingGraphic) o).encode());
    }

    @Override
    public int hashCode() {
        return encode().hashCode();
    }

    // ------------------------------------------------------------------ marks

    /// One thing to paint: a path filled and or stroked, and optional text centered in a box.
    static final class Mark {
        GeneralPath path;
        int fill = -1;
        int line = -1;
        float lineWidth;
        float alpha = 1;
        String text;
        float tx;
        float ty;
        float tw;
        float th;
        float textSize;
        int textColor;
    }

    /// The marks that paint this source into a `w` by `h` box. `scale` converts points to the
    /// box's units.
    List<Mark> marks(float w, float h, float scale) {
        List<Mark> out = new ArrayList<Mark>();
        if (isInk()) {
            for (InkStroke s : strokes()) {
                Mark m = new Mark();
                m.path = new GeneralPath();
                for (int i = 0; i + 1 < s.points.length; i += 2) {
                    if (i == 0) {
                        m.path.moveTo(s.points[0] * scale, s.points[1] * scale);
                    } else {
                        m.path.lineTo(s.points[i] * scale, s.points[i + 1] * scale);
                    }
                }
                m.line = s.color;
                m.lineWidth = Math.max(0.5f, s.width) * scale;
                m.alpha = HIGHLIGHTER.equals(s.tool) ? 0.4f : PENCIL.equals(s.tool) ? 0.75f : 1;
                out.add(m);
            }
        } else if (isChart()) {
            chartMarks(out, w, h, scale);
        } else if (isGroup()) {
            groupMarks(out, scale);
        } else {
            smartArtMarks(out, w, h, scale);
        }
        return out;
    }

    private int colorOf(int i) {
        int[] set = COLOR_SETS[color];
        return set[i % set.length];
    }

    private static GeneralPath rect(float x, float y, float w, float h) {
        GeneralPath p = new GeneralPath();
        p.moveTo(x, y);
        p.lineTo(x + w, y);
        p.lineTo(x + w, y + h);
        p.lineTo(x, y + h);
        p.closePath();
        return p;
    }

    private static GeneralPath ellipse(float x, float y, float w, float h) {
        float k = 0.5523f;
        float cx = x + w / 2;
        float cy = y + h / 2;
        float rx = w / 2;
        float ry = h / 2;
        GeneralPath p = new GeneralPath();
        p.moveTo(cx + rx, cy);
        p.curveTo(cx + rx, cy + k * ry, cx + k * rx, cy + ry, cx, cy + ry);
        p.curveTo(cx - k * rx, cy + ry, cx - rx, cy + k * ry, cx - rx, cy);
        p.curveTo(cx - rx, cy - k * ry, cx - k * rx, cy - ry, cx, cy - ry);
        p.curveTo(cx + k * rx, cy - ry, cx + rx, cy - k * ry, cx + rx, cy);
        p.closePath();
        return p;
    }

    private static GeneralPath poly(float[] xy) {
        GeneralPath p = new GeneralPath();
        p.moveTo(xy[0], xy[1]);
        for (int i = 2; i + 1 < xy.length; i += 2) {
            p.lineTo(xy[i], xy[i + 1]);
        }
        p.closePath();
        return p;
    }

    /// The `{minX, minY, maxX, maxY}` of every point of `p`, control points included.
    static float[] pathBounds(GeneralPath p) {
        float[] r = {Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        PathIterator it = p.getPathIterator();
        float[] c = new float[6];
        while (!it.isDone()) {
            int seg = it.currentSegment(c);
            int pts = seg == PathIterator.SEG_CUBICTO ? 3 : seg == PathIterator.SEG_QUADTO ? 2
                    : seg == PathIterator.SEG_CLOSE ? 0 : 1;
            for (int i = 0; i < pts; i++) {
                r[0] = Math.min(r[0], c[i * 2]);
                r[1] = Math.min(r[1], c[i * 2 + 1]);
                r[2] = Math.max(r[2], c[i * 2]);
                r[3] = Math.max(r[3], c[i * 2 + 1]);
            }
            it.next();
        }
        if (r[0] > r[2]) {
            return new float[4];
        }
        return r;
    }

    /// `p` as SVG path data relative to `(x, y)`, in hundredths of a point, for ODF's
    /// `svg:d`.
    static String svgPath(GeneralPath p, float x, float y) {
        StringBuilder b = new StringBuilder();
        PathIterator it = p.getPathIterator();
        float[] c = new float[6];
        while (!it.isDone()) {
            int seg = it.currentSegment(c);
            if (seg == PathIterator.SEG_CLOSE) {
                b.append("Z ");
            } else {
                b.append(seg == PathIterator.SEG_MOVETO ? "M" : seg == PathIterator.SEG_LINETO ? "L"
                        : seg == PathIterator.SEG_CUBICTO ? "C" : "Q");
                int pts = seg == PathIterator.SEG_CUBICTO ? 3 : seg == PathIterator.SEG_QUADTO ? 2 : 1;
                for (int i = 0; i < pts; i++) {
                    b.append(Math.round((c[i * 2] - x) * 100)).append(' ')
                            .append(Math.round((c[i * 2 + 1] - y) * 100)).append(' ');
                }
            }
            it.next();
        }
        return b.toString().trim();
    }

    private static Mark shape(List<Mark> out, GeneralPath p, int fill, int line, float width) {
        Mark m = new Mark();
        m.path = p;
        m.fill = fill;
        m.line = line;
        m.lineWidth = width;
        out.add(m);
        return m;
    }

    private static void text(List<Mark> out, String s, float x, float y, float w, float h,
            float size, int rgb) {
        Mark m = new Mark();
        m.text = s;
        m.tx = x;
        m.ty = y;
        m.tw = w;
        m.th = h;
        m.textSize = size;
        m.textColor = rgb;
        out.add(m);
    }

    private static final class Item {
        final int level;
        final String text;
        final List<Item> children = new ArrayList<Item>();

        Item(int level, String text) {
            this.level = level;
            this.text = text;
        }

        String label() {
            StringBuilder b = new StringBuilder(text);
            for (Item c : children) {
                b.append('\n').append(c.text);
            }
            return b.toString();
        }
    }

    private List<Item> items() {
        List<Item> all = new ArrayList<Item>();
        for (String line : lines()) {
            int lv = level(line);
            String t = line.substring(lv).trim();
            if (t.length() > 0) {
                all.add(new Item(lv, t));
            }
        }
        return all;
    }

    private List<Item> topItems(List<Item> all) {
        List<Item> top = new ArrayList<Item>();
        for (Item it : all) {
            if (it.level == 0 || top.isEmpty()) {
                top.add(it);
            } else {
                top.get(top.size() - 1).children.add(it);
            }
        }
        return top;
    }

    private void smartArtMarks(List<Mark> out, float w, float h, float scale) {
        List<Item> all = items();
        if (all.isEmpty()) {
            return;
        }
        float line = 0.75f * scale;
        if ("hierarchy".equals(style)) {
            int depth = 0;
            for (Item it : all) {
                depth = Math.max(depth, Math.min(it.level, 3));
            }
            float rowH = h / (depth + 1);
            float bh = rowH * 0.6f;
            List<float[]> placed = new ArrayList<float[]>();
            for (int lv = 0; lv <= depth; lv++) {
                int count = 0;
                for (Item it : all) {
                    if (Math.min(it.level, 3) == lv) {
                        count++;
                    }
                }
                int k = 0;
                float slot = w / count;
                for (int i = 0; i < all.size(); i++) {
                    Item it = all.get(i);
                    if (Math.min(it.level, 3) != lv) {
                        continue;
                    }
                    float bw = Math.min(slot * 0.85f, 120 * scale);
                    float x = slot * k + (slot - bw) / 2;
                    float y = rowH * lv + (rowH - bh) / 2;
                    placed.add(new float[] {i, x, y, bw});
                    k++;
                }
            }
            for (float[] pl : placed) {
                int i = (int) pl[0];
                for (int j = i - 1; j >= 0; j--) {
                    if (all.get(j).level < all.get(i).level) {
                        float[] par = find(placed, j);
                        GeneralPath c = new GeneralPath();
                        c.moveTo(par[1] + par[3] / 2, par[2] + bh);
                        c.lineTo(pl[1] + pl[3] / 2, pl[2]);
                        shape(out, c, -1, 0x7f7f7f, line);
                        break;
                    }
                }
            }
            for (float[] pl : placed) {
                int i = (int) pl[0];
                box(out, all.get(i).text, pl[1], pl[2], pl[3], bh, colorOf(i), scale, false);
            }
            return;
        }
        List<Item> top = topItems(all);
        int n = top.size();
        if ("process".equals(style)) {
            float bw = w / (n + (n - 1) * 0.35f);
            float gap = bw * 0.35f;
            float bh = Math.min(h, bw * 0.75f);
            float y = (h - bh) / 2;
            for (int i = 0; i < n; i++) {
                float x = i * (bw + gap);
                box(out, top.get(i).label(), x, y, bw, bh, colorOf(i), scale, false);
                if (i + 1 < n) {
                    float ax = x + bw + gap * 0.2f;
                    float aw = gap * 0.6f;
                    shape(out, poly(new float[] {ax, h / 2 - aw / 2, ax + aw, h / 2, ax,
                            h / 2 + aw / 2}), 0xa5a5a5, -1, 0);
                }
            }
        } else if ("cycle".equals(style)) {
            float r = Math.min(w, h) / 2;
            float bs = Math.min(r * 0.9f, (float) (2 * Math.PI * r / Math.max(3, n)) * 0.55f);
            float cx = w / 2;
            float cy = h / 2;
            float orbit = r - bs / 2;
            shape(out, ellipse(cx - orbit, cy - orbit, orbit * 2, orbit * 2), -1, 0xa5a5a5,
                    1.5f * scale);
            for (int i = 0; i < n; i++) {
                double a = -Math.PI / 2 + 2 * Math.PI * i / n;
                float x = cx + (float) Math.cos(a) * orbit - bs / 2;
                float y = cy + (float) Math.sin(a) * orbit - bs / 2;
                box(out, top.get(i).label(), x, y, bs, bs, colorOf(i), scale, true);
            }
        } else if ("pyramid".equals(style)) {
            float lh = h / n;
            for (int i = 0; i < n; i++) {
                float topW = w * i / n;
                float botW = w * (i + 1) / n;
                float y = lh * i;
                shape(out, poly(new float[] {(w - topW) / 2, y, (w + topW) / 2, y,
                        (w + botW) / 2, y + lh, (w - botW) / 2, y + lh}), colorOf(i), 0xffffff, line);

                float tw = (topW + botW) / 2;
                text(out, top.get(i).label(), (w - tw) / 2, y, tw, lh, size(lh, scale),
                        0xffffff);
            }
        } else {
            float rowH = h / n;
            for (int i = 0; i < n; i++) {
                box(out, top.get(i).label(), 0, rowH * i + rowH * 0.06f, w, rowH * 0.88f,
                        colorOf(i), scale, false);
            }
        }
    }

    private static float[] find(List<float[]> placed, int index) {
        for (float[] p : placed) {
            if ((int) p[0] == index) {
                return p;
            }
        }
        return placed.get(0);
    }

    private static float size(float boxH, float scale) {
        return Math.max(4 * scale, Math.min(14 * scale, boxH * 0.28f));
    }

    private static void box(List<Mark> out, String label, float x, float y, float w, float h,
            int rgb, float scale, boolean round) {
        shape(out, round ? ellipse(x, y, w, h) : rect(x, y, w, h), rgb, 0xffffff, 0.75f * scale);
        text(out, label, x, y, w, h, size(h, scale), 0xffffff);
    }

    private void chartMarks(List<Mark> out, float w, float h, float scale) {
        List<List<String>> t = table();
        if (t.size() < 2) {
            return;
        }
        List<String> head = t.get(0);
        int series = Math.max(1, head.size() - 1);
        int cats = t.size() - 1;
        float[][] v = new float[cats][series];
        float max = 0;
        float min = 0;
        for (int c = 0; c < cats; c++) {
            List<String> row = t.get(c + 1);
            for (int s = 0; s < series; s++) {
                v[c][s] = s + 1 < row.size() ? parse(row.get(s + 1)) : 0;
                max = Math.max(max, v[c][s]);
                min = Math.min(min, v[c][s]);
            }
        }
        float small = 9 * scale;
        float top = 0;
        if (title.length() > 0) {
            text(out, title, 0, 0, w, 20 * scale, 12 * scale, 0x404040);
            top = 22 * scale;
        }
        float bottom = h;
        boolean pie = "pie".equals(style);
        if ((flags & LEGEND) != 0) {
            int n = pie ? cats : series;
            float slot = w / n;
            bottom = h - 16 * scale;
            for (int i = 0; i < n; i++) {
                float x = slot * i;
                shape(out, rect(x + 4 * scale, bottom + 4 * scale, 8 * scale, 8 * scale),
                        colorOf2(i), -1, 0);
                text(out, pie ? cell(t, i + 1, 0) : cell(t, 0, i + 1), x + 14 * scale, bottom,
                        slot - 16 * scale, 16 * scale, small, 0x404040);
            }
        }
        if (pie) {
            float total = 0;
            for (int c = 0; c < cats; c++) {
                total += Math.max(0, v[c][0]);
            }
            float d = Math.min(w, bottom - top) * 0.9f;
            float cx = w / 2;
            float cy = top + (bottom - top) / 2;
            double a = -Math.PI / 2;
            for (int c = 0; c < cats && total > 0; c++) {
                double sweep = 2 * Math.PI * Math.max(0, v[c][0]) / total;
                int steps = Math.max(2, (int) (sweep * 12));
                float[] xy = new float[(steps + 2) * 2];
                xy[0] = cx;
                xy[1] = cy;
                for (int k = 0; k <= steps; k++) {
                    double b = a + sweep * k / steps;
                    xy[2 + k * 2] = cx + (float) Math.cos(b) * d / 2;
                    xy[3 + k * 2] = cy + (float) Math.sin(b) * d / 2;
                }
                shape(out, poly(xy), colorOf2(c), 0xffffff, scale);
                if ((flags & LABELS) != 0) {
                    double mid = a + sweep / 2;
                    float lx = cx + (float) Math.cos(mid) * d / 3;
                    float ly = cy + (float) Math.sin(mid) * d / 3;
                    text(out, num(v[c][0]), lx - 20 * scale, ly - 8 * scale, 40 * scale,
                            16 * scale, small, 0xffffff);
                }
                a += sweep;
            }
            return;
        }
        boolean bar = "bar".equals(style);
        float left = bar ? 40 * scale : 8 * scale;
        float plotBottom = bottom - (bar ? 4 * scale : 16 * scale);
        float pw = w - left - 4 * scale;
        float ph = plotBottom - top - 4 * scale;
        float py = top + 4 * scale;
        float range = max - min <= 0 ? 1 : max - min;
        GeneralPath axis = new GeneralPath();
        axis.moveTo(left, py);
        axis.lineTo(left, plotBottom);
        axis.lineTo(left + pw, plotBottom);
        shape(out, axis, -1, 0x7f7f7f, 0.75f * scale);
        for (int c = 0; c < cats; c++) {
            String label = cell(t, c + 1, 0);
            if (bar) {
                float slot = ph / cats;
                text(out, label, 0, py + slot * c, left - 2 * scale, slot, small, 0x404040);
                for (int s = 0; s < series; s++) {
                    float bh = slot * 0.8f / series;
                    float y = py + slot * c + slot * 0.1f + bh * s;
                    float x0 = left + (0 - min) / range * pw;
                    float x1 = left + (v[c][s] - min) / range * pw;
                    shape(out, rect(Math.min(x0, x1), y, Math.abs(x1 - x0), bh), colorOf2(s), -1, 0);
                    if ((flags & LABELS) != 0) {
                        text(out, num(v[c][s]), Math.max(x0, x1), y, 30 * scale, bh, small, 0x404040);
                    }
                }
            } else {
                float slot = pw / cats;
                text(out, label, left + slot * c, plotBottom, slot, 16 * scale, small, 0x404040);
            }
        }
        if (bar) {
            return;
        }
        float slot = pw / cats;
        for (int s = 0; s < series; s++) {
            GeneralPath ln = new GeneralPath();
            for (int c = 0; c < cats; c++) {
                float y0 = py + ph - (0 - min) / range * ph;
                float y1 = py + ph - (v[c][s] - min) / range * ph;
                if ("line".equals(style)) {
                    float x = left + slot * c + slot / 2;
                    if (c == 0) {
                        ln.moveTo(x, y1);
                    } else {
                        ln.lineTo(x, y1);
                    }
                    shape(out, ellipse(x - 2.5f * scale, y1 - 2.5f * scale, 5 * scale, 5 * scale),
                            colorOf2(s), -1, 0);
                } else {
                    float bw = slot * 0.8f / series;
                    float x = left + slot * c + slot * 0.1f + bw * s;
                    shape(out, rect(x, Math.min(y0, y1), bw, Math.abs(y1 - y0)), colorOf2(s), -1, 0);
                }
                if ((flags & LABELS) != 0) {
                    float x = left + slot * c + slot * 0.1f + slot * 0.8f / series * s;
                    text(out, num(v[c][s]), x, y1 - 14 * scale, slot * 0.8f / series, 12 * scale,
                            small, 0x404040);
                }
            }
            if ("line".equals(style)) {
                shape(out, ln, -1, colorOf2(s), 2 * scale);
            }
        }
    }

    private static int colorOf2(int i) {
        int[] set = COLOR_SETS[1];
        return set[i % set.length];
    }

    private static String cell(List<List<String>> t, int row, int col) {
        List<String> r = t.get(row);
        return col < r.size() ? r.get(col) : "";
    }
}
