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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The commands of one editor, in the order its ribbon shows them: tabs in the order they
/// were first named, groups within a tab likewise. A contextual tab (Table, Picture) is
/// shown only while its condition holds.
public final class CommandSet {
    private final List<OfficeCommand> commands = new ArrayList<OfficeCommand>();
    private final Map<String, OfficeCommand> byId = new HashMap<String, OfficeCommand>();
    private final List<String> tabs = new ArrayList<String>();
    private final Map<String, OfficeCommand.Check> contextual = new HashMap<String, OfficeCommand.Check>();
    private final List<Runnable> changed = new ArrayList<Runnable>();

    /// Adds a command; a second command with an id already used replaces nothing and fails.
    ///
    /// #### Parameters
    ///
    /// - `c`: the command
    ///
    /// #### Returns
    ///
    /// the command, to configure further
    public OfficeCommand add(OfficeCommand c) {
        if (byId.containsKey(c.getId())) {
            throw new IllegalArgumentException("Two commands with the id " + c.getId());
        }
        commands.add(c);
        byId.put(c.getId(), c);
        if (!tabs.contains(c.getTab())) {
            tabs.add(c.getTab());
        }
        return c;
    }

    /// Shows a tab only while a condition holds.
    ///
    /// #### Parameters
    ///
    /// - `tab`: the tab
    /// - `when`: when it is shown
    public void contextual(String tab, OfficeCommand.Check when) {
        contextual.put(tab, when);
    }

    /// Whether a tab is shown now.
    ///
    /// #### Parameters
    ///
    /// - `tab`: the tab
    ///
    /// #### Returns
    ///
    /// true when it is
    public boolean isShown(String tab) {
        OfficeCommand.Check c = contextual.get(tab);
        return c == null || c.test();
    }

    /// Whether a tab only shows in a context.
    ///
    /// #### Parameters
    ///
    /// - `tab`: the tab
    ///
    /// #### Returns
    ///
    /// true for a contextual tab
    public boolean isContextual(String tab) {
        return contextual.containsKey(tab);
    }

    /// A command by id.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    ///
    /// #### Returns
    ///
    /// the command, or null
    public OfficeCommand get(String id) {
        return byId.get(id);
    }

    /// Every command, in ribbon order.
    ///
    /// #### Returns
    ///
    /// a copy of the list
    public List<OfficeCommand> all() {
        return new ArrayList<OfficeCommand>(commands);
    }

    /// The tabs, in order.
    ///
    /// #### Returns
    ///
    /// a copy of the list
    public List<String> tabs() {
        return new ArrayList<String>(tabs);
    }

    /// The commands of a tab shown on the ribbon, grouped, groups in order.
    ///
    /// #### Parameters
    ///
    /// - `tab`: the tab
    ///
    /// #### Returns
    ///
    /// the groups, each a list of commands
    public List<List<OfficeCommand>> groups(String tab) {
        List<String> names = new ArrayList<String>();
        List<List<OfficeCommand>> out = new ArrayList<List<OfficeCommand>>();
        for (OfficeCommand c : commands) {
            if (!c.getTab().equals(tab) || c.isHidden()) {
                continue;
            }
            int at = names.indexOf(c.getGroup());
            if (at < 0) {
                names.add(c.getGroup());
                out.add(new ArrayList<OfficeCommand>());
                at = names.size() - 1;
            }
            out.get(at).add(c);
        }
        return out;
    }

    /// Commands whose label, group, tab or keywords contain every word of a query, best
    /// first: a label that starts with the query before one that only contains it.
    ///
    /// #### Parameters
    ///
    /// - `query`: what was typed
    ///
    /// #### Returns
    ///
    /// the matches
    public List<OfficeCommand> search(String query) {
        String[] words = Text.words(query);
        String phrase = query.trim();
        List<List<OfficeCommand>> ranks = new ArrayList<List<OfficeCommand>>();
        for (int i = 0; i < 5; i++) {
            ranks.add(new ArrayList<OfficeCommand>());
        }
        for (OfficeCommand c : commands) {
            if (c.getTab().length() == 0) {
                continue;
            }
            String hay = c.getLabel() + " " + c.getGroup() + " " + c.getTab() + " " + c.getKeywords();
            boolean all = words.length > 0;
            for (String w : words) {
                if (!Text.containsIgnoreCase(hay, w)) {
                    all = false;
                    break;
                }
            }
            if (!all) {
                continue;
            }
            String label = c.getLabel();
            int rank;
            if (label.equalsIgnoreCase(phrase)) {
                rank = 0;
            } else if (label.regionMatches(true, 0, phrase, 0, phrase.length())) {
                rank = 1;
            } else if (Text.containsIgnoreCase(label, phrase)) {
                rank = 2;
            } else if (label.regionMatches(true, 0, words[0], 0, words[0].length())) {
                rank = 3;
            } else {
                rank = 4;
            }
            ranks.get(rank).add(c);
        }
        List<OfficeCommand> out = new ArrayList<OfficeCommand>();
        for (List<OfficeCommand> r : ranks) {
            out.addAll(r);
        }
        return out;
    }

    /// Runs a command by id with an optional value.
    ///
    /// #### Parameters
    ///
    /// - `id`: the command
    /// - `arg`: its value, or null
    ///
    /// #### Returns
    ///
    /// null when it ran, otherwise why it did not
    public String run(String id, String arg) {
        OfficeCommand c = byId.get(id);
        if (c == null) {
            return "No command " + id;
        }
        String out = c.run(arg);
        fireChanged();
        return out;
    }

    /// Runs whenever a command ran, so the ribbon can show the new state.
    ///
    /// #### Parameters
    ///
    /// - `r`: what to run
    public void addChangeListener(Runnable r) {
        changed.add(r);
    }

    /// Tells the listeners the state may have changed.
    public void fireChanged() {
        for (Runnable r : changed) {
            r.run();
        }
    }
}
