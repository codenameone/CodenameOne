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
package com.codenameone.office.storage;

import com.codenameone.office.commands.Trouble;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BoxLayout;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// Browses the folders of a Google Drive or OneDrive, creates new ones, and picks the
/// one a file is saved into.
public final class FolderPicker {
    /// Told the folder picked.
    public interface Picked {
        /// The folder was picked.
        ///
        /// #### Parameters
        ///
        /// - `folderId`: the folder, null for the top of the drive
        void picked(String folderId);
    }

    static final String SAVE_HERE = "Save here";
    static final String NEW_FOLDER = "New folder";
    static final String UP = "Up";

    private final CloudProvider drive;
    // the folders opened, outermost first; empty at the top of the drive
    private final List<FileEntry> path = new ArrayList<FileEntry>();
    private Dialog dialog;
    private String problem;

    FolderPicker(CloudProvider drive) {
        this.drive = drive;
    }

    /// Shows the picker.
    ///
    /// #### Parameters
    ///
    /// - `drive`: the drive, signed in
    /// - `done`: told the folder once the person chooses Save here; not called when the
    ///   dialog is dismissed
    public static void pick(CloudProvider drive, Picked done) {
        final FolderPicker p = new FolderPicker(drive);
        final Container body = new Container(BoxLayout.y());
        p.fill(body, done);
        p.dialog = new Dialog("Save to folder");
        p.dialog.setLayout(BoxLayout.y());
        p.dialog.add(body);
        p.dialog.setDisposeWhenPointerOutOfBounds(true);
        p.dialog.show();
    }

    String current() {
        return path.isEmpty() ? null : path.get(path.size() - 1).getId();
    }

    void fill(final Container body, final Picked done) {
        body.removeAll();
        StringBuilder where = new StringBuilder(drive.getName());
        for (FileEntry e : path) {
            where.append(" / ").append(e.getTitle());
        }
        body.add(new Label(where.toString()));
        if (problem != null) {
            body.add(new Label(problem));
        }
        if (!path.isEmpty()) {
            Button up = new Button(UP);
            up.addActionListener(e -> {
                path.remove(path.size() - 1);
                fill(body, done);
            });
            body.add(up);
        }
        List<FileEntry> folders = new ArrayList<FileEntry>();
        try {
            folders = drive.listFolders(current());
            problem = null;
        } catch (IOException ex) {
            body.add(new com.codename1.components.SpanLabel(Trouble.explain(ex)));
        }
        for (final FileEntry f : folders) {
            Button open = new Button(f.getTitle());
            open.addActionListener(e -> {
                path.add(f);
                fill(body, done);
            });
            body.add(open);
        }
        final TextField name = new TextField("", "Folder name");
        Button create = new Button(NEW_FOLDER);
        create.addActionListener(e -> {
            String n = name.getText().trim();
            if (n.length() == 0) {
                problem = "Type a name for the new folder";
            } else {
                try {
                    path.add(new FileEntry(drive.createFolder(current(), n), n, System.currentTimeMillis()));
                    problem = null;
                } catch (IOException ex) {
                    problem = Trouble.explain(ex);
                }
            }
            fill(body, done);
        });
        Button save = new Button(SAVE_HERE);
        save.addActionListener(e -> {
            if (dialog != null) {
                dialog.dispose();
            }
            done.picked(current());
        });
        body.addAll(name, create, save);
        body.revalidateLater();
    }
}
