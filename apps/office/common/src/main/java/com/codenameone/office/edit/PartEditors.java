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

import com.codenameone.office.commands.Ask;

import com.codename1.art.ArtEditor;
import com.codename1.collab.CollabDocument;
import com.codename1.collab.SharedText;
import com.codename1.collab.OpId;
import com.codename1.art.ArtModel;
import com.codename1.art.NativeFormat;
import com.codename1.presentation.GroupElement;
import com.codename1.presentation.PictureElement;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import java.util.ArrayList;
import java.util.List;
import com.codename1.presentation.EmbeddedPartElement;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.SlideView;
import com.codename1.spreadsheet.FormulaBar;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.SheetLayoutListener;
import com.codename1.spreadsheet.Workbook;
import com.codename1.spreadsheet.WorkbookHistory;
import com.codename1.spreadsheet.WorkbookListener;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.plaf.Border;
import com.codename1.ui.table.DataGrid;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.MarkupProfile;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.sync.DeckSync;
import com.codenameone.office.sync.DocSync;
import com.codenameone.office.sync.DrawingSync;
import com.codenameone.office.sync.PartSync;
import com.codenameone.office.sync.SheetSync;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/// Opens a part's bytes in the core editor for its kind.
public final class PartEditors {
    /// The bytes a read workbook holds per cell it counts, measured: a 50,000 row by 30
    /// column xlsx with formulas counts 4.05 million cells and holds 381 MB once read.
    static final long BYTES_PER_COUNTED_CELL = 100;

    /// How many cells a spreadsheet may count when it is read on a heap of `maxMemory`
    /// bytes: what fits in two fifths of it, and never fewer than core's own default. Core
    /// keeps one million for every application; an office app is where large workbooks are
    /// opened, so it sizes the limit to the memory there is instead of refusing them.
    ///
    /// #### Parameters
    ///
    /// - `maxMemory`: the most the heap may grow to, in bytes
    ///
    /// #### Returns
    ///
    /// the limit
    public static long cellLimitFor(long maxMemory) {
        long fits = maxMemory / 5 * 2 / BYTES_PER_COUNTED_CELL;
        return Math.max(1000000L, fits);
    }

    /// Sizes the spreadsheet cell limit to this device's heap; see [#cellLimitFor(long)].
    public static void sizeCellLimit() {
        Workbook.setCellLimit(cellLimitFor(Runtime.getRuntime().maxMemory()));
    }

    /// The sheets in a spreadsheet editor's workbook.
    ///
    /// #### Parameters
    ///
    /// - `editor`: any editor
    ///
    /// #### Returns
    ///
    /// the count, or -1 for an editor that is not a spreadsheet
    public static int sheetCount(PartEditor editor) {
        return editor instanceof SheetEditor ? ((SheetEditor) editor).getWorkbook().getSheetCount() : -1;
    }

