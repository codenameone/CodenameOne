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
import com.codename1.ui.Label;

/// A label showing a number that counts up or down to each new value.
///
/// ```java
/// AnimatedNumber total = new AnimatedNumber();
/// total.setPrefix("$");
/// total.setDecimals(2);
/// total.setValue(1249.5);
/// ```
///
/// `setValue` counts from the number shown to the new one, fast at first and
/// slowing at the end, over `setDuration` milliseconds; `setValueNow` jumps.
/// The number is written with the given decimals and a prefix and suffix,
/// such as a currency sign or a unit. The count runs while the label is on a
/// showing form.
public class AnimatedNumber extends Label {
    private double from;
    private double target;
    private double shown;
    private int decimals;
    private String prefix = "";
    private String suffix = "";
    private int duration = 800;
    private long elapsed;
    private long last;
    private boolean counting;
    /// The form the animation is registered with, so it is deregistered from
    /// that form even after this component left it.
    private Form animForm;

    /// A label showing 0.
    public AnimatedNumber() {
        super("0", "Label");
    }

    /// Counts to a value.
    ///
    /// #### Parameters
    ///
    /// - `value`: the value to reach
    public void setValue(double value) {
        from = shown;
        target = value;
        elapsed = 0;
        last = System.currentTimeMillis();
        counting = true;
        Form f = getComponentForm();
        if (f != null) {
            register(f);
        }
    }

    private void register(Form f) {
        if (animForm != null && animForm != f) { //NOPMD CompareObjectsWithEquals
            animForm.deregisterAnimated(this);
        }
        animForm = f;
        f.registerAnimated(this);
    }

    private void unregister() {
        if (animForm != null) {
            animForm.deregisterAnimated(this);
            animForm = null;
        }
    }


    /// Shows a value at once.
    ///
    /// #### Parameters
    ///
    /// - `value`: the value
    public void setValueNow(double value) {
        target = value;
        from = value;
        counting = false;
        show(value);
    }

    /// The value counted to.
    public double getValue() {
        return target;
    }

    /// The value shown now, part way through a count.
    public double getDisplayedValue() {
        return shown;
    }

    /// True while counting.
    public boolean isCounting() {
        return counting;
    }

    /// Sets the decimals shown; 0 by default.
    ///
    /// #### Parameters
    ///
    /// - `decimals`: digits after the point
    public void setDecimals(int decimals) {
        this.decimals = Math.max(0, Math.min(9, decimals));
        show(shown);
    }

    /// Sets the text before the number.
    ///
    /// #### Parameters
    ///
    /// - `prefix`: the text, such as a currency sign
    public void setPrefix(String prefix) {
        this.prefix = prefix == null ? "" : prefix;
        show(shown);
    }

    /// Sets the text after the number.
    ///
    /// #### Parameters
    ///
    /// - `suffix`: the text, such as a unit
    public void setSuffix(String suffix) {
        this.suffix = suffix == null ? "" : suffix;
        show(shown);
    }

    /// Sets how long a count takes; 800 milliseconds by default.
    ///
    /// #### Parameters
    ///
    /// - `millis`: the duration
    public void setDuration(int millis) {
        duration = Math.max(1, millis);
    }

    /// Writes a number with a number of decimals, rounding half away from 0.
    ///
    /// #### Parameters
    ///
    /// - `value`: the number
    /// - `decimals`: digits after the point
    ///
    /// #### Returns
    ///
    /// the number as text
    public static String format(double value, int decimals) {
        long scale = 1;
        for (int i = 0; i < decimals; i++) {
            scale *= 10;
        }
        boolean negative = value < 0;
        long units = (long) Math.floor(Math.abs(value) * scale + 0.5);
        StringBuilder sb = new StringBuilder();
        if (negative && units != 0) {
            sb.append('-');
        }
        sb.append(units / scale);
        if (decimals > 0) {
            sb.append('.');
            String frac = String.valueOf(units % scale);
            for (int i = frac.length(); i < decimals; i++) {
                sb.append('0');
            }
            sb.append(frac);
        }
        return sb.toString();
    }

    private void show(double value) {
        shown = value;
        super.setText(prefix + format(value, decimals) + suffix);
    }

    // Moves the count on by a time.
    void advance(long millis) {
        if (!counting) {
            return;
        }
        elapsed += millis;
        if (elapsed >= duration) {
            counting = false;
            show(target);
            unregister();
            return;
        }
        double t = elapsed / (double) duration;
        double inv = 1 - t;
        double eased = 1 - inv * inv * inv;
        show(from + (target - from) * eased);
    }

    @Override
    protected void initComponent() {
        super.initComponent();
        Form f = getComponentForm();
        if (counting && f != null) {
            last = System.currentTimeMillis();
            register(f);
        }
    }

    @Override
    protected void deinitialize() {
        unregister();
        super.deinitialize();
    }

    @Override
    public boolean animate() {
        boolean parent = super.animate();
        if (counting) {
            long now = System.currentTimeMillis();
            advance(Math.max(0, now - last));
            last = now;
        }
        return parent;
    }
}
