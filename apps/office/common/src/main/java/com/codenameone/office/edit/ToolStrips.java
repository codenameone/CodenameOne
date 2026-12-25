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

import com.codenameone.office.commands.CommandBar;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import com.codename1.art.ArtEditor;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.SlideView;
import com.codename1.spreadsheet.Sheet;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.table.DataGrid;
import com.codename1.wordprocessing.DocumentView;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.Shell;
import java.util.ArrayList;
import java.util.List;

/// The row of tools over each editor, and the text of its status bar.
public final class ToolStrips {
    private final List<Runnable> refreshers = new ArrayList<Runnable>();
    private final PartEditor editor;
    private Runnable statusChanged;

    private CommandSet commands;
    private DocQuickBars quickBars;

    /// The tools of an editor.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the editor
    public ToolStrips(PartEditor editor) {
        this.editor = editor;
    }

    /// Runs when what the status bar shows may have changed.
    ///
    /// #### Parameters
    ///
    /// - `r`: what to run
    public void setStatusChanged(Runnable r) {
        statusChanged = r;
    }

    /// Brings every tool's on/off state up to date with the caret or selection.
    public void refresh() {
        for (Runnable r : refreshers) {
            r.run();
        }
        if (statusChanged != null) {
            statusChanged.run();
        }
    }
    // comments: one store over the editor's own model, the same commands in every editor
    private void comments(CommandSet set) {
        com.codenameone.office.ui.CommentCommands.register(set, CommentStores.of(editor),
                () -> editor.getComponent().getComponentForm());
    }


    /// Builds the tools.
    ///
    /// #### Parameters
    ///
    /// - `undo`: undoes the last step
    /// - `redo`: redoes it
    /// - `insert`: inserts an embedded part of a kind
    ///
    /// #### Returns
    ///
    /// the tools, left to right
    public List<Component> build(Runnable undo, Runnable redo, InsertHandler insert) {
        List<Component> out = new ArrayList<Component>();
        if (editor instanceof PartEditors.DrawingEditor) {
            // the drawing editor carries its own tool bar; this row adds the ribbon tabs and
            // registers the commands the menus, command search, macros and MCP tools run
            out.add(drawingBar(((PartEditors.DrawingEditor) editor).getEditor(), undo, redo));
            return out;
        }
        out.add(Shell.tool(FontImage.MATERIAL_UNDO, "Undo", e -> undo.run()));
        out.add(Shell.tool(FontImage.MATERIAL_REDO, "Redo", e -> redo.run()));
        out.add(Shell.divider());
        if (editor instanceof PartEditors.DocEditor) {
            out.clear();
            out.add(documentToolbar((PartEditors.DocEditor) editor, undo, redo, insert));
            return out;
        } else if (editor instanceof PartEditors.SheetEditor) {
            out.clear();
            out.add(sheetBar((PartEditors.SheetEditor) editor, undo, redo, insert));
            return out;
        } else if (editor instanceof PartEditors.DeckEditor) {
            out.clear();
            out.add(deckBar((PartEditors.DeckEditor) editor, undo, redo, insert));
            return out;
        }
        return out;
    }

    /// The floating format bar and the slash menu of a document, or null for the other editors.
    ///
    /// #### Returns
    ///
    /// the bars
    public DocQuickBars getQuickBars() {
        return quickBars;
    }

    /// The commands of the editor, once [#build(Runnable, Runnable, InsertHandler)] made them:
    /// what the command bar, the menus, the command search and the MCP tools run. Null for an
    /// editor that has none.
    ///
    /// #### Returns
    ///
    /// the commands
    public CommandSet getCommands() {
        return commands;
    }

    /// The tools a document keeps on its one row; null starts a group. Everything else is in
    /// the Insert menu, the side panel or the command search.
    static final String[] DOC_ESSENTIALS = {
        "para.style", null, "format.font", "format.size", null,
        "format.bold", "format.italic", "format.underline", "format.color", "format.highlight", null,
        "para.bullets", "para.numbering", "para.alignLeft", "para.alignCenter",
        "para.alignRight", "para.justify", "para.rightToLeft", null,
        "insert.link", com.codenameone.office.ui.CommentCommands.INSERT};

