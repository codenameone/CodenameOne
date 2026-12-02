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
package com.codename1.components;

import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Font;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Transform;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.util.EventDispatcher;

/// A tappable icon that morphs between two material glyphs -- menu and back
/// arrow, play and pause, add and close. The old glyph turns and fades out as
/// the new one turns and fades in.
///
/// ```java
/// IconMorph play = new IconMorph(FontImage.MATERIAL_PLAY_ARROW, FontImage.MATERIAL_PAUSE);
/// play.addActionListener(e -> Log.p(play.isMorphed() ? "playing" : "paused"));
/// ```
///
/// A tap toggles the state and then notifies listeners. The rotation needs
/// affine transforms; where the platform lacks them the glyphs only cross-fade.
/// The UIID is `IconMorph`, and the glyph takes its foreground color.
public class IconMorph extends Component {
    private final char from;
    private final char to;
    private boolean morphed;
    private int duration = 250;
    private int rotation = 180;
    private long start;
    private float progress;
    private boolean animating;
    private final EventDispatcher listeners = new EventDispatcher();

    /// An icon showing `from` until it is toggled.
    ///
    /// #### Parameters
    ///
    /// - `from`: the first glyph, such as `FontImage.MATERIAL_MENU`
    ///
    /// - `to`: the glyph shown once morphed, such as `FontImage.MATERIAL_ARROW_BACK`
    public IconMorph(char from, char to) {
        this.from = from;
        this.to = to;
        setUIID(Palette.uiid(this, "IconMorph", "Label"));
        setFocusable(true);
    }

    /// Whether the icon shows its second glyph.
    ///
    /// #### Returns
    ///
    /// true once morphed
    public boolean isMorphed() {
        return morphed;
    }

    /// Shows one glyph or the other without notifying listeners.
    ///
    /// #### Parameters
    ///
    /// - `morphed`: true for the second glyph
    ///
    /// - `animate`: true to play the morph, false to switch at once
    public void setMorphed(boolean morphed, boolean animate) {
        if (morphed == this.morphed && !animating) {
            return;
        }
        this.morphed = morphed;
        Form f = getComponentForm();
        if (animate && f != null && duration > 0) {
            start = System.currentTimeMillis();
            progress = 0f;
            if (!animating) {
                animating = true;
                animForm = f;
                f.registerAnimated(this);
            }
        } else {
            stop();
        }
        repaint();
    }

    /// Flips to the other glyph with the animation, without notifying listeners.
    public void toggle() {
        setMorphed(!morphed, true);
    }

    /// Sets how long a morph takes.
    ///
    /// #### Parameters
    ///
    /// - `millis`: the duration, 0 to switch at once
    public void setDuration(int millis) {
        duration = Math.max(0, millis);
    }

    /// Sets how far the glyphs turn during a morph.
    ///
    /// #### Parameters
    ///
    /// - `degrees`: the turn, 0 for a plain cross-fade
    public void setRotation(int degrees) {
        rotation = degrees;
    }

    /// Listens for the user toggling the icon.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addActionListener(ActionListener l) {
        listeners.addListener(l);
    }

    /// Stops listening.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeActionListener(ActionListener l) {
        listeners.removeListener(l);
    }

    private void stop() {
        progress = 1f;
        if (animating) {
            animating = false;
            if (animForm != null) {
                animForm.deregisterAnimated(this);
                animForm = null;
            }
        }
    }
    /// The form the animation is registered with, so it is deregistered from
    /// that form even after this component left it.
    private Form animForm;


    @Override
    protected void deinitialize() {
        stop();
        super.deinitialize();
    }

    @Override
    public boolean animate() {
        if (!animating) {
            return false;
        }
        long t = System.currentTimeMillis() - start;
        if (t >= duration) {
            stop();
        } else {
            progress = (float) t / duration;
        }
        return true;
    }

    @Override
    public void pointerReleased(int x, int y) {
        super.pointerReleased(x, y);
        if (contains(x, y)) {
            toggle();
            listeners.fireActionEvent(new ActionEvent(this, x, y));
        }
    }

    @Override
    protected Dimension calcPreferredSize() {
        int size = CN.convertToPixels(6);
        Style s = getStyle();
        return new Dimension(size + s.getHorizontalPadding(), size + s.getVerticalPadding());
    }

    @Override
    public void paint(Graphics g) {
        Style s = getStyle();
        int w = getWidth() - s.getHorizontalPadding();
        int h = getHeight() - s.getVerticalPadding();
        int cell = Math.max(1, Math.min(w, h));
        int cx = getX() + s.getPaddingLeftNoRTL() + w / 2;
        int cy = getY() + s.getPaddingTop() + h / 2;
        Font font = FontImage.getMaterialDesignFont().derive(cell, Font.STYLE_PLAIN);
        Font oldFont = g.getFont();
        int oldColor = g.getColor();
        int alpha = g.concatenateAlpha(s.getFgAlpha());
        g.setFont(font);
        g.setColor(s.getFgColor());
        char shown = morphed ? to : from;
        char hidden = morphed ? from : to;
        float p = animating ? progress : 1f;
        if (p >= 1f) {
            drawGlyph(g, font, shown, cx, cy, alpha, 0f);
        } else {
            // ease out: fast start, gentle landing
            float e = 1f - (1f - p) * (1f - p);
            float turn = morphed ? rotation : -rotation;
            drawGlyph(g, font, hidden, cx, cy, Math.round(alpha * (1f - e)), turn * e);
            drawGlyph(g, font, shown, cx, cy, Math.round(alpha * e), turn * (e - 1f));
        }
        g.setFont(oldFont);
        g.setColor(oldColor);
        g.setAlpha(alpha);
    }

    private static void drawGlyph(Graphics g, Font font, char glyph, int cx, int cy, int alpha, float degrees) {
        if (alpha <= 0) {
            return;
        }
        String str = String.valueOf(glyph);
        int gx = cx - font.stringWidth(str) / 2;
        int gy = cy - font.getHeight() / 2;
        g.setAlpha(alpha);
        boolean turn = Math.abs(degrees) > 0.5f && g.isAffineSupported();
        Transform saved = null;
        if (turn) {
            saved = g.getTransform();
            g.rotateRadians(degrees * (float) Math.PI / 180f, cx, cy);
        }
        g.drawString(str, gx, gy);
        if (turn) {
            g.setTransform(saved);
        }
    }
}
