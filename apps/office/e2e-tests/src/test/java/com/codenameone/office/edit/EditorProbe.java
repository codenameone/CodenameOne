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

import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import java.io.IOException;
import java.util.List;

/// What the end-to-end collaboration client reads and does inside an open editor: the
/// views and models the app's editors keep to themselves, and each model written out in
/// a form two replicas must agree on exactly. Called on the EDT.
public final class EditorProbe {
    private EditorProbe() {
    }

    /// The page of a document editor.
    public static DocumentView docView(PartEditor e) {
        return ((PartEditors.DocEditor) e).getView();
    }

    /// The workbook of a sheet editor.
    public static Workbook workbook(PartEditor e) {
        return ((PartEditors.SheetEditor) e).getWorkbook();
    }

    /// The model of a deck editor.
    public static PresentationModel deck(PartEditor e) {
        return ((PartEditors.DeckEditor) e).getModel();
    }

    /// The paragraph at `index` among the document's paragraphs.
    public static Paragraph paragraph(PartEditor e, int index) {
        int n = 0;
        for (Block b : docView(e).getModel().getDocument().blocks) {
            if (b instanceof Paragraph) {
                if (n == index) {
                    return (Paragraph) b;
                }
                n++;
            }
        }
        throw new IllegalArgumentException("no paragraph " + index);
    }

    /// Puts the caret at `offset` in paragraph `index`; -1 is its end.
    public static void caret(PartEditor e, int index, int offset) {
        Paragraph p = paragraph(e, index);
        int at = offset < 0 ? p.text.length() : Math.min(offset, p.text.length());
        docView(e).setCaret(new TextPosition(p.id, at));
    }

    /// Types one character at the caret, as a key press does.
    public static void type(PartEditor e, String ch) {
        docView(e).typeText(ch);
    }

    /// Deletes `[from, to)` of paragraph `index`, clamped to its length.
    public static void delete(PartEditor e, int index, int from, int to) {
        Paragraph p = paragraph(e, index);
        int len = p.text.length();
        docView(e).getModel().delete(new TextPosition(p.id, Math.min(from, len)),
                new TextPosition(p.id, Math.min(to, len)));
    }

    /// Types into a cell as the formula bar commits it.
    public static void cell(PartEditor e, int row, int column, String input) {
        workbook(e).getSheet(0).setCellInput(row, column, input);
    }

    /// Adds a slide at `index`.
    public static String addSlide(PartEditor e, int index) {
        return deck(e).addSlide(index);
    }

    /// Replaces the text of the first element of slide `index` that takes text; adds a
    /// slide-wide note when none does.
    public static void slideText(PartEditor e, int index, String text) throws IOException {
        PresentationModel m = deck(e);
        List<Block> blocks = Document.fromString(text, Document.Format.TEXT).blocks;
        for (SlideElement el : m.getSlide(index).elements) {
            if (m.setText(index, el.id, blocks)) {
                return;
            }
        }
        m.setNotes(index, blocks);
    }

    /// The model as text two replicas that converged write identically.
    public static String dump(PartEditor e) {
        StringBuilder b = new StringBuilder();
        if (e instanceof PartEditors.DocEditor) {
            for (Block k : docView(e).getModel().getDocument().blocks) {
                if (k instanceof Paragraph) {
                    Paragraph p = (Paragraph) k;
                    b.append("P ").append(p.id).append(' ').append(p.style).append(" |")
                            .append(p.text.plainText()).append("|\n");
                } else {
                    b.append("B ").append(k.id()).append(' ').append(k.getClass().getSimpleName()).append('\n');
                }
            }
        } else if (e instanceof PartEditors.SheetEditor) {
            Workbook w = workbook(e);
            for (int i = 0; i < w.getSheetCount(); i++) {
                Sheet s = w.getSheet(i);
                b.append("S ").append(s.getName()).append('\n');
                for (int r = 0; r < s.getRowCount(); r++) {
                    for (int c = 0; c < s.getColumnCount(); c++) {
                        String f = s.getCellFormula(r, c);
                        String t = s.getCellText(r, c);
                        if (f != null && f.length() > 0) {
                            b.append(r).append(',').append(c).append(" =").append(f).append(" -> ").append(t)
                                    .append('\n');
                        } else if (t != null && t.length() > 0) {
                            b.append(r).append(',').append(c).append(' ').append(t).append('\n');
                        }
                    }
                }
            }
        } else if (e instanceof PartEditors.DeckEditor) {
            PresentationModel m = deck(e);
            for (int i = 0; i < m.getSlideCount(); i++) {
                Slide s = m.getSlide(i);
                b.append("S ").append(s.id).append(' ').append(s.layout).append(s.hidden ? " hidden" : "")
                        .append('\n');
                for (SlideElement el : s.elements) {
                    b.append("  E ").append(el.id).append(" |").append(el.plainText()).append("|\n");
                }
                if (s.notes != null && !s.notes.isEmpty()) {
                    b.append("  N |").append(notesText(s.notes)).append("|\n");
                }
            }
        } else {
            b.append("unsupported ").append(e.getKind());
        }
        return b.toString();
    }

    private static String notesText(List<Block> notes) {
        StringBuilder b = new StringBuilder();
        for (Block k : notes) {
            if (k instanceof Paragraph) {
                b.append(((Paragraph) k).text);
            }
        }
        return b.toString();
    }
}
