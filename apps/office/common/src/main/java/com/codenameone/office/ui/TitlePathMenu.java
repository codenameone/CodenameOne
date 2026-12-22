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
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import java.util.ArrayList;
import java.util.List;

/// The menu a Command-click (or a right click) on the window's title opens, as a Mac
/// document window's does: the file, then each folder it is in, up to the disk. Choosing
/// one shows it in the file manager (Finder on a Mac).
///
/// With `desktop.titleBar=custom` the title is ours, not the window's, so the window's own
/// proxy menu never sees the click; this is that menu drawn by the app. Like the rename
/// popover it lives on the editor's form and never becomes the shown form.
public final class TitlePathMenu {
    /// Shows a folder in the file manager.
    public interface Reveal {
        /// Shows `path` in the file manager.
        ///
        /// #### Parameters
        ///
        /// - `path`: a `file://` path of a folder
        void reveal(String path);
    }

    private static final String KEY = "office.titlePathMenu";

    private static Reveal reveal = new Reveal() {
        @Override
        public void reveal(String path) {
            // the desktop opens a folder in its file manager: Finder on a Mac, Explorer on Windows
            CN.execute(path);
        }
    };

    private TitlePathMenu() {
    }

    /// Replaces what choosing a folder does; a test records the folder instead of opening a
    /// window on the machine running it.
    ///
    /// #### Parameters
    ///
    /// - `r`: the new action
    ///
    /// #### Returns
    ///
    /// the action it replaced
    public static Reveal setReveal(Reveal r) {
        Reveal old = reveal;
        reveal = r;
        return old;
    }

    /// The entries of the menu for a file: the file's path first, then each folder it is in,
    /// innermost first, ending at the root. Each is a `file://` path.
    ///
    /// #### Parameters
    ///
    /// - `file`: the file, as a path or a `file:` URL; null or not a local file gives none
    ///
    /// #### Returns
    ///
    /// the paths, empty when the file has no place on the device
    public static List<String> entries(String file) {
        List<String> out = new ArrayList<String>();
        if (file == null) {
            return out;
        }
        String p = file;
        if (p.regionMatches(true, 0, "file://", 0, 7)) {
            p = p.substring(7);
        } else if (p.regionMatches(true, 0, "file:", 0, 5)) {
            p = p.substring(5);
        }
        if (!p.startsWith("/")) {
            return out;
        }
        // a package (a .key folder) can carry its trailing separator
        while (p.length() > 1 && p.endsWith("/")) {
            p = p.substring(0, p.length() - 1);
        }
        while (p.length() > 1) {
            out.add("file://" + p);
            int slash = p.lastIndexOf('/');
            p = slash <= 0 ? "/" : p.substring(0, slash);
        }
        out.add("file:///");
        return out;
    }

    /// The name an entry shows: its last part, or the disk for the root.
    ///
    /// #### Parameters
    ///
    /// - `path`: an entry from `entries(String)`
    ///
    /// #### Returns
    ///
    /// the name
    public static String label(String path) {
        String p = path.substring(7);
        if ("/".equals(p)) {
            return "Computer";
        }
        return p.substring(p.lastIndexOf('/') + 1);
    }

    /// Whether the menu is open on a form.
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
        return o instanceof Menu && ((Menu) o).dialog.isShowing();
    }

    /// Opens the menu under `anchor` for the form's file (`Form.getDocumentFile()`). Does
    /// nothing for a file with no place on the device, or when the menu is already open.
    ///
    /// #### Parameters
    ///
    /// - `anchor`: the title
    ///
    /// #### Returns
    ///
    /// true when the menu is open
    public static boolean show(Component anchor) {
        Form form = anchor.getComponentForm();
        if (form == null) {
            return false;
        }
        if (isShowing(form)) {
            return true;
        }
        List<String> paths = entries(form.getDocumentFile());
        if (paths.isEmpty()) {
            return false;
        }
        RenamePopover.close(form);
        new Menu(form, paths).open(anchor);
        return true;
    }

    /// The space between a menu item's icon and its text: 7 points, as on a Mac.
    ///
    /// #### Returns
    ///
    /// the gap in pixels
    public static int gap() {
        return Display.getInstance().convertToPixels(7 * 25.4f / 72f);
    }

    /// One showing of the menu, with the listeners that end it.
    private static final class Menu {
        private final Form form;
        private final InteractionDialog dialog = new InteractionDialog(new BorderLayout());
        private boolean done;
        // Escape on a desktop form runs its back command (the editor has none of its own),
        // so while this shows, Escape's command is the one that closes it
        private final Command escape = new Command("Close") {
            @Override
            public void actionPerformed(ActionEvent e) {
                e.consume();
                close();
            }
        };
        private Command previousBack;
        private final ActionListener outside = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (!dialog.containsOrOwns(e.getX(), e.getY())) {
                    close();
                }
            }
        };

        Menu(Form form, List<String> paths) {
            this.form = form;
            dialog.setDialogUIID("RenamePopover");
            dialog.getContentPane().setUIID("RenamePopoverBody");
            dialog.getTitleComponent().setVisible(false);
            dialog.setNativeWindowMode(false);
            dialog.setAnimateShow(false);
            dialog.setName("titlePathMenu");
            Container list = new Container(BoxLayout.y());
            for (int i = 0; i < paths.size(); i++) {
                final String path = paths.get(i);
                // the file itself shows the folder it is in, with the file in it
                final String target = i == 0 && paths.size() > 1 ? paths.get(1) : path;
                Button b = new Button(label(path), "PathMenuItem");
                // Finder's icon for each (the port's, or a drawing of it), 16 points with
                // 7 points before the name, as a Mac menu item spaces them
                b.setIcon(FolderIcons.icon(path, i > 0));
                b.setGap(gap());
                b.setName("pathMenu" + i);
                b.setFocusable(false);
                b.addActionListener(e -> {
                    close();
                    reveal.reveal(target);
                });
                list.add(b);
            }
            dialog.add(BorderLayout.CENTER, list);
        }

        void open(Component anchor) {
            form.putClientProperty(KEY, this);
            previousBack = form.getBackCommand();
            form.setBackCommand(escape);
            form.addPointerPressedListener(outside);
            // a press outside ends it, so a screen reader reads it alone, not the screen under it
            dialog.getSemantics().setModal(true);
            dialog.showPopupDialog(anchor);
        }

        void close() {
            if (done) {
                return;
            }
            done = true;
            if (form.getBackCommand() == escape) { //NOPMD CompareObjectsWithEquals - only the command this showing set
                form.setBackCommand(previousBack);
            }
            form.removePointerPressedListener(outside);
            if (form.getClientProperty(KEY) == this) { //NOPMD CompareObjectsWithEquals - this showing, not another
                form.putClientProperty(KEY, null);
            }
            dialog.dispose();
        }
    }
}
