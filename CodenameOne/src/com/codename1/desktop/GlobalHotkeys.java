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
package com.codename1.desktop;

import com.codename1.impl.CodenameOneImplementation;
import com.codename1.ui.Display;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;

import java.util.HashMap;
import java.util.Map;

/// Keyboard shortcuts that fire while the application runs. Where the
/// platform allows it the shortcut is system wide and fires while another
/// application has the focus; `#isGlobal()` says which. The Java SE desktop
/// build registers application wide shortcuts that fire while any of its
/// windows has the focus. Mobile platforms answer false from
/// `#isSupported()`.
///
/// ```java
/// if (GlobalHotkeys.isSupported()) {
///     int id = GlobalHotkeys.register('K', GlobalHotkeys.MOD_CTRL | GlobalHotkeys.MOD_SHIFT,
///             new ActionListener() {
///                 public void actionPerformed(ActionEvent evt) {
///                     Log.p("Hotkey pressed");
///                 }
///             });
///     Log.p("Registered " + id + ", global " + GlobalHotkeys.isGlobal());
/// }
/// ```
public final class GlobalHotkeys {
    private static CodenameOneImplementation implInstance;

    /// Invoked internally from Display, this method is for internal use only
    ///
    /// #### Parameters
    ///
    /// - `impl`: implementation instance
    public static void setImplementation(CodenameOneImplementation impl) {
        implInstance = impl;
    }

    /// The Control key.
    public static final int MOD_CTRL = 1;
    /// The Shift key.
    public static final int MOD_SHIFT = 2;
    /// The Alt (Option) key.
    public static final int MOD_ALT = 4;
    /// The Command (Windows, Super) key.
    public static final int MOD_META = 8;

    private static final Map<Integer, ActionListener> LISTENERS = new HashMap<Integer, ActionListener>();
    private static final int[] NEXT_ID = {1};

    private GlobalHotkeys() {
    }

    /// True when shortcuts can be registered.
    ///
    /// #### Returns
    ///
    /// true on a desktop platform
    public static boolean isSupported() {
        CodenameOneImplementation impl = implInstance;
        return impl != null && impl.getFeaturePlatforms().getDesktopIntegration().isHotkeySupported();
    }

    /// True when shortcuts fire while another application has the focus.
    ///
    /// #### Returns
    ///
    /// true for system wide shortcuts
    public static boolean isGlobal() {
        CodenameOneImplementation impl = implInstance;
        return impl != null && impl.getFeaturePlatforms().getDesktopIntegration().isHotkeySupported() && impl.getFeaturePlatforms().getDesktopIntegration().isHotkeyGlobal();
    }

    /// Registers a shortcut.
    ///
    /// #### Parameters
    ///
    /// - `key`: an ASCII letter or digit; letters are matched without case
    /// - `modifiers`: a mask of the `MOD_` constants, at least one
    /// - `listener`: called on the EDT when the shortcut is pressed
    ///
    /// #### Returns
    ///
    /// an identifier for `#unregister(int)`, or -1 when the platform did not
    /// register it
    public static int register(char key, int modifiers, ActionListener listener) {
        if (listener == null) {
            throw new IllegalArgumentException("listener is required");
        }
        int k = normalizeKey(key);
        if (k < 0 || (modifiers & (MOD_CTRL | MOD_SHIFT | MOD_ALT | MOD_META)) == 0) {
            throw new IllegalArgumentException("need a letter or digit and a modifier");
        }
        CodenameOneImplementation impl = implInstance;
        if (impl == null || !impl.getFeaturePlatforms().getDesktopIntegration().isHotkeySupported()) {
            return -1;
        }
        int id = NEXT_ID[0]++;
        if (!impl.getFeaturePlatforms().getDesktopIntegration().registerHotkey(id, k, modifiers)) {
            return -1;
        }
        LISTENERS.put(Integer.valueOf(id), listener);
        return id;
    }

    /// Removes a shortcut.
    ///
    /// #### Parameters
    ///
    /// - `id`: the identifier `#register(char, int, ActionListener)` answered
    public static void unregister(int id) {
        if (LISTENERS.remove(Integer.valueOf(id)) == null) {
            return;
        }
        CodenameOneImplementation impl = implInstance;
        if (impl != null) {
            impl.getFeaturePlatforms().getDesktopIntegration().unregisterHotkey(id);
        }
    }

    /// Called by the port on the EDT when a shortcut is pressed. Not meant
    /// for application code.
    ///
    /// #### Parameters
    ///
    /// - `id`: the identifier the shortcut was registered with
    public static void fireHotkey(int id) {
        ActionListener l = LISTENERS.get(Integer.valueOf(id));
        if (l != null) {
            l.actionPerformed(new ActionEvent(Integer.valueOf(id)));
        }
    }

    static int normalizeKey(char key) {
        if (key >= 'a' && key <= 'z') {
            return key - 'a' + 'A';
        }
        if ((key >= 'A' && key <= 'Z') || (key >= '0' && key <= '9')) {
            return key;
        }
        return -1;
    }
}
