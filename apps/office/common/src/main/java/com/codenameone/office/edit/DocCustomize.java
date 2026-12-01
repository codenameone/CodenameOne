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
import com.codenameone.office.commands.OfficeCommand;

/// Customize the Ribbon and Customize Keyboard: which commands each ribbon tab shows and in
/// what order, and the keys bound to commands. Both are kept in `Preferences` and applied to
/// every editor's commands; `Customizations.install` is the key dispatcher.
final class DocCustomize {
    private static final String RIBBON_HELP = "hide ID, show ID, order TAB: ID, ID ... or reset";
    private static final String KEYS_HELP = "a key (one character or a key code) and a command id; "
            + "the key alone unbinds it";

    private DocCustomize() {
    }

    static void register(final CommandSet set) {
        set.add(new OfficeCommand("tools.customizeRibbon", "File", "Options", "Customize the ribbon",
                FontImage.MATERIAL_TUNE, a -> {
                    String v = Ask.value("Customize the ribbon", RIBBON_HELP, "");
                    if (v != null && v.trim().length() > 0) {
                        String why = ribbon(set, v.trim());
                        if (why != null) {
                            Ask.tell("Customize the ribbon", why);
                        }
                    }
                }).hide().keywords("ribbon toolbar hide show reorder options")
                .arg(RIBBON_HELP, v -> ribbon(set, v.trim())));
        set.add(new OfficeCommand("tools.customizeKeyboard", "File", "Options", "Customize the keyboard",
                FontImage.MATERIAL_KEYBOARD, a -> {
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

    // one ribbon change, then kept
    static String ribbon(CommandSet set, String v) {
        if ("reset".equalsIgnoreCase(v)) {
            for (String id : set.getRibbonHidden()) {
                set.setRibbonHidden(id, false);
            }
            for (String tab : set.tabs()) {
                set.setRibbonOrder(tab, null);
            }
        } else if (v.regionMatches(true, 0, "hide ", 0, 5) || v.regionMatches(true, 0, "show ", 0, 5)) {
            String id = v.substring(5).trim();
            if (set.get(id) == null) {
                return "No command " + id;
            }
            set.setRibbonHidden(id, v.charAt(0) == 'h' || v.charAt(0) == 'H');
        } else if (v.regionMatches(true, 0, "order ", 0, 6) && v.indexOf(':') > 6) {
            String tab = v.substring(6, v.indexOf(':')).trim();
            if (!set.tabs().contains(tab)) {
                return "No ribbon tab " + tab;
            }
            java.util.List<String> ids = Customizations.list(v.substring(v.indexOf(':') + 1));
            for (String id : ids) {
                OfficeCommand c = set.get(id);
                if (c == null || !c.getTab().equals(tab)) {
                    return id + " is not a command of " + tab;
                }
            }
            set.setRibbonOrder(tab, ids);
        } else {
            return "Write " + RIBBON_HELP;
        }
        Customizations.saveRibbon(set);
        set.fireChanged();
        return null;
    }

    // one key binding, then kept
    static String keys(CommandSet set, String v) {
        int sp = v.indexOf(' ');
        String key = sp < 0 ? v : v.substring(0, sp);
        int code;
        if (key.length() == 1) {
            code = key.charAt(0);
        } else {
            code = (int) Ask.number(key, 0);
            if (code == 0) {
                return "A key is one character or a key code, not " + key;
            }
        }
        if (sp < 0) {
            set.bindKey(code, null);
        } else {
            String id = v.substring(sp + 1).trim();
            if (set.get(id) == null) {
                return "No command " + id;
            }
            set.bindKey(code, id);
        }
        Customizations.saveKeys(set);
        return null;
    }
}
