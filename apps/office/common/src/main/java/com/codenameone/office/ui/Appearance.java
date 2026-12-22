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

import com.codename1.art.ArtView;
import com.codename1.io.Preferences;
import com.codename1.presentation.SlideView;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.Painter;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.painter.PainterChain;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.table.DataGrid;
import com.codename1.wordprocessing.DocumentView;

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
    private static final String PRE_INVERTED = "office.preInverted";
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
        // the dark styles are chosen when the theme is installed: re-resolve them and
        // restyle every form on screen, the one under an open dialog (Settings) included,
        // or the switch shows only after a restart
        CN.refreshTheme();
    }

    /// Whether the app is showing dark now: dark mode, or the system's mode while it is dark.
    ///
    /// #### Returns
    ///
    /// true when dark
    public static boolean isDark() {
        int mode = getMode();
        if (mode == SYSTEM) {
            Boolean d = CN.isDarkMode();
            return d != null && d.booleanValue();
        }
        return mode == DARK;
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
    /// Only the content is meant to change: the page, the slide, the drawing.
    /// Only the views showing them are recoloured, never toolbars or panels. A
    /// view's own themed colours (the desk around a page) already follow the
    /// theme, so each is set beforehand to the colour the inversion maps back
    /// onto it. The matrix
    /// is its own inverse up to rounding, so that colour is the matrix applied
    /// once. What a component paints without a style -- a page, a slide, the
    /// shapes of a drawing, and images on them -- is what comes out inverted. A
    /// sheet is left alone: its grid is all theme, and already dark in dark mode.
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
            // the theme's own colours back on everything the inversion recoloured
            editor.refreshTheme(false);
            clearMarks(editor);
        }
        // a sheet's grid paints from themed UIIDs only, so it already follows the
        // theme: dark in dark mode. Inverting it would undo that, so sheets are
        // left as they are.
        if (isInvertEditing() && !holdsGrid(editor)) {
            // a chain, since collaborators' carets paint the same glass pane
            Inversion inversion = new Inversion(editor);
            PainterChain.installGlassPane(f, inversion);
            f.putClientProperty(INVERSION, inversion);
        }
        f.repaint();
    }

    /// Recolours an editing surface after it painted.
    static final class Inversion implements Painter {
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
            // components the surface added since the last paint (a selection's
            // inspector rows) are themed too; marked ones are skipped, so this
            // settles after one pass
            preInvertContent(editor, matrix);
            overlays.clear();
            Form f = editor.getComponentForm();
            Container layer = f.getLayeredPane();
            Container root = layer.getParent() != null ? layer.getParent() : layer;
            collectOverlays(root, f, overlays);
            // a dialog's layer is the form's own (Form.getFormLayeredPane), a child of the
            // form rather than of the layered pane above
            for (Component k : f) {
                if (k != root && k instanceof Container //NOPMD CompareObjectsWithEquals - skip the root itself, by identity
                        && ((Container) k).getLayout() instanceof com.codename1.ui.layouts.LayeredLayout
                        && !((Container) k).contains(editor)) {
                    collectOverlays((Container) k, f, overlays);
                }
            }
            active = hostsDialog(f) ? underTint(matrix, f.getTintColor()) : matrix;
            invertContent(editor, g);
        }

        // the matrix this paint recolours with: the inversion, or under a dialog's scrim the
        // inversion composed with that scrim
        private float[] active = matrix;

        static boolean hostsDialog(Container c) {
            for (Component k : c) {
                if (k instanceof com.codename1.ui.Dialog && k.isVisible()) {
                    return true;
                }
                if (k instanceof Container && hostsDialog((Container) k)) {
                    return true;
                }
            }
            return false;
        }

        /// The recolouring that turns a page already dimmed by a dialog's scrim into the
        /// inverted page dimmed by it. A dialog shown on the form dims what is under it with
        /// the form's tint before this pane runs, so inverting that dimmed page turned the
        /// dark page light grey for as long as the dialog was up (AutoCorrect did it, and
        /// every other dialog). The scrim is `p' = (1-a)p + a t`, so the wanted
        /// `(1-a)(Mp + o) + a t` is `M p' - a M t + (1-a) o + a t`: the same linear part
        /// with another offset.
        ///
        /// #### Parameters
        ///
        /// - `m`: the inversion, 12 floats, rows of r, g, b and offset
        /// - `tint`: the scrim's ARGB tint
        ///
        /// #### Returns
        ///
        /// the composed matrix; `m` itself when the tint is transparent
        static float[] underTint(float[] m, int tint) {
            float a = ((tint >>> 24) & 0xff) / 255f;
            if (a == 0f) {
                return m;
            }
            float[] t = {((tint >> 16) & 0xff) / 255f, ((tint >> 8) & 0xff) / 255f, (tint & 0xff) / 255f};
            float[] out = new float[12];
            for (int row = 0; row < 12; row += 4) {
                out[row] = m[row];
                out[row + 1] = m[row + 1];
                out[row + 2] = m[row + 2];
                float mt = m[row] * t[0] + m[row + 1] * t[1] + m[row + 2] * t[2];
                out[row + 3] = (1f - a) * m[row + 3] + a * t[row / 4] - a * mt;
            }
            return out;
        }

        // what floats over the page in the form's layers -- a popover, a menu, a hint -- is
        // themed for the dark app already. Recoloured with the page beneath it, a dark menu
        // came out white, so each one is cut out of the region recoloured. A layer as large
        // as the form is only a holder (or a scrim) and is looked into, not cut out.
        private final java.util.List<Rectangle> overlays = new java.util.ArrayList<Rectangle>();

        static void collectOverlays(Container c, Form f, java.util.List<Rectangle> out) {
            for (Component k : c) {
                if (!k.isVisible() || k.getWidth() <= 0 || k.getHeight() <= 0) {
                    continue;
                }
                boolean holder = k.getWidth() >= f.getWidth() * 9 / 10 && k.getHeight() >= f.getHeight() * 9 / 10;
                // a container that paints nothing of its own (a row holding a button) is only
                // its children; cut out whole, it left a band of the page unrecoloured
                boolean bare = k.getStyle().getBgTransparency() == 0 && k.getStyle().getBorder() == null
                        || k.getStyle().getBgTransparency() == 0 && k.getStyle().getBorder().isEmptyBorder();
                if ((holder || bare) && k instanceof Container) {
                    collectOverlays((Container) k, f, out);
                } else if (!holder) {
                    out.add(new Rectangle(k.getAbsoluteX(), k.getAbsoluteY(), k.getWidth(), k.getHeight()));
                }
            }
        }

        /// Recolours the content views under `c`: the page, slide and drawing
        /// views. Toolbars and panels are left out, since their icons are images
        /// with the theme's colour already in them.
        private void invertContent(Component c, Graphics g) {
            if (isContent(c)) {
                invertRegion(c, g);
                return;
            }
            if (c instanceof Container) {
                for (Component k : (Container) c) {
                    invertContent(k, g);
                }
            }
        }

        private void invertRegion(Component c, Graphics g) {
            int x = Math.max(c.getAbsoluteX(), g.getClipX());
            int y = Math.max(c.getAbsoluteY(), g.getClipY());
            int right = Math.min(c.getAbsoluteX() + c.getWidth(), g.getClipX() + g.getClipWidth());
            int bottom = Math.min(c.getAbsoluteY() + c.getHeight(), g.getClipY() + g.getClipHeight());
            if (right <= x || bottom <= y) {
                return;
            }
            invertAround(c, g, x, y, right - x, bottom - y, 0);
        }

        // recolours the rectangle less every overlay from `from` on, splitting it around each
        // overlay into the at most four bands beside it
        private void invertAround(Component c, Graphics g, int x, int y, int w, int h, int from) {
            if (w <= 0 || h <= 0) {
                return;
            }
            for (int i = from; i < overlays.size(); i++) {
                Rectangle o = overlays.get(i);
                int ox = Math.max(x, o.getX());
                int oy = Math.max(y, o.getY());
                int or = Math.min(x + w, o.getX() + o.getWidth());
                int ob = Math.min(y + h, o.getY() + o.getHeight());
                if (or > ox && ob > oy) {
                    invertAround(c, g, x, y, w, oy - y, i + 1);
                    invertAround(c, g, x, ob, w, y + h - ob, i + 1);
                    invertAround(c, g, x, oy, ox - x, ob - oy, i + 1);
                    invertAround(c, g, or, oy, x + w - or, ob - oy, i + 1);
                    return;
                }
            }
            invertRect(c, g, x, y, w, h);
        }

        private void invertRect(Component c, Graphics g, int x, int y, int w, int h) {
            int right = x + w;
            int bottom = y + h;
            if (g.isColorMatrixRegionSupported()) {
                g.colorMatrixRegion(x, y, right - x, bottom - y, active, null, 0, 1f);
                return;
            }
            recolourBySoftware(g, c.getComponentForm(), x, y, right - x, bottom - y);
        }

        /// What a port that cannot recolour the screen (Android) does: paints the
        /// form again into an image, in screen coordinates so the region lands
        /// where it is drawn back, recolours the pixels and draws them. This pane
        /// is skipped through `painting`, so the repaint does not recurse.
        void recolourBySoftware(Graphics g, Form f, int x, int y, int w, int h) {
            Image img = Image.createImage(w, h, 0xffffffff);
            Graphics ig = img.getGraphics();
            ig.translate(-x, -y);
            ig.setClip(x, y, w, h);
            painting = true;
            try {
                f.paintComponent(ig, true);
            } finally {
                painting = false;
            }
            int[] px = img.getRGB();
            recolour(px, active);
            g.drawImage(Image.createImage(px, w, h), x, y);
        }
    }

    static boolean isContent(Component c) {
        return c instanceof DocumentView || c instanceof SlideView || c instanceof ArtView;
    }

    /// Recolours ARGB pixels in place with a 12-float matrix; alpha is kept.
    static void recolour(int[] px, float[] m) {
        for (int i = 0; i < px.length; i++) {
            px[i] = recolour(px[i], m);
        }
    }

    static int recolour(int argb, float[] m) {
        float r = ((argb >> 16) & 0xff) / 255f;
        float g = ((argb >> 8) & 0xff) / 255f;
        float b = (argb & 0xff) / 255f;
        return (argb & 0xff000000) | channel(m, 0, r, g, b) << 16 | channel(m, 4, r, g, b) << 8
                | channel(m, 8, r, g, b);
    }

    private static int channel(float[] m, int row, float r, float g, float b) {
        float v = m[row] * r + m[row + 1] * g + m[row + 2] * b + m[row + 3];
        int c = (int) (v * 255f + 0.5f);
        return c < 0 ? 0 : c > 255 ? 255 : c;
    }

    private static void preInvertContent(Component c, float[] m) {
        if (isContent(c)) {
            preInvert(c, m);
        } else if (c instanceof Container) {
            for (Component k : (Container) c) {
                preInvertContent(k, m);
            }
        }
    }

    /// Sets every themed colour under `c` to what the inversion maps back onto
    /// it, once per component.
    static void preInvert(Component c, float[] m) {
        if (c.getClientProperty(PRE_INVERTED) == null) {
            c.putClientProperty(PRE_INVERTED, Boolean.TRUE);
            preInvert(c.getUnselectedStyle(), m);
            preInvert(c.getSelectedStyle(), m);
            preInvert(c.getPressedStyle(), m);
            preInvert(c.getDisabledStyle(), m);
        }
        if (c instanceof Container) {
            for (Component k : (Container) c) {
                preInvert(k, m);
            }
        }
    }

    private static void preInvert(Style st, float[] m) {
        st.setFgColor(recolour(0xff000000 | st.getFgColor(), m) & 0xffffff);
        st.setBgColor(recolour(0xff000000 | st.getBgColor(), m) & 0xffffff);
    }

    private static boolean holdsGrid(Component c) {
        if (c instanceof DataGrid) {
            return true;
        }
        if (c instanceof Container) {
            for (Component k : (Container) c) {
                if (holdsGrid(k)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void clearMarks(Component c) {
        c.putClientProperty(PRE_INVERTED, null);
        if (c instanceof Container) {
            for (Component k : (Container) c) {
                clearMarks(k);
            }
        }
    }
}
