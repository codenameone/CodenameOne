/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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
package com.codenameone.office.ui;

import com.codename1.io.Preferences;
import com.codename1.ui.Button;
import com.codename1.ui.CheckBox;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.Customizations;
import com.codenameone.office.commands.OfficeCommand;
import java.util.ArrayList;
import java.util.List;

/// The commands the person put in the editor's top bar (right-click the bar, or View >
/// Customize Toolbar...), kept in `Preferences` per kind of file as a comma separated list
/// of command ids, in the order they show. None by default, so the bar looks as it ships.
public final class TopBarCommands {
    private static final String KEY = "office.topbar.";

    private TopBarCommands() {
    }

    /// The chosen command ids, in order.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the kind of file, since each editor has its own commands
    ///
    /// #### Returns
    ///
    /// the ids, possibly none
    public static List<String> ids(String kind) {
        return Customizations.list(Preferences.get(KEY + kind, ""));
    }

    /// Keeps the chosen command ids.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the kind of file
    /// - `ids`: the ids, in the order they show
    public static void save(String kind, List<String> ids) {
        StringBuilder sb = new StringBuilder();
        for (String id : ids) {
            if (id.indexOf(',') >= 0) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(id);
        }
        Preferences.set(KEY + kind, sb.toString());
    }

    /// The chosen commands that `set` has, in order; an id the editor no longer has is
    /// skipped.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the kind of file
    /// - `set`: the editor's commands
    ///
    /// #### Returns
    ///
    /// the commands
    public static List<OfficeCommand> commands(String kind, CommandSet set) {
        List<OfficeCommand> out = new ArrayList<OfficeCommand>();
        for (String id : ids(kind)) {
            OfficeCommand c = set.get(id);
            if (c != null && !c.isHidden()) {
                out.add(c);
            }
        }
        return out;
    }

    /// Fills `slot` with a button per chosen command.
    ///
    /// #### Parameters
    ///
    /// - `slot`: the top bar's container for them
    /// - `kind`: the kind of file
    /// - `set`: the editor's commands
    public static void fill(Container slot, String kind, final CommandSet set) {
        slot.removeAll();
        for (final OfficeCommand c : commands(kind, set)) {
            final Button b = Shell.tool(c.getIcon(), c.getLabel(), null);
            b.setName("topbar:" + c.getId());
            b.addActionListener(e -> {
                if (c.run(b)) {
                    set.fireChanged();
                }
            });
            slot.add(b);
        }
        // a command that cannot run now is greyed here as it is in the strips; one listener
        // per slot, however often the person changes the bar
        if (slot.getClientProperty("topbar.sync") == null) {
            slot.putClientProperty("topbar.sync", Boolean.TRUE);
            set.addChangeListener(() -> sync(slot, set));
        }
        sync(slot, set);
        slot.revalidateLater();
    }

    private static void sync(Container slot, CommandSet set) {
        for (int i = 0; i < slot.getComponentCount(); i++) {
            Component k = slot.getComponentAt(i);
            String name = k.getName();
            if (name == null || !name.startsWith("topbar:")) {
                continue;
            }
            OfficeCommand c = set.get(name.substring(7));
            boolean enabled = c == null || c.isEnabled();
            if (k.isEnabled() != enabled) {
                k.setEnabled(enabled);
                if (c != null && k instanceof Button) {
                    String why = c.getDisabledReason();
                    ((Button) k).setTooltip(enabled || why == null ? c.getLabel() : c.getLabel() + ": " + why);
                }
                k.repaint();
            }
        }
    }

