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

import com.codename1.components.InteractionDialog;
import com.codename1.io.Preferences;
import com.codename1.io.filechooser.OpenFileRequest;
import com.codename1.ui.Button;
import com.codename1.ui.Display;
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import java.util.ArrayList;
import java.util.List;

/// The popover a click on the window's title opens, as Keynote's does: the name in a field,
/// opened selected, and where the file is. Return renames, Escape (or a click outside)
/// leaves the name as it was. For a file on the device Where is a folder pop-up -- the
/// folder it is in, the folders above it, recent folders and Other... -- and choosing one
/// moves the file there under the same name.
///
/// It lives on the editor's own form, in its layered pane, and never becomes the shown
/// form. It was a `Dialog` once: a dialog is a form of its own, so opening it switched the
/// window's form, and on the Mac the window showed the file list behind a modal popup that
/// nothing closed and that held the menu bar. Here the editor stays the shown form with its
/// menus, and the popover only closes or renames.
public final class RenamePopover {
    /// What a new name does.
    public interface Rename {
        /// The person confirmed a new name.
        ///
        /// #### Parameters
        ///
        /// - `name`: the new name, trimmed and not empty
        void renamed(String name);
    }

    /// Moves the file into another folder, keeping its name.
    public interface Move {
        /// The person chose a folder.
        ///
        /// #### Parameters
        ///
        /// - `folder`: the folder, a `file://` path
        ///
        /// #### Returns
        ///
        /// null when the file moved, else why it did not
        String moved(String folder);
    }

    private static final String KEY = "office.renamePopover";
    private static final String RECENT = "office.recentFolders";
    private static final int RECENT_MAX = 5;
    private static final int PARENTS = 2;

    private RenamePopover() {
    }

    /// Whether the popover is open on a form.
    ///
    /// #### Parameters
    ///
    /// - `form`: the editor's form
    ///
    /// #### Returns
    ///
    /// true while it shows there
    public static boolean isShowing(Form form) {
        return isShowingImpl(form);
    }

    /// Whether the Where pop-up's folder list is open in the popover on a form.
    ///
    /// #### Parameters
    ///
    /// - `form`: the editor's form
    ///
    /// #### Returns
    ///
    /// true while the folders show
    public static boolean isWhereMenuShowing(Form form) {
        Object o = form == null ? null : form.getClientProperty(KEY);
        return o instanceof Popover && ((Popover) o).isWhereMenuShown();
    }

    private static boolean isShowingImpl(Form form) {
        Object o = form == null ? null : form.getClientProperty(KEY);
        return o instanceof Popover && ((Popover) o).dialog.isShowing();
    }

    /// Closes the popover on a form, renaming nothing; does nothing when none is open.
    ///
    /// #### Parameters
    ///
    /// - `form`: the editor's form
    public static void close(Form form) {
        Object o = form == null ? null : form.getClientProperty(KEY);
        if (o instanceof Popover) {
            ((Popover) o).finish(false);
        }
    }

    /// Opens the popover under `anchor`, or closes it when it is already open there, as a
    /// second click on a Mac title does.
    ///
    /// #### Parameters
    ///
    /// - `anchor`: the title it points at
    /// - `name`: the current name
    /// - `where`: where the file is, or null to leave the row out
    /// - `rename`: what a confirmed new name does
    public static void show(Component anchor, final String name, String where, final Rename rename) {
        show(anchor, name, where, null, rename, null);
    }

    /// Opens the popover under `anchor` with a folder pop-up for Where, or closes it when it
    /// is already open there.
    ///
    /// #### Parameters
    ///
    /// - `anchor`: the title it points at
    /// - `name`: the current name
    /// - `where`: where the file is, shown when `folder` is null; null leaves the row out
    /// - `folder`: the `file://` folder the file is in, or null when it cannot be moved
    /// - `rename`: what a confirmed new name does
    /// - `move`: what choosing another folder does, or null
    public static void show(Component anchor, final String name, String where, String folder,
            final Rename rename, Move move) {
        Form form = anchor.getComponentForm();
        if (form == null) {
            return;
        }
        if (isShowing(form)) {
            close(form);
            return;
        }
        new Popover(form, anchor, name, where, folder, rename, move).open();
    }

    /// The folders the Where pop-up offers for a file in `folder`: that folder and the two
    /// above it, then the folders files were recently moved into, as Keynote's pop-up offers
    /// the folder and its Recent Places.
    ///
    /// #### Parameters
    ///
    /// - `folder`: the `file://` folder the file is in
    ///
    /// #### Returns
    ///
    /// the folders, as `file://` paths without a trailing separator
    public static List<String> folderChoices(String folder) {
        List<String> out = new ArrayList<String>();
        List<String> up = TitlePathMenu.entries(folder);
        for (int i = 0; i < up.size() && i < PARENTS + 1; i++) {
            if (!"file:///".equals(up.get(i))) {
                out.add(up.get(i));
            }
        }
        for (String r : recentFolders()) {
            if (!out.contains(r)) {
                out.add(r);
            }
        }
        return out;
    }

