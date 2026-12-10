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

/// A whole number within a range, shown as a picker of the values in the range.
public class IntSetting extends Setting {
    private final int defaultValue;
    private final int min;
    private final int max;
    private int step = 1;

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
    public IntSetting(String key, String title, int defaultValue, int min, int max) {
        super(key, title);
        if (min > max) {
            throw new IllegalArgumentException("min " + min + " is above max " + max);
        }
        this.min = min;
        this.max = max;
        this.defaultValue = clamp(defaultValue);
    }

    /// The smallest value allowed.
    public int getMin() {
        return min;
    }

    /// The largest value allowed.
    public int getMax() {
        return max;
    }

    /// The distance between two values the picker offers.
    public int getStep() {
        return step;
    }

    /// Sets the distance between two values the picker offers.
    ///
    /// #### Returns
    ///
    /// this setting, for chaining
    public IntSetting setStep(int step) {
        if (step < 1) {
            throw new IllegalArgumentException("step must be positive");
        }
        this.step = step;
        return this;
    }

    /// The value until the user changes it.
    public int getDefault() {
        return defaultValue;
    }

    /// The current value, always within the range: a stored value outside it,
    /// left by an older version of the application, is clamped.
    public int get() {
        String s = stored();
        if (s == null) {
            return defaultValue;
        }
        try {
            return clamp(Integer.parseInt(s));
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    /// Stores a new value, clamped to the range.
    ///
    /// #### Parameters
    ///
    /// - `value`: the new value
    public void set(int value) {
        Preferences.set(getKey(), clamp(value));
    }

    private int clamp(int v) {
        return v < min ? min : (v > max ? max : v);
    }

    @Override
    public String getValueAsString() {
        return String.valueOf(get());
    }
}
