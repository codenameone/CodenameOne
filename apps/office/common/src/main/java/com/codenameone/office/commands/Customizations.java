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
package com.codenameone.office.commands;

import com.codename1.io.Preferences;
import com.codename1.ui.Form;
import com.codename1.ui.events.ActionListener;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The user's ribbon and keyboard customizations: kept in `Preferences`, applied to a
/// `CommandSet`, and the key dispatcher that runs a bound command when its key is pressed.
public final class Customizations {
    private static final String HIDDEN = "office.ribbon.hidden";
    private static final String ORDER = "office.ribbon.order.";
    private static final String KEYS = "office.keys";

    private Customizations() {
    }

    /// Applies the kept customizations to a command set.
    ///
    /// #### Parameters
    ///
    /// - `set`: the commands
    public static void apply(CommandSet set) {
        for (String id : list(Preferences.get(HIDDEN, ""))) {
            set.setRibbonHidden(id, true);
        }
        for (String tab : set.tabs()) {
            set.setRibbonOrder(tab, list(Preferences.get(ORDER + tab, "")));
        }
        for (String pair : list(Preferences.get(KEYS, ""))) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                int code = (int) Ask.number(pair.substring(0, eq), 0);
                if (code != 0) {
                    set.bindKey(code, pair.substring(eq + 1));
                }
            }
        }
    }

    /// Keeps the ribbon customizations of a command set.
    ///
    /// #### Parameters
    ///
    /// - `set`: the commands
    public static void saveRibbon(CommandSet set) {
        Preferences.set(HIDDEN, join(set.getRibbonHidden()));
        for (String tab : set.tabs()) {
            Preferences.set(ORDER + tab, join(set.getRibbonOrder(tab)));
        }
    }

    /// Keeps the key bindings of a command set.
    ///
    /// #### Parameters
    ///
    /// - `set`: the commands
    public static void saveKeys(CommandSet set) {
        List<String> pairs = new ArrayList<String>();
        for (Map.Entry<String, String> e : set.getKeyBindings().entrySet()) {
            pairs.add(e.getKey() + "=" + e.getValue());
        }
        Preferences.set(KEYS, join(pairs));
    }

    /// The key dispatcher: listens on a form for every bound key, again whenever the
    /// bindings change, and runs the bound command.
    ///
    /// #### Parameters
    ///
    /// - `form`: the editor's form
    ///
    /// - `set`: its commands
    public static void install(final Form form, final CommandSet set) {
        final Map<Integer, ActionListener> on = new HashMap<Integer, ActionListener>();
        Runnable sync = new Runnable() {
            @Override
            public void run() {
                for (Map.Entry<Integer, ActionListener> e : on.entrySet()) {
                    form.removeKeyListener(e.getKey().intValue(), e.getValue());
                }
                on.clear();
                for (String k : set.getKeyBindings().keySet()) {
                    final int code = (int) Ask.number(k, 0);
                    ActionListener l = e -> set.dispatchKey(code);
                    form.addKeyListener(code, l);
                    on.put(Integer.valueOf(code), l);
                }
            }
        };
        set.setKeysChanged(sync);
        sync.run();
    }

    /// Splits a comma-separated list, dropping empty entries.
    ///
    /// #### Parameters
    ///
    /// - `s`: the list
    ///
    /// #### Returns
    ///
    /// the trimmed entries
    public static List<String> list(String s) {
        List<String> out = new ArrayList<String>();
        if (s == null) {
            return out;
        }
        int start = 0;
        while (start <= s.length()) {
            int end = s.indexOf(',', start);
            if (end < 0) {
                end = s.length();
            }
            String t = s.substring(start, end).trim();
            if (t.length() > 0) {
                out.add(t);
            }
            start = end + 1;
        }
        return out;
    }

    private static String join(List<String> l) {
        StringBuilder b = new StringBuilder();
        for (String s : l) {
            if (b.length() > 0) {
                b.append(',');
            }
            b.append(s);
        }
        return b.toString();
    }
}
