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

import com.codename1.io.Preferences;
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Toolbar;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The application's settings: one registry of `Setting` objects, a generated
/// settings screen for them and a command that opens it from the right place
/// on every platform.
///
/// Declare a setting once and it is persisted, shown and kept in sync. The
/// shortest way is an annotated class, which the build turns into
/// registrations before the application starts:
///
/// ```java
/// @PreferenceGroup("Display")
/// public class DisplayPrefs {
///     @Preference(title = "Dark mode")
///     public static boolean darkMode;
///
///     @Preference(title = "Font size", min = 10, max = 24)
///     public static int fontSize = 14;
///
///     @Preference(title = "Server", visibility = SettingVisibility.DEBUG,
///             choices = {"production", "staging"})
///     public static String server = "production";
/// }
/// ```
///
/// The fields always hold the current value, so the application reads
/// `DisplayPrefs.fontSize` as it would any field. The same settings can be
/// declared at run time instead:
///
/// ```java
/// import com.codename1.settings.Settings;
///
/// Settings.group("Display")
///         .bool("darkMode", "Dark mode", false)
///         .integer("fontSize", "Font size", 14, 10, 24);
/// ```
///
/// Then add the command to a form, which on a desktop build puts "Settings..."
/// in the macOS application menu, under Tools on Windows and under Edit on
/// Linux, and in the overflow menu on a phone:
///
/// ```java
/// import com.codename1.settings.Settings;
/// import com.codename1.ui.Form;
///
/// Form form = new Form("Notes");
/// Settings.install(form);
/// ```
///
/// Settings marked `Setting#VISIBILITY_DEBUG` stay hidden until they are
/// unlocked, see `DebugUnlock`. Everything here runs on the EDT.
public final class Settings {
    private static final String DEBUG_UNLOCKED_KEY = "cn1.settings.debugUnlocked";

    private static final ArrayList<Setting> SETTINGS = new ArrayList<Setting>();
    private static DebugUnlock debugUnlock = DebugUnlock.tapSequence(7);
    private static String title;
    private static final Map<String, Character> GROUP_ICONS = new HashMap<String, Character>();

    /// Sets the icon a section shows in the tabbed and navigation presentations of
    /// `SettingsPanel`, the way a desktop Settings window labels each pane of its toolbar.
    ///
    /// #### Parameters
    ///
    /// - `group`: the section's name
    /// - `materialIcon`: a `FontImage` material icon, or 0 for none
    public static void setGroupIcon(String group, char materialIcon) {
        if (materialIcon == 0) {
            GROUP_ICONS.remove(group);
        } else {
            GROUP_ICONS.put(group, Character.valueOf(materialIcon));
        }
    }

    /// The icon `setGroupIcon` gave a section.
    ///
    /// #### Parameters
    ///
    /// - `group`: the section's name
    ///
    /// #### Returns
    ///
    /// the material icon, or 0 for none
    public static char getGroupIcon(String group) {
        Character c = group == null ? null : GROUP_ICONS.get(group);
        return c == null ? 0 : c.charValue();
    }
    private static String versionText;

    private Settings() {
    }

    /// Registers a setting. A setting registered earlier under the same key is
    /// replaced, so registering the same declarations twice is harmless.
    ///
    /// #### Parameters
    ///
    /// - `setting`: the setting
    ///
    /// #### Returns
    ///
    /// the setting
    public static Setting add(Setting setting) {
        for (int i = 0; i < SETTINGS.size(); i++) {
            if (SETTINGS.get(i).getKey().equals(setting.getKey())) {
                // The replaced setting must stop listening, or its listeners keep
                // firing (and it stays reachable) through Preferences.
                SETTINGS.get(i).detach();
                SETTINGS.set(i, setting);
                return setting;
            }
        }
        SETTINGS.add(setting);
        return setting;
    }

