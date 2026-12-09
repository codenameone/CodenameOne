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
package com.codenameone.office.model;

import com.codename1.art.ArtDocument;
import com.codename1.art.NativeFormat;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.PresentationModel;
import com.codename1.spreadsheet.Workbook;
import com.codename1.ui.FontImage;
import com.codename1.wordprocessing.Document;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

/// The four kinds of part an Office file holds.
public enum PartKind {
    /// A word-processing document, stored as `cn1doc`.
    DOCUMENT("doc", "Document", "Quantum Docs", FontImage.MATERIAL_DESCRIPTION),
    /// A workbook, stored as XLSX.
    SHEET("sheet", "Spreadsheet", "Quantum Sheets", FontImage.MATERIAL_GRID_ON),
    /// A presentation, stored as `cn1slides`.
    DECK("deck", "Presentation", "Quantum Slides", FontImage.MATERIAL_SLIDESHOW),
    /// A drawing, stored in the art native format.
    DRAWING("drawing", "Drawing", "Quantum Draw", FontImage.MATERIAL_BRUSH);

    /// The preference holding the theme new documents start with, as `DocTheme#encode`
    /// wrote it; the Design tab's Set as default saves it.
    public static final String DEFAULT_THEME_KEY = "office.word.defaultTheme";

    private final String id;
    private final String label;
    private final String appName;
    private final char icon;

    PartKind(String id, String label, String appName, char icon) {
        this.id = id;
        this.label = label;
        this.appName = appName;
        this.icon = icon;
    }

    /// The id written into the file's manifest.
    ///
    /// #### Returns
    ///
    /// the id
    public String getId() {
        return id;
    }

    /// The name shown to people.
    ///
    /// #### Returns
    ///
    /// the label
    public String getLabel() {
        return label;
    }

    /// The name of the Quantum Office app that edits this kind, such as Quantum Slides.
    ///
    /// #### Returns
    ///
    /// the app name
    public String getAppName() {
        return appName;
    }

    /// The material icon for the kind.
    ///
    /// #### Returns
    ///
    /// the icon code point
    public char getIcon() {
        return icon;
    }

    /// The kind with a manifest id.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    ///
    /// #### Returns
    ///
    /// the kind, or null
    public static PartKind forId(String id) {
        for (PartKind k : values()) {
            if (k.id.equals(id)) {
                return k;
            }
        }
        return null;
    }

    /// The native bytes of an empty part of this kind.
    ///
    /// #### Returns
    ///
    /// the bytes
    public byte[] empty() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            switch (this) {
                case DOCUMENT:
                    com.codename1.wordprocessing.DocTheme theme = com.codename1.wordprocessing.DocTheme
                            .decode(com.codename1.io.Preferences.get(DEFAULT_THEME_KEY, ""));
                    (theme == null ? new Document() : new Document().withTheme(theme))
                            .write(out, Document.Format.NATIVE);
                    break;
                case SHEET:
                    Workbook wb = new Workbook();
                    wb.addSheet("Sheet1");
                    wb.write(out, Workbook.Format.XLSX);
                    break;
                case DECK:
                    PresentationModel deck = new PresentationModel(new Presentation());
                    deck.addSlide(0);
                    deck.getPresentation().write(out, Presentation.Format.NATIVE);
                    break;
                default:
                    NativeFormat.write(new ArtDocument(1024, 768), out);
                    break;
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot create an empty " + label, e);
        }
        return out.toByteArray();
    }
}