    private Component documentToolbar(final PartEditors.DocEditor doc, final Runnable undo, final Runnable redo,
            InsertHandler insert) {
        final DocumentView view = doc.getView();
        final CommandSet set = new CommandSet();
        List<OfficeCommand> lead =
                new ArrayList<OfficeCommand>();
        OfficeCommand undoCmd = set.add(new OfficeCommand("edit.undo", "Home", "Undo", "Undo",
                FontImage.MATERIAL_UNDO, a -> undo.run()).hide()
                .enabledWhen(() -> view.getModel().canUndo(), "There is nothing to undo"));
        OfficeCommand redoCmd = set.add(new OfficeCommand("edit.redo", "Home", "Undo", "Redo",
                FontImage.MATERIAL_REDO, a -> redo.run()).hide()
                .enabledWhen(() -> view.getModel().canRedo(), "There is nothing to redo"));
        if (undoOnBar()) {
            lead.add(undoCmd);
            lead.add(redoCmd);
        }
        set.addRepeat();
        new DocHome(view, doc.getProfile()).register(set);
        new DocCaret(view).register(set);
        new DocNavigate(view).register(set);
        DocTabs tabs = new DocTabs(view, doc.getProfile(), insert);
        tabs.register(set);
        comments(set);
        tabs.gateComments(set);
        new DocParagraphs(view, doc.getProfile()).register(set);
        new DocOutline(view).register(set);
        new DocPictures(view).register(set);
        new DocPictureLook(new DocPictures(view)).register(set);
        new DocPictureTools(view, new DocPictures(view)).register(set);
        AutoCorrect.register(set, view);
        new DocShapes(view).register(set);
        final MarkupPane pane = doc.getPane();
        if (pane != null) {
            char[] icons = {FontImage.MATERIAL_ARTICLE, FontImage.MATERIAL_VERTICAL_SPLIT, FontImage.MATERIAL_CODE};
            String[] ids = {"view.markupPage", "view.markupSplit", "view.markupSource"};
            String[] labels = {"Page", "Side by side", "Source"};
            final MarkupPane.Mode[] modes = MarkupPane.Mode.values();
            for (int i = 0; i < modes.length; i++) {
                final MarkupPane.Mode m = modes[i];
                // In the lead strip too, which every tab shows: on the View tab alone a
                // Markdown file opened on Home had no visible way to reach its source.
                lead.add(set.add(new OfficeCommand(ids[i], "View", "Markup", labels[i],
                        icons[i], a -> pane.setMode(m)).on(() -> pane.getMode() == m)));
            }
        }
        DocInspector inspector = DocInspector.register(set, view);
        commands = set;
        CommandBar bar = new CommandBar(set, lead, VIEW_ENTRIES, DOC_ESSENTIALS, inspector.getCommandIds(),
                java.util.Arrays.asList("Insert"),
                java.util.Arrays.asList("Layout", "References", "Mailings", "Review", "View", "Home"));
        // Pages' Format and Document sidebars, docked at the right of the page as in every editor
        bar.dock(inspector.getDock());
        inspector.restore();
        new DocViewModes(view, bar).register(set);
        refreshers.add(bar::refresh);
        quickBars = DocQuickBars.install(view, set, bar);
        view.addCaretListener(e -> refresh());
        view.getModel().addDocumentListener((m, before, after) -> refresh());
        return bar;
    }

    private static List<OfficeCommand> undoRedo(CommandSet set, final Runnable undo, final Runnable redo,
            OfficeCommand.Check canUndo, OfficeCommand.Check canRedo) {
        List<OfficeCommand> lead = new ArrayList<OfficeCommand>();
        lead.add(set.add(new OfficeCommand("edit.undo", "Home", "Undo", "Undo", FontImage.MATERIAL_UNDO,
                a -> undo.run()).hide().enabledWhen(canUndo, "There is nothing to undo")));
        lead.add(set.add(new OfficeCommand("edit.redo", "Home", "Undo", "Redo", FontImage.MATERIAL_REDO,
                a -> redo.run()).hide().enabledWhen(canRedo, "There is nothing to redo")));
        set.addRepeat();
        return lead;
    }

