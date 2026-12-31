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
package com.codename1.spellcheck;

import com.codename1.io.Log;
import com.codename1.ui.Display;
import com.codename1.ui.editor.WordCharacters;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Checks the spelling of words and text. A checker reads either a Hunspell dictionary the
/// application supplies (`create`) or the platform's own checker where the port has one
/// (`platform`); either way it adds a user dictionary and a list of ignored words, and skips
/// what is not a word to check: numbers, single letters, acronyms in capitals, URLs and email
/// addresses.
///
/// The build adds a Hunspell dictionary to an application that uses this class, for each
/// language named by the `spellcheck.languages` build hint (`en_US` when it is not set), and
/// `forLanguage` reads it. An application that brings its own dictionary sets
/// `spellcheck.dictionaries=false` and calls `create`. The simulator runs the application
/// unbuilt, so there `forLanguage` finds a dictionary only when the project depends on
/// `com.codenameone:codenameone-spellcheck-dictionaries`, and otherwise falls back to the
/// platform checker.
///
/// ```java
/// String text = "Teh quick brown fox";
/// SpellChecker spell = SpellChecker.forLanguage("en_US");
/// if (spell == null) {
///     // no dictionary on this device: bring one, as a Hunspell .aff and .dic pair
///     spell = SpellChecker.create(HunspellDictionary.fromBytes(
///             "SET UTF-8\n".getBytes(), "3\nquick\nbrown\nfox\n".getBytes()));
/// }
/// for (ProofIssue i : spell.check(text)) {
///     java.util.List<String> fixes = spell.suggest(text.substring(i.start, i.end), 5);
///     Log.p(text.substring(i.start, i.end) + " -> " + fixes);
/// }
/// ```
public abstract class SpellChecker {
    private final Set<String> userWords = new HashSet<String>();
    private final Set<String> ignored = new HashSet<String>();

    /// Is this word, already trimmed and not empty, in the underlying dictionary?
    ///
    /// #### Parameters
    ///
    /// - `word`: the word as written
    ///
    /// #### Returns
    ///
    /// true when it is spelled correctly
    protected abstract boolean lookup(String word);

    /// Suggestions from the underlying dictionary.
    ///
    /// #### Parameters
    ///
    /// - `word`: the misspelled word
    ///
    /// - `max`: the most to return
    ///
    /// #### Returns
    ///
    /// the suggestions, best first
    protected abstract List<String> suggestions(String word, int max);

    /// A checker over a Hunspell dictionary.
    ///
    /// #### Parameters
    ///
    /// - `d`: the dictionary
    ///
    /// #### Returns
    ///
    /// the checker
    public static SpellChecker create(HunspellDictionary d) {
        return new Hunspell(d);
    }

    /// The resource name prefix of the dictionaries the build adds: `cn1dict_en_US.aff` and
    /// `cn1dict_en_US.dic` for `en_US`. Names are flat because some ports flatten resource
    /// folders.
    public static final String DICTIONARY_PREFIX = "cn1dict_";

    /// The resource listing the languages of the dictionaries the build added, one per line.
    public static final String LANGUAGES_RESOURCE = "/cn1dict_languages.txt";

    private static final Map<String, HunspellDictionary> LOADED = new HashMap<String, HunspellDictionary>();

    /// A checker for a language: the dictionary the build added for it, or else the
    /// platform's own checker, or else a dictionary the build added for the same language in
    /// another region. Each call returns a new checker, with its own user words, over a
    /// dictionary read once and shared; reading one takes a
    /// moment, so call this off the EDT when a delay would show.
    ///
    /// #### Parameters
    ///
    /// - `language`: a language tag such as `en_US`; `en-US` is the same language, and `en`
    ///   (what `L10NManager.getLanguage()` answers on a device) reads `en_US` when that is the
    ///   English dictionary the build added
    ///
    /// #### Returns
    ///
    /// the checker, or null when there is neither a dictionary nor a platform checker
    public static SpellChecker forLanguage(String language) {
        String lang = language == null ? "" : language.replace('-', '_');
        HunspellDictionary d = loaded(lang);
        if (d != null) {
            return create(d);
        }
        SpellChecker p = platform(language);
        if (p != null) {
            return p;
        }
        // a device names its language without a region -- L10NManager.getLanguage() is "en"
        // on Android, iOS and in a browser -- while a build adds "en_US": asking for the
        // device's language found nothing, and no misspelling was ever marked. The language
        // in another region marks far more than no dictionary at all
        d = sameLanguage(lang);
        if (d != null) {
            return create(d);
        }
        Log.p("SpellChecker: no dictionary for " + lang + " and no platform checker. The build "
                + "adds dictionaries per the spellcheck.languages hint; the simulator finds them "
                + "only when the project depends on codenameone-spellcheck-dictionaries.");
        return null;
    }

