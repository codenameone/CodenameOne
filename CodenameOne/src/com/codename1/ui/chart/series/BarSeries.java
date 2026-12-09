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
package com.codename1.ui.chart.series;

import com.codename1.ui.Graphics;
import com.codename1.ui.chart.ChartContext;
import com.codename1.ui.chart.ChartPoint;
import com.codename1.ui.chart.Series;
import com.codename1.ui.chart.layout.LabelLayout;

import java.util.List;

/// Vertical columns, or horizontal bars when the chart is rotated. Several bar series side
/// by side form groups; bar series sharing a stack group stack instead.
///
/// ![Grouped bars](https://www.codenameone.com/developer-guide/img/generated/chart-grouped-bars.png)
/// ![Stacked bars](https://www.codenameone.com/developer-guide/img/generated/chart-stacked-bars.png)
/// ![Horizontal bars](https://www.codenameone.com/developer-guide/img/generated/chart-horizontal-bars.png)
public class BarSeries extends XYSeries {
    private float barFraction = 0.75f;

    /// Value labels inside stacked bars and past the end of other bars, the default.
    public static final int LABELS_AUTO = 0;
    /// Value labels centered inside each bar that is large enough to hold one.
    public static final int LABELS_INSIDE = 1;
    /// Value labels past the end of each bar.
    public static final int LABELS_OUTSIDE = 2;

    private int labelPosition = LABELS_AUTO;

    private int gradientColor = -1;
    private float cornerMm = 0.6f;

    /// Creates an empty bar series.
    ///
    /// #### Parameters
    ///
    /// - `name`: the legend name
    public BarSeries(String name) {
        super(name);
    }

    /// Creates a bar series that keeps extra values per bar, for range and waterfall bars.
    ///
    /// #### Parameters
    ///
    /// - `name`: the series name
    ///
    /// - `auxChannels`: number of extra values per bar
    protected BarSeries(String name, int auxChannels) {
        super(name, auxChannels);
    }

    /// The share of each category band the bar group fills, 0.1 to 1.
    public BarSeries setBarFraction(float f) {
        barFraction = Math.max(0.1f, Math.min(1, f));
        repaintChart();
        return this;
    }

    /// Where value labels go when `setShowValues` is on.
    ///
    /// #### Parameters
    ///
    /// - `position`: `LABELS_AUTO`, `LABELS_INSIDE` or `LABELS_OUTSIDE`
    ///
    /// #### Returns
    ///
    /// this series
    public BarSeries setLabelPosition(int position) {
        labelPosition = position == LABELS_INSIDE || position == LABELS_OUTSIDE ? position
                : LABELS_AUTO;
        repaintChart();
        return this;
    }

    /// Fills each square bar with a linear gradient from its own color to `rgb`: top to
    /// bottom for columns, left to right for horizontal bars.
    ///
    /// #### Parameters
    ///
    /// - `rgb`: the gradient's end color as 0xRRGGBB, or -1 for a flat fill
    ///
    /// #### Returns
    ///
    /// this series
    public BarSeries setGradientColor(int rgb) {
        gradientColor = rgb < 0 ? -1 : rgb & 0xffffff;
        repaintChart();
        return this;
    }

    /// The gradient's end color as 0xRRGGBB, or -1 for a flat fill.
    public int getGradientColor() {
        return gradientColor;
    }

    /// Where value labels go: `LABELS_AUTO`, `LABELS_INSIDE` or `LABELS_OUTSIDE`.
    public int getLabelPosition() {
        return labelPosition;
    }

    /// The radius of the bar's outer corners in millimetres; 0 for square bars.
    public BarSeries setCornerRadius(float mm) {
        cornerMm = mm;
        repaintChart();
        return this;
    }

    @Override
    protected boolean consumesStackBase() {
        return true;
    }

    @Override
    public double[] getYBounds() {
        double[] b = super.getYBounds();
        if (b == null) {
            return null;
        }
        // bars grow from zero, so zero must be visible
        return new double[]{Math.min(0, b[0]), Math.max(0, b[1])};
    }

    @Override
    public double[] getXBounds() {
        double[] b = super.getXBounds();
        if (b == null) {
            return null;
        }
        double half = getMinXSpacing() / 2;
        return new double[]{b[0] - half, b[1] + half};
    }

