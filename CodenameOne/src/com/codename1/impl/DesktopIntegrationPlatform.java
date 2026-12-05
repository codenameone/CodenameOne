/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

import com.codename1.ui.Image;

/// Desktop integration behind `com.codename1.desktop.SystemTray`,
/// `GlobalHotkeys` and `DesktopNotifications`.
///
/// A port returns its own subclass from the matching `create...Platform()`
/// method of `CodenameOneImplementation`; every default here answers "not
/// supported" so a port that does not override them degrades gracefully.
public class DesktopIntegrationPlatform {
    /// True when the port can show an icon in the desktop system tray
    /// (`com.codename1.desktop.SystemTray`). The default answers false.
    ///
    /// #### Returns
    ///
    /// true when a tray icon is available
    public boolean isSystemTraySupported() {
        return false;
    }

    /// Shows, updates or removes the tray icon. The port reports a click on
    /// the icon through `com.codename1.desktop.SystemTray#fireClicked()` and a
    /// selected menu item through
    /// `com.codename1.desktop.SystemTray#fireMenuItem(int)`, both on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `icon`: the icon, or null to remove the tray icon
    /// - `tooltip`: the tooltip, may be null
    /// - `menuLabels`: the menu item labels in order, may be empty
    public void setSystemTray(Image icon, String tooltip, String[] menuLabels) {
    }

    /// True when the port can register keyboard shortcuts through
    /// `#registerHotkey(int, int, int)`. The default answers false.
    ///
    /// #### Returns
    ///
    /// true when hotkeys can be registered
    public boolean isHotkeySupported() {
        return false;
    }

    /// True when registered hotkeys fire while another application has the
    /// focus. The default answers false.
    ///
    /// #### Returns
    ///
    /// true for system wide hotkeys
    public boolean isHotkeyGlobal() {
        return false;
    }

    /// Registers a hotkey. The port reports a press through
    /// `com.codename1.desktop.GlobalHotkeys#fireHotkey(int)` on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `id`: the identifier to report
    /// - `key`: an upper case ASCII letter or digit
    /// - `modifiers`: a mask of the `com.codename1.desktop.GlobalHotkeys`
    ///   `MOD_` constants
    ///
    /// #### Returns
    ///
    /// true when the port registered it
    public boolean registerHotkey(int id, int key, int modifiers) {
        return false;
    }

    /// Removes a hotkey registered through `#registerHotkey(int, int, int)`.
    ///
    /// #### Parameters
    ///
    /// - `id`: the identifier it was registered with
    public void unregisterHotkey(int id) {
    }

    /// True when local notifications surface as native desktop
    /// notifications (`com.codename1.desktop.DesktopNotifications`). The
    /// default answers false.
    ///
    /// #### Returns
    ///
    /// true on a desktop port with native notifications
    public boolean isDesktopNotificationSupported() {
        return false;
    }
}
