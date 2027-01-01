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
import com.codename1.settings.Settings;
import com.codename1.settings.SettingsPanel;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.developerguide.settings.SettingsLayouts;

/// The settings panel as section tabs, or as a list of sections.
public final class SettingsLayoutFigure implements GuideFigure {
    private final int presentation;

    /// Creates the figure for one of the presentations of `SettingsPanel`.
    public SettingsLayoutFigure(int presentation) {
        this.presentation = presentation;
    }

    @Override
    public String id() {
        return presentation == SettingsPanel.TABS ? "settings-tabs" : "settings-navigation";
    }

    @Override
    public Form build() {
        Settings.resetAll();
        for (Setting s : Settings.getAll()) {
            Settings.remove(s.getKey());
        }
        Settings.setDebugUnlock(DebugUnlock.never());
        Settings.setVersionText("Notes 2.4 (build 311)");
        SettingsLayouts.declare();
        SettingsPanel panel = new SettingsPanel();
        panel.setPresentation(presentation);
        Form f = new Form("Settings", new BorderLayout());
        f.add(BorderLayout.CENTER, panel);
        return f;
    }
}
