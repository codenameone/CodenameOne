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
package com.codename1.ui.table;

import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.CodeEditor;
import com.codename1.ui.Display;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.ScrollSurface;
import com.codename1.ui.TopLevelContainer;
import com.codename1.ui.Command;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.DataChangedListener;
import com.codename1.ui.events.SelectionListener;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.Layout;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.util.EventDispatcher;

import java.util.ArrayList;
import java.util.List;

/// A grid of data for large sets: a `TableModel` or a tree of rows, with
/// sorting, filtering, grouping, frozen columns, resizable and movable
/// columns, selection, keyboard navigation and editing in place.
///
/// The grid paints its cells itself, like the `com.codename1.ui.scheduler`
/// views. There is no component per cell or per row: only the rows on screen
/// are painted, sorting and filtering move row numbers in an array and never
/// the data, and opening a node of a tree costs what it shows. A million rows
/// scroll as one hundred do. `Table`, which lays out a component per cell,
/// is the class for a small form laid out as a table.
///
/// ```java
/// TableModel model = new DefaultTableModel(new String[]{"Name", "Team", "Score"}, new Object[][]{
///         {"dana", "red", 7}, {"Ann", "blue", 3}, {"carl", "red", 9}}, true);
/// Form form = new Form("Scores", new BorderLayout());
/// DataGrid grid = new DataGrid(model);
/// grid.getColumn(0).setFlex(1);
/// grid.getColumn(2).setKind(GridColumn.Kind.NUMBER).setAggregate(GridAggregate.SUM);
/// grid.setFrozenColumns(1);
/// grid.sortBy(grid.getColumn(2), false);
/// form.add(BorderLayout.CENTER, grid);
/// form.show();
/// ```
///
/// #### Rows
///
/// A row number of the grid is a *view row*: an index into what is shown
/// after filtering, sorting, grouping and the opening of nodes. It is not a
/// row of the model; `getModelRow(int)` and `getNode(int)` translate it.
///
/// #### Trees
///
/// Built over a `TreeTableModel`, the grid is a tree table: the tree column
/// (`setTreeColumn`, the first visible one by default) shows each node
/// indented under its parent with an arrow that opens it. Children are asked
/// of the model when a node is first opened. Sorting orders siblings.
///
/// #### Editing
///
/// A cell is edited when its column and its model both allow it. A boolean
/// toggles with a tap. Any other value is edited by its column's
/// `GridCellEditor`, which supplies a component the grid lays over the cell
/// while it is edited and removes afterwards: a text field, or a picker for
/// a date or a choice.
///
/// #### Styles
///
/// `DataGrid` (the background), `DataGridHeader`, `DataGridRow` and its
/// selected state, `DataGridRowAlt` (every other row), `DataGridGroupRow`,
/// `DataGridLine` (the foreground is the colour of the grid lines),
/// `DataGridCheck` and `DataGridEditor`. Only colours, fonts and paddings are
/// read; nothing has a border.
public class DataGrid extends ScrollSurface {

    /// What a tap selects.
    public enum SelectionMode {
        /// Nothing is selected; the keyboard still moves between cells.
        NONE,
        /// One row.
        SINGLE_ROW,
        /// Any rows: Shift extends from the last row chosen, Control or
        /// Command adds and removes one, and a mouse drag selects a range.
        MULTIPLE_ROWS,
        /// One cell, outlined, in a row that is shown selected.
        SINGLE_CELL,
        /// A rectangle of cells, as a spreadsheet selects: a tap chooses a cell, and Shift with
        /// a tap or an arrow, or a drag, stretches the rectangle from it. Only the rectangle is
        /// shown selected, and the cell the keyboard is on is outlined.
        CELL_RANGE
    }

    private static final int GESTURE_NONE = 0;
    private static final int GESTURE_RESIZE = 1;
    private static final int GESTURE_MOVE = 2;
    private static final int GESTURE_SELECT = 3;
    private static final int GESTURE_ROW_RESIZE = 4;

    private GridRows rows;
    private FlatRows flat;
    private TreeRows tree;
    private boolean listening;
    private final DataChangedListener modelListener = new DataChangedListener() {
        @Override
        public void dataChanged(int row, int column) {
            modelChanged(row, column);
        }
    };

    private final ArrayList<GridColumn> columns = new ArrayList<GridColumn>();
    private GridColumn treeColumn;
    private int frozen;
    private final ArrayList<GridColumn> sortColumns = new ArrayList<GridColumn>();
    private final ArrayList<Boolean> sortAscending = new ArrayList<Boolean>();

    private SelectionMode selectionMode = SelectionMode.MULTIPLE_ROWS;
    private final GridSelection selection = new GridSelection();
    private int lead = -1;
    private int leadColumn;
    // the column the cell range was started from, in CELL_RANGE
    private int anchorColumn;
    private int anchor = -1;

    private float rowHeightMM;
    private boolean headerVisible = true;
    private boolean striped = true;
    private boolean horizontalLines = true;
    private boolean verticalLines = true;
    private boolean textOverflow;
    private String emptyText = "";
    private GridCellRenderer defaultRenderer = new DefaultGridCellRenderer();
    private GridCellEditor defaultEditor = new DefaultGridCellEditor();
    private GridCellPicker cellPicker;
    private boolean picking;
    private com.codename1.ui.Painter overlayPainter;

    // layout
    private boolean dirty = true;
    private int laidW = -1;
    private int laidH = -1;
    private int laidGen = -1;
    private GridColumn[] vis = new GridColumn[0];
    // merged cells, each {top row, left column, bottom row, right column}
    private int[][] merged = new int[0][];
    private int[] colX = new int[0];
    private int[] colW = new int[0];
    private int frozenCount;
    private int frozenW;
    private int frozenRows;
    // the frozen rows laid out: how many, and their height under the header
    private int frozenRowCount;
    private int frozenRowsH;
    // the view rows a paint pass may draw, from rowLo up to rowHi exclusive
    private int rowLo;
    private int rowHi = Integer.MAX_VALUE;
    private int scrollW;
    private int rowH = 1;
    // The zoom: every length and font the grid draws is scaled by it.
    private float zoom = 1f;
    // Styles copied at the current zoom, keyed by the theme's own style.
    private final java.util.IdentityHashMap<Style, Style> zoomedStyles = new java.util.IdentityHashMap<Style, Style>();
    // Fonts derived at the current zoom, keyed by the unscaled font.
    private final java.util.IdentityHashMap<Font, Font> zoomedFonts = new java.util.IdentityHashMap<Font, Font>();
    // Per-row heights: view row -> millimetres, empty on the uniform path.
    private final java.util.HashMap<Integer, Float> rowHeightsMM = new java.util.HashMap<Integer, Float>();
    // Derived from rowHeightsMM for rowH = ovFor: the overridden rows sorted,
    // their pixel heights, and ovDelta[i] the sum of (height - rowH) of the
    // first i of them. Rebuilt lazily; ovFor < 0 means stale.
    private int[] ovRows = new int[0];
    private int[] ovH = new int[0];
    private long[] ovDelta = new long[1];
    private int ovFor = -1;
    private final EventDispatcher rowResizeListeners = new EventDispatcher();
    private int resizedRow = -1;
    private int dragRow = -1;
    private int dragStartY;
    private int dragStartH;
    // the height the row had of its own when the drag started, or 0
    private float dragStartMM;
    private int headerH;
    // the row-number gutter at the start of the frozen region, 0 when hidden
    private boolean rowNumbers;
    private int gutterW;
    private int indentW;
    private int arrowW;

    // gestures
    private int gesture;
    private int dragColumn = -1;
    private int dragStartX;
    private int dragStartW;
    private int dragX;
    private int moveTarget = -1;

    // editing
    private int editRow = -1;
    private GridColumn editColumn;
    private Component editor;
    private GridCellEditor editorSource;
    private Container editorHolder;
    private Object editKey;
    private boolean committing;
    // True while the selection is what selectAll() made it: only then does a
    // rebuild select every row again, however many there are now.
    private boolean selectedAll;

    private final GridCell cell = new GridCell();
    private final EventDispatcher selectionListeners = new EventDispatcher();
    private final EventDispatcher actionListeners = new EventDispatcher();
    private final EventDispatcher zoomListeners = new EventDispatcher();

    /// A grid with no data.
    public DataGrid() {
        this(new DefaultTableModel(new String[0], new Object[0][]));
    }

    /// A grid over the rows of a table model, with a column for each of its
    /// columns.
    public DataGrid(TableModel model) {
        setUIID("DataGrid");
        setModel(model);
        initSemantics();
    }

    /// A tree grid over a tree table model, with a column for each of its
    /// columns.
    public DataGrid(TreeTableModel model) {
        setUIID("DataGrid");
        setModel(model);
        initSemantics();
    }

    // A screen reader cannot read painted cells, so the grid describes what
    // is on screen as virtual nodes: a header row, then a row per visible row
    // with a cell per column. Rows are keyed by model row (or tree node) so a
    // sort moves a node without renaming it.
    private void initSemantics() {
        getSemantics().setRole(com.codename1.ui.accessibility.AccessibilityRole.GRID)
                .setChildProvider(new com.codename1.ui.accessibility.AccessibilityChildProvider() {
                    @Override
                    public List<com.codename1.ui.accessibility.AccessibilityNode> getAccessibilityChildren(
                            Component host) {
                        return accessibilityRows();
                    }
                });
    }

    private List<com.codename1.ui.accessibility.AccessibilityNode> accessibilityRows() {
        refreshLayout();
        List<com.codename1.ui.accessibility.AccessibilityNode> out =
                new ArrayList<com.codename1.ui.accessibility.AccessibilityNode>();
        int n = rows.size();
        getSemantics().setCollectionInfo(new com.codename1.ui.accessibility.AccessibilityCollectionInfo(
                n + (headerH > 0 ? 1 : 0), vis.length));
        int[] b = new int[4];
        if (headerH > 0) {
            com.codename1.ui.accessibility.AccessibilityNode head =
                    new com.codename1.ui.accessibility.AccessibilityNode("header");
            head.setRole(com.codename1.ui.accessibility.AccessibilityRole.ROW);
            for (int i = 0; i < vis.length; i++) {
                getCellBounds(0, i, b);
                int dir = getSortDirection(vis[i]);
                head.addChild(new com.codename1.ui.accessibility.AccessibilityNode("h" + vis[i].getModelColumn())
                        .setRole(com.codename1.ui.accessibility.AccessibilityRole.COLUMN_HEADER)
                        .setLabel(vis[i].getTitle())
                        .setValue(dir > 0 ? "ascending" : dir < 0 ? "descending" : null)
                        .setCollectionItemInfo(new com.codename1.ui.accessibility.AccessibilityCollectionItemInfo(0, i))
                        .setBounds(new com.codename1.ui.geom.Rectangle(b[0], 0, b[2], headerH)));
            }
            out.add(head);
        }
        if (n == 0 || rowH <= 0) {
            return out;
        }
        int first = Math.max(frozenRowCount, rowAtOffset(frozenRowsH + getOffsetY()));
        int last = Math.min(n - 1, rowAtOffset(frozenRowsH + getOffsetY() + getBodyHeight()));
        // the frozen rows, then the body rows in view
        for (int r = frozenRowCount > 0 ? 0 : first; r <= last;
                r = r + 1 == frozenRowCount && first > frozenRowCount ? first : r + 1) {
            final int view = r;
            int model = getModelRow(r);
            Object node = getNode(r);
            String key = model >= 0 ? "r" + model : node != null ? "n" + System.identityHashCode(node) : "v" + r;
            com.codename1.ui.accessibility.AccessibilityNode row =
                    new com.codename1.ui.accessibility.AccessibilityNode(key);
            row.setRole(com.codename1.ui.accessibility.AccessibilityRole.ROW)
                    .setSelected(Boolean.valueOf(selection.contains(r)))
                    .setCollectionItemInfo(new com.codename1.ui.accessibility.AccessibilityCollectionItemInfo(
                            r + (headerH > 0 ? 1 : 0), 0));
            if (rows.isExpandable(r)) {
                row.setExpanded(Boolean.valueOf(rows.isExpanded(r)));
            }
            row.addAction(new com.codename1.ui.accessibility.AccessibilityAction(
                    com.codename1.ui.accessibility.AccessibilityAction.ACTIVATE, null,
                    new com.codename1.ui.accessibility.AccessibilityAction.Handler() {
                        @Override
                        public boolean perform(Component component, Object argument) {
                            activateRow(view);
                            return true;
                        }
                    }));
            StringBuilder label = new StringBuilder();
            int left = Integer.MAX_VALUE;
            int right = Integer.MIN_VALUE;
            int top = Integer.MAX_VALUE;
            int bottom = Integer.MIN_VALUE;
            for (int i = 0; i < vis.length; i++) {
                getCellBounds(r, i, b);
                left = Math.min(left, b[0]);
                right = Math.max(right, b[0] + b[2]);
                top = Math.min(top, b[1]);
                bottom = Math.max(bottom, b[1] + b[3]);
                String text = rows.isGroup(r) && i == 0 ? rows.groupLabel(r)
                        : vis[i].format(rows.value(r, vis[i].getModelColumn()));
                // an empty cell adds nothing to what is read out, not a pause per column
                if (text != null && text.length() > 0) {
                    if (label.length() > 0) {
                        label.append(", ");
                    }
                    label.append(text);
                }
                row.addChild(new com.codename1.ui.accessibility.AccessibilityNode(key + "c" + vis[i].getModelColumn())
                        .setRole(com.codename1.ui.accessibility.AccessibilityRole.CELL)
                        .setLabel(cellName(vis[i].getTitle(), r))
                        .setValue(text == null || text.length() == 0 ? null : text)
                        .setCollectionItemInfo(new com.codename1.ui.accessibility.AccessibilityCollectionItemInfo(
                                r + (headerH > 0 ? 1 : 0), i))
                        .setBounds(new com.codename1.ui.geom.Rectangle(b[0], b[1], b[2], b[3])));
            }
            // a row with nothing in it is still a control a screen reader can activate, and one
            // with no label is announced as nothing at all. Where rows are numbered on screen the
            // row is that number, as its header shows it: named by what it held, a sheet's row
            // lost its number once a cell was filled, and every value was read twice, on the
            // row and again on its cell, "Revenue" then "B2, Revenue".
            boolean numbered = rowNumbers && !rows.isGroup(r);
            row.setLabel(numbered || label.length() == 0 ? "Row " + (r + 1) : label.toString());
            // A row given no bounds took the grid's, and a screen reader's focus on any row
            // outlined the whole sheet.
            if (right > left && bottom > top) {
                row.setBounds(new com.codename1.ui.geom.Rectangle(left, top, right - left, bottom - top));
            }
            out.add(row);
        }
        return out;
    }

    // A cell is named by its column, "Amount: 12" -- and an empty one was "Amount:", read as
    // that and nothing else. Where rows are numbered on screen the number is part of the name,
    // as a spreadsheet writes it, "B4" under a column named by letters and "Amount 4" otherwise;
    // what the cell holds is its value.
    private String cellName(String title, int row) {
        if (!rowNumbers) {
            return title;
        }
        boolean letters = title != null && title.length() > 0;
        for (int i = 0; letters && i < title.length(); i++) {
            char c = title.charAt(i);
            letters = c >= 'A' && c <= 'Z';
        }
        return letters ? title + (row + 1) : title + " " + (row + 1);
    }

    // What a screen reader's activation of a row does: what a tap does.
    private void activateRow(int r) {
        if (r < 0 || r >= rows.size()) {
            return;
        }
        if (rows.isExpandable(r)) {
            setExpanded(r, !rows.isExpanded(r));
            return;
        }
        if (selectionMode != SelectionMode.NONE) {
            setSelectedRow(r);
        }
        actionListeners.fireActionEvent(new ActionEvent(this, ActionEvent.Type.Other));
    }

    // ------------------------------------------------------------- models

    /// Shows the rows of a table model, with a column for each of its
    /// columns. Sorting, filtering and grouping are kept when their columns
    /// still exist.
    public final void setModel(TableModel model) {
        cancelEdit();
        unlisten();
        flat = new FlatRows(model);
        tree = null;
        rows = flat;
        resetColumns(model.getColumnCount());
        listen();
        rebuildKeepingNothing();
    }

    /// Shows the nodes of a tree table model, with a column for each of its
    /// columns. The roots are shown closed.
    public final void setModel(TreeTableModel model) {
        cancelEdit();
        unlisten();
        flat = null;
        tree = new TreeRows(model);
        rows = tree;
        resetColumns(model.getColumnCount());
        rebuildKeepingNothing();
    }

    /// The table model shown, or null for a tree grid.
    public TableModel getTableModel() {
        return flat == null ? null : flat.model();
    }

    /// The tree model shown, or null for a flat grid.
    public TreeTableModel getTreeModel() {
        return tree == null ? null : tree.model();
    }

    /// Whether this is a tree grid.
    public boolean isTree() {
        return tree != null;
    }

    private void resetColumns(int count) {
        columns.clear();
        sortColumns.clear();
        sortAscending.clear();
        treeColumn = null;
        for (int i = 0; i < count; i++) {
            String name = rows.columnName(i);
            columns.add(new GridColumn(i, name == null ? "" : name));
        }
        if (flat != null) {
            flat.setGroupColumn(null);
        }
        pushColumns();
    }

