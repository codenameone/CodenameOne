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
package com.codenameone.developerguide.settings;

import com.codename1.settings.ChoiceSetting;
import com.codename1.settings.Settings;
import com.codename1.settings.SettingsPanel;
import com.codename1.ui.Command;
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.layouts.BorderLayout;

/// The settings panel in the layouts the chapter shows.
public final class SettingsLayouts {
    private SettingsLayouts() {
    }

    /// Declares two sections with icons and a segmented choice.
    public static void declare() {
        // tag::settings-sections[]
        Settings.group("General")
                .choice("theme", "Theme", "Auto", "Light", "Dark", "Auto")
                .bool("startAtLogin", "Open at login", true)
                .integer("fontSize", "Font size", 14, 10, 24);
        Settings.group("Sync")
                .bool("cellular", "Sync over cellular", true)
                .describe("Turn off to sync on Wi-Fi only");
        Settings.setGroupIcon("General", FontImage.MATERIAL_SETTINGS);
        Settings.setGroupIcon("Sync", FontImage.MATERIAL_SYNC);
        ((ChoiceSetting) Settings.get("theme")).setPresentation(ChoiceSetting.SEGMENTED);
        // end::settings-sections[]
    }

    /// Shows the settings as a tabbed dialog.
    public static void showDialog() {
        // tag::settings-panel[]
        SettingsPanel panel = new SettingsPanel();
        panel.setPresentation(SettingsPanel.TABS);
        Dialog dialog = new Dialog("Settings", new BorderLayout());
        dialog.add(BorderLayout.CENTER, panel);
        // The panel is as tall as the section it shows, so the dialog follows it.
        panel.addSectionListener(e -> dialog.growOrShrink());
        dialog.setBackCommand(new Command("Close"));
        dialog.setDisposeWhenPointerOutOfBounds(true);
        dialog.show();
        // end::settings-panel[]
    }
}
