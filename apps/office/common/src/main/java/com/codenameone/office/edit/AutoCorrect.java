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
                FontImage.MATERIAL_SPELLCHECK, a -> edit()).arg("typed=replacement to add, -typed to remove, or capitalize on/off", AutoCorrect::change));
    }

    /// The options as Word and Pages show them: a switch for capitals, and a table of what is
    /// replaced as you type, with fields to add an entry and a remove button on each. It once
    /// asked for the whole list as `typed=replacement` lines in one text field, which read as
    /// gibberish and could not show more than a line of it.
    static void edit() {
        final Map<String, String> m = list();
        // a switch beside its label, as Settings shows an option: a toggle button drew as a
        // white bar across the dark dialog
        final com.codename1.components.Switch cap = new com.codename1.components.Switch();
        cap.setValue(capitalize());
        cap.setName("autocorrect.capitalize");
        com.codename1.ui.Label capLabel = new com.codename1.ui.Label("Capitalize the first letter of sentences",
                "DialogBody");
        capLabel.setAlignment(com.codename1.ui.Component.LEFT);
        final com.codename1.ui.Container rows = new com.codename1.ui.Container(
                com.codename1.ui.layouts.BoxLayout.y());
        rows.setScrollableY(true);
        final Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            rows.removeAll();
            for (final Map.Entry<String, String> e : m.entrySet()) {
                com.codename1.ui.Label from = new com.codename1.ui.Label(e.getKey(), "DialogBody");
                com.codename1.ui.Label to = new com.codename1.ui.Label(e.getValue(), "DialogBody");
                from.setAlignment(com.codename1.ui.Component.LEFT);
                to.setAlignment(com.codename1.ui.Component.LEFT);
                com.codename1.ui.Button remove = new com.codename1.ui.Button("", "Tool");
                FontImage.setMaterialIcon(remove, FontImage.MATERIAL_DELETE_OUTLINE);
                remove.setAccessibilityText("Remove " + e.getKey());
                remove.addActionListener(ev -> {
                    m.remove(e.getKey());
                    fill[0].run();
                });
                com.codename1.ui.Container row = new com.codename1.ui.Container(
                        new com.codename1.ui.layouts.GridLayout(1, 2));
                row.add(from).add(to);
                rows.add(com.codename1.ui.layouts.BorderLayout.centerEastWest(row, remove, null));
            }
            rows.revalidateLater();
        };
        fill[0].run();
        final com.codename1.ui.TextField typed = new com.codename1.ui.TextField("", "Replace", 10,
                com.codename1.ui.TextArea.ANY);
        final com.codename1.ui.TextField with = new com.codename1.ui.TextField("", "With", 10,
                com.codename1.ui.TextArea.ANY);
        com.codename1.ui.Button add = new com.codename1.ui.Button("Add", "Button");
        add.addActionListener(ev -> {
            String t = typed.getText().trim();
            String w = with.getText().trim();
            if (t.length() > 0 && w.length() > 0 && !isBreak(t.charAt(t.length() - 1))) {
                m.put(t, w);
                typed.setText("");
                with.setText("");
                fill[0].run();
            }
        });
        com.codename1.ui.Container entry = new com.codename1.ui.Container(new com.codename1.ui.layouts.GridLayout(1, 2));
        entry.add(typed).add(with);
        com.codename1.ui.Container head = new com.codename1.ui.Container(new com.codename1.ui.layouts.GridLayout(1, 2));
        head.add(new com.codename1.ui.Label("Replace", "MenuHeaderFirst")).add(new com.codename1.ui.Label("With", "MenuHeaderFirst"));
        com.codename1.ui.Container body = com.codename1.ui.layouts.BoxLayout.encloseY(
                com.codename1.ui.layouts.BorderLayout.centerEastWest(capLabel, cap, null),
                new com.codename1.ui.Label("Replace text as you type", "MenuHeader"),
                com.codename1.ui.layouts.BorderLayout.centerEastWest(entry, add, null), head);
        com.codename1.ui.Container all = new com.codename1.ui.Container(new com.codename1.ui.layouts.BorderLayout());
        all.add(com.codename1.ui.layouts.BorderLayout.NORTH, body);
        all.add(com.codename1.ui.layouts.BorderLayout.CENTER, rows);
        int h = com.codename1.ui.CN.getDisplayHeight() / 3;
        rows.setPreferredH(Math.max(h, com.codename1.ui.CN.convertToPixels(30)));
        if (Ask.form("AutoCorrect", all, "Save")) {
            store(m);
            Preferences.set(CAPITALIZE_KEY, cap.isValue());
        }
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