    static String json(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '"' || ch == '\\') {
                sb.append('\\').append(ch);
            } else if (ch >= 0x20) {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    private PartEditors() {
    }

    /// The page and source panes of a Markdown or AsciiDoc document.
    ///
    /// #### Parameters
    ///
    /// - `editor`: any editor
    ///
    /// #### Returns
    ///
    /// the panes, or null when `editor` is not a markup document
    public static MarkupPane markupPane(PartEditor editor) {
        return editor instanceof DocEditor ? ((DocEditor) editor).getPane() : null;
    }

    /// The markup format a file extension names.
    ///
    /// #### Parameters
    ///
    /// - `ext`: "md", "adoc", "tex" or another extension, or null
    ///
    /// #### Returns
    ///
    /// `Document.Format.MARKDOWN`, `Document.Format.ASCIIDOC`, `Document.Format.TEX`, or null
    public static Document.Format markupFormat(String ext) {
        if (ext == null) {
            return null;
        }
        if ("md".equalsIgnoreCase(ext) || "markdown".equalsIgnoreCase(ext)) {
            return Document.Format.MARKDOWN;
        }
        if ("adoc".equalsIgnoreCase(ext) || "asciidoc".equalsIgnoreCase(ext) || "asc".equalsIgnoreCase(ext)) {
            return Document.Format.ASCIIDOC;
        }
        if ("tex".equalsIgnoreCase(ext) || "latex".equalsIgnoreCase(ext) || "ltx".equalsIgnoreCase(ext)) {
            return Document.Format.TEX;
        }
        return null;
    }

    /// An editor for a part.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the part's kind
    ///
    /// - `data`: its native content
    ///
    /// #### Returns
    ///
    /// the editor
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the content cannot be read
    public static PartEditor open(PartKind kind, byte[] data) throws IOException {
        return open(kind, data, null);
    }

    /// An editor for a part, restricted to a markup format when `markup` names one.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the part's kind
    ///
    /// - `data`: its content: native, or the markup source for a markup document
    ///
    /// - `markup`: "md", "adoc" or null
    ///
    /// #### Returns
    ///
    /// the editor
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the content cannot be read
    public static PartEditor open(PartKind kind, byte[] data, String markup) throws IOException {
        return open(kind, data, markup, null);
    }

    /// An editor for a part, a LaTeX one resolving its citations against `bib`.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the part's kind
    ///
    /// - `data`: its content
    ///
    /// - `markup`: "md", "adoc", "tex" or null
    ///
    /// - `bib`: the BibTeX database beside a LaTeX document, or null
    ///
    /// #### Returns
    ///
    /// the editor
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the content cannot be read
    public static PartEditor open(PartKind kind, byte[] data, String markup, String bib) throws IOException {
        Document.Format mf = markupFormat(markup);
        if (kind == PartKind.DOCUMENT && mf == Document.Format.TEX && bib != null) {
            DocEditor ed = new DocEditor(Document.fromTex(new String(data, "UTF-8"), bib, null), mf);
            ed.setBib(bib);
            return ed;
        }
        if (kind == PartKind.DOCUMENT && mf != null) {
            // the source itself is the part: every block remembers the text it was read
            // from, so a save rewrites only what was edited and a git diff stays small
            return new DocEditor(Document.fromString(new String(data, "UTF-8"), mf), mf);
        }
        switch (kind) {
            case DOCUMENT:
                return new DocEditor(Document.read(new ByteArrayInputStream(data),
                        Document.Format.NATIVE), null);
            case SHEET:
                return new SheetEditor(Workbook.read(new ByteArrayInputStream(data),
                        Workbook.Format.XLSX));
            case DECK:
                return new DeckEditor(Presentation.read(data));
            default:
                return new DrawingEditor(NativeFormat.read(new ByteArrayInputStream(data)));
        }
    }

    /// The word processor.
    /// A picture of a part's content alone, `width` by `height`, for the home
    /// screen's file cards: the top of a document's first page, the first slide,
    /// the drawing, or the top left of a sheet. Pages, slides and drawings are
    /// painted from the model, so the picture is the same whatever the theme,
    /// the inverted-editing setting or where the editor is scrolled; a sheet is
    /// its grid as shown, which is all theme and never inverted.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the part's editor
    ///
    /// - `width`: the picture's width in pixels
    ///
    /// - `height`: the picture's height in pixels
    ///
    /// #### Returns
    ///
    /// the picture, or null when there is nothing to draw yet
    public static com.codename1.ui.Image thumbnail(PartEditor editor, int width, int height) {
        com.codename1.ui.Image out = com.codename1.ui.Image.createImage(width, height, 0xffffffff);
        com.codename1.ui.Graphics g = out.getGraphics();
        g.setAntiAliased(true);
        g.setAntiAliasedText(true);
        if (editor instanceof DocEditor) {
            com.codename1.wordprocessing.DocumentLayout layout = new com.codename1.wordprocessing.DocumentLayout(
                    ((DocEditor) editor).getModel().getDocument(), new com.codename1.wordprocessing.ScreenMeasurer());
            if (layout.getPageCount() == 0) {
                return out;
            }
            com.codename1.wordprocessing.LayoutPage page = layout.getPage(0);
            new com.codename1.wordprocessing.LayoutPainter(layout.getMeasurer())
                    .paint(g, page.getItems(), 0, 0, width / page.getWidth());
            return out;
        }
        if (editor instanceof DeckEditor) {
            Presentation deck = ((DeckEditor) editor).getModel().getPresentation();
            if (deck.getSlides().isEmpty()) {
                return out;
            }
            // the slide fills the width; a wider slide than the card is centred on it
            com.codename1.ui.Image slide = new com.codename1.presentation.SlideRenderer()
                    .toImage(deck, deck.getSlides().get(0), width);
            g.drawImage(slide, 0, (height - slide.getHeight()) / 2);
            return out;
        }
        if (editor instanceof DrawingEditor) {
            com.codename1.art.ArtDocument art = ((DrawingEditor) editor).getModel().getDocument();
            if (art.getWidth() <= 0 || art.getHeight() <= 0) {
                return out;
            }
            double scale = Math.min(width / art.getWidth(), height / art.getHeight());
            com.codename1.ui.Image pic = com.codename1.art.ArtRenderer.toImage(art, scale);
            g.drawImage(pic, (width - pic.getWidth()) / 2, (height - pic.getHeight()) / 2);
            return out;
        }
        Component c = editor instanceof SheetEditor ? ((SheetEditor) editor).grid : editor.getComponent();
        if (c.getWidth() <= 0 || c.getHeight() <= 0) {
            return null;
        }
        com.codename1.ui.Image whole = c.toImage();
        if (whole == null) {
            return null;
        }
        // the top left at its shown size: scaling down is nearest neighbour and drops
        // the one-pixel grid lines
        int w = Math.min(Math.min(whole.getWidth(), width), whole.getHeight() * width / height);
        int h = w * height / width;
        if (w == width) {
            return whole.subImage(0, 0, w, h, true);
        }
        return whole.subImage(0, 0, w, h, true).scaled(width, height);
    }

    /// Tells a Docs editor which file it shows and how the app opens another one: relative
    /// sub-document links resolve against `path`, and opening one goes through `opener`, the
    /// app's File > Open. Other editors ignore it.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the editor
    /// - `path`: the open document's path, or null when it has none on the device
    /// - `opener`: opens a path in a new tab, answering null or why it could not
    public static void bindDocumentFile(PartEditor editor, String path,
            java.util.function.Function<String, String> opener) {
        if (editor instanceof DocEditor) {
            DocumentView v = ((DocEditor) editor).getView();
            v.putClientProperty(DocSubDocuments.PATH, path);
            v.putClientProperty(DocSubDocuments.OPENER, opener);
        }
    }

    static final class DocEditor implements PartEditor {
        private final DocumentModel model;
        // a plain view, not a DocumentEditor: an embedded part is shown as its picture and
        // edited in a window of its own. Live components laid over the page took every
        // click meant for the page and could not be used as editors in a box that size.
        private final HistoryDocumentView view;
        private final Document.Format markup;
        private final MarkupPane pane;
        private String bib;

        DocEditor(Document doc, Document.Format markup) {
            model = new DocumentModel(doc);
            view = new HistoryDocumentView(model);
            this.markup = markup;
            if (markup != null) {
                // formatting the format cannot write is refused as it is made, so what
                // is on the page is always what the file will say
                model.setBlockFilter(MarkupProfile.forFormat(markup));
                pane = new MarkupPane(model, view, markup);
            } else {
                pane = null;
            }
        }

        /// The markup format this document is restricted to, or null.
        Document.Format getMarkup() {
            return markup;
        }

        /// The BibTeX database to write beside the document when it is saved, or null when
        /// it was opened without one or no source changed (the file then stays untouched).
        String changedBib() {
            if (bib == null) {
                return null;
            }
            String now = model.getDocument().toBib(bib);
            return now.equals(bib) ? null : now;
        }

        /// Records the BibTeX database the document now stands on: the one it was opened
        /// with, or the one a save just wrote, which the source pane reparses against.
        void setBib(String value) {
            bib = value;
            if (pane != null) {
                pane.setBib(value);
            }
        }

        /// The page/source panes of a markup document, or null.
        MarkupPane getPane() {
            return pane;
        }

        /// What the restricted format can hold, or null for a full document.
        MarkupProfile getProfile() {
            return markup == null ? null : MarkupProfile.forFormat(markup);
        }

        DocumentModel getModel() {
            return model;
        }

        DocumentView getView() {
            return view;
        }

        @Override
        public PartSync collaborate(CollabDocument doc, String prefix) {
            DocSync sync = new DocSync(model, doc, prefix);
            sync.setCaret(new DocSync.Caret() {
                @Override
                public TextPosition anchor() {
                    TextPosition[] sel = view.getSelection();
                    TextPosition c = view.getCaret();
                    if (sel == null) {
                        return c;
                    }
                    return sel[0].equals(c) ? sel[1] : sel[0];
                }

                @Override
                public TextPosition caret() {
                    return view.getCaret();
                }

                @Override
                public void select(TextPosition anchor, TextPosition caret) {
                    // a collaborator's edit moves the caret, never the page under the reader
                    int x = view.getOffsetX();
                    int y = view.getOffsetY();
                    view.setSelection(anchor, caret);
                    view.scrollTo(x, y);
                }
            });
            return sync;
        }

        @Override
        public Presence presence(final CollabDocument doc, final String prefix) {
            final Presence p = new DocPresence(view, doc, prefix);
            view.addCaretListener(e -> p.localChanged());
            return p;
        }


        @Override
        public void addEditListener(final Runnable r) {
            model.addDocumentListener((m, before, after) -> r.run());
        }

        @Override
        public void setViewOnly(boolean value) {
            view.setEditable(!value);
        }

        @Override
        public PartKind getKind() {
            return PartKind.DOCUMENT;
        }

        @Override
        public Component getComponent() {
            return pane != null ? pane : view;
        }

        @Override
        public boolean reveal(String field, String location, String text) {
            Paragraph p = com.codenameone.office.search.SearchJump.paragraph(model.getDocument(), text);
            if (p == null) {
                return false;
            }
            view.setCaret(new TextPosition(p.id, Math.max(0, p.plainText().indexOf(text))));
            view.revealCaret();
            return true;
        }

        @Override
        public int getEditState() {
            return model.getEditState();
        }

        @Override
        public boolean undo() {
            return model.undo();
        }

        @Override
        public boolean redo() {
            return model.redo();
        }

        @Override
        public void setHistoryActions(Runnable undo, Runnable redo) {
            view.setHistoryActions(undo, redo);
        }

        @Override
        public byte[] save() throws IOException {
            if (pane != null) {
                pane.flush();
                return model.getDocument().toString(markup).getBytes("UTF-8");
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            model.getDocument().write(out, Document.Format.NATIVE);
            return out.toByteArray();
        }

        @Override
        public boolean embed(PartKind kind) {
            if (markup != null) {
                return false;
            }
            TextPosition at = view.getCaret();
            if (at == null) {
                // never focused: insert at the start of the first paragraph
                for (Block b : model.getDocument().blocks) {
                    if (b instanceof Paragraph) {
                        at = new TextPosition(((Paragraph) b).id, 0);
                        break;
                    }
                }
            }
            if (at == null) {
                return false;
            }
            model.insertObject(at, Embeds.newDocumentEmbed(kind, 360, 240));
            return true;
        }
    }

    /// The spreadsheet: the first sheet in a grid under a formula bar.
    private static final class DocPresence extends Presence {
        private final DocumentView view;
        private final CollabDocument doc;
        private final String prefix;

        DocPresence(DocumentView view, CollabDocument doc, String prefix) {
            this.view = view;
            this.doc = doc;
            this.prefix = prefix;
        }

        @Override
        public String local() {
            TextPosition c = view.getCaret();
            String part = c == null ? null : prefix + "t/" + c.paragraphId;
            if (part == null || !doc.has(part)) {
                return "";
            }
            SharedText t = doc.getText(part);
            int at = Math.min(c.offset, t.size());
            // the character before the caret: the caret stays right after it
            // whatever is typed around it; nothing before it is the start
            String anchor = at == 0 ? "" : t.idAt(at - 1).toString();
            return "\"part\":\"" + json(part) + "\",\"anchor\":\"" + json(anchor) + "\"";
        }

        @Override
        protected int[] rect(Presence.Remote r) {
            String part = r.get("part");
            String anchor = r.get("anchor");
            if (part == null || anchor == null || !part.startsWith(prefix + "t/") || !doc.has(part)) {
                return Presence.NOWHERE;
            }
            SharedText t = doc.getText(part);
            int offset = 0;
            if (anchor.length() > 0) {
                OpId id = OpId.parse(anchor);
                int i = id == null ? -1 : t.indexOf(id);
                if (i < 0) {
                    return Presence.NOWHERE;
                }
                // a deleted anchor answers the next visible character: the caret
                // goes before it; a live one, after it
                offset = i < t.size() && t.idAt(i).equals(id) ? i + 1 : i;
            }
            int[] at = view.rectForPosition(new TextPosition(part.substring(prefix.length() + 2), offset));
            return at == null ? Presence.NOWHERE : at;
        }

        @Override
        protected Component surface() {
            return view;
        }
    }

    /// Any edit of a workbook's cells or rows, as one call.
    // a width or a merge changed: either is an edit of the file
    private static final class LayoutEdits implements SheetLayoutListener {
        private final Runnable r;

        LayoutEdits(Runnable r) {
            this.r = r;
        }

        @Override
        public void columnWidthChanged(Sheet sheet, int column) {
            r.run();
        }

        @Override
        public void mergesChanged(Sheet sheet) {
            r.run();
        }

        @Override
        public void sheetsChanged(Workbook workbook) {
            r.run();
        }

        @Override
        public void visibilityChanged(Sheet sheet) {
            r.run();
        }
    }

    private static final class EditsOf implements WorkbookListener {
        private final Runnable r;

        EditsOf(Runnable r) {
            this.r = r;
        }

        @Override
        public void cellEdited(Sheet sheet, int row, int column) {
            r.run();
        }

        @Override
        public void structureChanged(Sheet sheet, boolean rows, int at, int delta) {
            r.run();
        }
    }

    private static final class TabsFollow implements SheetLayoutListener {
        private final SheetEditor editor;

        TabsFollow(SheetEditor editor) {
            this.editor = editor;
        }

        @Override
        public void columnWidthChanged(Sheet sheet, int column) {
        }

        @Override
        public void mergesChanged(Sheet sheet) {
        }

        @Override
        public void sheetsChanged(Workbook workbook) {
            editor.sheetsChanged();
        }

        @Override
        public void visibilityChanged(Sheet sheet) {
            // the grid shows hidden rows and columns itself
        }
    }

    static final class SheetEditor implements PartEditor {
        private static final int MINIMUM_ROWS = 100;
        private static final int MINIMUM_COLUMNS = 26;
        private final Workbook workbook;
        private final Container root = new Container(new BorderLayout());
        private final ChartGrid grid;
        // the workbook's sheets, one tab each, shown under the grid when there is more than one
        private final Container tabs = new Container(new com.codename1.ui.layouts.FlowLayout());
        private int lastIndex;

        SheetEditor(Workbook workbook) {
            this.workbook = workbook;
            if (workbook.getSheetCount() == 0) {
                workbook.addSheet("Sheet1");
            }
            // the history records only once it exists, so create it before any edit
            workbook.getHistory();
            Sheet sheet = workbook.getSheet(0);
            // a new sheet holds no cells; show a page of empty ones to start typing in
            sheet.setMinimumSize(MINIMUM_ROWS, MINIMUM_COLUMNS);
            grid = new ChartGrid(sheet);
            // what a screen reader calls the grid; its cells are drawn, not components
            grid.setAccessibilityText("Sheet cells");
            // a spreadsheet's frame: numbered rows over the sheet's own columns
            grid.setRowNumbersVisible(true);
            // long text reads on over the empty cells beside it, as in any spreadsheet
            grid.setTextOverflow(true);
            // it opens on A1, as a spreadsheet does: with no cell selected the first keys typed
            // went nowhere until a click (DataGrid refused a cell selected before its first
            // layout)
            if (grid.getRowCount() > 0) {
                grid.setSelectedCell(0, 0);
            }
            root.add(BorderLayout.NORTH, new FormulaBar(sheet, grid));
            root.add(BorderLayout.CENTER, grid);
            tabs.setUIID("Segmented");
            tabs.setScrollableX(true);
            buildTabs();
            workbook.addLayoutListener(new TabsFollow(this));
            // the tabs are the sheet's own chrome, as its row and column headers are, so they
            // grow and shrink with the sheet's zoom; the toolbar and inspector do not
            grid.addZoomListener(e -> {
                buildTabs();
                root.revalidate();
            });
        }

        // the sheets were added, removed, renamed or moved: the tabs say so, and a grid whose
        // sheet is gone shows its neighbour
        void sheetsChanged() {
            boolean shown = false;
            for (int i = 0; i < workbook.getSheetCount(); i++) {
                if (workbook.getSheet(i) == grid.getSheet()) { //NOPMD CompareObjectsWithEquals - identity
                    shown = true;
                    break;
                }
            }
            if (shown) {
                buildTabs();
                root.revalidate();
            } else if (workbook.getSheetCount() > 0) {
                showSheet(Math.min(lastIndex, workbook.getSheetCount() - 1));
            }
        }

        /// Shows a sheet of the workbook, as its tab does.
        void showSheet(int index) {
            if (index < 0 || index >= workbook.getSheetCount()) {
                return;
            }
            Sheet s = workbook.getSheet(index);
            if (s.getRowCount() < MINIMUM_ROWS || s.getColumnCount() < MINIMUM_COLUMNS) {
                s.setMinimumSize(MINIMUM_ROWS, MINIMUM_COLUMNS);
            }
            // a cell still being typed in is entered in the sheet it was typed in, as a sheet
            // tab does in any spreadsheet: left open, its text turned up in the next sheet, or
            // took that sheet's first key
            com.codename1.ui.Form form = grid.getComponentForm();
            Component focus = form == null ? null : form.getFocused();
            // the keyboard was in this editor (an edit's field sits in a layer of the form, not
            // under the root); a field elsewhere, the assistant's, keeps it
            boolean keys = form != null && (focus == null || grid.isEditing() || root.contains(focus));
            if (grid.isEditing()) {
                grid.commitEdit();
            }
            grid.setSheet(s);
            // an entry a data validation rule refuses is not written; say why
            s.setValidationListener((sheet, row, column, message) -> Ask.tell("Not allowed here", message));
            // the bar reads one sheet; a new one for the sheet shown
            root.replace(((BorderLayout) root.getLayout()).getNorth(), new FormulaBar(s, grid), null);
            buildTabs();
            root.revalidate();
            // the next keys go to the new sheet's first cell; with the edit's field gone nothing
            // had the keyboard, and the next key only opened an edit, without its letter
            if (keys) {
                grid.requestFocus();
            }
        }

        /// The formula bar over the sheet shown.
        ///
        /// #### Returns
        ///
        /// the bar, or null before the editor is built
        FormulaBar getFormulaBar() {
            Object north = ((BorderLayout) root.getLayout()).getNorth();
            return north instanceof FormulaBar ? (FormulaBar) north : null;
        }

        /// The index of the sheet shown.
        int getSheetIndex() {
            for (int i = 0; i < workbook.getSheetCount(); i++) {
                if (workbook.getSheet(i) == grid.getSheet()) { //NOPMD CompareObjectsWithEquals - identity
                    return i;
                }
            }
            return 0;
        }

        private void buildTabs() {
            tabs.removeAll();
            int shown = getSheetIndex();
            lastIndex = shown;
            for (int i = 0; i < workbook.getSheetCount(); i++) {
                final int index = i;
                com.codename1.ui.Button b = new com.codename1.ui.Button(workbook.getSheet(i).getName(),
                        i == shown ? "SegmentSelected" : "Segment");
                b.addActionListener(e -> showSheet(index));
                Sheet tab = workbook.getSheet(i);
                if (tab.getTabColor() >= 0) {
                    // the tab's own color, as a band under its name
                    b.getAllStyles().setBorder(Border.createUnderlineBorder(0.8f, tab.getTabColor()));
                }
                float zoom = grid.getZoom();
                if (tab.isProtected()) {
                    b.setMaterialIcon(FontImage.MATERIAL_LOCK, 2.6f * zoom);
                }
                zoomTab(b, zoom);
                tabs.add(b);
            }
            if (workbook.getSheetCount() > 1) {
                if (tabs.getParent() == null) {
                    root.add(BorderLayout.SOUTH, tabs);
                }
            } else if (tabs.getParent() != null) {
                root.removeComponent(tabs);
            }
        }

        // a tab's name at the sheet's zoom; a bitmap font cannot scale and stays as it is
        private static void zoomTab(com.codename1.ui.Button b, float zoom) {
            if (Math.abs(zoom - 1f) < 0.01f) {
                return;
            }
            com.codename1.ui.Font f = b.getUnselectedStyle().getFont();
            if (f == null || !f.isTTFNativeFont()) {
                return;
            }
            b.getAllStyles().setFont(f.derive(f.getPixelSize() * zoom, f.getStyle()));
        }

        /// The sheet tabs under the grid, empty while the workbook has one sheet.
        Container getTabs() {
            return tabs;
        }

        Workbook getWorkbook() {
            return workbook;
        }

        DataGrid getGrid() {
            return grid;
        }

        @Override
        public PartSync collaborate(CollabDocument doc, String prefix) {
            return new SheetSync(workbook, doc, prefix);
        }

        @Override
        public Presence presence(CollabDocument doc, String prefix) {
            final Presence p = new SheetPresence(grid);
            grid.addSelectionListener((was, now) -> p.localChanged());
            grid.addPointerReleasedListener(e -> p.localChanged());
            return p;
        }

        @Override
        public void addEditListener(final Runnable r) {
            workbook.addWorkbookListener(new EditsOf(r));
            workbook.addChartListener(sheet -> r.run());
            workbook.addLayoutListener(new LayoutEdits(r));
        }

        @Override
        public void setViewOnly(boolean value) {
            // every sheet: the tabs switch between them, and the grid asks the one it shows
            if (grid.isEditing()) {
                grid.commitEdit();
            }
            for (int i = 0; i < workbook.getSheetCount(); i++) {
                workbook.getSheet(i).setEditable(!value);
            }
        }

        @Override
        public PartKind getKind() {
            return PartKind.SHEET;
        }

        @Override
        public Component getComponent() {
            return root;
        }

        @Override
        public boolean reveal(String field, String location, String text) {
            String name = com.codenameone.office.search.SearchJump.sheet(location);
            int[] rc = com.codenameone.office.search.SearchJump.cell(location);
            for (int i = 0; name != null && i < workbook.getSheetCount(); i++) {
                if (name.equals(workbook.getSheet(i).getName())) {
                    showSheet(i);
                    grid.selectCells(rc[0], rc[1], rc[0], rc[1]);
                    grid.scrollToCell(rc[0], rc[1]);
                    return true;
                }
            }
            return false;
        }

        @Override
        public int getEditState() {
            return workbook.getHistory().getEditState();
        }

        @Override
        public boolean undo() {
            WorkbookHistory h = workbook.getHistory();
            if (!h.canUndo()) {
                return false;
            }
            h.undo();
            return true;
        }

        @Override
        public boolean redo() {
            WorkbookHistory h = workbook.getHistory();
            if (!h.canRedo()) {
                return false;
            }
            h.redo();
            return true;
        }

        @Override
        public byte[] save() throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out, Workbook.Format.XLSX);
            return out.toByteArray();
        }

        @Override
        public boolean embed(PartKind kind) {
            if (kind == PartKind.SHEET) {
                // a sheet in a sheet is a second sheet tab, not a part
                return false;
            }
            return SheetPictures.embed(grid, kind);
        }
    }

