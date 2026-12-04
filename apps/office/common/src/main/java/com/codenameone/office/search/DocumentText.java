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
package com.codenameone.office.search;

import com.codename1.art.ArtDocument;
import com.codename1.art.ArtNode;
import com.codename1.art.GroupNode;
import com.codename1.art.NativeFormat;
import com.codename1.art.TextNode;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.Slide;
import com.codename1.search.SearchDocument;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.TableDefinition;
import com.codename1.spreadsheet.Workbook;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Comment;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.Inline;
import com.codename1.wordprocessing.Note;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.Table;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;

/// Pulls the searchable text out of an Office file, by format, into a [SearchDocument]:
/// headings, paragraphs, tables, comments and footnotes of a document; sheet names, table
/// names and cell values of a workbook; titles, bodies and notes of slides; the text of a
/// drawing. Locations are what [LocalSearch] hands back when a hit is opened.
public final class DocumentText {
    /// Cells indexed per sheet at most, so one enormous sheet cannot stall a save.
    static final int MAX_CELLS = 50000;

    private DocumentText() {
    }

    /// Extracts a file's text.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file id in its storage
    /// - `file`: the file
    ///
    /// #### Returns
    ///
    /// the document to index
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the content cannot be read
    public static SearchDocument extract(String id, OfficeFile file) throws IOException {
        SearchDocument d = new SearchDocument(id, file.getTitle());
        // a password protected file stays on the device even when cloud AI is allowed
        d.setConfidential(file.getPassword() != null && file.getPassword().length() > 0);
        OfficeFile.Part root = file.getRoot();
        byte[] data = root.getData();
        PartKind kind = root.getKind();
        if (kind == PartKind.DOCUMENT) {
            document(d, Document.read(new ByteArrayInputStream(data), Document.Format.NATIVE));
        } else if (kind == PartKind.SHEET) {
            workbook(d, Workbook.read(new ByteArrayInputStream(data), Workbook.Format.XLSX));
        } else if (kind == PartKind.DECK) {
            presentation(d, Presentation.read(data));
        } else {
            drawing(d, NativeFormat.read(new ByteArrayInputStream(data)));
        }
        return d;
    }

    /// Adds a document's text.
    ///
    /// #### Parameters
    ///
    /// - `d`: the target
    /// - `doc`: the document
    public static void document(SearchDocument d, Document doc) {
        String[] heading = {""};
        blocks(d, doc.blocks, heading);
        for (Comment c : doc.comments) {
            d.add(SearchDocument.FIELD_COMMENT, "Comment" + (c.author == null ? "" : " by " + c.author), c.text);
        }
        String[] none = {""};
        blocks(d, doc.header, none);
        blocks(d, doc.footer, none);
    }

    private static void blocks(SearchDocument d, List<Block> list, String[] heading) {
        if (list == null) {
            return;
        }
        for (Block b : list) {
            if (b instanceof Paragraph) {
                Paragraph p = (Paragraph) b;
                String text = p.plainText();
                if (p.isHeading()) {
                    heading[0] = text;
                    d.add(SearchDocument.FIELD_HEADING, text, text);
                } else {
                    d.add(SearchDocument.FIELD_BODY, heading[0], text);
                }
                notes(d, p.text);
            } else if (b instanceof Table) {
                Table t = (Table) b;
                for (int r = 0; r < t.rows(); r++) {
                    for (int c = 0; c < t.columns(); c++) {
                        blocks(d, t.cell(r, c), heading);
                    }
                }
            }
        }
    }

    private static void notes(SearchDocument d, RichText text) {
        if (text == null) {
            return;
        }
        int n = text.length();
        for (int i = 0; i < n; i++) {
            Inline o = text.objectAt(i);
            if (o instanceof Note) {
                d.add(SearchDocument.FIELD_COMMENT, "Footnote", ((Note) o).plainText());
            }
        }
    }

    /// Adds a workbook's sheet names, table names and cell values.
    ///
    /// #### Parameters
    ///
    /// - `d`: the target
    /// - `wb`: the workbook
    public static void workbook(SearchDocument d, Workbook wb) {
        for (int s = 0; s < wb.getSheetCount(); s++) {
            Sheet sh = wb.getSheet(s);
            String name = sh.getName();
            d.add(SearchDocument.FIELD_NAME, name, name);
            for (TableDefinition t : sh.getTables()) {
                d.add(SearchDocument.FIELD_NAME, name, t.getName());
            }
            int rows = sh.getUsedRowCount();
            int cols = sh.getUsedColumnCount();
            int budget = MAX_CELLS;
            for (int r = 0; r < rows && budget > 0; r++) {
                for (int c = 0; c < cols && budget > 0; c++) {
                    String v = sh.getCellText(r, c);
                    if (v != null && v.length() > 0) {
                        d.add(SearchDocument.FIELD_CELL, name + "!" + column(c) + (r + 1), v);
                        budget--;
                    }
                }
            }
        }
    }

    static String column(int c) {
        StringBuilder sb = new StringBuilder();
        int n = c + 1;
        while (n > 0) {
            int m = (n - 1) % 26;
            sb.insert(0, (char) ('A' + m));
            n = (n - 1) / 26;
        }
        return sb.toString();
    }

    /// Adds every slide's title, body and notes.
    ///
    /// #### Parameters
    ///
    /// - `d`: the target
    /// - `p`: the presentation
    public static void presentation(SearchDocument d, Presentation p) {
        List<Slide> slides = p.getSlides();
        for (int i = 0; i < slides.size(); i++) {
            Slide s = slides.get(i);
            String where = "Slide " + (i + 1);
            d.add(SearchDocument.FIELD_SLIDE_TITLE, where, s.title());
            d.add(SearchDocument.FIELD_BODY, where, s.plainText());
            if (s.notes != null) {
                StringBuilder sb = new StringBuilder();
                for (Block b : s.notes) {
                    if (b instanceof Paragraph) {
                        sb.append(((Paragraph) b).plainText()).append('\n');
                    }
                }
                d.add(SearchDocument.FIELD_COMMENT, where + " notes", sb.toString());
            }
        }
    }

    /// Adds the text of every text node of a drawing.
    ///
    /// #### Parameters
    ///
    /// - `d`: the target
    /// - `art`: the drawing
    public static void drawing(SearchDocument d, ArtDocument art) {
        nodes(d, art.getRoot());
    }

    private static void nodes(SearchDocument d, ArtNode n) {
        if (n instanceof TextNode) {
            d.add(SearchDocument.FIELD_BODY, "Drawing", ((TextNode) n).getText());
        } else if (n instanceof GroupNode) {
            for (ArtNode c : ((GroupNode) n).getChildren()) {
                nodes(d, c);
            }
        }
    }
}
