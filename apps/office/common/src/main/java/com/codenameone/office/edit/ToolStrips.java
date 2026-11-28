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
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.TextArea;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.table.DataGrid;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.MarkupProfile;
import com.codename1.wordprocessing.Paragraph;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.Shell;
import java.util.ArrayList;
import java.util.List;

/// The row of tools over each editor, and the text of its status bar.
public final class ToolStrips {
    private final List<Runnable> refreshers = new ArrayList<Runnable>();
    private final PartEditor editor;
    private Runnable statusChanged;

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
            document(out, (PartEditors.DocEditor) editor, insert);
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

    /// Inserts an embedded part.
    public interface InsertHandler {
        /// Inserts a part of a kind at the caret.
        ///
        /// #### Parameters
        ///
        /// - `kind`: the kind
        void insert(PartKind kind);
    }

    /// Turns off a tool for formatting the document's markup format cannot hold, saying why.
    private static void gate(Button b, MarkupProfile p, MarkupProfile.Feature f) {
        if (p != null && !p.allows(f)) {
            b.setEnabled(false);
            b.setTooltip(f.label() + " is not available in " + formatName(p));
        }
    }

    private static String formatName(MarkupProfile p) {
        return p.getFormat() == Document.Format.MARKDOWN ? "Markdown" : "AsciiDoc";
    }

    private static boolean allows(MarkupProfile p, MarkupProfile.Feature f) {
        return p == null || p.allows(f);
    }

    private void document(List<Component> out, final PartEditors.DocEditor doc, final InsertHandler insert) {
        final DocumentView view = doc.getView();
        final MarkupProfile profile = doc.getProfile();
        if (doc.getPane() != null) {
            modes(out, doc.getPane());
            out.add(Shell.divider());
        }
        final Button style = new Button(DocFormat.styleLabel(0), "ToolLabel");
        FontImage.setMaterialIcon(style, FontImage.MATERIAL_ARROW_DROP_DOWN, 3.4f);
        style.setTextPosition(Component.LEFT);
        style.setFocusable(false);
        style.setTooltip("Paragraph style");
        style.addActionListener(e -> {
            Runnable[] actions = new Runnable[DocFormat.styleCount()];
            for (int i = 0; i < actions.length; i++) {
                final int n = i;
                actions[i] = () -> {
                    DocFormat.setStyle(view, n);
                    refresh();
                };
            }
            Shell.popup(style, DocFormat.styleLabels(), DocFormat.styleIndex(view), actions);
        });
        refreshers.add(() -> {
            String now = DocFormat.styleLabel(DocFormat.styleIndex(view));
            if (!now.equals(style.getText())) {
                style.setText(now);
                style.getParent().revalidateLater();
            }
        });
        out.add(style);
        out.add(Shell.divider());
        char[] icons = {FontImage.MATERIAL_FORMAT_BOLD, FontImage.MATERIAL_FORMAT_ITALIC,
            FontImage.MATERIAL_FORMAT_UNDERLINED, FontImage.MATERIAL_STRIKETHROUGH_S};
        String[] tips = {"Bold", "Italic", "Underline", "Strikethrough"};
        MarkupProfile.Feature[] features = {MarkupProfile.Feature.BOLD, MarkupProfile.Feature.ITALIC,
            MarkupProfile.Feature.UNDERLINE, MarkupProfile.Feature.STRIKETHROUGH};
        for (int i = 0; i < icons.length; i++) {
            final int attr = i;
            final Button b = Shell.tool(icons[i], tips[i], e -> {
                DocFormat.toggle(view, attr);
                refresh();
            });
            refreshers.add(() -> Shell.setOn(b, DocFormat.has(view, attr)));
            gate(b, profile, features[i]);
            out.add(b);
        }
        out.add(Shell.divider());
        char[] alignIcons = {FontImage.MATERIAL_FORMAT_ALIGN_LEFT, FontImage.MATERIAL_FORMAT_ALIGN_CENTER,
            FontImage.MATERIAL_FORMAT_ALIGN_RIGHT, FontImage.MATERIAL_FORMAT_ALIGN_JUSTIFY};
        final String[] aligns = {Paragraph.LEFT, Paragraph.CENTER, Paragraph.RIGHT, Paragraph.JUSTIFY};
        String[] alignTips = {"Align left", "Center", "Align right", "Justify"};
        for (int i = 0; i < aligns.length; i++) {
            final String a = aligns[i];
            final Button b = Shell.tool(alignIcons[i], alignTips[i], e -> {
                DocFormat.setAlign(view, a);
                refresh();
            });
            refreshers.add(() -> Shell.setOn(b, a.equals(DocFormat.align(view))));
            if (i > 0) {
                gate(b, profile, MarkupProfile.Feature.ALIGNMENT);
            }
            out.add(b);
        }
        out.add(Shell.divider());
        final Button bullets = Shell.tool(FontImage.MATERIAL_FORMAT_LIST_BULLETED, "Bulleted list", e -> {
            DocFormat.toggleList(view, Paragraph.BULLET);
            refresh();
        });
        final Button numbers = Shell.tool(FontImage.MATERIAL_FORMAT_LIST_NUMBERED, "Numbered list", e -> {
            DocFormat.toggleList(view, Paragraph.NUMBERED);
            refresh();
        });
        refreshers.add(() -> {
            Shell.setOn(bullets, DocFormat.inList(view, Paragraph.BULLET));
            Shell.setOn(numbers, DocFormat.inList(view, Paragraph.NUMBERED));
        });
        gate(bullets, profile, MarkupProfile.Feature.LISTS);
        gate(numbers, profile, MarkupProfile.Feature.LISTS);
        out.add(bullets);
        out.add(numbers);
        out.add(Shell.divider());
        Button commentTool = Shell.tool(FontImage.MATERIAL_ADD_COMMENT, "Comment", e -> comment(view));
        Button imageTool = Shell.tool(FontImage.MATERIAL_IMAGE, "Insert image", e -> DocInserts.image(view));
        Button tableTool = Shell.tool(FontImage.MATERIAL_TABLE_CHART, "Insert table", e -> DocInserts.askTable(view));
        Button linkTool = Shell.tool(FontImage.MATERIAL_LINK, "Insert link", e -> DocInserts.link(view));
        gate(commentTool, profile, MarkupProfile.Feature.COMMENTS);
        gate(imageTool, profile, MarkupProfile.Feature.IMAGES);
        gate(tableTool, profile, MarkupProfile.Feature.TABLES);
        gate(linkTool, profile, MarkupProfile.Feature.LINKS);
        out.add(commentTool);
        out.add(imageTool);
        out.add(tableTool);
        out.add(linkTool);
        documentInsert(out, view, insert, profile);
        view.addCaretListener(e -> refresh());
        view.getModel().addDocumentListener((m, before, after) -> refresh());
    }

