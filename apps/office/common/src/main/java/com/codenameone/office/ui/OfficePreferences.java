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
import com.codename1.l10n.L10NManager;
import com.codename1.settings.ActionSetting;
import com.codename1.settings.BooleanSetting;
import com.codename1.settings.ChoiceSetting;
import com.codename1.settings.DebugUnlock;
import com.codename1.settings.IntSetting;
import com.codename1.settings.Setting;
import com.codename1.settings.Settings;
import com.codename1.settings.SettingsForm;
import com.codename1.settings.SettingsPanel;
import com.codename1.spellcheck.Proofreader;
import com.codename1.spellcheck.SpellChecker;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.components.SpanLabel;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.wordprocessing.DocumentView;
import com.codenameone.office.model.PartKind;

/// Quantum Office's Settings window (App menu, Settings..., Cmd+,), built on
/// `com.codename1.settings`. Every preference a person chooses is here, in the sections
/// Pages and Keynote use: General, Appearance, Editing, Accounts, AI, Privacy and Advanced. Each setting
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
    /// The Privacy section.
    public static final String PRIVACY = "Privacy";
    /// The Advanced section.
    public static final String ADVANCED = "Advanced";

    /// The kind of file File, New (Cmd+N) makes.
    public static final String DEFAULT_KIND_KEY = "office.defaultNewKind";
    /// How many files File, Open Recent lists.
    public static final String RECENT_COUNT_KEY = "office.recentCount";
    /// Whether an open document saves itself after each change.
    public static final String AUTOSAVE_KEY = "office.autosave";

    /// The unit rulers and the inspector's measurements are shown in: `in`, `cm` or `pt`.
    public static final String UNITS_KEY = "office.units";
    /// Whether the word processor underlines misspelled words as they are typed.
    public static final String SPELL_KEY = "office.spellAsYouType";
    /// Whether typing turns straight quotes into curly ones and two hyphens into a dash.
    public static final String SMART_QUOTES_KEY = "office.smartQuotes";

    private static final String ACCOUNTS_PLACEHOLDER = "office.accounts.none";
    private static boolean installed;
    private static boolean accountsRegistered;
    // the window the Settings window was opened over: live changes apply to it
    private static Form owner;

    private OfficePreferences() {
    }

    /// Registers every setting, once; the app calls it at start and `show` calls it too.
    public static void install() {
        if (installed) {
            return;
        }
        installed = true;
        Settings.setTitle("Settings");
        Settings.setVersionText("Quantum Office " + com.codenameone.office.OfficeVersion.describe());
        // nothing of the debug tier ships to people using the app
        Settings.setDebugUnlock(DebugUnlock.never());
        Settings.setGroupIcon(GENERAL, FontImage.MATERIAL_SETTINGS);
        Settings.setGroupIcon(APPEARANCE, FontImage.MATERIAL_PALETTE);
        Settings.setGroupIcon(EDITING, FontImage.MATERIAL_EDIT);
        Settings.setGroupIcon(ACCOUNTS, FontImage.MATERIAL_ACCOUNT_CIRCLE);
        Settings.setGroupIcon(AI, FontImage.MATERIAL_AUTO_AWESOME);
        Settings.setGroupIcon(PRIVACY, FontImage.MATERIAL_PRIVACY_TIP);
        Settings.setGroupIcon(ADVANCED, FontImage.MATERIAL_TUNE);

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

        BooleanSetting invert = new BooleanSetting("office.invertEditing", "Dark page while dark", false);
        invert.setDescription("Shows pages, sheets, slides and drawings inverted when the app is dark; "
                + "the file's colours do not change");
        // each choice reaches the open window at once, as the Mac's Settings windows do
        invert.addChangeListener(x -> redecorate());
        BooleanSetting iconOnly = new BooleanSetting(com.codenameone.office.commands.CommandBar.PREF_ICON_ONLY,
                "Toolbar icons only", false);
        iconOnly.setDescription("Hides the names under the toolbar's icons");
        iconOnly.addChangeListener(x -> refreshBars());
        Settings.group(APPEARANCE).setting(new AppearanceSetting())
                .describe("Automatic follows the system's light or dark setting")
                .setting(invert).setting(iconOnly);

        ChoiceSetting units = new ChoiceSetting(UNITS_KEY, "Ruler units", "in",
                new String[] {"in", "cm", "pt"}, new String[] {"Inches", "Centimeters", "Points"});
        units.setDescription("The rulers' scale");
        units.addChangeListener(x -> repaintOwner());
        BooleanSetting spell = new BooleanSetting(SPELL_KEY, "Check spelling while typing", true);
        spell.setDescription("Underlines misspelled words in documents");
        spell.addChangeListener(x -> respell(owner));
        BooleanSetting smart = new BooleanSetting(SMART_QUOTES_KEY, "Use smart quotes and dashes", true);
        smart.setDescription("Turns straight quotes into curly ones and two hyphens into a dash");

        Settings.group(EDITING).setting(units).setting(spell).setting(smart)
                .bool("office.autocorrect.capitalize", "Capitalize sentences", true)
                .bool(com.codenameone.office.edit.PresenterSettings.PREFIX + "nextProminent",
                        "Presenter: larger next slide", false)
                .bool(com.codenameone.office.edit.PresenterSettings.PREFIX + "countdown",
                        "Presenter: count down", false)
                .integer(com.codenameone.office.edit.PresenterSettings.PREFIX + "countdownMinutes",
                        "Presenter: timer minutes", 20, 1, 600)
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

        // off until the person turns it on, here or from the banner after a crash
        Settings.group(PRIVACY).setting(new com.codenameone.office.crash.CrashReportsSetting());
        // the levels of end-to-end encryption a person picks between: trust keys on first
        // sight (off), or compare a safety number before anybody is given a document's key
        Settings.group(PRIVACY)
                .bool(com.codenameone.office.server.ServerStorageProvider.VERIFY_FIRST_PREF,
                        "Verify people before sharing encrypted documents", false)
                .describe("Compare a safety number with a person before they are first given the key to "
                        + "an end-to-end encrypted document");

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
        OfficePreferences.owner = owner;
        if (CN.isDesktop() && !HomeScreen.isNarrow()) {
            showWindow();
            return;
        }
        // a phone or tablet: the list of sections, each opening its own page
        SettingsForm f = new SettingsForm(owner);
        f.getPanel().setPresentation(SettingsPanel.NAVIGATION);
        f.show();
    }

    // the desktop Settings window: a toolbar of section tabs, titled after the section shown,
    // over the window it changes
    private static void showWindow() {
        buildWindow().showPacked(BorderLayout.CENTER, false);
    }

    /// The desktop Settings window, not yet shown. It is sized by its content
    /// (`SettingsPanel`'s `TABS` presentation): as wide as the widest section, as tall as
    /// the one shown, re-packed on every tab change the way a macOS Settings window
    /// resizes, and never taller than the screen leaves room for (`SettingsPanel#setFitArea`), where
    /// the section scrolls.
    ///
    /// A change applies the moment it is made, as on macOS, so there is no OK or Cancel:
    /// the window closes from the close button in its title bar, Escape or Done, and the
    /// line at its foot says nothing needs saving. It does not close on a click outside
    /// it -- a stray click must not dismiss a window someone is working in.
    static Dialog buildWindow() {
        final Dialog d = new Dialog(new BorderLayout());
        d.setName("settingsWindow");
        // the window draws its own title bar: the section's name centred, as a macOS
        // Settings window has it, and a close button beside it
        d.getTitleComponent().setHidden(true);
        final Label title = new Label("", "DialogTitle");
        title.setName("settingsTitle");
        title.setAlignment(Component.CENTER);
        final SettingsPanel panel = windowPanel();
        panel.addSectionListener(e -> {
            title.setText(panel.getSection());
            if (d.isVisible()) {
                d.growOrShrink();
            }
        });
        title.setText(panel.getSection());
        Runnable close = d::dispose;
        Button x = new Button("", "SettingsWindowClose");
        x.setName("settingsClose");
        x.setMaterialIcon(FontImage.MATERIAL_CLOSE, 3);
        x.addActionListener(e -> close.run());
        Container bar = new Container(new BorderLayout(BorderLayout.CENTER_BEHAVIOR_CENTER_ABSOLUTE));
        bar.add(BorderLayout.CENTER, title);
        // where the platform puts a window's close button: left on a Mac, right elsewhere
        bar.add(isMac() ? BorderLayout.WEST : BorderLayout.EAST, x);
        d.add(BorderLayout.NORTH, bar);
        d.add(BorderLayout.CENTER, panel);
        SpanLabel note = new SpanLabel("Changes are saved as you make them.", "SettingsFootnote");
        note.setName("settingsFootnote");
        Container foot = new Container(new BorderLayout(), "SettingsFooter");
        foot.add(BorderLayout.CENTER, note);
        if (!isMac()) {
            // Windows, Linux and touch keep a button to finish with; a Mac window has only its close box
            Button done = new Button("Done", "DialogButton");
            done.setName("settingsDone");
            done.addActionListener(e -> close.run());
            foot.add(BorderLayout.EAST, done);
        }
        d.add(BorderLayout.SOUTH, foot);
        d.addKeyListener(27, e -> close.run());
        // Window > Close: Cmd+W on a Mac, Ctrl+W elsewhere, as every desktop window answers
        Command closeWindow = new Command("Close") {
            @Override
            public void actionPerformed(ActionEvent e) {
                close.run();
            }
        };
        closeWindow.setDesktopMenu("Window");
        closeWindow.setDesktopShortcut('W');
        d.addKeyboardShortcut(closeWindow);
        d.setBackCommand(new Command("Close") {
            @Override
            public void actionPerformed(ActionEvent e) {
                close.run();
            }
        });
        return d;
    }

    static boolean isMac() {
        return CN.getProperty("os.name", "").regionMatches(true, 0, "mac", 0, 3);
    }

    // the Settings window's content: section tabs over the section, sized by its content
    static SettingsPanel windowPanel() {
        SettingsPanel panel = new SettingsPanel();
        panel.setPresentation(SettingsPanel.TABS);
        return panel;
    }

    /// The unit rulers show: `in`, `cm` or `pt`.
    ///
    /// #### Returns
    ///
    /// the unit
    public static String units() {
        String u = Preferences.get(UNITS_KEY, "in");
        return "cm".equals(u) || "pt".equals(u) ? u : "in";
    }

    /// Whether typing turns straight quotes into curly ones and two hyphens into a dash.
    ///
    /// #### Returns
    ///
    /// true when it does
    public static boolean smartQuotes() {
        return Preferences.get(SMART_QUOTES_KEY, true);
    }

    /// Underlines misspellings in a document view as it is typed, or stops, as Check
    /// spelling while typing says. A proofreader chosen for another language is kept.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document view
    public static void applySpelling(DocumentView view) {
        if (!Preferences.get(SPELL_KEY, true)) {
            view.setProofreader(null);
            return;
        }
        if (view.getProofreader() == null) {
            SpellChecker sc = SpellChecker.forLanguage(spellingLanguage());
            if (sc != null) {
                view.setProofreader(new Proofreader(sc, null));
            }
        }
    }

    private static String spellingLanguage() {
        String l = L10NManager.getInstance().getLanguage();
        return l == null || l.length() == 0 ? "en_US" : l;
    }

    private static void respell(Component c) {
        if (c instanceof DocumentView) {
            applySpelling((DocumentView) c);
        } else if (c instanceof Container) {
            for (Component k : (Container) c) {
                respell(k);
            }
        }
    }

    private static void redecorate() {
        if (owner != null) {
            Appearance.decorate(owner.getContentPane());
        }
    }

    private static void refreshBars() {
        Object set = owner == null ? null : owner.getClientProperty(
                com.codenameone.office.commands.CommandSet.FORM_KEY);
        if (set instanceof com.codenameone.office.commands.CommandSet) {
            ((com.codenameone.office.commands.CommandSet) set).fireChanged();
            owner.revalidate();
        }
    }

    private static void repaintOwner() {
        if (owner != null) {
            owner.repaint();
        }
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
        // in the order macOS System Settings shows them, as one segmented control
        private static final String[] VALUES = {"light", "dark", "auto"};

        AppearanceSetting() {
            super("office.appearance", "Theme", "auto", VALUES,
                    new String[] {"Light", "Dark", "Automatic"});
            setPresentation(SEGMENTED);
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
