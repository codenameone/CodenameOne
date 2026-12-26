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

import com.codename1.ui.Component;
import com.codename1.ui.FontImage;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.NoteNumbering;
import com.codename1.wordprocessing.PageSpec;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.SubDocuments;
import com.codename1.wordprocessing.TextStyle;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.ui.InspectorPane;

import java.util.ArrayList;
import java.util.List;

/// The document's inspector, docked at the right of the page as Pages docks its Format and
/// Document sidebars. Format follows the caret: the paragraph's style, the text's font, size,
/// colour, emphasis, alignment, spacing, indents and lists, the page layout around it, and a
/// selected picture's arrangement. Document holds the page setup, margins, headers and
/// footers, note numbering and hyphenation. Every control runs the document's own command with
/// a value, as the menus, the command search and the MCP tools do, so each change is one step
/// of its undo; every control reads the model back after any change.
final class DocInspector extends InspectorPane {
    static final String FORMAT = "Format";
    static final String DOCUMENT = "Document";

    static final String STYLE = "Style";
    static final String TEXT = "Text";
    static final String LAYOUT = "Layout";
    static final String ARRANGE = "Arrange";
    static final String SETUP = "Document";
    static final String NOTES = "Notes";

    private static final String[] PANES = {FORMAT, DOCUMENT};
    private static final char[] PANE_ICONS = {FontImage.MATERIAL_BRUSH, FontImage.MATERIAL_DESCRIPTION};
    private static final String[] PANE_IDS = {"view.format", "view.document"};

    private static final String[] ALIGN_IDS = {"para.alignLeft", "para.alignCenter", "para.alignRight",
        "para.justify"};
    private static final String[] ALIGNS = {Paragraph.LEFT, Paragraph.CENTER, Paragraph.RIGHT, Paragraph.JUSTIFY};
    private static final char[] ALIGN_ICONS = {FontImage.MATERIAL_FORMAT_ALIGN_LEFT,
        FontImage.MATERIAL_FORMAT_ALIGN_CENTER, FontImage.MATERIAL_FORMAT_ALIGN_RIGHT,
        FontImage.MATERIAL_FORMAT_ALIGN_JUSTIFY};
    private static final String[] ALIGN_LABELS = {"Align left", "Center", "Align right", "Justify"};
    private static final String[] COLUMNS = {"One", "Two", "Three"};
    private static final String[] ORIENTATIONS = {"Portrait", "Landscape"};
    private static final String[] WRAP_LABELS = {"In line with text", "Square", "Top and bottom",
        "Behind text", "In front of text"};
    private static final String[] WRAPS = {Picture.INLINE, Picture.SQUARE, Picture.TOP_BOTTOM,
        Picture.BEHIND, Picture.IN_FRONT};
    private static final String[] PLACE_LABELS = {"Left", "Center", "Right"};
    private static final String[] PLACES = {Picture.LEFT, Picture.CENTER, Picture.RIGHT};
    // the words DocDesign's note numbering rules read, by NoteNumbering's constants
    private static final String[] NOTE_FORMATS = {"1", "i", "I", "a", "A", "*"};
    private static final String[] NOTE_FORMAT_LABELS = {"1, 2, 3", "i, ii, iii", "I, II, III", "a, b, c",
        "A, B, C", "*, +, ++"};
    private static final String[] NOTE_RESTARTS = {"continuous", "section", "page"};
    private static final String[] NOTE_RESTART_LABELS = {"Continuous", "Each section", "Each page"};
    private static final String[] NOTE_POSITIONS = {"bottom", "beneath", "section-end", "document-end"};
    private static final String[] NOTE_POSITION_LABELS = {"Bottom of page", "Beneath text", "End of section",
        "End of document"};

    private final DocumentView view;

    private DocInspector(DocumentView view) {
        super("doc", PANES, PANE_ICONS, PANE_IDS);
        this.view = view;
        setPalette(DocHome.COLOR_NAMES, DocHome.COLORS);
        view.addCaretListener(e -> refresh());
        view.getModel().addDocumentListener((m, before, after) -> refresh());
    }

    /// Makes the inspector of a document and adds its pane commands.
    ///
    /// #### Parameters
    ///
    /// - `set`: the document's commands, registered already
    /// - `view`: the document's view
    ///
    /// #### Returns
    ///
    /// the inspector, not yet docked
    static DocInspector register(CommandSet set, DocumentView view) {
        DocInspector in = new DocInspector(view);
        in.register(set);
        return in;
    }

    // ---------------------------------------------------------------- what is selected

    private Paragraph paragraph() {
        return view.getParagraphAtCaret();
    }

    private TextStyle style() {
        return DocFormat.caretStyle(view);
    }

    private PageSpec page() {
        return view.getModel().getDocument().page;
    }

