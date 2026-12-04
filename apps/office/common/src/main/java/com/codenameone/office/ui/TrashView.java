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

import com.codename1.ui.Button;
import com.codename1.ui.Command;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.storage.FileEntry;

import java.util.List;
import java.util.function.Consumer;

/// The trash of an Office server: the documents the person deleted, each with a button
/// that restores it. The server purges an entry once the organization's retention runs out.
public final class TrashView {
    private TrashView() {
    }

    /// Builds the list.
    ///
    /// #### Parameters
    ///
    /// - `entries`: the trashed files
    /// - `restore`: called with the file whose restore button was pressed
    ///
    /// #### Returns
    ///
    /// the list, or a note when the trash is empty
    public static Container create(List<FileEntry> entries, final Consumer<FileEntry> restore) {
        Container list = new Container(BoxLayout.y());
        list.setScrollableY(true);
        if (entries.isEmpty()) {
            list.add(Shell.label("The trash is empty.", "PageSubheading"));
            return list;
        }
        long now = System.currentTimeMillis();
        for (final FileEntry fe : entries) {
            Container row = new Container(new BorderLayout(), "FileCardInfo");
            row.add(BorderLayout.CENTER, BoxLayout.encloseY(Shell.label(fe.getTitle(), "CardTitle"),
                    Shell.label(Shell.ago(fe.getModified(), now), "CardMeta")));
            Button b = Shell.button("Restore", FontImage.MATERIAL_RESTORE, "SectionAction",
                    ev -> restore.accept(fe));
            b.setName("restore-" + fe.getId());
            row.add(BorderLayout.EAST, b);
            list.add(row);
        }
        return list;
    }

    /// Shows the trash in a form of its own.
    ///
    /// #### Parameters
    ///
    /// - `entries`: the trashed files
    /// - `restore`: called with the file to restore
    /// - `back`: runs when the person goes back, or null
    ///
    /// #### Returns
    ///
    /// the form shown
    public static Form show(List<FileEntry> entries, Consumer<FileEntry> restore, final Runnable back) {
        Form f = new Form("Trash", new BorderLayout());
        f.add(BorderLayout.CENTER, create(entries, restore));
        if (back != null) {
            f.setBackCommand(Command.create("Back", null, e -> back.run()));
        }
        f.show();
        return f;
    }
}