    /// Asks for a comment on the selection and adds it.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    public static void comment(DocumentView view) {
        if (view.getSelection() == null) {
            Dialog.show("Comment", "Select the text to comment on first.", "OK", null);
            return;
        }
        TextArea text = new TextArea(3, 30);
        text.setHint("Add a comment");
        com.codename1.ui.Command ok = new com.codename1.ui.Command("Comment");
        if (Dialog.show("Comment", text, ok, new com.codename1.ui.Command("Cancel")) == ok //NOPMD CompareObjectsWithEquals - the dialog answers with the command instance
                && text.getText().trim().length() > 0) {
            view.commentSelection(text.getText().trim());
        }
    }

    /// The document's Insert menu: the everyday objects first, then the live parts.
    private static void documentInsert(List<Component> out, final DocumentView view,
            final InsertHandler insert, final MarkupProfile profile) {
        final Button add = new Button("Insert", "ToolLabel");
        FontImage.setMaterialIcon(add, FontImage.MATERIAL_ARROW_DROP_DOWN, 3.4f);
        add.setTextPosition(Component.LEFT);
        add.setFocusable(false);
        add.setTooltip("Insert an image, table, link or a live part");
        add.addActionListener(e -> {
            List<String> labels = new ArrayList<String>();
            List<Runnable> actions = new ArrayList<Runnable>();
            // a markup document offers only what its format can write
            if (allows(profile, MarkupProfile.Feature.IMAGES)) {
                labels.add("Image...");
                actions.add(() -> DocInserts.image(view));
            }
            if (allows(profile, MarkupProfile.Feature.TABLES)) {
                labels.add("Table...");
                actions.add(() -> DocInserts.askTable(view));
            }
            if (allows(profile, MarkupProfile.Feature.LINKS)) {
                labels.add("Link...");
                actions.add(() -> DocInserts.link(view));
            }
            labels.add("Today's date");
            actions.add(() -> DocInserts.date(view));
            if (allows(profile, MarkupProfile.Feature.COMMENTS)) {
                labels.add("Comment...");
                actions.add(() -> comment(view));
            }
            for (final PartKind k : PartKind.values()) {
                if (k != PartKind.DOCUMENT && allows(profile, MarkupProfile.Feature.EMBEDS)) {
                    labels.add(k.getLabel() + " (live)");
                    actions.add(() -> insert.insert(k));
                }
            }
            Shell.popup(add, labels.toArray(new String[0]), -1, actions.toArray(new Runnable[0]));
        });
        out.add(add);
    }

    /// The Page, Split and Source switch of a markup document.
    private void modes(List<Component> out, final MarkupPane pane) {
        char[] icons = {FontImage.MATERIAL_ARTICLE, FontImage.MATERIAL_VERTICAL_SPLIT, FontImage.MATERIAL_CODE};
        String[] tips = {"Page", "Source and page side by side", "Source"};
        final MarkupPane.Mode[] modes = MarkupPane.Mode.values();
        for (int i = 0; i < modes.length; i++) {
            final MarkupPane.Mode m = modes[i];
            final Button b = Shell.tool(icons[i], tips[i], e -> {
                pane.setMode(m);
                refresh();
            });
            refreshers.add(() -> Shell.setOn(b, pane.getMode() == m));
            out.add(b);
        }
    }

    private static void embeds(List<Component> out, final InsertHandler insert) {
        final Button add = new Button("Insert", "ToolLabel");
        FontImage.setMaterialIcon(add, FontImage.MATERIAL_ADD_BOX, 3.4f);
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
        FontImage.setMaterialIcon(more, FontImage.MATERIAL_ARROW_DROP_DOWN, 3.4f);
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
            Dialog.show("Sum", "There are no numbers above this cell to add up.", "OK", null);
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
        FontImage.setMaterialIcon(play, FontImage.MATERIAL_PLAY_ARROW, 3.4f);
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
            Dialog.show("Delete slide", "A presentation keeps at least one slide.", "OK", null);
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