    // the bundled dictionary for exactly this tag, read once
    private static HunspellDictionary loaded(String lang) {
        if (lang.length() == 0) {
            return null;
        }
        synchronized (LOADED) {
            // the dictionary is shared, a checker is not: words one editor adds or ignores
            // stay in that editor. A miss is not remembered, so a call made before the
            // display is up does not decide every later one.
            HunspellDictionary d = LOADED.get(lang);
            if (d == null) {
                d = bundled(lang);
                if (d != null) {
                    LOADED.put(lang, d);
                }
            }
            return d;
        }
    }

    // a bundled dictionary of lang's language: the language's own, then each region the build
    // added in the order it lists them
    private static HunspellDictionary sameLanguage(String lang) {
        int u = lang.indexOf('_');
        String base = u < 0 ? lang : lang.substring(0, u);
        if (base.length() == 0) {
            return null;
        }
        if (u >= 0) {
            HunspellDictionary d = loaded(base);
            if (d != null) {
                return d;
            }
        }
        String prefix = base + "_";
        for (String b : getBundledLanguages()) {
            if (b.startsWith(prefix) && !b.equals(lang)) {
                HunspellDictionary d = loaded(b);
                if (d != null) {
                    return d;
                }
            }
        }
        return null;
    }

    /// The languages of the dictionaries the build added.
    ///
    /// #### Returns
    ///
    /// the language tags, empty when there are none
    public static List<String> getBundledLanguages() {
        List<String> out = new ArrayList<String>();
        byte[] b = resource(LANGUAGES_RESOURCE);
        if (b == null) {
            // a run on the JVM, with codenameone-spellcheck-dictionaries on the class path in
            // its own layout
            b = resource("/cn1dict/languages.txt");
        }
        if (b == null) {
            return out;
        }
        for (String line : HunspellDictionary.split(HunspellDictionary.decode(b, "UTF-8"), '\n')) {
            String t = line.trim();
            if (t.length() > 0 && t.charAt(0) != '#') {
                out.add(t);
            }
        }
        return out;
    }

    private static HunspellDictionary bundled(String lang) {
        if (lang.length() == 0) {
            return null;
        }
        String base = "/" + DICTIONARY_PREFIX + lang;
        byte[] aff = resource(base + ".aff");
        if (aff == null) {
            // The simulator and desktop runs are not built by the builder: there the
            // codenameone-spellcheck-dictionaries artifact, when the project depends on it,
            // is on the class path in its own layout.
            base = "/cn1dict/" + lang;
            aff = resource(base + ".aff");
        }
        byte[] dic = aff == null ? null : resource(base + ".dic");
        return dic == null ? null : HunspellDictionary.fromBytes(aff, dic);
    }

