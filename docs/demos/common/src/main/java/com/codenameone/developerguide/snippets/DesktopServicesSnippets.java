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
package com.codenameone.developerguide.snippets;

import com.codename1.desktop.DesktopNotifications;
import com.codename1.desktop.GlobalHotkeys;
import com.codename1.desktop.SystemTray;
import com.codename1.io.Log;
import com.codename1.ui.FontImage;
import com.codename1.ui.Image;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;

/// Snippets for the tray, hotkey and desktop notification section of the
/// Desktop Integration chapter.
public class DesktopServicesSnippets {

    public void tray() {
        // tag::desktop-system-tray[]
        if (SystemTray.isSupported()) {
            Image icon = FontImage.createMaterial(FontImage.MATERIAL_CLOUD, "Label", 4);
            SystemTray.show(icon, "Sync is running");
            SystemTray.addMenuItem("Sync now", new ActionListener() {
                public void actionPerformed(ActionEvent evt) {
                    Log.p("Sync requested");
                }
            });
            SystemTray.addClickListener(new ActionListener() {
                public void actionPerformed(ActionEvent evt) {
                    Log.p("Tray icon clicked");
                }
            });
        }
        // end::desktop-system-tray[]
    }

    public void hotkey() {
        // tag::desktop-global-hotkey[]
        if (GlobalHotkeys.isSupported()) {
            int id = GlobalHotkeys.register('K', GlobalHotkeys.MOD_CTRL | GlobalHotkeys.MOD_SHIFT,
                    new ActionListener() {
                        public void actionPerformed(ActionEvent evt) {
                            Log.p("Quick capture");
                        }
                    });
            Log.p("System wide: " + GlobalHotkeys.isGlobal() + ", id " + id);
        }
        // end::desktop-global-hotkey[]
    }

    public void notification() {
        // tag::desktop-show-notification[]
        if (DesktopNotifications.isSupported()) {
            DesktopNotifications.show("sync-done", "Sync finished", "42 files are up to date");
        }
        // end::desktop-show-notification[]
    }
}
