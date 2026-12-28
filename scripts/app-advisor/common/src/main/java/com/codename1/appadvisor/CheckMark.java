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
package com.codename1.appadvisor;

import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Stroke;
import com.codename1.ui.animations.Motion;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.geom.GeneralPath;

/// The mark of the finding being fixed: a cross that turns into a check mark once the rule passes.
final class CheckMark extends Component {
    private static final int TIME = 900;
    /// Where the check mark's strokes meet and end, in hundredths of the disc.
    private static final int[] CHECK = {28, 52, 44, 68, 73, 36};

    private final int open;
    private final int fixed;
    private Motion motion;
    /// The form that animates it, while one does.
    private Form animated;
    private boolean done;

    /// @param outcome the finding's, for the colour of the cross
    CheckMark(String outcome) {
        setUIID("AdvisorIcon" + outcome);
        open = getUIManager().getComponentStyle("AdvisorIcon" + outcome).getFgColor();
        fixed = getUIManager().getComponentStyle("AdvisorIconPASS").getFgColor();
        setAccessibilityText("Open");
    }

    /// Turns the cross into the check mark.
    void fix() {
        done = true;
        setAccessibilityText("Fixed");
        motion = Motion.createEaseInOutMotion(0, 100, TIME);
        motion.start();
        animated = getComponentForm();
        if (animated != null) {
            animated.registerAnimated(this);
        }
        repaint();
    }

    /// Back to the cross, when the change is taken back.
    void reopen() {
        done = false;
        stop();
        setAccessibilityText("Open");
        repaint();
    }

    boolean isFixed() {
        return done;
    }

    /// Once it is off the screen there is no form to ask any more, and the form would keep it.
    @Override
    protected void deinitialize() {
        stop();
        super.deinitialize();
    }

    private void stop() {
        motion = null;
        if (animated != null) {
            animated.deregisterAnimated(this);
            animated = null;
        }
    }

    @Override
    public boolean animate() {
        boolean more = super.animate();
        if (motion == null) {
            return more;
        }
        if (motion.isFinished()) {
            stop();
        }
        return true;
    }

    @Override
    protected Dimension calcPreferredSize() {
        int s = Display.getInstance().convertToPixels(11);
        return new Dimension(s, s);
    }

    @Override
    public void paint(Graphics g) {
        int t = done ? motion == null ? 100 : motion.getValue() : 0;
        int size = Math.min(getWidth(), getHeight());
        int cx = getX() + getWidth() / 2;
        int cy = getY() + getHeight() / 2;
        boolean smooth = g.isAntiAliased();
        int color = g.getColor();
        int alpha = g.getAlpha();
        g.setAntiAliased(true);
        // The disc jumps a little past its size half way, and a ring runs out of it.
        double jump = Math.sin(Math.PI * t / 100) * 0.14;
        int d = (int) (size * (0.72 + jump));
        g.setColor(mix(open, fixed, t));
        if (t > 0 && t < 100) {
            int ring = (int) (size * (0.72 + 0.28 * t / 100));
            g.setAlpha(alpha * (100 - t) / 200);
            g.fillArc(cx - ring / 2, cy - ring / 2, ring, ring, 0, 360);
            g.setAlpha(alpha);
        }
        g.fillArc(cx - d / 2, cy - d / 2, d, d, 0, 360);
        g.setColor(0xffffff);
        Stroke stroke = new Stroke(Math.max(1.5f, d * 0.09f), Stroke.CAP_ROUND, Stroke.JOIN_ROUND, 1);
        if (t < 40) {
            float half = d * 0.17f * (40 - t) / 40;
            GeneralPath p = new GeneralPath();
            p.moveTo(cx - half, cy - half);
            p.lineTo(cx + half, cy + half);
            p.moveTo(cx + half, cy - half);
            p.lineTo(cx - half, cy + half);
            g.drawShape(p, stroke);
        } else {
            draw(g, stroke, cx - d / 2f, cy - d / 2f, d / 100f, (t - 40) / 60f);
        }
        g.setColor(color);
        g.setAlpha(alpha);
        g.setAntiAliased(smooth);
    }

    /// The check mark, written as far as `part` of its length.
    private static void draw(Graphics g, Stroke stroke, float x, float y, float unit, float part) {
        GeneralPath p = new GeneralPath();
        float first = Math.min(1, part * 3);
        p.moveTo(x + CHECK[0] * unit, y + CHECK[1] * unit);
        p.lineTo(x + (CHECK[0] + (CHECK[2] - CHECK[0]) * first) * unit, y + (CHECK[1] + (CHECK[3] - CHECK[1]) * first) * unit);
        if (part > 1 / 3f) {
            float second = (part - 1 / 3f) * 1.5f;
            p.lineTo(x + (CHECK[2] + (CHECK[4] - CHECK[2]) * second) * unit,
                    y + (CHECK[3] + (CHECK[5] - CHECK[3]) * second) * unit);
        }
        g.drawShape(p, stroke);
    }

    private static int mix(int a, int b, int t) {
        int out = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int x = a >> shift & 0xff;
            int y = b >> shift & 0xff;
            out |= x + (y - x) * t / 100 << shift;
        }
        return out;
    }
}
