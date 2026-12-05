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

import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Painter;
import com.codename1.ui.animations.Animation;
import com.codename1.ui.geom.Rectangle;

/// A burst of confetti over the whole form, for celebrating a finished task.
///
/// ```java
/// Form form = new Form("Done", BoxLayout.y());
/// Button finish = new Button("Finish");
/// finish.addActionListener(e -> Confetti.burst(form));
/// form.add(finish);
/// form.show();
/// ```
///
/// The pieces are painted in the form's glass pane, so they cover everything
/// and take no touches. They shoot up from the bottom center, flutter down
/// and are gone after about three seconds, when the glass pane the form had
/// before is put back.
public final class Confetti implements Painter, Animation {
    private static final int[] COLORS = {0xef4444, 0xf59e0b, 0x22c55e, 0x3b82f6, 0xa855f7, 0xec4899};
    private static final long DURATION = 3000;

    private final float[] x;
    private final float[] y;
    private final float[] vx;
    private final float[] vy;
    private final float[] spin;
    private final float[] angle;
    private final int[] color;
    private final int[] size;
    private final int height;
    private long elapsed;
    private long last;
    private Form form;
    private Painter previous;
    private boolean finished;

    Confetti(int count, int width, int height, long seed) {
        this.height = height;
        x = new float[count];
        y = new float[count];
        vx = new float[count];
        vy = new float[count];
        spin = new float[count];
        angle = new float[count];
        color = new int[count];
        size = new int[count];
        long s = seed;
        int unit = Math.max(4, Math.min(width, height) / 60);
        for (int i = 0; i < count; i++) {
            s = next(s);
            float a = rand(s);
            s = next(s);
            float b = rand(s);
            s = next(s);
            float c = rand(s);
            x[i] = width / 2f;
            y[i] = height;
            // Up, spread over a cone, fast enough to reach most of the screen.
            vx[i] = (a - 0.5f) * width * 1.2f;
            vy[i] = -(0.9f + b * 0.8f) * height;
            spin[i] = (c - 0.5f) * 20f;
            color[i] = COLORS[i % COLORS.length];
            size[i] = unit + (int) (unit * c);
        }
    }

    private static long next(long s) {
        return (s * 0x5DEECE66DL + 0xBL) & ((1L << 48) - 1);
    }

    private static float rand(long s) {
        return (int) (s >>> 24) / (float) (1 << 24);
    }

    /// Shoots 120 pieces of confetti over a form.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form to cover
    ///
    /// #### Returns
    ///
    /// the burst, which removes itself when it ends
    public static Confetti burst(Form form) {
        return burst(form, 120);
    }

    /// Shoots confetti over a form.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form to cover
    /// - `count`: the number of pieces
    ///
    /// #### Returns
    ///
    /// the burst, which removes itself when it ends
    public static Confetti burst(Form form, int count) {
        Confetti c = new Confetti(count, Math.max(1, form.getWidth()), Math.max(1, form.getHeight()),
                System.currentTimeMillis());
        c.form = form;
        c.previous = form.getGlassPane();
        c.last = System.currentTimeMillis();
        form.setGlassPane(c);
        form.registerAnimated(c);
        return c;
    }

    /// The number of pieces.
    public int getParticleCount() {
        return x.length;
    }

    /// True once the burst has ended and removed itself.
    public boolean isFinished() {
        return finished;
    }

    /// Ends the burst at once.
    public void stop() {
        if (finished) {
            return;
        }
        finished = true;
        if (form != null) {
            form.deregisterAnimated(this);
            Painter gp = form.getGlassPane();
            if (gp == this) { //NOPMD CompareObjectsWithEquals
                form.setGlassPane(previous);
            } else {
                // A later burst sits on top and will restore what it saw,
                // which is this one: unlink it from that chain instead, so a
                // finished burst is never put back.
                while (gp instanceof Confetti) {
                    Confetti c = (Confetti) gp;
                    if (c.previous == this) { //NOPMD CompareObjectsWithEquals
                        c.previous = previous;
                        break;
                    }
                    gp = c.previous;
                }
            }
            form.repaint();
        }
    }

    // Moves the pieces on by a time, and answers whether any is left.
    boolean step(long millis) {
        elapsed += millis;
        float t = millis / 1000f;
        float gravity = height * 1.6f;
        boolean alive = false;
        for (int i = 0; i < x.length; i++) {
            vy[i] += gravity * t;
            // Air slows them, more so sideways, as paper flutters.
            vx[i] *= 1f - Math.min(1f, 1.5f * t);
            if (vy[i] > height * 0.25f) {
                vy[i] = height * 0.25f;
            }
            x[i] += vx[i] * t;
            y[i] += vy[i] * t;
            angle[i] += spin[i] * t;
            if (y[i] < height + size[i] * 2) {
                alive = true;
            }
        }
        return alive && elapsed < DURATION;
    }

    @Override
    public boolean animate() {
        if (finished) {
            return false;
        }
        long now = System.currentTimeMillis();
        long dt = Math.min(100, Math.max(0, now - last));
        last = now;
        if (!step(dt)) {
            stop();
            return false;
        }
        if (form != null) {
            form.repaint();
        }
        return false;
    }

    @Override
    public void paint(Graphics g) {
        paint(g, null);
    }

    @Override
    public void paint(Graphics g, Rectangle rect) {
        int alpha = g.getAlpha();
        for (int i = 0; i < x.length; i++) {
            g.setColor(color[i]);
            // The width follows the turn of the piece, which reads as flutter.
            int w = Math.max(1, (int) (size[i] * Math.abs(Math.cos(angle[i]))));
            g.fillRect((int) x[i] - w / 2, (int) y[i], w, size[i] / 2 + 1);
        }
        g.setAlpha(alpha);
    }
}
