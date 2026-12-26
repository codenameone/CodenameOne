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
        State enabled;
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
    // the commands already given an entry, so `rest` adds only what is still missing
    private final java.util.Set<String> commandIds = new java.util.HashSet<String>();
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
    /// Adds the registered command `id` from `set` as an entry under its own label; a
    /// command that is not registered adds nothing, so a menu can name commands only some
    /// editors have.
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    ///
    /// - `id`: the command's id
    ///
    /// - `key`: the shortcut key, 0 for none
    ///
    /// - `modifiers`: [#CMD], [#SHIFT] and [#ALT] combined
    ///
    /// #### Returns
    ///
    /// this, to add the next entry
    public AppMenus command(final com.codenameone.office.commands.CommandSet set, final String id, char key,
            int modifiers) {
        final com.codenameone.office.commands.OfficeCommand c = set.get(id);
        if (c == null) {
            return this;
        }
        commandIds.add(id);
        if (c.isToggle()) {
            items.add(new Item(menuPath(), c.getLabel(), key, modifiers, () -> set.run(id, null), null,
                    c::isOn, null, false));
        } else {
            items.add(new Item(menuPath(), c.getLabel(), key, modifiers, () -> set.run(id, null), null, null,
                    null, false));
        }
        // the command's own condition (a selection, a heading under the caret) greys the entry
        items.get(items.size() - 1).enabled = c::isEnabled;
        return this;
    }

    /// Adds the registered command `id` under a title of the menu's own, Title Case as a Mac
    /// menu reads; a command the editor has not registered adds nothing.
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    /// - `id`: the command's id
    /// - `title`: the entry's title
    /// - `key`: the shortcut key, 0 for none
    /// - `modifiers`: [#CMD], [#SHIFT] and [#ALT] combined
    ///
    /// #### Returns
    ///
    /// this, to add the next entry
    public AppMenus command(final com.codenameone.office.commands.CommandSet set, final String id, String title,
            char key, int modifiers) {
        final com.codenameone.office.commands.OfficeCommand c = set.get(id);
        if (c == null) {
            return this;
        }
        commandIds.add(id);
        items.add(new Item(menuPath(), title, key, modifiers, () -> set.run(id, null), null,
                c.isToggle() ? c::isOn : null, null, false));
        items.get(items.size() - 1).enabled = c::isEnabled;
        return this;
    }

    /// Adds every command of a toolbar section that has no entry yet, a line between its
    /// groups. What the editor offers only on its toolbar or side panel is then in the menu
    /// bar too, where a Mac user looks for it first; View once held a third of the View
    /// section and nothing reached Review at all.
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    /// - `section`: the section, such as `View`
    ///
    /// #### Returns
    ///
    /// this
    public AppMenus rest(com.codenameone.office.commands.CommandSet set, String section) {
        boolean first = true;
        for (List<com.codenameone.office.commands.OfficeCommand> group : set.groups(section)) {
            boolean any = false;
            for (com.codenameone.office.commands.OfficeCommand c : group) {
                if (commandIds.contains(c.getId())) {
                    continue;
                }
                if (!any && !first) {
                    separator();
                }
                any = true;
                first = false;
                command(set, c.getId(), (char) 0, 0);
            }
        }
        return this;
    }

    /// Makes the last entry enabled only while `when` says so; the menu bar greys it out
    /// otherwise, and choosing it does nothing.
    ///
    /// #### Parameters
    ///
    /// - `when`: whether the entry can be chosen now
    ///
    /// #### Returns
    ///
    /// this
    public AppMenus enabledWhen(final State when) {
        if (!items.isEmpty()) {
            Item last = items.get(items.size() - 1);
            final State before = last.enabled;
            // on top of a command's own condition, never in place of it
            last.enabled = before == null ? when : () -> before.on() && when.on();
        }
        return this;
    }

    /// Whether Paste is offered. Always: the clipboard is read only when the person pastes.
    /// macOS asks the person's permission for every read of another application's copy
    /// that the person did not start with Paste, so reading it to grey the entry out was a
    /// system prompt after every click.
    ///
    /// #### Returns
    ///
    /// true
    public static boolean clipboardFull() {
        return true;
    }

    /// Whether a text field is being edited, where Cut, Copy and Paste act on the field and
    /// are always offered.
    ///
    /// #### Returns
    ///
    /// true while a field has the keyboard
    public static boolean editingText() {
        Form f = CN.getCurrentForm();
        com.codename1.ui.Component c = f == null ? null : f.getFocused();
        return c instanceof com.codename1.ui.TextArea && ((com.codename1.ui.TextArea) c).isEditable();
    }

    /// The menus installed on a form, or null.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form
    ///
    /// #### Returns
    ///
    /// its menus
    public static AppMenus of(Form form) {
        Object o = form == null ? null : form.getClientProperty(KEY);
        return o instanceof AppMenus ? (AppMenus) o : null;
    }

    /// Every entry as its menu path and title joined by "/", in menu order: "File/Export
    /// To/PDF...".
    ///
    /// #### Returns
    ///
    /// the paths
    public List<String> paths() {
        List<String> out = new ArrayList<String>();
        for (Item i : items) {
            if (!i.separator) {
                out.add(full(i));
            }
        }
        return out;
    }

    /// Whether the entry at `fullPath` can be chosen now.
    ///
    /// #### Parameters
    ///
    /// - `fullPath`: as [#paths()] gives it
    ///
    /// #### Returns
    ///
    /// true when it exists and is enabled
    public boolean isEnabled(String fullPath) {
        Item i = find(fullPath);
        return i != null && (i.enabled == null || i.enabled.on());
    }

    /// Chooses the entry at `fullPath`, as a click on it in the menu bar does: on the EDT's
    /// next pass, and only while it is enabled.
    ///
    /// #### Parameters
    ///
    /// - `fullPath`: as [#paths()] gives it
    ///
    /// #### Returns
    ///
    /// true when the entry exists, is enabled and was chosen
    /// The enabled state the platform's menu bar was handed for an entry: that of the command
    /// installed for it, or [#isEnabled(String)] where no command was installed (a phone's
    /// side menu).
    ///
    /// #### Parameters
    ///
    /// - `fullPath`: the entry, as [#paths()] lists it
    ///
    /// #### Returns
    ///
    /// whether the menu bar shows it enabled
    public boolean isShownEnabled(String fullPath) {
        Item i = find(fullPath);
        if (i == null) {
            return false;
        }
        return i.command != null ? i.command.isEnabled() : isEnabled(fullPath);
    }

    public boolean invoke(String fullPath) {
        final Item i = find(fullPath);
        if (i == null || !isEnabled(fullPath)) {
            return false;
        }
        CN.callSerially(() -> {
            i.action.run();
            sync();
        });
        return true;
    }

    private Item find(String fullPath) {
        for (Item i : items) {
            if (!i.separator && full(i).equals(fullPath)) {
                return i;
            }
        }
        return null;
    }

    private static String full(Item i) {
        StringBuilder sb = new StringBuilder();
        for (String p : splitPath(i.path)) {
            sb.append(p).append('/');
        }
        return sb.append(i.title).toString();
    }

    private static final String KEY = "office.appMenus";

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
            if (i.enabled != null && i.command != null) {
                boolean on = i.enabled.on();
                if (on != i.command.isEnabled()) {
                    i.command.setEnabled(on);
                }
            }
            if (i.checked != null && i.command != null) {
                boolean on = i.checked.on();
                if (on != i.command.isDesktopChecked()) {
                    i.command.setDesktopChecked(on);
                }
            }
        }
    }

    /// Whether the desktop draws the menus as a menu bar. A desktop browser draws one only when
    /// the `javascript.titleBar=html` hint asks for it, and then reports a native title; without
    /// it the desktop commands went into the side menu as they were, every separator a "-" row
    /// and Hide and Quit beside the rest, so a browser without one gets the device's menu.
    ///
    /// #### Returns
    ///
    /// false in a desktop browser that has no menu bar
    public static boolean hasMenuBar() {
        return !"HTML5".equals(CN.getPlatformName()) || com.codename1.ui.Display.getInstance().isNativeTitle();
    }

    /// Whether `install` puts the entries in the form's side menu rather than a menu bar: on a
    /// device, and in a browser with no menu bar.
    ///
    /// #### Returns
    ///
    /// true when the menus are side menu rows
    static boolean inSideMenu() {
        return !CN.isDesktop() || !hasMenuBar();
    }

    /// Installs the entries on a form: its menu bar on the desktop, its side menu on a
    /// device and in a browser with no menu bar.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form
    public void install(final Form form) {
        boolean first = form.getClientProperty(KEY) == null;
        form.putClientProperty(KEY, this);
        if (first) {
            // a click moves the selection and may follow a copy in another application, so
            // the greyed entries are worked out again after each one, by the menus installed
            // on the form then
            form.addPointerReleasedListener(e -> {
                AppMenus now = of(form);
                if (now != null) {
                    now.sync();
                }
            });
        }
        if (inSideMenu()) {
            installSideMenu(form);
            return;
        }
        for (final Item i : items) {
            i.command = null;
            if (i.separator) {
                form.getToolbar().addCommandToSideMenu(Command.createDesktopSeparator(i.path));
                continue;
            }
            Command c = new Command(i.title) {
                @Override
                public void actionPerformed(ActionEvent e) {
                    if (i.enabled != null && !i.enabled.on()) {
                        return;
                    }
                    i.action.run();
                    sync();
                }
            };
            i.command = c;
            c.setDesktopMenu(i.path);
            if (i.role != null) {
                c.setDesktopRole(i.role);
                if (macKeepsItsOwn(i.role)) {
                    c.setDesktopPlatforms("win", "linux", "web");
                }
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
            if (i.enabled != null) {
                c.setEnabled(i.enabled.on());
            }
            form.getToolbar().addCommandToSideMenu(c);
        }
        com.codename1.ui.Button menuButton = form.getToolbar().getLeftSideMenuButton();
        if (menuButton != null && form.getToolbar().isWindowTitleBar()) {
            // the toolbar is the window's title bar and the menus are in the Mac's menu bar:
            // a menu button beside the traffic lights would offer them a second time
            menuButton.setHidden(true);
        }
    }

    // the roles AppKit's stock menu bar already has an item for (CN1MacChrome.m,
    // cn1StockActionForRole): there the stock item stays and reaches the focused component.
    // Every other role -- Settings first -- has no stock item on the Mac, so leaving the
    // command off the Mac left the menu with no Settings at all.
    private static final String[] MAC_STOCK = {
        Command.DESKTOP_ROLE_ABOUT, Command.DESKTOP_ROLE_HIDE_APP, Command.DESKTOP_ROLE_QUIT,
        Command.DESKTOP_ROLE_UNDO, Command.DESKTOP_ROLE_REDO, Command.DESKTOP_ROLE_CUT,
        Command.DESKTOP_ROLE_COPY, Command.DESKTOP_ROLE_PASTE, Command.DESKTOP_ROLE_SELECT_ALL,
        Command.DESKTOP_ROLE_MINIMIZE, Command.DESKTOP_ROLE_ZOOM, Command.DESKTOP_ROLE_FULL_SCREEN
    };

    /// Whether the Mac's own menu bar has a stock item for `role`, which then stands in for
    /// the application's command there. False for Settings, which AppKit does not supply.
    ///
    /// #### Parameters
    ///
    /// - `role`: a `Command.DESKTOP_ROLE_*`
    ///
    /// #### Returns
    ///
    /// true when the command is left off the Mac
    public static boolean macKeepsItsOwn(String role) {
        for (String r : MAC_STOCK) {
            if (r.equals(role)) {
                return true;
            }
        }
        return false;
    }

    // what a phone's side menu leaves out: the window and application chores a phone does
    // itself, and the clipboard and undo, which the editor's own bar and selection handles offer
    private static final String[] DESKTOP_ONLY = {
        Command.DESKTOP_ROLE_QUIT, Command.DESKTOP_ROLE_HIDE_APP, Command.DESKTOP_ROLE_MINIMIZE,
        Command.DESKTOP_ROLE_ZOOM, Command.DESKTOP_ROLE_FULL_SCREEN, Command.DESKTOP_ROLE_CUT,
        Command.DESKTOP_ROLE_COPY, Command.DESKTOP_ROLE_PASTE, Command.DESKTOP_ROLE_SELECT_ALL,
        Command.DESKTOP_ROLE_UNDO, Command.DESKTOP_ROLE_REDO
    };

    /// Whether the menus live in a menu bar the platform draws itself rather than in the form's
    /// toolbar. Where they do not (a phone, a tablet, a browser without the HTML menu bar, a
    /// desktop built with `desktop.titleBar=toolbar`) the form's own bar shows, and a screen puts
    /// its header into it rather than drawing a second bar under it. This asks the command
    /// behaviour in effect, not the platform: a browser reports itself as a desktop.
    ///
    /// #### Returns
    ///
    /// true when the commands go to a native menu bar
    public static boolean hasNativeMenuBar() {
        return com.codename1.ui.Display.getInstance().isNativeCommands();
    }

    private static boolean desktopOnly(Item i) {
        if (i.role == null && i.action != null) {
            // a phone has Undo and Redo in its toolbar; a desktop browser has them nowhere else
            return !CN.isDesktop() && ("Undo".equals(i.title) || "Redo".equals(i.title));
        }
        if (i.action == null) {
            return true;
        }
        for (String r : CN.isDesktop() ? WINDOW_ONLY : DESKTOP_ONLY) {
            if (r.equals(i.role)) {
                return true;
            }
        }
        return false;
    }

    // what a desktop browser's side menu leaves out: the window's chores, which the browser
    // does. It keeps the clipboard and undo, which it has nowhere else.
    private static final String[] WINDOW_ONLY = {
        Command.DESKTOP_ROLE_QUIT, Command.DESKTOP_ROLE_HIDE_APP, Command.DESKTOP_ROLE_MINIMIZE,
        Command.DESKTOP_ROLE_ZOOM, Command.DESKTOP_ROLE_FULL_SCREEN
    };

    // A heading a screen reader can jump between, as it can between a desktop menu bar's menus:
    // drawn as plain text, File and New were read as text and skipped by heading navigation.
    private static com.codename1.ui.Label heading(String text, String uiid, int level) {
        com.codename1.ui.Label l = new com.codename1.ui.Label(text, uiid);
        l.getSemantics().setRole(com.codename1.ui.accessibility.AccessibilityRole.HEADING).setHeadingLevel(level);
        return l;
    }

    /// The same entries as a phone's side menu: each menu a row that opens to show its entries,
    /// one at a time, and each submenu a heading over its entries, so "Document" reads under
    /// "New" and a format under "Export as" instead of standing alone in a list.
    private void installSideMenu(final Form form) {
        form.getToolbar().addComponentToSideMenu(sideMenuList(form));
        installShortcuts(form);
    }

    private static final String SHORTCUTS = "AppMenus.shortcuts";

    // A desktop browser has the side menu but a keyboard as well: the entries' shortcuts are
    // the form's, as a menu bar's are. Without them no Ctrl or Cmd shortcut did anything in a
    // browser -- not Undo, not Bold. The ones an earlier install left are taken off first.
    private void installShortcuts(final Form form) {
        Object old = form.getClientProperty(SHORTCUTS);
        if (old instanceof List) {
            for (Object c : (List<?>) old) {
                if (c instanceof Command) {
                    form.removeKeyboardShortcut((Command) c);
                }
            }
        }
        if (!CN.isDesktop()) {
            form.putClientProperty(SHORTCUTS, null);
            return;
        }
        List<Command> added = new ArrayList<Command>();
        for (final Item i : items) {
            // an entry with a role is the system's: the browser cuts, copies, pastes and
            // selects all itself, and a second paste from here would paste twice
            if (i.separator || i.key == 0 || i.action == null || i.role != null) {
                continue;
            }
            Command c = new ShortcutCommand(i);
            c.setDesktopShortcut(i.key, toFramework(i.modifiers));
            form.addKeyboardShortcut(c);
            added.add(c);
        }
        form.putClientProperty(SHORTCUTS, added);
    }

    // The side menu's entries, for `form`: the application's own (About, Settings) first, then
    // each menu as a row that opens to show its entries. Listed whole, every command of every
    // menu was one list several screens long on a phone; closed, the menus' names fit on one
    // screen and one opens at a time.
    com.codename1.ui.Container sideMenuList(final Form form) {
        com.codename1.ui.Container list = new com.codename1.ui.Container(
                com.codename1.ui.layouts.BoxLayout.y(), "SideMenuList");
        com.codename1.components.Accordion sections = new com.codename1.components.Accordion();
        // the side menu scrolls; a scroller of its own inside it would fight it for the drag
        sections.setScrollableY(false);
        sections.setHeaderUIID("MenuSection");
        sections.setBackgroundItemUIID("MenuSectionItem");
        sections.setOpenCloseIconUIID("MenuSectionArrow");
        sections.setCloseIcon(sections.isRTL() ? com.codename1.ui.FontImage.MATERIAL_KEYBOARD_ARROW_LEFT
                : com.codename1.ui.FontImage.MATERIAL_KEYBOARD_ARROW_RIGHT);
        sections.setOpenIcon(com.codename1.ui.FontImage.MATERIAL_KEYBOARD_ARROW_DOWN);
        // One section per menu, whatever order the entries were added in: a section opened at
        // each change of menu showed Insert three times, each with some of its entries.
        java.util.Map<String, com.codename1.ui.Container> bodies = new java.util.HashMap<String, com.codename1.ui.Container>();
        java.util.Map<String, String> lastSubs = new java.util.HashMap<String, String>();
        for (final Item i : items) {
            i.command = null;
            if (i.separator || desktopOnly(i)) {
                continue;
            }
            String[] parts = splitPath(i.path);
            String menu = parts[0];
            String sub = parts.length > 1 ? parts[parts.length - 1] : null;
            com.codename1.ui.Container body;
            if (Command.DESKTOP_MENU_APP.equals(menu)) {
                body = list;
            } else {
                body = bodies.get(menu);
                if (body == null) {
                    body = new com.codename1.ui.Container(com.codename1.ui.layouts.BoxLayout.y(), "MenuSectionBody");
                    sections.addContent(new com.codename1.ui.Label(menu, "MenuSectionTitle"), body);
                    bodies.put(menu, body);
                }
            }
            if (sub != null && !sub.equals(lastSubs.get(menu))) {
                body.add(heading(sub, "MenuSubheader", 2));
            }
            lastSubs.put(menu, sub);
            boolean on = i.checked != null && i.checked.on();
            com.codename1.ui.Button b = new com.codename1.ui.Button(i.title, on ? "MenuItemSelected" : "MenuItem");
            if (on) {
                b.setMaterialIcon(com.codename1.ui.FontImage.MATERIAL_CHECK, 3.4f);
            }
            b.addActionListener(e -> {
                form.getToolbar().closeSideMenu();
                i.action.run();
            });
            body.add(b);
        }
        if (sections.getComponentCount() > 0) {
            list.add(sections);
        }
        return list;
    }

    // a path is its parts joined by "/", with a "/" inside a part written "//"
    private static String[] splitPath(String path) {
        List<String> out = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        for (int k = 0; k < path.length(); k++) {
            char c = path.charAt(k);
            if (c == '/' && k + 1 < path.length() && path.charAt(k + 1) == '/') {
                cur.append('/');
                k++;
            } else if (c == '/') {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        out.add(cur.toString());
        return out.toArray(new String[out.size()]);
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

    /// A menu entry's keyboard shortcut, which runs the entry while it is enabled.
    private static final class ShortcutCommand extends Command {
        private final Item item;

        ShortcutCommand(Item item) {
            super(item.title);
            this.item = item;
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            if (item.enabled != null && !item.enabled.on()) {
                return;
            }
            item.action.run();
        }
    }
}
