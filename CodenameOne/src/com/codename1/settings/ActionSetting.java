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
package com.codename1.settings;

/// A button in the settings screen that runs an action -- "Clear cache",
/// "Send logs", "Crash now". It stores nothing.
public class ActionSetting extends Setting {
    private final Runnable action;

    /// Creates the setting.
    ///
    /// #### Parameters
    ///
    /// - `key`: an identifier, unique among the settings; nothing is stored
    ///   under it
    ///
    /// - `title`: the button's text
    ///
    /// - `action`: what the button runs, on the EDT
    public ActionSetting(String key, String title, Runnable action) {
        super(key, title);
        if (action == null) {
            throw new IllegalArgumentException("An action setting needs an action");
        }
        this.action = action;
    }

    /// Runs the action, then tells the listeners.
    public void run() {
        action.run();
        fireChanged();
    }

    @Override
    public boolean isPersistent() {
        return false;
    }

    @Override
    public boolean isSet() {
        return false;
    }

    @Override
    public String getValueAsString() {
        return "";
    }
}
