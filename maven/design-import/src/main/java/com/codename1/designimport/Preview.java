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

import com.codename1.art.ArtRenderer;
import com.codename1.art.Matrix;
import com.codename1.art.Raster;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.css.CSSThemeCompiler;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.util.MutableResource;
import java.util.Hashtable;
import java.util.LinkedHashMap;
import java.util.Map;

/// The live form: builds the components the generated code would build, styled by the
/// generated CSS, so the preview beside the design is the real thing and not a picture of it.
public final class Preview {
    /// Components by node id, for selection and for the fidelity check.
    public final Map<String, Component> components = new LinkedHashMap<String, Component>();
    public Container root;
    public ImportSession.Variant variant;
    /// An error the CSS compiler reported, or null.
    public String cssError;

    private Preview() {
    }

    /// Installs the generated CSS into the running theme. The UIIDs are the form's own, so
    /// nothing else in the app changes. Returns the compiler's error, or null.
    public static String applyCss(ImportSession s) {
        if (s.getCode() == null || s.getCode().css == null) {
            return null;
        }
        try {
            MutableResource res = new MutableResource();
            new CSSThemeCompiler().compile(s.getCode().css, res, "Theme");
            Hashtable theme = res.getTheme("Theme");
            if (theme != null) {
                UIManager.getInstance().addThemeProps(theme);
            }
            return null;
        } catch (RuntimeException ex) {
            return ex.getMessage();
        }
    }

    /// Builds the form for a screen `widthDp` wide, choosing the variant the generated form
    /// would choose at that width.
    public static Preview build(ImportSession s, double widthDp) {
        Preview p = new Preview();
        p.cssError = applyCss(s);
        ImportSession.Variant v = s.variants.size() > 1 ? s.variantFor(widthDp) : s.primary();
        p.variant = v;
        if (v == null || v.root == null) {
            p.root = new Container();
            return p;
        }
        LiveSink sink = new LiveSink(s, s.getCode() == null ? new LinkedHashMap<String, Image>() : s.getCode().images);
        double widthPx = widthDp * s.getEffectiveScale();
        p.root = (Container) new FormWalker(s, sink, widthPx, v.width).walk(v.root);
        p.components.putAll(sink.byNode);
        // The content cap, as arrange() applies it.
        double widthMm = widthDp * StyleStage.MM_PER_DP;
        double cap = s.contentCapDp() * StyleStage.MM_PER_DP;
        if (cap > 0 && widthMm > cap) {
            Component content = contentOf(p, v.root);
            float side = (float) ((widthMm - cap) / 2);
            Style st = content.getAllStyles();
            float px = CN.convertToPixels(1f);
            st.setPaddingUnit(Style.UNIT_TYPE_DIPS);
            st.setPadding(Component.LEFT, st.getPaddingLeftNoRTL() / px + side);
            st.setPadding(Component.RIGHT, st.getPaddingRightNoRTL() / px + side);
        }
        return p;
    }

    private static Component contentOf(Preview p, DNode root) {
        for (int i = 0; i < root.children.size(); i++) {
            DNode c = root.children.get(i);
            if ("CENTER".equals(c.slot) && p.components.containsKey(c.id)) {
                return p.components.get(c.id);
            }
        }
        return p.root;
    }

    /// For a still picture: a phone shows no scroll bar at rest, and content that rounding made
    /// a pixel taller than the screen would draw one down the whole edge.
    void hideScrollBars() {
        hideScrollBars(root);
    }

    private static void hideScrollBars(Container c) {
        c.setScrollVisible(false);
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof Container) {
                hideScrollBars((Container) k);
            }
        }
    }

    /// Lays the preview out at a size in pixels and paints it into an image.
    public Image snapshot(int w, int h) {
        root.setX(0);
        root.setY(0);
        root.setWidth(w);
        root.setHeight(h);
        root.setShouldCalcPreferredSize(true);
        root.layoutContainer();
        root.revalidate();
        layoutAll(root);
        Image img = Image.createImage(w, h, 0xffffffff);
        Graphics g = img.getGraphics();
        root.paintComponent(g, true);
        return img;
    }

    private static void layoutAll(Container c) {
        c.layoutContainer();
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof Container) {
                layoutAll((Container) k);
            }
        }
    }

    /// The design's own pixels for a variant, rendered at `w` by `h`.
    public static Image designImage(ImportSession s, ImportSession.Variant v, int w, int h) {
        double sx = w / Math.max(1, v.width);
        double sy = h / Math.max(1, v.height);
        Matrix view = Matrix.scale(sx, sy).multiply(Matrix.translate(-v.originX, -v.originY));
        Raster r = new ArtRenderer().render(s.getDocument(), view, new int[]{0, 0, w, h});
        int[] px = r.getPixels();
        // Composite over white: a transparent design reads as the white page it sits on.
        for (int i = 0; i < px.length; i++) {
            int a = (px[i] >>> 24) & 0xff;
            if (a < 255) {
                int rr = ((px[i] >> 16) & 0xff) * a / 255 + (255 - a);
                int gg = ((px[i] >> 8) & 0xff) * a / 255 + (255 - a);
                int bb = (px[i] & 0xff) * a / 255 + (255 - a);
                px[i] = 0xff000000 | (rr << 16) | (gg << 8) | bb;
            }
        }
        return Image.createImage(px, r.getWidth(), r.getHeight());
    }
}
