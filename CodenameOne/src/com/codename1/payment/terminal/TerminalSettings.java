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
package com.codename1.payment.terminal;

import java.util.HashMap;
import java.util.Map;

/// The settings that configure a terminal: string keys and values, such as
/// a device ID, an address or an API key. They usually come from the app's
/// own configuration screen or from the merchant's back office.
///
/// ```java
/// TerminalSettings s = new TerminalSettings()
///         .set("deviceId", "device-id-from-pairing")
///         .set("live", "true");
/// PaymentTerminal t = TerminalRegistry.create("square", s);
/// ```
public final class TerminalSettings {
    private final Map<String, String> values = new HashMap<String, String>();

    /// Creates empty settings.
    public TerminalSettings() {
    }

    /// Creates settings holding a copy of a map.
    ///
    /// #### Parameters
    ///
    /// - `values`: the initial settings
    public TerminalSettings(Map<String, String> values) {
        if (values != null) {
            this.values.putAll(values);
        }
    }

    /// Sets a value.
    ///
    /// #### Parameters
    ///
    /// - `key`: the setting
    /// - `value`: its value, or null to remove it
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public TerminalSettings set(String key, String value) {
        if (value == null) {
            values.remove(key);
        } else {
            values.put(key, value);
        }
        return this;
    }

    /// Returns a value.
    ///
    /// #### Parameters
    ///
    /// - `key`: the setting
    ///
    /// #### Returns
    ///
    /// the value, or null when it is not set
    public String get(String key) {
        return values.get(key);
    }

    /// Returns a value or a default.
    ///
    /// #### Parameters
    ///
    /// - `key`: the setting
    /// - `def`: returned when the setting is absent
    ///
    /// #### Returns
    ///
    /// the value or `def`
    public String get(String key, String def) {
        String v = values.get(key);
        return v == null ? def : v;
    }

    /// Returns a value that must be present.
    ///
    /// #### Parameters
    ///
    /// - `key`: the setting
    ///
    /// #### Returns
    ///
    /// the value
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: when the setting is absent or empty
    public String require(String key) {
        String v = values.get(key);
        if (v == null || v.length() == 0) {
            throw new IllegalArgumentException("Missing terminal setting: " + key);
        }
        return v;
    }

    /// Returns an integer value or a default.
    ///
    /// #### Parameters
    ///
    /// - `key`: the setting
    /// - `def`: returned when the setting is absent
    ///
    /// #### Returns
    ///
    /// the value or `def`
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: when the value is not a number
    public int getInt(String key, int def) {
        String v = values.get(key);
        if (v == null || v.length() == 0) {
            return def;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            IllegalArgumentException bad = new IllegalArgumentException(
                    "Terminal setting " + key + " is not a number: " + v);
            bad.initCause(e);
            throw bad;
        }
    }

    /// Returns a boolean value or a default; "true", "yes" and "1" are true.
    ///
    /// #### Parameters
    ///
    /// - `key`: the setting
    /// - `def`: returned when the setting is absent
    ///
    /// #### Returns
    ///
    /// the value or `def`
    public boolean getBoolean(String key, boolean def) {
        String v = values.get(key);
        if (v == null || v.length() == 0) {
            return def;
        }
        return "true".equalsIgnoreCase(v) || "yes".equalsIgnoreCase(v) || "1".equals(v);
    }

    /// Returns a copy of every setting.
    ///
    /// #### Returns
    ///
    /// the settings as a map
    public Map<String, String> toMap() {
        return new HashMap<String, String>(values);
    }
}
