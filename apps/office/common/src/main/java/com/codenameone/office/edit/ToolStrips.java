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

import com.codename1.art.ArtEditor;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.SlideShow;
import com.codename1.presentation.SlideView;
import com.codename1.spreadsheet.Sheet;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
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

    private com.codenameone.office.commands.CommandSet commands;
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
            // the drawing editor carries its own tool bar, undo, redo and layers included;
            // a second row repeating them was noise
            return out;
        }
        out.add(Shell.tool(FontImage.MATERIAL_UNDO, "Undo", e -> undo.run()));
        out.add(Shell.tool(FontImage.MATERIAL_REDO, "Redo", e -> redo.run()));
        out.add(Shell.divider());
        if (editor instanceof PartEditors.DocEditor) {
            out.clear();
            out.add(documentRibbon((PartEditors.DocEditor) editor, undo, redo, insert));
            return out;
        } else if (editor instanceof PartEditors.SheetEditor) {
            PartEditors.SheetEditor se = (PartEditors.SheetEditor) editor;
            sheet(out, se.getGrid(), se.getWorkbook().getSheet(0));
        } else if (editor instanceof PartEditors.DeckEditor) {
            deck(out, (PartEditors.DeckEditor) editor, insert);
        } else if (editor instanceof PartEditors.DrawingEditor) {
            drawing(out, ((PartEditors.DrawingEditor) editor).getEditor());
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
    public com.codenameone.office.commands.CommandSet getCommands() {
        return commands;
    }

    /// The tools a document keeps on its one row; null starts a group. Everything else is in
    /// the Insert menu, the side panel or the command search.
    private static final String[] DOC_ESSENTIALS = {
        "para.style", null, "format.font", "format.size", null,
        "format.bold", "format.italic", "format.underline", "format.color", "format.highlight", null,
        "para.bullets", "para.numbering", "para.alignLeft", "para.alignCenter", null,
        "insert.link", "review.newComment"};

    private Component documentRibbon(final PartEditors.DocEditor doc, final Runnable undo, final Runnable redo,
            InsertHandler insert) {
        final DocumentView view = doc.getView();
        final com.codenameone.office.commands.CommandSet set = new com.codenameone.office.commands.CommandSet();
        List<com.codenameone.office.commands.OfficeCommand> lead =
                new ArrayList<com.codenameone.office.commands.OfficeCommand>();
        lead.add(set.add(new com.codenameone.office.commands.OfficeCommand("edit.undo", "Home", "Undo", "Undo",
                FontImage.MATERIAL_UNDO, a -> undo.run()).hide()
                .enabledWhen(() -> view.getModel().canUndo(), "There is nothing to undo")));
        lead.add(set.add(new com.codenameone.office.commands.OfficeCommand("edit.redo", "Home", "Undo", "Redo",
                FontImage.MATERIAL_REDO, a -> redo.run()).hide()
                .enabledWhen(() -> view.getModel().canRedo(), "There is nothing to redo")));
        new DocHome(view, doc.getProfile()).register(set);
        new DocTabs(view, doc.getProfile(), insert).register(set);
        final MarkupPane pane = doc.getPane();
        if (pane != null) {
            char[] icons = {FontImage.MATERIAL_ARTICLE, FontImage.MATERIAL_VERTICAL_SPLIT, FontImage.MATERIAL_CODE};
            String[] ids = {"view.markupPage", "view.markupSplit", "view.markupSource"};
            String[] labels = {"Page", "Side by side", "Source"};
            final MarkupPane.Mode[] modes = MarkupPane.Mode.values();
            for (int i = 0; i < modes.length; i++) {
                final MarkupPane.Mode m = modes[i];
                set.add(new com.codenameone.office.commands.OfficeCommand(ids[i], "View", "Markup", labels[i],
                        icons[i], a -> pane.setMode(m)).on(() -> pane.getMode() == m));
            }
        }
        commands = set;
        com.codenameone.office.commands.CommandBar ribbon = new com.codenameone.office.commands.CommandBar(set, lead,
                DOC_ESSENTIALS, java.util.Arrays.asList("Insert"),
                java.util.Arrays.asList("Layout", "References", "Review", "View", "Home"));
        refreshers.add(ribbon::refresh);
        quickBars = DocQuickBars.install(view, set, ribbon);
        view.addCaretListener(e -> refresh());
        view.getModel().addDocumentListener((m, before, after) -> refresh());
        return ribbon;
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

    /// Asks for a comment on the selection and adds it.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    public static void comment(DocumentView view) {
        if (view.getSelection() == null) {
            Ask.tell("Comment", "Select the text to comment on first.");
            return;
        }
        String text = Ask.value("Comment", "Add a comment", "");
        if (text != null) {
            view.commentSelection(text);
        }
    }


    private static void embeds(List<Component> out, final InsertHandler insert) {
        final Button add = new Button("Insert", "ToolLabel");
        add.setMaterialIcon(FontImage.MATERIAL_ADD_BOX, 3.4f);
        add.setFocusable(false);
        add.setTooltip("Insert a live spreadsheet, slide or drawing");
        add.addActionListener(e -> {
            final PartKind[] kinds = PartKind.values();
            String[] labels = new String[kinds.length];
            Runnable[] actions = new Runnable[kinds.length];
            for (int i = 0; i < kinds.length; i++) {
                final PartKind k = kinds[i];
                labels[i] = k.getLabel();
                actions[i] = () -> insert.insert(k);
            }
            Shell.popup(add, labels, -1, actions);
        });
        out.add(add);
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

    private void sheet(List<Component> out, final DataGrid grid, final Sheet sheet) {
        out.add(Shell.tool(FontImage.MATERIAL_ATTACH_MONEY, "Currency", e -> format(grid, "$#,##0.00")));
        out.add(Shell.tool(FontImage.MATERIAL_PERCENT, "Percent", e -> format(grid, "0.00%")));
        out.add(Shell.tool(FontImage.MATERIAL_TAG, "Number", e -> format(grid, "#,##0.00")));
        final Button more = new Button("Format", "ToolLabel");
        more.setMaterialIcon(FontImage.MATERIAL_ARROW_DROP_DOWN, 3.4f);
        more.setTextPosition(Component.LEFT);
        more.setFocusable(false);
        more.addActionListener(e -> {
            String[] labels = new String[NUMBER_FORMATS.length];
            Runnable[] actions = new Runnable[labels.length];
            for (int i = 0; i < labels.length; i++) {
                final String code = NUMBER_FORMATS[i][1];
                labels[i] = NUMBER_FORMATS[i][0];
                actions[i] = () -> format(grid, code);
            }
            Shell.popup(more, labels, -1, actions);
        });
        out.add(more);
        out.add(Shell.divider());
        out.add(Shell.tool(FontImage.MATERIAL_FUNCTIONS, "Sum the numbers above", e -> autoSum(grid, sheet)));
        grid.addSelectionListener((was, now) -> refresh());
    }

    /// Gives the selected cell a number format.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid
    /// - `code`: the format code, null for none
    public static void format(DataGrid grid, String code) {
        int r = grid.getSelectedRow();
        int c = grid.getSelectedColumn();
        if (r < 0 || c < 0 || !(grid.getTableModel() instanceof Sheet)) {
            return;
        }
        ((Sheet) grid.getTableModel()).setCellFormat(r, c, code);
        grid.repaint();
    }

    /// Puts a sum of the numbers above the selected cell into it.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid
    /// - `sheet`: its sheet
    public static void autoSum(DataGrid grid, Sheet sheet) {
        int r = grid.getSelectedRow();
        int c = grid.getSelectedColumn();
        if (r < 1 || c < 0) {
            return;
        }
        int top = r;
        while (top > 0 && sheet.getValueAt(top - 1, c) instanceof Number) {
            top--;
        }
        if (top == r) {
            Ask.tell("Sum", "There are no numbers above this cell to add up.");
            return;
        }
        String col = column(c);
        sheet.setValueAt(r, c, "=SUM(" + col + (top + 1) + ":" + col + r + ")");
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

    private void deck(List<Component> out, final PartEditors.DeckEditor deck, InsertHandler insert) {
        final SlideView view = deck.getView();
        final PresentationModel model = deck.getModel();
        out.add(Shell.tool(FontImage.MATERIAL_ADD_TO_PHOTOS, "New slide", e -> addSlide(view, model)));
        out.add(Shell.tool(FontImage.MATERIAL_CONTENT_COPY, "Duplicate slide", e -> {
            model.duplicateSlide(view.getSlideIndex());
            view.setSlideIndex(view.getSlideIndex() + 1);
        }));
        out.add(Shell.tool(FontImage.MATERIAL_DELETE_OUTLINE, "Delete slide", e -> deleteSlide(view, model)));
        out.add(Shell.divider());
        out.add(Shell.tool(FontImage.MATERIAL_TEXT_FIELDS, "Text box", e -> view.addTextBox()));
        out.add(Shell.tool(FontImage.MATERIAL_CROP_SQUARE, "Rectangle", e -> view.addShape("rect")));
        out.add(Shell.tool(FontImage.MATERIAL_RADIO_BUTTON_UNCHECKED, "Ellipse", e -> view.addShape("ellipse")));
        out.add(Shell.tool(FontImage.MATERIAL_CHANGE_HISTORY, "Triangle", e -> view.addShape("triangle")));
        out.add(Shell.divider());
        out.add(Shell.tool(FontImage.MATERIAL_FLIP_TO_FRONT, "Bring to front", e -> view.bringToFront()));
        out.add(Shell.tool(FontImage.MATERIAL_FLIP_TO_BACK, "Send to back", e -> view.sendToBack()));
        embeds(out, insert);
        out.add(Shell.divider());
        Button play = new Button("Present", "ToolLabel");
        play.setMaterialIcon(FontImage.MATERIAL_PLAY_ARROW, 3.4f);
        play.setFocusable(false);
        play.addActionListener(e -> present(model));
        out.add(play);
        view.addSelectionListener(e -> refresh());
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
    public static void present(PresentationModel model) {
        final Form editorForm = CN.getCurrentForm();
        final Form show = new Form("Presenting", new BorderLayout());
        show.setUIID("SlideShowForm");
        show.getToolbar().hideToolbar();
        SlideShow s = new SlideShow(model.getPresentation());
        show.add(BorderLayout.CENTER, s);
        show.addKeyListener(27, e -> editorForm.showBack());
        show.setBackCommand(new com.codename1.ui.Command("Back") {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent e) {
                editorForm.showBack();
            }
        });
        show.show();
        s.requestFocus();
    }

    private void drawing(List<Component> out, final ArtEditor art) {
        final Button panels = Shell.tool(FontImage.MATERIAL_LAYERS, "Layers and properties", null);
        final boolean[] shown = {true};
        Shell.setOn(panels, true);
        panels.addActionListener(e -> {
            shown[0] = !shown[0];
            art.setPanelsVisible(shown[0]);
            Shell.setOn(panels, shown[0]);
        });
        out.add(panels);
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
            int r = g.getSelectedRow();
            int c = g.getSelectedColumn();
            return r < 0 || c < 0 ? "Sheet1" : column(c) + (r + 1);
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
