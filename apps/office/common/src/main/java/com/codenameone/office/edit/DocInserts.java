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

import com.codename1.io.FileSystemStorage;
import com.codename1.io.Util;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Image;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.Container;
import com.codename1.ui.Label;
import com.codename1.io.filechooser.FileTypeFilter;
import com.codename1.io.filechooser.OpenFileRequest;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.Table;
import com.codename1.wordprocessing.TextPosition;
import com.codename1.wordprocessing.TextStyle;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/// The ordinary things a document inserts at the caret: a picture from a file, a table,
/// a link, the date.
public final class DocInserts {
    /// The widest a picture is placed, in points: a text column of a Letter or A4 page.
    private static final float MAX_WIDTH = 450;

    private DocInserts() {
    }

    /// Asks for an image file and places it at the caret, scaled to fit the column.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    public static void image(final DocumentView view) {
        OpenFileRequest req = new OpenFileRequest().title("Insert image");
        req.addFilter(new FileTypeFilter("Images").extensions("png", "jpg", "jpeg", "gif"));
        Display.getInstance().showOpenDialog(req, r -> {
            if (r == null || r.isCancelled() || r.getPath() == null) {
                return;
            }
            try {
                placeImage(view, read(r.getPath()), r.getPath());
            } catch (IOException | RuntimeException e) {
                Dialog.show("Insert image", "That file could not be read as an image.", "OK", null);
            }
        });
    }

    static void placeImage(DocumentView view, byte[] data, String name) {
        Image img = Image.createImage(data, 0, data.length);
        float w = Math.max(1, img.getWidth());
        float h = Math.max(1, img.getHeight());
        if (w > MAX_WIDTH) {
            h = h * MAX_WIDTH / w;
            w = MAX_WIDTH;
        }
        DocumentModel m = view.getModel();
        TextPosition at = caret(view);
        TextPosition next = m.insertObject(at, new Picture(m.newId('i'), data, mime(name), w, h, null));
        view.setCaret(next);
    }

    /// Inserts an empty table of `rows` by `columns` after the caret's paragraph, with an
    /// empty paragraph after it to carry on typing in.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    ///
    /// - `rows`: the row count
    ///
    /// - `columns`: the column count
    public static void table(DocumentView view, int rows, int columns) {
        DocumentModel m = view.getModel();
        List<List<List<Block>>> cells = new ArrayList<List<List<Block>>>();
        for (int r = 0; r < rows; r++) {
            List<List<Block>> row = new ArrayList<List<Block>>();
            for (int c = 0; c < columns; c++) {
                List<Block> cell = new ArrayList<Block>();
                cell.add(new Paragraph(m.newId('p'), RichText.of("")));
                row.add(cell);
            }
            cells.add(row);
        }
        int index = blockIndex(m, caret(view).paragraphId) + 1;
        m.insertBlock(index, new Table(m.newId('t'), cells, null, 1));
        Paragraph after = new Paragraph(m.newId('p'), RichText.of(""));
        m.insertBlock(index + 1, after);
        view.setCaret(new TextPosition(after.id, 0));
    }

    /// Asks for the table's size and inserts it.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    public static void askTable(DocumentView view) {
        TextField rows = new TextField("3");
        rows.setConstraint(TextField.NUMERIC);
        TextField cols = new TextField("3");
        cols.setConstraint(TextField.NUMERIC);
        Container body = BoxLayout.encloseY(new Label("Rows"), rows, new Label("Columns"), cols);
        com.codename1.ui.Command ok = new com.codename1.ui.Command("Insert");
        if (Dialog.show("Insert table", body, ok, new com.codename1.ui.Command("Cancel")) == ok) { //NOPMD CompareObjectsWithEquals - the dialog answers with the command instance
            table(view, clamp(rows.getText(), 1, 50), clamp(cols.getText(), 1, 20));
        }
    }

    /// Links the selection to an address, or inserts the address as a link when nothing is
    /// selected.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    public static void link(DocumentView view) {
        TextField url = new TextField("https://");
        com.codename1.ui.Command ok = new com.codename1.ui.Command("Link");
        if (Dialog.show("Insert link", url, ok, new com.codename1.ui.Command("Cancel")) != ok) { //NOPMD CompareObjectsWithEquals - the dialog answers with the command instance
            return;
        }
        final String address = url.getText().trim();
        if (address.length() == 0) {
            return;
        }
        if (view.getSelection() != null) {
            view.formatSelection(s -> s.withLink(address).withUnderline(true).withColor(0x2f6bff));
            return;
        }
        TextStyle st = DocFormat.caretStyle(view).withLink(address).withUnderline(true).withColor(0x2f6bff);
        view.setCaret(view.getModel().insertText(caret(view), address, st));
    }

    /// Inserts today's date at the caret.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    public static void date(DocumentView view) {
        String text = new com.codename1.l10n.SimpleDateFormat("d MMMM yyyy").format(new Date());
        view.setCaret(view.getModel().insertText(caret(view), text, DocFormat.caretStyle(view)));
    }

    /// Asks for a text file and inserts its contents at the caret, one paragraph per line.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    public static void textFromFile(final DocumentView view) {
        OpenFileRequest req = new OpenFileRequest().title("Insert text from file");
        req.addFilter(new FileTypeFilter("Text").extensions("txt", "md", "csv"));
        Display.getInstance().showOpenDialog(req, r -> {
            if (r == null || r.isCancelled() || r.getPath() == null) {
                return;
            }
            try {
                insertText(view, new String(read(r.getPath()), "UTF-8"));
            } catch (IOException e) {
                Dialog.show("Insert text", "That file could not be read.", "OK", null);
            }
        });
    }

    /// Inserts `text` at the caret, splitting a paragraph at every line break.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    ///
    /// - `text`: the text
    public static void insertText(DocumentView view, String text) {
        DocumentModel m = view.getModel();
        TextStyle st = DocFormat.caretStyle(view);
        TextPosition at = caret(view);
        m.beginGroup();
        try {
            int start = 0;
            for (int i = 0; i <= text.length(); i++) {
                if (i == text.length() || text.charAt(i) == '\n') {
                    int end = i > start && text.charAt(i - 1) == '\r' ? i - 1 : i;
                    at = m.insertText(at, text.substring(start, end), st);
                    if (i < text.length()) {
                        at = m.splitParagraph(at);
                    }
                    start = i + 1;
                }
            }
        } finally {
            m.endGroup();
        }
        view.setCaret(at);
    }

    private static TextPosition caret(DocumentView view) {
        TextPosition[] sel = view.getSelection();
        if (sel != null) {
            return sel[0];
        }
        TextPosition c = view.getCaret();
        if (c != null) {
            return c;
        }
        DocumentModel m = view.getModel();
        for (int i = m.size() - 1; i >= 0; i--) {
            if (m.getBlock(i) instanceof Paragraph) {
                Paragraph p = (Paragraph) m.getBlock(i);
                return new TextPosition(p.id, p.text.length());
            }
        }
        throw new IllegalStateException("A document without a paragraph");
    }

    private static int blockIndex(DocumentModel m, String paragraphId) {
        for (int i = 0; i < m.size(); i++) {
            Block b = m.getBlock(i);
            if (b instanceof Paragraph && ((Paragraph) b).id.equals(paragraphId)) {
                return i;
            }
        }
        return m.size() - 1;
    }

    private static int clamp(String s, int lo, int hi) {
        try {
            return Math.max(lo, Math.min(hi, Integer.parseInt(s.trim())));
        } catch (NumberFormatException e) {
            return lo;
        }
    }

    private static String mime(String name) {
        String n = name == null ? "" : name;
        if (n.regionMatches(true, n.length() - 4, ".png", 0, 4)) {
            return "image/png";
        }
        if (n.regionMatches(true, n.length() - 4, ".gif", 0, 4)) {
            return "image/gif";
        }
        return "image/jpeg";
    }

    private static byte[] read(String path) throws IOException {
        InputStream in = FileSystemStorage.getInstance().openInputStream(path);
        try {
            return Util.readInputStream(in);
        } finally {
            in.close();
        }
    }
}