    /// Unregisters the setting stored under `key` and drops its change
    /// listeners. Its stored value is kept.
    ///
    /// #### Returns
    ///
    /// the removed setting, or null
    public static Setting remove(String key) {
        for (int i = 0; i < SETTINGS.size(); i++) {
            if (SETTINGS.get(i).getKey().equals(key)) {
                Setting removed = SETTINGS.remove(i);
                // Like a replaced one, a removed setting stops listening.
                removed.detach();
                return removed;
            }
        }
        return null;
    }

    /// The setting stored under `key`, or null.
    public static Setting get(String key) {
        for (Setting s : SETTINGS) {
            if (s.getKey().equals(key)) {
                return s;
            }
        }
        return null;
    }

    /// Every registered setting, in registration order.
    public static List<Setting> getAll() {
        return new ArrayList<Setting>(SETTINGS);
    }

    /// Forgets every stored value, so each setting answers its default again.
    public static void resetAll() {
        for (Setting s : SETTINGS) {
            s.reset();
        }
    }

    /// Starts declaring settings in a section of the settings screen.
    ///
    /// #### Parameters
    ///
    /// - `name`: the section's title, or null for the general section
    ///
    /// #### Returns
    ///
    /// a builder that registers each setting as it is declared
    public static Group group(String name) {
        return new Group(name);
    }

    /// Sets how debug settings are unlocked, see `DebugUnlock`.
    public static void setDebugUnlock(DebugUnlock policy) {
        if (policy == null) {
            throw new IllegalArgumentException("Use DebugUnlock.never() to turn debug settings off");
        }
        debugUnlock = policy;
    }

    /// The policy that unlocks debug settings.
    public static DebugUnlock getDebugUnlock() {
        return debugUnlock;
    }

    /// True when settings marked `Setting#VISIBILITY_DEBUG` are shown.
    public static boolean isDebugUnlocked() {
        switch (debugUnlock.getMode()) {
            case DebugUnlock.NEVER:
                return false;
            case DebugUnlock.ALWAYS:
                return true;
            default:
                if (debugUnlock.isUnlockedInSimulator() && isSimulator()) {
                    return true;
                }
                return Preferences.get(DEBUG_UNLOCKED_KEY, (String) null) != null;
        }
    }

    private static boolean isSimulator() {
        return Display.isInitialized() && CN.isSimulator();
    }

    /// Unlocks or hides the debug settings, remembered across launches. Has no
    /// effect under `DebugUnlock#never()` or `DebugUnlock#always()`. The
    /// settings screen calls this itself; an application may call it from a
    /// gesture of its own.
    public static void setDebugUnlocked(boolean unlocked) {
        if (unlocked) {
            Preferences.set(DEBUG_UNLOCKED_KEY, true);
        } else {
            Preferences.delete(DEBUG_UNLOCKED_KEY);
        }
    }

    /// True when `setting` is shown given the current unlock state and whether
    /// advanced settings are requested.
    static boolean isVisible(Setting setting, boolean advanced) {
        switch (setting.getVisibility()) {
            case Setting.VISIBILITY_DEBUG:
                return isDebugUnlocked();
            case Setting.VISIBILITY_ADVANCED:
                return advanced;
            default:
                return true;
        }
    }

    /// The settings screen's title; null means the platform's own name for the
    /// settings command (Settings, Options or Preferences).
    public static void setTitle(String t) {
        title = t;
    }

    static String getTitle() {
        if (title != null) {
            return title;
        }
        // The menu label says "Settings..." because it opens a window; the
        // window's own title does not carry the ellipsis.
        String name = createCommand().getCommandName();
        if (name.endsWith("...")) {
            return name.substring(0, name.length() - 3);
        }
        if (name.length() > 0 && name.charAt(name.length() - 1) == (char) 0x2026) {
            return name.substring(0, name.length() - 1);
        }
        return name;
    }

