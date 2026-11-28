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

import com.codename1.art.ArtDocument;
import com.codename1.art.ArtRenderer;
import com.codename1.art.Matrix;
import com.codename1.art.NativeFormat;
import com.codename1.art.Raster;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.SlideView;
import com.codename1.spreadsheet.Workbook;
import com.codename1.ui.Component;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.table.DataGrid;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codenameone.office.model.PartKind;
import java.io.ByteArrayInputStream;
import java.io.IOException;

/// What an embedded part looks like inside another one: its content alone, with none of
/// its editor's tools or panels. A part is edited in an editor of its own, opened by
/// double clicking its preview.
public final class PartPreviews {
    private PartPreviews() {
    }

    /// A component showing a part's content.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the part's kind
    ///
    /// - `data`: its content in its native format
    ///
    /// #### Returns
    ///
    /// the component
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the content cannot be read
    public static Component preview(PartKind kind, byte[] data) throws IOException {
        switch (kind) {
            case DOCUMENT: {
                DocumentView v = new DocumentView(new DocumentModel(Document.read(
                        new ByteArrayInputStream(data), Document.Format.NATIVE)));
                v.setEditable(false);
                return v;
            }
            case SHEET: {
                Workbook w = Workbook.read(new ByteArrayInputStream(data), Workbook.Format.XLSX);
                if (w.getSheetCount() == 0) {
                    w.addSheet("Sheet1");
                }
                w.getSheet(0).setMinimumSize(12, 6);
                return new DataGrid(w.getSheet(0));
            }
            case DECK:
                return new SlideView(new PresentationModel(Presentation.read(data)));
            default:
                return new ArtPreview(NativeFormat.read(new ByteArrayInputStream(data)));
        }
    }

    /// A drawing on white, scaled to fit and centred: transparency is the page showing
    /// through, not the editor's checkerboard.
    static final class ArtPreview extends Component {
        private final ArtDocument doc;
        private Image cache;

        ArtPreview(ArtDocument doc) {
            this.doc = doc;
            setUIID("Container");
        }

        @Override
        protected Dimension calcPreferredSize() {
            return new Dimension((int) Math.max(1, doc.getWidth()), (int) Math.max(1, doc.getHeight()));
        }

        @Override
        public void paint(Graphics g) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            g.setColor(0xffffff);
            g.fillRect(getX(), getY(), w, h);
            if (cache == null || cache.getWidth() != w || cache.getHeight() != h) {
                double s = Math.min(w / Math.max(1.0, doc.getWidth()), h / Math.max(1.0, doc.getHeight()));
                double ox = (w - doc.getWidth() * s) / 2;
                double oy = (h - doc.getHeight() * s) / 2;
                Matrix m = new Matrix(s, 0, 0, s, ox, oy);
                Raster r = new ArtRenderer().render(doc, m, new int[]{0, 0, w, h});
                cache = Image.createImage(r.getPixels(), w, h);
            }
            g.drawImage(cache, getX(), getY());
            if (doc.getRoot().getChildren().isEmpty()) {
                // an empty drawing says how to start one, where a white box said nothing
                com.codename1.ui.Font f = com.codename1.ui.Font.isNativeFontSchemeSupported()
                        ? com.codename1.ui.Font.createTrueTypeFont("native:MainRegular")
                                .derive(com.codename1.ui.CN.convertToPixels(3f), com.codename1.ui.Font.STYLE_PLAIN)
                        : com.codename1.ui.Font.getDefaultFont();
                String t = "Double-click to draw";
                g.setFont(f);
                g.setColor(0x8a919e);
                g.drawString(t, getX() + (w - f.stringWidth(t)) / 2, getY() + (h - f.getHeight()) / 2);
            }
            g.setColor(0xd5d9e0);
            g.drawRect(getX(), getY(), w - 1, h - 1);
        }
    }
}
