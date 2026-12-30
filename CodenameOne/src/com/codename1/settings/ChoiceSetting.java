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

/// One value out of a fixed list, shown as a picker. The stored value is the
/// choice's value string; the picker shows its label.
public class ChoiceSetting extends Setting {
    /// Shown as a picker that opens a list of the choices; the default, and the one that
    /// suits any number of choices.
    public static final int PICKER = 0;

    /// Shown as a segmented control: every choice a segment of one row, the chosen one
    /// marked, picked with one tap. Suits two to four short labels, such as a
    /// Light / Dark / Automatic theme switch. The settings screen styles it with the
    /// UIIDs `SettingsSegmented`, `SettingsSegment` and `SettingsSegmentSelected`.
    public static final int SEGMENTED = 1;

    private final String[] values;
    private int presentation = PICKER;
    private final String[] labels;
    private final String defaultValue;

    /// Creates the setting.
    ///
    /// #### Parameters
    ///
    /// - `key`: the `Preferences` key
    ///
    /// - `title`: what the settings screen shows
    ///
    /// - `defaultValue`: the value until the user changes it; one of `values`
    ///
    /// - `values`: the values that may be stored
    ///
    /// - `labels`: what the picker shows for each value, or null to show the
    ///   values themselves
    public ChoiceSetting(String key, String title, String defaultValue, String[] values, String[] labels) {
        super(key, title);
        if (values == null || values.length == 0) {
            throw new IllegalArgumentException("A choice setting needs at least one value");
        }
        if (labels != null && labels.length != values.length) {
            throw new IllegalArgumentException("labels and values differ in length");
        }
        this.values = copy(values);
        this.labels = labels == null ? copy(values) : copy(labels);
        this.defaultValue = indexOf(defaultValue) < 0 ? values[0] : defaultValue;
    }

    /// How the settings screen shows the choices.
    ///
    /// #### Parameters
    ///
    /// - `presentation`: `PICKER` or `SEGMENTED`
    ///
    /// #### Returns
    ///
    /// this setting
    public ChoiceSetting setPresentation(int presentation) {
        if (presentation != PICKER && presentation != SEGMENTED) {
            throw new IllegalArgumentException("Unknown presentation " + presentation);
        }
        this.presentation = presentation;
        return this;
    }

    /// How the settings screen shows the choices.
    ///
    /// #### Returns
    ///
    /// `PICKER` or `SEGMENTED`
    public int getPresentation() {
        return presentation;
    }

    private static String[] copy(String[] a) {
        String[] out = new String[a.length];
        System.arraycopy(a, 0, out, 0, a.length);
        return out;
    }

    /// The number of choices.
    public int getChoiceCount() {
        return values.length;
    }

    /// The value of choice `i`.
    public String getChoiceValue(int i) {
        return values[i];
    }

    /// The label of choice `i`.
    public String getChoiceLabel(int i) {
        return labels[i];
    }

    /// The position of `value` among the choices, or -1.
    public int indexOf(String value) {
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(value)) {
                return i;
            }
        }
        return -1;
    }

    /// The value until the user changes it.
    public String getDefault() {
        return defaultValue;
    }

    /// The current value; always one of the choices. A stored value that is no
    /// longer among them, left by an older version of the application, answers
    /// the default.
    public String get() {
        String s = stored();
        return s == null || indexOf(s) < 0 ? defaultValue : s;
    }

    /// The position of the current value among the choices.
    public int getSelectedIndex() {
        return indexOf(get());
    }

    /// Stores a new value.
    ///
    /// #### Parameters
    ///
    /// - `value`: one of the choices' values
    public void set(String value) {
        if (indexOf(value) < 0) {
            throw new IllegalArgumentException(value + " is not a choice of " + getKey());
        }
        Preferences.set(getKey(), value);
    }

    @Override
    public String getValueAsString() {
        return labels[getSelectedIndex()];
    }
}
