/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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
import com.codename1.l10n.SimpleDateFormat;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.wordprocessing.Paragraph;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.VersionStore;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/// File > Get Info: what the open file is, where it is, and what is in it. The values
/// are worked out once, as label and value rows, and the panel shows them.
public final class FileInfo {
    /// The row naming the file.
    public static final String NAME = "Name";
    /// The row naming its kind.
    public static final String KIND = "Kind";
    /// The row with its full path.
    public static final String PATH = "Path";
    /// The row with its size on disk.
    public static final String SIZE = "Size";
    /// The row with when it was first saved.
    public static final String CREATED = "Created";
    /// The row with when it was last saved.
    public static final String MODIFIED = "Modified";
    /// The row naming the storage it is in.
    public static final String LOCATION = "Location";

    private final List<String[]> rows = new ArrayList<String[]>();
    private final String path;

    private FileInfo(String path) {
        this.path = path;
    }

    /// The information about an open file.
    ///
    /// #### Parameters
    ///
    /// - `file`: the file
    /// - `editor`: its editor, which holds the content as it is now
    /// - `path`: its path on the device, or null when it has none
    /// - `location`: the storage's name (This device, Google Drive, OneDrive)
    ///
    /// #### Returns
    ///
    /// the rows
    public static FileInfo of(OfficeFile file, PartEditor editor, String path, String location) {
        FileInfo info = new FileInfo(path);
        info.add(NAME, file.getTitle());
        info.add(KIND, editor.getKind().getLabel());
        info.add(PATH, path == null ? "Not saved on this device" : path);
        long size = -1;
        long modified = 0;
        if (path != null) {
            FileSystemStorage fs = FileSystemStorage.getInstance();
            if (fs.exists(path)) {
                size = fs.getLength(path);
                modified = fs.getLastModified(path);
            }
        }
        info.add(SIZE, size < 0 ? "Not saved yet" : size(size));
        long created = 0;
        for (VersionStore.Version v : file.getVersions()) {
            if (created == 0 || v.time < created) {
                created = v.time;
            }
        }
        if (created == 0) {
            created = modified;
        }
        info.add(CREATED, date(created));
        info.add(MODIFIED, date(modified));
        info.add(LOCATION, location);
        info.stats(editor);
        return info;
    }

    private void add(String label, String value) {
        rows.add(new String[]{label, value});
    }

    private void stats(PartEditor editor) {
        if (editor instanceof PartEditors.DocEditor) {
            PartEditors.DocEditor d = (PartEditors.DocEditor) editor;
            com.codename1.wordprocessing.Document doc = d.getModel().getDocument();
            int chars = 0;
            int noSpaces = 0;
            for (Paragraph p : DocWalk.paragraphs(doc)) {
                String t = p.text.plainText();
                chars += t.length();
                for (int i = 0; i < t.length(); i++) {
                    char ch = t.charAt(i);
                    if (ch > ' ' && ch != '\u00a0') {
                        noSpaces++;
                    }
                }
            }
            com.codename1.wordprocessing.DocumentView view = d.getView();
            int pages = view == null || view.getLayout() == null ? 1 : Math.max(1, view.getLayout().getPageCount());
            add("Pages", String.valueOf(pages));
            add("Words", String.valueOf(DocFormat.words(doc.blocks)));
            add("Characters", String.valueOf(chars));
            add("Characters (no spaces)", String.valueOf(noSpaces));
        } else if (editor instanceof PartEditors.DeckEditor) {
            add("Slides", String.valueOf(((PartEditors.DeckEditor) editor).getModel().getSlideCount()));
        } else if (editor instanceof PartEditors.SheetEditor) {
            Workbook w = ((PartEditors.SheetEditor) editor).getWorkbook();
            int cells = 0;
            for (int i = 0; i < w.getSheetCount(); i++) {
                Sheet s = w.getSheet(i);
                int rowCount = s.getUsedRowCount();
                int cols = s.getUsedColumnCount();
                for (int r = 0; r < rowCount; r++) {
                    for (int c = 0; c < cols; c++) {
                        if (s.getCellValue(r, c) != null || s.getCellFormula(r, c) != null) {
                            cells++;
                        }
                    }
                }
            }
            add("Sheets", String.valueOf(w.getSheetCount()));
            add("Cells", String.valueOf(cells));
        } else if (editor instanceof PartEditors.DrawingEditor) {
            com.codename1.art.ArtDocument art = ((PartEditors.DrawingEditor) editor).getModel().getDocument();
            add("Dimensions", Math.round(art.getWidth()) + " x " + Math.round(art.getHeight()) + " px");
        }
    }

    static String size(long bytes) {
        if (bytes < 1024) {
            return bytes + " bytes";
        }
        if (bytes < 1024L * 1024) {
            return tenths(bytes * 10 / 1024) + " KB";
        }
        return tenths(bytes * 10 / (1024L * 1024)) + " MB";
    }

    private static String tenths(long t) {
        return (t / 10) + "." + (t % 10);
    }

    private static String date(long time) {
        return time <= 0 ? "Unknown" : new SimpleDateFormat("MMM d, yyyy h:mm a").format(new Date(time));
    }

    /// The value of a row.
    ///
    /// #### Parameters
    ///
    /// - `label`: the row's label
    ///
    /// #### Returns
    ///
    /// its value, or null when there is no such row
    public String get(String label) {
        for (String[] r : rows) {
            if (r[0].equals(label)) {
                return r[1];
            }
        }
        return null;
    }

    /// Every row, in the order the panel shows them.
    ///
    /// #### Returns
    ///
    /// label and value pairs
    public List<String[]> getRows() {
        return new ArrayList<String[]>(rows);
    }

    /// Shows the panel.
    public void show() {
        Container grid = new Container(new GridLayout(rows.size(), 2));
        for (String[] r : rows) {
            Label l = new Label(r[0], "InfoLabel");
            Label v = new Label(r[1], "InfoValue");
            v.setName("info:" + r[0]);
            grid.add(l).add(v);
        }
        Container body = new Container(new BorderLayout());
        body.add(BorderLayout.CENTER, grid);
        final Dialog d = new Dialog("Get Info", new BorderLayout());
        if (path != null) {
            Button copy = new Button("Copy Path");
            copy.setName("info:copyPath");
            copy.addActionListener(e -> Display.getInstance().copyToClipboard(path));
            body.add(BorderLayout.SOUTH, BoxLayout.encloseX(copy));
        }
        Button close = new Button("Done");
        close.addActionListener(e -> d.dispose());
        d.add(BorderLayout.CENTER, body);
        d.add(BorderLayout.SOUTH, BoxLayout.encloseXRight(close));
        d.setDisposeWhenPointerOutOfBounds(true);
        d.show();
    }
}