    // decks opened from a file with their clips left in it, until their editor is made; the
    // file's part data is then a copy without the clips, for search, previews and thumbnails
    private static final java.util.Map<com.codenameone.office.model.OfficeFile, Presentation> LAZY_DECKS =
            new java.util.HashMap<com.codenameone.office.model.OfficeFile, Presentation>();

    /// Hands the editor a deck read from a file, whose clips stay in that file.
    ///
    /// #### Parameters
    ///
    /// - `file`: the open file
    /// - `deck`: the deck as read from its path
    public static void attachDeck(com.codenameone.office.model.OfficeFile file, Presentation deck) {
        LAZY_DECKS.put(file, deck);
    }

    /// The editor of a file's root part, from the deck [#attachDeck] gave it when there is
    /// one, else from the part's bytes.
    ///
    /// #### Parameters
    ///
    /// - `file`: the file
    ///
    /// #### Returns
    ///
    /// the editor
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the content cannot be read
    public static PartEditor open(com.codenameone.office.model.OfficeFile file) throws IOException {
        Presentation lazy = LAZY_DECKS.remove(file);
        if (lazy != null) {
            return new DeckEditor(lazy);
        }
        return open(file.getRoot().getKind(), file.getRoot().getData(), file.getMarkup(), file.getBib());
    }

