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
package com.codenameone.office.ui;

import com.codename1.io.Preferences;
import com.codename1.settings.ActionSetting;
import com.codename1.settings.BooleanSetting;
import com.codename1.settings.ChoiceSetting;
import com.codename1.settings.DebugUnlock;
import com.codename1.settings.IntSetting;
import com.codename1.settings.Setting;
import com.codename1.settings.Settings;
import com.codename1.ui.Form;
import com.codenameone.office.model.PartKind;

/// Quantum Office's Settings window (App menu, Settings..., Cmd+,), built on
/// `com.codename1.settings`. Every preference a person chooses is here, in the sections
/// Pages and Keynote use: General, Appearance, Editing, Accounts, AI and Advanced. Each setting
/// keeps the key and the stored type the app always used, so nothing set before is lost.
///
/// What is not here is state rather than a choice: window and panel sizes, which tours were
/// offered, recent folders, toolbar and shortcut customizations (they have their own Customize
/// windows), cloud sign-ins and the server session.
public final class OfficePreferences {
    /// The General section.
    public static final String GENERAL = "General";
    /// The Appearance section.
    public static final String APPEARANCE = "Appearance";
    /// The Editing section.
    public static final String EDITING = "Editing";
    /// The Accounts section, which storage and cloud providers fill through `registerPane`.
    public static final String ACCOUNTS = "Accounts";
    /// The AI section.
    public static final String AI = "AI";
    /// The Advanced section.
    public static final String ADVANCED = "Advanced";

    /// The kind of file File, New (Cmd+N) makes.
    public static final String DEFAULT_KIND_KEY = "office.defaultNewKind";
    /// How many files File, Open Recent lists.
    public static final String RECENT_COUNT_KEY = "office.recentCount";
    /// Whether an open document saves itself after each change.
    public static final String AUTOSAVE_KEY = "office.autosave";

    private static final String ACCOUNTS_PLACEHOLDER = "office.accounts.none";
    private static boolean installed;
    private static boolean accountsRegistered;

    private OfficePreferences() {
    }

    /// Registers every setting, once; the app calls it at start and `show` calls it too.
    public static void install() {
        if (installed) {
            return;
        }
        installed = true;
        Settings.setTitle("Settings");
        Settings.setVersionText("Quantum Office");
        // nothing of the debug tier ships to people using the app
        Settings.setDebugUnlock(DebugUnlock.never());

        ChoiceSetting kind = new ChoiceSetting(DEFAULT_KIND_KEY, "New document type",
                PartKind.DOCUMENT.getId(), kindIds(), kindLabels());
        kind.setDescription("What File, New (Cmd+N) makes");
        Settings.group(GENERAL).setting(kind)
                .setting(new IntSetting(RECENT_COUNT_KEY, "Recent files to list", 10, 0, 20))
                .describe("How many files File, Open Recent shows")
                .bool(AUTOSAVE_KEY, "Save automatically", true)
                .describe("Writes each change to the file a moment after it is made")
                .bool("office.defaultApp.dontAsk", "Don't ask to be the default app", false)
                .action("office.defaultApp.choose", "Default app...",
                        () -> com.codenameone.office.DefaultApps.showSettings());

        Settings.group(APPEARANCE).setting(new AppearanceSetting())
                .describe("Automatic follows the system's light or dark setting")
                .bool("office.invertEditing", "Dark page while dark", false)
                .describe("Shows pages, sheets, slides and drawings inverted when the app is dark; "
                        + "the file's colours do not change")
                .bool(com.codenameone.office.commands.CommandBar.PREF_ICON_ONLY, "Toolbar icons only", false);

        Settings.group(EDITING)
                .bool("office.autocorrect.capitalize", "Capitalize the first letter of sentences", true)
                .bool(com.codenameone.office.edit.PresenterSettings.PREFIX + "nextProminent",
                        "Presenter: larger next slide", false)
                .bool(com.codenameone.office.edit.PresenterSettings.PREFIX + "countdown",
                        "Presenter: count down", false)
                .integer(com.codenameone.office.edit.PresenterSettings.PREFIX + "countdownMinutes",
                        "Presenter: countdown minutes", 20, 1, 600)
                .integer(com.codenameone.office.edit.PresenterSettings.PREFIX + "notesSize",
                        "Presenter: notes text size", 5, 3, 12);

        Settings.group(ACCOUNTS).setting(new ActionSetting(ACCOUNTS_PLACEHOLDER, "Storage accounts",
                () -> com.codenameone.office.commands.Ask.tell("Accounts",
                        "Connect a cloud account from the file list's sidebar."))
                .setDescription("Cloud and server accounts appear here once connected"));

        Settings.group(AI)
                .action("office.ai.setup", "Model and endpoint...",
                        () -> com.codenameone.office.ai.AiSetup.show(
                                com.codename1.ui.Display.getInstance().getCurrent()))
                .describe("The on-device, downloaded or server model the AI commands use")
                .bool(com.codenameone.office.ai.DocumentAsk.CLOUD_PREF, "Search cloud files when asking", false);

        Settings.group(ADVANCED).advanced()
                .action("office.settings.reset", "Restore default settings", Settings::resetAll)
                .describe("Returns every setting on this screen to its default");
    }

