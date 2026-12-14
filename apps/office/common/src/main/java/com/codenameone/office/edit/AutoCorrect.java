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
package com.codenameone.office.edit;

import com.codename1.io.Preferences;
import com.codename1.ui.FontImage;
import com.codename1.wordprocessing.DocumentView;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.LinkedHashMap;
import java.util.Map;

/// AutoCorrect: a replacement list applied to each word as the word ends, and a capital for
/// the first letter of a sentence. Both are kept in `Preferences`, so every document and window
/// shares them, and the Tools command edits them.
final class AutoCorrect implements DocumentView.TypingCorrector {
    static final String LIST_KEY = "office.autocorrect.list";
    static final String CAPITALIZE_KEY = "office.autocorrect.capitalize";
    private static final String[] NONE = new String[0];
    private static final String DEFAULTS = "teh=the\nadn=and\nrecieve=receive\n(c)=\u00a9";

    static void register(CommandSet set, DocumentView view) {
        view.setTypingCorrector(new AutoCorrect());
        set.add(new OfficeCommand("tools.autocorrect", "Review", "Proofing", "AutoCorrect options",
                FontImage.MATERIAL_SPELLCHECK, a -> {
                    String v = Ask.value("AutoCorrect", "One replacement per line as typed=replacement;"
                            + " a line \"capitalize off\" stops capitalising sentences", listText());
                    if (v != null) {
                        save(v);
                    }
                }).arg("typed=replacement to add, -typed to remove, or capitalize on/off", AutoCorrect::change));
    }

    static Map<String, String> list() {
        Map<String, String> out = new LinkedHashMap<String, String>();
        String s = Preferences.get(LIST_KEY, DEFAULTS);
        int start = 0;
        while (start <= s.length()) {
            int nl = s.indexOf('\n', start);
            String line = nl < 0 ? s.substring(start) : s.substring(start, nl);
            int eq = line.indexOf('=');
            if (eq > 0) {
                out.put(line.substring(0, eq), line.substring(eq + 1));
            }
            if (nl < 0) {
                break;
            }
            start = nl + 1;
        }
        return out;
    }

    private static String listText() {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : list().entrySet()) {
            b.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        }
        if (!capitalize()) {
            b.append("capitalize off\n");
        }
        return b.toString();
    }

    private static void store(Map<String, String> m) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : m.entrySet()) {
            if (b.length() > 0) {
                b.append('\n');
            }
            b.append(e.getKey()).append('=').append(e.getValue());
        }
        Preferences.set(LIST_KEY, b.toString());
    }

    static boolean capitalize() {
        return Preferences.get(CAPITALIZE_KEY, true);
    }

    private static void save(String text) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        boolean cap = true;
        int start = 0;
        while (start <= text.length()) {
            int nl = text.indexOf('\n', start);
            String line = (nl < 0 ? text.substring(start) : text.substring(start, nl)).trim();
            int eq = line.indexOf('=');
            if (eq > 0) {
                m.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            } else if ("capitalize off".equalsIgnoreCase(line)) {
                cap = false;
            }
            if (nl < 0) {
                break;
            }
            start = nl + 1;
        }
        store(m);
        Preferences.set(CAPITALIZE_KEY, cap);
    }

    private static String change(String v) {
        String t = v == null ? "" : v.trim();
        if (t.regionMatches(true, 0, "capitalize ", 0, 11)) {
            String on = t.substring(11).trim();
            Preferences.set(CAPITALIZE_KEY, !"off".equalsIgnoreCase(on));
            return null;
        }
        Map<String, String> m = list();
        if (t.startsWith("-") && t.length() > 1) {
            if (m.remove(t.substring(1).trim()) == null) {
                return "There is no such entry";
            }
            store(m);
            return null;
        }
        int eq = t.indexOf('=');
        if (eq <= 0 || eq == t.length() - 1 || isBreak(t.charAt(eq - 1))) {
            return "Give typed=replacement";
        }
        m.put(t.substring(0, eq).trim(), t.substring(eq + 1).trim());
        store(m);
        return null;
    }

    private static boolean isBreak(char c) {
        return c == ' ' || c == '\t' || c == '.' || c == ',' || c == ';' || c == ':' || c == '!'
                || c == '?';
    }

    @Override
    public String[] correct(String before) {
        int n = before.length();
        if (n > 0 && com.codenameone.office.ui.OfficePreferences.smartQuotes()) {
            String[] smart = smart(before);
            if (smart.length == 2) {
                return smart;
            }
        }
        if (n < 2 || !isBreak(before.charAt(n - 1))) {
            return NONE;
        }
        char end = before.charAt(n - 1);
        int start = n - 1;
        while (start > 0 && !isBreak(before.charAt(start - 1)) && before.charAt(start - 1) != '\ufffc') {
            start--;
        }
        if (start == n - 1) {
            return NONE;
        }
        String word = before.substring(start, n - 1);
        String fixed = list().get(word);
        String out = fixed == null ? word : fixed;
        if (capitalize() && sentenceStart(before, start) && out.length() > 0
                && out.charAt(0) >= 'a' && out.charAt(0) <= 'z') {
            out = (char) (out.charAt(0) - 'a' + 'A') + out.substring(1);
        }
        if (out.equals(word)) {
            return NONE;
        }
        return new String[] {word + end, out + end};
    }

    // Settings, Editing, Use smart quotes and dashes: a straight quote typed becomes the
    // opening or closing curly one by what precedes it, and a second hyphen a dash
    static String[] smart(String before) {
        int n = before.length();
        char c = before.charAt(n - 1);
        if (c == '"' || c == '\'') {
            char prev = n > 1 ? before.charAt(n - 2) : ' ';
            boolean open = prev == ' ' || prev == '\t' || prev == '(' || prev == '[' || prev == '\ufffc'
                    || prev == (char) 0x201c || prev == (char) 0x2018 || n == 1;
            char q;
            if (c == '"') {
                q = open ? (char) 0x201c : (char) 0x201d;
            } else {
                q = open ? (char) 0x2018 : (char) 0x2019;
            }
            return new String[] {String.valueOf(c), String.valueOf(q)};
        }
        if (c == '-' && n > 1 && before.charAt(n - 2) == '-') {
            return new String[] {"--", String.valueOf((char) 0x2014)};
        }
        return NONE;
    }

    private static boolean sentenceStart(String before, int start) {
        int i = start - 1;
        while (i >= 0 && before.charAt(i) == ' ') {
            i--;
        }
        if (i < 0) {
            return true;
        }
        char c = before.charAt(i);
        return i < start - 1 && (c == '.' || c == '!' || c == '?');
    }
}