    private static void embedCommands(CommandSet set, final InsertHandler insert, PartKind self) {
        for (final PartKind k : PartKind.values()) {
            if (k == self) {
                continue;
            }
            set.add(new OfficeCommand("insert.part." + k.name(), "Insert", "Live part",
                    "Live " + k.getLabel(), FontImage.MATERIAL_ADD_BOX, a -> insert.insert(k)));
        }
    }

    private static final String[] SHEET_ESSENTIALS = {
        "cell.bold", "cell.fill", null, "cell.currency", "cell.percent", "cell.number", "cell.format", null,
        "cell.autoSum", null,
        "row.insertAbove", "column.insertLeft"};

    private Component sheetBar(final PartEditors.SheetEditor se, Runnable undo, Runnable redo,
            InsertHandler insert) {
        final DataGrid grid = se.getGrid();
        final Sheet sheet = se.getWorkbook().getSheet(0);
        final CommandSet set = new CommandSet();
        final com.codename1.spreadsheet.WorkbookHistory h = se.getWorkbook().getHistory();
        List<OfficeCommand> lead = undoRedo(set, undo, redo, h::canUndo, h::canRedo);
        OfficeCommand.Check cell = () -> grid.getSelectedRow() >= 0 && grid.getSelectedColumn() >= 0;
        String noCell = "Select a cell first";
        set.add(new OfficeCommand("cell.currency", "Format", "Number", "Currency", FontImage.MATERIAL_ATTACH_MONEY,
                a -> format(grid, "$#,##0.00")).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("cell.percent", "Format", "Number", "Percent", FontImage.MATERIAL_PERCENT,
                a -> format(grid, "0.00%")).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("cell.number", "Format", "Number", "Number", FontImage.MATERIAL_TAG,
                a -> format(grid, "#,##0.00")).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("cell.format", "Format", "Number", "Number format",
                FontImage.MATERIAL_ARROW_DROP_DOWN, a -> {
                    String[] labels = new String[NUMBER_FORMATS.length];
                    Runnable[] actions = new Runnable[labels.length];
                    for (int i = 0; i < labels.length; i++) {
                        final String code = NUMBER_FORMATS[i][1];
                        labels[i] = NUMBER_FORMATS[i][0];
                        actions[i] = () -> format(grid, code);
                    }
                    Ask.choose(grid, "Number format", labels, -1, actions);
                }).enabledWhen(cell, noCell));
        for (int i = 0; i < NUMBER_FORMATS.length; i++) {
            final String code = NUMBER_FORMATS[i][1];
            set.add(new OfficeCommand("cell.format." + i, "Format", "Number format", NUMBER_FORMATS[i][0],
                    FontImage.MATERIAL_TAG, a -> format(grid, code)).hide().enabledWhen(cell, noCell));
        }
        set.add(new OfficeCommand("cell.autoSum", "Format", "Formulas", "Sum the numbers above",
                FontImage.MATERIAL_FUNCTIONS, a -> autoSum(grid, SheetData.sheetOf(grid))).enabledWhen(cell, noCell));
        SheetFormat.register(set, grid);
        SheetValidation.register(set, grid);
        SheetData.register(set, grid);
        SheetEdit.register(set, grid);
        SheetClipboard.register(set, grid);
        SheetCharts.register(set, grid);
        SheetSparklines.register(set, grid);
        SheetTabs.register(set, se);
        SheetPivot.register(set, se);
        SheetVisibility.register(set, grid);
        set.add(new OfficeCommand("row.insertAbove", "Rows", "Rows", "Insert row above",
                FontImage.MATERIAL_TABLE_ROWS, a -> rows(grid, SheetData.sheetOf(grid), 0, true)).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("row.insertBelow", "Rows", "Rows", "Insert row below",
                FontImage.MATERIAL_TABLE_ROWS, a -> rows(grid, SheetData.sheetOf(grid), 1, true)).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("row.delete", "Rows", "Rows", "Delete row",
                FontImage.MATERIAL_DELETE_OUTLINE, a -> rows(grid, SheetData.sheetOf(grid), 0, false)).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("column.insertLeft", "Rows", "Columns", "Insert column left",
                FontImage.MATERIAL_VIEW_COLUMN, a -> columns(grid, SheetData.sheetOf(grid), 0, true)).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("column.insertRight", "Rows", "Columns", "Insert column right",
                FontImage.MATERIAL_VIEW_COLUMN, a -> columns(grid, SheetData.sheetOf(grid), 1, true)).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("column.delete", "Rows", "Columns", "Delete column",
                FontImage.MATERIAL_DELETE_OUTLINE, a -> columns(grid, SheetData.sheetOf(grid), 0, false)).enabledWhen(cell, noCell));
        // Like Excel, freezing is a view setting and is not undone.
        set.add(new OfficeCommand("view.freezeColumns", "View", "Freeze", "Freeze columns left of the cell",
                FontImage.MATERIAL_BORDER_LEFT, a -> freeze(grid, SheetData.sheetOf(grid),
                        SheetData.sheetOf(grid).getFrozenRows(), Math.max(1, grid.getSelectedColumn())))
                .on(() -> SheetData.sheetOf(grid).getFrozenColumns() > 0));
        set.add(new OfficeCommand("view.freezeRows", "View", "Freeze", "Freeze rows above the cell",
                FontImage.MATERIAL_BORDER_TOP, a -> freeze(grid, SheetData.sheetOf(grid),
                        Math.max(1, SheetData.selectedRow(grid)), SheetData.sheetOf(grid).getFrozenColumns()))
                .on(() -> SheetData.sheetOf(grid).getFrozenRows() > 0));
        set.add(new OfficeCommand("view.unfreeze", "View", "Freeze", "Unfreeze panes",
                FontImage.MATERIAL_GRID_OFF, a -> freeze(grid, SheetData.sheetOf(grid), 0, 0))
                .enabledWhen(() -> SheetData.sheetOf(grid).getFrozenColumns() > 0
                        || SheetData.sheetOf(grid).getFrozenRows() > 0, "Nothing is frozen"));
        ChartGrid.showFrozen(grid, sheet);
        // pictures and live parts float over the cells as charts do (ChartGrid draws them)
        if (grid instanceof ChartGrid) {
            SheetPictures.register(set, (ChartGrid) grid);
        }
        final SheetInspector inspector = SheetInspector.register(set, grid, se.getWorkbook());
        comments(set);
        embedCommands(set, insert, PartKind.SHEET);
        commands = set;
        CommandBar bar = new CommandBar(set, phoneOnly(lead), VIEW_ENTRIES, SHEET_ESSENTIALS,
                inspector.getCommandIds(),
                java.util.Arrays.asList("Insert"),
                java.util.Arrays.asList("Format", "Rows", "View"));
        // Numbers' Format, Organize and Sheet sidebars, docked at the right of the grid
        bar.dock(inspector.getDock());
        inspector.restore();
        refreshers.add(bar::refresh);
        refreshers.add(inspector::refresh);
        grid.addSelectionListener((was, now) -> refresh());
        return bar;
    }