    /// Adds a setting to a section, for a part of the app that owns its own settings: a storage
    /// provider adds its account rows to `ACCOUNTS` this way. The first setting registered in
    /// Accounts replaces its placeholder row.
    ///
    /// #### Parameters
    ///
    /// - `section`: one of the section constants, or a new section's name
    /// - `setting`: the setting
    public static void registerPane(String section, Setting setting) {
        install();
        if (ACCOUNTS.equals(section) && !accountsRegistered) {
            accountsRegistered = true;
            Settings.remove(ACCOUNTS_PLACEHOLDER);
        }
        setting.setGroup(section);
        Settings.add(setting);
    }

    /// Opens the Settings window over a form.
    ///
    /// #### Parameters
    ///
    /// - `owner`: the form it returns to
    public static void show(Form owner) {
        install();
        new com.codename1.settings.SettingsForm(owner).show();
    }

    /// The kind of file File, New makes.
    public static PartKind defaultKind() {
        PartKind k = PartKind.forId(Preferences.get(DEFAULT_KIND_KEY, PartKind.DOCUMENT.getId()));
        return k == null ? PartKind.DOCUMENT : k;
    }

    /// How many files File, Open Recent lists.
    public static int recentCount() {
        return Math.max(0, Math.min(20, Preferences.get(RECENT_COUNT_KEY, 10)));
    }

    private static String[] kindIds() {
        PartKind[] all = PartKind.values();
        String[] out = new String[all.length];
        for (int i = 0; i < all.length; i++) {
            out[i] = all[i].getId();
        }
        return out;
    }

    private static String[] kindLabels() {
        PartKind[] all = PartKind.values();
        String[] out = new String[all.length];
        for (int i = 0; i < all.length; i++) {
            out[i] = all[i].getLabel();
        }
        return out;
    }

    /// Light, Dark or Automatic, kept as the number `Appearance` always stored so a choice made
    /// before this screen existed still reads.
    static final class AppearanceSetting extends ChoiceSetting {
        private static final String[] VALUES = {"auto", "light", "dark"};

        AppearanceSetting() {
            super("office.appearance", "Appearance", "auto", VALUES,
                    new String[] {"Automatic", "Light", "Dark"});
        }

        @Override
        public String get() {
            int m = Appearance.getMode();
            return m == Appearance.LIGHT ? "light" : m == Appearance.DARK ? "dark" : "auto";
        }

        // Restore default settings: Automatic, applied now rather than at the next start
        @Override
        public void reset() {
            Appearance.setMode(Appearance.SYSTEM);
        }

        @Override
        public void set(String value) {
            if ("light".equals(value)) {
                Appearance.setMode(Appearance.LIGHT);
            } else if ("dark".equals(value)) {
                Appearance.setMode(Appearance.DARK);
            } else {
                Appearance.setMode(Appearance.SYSTEM);
            }
        }
    }
}
