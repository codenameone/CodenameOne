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
package com.codenameone.office.server;

import com.codename1.io.Preferences;
import com.codename1.ui.CN;

import java.util.Map;

/// Settings a device cannot be given any other way.
///
/// A desktop build reads `office.google.clientId`, `office.microsoft.clientId` and
/// `office.ai.catalog` from the app's properties, but nothing sets those on a phone. An
/// Office server advertises them in its discovery document instead, and what it said is
/// kept here, ahead of the properties. The cloud client ids are the exception: the build's
/// own wins ([com.codenameone.office.storage.CloudAccounts#clientId()]) and the server's is
/// only a fallback, because Drive and OneDrive never need a server.
public final class OfficeConfig {
    private static final String PREFIX = "office.advertised.";
    private static final String[][] ADVERTISED = {
        {"googleClientId", "office.google.clientId"},
        {"microsoftClientId", "office.microsoft.clientId"},
        {"aiCatalog", "office.ai.catalog"},
    };

    private OfficeConfig() {
    }

    /// The value of a setting: what the server advertised, else the app property.
    ///
    /// #### Parameters
    ///
    /// - `key`: the property name, for example `office.google.clientId`
    ///
    /// #### Returns
    ///
    /// the value, or `null` when neither has one
    public static String get(String key) {
        String v = Preferences.get(PREFIX + key, (String) null);
        if (v != null && v.length() > 0) {
            return v;
        }
        return CN.getProperty(key, null);
    }

    /// Keeps what a server's discovery document advertised, and forgets what it no
    /// longer does.
    ///
    /// #### Parameters
    ///
    /// - `description`: the parsed `/.well-known/cn1-office` answer, or `null` to forget all
    public static void advertised(Map<String, Object> description) {
        for (String[] a : ADVERTISED) {
            Object v = description == null ? null : description.get(a[0]);
            if (v instanceof String && ((String) v).length() > 0) {
                Preferences.set(PREFIX + a[1], (String) v);
            } else {
                Preferences.delete(PREFIX + a[1]);
            }
        }
    }
}
