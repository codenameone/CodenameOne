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

// tag::settings-install[]
import com.codename1.settings.DebugUnlock;
import com.codename1.settings.Settings;
import com.codename1.ui.Form;
// end::settings-install[]

/// Installing the settings command and choosing the debug unlock policy, for
/// the Settings chapter.
public final class SettingsInstall {
    private SettingsInstall() {
    }

    /// Builds a main form carrying the settings command.
    ///
    /// #### Returns
    ///
    /// the form
    public static Form install() {
        // tag::settings-install[]
        Form mainForm = new Form("Notes");
        Settings.setDebugUnlock(DebugUnlock.tapSequence(7).withPasscode("4321"));
        Settings.install(mainForm);
        mainForm.show();
        // end::settings-install[]
        return mainForm;
    }
}