    /// Inserts or deletes the selected cell's row; `offset` 1 inserts below it.
    static void rows(DataGrid grid, Sheet sheet, int offset, boolean insert) {
        int r = SheetData.selectedRow(grid);
        if (r < 0) {
            return;
        }
        if (insert) {
            sheet.insertRows(r + offset, 1);
        } else {
            sheet.removeRows(r, 1);
        }
        grid.repaint();
    }

    /// Inserts or deletes the selected cell's column; `offset` 1 inserts right of it.
    static void columns(DataGrid grid, Sheet sheet, int offset, boolean insert) {
        int c = grid.getSelectedColumn();
        if (c < 0) {
            return;
        }
        if (insert) {
            sheet.insertColumns(c + offset, 1);
        } else {
            sheet.removeColumns(c, 1);
        }
        grid.repaint();
    }

    private void freeze(DataGrid grid, Sheet sheet, int rows, int cols) {
        sheet.setFrozenPanes(rows, cols);
        ChartGrid.showFrozen(grid, sheet);
        refresh();
    }

    // Keynote's toolbar: View, Zoom and Add Slide at the start; Play and what goes on a slide
    // in the middle; Format, Animate and Document pinned at the end. Undo, Duplicate, Delete
    // and the stacking order live in the Edit, Slide and Arrange menus, the inspector's
    // Arrange tab and the command search.
    private static final String[] DECK_LEADING = {"menu:View", "pick:Zoom:view.zoomIn|view.zoomOut", null,
        "slide.new"};
    private static final String[] DECK_CENTRE = {"slide.present", null, "insert.table", "insert.chart",
        "insert.textBox", "pick:Shape:insert.rect|insert.ellipse|insert.triangle|insert.line|insert.arrow",
        "pick:Media:insert.image|insert.video"};
    private static final String[] DECK_TRAILING = {"view.format", "view.animate", "view.document"};
    // Pages and Numbers start their bars with View and Zoom too
    private static final String[] VIEW_ENTRIES = {"menu:View", "pick:Zoom:view.zoomIn|view.zoomOut"};

