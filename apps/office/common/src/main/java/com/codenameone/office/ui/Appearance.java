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
package com.codenameone.office.ui;

import com.codename1.io.Preferences;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.Painter;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.painter.PainterChain;
import com.codename1.ui.plaf.UIManager;

/// The look: light, dark or the system's, and inverted editing, which shows the page,
/// sheet, slide or canvas being edited with its colours inverted and hues kept, so a
/// white page reads as dark without changing a single colour in the file.
public final class Appearance {
    /// Follow the operating system.
    public static final int SYSTEM = 0;
    /// Always light.
    public static final int LIGHT = 1;
    /// Always dark.
    public static final int DARK = 2;

    private static final String MODE_KEY = "office.appearance";
    private static final String INVERT_KEY = "office.invertEditing";
    private static final String INVERSION = "office.inversion";

    /// invert(1) followed by hue-rotate(180deg), as a CSS filter matrix: each row is
    /// the negated hue rotation with an offset of 1. Hue rotation by 180 degrees maps
    /// the inverted colour back to its original hue, so red text stays red while a
    /// white page turns black.
    private static final float[] INVERT = {
        0.574f, -1.430f, -0.144f, 0, 1,
        -0.426f, -0.430f, -0.144f, 0, 1,
        -0.426f, -1.430f, 0.856f, 0, 1,
        0, 0, 0, 1, 0
    };

    private Appearance() {
    }

    /// The chosen mode.
    ///
    /// #### Returns
    ///
    /// `SYSTEM`, `LIGHT` or `DARK`
    public static int getMode() {
        return Preferences.get(MODE_KEY, SYSTEM);
    }

    /// Chooses and applies a mode.
    ///
    /// #### Parameters
    ///
    /// - `mode`: `SYSTEM`, `LIGHT` or `DARK`
    public static void setMode(int mode) {
        Preferences.set(MODE_KEY, mode);
        apply();
        // the dark styles are chosen when the theme is installed: re-resolve them
        // and repaint what is on screen, or the switch shows only after a restart
        UIManager.getInstance().refreshTheme();
        Form current = CN.getCurrentForm();
        if (current != null) {
            current.refreshTheme();
            current.revalidate();
        }
    }

    /// Applies the stored mode to the display.
    public static void apply() {
        int mode = getMode();
        CN.setDarkMode(mode == SYSTEM ? null : Boolean.valueOf(mode == DARK));
    }

    /// Whether editing surfaces are shown inverted.
    ///
    /// #### Returns
    ///
    /// true when inverted
    public static boolean isInvertEditing() {
        return Preferences.get(INVERT_KEY, false);
    }

    /// Turns inverted editing on or off; call `decorate` on open editors afterwards.
    ///
    /// #### Parameters
    ///
    /// - `invert`: true to invert
    public static void setInvertEditing(boolean invert) {
        Preferences.set(INVERT_KEY, invert);
    }

    /// The matrix inverted editing paints with, in the layout
    /// `Graphics.colorMatrixRegion` takes.
    ///
    /// #### Returns
    ///
    /// a copy: rows r, g and b of `[r, g, b, offset]`
    public static float[] invertMatrix() {
        float[] m = new float[12];
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                m[row * 4 + col] = INVERT[row * 5 + col];
            }
            m[row * 4 + 3] = INVERT[row * 5 + 4];
        }
        return m;
    }

    /// Applies or removes the inversion on an editing surface. Call it once the
    /// surface is in its form.
    ///
    /// The inversion is the form's glass pane, which is painted over every
    /// repaint, a caret's included, and recolours what the surface just painted
    /// inside the area being repainted. A style's `filterColorMatrix` would not
    /// do: nothing paints with it.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the surface
    public static void decorate(Component editor) {
        Form f = editor.getComponentForm();
        if (f == null) {
            return;
        }
        Object old = f.getClientProperty(INVERSION);
        if (old instanceof Inversion) {
            PainterChain.removeGlassPane(f, (Inversion) old);
            f.putClientProperty(INVERSION, null);
        }
        if (isInvertEditing()) {
            // a chain, since collaborators' carets paint the same glass pane
            Inversion inversion = new Inversion(editor);
            PainterChain.installGlassPane(f, inversion);
            f.putClientProperty(INVERSION, inversion);
        }
        f.repaint();
    }

    /// Recolours an editing surface after it painted.
    private static final class Inversion implements Painter {
        private final Component editor;
        private final float[] matrix = invertMatrix();
        private boolean painting;

        Inversion(Component editor) {
            this.editor = editor;
        }

        @Override
        public void paint(Graphics g, Rectangle rect) {
            if (painting || !editor.isVisible() || editor.getComponentForm() == null) {
                return;
            }
            int x = Math.max(editor.getAbsoluteX(), g.getClipX());
            int y = Math.max(editor.getAbsoluteY(), g.getClipY());
            int right = Math.min(editor.getAbsoluteX() + editor.getWidth(), g.getClipX() + g.getClipWidth());
            int bottom = Math.min(editor.getAbsoluteY() + editor.getHeight(), g.getClipY() + g.getClipHeight());
            if (right <= x || bottom <= y) {
                return;
            }
            if (g.isColorMatrixRegionSupported()) {
                g.colorMatrixRegion(x, y, right - x, bottom - y, matrix, null, 0, 1f);
                return;
            }
            // a port that cannot recolour the screen: paint the surface again into an
            // image, recolour its pixels and draw them over it
            int w = right - x;
            int h = bottom - y;
            Image img = Image.createImage(w, h, 0xffffffff);
            Graphics ig = img.getGraphics();
            ig.translate(-x, -y);
            painting = true;
            try {
                editor.paintComponent(ig, true);
            } finally {
                painting = false;
            }
            int[] px = img.getRGB();
            for (int i = 0; i < px.length; i++) {
                px[i] = recolour(px[i]);
            }
            g.drawImage(Image.createImage(px, w, h), x, y);
        }

        private int recolour(int argb) {
            float r = ((argb >> 16) & 0xff) / 255f;
            float gr = ((argb >> 8) & 0xff) / 255f;
            float b = (argb & 0xff) / 255f;
            return (argb & 0xff000000) | channel(0, r, gr, b) << 16 | channel(4, r, gr, b) << 8 | channel(8, r, gr, b);
        }

        private int channel(int row, float r, float g, float b) {
            float v = matrix[row] * r + matrix[row + 1] * g + matrix[row + 2] * b + matrix[row + 3];
            int c = (int) (v * 255f + 0.5f);
            return c < 0 ? 0 : c > 255 ? 255 : c;
        }
    }
}