    /// The folders files were last moved into, newest first.
    ///
    /// #### Returns
    ///
    /// the folders
    public static List<String> recentFolders() {
        List<String> out = new ArrayList<String>();
        String all = Preferences.get(RECENT, "");
        int start = 0;
        while (start < all.length()) {
            int end = all.indexOf('\n', start);
            if (end < 0) {
                end = all.length();
            }
            if (end > start) {
                out.add(all.substring(start, end));
            }
            start = end + 1;
        }
        return out;
    }

    /// Puts a folder first among the recent ones.
    ///
    /// #### Parameters
    ///
    /// - `folder`: a `file://` folder
    public static void rememberFolder(String folder) {
        List<String> list = recentFolders();
        list.remove(folder);
        list.add(0, folder);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < list.size() && i < RECENT_MAX; i++) {
            if (i > 0) {
                b.append('\n');
            }
            b.append(list.get(i));
        }
        Preferences.set(RECENT, b.toString());
    }

    private static Container row(String label, Component value) {
        Label l = new Label(label, "RenameLabel");
        // what a screen reader calls the field, read before what is in it
        value.setLabelForComponent(l);
        Container c = new Container(new BorderLayout(), "RenameRow");
        c.add(BorderLayout.WEST, l);
        c.add(BorderLayout.CENTER, value);
        return c;
    }

    /// One showing: the dialog on the form's layered pane and the listeners that end it,
    /// all removed again when it ends so nothing is left eating Escape or clicks.
    private static final class Popover {
        private final Form form;
        private final Component anchor;
        private final String name;
        private final Rename rename;
        private final InteractionDialog dialog = new InteractionDialog(new BorderLayout());
        private final TextField field;
        private final Move move;
        private Button whereButton;
        private Container whereMenu;
        private Label problem;
        private String folder;
        private boolean done;
        // Escape on a desktop form runs its back command (the editor has none of its own),
        // so while this shows, Escape's command is the one that closes it
        private final Command escape = new Command("Close") {
            @Override
            public void actionPerformed(ActionEvent e) {
                e.consume();
                finish(false);
            }
        };
        private Command previousBack;
        private final ActionListener enter = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                e.consume();
                finish(true);
            }
        };
        private final ActionListener outside = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int x = e.getX();
                int y = e.getY();
                // a press on the title is the title's: its click closes the popover itself
                if (!dialog.containsOrOwns(x, y) && !anchor.containsOrOwns(x, y)) {
                    finish(false);
                }
            }
        };

        Popover(Form form, Component anchor, String name, String where, String folder, Rename rename,
                Move move) {
            this.form = form;
            this.anchor = anchor;
            this.name = name;
            this.rename = rename;
            this.move = move;
            this.folder = folder;
            dialog.setDialogUIID("RenamePopover");
            dialog.getContentPane().setUIID("RenamePopoverBody");
            dialog.getTitleComponent().setVisible(false);
            dialog.setNativeWindowMode(false);
            dialog.setAnimateShow(false);
            dialog.setName("renamePopover");
            field = new TextField(name);
            field.setUIID("RenameField");
            field.setName("renameField");
            field.setColumns(Math.max(18, Math.min(36, name.length() + 4)));
            Container rows = new Container(BoxLayout.y());
            rows.add(row("Name", field));
            if (folder != null && move != null) {
                // Keynote's Where: a pop-up of folders, and choosing one moves the file
                whereButton = new Button(TitlePathMenu.label(folder), "RenameWhere");
                whereButton.setName("renameWhere");
                whereButton.setFocusable(false);
                whereButton.setIcon(FolderIcons.icon(folder, true));
                whereButton.setGap(TitlePathMenu.gap());
                whereButton.addActionListener(e -> toggleWhereMenu());
                whereButton.setUIID("RenameWhereText");
                // the pop-up's up-and-down chevron at its right edge, as a Mac pop-up button has
                Label chevron = new Label("", "RenameWhereText");
                chevron.setMaterialIcon(com.codename1.ui.FontImage.MATERIAL_UNFOLD_MORE, 3.2f);
                Container popup = new Container(new BorderLayout(), "RenameWhere");
                popup.add(BorderLayout.CENTER, whereButton);
                popup.add(BorderLayout.EAST, chevron);
                popup.setLeadComponent(whereButton);
                rows.add(row("Where", popup));
                whereMenu = new Container(BoxLayout.y(), "RenameWhereMenu");
                whereMenu.setName("renameWhereMenu");
                whereMenu.setHidden(true);
                whereMenu.setVisible(false);
                rows.add(whereMenu);
                problem = new Label("", "RenameProblem");
                problem.setName("renameProblem");
                problem.setHidden(true);
                rows.add(problem);
            } else if (where != null && where.length() > 0) {
                Label w = new Label(where, "RenameValue");
                // the place can be selected and copied, like the rest of the window's text
                w.setTextSelectionEnabled(true);
                w.setName("renameWhere");
                rows.add(row("Where", w));
            }
            dialog.add(BorderLayout.CENTER, rows);
            // Return confirms; anything else that ends the popover (Escape, a click outside)
            // leaves the name alone, so only the done key renames
            field.setDoneListener(e -> finish(true));
        }

        boolean isWhereMenuShown() {
            return whereMenu != null && whereMenu.isVisible();
        }

        void toggleWhereMenu() {
            if (isWhereMenuShown()) {
                whereMenu.setVisible(false);
                whereMenu.setHidden(true);
            } else {
                whereMenu.removeAll();
                List<String> choices = folderChoices(folder);
                int ancestors = Math.min(PARENTS + 1, TitlePathMenu.entries(folder).size() - 1);
                for (int i = 0; i < choices.size(); i++) {
                    final String f = choices.get(i);
                    if (i == ancestors) {
                        whereMenu.add(menuRule());
                    }
                    Button b = new Button(TitlePathMenu.label(f), f.equals(folder) ? "PathMenuItemCurrent" : "PathMenuItem");
                    b.setName("renameFolder" + i);
                    b.setFocusable(false);
                    b.setIcon(FolderIcons.icon(f, true));
                    b.setGap(TitlePathMenu.gap());
                    if (f.equals(folder)) {
                        b.setTextPosition(Component.RIGHT);
                    }
                    b.addActionListener(e -> choose(f));
                    whereMenu.add(b);
                }
                whereMenu.add(menuRule());
                Button other = new Button("Other...", "PathMenuItem");
                other.setName("renameFolderOther");
                other.setFocusable(false);
                other.addActionListener(e -> Display.getInstance().showOpenDialog(
                        new OpenFileRequest().directories(true), r -> {
                            if (r != null && !r.isCancelled() && r.getPath() != null) {
                                String p = r.getPath();
                                choose(p.startsWith("/") ? "file://" + p : p);
                            }
                        }));
                whereMenu.add(other);
                whereMenu.setHidden(false);
                whereMenu.setVisible(true);
            }
            relayout();
        }

        // a separator line between the groups of a menu, as a Mac menu draws one
        private Component menuRule() {
            Container rule = new Container();
            rule.setUIID("PathMenuRule");
            rule.setPreferredH(Math.max(1, Display.getInstance().convertToPixels(0.25f)));
            return rule;
        }

        // the popover takes the size of what it now holds, still under the title
        private void relayout() {
            dialog.dispose();
            dialog.showPopupDialog(anchor);
        }

        // moves the file into a folder; the name stays as it is
        void choose(String target) {
            String t = target;
            while (t.length() > 8 && t.endsWith("/")) {
                t = t.substring(0, t.length() - 1);
            }
            String why = t.equals(folder) ? null : move.moved(t);
            whereMenu.setVisible(false);
            whereMenu.setHidden(true);
            if (why == null) {
                if (!t.equals(folder)) {
                    rememberFolder(t);
                }
                folder = t;
                whereButton.setText(TitlePathMenu.label(t));
                problem.setHidden(true);
            } else {
                problem.setText(why);
                problem.setHidden(false);
            }
            relayout();
        }

        void open() {
            form.putClientProperty(KEY, this);
            previousBack = form.getBackCommand();
            form.setBackCommand(escape);
            form.addKeyListener('\n', enter);
            form.addPointerPressedListener(outside);
            // a press outside ends it, so a screen reader reads it alone, not the screen under it
            dialog.getSemantics().setModal(true);
            // under the title, pointing up at it, as a Mac title's popover opens
            dialog.showPopupDialog(anchor);
            // the name opens selected, so typing replaces it and Command-C copies it, as a
            // Mac rename field does. The editor starts first and the selection goes in once
            // it holds the text: on the Mac the selection was asked for before the AppKit
            // session existed, and the field opened blank there. A phone or a tablet edits at
            // once too: renaming is why the popover opened, and a field waiting for a second
            // tap left the keyboard down and the name looking read-only
            field.requestFocus();
            CN.callSerially(() -> {
                if (done) {
                    return;
                }
                if (field.getText().length() == 0) {
                    field.setText(name);
                }
                field.startEditingAsync();
                CN.callSerially(() -> {
                    if (!done) {
                        field.selectAll();
                    }
                });
            });
        }

        void finish(boolean commit) {
            if (done) {
                return;
            }
            done = true;
            if (form.getBackCommand() == escape) { //NOPMD CompareObjectsWithEquals - only the command this showing set
                form.setBackCommand(previousBack);
            }
            form.removeKeyListener('\n', enter);
            form.removePointerPressedListener(outside);
            if (form.getClientProperty(KEY) == this) { //NOPMD CompareObjectsWithEquals - this showing, not another
                form.putClientProperty(KEY, null);
            }
            String t = field.getText().trim();
            if (field.isEditing()) {
                field.stopEditing();
            }
            dialog.dispose();
            if (commit && t.length() > 0 && !t.equals(name)) {
                rename.renamed(t);
            }
        }
    }
}