    // undo and redo are tools on a phone, and in a desktop browser, neither of which has a
    // menu bar: in a browser they were two menus deep in the side menu. Where a menu bar
    // shows, its Edit menu, the keyboard and the command search have them.
    private static List<OfficeCommand> phoneOnly(List<OfficeCommand> lead) {
        return undoOnBar() ? lead : new ArrayList<OfficeCommand>();
    }

    private static boolean undoOnBar() {
        return com.codenameone.office.ui.HomeScreen.isNarrow() || !com.codenameone.office.ui.AppMenus.hasMenuBar();
    }

    private Component deckBar(final PartEditors.DeckEditor deck, Runnable undo, Runnable redo, InsertHandler insert) {
        final SlideView view = deck.getView();
        final PresentationModel model = deck.getModel();
        final CommandSet set = new CommandSet();
        List<OfficeCommand> lead = undoRedo(set, undo, redo, model::canUndo, model::canRedo);
        set.add(new OfficeCommand("slide.new", "Slides", "Slides", "New slide", FontImage.MATERIAL_ADD_TO_PHOTOS,
                a -> addSlide(view, model)));
        set.add(new OfficeCommand("slide.duplicate", "Slides", "Slides", "Duplicate slide",
                FontImage.MATERIAL_CONTENT_COPY, a -> {
                    model.duplicateSlide(view.getSlideIndex());
                    view.setSlideIndex(view.getSlideIndex() + 1);
                }));
        set.add(new OfficeCommand("slide.delete", "Slides", "Slides", "Delete slide",
                FontImage.MATERIAL_DELETE_OUTLINE, a -> deleteSlide(view, model))
                .enabledWhen(() -> model.getSlideCount() > 1, "A presentation keeps at least one slide"));
        set.add(new OfficeCommand("insert.textBox", "Insert", "Text", "Text box", FontImage.MATERIAL_TEXT_FIELDS,
                a -> view.addTextBox()));
        set.add(new OfficeCommand("insert.rect", "Insert", "Shapes", "Rectangle", FontImage.MATERIAL_CROP_SQUARE,
                a -> view.addShape("rect")));
        set.add(new OfficeCommand("insert.ellipse", "Insert", "Shapes", "Ellipse",
                FontImage.MATERIAL_RADIO_BUTTON_UNCHECKED, a -> view.addShape("ellipse")));
        set.add(new OfficeCommand("insert.triangle", "Insert", "Shapes", "Triangle",
                FontImage.MATERIAL_CHANGE_HISTORY, a -> view.addShape("triangle")));
        set.add(new OfficeCommand("arrange.front", "Arrange", "Order", "Bring to front",
                FontImage.MATERIAL_FLIP_TO_FRONT, a -> view.bringToFront()));
        set.add(new OfficeCommand("arrange.back", "Arrange", "Order", "Send to back",
                FontImage.MATERIAL_FLIP_TO_BACK, a -> view.sendToBack()));
        set.add(new OfficeCommand("slide.present", "Slides", "Show", "Present", FontImage.MATERIAL_PLAY_ARROW,
                a -> present(model, view.getSlideIndex())));
        DeckInspector inspector = DeckInspector.register(set, view, model);
        DeckCommands.register(set, view, model, inspector);
        DeckLayouts.register(set, view, model);
        DeckInserts.register(set, view, model);
        DeckSlides.register(set, view, model);
        comments(set);
        embedCommands(set, insert, PartKind.DECK);
        commands = set;
        CommandBar bar = new CommandBar(set, phoneOnly(lead), DECK_LEADING, DECK_CENTRE, DECK_TRAILING,
                new ArrayList<String>(),
                java.util.Arrays.asList("Slides", "Arrange"));
        // Keynote's Format, Animate and Document sidebars, docked at the right of the slide
        bar.dock(inspector.getDock());
        inspector.restore();
        refreshers.add(bar::refresh);
        view.addSelectionListener(e -> refresh());
        model.addPresentationListener((m, before, after) -> refresh());
        return bar;
    }