    private void pushColumns() {
        GridColumn[] all = new GridColumn[columns.size()];
        columns.toArray(all);
        if (flat != null) {
            flat.setColumns(all);
        }
        GridColumn[] sc = new GridColumn[sortColumns.size()];
        boolean[] sa = new boolean[sc.length];
        for (int i = 0; i < sc.length; i++) {
            sc[i] = sortColumns.get(i);
            sa[i] = sortAscending.get(i).booleanValue();
        }
        rows.setSort(sc, sa);
        dirty = true;
    }

    private void listen() {
        if (!listening && flat != null && isInitialized()) {
            flat.model().addDataChangeListener(modelListener);
            listening = true;
        }
    }

    private void unlisten() {
        if (listening && flat != null) {
            flat.model().removeDataChangeListener(modelListener);
        }
        listening = false;
    }

    @Override
    protected void initComponent() {
        super.initComponent();
        boolean was = listening;
        listen();
        if (!was && listening) {
            // It may have changed while nobody listened.
            refresh();
        }
    }

    @Override
    protected void deinitialize() {
        commitEdit();
        unlisten();
        super.deinitialize();
    }

    // A TableModel fires (row, column) for a changed cell. It has no event
    // for an inserted or removed row: DefaultTableModel fires the cells of an
    // inserted row, and Integer.MIN_VALUE for a removed one. Selection and
    // edits remember rows by model index, so a change in the row count moves
    // them: a cell event that comes with more rows is taken as rows inserted
    // at that row, and a row count that shrank with no position drops the
    // selection rather than leave it on whatever record slid into its rows.
    // counts the times records came or went, which gives those after them other numbers
    private int recordsMoved;

    private void modelChanged(int row, int column) {
        if (flat == null) {
            refresh();
            return;
        }
        int delta = flat.model().getRowCount() - flat.modelRowsBuilt();
        if (delta != 0) {
            recordsMoved++;
        }
        if (row == Integer.MIN_VALUE) {
            // A removal, or "everything changed". With fewer or more rows
            // there is no position to follow. With the same rows, as when a
            // workbook recalculates or defines a name, the selection stays:
            // refresh() keeps it by key, as it does for a cell event, and
            // drops it itself when the row count moved. The model is changed on
            // the event thread and its event arrives before the next change, so
            // equal counts here never hide a removal behind an insertion.
            refresh();
            return;
        }
        if (delta == 0) {
            if (row >= 0 && !dependsOnValues(column)) {
                // A value changed where nothing depends on its order.
                repaint();
                return;
            }
            refresh();
            return;
        }
        // a cell being typed into goes with its row, as the selection does: rows put in
        // above it (someone else's, in a shared sheet) must not throw the typing away. It
        // closes only when its own row went
        Object editMoved = editor == null || committing ? null : shiftKey(editKey, Math.max(0, row), delta);
        if (editMoved == null) {
            dropEdit();
        }
        if (delta < 0 && (row < 0 || row >= flat.modelRowsBuilt())) {
            rebuildKeepingNothing();
            return;
        }
        Object[] keys = selectionKeys();
        Object leadKey = lead >= 0 && lead < rows.size() ? rows.key(lead) : null;
        boolean all = selectedAll && !selection.isEmpty() && selection.size() == rows.size();
        int at = Math.max(0, row);
        if (keys != null) {
            for (int i = 0; i < keys.length; i++) {
                keys[i] = shiftKey(keys[i], at, delta);
            }
        }
        leadKey = shiftKey(leadKey, at, delta);
        Object anchorKey = shiftKey(anchor >= 0 && anchor < rows.size() ? rows.key(anchor) : null, at, delta);
        rows.rebuild();
        // before the selection is restored: that tells the selection listeners, and one that
        // commits the edit has to write it to the row it was typed in
        if (editor != null && editMoved != null) {
            editKey = editMoved;
            editRow = rows.find(editKey);
            if (editRow < 0) {
                dropEdit();
            } else if (editorHolder != null) {
                editorHolder.revalidate();
            }
        }
        restoreSelection(keys, leadKey, all);
        anchor = anchorKey == null ? lead : rows.find(anchorKey);
    }

    // Whether a change to a value of the model column can move rows: it is
    // sorted or grouped by, or a filter may read it.
    private boolean dependsOnValues(int modelColumn) {
        if (rows.filter != null) {
            return true;
        }
        GridColumn g = flat.getGroupColumn();
        if (g != null && g.getModelColumn() == modelColumn) {
            return true;
        }
        for (GridColumn c : sortColumns) {
            if (c.getModelColumn() == modelColumn) {
                return true;
            }
        }
        return false;
    }

    // A model row index key after `delta` rows were inserted at `at`, or
    // removed from `at` on when negative; null for a removed row. Group keys
    // follow their values and are left alone.
    private static Object shiftKey(Object key, int at, int delta) {
        if (!(key instanceof Integer)) {
            return key;
        }
        int v = ((Integer) key).intValue();
        if (v < at) {
            return key;
        }
        if (delta < 0 && v < at - delta) {
            return null;
        }
        return Integer.valueOf(v + delta);
    }

    // Closes an open editor without writing it: the row it edits may no
    // longer be the row it is over, or exist at all.
    private void dropEdit() {
        if (editor != null && !committing) {
            committing = true;
            try {
                closeEditor();
            } finally {
                committing = false;
            }
        }
    }

    /// Reads the model again: filters, sorts and groups its rows anew and
    /// keeps the selection on the same rows where they are still shown.
    public void refresh() {
        Object[] keys = selectionKeys();
        Object leadKey = lead >= 0 && lead < rows.size() ? rows.key(lead) : null;
        if (flat != null && flat.model().getRowCount() != flat.modelRowsBuilt()) {
            // Rows came or went while no one was listening: where is unknown.
            rebuildKeepingNothing();
            return;
        }
        boolean all = selectedAll && !selection.isEmpty() && selection.size() == rows.size();
        dropEdit();
        if (tree != null) {
            tree.forget(null);
        } else {
            rows.rebuild();
        }
        restoreSelection(keys, leadKey, all);
    }

    /// Asks the tree model again for the children of one node, and shows
    /// them. Use it after the children of a node changed; `refresh()` reads
    /// the whole tree again.
    public void refreshNode(Object node) {
        if (tree == null) {
            return;
        }
        Object[] keys = selectionKeys();
        Object leadKey = lead >= 0 && lead < rows.size() ? rows.key(lead) : null;
        dropEdit();
        tree.forget(node);
        restoreSelection(keys, leadKey, false);
    }

    private void rebuildKeepingNothing() {
        dropEdit();
        selectedAll = false;
        selection.clear();
        lead = -1;
        anchor = -1;
        rows.rebuild();
        dirty = true;
        repaint();
    }

    // Keys of the selected rows, or null when there are too many to be worth
    // remembering one by one.
    private Object[] selectionKeys() {
        int n = selection.size();
        if (n == 0 || n > 100000 || (selectedAll && n == rows.size())) {
            return null;
        }
        int[] sel = selection.toArray();
        Object[] keys = new Object[sel.length];
        for (int i = 0; i < sel.length; i++) {
            keys[i] = sel[i] < rows.size() ? rows.key(sel[i]) : null;
        }
        return keys;
    }

    private void restoreSelection(Object[] keys, Object leadKey, boolean all) {
        int oldLead = lead;
        selection.clear();
        selectedAll = all;
        if (all && rows.size() > 0) {
            selection.set(0, rows.size() - 1);
        } else if (keys != null) {
            for (Object key : keys) {
                if (key != null) {
                    int r = rows.find(key);
                    if (r >= 0) {
                        selection.add(r, r);
                    }
                }
            }
        }
        lead = leadKey == null ? -1 : rows.find(leadKey);
        if (anchor >= rows.size()) {
            anchor = lead;
        }
        dirty = true;
        repaint();
        if (oldLead != lead) {
            selectionListeners.fireSelectionEvent(oldLead, lead);
        }
    }

    // ------------------------------------------------------------ columns

    /// The columns, in the order they are shown, hidden ones included.
    public List<GridColumn> getColumns() {
        return new ArrayList<GridColumn>(columns);
    }

    /// How many columns there are, hidden ones included.
    public int getColumnCount() {
        return columns.size();
    }

    /// The column at a place in the order, hidden ones counted.
    public GridColumn getColumn(int index) {
        return columns.get(index);
    }

    /// The column showing a column of the model, or null.
    public GridColumn getColumnForModel(int modelColumn) {
        for (GridColumn col : columns) {
            if (col.getModelColumn() == modelColumn) {
                return col;
            }
        }
        return null;
    }

    /// Replaces the columns. A model column with no `GridColumn` is not
    /// shown, and one may be shown twice.
    public void setColumns(GridColumn... cols) {
        cancelEdit();
        columns.clear();
        for (GridColumn gc : cols) {
            columns.add(gc);
        }
        dropMissing();
        pushColumns();
        rows.rebuild();
        repaint();
    }

    /// Adds a column at the end.
    public void addColumn(GridColumn c) {
        columns.add(c);
        pushColumns();
        repaint();
    }

    /// Removes a column.
    public void removeColumn(GridColumn c) {
        cancelEdit();
        columns.remove(c);
        dropMissing();
        pushColumns();
        rows.rebuild();
        repaint();
    }

    /// Moves the column at `from` in the order to `to`, hidden ones counted.
    public void moveColumn(int from, int to) {
        if (from == to || from < 0 || to < 0 || from >= columns.size() || to >= columns.size()) {
            return;
        }
        cancelEdit();
        GridColumn c = columns.remove(from);
        columns.add(to, c);
        pushColumns();
        repaint();
    }

    // The selected cells go with their columns when one moves. Columns that no longer stand side
    // by side are no rectangle, and the selection is then of the column the keyboard is on.
    private void selectionFollows(int first, int last, int from, int to) {
        int lo = Integer.MAX_VALUE;
        int hi = -1;
        for (int c = first; c <= last; c++) {
            int at = movedColumn(c, from, to);
            lo = Math.min(lo, at);
            hi = Math.max(hi, at);
        }
        boolean forward = anchorColumn <= leadColumn;
        if (hi - lo == last - first) {
            if (first == last) {
                anchorColumn = lo;
                leadColumn = lo;
            } else {
                anchorColumn = forward ? lo : hi;
                leadColumn = forward ? hi : lo;
            }
            return;
        }
        leadColumn = movedColumn(leadColumn, from, to);
        anchorColumn = leadColumn;
        selectedAll = false;
        selectionListeners.fireSelectionEvent(lead, lead);
    }

    // Where a visible column is once the one at `from` was moved to `to`.
    private static int movedColumn(int column, int from, int to) {
        if (column == from) {
            return to;
        }
        if (from < column && column <= to) {
            return column - 1;
        }
        return to <= column && column < from ? column + 1 : column;
    }

    private void dropMissing() {
        for (int i = sortColumns.size() - 1; i >= 0; i--) {
            if (!columns.contains(sortColumns.get(i))) {
                sortColumns.remove(i);
                sortAscending.remove(i);
            }
        }
        if (flat != null && flat.getGroupColumn() != null && !columns.contains(flat.getGroupColumn())) {
            flat.setGroupColumn(null);
        }
        if (treeColumn != null && !columns.contains(treeColumn)) {
            treeColumn = null;
        }
    }

    /// Asks the grid to lay its columns out again, after a column's width,
    /// title or visibility changed.
    public void refreshColumns() {
        for (GridColumn col : columns) {
            col.width(-1);
        }
        pushColumns();
        repaint();
    }

    /// How many of the first visible columns stay in place while the rest
    /// scroll sideways.
    public int getFrozenColumns() {
        return frozen;
    }

    /// Sets how many of the first visible columns stay in place while the
    /// rest scroll sideways; 0 by default.
    public void setFrozenColumns(int count) {
        frozen = Math.max(0, count);
        dirty = true;
        repaint();
    }

    /// How many of the first view rows stay in place under the header while
    /// the rest scroll up and down.
    public int getFrozenRows() {
        return frozenRows;
    }

    /// Sets how many of the first view rows, after filtering and sorting, stay
    /// in place under the header while the rest scroll up and down; 0 by
    /// default. With frozen columns the cells both freeze stay put either way.
    public void setFrozenRows(int count) {
        frozenRows = Math.max(0, count);
        dirty = true;
        repaint();
    }

    /// The column a tree grid draws the tree in, or null for the first
    /// visible one.
    public GridColumn getTreeColumn() {
        return treeColumn;
    }

    /// Sets the column a tree grid draws the tree in; null, the default, is
    /// the first visible one.
    public void setTreeColumn(GridColumn c) {
        GridColumn before = effectiveTreeColumn();
        treeColumn = c;
        remeasureIndented(before);
        dirty = true;
        repaint();
    }

    // ---------------------------------------------------- sort and filter

    /// Sorts by one column alone.
    public void sortBy(GridColumn c, boolean ascending) {
        sortColumns.clear();
        sortAscending.clear();
        if (c != null) {
            sortColumns.add(c);
            sortAscending.add(Boolean.valueOf(ascending));
        }
        resort();
    }

    /// Adds a column to sort by after the ones already sorted by, or changes
    /// its direction when it is one of them.
    public void addSort(GridColumn c, boolean ascending) {
        int i = sortColumns.indexOf(c);
        if (i >= 0) {
            sortAscending.set(i, Boolean.valueOf(ascending));
        } else {
            sortColumns.add(c);
            sortAscending.add(Boolean.valueOf(ascending));
        }
        resort();
    }

    /// Stops sorting: rows are shown in the model's order.
    public void clearSort() {
        sortColumns.clear();
        sortAscending.clear();
        resort();
    }

    /// The columns sorted by, most significant first.
    public List<GridColumn> getSortColumns() {
        return new ArrayList<GridColumn>(sortColumns);
    }

    /// 1 when sorted by `c` ascending, -1 descending, 0 when not sorted by it.
    public int getSortDirection(GridColumn c) {
        int i = sortColumns.indexOf(c);
        if (i < 0) {
            return 0;
        }
        return sortAscending.get(i).booleanValue() ? 1 : -1;
    }

    private void resort() {
        pushColumns();
        refreshRows();
    }

    // Rebuilds the view rows from what is already loaded.
    private void refreshRows() {
        Object[] keys = selectionKeys();
        Object leadKey = lead >= 0 && lead < rows.size() ? rows.key(lead) : null;
        boolean all = selectedAll && !selection.isEmpty() && selection.size() == rows.size();
        dropEdit();
        rows.rebuild();
        restoreSelection(keys, leadKey, all);
    }

    /// The filter of the rows, or null.
    public GridFilter getFilter() {
        return rows.filter;
    }

    /// Shows only the rows a filter accepts; null shows them all.
    public void setFilter(GridFilter filter) {
        cancelEdit();
        rows.filter = filter;
        refreshRows();
    }

    /// The column the rows are grouped by, or null.
    public GridColumn getGroupColumn() {
        return flat == null ? null : flat.getGroupColumn();
    }

    /// Groups the rows by the values of a column, each group under a row of
    /// its own that opens and closes it; null stops grouping. A tree grid is
    /// never grouped.
    ///
    /// Groups are ordered by their value, in the column's sort direction
    /// when it is sorted by, and the group rows show the column's
    /// `GridAggregate`s.
    public void setGroupColumn(GridColumn c) {
        if (flat == null) {
            return;
        }
        cancelEdit();
        GridColumn before = effectiveTreeColumn();
        flat.setGroupColumn(c);
        remeasureIndented(before);
        refreshRows();
    }

    // The column that is indented and carries the arrows measures wider
    // than it would otherwise; when another column takes that role, a width
    // measured before would cut its text, so both are measured again. A
    // width set in millimetres, or dragged to by the user, is kept.
    private void remeasureIndented(GridColumn before) {
        GridColumn after = effectiveTreeColumn();
        if (before == after) { //NOPMD CompareObjectsWithEquals - a column is an identity
            return;
        }
        if (before != null && before.measured()) {
            before.width(-1);
        }
        if (after != null && after.measured()) {
            after.width(-1);
        }
        dirty = true;
    }

    // --------------------------------------------------------------- rows

    /// Shows the rows a page at a time: only the rows of the current page
    /// are in the grid, after filtering, sorting and grouping. 0, the
    /// default, shows every row. A tree grid is never paged.
    ///
    /// ```java
    /// DataGrid grid = new DataGrid(new DefaultTableModel(new String[] {"Name"}, new Object[][] {{"A"}, {"B"}, {"C"}}));
    /// grid.setPageSize(2);
    /// Paginator pages = new Paginator(grid.getPageCount());
    /// pages.addActionListener(e -> grid.setPage(pages.getPage()));
    /// ```
    ///
    /// #### Parameters
    ///
    /// - `rows`: the rows on a page, or 0 for no paging
    public void setPageSize(int rows) {
        if (flat == null) {
            return;
        }
        cancelEdit();
        rows = Math.max(0, rows);
        if (rows != flat.pageSize) {
            flat.pageSize = rows;
            flat.page = 0;
            refreshRows();
        }
    }

    /// The rows on a page, or 0 when the grid is not paged.
    public int getPageSize() {
        return flat == null ? 0 : flat.pageSize;
    }

    /// Shows a page of the rows, counted from 0. A page past the last shows
    /// the last one.
    ///
    /// #### Parameters
    ///
    /// - `page`: the page, from 0
    public void setPage(int page) {
        if (flat == null || flat.pageSize <= 0 || page == flat.page) {
            return;
        }
        cancelEdit();
        flat.page = Math.max(0, page);
        refreshRows();
    }

