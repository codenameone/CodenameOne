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
package com.codenameone.examples.fieldline.ui;

import com.codename1.l10n.L10NManager;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.util.Resources;
import com.codenameone.examples.fieldline.Prefs;
import java.util.HashMap;
import java.util.Map;

/// The language the app speaks.
///
/// The translations are the `Bundle_<code>.properties` files in
/// `src/main/l10n`, which the build packs into the theme. One of them at a
/// time is installed as the `UIManager`'s bundle, and from then on every
/// label, button, title and hint looks its text up there as it is set: the
/// English text in the source is the key, and a text with no entry is shown as
/// it is. So a screen written in English is translated without saying so.
///
/// What a component cannot do by itself is a sentence with something put into
/// it -- "Pick up Riley". Those go through [#tr(String, Object...)], with the
/// whole sentence as the key and `{0}` where the name goes, because where it
/// goes is the translator's decision.
///
/// To add a string: write it in English in the code, and add a line for it to
/// each of the four translated files. To add a language: add its file, and its
/// code to [#CODES].
public final class Lang {
    /// The languages there is a translation for. English is the source.
    public static final String[] CODES = {"en", "es", "fr", "de", "he"};

    private static final String BUNDLE = "Bundle";
    /// The entry each file names its own language in, in that language.
    private static final String NAME_KEY = "language.name";

    private Lang() {
    }

    /// The language in use: the one chosen in Settings, else the device's when
    /// there is a translation for it, else English.
    public static String current() {
        String chosen = known(Prefs.language());
        if (chosen != null) {
            return chosen;
        }
        String device = known(L10NManager.getInstance().getLanguage());
        return device == null ? CODES[0] : device;
    }

    /// Installs the translation for [#current()]. A screen built after this is
    /// in the new language, and laid out right to left when the language is
    /// written that way; one already built keeps the words it was built with.
    public static void apply() {
        Map<String, String> bundle = new HashMap<String, String>();
        // Always said, one way or the other: a bundle that is silent about the
        // direction leaves the one before it in force.
        bundle.put("@rtl", "false");
        Map<String, String> translated = table(current());
        if (translated != null) {
            bundle.putAll(translated);
        }
        UIManager.getInstance().setBundle(bundle);
    }

    /// What `code`'s language calls itself.
    public static String name(String code) {
        Map<String, String> translated = table(code);
        String name = translated == null ? null : translated.get(NAME_KEY);
        return name == null || name.length() == 0 ? code : name;
    }

    public static String tr(String text) {
        return UIManager.getInstance().localize(text, text);
    }

    /// The server's words, or those of a rule, translated: they may end in a name,
    /// which is not.
    public static String words(String text) {
        if (text == null) {
            return "";
        }
        String whole = tr(text);
        int name = text.indexOf(": ");
        return name < 0 || !whole.equals(text) ? whole : tr(text.substring(0, name)) + text.substring(name);
    }

    /// `one` translated when `count` is 1, otherwise `many` with the count in
    /// place of `{0}`: "1 job left", "3 jobs left".
    public static String count(int count, String one, String many) {
        return count == 1 ? tr(one) : tr(many, String.valueOf(count));
    }

    /// Translates `pattern` and puts `values` where it says `{0}`, `{1}`...
    public static String tr(String pattern, Object... values) {
        String text = tr(pattern);
        for (int iter = 0; iter < values.length; iter++) {
            String mark = "{" + iter + "}";
            String value = String.valueOf(values[iter]);
            int at = text.indexOf(mark);
            while (at >= 0) {
                text = text.substring(0, at) + value + text.substring(at + mark.length());
                at = text.indexOf(mark, at + value.length());
            }
        }
        return text;
    }

    /// The code among [#CODES] that `language` is, or null. A device reports
    /// its language with or without a country (`es`, `es_MX`) and Hebrew under
    /// either of two codes; this is compared as the ASCII it is, since folding
    /// the case would follow the very language being worked out.
    private static String known(String language) {
        if (language == null || language.length() < 2) {
            return null;
        }
        if (language.regionMatches(true, 0, "iw", 0, 2)) {
            return "he";
        }
        for (String code : CODES) {
            if (language.regionMatches(true, 0, code, 0, 2)) {
                return code;
            }
        }
        return null;
    }

    private static Map<String, String> table(String code) {
        Resources theme = Resources.getGlobalResources();
        return theme == null ? null : theme.getL10N(BUNDLE, code);
    }
}