    // scratch for one paint or hit test pass on the EDT, so neither allocates per bar or per frame
    private final float[] slotBuf = new float[3];
    private final float[] rectBuf = new float[4];

    /// `{start, width, total}`: this series' place among the side by side bar groups, in
    /// slot weights. Every series weighs its visibility fraction (a stack group the largest of its
    /// members'), so a series fading in or out narrows its slot smoothly, and every series of the
    /// chart computes the same layout during the fade. Written into a reused buffer.
    private float[] slot() {
        List<Series> all = getChart().getSeries();
        int n = all.size();
        float total = 0;
        float start = 0;
        float mineW = -1;
        for (int k = 0; k < n; k++) {
            if (!counts(all.get(k)) || keyedEarlier(all, k)) {
                continue;
            }
            // the weight of this group: the largest visibility of its members
            Object key = key(all.get(k));
            float w = 0;
            boolean holdsMe = false;
            for (int j = k; j < n; j++) {
                Series o = all.get(j);
                if (counts(o) && key.equals(key(o))) {
                    w = Math.max(w, Math.max(0, ((BarSeries) o).getVisibilityFraction()));
                    holdsMe |= o == this; //NOPMD CompareObjectsWithEquals - identity of the same instance is intended
                }
            }
            if (holdsMe) {
                start = total;
                mineW = w;
            }
            total += w;
        }
        float[] out = slotBuf;
        if (mineW < 0 || !(total > 0)) { //NOPMD LogicInversion - also rejects NaN
            out[0] = 0;
            out[1] = 1;
            out[2] = 1;
        } else {
            out[0] = start;
            out[1] = mineW;
            out[2] = total;
        }
        return out;
    }

    private boolean counts(Series s) {
        if (!(s instanceof BarSeries)) {
            return false;
        }
        return s == this || ((BarSeries) s).getVisibilityFraction() > 0; //NOPMD CompareObjectsWithEquals - identity of the same instance is intended
    }

    private static Object key(Series s) {
        String g = ((BarSeries) s).getStackGroup();
        return g == null ? s : g;
    }

    private boolean keyedEarlier(List<Series> all, int k) {
        Object key = key(all.get(k));
        for (int j = 0; j < k; j++) {
            if (counts(all.get(j)) && key.equals(key(all.get(j)))) {
                return true;
            }
        }
        return false;
    }

    /// The width in pixels of one category band, shared by every bar series of the chart so
    /// grouped bars line up: the closest x spacing of any bar series that is painted. When no
    /// bar series has two distinct x values (a single bar, which on a time axis would be one
    /// millisecond wide) the band is a fifth of the plot instead.
    ///
    /// A series fading in or out narrows the band in proportion to its visibility, so the
    /// bars change width smoothly rather than snapping when its fraction reaches zero.
    private float bandPixels(ChartContext ctx) {
        double m = Double.MAX_VALUE;
        List<Series> all = getChart().getSeries();
        for (Series s : all) {
            if (counts(s) && fullyVisible(s)) {
                double d = spacing(s);
                if (d > 0 && d < m) {
                    m = d;
                }
            }
        }
        float span = ctx.isRotated() ? ctx.getPlotHeight() : ctx.getPlotWidth();
        float px = m == Double.MAX_VALUE ? span / 5f : Math.abs(ctx.xLength(m));
        for (Series s : all) {
            if (counts(s) && !fullyVisible(s)) {
                double d = spacing(s);
                if (d > 0) {
                    float dpx = Math.abs(ctx.xLength(d));
                    if (dpx < px) {
                        px += (dpx - px) * ((BarSeries) s).getVisibilityFraction();
                    }
                }
            }
        }
        return px;
    }

    private boolean fullyVisible(Series s) {
        // no shortcut for this series: every bar series must compute the identical band,
        // or a fading series lays its slot out on a different width than the others
        return ((BarSeries) s).getVisibilityFraction() >= 1;
    }

    private static double spacing(Series s) {
        BarSeries bs = (BarSeries) s;
        return bs.size() > 1 ? bs.getMinXSpacing() : 0;
    }

