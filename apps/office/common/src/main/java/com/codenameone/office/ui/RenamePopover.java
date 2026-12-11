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

/// The popover a click on the window's title opens, as a Mac document window's does: the
/// name in a field, and where the file is. Return renames, Escape (or a click outside)
/// leaves the name as it was.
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

    private static final String KEY = "office.renamePopover";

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
        Form form = anchor.getComponentForm();
        if (form == null) {
            return;
        }
        if (isShowing(form)) {
            close(form);
            return;
        }
        new Popover(form, anchor, name, where, rename).open();
    }

    private static Container row(String label, Component value) {
        Label l = new Label(label, "RenameLabel");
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

        Popover(Form form, Component anchor, String name, String where, Rename rename) {
            this.form = form;
            this.anchor = anchor;
            this.name = name;
            this.rename = rename;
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
            if (where != null && where.length() > 0) {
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

        void open() {
            form.putClientProperty(KEY, this);
            previousBack = form.getBackCommand();
            form.setBackCommand(escape);
            form.addKeyListener('\n', enter);
            form.addPointerPressedListener(outside);
            // under the title, pointing up at it, as a Mac title's popover opens
            dialog.showPopupDialog(anchor);
            if (CN.isDesktop()) {
                // the name opens selected, so typing replaces it and Command-C copies it,
                // as a Mac rename field does
                field.requestFocus();
                field.selectAll();
                CN.callSerially(field::startEditingAsync);
            }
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