    private Picture picture() {
        if (view.getSelectedObjects().isEmpty()) {
            return null;
        }
        DocPictures.Found f = new DocPictures(view).target();
        return f == null ? null : f.picture;
    }

    private boolean has(String id) {
        return getCommands() != null && getCommands().get(id) != null;
    }

    private boolean on(String id) {
        OfficeCommand c = getCommands() == null ? null : getCommands().get(id);
        return c != null && c.isOn();
    }

    @Override
    protected List<String> tabsFor(String p) {
        List<String> out = new ArrayList<String>();
        if (DOCUMENT.equals(p)) {
            out.add(SETUP);
            out.add(NOTES);
        } else {
            out.add(STYLE);
            out.add(TEXT);
            out.add(LAYOUT);
            if (picture() != null) {
                out.add(ARRANGE);
            }
        }
        return out;
    }

    @Override
    protected String contentKey() {
        // the rows never depend on the caret, only on whether a picture is selected
        // and on the master document's sub-documents, one row each
        return (picture() != null ? "picture" : "text") + SubDocuments.list(view.getModel().getDocument()).size();
    }

    @Override
    protected void buildTab(String t) {
        if (STYLE.equals(t)) {
            stylePane();
        } else if (TEXT.equals(t)) {
            textPane();
        } else if (LAYOUT.equals(t)) {
            layoutPane();
        } else if (ARRANGE.equals(t)) {
            arrangePane();
        } else if (NOTES.equals(t)) {
            notesPane();
        } else {
            documentPane();
        }
    }

    @Override
    protected String unitOf(String name, String label) {
        String u = super.unitOf(name, label);
        if (u != null || "text.lineSpacing".equals(name) || name.startsWith("notes.")) {
            return u;
        }
        return "pt";
    }

    @Override
    protected float stepOf(String unit, String name) {
        if ("text.lineSpacing".equals(name)) {
            return 0.1f;
        }
        return "pt".equals(unit) && !"text.size".equals(name) ? 6 : 1;
    }

    // ---------------------------------------------------------------- Format > Style

    private void stylePane() {
        Picture chosen = picture();
        if (chosen != null && chosen.shape != null && chosen.shape.graphic != null && chosen.shape.graphic.isChart()) {
            chartSection(DocGraphics.TYPE_LABELS, () -> {
                Picture p = picture();
                return p == null || p.shape == null || p.shape.graphic == null ? null
                        : p.shape.graphic.toChartSpec();
            });
        }
        section("Paragraph Style");
        final String[] labels = new String[DocFormat.styleCount()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = DocFormat.styleLabel(i);
        }
        choice("style.paragraph", "Style", labels, () -> styleIndex(labels), i -> run("para.style", labels[i]));
        section("Font");
        font("text.font", DocHome.FONTS, () -> style().font, f -> run("format.font", f));
        number("text.size", "Size (pt)", () -> style().size, v -> run("format.size", InspectorPane.numberLabel(v)));
        color("text.color", "Color", () -> (float) (style().color & 0xffffff),
                v -> run("format.color", v < 0 ? DocHome.COLOR_NAMES[0] : hex((int) v)));
        tools("Emphasis",
                toggle("text.bold", "Bold", FontImage.MATERIAL_FORMAT_BOLD, () -> on("format.bold"),
                        () -> run("format.bold", null)),
                toggle("text.italic", "Italic", FontImage.MATERIAL_FORMAT_ITALIC, () -> on("format.italic"),
                        () -> run("format.italic", null)),
                toggle("text.underline", "Underline", FontImage.MATERIAL_FORMAT_UNDERLINED,
                        () -> on("format.underline"), () -> run("format.underline", null)));
    }

    private int styleIndex(String[] labels) {
        Paragraph p = paragraph();
        String s = p == null || p.style == null ? "Normal" : p.style;
        for (int i = 0; i < labels.length; i++) {
            if (sameName(labels[i], s)) {
                return i;
            }
        }
        return "Normal".equals(s) ? 0 : -1;
    }

    // a label as "Heading 1" against a style id as "Heading1", ignoring spaces and case
    static boolean sameName(String label, String id) {
        StringBuilder a = new StringBuilder();
        for (int i = 0; i < label.length(); i++) {
            if (label.charAt(i) != ' ') {
                a.append(label.charAt(i));
            }
        }
        return a.toString().equalsIgnoreCase(id) || label.equalsIgnoreCase(id);
    }

    private static String hex(int rgb) {
        StringBuilder b = new StringBuilder("#");
        String h = Integer.toHexString(rgb & 0xffffff);
        for (int i = h.length(); i < 6; i++) {
            b.append('0');
        }
        return b.append(h).toString();
    }

    // ---------------------------------------------------------------- Format > Text

