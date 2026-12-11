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
package com.codename1.settings;

import com.codename1.io.Preferences;

/// A decimal number within a range, shown as a numeric text field.
public class DoubleSetting extends Setting {
    private final double defaultValue;
    private final double min;
    private final double max;

    /// Creates the setting.
    ///
    /// #### Parameters
    ///
    /// - `key`: the `Preferences` key
    ///
    /// - `title`: what the settings screen shows
    ///
    /// - `defaultValue`: the value until the user changes it
    ///
    /// - `min`: the smallest value allowed
    ///
    /// - `max`: the largest value allowed
    public DoubleSetting(String key, String title, double defaultValue, double min, double max) {
        super(key, title);
        if (!(min <= max)) { //NOPMD LogicInversion - also rejects NaN, which min > max would accept
            throw new IllegalArgumentException("min " + min + " is above max " + max);
        }
        this.min = min;
        this.max = max;
        this.defaultValue = clamp(defaultValue);
    }

    /// The smallest value allowed.
    public double getMin() {
        return min;
    }

    /// The largest value allowed.
    public double getMax() {
        return max;
    }

    /// The value until the user changes it.
    public double getDefault() {
        return defaultValue;
    }

    /// The current value, clamped to the range.
    public double get() {
        String s = stored();
        if (s == null) {
            return defaultValue;
        }
        try {
            return clamp(Double.parseDouble(s));
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    /// Stores a new value, clamped to the range.
    ///
    /// #### Parameters
    ///
    /// - `value`: the new value
    public void set(double value) {
        Preferences.set(getKey(), clamp(value));
    }

    private double clamp(double v) {
        if (v != v) {
            return defaultValue;
        }
        return v < min ? min : (v > max ? max : v);
    }

    @Override
    public String getValueAsString() {
        return String.valueOf(get());
    }
}
