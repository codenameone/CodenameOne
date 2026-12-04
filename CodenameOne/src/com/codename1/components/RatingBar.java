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
import com.codename1.ui.Display;
import com.codename1.ui.Font;
import com.codename1.ui.FontImage;
import com.codename1.ui.Graphics;
import com.codename1.ui.accessibility.AccessibilityAction;
import com.codename1.ui.accessibility.AccessibilityRange;
import com.codename1.ui.accessibility.AccessibilityRole;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.util.EventDispatcher;

/// A row of stars that shows a rating and lets the user pick one by tapping or
/// dragging across it.
///
/// ```java
/// RatingBar rating = new RatingBar(5);
/// rating.setValue(3.5f);
/// rating.addActionListener(e -> Log.p("Rated " + rating.getValue()));
/// ```
///
/// The value runs from 0 to the number of stars. It is shown to any fraction, so an
/// average of 4.3 paints 4.3 stars; what the user picks is rounded to the step,
/// whole stars by default and halves with `setStep(0.5f)`. `setEditable(false)`
/// makes it display only. The filled stars use the accent colour of the UIID
/// `RatingBar` (its foreground when themed); the empty ones a faded track colour.
/// Left and right keys change the value by one step when it has focus.
public class RatingBar extends Component {
    private final int stars;
    private float value;
    private float step = 1f;
    private boolean editable = true;
    private final EventDispatcher listeners = new EventDispatcher();

    /// A bar of five stars.
    public RatingBar() {
        this(5);
    }

    /// A bar with a given number of stars.
    ///
    /// #### Parameters
    ///
    /// - `stars`: the number of stars, at least one
    public RatingBar(int stars) {
        if (stars < 1) {
            throw new IllegalArgumentException("A rating bar needs at least one star");
        }
        this.stars = stars;
        setUIID(Palette.uiid(this, "RatingBar", "Container"));
        setFocusable(true);
        // An adjustable control to screen readers, as Slider is: VoiceOver's
        // swipe up/down and TalkBack's volume keys move the rating a step.
        getSemantics().setRole(AccessibilityRole.SLIDER)
                .addAction(new AccessibilityAction(AccessibilityAction.INCREMENT, null, new Adjust(1)))
                .addAction(new AccessibilityAction(AccessibilityAction.DECREMENT, null, new Adjust(-1)));
        updateSemantics();
    }

    private final class Adjust implements AccessibilityAction.Handler {
        private final int direction;

        Adjust(int direction) {
            this.direction = direction;
        }

        @Override
        public boolean perform(Component source, Object argument) {
            if (!editable) {
                return false;
            }
            userSet(snap(value + direction * step));
            return true;
        }
    }

    private void updateSemantics() {
        getSemantics().setRange(new AccessibilityRange(0, stars, value, step, valueText()));
    }

    /// "3 of 5 stars", with the words from the theme's localization
    /// (`RatingBar.of`, `RatingBar.stars`).
    private String valueText() {
        int whole = (int) value;
        String v = Math.abs(value - whole) < 0.0001f ? String.valueOf(whole) : String.valueOf(value);
        return v + " " + getUIManager().localize("RatingBar.of", "of") + " " + stars + " "
                + getUIManager().localize("RatingBar.stars", "stars");
    }

    /// The number of stars.
    ///
    /// #### Returns
    ///
    /// the maximum value
    public int getStars() {
        return stars;
    }

    /// The rating.
    ///
    /// #### Returns
    ///
    /// a value from 0 to `#getStars()`
    public float getValue() {
        return value;
    }

    /// Sets the rating without notifying listeners. Any fraction is shown as it is.
    ///
    /// #### Parameters
    ///
    /// - `value`: the rating, clamped to 0..stars
    public void setValue(float value) {
        float v = Math.max(0f, Math.min(stars, value));
        if (Math.abs(v - this.value) > 0.0001f) {
            this.value = v;
            updateSemantics();
            repaint();
        }
    }

    /// Sets the granularity of what the user picks.
    ///
    /// #### Parameters
    ///
    /// - `step`: 1 for whole stars, 0.5 for halves; must be positive
    public void setStep(float step) {
        if (step <= 0f) {
            throw new IllegalArgumentException("The step must be positive");
        }
        this.step = step;
    }

    /// The granularity of what the user picks.
    ///
    /// #### Returns
    ///
    /// the step
    public float getStep() {
        return step;
    }

    /// Whether the user can change the rating.
    ///
    /// #### Parameters
    ///
    /// - `editable`: false to make the bar display only
    public void setEditable(boolean editable) {
        this.editable = editable;
        setFocusable(editable);
        getSemantics().setRole(editable ? AccessibilityRole.SLIDER : AccessibilityRole.PROGRESS_BAR);
    }

