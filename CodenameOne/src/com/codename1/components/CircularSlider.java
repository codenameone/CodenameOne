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
import com.codename1.ui.Graphics;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.util.EventDispatcher;
import com.codename1.util.MathUtil;

/// A round slider: a value picked by dragging a thumb along an arc, as on a
/// thermostat or a volume knob.
///
/// ```java
/// CircularSlider dial = new CircularSlider(0, 100);
/// dial.setValue(40);
/// dial.addActionListener(e -> Log.p("Value " + dial.getValue()));
/// ```
///
/// Angles are in degrees, with 0 at three o'clock and positive values counter
/// clockwise, the convention of `Graphics.drawArc`. The default arc starts at 225
/// (lower left) and sweeps -270 degrees, clockwise over the top to the lower right.
/// A tap or drag anywhere on the component moves the thumb to the nearest point of
/// the arc. Left/down and right/up keys change the value by one step. The filled
/// part uses the accent colour of the UIID `CircularSlider`, the rest a track colour.
public class CircularSlider extends Component {
    private final int min;
    private final int max;
    private int value;
    private int step = 1;
    private int startAngle = 225;
    private int sweepAngle = -270;
    private boolean editable = true;
    private final EventDispatcher listeners = new EventDispatcher();

    /// A slider from 0 to 100.
    public CircularSlider() {
        this(0, 100);
    }

    /// A slider over a range.
    ///
    /// #### Parameters
    ///
    /// - `min`: the smallest value
    ///
    /// - `max`: the largest value, greater than `min`
    public CircularSlider(int min, int max) {
        if (max <= min) {
            throw new IllegalArgumentException("max must be greater than min");
        }
        this.min = min;
        this.max = max;
        this.value = min;
        setUIID(Palette.uiid(this, "CircularSlider", "Container"));
        setFocusable(true);
    }

    /// The smallest value.
    ///
    /// #### Returns
    ///
    /// the minimum
    public int getMin() {
        return min;
    }

    /// The largest value.
    ///
    /// #### Returns
    ///
    /// the maximum
    public int getMax() {
        return max;
    }

    /// The current value.
    ///
    /// #### Returns
    ///
    /// a value from `#getMin()` to `#getMax()`
    public int getValue() {
        return value;
    }

    /// Sets the value without notifying listeners.
    ///
    /// #### Parameters
    ///
    /// - `value`: the value, clamped to the range
    public void setValue(int value) {
        int v = Math.max(min, Math.min(max, value));
        if (v != this.value) {
            this.value = v;
            repaint();
        }
    }

    /// Sets the amount a key press changes the value and the granularity of a drag.
    ///
    /// #### Parameters
    ///
    /// - `step`: a positive step
    public void setStep(int step) {
        if (step <= 0) {
            throw new IllegalArgumentException("The step must be positive");
        }
        this.step = step;
    }

    /// The step.
    ///
    /// #### Returns
    ///
    /// the amount a key press changes the value
    public int getStep() {
        return step;
    }

    /// Sets the arc the thumb travels along.
    ///
    /// #### Parameters
    ///
    /// - `startAngle`: where the minimum sits, in degrees, 0 at three o'clock
    ///
    /// - `sweepAngle`: the extent of the arc; negative runs clockwise. Its magnitude is 1 to 360
    public void setArc(int startAngle, int sweepAngle) {
        if (sweepAngle == 0 || Math.abs(sweepAngle) > 360) {
            throw new IllegalArgumentException("The sweep must be 1 to 360 degrees either way");
        }
        this.startAngle = startAngle;
        this.sweepAngle = sweepAngle;
        repaint();
    }

    /// Where the arc starts.
    ///
    /// #### Returns
    ///
    /// the start angle in degrees
    public int getStartAngle() {
        return startAngle;
    }

    /// The extent of the arc.
    ///
    /// #### Returns
    ///
    /// the sweep in degrees, negative for clockwise
    public int getSweepAngle() {
        return sweepAngle;
    }

    /// Whether the user can change the value.
    ///
    /// #### Parameters
    ///
    /// - `editable`: false to make the slider display only
    public void setEditable(boolean editable) {
        this.editable = editable;
        setFocusable(editable);
    }

    /// Whether the user can change the value.
    ///
    /// #### Returns
    ///
    /// true unless turned off
    @Override
    public boolean isEditable() {
        return editable;
    }

    /// Listens for the user changing the value.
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

