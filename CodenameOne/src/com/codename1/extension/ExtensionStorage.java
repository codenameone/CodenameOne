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
package com.codename1.extension;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Extension storage: string values under string keys, shared by every part of the extension and
/// kept across browser restarts. Use JSON for structured values. The local area holds a few
/// megabytes on this device; the sync area follows the user's browser profile to other devices
/// but holds about 100 KB in all.
///
/// Every method blocks until the browser answers. Without an extension, reads answer null and
/// writes do nothing.
public final class ExtensionStorage {
    private final String area;

    ExtensionStorage(String area) {
        this.area = area;
    }

    /// Returns a stored value.
    ///
    /// #### Parameters
    ///
    /// - `key`: the key
    ///
    /// #### Returns
    ///
    /// the value, or null when there is none
    public String get(String key) {
        Map<String, Object> args = args();
        args.put("key", key);
        return Json.string(Extension.api("storage.get", args));
    }

    /// Stores a value.
    ///
    /// #### Parameters
    ///
    /// - `key`: the key
    /// - `value`: the value; null removes the key
    public void put(String key, String value) {
        if (value == null) {
            remove(key);
            return;
        }
        Map<String, Object> args = args();
        args.put("key", key);
        args.put("value", value);
        Extension.api("storage.set", args);
    }

    /// Removes a value.
    ///
    /// #### Parameters
    ///
    /// - `key`: the key
    public void remove(String key) {
        Map<String, Object> args = args();
        args.put("key", key);
        Extension.api("storage.remove", args);
    }

    /// Returns every key in this area.
    ///
    /// #### Returns
    ///
    /// the keys, in no particular order
    public List<String> keys() {
        Object o = Extension.api("storage.keys", args());
        if (!(o instanceof List)) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<String>();
        for (Object k : (List<?>) o) {
            if (k instanceof String) {
                out.add((String) k);
            }
        }
        return out;
    }

    /// Removes every value in this area.
    public void clear() {
        Extension.api("storage.clear", args());
    }

    private Map<String, Object> args() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("area", area);
        return m;
    }
}
