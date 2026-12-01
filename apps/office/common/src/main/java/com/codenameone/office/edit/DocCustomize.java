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

import com.codename1.ui.FontImage;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.Customizations;
import com.codenameone.office.commands.KeyChord;
import com.codenameone.office.commands.ShortcutsDialog;
import com.codenameone.office.commands.OfficeCommand;

/// Customize the keyboard: the keys bound to commands, kept in `Preferences` and applied to
/// every editor's commands; `Customizations.install` is the key dispatcher.
final class DocCustomize {
    private static final String KEYS_HELP = "a shortcut such as Ctrl+Shift+B, Cmd+K or D and a "
            + "command id; the shortcut alone unbinds it, and reset removes every custom one";

    private DocCustomize() {
    }

    static void register(final CommandSet set) {
        set.add(new OfficeCommand("tools.customizeKeyboard", "File", "Options", "Customize the keyboard",
                FontImage.MATERIAL_KEYBOARD, a -> {
                    if (Ask.getAnswers() == null) {
                        // a person: the shortcuts editor, which takes keys as they are pressed
                        ShortcutsDialog.show(set);
                        return;
                    }
                    String v = Ask.value("Customize the keyboard", KEYS_HELP, "");
                    if (v != null && v.trim().length() > 0) {
                        String why = keys(set, v.trim());
                        if (why != null) {
                            Ask.tell("Customize the keyboard", why);
                        }
                    }
                }).hide().keywords("shortcut key binding keyboard options")
                .arg(KEYS_HELP, v -> keys(set, v.trim())));
        Customizations.apply(set);
    }

    // one key binding, then kept
    static String keys(CommandSet set, String v) {
        if ("reset".equals(v)) {
            ShortcutsDialog.reset(set);
            return null;
        }
        int sp = v.indexOf(' ');
        String key = sp < 0 ? v : v.substring(0, sp);
        KeyChord chord = KeyChord.parse(key);
        if (chord == null) {
            return "A shortcut is modifiers and a key, such as Ctrl+Shift+B, not " + key;
        }
        if (sp < 0) {
            set.bindChord(chord, null);
            Customizations.saveKeys(set);
            return null;
        }
        return ShortcutsDialog.assign(set, v.substring(sp + 1).trim(), chord);
    }
}
