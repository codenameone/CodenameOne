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
package com.codenameone.examples.plaza.ui;

import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Font;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.plaf.Style;
import com.codenameone.examples.plaza.feed.Network;

/// The reader's level and how far it is to the next, in the home screen's
/// title bar: a chip with the level, a track that fills, and the points as
/// they arrive rising out of it.
///
/// The fill eases to its new length rather than jumping, so a stream of small
/// gains reads as the bar growing; reaching a level runs it to the end, starts
/// it again from empty and makes the chip glow for a moment.
public final class XpBar extends Component implements Xp.Listener {
    private static final int EASE_MILLIS = 650;
    private static final int RISE_MILLIS = 1100;

    private float shown = -1f;
    private float from;
    private float to;
    private long easing;
    private boolean wrap;
    private int risen;
    private long rising;
    private long glowing;

    public XpBar() {
        setUIID("PzXp");
        setName("xp");
    }

    @Override
    protected void initComponent() {
        super.initComponent();
        Xp.listen(this);
        Form form = getComponentForm();
        if (form != null) {
            form.registerAnimated(this);
        }
    }

    @Override
    protected void deinitialize() {
        Xp.forget(this);
        Form form = getComponentForm();
        if (form != null) {
            form.deregisterAnimated(this);
        }
        super.deinitialize();
    }

    @Override
    public void changed(int gained, boolean levelled) {
        long now = System.currentTimeMillis();
        from = current(now);
        to = Xp.progress(Xp.points());
        wrap = levelled;
        easing = now;
        risen = gained;
        rising = now;
        if (levelled) {
            glowing = now;
        }
    }

    private float current(long now) {
        if (shown < 0) {
            shown = Xp.progress(Xp.points());
            from = shown;
            to = shown;
            return shown;
        }
        if (easing == 0) {
            return to;
        }
        float t = Math.min(1f, (now - easing) / (float) EASE_MILLIS);
        float eased = 1f - (1f - t) * (1f - t) * (1f - t);
        if (wrap) {
            // To the end of the old level in the first half, then from empty.
            if (eased < 0.5f) {
                return from + (1f - from) * eased * 2f;
            }
            return to * (eased - 0.5f) * 2f;
        }
        return from + (to - from) * eased;
    }

    @Override
    public boolean animate() {
        long now = System.currentTimeMillis();
        boolean moving = easing != 0 && now - easing < EASE_MILLIS + 50
                || rising != 0 && now - rising < RISE_MILLIS
                || glowing != 0 && now - glowing < 1600;
        if (!moving) {
            easing = 0;
        }
        return moving;
    }

    @Override
    protected Dimension calcPreferredSize() {
        Style style = getStyle();
        return new Dimension(CN.convertToPixels(34f) + style.getHorizontalPadding(),
                CN.convertToPixels(7.5f) + style.getVerticalPadding());
    }

    @Override
    public void paint(Graphics g) {
        Style style = getStyle();
        long now = System.currentTimeMillis();
        shown = current(now);
        int x = getX() + style.getPaddingLeftNoRTL();
        int y = getY() + style.getPaddingTop();
        int w = getWidth() - style.getHorizontalPadding();
        int h = getHeight() - style.getVerticalPadding();
        if (w <= 0 || h <= 0) {
            return;
        }
        int points = Xp.points();
        int level = Xp.level(points);
        int primary = Network.primary();
        int alpha = g.getAlpha();
        g.setAntiAliased(true);
        Font font = style.getFont();
        g.setFont(font);

        // The chip: the level number in a disc of the network's colour, at the
        // start of the line -- the right in Hebrew, where the track fills
        // from the right as well.
        boolean rtl = isRTL();
        int chip = h;
        int chipX = rtl ? x + w - chip : x;
        float glow = glowing == 0 ? 0f : Math.max(0f, 1f - (now - glowing) / 1600f);
        if (glow > 0f) {
            int halo = (int) (chip * (1f + 0.5f * glow));
            g.setColor(0xffc83d);
            g.setAlpha((int) (160 * glow));
            g.fillArc(chipX + chip / 2 - halo / 2, y + chip / 2 - halo / 2, halo, halo, 0, 360);
            g.setAlpha(alpha);
        }
        g.setColor(glow > 0f ? 0xf5a400 : primary);
        g.fillArc(chipX, y, chip, chip, 0, 360);
        g.setColor(0xffffff);
        String number = String.valueOf(level);
        g.drawString(number, chipX + (chip - font.stringWidth(number)) / 2, y + (chip - font.getHeight()) / 2);

        // The name and the points, over a track that fills.
        int gap = chip + CN.convertToPixels(1.6f);
        int left = rtl ? x : x + gap;
        int width = Math.max(1, w - gap);
        int track = Math.max(4, CN.convertToPixels(1.4f));
        int trackY = y + h - track - CN.convertToPixels(0.6f);
        String words = glow > 0f ? Lang.tr("Level up!") + " " + Xp.name(level)
                : Xp.next(points) <= points
                // The top level has no next one to count towards.
                ? Xp.name(level) + "  " + points + " XP"
                : Xp.name(level) + "  " + points + " / " + Xp.next(points) + " XP";
        g.setColor(style.getFgColor());
        g.drawString(words, rtl ? left + width - font.stringWidth(words) : left,
                trackY - font.getHeight() - CN.convertToPixels(0.4f));
        g.setColor(0xe2e8f0);
        g.fillRoundRect(left, trackY, width, track, track, track);
        int filled = (int) (width * Math.max(0f, Math.min(1f, shown)));
        if (filled > 0) {
            g.setColor(glow > 0f ? 0xf5a400 : primary);
            int bar = Math.max(track, filled);
            g.fillRoundRect(rtl ? left + width - bar : left, trackY, bar, track, track, track);
        }

        // The points just earned, rising from the end of the fill and fading.
        if (rising != 0 && now - rising < RISE_MILLIS) {
            float t = (now - rising) / (float) RISE_MILLIS;
            String plus = "+" + risen;
            g.setColor(0x16a34a);
            g.setAlpha((int) (255 * (1f - t)));
            int px = rtl ? Math.max(left, left + width - filled - font.stringWidth(plus))
                    : Math.min(left + filled, x + w - font.stringWidth(plus));
            g.drawString(plus, px, trackY - font.getHeight() - (int) (CN.convertToPixels(4f) * t));
            g.setAlpha(alpha);
        }
    }
}