    private void textPane() {
        section("Alignment");
        alignment("text.align", "Align", ALIGN_ICONS, ALIGN_LABELS, () -> {
            String a = DocFormat.align(view);
            for (int i = 0; i < ALIGNS.length; i++) {
                if (ALIGNS[i].equals(a)) {
                    return i;
                }
            }
            return -1;
        }, i -> run(ALIGN_IDS[i], null));
        section("Spacing");
        number("text.lineSpacing", "Line spacing", () -> {
            Paragraph p = paragraph();
            return p == null ? null : p.lineSpacing <= 0 ? 1f : p.lineSpacing;
        }, v -> run("para.lineSpacing", InspectorPane.numberLabel(v)));
        number("text.before", "Before (pt)", () -> {
            Paragraph p = paragraph();
            return p == null ? null : p.before;
        }, v -> run("para.spacing", InspectorPane.numberLabel(v) + ", " + after()));
        number("text.after", "After (pt)", () -> {
            Paragraph p = paragraph();
            return p == null ? null : p.after;
        }, v -> run("para.spacing", before() + ", " + InspectorPane.numberLabel(v)));
        section("Indents");
        number("text.indent", "Left (pt)", () -> {
            Paragraph p = paragraph();
            return p == null ? null : p.indent;
        }, v -> run("para.indents", InspectorPane.numberLabel(v)));
        tools(null, action("text.outdent", "Decrease indent", FontImage.MATERIAL_FORMAT_INDENT_DECREASE,
                () -> run("para.outdent", null)),
                action("text.indentMore", "Increase indent", FontImage.MATERIAL_FORMAT_INDENT_INCREASE,
                        () -> run("para.indent", null)));
        section("Bullets & Lists");
        tools("List",
                toggle("text.bullets", "Bullets", FontImage.MATERIAL_FORMAT_LIST_BULLETED,
                        () -> on("para.bullets"), () -> run("para.bullets", null)),
                toggle("text.numbering", "Numbering", FontImage.MATERIAL_FORMAT_LIST_NUMBERED,
                        () -> on("para.numbering"), () -> run("para.numbering", null)));
    }

    private String before() {
        Paragraph p = paragraph();
        return InspectorPane.numberLabel(p == null ? 0 : p.before);
    }

    private String after() {
        Paragraph p = paragraph();
        return InspectorPane.numberLabel(p == null ? 0 : p.after);
    }

    // ---------------------------------------------------------------- Format > Layout

    private void layoutPane() {
        section("Columns");
        choice("layout.columns", "Columns", COLUMNS, () -> Math.max(0, Math.min(2, page().columns - 1)),
                i -> run("layout.columns", Integer.toString(i + 1)));
        section("Pagination & Breaks");
        check("layout.pageBreakBefore", "Start on a new page", () -> on("para.pageBreakBefore"),
                () -> run("para.pageBreakBefore", null));
        check("layout.keepNext", "Keep with next paragraph", () -> on("para.keepNext"),
                () -> run("para.keepNext", null));
    }

    // ---------------------------------------------------------------- Format > Arrange

    private void arrangePane() {
        section("Object Placement");
        choice("arrange.wrap", "Text wrap", WRAP_LABELS, () -> {
            Picture p = picture();
            return p == null ? -1 : indexOf(WRAPS, p.wrap);
        }, i -> run("arrange.wrap", WRAPS[i]));
        choice("arrange.position", "Position", PLACE_LABELS, () -> {
            Picture p = picture();
            return p == null ? -1 : indexOf(PLACES, p.align);
        }, i -> run("arrange.position", PLACES[i]));
        section("Size");
        number("arrange.width", "Width (pt)", () -> {
            Picture p = picture();
            return p == null ? null : p.width;
        }, v -> run("picture.size", InspectorPane.numberLabel(v)));
    }

    private static int indexOf(String[] a, String v) {
        for (int i = 0; i < a.length; i++) {
            if (a[i].equals(v)) {
                return i;
            }
        }
        return -1;
    }

    // ---------------------------------------------------------------- Document > Document

