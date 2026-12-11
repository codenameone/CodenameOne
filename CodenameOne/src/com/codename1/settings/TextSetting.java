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

/// A free text setting, shown as a text field.
public class TextSetting extends Setting {
    private final String defaultValue;
    private int constraint;

    /// Creates the setting.
    ///
    /// #### Parameters
    ///
    /// - `key`: the `Preferences` key
    ///
    /// - `title`: what the settings screen shows
    ///
    /// - `defaultValue`: the value until the user changes it, may be null
    public TextSetting(String key, String title, String defaultValue) {
        super(key, title);
        this.defaultValue = defaultValue;
    }

    /// The value until the user changes it.
    public String getDefault() {
        return defaultValue;
    }

    /// The current value.
    public String get() {
        String s = stored();
        return s == null ? defaultValue : s;
    }

    /// Stores a new value; null forgets it, so the default applies again.
    ///
    /// #### Parameters
    ///
    /// - `value`: the new value
    public void set(String value) {
        if (value == null) {
            Preferences.delete(getKey());
        } else {
            Preferences.set(getKey(), value);
        }
    }

    /// The `com.codename1.ui.TextArea` constraint of the field the settings
    /// screen shows, for example `TextArea.URL` or `TextArea.PASSWORD`.
    public int getConstraint() {
        return constraint;
    }

    /// Sets the constraint of the text field the settings screen shows.
    ///
    /// #### Returns
    ///
    /// this setting, for chaining
    public TextSetting setConstraint(int constraint) {
        this.constraint = constraint;
        return this;
    }

    @Override
    public String getValueAsString() {
        String v = get();
        return v == null ? "" : v;
    }
}