    /// Lets the person pick and order the commands: a check box per command, with buttons
    /// that move a checked one up or down, saved when they press Done.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the kind of file
    /// - `set`: the editor's commands
    /// - `changed`: run after the choice is saved
    public static void customize(final String kind, final CommandSet set, final Runnable changed) {
        final List<String> order = new ArrayList<String>(ids(kind));
        final List<OfficeCommand> all = new ArrayList<OfficeCommand>();
        for (OfficeCommand c : set.all()) {
            if (!c.isHidden() && c.getIcon() != 0) {
                all.add(c);
            }
        }
        final Dialog d = new Dialog("Customize Toolbar", new BorderLayout());
        final Container list = new Container(BoxLayout.y());
        list.setScrollableY(true);
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            list.removeAll();
            List<OfficeCommand> shown = new ArrayList<OfficeCommand>();
            // the chosen ones first, in their order, then the rest as the editor lists them
            for (String id : order) {
                for (OfficeCommand c : all) {
                    if (c.getId().equals(id)) {
                        shown.add(c);
                    }
                }
            }
            for (OfficeCommand c : all) {
                if (!order.contains(c.getId())) {
                    shown.add(c);
                }
            }
            for (final OfficeCommand c : shown) {
                final CheckBox box = new CheckBox(c.getTab() + " > " + c.getLabel());
                box.setName("customize:" + c.getId());
                box.setSelected(order.contains(c.getId()));
                box.addActionListener(e -> {
                    if (box.isSelected()) {
                        order.add(c.getId());
                    } else {
                        order.remove(c.getId());
                    }
                    rebuild[0].run();
                });
                Container row = new Container(new BorderLayout());
                row.add(BorderLayout.CENTER, box);
                final int at = order.indexOf(c.getId());
                if (at >= 0) {
                    Button up = Shell.tool(FontImage.MATERIAL_ARROW_UPWARD, "Move left", e -> {
                        move(order, at, -1);
                        rebuild[0].run();
                    });
                    Button down = Shell.tool(FontImage.MATERIAL_ARROW_DOWNWARD, "Move right", e -> {
                        move(order, at, 1);
                        rebuild[0].run();
                    });
                    row.add(BorderLayout.EAST, BoxLayout.encloseX(up, down));
                }
                list.add(row);
            }
            list.revalidateLater();
        };
        rebuild[0].run();
        // Keynote's Show menu: the tools' names written under their icons, or icons alone
        final com.codename1.ui.ButtonGroup show = new com.codename1.ui.ButtonGroup();
        final com.codename1.ui.RadioButton both = new com.codename1.ui.RadioButton("Icon and Text");
        final com.codename1.ui.RadioButton icons = new com.codename1.ui.RadioButton("Icon Only");
        both.setName("customize.iconAndText");
        icons.setName("customize.iconOnly");
        show.add(both);
        show.add(icons);
        boolean iconOnly = Preferences.get(
                com.codenameone.office.commands.CommandBar.PREF_ICON_ONLY, false);
        both.setSelected(!iconOnly);
        icons.setSelected(iconOnly);
        Container showRow = BoxLayout.encloseXCenter(new com.codename1.ui.Label("Show:", "FieldLabel"), both, icons);
        Button done = new Button("Done");
        done.addActionListener(e -> {
            save(kind, order);
            Preferences.set(com.codenameone.office.commands.CommandBar.PREF_ICON_ONLY,
                    icons.isSelected());
            // every bar of the window reads the choice again
            set.fireChanged();
            d.dispose();
            if (changed != null) {
                changed.run();
            }
        });
        Button cancel = new Button("Cancel");
        cancel.addActionListener(e -> d.dispose());
        d.add(BorderLayout.NORTH, showRow);
        d.add(BorderLayout.CENTER, list);
        d.add(BorderLayout.SOUTH, BoxLayout.encloseXRight(cancel, done));
        d.show();
    }

    /// Moves the entry at `at` by `by` places, staying in the list.
    ///
    /// #### Parameters
    ///
    /// - `order`: the ids
    /// - `at`: the entry
    /// - `by`: -1 for earlier, 1 for later
    public static void move(List<String> order, int at, int by) {
        int to = at + by;
        if (at < 0 || at >= order.size() || to < 0 || to >= order.size()) {
            return;
        }
        String id = order.remove(at);
        order.add(to, id);
    }
}
