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
package com.codenameone.office.edit;

import com.codename1.presentation.EmbeddedPartElement;
import com.codename1.ui.Component;
import com.codename1.ui.Label;
import com.codename1.wordprocessing.EmbeddedComponent;
import com.codename1.wordprocessing.EmbeddedComponents;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;

import java.io.IOException;

/// Cross-embedding: a document, deck or drawing shows another part of the same file
/// live, by reference. The reference is the part's id; the part's bytes stay in the
/// file, so editing the embedded part changes every place that shows it.
///
/// Word-processing documents hold the reference as an `EmbeddedComponent` of type
/// `office-part` whose state is the part id; slides hold an `EmbeddedPartElement`.
/// Both resolve against the file currently open, since the app edits one file at a time.
public final class Embeds {
    /// The embedded component type documents store.
    public static final String TYPE = "office-part";
    private static final Embeds INSTANCE = new Embeds();
    private OfficeFile file;

    private Embeds() {
    }

    /// Makes `file` the one references resolve against and installs the factories.
    ///
    /// #### Parameters
    ///
    /// - `open`: the open file, or null when none is
    public static void bind(OfficeFile open) {
        INSTANCE.file = open;
        if (open == null) {
            EmbeddedComponents.register(TYPE, null);
            EmbeddedPartElement.setPartFactory(null);
            return;
        }
        EmbeddedComponents.register(TYPE, new EmbeddedComponents.Factory() {
            @Override
            public Component create(EmbeddedComponent embedded) {
                return INSTANCE.view(embedded.state);
            }

            @Override
            public String state(Component component) {
                Object id = component.getClientProperty(TYPE);
                return id instanceof String ? (String) id : "";
            }
        });
        EmbeddedPartElement.setPartFactory(new EmbeddedPartElement.PartFactory() {
            @Override
            public Component createComponent(EmbeddedPartElement element) {
                return INSTANCE.view(element.partId);
            }
        });
    }

    /// Adds a new empty part of `kind` and returns the reference a document inserts.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the part's kind
    ///
    /// - `width`: the box width in points
    ///
    /// - `height`: the box height in points
    ///
    /// #### Returns
    ///
    /// the embedded component to insert
    public static EmbeddedComponent newDocumentEmbed(PartKind kind, float width, float height) {
        return new EmbeddedComponent(TYPE, newPartId(kind), width, height, null);
    }

    /// Adds a new empty part of `kind` to the open file.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the part's kind
    ///
    /// #### Returns
    ///
    /// the new part's id
    public static String newPartId(PartKind kind) {
        OfficeFile f = INSTANCE.file;
        if (f == null) {
            throw new IllegalStateException("No open file");
        }
        return f.addPart(kind, null).getId();
    }

    private Component view(String partId) {
        OfficeFile.Part p = file == null ? null : file.getPart(partId);
        if (p == null) {
            return new Label("Missing part " + partId);
        }
        try {
            Component c = PartEditors.open(p.getKind(), p.getData()).getComponent();
            c.putClientProperty(TYPE, partId);
            return c;
        } catch (IOException e) {
            return new Label("Cannot show " + p.getKind().getLabel() + ": " + e.getMessage());
        }
    }
}
