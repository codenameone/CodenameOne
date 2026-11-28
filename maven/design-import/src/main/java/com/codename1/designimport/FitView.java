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
package com.codename1.designimport;

import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.geom.Dimension;

/// A picture scaled to fit its pane, whatever the pane's size, with one rectangle outlined
/// on it. The design and the form in the review step are each one of these, outlining the
/// same element, and a click on either reports where it landed in the picture's own pixels.
final class FitView extends Component {
    /// Told where a click landed, in the picture's pixels.
    interface Picker {
        void picked(double x, double y);
    }

    private Image image;
    private double[] mark;
    private Picker picker;

    FitView() {
        setUIID("WorkbenchCanvas");
        setFocusable(false);
    }

    void setImage(Image img) {
        image = img;
        repaint();
    }

    Image getImage() {
        return image;
    }

    /// Outlines x, y, width, height (picture pixels); null clears it.
    /// Outlines `r` (x, y, w, h); an empty array or null clears the outline.
    void setMark(double[] r) {
        mark = r == null || r.length < 4 ? null : r;
        repaint();
    }

    double[] getMark() {
        return mark;
    }

    void setPicker(Picker p) {
        picker = p;
    }

    /// The scale and the offset the picture is drawn at: {scale, x, y}.
    double[] fit() {
        if (image == null) {
            return new double[]{1, 0, 0};
        }
        int pad = CN.convertToPixels(2);
        double aw = Math.max(1, getWidth() - pad * 2);
        double ah = Math.max(1, getHeight() - pad * 2);
        double s = Math.min(aw / image.getWidth(), ah / image.getHeight());
        double x = getX() + (getWidth() - image.getWidth() * s) / 2;
        double y = getY() + (getHeight() - image.getHeight() * s) / 2;
        return new double[]{s, x, y};
    }

    @Override
    public void paint(Graphics g) {
        if (image == null) {
            return;
        }
        double[] f = fit();
        int w = (int) Math.round(image.getWidth() * f[0]);
        int h = (int) Math.round(image.getHeight() * f[0]);
        g.drawImage(image, (int) f[1], (int) f[2], w, h);
        if (mark != null) {
            outline(g, f, mark, 0xff5ca8);
        }
    }

    private static void outline(Graphics g, double[] f, double[] r, int color) {
        int x = (int) Math.round(f[1] + r[0] * f[0]);
        int y = (int) Math.round(f[2] + r[1] * f[0]);
        int w = Math.max(2, (int) Math.round(r[2] * f[0]));
        int h = Math.max(2, (int) Math.round(r[3] * f[0]));
        int a = g.getAlpha();
        g.setColor(color);
        g.setAlpha(50);
        g.fillRect(x, y, w, h);
        g.setAlpha(255);
        int t = Math.max(1, CN.convertToPixels(0.3f)) * 2;
        for (int i = 0; i < t; i++) {
            g.drawRect(x - i - 1, y - i - 1, w + i * 2 + 1, h + i * 2 + 1);
        }
        g.setAlpha(a);
    }

    @Override
    public void pointerReleased(int x, int y) {
        super.pointerReleased(x, y);
        if (picker == null || image == null) {
            return;
        }
        double[] f = fit();
        double px = (x - getAbsoluteX() + getX() - f[1]) / f[0];
        double py = (y - getAbsoluteY() + getY() - f[2]) / f[0];
        if (px >= 0 && py >= 0 && px <= image.getWidth() && py <= image.getHeight()) {
            picker.picked(px, py);
        }
    }

    @Override
    protected Dimension calcPreferredSize() {
        return new Dimension(CN.convertToPixels(40), CN.convertToPixels(60));
    }
}
