/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.plaza;

import com.codename1.io.Preferences;

/// What the user has chosen in Settings.
///
/// Every screen reads and writes a preference through this class and through
/// nothing else, so where the values live is decided in one place. Today that
/// is the device: `Preferences`, which survives a restart and is gone with the
/// app. A server that keeps the same values for the account plugs in at
/// [#onChange]: it is told the name of each value as it changes, and puts the
/// account's values in with the setters when it has fetched them. No screen
/// has to change for that.
public final class Prefs {
    /// Told when a value changes, with the value's name.
    public interface Listener {
        void changed(String name);
    }

    public static final String LANGUAGE = "language";
    public static final String THEME = "theme";
    public static final String NOTIFY_REPLIES = "notifyReplies";
    public static final String NOTIFY_REACTIONS = "notifyReactions";
    public static final String NOTIFY_FOLLOWS = "notifyFollows";
    public static final String NOTIFY_MENTIONS = "notifyMentions";
    public static final String PRIVATE_ACCOUNT = "privateAccount";
    public static final String SHOW_SENSITIVE = "showSensitive";
    /// Whose the account values are: see [#ownedBy].
    private static final String OWNER = "owner";

    public static final String THEME_SYSTEM = "system";
    public static final String THEME_LIGHT = "light";
    public static final String THEME_DARK = "dark";

    private static final String PREFIX = "plaza.pref.";
    /// The plain values that are a copy of the account's; see [#ownedBy].
    private static final String[] ACCOUNT_OWNED = {NOTIFY_REPLIES, NOTIFY_REACTIONS,
        NOTIFY_FOLLOWS, NOTIFY_MENTIONS, PRIVATE_ACCOUNT, SHOW_SENSITIVE};

    private static Listener listener;

    private Prefs() {
    }

    /// Names the one listener told of every change. A value put in by the
    /// listener itself is reported to it like any other, so a listener that
    /// stores what it is told must not answer by setting the value again.
    public static void onChange(Listener told) {
        listener = told;
    }

    // -------------------------------------------------------------- appearance

    /// The language chosen, as its two-letter code; empty while the user has
    /// chosen none and the device's language decides.
    public static String language() {
        return text(LANGUAGE, "");
    }

    public static void setLanguage(String code) {
        put(LANGUAGE, code);
    }

    /// [#THEME_SYSTEM], [#THEME_LIGHT] or [#THEME_DARK].
    public static String theme() {
        return text(THEME, THEME_SYSTEM);
    }

    public static void setTheme(String theme) {
        put(THEME, theme);
    }

    // ----------------------------------------------------------- notifications

    public static boolean notifyReplies() {
        return flag(NOTIFY_REPLIES, true);
    }

    public static void setNotifyReplies(boolean on) {
        put(NOTIFY_REPLIES, on);
    }

    public static boolean notifyReactions() {
        return flag(NOTIFY_REACTIONS, true);
    }

    public static void setNotifyReactions(boolean on) {
        put(NOTIFY_REACTIONS, on);
    }

    public static boolean notifyFollows() {
        return flag(NOTIFY_FOLLOWS, true);
    }

    public static void setNotifyFollows(boolean on) {
        put(NOTIFY_FOLLOWS, on);
    }

    public static boolean notifyMentions() {
        return flag(NOTIFY_MENTIONS, true);
    }

    public static void setNotifyMentions(boolean on) {
        put(NOTIFY_MENTIONS, on);
    }

    // ---------------------------------------------------------------- privacy

    /// Whether only approved followers see this account's posts.
    public static boolean privateAccount() {
        return flag(PRIVATE_ACCOUNT, false);
    }

    public static void setPrivateAccount(boolean on) {
        put(PRIVATE_ACCOUNT, on);
    }

    /// Whether posts marked sensitive are shown without a warning.
    public static boolean showSensitive() {
        return flag(SHOW_SENSITIVE, false);
    }

    public static void setShowSensitive(boolean on) {
        put(SHOW_SENSITIVE, on);
    }

    /// Says whose device this is now, by the name they signed in with; empty
    /// for nobody. When the account changes, the copy of everything the
    /// account keeps on the server is dropped and not shown to the next: it
    /// is replaced when the new account's values arrive, but they may not
    /// arrive, and then the last person's would be on screen and go out with
    /// the next save as the new person's own. How the app looks (language,
    /// theme) is the device's and stays. The same account signing in again
    /// finds its own still there.
    ///
    /// The listener is not told: values dropped here were not changed by
    /// anyone, and reported they would be saved over the new account's.
    ///
    /// @param account the account, with its server, as
    ///     [com.codenameone.examples.plaza.net.Session#owner(String)] names
    ///     it, or empty for none
    public static void ownedBy(String account) {
        String owner = account == null ? "" : account;
        if (owner.equals(text(OWNER, ""))) {
            return;
        }
        for (String name : ACCOUNT_OWNED) {
            Preferences.delete(PREFIX + name);
        }
        Preferences.set(PREFIX + OWNER, owner);
    }

    // ------------------------------------------------------------- the store

    private static String text(String name, String fallback) {
        return Preferences.get(PREFIX + name, fallback);
    }

    private static boolean flag(String name, boolean fallback) {
        return Preferences.get(PREFIX + name, fallback);
    }

    private static void put(String name, String value) {
        String wanted = value == null ? "" : value.trim();
        if (!wanted.equals(text(name, null))) {
            Preferences.set(PREFIX + name, wanted);
            changed(name);
        }
    }

    private static void put(String name, boolean value) {
        // Compared with the opposite as the fallback, so a value never stored
        // is stored the first time whatever it is.
        if (flag(name, !value) != value) {
            Preferences.set(PREFIX + name, value);
            changed(name);
        }
    }

    private static void changed(String name) {
        if (listener != null) {
            listener.changed(name);
        }
    }
}
