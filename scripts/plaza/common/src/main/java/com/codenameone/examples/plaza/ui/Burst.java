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

import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Font;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Painter;
import com.codename1.ui.animations.Animation;
import com.codename1.ui.geom.Rectangle;

import java.util.Random;

/// The reward for a tap: a few copies of an icon fly out of the button that was
/// pressed, a ring opens around it and everything fades, in about half a second.
///
/// It is painted on the form's glass pane, like `Confetti`, so it covers the
/// screen without moving a single component -- the bar below stays exactly
/// where it was, which is what keeps a feed from twitching under the thumb.
public final class Burst implements Painter, Animation {
    private static final long DURATION = 650;
    private static final Random RANDOM = new Random();

    private final Form form;
    private final Painter previous;
    private final char icon;
    private final int color;
    private final int cx;
    private final int cy;
    private final float[] dx;
    private final float[] dy;
    private final float[] spin;
    private final Font small;
    private final Font big;
    private final boolean hero;
    private final long start = System.currentTimeMillis();
    private boolean finished;

    private Burst(Form form, char icon, int color, int cx, int cy, int count, boolean hero) {
        this.form = form;
        this.previous = form.getGlassPane();
        this.icon = icon;
        this.color = color;
        this.cx = cx;
        this.cy = cy;
        this.hero = hero;
        dx = new float[count];
        dy = new float[count];
        spin = new float[count];
        float reach = Display.getInstance().convertToPixels(hero ? 14f : 7f);
        for (int iter = 0; iter < count; iter++) {
            double angle = -Math.PI / 2 + (RANDOM.nextDouble() - 0.5) * Math.PI * 1.5;
            float distance = reach * (0.55f + RANDOM.nextFloat() * 0.45f);
            dx[iter] = (float) Math.cos(angle) * distance;
            dy[iter] = (float) Math.sin(angle) * distance;
            spin[iter] = (RANDOM.nextFloat() - 0.5f) * 0.6f;
        }
        Font material = FontImage.getMaterialDesignFont();
        small = material.derive(Display.getInstance().convertToPixels(hero ? 4f : 2.4f), Font.STYLE_PLAIN);
        big = material.derive(Display.getInstance().convertToPixels(hero ? 22f : 5f), Font.STYLE_PLAIN);
    }

    /// Fires out of a component, in its colour.
    public static void from(Component source, char icon, int color) {
        Form form = source == null ? null : source.getComponentForm();
        if (form == null) {
            return;
        }
        int x = source.getAbsoluteX() - form.getAbsoluteX() + source.getWidth() / 4;
        int y = source.getAbsoluteY() - form.getAbsoluteY() + source.getHeight() / 2;
        start(new Burst(form, icon, color, x, y, 7, false));
    }

    /// The big one: an icon that swells in the middle of a component and goes,
    /// as a double tap on a picture does.
    public static void over(Component target, char icon, int color) {
        Form form = target == null ? null : target.getComponentForm();
        if (form == null) {
            return;
        }
        int x = target.getAbsoluteX() - form.getAbsoluteX() + target.getWidth() / 2;
        int y = target.getAbsoluteY() - form.getAbsoluteY() + target.getHeight() / 2;
        start(new Burst(form, icon, color, x, y, 10, true));
    }

    private static void start(Burst burst) {
        burst.form.setGlassPane(burst);
        burst.form.registerAnimated(burst);
        burst.form.repaint();
    }

    @Override
    public boolean animate() {
        if (finished) {
            return false;
        }
        if (System.currentTimeMillis() - start >= DURATION) {
            finished = true;
            form.deregisterAnimated(this);
            if (form.getGlassPane() == this) { //NOPMD CompareObjectsWithEquals
                form.setGlassPane(previous);
            }
        }
        form.repaint();
        return false;
    }

    @Override
    public void paint(Graphics g) {
        paint(g, null);
    }

    @Override
    public void paint(Graphics g, Rectangle rect) {
        if (previous != null) {
            previous.paint(g, rect);
        }
        float t = Math.min(1f, (System.currentTimeMillis() - start) / (float) DURATION);
        // Out fast, then drift: an ease-out cubic.
        float out = 1f - (1f - t) * (1f - t) * (1f - t);
        int alpha = g.getAlpha();
        boolean aa = g.isAntiAliased();
        g.setAntiAliased(true);
        g.setColor(color);
        String glyph = String.valueOf(icon);
        // The ring.
        int ring = (int) (Display.getInstance().convertToPixels(hero ? 18f : 5f) * out);
        g.setAlpha((int) (160 * (1f - t)));
        g.drawArc(cx - ring, cy - ring, ring * 2, ring * 2, 0, 360);
        // The swell: bigger than life, then back and gone.
        float swell = t < 0.35f ? t / 0.35f * 1.15f : 1.15f - (t - 0.35f) * 0.4f;
        g.setAlpha((int) (255 * (1f - t) * (hero ? 0.9f : 0.75f)));
        g.setFont(big);
        int w = big.stringWidth(glyph);
        int h = big.getHeight();
        if (hero) {
            float scale = Math.max(0.05f, swell);
            g.scale(scale, scale);
            g.drawString(glyph, (int) (cx / scale - w / 2f), (int) (cy / scale - h / 2f));
            g.resetAffine();
        }
        g.setFont(small);
        int sw = small.stringWidth(glyph);
        int sh = small.getHeight();
        for (int iter = 0; iter < dx.length; iter++) {
            int px = (int) (cx + dx[iter] * out + spin[iter] * 40 * t);
            int py = (int) (cy + dy[iter] * out + t * t * Display.getInstance().convertToPixels(3f));
            g.setAlpha((int) (255 * (1f - t)));
            g.drawString(glyph, px - sw / 2, py - sh / 2);
        }
        g.setAlpha(alpha);
        g.setAntiAliased(aa);
    }
}