    // the extent of bar i across its band (x when upright, y when rotated): out[0] start, out[1] end
    final void bandSpan(ChartContext ctx, int i, float[] out) {
        float[] b = barRect(ctx, i, 0, 0, slot(), bandPixels(ctx));
        boolean rot = ctx.isRotated();
        out[0] = rot ? b[1] : b[0];
        out[1] = out[0] + (rot ? b[3] : b[2]);
    }

    private float[] barRect(ChartContext ctx, int i, double base, double v, float[] slot, float bandPx) {
        // one slot is the closest spacing of the data: a category band, a day on a time axis
        float band = bandPx * barFraction;
        float each = band * slot[1] / slot[2];
        float offset = -band / 2 + band * slot[0] / slot[2];
        float inset = slot[1] < slot[2] ? Math.max(0, Math.min(each * 0.08f, ctx.mm(0.4f))) : 0;
        float[] out = rectBuf;
        if (ctx.isRotated()) {
            float cy = ctx.screenY(this, xs[i], 0);
            float x0 = ctx.screenX(this, xs[i], base);
            float x1 = ctx.screenX(this, xs[i], base + v);
            out[0] = Math.min(x0, x1);
            out[1] = cy + offset + inset;
            out[2] = Math.abs(x1 - x0);
            out[3] = each - 2 * inset;
            return out;
        }
        float cx = ctx.screenX(this, xs[i], 0);
        float y0 = ctx.screenY(this, xs[i], base);
        float y1 = ctx.screenY(this, xs[i], base + v);
        out[0] = cx + offset + inset;
        out[1] = Math.min(y0, y1);
        out[2] = each - 2 * inset;
        out[3] = Math.abs(y1 - y0);
        return out;
    }

    @Override
    public void paint(ChartContext ctx) {
        int[] r = visibleRange(ctx);
        Graphics g = ctx.getGraphics();
        int alpha = g.getAlpha();
        g.setAlpha((int) (alpha * getVisibilityFraction()));
        float[] slot = slot();
        float bandPx = bandPixels(ctx);
        int radius = ctx.mm(cornerMm);
        boolean top = getStackGroup() == null || isTopOfStack();
        for (int i = r[0]; i <= r[1]; i++) {
            double v = animatedY(ctx, i);
            if (isGap(v) || isGap(xs[i])) {
                continue;
            }
            float[] b = barRect(ctx, i, animatedBase(ctx, i), v, slot, bandPx);
            int x = Math.round(b[0]);
            int y = Math.round(b[1]);
            int w = Math.max(1, Math.round(b[2]));
            int h = Math.round(b[3]);
            if (h <= 0 && !ctx.isRotated() || w <= 0) {
                continue;
            }
            g.setColor(colorAt(ctx, i));
            int rr = top ? Math.min(radius, Math.min(w, Math.max(h, 1)) / 2) : 0;
            if (rr > 1) {
                // round only the outer end: paint a rounded rect and square off the base half
                g.fillRoundRect(x, y, w, Math.max(h, 1), rr * 2, rr * 2);
                if (ctx.isRotated()) {
                    boolean neg = v < 0;
                    g.fillRect(neg ? x + w - rr : x, y, rr, Math.max(h, 1));
                } else {
                    boolean neg = v < 0;
                    g.fillRect(x, neg ? y : y + h - rr, w, rr);
                }
            } else if (gradientColor >= 0 && w > 1 && h > 1) {
                g.fillLinearGradient(colorAt(ctx, i), gradientColor, x, y, w, h,
                        ctx.isRotated());
            } else {
                g.fillRect(x, y, w, Math.max(h, 1));
            }
        }
        if (isShowValues()) {
            paintLabels(ctx, r, slot, bandPx);
        }
        g.setAlpha(alpha);
    }

    private boolean isTopOfStack() {
        List<Series> all = getChart().getSeries();
        boolean after = false;
        for (Series s : all) {
            if (s == this) { //NOPMD CompareObjectsWithEquals - identity of the same instance is intended
                after = true;
                continue;
            }
            if (after && counts(s) && getStackGroup().equals(((BarSeries) s).getStackGroup())) {
                return false;
            }
        }
        return true;
    }