    /// Whether an editor's deck plays a clip or narration from the file it was opened from.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the editor
    ///
    /// #### Returns
    ///
    /// true for such a deck
    public static boolean streamsClips(PartEditor editor) {
        return editor instanceof DeckEditor && ((DeckEditor) editor).streamsClips();
    }

    /// A copy of a deck without the clips it streams from a file: what the native bytes of
    /// search, previews, thumbnails and versions hold, so none of them reads a clip.
    ///
    /// #### Parameters
    ///
    /// - `deck`: the deck
    ///
    /// #### Returns
    ///
    /// the copy, or the deck itself when it streams nothing
    public static Presentation withoutStreamedClips(Presentation deck) {
        if (!deck.hasStreamedClips()) {
            return deck;
        }
        List<Slide> out = new ArrayList<Slide>();
        for (Slide s : deck.getSlides()) {
            out.add(s.withElements(stripClips(s.elements)));
        }
        // the native writer keeps a narration's audio, which would read it from the file too
        return deck.withSlides(out).withoutRecording();
    }

    private static List<SlideElement> stripClips(List<SlideElement> in) {
        List<SlideElement> out = new ArrayList<SlideElement>();
        for (SlideElement e : in) {
            if (e instanceof PictureElement && ((PictureElement) e).media != null
                    && ((PictureElement) e).media.isStreamed()) {
                out.add(((PictureElement) e).withMedia(null));
            } else if (e instanceof GroupElement) {
                out.add(((GroupElement) e).withChildren(stripClips(((GroupElement) e).children)));
            } else {
                out.add(e);
            }
        }
        return out;
    }