    /// Inserts an embedded part.
    public interface InsertHandler {
        /// Inserts a part of a kind at the caret.
        ///
        /// #### Parameters
        ///
        /// - `kind`: the kind
        void insert(PartKind kind);
    }

    /// Number formats offered for cells: label, format code.
    private static final String[][] NUMBER_FORMATS = {{"Automatic", null}, {"Number", "#,##0.00"},
        {"Percent", "0.00%"}, {"Currency", "$#,##0.00"}, {"Date", "d mmm yyyy"}, {"Plain text", "@"}};

    /// The number formats offered, as pairs of label and pattern (null for automatic).
    ///
    /// #### Returns
    ///
    /// a copy
    public static String[][] numberFormats() {
        String[][] out = new String[NUMBER_FORMATS.length][];
        for (int i = 0; i < out.length; i++) {
            out[i] = new String[] {NUMBER_FORMATS[i][0], NUMBER_FORMATS[i][1]};
        }
        return out;
    }

    /// Gives the selected cell a number format.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid
    /// - `code`: the format code, null for none
    public static void format(DataGrid grid, String code) {
        int[] sel = SheetData.selection(grid);
        if (sel.length < 4 || !(grid.getTableModel() instanceof Sheet)) {
            return;
        }
        Sheet sheet = (Sheet) grid.getTableModel();
        // every cell of the range, as one step to undo
        sheet.getWorkbook().getHistory().beginGroup();
        try {
            for (int r = sel[0]; r <= sel[2]; r++) {
                for (int c = sel[1]; c <= sel[3]; c++) {
                    sheet.setCellFormat(r, c, code);
                }
            }
        } finally {
            sheet.getWorkbook().getHistory().endGroup();
        }
        grid.repaint();
    }

    /// Puts a sum of the numbers above the selected cell into it.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid
    /// - `sheet`: its sheet
    public static void autoSum(DataGrid grid, Sheet sheet) {
        int r = SheetData.selectedRow(grid);
        int c = grid.getSelectedColumn();
        if (r < 1 || c < 0) {
            return;
        }
        int top = r;
        while (top > 0 && sheet.getCellValue(top - 1, c) instanceof Number) {
            top--;
        }
        if (top == r) {
            Ask.tell("Sum", "There are no numbers above this cell to add up.");
            return;
        }
        String col = column(c);
        sheet.setCellFormula(r, c, "=SUM(" + col + (top + 1) + ":" + col + r + ")");
        grid.repaint();
    }

    private static String column(int c) {
        StringBuilder sb = new StringBuilder();
        int n = c + 1;
        while (n > 0) {
            int d = (n - 1) % 26;
            sb.insert(0, (char) ('A' + d));
            n = (n - 1) / 26;
        }
        return sb.toString();
    }

    /// Adds a slide after the current one and shows it.
    ///
    /// #### Parameters
    ///
    /// - `view`: the deck's view
    /// - `model`: the deck
    public static void addSlide(SlideView view, PresentationModel model) {
        int at = model.getSlideCount() == 0 ? 0 : view.getSlideIndex() + 1;
        model.addSlide(at);
        view.setSlideIndex(at);
    }

