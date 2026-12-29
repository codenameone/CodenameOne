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
package com.codename1.builders;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// The capabilities an MSIX package of an application declares, for [WindowsNativeBuilder] to
/// write and for the App Advisor to show.
public final class WindowsPermissions {
    /// The hint that adds `uap:appointments`.
    public static final String CALENDAR_HINT = "windows.calendar.restrictedCapability";

    private WindowsPermissions() {
    }

    /// The capabilities, each as `namespace:name`, in manifest order.
    ///
    /// @param calendar the value of [#CALENDAR_HINT]
    public static List<String> capabilities(String calendar) {
        List<String> out = new ArrayList<String>();
        out.add("rescap:runFullTrust");
        // Keep this opt-in because the built-in Win32 source is unavailable
        // and only application-supplied native integrations need the package
        // capability. "appointments" belongs to the UAP namespace.
        if ("true".equalsIgnoreCase(calendar)) {
            out.add("uap:appointments");
        }
        return Collections.unmodifiableList(out);
    }
}