    private void paintLabels(ChartContext ctx, int[] r, float[] slot, float bandPx) {
        Graphics g = ctx.getGraphics();
        g.setFont(ctx.getFont());
        int fh = ctx.getFont().getHeight();
        LabelLayout ll = ctx.getLabels();
        int pad = ctx.mm(0.8f);
        for (int i = r[0]; i <= r[1]; i++) {
            double v = getY(i);
            if (isGap(v) || isGap(xs[i])) {
                continue;
            }
            float[] b = barRect(ctx, i, animatedBase(ctx, i), animatedY(ctx, i), slot, bandPx);
            String s = formatLabel(ctx, i, v);
            int w = ctx.getFont().stringWidth(s);
            int x;
            int y;
            boolean inside;
            if (ctx.isRotated()) {
                inside = labelPosition == LABELS_INSIDE
                        || labelPosition == LABELS_AUTO && getStackGroup() != null;
                x = inside ? (int) (b[0] + (b[2] - w) / 2) : (v < 0 ? (int) b[0] - pad - w : (int) (b[0] + b[2]) + pad);
                y = (int) (b[1] + (b[3] - fh) / 2);
            } else {
                inside = labelPosition == LABELS_INSIDE
                        || labelPosition == LABELS_AUTO && getStackGroup() != null;
                x = (int) (b[0] + (b[2] - w) / 2);
                y = inside ? (int) (b[1] + (b[3] - fh) / 2) : (v < 0 ? (int) (b[1] + b[3]) + pad : (int) b[1] - pad - fh);
            }
            if (inside && (ctx.isRotated() ? b[2] < w + pad : b[3] < fh + pad)) {
                continue;
            }
            if (ll.placeAt(x, y, w, fh)) {
                g.setColor(inside ? contrast(colorAt(ctx, i)) : ctx.getTheme().getTextColor());
                g.drawString(s, x, y);
            }
        }
    }

    /// The value label drawn on bar `i`; its formatted value unless a subclass adds to it.
    ///
    /// #### Parameters
    ///
    /// - `ctx`: the paint context
    ///
    /// - `i`: the bar index
    ///
    /// - `value`: the bar's value
    ///
    /// #### Returns
    ///
    /// the label text
    protected String formatLabel(ChartContext ctx, int i, double value) {
        return formatValue(ctx, value);
    }

    /// The fill colour of bar `i`; the series colour unless a subclass colours bars by value.
    ///
    /// #### Parameters
    ///
    /// - `ctx`: the paint context
    ///
    /// - `i`: the bar index
    ///
    /// #### Returns
    ///
    /// an RGB colour
    protected int colorAt(ChartContext ctx, int i) {
        return getColor();
    }

    static int contrast(int rgb) {
        int r = (rgb >> 16) & 0xff;
        int gr = (rgb >> 8) & 0xff;
        int b = rgb & 0xff;
        return r * 299 + gr * 587 + b * 114 > 150000 ? 0x111111 : 0xffffff;
    }

    @Override
    public ChartPoint hitTest(ChartContext ctx, int x, int y, int radius) {
        int[] r = visibleRange(ctx);
        float[] slot = slot();
        float bandPx = bandPixels(ctx);
        int ax = x + ctx.getOriginX();
        int ay = y + ctx.getOriginY();
        for (int i = r[0]; i <= r[1]; i++) {
            // the rect as painted this frame, so a tap mid transition hits the bar it sees
            double v = animatedY(ctx, i);
            if (isGap(v) || isGap(xs[i])) {
                continue;
            }
            float[] b = barRect(ctx, i, animatedBase(ctx, i), v, slot, bandPx);
            float minExtent = radius / 2f;
            float bx = b[0];
            float by = b[1];
            float bw = b[2];
            float bh = b[3];
            if (ctx.isRotated() && bw < minExtent) {
                bw = minExtent;
            } else if (!ctx.isRotated() && bh < minExtent) {
                by -= minExtent - bh;
                bh = minExtent;
            }
            if (ax >= bx && ax <= bx + bw && ay >= by && ay <= by + bh) {
                return getPoint(ctx, i);
            }
        }
        return null;
    }
}
