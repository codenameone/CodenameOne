/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.gallery;

import com.codename1.gaming.platformer.Input;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.geom.Dimension;

/// The keys or controller buttons a run is pressing, drawn as the device
/// itself: key caps for a keyboard, a pad for a controller. Each lights up on
/// the ticks its input is held. It reads the input bits the world was fed, so
/// a recorded run shows its presses exactly as a live one does.
public class InputDisplay extends Component {
    /// Draws key caps.
    public static final int KEYBOARD = 0;
    /// Draws a controller.
    public static final int GAMEPAD = 1;

    private static final int CAP = 0xe6232a3a;
    private static final int CAP_EDGE = 0xff4a5470;
    private static final int LIT = 0xffffc43d;
    private static final int TEXT = 0xffe8ecf6;
    private static final int TEXT_LIT = 0xff1b1f2c;

    private final int mode;
    private final boolean dash;
    private final boolean fire;
    private int bits;
    private final Font font;
    private final Font small;

    /// A display of `mode`, with caps for dash and fire when the game has them.
    public InputDisplay(int mode, boolean dash, boolean fire) {
        this.mode = mode;
        this.dash = dash;
        this.fire = fire;
        font = Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_MEDIUM)
                .derive(mm(3.2f), Font.STYLE_BOLD);
        small = Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_SMALL)
                .derive(mm(2.2f), Font.STYLE_BOLD);
        setFocusable(false);
    }

    private static float mm(float v) {
        return Math.max(9, CN.convertToPixels(v * 10f) / 10f * (CN.isDesktop() ? 1.6f : 1f));
    }

    private static int px(float v) {
        return (int) mm(v);
    }

    /// Sets what is held; repaints only on a change.
    public void setBits(int b) {
        if (b != bits) {
            bits = b;
            repaint();
        }
    }

    @Override
    protected Dimension calcPreferredSize() {
        int u = px(7);
        int pad = px(1.5f);
        return mode == KEYBOARD ? new Dimension(u * 6 + px(4) + 2 * pad, u * 3 + px(3.4f) + small.getHeight() + 2 * pad)
                : new Dimension(u * 6 + 2 * pad, u * 3 + 2 * pad);
    }

    @Override
    public void paint(Graphics g) {
        g.setAntiAliased(true);
        g.setAntiAliasedText(true);
        int pad = px(1.5f);
        // a backing card, so the level behind does not show through the caps
        g.setColor(0x0e111a);
        g.setAlpha(150);
        g.fillRoundRect(getX(), getY(), getWidth(), getHeight(), px(3), px(3));
        g.setAlpha(255);
        int x = getX() + pad;
        int y = getY() + pad;
        int u = px(7);
        int gap = px(0.8f);
        if (mode == KEYBOARD) {
            cap(g, x + u + gap, y, u, u, "W", null, has(Input.UP));
            cap(g, x, y + u + gap, u, u, "A", null, has(Input.LEFT));
            cap(g, x + u + gap, y + u + gap, u, u, "S", null, has(Input.DOWN));
            cap(g, x + 2 * (u + gap), y + u + gap, u, u, "D", null, has(Input.RIGHT));
            int row = y + 2 * (u + gap);
            cap(g, x, row, 3 * u + 2 * gap, u, "Space", "jump", has(Input.JUMP));
            int rx = x + 3 * (u + gap) + px(2);
            int col = 0;
            if (dash) {
                cap(g, rx + col++ * (u + gap), row, u, u, "Z", "dash", has(Input.DASH));
            }
            if (fire) {
                cap(g, rx + col * (u + gap), row, u, u, "X", "fire", has(Input.FIRE));
            }
        } else {
            int w = u * 6;
            int h = u * 3;
            g.setColor(CAP & 0xffffff);
            g.setAlpha(CAP >>> 24);
            g.fillRoundRect(x, y, w, h, h * 2 / 3, h * 2 / 3);
            g.setAlpha(255);
            g.setColor(CAP_EDGE & 0xffffff);
            g.drawRoundRect(x, y, w - 1, h - 1, h * 2 / 3, h * 2 / 3);
            // d-pad
            int s = u * 3 / 4;
            int cx = x + u * 3 / 2;
            int cy = y + h / 2;
            cap(g, cx - s / 2, cy - s * 3 / 2, s, s, "", null, has(Input.UP));
            cap(g, cx - s / 2, cy + s / 2, s, s, "", null, has(Input.DOWN));
            cap(g, cx - s * 3 / 2, cy - s / 2, s, s, "", null, has(Input.LEFT));
            cap(g, cx + s / 2, cy - s / 2, s, s, "", null, has(Input.RIGHT));
            // face buttons: A jumps, X dashes, B fires
            int fx = x + w - u * 3 / 2;
            ball(g, fx, cy + s, s, "A", has(Input.JUMP), 0xff3fbf6a);
            ball(g, fx + s, cy, s, "B", fire && has(Input.FIRE), 0xffe0534a);
            ball(g, fx - s, cy, s, "X", dash && has(Input.DASH), 0xff4a8be0);
            ball(g, fx, cy - s, s, "Y", false, 0xffe0c04a);
        }
    }

    private boolean has(int bit) {
        return (bits & bit) != 0;
    }

    private void cap(Graphics g, int x, int y, int w, int h, String label, String caption, boolean lit) {
        int r = Math.max(4, h / 4);
        int sink = lit ? px(0.4f) : 0;
        g.setColor(lit ? LIT & 0xffffff : CAP & 0xffffff);
        g.setAlpha(lit ? 255 : CAP >>> 24);
        g.fillRoundRect(x, y + sink, w, h - sink, r, r);
        g.setAlpha(255);
        g.setColor(CAP_EDGE & 0xffffff);
        g.drawRoundRect(x, y + sink, w - 1, h - sink - 1, r, r);
        if (label.length() > 0) {
            g.setColor(lit ? TEXT_LIT & 0xffffff : TEXT & 0xffffff);
            Font f = label.length() > 1 ? small : font;
            g.setFont(f);
            g.drawString(label, x + (w - f.stringWidth(label)) / 2, y + sink + (h - sink - f.getHeight()) / 2);
        }
        if (caption != null) {
            // what the key does, under it
            g.setFont(small);
            g.setColor(lit ? LIT & 0xffffff : 0x9aa3ba);
            g.drawString(caption, x + (w - small.stringWidth(caption)) / 2, y + h + px(0.6f));
        }
    }

    private void ball(Graphics g, int cx, int cy, int d, String label, boolean lit, int color) {
        int dd = lit ? d * 92 / 100 : d;
        g.setColor(lit ? LIT & 0xffffff : color & 0xffffff);
        g.setAlpha(lit ? 255 : 170);
        g.fillArc(cx - dd / 2, cy - dd / 2, dd, dd, 0, 360);
        g.setAlpha(255);
        g.setColor(lit ? TEXT_LIT & 0xffffff : TEXT & 0xffffff);
        g.setFont(small);
        g.drawString(label, cx - small.stringWidth(label) / 2, cy - small.getHeight() / 2);
    }
}
