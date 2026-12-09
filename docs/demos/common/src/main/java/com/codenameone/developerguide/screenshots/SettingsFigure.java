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
package com.codenameone.developerguide.screenshots;

import com.codename1.settings.DebugUnlock;
import com.codename1.settings.Setting;
// tag::settings-builder[]
import com.codename1.settings.Settings;
// end::settings-builder[]
import com.codename1.settings.SettingsForm;
import com.codename1.ui.Form;

/// The settings screen figures for the Settings chapter: the screen as a user
/// sees it, and the same screen once the debug settings are unlocked.
///
/// The tagged region is what the chapter includes, so the listing is the code
/// that produced the picture. The registry is global, so each build starts by
/// clearing it and the stored values, which keeps the picture independent of
/// whatever an earlier figure or run left behind.
public final class SettingsFigure implements GuideFigure {
    private final boolean debug;

    /// Creates the figure.
    ///
    /// - `debug`: true for the variant with the debug settings unlocked
    public SettingsFigure(boolean debug) {
        this.debug = debug;
    }

    @Override
    public String id() {
        return debug ? "settings-debug-unlocked" : "settings-screen";
    }

    @Override
    public Form build() {
        Settings.resetAll();
        for (Setting s : Settings.getAll()) {
            Settings.remove(s.getKey());
        }
        Settings.setDebugUnlock(debug ? DebugUnlock.always() : DebugUnlock.never());
        Settings.setVersionText("Notes 2.4 (build 311)");
        declare();
        return new SettingsForm(null);
    }

    static void declare() {
        // tag::settings-builder[]
        Settings.group("Display")
                .bool("darkMode", "Dark mode", false)
                .describe("Use dark colors throughout the app")
                .integer("fontSize", "Font size", 14, 10, 24)
                .choice("startScreen", "Start screen", "Notes", "Notes", "Folders", "Search");
        Settings.group("Sync")
                .bool("cellular", "Sync over cellular", true)
                .describe("Turn off to sync on Wi-Fi only")
                .advanced()
                .integer("syncInterval", "Sync interval (minutes)", 15, 5, 120);
        Settings.group("Developer")
                .debug()
                .choice("server", "Server", "production", "production", "staging", "local")
                .bool("verboseLog", "Verbose logging", false)
                .action("crash", "Crash now", () -> {
                    throw new IllegalStateException("Test crash from the settings screen");
                });
        // end::settings-builder[]
    }
}
