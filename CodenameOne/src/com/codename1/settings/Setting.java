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

import com.codename1.io.PreferenceListener;
import com.codename1.io.Preferences;

import java.util.ArrayList;

/// One entry of the application's settings: a value persisted in
/// `com.codename1.io.Preferences` under `#getKey()`, together with what the
/// generated settings screen needs to show it -- a title, an optional
/// description, a group and a visibility.
///
/// A setting reads and writes `Preferences` directly and keeps no copy of its
/// own, so the value is the same whether it was changed through the settings
/// screen, through `Preferences.set` elsewhere in the application, or through
/// the setting's own setter. Listeners added with
/// `#addChangeListener(SettingListener)` hear about every one of those paths.
///
/// Settings are usually declared once, either with the `@Preference`
/// annotations (see `com.codename1.annotations.settings`) or with the builder
/// that `Settings#group(String)` returns, and then shown with
/// `Settings#show()`.
public abstract class Setting {
    /// Shown to every user.
    public static final int VISIBILITY_NORMAL = 0;

    /// Shown once the user turns on "Show advanced settings" in the settings
    /// screen.
    public static final int VISIBILITY_ADVANCED = 1;

    /// Shown only after the debug settings were unlocked, see `DebugUnlock`.
    /// Intended for developers and testers.
    public static final int VISIBILITY_DEBUG = 2;

    private final String key;
    private String title;
    private String description;
    private String group;
    private int visibility = VISIBILITY_NORMAL;
    private int order;
    private boolean requiresRestart;
    private ArrayList<SettingListener> listeners;
    private PreferenceListener bridge;

    /// Creates a setting.
    ///
    /// #### Parameters
    ///
    /// - `key`: the `Preferences` key the value is stored under. It must not
    ///   start with `cn1`, which `Preferences` reserves.
    ///
    /// - `title`: what the settings screen shows for it
    protected Setting(String key, String title) {
        if (key == null || key.length() == 0) {
            throw new IllegalArgumentException("A setting needs a key");
        }
        this.key = key;
        this.title = title == null ? key : title;
    }

    /// The `Preferences` key the value is stored under.
    public String getKey() {
        return key;
    }

    /// What the settings screen shows for this setting.
    public String getTitle() {
        return title;
    }

    /// Sets the title.
    ///
    /// #### Returns
    ///
    /// this setting, for chaining
    public Setting setTitle(String title) {
        this.title = title;
        return this;
    }

    /// A longer explanation shown under the title, or null.
    public String getDescription() {
        return description;
    }

    /// Sets the description shown under the title.
    ///
    /// #### Returns
    ///
    /// this setting, for chaining
    public Setting setDescription(String description) {
        this.description = description;
        return this;
    }

    /// The name of the section the setting is listed under, or null for the
    /// general section.
    public String getGroup() {
        return group;
    }

    /// Sets the section the setting is listed under.
    ///
    /// #### Returns
    ///
    /// this setting, for chaining
    public Setting setGroup(String group) {
        this.group = group;
        return this;
    }

    /// One of `#VISIBILITY_NORMAL`, `#VISIBILITY_ADVANCED` or
    /// `#VISIBILITY_DEBUG`.
    public int getVisibility() {
        return visibility;
    }

    /// Sets who sees this setting.
    ///
    /// #### Parameters
    ///
    /// - `visibility`: one of `#VISIBILITY_NORMAL`, `#VISIBILITY_ADVANCED` or
    ///   `#VISIBILITY_DEBUG`
    ///
    /// #### Returns
    ///
    /// this setting, for chaining
    public Setting setVisibility(int visibility) {
        if (visibility < VISIBILITY_NORMAL || visibility > VISIBILITY_DEBUG) {
            throw new IllegalArgumentException("Unknown visibility " + visibility);
        }
        this.visibility = visibility;
        return this;
    }

    /// The position within its group; lower comes first, ties keep the order
    /// the settings were added in.
    public int getOrder() {
        return order;
    }

    /// Sets the position within the group.
    ///
    /// #### Returns
    ///
    /// this setting, for chaining
    public Setting setOrder(int order) {
        this.order = order;
        return this;
    }

    /// True when a change takes effect only after the application restarts.
    /// The settings screen says so next to the setting.
    public boolean isRequiresRestart() {
        return requiresRestart;
    }

    /// Marks the setting as taking effect only after a restart.
    ///
    /// #### Returns
    ///
    /// this setting, for chaining
    public Setting setRequiresRestart(boolean requiresRestart) {
        this.requiresRestart = requiresRestart;
        return this;
    }

    /// True when the value is persisted. An `ActionSetting` is not.
    public boolean isPersistent() {
        return true;
    }

    /// True when a value is stored for this setting, false when it still has
    /// its default.
    public boolean isSet() {
        return Preferences.get(key, (String) null) != null;
    }

    /// Forgets the stored value, so the setting answers its default again.
    public void reset() {
        if (isPersistent()) {
            Preferences.delete(key);
        }
    }

    /// The current value as text, for display and for the settings search.
    public abstract String getValueAsString();

    /// Listens to every change of the value, whichever path it came through.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addChangeListener(SettingListener l) {
        if (listeners == null) {
            listeners = new ArrayList<SettingListener>();
        }
        listeners.add(l);
        if (bridge == null && isPersistent()) {
            bridge = new PreferenceListener() {
                @Override
                public void preferenceChanged(String pref, Object priorValue, Object revisedValue) {
                    fireChanged();
                }
            };
            Preferences.addPreferenceListener(key, bridge);
        }
    }

    /// Stops listening.
    ///
    /// #### Parameters
    ///
    /// - `l`: a listener added with `#addChangeListener(SettingListener)`
    public void removeChangeListener(SettingListener l) {
        if (listeners == null) {
            return;
        }
        listeners.remove(l);
        if (listeners.isEmpty() && bridge != null) {
            Preferences.removePreferenceListener(key, bridge);
            bridge = null;
        }
    }

    /// Drops every listener and the `Preferences` registration behind them.
    void detach() {
        if (bridge != null) {
            Preferences.removePreferenceListener(key, bridge);
            bridge = null;
        }
        listeners = null;
    }

    /// Calls every listener. A persistent setting needs no call to this: the
    /// `Preferences` write that changed the value already did.
    protected void fireChanged() {
        if (listeners == null) {
            return;
        }
        // Backwards, so a listener may remove itself.
        for (int i = listeners.size() - 1; i >= 0; i--) {
            listeners.get(i).settingChanged(this);
        }
    }

    /// The stored value as text, or null when there is none. Every typed
    /// getter reads through here and parses: `Preferences`' typed getters cast
    /// what is stored, and a key that once held another type would then fail
    /// the cast, which on iOS is not an exception but a crash.
    protected String stored() {
        return Preferences.get(key, (String) null);
    }
}