    /// Whether the user can change the rating.
    ///
    /// #### Returns
    ///
    /// true unless `#setEditable(boolean)` turned it off
    @Override
    public boolean isEditable() {
        return editable;
    }

    /// Listens for the user changing the rating.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addActionListener(ActionListener l) {
        listeners.addListener(l);
    }

    /// Removes a listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeActionListener(ActionListener l) {
        listeners.removeListener(l);
    }

    private float snap(float v) {
        float s = (float) Math.ceil(v / step - 0.0001f) * step;
        return Math.max(step, Math.min(stars, s));
    }

    private void userSet(float v) {
        if (!editable) {
            return;
        }
        float old = value;
        setValue(v);
        if (Math.abs(old - value) > 0.0001f) {
            listeners.fireActionEvent(new ActionEvent(this));
        }
    }

    private float valueAt(int x) {
        Style s = getStyle();
        int left = getAbsoluteX() + s.getPaddingLeftNoRTL();
        int width = Math.max(1, getWidth() - s.getHorizontalPadding());
        float f = (x - left) / (float) width * stars;
        if (isRTL()) {
            f = stars - f;
        }
        return snap(f);
    }

    @Override
    public void pointerPressed(int x, int y) {
        super.pointerPressed(x, y);
        userSet(valueAt(x));
    }

    @Override
    public void pointerDragged(int x, int y) {
        super.pointerDragged(x, y);
        userSet(valueAt(x));
    }

    /// Left and right move the rating while the bar has focus, rather than
    /// the focus; up and down still leave it.
    @Override
    public void keyPressed(int keyCode) {
        int game = Display.getInstance().getGameAction(keyCode);
        if (editable && (game == Display.GAME_LEFT || game == Display.GAME_RIGHT)) {
            setHandlesInput(true);
        }
        super.keyPressed(keyCode);
    }

    @Override
    public void keyReleased(int keyCode) {
        int game = Display.getInstance().getGameAction(keyCode);
        boolean rtl = isRTL();
        if (game == Display.GAME_LEFT || game == Display.GAME_RIGHT) {
            setHandlesInput(false);
        }
        if (game == Display.GAME_RIGHT) {
            userSet(snap(value + (rtl ? -step : step)));
            return;
        }
        if (game == Display.GAME_LEFT) {
            userSet(snap(value + (rtl ? step : -step)));
            return;
        }
        super.keyReleased(keyCode);
    }

    @Override
    protected boolean isStickyDrag() {
        return editable;
    }

    @Override
    protected Dimension calcPreferredSize() {
        int size = CN.convertToPixels(6);
        Style s = getStyle();
        return new Dimension(size * stars + s.getHorizontalPadding(), size + s.getVerticalPadding());
    }

    @Override
    public void paint(Graphics g) {
        Style s = getStyle();
        int x = getX() + s.getPaddingLeftNoRTL();
        int y = getY() + s.getPaddingTop();
        int w = getWidth() - s.getHorizontalPadding();
        int h = getHeight() - s.getVerticalPadding();
        int cell = Math.max(1, Math.min(w / stars, h));
        int top = y + (h - cell) / 2;
        Font font = FontImage.getMaterialDesignFont().derive(cell, Font.STYLE_PLAIN);
        String glyph = String.valueOf(FontImage.MATERIAL_STAR);
        int gw = font.stringWidth(glyph);
        int gy = top + (cell - font.getHeight()) / 2;
        int fill = Palette.accent(this, "RatingBar");
        int empty = Palette.track(this, "RatingBar");
        boolean rtl = isRTL();
        Font oldFont = g.getFont();
        int oldColor = g.getColor();
        int alpha = g.concatenateAlpha(s.getFgAlpha());
        g.setFont(font);
        int cx = g.getClipX();
        int cy = g.getClipY();
        int cw = g.getClipWidth();
        int ch = g.getClipHeight();
        for (int i = 0; i < stars; i++) {
            int slot = rtl ? stars - 1 - i : i;
            int sx = x + slot * cell + (cell - gw) / 2;
            g.setColor(empty);
            g.drawString(glyph, sx, gy);
            float part = Math.max(0f, Math.min(1f, value - i));
            if (part > 0f) {
                int pw = Math.round(gw * part);
                g.setColor(fill);
                g.clipRect(rtl ? sx + gw - pw : sx, top, pw, cell);
                g.drawString(glyph, sx, gy);
                g.setClip(cx, cy, cw, ch);
            }
        }
        g.setFont(oldFont);
        g.setColor(oldColor);
        g.setAlpha(alpha);
    }

    @Override
    public String getAccessibilityText() {
        String t = super.getAccessibilityText();
        if (t != null && t.length() > 0) {
            return t;
        }
        return valueText();
    }
}