    /// The page shown, counted from 0.
    public int getPage() {
        return flat == null ? 0 : flat.page;
    }

    /// How many pages the rows fill; 1 when the grid is not paged.
    public int getPageCount() {
        int size = getPageSize();
        if (size <= 0) {
            return 1;
        }
        return Math.max(1, (rows.totalSize() + size - 1) / size);
    }

    /// How many rows there are on all the pages together.
    public int getTotalRowCount() {
        return rows.totalSize();
    }

    /// How many rows are shown, group rows included.
    public int getRowCount() {
        return rows.size();
    }

    /// The value a view row shows in a column.
    public Object getValueAt(int row, GridColumn c) {
        return rows.value(row, c.getModelColumn());
    }

    /// Sets the value of a view row in a column, through the model.
    public void setValueAt(int row, GridColumn c, Object value) {
        rows.setValue(row, c.getModelColumn(), value);
        if (tree != null) {
            repaint();
        }
    }

    /// The model row a view row shows, or -1 for a group row or in a tree
    /// grid.
    public int getModelRow(int row) {
        return rows.modelRow(row);
    }

    /// The view row showing a model row, or -1 when it is filtered out or in
    /// a closed group.
    public int getViewRow(int modelRow) {
        return flat == null ? -1 : flat.viewRowOf(modelRow);
    }

    /// The node a view row of a tree grid shows, or null.
    public Object getNode(int row) {
        return rows.node(row);
    }

    /// The view row showing a node, or -1 when it is not shown.
    public int getRowOfNode(Object node) {
        return tree == null ? -1 : tree.find(node);
    }

    /// Whether a view row is a group row.
    public boolean isGroupRow(int row) {
        return rows.isGroup(row);
    }

    /// How deep a view row is in the tree: 0 for a root.
    public int getDepth(int row) {
        return tree == null ? 0 : tree.depth(row);
    }

    /// Whether a view row can be opened: a node that is not a leaf, or a
    /// group.
    public boolean isExpandable(int row) {
        return rows.isExpandable(row);
    }

    /// Whether a view row is open.
    public boolean isExpanded(int row) {
        return rows.isExpandable(row) && rows.isExpanded(row);
    }

    /// Opens or closes a view row: a node of a tree, or a group.
    public void setExpanded(int row, boolean open) {
        if (row < 0 || row >= rows.size()) {
            return;
        }
        cancelEdit();
        int delta = rows.setExpanded(row, open);
        if (delta != 0) {
            int oldLead = lead;
            selection.shift(row + 1, delta);
            if (lead > row) {
                lead = delta < 0 && lead <= row - delta ? row : lead + delta;
            }
            if (anchor > row) {
                anchor = delta < 0 && anchor <= row - delta ? row : anchor + delta;
            }
            if (oldLead != lead) {
                selectionListeners.fireSelectionEvent(oldLead, lead);
            }
        } else if (tree != null) {
            // Opened under a filter, where every path is shown open, or a
            // leaf: nothing moved.
            refreshRows();
        }
        dirty = true;
        repaint();
    }

    /// Opens or closes a node of a tree grid, whether it is shown or not; a
    /// node that is not shown opens the next time it is.
    public void setNodeExpanded(Object node, boolean open) {
        if (tree == null) {
            return;
        }
        int row = tree.find(node);
        if (row >= 0) {
            setExpanded(row, open);
        } else {
            tree.setNodeExpanded(node, open);
        }
    }

    /// Whether a node of a tree grid is open.
    public boolean isNodeExpanded(Object node) {
        return tree != null && tree.isExpandedNode(node);
    }

    /// Opens every row. In a tree grid this loads the whole tree.
    public void expandAll() {
        for (int r = 0; r < rows.size(); r++) {
            if (rows.isExpandable(r) && !rows.isExpanded(r)) {
                setExpanded(r, true);
            }
        }
    }

    /// Closes every row.
    public void collapseAll() {
        for (int r = rows.size() - 1; r >= 0; r--) {
            if (rows.isExpandable(r) && rows.isExpanded(r)) {
                setExpanded(r, false);
            }
        }
    }

    // ---------------------------------------------------------- selection

    /// What a tap selects.
    public SelectionMode getSelectionMode() {
        return selectionMode;
    }

    /// Sets what a tap selects; `MULTIPLE_ROWS` by default.
    public void setSelectionMode(SelectionMode mode) {
        selectionMode = mode == null ? SelectionMode.NONE : mode;
        if (selectionMode == SelectionMode.NONE) {
            selectedAll = false;
            selection.clear();
        } else if (selectionMode != SelectionMode.MULTIPLE_ROWS && selection.size() > 1) {
            selectedAll = false;
            selection.set(lead, lead);
        }
        repaint();
    }

    /// The row the keyboard is on, the last one chosen, or -1.
    public int getSelectedRow() {
        return lead;
    }

    /// The visible column index of the cell the keyboard is on.
    public int getSelectedColumn() {
        return leadColumn;
    }

    /// Puts the keyboard on one cell, selecting its row and scrolling it into view, as a tap
    /// on it does; a row or column outside the grid is ignored.
    ///
    /// #### Parameters
    ///
    /// - `row`: the view row
    /// - `column`: the visible column index
    public void setSelectedCell(int row, int column) {
        // the visible columns are counted when the grid is laid out; before its first layout
        // every column read as out of range and the cell was silently not selected
        refreshLayout();
        if (row < 0 || row >= rows.size() || column < 0 || column >= vis.length) {
            return;
        }
        // under a merge the cell that shows is its top left one, as for a tap
        int[] m = selectsWholeRows() ? null : mergeAt(row, column);
        if (m != null) {
            row = m[0];
            column = m[1];
        }
        leadColumn = column;
        anchorColumn = column;
        setSelectedRow(row);
        scrollToCell(row, column);
    }

    /// The selected view rows, in order.
    public int[] getSelectedRows() {
        return selection.toArray();
    }

    /// How many rows are selected.
    public int getSelectedRowCount() {
        return selection.size();
    }

    /// Whether a view row is selected.
    public boolean isRowSelected(int row) {
        return selection.contains(row);
    }

    /// Selects one view row and moves the keyboard to it; -1 clears the
    /// selection.
    public void setSelectedRow(int row) {
        int old = lead;
        if (row < 0 || row >= rows.size()) {
            selectedAll = false;
            selection.clear();
            lead = -1;
            anchor = -1;
        } else {
            if (selectionMode != SelectionMode.NONE) {
                selectedAll = false;
                selection.set(row, row);
            }
            lead = row;
            anchor = row;
        }
        repaint();
        selectionListeners.fireSelectionEvent(old, lead);
    }

    /// Selects a range of view rows, adding to the selection when `add`.
    public void selectRows(int from, int to, boolean add) {
        if (!multiRow()) {
            setSelectedRow(to);
            return;
        }
        int n = rows.size();
        if (n == 0) {
            return;
        }
        from = Math.max(0, Math.min(n - 1, from));
        to = Math.max(0, Math.min(n - 1, to));
        if (add) {
            selection.add(from, to);
        } else {
            selection.set(from, to);
            anchor = from;
        }
        selectedAll = selection.size() == n && from == 0 && to == n - 1;
        int old = lead;
        lead = to;
        repaint();
        selectionListeners.fireSelectionEvent(old, lead);
    }

    /// Selects every row; in `SelectionMode.CELL_RANGE`, every cell.
    public void selectAll() {
        if (rows.size() > 0) {
            // the visible columns are counted with the layout, which may not have run yet
            refreshLayout();
            if (selectionMode == SelectionMode.CELL_RANGE && vis.length > 0) {
                // the keyboard on the first cell, so the view does not jump to the last
                selectCells(rows.size() - 1, vis.length - 1, 0, 0);
                return;
            }
            selectRows(0, rows.size() - 1, false);
        }
    }

    /// Selects nothing.
    public void clearSelection() {
        int old = lead;
        selectedAll = false;
        selection.clear();
        repaint();
        selectionListeners.fireSelectionEvent(old, lead);
    }

    /// Listens to changes of the selection. The values given are the row the
    /// keyboard was on and is on now; read the rest from the grid.
    public void addSelectionListener(SelectionListener l) {
        selectionListeners.addListener(l);
    }

    /// Stops listening to changes of the selection.
    public void removeSelectionListener(SelectionListener l) {
        selectionListeners.removeListener(l);
    }

    /// Listens to rows being opened: a double tap, or Enter on a cell that is
    /// not edited. The selected row is the one opened.
    public void addActionListener(ActionListener l) {
        actionListeners.addListener(l);
    }

    /// Stops listening to rows being opened.
    public void removeActionListener(ActionListener l) {
        actionListeners.removeListener(l);
    }

    // ---------------------------------------------------------- appearance

    /// The height of a row in millimetres, 0 for the height of the font.
    public float getRowHeightMM() {
        return rowHeightMM;
    }

    /// Sets the height of a row in millimetres; 0, the default, fits the
    /// row style's font and padding.
    public void setRowHeightMM(float mm) {
        rowHeightMM = Math.max(0, mm);
        dirty = true;
        repaint();
    }

    /// The zoom factor, 1 for the normal size.
    public float getZoom() {
        return zoom;
    }

    /// Sets the zoom factor, as a spreadsheet's zoom: row heights, column
    /// widths, the header, the row-number gutter, padding and fonts are all
    /// scaled by it. Clamped to 0.25..4; 1 is the normal size. Widths and
    /// heights in millimetres (`GridColumn.getWidthMM`,
    /// `getRowHeightMM(int)`) are unzoomed and do not change. The cell at the
    /// top left stays roughly in place. A font that cannot be scaled (a
    /// system bitmap font) is drawn at its own size.
    public void setZoom(float zoom) {
        applyZoom(zoom, 0, 0);
    }

    // Off unless asked for: a table of data keeps its size under a wheel turned with
    // Control held, where a spreadsheet zooms.
    private boolean zoomGestures;

    /// Whether a pinch, or the mouse wheel with Control or Command held, zooms the grid.
    public boolean isZoomGestures() {
        return zoomGestures;
    }

    /// Lets the user zoom with a pinch, or the mouse wheel with Control or Command held.
    /// Off by default.
    ///
    /// #### Parameters
    ///
    /// - `enabled`: true to zoom with them
    public void setZoomGestures(boolean enabled) {
        zoomGestures = enabled;
    }

    @Override
    protected boolean zoomBy(float factor, int x, int y) {
        if (factor <= 0 || !zoomGestures) {
            return false;
        }
        applyZoom(zoom * factor, Math.max(0, x - getBodyX()), Math.max(0, y - headerH));
        return true;
    }

    // Zooms keeping the content under (ax, ay), relative to the scrolling body, in place.
    private void applyZoom(float z, int ax, int ay) {
        float nz = Math.max(0.25f, Math.min(4f, z));
        if (Math.abs(nz - zoom) < 0.0001f) {
            return;
        }
        float ratio = nz / zoom;
        int ox = getOffsetX();
        int oy = getOffsetY();
        zoom = nz;
        zoomedStyles.clear();
        zoomedFonts.clear();
        for (GridColumn c : columns) {
            // a width the user dragged is theirs at every zoom: it scales with the
            // cells, where a measured one is measured again
            if (c.resized()) {
                c.resizedTo(Math.max(1, Math.round(c.width() * ratio)));
            } else {
                c.width(-1);
            }
        }
        ovFor = -1;
        dirty = true;
        refreshLayout();
        scrollTo(Math.max(0, Math.round((ox + ax) * ratio) - ax), Math.max(0, Math.round((oy + ay) * ratio) - ay));
        if (editor != null) {
            zoomEditor(editor);
            if (editorHolder != null) {
                editorHolder.revalidate();
            }
        }
        repaint();
        zoomListeners.fireActionEvent(new ActionEvent(this));
    }

    /// Adds a listener told after the zoom changed, whether by `setZoom`, a pinch or
    /// Ctrl/Cmd with the mouse wheel; the event's source is this grid. Chrome that
    /// belongs to the sheet, such as a strip of sheet tabs, follows the zoom with it.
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

    // A length in millimetres, in pixels at the current zoom.
    private int px(float mm) {
        return GridLook.mm(mm * zoom);
    }

    private Style zstyle(String uiid) {
        return zs(GridLook.style(uiid));
    }

    private Style zselected(String uiid) {
        return zs(GridLook.selected(uiid));
    }

    // A style at the current zoom: a copy with its font derived and its padding
    // scaled, made once per style and zoom so painting does not allocate.
    private Style zs(Style st) {
        if (zoom == 1f || st == null) {
            return st;
        }
        Style z = zoomedStyles.get(st);
        if (z == null) {
            z = new Style(st);
            z.setPaddingUnit(new byte[]{Style.UNIT_TYPE_PIXELS, Style.UNIT_TYPE_PIXELS,
                    Style.UNIT_TYPE_PIXELS, Style.UNIT_TYPE_PIXELS});
            z.setPadding(Math.round(st.getPaddingTop() * zoom), Math.round(st.getPaddingBottom() * zoom),
                    Math.round(st.getPaddingLeftNoRTL() * zoom), Math.round(st.getPaddingRightNoRTL() * zoom));
            z.setFont(zfont(st.getFont()));
            zoomedStyles.put(st, z);
        }
        return z;
    }

    // A font at the current zoom; one that cannot be scaled is returned as it is.
    private Font zfont(Font f) {
        if (zoom == 1f || f == null || !f.isTTFNativeFont()) {
            return f;
        }
        Font z = zoomedFonts.get(f);
        if (z == null) {
            z = f.derive(Math.max(1f, f.getPixelSize() * zoom), f.getStyle());
            zoomedFonts.put(f, z);
        }
        return z;
    }

    // Gives the in-place editor the font of the zoomed grid.
    private void zoomEditor(Component cmp) {
        Font base = GridLook.style("DataGridRow").getFont();
        Font f = zfont(base);
        cmp.getUnselectedStyle().setFont(f);
        cmp.getSelectedStyle().setFont(f);
    }

    /// The height of a row, in pixels, as last laid out.
    public int getRowHeight() {
        refreshLayout();
        return rowH;
    }

    /// Sets the height of one view row, in millimetres, over the default of
    /// `setRowHeightMM(float)`. The height belongs to the row's place in the
    /// view, as a spreadsheet's row height does, so it stays with the position
    /// when the view is sorted or filtered.
    ///
    /// #### Parameters
    ///
    /// - `row`: the view row
    /// - `mm`: the height, or 0 to restore the default
    public void setRowHeightMM(int row, float mm) {
        if (row < 0) {
            return;
        }
        if (mm > 0) {
            rowHeightsMM.put(Integer.valueOf(row), Float.valueOf(mm));
        } else {
            rowHeightsMM.remove(Integer.valueOf(row));
        }
        ovFor = -1;
        dirty = true;
        repaint();
    }

    /// The height set for one view row with `setRowHeightMM(int, float)`, or 0
    /// when the row has the default height.
    ///
    /// #### Parameters
    ///
    /// - `row`: the view row
    public float getRowHeightMM(int row) {
        Float f = rowHeightsMM.get(Integer.valueOf(row));
        return f == null ? 0 : f.floatValue();
    }

    /// Restores the default height of every row.
    public void clearRowHeights() {
        if (!rowHeightsMM.isEmpty()) {
            rowHeightsMM.clear();
            ovFor = -1;
            dirty = true;
            repaint();
        }
    }

