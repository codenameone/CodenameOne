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

/// An on/off setting, shown as a switch.
public class BooleanSetting extends Setting {
    private final boolean defaultValue;

    /// Creates the setting.
    ///
    /// #### Parameters
    ///
    /// - `key`: the `Preferences` key
    ///
    /// - `title`: what the settings screen shows
    ///
    /// - `defaultValue`: the value until the user changes it
    public BooleanSetting(String key, String title, boolean defaultValue) {
        super(key, title);
        this.defaultValue = defaultValue;
    }

    /// The value until the user changes it.
    public boolean getDefault() {
        return defaultValue;
    }

    /// The current value.
    public boolean get() {
        String s = stored();
        if (s == null) {
            return defaultValue;
        }
        return "true".equals(s);
    }

    /// Stores a new value.
    ///
    /// #### Parameters
    ///
    /// - `value`: the new value
    public void set(boolean value) {
        Preferences.set(getKey(), value);
    }

    @Override
    public String getValueAsString() {
        return String.valueOf(get());
    }
}