    /// The presentation editor.
    static final class DeckEditor implements PartEditor {
        private final PresentationModel model;
        private final SlideView view;

        DeckEditor(Presentation deck) {
            model = new PresentationModel(deck);
            view = new SlideView(model);
        }

        @Override
        public boolean reveal(String field, String location, String text) {
            int i = com.codenameone.office.search.SearchJump.slide(location);
            if (i < 0 || i >= model.getPresentation().getSlides().size()) {
                return false;
            }
            view.setSlideIndex(i);
            return true;
        }

        PresentationModel getModel() {
            return model;
        }

        SlideView getView() {
            return view;
        }

        @Override
        public PartSync collaborate(CollabDocument doc, String prefix) {
            return new DeckSync(model, doc, prefix);
        }

        @Override
        public void addEditListener(final Runnable r) {
            model.addPresentationListener((m, before, after) -> r.run());
        }

        @Override
        public void setViewOnly(boolean value) {
            // the slide canvas moves, resizes and types into elements, and the sorter drags
            // slides: a viewer keeps the thumbnails, which only go to a slide
            if (value) {
                view.setSorterShown(false);
            }
            // never a cast that could fail: ParparVM does not check one
            if (!(view.getLayout() instanceof BorderLayout)) {
                return;
            }
            BorderLayout bl = (BorderLayout) view.getLayout();
            Component canvas = bl.getCenter();
            if (canvas != null) {
                canvas.setEnabled(!value);
            }
            Component notes = bl.getSouth();
            if (notes instanceof DocumentView) {
                ((DocumentView) notes).setEditable(!value);
            }
        }