    /// Deletes the current slide, keeping at least one.
    ///
    /// #### Parameters
    ///
    /// - `view`: the deck's view
    /// - `model`: the deck
    public static void deleteSlide(SlideView view, PresentationModel model) {
        if (model.getSlideCount() <= 1) {
            Ask.tell("Delete slide", "A presentation keeps at least one slide.");
            return;
        }
        int at = view.getSlideIndex();
        model.removeSlide(at);
        view.setSlideIndex(Math.min(at, model.getSlideCount() - 1));
    }

    /// Plays the deck full screen; Escape or the back command returns to the editor.
    ///
    /// #### Parameters
    ///
    /// - `model`: the deck
    static void present(PresentationModel model) {
        present(model, 0);
    }

    /// Plays the deck full screen from a slide, with the presenter view on a second display
    /// (see `Presenting`); Escape or the control bar's Exit returns to the editor.
    ///
    /// #### Parameters
    ///
    /// - `model`: the deck
    /// - `from`: the slide to start from
    public static void present(PresentationModel model, int from) {
        Presenting.start(model, from);
    }

    private static final String[] DRAW_LEADING = {"menu:" + DrawingCommands.VIEW,
        "pick:Zoom:art.zoomIn|art.zoomOut"};
    private static final String[] DRAWING_ESSENTIALS = {
        "art.select", "art.brush", "art.rectangle", "art.ellipse", "art.line", "art.pen", "art.text", "art.insertImage", null,
        "art.fillColor", "art.strokeColor", null, "art.front", "art.back"};

    private Component drawingBar(final ArtEditor art, Runnable undo, Runnable redo) {
        final com.codename1.art.ArtModel model = art.getModel();
        final CommandSet set = new CommandSet();
        List<OfficeCommand> lead = undoRedo(set, undo, redo, model::canUndo, model::canRedo);
        new DrawingCommands(art).register(set);
        DrawInspector inspector = DrawInspector.register(set, art);
        comments(set);
        commands = set;
        CommandBar bar = new CommandBar(set, phoneOnly(lead), DRAW_LEADING, DRAWING_ESSENTIALS,
                new String[] {"art.panels", "view.format"}, java.util.Arrays.asList(DrawingCommands.DRAW),
                java.util.Arrays.asList(DrawingCommands.HOME, DrawingCommands.FORMAT, DrawingCommands.ARRANGE,
                        DrawingCommands.LAYERS, DrawingCommands.VIEW));
        // Keynote's Format sidebar, docked at the right of the canvas
        bar.dock(inspector.getDock());
        inspector.restore();
        refreshers.add(bar::refresh);
        model.addArtListener((m, contentChanged) -> refresh());
        return bar;
    }

    /// What the status bar says about the editor's content.
    ///
    /// #### Returns
    ///
    /// the text
    public String status() {
        if (editor instanceof PartEditors.DocEditor) {
            PartEditors.DocEditor d = (PartEditors.DocEditor) editor;
            int pages = Math.max(1, d.getView().getLayout().getPageCount());
            int words = DocFormat.words(d.getModel());
            return pages + (pages == 1 ? " page" : " pages") + "  \u00b7  " + words
                    + (words == 1 ? " word" : " words");
        }
        if (editor instanceof PartEditors.DeckEditor) {
            PartEditors.DeckEditor d = (PartEditors.DeckEditor) editor;
            return "Slide " + (d.getView().getSlideIndex() + 1) + " of " + d.getModel().getSlideCount();
        }
        if (editor instanceof PartEditors.SheetEditor) {
            DataGrid g = ((PartEditors.SheetEditor) editor).getGrid();
            int r = SheetData.selectedRow(g);
            int c = g.getSelectedColumn();
            if (r >= 0 && c >= 0) {
                return column(c) + (r + 1);
            }
            // the sheet shown, by its own name: "Sheet1" was printed under a tab named Budget
            Sheet shown = g instanceof ChartGrid ? ((ChartGrid) g).getSheet() : null;
            return shown != null ? shown.getName() : "Sheet1";
        }
        return "Drawing";
    }

    static Container strip(List<Component> tools) {
        Container c = new Container(BoxLayout.xCenter());
        for (Component t : tools) {
            c.add(t);
        }
        return c;
    }
}
