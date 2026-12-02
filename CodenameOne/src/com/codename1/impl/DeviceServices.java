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
package com.codename1.impl;

/// Internal bridge that hands the platform implementation to the device
/// service classes outside the `com.codename1.ui` package
/// (`com.codename1.system.Battery`, `ScreenBrightness`, `Permissions` and
/// `com.codename1.ui.plaf.DynamicColors`). It lives in the `impl` package,
/// which is internal API: not meant for application code, and free to change.
public final class DeviceServices {
    private static CodenameOneImplementation impl;

    private DeviceServices() {
    }

    /// Invoked by `Display` when it initializes. For internal use only.
    ///
    /// #### Parameters
    ///
    /// - `i`: the implementation instance
    public static void setImplementation(CodenameOneImplementation i) {
        impl = i;
    }

    /// The implementation, or null before `Display` is initialized.
    ///
    /// #### Returns
    ///
    /// the implementation or null
    public static CodenameOneImplementation get() {
        return impl;
    }
}
