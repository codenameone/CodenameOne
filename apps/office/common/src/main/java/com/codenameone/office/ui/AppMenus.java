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
package com.codenameone.office.ui;

import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Form;
import com.codename1.ui.events.ActionEvent;
import java.util.ArrayList;
import java.util.List;

/// The application's menus, defined once: on the desktop they are the window's menu bar
/// (the Mac's own at the top of the screen), with submenus, separators, check marks and
/// shortcuts; on a phone or tablet the same entries are the side menu.
public final class AppMenus {
    /// The current state of a check-marked entry.
    public interface State {
        /// Whether the entry is checked now.
        ///
        /// #### Returns
        ///
        /// true when checked
        boolean on();
    }

    /// The primary shortcut modifier: Command on the Mac, Control elsewhere.
    public static final int CMD = 1;
    /// Shift.
    public static final int SHIFT = 2;
    /// Option on the Mac, Alt elsewhere.
    public static final int ALT = 4;

    private static final class Item {
        final String path;
        final String title;
        final String role;
        final char key;
        final int modifiers;
        final Runnable action;
        final State checked;
        final String radio;
        final boolean separator;
        Command command;

        Item(String path, String title, char key, int modifiers, Runnable action, String role, State checked,
                String radio, boolean separator) {
            this.path = path;
            this.title = title;
            this.key = key;
            this.modifiers = modifiers;
            this.action = action;
            this.role = role;
            this.checked = checked;
            this.radio = radio;
            this.separator = separator;
        }
    }

    private final List<Item> items = new ArrayList<Item>();
    private final List<String> path = new ArrayList<String>();
    private boolean started;

    /// Starts a top-level menu; the first one is the application menu.
    ///
    /// #### Parameters
    ///
    /// - `title`: the menu's title
    ///
    /// #### Returns
    ///
    /// this
    public AppMenus menu(String title) {
        path.clear();
        path.add(started ? title : Command.DESKTOP_MENU_APP);
        started = true;
        return this;
    }

    /// Opens a submenu of the current menu, closed again by `end()`.
    ///
    /// #### Parameters
    ///
    /// - `title`: the submenu's title
    ///
    /// #### Returns
    ///
    /// this
    public AppMenus submenu(String title) {
        path.add(title.replace("/", "//"));
        return this;
    }

    /// Closes the current submenu.
    ///
    /// #### Returns
    ///
    /// this
    public AppMenus end() {
        path.remove(path.size() - 1);
        return this;
    }

    /// An entry.
    ///
    /// #### Parameters
    ///
    /// - `title`: its title
    /// - `action`: what it does
    ///
    /// #### Returns
    ///
    /// this
    public AppMenus item(String title, Runnable action) {
        return item(title, (char) 0, 0, action);
    }

    /// An entry with a keyboard shortcut.
    ///
    /// #### Parameters
    ///
    /// - `title`: its title
    /// - `key`: the shortcut's key, 0 for none
    /// - `modifiers`: `CMD`, `SHIFT` and `ALT` combined
    /// - `action`: what it does
    ///
    /// #### Returns
    ///
    /// this
    public AppMenus item(String title, char key, int modifiers, Runnable action) {
        items.add(new Item(menuPath(), title, key, modifiers, action, null, null, null, false));
        return this;
    }

    /// An entry with a check mark.
    ///
    /// #### Parameters
    ///
    /// - `title`: its title
    /// - `on`: whether it is checked
    /// - `action`: what it does
    ///
    /// #### Returns
    ///
    /// this
    public AppMenus toggle(String title, State on, Runnable action) {
        items.add(new Item(menuPath(), title, (char) 0, 0, action, null, on, null, false));
        return this;
    }

    /// One of a group of entries of which exactly one is checked.
    ///
    /// #### Parameters
    ///
    /// - `group`: the group's name
    /// - `title`: its title
    /// - `on`: whether it is the checked one
    /// - `action`: what it does
    ///
    /// #### Returns
    ///
    /// this
    public AppMenus radio(String group, String title, State on, Runnable action) {
        items.add(new Item(menuPath(), title, (char) 0, 0, action, null, on, group, false));
        return this;
    }

    /// A standard command, `Command.DESKTOP_ROLE_*`. The Mac keeps its own item for the
    /// role, which reaches the focused component as its key command; elsewhere
    /// `fallback` runs, and the entry is left out when it is null.
    ///
    /// #### Parameters
    ///
    /// - `title`: its title
    /// - `role`: the role
    /// - `key`: the shortcut's key
    /// - `modifiers`: the shortcut's modifiers
    /// - `fallback`: what it does where the platform has no item of its own
    ///
    /// #### Returns
    ///
    /// this
    public AppMenus system(String title, String role, char key, int modifiers, Runnable fallback) {
        if (fallback != null) {
            items.add(new Item(menuPath(), title, key, modifiers, fallback, role, null, null, false));
        }
        return this;
    }

    /// A line between groups of entries.
    ///
    /// #### Returns
    ///
    /// this
    public AppMenus separator() {
        items.add(new Item(menuPath(), "", (char) 0, 0, null, null, null, null, true));
        return this;
    }

    private String menuPath() {
        StringBuilder sb = new StringBuilder();
        for (String p : path) {
            if (sb.length() > 0) {
                sb.append('/');
            }
            sb.append(p);
        }
        return sb.toString();
    }

    /// Pushes check marks that changed; the menu bar is republished.
    public void sync() {
        for (Item i : items) {
            if (i.checked != null && i.command != null) {
                boolean on = i.checked.on();
                if (on != i.command.isDesktopChecked()) {
                    i.command.setDesktopChecked(on);
                }
            }
        }
    }

    /// Installs the entries on a form: its menu bar on the desktop, its side menu on a
    /// device.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form
    public void install(Form form) {
        boolean menuBar = CN.isDesktop();
        for (final Item i : items) {
            i.command = null;
            if (i.separator) {
                if (menuBar) {
                    form.getToolbar().addCommandToSideMenu(Command.createDesktopSeparator(i.path));
                }
                continue;
            }
            Command c = new Command(i.title) {
                @Override
                public void actionPerformed(ActionEvent e) {
                    i.action.run();
                    sync();
                }
            };
            i.command = c;
            if (menuBar) {
                c.setDesktopMenu(i.path);
                if (i.role != null) {
                    c.setDesktopRole(i.role);
                    c.setDesktopPlatforms("win", "linux", "web");
                }
                if (i.key != 0) {
                    c.setDesktopShortcut(i.key, toFramework(i.modifiers));
                }
                if (i.radio != null) {
                    c.setDesktopRadioGroup(i.radio);
                }
                if (i.checked != null) {
                    c.setDesktopChecked(i.checked.on());
                }
            }
            form.getToolbar().addCommandToSideMenu(c);
        }
    }

    private static int toFramework(int m) {
        int out = 0;
        if ((m & CMD) != 0) {
            out |= Command.DESKTOP_SHORTCUT_MODIFIER_PRIMARY;
        }
        if ((m & SHIFT) != 0) {
            out |= Command.DESKTOP_SHORTCUT_MODIFIER_SHIFT;
        }
        if ((m & ALT) != 0) {
            out |= Command.DESKTOP_SHORTCUT_MODIFIER_ALT;
        }
        return out;
    }
}