        @Override
        public PartKind getKind() {
            return PartKind.DECK;
        }

        @Override
        public Component getComponent() {
            return view;
        }

        @Override
        public int getEditState() {
            return model.getEditState();
        }

        @Override
        public boolean undo() {
            return model.undo();
        }

        @Override
        public boolean redo() {
            return model.redo();
        }

        @Override
        public byte[] save() throws IOException {
            // a deck whose clips stay in its file saves its native copy without them: that
            // copy feeds search, versions and thumbnails, and the clips reach a file only
            // through SaveTarget, which streams them (OfficeApp refuses a native save of it)
            return withoutStreamedClips(model.getPresentation()).toBytes(Presentation.Format.NATIVE);
        }

        /// Whether a clip of the deck is read from the file it was opened from.
        ///
        /// #### Returns
        ///
        /// true when the deck streams a clip or narration
        boolean streamsClips() {
            return model.getPresentation().hasStreamedClips();
        }

        @Override
        public boolean embed(PartKind kind) {
            int slide = view.getSlideIndex();
            String partId = Embeds.newPartId(kind);
            model.addElement(slide, new EmbeddedPartElement("e" + System.currentTimeMillis(),
                    kind.getId(), partId, null, 80, 80, 480, 320));
            return true;
        }
    }

    /// The drawing editor.
    static final class DrawingEditor implements PartEditor {
        private final ArtModel model;
        private final ArtEditor editor;