    private static byte[] resource(String name) {
        InputStream in = Display.isInitialized()
                ? Display.getInstance().getResourceAsStream(SpellChecker.class, name) : null;
        if (in == null) {
            in = SpellChecker.class.getResourceAsStream(name);
        }
        if (in == null) {
            return null;
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n = in.read(buf); n >= 0; n = in.read(buf)) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (IOException e) {
            return null;
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
                // nothing left to read
            }
        }
    }

    /// The platform's own checker for a language, where the port has one.
    ///
    /// #### Parameters
    ///
    /// - `language`: a language tag such as `en_US`, or null for the device's language
    ///
    /// #### Returns
    ///
    /// the checker, or null when the platform cannot check that language
    public static SpellChecker platform(String language) {
        if (!Display.isInitialized()
                || !Display.getInstance().isNativeSpellCheckSupported(language)) {
            return null;
        }
        return new Platform(language);
    }

    private static final class Hunspell extends SpellChecker {
        private final HunspellDictionary dictionary;

        Hunspell(HunspellDictionary d) {
            dictionary = d;
        }

        @Override
        protected boolean lookup(String word) {
            if (dictionary.check(word)) {
                return true;
            }
            // "caf\u00e9" in English: an accented spelling of a word the list holds plain is a
            // correct variant, in a language whose own letters carry no accents -- unless the
            // list names the accented spelling itself, to forbid it, as typed or composed
            String plain = dictionary.isPlainLatin() ? withoutAccents(word) : null;
            return plain != null && dictionary.check(plain) && !dictionary.rejects(word)
                    && !dictionary.rejects(composed(word));
        }

        @Override
        protected List<String> suggestions(String word, int max) {
            return dictionary.suggest(word, max);
        }
    }

    private static final class Platform extends SpellChecker {
        private final String language;

        Platform(String language) {
            this.language = language;
        }

        @Override
        protected boolean lookup(String word) {
            return Display.getInstance().isNativeSpelledCorrectly(word, language);
        }

        @Override
        protected List<String> suggestions(String word, int max) {
            String[] s = Display.getInstance().getNativeSpellingSuggestions(word, language, max);
            return s == null ? new ArrayList<String>() : new ArrayList<String>(Arrays.asList(s));
        }
    }

    /// Adds a word to the user dictionary, so it is spelled correctly in any case.
    ///
    /// #### Parameters
    ///
    /// - `word`: the word
    public void addWord(String word) {
        userWords.add(HunspellDictionary.lower(normalize(word)));
    }

    /// Removes a word from the user dictionary.
    ///
    /// #### Parameters
    ///
    /// - `word`: the word
    public void removeWord(String word) {
        userWords.remove(HunspellDictionary.lower(normalize(word)));
    }

    /// The words of the user dictionary, in lower case.
    ///
    /// #### Returns
    ///
    /// a copy of the set
    public Set<String> getUserWords() {
        return new HashSet<String>(userWords);
    }

    /// Ignores a word, exactly as written, until `clearIgnored`.
    ///
    /// #### Parameters
    ///
    /// - `word`: the word
    public void ignore(String word) {
        ignored.add(normalize(word));
    }

    /// Forgets every ignored word.
    public void clearIgnored() {
        ignored.clear();
    }

    // the Latin-1 letters U+00C0..U+00FF without their accents; '?' for one with no plain form
    private static final String LATIN1_PLAIN = "AAAAAA?CEEEEIIII?NOOOOO?OUUUUY??aaaaaa?ceeeeiiii?nooooo?ouuuuy?y";

    // The combining accent of each of those letters, in the same order.
    private static final String LATIN1_ACCENTS = "`'^~:o?,`'^:`'^:?~`'^~:?/`'^:'??`'^~:o?,`'^:`'^:?~`'^~:?/`'^:'?:";

    /// The word with each Latin letter and the combining accent after it as one character, the
    /// way a word list spells them.
    static String composed(String word) {
        StringBuilder sb = new StringBuilder(word.length());
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            int last = sb.length() - 1;
            char accent = last < 0 ? 0 : accent(c);
            int at = -1;
            if (accent != 0) {
                do {
                    at = LATIN1_PLAIN.indexOf(sb.charAt(last), at + 1);
                } while (at >= 0 && LATIN1_ACCENTS.charAt(at) != accent);
            }
            if (at >= 0) {
                sb.setCharAt(last, (char) (0xc0 + at));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    // how LATIN1_ACCENTS writes a combining accent; 0 for any other character
    private static char accent(char c) {
        switch (c) {
            case 0x300: return '`';
            case 0x301: return '\'';
            case 0x302: return '^';
            case 0x303: return '~';
            case 0x308: return ':';
            case 0x30a: return 'o';
            case 0x327: return ',';
            default: return 0;
        }
    }

    /// The word with the accents of its Latin letters removed, combining ones too, or null
    /// when it has none or has a letter with no plain form.
    static String withoutAccents(String word) {
        StringBuilder sb = new StringBuilder(word.length());
        boolean changed = false;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (c >= 0x300 && c <= 0x36f) {
                changed = true;
                continue;
            }
            if (c >= 0xc0 && c <= 0xff) {
                char p = LATIN1_PLAIN.charAt(c - 0xc0);
                if (p == '?') {
                    return null;
                }
                sb.append(p);
                changed = true;
                continue;
            }
            if (c > 0x7f) {
                return null;
            }
            sb.append(c);
        }
        return changed ? sb.toString() : null;
    }

    private static String normalize(String w) {
        return trimmed(w).replace('\u2019', '\'');
    }

    static boolean letter(char c) {
        // CLDC's Character has no Unicode categories; this table is the same on every port
        return c != '_' && (c < '0' || c > '9') && WordCharacters.isWordCharacter(c);
    }

    private static String trimmed(String word) {
        int a = 0;
        int b = word.length();
        while (a < b && !letterOrDigit(word.charAt(a))) {
            a++;
        }
        while (b > a && !letterOrDigit(word.charAt(b - 1))) {
            b--;
        }
        return word.substring(a, b);
    }

    /// Is the word spelled correctly? Numbers, words with digits, single letters and words in
    /// capitals are; each part of a hyphenated word is checked on its own.
    ///
    /// #### Parameters
    ///
    /// - `word`: the word
    ///
    /// #### Returns
    ///
    /// true when it is
    public boolean isCorrect(String word) {
        String w = normalize(word);
        if (w.length() <= 1 || ignored.contains(w)) {
            return true;
        }
        boolean letters = false;
        boolean lowerCase = false;
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            if (Character.isDigit(c)) {
                return true;
            }
            letters |= letter(c);
            lowerCase |= Character.isLowerCase(c);
        }
        if (!letters || !lowerCase) {
            return true;
        }
        if (known(w)) {
            return true;
        }
        if (w.indexOf('-') < 0) {
            return false;
        }
        for (String part : HunspellDictionary.split(w, '-')) {
            if (part.length() > 1 && !known(part)) {
                return false;
            }
        }
        return true;
    }

    private boolean known(String w) {
        if (userWords.contains(HunspellDictionary.lower(w)) || lookup(w)) {
            return true;
        }
        // a possessive of a correct word
        return w.endsWith("'s") && w.length() > 3 && lookup(w.substring(0, w.length() - 2));
    }

    /// Suggestions for a misspelled word, best first, user dictionary words included.
    ///
    /// #### Parameters
    ///
    /// - `word`: the word
    ///
    /// - `max`: the most to return
    ///
    /// #### Returns
    ///
    /// the suggestions
    public List<String> suggest(String word, int max) {
        List<String> out = new ArrayList<String>();
        String w = normalize(word);
        String l = HunspellDictionary.lower(w);
        for (String u : userWords) {
            if (out.size() < max && !u.equals(l) && closeTo(l, u)) {
                out.add(Character.isUpperCase(w.length() > 0 ? w.charAt(0) : 'a')
                        ? HunspellDictionary.capitalize(u) : u);
            }
        }
        for (String s : suggestions(w, max)) {
            if (out.size() >= max) {
                break;
            }
            if (!out.contains(s)) {
                out.add(s);
            }
        }
        return out;
    }

    private static boolean closeTo(String a, String b) {
        if (Math.abs(a.length() - b.length()) > 1) {
            return false;
        }
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int sub = prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1);
                cur[j] = Math.min(sub, Math.min(prev[j], cur[j - 1]) + 1);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()] <= 1;
    }

    private static boolean wordChar(char c) {
        return letterOrDigit(c) || c == '\'' || c == '\u2019' || c == '-';
    }

    private static boolean letterOrDigit(char c) {
        return c != '_' && WordCharacters.isWordCharacter(c);
    }

    /// The words of a text as `{start, end}` pairs, apostrophes and hyphens at either end
    /// left out.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text
    ///
    /// #### Returns
    ///
    /// the word ranges in order
    public static List<int[]> words(String text) {
        List<int[]> out = new ArrayList<int[]>();
        int i = 0;
        int n = text.length();
        while (i < n) {
            if (!wordChar(text.charAt(i))) {
                i++;
                continue;
            }
            int j = i;
            while (j < n && wordChar(text.charAt(j))) {
                j++;
            }
            int a = i;
            int b = j;
            while (a < b && !letterOrDigit(text.charAt(a))) {
                a++;
            }
            while (b > a && !letterOrDigit(text.charAt(b - 1))) {
                b--;
            }
            if (a < b) {
                out.add(new int[] {a, b});
            }
            i = j;
        }
        return out;
    }

    /// The misspelled words of a text, without suggestions (ask `suggest`, which is far
    /// slower than a check).
    ///
    /// #### Parameters
    ///
    /// - `text`: the text, typically a paragraph
    ///
    /// #### Returns
    ///
    /// the issues in order
    public List<ProofIssue> check(String text) {
        List<ProofIssue> out = new ArrayList<ProofIssue>();
        for (int[] w : words(text)) {
            int ts = w[0];
            int te = w[1];
            while (ts > 0 && !Character.isWhitespace(text.charAt(ts - 1))) {
                ts--;
            }
            while (te < text.length() && !Character.isWhitespace(text.charAt(te))) {
                te++;
            }
            String token = text.substring(ts, te);
            if (token.indexOf("://") >= 0 || token.indexOf('@') >= 0
                    || token.startsWith("www.")) {
                continue;
            }
            if (!isCorrect(text.substring(w[0], w[1]))) {
                out.add(new ProofIssue(w[0], w[1], ProofIssue.SPELLING,
                        "Possible spelling mistake", null));
            }
        }
        return out;
    }
}