    /// The text of the version row at the bottom of the settings screen, which
    /// is also what the user taps to unlock debug settings. Defaults to the
    /// application's name and version.
    public static void setVersionText(String text) {
        versionText = text;
    }

    static String getVersionText() {
        if (versionText != null) {
            return versionText;
        }
        Display d = Display.getInstance();
        String name = d.getProperty("AppName", "");
        String version = d.getProperty("AppVersion", "");
        String text = (name + " " + version).trim();
        return text.length() == 0 ? "Version" : text;
    }

    /// Creates the command that opens the settings screen. It carries
    /// `Command#DESKTOP_ROLE_SETTINGS`, so a desktop build's native menu bar
    /// places it the way the platform's own applications do.
    public static Command createCommand() {
        return Command.createDesktopRole(Command.DESKTOP_ROLE_SETTINGS, new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                show();
            }
        });
    }

    /// Adds the settings command to `form`: its overflow menu on a phone or
    /// tablet, the native menu bar on a desktop build that has one.
    ///
    /// #### Returns
    ///
    /// the command that was added
    public static Command install(Form form) {
        Command cmd = createCommand();
        Toolbar tb = form.getToolbar();
        if (tb == null) {
            tb = new Toolbar();
            form.setToolbar(tb);
        }
        tb.addCommandToOverflowMenu(cmd);
        return cmd;
    }

    /// Opens the generated settings screen; its back command returns to the
    /// form that was showing.
    public static void show() {
        Form current = Display.getInstance().getCurrent();
        new SettingsForm(current).show();
    }

    /// Declares settings in one section, registering each as it goes. Returned
    /// by `Settings#group(String)`.
    public static final class Group {
        private final String name;
        private int visibility = Setting.VISIBILITY_NORMAL;
        private Setting last;

        Group(String name) {
            this.name = name;
        }

        /// The settings declared after this call get `v`, one of the
        /// `Setting.VISIBILITY_*` constants.
        public Group visibility(int v) {
            this.visibility = v;
            return this;
        }

        /// Settings declared after this call are debug settings.
        public Group debug() {
            return visibility(Setting.VISIBILITY_DEBUG);
        }

        /// Settings declared after this call are advanced settings.
        public Group advanced() {
            return visibility(Setting.VISIBILITY_ADVANCED);
        }

        private Group put(Setting s) {
            s.setGroup(name);
            s.setVisibility(visibility);
            last = s;
            add(s);
            return this;
        }

        /// Sets the description of the setting declared last.
        public Group describe(String description) {
            if (last == null) {
                throw new IllegalStateException("Declare a setting before describing it");
            }
            last.setDescription(description);
            return this;
        }

        /// Declares an on/off setting, see `BooleanSetting`.
        public Group bool(String key, String title, boolean defaultValue) {
            return put(new BooleanSetting(key, title, defaultValue));
        }

        /// Declares a whole number within a range, see `IntSetting`.
        public Group integer(String key, String title, int defaultValue, int min, int max) {
            return put(new IntSetting(key, title, defaultValue, min, max));
        }

        /// Declares a decimal number within a range, see `DoubleSetting`.
        public Group decimal(String key, String title, double defaultValue, double min, double max) {
            return put(new DoubleSetting(key, title, defaultValue, min, max));
        }

        /// Declares a free text setting, see `TextSetting`.
        public Group text(String key, String title, String defaultValue) {
            return put(new TextSetting(key, title, defaultValue));
        }

        /// Declares a choice among fixed values shown as themselves, see
        /// `ChoiceSetting`.
        public Group choice(String key, String title, String defaultValue, String... values) {
            return put(new ChoiceSetting(key, title, defaultValue, values, null));
        }

        /// Declares a button that runs `action`, see `ActionSetting`.
        public Group action(String key, String title, Runnable action) {
            return put(new ActionSetting(key, title, action));
        }

        /// Declares a setting built by hand.
        public Group setting(Setting s) {
            return put(s);
        }
    }
}
