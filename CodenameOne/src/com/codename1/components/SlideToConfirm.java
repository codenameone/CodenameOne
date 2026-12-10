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
import com.codename1.ui.Graphics;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.util.EventDispatcher;

/// A track with a knob the user drags to the end to confirm an action, so a
/// stray tap cannot trigger it.
///
/// ```java
/// SlideToConfirm pay = new SlideToConfirm("Slide to pay");
/// pay.addActionListener(e -> Log.p("Paid"));
/// ```
///
/// Letting go before the end slides the knob back. Once confirmed it stays at
/// the end, and further drags do nothing, until `reset()`. The track uses the
/// UIID `SlideToConfirm`: its accent colour fills the part passed and the
/// knob.
public class SlideToConfirm extends Component {
    private String text;
    private float position;
    private boolean dragging;
    private boolean confirmed;
    private int grabOffset;
    private final EventDispatcher listeners = new EventDispatcher();

    /// A slider with the given hint text.
    ///
    /// #### Parameters
    ///
    /// - `text`: the hint shown on the track
    public SlideToConfirm(String text) {
        this.text = text == null ? "" : text;
        setUIID(Palette.uiid(this, "SlideToConfirm", "Container"));
        setFocusable(false);
    }

    /// The hint text.
    public String getText() {
        return text;
    }

    /// Sets the hint text.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text
    public void setText(String text) {
        this.text = text == null ? "" : text;
        setShouldCalcPreferredSize(true);
        repaint();
    }

    /// True once the knob reached the end.
    public boolean isConfirmed() {
        return confirmed;
    }

    /// How far the knob is, from 0 at the start to 1 at the end.
    public float getPosition() {
        return position;
    }

    /// Moves the knob back to the start and allows another confirmation.
    public void reset() {
        confirmed = false;
        dragging = false;
        position = 0;
        repaint();
    }

    /// Adds a listener told when the user confirms.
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

    private int knobSize() {
        return Math.max(1, getHeight() - getStyle().getVerticalPadding());
    }

    private int travel() {
        return Math.max(1, getWidth() - getStyle().getHorizontalPadding() - knobSize());
    }

    private int knobX() {
        return getX() + getStyle().getPaddingLeftNoRTL() + (int) (travel() * position);
    }

    @Override
    public void pointerPressed(int x, int y) {
        super.pointerPressed(x, y);
        if (confirmed) {
            return;
        }
        int localX = x - getAbsoluteX() + getX();
        int k = knobX();
        if (localX >= k - knobSize() / 2 && localX <= k + knobSize() * 3 / 2) {
            dragging = true;
            grabOffset = localX - k;
        }
    }

    @Override
    public void pointerDragged(int x, int y) {
        super.pointerDragged(x, y);
        if (!dragging || confirmed) {
            return;
        }
        int localX = x - getAbsoluteX() + getX();
        int offset = localX - grabOffset - getX() - getStyle().getPaddingLeftNoRTL();
        position = Math.max(0f, Math.min(1f, offset / (float) travel()));
        repaint();
    }

    @Override
    public void pointerReleased(int x, int y) {
        super.pointerReleased(x, y);
        if (!dragging) {
            return;
        }
        dragging = false;
        release();
    }

    // Settles the knob where the drag ended: confirmed past nine tenths of
    // the way, back at the start otherwise.
    void release() {
        if (position >= 0.9f) {
            confirm();
        } else {
            position = 0;
            repaint();
        }
    }

    // Puts the knob at a position as a drag would, for tests.
    void dragTo(float p) {
        if (!confirmed) {
            position = Math.max(0f, Math.min(1f, p));
        }
    }

    private void confirm() {
        if (confirmed) {
            return;
        }
        confirmed = true;
        position = 1f;
        repaint();
        listeners.fireActionEvent(new ActionEvent(this));
    }

    @Override
    protected boolean isStickyDrag() {
        return true;
    }

    @Override
    protected Dimension calcPreferredSize() {
        Font f = getStyle().getFont();
        int h = Math.max(f.getHeight() * 2, CN.convertToPixels(10f));
        int w = f.stringWidth(text) + h * 3;
        return new Dimension(w + getStyle().getHorizontalPadding(), h + getStyle().getVerticalPadding());
    }

    @Override
    public void paint(Graphics g) {
        int px = getX() + getStyle().getPaddingLeftNoRTL();
        int py = getY() + getStyle().getPaddingTop();
        int w = getWidth() - getStyle().getHorizontalPadding();
        int h = knobSize();
        int accent = Palette.accent(this, "SlideToConfirm");
        g.setColor(Palette.track(this, "SlideToConfirm"));
        g.fillRoundRect(px, py, w, h, h, h);
        int k = knobX();
        g.setColor(Palette.blend(Palette.track(this, "SlideToConfirm"), accent, 0.35f));
        g.fillRoundRect(px, py, k - px + h, h, h, h);
        Font f = getStyle().getFont();
        g.setFont(f);
        g.setColor(Palette.text(this));
        int alpha = g.getAlpha();
        g.setAlpha((int) (alpha * (1f - position)));
        g.drawString(text, px + (w - f.stringWidth(text)) / 2, py + (h - f.getHeight()) / 2);
        g.setAlpha(alpha);
        g.setColor(accent);
        g.fillArc(k, py, h, h, 0, 360);
    }
}
