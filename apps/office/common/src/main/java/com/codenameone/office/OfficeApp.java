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
package com.codenameone.office;

import com.codename1.system.Lifecycle;
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.components.MultiButton;
import com.codenameone.office.edit.Embeds;
import com.codenameone.office.edit.PartEditor;
import com.codenameone.office.edit.PartEditors;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.storage.FileEntry;
import com.codenameone.office.storage.LocalStorageProvider;
import com.codenameone.office.storage.StorageProvider;
import com.codenameone.office.ui.Appearance;

import java.io.IOException;
import java.util.List;

/// Codename One Office: the file list and the editor shell.
public class OfficeApp extends Lifecycle {
    private final StorageProvider storage = new LocalStorageProvider();

    @Override
    public void runApp() {
        Appearance.apply();
        showFiles();
    }

    /// Shows the file list with a button per kind of new file.
    void showFiles() {
        Form f = new Form("Office", new BorderLayout());
        Container list = new Container(BoxLayout.y());
        list.setScrollableY(true);
        Container create = new Container(BoxLayout.x());
        for (final PartKind k : PartKind.values()) {
            MultiButton b = new MultiButton("New " + k.getLabel());
            FontImage.setMaterialIcon(b, k.getIcon());
            b.addActionListener(e -> open(null, new OfficeFile(k, "Untitled " + k.getLabel())));
            create.add(b);
        }
        f.add(BorderLayout.NORTH, create);
        f.add(BorderLayout.CENTER, list);
        f.getToolbar().addMaterialCommandToOverflowMenu("Light", FontImage.MATERIAL_LIGHT_MODE,
                e -> Appearance.setMode(Appearance.LIGHT));
        f.getToolbar().addMaterialCommandToOverflowMenu("Dark", FontImage.MATERIAL_DARK_MODE,
                e -> Appearance.setMode(Appearance.DARK));
        f.getToolbar().addMaterialCommandToOverflowMenu("Follow system", FontImage.MATERIAL_SETTINGS,
                e -> Appearance.setMode(Appearance.SYSTEM));
        try {
            List<FileEntry> files = storage.list();
            if (files.isEmpty()) {
                list.add(new Label("No files yet"));
            }
            for (final FileEntry fe : files) {
                MultiButton b = new MultiButton(fe.getTitle());
                b.addActionListener(e -> {
                    try {
                        open(fe.getId(), OfficeFile.read(storage.load(fe.getId())));
                    } catch (IOException ex) {
                        Dialog.show("Cannot open", ex.getMessage(), "OK", null);
                    }
                });
                list.add(b);
            }
        } catch (IOException ex) {
            list.add(new Label("Cannot list files: " + ex.getMessage()));
        }
        f.show();
    }

    /// Opens a file's root part in its editor.
    void open(final String id, final OfficeFile file) {
        final PartEditor editor;
        try {
            editor = PartEditors.open(file.getRoot().getKind(), file.getRoot().getData());
        } catch (IOException ex) {
            Dialog.show("Cannot open", ex.getMessage(), "OK", null);
            return;
        }
        Embeds.bind(file);
        final String[] fileId = {id};
        Form f = new Form(file.getTitle(), new BorderLayout());
        f.add(BorderLayout.CENTER, editor.getComponent());
        Appearance.decorate(editor.getComponent());
        f.getToolbar().addMaterialCommandToRightBar("", FontImage.MATERIAL_UNDO, e -> editor.undo());
        f.getToolbar().addMaterialCommandToRightBar("", FontImage.MATERIAL_REDO, e -> editor.redo());
        f.getToolbar().addMaterialCommandToRightBar("", FontImage.MATERIAL_SAVE, e -> {
            try {
                file.setPartData(file.getRoot().getId(), editor.save());
                fileId[0] = storage.save(fileId[0], file.getTitle(), file.toBytes());
            } catch (IOException ex) {
                Dialog.show("Cannot save", ex.getMessage(), "OK", null);
            }
        });
        for (final PartKind k : PartKind.values()) {
            f.getToolbar().addMaterialCommandToOverflowMenu("Insert " + k.getLabel(), k.getIcon(), e -> {
                if (!editor.embed(k)) {
                    Dialog.show("Insert", "This editor cannot hold embedded parts", "OK", null);
                }
            });
        }
        f.getToolbar().addMaterialCommandToOverflowMenu("Inverted editing",
                FontImage.MATERIAL_INVERT_COLORS, e -> {
                    Appearance.setInvertEditing(!Appearance.isInvertEditing());
                    Appearance.decorate(editor.getComponent());
                });
        f.getToolbar().setBackCommand(new Command("Files") {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent ev) {
                Embeds.bind(null);
                showFiles();
            }
        });
        f.show();
        CN.callSerially(() -> editor.getComponent().requestFocus());
    }
}
