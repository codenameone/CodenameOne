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
package com.codename1.ui.chart.axis;

/// A linear numeric axis, the default for both directions of a cartesian chart.
public class NumberAxis extends Axis {
    private double tickStep;

    /// Creates a numeric axis.
    ///
    /// #### Parameters
    ///
    /// - `position`: one of `Axis.BOTTOM`, `Axis.LEFT`, `Axis.RIGHT` or `Axis.TOP`
    public NumberAxis(int position) {
        super(position);
    }

    /// Puts the ticks at multiples of a step, such as 3 for the hours of a day, in place of steps of
    /// 1, 2, 2.5 and 5. Where they do not all fit the step doubles until they do. Where
    /// fewer than two of them are in the visible range, as when zoomed in, the ticks are automatic. They
    /// are also automatic where doubling would leave out a high end that was set with `setRange` and
    /// is a multiple of the step: 0, 5000 and 10000 when there is no room for every 2000.
    ///
    /// #### Parameters
    ///
    /// - `step`: the distance of two ticks, or 0 for automatic ones
    public NumberAxis setTickStep(double step) {
        tickStep = step;
        return this;
    }

    /// The step set with `#setTickStep(double)`, 0 when ticks are automatic.
    public double getTickStep() {
        return tickStep;
    }

    /// Ticks at round values. With a high end that was set with `setRange`, one of them is at that end
    /// if a round step leads there: 0, 100, 200, 300, 400 and 500 rather than 0, 200 and 400.
    @Override
    public double[] ticks(int maxCount) {
        double min = getVisibleMin();
        double max = getVisibleMax();
        int most = Math.max(2, maxCount);
        if (tickStep > 0) {
            double[] stepped = stepped(min, max, most);
            if (stepped != null && !losesTheEnd(stepped, max)) {
                return stepped;
            }
        }
        double[] round = super.ticks(maxCount);
        double span = max - min;
        if (!isMaxFixed() || !(span > 0) || Double.isInfinite(span) //NOPMD LogicInversion - also rejects NaN
                || Math.abs(round[round.length - 1] - max) <= span * 1e-9) {
            return round;
        }
        for (int parts = most - 1; parts > 1; parts--) {
            double step = span / parts;
            double start = min / step;
            if (Math.abs(Ticks.niceStep(step) - step) <= step * 1e-9 && Math.abs(start - Math.rint(start)) <= 1e-9) {
                double[] out = new double[parts + 1];
                for (int i = 0; i < parts; i++) {
                    out[i] = min + i * step;
                }
                out[parts] = max;
                return out;
            }
        }
        return round;
    }

    /// Whether there was no room for every step, and the end of the range, which is one of the
    /// steps, is among those left out. Without its number the axis does not tell how far it goes.
    private boolean losesTheEnd(double[] stepped, double max) {
        double last = stepped[stepped.length - 1];
        return isMaxFixed() && max - last > tickStep * 1e-9
                && Math.abs(max / tickStep - Math.rint(max / tickStep)) <= 1e-9;
    }

    private double[] stepped(double min, double max, int most) {
        double step = tickStep;
        double first;
        double count;
        while (true) {
            first = Math.ceil(min / step - 1e-9);
            count = Math.floor(max / step + 1e-9) - first + 1;
            if (!(count > most)) { //NOPMD LogicInversion - also ends for NaN
                break;
            }
            step *= 2;
        }
        if (!(count >= 2)) { //NOPMD LogicInversion - also rejects NaN
            // zoomed in between two of them, or at only one: an axis has two labels or more
            return null;
        }
        double[] out = new double[(int) count];
        for (int i = 0; i < out.length; i++) {
            // rounding can put the outer ones past the range, and at the end of the double range past that
            out[i] = Math.max(min, Math.min(max, (first + i) * step)) + 0.0;
        }
        return out;
    }
}
