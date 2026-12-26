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
package com.codename1.wordprocessing;

import com.codename1.ui.ClipboardContent;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.spellcheck.ProofIssue;
import com.codename1.spellcheck.Proofreader;
import com.codename1.ui.Font;
import com.codename1.ui.Image;
import com.codename1.ui.Form;
import com.codename1.ui.util.UITimer;
import com.codename1.ui.Graphics;
import com.codename1.ui.ScrollSurface;
import com.codename1.ui.TextInputClient;
import com.codename1.ui.TextInputConfig;
import com.codename1.ui.TextInputGeometry;
import com.codename1.ui.TextInputState;
import com.codename1.ui.accessibility.AccessibilityAction;
import com.codename1.ui.accessibility.AccessibilityChildProvider;
import com.codename1.ui.accessibility.AccessibilityCollectionInfo;
import com.codename1.ui.accessibility.AccessibilityCollectionItemInfo;
import com.codename1.ui.accessibility.AccessibilityManager;
import com.codename1.ui.accessibility.AccessibilityNode;
import com.codename1.ui.accessibility.AccessibilityRole;
import com.codename1.ui.editor.TouchSelection;
import com.codename1.ui.editor.WordCharacters;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.util.EventDispatcher;
import com.codename1.ui.plaf.UIManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Shows a document as pages and edits it, the way `DataGrid` shows and edits a `Sheet`.
///
/// ```java
/// DocumentModel model = new DocumentModel(new Document());
/// model.insertBlock(0, new Paragraph(model.newId('p'), RichText.of("Quarterly review")));
/// DocumentView view = new DocumentView(model);
/// Form form = new Form("Document", new BorderLayout());
/// form.add(BorderLayout.CENTER, view);
/// form.show();
/// ```
///
/// The view subscribes to its model while it is on a form and lays the document out again on
/// every change, so anything that edits the model -- the view itself, a toolbar, an undo button
/// -- is shown at once. Pages are laid out by `DocumentLayout` with the view's `Measurer`
/// (`ScreenMeasurer` by default, the fonts the view draws in). Set a `PdfMeasurer` to break
/// pages exactly where the PDF export does, at the cost of spacing set by the PDF's fonts.
///
/// A tap places the caret, a drag or a double tap selects, and typing, Backspace, Delete and
/// Enter edit through the model, which gives undo for free. Pinch or Control and the wheel
/// zooms; by default a page is fitted to the view's width when it would not fit.
public class DocumentView extends ScrollSurface implements TextInputClient,
        TextInputClient.CompositionCancellation, TextInputGeometry.Provider {
    private static final int DESK = 0xe3e6ea;
    /// The desk in dark mode. The pages stay white, as a word processor keeps them, so the
    /// document looks the same printed as on screen.
    private static final int DESK_DARK = 0x2b2e33;
    private static final int PAGE_EDGE = 0xc5cad1;
    private static final int MARKS = 0x4a7bd0;
    private static final int SELECTION = 0x3d8bfd;
    private static final int CARET = 0x1f2933;
    private static final int INSERT_COLOR = 0x1f6feb;
    private static final int DELETE_COLOR = 0xc0392b;

    private DocumentModel model;
    private final DocumentListener listener = new DocumentListener() {
        @Override
        public void documentChanged(DocumentModel m, Document before, Document after) {
            // An undo, a redo or an edit made through the model replaces the text under
            // the caret without moving it, and the next cut or paste indexed past the end
            // of a paragraph that had just become shorter.
            caret = inDocument(caret);
            anchor = inDocument(anchor);
            relayout();
        }
    };

    // the position kept inside its paragraph's text; one whose paragraph is gone is left for
    // relayout, which drops it
    private TextPosition inDocument(TextPosition t) {
        Paragraph p = t == null ? null : model.findParagraph(t.paragraphId);
        if (p == null) {
            return t;
        }
        int len = p.text.length();
        return t.offset >= 0 && t.offset <= len ? t
                : new TextPosition(p.id, Math.max(0, Math.min(len, t.offset)));
    }
    private boolean listening;
    private Measurer measurer = new ScreenMeasurer();
    private DocumentLayout layout;
    private DocumentOutline outline;
    private float zoom = 1;
    private boolean fitWidth = true;

    private final EventDispatcher zoomListeners =
            new EventDispatcher();

    /// Adds a listener told after the zoom changed, by a command, a pinch or a fit; the
    /// event's source is this view. A zoom control showing the percentage follows it.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addZoomListener(ActionListener l) {
        zoomListeners.addListener(l);
    }

    /// Removes a listener `addZoomListener` added.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeZoomListener(ActionListener l) {
        zoomListeners.removeListener(l);
    }

    private void fireZoomChanged() {
        zoomListeners.fireActionEvent(new ActionEvent(this));
    }
    private boolean editable = true;
    private TextPosition caret;
    private TextPosition anchor;

    // a block (rectangle) selection, in content coordinates: x1, y1, x2, y2; null when none
    private int[] block;

    private boolean blockDrag;
    // the word a long press selected, while the finger that pressed it is still down: a move
    // keeps that word and extends from it a whole word at a time
    private TextPosition[] pressedWord;
    // what the next typed text gets when formatting was chosen with nothing selected
    private RichText.StyleMapper pending;
    private TextPosition pendingAt;
    private Object inputHandle;
    // the word an input method is composing, as it was last typed in (null when none), and
    // where the caret was right after: a caret found anywhere else was moved by something
    // else, and the word stays as it was
    private String composing;
    private String composedAt;
    private boolean touchEdit;
    private final TouchSelection touchChrome = new TouchSelection(new TouchSelection.Host() {
        @Override
        public int[] edgeRect(boolean start) {
            TextPosition[] sel = getSelection();
            TextPosition at = sel == null ? caret : sel[start ? 0 : 1];
            float[] r = at == null ? null : getLayout().caretRect(at);
            if (r == null) {
                return new int[] {0, 0, 1};
            }
            float scale = getScale();
            return new int[] {pageLeft((int) r[0]) - getOffsetX() + Math.round(r[1] * scale),
                pageTop((int) r[0]) - getOffsetY() + Math.round(r[2] * scale),
                Math.max(1, Math.round(r[3] * scale))};
        }

        @Override
        public boolean canEdit() {
            return editable;
        }

        @Override
        public void toolbarAction(int action) {
            if (action == TouchSelection.COPY) {
                copySelection();
            } else if (action == TouchSelection.CUT) {
                cutSelection();
            } else if (action == TouchSelection.PASTE) {
                pasteClipboard();
            } else {
                selectAll();
            }
        }

        @Override
        public Font chromeFont() {
            return getStyle().getFont();
        }
    });
    private boolean caretOn = true;
    private UITimer blinker;
    private EmbedListener embedListener;
    private InkListener inkListener;
    private boolean inkHidden;
    private float[] inkPoints;
    private int inkCount;
    private int inkPage;
    private final Map<EmbeddedComponent, Image> embedPictures =
            new HashMap<EmbeddedComponent, Image>();
    private final ScreenMeasurer screenFonts = new ScreenMeasurer();
    private int fontGeneration = Font.getInstalledFontGeneration();
    /// While painting: whether the item being painted ends its line.
    private boolean paintLastOnLine = true;
    private int pagesAcross = 1;
    private boolean showMarks;
    // marks the last paint drew, each counted once however many times a paint draws it (the
    // count read in the full suite drifted by two with the same document), read by the tests:
    // headless graphics keep no pixels
    int marksPainted;
    private final Set<String> marksSeen = new HashSet<String>();
    private LayoutPainter painter;
    private boolean gridlines;
    private String markup = MARKUP_ALL;
    // the passive caret mirrored from another view of the document, or null
    private TextPosition ghostCaret;
    private int ghostColor;
    private boolean showComments = true;
    private boolean chromeless;
    /// Text reflowed to the view's width, on one continuous sheet: a phone's view.
    private boolean reflow;
    private boolean draft;
    private int numerals;
    /// The width in pixels the reflowed layout was made for.
    private int reflowWidth;
    private float fixedScale;
    private final EventDispatcher caretListeners = new EventDispatcher();
    private int gapPx;
    private Runnable viewportListener;
    private Proofreader proofreader;
    private final Map<String, String> paintTexts = new HashMap<String, String>();
    private static final int SPELLING_COLOR = 0xe03131;
    private static final int GRAMMAR_COLOR = 0x1c7ed6;
    private static final int COMMENT_COLOR = 0xffe8a3;
    private static final int RESOLVED_COMMENT_COLOR = 0xf1f3f5;
    private List<String> paintOrder;

    /// A view of an empty document.
    public DocumentView() {
        this(new DocumentModel());
    }

    /// A view of a document, in a model of its own.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    public DocumentView(Document doc) {
        this(new DocumentModel(doc));
    }

    /// A view of a model.
    ///
    /// #### Parameters
    ///
    /// - `model`: the model
    public DocumentView(DocumentModel model) {
        setUIID("DocumentView");
        setFocusable(true);
        setModel(model);
        initSemantics();
    }

    // A screen reader cannot read painted text, so the view describes what is on screen: a
    // node per paragraph in view, where it is painted, read as a heading with its level, a
    // list item or text, and a node per picture, read by its alternative text, all in reading
    // order. Activating one puts the caret at its start and, when the view is editable, opens
    // the keyboard there, which is what a tap does. The view itself scrolls a screen at a time.
    // A phrase a screen reader says, in the application's language: the English is its key, as
    // core's other spoken labels are, and {0}, {1} stand for the values, replaced in one pass so
    // a value that itself holds "{1}" is left as it is.
    private static String say(String english, String... values) {
        String t = UIManager.getInstance().localize(english, english);
        StringBuilder b = new StringBuilder(t.length() + 16);
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            int v = c == '{' && i + 2 < t.length() && t.charAt(i + 2) == '}' ? t.charAt(i + 1) - '0' : -1;
            if (v >= 0 && v < values.length) {
                b.append(values[v]);
                i += 2;
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    private void initSemantics() {
        AccessibilityNode root = getSemantics();
        root.setRole(AccessibilityRole.GENERIC).setChildProvider(new AccessibilityChildProvider() {
            @Override
            public List<AccessibilityNode> getAccessibilityChildren(Component host) {
                return accessibilityParagraphs();
            }
        });
        // what the whole view is called, until the application names it with setAccessibilityText
        setAccessibilityText(say("Document"));
        root.addAction(new AccessibilityAction(AccessibilityAction.ACTIVATE, null,
                new AccessibilityAction.Handler() {
                    @Override
                    public boolean perform(Component component, Object argument) {
                        editFromAccessibility(caret);
                        return true;
                    }
                }));
        root.addAction(scrollAction(AccessibilityAction.SCROLL_FORWARD, 1));
        root.addAction(scrollAction(AccessibilityAction.SCROLL_BACKWARD, -1));
    }

    private AccessibilityAction scrollAction(String id, final int direction) {
        return new AccessibilityAction(id, null, new AccessibilityAction.Handler() {
            @Override
            public boolean perform(Component component, Object argument) {
                int from = getOffsetY();
                // most of a screen, so the line that was last stays in view
                int to = Math.max(0, Math.min(getMaxOffsetY(), from + direction * getBodyHeight() * 4 / 5));
                if (to == from) {
                    return false;
                }
                scrollTo(getOffsetX(), to);
                return true;
            }
        });
    }

    // the caret at `at` (the first paragraph when null) and, editable, the keyboard there
    private void editFromAccessibility(TextPosition at) {
        TextPosition p = at;
        for (int i = 0; p == null && i < model.size(); i++) {
            Block b = model.getBlock(i);
            if (b instanceof Paragraph) {
                p = new TextPosition(((Paragraph) b).id, 0);
            }
        }
        if (p != null) {
            setCaret(p);
        }
        if (editable) {
            if (!hasFocus()) {
                requestFocus();
            }
            startInput();
        }
    }

    // What the view describes changed: other paragraphs are in view, or other text is shown.
    private void describedChanged() {
        accessibilityChanged(AccessibilityManager.CHANGE_STRUCTURE | AccessibilityManager.CHANGE_BOUNDS
                | AccessibilityManager.CHANGE_CONTENT);
    }

    private List<AccessibilityNode> accessibilityParagraphs() {
        List<AccessibilityNode> out = new ArrayList<AccessibilityNode>();
        if (getWidth() <= 0 || getHeight() <= 0) {
            return out;
        }
        DocumentLayout l = getLayout();
        // what is in view in reading order, each paragraph with the box around its visible lines;
        // a picture is a stop of its own where it falls among them
        // (a paragraph's id, or a picture's node)
        List<Object> order = new ArrayList<Object>();
        Map<String, int[]> boxes = new HashMap<String, int[]>();
        Map<String, StringBuilder> painted = new HashMap<String, StringBuilder>();
        int viewTop = getOffsetY();
        int viewBottom = viewTop + getBodyHeight();
        for (int page = 0; page < l.getPageCount(); page++) {
            int top = pageTop(page);
            if (top + pageHeightPx(page) < viewTop || top > viewBottom) {
                continue;
            }
            for (LayoutItem it : l.getPage(page).getItems()) {
                if (it.paragraphId == null || it.kind != LayoutItem.TEXT && it.kind != LayoutItem.PICTURE) {
                    continue;
                }
                int[] b = itemBounds(page, it);
                if (b[1] + b[3] <= 0 || b[1] >= getHeight()) {
                    continue;
                }
                if (it.kind == LayoutItem.PICTURE) {
                    String alt = it.picture == null ? null : it.picture.description;
                    order.add(new AccessibilityNode("pic" + it.paragraphId + ":" + it.start)
                            .setRole(AccessibilityRole.IMAGE)
                            .setLabel(alt == null || alt.trim().length() == 0 ? say("Picture") : alt.trim())
                            .setBounds(new Rectangle(b[0], b[1], b[2], b[3])));
                    continue;
                }
                int[] box = boxes.get(it.paragraphId);
                if (box == null) {
                    order.add(it.paragraphId);
                    boxes.put(it.paragraphId, new int[] {b[0], b[1], b[0] + b[2], b[1] + b[3]});
                    painted.put(it.paragraphId, new StringBuilder());
                } else {
                    box[0] = Math.min(box[0], b[0]);
                    box[1] = Math.min(box[1], b[1]);
                    box[2] = Math.max(box[2], b[0] + b[2]);
                    box[3] = Math.max(box[3], b[1] + b[3]);
                }
                if (it.text != null) {
                    painted.get(it.paragraphId).append(it.text);
                }
            }
        }
        Map<String, Paragraph> found = paragraphsById(boxes.keySet());
        // a paragraph in a table cell is read inside the table, its row and its cell: read as
        // plain text, a table's cells ran together with no way to tell where one ended
        Map<String, CellRef> cells = new HashMap<String, CellRef>();
        collectCells(shownDocument().blocks, null, cells, new int[1]);
        TableNodes tables = new TableNodes(out);
        int at = 0;
        for (Object next : order) {
            if (next instanceof AccessibilityNode) {
                out.add(((AccessibilityNode) next).setSortKey(at++));
                continue;
            }
            final String id = (String) next;
            Paragraph p = found.get(id);
            // a header, a footer or a note is not in the body: what is painted is what it says
            String text = p != null ? p.plainText() : painted.get(id).toString();
            if (text.trim().length() == 0) {
                continue;
            }
            int[] box = boxes.get(id);
            AccessibilityNode n = new AccessibilityNode("p" + id);
            n.setLabel(text.trim())
                    .setBounds(new Rectangle(box[0], box[1], box[2] - box[0], box[3] - box[1]))
                    .setSortKey(at++);
            if (p != null && p.isHeading()) {
                n.setRole(AccessibilityRole.HEADING).setHeadingLevel(Math.max(1, p.headingLevel()));
            } else if (p != null && p.list != null && p.list.length() > 0) {
                n.setRole(AccessibilityRole.LIST_ITEM);
            } else {
                n.setRole(AccessibilityRole.STATIC_TEXT);
            }
            if (p != null) {
                n.addAction(new AccessibilityAction(AccessibilityAction.ACTIVATE, null,
                        new AccessibilityAction.Handler() {
                            @Override
                            public boolean perform(Component component, Object argument) {
                                editFromAccessibility(new TextPosition(id, 0));
                                return true;
                            }
                        }));
            }
            CellRef cell = cells.get(id);
            if (cell == null) {
                out.add(n);
            } else {
                at = tables.add(cell, n, box, at);
            }
        }
        tables.applyBounds();
        return out;
    }

    // where a paragraph sits in a table: the table, its row and column, and the cell that
    // holds the table when it is nested in another. A table is known by its place among the
    // document's tables, not by its id, which an importer may leave empty or repeat.
    private static final class CellRef {
        final Table table;
        final int tableIndex;
        final int row;
        final int column;
        final CellRef parent;

        CellRef(Table table, int tableIndex, int row, int column, CellRef parent) {
            this.table = table;
            this.tableIndex = tableIndex;
            this.row = row;
            this.column = column;
            this.parent = parent;
        }

        String tableKey() {
            return (parent == null ? "" : parent.key() + "/") + tableIndex;
        }

        String rowKey() {
            return tableKey() + ":" + row;
        }

        String key() {
            return rowKey() + ":" + column;
        }
    }

    // every paragraph in a table cell, by id; one in a nested table belongs to the inner table.
    // `count` numbers the tables in document order.
    private static void collectCells(List<Block> blocks, CellRef in, Map<String, CellRef> out, int[] count) {
        for (Block b : blocks) {
            if (b instanceof Paragraph) {
                if (in != null) {
                    out.put(((Paragraph) b).id, in);
                }
            } else if (b instanceof Table) {
                Table t = (Table) b;
                int index = count[0]++;
                for (int r = 0; r < t.rows(); r++) {
                    for (int c = 0; c < t.columns(); c++) {
                        collectCells(t.cell(r, c), new CellRef(t, index, r, c, in), out, count);
                    }
                }
            }
        }
    }

    // The table, row and cell nodes made while the paragraphs in view are described, each made
    // the first time a paragraph in it is, so a table scrolled half out of view still reads as
    // a table, of the rows in view.
    private static final class TableNodes {
        private final List<AccessibilityNode> top;
        private final Map<String, AccessibilityNode> nodes = new HashMap<String, AccessibilityNode>();
        private final Map<AccessibilityNode, int[]> boxes = new HashMap<AccessibilityNode, int[]>();
        // what holds each cell, row and table made here
        private final Map<AccessibilityNode, AccessibilityNode> parents =
                new HashMap<AccessibilityNode, AccessibilityNode>();
        private int at;

        TableNodes(List<AccessibilityNode> top) {
            this.top = top;
        }

        // puts a paragraph's node in its cell, making what holds it; answers the next sort key
        int add(CellRef cell, AccessibilityNode paragraph, int[] box, int sortKey) {
            at = sortKey;
            AccessibilityNode c = cell(cell);
            c.addChild(paragraph);
            grow(c, box);
            return at;
        }

        private AccessibilityNode cell(CellRef ref) {
            String key = ref.key();
            AccessibilityNode c = nodes.get(key);
            if (c == null) {
                AccessibilityNode row = row(ref);
                Table.Merge m = ref.table.span(ref.row, ref.column);
                c = new AccessibilityNode("c" + key)
                        .setRole(ref.row < ref.table.headerRows ? AccessibilityRole.COLUMN_HEADER
                                : AccessibilityRole.CELL)
                        .setCollectionItemInfo(new AccessibilityCollectionItemInfo(ref.row,
                                m == null ? 1 : m.rows, ref.column, m == null ? 1 : m.columns,
                                -1, -1, -1, ref.row < ref.table.headerRows))
                        .setSortKey(at++);
                row.addChild(c);
                parents.put(c, row);
                nodes.put(key, c);
            }
            return c;
        }

        private AccessibilityNode row(CellRef ref) {
            String key = ref.rowKey();
            AccessibilityNode row = nodes.get(key);
            if (row == null) {
                AccessibilityNode table = table(ref);
                row = new AccessibilityNode("r" + key).setRole(AccessibilityRole.ROW).setSortKey(at++);
                table.addChild(row);
                parents.put(row, table);
                nodes.put(key, row);
            }
            return row;
        }

        private AccessibilityNode table(CellRef ref) {
            String key = ref.tableKey();
            AccessibilityNode table = nodes.get(key);
            if (table == null) {
                table = new AccessibilityNode("t" + key).setRole(AccessibilityRole.GRID)
                        .setLabel(say("Table"))
                        .setCollectionInfo(new AccessibilityCollectionInfo(ref.table.rows(), ref.table.columns()))
                        .setReadOnly(Boolean.TRUE)
                        .setSortKey(at++);
                if (ref.parent == null) {
                    top.add(table);
                } else {
                    AccessibilityNode outer = cell(ref.parent);
                    outer.addChild(table);
                    parents.put(table, outer);
                }
                nodes.put(key, table);
            }
            return table;
        }

        // a cell's box grows to hold its paragraphs, and its row's and table's with it
        private void grow(AccessibilityNode cell, int[] box) {
            for (AccessibilityNode n = cell; n != null; n = parents.get(n)) {
                int[] b = boxes.get(n);
                if (b == null) {
                    boxes.put(n, new int[] {box[0], box[1], box[2], box[3]});
                } else {
                    b[0] = Math.min(b[0], box[0]);
                    b[1] = Math.min(b[1], box[1]);
                    b[2] = Math.max(b[2], box[2]);
                    b[3] = Math.max(b[3], box[3]);
                }
            }
        }

        void applyBounds() {
            for (Map.Entry<AccessibilityNode, int[]> e : boxes.entrySet()) {
                int[] b = e.getValue();
                e.getKey().setBounds(new Rectangle(b[0], b[1], b[2] - b[0], b[3] - b[1]));
            }
        }
    }

    // The paragraphs of the shown document with these ids, body and table cells. One walk of
    // the blocks for every paragraph in view: a lookup each read every character of every
    // paragraph before it, on every scroll.
    private Map<String, Paragraph> paragraphsById(Set<String> ids) {
        Map<String, Paragraph> out = new HashMap<String, Paragraph>();
        if (!ids.isEmpty()) {
            collectParagraphs(shownDocument().blocks, ids, out);
        }
        return out;
    }

    private static void collectParagraphs(List<Block> blocks, Set<String> wanted,
            Map<String, Paragraph> out) {
        for (int i = 0; i < blocks.size() && out.size() < wanted.size(); i++) {
            Block b = blocks.get(i);
            if (b instanceof Paragraph) {
                Paragraph p = (Paragraph) b;
                if (wanted.contains(p.id)) {
                    out.put(p.id, p);
                }
            } else if (b instanceof Table) {
                Table t = (Table) b;
                for (int r = 0; r < t.rows(); r++) {
                    for (int c = 0; c < t.columns(); c++) {
                        collectParagraphs(t.cell(r, c), wanted, out);
                    }
                }
            }
        }
    }

    /// The model shown.
    ///
    /// #### Returns
    ///
    /// the model
    public DocumentModel getModel() {
        return model;
    }

    /// Shows another model.
    ///
    /// #### Parameters
    ///
    /// - `value`: the model
    public final void setModel(DocumentModel value) {
        if (value == null) {
            throw new IllegalArgumentException("Model is required");
        }
        unlisten();
        model = value;
        caret = null;
        anchor = null;
        if (isInitialized()) {
            listen();
        }
        relayout();
    }

    /// The document shown; a shortcut for `getModel().getDocument()`.
    ///
    /// #### Returns
    ///
    /// the document
    public Document getDocument() {
        return model.getDocument();
    }

    /// Replaces the document, forgetting the undo history; a shortcut for
    /// `getModel().reset(doc)`.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    public void setDocument(Document doc) {
        model.reset(doc);
    }

    /// Sets the measurer pages are laid out with, for instance a `PdfMeasurer` with TrueType
    /// fonts registered for a script the standard fonts lack.
    ///
    /// #### Parameters
    ///
    /// - `value`: the measurer
    public void setMeasurer(Measurer value) {
        if (value == null) {
            throw new IllegalArgumentException("Measurer is required");
        }
        measurer = value;
        relayout();
    }

    /// The measurer pages are laid out with.
    ///
    /// #### Returns
    ///
    /// the measurer
    public Measurer getMeasurer() {
        return measurer;
    }

    /// The current layout.
    ///
    /// #### Returns
    ///
    /// the layout of the model's document
    public DocumentLayout getLayout() {
        if (reflow && getWidth() > 0 && getWidth() != reflowWidth) {
            layout = null;
        }
        if (layout == null) {
            Document shown = shownDocument();
            if (reflow && getWidth() > 0) {
                reflowWidth = getWidth();
                layout = new DocumentLayout(shown, measurer, reflowPage(), draft);
            } else {
                layout = new DocumentLayout(shown, measurer);
            }
        }
        return layout;
    }

    /// Shows the document as an outline, or as itself. The outline changes only what is shown:
    /// the caret and every edit still address the model, and a caret in a paragraph the outline
    /// hides moves to the nearest shown paragraph before it.
    ///
    /// #### Parameters
    ///
    /// - `value`: the outline, or null for the document's own layout
    public void setOutline(DocumentOutline value) {
        outline = value;
        if (value != null && caret != null) {
            Document doc = model.getDocument();
            int at = doc.indexOf(caret.paragraphId);
            if (at >= 0 && !value.isShown(doc, caret.paragraphId)) {
                Document shown = value.apply(doc);
                String target = null;
                for (int i = at; i >= 0 && target == null; i--) {
                    if (shown.indexOf(doc.get(i).id()) >= 0) {
                        target = doc.get(i).id();
                    }
                }
                if (target == null && shown.size() > 0 && model.findParagraph(shown.get(0).id()) != null) {
                    target = shown.get(0).id();
                }
                if (target != null) {
                    caret = new TextPosition(target, 0);
                    anchor = caret;
                }
            }
        }
        relayout();
    }

    /// The outline the view shows.
    ///
    /// #### Returns
    ///
    /// the outline, or null when the document is laid out as itself
    public DocumentOutline getOutline() {
        return outline;
    }

    /// Every tracked change shown, marked in color: the default.
    public static final String MARKUP_ALL = "all";

    /// Tracked changes applied but not marked: the text reads as it would if they were accepted
    /// except that deleted text is still there, uncolored.
    public static final String MARKUP_SIMPLE = "simple";

    /// The document as it is with every change accepted. The view is read only meanwhile, since
    /// the text shown is not the text being edited.
    public static final String MARKUP_NONE = "none";

    /// The document as it was before any change, every change rejected. Read only.
    public static final String MARKUP_ORIGINAL = "original";

    /// How tracked changes are shown: `MARKUP_ALL`, `MARKUP_SIMPLE`, `MARKUP_NONE` or
    /// `MARKUP_ORIGINAL`.
    ///
    /// #### Parameters
    ///
    /// - `value`: the mode
    public void setMarkup(String value) {
        String v = MARKUP_SIMPLE.equals(value) || MARKUP_NONE.equals(value)
                || MARKUP_ORIGINAL.equals(value) ? value : MARKUP_ALL;
        if (!v.equals(markup)) {
            markup = v;
            layout = null;
            describedChanged();
            repaint();
        }
    }

    /// How tracked changes are shown.
    ///
    /// #### Returns
    ///
    /// the mode set with `setMarkup`
    public String getMarkup() {
        return markup;
    }

    /// Shows or hides the highlight of commented text.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to show comments
    public void setShowComments(boolean value) {
        showComments = value;
        repaint();
    }

    /// Whether commented text is highlighted.
    ///
    /// #### Returns
    ///
    /// true by default
    public boolean isShowComments() {
        return showComments;
    }

    // the document as the markup mode and then the outline show it
    private Document shownDocument() {
        Document d = markedDocument();
        return outline == null ? d : outline.apply(d);
    }

    private Document markedDocument() {
        Document d = model.getDocument();
        boolean accept = MARKUP_NONE.equals(markup);
        if (!accept && !MARKUP_ORIGINAL.equals(markup)) {
            return d;
        }
        DocumentModel copy = new DocumentModel(d);
        if (accept) {
            copy.acceptRevisions(null);
        } else {
            copy.rejectRevisions(null);
        }
        return copy.getDocument();
    }

    /// Whether the user may edit the document.
    ///
    /// #### Returns
    ///
    /// true by default
    @Override
    public boolean isEditable() {
        return editable && (MARKUP_ALL.equals(markup) || MARKUP_SIMPLE.equals(markup));
    }

    /// Key codes reaching an editable document are text. Without this the desktop port's left
    /// soft key, `VK_F1` (112), took every lowercase `p` before the document saw it.
    ///
    /// #### Returns
    ///
    /// true while the document is editable
    @Override
    protected boolean consumesRawTextInput() {
        return editable;
    }

    /// Arrow keys move the caret inside an editable document, never focus out of it. Without
    /// this, Down on the last line moved focus to the next control and the following Enter
    /// pressed that control instead of starting a paragraph.
    ///
    /// #### Returns
    ///
    /// true while the document is editable
    @Override
    public boolean handlesInput() {
        return editable || super.handlesInput();
    }

    /// A held arrow, Backspace or Delete repeats. The form re-sends a held arrow as a fresh
    /// press only to components that leave arrows to focus traversal, which a document no
    /// longer does, so the document repeats them itself.
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: the key held down
    @Override
    public void keyRepeated(int keyCode) {
        int game = Display.getInstance().getGameAction(keyCode);
        if (editable && inputHandle == null && (keyCode == 8 || keyCode == -8 || keyCode == 127
                || game == Display.GAME_LEFT || game == Display.GAME_RIGHT
                || game == Display.GAME_UP || game == Display.GAME_DOWN)) {
            keyPressed(keyCode);
            return;
        }
        super.keyRepeated(keyCode);
    }

    /// Lets the user edit the document, or only read and select it.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to allow editing
    public void setEditable(boolean value) {
        editable = value;
        if (!value) {
            stopInput();
        }
    }

    /// The zoom factor on top of the fitted or natural size.
    ///
    /// #### Returns
    ///
    /// the factor, 1 by default
    public float getZoom() {
        return zoom;
    }

    /// Sets the zoom factor on top of the fitted or natural size.
    ///
    /// #### Parameters
    ///
    /// - `value`: between 0.25 and 6
    public void setZoom(float value) {
        zoom = Math.max(0.25f, Math.min(6, value));
        if (reflow) {
            // a bigger text size reflows to fewer words a line
            relayout();
        }
        setShouldCalcPreferredSize(true);
        repaint();
        viewportMoved();
        fireZoomChanged();
    }

    /// Whether a page wider than the view is shrunk to fit its width.
    ///
    /// #### Returns
    ///
    /// true by default
    public boolean isFitWidth() {
        return fitWidth;
    }

    /// Shrinks pages wider than the view to its width, or shows them at their natural size.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to fit
    public void setFitWidth(boolean value) {
        fitWidth = value;
        repaint();
        fireZoomChanged();
    }

    /// Shows or hides table gridlines: dotted edges where cells have no border, on screen only.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to show them
    public void setShowGridlines(boolean value) {
        gridlines = value;
        if (painter != null) {
            painter.setGridlines(value);
        }
        repaint();
    }

    /// Whether table gridlines are shown.
    ///
    /// #### Returns
    ///
    /// true when they are
    public boolean isShowGridlines() {
        return gridlines;
    }

    /// The caret, or null when there is none.
    ///
    /// #### Returns
    ///
    /// the caret position
    public TextPosition getCaret() {
        return caret;
    }

    /// Places the caret and clears the selection.
    ///
    /// #### Parameters
    ///
    /// - `value`: the position, or null to remove the caret
    public void setCaret(TextPosition value) {
        setSelection(value, value);
    }

    /// Whether a selection made by touch shows the Copy, Cut, Paste and Select All toolbar
    /// beside its handles; on by default. An application that floats its own bar over the
    /// selection turns it off so the two do not cover each other. The handles stay.
    ///
    /// #### Parameters
    ///
    /// - `value`: false to show the handles alone
    public void setTouchToolbarEnabled(boolean value) {
        touchChrome.setToolbarEnabled(value);
        repaint();
    }

    /// See `setTouchToolbarEnabled`.
    ///
    /// #### Returns
    ///
    /// true when a touch selection shows the toolbar
    public boolean isTouchToolbarEnabled() {
        return touchChrome.isToolbarEnabled();
    }

    /// Selects the text between two positions; equal positions place the caret.
    ///
    /// #### Parameters
    ///
    /// - `from`: where the selection is anchored
    ///
    /// - `to`: where the caret is
    public void setSelection(TextPosition from, TextPosition to) {
        block = null;
        if (from == null || from.equals(to)) {
            touchChrome.setShown(false);
        }
        anchor = from;
        caret = to;
        if (pending != null && (to == null || !to.equals(pendingAt))) {
            pending = null;
            pendingAt = null;
        }
        caretOn = true;
        pushInputState();
        revealCaret();
        caretListeners.fireActionEvent(new ActionEvent(this));
        repaint();
    }

    /// Scrolls the least distance that brings the caret into view, so arrow keys, typing
    /// and a jump to a found place never leave it off screen.
    public void revealCaret() {
        revealPosition(caret);
    }

    /// The selection, earlier end first, or null when nothing is selected.
    ///
    /// #### Returns
    ///
    /// the two ends, or null
    public TextPosition[] getSelection() {
        if (caret == null || anchor == null || caret.equals(anchor)) {
            return null;
        }
        return model.order(anchor, caret);
    }

    /// Adds a listener told when the caret or the selection moves, for a toolbar showing the
    /// style at the caret.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addCaretListener(ActionListener l) {
        caretListeners.addListener(l);
    }

    /// Removes a caret listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeCaretListener(ActionListener l) {
        caretListeners.removeListener(l);
    }

    // ------------------------------------------------------------------ lifecycle

    private void listen() {
        if (!listening) {
            model.addDocumentListener(listener);
            listening = true;
        }
    }

    private void unlisten() {
        if (listening && model != null) {
            model.removeDocumentListener(listener);
        }
        listening = false;
    }

    @Override
    protected void initComponent() {
        super.initComponent();
        boolean was = listening;
        listen();
        if (!was) {
            // it may have changed while nobody listened
            relayout();
        }
    }

    @Override
    protected void deinitialize() {
        stopBlink();
        stopInput();
        unlisten();
        super.deinitialize();
    }

    private void relayout() {
        layout = null;
        if (caret != null && model.findParagraph(caret.paragraphId) == null) {
            caret = null;
            anchor = null;
        }
        if (anchor != null && model.findParagraph(anchor.paragraphId) == null) {
            anchor = caret;
        }
        setShouldCalcPreferredSize(true);
        pushInputState();
        repaint();
        viewportMoved();
    }

    // ------------------------------------------------------------------ geometry

    /// Pixels per point at the current size.
    ///
    /// #### Returns
    ///
    /// the scale
    public float getScale() {
        if (fixedScale > 0) {
            return fixedScale;
        }
        float natural = Display.getInstance().convertToPixels(254f) / 720f;
        if (reflow) {
            // the sheet is already the view's width at this size
            return Math.max(0.05f, natural * zoom);
        }
        float s = natural;
        int w = getWidth();
        if (fitWidth && w > 0) {
            float fit = (w - 2f * gap()) / widestPage();
            if (fit > 0 && fit < natural) {
                s = fit;
            }
        }
        return Math.max(0.05f, s * zoom);
    }

    /// Reflows the text to the view's width on one continuous sheet, the way a phone shows
    /// a document, or lays it out on the document's own pages. Reflowing changes only what
    /// is shown: the document keeps its page size, and prints and saves with it.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to reflow
    public void setReflow(boolean value) {
        if (reflow != value) {
            reflow = value;
            reflowWidth = 0;
            relayout();
        }
    }

    /// How digits are shown: `LayoutPainter.NUMERALS_ARABIC`, `NUMERALS_HINDI` or
    /// `NUMERALS_CONTEXT`. Only what is drawn changes; the document keeps its digits.
    ///
    /// #### Parameters
    ///
    /// - `value`: the digit shape
    public void setNumerals(int value) {
        numerals = value;
        repaint();
    }

    /// How digits are shown.
    ///
    /// #### Returns
    ///
    /// one of the `LayoutPainter.NUMERALS_*` values
    public int getNumerals() {
        return numerals;
    }

    /// Shows the draft view: the text on one continuous sheet as `setReflow` shows it, with
    /// no page boundaries, no headers or footers, and every floating picture in line with
    /// the text where it is anchored. Editing works as in every other view; only what is
    /// shown changes. Turning draft off leaves the view reflowed.
    ///
    /// #### Parameters
    ///
    /// - `value`: true for the draft view
    public void setDraft(boolean value) {
        if (draft != value) {
            draft = value;
            reflow = reflow || value;
            reflowWidth = 0;
            relayout();
        }
    }

    /// True while the draft view is shown.
    ///
    /// #### Returns
    ///
    /// true in the draft view
    public boolean isDraft() {
        return draft && reflow;
    }

    /// True when the text is reflowed to the view's width.
    ///
    /// #### Returns
    ///
    /// true while reflowed
    public boolean isReflow() {
        return reflow;
    }

    // as wide as the view at the natural size, and a screen tall; the sheets meet edge to
    // edge, so their small top and bottom margins read as the spacing between lines
    private PageSpec reflowPage() {
        float natural = Display.getInstance().convertToPixels(254f) / 720f;
        float w = Math.max(144, getWidth() / (natural * zoom));
        float h = Math.max(w, getHeight() / (natural * zoom));
        return new PageSpec(w, h, 6, 14, 6, 14);
    }

    /// Shows the pages with nothing around them: no desk, no page edge and no white page,
    /// one page directly under the other with no gap. A view laid over a slide uses this to
    /// edit a text box in place, over the shape's own fill.
    ///
    /// #### Parameters
    ///
    /// - `value`: true for no chrome
    public void setChromeless(boolean value) {
        chromeless = value;
        repaint();
    }

    /// True when the view shows its pages without chrome.
    ///
    /// #### Returns
    ///
    /// true without chrome
    public boolean isChromeless() {
        return chromeless;
    }

    /// Pins the scale, in pixels per point, overriding fit-to-width and zoom; zero or less
    /// returns to them. A view laid over another painting of the same text uses this so both
    /// put every word in the same place.
    ///
    /// #### Parameters
    ///
    /// - `value`: pixels per point, or 0
    public void setFixedScale(float value) {
        fixedScale = value;
        setShouldCalcPreferredSize(true);
        repaint();
    }

    private int gap() {
        if (chromeless || reflow) {
            return 0;
        }
        if (gapPx == 0) {
            gapPx = Math.max(4, Display.getInstance().convertToPixels(3f));
        }
        return gapPx;
    }

    private DocumentLayout geoLayout;
    private float geoScale;
    private int geoAcross;
    private int geoGap;
    private DocumentLayout widestLayout;
    private float widest;
    private int[] geoTops;
    private int geoEnd;

    /// The widest page, in points: sections may turn pages or change their size.
    private float widestPage() {
        // keyed by the layout alone: getScale reads this to fit the page width, so it must
        // not depend on the scale
        DocumentLayout l = getLayout();
        if (l != widestLayout) { //NOPMD CompareObjectsWithEquals - a layout is keyed by identity
            float w = 1;
            for (int p = 0; p < l.getPageCount(); p++) {
                w = Math.max(w, l.getPage(p).getWidth());
            }
            widestLayout = l;
            widest = w;
        }
        return widest;
    }

    /// Fills the cached page tops when the layout, zoom, row size or gap changed. Each page's
    /// top was summed over every row above it, and the widest page over every page, on every
    /// call: painting walks the pages, so a 24,000 page document took minutes per
    /// frame. A layout is never changed once built, so its identity keys the cache.
    private void geometry() {
        DocumentLayout l = getLayout();
        float s = getScale();
        int a = across();
        int g = gap();
        int n = l.getPageCount();
        if (geoTops != null && l == geoLayout && Float.floatToIntBits(s) == Float.floatToIntBits(geoScale) && a == geoAcross && g == geoGap //NOPMD CompareObjectsWithEquals - a layout is keyed by identity
                && n == geoTops.length) {
            return;
        }
        int[] tops = new int[n];
        int y = g;
        for (int row = 0; row < n; row += a) {
            int h = 0;
            int end = Math.min(n, row + a);
            for (int p = row; p < end; p++) {
                tops[p] = y;
                h = Math.max(h, Math.round(l.getPage(p).getHeight() * s));
            }
            y += h + g;
        }
        geoLayout = l;
        geoScale = s;
        geoAcross = a;
        geoGap = g;
        geoTops = tops;
        geoEnd = y;
    }

    private int pageWidthPx() {
        return Math.round(widestPage() * getScale());
    }

    private int pageWidthPx(int page) {
        return Math.round(getLayout().getPage(page).getWidth() * getScale());
    }

    private int pageHeightPx(int page) {
        return Math.round(getLayout().getPage(page).getHeight() * getScale());
    }

    /// Told when what the view shows moves: a scroll, a zoom or a new layout.
    void setViewportListener(Runnable l) {
        viewportListener = l;
    }

    private void viewportMoved() {
        describedChanged();
        if (viewportListener != null) {
            viewportListener.run();
        }
    }

    @Override
    protected void scrollChanged() {
        super.scrollChanged();
        viewportMoved();
    }

    /// Where a laid out item is, in the view's own coordinates at the current scroll.
    ///
    /// #### Parameters
    ///
    /// - `page`: the item's page
    ///
    /// - `item`: the item
    ///
    /// #### Returns
    ///
    /// `{x, y, width, height}` in pixels
    public int[] itemBounds(int page, LayoutItem item) {
        float scale = getScale();
        int x = pageLeft(page) + Math.round(item.x * scale) - getOffsetX();
        int y = pageTop(page) + Math.round(item.y * scale) - getOffsetY();
        return new int[] {x, y, Math.max(1, Math.round(item.width * scale)),
            Math.max(1, Math.round(item.height * scale))};
    }

    // how many pages share a row; one unless the pages are arranged across
    private int across() {
        if (chromeless || reflow) {
            return 1;
        }
        int n = getLayout().getPageCount();
        return pagesAcross <= 0 ? Math.max(1, n) : Math.max(1, Math.min(pagesAcross, Math.max(1, n)));
    }

    private int pageLeft(int page) {
        if (chromeless || reflow) {
            return 0;
        }
        int a = across();
        if (a == 1) {
            return Math.max(gap(), (getContentWidth() - pageWidthPx(page)) / 2);
        }
        int col = page % a;
        int row = page - col;
        int w = 0;
        for (int p = row; p < row + a && p < getLayout().getPageCount(); p++) {
            w += pageWidthPx(p) + gap();
        }
        int x = Math.max(gap(), (getContentWidth() - w + gap()) / 2);
        for (int p = row; p < page; p++) {
            x += pageWidthPx(p) + gap();
        }
        return x;
    }

    private int pageTop(int page) {
        geometry();
        if (page < 0) {
            return gap();
        }
        if (page >= geoTops.length) {
            // past the last page: where the next row would start
            return geoEnd;
        }
        return geoTops[page];
    }

    // the page whose cell holds a point in content coordinates
    private int pageAtPoint(int cx, int cy) {
        int n = getLayout().getPageCount();
        int a = across();
        int row = 0;
        while (row + a < n && cy >= pageTop(row + a) - gap() / 2) {
            row += a;
        }
        int page = row;
        while (page + 1 < n && page + 1 < row + a && cx >= pageLeft(page + 1) - gap() / 2) {
            page++;
        }
        return page;
    }

    /// Arranges the pages in rows of a number of pages each: one stacks them vertically, two
    /// shows them in pairs, and zero or less puts every page in one row to scroll side to
    /// side. Reflowed and chromeless views always show one page per row.
    ///
    /// #### Parameters
    ///
    /// - `value`: pages per row, or zero for one row
    public void setPagesAcross(int value) {
        if (pagesAcross != value) {
            pagesAcross = value;
            setShouldCalcPreferredSize(true);
            repaint();
        }
    }

    /// The pages per row; zero puts every page in one row.
    ///
    /// #### Returns
    ///
    /// pages per row
    public int getPagesAcross() {
        return pagesAcross;
    }

    /// Shows formatting marks: a pilcrow at the end of each paragraph, a dot for each space
    /// and an arrow for each tab. The marks are painted only; they never print or save.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to show the marks
    public void setShowMarks(boolean value) {
        showMarks = value;
        repaint();
    }

    /// True while formatting marks are shown.
    ///
    /// #### Returns
    ///
    /// true when shown
    public boolean isShowMarks() {
        return showMarks;
    }

    private void countMark(String paragraphId, int at) {
        if (marksSeen.add(paragraphId + ":" + at)) {
            marksPainted++;
        }
    }

    private void paintMarks(Graphics g, LayoutItem it, boolean paragraphEnd, int left, int top, float scale) {
        if (it.kind != LayoutItem.TEXT || it.text == null) {
            return;
        }
        g.setColor(MARKS);
        int x0 = left + Math.round(it.x * scale);
        int base = top + Math.round(it.baseline * scale);
        int lineTop = top + Math.round(it.y * scale);
        int h = Math.max(4, base - lineTop);
        int dot = Math.max(1, Math.round(scale * 1.2f));
        String s = it.text;
        if (s.length() == 0 && it.paragraphId != null && it.width > 0) {
            // a tab is laid out as an empty run as wide as the gap it opens
            Paragraph p = model.findParagraph(it.paragraphId);
            if (p != null && it.start < p.text.length() && p.text.plainText().charAt(it.start) == '\t') {
                countMark(it.paragraphId, it.start);
                int mid = base - h / 3;
                int r = Math.max(x0 + 3, x0 + Math.round(it.width * scale) - 2);
                g.drawLine(x0 + 1, mid, r, mid);
                g.drawLine(r, mid, r - h / 4, mid - h / 4);
                g.drawLine(r, mid, r - h / 4, mid + h / 4);
            }
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != ' ' && c != '\t') {
                continue;
            }
            countMark(it.paragraphId, it.start + i);
            int a = x0 + offset(it, i, scale);
            int b = x0 + offset(it, i + 1, scale);
            int mid = base - h / 3;
            if (c == ' ') {
                g.fillRect((a + b - dot) / 2, mid - dot / 2, dot, dot);
            } else {
                int r = Math.max(a + 3, b - 2);
                g.drawLine(a + 1, mid, r, mid);
                g.drawLine(r, mid, r - h / 4, mid - h / 4);
                g.drawLine(r, mid, r - h / 4, mid + h / 4);
            }
        }
        if (paragraphEnd) {
            countMark(it.paragraphId, -1);
            int x = x0 + Math.round(it.width * scale) + dot * 2;
            int w = Math.max(4, h / 2);
            g.fillArc(x, lineTop + (base - lineTop - h), w, w, 0, 360);
            g.fillRect(x + w / 2, lineTop + (base - lineTop - h), w / 2 + dot, dot);
            g.fillRect(x + w / 2, lineTop + (base - lineTop - h), dot, h);
            g.fillRect(x + w, lineTop + (base - lineTop - h), dot, h);
        }
    }

    @Override
    protected void layoutSurface(int width, int height) {
        // no headers
    }

    @Override
    protected int getContentWidth() {
        int a = across();
        if (a > 1) {
            int w = gap();
            for (int p = 0; p < a; p++) {
                w += pageWidthPx(p) + gap();
            }
            return Math.max(getWidth(), w);
        }
        return Math.max(getWidth(), pageWidthPx() + 2 * gap());
    }

    @Override
    protected int getContentHeight() {
        return pageTop(getLayout().getPageCount());
    }

    @Override
    protected boolean zoomBy(float factor, int x, int y) {
        setZoom(zoom * factor);
        return true;
    }

    // ------------------------------------------------------------------ painting

    /// Underlines spelling and grammar problems with a wavy line, red for spelling and blue
    /// for grammar.
    ///
    /// #### Parameters
    ///
    /// - `p`: the proofreader, or null to stop
    public void setProofreader(Proofreader p) {
        proofreader = p;
        repaint();
    }

    /// The proofreader underlining problems.
    ///
    /// #### Returns
    ///
    /// the proofreader, or null
    public Proofreader getProofreader() {
        return proofreader;
    }

    /// The problem under a text position, with spelling suggestions, for a menu of fixes.
    ///
    /// #### Parameters
    ///
    /// - `at`: the position
    ///
    /// - `max`: the most suggestions
    ///
    /// #### Returns
    ///
    /// the issue, or null when there is none or no proofreader
    public ProofIssue proofIssueAt(TextPosition at, int max) {
        Paragraph p = at == null || proofreader == null ? null
                : model.findParagraph(at.paragraphId);
        return p == null ? null : proofreader.issueAt(p.text.plainText(), at.offset, max);
    }

    /// Replaces the range of a problem with one of its suggestions, as one undoable edit.
    ///
    /// #### Parameters
    ///
    /// - `paragraphId`: the paragraph the issue was found in
    ///
    /// - `issue`: the issue
    ///
    /// - `replacement`: the text to put in its place
    public void applySuggestion(String paragraphId, ProofIssue issue, String replacement) {
        TextPosition a = new TextPosition(paragraphId, issue.start);
        model.beginGroup();
        try {
            TextPosition end = model.delete(a, new TextPosition(paragraphId, issue.end));
            setCaret(model.insertText(end, replacement, null));
        } finally {
            model.endGroup();
        }
    }

    @Override
    protected void paintContent(Graphics g, int x, int y) {
        paintTexts.clear();
        paintOrder = null;
        marksPainted = 0;
        marksSeen.clear();
        if (!model.getDocument().comments.isEmpty()) {
            paintOrder = new ArrayList<String>();
            DocumentModel.collectIds(model.getDocument().blocks, paintOrder);
        }
        if (!chromeless) {
            // the theme's when it styles this UIID, dark mode included; otherwise the
            // platform's dark setting (null when the platform cannot tell). A reflowed view is
            // one continuous sheet with no desk: its sheets are cut to the height the view had
            // when the text was laid out, and a phone's keyboard going down makes the view
            // taller than that, so what shows below the last one is more of the sheet
            if (reflow) {
                g.setColor(0xffffff);
            } else if (UIManager.getInstance().isThemeStyleDefined(getUIID())) {
                g.setColor(getStyle().getBgColor());
            } else {
                g.setColor(Boolean.TRUE.equals(Display.getInstance().isDarkMode()) ? DESK_DARK : DESK);
            }
            // the whole viewport, not just the pages' extent: a short document leaves the rest of
            // it otherwise showing whatever is behind the view
            g.fillRect(x, y, Math.max(getContentWidth(), getOffsetX() + getWidth()),
                    Math.max(getContentHeight(), getOffsetY() + getHeight()));
        }
        DocumentLayout l = getLayout();
        float scale = getScale();
        int clipY = g.getClipY();
        int clipH = g.getClipHeight();
        TextPosition[] sel = getSelection();
        // while a drawing's text is edited its own caret is the only one: the body caret
        // stayed in the drawing's anchor paragraph and was painted too, a second, short caret
        // above a text box title that typing did not go to
        float[] caretRect = bodyCaretRect(l, sel);
        for (int p = 0; p < l.getPageCount(); p++) {
            int top = y + pageTop(p);
            int pw = pageWidthPx(p);
            int ph = pageHeightPx(p);
            int left = x + pageLeft(p);
            if (top > clipY + clipH || top + ph < clipY) {
                continue;
            }
            if (reflow) {
                g.setColor(0xffffff);
                g.fillRect(left, top, pw, ph);
            } else if (!chromeless) {
                g.setColor(PAGE_EDGE);
                g.fillRect(left + 1, top + 1, pw + 1, ph + 1);
                g.setColor(0xffffff);
                g.fillRect(left, top, pw, ph);
            }
            List<LayoutItem> items = l.getPage(p).getItems();
            for (int i = 0; i < items.size(); i++) {
                LayoutItem it = items.get(i);
                LayoutItem next = i + 1 < items.size() ? items.get(i + 1) : null;
                paintLastOnLine = next == null || next.paragraphId == null
                        || !next.paragraphId.equals(it.paragraphId) || Math.abs(next.baseline - it.baseline) > 0.5f;
                paintItem(g, it, left, top, scale);
                if (showMarks) {
                    paintMarks(g, it, next == null || next.paragraphId == null
                            || !next.paragraphId.equals(it.paragraphId), left, top, scale);
                }
            }
            paintFindMatches(g, l, p, left, top, scale);
            // a selected object shows its frame and handles; the one character of text selected
            // with it would otherwise tint the whole drawing
            if (sel != null && objectSelection.isEmpty()) {
                paintSelection(g, l, p, sel, left, top, scale, model.getDocument().blocks);
            }
            if (p == 0 && hint != null && isEmptyDocument()) {
                paintHint(g, l, left, top, scale);
            }
            if (caretRect != null && (int) caretRect[0] == p) {
                g.setColor(CARET);
                // a caret in turned text lies across its line: as wide as the line, one point high
                boolean across = caretRect.length > 4 && caretRect[4] > 0;
                g.fillRect(left + Math.round(caretRect[1] * scale), top
                        + Math.round(caretRect[2] * scale),
                        across ? Math.max(1, Math.round(caretRect[4] * scale)) : Math.max(1, Math.round(scale)),
                        across ? Math.max(1, Math.round(scale)) : Math.max(1, Math.round(caretRect[3] * scale)));
            }
        }
    }

    // the body caret paintContent draws, or null when none is drawn
    float[] bodyCaretRect(DocumentLayout l, TextPosition[] sel) {
        return shapeEditId == null && caret != null && sel == null && caretOn && editable && hasFocus()
                && com.codename1.ui.Desktop.getInstance().isWindowFocused(this)
                ? l.caretRect(caret) : null;
    }

    // how many carets a paint draws: the body's and the edited drawing's
    int paintedCaretCount() {
        return (bodyCaretRect(getLayout(), getSelection()) != null ? 1 : 0)
                + (getShapeCaretLine() != null ? 1 : 0);
    }

    private void paintHint(Graphics g, DocumentLayout l, int left, int top, float scale) {
        float[] r = l.caretRect(new TextPosition(((Paragraph) model.getBlock(0)).id, 0));
        if (r == null || r[0] != 0) {
            return;
        }
        int lineH = Math.max(1, Math.round(r[3] * scale));
        Font f = Font.isNativeFontSchemeSupported()
                ? Font.createTrueTypeFont("native:MainRegular").derive(lineH * 0.78f, Font.STYLE_PLAIN)
                : Font.getDefaultFont();
        Font old = g.getFont();
        g.setFont(f);
        g.setColor(HINT);
        g.drawString(hint, left + Math.round(r[1] * scale) + Math.max(2, lineH / 6),
                top + Math.round(r[2] * scale) + (lineH - f.getHeight()) / 2);
        g.setFont(old);
    }

    private static final int HINT = 0x9aa0aa;

    private void paintItem(Graphics g, LayoutItem it, int left, int top, float scale) {
        int x = left + Math.round(it.x * scale);
        int y = top + Math.round(it.y * scale);
        int w = Math.max(1, Math.round(it.width * scale));
        int h = Math.max(1, Math.round(it.height * scale));
        switch (it.kind) {
            case LayoutItem.FILL:
                g.setColor(it.color);
                g.fillRect(x, y, w, h);
                break;
            case LayoutItem.LINE:
                if (it.color == LayoutItem.GRIDLINE && !gridlines) {
                    break;
                }
                g.setColor(it.color & 0xffffff);
                g.drawLine(x, y, left + Math.round((it.x + it.width) * scale),
                        top + Math.round((it.y + it.height) * scale));
                break;
            case LayoutItem.TEXT:
                paintText(g, it, x, top + Math.round(it.baseline * scale), scale);
                break;
            case LayoutItem.PICTURE:
                paintPicture(g, it.picture, x, y, w, h);
                if (objectSelection.contains(it.picture.id)) {
                    paintObjectFrame(g, x, y, w, h);
                }
                break;
            case LayoutItem.COMPONENT:
                paintComponentBox(g, it, x, y, w, h);
                break;
            case LayoutItem.WATERMARK:
                painter().paintWatermark(g, it, x, y, w, h, scale);
                break;
            default:
                break;
        }
    }

    /// Paints an embedded component's box: its snapshot, or a frame naming its type. A subclass
    /// that hosts live components paints them here.
    ///
    /// #### Parameters
    ///
    /// - `g`: the graphics
    ///
    /// - `item`: the laid out component
    ///
    /// - `x`: the box's left edge in pixels
    ///
    /// - `y`: its top edge
    ///
    /// - `w`: its width
    ///
    /// - `h`: its height
    protected void paintComponentBox(Graphics g, LayoutItem item, int x, int y, int w, int h) {
        Picture snap = item.component.toPicture("snapshot:" + item.component.type);
        if (snap != null) {
            paintPicture(g, snap, x, y, w, h);
            return;
        }
        if (EmbeddedComponents.get(item.component.type) != null) {
            // rendered once per size and kept: rendering builds the component, far too
            // much work for every frame
            Image img = embedPictures.get(item.component);
            if (img == null || img.getWidth() != w || img.getHeight() != h) {
                img = EmbeddedComponents.render(item.component, w, h);
                embedPictures.put(item.component, img);
            }
            g.drawImage(img, x, y);
            g.setColor(PAGE_EDGE);
            g.drawRect(x, y, w - 1, h - 1);
            return;
        }
        g.setColor(0xf3f5f7);
        g.fillRect(x, y, w, h);
        g.setColor(PAGE_EDGE);
        g.drawRect(x, y, w - 1, h - 1);
    }

    private void paintPicture(Graphics g, Picture p, int x, int y, int w, int h) {
        painter().paintPicture(g, p, x, y, w, h);
    }

    /// The painter of the current layout's measurer, made again when the measurer changes.
    private LayoutPainter painter() {
        Measurer m = getLayout().getMeasurer();
        if (painter == null || painter.getMeasurer() != m) { //NOPMD CompareObjectsWithEquals - a different measurer instance, not an equal one
            painter = new LayoutPainter(m);
            painter.setInkHidden(inkHidden);
            painter.setGridlines(gridlines);
        }
        painter.setNumerals(numerals);
        return painter;
    }

    private void paintText(Graphics g, LayoutItem it, int x, int baseline, float scale) {
        String s = it.text;
        if (s == null || s.length() == 0) {
            return;
        }
        TextStyle st = it.style;
        if (painter().isInvisible(it)) {
            return;
        }
        // rounded down: a font drawn a pixel larger than the size it was measured at spills
        // each word into the space after it and glues short gaps shut ("Westrecovered")
        int px = Math.max(1, (int) (PdfMeasurer.drawnSize(st) * scale + 0.001f));
        Font f = font(st, px);
        Revision r = MARKUP_ALL.equals(markup) ? st.revision : null;
        int color = r == null ? st.color : r.isDeletion() ? DELETE_COLOR : INSERT_COLOR;
        if (paintOrder != null && it.paragraphId != null && showComments) {
            paintComments(g, it, scale, x, baseline - f.getAscent(), f.getHeight());
        }
        g.setFont(f);
        painter().drawGlyphs(g, it, x, baseline - f.getAscent(), scale, color);
        // a space inside the run is the run's own, so a line under it carries on to the next
        // word; only the line's last item stops at its last glyph
        int textW = offset(it, paintLastOnLine ? rtrim(s).length() : s.length(), scale);
        int thick = Math.max(1, px / 14);
        // a revision mark starts after the spaces that open its run: struck through, the
        // space before a deleted word reads as no space at all ("Westrecovered"). Words carry
        // their own trailing spaces, so only a run's start has leading ones, and the mark
        // stays unbroken between the words of a run
        int lead = 0;
        while (lead < s.length() && s.charAt(lead) == ' ') {
            lead++;
        }
        int markX = x + offset(it, lead, scale);
        int markW = textW - (markX - x);
        if (st.underline || st.link != null && st.link.length() > 0) {
            LayoutPainter.underline(g, st, x, baseline + Math.max(1, px / 8), textW, thick);
        } else if (r != null && !r.isDeletion() && markW > 0) {
            g.fillRect(markX, baseline + Math.max(1, px / 8), markW, thick);
        }
        if (st.strike) {
            LayoutPainter.strike(g, st, x, baseline - px / 3, textW, thick);
        } else if (r != null && r.isDeletion() && markW > 0) {
            g.fillRect(markX, baseline - px / 3, markW, thick);
        }
        if (proofreader != null && it.paragraphId != null) {
            paintIssues(g, it, scale, x, baseline + Math.max(2, px / 6), Math.max(2, px / 8));
        }
    }

    private void paintIssues(Graphics g, LayoutItem it, float scale, int x, int y, int amp) {
        String text = paintTexts.get(it.paragraphId);
        if (text == null) {
            Paragraph p = model.findParagraph(it.paragraphId);
            text = p == null ? "" : p.text.plainText();
            paintTexts.put(it.paragraphId, text);
        }
        int from = it.start;
        int to = from + it.text.length();
        for (ProofIssue i : proofreader.check(text)) {
            if (i.end <= from || i.start >= to) {
                continue;
            }
            int a = Math.max(i.start, from) - from;
            int b = Math.min(i.end, to) - from;
            int x0 = x + offset(it, a, scale);
            int x1 = x + offset(it, b, scale);
            g.setColor(i.isSpelling() ? SPELLING_COLOR : GRAMMAR_COLOR);
            wave(g, x0, x1, y, amp);
        }
    }

    private int offset(LayoutItem it, int chars, float scale) {
        return painter().offset(it, chars, scale);
    }

    private void paintComments(Graphics g, LayoutItem it, float scale, int x, int y, int h) {
        int p = paintOrder.indexOf(it.paragraphId);
        int from = it.start;
        int to = from + it.text.length();
        for (Comment c : model.getDocument().comments) {
            int[] r = DocumentModel.commentRange(c, paintOrder, p, Integer.MAX_VALUE);
            if (r == null || r[1] <= from || r[0] >= to) {
                continue;
            }
            int a = Math.max(r[0], from) - from;
            int b = Math.min(r[1], to) - from;
            int x0 = x + offset(it, a, scale);
            int x1 = x + offset(it, b, scale);
            g.setColor(c.resolved ? RESOLVED_COMMENT_COLOR : COMMENT_COLOR);
            g.fillRect(x0, y, Math.max(1, x1 - x0), h);
        }
    }

    /// The review comments over the caret.
    ///
    /// #### Returns
    ///
    /// the comments, empty when there is no caret
    public List<Comment> getCommentsAtCaret() {
        return caret == null ? new ArrayList<Comment>() : model.commentsAt(caret);
    }

    /// Adds a review comment over the selection, by the model's author.
    ///
    /// #### Parameters
    ///
    /// - `text`: the comment
    ///
    /// #### Returns
    ///
    /// the comment, or null when nothing is selected
    public Comment commentSelection(String text) {
        TextPosition[] sel = getSelection();
        return sel == null ? null : model.addComment(sel[0], sel[1], text);
    }

    private static void wave(Graphics g, int x0, int x1, int y, int amp) {
        boolean up = true;
        for (int x = x0; x < x1; x += amp) {
            int nx = Math.min(x1, x + amp);
            g.drawLine(x, up ? y + amp : y, nx, up ? y : y + amp);
            up = !up;
        }
    }

    private static String rtrim(String s) {
        return LayoutPainter.rtrim(s);
    }

    /// The platform font text of a style is drawn in, at a pixel size.
    ///
    /// #### Parameters
    ///
    /// - `style`: the style
    ///
    /// - `px`: the size in pixels
    ///
    /// #### Returns
    ///
    /// the font
    protected Font font(TextStyle style, int px) {
        return measurer instanceof ScreenMeasurer ? ((ScreenMeasurer) measurer).font(style, px)
                : screenFonts.font(style, px);
    }

    private static final int FIND_MATCH = 0xffc107;
    private TextPosition[] findMatches = new TextPosition[0];

    /// Highlights the ranges a find matched, until it is given an empty array or null.
    ///
    /// #### Parameters
    ///
    /// - `ranges`: (from, to) pairs of positions, each pair within one paragraph of the body
    public void setFindMatches(TextPosition[] ranges) {
        if (ranges == null) {
            findMatches = new TextPosition[0];
        } else {
            findMatches = new TextPosition[ranges.length - ranges.length % 2];
            System.arraycopy(ranges, 0, findMatches, 0, findMatches.length);
        }
        repaint();
    }

    /// The ranges a find highlights now.
    ///
    /// #### Returns
    ///
    /// a copy of the (from, to) pairs, empty when nothing is highlighted
    public TextPosition[] getFindMatches() {
        TextPosition[] out = new TextPosition[findMatches.length];
        System.arraycopy(findMatches, 0, out, 0, out.length);
        return out;
    }

    // every match a translucent amber wash, under the selection, as find marks them in Word
    private void paintFindMatches(Graphics g, DocumentLayout l, int page, int left, int top, float scale) {
        if (findMatches.length == 0) {
            return;
        }
        List<Block> blocks = model.getDocument().blocks;
        for (int i = 0; i + 1 < findMatches.length; i += 2) {
            paintRange(g, l, page, new TextPosition[] {findMatches[i], findMatches[i + 1]}, left, top,
                    scale, blocks, FIND_MATCH, 110);
        }
    }

    private void paintSelection(Graphics g, DocumentLayout l, int page, TextPosition[] sel,
            int left, int top, float scale, List<Block> story) {
        paintRange(g, l, page, sel, left, top, scale, story, SELECTION, 80);
    }

    private void paintRange(Graphics g, DocumentLayout l, int page, TextPosition[] sel,
            int left, int top, float scale, List<Block> story, int color, int wash) {
        List<String> order = new ArrayList<String>();
        DocumentModel.collectIds(story, order);
        int a = order.indexOf(sel[0].paragraphId);
        int b = order.indexOf(sel[1].paragraphId);
        if (a < 0 || b < 0) {
            return;
        }
        g.setColor(color);
        int alpha = g.getAlpha();
        g.setAlpha(wash);
        for (LayoutItem it : l.getPage(page).getItems()) {
            if (it.paragraphId == null || it.kind == LayoutItem.FILL
                    || it.kind == LayoutItem.LINE) {
                continue;
            }
            int k = order.indexOf(it.paragraphId);
            if (k < a || k > b) {
                continue;
            }
            int len = it.kind == LayoutItem.TEXT ? it.text.length() : 1;
            int from = k == a ? Math.max(0, sel[0].offset - it.start) : 0;
            int to = k == b ? Math.min(len, sel[1].offset - it.start) : len;
            if (to <= from && !(len == 0 && k > a && k <= b)) {
                continue;
            }
            if (it.turn != 0) {
                // turned text: the selected run lies along the item, down or up the page
                float a0 = it.kind == LayoutItem.TEXT && len > 0
                        ? l.getMeasurer().width(it.text.substring(0, from), it.style) : 0;
                float a1 = it.kind == LayoutItem.TEXT && len > 0
                        ? l.getMeasurer().width(it.text.substring(0, to), it.style) : it.height;
                float y0 = it.turn == 90 ? it.y + a0 : it.y + it.height - a1;
                float y1 = it.turn == 90 ? it.y + a1 : it.y + it.height - a0;
                int ya = Math.round(y0 * scale);
                int yb = Math.round(y1 * scale);
                g.fillRect(left + Math.round(it.x * scale), top + ya, Math.round(it.width * scale),
                        Math.max(2, yb - ya));
                continue;
            }
            float x0 = it.x;
            float x1 = it.x + it.width;
            if (it.kind == LayoutItem.TEXT && len > 0) {
                x0 = it.x + l.getMeasurer().width(it.text.substring(0, from), it.style);
                x1 = it.x + l.getMeasurer().width(it.text.substring(0, to), it.style);
            }
            // both edges rounded, never an edge and a width: adjacent words then share an edge
            // exactly, where a rounded width overlapped by a pixel and doubled the tint there
            int xa = Math.round(x0 * scale);
            int xb = Math.round(x1 * scale);
            g.fillRect(left + xa, top + Math.round(it.y * scale), Math.max(2, xb - xa),
                    Math.round(it.height * scale));
        }
        g.setAlpha(alpha);
    }

    // ------------------------------------------------------------------ pointer

    /// Receives the strokes drawn while an ink tool is active.
    public interface InkListener {
        /// A stroke was drawn: a drag, or a tap as a single point.
        ///
        /// #### Parameters
        ///
        /// - `page`: the page it was drawn on
        ///
        /// - `points`: x and y pairs, in points from the page's top left corner
        void inkStroke(int page, float[] points);
    }

    /// Turns ink mode on with a listener, or off with null. While it is on, every drag and
    /// tap on a page is a stroke handed to the listener instead of moving the caret.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener, or null
    public void setInkListener(InkListener l) {
        inkListener = l;
        inkPoints = null;
    }

    /// Whether ink mode is on.
    ///
    /// #### Returns
    ///
    /// true while an ink listener is set
    public boolean isInking() {
        return inkListener != null;
    }

    /// Hides or shows every ink drawing on the page.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to hide ink
    public void setInkHidden(boolean value) {
        inkHidden = value;
        if (painter != null) {
            painter.setInkHidden(value);
        }
        repaint();
    }

    /// Whether ink drawings are hidden.
    ///
    /// #### Returns
    ///
    /// true while ink is hidden
    public boolean isInkHidden() {
        return inkHidden;
    }

    // the page under a point and the point in that page's points
    private float[] pagePoint(int x, int y) {
        int cx = x + getOffsetX();
        int cy = y + getOffsetY();
        int page = pageAtPoint(cx, cy);
        float scale = getScale();
        return new float[] {page, (cx - pageLeft(page)) / scale, (cy - pageTop(page)) / scale};
    }

    private void inkAdd(int x, int y) {
        float[] p = pagePoint(x, y);
        if (inkPoints == null) {
            inkPoints = new float[64];
            inkCount = 0;
            inkPage = (int) p[0];
        }
        if (inkCount + 2 > inkPoints.length) {
            float[] grown = new float[inkPoints.length * 2];
            System.arraycopy(inkPoints, 0, grown, 0, inkCount);
            inkPoints = grown;
        }
        inkPoints[inkCount++] = p[1];
        inkPoints[inkCount++] = p[2];
    }

    private void inkFinish(boolean committed) {
        float[] pts = inkPoints;
        inkPoints = null;
        if (committed && pts != null && inkListener != null) {
            float[] exact = new float[inkCount];
            System.arraycopy(pts, 0, exact, 0, inkCount);
            inkListener.inkStroke(inkPage, exact);
        }
    }

    /// Receives a tap on a content control whose value is picked rather than typed: a drop-down
    /// list, a combo box, a date, a picture or a building block. A check box needs no listener;
    /// a tap toggles it.
    public interface ControlListener {
        /// The user tapped a content control.
        ///
        /// #### Parameters
        ///
        /// - `at`: the control's position in its paragraph
        ///
        /// - `control`: the control
        void controlTapped(TextPosition at, ContentControl control);
    }

    private ControlListener controlListener;

    /// Sets the listener told when a content control is tapped.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener, or null for none
    public void setControlListener(ControlListener l) {
        controlListener = l;
    }

    /// Toggles a tapped check box, or hands another tapped control to the listener.
    private boolean tapControl(TextPosition p) {
        Paragraph para = model.findParagraph(p.paragraphId);
        if (para == null) {
            return false;
        }
        int at = -1;
        if (p.offset < para.text.length() && para.text.objectAt(p.offset) instanceof ContentControl) {
            at = p.offset;
        } else if (p.offset > 0 && para.text.objectAt(p.offset - 1) instanceof ContentControl) {
            at = p.offset - 1;
        }
        if (at < 0) {
            return false;
        }
        ContentControl c = (ContentControl) para.text.objectAt(at);
        if (c.type == ContentControl.CHECK_BOX) {
            if (!c.lockContent) {
                model.replaceParagraph(para.withText(para.text.withObject(at, c.withChecked(!c.checked))));
            }
            return true;
        }
        if (controlListener != null && c.type != ContentControl.RICH_TEXT
                && c.type != ContentControl.PLAIN_TEXT && c.type != ContentControl.REPEATING_SECTION) {
            controlListener.controlTapped(new TextPosition(p.paragraphId, at), c);
            return true;
        }
        return false;
    }

    /// Receives a double click on an embedded component, so an application can open
    /// the component in an editor of its own. The page shows an embedded component as a
    /// picture and never passes it pointer events, so this is the way into one.
    public interface EmbedListener {
        /// The user asked to open an embedded component.
        ///
        /// #### Parameters
        ///
        /// - `at`: the component's position in its paragraph
        ///
        /// - `component`: the component
        void embedActivated(TextPosition at, EmbeddedComponent component);
    }

    /// Sets the listener told when an embedded component is double clicked.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener, or null for none
    public void setEmbedListener(EmbedListener l) {
        embedListener = l;
    }

    /// Forgets the pictures drawn for embedded components without a snapshot, so the next
    /// paint renders them again; call it after changing what such a component shows.
    public void refreshEmbeds() {
        embedPictures.clear();
        repaint();
    }

    /// The laid out embedded component under a point, or null.
    /// Receives a hyperlink the user followed from a linked picture or shape, so an
    /// application can open it in its own way (a bookmark link starts with `#`).
    public interface LinkListener {
        /// The user followed a hyperlink.
        ///
        /// #### Parameters
        ///
        /// - `link`: the link target
        void linkActivated(String link);
    }

    /// Sets the listener told when a linked picture or shape is followed: a tap in a
    /// read-only view, a double tap in an editable one. Without one an external link opens
    /// with `Display.execute`.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener, or null for none
    public void setLinkListener(LinkListener l) {
        linkListener = l;
    }

    private LinkListener linkListener;

    /// Follows a hyperlink the way a tap on a linked drawing does. Without a listener only an
    /// `http`, `https`, `mailto` or `tel` link is opened; any other scheme is ignored.
    ///
    /// #### Parameters
    ///
    /// - `link`: the target
    public void followLink(String link) {
        if (link == null || link.length() == 0) {
            return;
        }
        if (linkListener != null) {
            linkListener.linkActivated(link);
        } else if (com.codename1.impl.office.OfficeLinks.isSafeExternal(link)) {
            // only web, mail and phone links leave the document: file:, javascript: or a custom
            // scheme from a hostile document would otherwise launch something with one tap
            Display.getInstance().execute(link);
        }
    }

    // ------------------------------------------------------------------ object selection

    // the frame and eight round handles a selected object shows, as Slides and Draw draw them
    private static void paintObjectFrame(Graphics g, int x, int y, int w, int h) {
        g.setColor(INSERT_COLOR);
        g.drawRect(x, y, w - 1, h - 1);
        int r = Math.max(3, Display.getInstance().convertToPixels(1.6f));
        for (int i = 0; i < 9; i++) {
            if (i == 4) {
                continue;
            }
            int px = x + (i % 3) * (w - 1) / 2;
            int py = y + (i / 3) * (h - 1) / 2;
            g.setColor(0xffffff);
            g.fillArc(px - r, py - r, r * 2, r * 2, 0, 360);
            g.setColor(INSERT_COLOR);
            g.drawArc(px - r, py - r, r * 2, r * 2, 0, 360);
        }
    }

    // the size the view had when a selected object was last revealed
    private int revealedW = -1;
    private int revealedH = -1;

    /// Keeps a selected object in view when the view changes size, as it does when a panel
    /// beside it opens for that object.
    @Override
    protected void laidOut() {
        super.laidOut();
        if (objectSelection.isEmpty() || (getWidth() == revealedW && getHeight() == revealedH)) {
            return;
        }
        revealedW = getWidth();
        revealedH = getHeight();
        String id = objectSelection.get(0);
        DocumentLayout l = getLayout();
        for (int p = 0; p < l.getPageCount(); p++) {
            for (LayoutItem it : l.getPage(p).getItems()) {
                if (it.kind == LayoutItem.PICTURE && it.picture != null && id.equals(it.picture.id)) {
                    revealItem(p, it);
                    return;
                }
            }
        }
    }

    // scrolls the least distance that shows the whole of an object with a margin, or its top
    // when it is taller than the view
    private void revealItem(int page, LayoutItem it) {
        if (getHeight() <= 0) {
            return;
        }
        float scale = getScale();
        int margin = Display.getInstance().convertToPixels(4);
        int top = pageTop(page) + Math.round(it.y * scale) - margin;
        int bottom = pageTop(page) + Math.round((it.y + it.height) * scale) + margin;
        int y = getOffsetY();
        if (top < y || bottom - top > getHeight()) {
            scrollTo(getOffsetX(), Math.max(0, Math.min(getMaxOffsetY(), top)));
        } else if (bottom > y + getHeight()) {
            scrollTo(getOffsetX(), Math.max(0, Math.min(getMaxOffsetY(), bottom - getHeight())));
        }
    }

    // ids of the floating drawings selected as objects, in the order they were picked
    private final List<String> objectSelection = new ArrayList<String>();

    // the floating picture drawn under a point, topmost first, or null; a tap on text over a
    // picture behind it is for the text, so those are left to Select objects
    private LayoutItem floatingPictureAt(int x, int y) {
        DocumentLayout l = getLayout();
        if (l.getPageCount() == 0) {
            return null;
        }
        int cx = x + getOffsetX();
        int cy = y + getOffsetY();
        int page = pageAtPoint(cx, cy);
        float scale = getScale();
        float lx = (cx - pageLeft(page)) / scale;
        float ly = (cy - pageTop(page)) / scale;
        List<LayoutItem> items = l.getPage(page).getItems();
        for (int i = items.size() - 1; i >= 0; i--) {
            LayoutItem it = items.get(i);
            if (it.kind == LayoutItem.PICTURE && it.picture != null && it.paragraphId != null
                    && it.picture.isFloating() && !Picture.BEHIND.equals(it.picture.wrap)
                    && lx >= it.x && lx < it.x + it.width && ly >= it.y && ly < it.y + it.height) {
                return it;
            }
        }
        return null;
    }

    // a view nobody shows does not hear the model change, so its layout may be stale
    private void syncLayout() {
        if (!listening) {
            layout = null;
        }
    }

    // the laid out item of a floating picture, or null when it is not on any page
    private LayoutItem objectItem(String id) {
        DocumentLayout l = getLayout();
        for (int p = 0; p < l.getPageCount(); p++) {
            if (!l.mayHoldFloat(p)) {
                continue;
            }
            for (LayoutItem it : l.getPage(p).getItems()) {
                if (it.kind == LayoutItem.PICTURE && it.picture != null && it.paragraphId != null
                        && it.picture.isFloating() && id.equals(it.picture.id)) {
                    return it;
                }
            }
        }
        return null;
    }

    /// Selects the floating drawing drawn under a point as an object, as a tap does: with
    /// `add` the drawing joins the selected set (or leaves it when already there), otherwise it
    /// becomes the only one.
    ///
    /// #### Parameters
    ///
    /// - `x`: in the component's coordinates
    ///
    /// - `y`: in the component's coordinates
    ///
    /// - `add`: true to add to the set, as Ctrl or Shift does
    ///
    /// #### Returns
    ///
    /// true when a floating drawing was under the point
    public boolean selectObjectAt(int x, int y, boolean add) {
        LayoutItem it = floatingPictureAt(x, y);
        if (it == null) {
            return false;
        }
        String id = it.picture.id;
        if (!add) {
            objectSelection.clear();
            objectSelection.add(id);
        } else if (!objectSelection.remove(id)) {
            objectSelection.add(id);
        }
        // a key typed now acts on the objects, never through the text input handle
        stopInput();
        setCaret(new TextPosition(it.paragraphId, it.start));
        repaint();
        return true;
    }

    /// Selects every floating drawing in the document as one set of objects.
    ///
    /// #### Returns
    ///
    /// the number selected
    public int selectObjects() {
        objectSelection.clear();
        syncLayout();
        DocumentLayout l = getLayout();
        LayoutItem first = null;
        int firstPage = 0;
        for (int p = 0; p < l.getPageCount(); p++) {
            if (!l.mayHoldFloat(p)) {
                continue;
            }
            for (LayoutItem it : l.getPage(p).getItems()) {
                if (it.kind == LayoutItem.PICTURE && it.picture != null && it.paragraphId != null
                        && it.picture.isFloating() && !objectSelection.contains(it.picture.id)) {
                    objectSelection.add(it.picture.id);
                    if (first == null) {
                        first = it;
                        firstPage = p;
                    }
                }
            }
        }
        if (first != null) {
            stopInput();
            // the first object is the text selection too, as a click selects an object
            setSelection(new TextPosition(first.paragraphId, first.start),
                    new TextPosition(first.paragraphId, first.start + 1));
            // the selection reveals its text, which can leave the top of the object off screen
            revealItem(firstPage, first);
            revealedW = getWidth();
            revealedH = getHeight();
        }
        repaint();
        return objectSelection.size();
    }

    /// The ids of the floating drawings selected as objects, in the order they were picked.
    ///
    /// #### Returns
    ///
    /// a copy of the set; empty when none
    public List<String> getSelectedObjects() {
        return new ArrayList<String>(objectSelection);
    }

    /// Empties the selected set of objects.
    public void clearObjectSelection() {
        if (!objectSelection.isEmpty()) {
            objectSelection.clear();
            repaint();
        }
    }

    // the selected objects that are still laid out, last in the document first so removing
    // one never moves the offset of another in the same paragraph
    private List<LayoutItem> selectedItems() {
        syncLayout();
        List<LayoutItem> out = new ArrayList<LayoutItem>();
        for (String id : objectSelection) {
            LayoutItem it = objectItem(id);
            if (it != null) {
                int i = 0;
                while (i < out.size() && !(out.get(i).paragraphId.equals(it.paragraphId)
                        && out.get(i).start < it.start)) {
                    i++;
                }
                out.add(i, it);
            }
        }
        return out;
    }

    // the picture at a laid out item's place in the model, or null when it moved
    private Picture modelPicture(LayoutItem it) {
        Paragraph para = model.findParagraph(it.paragraphId);
        if (para == null || it.start >= para.text.length()) {
            return null;
        }
        Inline o = para.text.objectAt(it.start);
        return o instanceof Picture && ((Picture) o).id.equals(it.picture.id) ? (Picture) o : null;
    }

    // the item of the first box of the linked chain a box belongs to, which holds the
    // chain's whole text; the item itself when it is in no chain
    private LayoutItem chainHeadItem(LayoutItem it) {
        if (it == null || it.picture == null) {
            return it;
        }
        String head = getLayout().chainHead(it.picture.id);
        return head.equals(it.picture.id) ? it : objectItem(head);
    }

    private void replaceObject(LayoutItem it, Picture p) {
        Paragraph para = model.findParagraph(it.paragraphId);
        model.replaceParagraph(para.withText(para.text.withObject(it.start, p)));
    }

    private void removeObject(LayoutItem it) {
        Paragraph para = model.findParagraph(it.paragraphId);
        model.replaceParagraph(para.withText(para.text.delete(it.start, it.start + 1)));
    }

    /// Deletes every selected object.
    ///
    /// #### Returns
    ///
    /// the number deleted
    public int deleteSelectedObjects() {
        int n = 0;
        for (LayoutItem it : selectedItems()) {
            if (modelPicture(it) != null) {
                removeObject(it);
                n++;
            }
        }
        objectSelection.clear();
        repaint();
        return n;
    }

    /// Moves every selected object up or down together, as the arrow keys nudge them. A
    /// floating drawing is placed by its alignment and its offset below the anchor paragraph,
    /// so the move is vertical; an object never goes above its paragraph's top.
    ///
    /// #### Parameters
    ///
    /// - `dy`: points to move; negative moves up
    ///
    /// #### Returns
    ///
    /// the number moved
    public int moveSelectedObjects(float dy) {
        return moveSelectedObjects(0, dy);
    }

    /// Moves every selected object across and down together, as the arrow keys nudge them. A
    /// horizontal move gives an aligned drawing a horizontal offset from the column's left,
    /// starting where it is shown; nothing goes left of the column or above its paragraph.
    ///
    /// #### Parameters
    ///
    /// - `dx`: points to move; negative moves left
    ///
    /// - `dy`: points to move; negative moves up
    ///
    /// #### Returns
    ///
    /// the number moved
    public int moveSelectedObjects(float dx, float dy) {
        int n = 0;
        for (LayoutItem it : selectedItems()) {
            Picture p = modelPicture(it);
            if (p != null) {
                Picture moved = p.withWrap(p.wrap, p.align, Math.max(0, p.offsetY + dy), p.distance);
                if (dx != 0) {
                    moved = moved.withOffsetX(Math.max(0, columnX(it, p) + dx));
                }
                replaceObject(it, moved);
                n++;
            }
        }
        repaint();
        return n;
    }

    // a floating picture's shown distance from the left of its column: its own offset, or
    // where its alignment put it
    private float columnX(LayoutItem it, Picture p) {
        return p.hasOffsetX() ? p.offsetX : Math.max(0, it.x - getLayout().getPageSpec().left);
    }

    /// Groups the selected drawings into one floating drawing that moves, sizes and prints as
    /// one. The members keep their places relative to each other; the group takes the place of
    /// the first one picked, and the others leave the text.
    ///
    /// #### Returns
    ///
    /// the group's id, or null when fewer than two drawings are selected
    public String groupSelectedObjects() {
        List<LayoutItem> items = new ArrayList<LayoutItem>();
        List<LayoutItem> ordered = selectedItems();
        LayoutItem first = null;
        for (String id : objectSelection) {
            LayoutItem it = itemOf(ordered, id);
            if (it != null && it.picture.shape != null && modelPicture(it) != null) {
                items.add(it);
                if (first == null) {
                    first = it;
                }
            }
        }
        if (items.size() < 2) {
            return null;
        }
        float minX = first.x;
        float minY = first.y;
        float maxX = first.x + first.width;
        float maxY = first.y + first.height;
        for (LayoutItem it : items) {
            minX = Math.min(minX, it.x);
            minY = Math.min(minY, it.y);
            maxX = Math.max(maxX, it.x + it.width);
            maxY = Math.max(maxY, it.y + it.height);
        }
        // across, members are placed from their own offsets in the column, not from where the
        // layout drew them: the layout pulls a drawing that would cross the margin back inside,
        // and that correction must not become part of the group
        float minCol = Float.MAX_VALUE;
        for (LayoutItem it : items) {
            minCol = Math.min(minCol, columnX(it, modelPicture(it)));
        }
        DrawingShape[] members = new DrawingShape[items.size()];
        float[] boxes = new float[items.size() * 4];
        float groupWidth = 0;
        for (int i = 0; i < members.length; i++) {
            LayoutItem it = items.get(i);
            Picture p = modelPicture(it);
            members[i] = p.shape;
            boxes[i * 4] = columnX(it, p) - minCol;
            boxes[i * 4 + 1] = it.y - minY;
            boxes[i * 4 + 2] = p.width;
            boxes[i * 4 + 3] = p.height;
            groupWidth = Math.max(groupWidth, boxes[i * 4] + p.width);
        }
        Picture lead = modelPicture(first);
        Picture group = Picture.shape(model.newId('i'),
                DrawingShape.of(DrawingGraphic.group(members, boxes)), groupWidth, maxY - minY)
                .withWrap(lead.wrap, lead.align, Math.max(0, lead.offsetY + minY - first.y),
                        lead.distance).withOffsetX(Math.max(0, minCol));
        // last in the document first, all from the layout taken before any edit: removing a
        // later member never moves an earlier one, and the group replaces its lead in place
        for (LayoutItem it : ordered) {
            if (it == first) { //NOPMD CompareObjectsWithEquals - the same laid out item
                replaceObject(it, group);
            } else if (items.contains(it)) {
                removeObject(it);
            }
        }
        objectSelection.clear();
        objectSelection.add(group.id);
        repaint();
        return group.id;
    }

    private static LayoutItem itemOf(List<LayoutItem> items, String id) {
        for (LayoutItem it : items) {
            if (id.equals(it.picture.id)) {
                return it;
            }
        }
        return null;
    }

    /// Breaks every selected group back into its drawings, each floating at its place in the
    /// group, and selects them.
    ///
    /// #### Returns
    ///
    /// the number of groups broken up
    public int ungroupSelectedObjects() {
        int n = 0;
        List<String> picked = new ArrayList<String>();
        for (LayoutItem it : selectedItems()) {
            Picture g = modelPicture(it);
            if (g == null || g.shape == null || g.shape.graphic == null || !g.shape.graphic.isGroup()) {
                continue;
            }
            List<DrawingShape> members = g.shape.graphic.members();
            float[] boxes = g.shape.graphic.memberBoxes();
            Paragraph para = model.findParagraph(it.paragraphId);
            TextStyle st = para.text.styleAt(it.start);
            RichText t = para.text.delete(it.start, it.start + 1);
            float left = columnX(it, g);
            for (int i = members.size() - 1; i >= 0; i--) {
                Picture m = Picture.shape(model.newId('i'), members.get(i), boxes[i * 4 + 2],
                        boxes[i * 4 + 3]).withWrap(g.wrap, g.align, g.offsetY + boxes[i * 4 + 1],
                        g.distance).withOffsetX(left + boxes[i * 4]);
                t = t.insert(it.start, RichText.of(m, st));
                picked.add(m.id);
            }
            model.replaceParagraph(para.withText(t));
            n++;
        }
        if (n > 0) {
            objectSelection.clear();
            objectSelection.addAll(picked);
        }
        repaint();
        return n;
    }

    // the hyperlink of the picture or shape drawn under a point, or null
    String pictureLinkAt(int x, int y) {
        DocumentLayout l = getLayout();
        if (l.getPageCount() == 0) {
            return null;
        }
        int cx = x + getOffsetX();
        int cy = y + getOffsetY();
        int page = pageAtPoint(cx, cy);
        float scale = getScale();
        float lx = (cx - pageLeft(page)) / scale;
        float ly = (cy - pageTop(page)) / scale;
        List<LayoutItem> items = l.getPage(page).getItems();
        LayoutItem hit = null;
        // the last item drawn is on top
        for (int i = items.size() - 1; i >= 0 && hit == null; i--) {
            LayoutItem it = items.get(i);
            if (it.kind == LayoutItem.PICTURE && it.picture != null && it.paragraphId != null
                    && lx >= it.x && lx < it.x + it.width && ly >= it.y && ly < it.y + it.height) {
                hit = it;
            }
        }
        Paragraph para = hit == null ? null : model.findParagraph(hit.paragraphId);
        if (para == null || hit.start >= para.text.length()) {
            return null;
        }
        String link = para.text.styleAt(hit.start).link;
        return link == null || link.length() == 0 ? null : link;
    }

    private LayoutItem componentAt(int x, int y) {
        DocumentLayout l = getLayout();
        if (l.getPageCount() == 0) {
            return null;
        }
        int cx = x + getOffsetX();
        int cy = y + getOffsetY();
        int page = pageAtPoint(cx, cy);
        float scale = getScale();
        float lx = (cx - pageLeft(page)) / scale;
        float ly = (cy - pageTop(page)) / scale;
        for (LayoutItem it : l.getPage(page).getItems()) {
            if (it.kind == LayoutItem.COMPONENT && it.component != null && it.paragraphId != null
                    && lx >= it.x && lx < it.x + it.width && ly >= it.y && ly < it.y + it.height) {
                return it;
            }
        }
        return null;
    }

    /// The text position under a point in the view.
    ///
    /// #### Parameters
    ///
    /// - `x`: in the component's coordinates
    ///
    /// - `y`: in the component's coordinates
    ///
    /// #### Returns
    ///
    /// the position, or null
    public TextPosition positionAt(int x, int y) {
        int cx = x + getOffsetX();
        int cy = y + getOffsetY();
        int page = pageAtPoint(cx, cy);
        float scale = getScale();
        return getLayout().positionAt(page, (cx - pageLeft(page)) / scale,
                (cy - pageTop(page)) / scale);
    }

    @Override
    protected void tapped(int x, int y, boolean doubleTap) {
        if (inkListener != null) {
            inkPoints = null;
            inkAdd(x, y);
            inkFinish(true);
            return;
        }
        boolean tripleTap = !doubleTap && isThirdTap(x, y);
        if (doubleTap) {
            lastDoubleTapTime = System.currentTimeMillis();
            lastDoubleTapX = x;
            lastDoubleTapY = y;
        } else {
            lastDoubleTapTime = 0;
        }
        if (hfTap(x, y, doubleTap)) {
            return;
        }
        if (shapeTap(x, y, doubleTap, tripleTap)) {
            return;
        }
        if (getSelection() != null
                && touchChrome.press(this, x + getAbsoluteX(), y + getAbsoluteY())
                != TouchSelection.MISSED) {
            return;
        }
        String link = pictureLinkAt(x, y);
        if (link != null && (doubleTap || !editable)) {
            followLink(link);
            return;
        }
        if (editable && !doubleTap) {
            Display d = Display.getInstance();
            if (selectObjectAt(x, y, d.isShiftKeyDown() || d.isControlKeyDown() || d.isMetaKeyDown())) {
                return;
            }
        }
        clearObjectSelection();
        LayoutItem obj = componentAt(x, y);
        if (obj != null) {
            // a click selects the object as one character; a double click opens it
            TextPosition at = new TextPosition(obj.paragraphId, obj.start);
            setSelection(at, new TextPosition(obj.paragraphId, obj.start + 1));
            if (doubleTap && embedListener != null) {
                embedListener.embedActivated(at, obj.component);
            }
            return;
        }
        TextPosition p = positionAt(x, y);
        if (p == null) {
            return;
        }
        if (!doubleTap && editable && tapControl(p)) {
            setCaret(p);
            return;
        }
        if (tripleTap) {
            // the third tap of a triple tap selects the whole paragraph
            Paragraph para = model.findParagraph(p.paragraphId);
            if (para != null) {
                setSelection(new TextPosition(p.paragraphId, 0),
                        new TextPosition(p.paragraphId, para.text.length()));
            }
        } else if (doubleTap) {
            selectWord(p);
        } else if (Display.getInstance().isShiftKeyDown() && anchor != null) {
            setSelection(anchor, p);
        } else {
            setCaret(p);
        }
        if (editable) {
            startInput();
        }
    }

    private void selectWord(TextPosition p) {
        TextPosition[] w = wordAt(p);
        if (w != null) {
            setSelection(w[0], w[1]);
        }
    }

    // the start and end of the word around a position, both the position itself between words
    private TextPosition[] wordAt(TextPosition p) {
        Paragraph para = model.findParagraph(p.paragraphId);
        if (para == null) {
            return null;
        }
        String t = para.text.plainText();
        int a = Math.max(0, Math.min(p.offset, t.length()));
        int b = a;
        while (a > 0 && WordCharacters.isWordCharacter(t.charAt(a - 1))) {
            a--;
        }
        while (b < t.length() && WordCharacters.isWordCharacter(t.charAt(b))) {
            b++;
        }
        return new TextPosition[] {new TextPosition(p.paragraphId, a), new TextPosition(p.paragraphId, b)};
    }

    // whether a comes strictly before b in the document
    private boolean before(TextPosition a, TextPosition b) {
        return !a.equals(b) && model.order(a, b)[0] == a; //NOPMD CompareObjectsWithEquals - order hands back its own arguments
    }

    @Override
    protected boolean editStarted(int x, int y, EditTrigger trigger) {
        pressedWord = null;
        if (inkListener != null) {
            inkPoints = null;
            inkAdd(x, y);
            return true;
        }
        if (trigger == EditTrigger.LONG_PRESS && isDragEdits()) {
            // With a mouse, holding the button before moving is still a drag: the touch
            // handles and their Copy/Cut popup belong to a finger, and showed up on the
            // desktop whenever the press happened to outlast the long-press delay.
            trigger = EditTrigger.DRAG;
        }
        touchEdit = trigger != EditTrigger.DRAG;
        shapeDrag = false;
        if (shapeEditId != null && trigger != EditTrigger.HANDLE_DRAG) {
            // a drag in the edited drawing's text selects within that text
            int at = shapeTextOffsetAt(x, y);
            if (at >= 0) {
                if (trigger == EditTrigger.LONG_PRESS) {
                    shapeSelectWord(at);
                } else {
                    setShapeTextCaret(at);
                }
                shapeDrag = true;
                return true;
            }
        }
        if (hfMode != 0) {
            // a drag in the mode selects within the story; a finger drag elsewhere pans
            if (trigger == EditTrigger.HANDLE_DRAG || headerFooterAreaAt(x, y) == 0) {
                return false;
            }
            TextPosition at = hfPositionAt(x, y);
            if (at == null) {
                return false;
            }
            hfPlace(at, false);
            hfAnchor = at;
            return true;
        }
        if (trigger == EditTrigger.HANDLE_DRAG) {
            // a finger drag pans unless it starts on a selection handle
            TextPosition[] sel = getSelection();
            int hit = sel == null ? TouchSelection.MISSED
                    : touchChrome.press(this, x + getAbsoluteX(), y + getAbsoluteY());
            if (hit == TouchSelection.START_HANDLE) {
                anchor = sel[1];
                caret = sel[0];
                return true;
            }
            if (hit == TouchSelection.END_HANDLE) {
                anchor = sel[0];
                caret = sel[1];
                return true;
            }
            return false;
        }
        TextPosition p = positionAt(x, y);
        if (p == null) {
            return false;
        }
        if (trigger == EditTrigger.DRAG && Display.getInstance().isAltKeyDown()) {
            // Alt-drag selects a rectangle of text across lines rather than a run of text
            setCaret(p);
            setBlockSelection(x, y, x, y);
            blockDrag = true;
            return true;
        }
        if (trigger == EditTrigger.LONG_PRESS) {
            selectWord(p);
            pressedWord = getSelection();
        } else {
            setCaret(p);
        }
        return true;
    }

    @Override
    protected void editMoved(int x, int y) {
        if (inkListener != null) {
            if (inkPoints != null) {
                inkAdd(x, y);
            }
            return;
        }
        if (shapeDrag) {
            int at = shapeTextOffsetAt(x, y);
            if (at >= 0) {
                setShapeTextSelection(shapeAnchor, at);
            }
            return;
        }
        if (blockDrag && block != null) {
            block[2] = x + getOffsetX();
            block[3] = y + getOffsetY();
            repaint();
            return;
        }
        if (hfMode != 0) {
            TextPosition at = hfPositionAt(x, y);
            if (at != null) {
                hfCaret = at;
                repaint();
            }
            return;
        }
        TextPosition p = positionAt(x, y);
        if (p != null && pressedWord != null) {
            // the surface hands the press point back as a move at once, and a finger never
            // holds still: selecting from the anchor to the finger cut the pressed word at it
            TextPosition[] w = wordAt(p);
            if (w == null) {
                return;
            }
            if (before(p, pressedWord[0])) {
                setSelection(pressedWord[1], w[0]);
            } else if (before(pressedWord[1], p)) {
                setSelection(pressedWord[0], w[1]);
            } else {
                setSelection(pressedWord[0], pressedWord[1]);
            }
        } else if (p != null && anchor != null) {
            setSelection(anchor, p);
        }
    }

    @Override
    protected void editEnded(boolean committed) {
        blockDrag = false;
        shapeDrag = false;
        pressedWord = null;
        if (inkListener != null) {
            inkFinish(committed);
            return;
        }
        if (touchEdit) {
            touchChrome.setShown(getSelection() != null);
            repaint();
        }
        if (editable) {
            startInput();
        }
    }

    // The caret blinks on a timer of its own, twice a second. Running it as a surface
    // animation kept the form's frame loop going and repainted the whole page sixty times
    // a second for as long as a document had focus.
    private void blink() {
        if (caret != null && hasFocus() && editable
                && com.codename1.ui.Desktop.getInstance().isWindowFocused(this)) {
            caretOn = !caretOn;
            repaint();
        }
    }

    private void startBlink() {
        stopBlink();
        Form f = getComponentForm();
        if (f != null) {
            blinker = new UITimer(new Runnable() {
                @Override
                public void run() {
                    blink();
                }
            });
            blinker.schedule(500, true, f);
        }
    }

    private void stopBlink() {
        if (blinker != null) {
            blinker.cancel();
            blinker = null;
        }
    }

    @Override
    protected void focusGained() {
        super.focusGained();
        if (caret == null && editable) {
            // focus that arrives from the keyboard or from code, not a tap, still needs a
            // place to type: without one the view had focus, no caret and ignored keys
            for (int i = 0; i < model.size(); i++) {
                Block b = model.getBlock(i);
                if (b instanceof Paragraph) {
                    setCaret(new TextPosition(((Paragraph) b).id, 0));
                    break;
                }
            }
        }
        if (editable) {
            startInput();
        }
        caretOn = true;
        startBlink();
    }

    /// Text shown in the first paragraph while the document is empty, as a text field
    /// shows its hint; null shows nothing.
    ///
    /// #### Parameters
    ///
    /// - `value`: the hint
    public void setHint(String value) {
        hint = value;
        repaint();
    }

    /// The hint shown in an empty document.
    ///
    /// #### Returns
    ///
    /// the hint or null
    public String getHint() { //NOPMD MissingOverride - Component.getHint is package-private to ui, not an override
        return hint;
    }

    private String hint;

    private boolean isEmptyDocument() {
        if (model.size() != 1) {
            return false;
        }
        Block b = model.getBlock(0);
        return b instanceof Paragraph && ((Paragraph) b).text.length() == 0;
    }

    @Override
    protected void focusLost() {
        super.focusLost();
        stopBlink();
        stopInput();
        repaint();
    }

    /// Paints the view, then the touch selection handles and toolbar over it.
    ///
    /// #### Parameters
    ///
    /// - `g`: the graphics
    @Override
    public void paint(Graphics g) {
        if (fontGeneration != Font.getInstalledFontGeneration()) {
            // laid out in a replacement for a font that has since arrived: this paint
            // still shows the old lines, the next one the document in its own font
            fontGeneration = Font.getInstalledFontGeneration();
            relayout();
        }
        super.paint(g);
        paintShapeSelection(g);
        paintGhostCaret(g);
        float[] sc = getShapeCaretLine();
        if (sc != null) {
            int oldColor = g.getColor();
            g.setColor(0x202020);
            g.drawLine(getX() + Math.round(sc[0]), getY() + Math.round(sc[1]),
                    getX() + Math.round(sc[2]), getY() + Math.round(sc[3]));
            g.setColor(oldColor);
        }
        if (block != null) {
            int bx = getX() - getOffsetX() + Math.min(block[0], block[2]);
            int by = getY() - getOffsetY() + Math.min(block[1], block[3]);
            int oldAlpha = g.getAlpha();
            int oldColor = g.getColor();
            g.setColor(0x3070d0);
            g.setAlpha(70);
            g.fillRect(bx, by, Math.abs(block[2] - block[0]) + 1, Math.abs(block[3] - block[1]) + 1);
            g.setAlpha(oldAlpha);
            g.setColor(oldColor);
        }
        if (hfMode != 0) {
            hfPaint(g);
        }
        if (getSelection() != null) {
            touchChrome.paint(g, this);
        }
    }

    // ------------------------------------------------------------------ header and footer editing

    /// Reads and writes the header and footer story a page shows, for the in-place header and
    /// footer editing mode. An application with sections installs its own, so the story edited
    /// is the one of the page's section and odd or even variant; the default edits the
    /// document's own header and footer.
    public interface HeaderFooterEditor {
        /// The blocks of a page's header or footer.
        ///
        /// #### Parameters
        ///
        /// - `page`: the page index
        ///
        /// - `header`: true for the header, false for the footer
        ///
        /// #### Returns
        ///
        /// the story's blocks, empty when there is none
        List<Block> read(int page, boolean header);

        /// Replaces the blocks of a page's header or footer.
        ///
        /// #### Parameters
        ///
        /// - `page`: the page index
        ///
        /// - `header`: true for the header, false for the footer
        ///
        /// - `blocks`: the new story
        void write(int page, boolean header, List<Block> blocks);
    }

    // hfMode is 0 when not editing, HF_HEADER or HF_FOOTER while the mode is on
    private static final int HF_HEADER = 1;
    private static final int HF_FOOTER = 2;
    private int hfMode;
    private int hfPage;
    private HeaderFooterEditor hfEditor;

    /// Installs the reader and writer of the stories the header and footer mode edits.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the editor, or null for the document's own header and footer
    public void setHeaderFooterEditor(HeaderFooterEditor editor) {
        hfEditor = editor;
    }

    /// Enters the in-place header and footer editing mode, as a double tap on a page's header
    /// or footer area does: the body dims and typing edits that story.
    ///
    /// #### Parameters
    ///
    /// - `page`: the page whose header or footer is edited
    ///
    /// - `header`: true for the header, false for the footer
    public void editHeaderFooter(int page, boolean header) {
        if (!editable) {
            return;
        }
        stopInput();
        int mode = header ? HF_HEADER : HF_FOOTER;
        if (mode != hfMode || Math.max(0, page) != hfPage) {
            hfCaret = null;
            hfAnchor = null;
        }
        hfMode = mode;
        hfPage = Math.max(0, page);
        repaint();
    }

    /// Leaves the header and footer editing mode, as the close command, Escape or a double
    /// tap on the body do.
    public void closeHeaderFooter() {
        if (hfMode != 0) {
            hfMode = 0;
            repaint();
        }
    }

    /// Whether the header and footer editing mode is on.
    ///
    /// #### Returns
    ///
    /// true while typing edits a header or footer
    public boolean isEditingHeaderFooter() {
        return hfMode != 0;
    }

    /// Whether the story being edited is a header rather than a footer.
    ///
    /// #### Returns
    ///
    /// true while a header is edited
    public boolean isEditingHeader() {
        return hfMode == HF_HEADER;
    }

    /// The page whose header or footer is being edited.
    ///
    /// #### Returns
    ///
    /// the page index
    public int getHeaderFooterPage() {
        return hfPage;
    }

    /// Whether a point lies over a page's header area (its top margin) or footer area.
    ///
    /// #### Parameters
    ///
    /// - `x`: in the component's coordinates
    ///
    /// - `y`: in the component's coordinates
    ///
    /// #### Returns
    ///
    /// 1 over a header area, 2 over a footer area, 0 elsewhere or in a view without pages
    public int headerFooterAreaAt(int x, int y) {
        DocumentLayout l = getLayout();
        if (chromeless || reflow || l.isDraft() || l.getPageCount() == 0) {
            return 0;
        }
        int cx = x + getOffsetX();
        int cy = y + getOffsetY();
        int page = pageAtPoint(cx, cy);
        float py = (cy - pageTop(page)) / getScale();
        float h = l.getPage(page).getHeight();
        PageSpec spec = l.getPageSpec(page);
        if (py >= 0 && py < spec.top) {
            return HF_HEADER;
        }
        if (py > h - spec.bottom && py <= h) {
            return HF_FOOTER;
        }
        return 0;
    }

    // a tap where header editing may apply; true when it was consumed
    private boolean hfTap(int x, int y, boolean doubleTap) {
        if (!editable) {
            return false;
        }
        int zone = headerFooterAreaAt(x, y);
        if (hfMode == 0) {
            if (doubleTap && zone != 0) {
                clearObjectSelection();
                editHeaderFooter(pageAtPoint(x + getOffsetX(), y + getOffsetY()), zone == HF_HEADER);
                return true;
            }
            return false;
        }
        if (zone != 0) {
            editHeaderFooter(pageAtPoint(x + getOffsetX(), y + getOffsetY()), zone == HF_HEADER);
            hfPlace(hfPositionAt(x, y), false);
        } else if (doubleTap) {
            closeHeaderFooter();
        }
        return true;
    }

    private List<Block> hfRead() {
        boolean header = hfMode == HF_HEADER;
        if (hfEditor != null) {
            return hfEditor.read(hfPage, header);
        }
        HeaderFooters s = model.getDocument().headerFooters();
        List<Block> v = header ? s.header : s.footer;
        return v == null ? new ArrayList<Block>() : v;
    }

    private void hfWrite(List<Block> blocks) {
        boolean header = hfMode == HF_HEADER;
        if (hfEditor != null) {
            hfEditor.write(hfPage, header, blocks);
        } else {
            HeaderFooters s = model.getDocument().headerFooters();
            HeaderFooters n = new HeaderFooters(header ? blocks : s.header, header ? s.footer : blocks,
                    s.firstHeader, s.firstFooter, s.evenHeader, s.evenFooter);
            model.setDocument(model.getDocument().withHeaderFooters(n));
        }
        repaint();
    }

    // the caret and selection anchor inside the story being edited; null caret means its end
    private TextPosition hfCaret;
    private TextPosition hfAnchor;
    private static final String HF_PLACEHOLDER = "hf-empty";

    /// The caret inside the header or footer being edited.
    ///
    /// #### Returns
    ///
    /// the caret, or null when the mode is off
    public TextPosition getHeaderFooterCaret() {
        if (hfMode == 0) {
            return null;
        }
        return hfValid(hfCaret, hfStory());
    }

    /// The selection inside the header or footer being edited, in document order.
    ///
    /// #### Returns
    ///
    /// the two ends, or null when nothing is selected
    public TextPosition[] getHeaderFooterSelection() {
        if (hfMode == 0 || hfAnchor == null || hfCaret == null || hfAnchor.equals(hfCaret)) {
            return null;
        }
        DocumentModel tmp = new DocumentModel(hfScratch(hfStory()));
        List<Block> blocks = tmp.getDocument().blocks;
        return tmp.order(hfValid(hfAnchor, blocks), hfValid(hfCaret, blocks));
    }

    // the story, with at least one paragraph to hold a caret
    private List<Block> hfStory() {
        List<Block> blocks = new ArrayList<Block>(hfRead());
        List<String> ids = new ArrayList<String>();
        DocumentModel.collectIds(blocks, ids);
        if (ids.isEmpty()) {
            blocks.add(new Paragraph(HF_PLACEHOLDER, RichText.of("")));
        }
        return blocks;
    }

    // a position clamped into the story: a missing paragraph or null means the story's end
    private static TextPosition hfValid(TextPosition at, List<Block> blocks) {
        List<String> ids = new ArrayList<String>();
        DocumentModel.collectIds(blocks, ids);
        DocumentModel tmp = new DocumentModel(new Document().withBlocks(blocks));
        if (at != null && ids.contains(at.paragraphId)) {
            Paragraph p = tmp.findParagraph(at.paragraphId);
            if (p != null) {
                return new TextPosition(p.id, Math.max(0, Math.min(at.offset, p.text.length())));
            }
        }
        for (int i = ids.size() - 1; i >= 0; i--) {
            Paragraph p = tmp.findParagraph(ids.get(i));
            if (p != null) {
                return new TextPosition(p.id, p.text.length());
            }
        }
        return null;
    }

    // the edited page's own section sheet
    private PageSpec hfSheet() {
        return getLayout().getPageSpec(hfPage);
    }

    // the story as a document of its own, carrying the document's styles and ids
    private Document hfScratch(List<Block> blocks) {
        List<Block> none = new ArrayList<Block>();
        return model.getDocument().withBlocks(blocks).withWatermark("")
                .withHeaderFooters(new HeaderFooters(none, none, none, none, none, none));
    }

    // the story laid out as the page lays out its furniture: the section's text width, one column
    private DocumentLayout hfLayout(List<Block> blocks) {
        PageSpec s = hfSheet();
        PageSpec sheet = new PageSpec(s.width, 100000, 0, s.right, 0, s.left);
        sheet = sheet.withTextFlags(s.textFlags & ~PageSpec.RTL);
        return new DocumentLayout(hfScratch(blocks), getLayout().getMeasurer(), sheet);
    }

    // where the story's top lies on its page, in points, as the layout places the furniture
    private float hfTop(DocumentLayout l) {
        PageSpec s = hfSheet();
        if (hfMode == HF_HEADER) {
            return s.headerEdge();
        }
        // where the page itself places the footer: its edge less the story's full height
        return s.height - s.footerEdge() - l.furnitureHeight(hfStory(), s);
    }

    // the story position under a point in the component's coordinates, or null
    private TextPosition hfPositionAt(int x, int y) {
        if (hfPage >= getLayout().getPageCount()) {
            return null;
        }
        float scale = getScale();
        DocumentLayout l = hfLayout(hfStory());
        float px = (x + getOffsetX() - pageLeft(hfPage)) / scale;
        float py = (y + getOffsetY() - pageTop(hfPage)) / scale - hfTop(l);
        return l.positionAt(0, px, Math.max(0, py));
    }

    private void hfPlace(TextPosition at, boolean extend) {
        if (at == null) {
            return;
        }
        if (extend) {
            if (hfAnchor == null) {
                hfAnchor = hfValid(hfCaret, hfStory());
            }
        } else {
            hfAnchor = null;
        }
        hfCaret = at;
        repaint();
    }

    // one edit of the story, made with the body's own editing code on a scratch model
    private abstract static class HfEdit {
        abstract TextPosition apply(DocumentModel m, TextPosition caret);
    }

    // runs an edit and writes the result back as one step of the document's history
    private void hfEdit(HfEdit edit) {
        hfEdit(edit, null);
    }

    // runs an edit; a non-null run joins the undo step of the previous edit of the same run
    private void hfEdit(HfEdit edit, String run) {
        List<Block> story = hfStory();
        DocumentModel tmp = new DocumentModel(hfScratch(story));
        if (story.size() == 1 && story.get(0) instanceof Paragraph
                && HF_PLACEHOLDER.equals(story.get(0).id())) {
            // an empty story gets a real paragraph id once something is typed into it
            tmp.setBlock(0, ((Paragraph) story.get(0)).withId(tmp.newId('p')));
            story = new ArrayList<Block>();
            hfCaret = null;
        }
        TextPosition c = hfValid(hfCaret, tmp.getDocument().blocks);
        TextPosition[] sel = getHeaderFooterSelection();
        if (sel != null) {
            c = tmp.delete(sel[0], sel[1]);
        }
        hfAnchor = null;
        TextPosition next = edit.apply(tmp, c);
        if (next != null) {
            c = next;
        }
        hfCaret = c;
        Document out = tmp.getDocument();
        if (out.blocks.equals(story)) {
            repaint();
            return;
        }
        model.beginGroup();
        model.setTypingRun(run);
        try {
            if (out.nextId > model.getDocument().nextId) {
                model.setDocument(model.getDocument().withNextId(out.nextId));
            }
            hfWrite(out.blocks);
        } finally {
            model.setTypingRun(null);
            model.endGroup();
        }
    }

    // types into the story at the caret, replacing the selection; a line break splits the
    // paragraph
    private void hfType(final String text) {
        // one character that does not end a word continues the run of typing, as in the body
        boolean word = text.length() == 1 && text.charAt(0) != ' ' && text.charAt(0) != '\n'
                && getHeaderFooterSelection() == null;
        String run = word ? "hf:" + hfMode + ':' + hfPage : null;
        hfEdit(new HfEdit() {
            @Override
            TextPosition apply(DocumentModel m, TextPosition caret) {
                TextPosition c = caret;
                int start = 0;
                for (int i = 0; i <= text.length(); i++) {
                    if (i == text.length() || text.charAt(i) == '\n') {
                        if (i > start) {
                            c = m.insertText(c, text.substring(start, i), null);
                        }
                        if (i < text.length()) {
                            c = m.splitParagraph(c);
                        }
                        start = i + 1;
                    }
                }
                return c;
            }
        }, run);
    }

    // removes the selection, or the character before the caret, joining at a paragraph start
    private void hfBackspace() {
        final boolean selected = getHeaderFooterSelection() != null;
        hfEdit(new HfEdit() {
            @Override
            TextPosition apply(DocumentModel m, TextPosition c) {
                if (selected) {
                    return c;
                }
                if (c.offset > 0) {
                    return m.delete(new TextPosition(c.paragraphId, c.offset - 1), c);
                }
                return m.joinWithPrevious(c.paragraphId);
            }
        });
    }

    // removes the selection, or the character after the caret, joining at a paragraph end
    private void hfDeleteForward() {
        final boolean selected = getHeaderFooterSelection() != null;
        hfEdit(new HfEdit() {
            @Override
            TextPosition apply(DocumentModel m, TextPosition c) {
                if (selected) {
                    return c;
                }
                Paragraph p = m.findParagraph(c.paragraphId);
                if (p != null && c.offset < p.text.length()) {
                    return m.delete(c, new TextPosition(c.paragraphId, c.offset + 1));
                }
                List<String> ids = new ArrayList<String>();
                DocumentModel.collectIds(m.getDocument().blocks, ids);
                int k = ids.indexOf(c.paragraphId);
                if (k >= 0 && k + 1 < ids.size()) {
                    return m.joinWithPrevious(ids.get(k + 1));
                }
                return c;
            }
        });
    }

    // the caret moves one character, crossing paragraph ends
    private void hfMove(boolean forward, boolean extend) {
        TextPosition[] sel = getHeaderFooterSelection();
        if (sel != null && !extend) {
            hfPlace(forward ? sel[1] : sel[0], false);
            return;
        }
        List<Block> story = hfStory();
        TextPosition c = hfValid(hfCaret, story);
        DocumentModel tmp = new DocumentModel(new Document().withBlocks(story));
        Paragraph p = tmp.findParagraph(c.paragraphId);
        List<String> ids = new ArrayList<String>();
        DocumentModel.collectIds(story, ids);
        int k = ids.indexOf(c.paragraphId);
        TextPosition next = c;
        if (forward && c.offset < p.text.length()) {
            next = new TextPosition(c.paragraphId, c.offset + 1);
        } else if (!forward && c.offset > 0) {
            next = new TextPosition(c.paragraphId, c.offset - 1);
        } else if (forward && k + 1 < ids.size()) {
            next = new TextPosition(ids.get(k + 1), 0);
        } else if (!forward && k > 0) {
            Paragraph q = tmp.findParagraph(ids.get(k - 1));
            if (q != null) {
                next = new TextPosition(q.id, q.text.length());
            }
        }
        hfPlace(next, extend);
    }

    // Home and End go to the ends of the caret's line, Up and Down to the line above or below
    private void hfMoveLine(int command, boolean extend) {
        List<Block> story = hfStory();
        DocumentLayout l = hfLayout(story);
        float[] r = l.caretRect(hfValid(hfCaret, story));
        if (r == null) {
            return;
        }
        float mid = r[2] + r[3] / 2;
        TextPosition next;
        if (command == TextInputClient.KEY_HOME) {
            next = l.positionAt(0, -100000, mid);
        } else if (command == TextInputClient.KEY_END) {
            next = l.positionAt(0, 100000, mid);
        } else if (command == TextInputClient.KEY_UP) {
            next = r[2] - 1 < 0 ? null : l.positionAt(0, r[1], r[2] - 1);
        } else {
            next = l.positionAt(0, r[1], r[2] + r[3] + 1);
        }
        hfPlace(next, extend);
    }

    // a key command while the mode is on
    private void hfKey(int command, boolean shift) {
        switch (command) {
            case TextInputClient.KEY_ESCAPE:
                closeHeaderFooter();
                break;
            case TextInputClient.KEY_LEFT:
                hfMove(false, shift);
                break;
            case TextInputClient.KEY_RIGHT:
                hfMove(true, shift);
                break;
            case TextInputClient.KEY_HOME:
            case TextInputClient.KEY_END:
            case TextInputClient.KEY_UP:
            case TextInputClient.KEY_DOWN:
                hfMoveLine(command, shift);
                break;
            case TextInputClient.KEY_BACKSPACE:
                hfBackspace();
                break;
            case TextInputClient.KEY_DELETE:
                hfDeleteForward();
                break;
            case TextInputClient.KEY_UNDO:
                model.undo();
                hfAnchor = null;
                repaint();
                break;
            case TextInputClient.KEY_REDO:
                model.redo();
                hfAnchor = null;
                repaint();
                break;
            case TextInputClient.KEY_TAB:
                hfType("\t");
                break;
            default:
                break;
        }
    }

    // dims the body of every visible page by its own section's margins, underlines the story
    // being edited and draws its caret or selection
    private void hfPaint(Graphics g) {
        DocumentLayout l = getLayout();
        float scale = getScale();
        int oldAlpha = g.getAlpha();
        int oldColor = g.getColor();
        g.setColor(0xffffff);
        g.setAlpha(140);
        int ox = getX() - getOffsetX();
        int oy = getY() - getOffsetY();
        for (int i = 0; i < l.getPageCount(); i++) {
            int top = pageTop(i);
            int h = pageHeightPx(i);
            if (top + h < getOffsetY() || top > getOffsetY() + getHeight()) {
                continue;
            }
            PageSpec spec = l.getPageSpec(i);
            int bodyTop = Math.round(spec.top * scale);
            int bodyBottom = h - Math.round(spec.bottom * scale);
            g.fillRect(ox + pageLeft(i), oy + top + bodyTop, pageWidthPx(i), Math.max(0, bodyBottom - bodyTop));
        }
        if (hfPage < l.getPageCount()) {
            PageSpec spec = l.getPageSpec(hfPage);
            g.setColor(0x3070d0);
            g.setAlpha(255);
            int edge = hfMode == HF_HEADER ? Math.round(spec.top * scale)
                    : pageHeightPx(hfPage) - Math.round(spec.bottom * scale);
            int left = ox + pageLeft(hfPage);
            int pageY = oy + pageTop(hfPage);
            g.drawLine(left, pageY + edge, left + pageWidthPx(hfPage), pageY + edge);
            List<Block> story = hfStory();
            DocumentLayout hl = hfLayout(story);
            int storyTop = pageY + Math.round(hfTop(hl) * scale);
            TextPosition[] sel = getHeaderFooterSelection();
            if (sel != null) {
                paintSelection(g, hl, 0, sel, left, storyTop, scale, story);
            } else {
                float[] r = hl.caretRect(hfValid(hfCaret, story));
                if (r != null && editable) {
                    g.setColor(CARET);
                    g.fillRect(left + Math.round(r[1] * scale), storyTop + Math.round(r[2] * scale),
                            Math.max(1, Math.round(scale)), Math.max(1, Math.round(r[3] * scale)));
                }
            }
        }
        g.setAlpha(oldAlpha);
        g.setColor(oldColor);
    }

    // ------------------------------------------------------------------ text in a drawing

    // the floating drawing whose text is edited in place, and the caret in that text
    private String shapeEditId;
    private int shapeCaret;
    // the other end of a selection in the edited drawing's text; equal to the caret when
    // nothing is selected
    private int shapeAnchor;
    // a drag selecting in the edited drawing's text is under way
    private boolean shapeDrag;
    // when and where the last double tap was, so the tap after it selects a paragraph
    private long lastDoubleTapTime;
    private int lastDoubleTapX;
    private int lastDoubleTapY;

    /// Edits the text of a floating drawing (a text box or a shape with text) in place, as a
    /// double tap on it does: typing, Backspace and Delete then change that text, at a caret
    /// painted through the rotation of vertical text.
    ///
    /// #### Parameters
    ///
    /// - `pictureId`: the floating picture holding the drawing
    ///
    /// #### Returns
    ///
    /// true when the drawing is on a page and can hold text
    public boolean editShapeText(String pictureId) {
        LayoutItem it = pictureId == null ? null : objectItem(pictureId);
        if (it == null || it.picture.shape == null || it.picture.shape.graphic != null) {
            return false;
        }
        shapeEditId = pictureId;
        shapeCaret = it.picture.shape.text.length();
        shapeAnchor = shapeCaret;
        pushInputState();
        repaint();
        return true;
    }

    /// Leaves in-place editing of a drawing's text.
    public void closeShapeText() {
        shapeEditId = null;
        pushInputState();
        repaint();
    }

    /// The picture whose drawing's text is being edited.
    ///
    /// #### Returns
    ///
    /// its id, or null when no drawing's text is being edited
    public String getEditedShapeId() {
        return shapeEditId;
    }

    /// The caret in the edited drawing's text.
    ///
    /// #### Returns
    ///
    /// the offset in the text
    public int getShapeTextCaret() {
        return shapeCaret;
    }

    /// Moves the caret in the edited drawing's text.
    ///
    /// #### Parameters
    ///
    /// - `offset`: the new offset, clamped to the text
    public void setShapeTextCaret(int offset) {
        LayoutItem it = shapeEditId == null ? null : objectItem(shapeEditId);
        if (it != null) {
            shapeCaret = Math.max(0, Math.min(it.picture.shape.text.length(), offset));
            shapeAnchor = shapeCaret;
            pushInputState();
            repaint();
        }
    }

    /// Selects a range of the edited drawing's text, as a double tap, a drag or Select All
    /// does there.
    ///
    /// #### Parameters
    ///
    /// - `anchor`: the end that stays put, clamped to the text
    /// - `caretOffset`: the end the caret stands at, clamped to the text
    public void setShapeTextSelection(int anchor, int caretOffset) {
        LayoutItem it = shapeEditId == null ? null : objectItem(shapeEditId);
        if (it != null) {
            int n = it.picture.shape.text.length();
            shapeAnchor = Math.max(0, Math.min(n, anchor));
            shapeCaret = Math.max(0, Math.min(n, caretOffset));
            pushInputState();
            repaint();
        }
    }

    /// The selected range of the edited drawing's text.
    ///
    /// #### Returns
    ///
    /// `{start, end}` with start before end, or null when nothing is selected there
    public int[] getShapeTextSelection() {
        String t = shapeText();
        if (t == null || shapeAnchor == shapeCaret) {
            return null;
        }
        int a = Math.max(0, Math.min(t.length(), Math.min(shapeAnchor, shapeCaret)));
        int b = Math.max(0, Math.min(t.length(), Math.max(shapeAnchor, shapeCaret)));
        return a == b ? null : new int[] {a, b};
    }

    // selects the word of the edited drawing's text around an offset
    private void shapeSelectWord(int at) {
        String t = shapeText();
        if (t == null) {
            return;
        }
        int a = Math.max(0, Math.min(t.length(), at));
        int b = a;
        while (a > 0 && WordCharacters.isWordCharacter(t.charAt(a - 1))) {
            a--;
        }
        while (b < t.length() && WordCharacters.isWordCharacter(t.charAt(b))) {
            b++;
        }
        setShapeTextSelection(a, b);
    }

    // selects the paragraph of the edited drawing's text around an offset: the text between
    // two line breaks
    private void shapeSelectParagraph(int at) {
        String t = shapeText();
        if (t == null) {
            return;
        }
        int a = Math.max(0, Math.min(t.length(), at));
        int b = a;
        while (a > 0 && t.charAt(a - 1) != '\n') {
            a--;
        }
        while (b < t.length() && t.charAt(b) != '\n') {
            b++;
        }
        setShapeTextSelection(a, b);
    }

    // whether a single tap is the third of a triple tap: it follows a double tap at about
    // the same place within the double tap interval
    private boolean isThirdTap(int x, int y) {
        long now = System.currentTimeMillis();
        int near = Math.max(4, Display.getInstance().convertToPixels(4));
        return lastDoubleTapTime != 0 && now - lastDoubleTapTime < 500
                && Math.abs(x - lastDoubleTapX) < near && Math.abs(y - lastDoubleTapY) < near;
    }

    /// The caret line in the edited drawing, turned with vertical text, in the component's
    /// coordinates.
    ///
    /// #### Returns
    ///
    /// `{x1, y1, x2, y2}`, or null when no drawing's text is being edited
    public float[] getShapeCaretLine() {
        LayoutItem it = shapeEditId == null ? null : objectItem(shapeEditId);
        if (it == null) {
            return null;
        }
        int[] b = itemBounds(pageOf(it), it);
        return painter().shapeCaret(it.picture.shape, b[0], b[1], b[2], b[3], getScale(), shapeCaret);
    }

    /// The offset in the edited drawing's text under a point, the rotation of vertical text
    /// undone.
    ///
    /// #### Parameters
    ///
    /// - `x`: in the component's coordinates
    /// - `y`: in the component's coordinates
    ///
    /// #### Returns
    ///
    /// the offset, or -1 when no drawing's text is edited or the point is outside it
    public int shapeTextOffsetAt(int x, int y) {
        LayoutItem it = shapeEditId == null ? null : objectItem(shapeEditId);
        if (it == null) {
            return -1;
        }
        int[] b = itemBounds(pageOf(it), it);
        // the text can run past the box when even the smallest fitted size does not fit;
        // its painted lines there are still clicked into
        float[] ext = painter().shapeTextExtent(it.picture.shape, b[0], b[1], b[2], b[3], getScale());
        if (x < ext[0] || y < ext[1] || x >= ext[2] || y >= ext[3]) {
            return -1;
        }
        return painter().shapeOffsetAt(it.picture.shape, b[0], b[1], b[2], b[3], getScale(), x, y);
    }

    private int pageOf(LayoutItem item) {
        DocumentLayout l = getLayout();
        for (int p = 0; p < l.getPageCount(); p++) {
            // an item in hand came from a page holding its items
            List<LayoutItem> held = l.heldItems(p);
            if (held != null && held.contains(item)) {
                return p;
            }
        }
        return 0;
    }

    // a tap in the edited drawing places its caret, outside leaves the mode; a double tap on a
    // drawing that holds text starts editing it, and so does a single tap on a text box, as
    // in Word: a text box is there to be typed in, and a title in one could not be clicked into
    boolean shapeTap(int x, int y, boolean doubleTap) {
        return shapeTap(x, y, doubleTap, false);
    }

    // as above; a triple tap selects the paragraph of the text the tap is in. A double tap
    // inside the text selects a word, the way it does in body text: it used to place the
    // caret, and a word in a text box could only be selected by dragging over it
    private boolean shapeTap(int x, int y, boolean doubleTap, boolean tripleTap) {
        if (shapeEditId == null && doubleTap && editable) {
            // the first tap of a double tap on a text box already started editing it, so
            // this is only reached for a shape whose text the first tap did not open
            if (shapeTapOpen(x, y, true)) {
                shapeSelectWord(shapeCaret);
                return true;
            }
        }
        if (shapeEditId != null) {
            int at = shapeTextOffsetAt(x, y);
            if (at >= 0) {
                if (tripleTap) {
                    shapeSelectParagraph(at);
                } else if (doubleTap) {
                    shapeSelectWord(at);
                } else if (Display.getInstance().isShiftKeyDown()) {
                    setShapeTextSelection(shapeAnchor, at);
                } else {
                    setShapeTextCaret(at);
                }
                return true;
            }
            closeShapeText();
        }
        return shapeTapOpen(x, y, doubleTap);
    }

    // starts editing the drawing under a point, the caret at the point
    private boolean shapeTapOpen(int x, int y, boolean doubleTap) {
        if (editable) {
            DocumentLayout l = getLayout();
            for (int p = 0; p < l.getPageCount(); p++) {
                if (!l.mayHoldFloat(p)) {
                    continue;
                }
                for (LayoutItem it : l.getPage(p).getItems()) {
                    if (it.kind != LayoutItem.PICTURE || it.picture == null || it.picture.shape == null
                            || !it.picture.isFloating() || it.paragraphId == null
                            || !doubleTap && !it.picture.shape.textBox) {
                        continue;
                    }
                    int[] b = itemBounds(p, it);
                    if (x >= b[0] && y >= b[1] && x < b[0] + b[2] && y < b[1] + b[3]
                            && editShapeText(it.picture.id)) {
                        setShapeTextCaret(shapeTextOffsetAt(x, y));
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // shades the selected range of the edited drawing's text, a character at a time between
    // the caret places on either side of it, so a right-to-left line and a turned one are
    // shaded where their characters are drawn
    private void paintShapeSelection(Graphics g) {
        int[] sel = getShapeTextSelection();
        LayoutItem it = sel == null ? null : objectItem(shapeEditId);
        if (it == null) {
            return;
        }
        int[] b = itemBounds(pageOf(it), it);
        float scale = getScale();
        int oldColor = g.getColor();
        int oldAlpha = g.getAlpha();
        g.setColor(0x3070d0);
        g.setAlpha(80);
        for (int k = sel[0]; k < sel[1]; k++) {
            float[] c0 = painter().shapeCaret(it.picture.shape, b[0], b[1], b[2], b[3], scale, k);
            float[] c1 = painter().shapeCaret(it.picture.shape, b[0], b[1], b[2], b[3], scale, k + 1);
            if (Math.abs(c0[1] - c1[1]) > 0.5f || Math.abs(c0[3] - c1[3]) > 0.5f) {
                // the next character starts another line
                continue;
            }
            int x0 = Math.round(Math.min(Math.min(c0[0], c0[2]), Math.min(c1[0], c1[2])));
            int x1 = Math.round(Math.max(Math.max(c0[0], c0[2]), Math.max(c1[0], c1[2])));
            int y0 = Math.round(Math.min(Math.min(c0[1], c0[3]), Math.min(c1[1], c1[3])));
            int y1 = Math.round(Math.max(Math.max(c0[1], c0[3]), Math.max(c1[1], c1[3])));
            g.fillRect(getX() + x0, getY() + y0, Math.max(1, x1 - x0), Math.max(1, y1 - y0));
        }
        g.setAlpha(oldAlpha);
        g.setColor(oldColor);
    }

    // types into, or deletes from, the edited drawing's text as one undoable edit
    private void shapeEdit(String text, int direction) {
        LayoutItem it = chainHeadItem(objectItem(shapeEditId));
        Picture p = it == null ? null : modelPicture(it);
        if (p == null || p.shape == null) {
            closeShapeText();
            return;
        }
        String t = p.shape.text;
        int[] sel = getShapeTextSelection();
        if (sel != null) {
            // typing replaces the selection, and Backspace or Delete removes it
            shapeReplace(sel[0], sel[1], text == null ? "" : text);
            return;
        }
        // a later box of a linked chain shows a slice of the first box's text: the caret is
        // in the slice, the edit is made to the whole text
        int base = getLayout().chainStart(shapeEditId);
        int c = Math.max(0, Math.min(t.length(), base + shapeCaret));
        String next;
        if (text != null) {
            next = t.substring(0, c) + text + t.substring(c);
            c += text.length();
        } else if (direction < 0 && c > 0) {
            next = t.substring(0, c - 1) + t.substring(c);
            c--;
        } else if (direction > 0 && c < t.length()) {
            next = t.substring(0, c) + t.substring(c + 1);
        } else {
            return;
        }
        replaceObject(it, p.withShape(p.shape.withText(next)));
        shapeCaret = Math.max(0, c - base);
        shapeAnchor = shapeCaret;
        pushInputState();
        repaint();
    }

    // the edited drawing's text, or null when no drawing's text is edited
    private String shapeText() {
        LayoutItem it = shapeEditId == null ? null : objectItem(shapeEditId);
        return it == null || it.picture.shape == null ? null : it.picture.shape.text;
    }

    // replaces a range of the edited drawing's text, as the platform's text input asks
    private void shapeReplace(int start, int end, String text) {
        String t = shapeText();
        if (t == null) {
            return;
        }
        int a = Math.max(0, Math.min(t.length(), Math.min(start, end)));
        int b = Math.max(a, Math.min(t.length(), Math.max(start, end)));
        if (a == b) {
            shapeCaret = a;
            shapeAnchor = a;
            if (text != null && text.length() > 0) {
                shapeEdit(text, 0);
            }
            return;
        }
        LayoutItem it = chainHeadItem(objectItem(shapeEditId));
        Picture p = it == null ? null : modelPicture(it);
        if (p == null || p.shape == null) {
            return;
        }
        String put = text == null ? "" : text;
        String whole = p.shape.text;
        int base = Math.min(whole.length(), getLayout().chainStart(shapeEditId));
        int wa = Math.min(whole.length(), base + a);
        int wb = Math.max(wa, Math.min(whole.length(), base + b));
        replaceObject(it, p.withShape(p.shape.withText(whole.substring(0, wa) + put + whole.substring(wb))));
        shapeCaret = a + put.length();
        shapeAnchor = shapeCaret;
        pushInputState();
        repaint();
    }

    // the screen rectangle of a caret at an offset of the edited drawing's text
    private int[] shapeCaretRect(int offset) {
        LayoutItem it = objectItem(shapeEditId);
        if (it == null) {
            return new int[] {getAbsoluteX(), getAbsoluteY(), 1, 1};
        }
        int[] b = itemBounds(pageOf(it), it);
        float[] c = painter().shapeCaret(it.picture.shape, b[0], b[1], b[2], b[3], getScale(),
                Math.max(0, Math.min(it.picture.shape.text.length(), offset)));
        int x = Math.round(Math.min(c[0], c[2]));
        int y = Math.round(Math.min(c[1], c[3]));
        return new int[] {getAbsoluteX() + x, getAbsoluteY() + y,
                Math.max(1, Math.round(Math.abs(c[2] - c[0]))), Math.max(1, Math.round(Math.abs(c[3] - c[1])))};
    }

    // ------------------------------------------------------------------ block selection

    /// Selects a rectangle of text across lines, as an Alt-drag does: every line the
    /// rectangle crosses contributes the characters between its left and right edges.
    ///
    /// #### Parameters
    ///
    /// - `x1`: one corner, in the component's coordinates
    ///
    /// - `y1`: one corner, in the component's coordinates
    ///
    /// - `x2`: the opposite corner, in the component's coordinates
    ///
    /// - `y2`: the opposite corner, in the component's coordinates
    public void setBlockSelection(int x1, int y1, int x2, int y2) {
        block = new int[] {x1 + getOffsetX(), y1 + getOffsetY(), x2 + getOffsetX(), y2 + getOffsetY()};
        repaint();
    }

    /// Whether a rectangle of text is selected.
    ///
    /// #### Returns
    ///
    /// true while a block selection is shown
    public boolean hasBlockSelection() {
        return block != null;
    }

    /// The block selection's text: one line per text line the rectangle crosses, each the
    /// characters between the rectangle's left and right edges.
    ///
    /// #### Returns
    ///
    /// the lines joined by newlines, or an empty string when there is no block selection
    public String getBlockSelectionText() {
        List<int[]> ranges = new ArrayList<int[]>();
        List<String> ids = blockRanges(ranges);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            Paragraph para = model.findParagraph(ids.get(i));
            if (i > 0) {
                out.append('\n');
            }
            int[] r = ranges.get(i);
            String t = para.text.plainText();
            out.append(t.substring(Math.min(r[0], t.length()), Math.min(r[1], t.length())));
        }
        return out.toString();
    }

    /// The block selection's line ranges, top to bottom: the paragraph id of each line, with
    /// its `{from, to}` offsets added to `ranges` at the same index.
    private List<String> blockRanges(List<int[]> ranges) {
        List<String> ids = new ArrayList<String>();
        if (block == null) {
            return ids;
        }
        int left = Math.min(block[0], block[2]) - getOffsetX();
        int right = Math.max(block[0], block[2]) - getOffsetX();
        int top = Math.min(block[1], block[3]) - getOffsetY();
        int bottom = Math.max(block[1], block[3]) - getOffsetY();
        String lastKey = null;
        for (int y = top; y <= bottom; y++) {
            TextPosition a = positionAt(left, y);
            TextPosition b = positionAt(right, y);
            if (a == null || b == null || !a.paragraphId.equals(b.paragraphId)) {
                continue;
            }
            String key = a.paragraphId + ':' + a.offset + ':' + b.offset;
            if (key.equals(lastKey)) {
                continue;
            }
            lastKey = key;
            Paragraph para = model.findParagraph(a.paragraphId);
            if (para == null) {
                continue;
            }
            int len = para.text.length();
            ids.add(a.paragraphId);
            ranges.add(new int[] {Math.max(0, Math.min(len, Math.min(a.offset, b.offset))),
                    Math.max(0, Math.min(len, Math.max(a.offset, b.offset)))});
        }
        return ids;
    }

    /// Splits text into its lines, or answers null when it has no line break.
    private static String[] splitLines(String text) {
        if (text == null || text.indexOf('\n') < 0) {
            return null;
        }
        List<String> parts = new ArrayList<String>();
        int start = 0;
        int nl = text.indexOf('\n');
        while (nl >= 0) {
            parts.add(text.substring(start, nl));
            start = nl + 1;
            nl = text.indexOf('\n', start);
        }
        parts.add(text.substring(start));
        String[] out = new String[parts.size()];
        parts.toArray(out);
        return out;
    }

    /// Edits every line of the block selection as one undo step, like a caret on each line:
    /// the block's text on each line is removed and `text` is inserted at its left edge. With
    /// `direction` -1 or 1 and an empty block, the character before or after each line's
    /// caret is removed instead. A text with as many lines as the block puts one on each line.
    ///
    /// #### Parameters
    ///
    /// - `text`: what to insert on each line, or null to insert nothing
    ///
    /// - `direction`: -1 for Backspace, 1 for Delete, 0 otherwise
    private void blockEdit(String text, int direction) {
        List<int[]> ranges = new ArrayList<int[]>();
        List<String> ids = blockRanges(ranges);
        if (ids.isEmpty()) {
            return;
        }
        String[] lines = splitLines(text);
        boolean empty = true;
        for (int[] r : ranges) {
            empty &= r[0] == r[1];
        }
        TextPosition first = null;
        TextPosition last = null;
        model.beginGroup();
        try {
            // bottom up, so an earlier line of the same paragraph keeps its offsets
            for (int i = ids.size() - 1; i >= 0; i--) {
                String id = ids.get(i);
                int from = ranges.get(i)[0];
                int to = ranges.get(i)[1];
                Paragraph p = model.findParagraph(id);
                if (empty && direction < 0) {
                    from = Math.max(0, from - 1);
                } else if (empty && direction > 0) {
                    to = Math.min(p.text.length(), to + 1);
                }
                TextPosition at = new TextPosition(id, from);
                if (to > from) {
                    at = model.delete(at, new TextPosition(id, to));
                }
                String put = lines == null ? text : lines[i % lines.length];
                if (put != null && put.length() > 0) {
                    at = model.insertText(at, put,
                            DocumentModel.typingStyle(model.findParagraph(at.paragraphId), at.offset));
                }
                if (last == null) {
                    last = at;
                }
                first = at;
            }
        } finally {
            model.endGroup();
        }
        // a caret stays on each line: a zero-width block down the edited column
        setCaret(first);
        int[] a = rectForPosition(first);
        int[] b = rectForPosition(last);
        if (a != null && b != null) {
            int ax = getAbsoluteX();
            int ay = getAbsoluteY();
            setBlockSelection(a[0] - ax, a[1] - ay + a[3] / 2, a[0] - ax, b[1] - ay + b[3] / 2);
        }
        caretListeners.fireActionEvent(new ActionEvent(this));
    }

    /// Restyles every line range of the block selection as one undo step.
    private void blockFormat(RichText.StyleMapper mapper) {
        List<int[]> ranges = new ArrayList<int[]>();
        List<String> ids = blockRanges(ranges);
        model.beginGroup();
        try {
            for (int i = 0; i < ids.size(); i++) {
                int[] r = ranges.get(i);
                if (r[1] > r[0]) {
                    model.restyle(new TextPosition(ids.get(i), r[0]),
                            new TextPosition(ids.get(i), r[1]), mapper);
                }
            }
        } finally {
            model.endGroup();
        }
        caretListeners.fireActionEvent(new ActionEvent(this));
        repaint();
    }

    // ------------------------------------------------------------------ clipboard

    /// Copies the selection to the clipboard as plain text, HTML, RTF and Markdown, so it
    /// pastes with its formatting into a word processor, a browser or a text editor alike.
    public void copySelection() {
        int[] shapeSel = getShapeTextSelection();
        if (shapeSel != null) {
            Display.getInstance().copyToClipboard(new ClipboardContent().setData(
                    ClipboardContent.MIME_TEXT, shapeText().substring(shapeSel[0], shapeSel[1])));
            return;
        }
        if (block != null) {
            Display.getInstance().copyToClipboard(new ClipboardContent()
                    .setData(ClipboardContent.MIME_TEXT, getBlockSelectionText()));
            return;
        }
        Document d = hfMode != 0 ? hfSelectionDocument() : selectionDocument();
        if (d == null) {
            return;
        }
        ClipboardContent content = new ClipboardContent()
                .setData(ClipboardContent.MIME_TEXT, d.plainText())
                .setData(ClipboardContent.MIME_HTML, HtmlFormat.write(d, false))
                .setData(ClipboardContent.MIME_RTF, RichTextDocuments.writeRtf(d))
                .setData(ClipboardContent.MIME_MARKDOWN, RichTextDocuments.writeMarkdown(d));
        Display.getInstance().copyToClipboard(content);
    }

    /// Copies the selection to the clipboard and deletes it.
    public void cutSelection() {
        if (shapeEditId != null) {
            int[] shapeSel = getShapeTextSelection();
            if (editable && shapeSel != null) {
                copySelection();
                shapeReplace(shapeSel[0], shapeSel[1], "");
            }
            return;
        }
        if (editable && hfMode != 0) {
            if (getHeaderFooterSelection() != null) {
                copySelection();
                hfBackspace();
            }
            return;
        }
        if (editable && block != null) {
            copySelection();
            blockEdit(null, 0);
            return;
        }
        if (editable && getSelection() != null) {
            copySelection();
            setCaret(deleteSelection());
        }
    }

    /// Pastes the clipboard over the selection, keeping formatting when the clipboard holds
    /// HTML, RTF or Markdown.
    public void pasteClipboard() {
        if (editable && shapeText() != null) {
            // a drawing's text is plain: the clipboard goes in as text over the selection
            Display sd = Display.getInstance();
            ClipboardContent sc = sd.getClipboardContent();
            String put = sc == null ? null : sc.getText(ClipboardContent.MIME_TEXT);
            if (put == null && sc == null && sd.getPasteDataFromClipboard() instanceof String) {
                put = (String) sd.getPasteDataFromClipboard();
            }
            if (put != null && put.length() > 0) {
                int[] sel = getShapeTextSelection();
                if (sel != null) {
                    shapeReplace(sel[0], sel[1], put);
                } else {
                    shapeEdit(put, 0);
                }
            }
            return;
        }
        if (!editable || caret == null && block == null && hfMode == 0) {
            return;
        }
        Display display = Display.getInstance();
        ClipboardContent content = display.getClipboardContent();
        String text = null;
        Document d = null;
        if (content != null) {
            String mime = content.findPreferredMimeType(new String[] {ClipboardContent.MIME_HTML,
                    ClipboardContent.MIME_RTF, ClipboardContent.MIME_MARKDOWN,
                    ClipboardContent.MIME_TEXT});
            String value = mime == null ? null : content.getText(mime);
            if (value != null) {
                try {
                    if (ClipboardContent.MIME_HTML.equals(mime)) {
                        d = HtmlFormat.read(value);
                    } else if (ClipboardContent.MIME_RTF.equals(mime)) {
                        d = RichTextDocuments.readRtf(value);
                    } else if (ClipboardContent.MIME_MARKDOWN.equals(mime)) {
                        d = RichTextDocuments.readMarkdown(value);
                    } else {
                        text = value;
                    }
                } catch (java.io.IOException ex) {
                    text = content.getText(ClipboardContent.MIME_TEXT);
                }
            }
        } else {
            Object data = display.getPasteDataFromClipboard();
            if (data instanceof String) {
                text = (String) data;
            }
        }
        if (d != null && (block != null || hfMode != 0)) {
            // a block takes the clipboard as text, one line per row
            text = d.plainText();
            d = null;
        }
        if (d != null) {
            insertDocument(d);
        } else if (text != null && text.length() > 0) {
            typeText(text);
        }
    }

    /// Selects the whole document.
    public void selectAll() {
        String shapeAll = shapeText();
        if (shapeAll != null) {
            setShapeTextSelection(0, shapeAll.length());
            return;
        }
        if (hfMode != 0) {
            List<Block> story = hfStory();
            Paragraph a = story.isEmpty() || !(story.get(0) instanceof Paragraph) ? null : (Paragraph) story.get(0);
            Block z = story.isEmpty() ? null : story.get(story.size() - 1);
            if (a != null && z instanceof Paragraph) {
                hfAnchor = new TextPosition(a.id, 0);
                hfCaret = new TextPosition(z.id(), ((Paragraph) z).text.length());
                repaint();
            }
            return;
        }
        Paragraph first = null;
        Paragraph last = null;
        for (int i = 0; i < model.size(); i++) {
            Block b = model.getBlock(i);
            if (b instanceof Paragraph) {
                if (first == null) {
                    first = (Paragraph) b;
                }
                last = (Paragraph) b;
            }
        }
        if (first != null) {
            setSelection(new TextPosition(first.id, 0), new TextPosition(last.id,
                    last.text.length()));
        }
    }

    private int topIndex(String id) {
        for (int i = 0; i < model.size(); i++) {
            if (id.equals(model.getBlock(i).id())) {
                return i;
            }
        }
        return -1;
    }

    /// The selection as a document of its own, as the clipboard and saved building blocks
    /// take it.
    ///
    /// #### Returns
    ///
    /// the selected content, or null when nothing is selected
    public Document selectionDocument() {
        TextPosition[] sel = getSelection();
        Paragraph first = sel == null ? null : model.findParagraph(sel[0].paragraphId);
        Paragraph last = sel == null ? null : model.findParagraph(sel[1].paragraphId);
        if (first == null || last == null) {
            return null;
        }
        List<Block> out = new ArrayList<Block>();
        if (first.id.equals(last.id)) {
            out.add(first.withText(first.text.substring(sel[0].offset, sel[1].offset)));
        } else {
            int a = topIndex(first.id);
            int b = topIndex(last.id);
            out.add(first.withText(first.text.substring(sel[0].offset, first.text.length())));
            // inside a table only the two ends are paragraphs of the body
            for (int i = a + 1; a >= 0 && b > a && i < b; i++) {
                out.add(model.getBlock(i));
            }
            out.add(last.withText(last.text.substring(0, sel[1].offset)));
        }
        return new Document(out, null, "", 1);
    }

    // the header or footer selection as a document of its own paragraphs, or null
    private Document hfSelectionDocument() {
        TextPosition[] sel = getHeaderFooterSelection();
        if (sel == null) {
            return null;
        }
        List<Block> out = new ArrayList<Block>();
        boolean in = false;
        for (Block b : hfStory()) {
            if (!(b instanceof Paragraph)) {
                continue;
            }
            Paragraph p = (Paragraph) b;
            boolean isFirst = p.id.equals(sel[0].paragraphId);
            boolean isLast = p.id.equals(sel[1].paragraphId);
            if (isFirst) {
                in = true;
            }
            if (in) {
                int from = isFirst ? Math.min(sel[0].offset, p.text.length()) : 0;
                int to = isLast ? Math.min(sel[1].offset, p.text.length()) : p.text.length();
                out.add(p.withText(p.text.substring(from, Math.max(from, to))));
            }
            if (isLast) {
                break;
            }
        }
        return out.isEmpty() ? null : new Document(out, null, "", 1);
    }

    /// Inserts a pasted document at the caret: its first paragraph joins the text before the
    /// caret, its last the text after it, and the paragraphs between keep their own style.
    ///
    /// #### Parameters
    ///
    /// - `d`: the content to insert
    public void insertDocument(Document d) {
        List<Paragraph> paras = new ArrayList<Paragraph>();
        for (int i = 0; i < d.size(); i++) {
            Block b = d.get(i);
            if (b instanceof Paragraph) {
                paras.add((Paragraph) b);
            } else if (b instanceof Picture) {
                paras.add(new Paragraph("x", RichText.of((Picture) b, TextStyle.DEFAULT)));
            } else if (b instanceof Table) {
                Table t = (Table) b;
                for (int r = 0; r < t.rows(); r++) {
                    StringBuilder row = new StringBuilder();
                    for (int c = 0; c < t.columns(); c++) {
                        row.append(c > 0 ? "\t" : "").append(t.cellText(r, c).replace('\n', ' '));
                    }
                    paras.add(new Paragraph("x", RichText.of(row.toString())));
                }
            }
        }
        if (paras.isEmpty()) {
            return;
        }
        model.beginGroup();
        try {
            TextPosition at = deleteSelection();
            Paragraph target = model.findParagraph(at.paragraphId);
            if (paras.size() == 1 || topIndex(at.paragraphId) < 0) {
                // one paragraph, or a table cell, which holds no block of its own: as text
                RichText ins = paras.get(0).text;
                for (int i = 1; i < paras.size(); i++) {
                    ins = ins.append(RichText.of(" ")).append(paras.get(i).text);
                }
                model.replaceParagraph(target.withText(target.text.insert(at.offset, ins)));
                setCaret(new TextPosition(target.id, at.offset + ins.length()));
                return;
            }
            TextPosition second = model.splitParagraph(at);
            target = model.findParagraph(at.paragraphId);
            model.replaceParagraph(target.withText(target.text.append(paras.get(0).text)));
            int index = topIndex(second.paragraphId);
            for (int i = 1; i < paras.size() - 1; i++) {
                model.insertBlock(index++, paras.get(i).withId(model.newId('p')));
            }
            Paragraph after = model.findParagraph(second.paragraphId);
            RichText tail = paras.get(paras.size() - 1).text;
            model.replaceParagraph(after.withText(tail.append(after.text)));
            setCaret(new TextPosition(after.id, tail.length()));
        } finally {
            model.endGroup();
        }
    }

    // ------------------------------------------------------------------ editing

    /// Types text at the caret, replacing the selection.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text; a line break splits the paragraph
    public void typeText(String text) {
        if (hfMode != 0 && editable && text != null && text.length() > 0) {
            hfType(text);
            return;
        }
        if (shapeEditId != null && editable && text != null && text.length() > 0) {
            shapeEdit(text, 0);
            return;
        }
        if (block != null && editable && text != null && text.length() > 0) {
            blockEdit(text, 0);
            return;
        }
        if (!editable || caret == null || text == null || text.length() == 0) {
            return;
        }
        if ("\n".equals(text) && endsList()) {
            return;
        }
        // what replaces a selection takes the style of the text it replaces, as in Word: with
        // the whole of a paragraph selected the deletion left it empty, and the text came in
        // at the default size (a new slide text box's 24 point placeholder, replaced in one
        // insert, gave 12 point text)
        TextStyle replaced = replacedStyle();
        TextPosition at = deleteSelection();
        int nl = text.indexOf('\n');
        while (nl >= 0) {
            if (nl > 0) {
                at = model.insertText(at, text.substring(0, nl), replaced);
            }
            at = model.splitParagraph(at);
            text = text.substring(nl + 1);
            nl = text.indexOf('\n');
        }
        if (text.length() > 0) {
            TextStyle chosen = pendingStyle(at);
            at = model.insertText(at, text, chosen != null ? chosen : replaced);
            at = corrected(at);
        }
        setCaret(at);
    }

    // Enter on an empty list item ends the list there, as in Word and Pages: it added another
    // empty item, so a list could only be left with the toolbar
    private boolean endsList() {
        TextPosition[] sel = getSelection();
        if (sel != null && !sel[0].equals(sel[1])) {
            return false;
        }
        Paragraph p = model.findParagraph(caret.paragraphId);
        if (p == null || Paragraph.NO_LIST.equals(p.list) || p.text.length() > 0) {
            return false;
        }
        // a nested item steps out a level first, as Word's does
        formatParagraphs(new ListStep(-1, true));
        return true;
    }

    // moves list items a level in or out; at the top level, stepping out ends the list when
    // `endsAtTop` and leaves the item where it is otherwise. Paragraphs not in a list are kept.
    private static final class ListStep implements ParagraphMapper {
        private final int step;
        private final boolean endsAtTop;

        ListStep(int step, boolean endsAtTop) {
            this.step = step;
            this.endsAtTop = endsAtTop;
        }

        @Override
        public Paragraph map(Paragraph q) {
            if (Paragraph.NO_LIST.equals(q.list)) {
                return q;
            }
            if (endsAtTop && step < 0 && q.listLevel == 0) {
                return q.withList(Paragraph.NO_LIST, 0);
            }
            return q.withList(q.list, Math.max(0, Math.min(8, q.listLevel + step)));
        }
    }

    // Tab in a table goes to the next cell and Shift+Tab to the one before, selecting what is
    // in it, and Tab in the last cell adds a row; in a list item Tab nests it a level deeper
    // and Shift+Tab brings it back. Tab typed a tab character in both, so all the text went
    // into the first cell and a list could not be nested from the keyboard.
    private boolean tabKey(boolean back) {
        if (!editable || caret == null || hfMode != 0 || shapeEditId != null || block != null) {
            return false;
        }
        if (tableTab(back)) {
            return true;
        }
        Paragraph p = model.findParagraph(caret.paragraphId);
        if (p == null || Paragraph.NO_LIST.equals(p.list)) {
            return false;
        }
        formatParagraphs(new ListStep(back ? -1 : 1, false));
        return true;
    }

    private boolean tableTab(boolean back) {
        List<Block> blocks = model.getDocument().blocks;
        int i = 0;
        int at = -1;
        while (i < blocks.size() && at < 0) {
            at = blocks.get(i) instanceof Table ? cellOf((Table) blocks.get(i), caret.paragraphId) : -1;
            if (at < 0) {
                i++;
            }
        }
        if (at < 0) {
            return false;
        }
        Table t = (Table) blocks.get(i);
        int rows = t.rows();
        int cols = t.columns();
        int step = back ? -1 : 1;
        for (int next = at + step; next >= 0 && next < rows * cols; next += step) {
            if (selectCell(t.cell(next / cols, next % cols))) {
                return true;
            }
        }
        if (!back) {
            // the last cell: a new row, as in Word, with the caret in its first cell
            Table grown = t.insertRow(rows);
            String first = null;
            for (int c = 0; c < cols; c++) {
                List<Block> cell = new ArrayList<Block>();
                String id = model.newId('p');
                cell.add(new Paragraph(id, RichText.of("")));
                grown = grown.withCell(rows, c, cell);
                if (first == null) {
                    first = id;
                }
            }
            model.setBlock(i, grown);
            setCaret(new TextPosition(first, 0));
        }
        return true;
    }

    // the index, row by row, of the cell holding a paragraph, or -1
    private static int cellOf(Table t, String paragraphId) {
        int cols = t.columns();
        int cells = t.rows() * cols;
        for (int at = 0; at < cells; at++) {
            if (holds(t.cell(at / cols, at % cols), paragraphId)) {
                return at;
            }
        }
        return -1;
    }

    private static boolean holds(List<Block> cell, String paragraphId) {
        for (Block b : cell) {
            if (b instanceof Paragraph && ((Paragraph) b).id.equals(paragraphId)) {
                return true;
            }
        }
        return false;
    }

    // selects what a cell holds, or answers false for a cell with no paragraph (one a merge
    // covers)
    private boolean selectCell(List<Block> cell) {
        Paragraph first = null;
        Paragraph last = null;
        for (Block b : cell) {
            if (b instanceof Paragraph) {
                if (first == null) {
                    first = (Paragraph) b;
                }
                last = (Paragraph) b;
            }
        }
        if (first == null) {
            return false;
        }
        setSelection(new TextPosition(first.id, 0), new TextPosition(last.id, last.text.length()));
        return true;
    }

    // the style of the first selected character, or null with nothing selected
    private TextStyle replacedStyle() {
        TextPosition[] sel = getSelection();
        if (sel == null || sel[0].equals(sel[1])) {
            return null;
        }
        Paragraph p = model.findParagraph(sel[0].paragraphId);
        if (p == null || sel[0].offset >= p.text.length()) {
            return null;
        }
        return DocumentModel.typingStyle(p, sel[0].offset + 1);
    }

    /// Corrects text as it is typed: AutoCorrect replacements, capitalising a sentence.
    public interface TypingCorrector {
        /// Asked after every typing of text that does not end a paragraph.
        ///
        /// #### Parameters
        ///
        /// - `before`: the paragraph's text up to the caret, ending with what was just typed
        ///
        /// #### Returns
        ///
        /// null or an empty array to leave the text alone, or two strings: a tail of `before` and the text that
        /// replaces it, which keeps the style of the tail's first character
        String[] correct(String before);
    }

    private TypingCorrector corrector;

    /// Sets what corrects text as it is typed; only typing goes through it, never pasting
    /// or commands.
    ///
    /// #### Parameters
    ///
    /// - `value`: the corrector, or null for none
    public void setTypingCorrector(TypingCorrector value) {
        corrector = value;
    }

    private TextPosition corrected(TextPosition at) {
        Paragraph p = corrector == null ? null : model.findParagraph(at.paragraphId);
        if (p == null || at.offset > p.text.length()) {
            return at;
        }
        String before = p.text.plainText().substring(0, at.offset);
        String[] r = corrector.correct(before);
        if (r == null || r.length != 2 || r[0] == null || r[1] == null || r[0].length() == 0
                || !before.endsWith(r[0]) || r[0].equals(r[1])) {
            return at;
        }
        TextPosition from = new TextPosition(at.paragraphId, at.offset - r[0].length());
        TextStyle style = DocumentModel.typingStyle(p, from.offset + 1);
        TextPosition gone = model.delete(from, at);
        return r[1].length() == 0 ? gone : model.insertText(gone, r[1], style);
    }

    private TextStyle pendingStyle(TextPosition at) {
        if (pending == null || pendingAt == null || !pendingAt.paragraphId.equals(at.paragraphId)) {
            return null;
        }
        Paragraph p = model.findParagraph(at.paragraphId);
        return p == null ? null : pending.map(DocumentModel.typingStyle(p, at.offset));
    }

    /// The style text typed at the caret would get, with any formatting chosen since the
    /// caret last moved. A toolbar shows it as the state of its bold, italic and font
    /// controls.
    ///
    /// #### Returns
    ///
    /// the style, or null without a caret
    public TextStyle getStyleAtCaret() {
        if (caret == null) {
            return null;
        }
        Paragraph p = model.findParagraph(caret.paragraphId);
        if (p == null) {
            return null;
        }
        TextStyle s = pendingStyle(caret);
        return s != null ? s : DocumentModel.typingStyle(p, caret.offset);
    }

    /// The paragraph holding the caret.
    ///
    /// #### Returns
    ///
    /// the paragraph, or null
    public Paragraph getParagraphAtCaret() {
        return caret == null ? null : model.findParagraph(caret.paragraphId);
    }

    /// Whether the text the caret is in reads right to left: the paragraph at the caret, in
    /// the body or a table cell, or the text of a drawing being edited, whose direction is
    /// its own when one was set and otherwise follows its first strong character.
    ///
    /// #### Returns
    ///
    /// true for right to left
    public boolean isRightToLeftAtCaret() {
        LayoutItem it = shapeText() == null ? null : objectItem(shapeEditId);
        if (it != null) {
            return it.picture.shape.isRightToLeft(it.picture.shape.text);
        }
        Paragraph p = getParagraphAtCaret();
        return p != null && p.isRtlIn(false);
    }

    /// Sets the reading direction of the selected paragraphs, in the body or a table cell,
    /// as one undo step. A Word document keeps it as the paragraph's `w:bidi`.
    ///
    /// #### Parameters
    ///
    /// - `rightToLeft`: true for right to left, false for left to right
    ///
    /// #### Returns
    ///
    /// true when the direction was applied: to the selected paragraphs, or, while the text
    /// of a text box or shape is edited, to every paragraph of that text
    public boolean setParagraphDirection(boolean rightToLeft) {
        int d = rightToLeft ? Paragraph.DIRECTION_RTL : Paragraph.DIRECTION_LTR;
        if (shapeText() != null) {
            LayoutItem it = objectItem(shapeEditId);
            Picture p = it == null ? null : modelPicture(it);
            if (p == null || p.shape == null) {
                return false;
            }
            replaceObject(it, p.withShape(p.shape.withTextDirection(d)));
            pushInputState();
            repaint();
            return true;
        }
        formatParagraphs(new DirectionMapper(d));
        return true;
    }

    // gives every paragraph it maps one reading direction
    private static final class DirectionMapper implements ParagraphMapper {
        private final int direction;

        DirectionMapper(int direction) {
            this.direction = direction;
        }

        @Override
        public Paragraph map(Paragraph p) {
            return p.withDirection(direction);
        }
    }

    /// Changes the style of the selected text, across every paragraph it spans, as one
    /// undo step. With nothing selected the change applies to what is typed next at the
    /// caret, the way a word processor's bold button works before typing.
    ///
    /// #### Parameters
    ///
    /// - `mapper`: computes each run's new style
    public void formatSelection(final RichText.StyleMapper mapper) {
        if (editable && block != null) {
            blockFormat(mapper);
            return;
        }
        if (!editable || caret == null) {
            return;
        }
        TextPosition[] sel = getSelection();
        if (sel == null) {
            final RichText.StyleMapper before = pending != null && caret.equals(pendingAt) ? pending : null;
            pending = before == null ? mapper : new ComposedMapper(before, mapper);
            pendingAt = caret;
            caretListeners.fireActionEvent(new ActionEvent(this));
            return;
        }
        List<Paragraph> ps = selectedParagraphs(sel);
        model.beginGroup();
        try {
            for (Paragraph p : ps) {
                int from = p.id.equals(sel[0].paragraphId) ? sel[0].offset : 0;
                int to = p.id.equals(sel[1].paragraphId) ? sel[1].offset : p.text.length();
                if (to > from) {
                    model.restyle(new TextPosition(p.id, from), new TextPosition(p.id, to), mapper);
                }
            }
        } finally {
            model.endGroup();
        }
        caretListeners.fireActionEvent(new ActionEvent(this));
        repaint();
    }

    /// Changes every paragraph the selection touches, or the caret's paragraph, as one
    /// undo step: a style such as `Heading1`, an alignment or a list.
    ///
    /// #### Parameters
    ///
    /// - `mapper`: computes each paragraph's replacement, keeping its id
    public void formatParagraphs(ParagraphMapper mapper) {
        if (!editable || caret == null) {
            return;
        }
        TextPosition[] sel = getSelection();
        if (sel == null) {
            sel = new TextPosition[] {caret, caret};
        }
        List<Paragraph> ps = selectedParagraphs(sel);
        model.beginGroup();
        try {
            for (Paragraph p : ps) {
                Paragraph q = mapper.map(p);
                if (q != null && !q.equals(p)) {
                    model.replaceParagraph(q.withId(p.id));
                }
            }
        } finally {
            model.endGroup();
        }
        caretListeners.fireActionEvent(new ActionEvent(this));
        repaint();
    }

    /// Computes a paragraph's replacement for `formatParagraphs`.
    public interface ParagraphMapper {
        /// Maps one paragraph.
        ///
        /// #### Parameters
        ///
        /// - `p`: the paragraph as it is
        ///
        /// #### Returns
        ///
        /// the paragraph it becomes
        Paragraph map(Paragraph p);
    }

    // the paragraphs from one end to the other: both in one paragraph, or both at the
    // top level of the document, where the blocks between are walked in order
    private List<Paragraph> selectedParagraphs(TextPosition[] sel) {
        List<Paragraph> out = new ArrayList<Paragraph>();
        Paragraph first = model.findParagraph(sel[0].paragraphId);
        if (first == null) {
            return out;
        }
        if (sel[0].paragraphId.equals(sel[1].paragraphId)) {
            out.add(first);
            return out;
        }
        int a = topIndex(sel[0].paragraphId);
        int b = topIndex(sel[1].paragraphId);
        if (a < 0 || b < 0) {
            // an end inside a table: format the paragraph the selection starts in
            out.add(first);
            return out;
        }
        for (int i = a; i <= b; i++) {
            Block blk = model.getBlock(i);
            if (blk instanceof Paragraph) {
                out.add((Paragraph) blk);
            }
        }
        return out;
    }

    private TextPosition deleteSelection() {
        TextPosition[] sel = getSelection();
        if (sel == null) {
            return caret;
        }
        return model.delete(sel[0], sel[1]);
    }

    /// Deletes the selection, or the character before the caret, joining paragraphs at a
    /// paragraph start.
    public void deleteBackward() {
        if (hfMode != 0 && editable) {
            hfBackspace();
            return;
        }
        if (shapeEditId != null && editable) {
            shapeEdit(null, -1);
            return;
        }
        if (block != null && editable) {
            blockEdit(null, -1);
            return;
        }
        if (!editable || caret == null) {
            return;
        }
        if (getSelection() != null) {
            setCaret(deleteSelection());
        } else if (caret.offset > 0) {
            Paragraph p = model.findParagraph(caret.paragraphId);
            int n = p != null && isPair(p.text.plainText(), caret.offset - 2) ? 2 : 1;
            setCaret(model.delete(new TextPosition(caret.paragraphId, caret.offset - n), caret));
        } else {
            TextPosition joined = model.joinWithPrevious(caret.paragraphId);
            if (joined != null) {
                setCaret(joined);
            }
        }
    }

    /// Whether the two chars at `i` are one character (a surrogate pair, such as an emoji),
    /// which must never be split.
    private static boolean isPair(String s, int i) {
        return i >= 0 && i + 1 < s.length() && s.charAt(i) >= '\ud800' && s.charAt(i) <= '\udbff'
                && s.charAt(i + 1) >= '\udc00' && s.charAt(i + 1) <= '\udfff';
    }

    /// Deletes the selection, or the character after the caret.
    public void deleteForward() {
        if (hfMode != 0 && editable) {
            hfDeleteForward();
            return;
        }
        if (shapeEditId != null && editable) {
            shapeEdit(null, 1);
            return;
        }
        if (block != null && editable) {
            blockEdit(null, 1);
            return;
        }
        if (!editable || caret == null) {
            return;
        }
        if (getSelection() != null) {
            setCaret(deleteSelection());
            return;
        }
        Paragraph p = model.findParagraph(caret.paragraphId);
        if (p != null && caret.offset < p.text.length()) {
            int n = isPair(p.text.plainText(), caret.offset) ? 2 : 1;
            TextPosition at = model.delete(caret,
                    new TextPosition(caret.paragraphId, caret.offset + n));
            Paragraph after = model.findParagraph(caret.paragraphId);
            // a tracked deletion stays in the text: step over it
            boolean kept = after != null && after.text.length() == p.text.length();
            setCaret(kept ? new TextPosition(at.paragraphId, at.offset + n) : at);
        } else if (p != null) {
            List<String> ids = new ArrayList<String>();
            DocumentModel.collectIds(model.getDocument().blocks, ids);
            int i = ids.indexOf(p.id);
            if (i >= 0 && i + 1 < ids.size()) {
                TextPosition joined = model.joinWithPrevious(ids.get(i + 1));
                if (joined != null) {
                    setCaret(joined);
                }
            }
        }
    }

    /// Moves the caret one character, or extends the selection when `extend` is true.
    ///
    /// #### Parameters
    ///
    /// - `forward`: true to move right
    ///
    /// - `extend`: true to keep the selection anchor
    public void moveCaret(boolean forward, boolean extend) {
        if (caret == null) {
            return;
        }
        Paragraph p = model.findParagraph(caret.paragraphId);
        if (p == null) {
            return;
        }
        TextPosition next;
        if (forward && caret.offset < p.text.length()) {
            next = new TextPosition(p.id, caret.offset + 1);
        } else if (!forward && caret.offset > 0) {
            next = new TextPosition(p.id, caret.offset - 1);
        } else {
            List<String> ids = new ArrayList<String>();
            DocumentModel.collectIds(model.getDocument().blocks, ids);
            int i = ids.indexOf(p.id) + (forward ? 1 : -1);
            if (i < 0 || i >= ids.size()) {
                return;
            }
            Paragraph q = model.findParagraph(ids.get(i));
            next = new TextPosition(q.id, forward ? 0 : q.text.length());
        }
        setSelection(extend ? anchor : next, next);
    }

    // The keys that move the caret, with the modifiers each platform gives them: on a Mac
    // Command goes to the edge of the line (left and right) or the document (up and down) and
    // Option moves by word or paragraph; elsewhere Control moves by word or paragraph. Home and
    // End go to the edge of the line, and with Command or Control of the document. Word
    // deletion takes the word modifier, and Command+Backspace on a Mac deletes to the line's
    // start. Only the arrows were handled, so every one of these moved a single character or
    // did nothing. The ports report Command and Control alike as `MOD_CTRL`.
    private boolean navigate(int command, int modifiers, boolean shift) {
        boolean apple = appleKeys();
        boolean primary = (modifiers & TextInputClient.MOD_CTRL) != 0;
        boolean alt = (modifiers & TextInputClient.MOD_ALT) != 0;
        boolean word = apple ? alt : primary;
        boolean line = apple && primary;
        switch (command) {
            case TextInputClient.KEY_LEFT:
            case TextInputClient.KEY_RIGHT: {
                boolean forward = command == TextInputClient.KEY_RIGHT;
                if (line) {
                    place(lineEdge(forward), shift);
                } else if (word) {
                    place(wordEdge(forward, apple), shift);
                } else {
                    moveCaret(forward, shift);
                }
                return true;
            }
            case TextInputClient.KEY_WORD_LEFT:
            case TextInputClient.KEY_WORD_RIGHT:
                place(wordEdge(command == TextInputClient.KEY_WORD_RIGHT, apple), shift);
                return true;
            case TextInputClient.KEY_UP:
            case TextInputClient.KEY_DOWN: {
                boolean down = command == TextInputClient.KEY_DOWN;
                if (line) {
                    place(documentEdge(down), shift);
                } else if (word) {
                    place(paragraphEdge(down), shift);
                } else {
                    moveCaretLine(down, shift);
                }
                return true;
            }
            case TextInputClient.KEY_HOME:
            case TextInputClient.KEY_END: {
                boolean end = command == TextInputClient.KEY_END;
                place(primary ? documentEdge(end) : lineEdge(end), shift);
                return true;
            }
            case TextInputClient.KEY_PAGE_UP:
            case TextInputClient.KEY_PAGE_DOWN:
                movePage(command == TextInputClient.KEY_PAGE_DOWN, shift);
                return true;
            case TextInputClient.KEY_BACKSPACE:
            case TextInputClient.KEY_DELETE: {
                boolean forward = command == TextInputClient.KEY_DELETE;
                TextPosition[] sel = getSelection();
                if (caret == null || (sel != null && !sel[0].equals(sel[1])) || !(word || line)) {
                    return false;
                }
                TextPosition to = line ? lineEdge(forward) : wordEdge(forward, apple);
                if (to == null || to.equals(caret)) {
                    return false;
                }
                setSelection(caret, to);
                deleteBackward();
                return true;
            }
            default:
                return false;
        }
    }

    // whether the keyboard follows Apple's conventions: a Mac or an iPad, or a browser on one
    private static boolean appleKeys() {
        Display d = Display.getInstance();
        String platform = d.getPlatformName();
        if ("HTML5".equals(platform)) {
            platform = d.getProperty("HTML5.platformName", platform);
        }
        return "mac".equals(platform) || "ios".equals(platform);
    }

    private void place(TextPosition next, boolean extend) {
        if (next != null && caret != null) {
            setSelection(extend ? anchor : next, next);
        }
    }

    private List<String> paragraphIds() {
        List<String> ids = new ArrayList<String>();
        DocumentModel.collectIds(model.getDocument().blocks, ids);
        return ids;
    }

    // the start or end of the line the caret is on, as laid out
    private TextPosition lineEdge(boolean end) {
        if (caret == null) {
            return null;
        }
        float[] r = getLayout().caretRect(caret);
        if (r == null) {
            return null;
        }
        TextPosition at = getLayout().positionAt((int) r[0], end ? 1000000 : -1000000, r[2] + r[3] / 2);
        if (at == null || !at.paragraphId.equals(caret.paragraphId)) {
            Paragraph p = model.findParagraph(caret.paragraphId);
            return p == null ? null : new TextPosition(p.id, end ? p.text.length() : 0);
        }
        if (end && at.offset > 0) {
            // the end of a wrapped line is the offset the next line starts at, and the caret
            // there is drawn on that next line: a second End then went on to its end. One
            // back, before the space the line broke at, is still on this line.
            float[] e = getLayout().caretRect(at);
            if (e != null && ((int) e[0] != (int) r[0] || Math.abs(e[2] - r[2]) > 0.5f)) {
                return new TextPosition(at.paragraphId, at.offset - 1);
            }
        }
        return at;
    }

    private TextPosition documentEdge(boolean end) {
        List<String> ids = paragraphIds();
        if (ids.isEmpty()) {
            return null;
        }
        Paragraph p = model.findParagraph(ids.get(end ? ids.size() - 1 : 0));
        return p == null ? null : new TextPosition(p.id, end ? p.text.length() : 0);
    }

    // the start of this paragraph or, already there, of the one before; down, the start of
    // the next paragraph, or the end of the last
    private TextPosition paragraphEdge(boolean down) {
        if (caret == null) {
            return null;
        }
        List<String> ids = paragraphIds();
        int i = ids.indexOf(caret.paragraphId);
        if (i < 0) {
            return null;
        }
        if (down) {
            if (i + 1 < ids.size()) {
                return new TextPosition(ids.get(i + 1), 0);
            }
            Paragraph last = model.findParagraph(ids.get(i));
            return last == null ? null : new TextPosition(last.id, last.text.length());
        }
        if (caret.offset > 0 || i == 0) {
            return new TextPosition(caret.paragraphId, 0);
        }
        return new TextPosition(ids.get(i - 1), 0);
    }

    // a word along: on a Mac to the end of the word ahead (Option+Right) or the start of the
    // one behind; elsewhere to the start of the next word (Control+Right) or of the one behind.
    // At a paragraph's edge the move crosses into the next or previous paragraph.
    private TextPosition wordEdge(boolean forward, boolean apple) {
        if (caret == null) {
            return null;
        }
        Paragraph p = model.findParagraph(caret.paragraphId);
        if (p == null) {
            return null;
        }
        String t = p.text.plainText();
        int at = Math.max(0, Math.min(caret.offset, t.length()));
        if (forward ? at >= t.length() : at <= 0) {
            List<String> ids = paragraphIds();
            int i = ids.indexOf(p.id) + (forward ? 1 : -1);
            if (i < 0 || i >= ids.size()) {
                return caret;
            }
            Paragraph q = model.findParagraph(ids.get(i));
            return q == null ? caret : new TextPosition(q.id, forward ? 0 : q.text.length());
        }
        if (forward) {
            if (apple) {
                while (at < t.length() && !WordCharacters.isWordCharacter(t.charAt(at))) {
                    at++;
                }
                while (at < t.length() && WordCharacters.isWordCharacter(t.charAt(at))) {
                    at++;
                }
            } else {
                while (at < t.length() && WordCharacters.isWordCharacter(t.charAt(at))) {
                    at++;
                }
                while (at < t.length() && !WordCharacters.isWordCharacter(t.charAt(at))) {
                    at++;
                }
            }
        } else {
            while (at > 0 && !WordCharacters.isWordCharacter(t.charAt(at - 1))) {
                at--;
            }
            while (at > 0 && WordCharacters.isWordCharacter(t.charAt(at - 1))) {
                at--;
            }
        }
        return new TextPosition(p.id, at);
    }

    // a screen of lines up or down
    private void movePage(boolean down, boolean extend) {
        if (caret == null) {
            return;
        }
        float[] r = getLayout().caretRect(caret);
        if (r == null) {
            return;
        }
        float lineH = Math.max(1, r[3] * getScale());
        int lines = Math.max(1, (int) (getHeight() / lineH) - 1);
        for (int i = 0; i < lines; i++) {
            TextPosition before = caret;
            moveCaretLine(down, extend);
            if (caret == null || caret.equals(before)) {
                break;
            }
        }
    }

    /// Moves the caret a line up or down, or extends the selection.
    ///
    /// #### Parameters
    ///
    /// - `down`: true to move down
    ///
    /// - `extend`: true to keep the selection anchor
    public void moveCaretLine(boolean down, boolean extend) {
        if (caret == null) {
            return;
        }
        float[] r = getLayout().caretRect(caret);
        if (r == null) {
            return;
        }
        int page = (int) r[0];
        float y = down ? r[2] + r[3] + 1 : r[2] - 1;
        float limit = getLayout().getPage(page).getHeight();
        if (y > limit && page + 1 < getLayout().getPageCount()) {
            page++;
            y = 0;
        } else if (y < 0 && page > 0) {
            page--;
            y = limit;
        }
        TextPosition next = getLayout().positionAt(page, r[1], y);
        if (next != null) {
            setSelection(extend ? anchor : next, next);
        }
    }

    @Override
    public void keyPressed(int keyCode) {
        if (hfMode != 0) {
            if (keyCode == 27) {
                closeHeaderFooter();
            } else if (keyCode == 8 || keyCode == -8) {
                hfBackspace();
            } else if (keyCode == 10 || keyCode == 13) {
                hfType("\n");
            } else if (keyCode >= 32 && keyCode < 0xffff && keyCode != 127) {
                hfType(String.valueOf((char) keyCode));
            } else {
                super.keyPressed(keyCode);
            }
            return;
        }
        if (inputHandle != null && editable && caret != null && isLateKey(keyCode)) {
            typeText(String.valueOf((char) keyCode));
            return;
        }
        if (inputHandle != null || !editable || caret == null) {
            super.keyPressed(keyCode);
            return;
        }
        boolean shift = Display.getInstance().isShiftKeyDown();
        int game = Display.getInstance().getGameAction(keyCode);
        if (!objectSelection.isEmpty() && objectKey(keyCode, game, shift)) {
            return;
        }
        if (keyCode == 8 || keyCode == -8) {
            deleteBackward();
        } else if (keyCode == 127) {
            deleteForward();
        } else if (keyCode == 10 || keyCode == 13) {
            typeText("\n");
        } else if (game == Display.GAME_LEFT) {
            moveCaret(false, shift);
        } else if (game == Display.GAME_RIGHT) {
            moveCaret(true, shift);
        } else if (game == Display.GAME_UP) {
            moveCaretLine(false, shift);
        } else if (game == Display.GAME_DOWN) {
            moveCaretLine(true, shift);
        } else if (keyCode >= 32 && keyCode < 0xffff) {
            typeText(String.valueOf((char) keyCode));
        } else {
            super.keyPressed(keyCode);
        }
    }

    // A typed key that reaches the view through the key pipeline while a session is bound.
    // Every port hands a key to the session once one is bound, and to the pipeline only before
    // that, deciding as the key arrives; a key typed as the view opened (straight after a new
    // slide text box) went down before the session and arrived after it, and was dropped:
    // "one" became "ne". It cannot come through the session as well, so it is typed here, as
    // EditorView types its own late keys.
    private static boolean isLateKey(int keyCode) {
        Display d = Display.getInstance();
        if (keyCode < 32 || keyCode == 127 || keyCode >= 0xffff || d.isControlKeyDown() || d.isMetaKeyDown()
                || d.isAltKeyDown()) {
            return false;
        }
        int game = d.getGameAction(keyCode);
        return game != Display.GAME_UP && game != Display.GAME_DOWN && game != Display.GAME_LEFT
                && game != Display.GAME_RIGHT && game != Display.GAME_FIRE;
    }

    // Delete removes the selected objects and the arrows nudge them, a point at a
    // time or ten with Shift; any other key leaves the objects and goes to the text
    private boolean objectKey(int keyCode, int game, boolean shift) {
        if (keyCode == 8 || keyCode == -8 || keyCode == 127) {
            deleteSelectedObjects();
            return true;
        }
        float step = shift ? 10 : 1;
        if (game == Display.GAME_UP || game == Display.GAME_DOWN) {
            moveSelectedObjects(0, game == Display.GAME_UP ? -step : step);
            return true;
        }
        if (game == Display.GAME_LEFT || game == Display.GAME_RIGHT) {
            moveSelectedObjects(game == Display.GAME_LEFT ? -step : step, 0);
            return true;
        }
        clearObjectSelection();
        return false;
    }

    // ------------------------------------------------------------------ text input

    private void startInput() {
        if (inputHandle == null && editable && caret != null
                && Display.getInstance().isTextInputSupported()) {
            inputHandle = Display.getInstance().startTextInput(this, getConfig());
        }
    }

    private void stopInput() {
        if (inputHandle != null) {
            Display.getInstance().stopTextInput(inputHandle);
        }
        inputHandle = null;
        // the word being spelled stays as it is; the next session composes its own
        composing = null;
        composedAt = null;
    }

    private void pushInputState() {
        if (inputHandle != null) {
            Display.getInstance().updateTextInputState(inputHandle, getEditingState());
        }
    }

    private Paragraph caretParagraph() {
        return caret == null ? null : model.findParagraph(caret.paragraphId);
    }

    /// Typed text from the platform's keyboard or input method. A word the method was
    /// composing is replaced by it: the keyboard commits its correction of what it spelled.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text
    @Override
    public void commitText(String text) {
        if (composing == null) {
            typeText(text);
            return;
        }
        replaceComposition(text == null ? "" : text);
        composing = null;
        composedAt = null;
        pushInputState();
    }

    /// The word an input method is spelling, before it commits it. It is in the document as
    /// typed text from the first letter, so it shows while it is spelled, and each change
    /// replaces it; a keyboard such as Android's composes every word this way.
    ///
    /// #### Parameters
    ///
    /// - `text`: the composing text
    ///
    /// - `relativeCaret`: ignored; the caret stays at the end of the word
    @Override
    public void setComposingText(String text, int relativeCaret) {
        if (!editable) {
            return;
        }
        String t = text == null ? "" : text;
        replaceComposition(t);
        composing = t.length() == 0 ? null : t;
        composedAt = composing == null ? null : inputKey(baseEditingState());
        pushInputState();
    }

    /// The word being composed stays as it was spelled.
    @Override
    public void finishComposing() {
        composing = null;
        composedAt = null;
        pushInputState();
    }

    // replaces the word being composed, which ends at the caret, with text; only what differs
    // is deleted and typed, through the same keys a person would use, so every mode (a text
    // box, a header) takes it. A caret moved since (a tap elsewhere) left that word as it was
    private void replaceComposition(String text) {
        String was = composing != null && inputKey(baseEditingState()).equals(composedAt) ? composing : "";
        int keep = 0;
        while (keep < was.length() && keep < text.length() && was.charAt(keep) == text.charAt(keep)) {
            keep++;
        }
        for (int i = was.length() - keep; i > 0; i--) {
            onKeyCommand(TextInputClient.KEY_BACKSPACE, 0);
        }
        if (keep < text.length()) {
            typeText(text.substring(keep));
        }
    }

    // where the caret is in which text: the same key after a compose means nothing moved it
    private static String inputKey(TextInputState s) {
        return s.getSelectionStart() + ":" + s.getSelectionEnd() + ":" + s.getText();
    }

    /// Deletes around the caret, within its paragraph.
    ///
    /// #### Parameters
    ///
    /// - `before`: characters before the caret
    ///
    /// - `after`: characters after it
    @Override
    public void deleteSurroundingText(int before, int after) {
        if (shapeEditId != null && editable && shapeText() != null) {
            shapeReplace(shapeCaret - before, shapeCaret + after, "");
            return;
        }
        Paragraph p = caretParagraph();
        if (p == null || !editable) {
            return;
        }
        if (before > 0 && caret.offset == 0) {
            deleteBackward();
            return;
        }
        int a = Math.max(0, caret.offset - before);
        int b = Math.min(p.text.length(), caret.offset + after);
        setCaret(model.delete(new TextPosition(p.id, a), new TextPosition(p.id, b)));
    }

    /// A key command from the platform.
    ///
    /// #### Parameters
    ///
    /// - `command`: one of the `TextInputClient` commands
    ///
    /// - `modifiers`: modifier bits
    @Override
    public void onKeyCommand(int command, int modifiers) {
        boolean shift = (modifiers & TextInputClient.MOD_SHIFT) != 0;
        if (hfMode != 0) {
            hfKey(command, shift);
            return;
        }
        if (navigate(command, modifiers, shift)) {
            return;
        }
        switch (command) {
            case TextInputClient.KEY_BACKSPACE:
                deleteBackward();
                break;
            case TextInputClient.KEY_DELETE:
                deleteForward();
                break;
            case TextInputClient.KEY_UNDO:
                model.undo();
                break;
            case TextInputClient.KEY_REDO:
                model.redo();
                break;
            case TextInputClient.KEY_TAB:
                if (!tabKey(shift)) {
                    typeText("\t");
                }
                break;
            case TextInputClient.KEY_COPY:
                copySelection();
                break;
            case TextInputClient.KEY_CUT:
                cutSelection();
                break;
            case TextInputClient.KEY_PASTE:
                pasteClipboard();
                break;
            case TextInputClient.KEY_SELECT_ALL:
                selectAll();
                break;
            default:
                break;
        }
    }

    /// The Enter action splits the paragraph.
    ///
    /// #### Parameters
    ///
    /// - `action`: the action
    @Override
    public void onEditorAction(int action) {
        typeText("\n");
    }

    /// The caret's paragraph, as the platform sees the text being edited, with the word an
    /// input method is composing marked: a keyboard told nothing is composing takes its word
    /// as abandoned and starts over.
    ///
    /// #### Returns
    ///
    /// the state
    @Override
    public TextInputState getEditingState() {
        TextInputState s = baseEditingState();
        int end = s.getSelectionStart();
        if (composing != null && end == s.getSelectionEnd() && end >= composing.length()
                && inputKey(s).equals(composedAt)) {
            return new TextInputState(s.getText(), end, end, end - composing.length(), end);
        }
        return s;
    }

    private TextInputState baseEditingState() {
        String st = shapeText();
        if (st != null) {
            // the drawing's text is what typing changes, so it is what the platform edits:
            // reporting the anchor paragraph sent the platform's ranges into the wrong text
            int c = Math.max(0, Math.min(st.length(), shapeCaret));
            int[] sel = getShapeTextSelection();
            // the selection is reported too: the platform enables Copy and Cut from it
            return sel == null ? new TextInputState(st, c, c) : new TextInputState(st, sel[0], sel[1]);
        }
        Paragraph p = caretParagraph();
        if (p == null) {
            return new TextInputState("", 0, 0);
        }
        int a = caret.offset;
        int b = caret.offset;
        TextPosition[] sel = getSelection();
        if (sel != null && sel[0].paragraphId.equals(p.id) && sel[1].paragraphId.equals(p.id)) {
            a = sel[0].offset;
            b = sel[1].offset;
        }
        return new TextInputState(p.text.plainText(), a, b);
    }

    /// The caret rectangle in screen coordinates.
    ///
    /// #### Returns
    ///
    /// `{x, y, width, height}`
    @Override
    public int[] getCaretRect() {
        if (shapeText() != null) {
            return shapeCaretRect(shapeCaret);
        }
        return caret == null ? new int[] {getAbsoluteX(), getAbsoluteY(), 1, 1}
                : rectForOffset(caret.offset);
    }

    /// Multi-line text with autocorrect.
    ///
    /// #### Returns
    ///
    /// the configuration
    @Override
    public TextInputConfig getConfig() {
        return new TextInputConfig().setMultiline(true).setAutoCorrect(true)
                .setAutoCapitalize(true);
    }

    /// Nothing to do.
    @Override
    public void inputFocusGained() {
        // the caret is already showing
    }

    /// The platform let go of input.
    @Override
    public void inputFocusLost() {
        inputHandle = null;
    }

    /// Nothing to undo: composing text is never inserted before it is committed.
    @Override
    public void cancelComposing() {
        // nothing pending
    }

    /// The caret and selection rectangles the platform places its candidate window by.
    ///
    /// #### Returns
    ///
    /// the snapshot
    @Override
    public TextInputGeometry getGeometrySnapshot() {
        return TextInputGeometry.measure(this);
    }

    /// The length of the caret's paragraph.
    ///
    /// #### Returns
    ///
    /// the length
    @Override
    public int getTextLength() {
        String st = shapeText();
        if (st != null) {
            return st.length();
        }
        Paragraph p = caretParagraph();
        return p == null ? 0 : p.text.length();
    }

    /// Part of the caret's paragraph.
    ///
    /// #### Parameters
    ///
    /// - `start`: from
    ///
    /// - `end`: to
    ///
    /// #### Returns
    ///
    /// the text
    @Override
    public String getTextRange(int start, int end) {
        String t = shapeText();
        if (t == null) {
            Paragraph p = caretParagraph();
            if (p == null) {
                return "";
            }
            t = p.text.plainText();
        }
        int a = Math.max(0, Math.min(t.length(), start));
        int b = Math.max(a, Math.min(t.length(), end));
        return t.substring(a, b);
    }

    /// Where an offset of the caret's paragraph is on screen.
    ///
    /// #### Parameters
    ///
    /// - `offset`: the offset
    ///
    /// #### Returns
    ///
    /// `{x, y, width, height}` in screen coordinates
    @Override
    public int[] rectForOffset(int offset) {
        if (shapeText() != null) {
            return shapeCaretRect(offset);
        }
        Paragraph p = caretParagraph();
        int[] r = p == null ? null : rectForPosition(new TextPosition(p.id, offset));
        return r == null ? new int[] {getAbsoluteX(), getAbsoluteY(), 1, 1} : r;
    }

    /// Shows a passive second caret at `at`: a thin translucent bar that does not blink, for
    /// where another view of the same document is, such as the source beside a markup page.
    ///
    /// #### Parameters
    ///
    /// - `at`: the position, or null to hide it
    ///
    /// - `color`: the bar's RGB colour
    public void setGhostCaret(TextPosition at, int color) {
        ghostCaret = at;
        ghostColor = color;
        repaint();
    }

    /// The position of the passive caret, or null when none shows.
    ///
    /// #### Returns
    ///
    /// the position
    public TextPosition getGhostCaret() {
        return ghostCaret;
    }

    private void paintGhostCaret(Graphics g) {
        int[] r = rectForPosition(ghostCaret);
        if (r == null) {
            return;
        }
        int alpha = g.getAlpha();
        g.setColor(ghostColor);
        g.setAlpha(alpha * 140 / 255);
        g.fillRect(r[0] - getAbsoluteX() + getX(), r[1] - getAbsoluteY() + getY(),
                Math.max(2, Math.round(2 * getScale())), r[3]);
        g.setAlpha(alpha);
    }

    /// Scrolls the least distance that brings `position` into view with a margin, and not at
    /// all while it is already in view. The caret does not move.
    ///
    /// #### Parameters
    ///
    /// - `position`: a position in this document
    public void revealPosition(TextPosition position) {
        if (position == null || getHeight() <= 0) {
            return;
        }
        float[] r = getLayout().caretRect(position);
        if (r == null) {
            return;
        }
        float scale = getScale();
        int margin = getHeight() / 8;
        int top = pageTop((int) r[0]) + Math.round(r[2] * scale);
        int bottom = top + Math.max(1, Math.round(r[3] * scale));
        int y = getOffsetY();
        if (top < y) {
            scrollTo(getOffsetX(), Math.max(0, top - margin));
        } else if (bottom > y + getHeight()) {
            scrollTo(getOffsetX(), Math.min(getMaxOffsetY(), bottom - getHeight() + margin));
        }
    }

    /// Where a caret at any position would be drawn, in screen coordinates. Editors
    /// use it to show other people's carets in a shared document.
    ///
    /// #### Parameters
    ///
    /// - `position`: a position in this document
    ///
    /// #### Returns
    ///
    /// `{x, y, width, height}`, or null when the position is not laid out
    public int[] rectForPosition(TextPosition position) {
        float[] r = position == null ? null : getLayout().caretRect(position);
        if (r == null) {
            return null;
        }
        float scale = getScale();
        int x = getAbsoluteX() - getOffsetX() + pageLeft((int) r[0]) + Math.round(r[1] * scale);
        int y = getAbsoluteY() - getOffsetY() + pageTop((int) r[0]) + Math.round(r[2] * scale);
        return new int[] {x, y, 1, Math.max(1, Math.round(r[3] * scale))};
    }

    /// The offset in the caret's paragraph nearest a screen point.
    ///
    /// #### Parameters
    ///
    /// - `x`: screen x
    ///
    /// - `y`: screen y
    ///
    /// #### Returns
    ///
    /// the offset
    @Override
    public int offsetAtPoint(int x, int y) {
        if (shapeText() != null) {
            int at = shapeTextOffsetAt(x - getAbsoluteX(), y - getAbsoluteY());
            return at < 0 ? shapeCaret : at;
        }
        TextPosition p = positionAt(x - getAbsoluteX(), y - getAbsoluteY());
        if (p == null || caret == null || !p.paragraphId.equals(caret.paragraphId)) {
            return caret == null ? 0 : caret.offset;
        }
        return p.offset;
    }

    /// The selection rectangles of a range of the caret's paragraph.
    ///
    /// #### Parameters
    ///
    /// - `start`: from
    ///
    /// - `end`: to
    ///
    /// #### Returns
    ///
    /// the rectangle from the start's caret to the end's, as `{x, y, w, h}`
    @Override
    public int[] selectionRects(int start, int end) {
        int[] a = rectForOffset(start);
        int[] b = rectForOffset(end);
        return new int[] {a[0], a[1], Math.max(1, b[0] - a[0]), a[3]};
    }

    /// Replaces part of the caret's paragraph.
    ///
    /// #### Parameters
    ///
    /// - `start`: from
    ///
    /// - `end`: to
    ///
    /// - `text`: the replacement
    @Override
    public void replaceRange(int start, int end, String text) {
        if (shapeEditId != null && editable && shapeText() != null) {
            shapeReplace(start, end, text);
            return;
        }
        Paragraph p = caretParagraph();
        if (p == null || !editable) {
            return;
        }
        int a = Math.max(0, Math.min(p.text.length(), start));
        int b = Math.max(a, Math.min(p.text.length(), end));
        TextPosition at = model.delete(new TextPosition(p.id, a), new TextPosition(p.id, b));
        setCaret(at);
        typeText(text);
    }

    /// Selects part of the caret's paragraph.
    ///
    /// #### Parameters
    ///
    /// - `start`: the anchor
    ///
    /// - `end`: the caret
    @Override
    public void setSelectionRange(int start, int end) {
        if (shapeText() != null) {
            setShapeTextSelection(start, end);
            return;
        }
        Paragraph p = caretParagraph();
        if (p == null) {
            return;
        }
        int a = Math.max(0, Math.min(p.text.length(), start));
        int b = Math.max(0, Math.min(p.text.length(), end));
        setSelection(new TextPosition(p.id, a), new TextPosition(p.id, b));
    }

    /// Applies `first`, then `then`: two formatting choices made before typing.
    private static final class ComposedMapper implements RichText.StyleMapper {
        private final RichText.StyleMapper first;
        private final RichText.StyleMapper then;

        ComposedMapper(RichText.StyleMapper first, RichText.StyleMapper then) {
            this.first = first;
            this.then = then;
        }

        @Override
        public TextStyle map(TextStyle style) {
            return then.map(first.map(style));
        }
    }
}