        DrawingEditor(com.codename1.art.ArtDocument doc) {
            model = new ArtModel(doc);
            editor = new ArtEditor(model);
            // a drawing opens ready to draw, as a sketching app does: with the brush, not
            // the pointer, which drew nothing and showed no tool as picked
            editor.setTool(ArtEditor.TOOL_BRUSH);
            // on a phone the layers and properties column took a third of the screen and
            // left the canvas a thumbnail; there they open from the Layers button
            if (com.codenameone.office.ui.HomeScreen.isNarrow()) {
                editor.setPanelsVisible(false);
            }
        }

        @Override
        public void setHistoryActions(Runnable undo, Runnable redo) {
            editor.getView().setHistoryActions(undo, redo);
        }

        ArtModel getModel() {
            return model;
        }

        ArtEditor getEditor() {
            return editor;
        }

        @Override
        public PartSync collaborate(CollabDocument doc, String prefix) {
            return new DrawingSync(model, doc, prefix);
        }

        @Override
        public void addEditListener(final Runnable r) {
            model.addArtListener((m, contentChanged) -> {
                if (contentChanged) {
                    r.run();
                }
            });
        }

        @Override
        public void setViewOnly(boolean value) {
            // the hand only moves the canvas; the panels change what is selected
            editor.setTool(value ? ArtEditor.TOOL_PAN : ArtEditor.TOOL_BRUSH);
            editor.setPanelsVisible(!value && !com.codenameone.office.ui.HomeScreen.isNarrow());
        }