    /// Adds a listener told when the user has dragged a row to a new height,
    /// by the bottom edge of its cell in the row-number gutter. The row is
    /// `getResizedRow()` and its height `getRowHeightMM(int)`.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addRowResizeListener(ActionListener l) {
        rowResizeListeners.addListener(l);
    }

    /// Removes a listener added with `addRowResizeListener`.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeRowResizeListener(ActionListener l) {
        rowResizeListeners.removeListener(l);
    }

    /// The view row the user last resized, or -1.
    public int getResizedRow() {
        return resizedRow;
    }

    /// Called when the user has dragged a row to a new height, already kept
    /// in `getRowHeightMM(int)`, before the row resize listeners are told.
    /// Does nothing by default.
    ///
    /// #### Parameters
    ///
    /// - `row`: the view row that was resized
    protected void rowResized(int row) {
    }

    // Rebuilds the sorted override arrays when the overrides or rowH changed.
    private void syncRowHeights() {
        if (ovFor == rowH) {
            return;
        }
        int k = rowHeightsMM.size();
        int[] r = new int[k];
        int i = 0;
        for (Integer key : rowHeightsMM.keySet()) {
            r[i++] = key.intValue();
        }
        java.util.Arrays.sort(r);
        int[] h = new int[k];
        long[] d = new long[k + 1];
        for (i = 0; i < k; i++) {
            h[i] = Math.max(1, px(rowHeightsMM.get(Integer.valueOf(r[i])).floatValue()));
            d[i + 1] = d[i] + h[i] - rowH;
        }
        ovRows = r;
        ovH = h;
        ovDelta = d;
        ovFor = rowH;
    }

    // How many overridden rows are before a view row.
    private int overridesBefore(int row) {
        int lo = 0;
        int hi = ovRows.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (ovRows[mid] < row) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    // The height of a view row, in pixels.
    private int rowHeight(int row) {
        if (rowHeightsMM.isEmpty()) {
            return rowH;
        }
        syncRowHeights();
        int i = overridesBefore(row);
        return i < ovRows.length && ovRows[i] == row ? ovH[i] : rowH;
    }

    // The offset of a view row's top from the first row's, in pixels.
    private long rowTop(int row) {
        if (rowHeightsMM.isEmpty()) {
            return (long) row * rowH;
        }
        syncRowHeights();
        return (long) row * rowH + ovDelta[overridesBefore(row)];
    }

    // The view row at an offset from the first row's top; past the last row
    // it counts on at the default height, and before the first it is -1.
    private int rowAtOffset(long px) {
        if (px < 0) {
            return -1;
        }
        if (rowHeightsMM.isEmpty()) {
            return (int) Math.min(Integer.MAX_VALUE, px / Math.max(1, rowH));
        }
        syncRowHeights();
        int lo = 0;
        int hi = Integer.MAX_VALUE - 1;
        while (lo < hi) {
            int mid = (int) (((long) lo + hi + 1) >>> 1);
            if (rowTop(mid) <= px) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return lo;
    }

    // The view row whose bottom edge in the row-number gutter is near a point, or -1.
    private int rowEdgeAt(int x, int y) {
        if (gutterW == 0 || y < headerH) {
            return -1;
        }
        int gx = gutterX(getHeaderX());
        if (x < gx || x >= gx + gutterW) {
            return -1;
        }
        int slop = px(1.2f);
        int r = rowAt(y);
        if (r < 0) {
            return -1;
        }
        int top = rowScreenTop(r);
        int bottom = top + rowHeight(r);
        int body = headerH + frozenRowsH;
        boolean first = r >= frozenRowCount && top <= body;
        if (first && y - body <= slop && y - body < bottom - y) {
            // the edge above the first row that scrolls is the last frozen row's, or the
            // header's: the row before it is scrolled out of the view
            return frozenRowCount - 1;
        }
        if (bottom - y <= slop) {
            return r;
        }
        if (y - top <= slop && r > 0 && !first) {
            return r - 1;
        }
        return -1;
    }

    /// Whether the header row is shown.
    public boolean isHeaderVisible() {
        return headerVisible;
    }

    /// Shows or hides the header row.
    public void setHeaderVisible(boolean v) {
        headerVisible = v;
        dirty = true;
        repaint();
    }

    /// Whether row numbers are shown in a gutter before the first column.
    public boolean isRowNumbersVisible() {
        return rowNumbers;
    }

    /// Shows the 1-based row numbers in a gutter before the first column, as a
    /// spreadsheet does. The gutter stays put while the grid scrolls sideways and
    /// is painted in `DataGridHeader`.
    public void setRowNumbersVisible(boolean visible) {
        rowNumbers = visible;
        dirty = true;
        repaint();
    }

    /// Whether every other row is painted in `DataGridRowAlt`.
    public boolean isStriped() {
        return striped;
    }

    /// Sets whether every other row is painted in `DataGridRowAlt`.
    public void setStriped(boolean striped) {
        this.striped = striped;
        repaint();
    }

    /// Sets which grid lines are drawn.
    public void setGridLines(boolean horizontal, boolean vertical) {
        horizontalLines = horizontal;
        verticalLines = vertical;
        repaint();
    }

    /// Whether text runs on over the empty cells to its right.
    public boolean isTextOverflow() {
        return textOverflow;
    }

    /// Sets whether a text value wider than its cell runs on over the empty
    /// cells after it in the same row, the way a spreadsheet shows it. Only
    /// left-aligned text on no fill of its own overflows: numbers, centred or
    /// right-aligned text, filled cells and text beside a cell that holds
    /// anything keep to their own cell, and each covered cell keeps its own
    /// fill. Off by default.
    public void setTextOverflow(boolean textOverflow) {
        this.textOverflow = textOverflow;
        repaint();
    }

    /// How many columns after `i` the text of row `r` runs over, 0 when it
    /// keeps to its own cell.
    private int overflowSpan(int r, int i, int to, Style st) {
        if (!textOverflow || isRTL() || rows.isGroup(r) || (editRow == r && editColumn == vis[i])) { //NOPMD CompareObjectsWithEquals - a column is an identity
            return 0;
        }
        Object v = rows.value(r, vis[i].getModelColumn());
        if (!(v instanceof String)) {
            return 0;
        }
        // only text read from the left runs on; centred or right-aligned text
        // would otherwise centre or align over the whole run
        GridCellStyler styler = vis[i].getStyler();
        int align = styler == null ? -1 : styler.getAlignment(this, r, vis[i]);
        if (align < 0) {
            align = vis[i].resolveAlignment(v);
        }
        // a filled cell keeps its text on its own fill, where its colour reads
        if (align != Component.LEFT || styler != null && styler.getFillColor(this, r, vis[i]) >= 0) {
            return 0;
        }
        // the width the cell's own renderer asks for, in its own font
        fillCell(r, vis[i], st);
        GridCellRenderer rend = vis[i].getRenderer() != null ? vis[i].getRenderer() : defaultRenderer;
        int need = rend.getPreferredWidth(cell);
        int have = colW[i];
        int k = i + 1;
        while (have < need && k < to && (i >= frozenCount || k < frozenCount)) {
            Object n = rows.value(r, vis[k].getModelColumn());
            if (n != null && !"".equals(n) || (editRow == r && editColumn == vis[k])) { //NOPMD CompareObjectsWithEquals - a column is an identity
                break;
            }
            have += colW[k];
            k++;
        }
        return have > colW[i] ? k - i - 1 : 0;
    }

    /// The text shown when there are no rows.
    public String getEmptyText() {
        return emptyText;
    }

    /// Sets the text shown when there are no rows; empty by default.
    public void setEmptyText(String text) {
        emptyText = text == null ? "" : text;
        repaint();
    }

    /// The renderer of a column that has none.
    public GridCellRenderer getDefaultRenderer() {
        return defaultRenderer;
    }

    /// Sets the renderer of a column that has none.
    public void setDefaultRenderer(GridCellRenderer r) {
        defaultRenderer = r == null ? new DefaultGridCellRenderer() : r;
        refreshColumns();
    }

    /// The editor of a column that has none.
    public GridCellEditor getDefaultEditor() {
        return defaultEditor;
    }

    /// Sets the editor of a column that has none.
    public void setDefaultEditor(GridCellEditor e) {
        defaultEditor = e == null ? new DefaultGridCellEditor() : e;
    }

    // ------------------------------------------------------------- layout

    @Override
    protected void layoutSurface(int width, int height) {
        int gen = GridLook.generation();
        if (!dirty && width == laidW && height == laidH && gen == laidGen) {
            return;
        }
        laidW = width;
        laidH = height;
        laidGen = gen;
        dirty = false;
        ArrayList<GridColumn> v = new ArrayList<GridColumn>();
        for (GridColumn col : columns) {
            GridColumn c = col;
            if (c.isVisible() && c.getModelColumn() >= 0 && c.getModelColumn() < rows.columnCount()) {
                v.add(c);
            }
        }
        vis = new GridColumn[v.size()];
        v.toArray(vis);
        Style rowSt = zstyle("DataGridRow");
        Style headSt = zstyle("DataGridHeader");
        int fontH = rowSt.getFont().getHeight();
        if (rowHeightMM > 0) {
            rowH = px(rowHeightMM);
        } else {
            rowH = Math.max(px(6), fontH + Math.max(px(2.4f),
                    rowSt.getPaddingTop() + rowSt.getPaddingBottom()));
        }
        headerH = headerVisible ? Math.max(px(6.5f), headSt.getFont().getHeight()
                + Math.max(px(2.8f), headSt.getPaddingTop() + headSt.getPaddingBottom())) : 0;
        indentW = px(4);
        arrowW = hasArrows() ? px(4) : 0;
        int n = vis.length;
        colW = new int[n];
        colX = new int[n];
        int total = 0;
        int flexSum = 0;
        GridColumn tc = effectiveTreeColumn();
        for (int i = 0; i < n; i++) {
            GridColumn c = vis[i];
            int w = c.width();
            if (w < 0) {
                w = c.getWidthMM() > 0 ? px(c.getWidthMM()) : measure(c, c == tc); //NOPMD CompareObjectsWithEquals - a column is an identity
                c.width(w);
            }
            colW[i] = w;
            total += w;
            flexSum += c.getFlex();
        }
        gutterW = 0;
        if (rowNumbers) {
            Font hf = zstyle("DataGridHeader").getFont();
            gutterW = Math.max(px(9), hf.stringWidth(String.valueOf(Math.max(1, rows.size())))
                    + px(4));
        }
        // the row numbers take their part of the width first
        if (flexSum > 0 && total < width - gutterW) {
            int extra = width - gutterW - total;
            int given = 0;
            int last = -1;
            for (int i = 0; i < n; i++) {
                int f = vis[i].getFlex();
                if (f > 0) {
                    int add = extra * f / flexSum;
                    colW[i] += add;
                    given += add;
                    last = i;
                }
            }
            if (last >= 0) {
                colW[last] += extra - given;
            }
        }
        frozenCount = Math.min(frozen, n);
        frozenCount = fittingFrozenColumns(frozenCount);
        int x = gutterW;
        for (int i = 0; i < frozenCount; i++) {
            colX[i] = x;
            x += colW[i];
        }
        frozenW = x;
        x = 0;
        for (int i = frozenCount; i < n; i++) {
            colX[i] = x;
            x += colW[i];
        }
        scrollW = x;
        if (isRTL()) {
            // Right to left the first column is at the right of each region:
            // the positions are mirrored once here, so painting and hit
            // testing read them as they are.
            for (int i = 0; i < n; i++) {
                int region = i < frozenCount ? frozenW : scrollW;
                colX[i] = region - colX[i] - colW[i];
            }
        }
        frozenRowCount = Math.min(frozenRows, rows.size());
        // as for the columns: the frozen rows never take more than half the body's height
        int rowRoom = (getHeight() - headerH) / 2;
        while (frozenRowCount > 0 && getHeight() > 0 && rowTop(frozenRowCount) > rowRoom) {
            frozenRowCount--;
        }
        frozenRowsH = (int) Math.min(Integer.MAX_VALUE / 2, rowTop(frozenRowCount));
        setHeaderSize(frozenW, headerH + frozenRowsH);
    }

    // The frozen columns that fit in half the grid's width. A file may freeze more than a
    // window shows -- five wide columns frozen on a large monitor -- and freezing them all left
    // nothing that scrolls. Only what is laid out is capped: getFrozenColumns() still answers
    // the count that was set, so a file keeps its panes when it is saved.
    private int fittingFrozenColumns(int count) {
        int room = getWidth() / 2;
        if (getWidth() <= 0) {
            return count;
        }
        int w = gutterW;
        for (int i = 0; i < count; i++) {
            w += colW[i];
            if (w > room) {
                return i;
            }
        }
        return count;
    }

    /// The column positions are mirrored when they are laid out, so a change of
    /// direction lays them out again; without it they kept the old direction's
    /// places until something else did.
    @Override
    public void setRTL(boolean rtl) {
        super.setRTL(rtl);
        dirty = true;
        repaint();
    }

    /// Right to left the grid is mirrored: the first column, and the frozen
    /// ones, are at the right, and it scrolls toward the left.
    @Override
    protected boolean isMirrored() {
        return isRTL();
    }

    // Where a visible column's position is measured from, in the component's
    // coordinates.
    private int originX(int i) {
        return i < frozenCount ? getHeaderX() : getContentOriginX();
    }

    private boolean hasArrows() {
        return tree != null || (flat != null && flat.getGroupColumn() != null);
    }

    private GridColumn effectiveTreeColumn() {
        if (!hasArrows()) {
            return null;
        }
        if (treeColumn != null && treeColumn.isVisible() && columns.contains(treeColumn)) {
            return treeColumn;
        }
        for (GridColumn col : columns) {
            if (col.isVisible()) {
                return col;
            }
        }
        return null;
    }

    private int visibleIndex(GridColumn c) {
        for (int i = 0; i < vis.length; i++) {
            if (vis[i] == c) { //NOPMD CompareObjectsWithEquals - a column is an identity
                return i;
            }
        }
        return -1;
    }

    // The width a column needs for its title and the first rows.
    private int measure(GridColumn c, boolean isTree) {
        Style head = zstyle("DataGridHeader");
        int w = head.getFont().stringWidth(c.getTitle()) + px(3) + px(4);
        Style rowSt = zstyle("DataGridRow");
        GridCellRenderer r = c.getRenderer() != null ? c.getRenderer() : defaultRenderer;
        int n = Math.min(rows.size(), 60);
        int column = merged.length == 0 ? -1 : visibleIndex(c);
        for (int i = 0; i < n; i++) {
            int[] m = column < 0 ? null : mergeAt(i, column);
            if (m != null && m[1] != m[3]) {
                // a title over several columns has all of their widths to itself
                continue;
            }
            fillCell(i, c, rowSt);
            int cw = r.getPreferredWidth(cell);
            if (isTree) {
                cw += rows.depth(i) * px(4) + px(4);
            }
            w = Math.max(w, cw);
        }
        int min = px(c.getMinWidthMM());
        int max = px(c.getMaxWidthMM());
        return Math.max(min, Math.min(max, w));
    }

    @Override
    protected int getContentWidth() {
        return scrollW;
    }

    @Override
    protected int getContentHeight() {
        // Clamped: 17 million rows of a tall row would pass an int.
        return (int) Math.min(Integer.MAX_VALUE, rowTop(rows.size()) - frozenRowsH);
    }

    @Override
    protected Dimension calcPreferredSize() {
        layoutSurface(Math.max(1, getWidth()), Math.max(1, getHeight()));
        Style s = getStyle();
        int w = frozenW + scrollW + s.getHorizontalPadding();
        int h = (int) Math.min(Integer.MAX_VALUE / 2, headerH + rowTop(Math.min(Math.max(rows.size(), 3), 12))) + s.getVerticalPadding();
        return new Dimension(Math.min(w, Display.getInstance().getDisplayWidth()), h);
    }

    @Override
    protected int getPageStep(int bodyHeight) {
        return Math.max(rowH, bodyHeight / rowH * rowH);
    }

    // -------------------------------------------------------------- paint

    @Override
    protected void paintContent(Graphics g, int x, int y) {
        Style bg = zstyle("DataGrid");
        GridLook.fill(g, bg, g.getClipX(), g.getClipY(), g.getClipWidth(), g.getClipHeight());
        // the body holds the rows after the frozen ones, the first of them at y
        rowWindow(frozenRowCount, Integer.MAX_VALUE);
        paintRows(g, x, y - frozenRowsH, frozenCount, vis.length);
        rowWindow(0, Integer.MAX_VALUE);
        if (rows.size() == 0 && emptyText.length() > 0) {
            Style st = zstyle("DataGridRow");
            Font f = st.getFont();
            g.setFont(f);
            g.setColor(GridLook.mix(GridLook.under(st), st.getFgColor(), 140));
            int bw = getBodyWidth();
            String t = GridLook.fit(emptyText, f, bw - px(4));
            g.drawString(t, getX() + getBodyX() + (bw - f.stringWidth(t)) / 2, y + px(4));
        }
    }

    @Override
    protected void paintLeftHeader(Graphics g, int x, int y) {
        Style bg = zstyle("DataGrid");
        GridLook.fill(g, bg, g.getClipX(), g.getClipY(), g.getClipWidth(), g.getClipHeight());
        rowWindow(frozenRowCount, Integer.MAX_VALUE);
        paintRows(g, x, y - frozenRowsH, 0, frozenCount);
        paintGutter(g, x, y - frozenRowsH);
        rowWindow(0, Integer.MAX_VALUE);
        g.setColor(lineColor(150));
        int sep = isRTL() ? x : x + frozenW - 1;
        g.drawLine(sep, g.getClipY(), sep, g.getClipY() + g.getClipHeight());
    }

    // The gutter's left edge: the start of the frozen region, mirrored right to left.
    private int gutterX(int x) {
        return isRTL() ? x + frozenW - gutterW : x;
    }

    private void paintGutter(Graphics g, int x, int y) {
        if (gutterW == 0 || rows.size() == 0) {
            return;
        }
        Style head = zstyle("DataGridHeader");
        Style headSel = zselected("DataGridHeader");
        int gx = gutterX(x);
        int cy = g.getClipY();
        int ch = g.getClipHeight();
        int first = Math.max(rowLo, Math.max(0, rowAtOffset(cy - y)));
        int last = Math.min(rowHi - 1, Math.min(rows.size() - 1, rowAtOffset(cy + ch - 1 - y)));
        Font f = head.getFont();
        g.setFont(f);
        int line = lineColor(60);
        for (int r = first; r <= last; r++) {
            int ry = (int) (y + rowTop(r));
            int rh = rowHeight(r);
            boolean sel = selectionMode != SelectionMode.NONE && selection.contains(r);
            Style st = sel ? headSel : head;
            GridLook.fill(g, st, gx, ry, gutterW, rh);
            String t = String.valueOf(r + 1);
            g.setColor(st.getFgColor());
            g.drawString(t, gx + (gutterW - f.stringWidth(t)) / 2, ry + (rh - f.getHeight()) / 2);
            g.setColor(line);
            g.drawLine(gx, ry + rh - 1, gx + gutterW - 1, ry + rh - 1);
        }
    }

    @Override
    protected void paintTopHeader(Graphics g, int x, int y) {
        paintHeaders(g, x, y, frozenCount, vis.length);
        if (frozenRowCount > 0) {
            rowWindow(0, frozenRowCount);
            paintRows(g, x, y + headerH, frozenCount, vis.length);
            rowWindow(0, Integer.MAX_VALUE);
            paintFrozenRowsLine(g, y);
        }
    }

    // Limits the rows a paint pass draws to the view rows from lo up to hi exclusive.
    private void rowWindow(int lo, int hi) {
        rowLo = lo;
        rowHi = hi;
    }

    // The line under the frozen rows, across the clip, as the one beside the frozen columns.
    private void paintFrozenRowsLine(Graphics g, int y) {
        g.setColor(lineColor(150));
        int ly = y + headerH + frozenRowsH - 1;
        g.drawLine(g.getClipX(), ly, g.getClipX() + g.getClipWidth(), ly);
    }

    // Where a view row's top is in the component's coordinates: a frozen row
    // under the header, any other scrolled with the body below the frozen ones.
    private int rowScreenTop(int row) {
        if (row < frozenRowCount) {
            return (int) (headerH + rowTop(row));
        }
        return (int) (headerH + rowTop(row) - getOffsetY());
    }

    @Override
    protected void paintCorner(Graphics g, int x, int y) {
        paintHeaders(g, x, y, 0, frozenCount);
        if (gutterW > 0 && headerH > 0) {
            int gx = gutterX(x);
            GridLook.fill(g, zstyle("DataGridHeader"), gx, y, gutterW, headerH);
            g.setColor(lineColor(110));
            g.drawLine(gx, y + headerH - 1, gx + gutterW, y + headerH - 1);
        }
        g.setColor(lineColor(150));
        if (frozenRowCount > 0) {
            rowWindow(0, frozenRowCount);
            paintRows(g, x, y + headerH, 0, frozenCount);
            paintGutter(g, x, y + headerH);
            rowWindow(0, Integer.MAX_VALUE);
            paintFrozenRowsLine(g, y);
            g.setColor(lineColor(150));
        }
        int sep = isRTL() ? x : x + frozenW - 1;
        g.drawLine(sep, y, sep, y + headerH + frozenRowsH);
    }

    private int lineColor(int amount) {
        Style line = zstyle("DataGridLine");
        return GridLook.mix(GridLook.under(zstyle("DataGridRow")), line.getFgColor(), amount);
    }

    private void paintRows(Graphics g, int x, int y, int from, int to) {
        int n = rows.size();
        if (n == 0 || from >= to) {
            return;
        }
        int cx = g.getClipX();
        int cy = g.getClipY();
        int cw = g.getClipWidth();
        int ch = g.getClipHeight();
        int first = Math.max(rowLo, Math.max(0, rowAtOffset(cy - y)));
        int last = Math.min(rowHi - 1, Math.min(n - 1, rowAtOffset(cy + ch - 1 - y)));
        if (first > last) {
            return;
        }
        Style rowSt = zstyle("DataGridRow");
        Style rowSel = zselected("DataGridRow");
        Style alt = zstyle("DataGridRowAlt");
        Style groupSt = zstyle("DataGridGroupRow");
        int hline = lineColor(60);
        int left = x + spanX(from, to - 1);
        int right = left + spanW(from, to - 1);
        boolean focused = hasFocus();
        for (int r = first; r <= last; r++) {
            int ry = (int) (y + rowTop(r));
            int rh = rowHeight(r);
            boolean sel = selectionMode != SelectionMode.NONE && selection.contains(r);
            boolean group = rows.isGroup(r);
            // a cell range shows only its own columns selected: the row keeps its look
            boolean rangeSel = sel && selectionMode == SelectionMode.CELL_RANGE;
            if (rangeSel) {
                sel = false;
            }
            Style st;
            if (sel) {
                st = rowSel;
            } else if (group) {
                st = groupSt;
            } else if (striped && (r & 1) == 1) {
                st = alt;
            } else {
                st = rowSt;
            }
            GridLook.fill(g, st, Math.max(cx, left), ry, Math.min(cx + cw, right) - Math.max(cx, left), rh);
            int rc1 = -1;
            int rc2 = -1;
            if (rangeSel) {
                rc1 = Math.max(from, Math.min(anchorColumn, leadColumn));
                rc2 = Math.min(to - 1, Math.max(anchorColumn, leadColumn));
                if (rc1 <= rc2) {
                    GridLook.fill(g, rowSel, x + spanX(rc1, rc2), ry, spanW(rc1, rc2), rh);
                }
            }
            // a cell whose text runs over its empty neighbours is painted
            // once, over all of them, and the lines between them are left out
            int spanEnd = -1;
            for (int i = from; i < to; i++) {
                int x0 = x + colX[i];
                if (i <= spanEnd) {
                    continue;
                }
                if (!isRTL() && x0 > cx + cw) {
                    // past the right of the view: nothing more of the row shows
                    break;
                }
                boolean inRange = i >= rc1 && i <= rc2;
                Style cst = inRange ? rowSel : st;
                int extra = inRange ? 0 : overflowSpan(r, i, to, st);
                if (rangeSel && extra > 0 && i + extra >= rc1 && i < rc1) {
                    // text does not run into the selected cells
                    extra = rc1 - i - 1;
                }
                int w = colW[i];
                for (int k = 1; k <= extra; k++) {
                    w += colW[i + k];
                }
                if (x0 + w < cx || x0 > cx + cw) {
                    continue;
                }
                spanEnd = i + extra;
                // each covered cell keeps its own fill; only the text spans
                for (int k = 1; k <= extra; k++) {
                    paintFill(g, r, i + k, x + colX[i + k], ry, sel);
                }
                paintCell(g, r, i, x0, ry, w, rh, cst, sel || inRange);
                if (verticalLines && !group) {
                    g.setColor(hline);
                    g.drawLine(x0 + w - 1, ry, x0 + w - 1, ry + rh - 1);
                }
            }
            if (horizontalLines || group) {
                g.setColor(hline);
                g.drawLine(Math.max(cx, left), ry + rh - 1, Math.min(cx + cw, right), ry + rh - 1);
            }
            if (r == lead && focused && leadColumn >= from && leadColumn < to
                    && (outlinesLead() || editRow < 0)) {
                if (outlinesLead()) {
                    g.setColor(zstyle("DataGridCheck").getBgColor());
                    int lx = x + colX[leadColumn];
                    g.drawRect(lx, ry, colW[leadColumn] - 1, rh - 1);
                    g.drawRect(lx + 1, ry + 1, colW[leadColumn] - 3, rh - 3);
                }
            }
        }
        paintMerged(g, x, y, from, to, first, last, rowSt, rowSel, focused);
    }

    /// Paints each merge in view over the cells it covers, as one cell the size of all of
    /// them: the top left cell's background, fill and content, and the lines inside gone.
    private void paintMerged(Graphics g, int x, int y, int from, int to, int first, int last,
            Style rowSt, Style rowSel, boolean focused) {
        for (int[] m : merged) {
            if (m[2] < first || m[0] > last || m[3] < from || m[1] >= to || m[0] >= rows.size()) {
                continue;
            }
            int c1 = Math.max(from, m[1]);
            int r2 = Math.min(rows.size() - 1, m[2]);
            // One rectangle the size of the whole merge, wherever the frozen rows and columns
            // cut it: each band paints all of it and its clip keeps that band's part, so a
            // title over a frozen column reads on into the columns beside it.
            int lastColumn = Math.min(vis.length - 1, m[3]);
            int before = c1 > m[1] ? spanWidths(m[1], c1 - 1) : 0;
            int mw = spanWidths(m[1], lastColumn);
            int mx = x + (isRTL() ? colX[c1] + colW[c1] + before - mw : colX[c1] - before);
            int my = (int) (y + rowTop(m[0]));
            int mh = (int) Math.min(Integer.MAX_VALUE / 2, rowTop(r2 + 1) - rowTop(m[0]));
            boolean sel = selectionMode != SelectionMode.NONE && selection.contains(m[0]);
            if (sel && selectionMode == SelectionMode.CELL_RANGE) {
                int a = Math.min(anchorColumn, leadColumn);
                int b = Math.max(anchorColumn, leadColumn);
                sel = m[1] <= b && m[3] >= a;
            }
            Style st = sel ? rowSel : rowSt;
            // the right and bottom lines stay: they are the merge's own border
            int iw = verticalLines ? mw - 1 : mw;
            int ih = horizontalLines ? mh - 1 : mh;
            GridLook.fill(g, st, mx, my, iw, ih);
            paintCell(g, m[0], m[1], mx, my, iw, ih, st, sel);
            if (m[0] == lead && m[1] == leadColumn && focused && outlinesLead()) {
                g.setColor(zstyle("DataGridCheck").getBgColor());
                g.drawRect(mx, my, mw - 1, mh - 1);
                g.drawRect(mx + 1, my + 1, mw - 3, mh - 3);
            }
        }
    }

    // The left edge of neighbouring columns of one region: right to left the last of them is
    // the leftmost.
    private int spanX(int a, int b) {
        return Math.min(colX[a], colX[b]);
    }

    private int spanW(int a, int b) {
        return Math.max(colX[a] + colW[a], colX[b] + colW[b]) - spanX(a, b);
    }

    // The width of columns that may be in both regions, whose positions do not compare.
    private int spanWidths(int a, int b) {
        int w = 0;
        for (int i = a; i <= b; i++) {
            w += colW[i];
        }
        return w;
    }

    private boolean outlinesLead() {
        return selectionMode == SelectionMode.SINGLE_CELL || selectionMode == SelectionMode.NONE
                || selectionMode == SelectionMode.CELL_RANGE;
    }

    /// The merge a cell is in, or null.
    private int[] mergeAt(int row, int column) {
        for (int[] m : merged) {
            if (row >= m[0] && row <= m[2] && column >= m[1] && column <= m[3]) {
                return m;
            }
        }
        return null;
    }

    /// Shows rectangles of cells as one cell each, as a spreadsheet shows merged cells: the
    /// top left cell's content over the whole rectangle, the lines inside it left out, and a
    /// tap anywhere on it choosing the top left cell. Rows are view rows and columns visible
    /// column indexes.
    ///
    /// #### Parameters
    ///
    /// - `regions`: each the top row, left column, bottom row and right column; null for none
    public void setMergedCells(int[][] regions) {
        int n = regions == null ? 0 : regions.length;
        int[][] next = new int[n][];
        for (int i = 0; i < n; i++) {
            int[] m = regions[i];
            next[i] = new int[] {Math.min(m[0], m[2]), Math.min(m[1], m[3]), Math.max(m[0], m[2]), Math.max(m[1], m[3])};
        }
        merged = next;
        // the widths taken from the contents leave merged cells out, so they are taken again
        for (GridColumn c : columns) {
            if (!c.resized()) {
                c.width(-1);
            }
        }
        dirty = true;
        repaint();
    }

    /// The merged rectangles `setMergedCells` was given.
    ///
    /// #### Returns
    ///
    /// a copy, each the top row, left column, bottom row and right column
    public int[][] getMergedCells() {
        int[][] out = new int[merged.length][];
        for (int i = 0; i < merged.length; i++) {
            out[i] = new int[] {merged[i][0], merged[i][1], merged[i][2], merged[i][3]};
        }
        return out;
    }

    private void fillCell(int r, GridColumn c, Style st) {
        cell.grid = this;
        cell.row = r;
        cell.column = c;
        cell.value = rows.value(r, c.getModelColumn());
        cell.group = rows.isGroup(r);
        cell.rowSelected = selection.contains(r);
        cell.shownSelected = cell.rowSelected && inSelectedColumns(c);
        cell.lead = r == lead && c == (leadColumn < vis.length ? vis[leadColumn] : null); //NOPMD CompareObjectsWithEquals - a column is an identity
        cell.editable = !cell.group && c.isEditable() && rows.isEditable(r, c.getModelColumn());
        cell.depth = rows.depth(r);
        // every caller hands a style already zoomed: zooming it here made the text grow twice
        cell.style = st;
    }

    // Whether the selection reaches a column: a cell range stops at its sides, where any
    // other mode selects whole rows.
    private boolean inSelectedColumns(GridColumn c) {
        if (selectionMode != SelectionMode.CELL_RANGE) {
            return true;
        }
        int to = Math.min(vis.length - 1, Math.max(anchorColumn, leadColumn));
        for (int i = Math.max(0, Math.min(anchorColumn, leadColumn)); i <= to; i++) {
            if (vis[i] == c) { //NOPMD CompareObjectsWithEquals - a column is an identity
                return true;
            }
        }
        return false;
    }

    /// Paints the styler's fill of one cell, if it has one. In a selected row
    /// the fill still shows, under a tint of the selection's colour, as a
    /// spreadsheet keeps a selected cell's fill in sight.
    private void paintFill(Graphics g, int r, int i, int x0, int ry, boolean sel) {
        paintFill(g, r, i, x0, ry, colW[i], rowHeight(r), sel);
    }

    private void paintFill(Graphics g, int r, int i, int x0, int ry, int w, int h, boolean sel) {
        GridColumn c = vis[i];
        GridCellStyler styler = c.getStyler();
        if (styler != null && !rows.isGroup(r)) {
            int fill = styler.getFillColor(this, r, c);
            if (fill >= 0) {
                g.setColor(fill);
                g.fillRect(x0, ry, w, h);
                if (sel) {
                    // the fill stays the fill: a translucent wash of the accent and an
                    // accent border mark the selection over it, in a light theme or a dark one
                    // (the wash is mixed here rather than painted with alpha, so every
                    // port shows the same colour)
                    int accent = zselected("DataGridRow").getBgColor();
                    g.setColor(GridLook.mix(fill, accent, SELECTED_FILL_TINT));
                    g.fillRect(x0, ry, w, h);
                    g.setColor(accent);
                    g.drawRect(x0, ry, w - 1, h - 1);
                }
            }
        }
    }

    /// How much of the selection's colour washes over a filled cell in a selected row, of 255.
    static final int SELECTED_FILL_TINT = 72;

    private void paintCell(Graphics g, int r, int i, int x0, int ry, int w, int h, Style st, boolean sel) {
        GridColumn c = vis[i];
        int ox = g.getClipX();
        int oy = g.getClipY();
        int ow = g.getClipWidth();
        int oh = g.getClipHeight();
        g.clipRect(x0, ry, w, h);
        fillCell(r, c, st);
        // as it is painted: a merge is selected by any of its columns, not by its first alone
        cell.shownSelected = sel;
        // the fill is the cell's own; text that runs over its neighbours
        // leaves their fills to them
        paintFill(g, r, i, x0, ry, w, h, sel);
        // The cell's contents run from cx for cw: right to left the indent
        // and the arrow of a tree take the right end, and the rest is left.
        boolean rtl = isRTL();
        int cx = x0;
        int cw = w;
        if (arrowW > 0 && c == effectiveTreeColumn()) { //NOPMD CompareObjectsWithEquals - a column is an identity
            int lead = rows.depth(r) * indentW;
            int ax = rtl ? x0 + w - lead - arrowW : x0 + lead;
            if (rows.isExpandable(r)) {
                g.setColor(GridLook.mix(GridLook.under(st), st.getFgColor(), sel ? 230 : 170));
                GridLook.arrow(g, ax, ry + (h - arrowW) / 2, arrowW, rows.isExpanded(r), rtl);
            }
            cw = w - lead - arrowW;
            if (!rtl) {
                cx = x0 + lead + arrowW;
            }
        }
        if (cell.group && c == effectiveTreeColumn()) { //NOPMD CompareObjectsWithEquals - a column is an identity
            Font f = st.getFont();
            g.setFont(f);
            g.setColor(st.getFgColor());
            String label = rows.groupLabel(r) + "  (" + rows.groupCount(r) + ")";
            // A group's label may run over the columns after it that show
            // nothing for the group.
            int span = cw;
            for (int k = i + 1; k < vis.length && vis[k].getAggregate() == null
                    && (i >= frozenCount || k < frozenCount); k++) {
                span += colW[k];
            }
            // Right to left the label runs over the columns to its left.
            int sx = rtl ? cx + cw - span : cx;
            g.setClip(ox, oy, ow, oh);
            g.clipRect(sx, ry, span, h);
            String shown = GridLook.fit(label, f, span - px(1.5f));
            int lx = rtl ? sx + span - px(1) - f.stringWidth(shown) : sx + px(1);
            g.drawString(shown, lx, ry + (h - f.getHeight()) / 2);
        } else if (!cell.group || c.getAggregate() != null) {
            GridCellRenderer rend = c.getRenderer() != null ? c.getRenderer() : defaultRenderer;
            if (!(editRow == r && editColumn == c && editor != null)) { //NOPMD CompareObjectsWithEquals - a column is an identity
                rend.paint(g, cell, cx, ry, cw, h);
            }
        }
        g.setClip(ox, oy, ow, oh);
    }

    private void paintHeaders(Graphics g, int x, int y, int from, int to) {
        if (headerH == 0 || from >= to) {
            return;
        }
        Style head = zstyle("DataGridHeader");
        int cx = g.getClipX();
        int cw = g.getClipWidth();
        GridLook.fill(g, head, cx, y, cw, headerH);
        Font f = head.getFont();
        g.setFont(f);
        int pad = Math.max(px(1.5f), head.getPaddingLeftNoRTL());
        int arrow = px(2.6f);
        int line = lineColor(110);
        for (int i = from; i < to; i++) {
            int x0 = x + colX[i];
            int w = colW[i];
            if (x0 + w < cx || x0 > cx + cw) {
                continue;
            }
            GridColumn c = vis[i];
            if (gesture == GESTURE_MOVE && i == dragColumn) {
                GridLook.fill(g, zselected("DataGridRow"), x0, y, w, headerH);
            }
            int dir = getSortDirection(c);
            int textW = w - pad * 2 - (dir != 0 ? arrow + px(1) : 0);
            String t = GridLook.fit(c.getTitle(), f, textW);
            g.setColor(head.getFgColor());
            int align = c.resolveAlignment(null);
            if (c.getKind() == GridColumn.Kind.NUMBER) {
                align = Component.RIGHT;
            }
            if (c.getHeaderAlignment() >= 0) {
                align = c.getHeaderAlignment();
            }
            boolean rtl = isRTL();
            align = DefaultGridCellRenderer.mirror(align, rtl);
            int tw = f.stringWidth(t);
            // The sort arrow is at the column's end: its right, or its left
            // right to left, where the title then starts after it.
            int textX = rtl && dir != 0 ? x0 + pad + arrow + px(1) : x0 + pad;
            int tx = DefaultGridCellRenderer.place(align, textX, textW, tw);
            g.drawString(t, tx, y + (headerH - f.getHeight()) / 2);
            if (dir != 0) {
                int ax = rtl ? x0 + pad : x0 + w - pad - arrow;
                int ay = y + (headerH - arrow) / 2;
                if (dir > 0) {
                    g.fillTriangle(ax, ay + arrow * 3 / 4, ax + arrow, ay + arrow * 3 / 4, ax + arrow / 2, ay + arrow / 4);
                } else {
                    g.fillTriangle(ax, ay + arrow / 4, ax + arrow, ay + arrow / 4, ax + arrow / 2, ay + arrow * 3 / 4);
                }
                if (sortColumns.size() > 1) {
                    Font small = f;
                    String num = String.valueOf(sortColumns.indexOf(c) + 1);
                    int nx = rtl ? ax + arrow + 1 : ax - small.stringWidth(num) - 1;
                    g.drawString(num, nx, y + (headerH - small.getHeight()) / 2);
                }
            }
            g.setColor(line);
            int ex = rtl ? x0 : x0 + w - 1;
            g.drawLine(ex, y + headerH / 4, ex, y + headerH * 3 / 4);
        }
        g.setColor(line);
        g.drawLine(cx, y + headerH - 1, cx + cw, y + headerH - 1);
    }

    @Override
    protected void paintOverlay(Graphics g, int x, int y) {
        if (gesture == GESTURE_MOVE && moveTarget >= 0 && dragColumn >= 0) {
            int tx = columnScreenX(moveTarget, moveTarget > dragColumn);
            g.setColor(zstyle("DataGridCheck").getBgColor());
            g.fillRect(x + tx - 1, y, 3, headerH);
            Style head = zselected("DataGridRow");
            int w = colW[dragColumn];
            int a = g.getAlpha();
            g.setAlpha(a * 3 / 4);
            GridLook.fill(g, head, x + dragX - w / 2, y, w, headerH);
            g.setAlpha(a);
            g.setColor(head.getFgColor());
            Font f = zstyle("DataGridHeader").getFont();
            g.setFont(f);
            g.drawString(GridLook.fit(vis[dragColumn].getTitle(), f, w - px(3)),
                    x + dragX - w / 2 + px(1.5f), y + (headerH - f.getHeight()) / 2);
        }
        if (gesture == GESTURE_RESIZE && dragColumn >= 0) {
            int ex = columnScreenX(dragColumn, true);
            g.setColor(zstyle("DataGridCheck").getBgColor());
            g.drawLine(x + ex - 1, y, x + ex - 1, y + getHeight());
        }
        if (overlayPainter != null) {
            overlayPainter.paint(g, new com.codename1.ui.geom.Rectangle(x, y, getWidth(), getHeight()));
        }
    }

    // Where a visible column's left edge, or its right edge, is in the
    // component's coordinates.
    // Right to left the edges trade places: `rightEdge` is the column's end,
    // which is then its left edge.
    private int columnScreenX(int i, boolean rightEdge) {
        return originX(i) + colX[i] + (rightEdge != isRTL() ? colW[i] : 0);
    }

    /// Sets what takes the taps on cells while it asks for them, as the formula editor of a
    /// spreadsheet does to put the tapped cell's reference into a formula. Null, the default,
    /// leaves every tap to the grid.
    ///
    /// #### Parameters
    ///
    /// - `picker`: the picker, or null
    public void setCellPicker(GridCellPicker picker) {
        cellPicker = picker;
        picking = false;
    }

    /// The picker set with `#setCellPicker(GridCellPicker)`.
    ///
    /// #### Returns
    ///
    /// the picker, or null
    public GridCellPicker getCellPicker() {
        return cellPicker;
    }

    /// Sets a painter that draws over the cells and the headers, after everything else, as the
    /// outlines a spreadsheet draws around the cells a formula being edited refers to. The
    /// rectangle it is given is the grid's, in the coordinates it paints in, so a cell is at
    /// the rectangle's corner plus what `#getCellBounds(int, int, int[])` answers. Null, the
    /// default, draws nothing; `repaint()` after what it draws changes.
    ///
    /// #### Parameters
    ///
    /// - `painter`: the painter, or null
    public void setOverlayPainter(com.codename1.ui.Painter painter) {
        overlayPainter = painter;
        repaint();
    }

    /// The painter set with `#setOverlayPainter(com.codename1.ui.Painter)`.
    ///
    /// #### Returns
    ///
    /// the painter, or null
    public com.codename1.ui.Painter getOverlayPainter() {
        return overlayPainter;
    }

    /// The bounds of a cell in the grid's own coordinates: x, y, width,
    /// height. `column` is an index among the visible columns.
    public void getCellBounds(int row, int column, int[] out) {
        refreshLayout();
        if (column < 0 || column >= vis.length) {
            out[0] = 0;
            out[1] = 0;
            out[2] = 0;
            out[3] = 0;
            return;
        }
        out[0] = originX(column) + colX[column];
        out[1] = rowScreenTop(row);
        out[2] = colW[column];
        out[3] = rowHeight(row);
    }

    /// The columns shown, in order: the ones `getSelectedColumn()` and
    /// `getCellBounds` count.
    public GridColumn[] getVisibleColumns() {
        refreshLayout();
        GridColumn[] out = new GridColumn[vis.length];
        System.arraycopy(vis, 0, out, 0, vis.length);
        return out;
    }

    /// Scrolls so a view row is shown, and a visible column too when it is
    /// 0 or more.
    public void scrollToCell(int row, int column) {
        refreshLayout();
        int ox = getOffsetX();
        int oy = getOffsetY();
        int bh = getBodyHeight();
        // a frozen row is always shown; any other scrolls in below the frozen ones
        if (row >= frozenRowCount) {
            int rh = rowHeight(row);
            int top = (int) Math.min(Integer.MAX_VALUE - rh, rowTop(row) - frozenRowsH);
            if (top < oy) {
                oy = top;
            } else if (top + rh > oy + bh) {
                // a row taller than the body shows from its top
                oy = Math.min(top, top + rh - bh);
            }
        }
        if (column >= frozenCount && column < vis.length) {
            int bw = getBodyWidth();
            // The offset counts from the start of the content, which right to
            // left is its right end.
            int l = isRTL() ? scrollW - colX[column] - colW[column] : colX[column];
            int r = l + colW[column];
            if (l < ox) {
                ox = l;
            } else if (r > ox + bw) {
                ox = Math.min(l, r - bw);
            }
        }
        scrollTo(ox, oy);
    }

    // ---------------------------------------------------------- context menu

    // Selects the cell under a context-menu request before the application's listener reads
    // the selection. Added ahead of the first listener or commands, never consumes.
    private ActionListener contextSelect;

    /// {@inheritDoc}
    ///
    /// A right click or long press on a cell outside the selection selects that cell before
    /// the listener is told, as a spreadsheet does, so the menu acts on what was clicked; one
    /// inside the selection keeps it.
    @Override
    public void addContextMenuListener(ActionListener l) {
        selectOnContextMenu();
        super.addContextMenuListener(l);
    }

    /// {@inheritDoc}
    ///
    /// The cell under a right click is selected first, as for `#addContextMenuListener`.
    @Override
    public void setContextMenuCommands(Command... commands) {
        selectOnContextMenu();
        super.setContextMenuCommands(commands);
    }

    private void selectOnContextMenu() {
        if (contextSelect != null) {
            return;
        }
        contextSelect = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                selectCellUnder(evt.getX() - getAbsoluteX(), evt.getY() - getAbsoluteY());
            }
        };
        super.addContextMenuListener(contextSelect);
    }

    // what a right click or a long press does to the selection before its menu opens
    void selectCellUnder(int x, int y) {
        int r = rowAt(y);
        int c = columnAt(x);
        if (r < 0 || c < 0) {
            return;
        }
        int[] m = selectsWholeRows() ? null : mergeAt(r, c);
        if (m != null) {
            r = m[0];
            c = m[1];
        }
        int[] cols = getSelectedColumnRange();
        // where rows are selected, any cell of a selected row is in the selection
        if (selection.contains(r) && (selectionMode == SelectionMode.MULTIPLE_ROWS
                || cols != null && c >= cols[0] && c <= cols[1])) {
            return;
        }
        setSelectedCell(r, c);
    }

    // ---------------------------------------------------------- hit test

    // The visible column at a point of the component, or -1.
    private int columnAt(int x) {
        int hx = getHeaderX();
        boolean inFrozen = getHeaderWidth() > 0 && x >= hx && x < hx + getHeaderWidth();
        int cx = x - (inFrozen ? hx : getContentOriginX());
        int from = inFrozen ? 0 : frozenCount;
        int to = inFrozen ? frozenCount : vis.length;
        for (int i = from; i < to; i++) {
            if (cx >= colX[i] && cx < colX[i] + colW[i]) {
                return i;
            }
        }
        return -1;
    }

    private int rowAt(int y) {
        if (y < headerH) {
            return -1;
        }
        int r = y < headerH + frozenRowsH ? rowAtOffset(y - headerH)
                : Math.max(frozenRowCount, rowAtOffset(y - headerH + getOffsetY()));
        return r >= 0 && r < rows.size() ? r : -1;
    }

    // The column whose right edge is near a point of the header, or -1.
    private int edgeAt(int x, int y) {
        if (y >= headerH) {
            return -1;
        }
        int slop = px(1.2f);
        for (int i = 0; i < vis.length; i++) {
            int e = columnScreenX(i, true);
            if (Math.abs(x - e) <= slop && vis[i].isResizable()
                    && (i < frozenCount || (e >= getBodyX() && e <= getBodyX() + getBodyWidth()))) {
                return i;
            }
        }
        return -1;
    }

    private boolean overArrow(int row, int col, int x) {
        if (arrowW == 0 || col < 0 || vis[col] != effectiveTreeColumn() || !rows.isExpandable(row)) { //NOPMD CompareObjectsWithEquals - a column is an identity
            return false;
        }
        int left = isRTL() ? columnScreenX(col, false) - rows.depth(row) * indentW - arrowW
                : columnScreenX(col, false) + rows.depth(row) * indentW;
        return x >= left - px(1) && x < left + arrowW + px(1);
    }

    // ------------------------------------------------------------- input

    @Override
    protected void pressStarted(int x, int y) {
        picking = false;
        if (cellPicker != null && y >= headerH && cellPicker.isPicking(this)) {
            refreshLayout();
            if (rowAt(y) >= 0 && columnAt(x) >= 0) {
                // the tap goes to the picker, and the edit stays open
                picking = true;
                return;
            }
        }
        if (editor != null) {
            commitEdit();
        }
    }

    @Override
    protected void tapped(int x, int y, boolean doubleTap) {
        refreshLayout();
        if (picking) {
            picking = false;
            int pickedRow = rowAt(y);
            int pickedColumn = columnAt(x);
            if (cellPicker != null && pickedRow >= 0 && pickedColumn >= 0) {
                cellPicker.cellPicked(this, pickedRow, pickedColumn, Display.getInstance().isShiftKeyDown());
            }
            return;
        }
        requestFocus();
        int col = columnAt(x);
        if (y < headerH) {
            if (col >= 0 && vis[col].isSortable()) {
                headerTapped(vis[col]);
            }
            return;
        }
        int row = rowAt(y);
        if (row < 0) {
            return;
        }
        if (overArrow(row, col, x) || (rows.isGroup(row) && !doubleTap)) {
            setExpanded(row, !rows.isExpanded(row));
            return;
        }
        // a tap anywhere on merged cells is a tap on the one that shows; where rows are
        // selected it is the row under it
        int[] merged = selectsWholeRows() ? null : mergeAt(row, col);
        if (merged != null) {
            row = merged[0];
            col = merged[1];
        }
        Display d = Display.getInstance();
        boolean toggle = d.isControlKeyDown() || d.isMetaKeyDown();
        boolean extend = d.isShiftKeyDown();
        int old = lead;
        choose(row, toggle, extend);
        if (col >= 0) {
            leadColumn = col;
            if (!extend || anchor < 0 || selectionMode != SelectionMode.CELL_RANGE) {
                anchorColumn = col;
            }
        }
        selectionListeners.fireSelectionEvent(old, lead);
        int[] at = shownCell(row, col);
        if (col >= 0 && isCellEditable(at[0], at[1])) {
            GridColumn c = vis[at[1]];
            if (c.resolveKind(rows.value(at[0], c.getModelColumn())) == GridColumn.Kind.BOOLEAN) {
                toggleBoolean(at[0], c);
                return;
            }
            if (doubleTap) {
                editCellAt(at[0], at[1]);
                return;
            }
        } else if (doubleTap) {
            if (rows.isExpandable(row)) {
                setExpanded(row, !rows.isExpanded(row));
            }
            actionListeners.fireActionEvent(new ActionEvent(this, ActionEvent.Type.PointerPressed, x, y));
        }
        repaint();
    }

    private void headerTapped(GridColumn c) {
        int dir = getSortDirection(c);
        if (Display.getInstance().isShiftKeyDown() && !sortColumns.isEmpty()) {
            if (dir == 0) {
                addSort(c, true);
            } else if (dir > 0) {
                addSort(c, false);
            } else {
                int i = sortColumns.indexOf(c);
                sortColumns.remove(i);
                sortAscending.remove(i);
                resort();
            }
            return;
        }
        if (dir == 0) {
            sortBy(c, true);
        } else if (dir > 0) {
            sortBy(c, false);
        } else {
            clearSort();
        }
    }

    private void choose(int row, boolean toggle, boolean extend) {
        if (multiRow()) {
            if (extend && anchor >= 0) {
                if (toggle) {
                    selectedAll = false;
                    selection.add(anchor, row);
                } else {
                    selectedAll = false;
                    selection.set(anchor, row);
                }
            } else if (toggle) {
                selectedAll = false;
                selection.toggle(row);
                anchor = row;
            } else {
                selectedAll = false;
                selection.set(row, row);
                anchor = row;
            }
        } else if (selectionMode != SelectionMode.NONE) {
            selectedAll = false;
            selection.set(row, row);
            anchor = row;
        }
        lead = row;
    }

    private boolean isCellEditable(int row, int col) {
        if (row < 0 || row >= rows.size() || col < 0 || col >= vis.length || rows.isGroup(row)) {
            return false;
        }
        GridColumn c = vis[col];
        return c.isEditable() && rows.isEditable(row, c.getModelColumn());
    }

    private void toggleBoolean(int row, GridColumn c) {
        Object v = rows.value(row, c.getModelColumn());
        boolean on = v instanceof Boolean && ((Boolean) v).booleanValue();
        rows.setValue(row, c.getModelColumn(), Boolean.valueOf(!on));
        repaint();
    }

    @Override
    protected boolean editStarted(int x, int y, EditTrigger trigger) {
        refreshLayout();
        if (editor != null) {
            commitEdit();
        }
        int redge = rowEdgeAt(x, y);
        if (redge >= 0) {
            gesture = GESTURE_ROW_RESIZE;
            dragRow = redge;
            dragStartY = y;
            dragStartH = rowHeight(redge);
            dragStartMM = getRowHeightMM(redge);
            return true;
        }
        int edge = edgeAt(x, y);
        if (edge >= 0) {
            gesture = GESTURE_RESIZE;
            dragColumn = edge;
            dragStartX = x;
            dragStartW = colW[edge];
            return true;
        }
        if (y < headerH) {
            int col = columnAt(x);
            if (col >= 0 && vis[col].isMovable() && trigger != EditTrigger.HANDLE_DRAG) {
                gesture = GESTURE_MOVE;
                dragColumn = col;
                dragX = x;
                moveTarget = col;
                return true;
            }
            return false;
        }
        if (trigger == EditTrigger.DRAG && multiRow()) {
            int row = rowAt(y);
            if (row >= 0) {
                gesture = GESTURE_SELECT;
                int old = lead;
                int col = columnAt(x);
                int[] m = col >= 0 && selectionMode == SelectionMode.CELL_RANGE ? mergeAt(row, col) : null;
                if (m != null) {
                    row = m[0];
                    col = m[1];
                }
                if (!Display.getInstance().isShiftKeyDown() || anchor < 0) {
                    anchor = row;
                    if (col >= 0) {
                        anchorColumn = col;
                    }
                }
                if (col >= 0 && selectionMode == SelectionMode.CELL_RANGE) {
                    leadColumn = col;
                }
                selectedAll = false;
                selection.set(anchor, row);
                lead = row;
                selectionListeners.fireSelectionEvent(old, lead);
                return true;
            }
        }
        return false;
    }

    @Override
    protected void editMoved(int x, int y) {
        if (gesture == GESTURE_ROW_RESIZE) {
            int h = Math.max(px(3), dragStartH + y - dragStartY);
            float ppmm = Math.max(0.01f, Display.getInstance().convertToPixels(100f) / 100f);
            // stored unzoomed, so the height in millimetres is the same at every zoom
            rowHeightsMM.put(Integer.valueOf(dragRow), Float.valueOf(h / ppmm / zoom));
            ovFor = -1;
            dirty = true;
        } else if (gesture == GESTURE_RESIZE) {
            GridColumn c = vis[dragColumn];
            int w = Math.max(px(c.getMinWidthMM()), dragStartW + (isRTL() ? dragStartX - x : x - dragStartX));
            c.resizedTo(w);
            dirty = true;
        } else if (gesture == GESTURE_MOVE) {
            dragX = x;
            int over = columnAt(Math.max(0, Math.min(getWidth() - 1, x)));
            if (over >= 0) {
                // Columns move within their own region: the frozen ones
                // among themselves, the others among themselves.
                boolean same = (over < frozenCount) == (dragColumn < frozenCount);
                if (same) {
                    moveTarget = over;
                }
            }
        } else if (gesture == GESTURE_SELECT) {
            int row = rowAt(Math.max(headerH, Math.min(getHeight() - 1, y)));
            if (row < 0 && y >= headerH) {
                row = rows.size() - 1;
            }
            int col = selectionMode == SelectionMode.CELL_RANGE
                    ? columnAt(Math.max(0, Math.min(getWidth() - 1, x))) : leadColumn;
            int[] m = row >= 0 && col >= 0 && selectionMode == SelectionMode.CELL_RANGE ? mergeAt(row, col) : null;
            if (m != null) {
                row = m[0];
                col = m[1];
            }
            if (row >= 0 && (row != lead || col >= 0 && col != leadColumn)) {
                int old = lead;
                selectedAll = false;
                selection.set(anchor, row);
                lead = row;
                if (col >= 0) {
                    leadColumn = col;
                }
                selectionListeners.fireSelectionEvent(old, lead);
            }
        }
        repaint();
    }

    @Override
    protected void editEnded(boolean committed) {
        if (gesture == GESTURE_MOVE && committed && moveTarget >= 0 && moveTarget != dragColumn) {
            GridColumn moving = vis[dragColumn];
            GridColumn target = vis[moveTarget];
            int[] sel = getSelectedColumnRange();
            moveColumn(columns.indexOf(moving), columns.indexOf(target));
            if (sel != null) {
                selectionFollows(sel[0], sel[1], dragColumn, moveTarget);
            }
        } else if (gesture == GESTURE_RESIZE && committed && dragColumn >= 0) {
            // The width is kept in millimetres, like one that was set, and the
            // exact pixels are kept for this density.
            GridColumn c = vis[dragColumn];
            int px = c.width();
            float ppmm = Math.max(0.01f, Display.getInstance().convertToPixels(100f) / 100f);
            c.setWidthMM(px / ppmm / zoom);
            c.width(px);
            dirty = true;
            columnResized(c);
        }
        if (gesture == GESTURE_ROW_RESIZE && dragRow >= 0) {
            if (committed) {
                resizedRow = dragRow;
                rowResized(dragRow);
                rowResizeListeners.fireActionEvent(new ActionEvent(this, ActionEvent.Type.Other));
            } else {
                // a cancelled drag puts the height back as it was
                setRowHeightMM(dragRow, dragStartMM);
            }
        }
        gesture = GESTURE_NONE;
        dragColumn = -1;
        dragRow = -1;
        moveTarget = -1;
        repaint();
    }

    /// Called when the user has dragged a column to a new width, already kept
    /// in the column's `GridColumn.getWidthMM`. A subclass that shows a model
    /// with widths of its own writes it back there. Does nothing by default.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column that was resized
    protected void columnResized(GridColumn column) {
    }

    @Override
    protected boolean isEditAutoScroll(int x, int y) {
        return gesture == GESTURE_SELECT || gesture == GESTURE_MOVE;
    }

    @Override
    protected void hoverAt(int x, int y) {
        refreshLayout();
        int edge = edgeAt(x, y);
        if (edge >= 0) {
            setHoverTarget(vis[edge], Component.E_RESIZE_CURSOR);
        } else {
            int redge = rowEdgeAt(x, y);
            if (redge >= 0) {
                setHoverTarget(Integer.valueOf(redge), Component.S_RESIZE_CURSOR);
                return;
            }
            setHoverTarget(null, Component.DEFAULT_CURSOR);
        }
    }

    @Override
    protected void scrollChanged() {
        if (editor != null && !committing) {
            commitEdit();
        }
    }

    @Override
    public boolean handlesInput() {
        // The arrows move between cells, not to the next component.
        return rows.size() > 0;
    }

    @Override
    public void keyPressed(int keyCode) {
        if (editor != null && typedAhead != null && isTypedAhead(keyCode)) {
            // typed as it goes down, as a field types it; its release is the grid's to swallow
            typeAhead(keyCode);
            pressTyped(keyCode);
            return;
        }
        if (editor != null && typedAhead != null && keyCode == KEY_TAB && lead >= 0) {
            // Tab before the editor took the focus: what was typed is entered and the next
            // cell selected, as Tab in the editor does -- the grid dropped it, and the letter
            // was lost with the edit
            enterAndTab(leadColumn, Display.getInstance().isShiftKeyDown());
            return;
        }
        if (editor != null || rows.size() == 0) {
            super.keyPressed(keyCode);
            return;
        }
        refreshLayout();
        if (typeToEdit(keyCode)) {
            return;
        }
        Display d = Display.getInstance();
        boolean extend = d.isShiftKeyDown() && multiRow();
        // a cell range also stretches sideways
        boolean extendColumns = extend && selectionMode == SelectionMode.CELL_RANGE;
        int row = lead < 0 ? 0 : lead;
        int col = leadColumn;
        // Control, or Command on a Mac, takes Home, End and the arrows to the far end
        boolean far = d.isControlKeyDown() || d.isMetaKeyDown();
        if (pageKey(keyCode, row, col, far, extend, extendColumns)) {
            return;
        }
        if (keyCode == KEY_TAB && consumesTab(d.isShiftKeyDown())) {
            moveLead(row, col + (d.isShiftKeyDown() ? -1 : 1), false);
            return;
        }
        int ga = d.getGameAction(keyCode);
        // The arrows go back and forward in the reading direction: right to
        // left, the left arrow moves to the next column and opens a node.
        if (isRTL() && (ga == Display.GAME_LEFT || ga == Display.GAME_RIGHT)) {
            ga = ga == Display.GAME_LEFT ? Display.GAME_RIGHT : Display.GAME_LEFT;
        }
        if (far && lead >= 0 && col >= 0 && col < vis.length) {
            switch (ga) {
                case Display.GAME_UP:
                    moveLead(edgeOfData(row, col, -1, 0), col, extend);
                    return;
                case Display.GAME_DOWN:
                    moveLead(edgeOfData(row, col, 1, 0), col, extend);
                    return;
                case Display.GAME_LEFT:
                    moveLead(row, edgeOfData(row, col, 0, -1), extendColumns);
                    return;
                case Display.GAME_RIGHT:
                    moveLead(row, edgeOfData(row, col, 0, 1), extendColumns);
                    return;
                default:
                    break;
            }
        }
        switch (ga) {
            case Display.GAME_UP:
                moveLead(Math.max(0, row - (lead < 0 ? 0 : 1)), col, extend);
                return;
            case Display.GAME_DOWN:
                moveLead(Math.min(rows.size() - 1, row + (lead < 0 ? 0 : 1)), col, extend);
                return;
            case Display.GAME_LEFT:
                if (lead >= 0 && rows.isExpandable(lead) && rows.isExpanded(lead) && arrowW > 0) {
                    setExpanded(lead, false);
                } else if (lead >= 0 && tree != null && tree.depth(lead) > 0 && col <= 0) {
                    int depth = tree.depth(lead);
                    int p = lead - 1;
                    while (p > 0 && tree.depth(p) >= depth) {
                        p--;
                    }
                    moveLead(p, col, false);
                } else {
                    moveLead(row, Math.max(0, col - 1), extendColumns);
                }
                return;
            case Display.GAME_RIGHT:
                if (lead >= 0 && rows.isExpandable(lead) && !rows.isExpanded(lead) && arrowW > 0) {
                    setExpanded(lead, true);
                } else {
                    moveLead(row, Math.min(vis.length - 1, col + 1), extendColumns);
                }
                return;
            case Display.GAME_FIRE:
                if (lead < 0) {
                    return;
                }
                int[] at = shownCell(lead, col);
                if (isCellEditable(at[0], at[1])) {
                    GridColumn c = vis[at[1]];
                    if (c.resolveKind(rows.value(at[0], c.getModelColumn())) == GridColumn.Kind.BOOLEAN) {
                        toggleBoolean(at[0], c);
                    } else {
                        editCellAt(at[0], at[1]);
                    }
                } else if (rows.isExpandable(lead)) {
                    setExpanded(lead, !rows.isExpanded(lead));
                } else {
                    actionListeners.fireActionEvent(new ActionEvent(this, ActionEvent.Type.KeyPress, keyCode));
                }
                return;
            default:
                super.keyPressed(keyCode);
        }
    }

    // The codes the desktop and browser ports deliver for Home, End, Page Up and Page Down:
    // the key's virtual key code, which is one number in a browser and in AWT, negated. As
    // it is, Home's 36 is also a `$`, and a grid would read it as a typed character.
    private static final int KEY_HOME = -36;
    private static final int KEY_END = -35;
    private static final int KEY_PAGE_UP = -33;
    private static final int KEY_PAGE_DOWN = -34;

    // Tab, which every port delivers as its character code
    private static final int KEY_TAB = 9;

    // Home, End and the page keys, as a spreadsheet has them: Home goes to the row's first
    // column and End to its last value; with Control or Command held, to the first cell and
    // to the last row and column that hold a value. The page keys move by the rows in view.
    private boolean pageKey(int keyCode, int row, int col, boolean far, boolean extend, boolean extendColumns) {
        if (keyCode != KEY_HOME && keyCode != KEY_END && keyCode != KEY_PAGE_UP && keyCode != KEY_PAGE_DOWN) {
            return false;
        }
        if (vis.length == 0) {
            return true;
        }
        int c = Math.max(0, Math.min(vis.length - 1, col));
        switch (keyCode) {
            case KEY_HOME:
                moveLead(far ? 0 : row, 0, extendColumns);
                break;
            case KEY_END:
                if (far) {
                    int lastRow = 0;
                    int lastColumn = 0;
                    for (int r = rows.size() - 1; r >= 0; r--) {
                        int lc = lastValueColumn(r);
                        if (lc >= 0) {
                            lastRow = Math.max(lastRow, r);
                            lastColumn = Math.max(lastColumn, lc);
                        }
                        if (lastColumn == vis.length - 1) {
                            // no row above can reach further
                            break;
                        }
                    }
                    moveLeadTo(lastRow, lastColumn, extendColumns);
                } else {
                    moveLeadTo(row, Math.max(0, lastValueColumn(row)), extendColumns);
                }
                break;
            case KEY_PAGE_DOWN:
                moveLead(Math.min(rows.size() - 1, pageDown(row)), c, extend);
                break;
            default:
                moveLead(pageUp(row), c, extend);
                break;
        }
        return true;
    }

    // The height below the header and the frozen rows, which a page key moves by
    private int pageHeight() {
        return Math.max(0, getHeight() - headerH - frozenRowsH);
    }

    // The row a page below, by the heights the rows have; at least the next one
    private int pageDown(int row) {
        return Math.max(row + 1, rowAtOffset(rowTop(row) + pageHeight()));
    }

    // The row a page above, by the heights the rows have; at least the one before
    private int pageUp(int row) {
        long top = rowTop(row) - pageHeight();
        if (top <= 0) {
            return 0;
        }
        int r = rowAtOffset(top);
        if (rowTop(r) < top) {
            r++;
        }
        return Math.max(0, Math.min(row - 1, r));
    }

    // The last visible column of a row that holds a value, or -1
    private int lastValueColumn(int row) {
        for (int c = vis.length - 1; c >= 0; c--) {
            if (!isEmptyAt(row, c)) {
                return c;
            }
        }
        return -1;
    }

    private boolean isEmptyAt(int row, int col) {
        Object v = rows.value(row, vis[col].getModelColumn());
        return v == null || v instanceof String && ((String) v).length() == 0;
    }

    // Where Control and an arrow go, as in a spreadsheet: from a value with another beyond
    // it, to the last value of that run; otherwise to the next value, or the grid's edge
    // when there is none.
    private int edgeOfData(int row, int col, int dRow, int dCol) {
        int last = dRow != 0 ? rows.size() - 1 : vis.length - 1;
        int at = dRow != 0 ? row : col;
        int step = dRow != 0 ? dRow : dCol;
        int next = at + step;
        if (next < 0 || next > last) {
            return at;
        }
        boolean inRun = !isEmptyAt(row, col) && !isEmptyAt(dRow != 0 ? next : row, dRow != 0 ? col : next);
        while (next + step >= 0 && next + step <= last) {
            boolean empty = isEmptyAt(dRow != 0 ? next : row, dRow != 0 ? col : next);
            if (inRun ? empty : !empty) {
                break;
            }
            next += step;
        }
        if (inRun && isEmptyAt(dRow != 0 ? next : row, dRow != 0 ? col : next)) {
            // stepped one past the end of the run
            next -= step;
        }
        return next;
    }

    /// The key code the desktop port delivers for F2 while a grid has the focus. F2's own
    /// virtual key code is 113, which is also a lowercase `q` and the desktop port's right soft
    /// key, so the grid would read it as a typed letter.
    public static final int KEY_CODE_F2 = -0xF2;

    // A spreadsheet's keyboard, on the selected cell when it may be edited: a printable key
    // starts an edit that replaces the content with that character, F2 edits in place, and
    // Delete or Backspace clears the selected cells. Enter reaches the same edit as FIRE.
    private boolean typeToEdit(int keyCode) {
        if (lead < 0 || leadColumn < 0) {
            return false;
        }
        Display d = Display.getInstance();
        if (d.isMetaKeyDown() || d.isControlKeyDown() || d.isAltKeyDown()) {
            // a shortcut, never a character
            return false;
        }
        boolean clear = keyCode == 127 || keyCode == 8;
        int[] at = shownCell(lead, leadColumn);
        if (!isCellEditable(at[0], at[1])) {
            // the keyboard's cell is read-only, or its column is hidden; others of the range may not be
            return clear && clearSelectedCells();
        }
        if (keyCode == KEY_CODE_F2) {
            editCellAt(at[0], at[1]);
            return true;
        }
        if (clear) {
            clearSelectedCells();
            return true;
        }
        if (keyCode < 33 || keyCode >= 0xFFFF || isGameKey(d.getGameAction(keyCode))) {
            // space stays FIRE: it toggles a check box and opens the editor
            return false;
        }
        GridColumn c = vis[at[1]];
        if (c.resolveKind(rows.value(at[0], c.getModelColumn())) == GridColumn.Kind.BOOLEAN) {
            return false;
        }
        // the edit starts on the release: started on the press, the release would reach the
        // new editor, and an editor that types on the release would type the key twice
        pressTyped(keyCode);
        return true;
    }

    // The typed keys that went down here and have not come up, in the order they went down.
    // Typing overlaps -- the next key goes down before the last comes up -- and keeping only
    // the last key pressed made the first release match nothing: "Qu" typed that way opened
    // no edit and lost both letters. An edit opens on the first release and takes every
    // letter down by then; the releases still to come are swallowed.
    private int[] typedKeysDown = new int[8];
    private int typedKeysDownCount;

    // The cell they went down on. One typed on another cell finds them stale: the selection
    // moved on (an arrow, a tap) while a key was down, so that key's release went elsewhere --
    // reported with another code (Shift let go first), or to another component -- and it was
    // typed into whichever cell the next letter opened.
    private int typedKeysRow = -1;
    private int typedKeysColumn = -1;

    private boolean typedKeysMovedOn() {
        return typedKeysDownCount > 0 && (typedKeysRow != lead || typedKeysColumn != leadColumn);
    }

    private void pressTyped(int keyCode) {
        if (typedKeysMovedOn()) {
            typedKeysDownCount = 0;
        }
        if (typedKeyDownIndex(keyCode) >= 0) {
            // a key repeating, which goes down again without coming up (Component.keyRepeated)
            return;
        }
        if (typedKeysDownCount == typedKeysDown.length) {
            // more keys down than a hand holds: a release went elsewhere, and the oldest is it
            System.arraycopy(typedKeysDown, 1, typedKeysDown, 0, typedKeysDownCount - 1);
            typedKeysDownCount--;
        }
        if (typedKeysDownCount == 0) {
            typedKeysRow = lead;
            typedKeysColumn = leadColumn;
        }
        typedKeysDown[typedKeysDownCount++] = keyCode;
    }

    // Where a key that came up went down among the typed keys down, or -1
    private int typedKeyDownIndex(int keyCode) {
        for (int i = 0; i < typedKeysDownCount; i++) {
            if (typedKeysDown[i] == keyCode) {
                return i;
            }
        }
        return -1;
    }

    private void removeTypedKeyDown(int index) {
        System.arraycopy(typedKeysDown, index + 1, typedKeysDown, index, typedKeysDownCount - index - 1);
        typedKeysDownCount--;
    }

    private void typeAhead(int keyCode) {
        if (keyCode != 8) {
            typedAhead = typedAhead + (char) keyCode;
        } else if (typedAhead.length() > 0) {
            typedAhead = typedAhead.substring(0, typedAhead.length() - 1);
        }
        showTyped(typedAhead);
    }

    // What was typed into an edit that a typed key opened, while the editor has not yet taken
    // the focus: an editor starts on a later EDT cycle, and the keys typed meanwhile reached
    // the grid and were dropped -- "Revenue" typed at a keyboard's pace became "R". Null once
    // the focus has left the grid, after which the editor has its own text.
    private String typedAhead;

    private boolean isTypedAhead(int keyCode) {
        Display d = Display.getInstance();
        if (d.isMetaKeyDown() || d.isControlKeyDown() || d.isAltKeyDown()) {
            return false;
        }
        // a space is text here, not the FIRE that opens an editor
        return keyCode == 8 || keyCode == 32
                || keyCode > 32 && keyCode < 0xFFFF && !isGameKey(d.getGameAction(keyCode));
    }

    private void showTyped(String text) {
        if (editor instanceof TextArea) {
            TextArea t = (TextArea) editor;
            t.setText(text);
            if (t instanceof TextField) {
                ((TextField) t).setCursorPosition(text.length());
            }
        } else if (editor instanceof CodeEditor) {
            // a spreadsheet's formula editor
            CodeEditor t = (CodeEditor) editor;
            t.setText(text);
            t.setCursorPosition(text.length());
        }
    }

    @Override
    protected void focusLost() {
        typedAhead = null;
        // their releases go to whatever has the focus now
        typedKeysDownCount = 0;
        super.focusLost();
    }

    // one of the five navigation actions. A port answers something else for a key that is no
    // game key: 0 on the desktop, but -1 on iOS and the Mac, where testing "not 0" made
    // every letter a game key and typing into a selected cell did nothing at all
    private static boolean isGameKey(int ga) {
        return ga == Display.GAME_UP || ga == Display.GAME_DOWN || ga == Display.GAME_LEFT
                || ga == Display.GAME_RIGHT || ga == Display.GAME_FIRE;
    }

    @Override
    public void keyReleased(int keyCode) {
        int down = typedKeyDownIndex(keyCode);
        if (down < 0) {
            super.keyReleased(keyCode);
            return;
        }
        if (editor != null) {
            // typed when it went down, or when the edit it was down through opened
            removeTypedKeyDown(down);
            return;
        }
        if (typedKeysMovedOn() || lead < 0 || leadColumn < 0 || leadColumn >= vis.length) {
            typedKeysDownCount = 0;
            super.keyReleased(keyCode);
            return;
        }
        StringBuilder typed = new StringBuilder();
        for (int i = 0; i < typedKeysDownCount; i++) {
            typed.append((char) typedKeysDown[i]);
        }
        removeTypedKeyDown(down);
        if (!editCellAt(lead, leadColumn)) {
            typedKeysDownCount = 0;
            return;
        }
        typedAhead = typed.toString();
        showTyped(typedAhead);
    }

    // Enters the edit and goes on by Tab from the record edited, which need not be the one
    // selected, and where it is once the edit is entered: that can sort it elsewhere, or take it
    // out of the view.
    private void enterAndTab(int col, boolean back) {
        Object key = editKey;
        commitEdit();
        int row = key == null ? -1 : rows.find(key);
        if (row < 0) {
            row = lead;
        }
        requestFocus();
        if (row >= 0) {
            tabFrom(row, col, back);
        } else if (editor == null && getTopLevelContainer() != null) {
            // no row is left to go on from, so Tab leaves the grid
            getTopLevelContainer().asContainer().keyPressed(KEY_TAB);
        }
    }

    // Tab after an edit of a cell was entered.
    private void tabFrom(int row, int col, boolean back) {
        if (editor != null || vis.length == 0) {
            return;
        }
        TopLevelContainer top = getTopLevelContainer();
        if (tabStays(row, col, back) || top == null) {
            moveLead(row, Math.max(0, Math.min(vis.length - 1, col + (back ? -1 : 1))), false);
        } else {
            // no cell that way: entered, and Tab leaves the grid as it does from there
            top.asContainer().keyPressed(KEY_TAB);
        }
    }

    // Tab in the native field of an editor never comes to keyPressed: the port that owns the
    // field asks its component for this, once the text is in the component.
    private void takeTabOf(Component ed, final int column) {
        ed.putClientProperty("cn1$tab", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                enterAndTab(column, evt.getKeyEvent() < 0);
            }
        });
    }

    // Empties the selected cells that may be edited; whether there was one to empty.
    private boolean clearSelectedCells() {
        // the rows that show selected, which after a sort are not the ones between the anchor
        // and the lead any more
        int[] sel = selectionMode == SelectionMode.CELL_RANGE ? selection.toArray() : new int[0];
        if (sel.length == 0) {
            sel = new int[] {lead};
        }
        int[] cols = getSelectedColumnRange();
        if (selectsWholeRows()) {
            int[] at = shownCell(lead, leadColumn);
            sel = new int[] {at[0]};
            cols = new int[] {at[1], at[1]};
        }
        // the records and columns are taken first and written by record: clearing a value the
        // grid sorts or filters by moves the rows at once, or takes one out of the view
        // before its other cells were cleared
        ArrayList<Object> keys = new ArrayList<Object>();
        ArrayList<GridColumn> cleared = new ArrayList<GridColumn>();
        // the merges whose cell is taken already
        ArrayList<int[]> taken = new ArrayList<int[]>();
        for (int selected : sel) {
            if (selected < 0 || selected >= rows.size()) {
                continue;
            }
            for (int i = cols[0]; i <= cols[1] && i < vis.length; i++) {
                // under a merge only its top left cell shows, and that is the one cleared, as it
                // is the one edited: what another one holds would be lost with nothing to see
                int[] m = mergeAt(selected, i);
                if (m != null) {
                    if (taken.contains(m)) {
                        continue;
                    }
                    taken.add(m);
                }
                int r = m == null ? selected : m[0];
                GridColumn c = vis[m == null ? i : m[1]];
                if (rows.isGroup(r)) {
                    continue;
                }
                if (c.isEditable() && rows.isEditable(r, c.getModelColumn())
                        && rows.value(r, c.getModelColumn()) != null) {
                    keys.add(rows.key(r));
                    cleared.add(c);
                }
            }
        }
        int moved = recordsMoved;
        GridRows owner = rows;
        // stops when a listener takes a record out or puts one in, or shows another model: the
        // numbers of the records left to clear are then those of others
        for (int i = 0; i < keys.size() && moved == recordsMoved && owner == rows; i++) { //NOPMD CompareObjectsWithEquals
            // asked again: a model may lock a cell by the value of one just cleared
            if (rows.isEditableOf(keys.get(i), cleared.get(i).getModelColumn())) {
                rows.setValueOf(keys.get(i), cleared.get(i).getModelColumn(), null);
            }
        }
        repaint();
        return !keys.isEmpty();
    }

    /// Tab goes to the next cell of the row where single cells are selected, and leaves the
    /// grid at the row's end, so the keyboard is never held in it.
    ///
    /// #### Parameters
    ///
    /// - `backwards`: true for Shift and Tab
    @Override
    protected boolean consumesTab(boolean backwards) {
        if (editor != null) {
            return typedAhead != null && lead >= 0;
        }
        return lead >= 0 && leadColumn >= 0 && leadColumn < vis.length && tabStays(lead, leadColumn, backwards);
    }

    // whether the row has a cell that way for Tab to go to from this one
    private boolean tabStays(int row, int col, boolean backwards) {
        if (selectionMode != SelectionMode.SINGLE_CELL && selectionMode != SelectionMode.CELL_RANGE) {
            return false;
        }
        int[] m = mergeAt(row, col);
        return backwards ? col > 0 : (m == null ? col : m[3]) + 1 < vis.length;
    }

    // the selected cell takes letters as text, so the form must not read one as a soft key
    @Override
    protected boolean consumesRawTextInput() {
        if (editor != null || lead < 0 || leadColumn < 0) {
            return false;
        }
        int[] at = shownCell(lead, leadColumn);
        return isCellEditable(at[0], at[1]);
    }

    // The cell whose value a cell shows: the top left one of a merge, else itself. Where whole
    // rows are selected each row under a merge can be, and an edit there is of what it shows.
    private int[] shownCell(int row, int col) {
        int[] m = mergeAt(row, col);
        return m == null ? new int[] {row, col} : new int[] {m[0], m[1]};
    }

    private boolean selectsWholeRows() {
        return selectionMode == SelectionMode.SINGLE_ROW || selectionMode == SelectionMode.MULTIPLE_ROWS;
    }

    // Where the keyboard lands when it moves to a cell: on the top left cell of a merge,
    // the one that shows, and past the far side of a merge it is leaving. Where whole rows
    // are selected each row under a merge can be reached.
    private int[] landing(int row, int col) {
        int[] m = selectsWholeRows() ? null : mergeAt(row, col);
        if (m == null) {
            return new int[] {row, col};
        }
        if (lead == m[0] && leadColumn == m[1]) {
            if (col > leadColumn && m[3] + 1 < vis.length) {
                return landing(row, m[3] + 1);
            }
            if (row > lead && m[2] + 1 < rows.size()) {
                return landing(m[2] + 1, col);
            }
        }
        return new int[] {m[0], m[1]};
    }

    // To a cell that was named, rather than one step on from here: under a merge that is
    // the merge itself, also when the keyboard is on it already. Where whole rows are
    // selected it is the row that was named, as in landing().
    private void moveLeadTo(int row, int col, boolean extend) {
        int[] m = selectsWholeRows() ? null : mergeAt(row, col);
        moveLead(m == null ? row : m[0], m == null ? col : m[1], extend);
    }

    private void moveLead(int row, int col, boolean extend) {
        int[] to = landing(row, Math.max(0, col));
        row = to[0];
        col = to[1];
        int old = lead;
        if (extend && anchor >= 0) {
            selectedAll = false;
            selection.set(anchor, row);
            lead = row;
        } else {
            choose(row, false, false);
        }
        leadColumn = Math.max(0, col);
        if (!extend) {
            anchorColumn = leadColumn;
        }
        scrollToCell(row, leadColumn);
        repaint();
        selectionListeners.fireSelectionEvent(old, lead);
    }

    private boolean multiRow() {
        return selectionMode == SelectionMode.MULTIPLE_ROWS || selectionMode == SelectionMode.CELL_RANGE;
    }

    /// The visible columns of the selected rectangle in `SelectionMode.CELL_RANGE`; in any
    /// other mode, the column of the cell the keyboard is on.
    ///
    /// #### Returns
    ///
    /// the first and last visible column index, or null when no cell is selected
    public int[] getSelectedColumnRange() {
        if (lead < 0 || leadColumn < 0) {
            return null;
        }
        if (selectionMode != SelectionMode.CELL_RANGE) {
            return new int[] {leadColumn, leadColumn};
        }
        int from = Math.min(anchorColumn, leadColumn);
        int to = Math.max(anchorColumn, leadColumn);
        if (vis.length > 0) {
            // columns may have been hidden since they were selected
            to = Math.min(to, vis.length - 1);
            from = Math.min(from, to);
        }
        return new int[] {from, to};
    }

    /// Selects a rectangle of cells, the keyboard on the `row2`, `column2` corner. Outside
    /// `SelectionMode.CELL_RANGE` only the rows are selected, and the corner's column is the
    /// keyboard's.
    ///
    /// #### Parameters
    ///
    /// - `row1`: the view row the selection starts from
    /// - `column1`: the visible column it starts from
    /// - `row2`: the view row it stretches to
    /// - `column2`: the visible column it stretches to
    public void selectCells(int row1, int column1, int row2, int column2) {
        // the visible columns are worked out with the layout, which may not have run yet
        refreshLayout();
        int n = rows.size();
        if (n == 0 || vis.length == 0) {
            return;
        }
        row1 = Math.max(0, Math.min(n - 1, row1));
        row2 = Math.max(0, Math.min(n - 1, row2));
        column1 = Math.max(0, Math.min(vis.length - 1, column1));
        column2 = Math.max(0, Math.min(vis.length - 1, column2));
        int old = lead;
        selectedAll = false;
        if (multiRow()) {
            selection.set(row1, row2);
        } else if (selectionMode != SelectionMode.NONE) {
            selection.set(row2, row2);
        }
        anchor = row1;
        anchorColumn = column1;
        lead = row2;
        leadColumn = column2;
        scrollToCell(row2, column2);
        repaint();
        selectionListeners.fireSelectionEvent(old, lead);
    }

    // ------------------------------------------------------------ editing

    /// Whether a cell is being edited.
    @Override
    public boolean isEditing() {
        return editor != null;
    }

    /// The view row being edited, or -1.
    public int getEditingRow() {
        return editor == null ? -1 : editRow;
    }

    /// The column being edited, or null.
    public GridColumn getEditingColumn() {
        return editor == null ? null : editColumn;
    }

    /// Edits a cell, when it may be edited. `column` is an index among the
    /// visible columns. A boolean is toggled at once; anything else gets its
    /// column's editor over the cell.
    ///
    /// #### Returns
    ///
    /// true when the cell is being edited, or was toggled
    public boolean editCellAt(int row, int column) {
        refreshLayout();
        if (!isCellEditable(row, column)) {
            return false;
        }
        commitEdit();
        GridColumn c = vis[column];
        if (c.resolveKind(rows.value(row, c.getModelColumn())) == GridColumn.Kind.BOOLEAN) {
            toggleBoolean(row, c);
            return true;
        }
        TopLevelContainer top = getTopLevelContainer();
        if (top == null) {
            return false;
        }
        scrollToCell(row, column);
        stopFling();
        fillCell(row, c, zselected("DataGridRow"));
        GridCellEditor source = c.getEditor() != null ? c.getEditor() : defaultEditor;
        Component cmp = source.createEditor(this, cell);
        if (cmp == null) {
            return false;
        }
        editRow = row;
        editColumn = c;
        editKey = rows.key(row);
        editorSource = source;
        editor = cmp;
        if (zoom != 1f) {
            zoomEditor(cmp);
        }
        leadColumn = column;
        takeTabOf(cmp, column);
        final int col = column;
        final Component ed = cmp;
        Container layer = top.getFormLayeredPane(DataGrid.class, true);
        editorHolder = new EditorLayer(new Layout() {
            @Override
            public void layoutContainer(Container parent) {
                int[] b = new int[4];
                getCellBounds(editRow, col, b);
                ed.setX(getAbsoluteX() + b[0] - parent.getAbsoluteX());
                ed.setY(getAbsoluteY() + b[1] - parent.getAbsoluteY());
                ed.setWidth(b[2]);
                ed.setHeight(b[3]);
            }

            @Override
            public Dimension getPreferredSize(Container parent) {
                // as big as the pane it is in: a container paints its children clipped to
                // itself, and the pane lays this out at its preferred size, so at 0 by 0 an
                // editor that Codename One paints was never seen
                Container pane = parent.getParent();
                return pane == null ? new Dimension(0, 0) : new Dimension(pane.getWidth(), pane.getHeight());
            }
        }, ed);
        editorHolder.add(cmp);
        layer.add(editorHolder);
        layer.revalidate();
        repaint();
        if (cmp.isEditable()) {
            cmp.startEditingAsync();
        } else {
            cmp.requestFocus();
        }
        return true;
    }

    /// Ends the edit, writing the editor's value to the model.
    public void commitEdit() {
        if (editor == null || committing) {
            return;
        }
        committing = true;
        try {
            int row = rows.find(editKey);
            if (row >= 0) {
                fillCell(row, editColumn, zstyle("DataGridRow"));
                Object v = editorSource.getEditorValue(editor, cell);
                Object before = cell.getValue();
                if (v == null ? before != null : !v.equals(before)) {
                    rows.setValue(row, editColumn.getModelColumn(), v);
                }
            }
        } finally {
            closeEditor();
            committing = false;
        }
    }

    /// Ends the edit without changing the model, and any drag in progress.
    @Override
    public final void cancelEdit() {
        super.cancelEdit();
        if (editor != null && !committing) {
            committing = true;
            try {
                closeEditor();
            } finally {
                committing = false;
            }
        }
    }

    private void closeEditor() {
        Component ed = editor;
        Container holder = editorHolder;
        typedAhead = null;
        // a key still down was typed into the edit that ended; its release opens nothing
        typedKeysDownCount = 0;
        editor = null;
        editorHolder = null;
        editorSource = null;
        editKey = null;
        editRow = -1;
        editColumn = null;
        if (ed != null && ed.isEditing()) {
            ed.stopEditing(null);
        }
        if (holder != null) {
            Container layer = holder.getParent();
            holder.remove();
            if (layer != null) {
                layer.revalidate();
            }
        }
        if (isInitialized()) {
            requestFocus();
        }
        repaint();
    }

    // The layer the editor is laid in. It covers the form, so only the
    // editor itself takes the pointer: a tap anywhere else reaches what is
    // under it.
    private static final class EditorLayer extends Container {
        private final Component editor;

        EditorLayer(Layout layout, Component editor) {
            super(layout);
            this.editor = editor;
        }

        @Override
        public boolean contains(int x, int y) {
            return editor.contains(x, y);
        }
    }
}
