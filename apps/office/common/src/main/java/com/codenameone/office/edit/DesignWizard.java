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

import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.wordprocessing.DesignSystem;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentDesigner;
import com.codename1.wordprocessing.DocumentLayout;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.LayoutPainter;
import com.codename1.wordprocessing.PageSpec;
import com.codename1.wordprocessing.ScreenMeasurer;
import com.codenameone.office.commands.Ask;

/// The Design wizard: the person's own document, page one, under each built-in design, as a
/// grid of thumbnails; choosing one restyles the document as one undoable edit.
///
/// Previews are laid out from a designed copy (`DocumentDesigner#apply(Document, DesignSystem)`
/// returns a new document), so the open document never changes until a design is chosen.
final class DesignWizard {
    private DesignWizard() {
    }

    /// Page one of a document restyled by a design, drawn into an image.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document; it is not changed
    ///
    /// - `design`: the design
    ///
    /// - `width`: the image width in pixels
    ///
    /// #### Returns
    ///
    /// the page image, as tall as the page's proportions ask
    static Image preview(Document doc, DesignSystem design, int width) {
        Document designed = DocumentDesigner.apply(doc, design);
        DocumentLayout layout = new DocumentLayout(designed, new ScreenMeasurer());
        PageSpec page = layout.getPageSpec(0);
        float scale = width / page.width;
        int height = Math.max(1, Math.round(page.height * scale));
        Image img = Image.createImage(width, height, 0xffffffff);
        Graphics g = img.getGraphics();
        g.setAntiAliased(true);
        g.setAntiAliasedText(true);
        g.setColor(0xc5cad1);
        g.drawRect(0, 0, width - 1, height - 1);
        if (layout.getPageCount() > 0) {
            new LayoutPainter(layout.getMeasurer()).paint(g, layout.getPage(0).getItems(), 0, 0, scale);
        }
        return img;
    }

    /// Shows the wizard over the document.
    ///
    /// #### Parameters
    ///
    /// - `model`: the open document's model
    static void show(final DocumentModel model) {
        DesignSystem[] all = DesignSystem.builtIn();
        if (Ask.getAnswers() != null) {
            // scripted (tests, automation): the choice comes from the answers, as Ask.choose does
            String[] names = new String[all.length];
            for (int i = 0; i < all.length; i++) {
                names[i] = all[i].name;
            }
            int i = Ask.getAnswers().choice("Design wizard", names);
            if (i >= 0 && i < all.length) {
                DocumentDesigner.apply(model, all[i]);
            }
            return;
        }
        final Dialog dlg = new Dialog("Design wizard", new BorderLayout());
        // a thumbnail about 3.5 cm wide: two across on a phone, more on a desktop
        int thumb = Math.max(80, CN.convertToPixels(35));
        int across = Math.max(2, Math.min(5, (CN.getDisplayWidth() * 8 / 10) / (thumb + CN.convertToPixels(4))));
        Container grid = new Container(new GridLayout((DesignSystem.builtIn().length + across - 1) / across, across));
        grid.setScrollableY(true);
        Document doc = model.getDocument();
        for (final DesignSystem d : DesignSystem.builtIn()) {
            Button b = new Button(d.name, preview(doc, d, thumb));
            b.setUIID("DesignWizardItem");
            b.setTextPosition(Component.BOTTOM);
            b.addActionListener(e -> {
                dlg.dispose();
                DocumentDesigner.apply(model, d);
            });
            grid.add(b);
        }
        dlg.add(BorderLayout.CENTER, grid);
        Button cancel = new Button("Cancel");
        cancel.addActionListener(e -> dlg.dispose());
        dlg.add(BorderLayout.SOUTH, cancel);
        dlg.setDisposeWhenPointerOutOfBounds(true);
        dlg.show();
    }
}
