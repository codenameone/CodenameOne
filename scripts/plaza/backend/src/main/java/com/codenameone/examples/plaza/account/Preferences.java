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
package com.codenameone.examples.plaza.account;

import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codename1.appkit.server.Text;
import com.codenameone.examples.plaza.api.PreferencesDto;
import com.codenameone.examples.plaza.domain.Preference;
import com.codenameone.examples.plaza.domain.Profile;
import com.codenameone.examples.plaza.repository.PreferenceRepository;
import com.codenameone.examples.plaza.repository.ProfileRepository;

import java.io.IOException;

/// How one member wants the app: language, theme, what they are told about,
/// and who may see what they post.
///
/// Kept on the server so that they follow the account from one phone to the
/// next. The language lives in the profile, where the console sees it.
@Component
public class Preferences {
    private static final String[] LANGUAGES = {"en", "es", "fr", "de", "he"};
    private static final String[] THEMES = {"system", "light", "dark"};

    private final ProfileRepository profiles;
    private final PreferenceRepository preferences;

    public Preferences(ProfileRepository profiles, PreferenceRepository preferences) {
        this.profiles = profiles;
        this.preferences = preferences;
    }

    @Transactional(readOnly = true)
    public PreferencesDto get(String username) throws IOException {
        Profile profile = profiles.findById(username);
        if (profile == null) {
            throw new ResponseStatusException(404, "No such account");
        }
        Preference row = preferences.findById(username);
        String language = profile.getLanguage();
        if (row == null) {
            // What someone who never opened the settings gets.
            return new PreferencesDto(language, THEMES[0], true, true, true, true, false, false);
        }
        return new PreferencesDto(language, row.getTheme(), row.isNotifyReplies(),
                row.isNotifyReactions(), row.isNotifyFollows(), row.isNotifyMentions(),
                row.isPrivateAccount(), row.isShowSensitive());
    }

    /// Saves all of them. One transaction, so a value that is refused leaves
    /// none of the others saved.
    @Transactional
    public PreferencesDto save(String username, PreferencesDto wanted) throws IOException {
        if (wanted == null) {
            throw new ResponseStatusException(400, "Nothing to save");
        }
        // First, before anything is read: two saves sent together for an
        // account with no row of settings yet would each find none and each
        // insert one, and the second insert fails on the key. The profile is
        // there from registration, so held, one save waits and finds the
        // other's row.
        profiles.hold(username);
        String theme = Text.oneOf(wanted.theme(), THEMES, THEMES[0], "the theme");
        String language = Text.oneOf(wanted.language(), LANGUAGES, LANGUAGES[0], "the language");
        Profile profile = profiles.findById(username);
        if (profile == null) {
            throw new ResponseStatusException(404, "No such account");
        }
        profile.setLanguage(language);
        Preference row = preferences.findById(username);
        boolean unsaved = row == null;
        if (unsaved) {
            row = new Preference();
            row.setUsername(username);
        }
        row.setTheme(theme);
        row.setNotifyReplies(wanted.notifyReplies());
        row.setNotifyReactions(wanted.notifyReactions());
        row.setNotifyFollows(wanted.notifyFollows());
        row.setNotifyMentions(wanted.notifyMentions());
        row.setPrivateAccount(wanted.privateAccount());
        row.setShowSensitive(wanted.showSensitive());
        if (unsaved) {
            preferences.insert(row);
        }
        return get(username);
    }
}