    private void documentPane() {
        section("Page Setup");
        choice("document.orientation", "Orientation", ORIENTATIONS, () -> page().width > page().height ? 1 : 0,
                i -> run("layout.orientation", i == 1 ? "landscape" : "portrait"));
        String[] sizes = new String[DocTabs.PAGE_SIZE_NAMES.length + 1];
        System.arraycopy(DocTabs.PAGE_SIZE_NAMES, 0, sizes, 0, sizes.length - 1);
        sizes[sizes.length - 1] = "Custom";
        choice("document.size", "Size", sizes, () -> {
            int i = DocTabs.pageSizeIndex(page().width, page().height);
            return i < 0 ? sizes.length - 1 : i;
        }, i -> {
            if (i < sizes.length - 1) {
                run("layout.size", sizes[i]);
            }
        });
        number("document.width", "Width (pt)", () -> page().width,
                v -> run("layout.size", InspectorPane.numberLabel(v) + "x" + InspectorPane.numberLabel(page().height)));
        number("document.height", "Height (pt)", () -> page().height,
                v -> run("layout.size", InspectorPane.numberLabel(page().width) + "x" + InspectorPane.numberLabel(v)));
        section("Margins");
        number("document.margins", "All sides (pt)", () -> {
            PageSpec p = page();
            return Math.abs(p.top - p.left) < 0.01f && Math.abs(p.top - p.right) < 0.01f
                    && Math.abs(p.top - p.bottom) < 0.01f ? p.top : null;
        }, v -> run("layout.margins", InspectorPane.numberLabel(v)));
        section("Headers & Footers");
        // one above the other, each as wide as the controls' column: side by side they did
        // not fit, and the footer's button wrapped under the header's at another indent
        row("", BoxLayout.encloseY(
                column(wide("document.header", "Edit header", () -> run("insert.editHeader", null))),
                column(wide("document.footer", "Edit footer", () -> run("insert.editFooter", null)))));
        if (has("layout.differentFirstPage")) {
            check("document.firstPage", "Different first page", () -> on("layout.differentFirstPage"),
                    () -> run("layout.differentFirstPage", null));
        }
        if (has("layout.differentOddEven")) {
            check("document.oddEven", "Different odd and even pages", () -> on("layout.differentOddEven"),
                    () -> run("layout.differentOddEven", null));
        }
        if (has("layout.hyphenation")) {
            section("Hyphenation");
            check("document.hyphenation", "Hyphenate automatically", () -> page().has(PageSpec.HYPHENATE),
                    () -> run("layout.hyphenation", page().has(PageSpec.HYPHENATE) ? "none" : "automatic"));
        }
        subDocumentRows();
    }

    // ---------------------------------------------------------------- Document > Sub-documents

    // one row per linked sub-document, named by its file, with its own update, open and
    // unlink; each finds its link again when clicked, since an edit moves the blocks
    private void subDocumentRows() {
        List<SubDocuments.Link> links = SubDocuments.list(view.getModel().getDocument());
        if (links.isEmpty()) {
            return;
        }
        section("Sub-documents");
        final DocSubDocuments sd = new DocSubDocuments(view);
        for (int i = 0; i < links.size(); i++) {
            final int at = i;
            tools(links.get(i).fileName(),
                    action("document.subDocument.update." + i, "Update", FontImage.MATERIAL_UPDATE,
                            () -> DocSubDocuments.report(sd.update(link(at)))),
                    action("document.subDocument.open." + i, "Open", FontImage.MATERIAL_OPEN_IN_NEW,
                            () -> DocSubDocuments.report(sd.open(link(at)))),
                    action("document.subDocument.unlink." + i, "Unlink", FontImage.MATERIAL_LINK_OFF,
                            () -> DocSubDocuments.report(sd.unlink(link(at)))));
        }
    }

    private SubDocuments.Link link(int index) {
        List<SubDocuments.Link> links = SubDocuments.list(view.getModel().getDocument());
        return index < links.size() ? links.get(index) : null;
    }

    // ---------------------------------------------------------------- Document > Notes

    private void notesPane() {
        notes("Footnotes", "notes.foot", false);
        notes("Endnotes", "notes.end", true);
    }

    private NoteNumbering rules(boolean end) {
        NoteNumbering n = end ? page().endnoteNumbering() : page().footnoteNumbering();
        return n != null ? n : end ? NoteNumbering.ENDNOTES : NoteNumbering.FOOTNOTES;
    }

    private void notes(String title, String name, final boolean end) {
        final String id = end ? "references.endnoteNumbering" : "references.footnoteNumbering";
        section(title);
        choice(name + "Format", "Format", NOTE_FORMAT_LABELS, () -> rules(end).format,
                i -> run(id, NOTE_FORMATS[i]));
        number(name + "Start", "Start at", () -> (float) rules(end).start,
                v -> run(id, NOTE_FORMATS[rules(end).format] + " " + Math.max(1, Math.round(v))));
        choice(name + "Restart", "Numbering", NOTE_RESTART_LABELS, () -> rules(end).restart,
                i -> run(id, NOTE_FORMATS[rules(end).format] + " " + NOTE_RESTARTS[i]));
        choice(name + "Position", "Place", NOTE_POSITION_LABELS, () -> rules(end).position,
                i -> run(id, NOTE_FORMATS[rules(end).format] + " " + NOTE_POSITIONS[i]));
    }

    // a button that fills the controls' column: its border on the column's edges, as the check
    // boxes and fields below start there, rather than inset by a toolbar button's side margins
    private static Component column(Component b) {
        b.getAllStyles().setMarginLeft(0);
        b.getAllStyles().setMarginRight(0);
        return b;
    }
}
