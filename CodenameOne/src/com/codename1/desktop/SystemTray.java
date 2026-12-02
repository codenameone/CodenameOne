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
import com.codename1.ui.Image;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;

import java.util.ArrayList;
import java.util.List;

/// An icon in the desktop system tray (the menu bar extras on macOS, the
/// notification area on Windows and Linux), with a tooltip, a menu and a
/// click listener. Mobile platforms have no tray: `#isSupported()` answers
/// false there and every other call does nothing. On Linux the icon needs an
/// XEmbed tray: a Wayland session answers false, and stock GNOME without an
/// AppIndicator extension shows nothing although the call succeeds.
///
/// ```java
/// if (SystemTray.isSupported()) {
///     Image icon = FontImage.createMaterial(FontImage.MATERIAL_CLOUD, "Label", 4);
///     SystemTray.show(icon, "My App");
///     SystemTray.addMenuItem("Open", new ActionListener() {
///         public void actionPerformed(ActionEvent evt) {
///             Log.p("Open selected");
///         }
///     });
///     SystemTray.addClickListener(new ActionListener() {
///         public void actionPerformed(ActionEvent evt) {
///             Log.p("Tray icon clicked");
///         }
///     });
/// }
/// ```
public final class SystemTray {
    private static CodenameOneImplementation implInstance;

    /// Invoked internally from Display, this method is for internal use only
    ///
    /// #### Parameters
    ///
    /// - `impl`: implementation instance
    public static void setImplementation(CodenameOneImplementation impl) {
        implInstance = impl;
    }

    private static final List<String> LABELS = new ArrayList<String>();
    private static final List<ActionListener> ACTIONS = new ArrayList<ActionListener>();
    private static final List<ActionListener> CLICK = new ArrayList<ActionListener>();
    private static final State STATE = new State();

    private SystemTray() {
    }

    /// True when the platform shows a tray icon.
    ///
    /// #### Returns
    ///
    /// true on a desktop platform with a system tray
    public static boolean isSupported() {
        CodenameOneImplementation impl = implInstance;
        return impl != null && impl.getFeaturePlatforms().getDesktopIntegration().isSystemTraySupported();
    }

    /// Shows the tray icon, or updates it when it is already shown.
    ///
    /// #### Parameters
    ///
    /// - `icon`: the icon
    /// - `tooltip`: the tooltip, may be null
    public static void show(Image icon, String tooltip) {
        if (icon == null) {
            throw new IllegalArgumentException("icon is required");
        }
        STATE.icon = icon;
        STATE.tooltip = tooltip;
        update();
    }

    /// Removes the tray icon. The menu and listeners are kept for the next
    /// `#show(Image, String)`.
    public static void hide() {
        STATE.icon = null;
        update();
    }

    /// True while the tray icon is shown.
    ///
    /// #### Returns
    ///
    /// true after `#show(Image, String)` and before `#hide()`
    public static boolean isShowing() {
        return STATE.icon != null;
    }

    /// Changes the tooltip.
    ///
    /// #### Parameters
    ///
    /// - `tooltip`: the tooltip, may be null
    public static void setTooltip(String tooltip) {
        STATE.tooltip = tooltip;
        update();
    }

    /// The current tooltip.
    ///
    /// #### Returns
    ///
    /// the tooltip or null
    public static String getTooltip() {
        return STATE.tooltip;
    }

    /// Appends an item to the tray menu.
    ///
    /// #### Parameters
    ///
    /// - `label`: the item text
    /// - `action`: called on the EDT when the item is chosen
    public static void addMenuItem(String label, ActionListener action) {
        if (label == null || action == null) {
            throw new IllegalArgumentException("label and action are required");
        }
        LABELS.add(label);
        ACTIONS.add(action);
        update();
    }

    /// Removes every menu item.
    public static void clearMenu() {
        LABELS.clear();
        ACTIONS.clear();
        update();
    }

    /// The number of menu items.
    ///
    /// #### Returns
    ///
    /// the menu item count
    public static int getMenuItemCount() {
        return LABELS.size();
    }

    /// Adds a listener called on the EDT when the tray icon is clicked.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public static void addClickListener(ActionListener l) {
        if (l != null && !CLICK.contains(l)) {
            CLICK.add(l);
        }
    }

    /// Removes a click listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public static void removeClickListener(ActionListener l) {
        CLICK.remove(l);
    }

    /// Called by the port on the EDT when the tray icon is clicked. Not meant
    /// for application code.
    public static void fireClicked() {
        ActionListener[] arr = CLICK.toArray(new ActionListener[CLICK.size()]);
        for (ActionListener l : arr) {
            l.actionPerformed(new ActionEvent(SystemTray.class));
        }
    }

    /// Called by the port on the EDT when a menu item is chosen. Not meant
    /// for application code.
    ///
    /// #### Parameters
    ///
    /// - `index`: the item position, as passed to the port
    public static void fireMenuItem(int index) {
        if (index < 0 || index >= ACTIONS.size()) {
            return;
        }
        ACTIONS.get(index).actionPerformed(new ActionEvent(LABELS.get(index)));
    }

    private static void update() {
        CodenameOneImplementation impl = implInstance;
        if (impl == null || !impl.getFeaturePlatforms().getDesktopIntegration().isSystemTraySupported()) {
            return;
        }
        impl.getFeaturePlatforms().getDesktopIntegration().setSystemTray(STATE.icon, STATE.tooltip, LABELS.toArray(new String[LABELS.size()]));
    }

    private static final class State {
        private Image icon;
        private String tooltip;
    }
}