    /// The value at an angle, snapped to the step. An angle outside the arc goes to
    /// the nearer end.
    ///
    /// #### Parameters
    ///
    /// - `angle`: degrees, 0 at three o'clock, counter clockwise
    ///
    /// #### Returns
    ///
    /// the value the thumb would show there
    public int valueAtAngle(double angle) {
        double sweep = Math.abs(sweepAngle);
        double d = sweepAngle < 0 ? startAngle - angle : angle - startAngle;
        d = d % 360;
        if (d < 0) {
            d += 360;
        }
        if (d > sweep) {
            // Past the end: snap to whichever end is nearer, going round either way.
            d = d - sweep < 360 - d ? sweep : 0;
        }
        double raw = (max - min) * d / sweep;
        int snapped = min + (int) Math.floor(raw / step + 0.5) * step;
        return Math.max(min, Math.min(max, snapped));
    }

    /// The angle of the thumb for a value.
    ///
    /// #### Parameters
    ///
    /// - `v`: a value in the range
    ///
    /// #### Returns
    ///
    /// degrees, 0 at three o'clock, counter clockwise
    public double angleForValue(int v) {
        return startAngle + sweepAngle * (double) (v - min) / (max - min);
    }

    private void userSet(int v) {
        if (!editable) {
            return;
        }
        int old = value;
        setValue(v);
        if (old != value) {
            listeners.fireActionEvent(new ActionEvent(this));
        }
    }

    private void track(int x, int y, boolean dragging) {
        int cx = getAbsoluteX() + getWidth() / 2;
        int cy = getAbsoluteY() + getHeight() / 2;
        if (x == cx && y == cy) {
            return;
        }
        double a = Math.toDegrees(MathUtil.atan2(cy - y, x - cx));
        int v = valueAtAngle(a);
        userSet(dragging ? dragTarget(v) : v);
    }

    /// During a drag, a jump of more than half the range is the finger
    /// crossing the seam where the arc's two ends meet -- on a full circle
    /// they are the same point -- so the value pins to the end it was
    /// nearer to instead of flipping between `min` and `max`.
    int dragTarget(int v) {
        if (Math.abs(v - value) * 2 > max - min) {
            return value * 2 > max + min ? max : min;
        }
        return v;
    }

    @Override
    public void pointerPressed(int x, int y) {
        super.pointerPressed(x, y);
        track(x, y, false);
    }

    @Override
    public void pointerDragged(int x, int y) {
        super.pointerDragged(x, y);
        track(x, y, true);
    }

    @Override
    public void keyReleased(int keyCode) {
        int game = Display.getInstance().getGameAction(keyCode);
        if (game == Display.GAME_RIGHT || game == Display.GAME_UP) {
            userSet(value + step);
            return;
        }
        if (game == Display.GAME_LEFT || game == Display.GAME_DOWN) {
            userSet(value - step);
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
        int size = CN.convertToPixels(25);
        Style s = getStyle();
        return new Dimension(size + s.getHorizontalPadding(), size + s.getVerticalPadding());
    }

    @Override
    public void paint(Graphics g) {
        Style s = getStyle();
        int w = getWidth() - s.getHorizontalPadding();
        int h = getHeight() - s.getVerticalPadding();
        int d = Math.min(w, h);
        int stroke = Math.max(2, d / 10);
        int thumb = stroke * 2;
        int ring = d - thumb;
        if (ring <= stroke) {
            return;
        }
        int cx = getX() + s.getPaddingLeftNoRTL() + w / 2;
        int cy = getY() + s.getPaddingTop() + h / 2;
        int oldColor = g.getColor();
        int alpha = g.concatenateAlpha(s.getFgAlpha());
        boolean aa = g.isAntiAliased();
        g.setAntiAliased(true);
        int outer = ring + stroke;
        int inner = ring - stroke;
        int accent = Palette.accent(this, "CircularSlider");
        int filled = (int) Math.round(angleForValue(value) - startAngle);
        g.setColor(Palette.track(this, "CircularSlider"));
        g.fillArc(cx - outer / 2, cy - outer / 2, outer, outer, startAngle, sweepAngle);
        if (filled != 0) {
            g.setColor(accent);
            g.fillArc(cx - outer / 2, cy - outer / 2, outer, outer, startAngle, filled);
        }
        g.setColor(Palette.background(this));
        g.fillArc(cx - inner / 2, cy - inner / 2, inner, inner, 0, 360);
        double rad = Math.toRadians(angleForValue(value));
        int tx = cx + (int) Math.round(Math.cos(rad) * ring / 2);
        int ty = cy - (int) Math.round(Math.sin(rad) * ring / 2);
        g.setColor(accent);
        g.fillArc(tx - thumb / 2, ty - thumb / 2, thumb, thumb, 0, 360);
        g.setAntiAliased(aa);
        g.setColor(oldColor);
        g.setAlpha(alpha);
    }

    @Override
    public String getAccessibilityText() {
        String t = super.getAccessibilityText();
        if (t != null && t.length() > 0) {
            return t;
        }
        return value + " of " + min + " to " + max;
    }
}