        @Override
        public PartKind getKind() {
            return PartKind.DRAWING;
        }

        @Override
        public Component getComponent() {
            return editor;
        }

        @Override
        public int getEditState() {
            return model.getEditState();
        }

        @Override
        public boolean undo() {
            return model.undo();
        }

        @Override
        public boolean redo() {
            return model.redo();
        }

        @Override
        public byte[] save() throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            NativeFormat.write(model.getDocument(), out);
            return out.toByteArray();
        }

        @Override
        public boolean embed(PartKind kind) {
            return false;
        }
    }

    private static final class SheetPresence extends Presence {
        private final DataGrid grid;

        SheetPresence(DataGrid grid) {
            this.grid = grid;
        }

        @Override
        public String local() {
            // sheet coordinates: another person may filter the grid differently
            int r = SheetData.selectedRow(grid);
            int c = grid.getSelectedColumn();
            return r < 0 || c < 0 ? "" : "\"cell\":\"" + r + ":" + c + "\",\"sheet\":\"" + jsonText(shownSheet()) + "\"";
        }

        // the place of the shown sheet in the workbook, which is how another person's cursor
        // says which sheet it is on
        // the name of the shown sheet, which is how another person's cursor says which sheet it
        // is on: names converge on every replica, and a sheet moved elsewhere keeps its name
        private String shownSheet() {
            Sheet s = SheetData.sheetOf(grid);
            return s == null ? "" : s.getName();
        }

        private static String jsonText(String text) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '"' || c == '\\') {
                    b.append('\\');
                }
                b.append(c);
            }
            return b.toString();
        }

        @Override
        protected int[] rect(Presence.Remote remote) {
            String cell = remote.get("cell");
            int sep = cell == null ? -1 : cell.indexOf(':');
            if (sep <= 0) {
                return Presence.NOWHERE;
            }
            // a cursor on another sheet is not drawn on this one; one that names no sheet is
            // on the first
            String on = remote.get("sheet");
            Sheet shown = SheetData.sheetOf(grid);
            boolean first = shown != null && shown.getWorkbook().getSheet(0) == shown; //NOPMD CompareObjectsWithEquals - identity
            if (on == null ? !first : !on.equals(shownSheet())) {
                return Presence.NOWHERE;
            }
            int r;
            int c;
            try {
                r = Integer.parseInt(cell.substring(0, sep));
                c = Integer.parseInt(cell.substring(sep + 1));
            } catch (NumberFormatException bad) {
                return Presence.NOWHERE;
            }
            r = SheetData.viewRow(grid, r);
            if (r < 0) {
                return Presence.NOWHERE;
            }
            int[] out = new int[4];
            grid.getCellBounds(r, c, out);
            if (out[2] <= 0 || out[3] <= 0) {
                return Presence.NOWHERE;
            }
            return new int[] {grid.getAbsoluteX() + out[0], grid.getAbsoluteY() + out[1], out[2], out[3]};
        }

        @Override
        protected Component surface() {
            return grid;
        }
    }
}
