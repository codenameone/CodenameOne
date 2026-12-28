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
import com.codename1.ui.animations.Motion;
import com.codename1.ui.geom.Dimension;

/// How much of the review is settled. It moves to a new value rather than jumping there.
final class ProgressBar extends Component {
    private static final int TIME = 700;
    private int value;
    private Motion motion;
    /// The form that animates it, while one does.
    private Form animated;

    /// @param value the part that is settled, in thousandths
    ProgressBar(int value) {
        setUIID("AdvisorProgress");
        this.value = value;
    }

    void moveTo(int to) {
        motion = Motion.createEaseInOutMotion(value, to, TIME);
        motion.start();
        value = to;
        animated = getComponentForm();
        if (animated != null) {
            animated.registerAnimated(this);
        }
    }

    int getValue() {
        return value;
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
        return new Dimension(Display.getInstance().convertToPixels(40), Display.getInstance().convertToPixels(1.4f));
    }

    @Override
    public void paint(Graphics g) {
        int h = getHeight();
        int color = g.getColor();
        int at = motion == null ? value : motion.getValue();
        g.setColor(getStyle().getFgColor());
        int w = Math.max(at == 0 ? 0 : h, getWidth() * at / 1000);
        g.fillRoundRect(getX(), getY(), w, h, h, h);
        g.setColor(color);
    }
}
