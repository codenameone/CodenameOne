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

import com.codename1.ui.Component;
import com.codename1.ui.Image;
import java.util.LinkedHashMap;
import java.util.Map;

/// How close the built form is to the design, measured two ways.
///
/// - **Pixels**: a structural similarity (SSIM) of the two renders' luminance, over 8x8
///   windows, the same measure the Initializr skill's `CompareToMockup` uses. 1 is identical.
/// - **Layout**: for every component, the overlap (intersection over union) of its box with
///   its node's box in the design, averaged. Pixels forgive a box in the wrong place if it is
///   the same colour as what is there; this does not.
public final class Fidelity {
    public double pixels;
    public double layout;
    public int compared;
    /// The node whose component is furthest from its design box, and that overlap.
    public String worstNode;
    public double worstOverlap = 1;

    private Fidelity() {
    }

    /// Measures a preview built at the variant's own width.
    public static Fidelity measure(ImportSession s, Preview p) {
        Fidelity f = new Fidelity();
        ImportSession.Variant v = p.variant;
        if (v == null || v.root == null) {
            return f;
        }
        int[] size = size(s, v);
        int w = size[0];
        int h = size[1];
        Image built = p.snapshot(w, h);
        Image design = Preview.designImage(s, v, w, h);
        f.pixels = ssim(design.getRGB(), built.getRGB(), w, h);
        double sx = w / v.width;
        double sy = h / v.height;
        double total = 0;
        for (Map.Entry<String, Component> e : p.components.entrySet()) {
            DNode n = v.root.find(e.getKey());
            Component c = e.getValue();
            if (n == null || n.role == DNode.Role.SCREEN || c.getWidth() == 0) {
                continue;
            }
            int ax = c.getAbsoluteX() - p.root.getAbsoluteX();
            int ay = c.getAbsoluteY() - p.root.getAbsoluteY();
            double iou = iou(ax, ay, c.getWidth(), c.getHeight(), n.x * sx, n.y * sy, n.w * sx, n.h * sy);
            total += iou;
            f.compared++;
            if (iou < f.worstOverlap) {
                f.worstOverlap = iou;
                f.worstNode = n.id;
            }
        }
        f.layout = f.compared == 0 ? 0 : total / f.compared;
        return f;
    }

    /// The variant's size in device pixels: its design size in dp at this display's density.
    public static int[] size(ImportSession s, ImportSession.Variant v) {
        int w = (int) Math.round(v.width / s.getEffectiveScale() * dpPixels());
        int h = (int) Math.round(v.height / s.getEffectiveScale() * dpPixels());
        return new int[]{Math.max(1, Math.min(w, 2400)), Math.max(1, Math.min(h, 4800))};
    }

    static double dpPixels() {
        // Measured over 100 dp so the integer rounding of convertToPixels stays small.
        return Math.max(0.05, com.codename1.ui.CN.convertToPixels((float) StyleStage.MM_PER_DP * 100) / 100.0);
    }

    static double iou(double ax, double ay, double aw, double ah, double bx, double by, double bw, double bh) {
        double ix = Math.max(0, Math.min(ax + aw, bx + bw) - Math.max(ax, bx));
        double iy = Math.max(0, Math.min(ay + ah, by + bh) - Math.max(ay, by));
        double inter = ix * iy;
        double union = aw * ah + bw * bh - inter;
        return union <= 0 ? 0 : inter / union;
    }

    /// Mean SSIM over 8x8 windows of the luminance.
    static double ssim(int[] a, int[] b, int w, int h) {
        final double c1 = (0.01 * 255) * (0.01 * 255);
        final double c2 = (0.03 * 255) * (0.03 * 255);
        double sum = 0;
        int windows = 0;
        for (int y = 0; y + 8 <= h; y += 8) {
            for (int x = 0; x + 8 <= w; x += 8) {
                double ma = 0;
                double mb = 0;
                for (int j = 0; j < 8; j++) {
                    for (int i = 0; i < 8; i++) {
                        int k = (y + j) * w + x + i;
                        ma += lum(a[k]);
                        mb += lum(b[k]);
                    }
                }
                ma /= 64;
                mb /= 64;
                double va = 0;
                double vb = 0;
                double cov = 0;
                for (int j = 0; j < 8; j++) {
                    for (int i = 0; i < 8; i++) {
                        int k = (y + j) * w + x + i;
                        double da = lum(a[k]) - ma;
                        double db = lum(b[k]) - mb;
                        va += da * da;
                        vb += db * db;
                        cov += da * db;
                    }
                }
                va /= 63;
                vb /= 63;
                cov /= 63;
                sum += ((2 * ma * mb + c1) * (2 * cov + c2)) / ((ma * ma + mb * mb + c1) * (va + vb + c2));
                windows++;
            }
        }
        return windows == 0 ? 0 : sum / windows;
    }

    private static double lum(int p) {
        return 0.299 * ((p >> 16) & 0xff) + 0.587 * ((p >> 8) & 0xff) + 0.114 * (p & 0xff);
    }

    /// The scores as JSON-ready values.
    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("pixelSimilarity", Double.valueOf(round(pixels)));
        m.put("layoutOverlap", Double.valueOf(round(layout)));
        m.put("componentsCompared", Integer.valueOf(compared));
        if (worstNode != null) {
            m.put("worstNode", worstNode);
            m.put("worstOverlap", Double.valueOf(round(worstOverlap)));
        }
        return m;
    }

    private static double round(double d) {
        return Math.round(d * 1000) / 1000.0;
    }
}
