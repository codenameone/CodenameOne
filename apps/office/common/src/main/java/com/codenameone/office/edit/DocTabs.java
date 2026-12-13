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

import com.codename1.ui.FontImage;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Bookmarks;
import com.codename1.wordprocessing.Comment;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Field;
import com.codename1.wordprocessing.MarkupProfile;
import com.codename1.wordprocessing.Note;
import com.codename1.wordprocessing.PageSpec;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Revision;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.SectionBreak;
import com.codename1.wordprocessing.Table;
import com.codename1.wordprocessing.TextPosition;
import com.codename1.wordprocessing.TextStyle;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.model.PartKind;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/// A document's Insert, Layout, References, Review and View tabs, and the Table tab shown
/// while the caret is in a table.
final class DocTabs {
    private static final String INSERT = "Insert";
    private static final String LAYOUT = "Layout";
    private static final String REFS = "References";
    private static final String REVIEW = "Review";
    private static final String VIEW = "View";
    private static final String TABLE = "Table";
    static final String TOC_STYLE = "TOC";
    static final String[] SYMBOLS = {"\u00a9", "\u00ae", "\u2122", "\u00a7", "\u00b6", "\u2020", "\u2022",
        "\u2026", "\u2013", "\u2014", "\u00b0", "\u00b1", "\u00d7", "\u00f7", "\u2260", "\u2264", "\u2265",
        "\u221e", "\u2248", "\u03c0", "\u03a9", "\u00b5", "\u20ac", "\u00a3", "\u00a5", "\u2190", "\u2192",
        "\u2191", "\u2193", "\u2713", "\u2605", "\u263a"};

    private final DocumentView view;
    private final MarkupProfile profile;
    private final ToolStrips.InsertHandler insert;
    private final DocTables tables;
    private final DocSections sections;

    DocTabs(DocumentView view, MarkupProfile profile, ToolStrips.InsertHandler insert) {
        this.view = view;
        this.profile = profile;
        this.insert = insert;
        this.tables = new DocTables(view);
        this.sections = new DocSections(view);
    }

    private boolean allows(MarkupProfile.Feature f) {
        return profile == null || profile.allows(f);
    }

    private OfficeCommand gate(OfficeCommand c, MarkupProfile.Feature f) {
        if (!allows(f)) {
            c.disable(f.label() + " is not available in this file's format");
        }
        return c;
    }

    private DocumentModel model() {
        return view.getModel();
    }

    private Document doc() {
        return view.getModel().getDocument();
    }

    void register(CommandSet set) {
        insertTab(set);
        layoutTab(set);
        references(set);
        new DocReferences(view).register(set);
        new DocBuildingBlocks(view).register(set);
        new DocMailings(view).register(set);
        new DocEquations(view).register(set);
        new DocTableTools(view).register(set);
        new DocGraphics(view).register(set);
        review(set);
        new DocReview(view).register(set);
        new DocExtras(view).register(set);
        new DocFileCommands(view).register(set);
        new DocFileExtras(view).register(set);
        new DocContentControls(view).register(set);
        new DocDesign(view).register(set);
        new DocThemes(view).register(set);
        sections.register(set);
        new DocStyleDefs(view).register(set);
        viewTab(set);
        tableTab(set);
        DocCustomize.register(set);
    }

    // ---- Insert ----

    // what Insert > Object can embed: a live part of any kind, a document included
    private static final PartKind[] OBJECT_KINDS = {PartKind.DOCUMENT, PartKind.SHEET, PartKind.DECK,
        PartKind.DRAWING};

    /// Embeds a new live part of a kind, named by its label, at the caret.
    String insertObject(String v) {
        String name = v == null ? "" : v.trim();
        for (PartKind k : OBJECT_KINDS) {
            if (k.getLabel().equalsIgnoreCase(name) || k.name().equalsIgnoreCase(name)) {
                insert.insert(k);
                return null;
            }
        }
        return "Not a kind of object: " + v;
    }

    private void insertTab(final CommandSet set) {
        gate(set.add(new OfficeCommand("insert.pageBreak", INSERT, "Pages", "Page break",
                FontImage.MATERIAL_INSERT_PAGE_BREAK, a -> pageBreak())), MarkupProfile.Feature.PAGE_FEATURES);
        gate(set.add(new OfficeCommand("text.columnBreak", LAYOUT, "Page setup", "Column break",
                FontImage.MATERIAL_VIEW_COLUMN, a -> columnBreak())), MarkupProfile.Feature.PAGE_FEATURES);
        gate(set.add(new OfficeCommand("insert.blankPage", INSERT, "Pages", "Blank page",
                FontImage.MATERIAL_NOTE_ADD, a -> {
                    pageBreak();
                    pageBreak();
                })), MarkupProfile.Feature.PAGE_FEATURES);
        gate(set.add(new OfficeCommand("insert.table", INSERT, "Tables", "Table", FontImage.MATERIAL_TABLE_CHART,
                a -> DocInserts.askTable(view)).arg("rows x columns, such as 3x4", v -> {
                    int x = v.indexOf('x');
                    int r = (int) Ask.number(x < 0 ? v : v.substring(0, x), -1);
                    int c = (int) Ask.number(x < 0 ? "" : v.substring(x + 1), -1);
                    if (r < 1 || c < 1 || r > 50 || c > 20) {
                        return "Give the size as rows x columns";
                    }
                    DocInserts.table(view, r, c);
                    return null;
                })), MarkupProfile.Feature.TABLES);
        gate(set.add(new OfficeCommand("table.fromText", INSERT, "Tables", "Convert text to table", (char) 0,
                a -> textToTable()).hide().enabledWhen(() -> view.getSelection() != null, "Select the text first")),
                MarkupProfile.Feature.TABLES);
        gate(set.add(new OfficeCommand("table.quick", INSERT, "Tables", "Quick tables", FontImage.MATERIAL_VIEW_LIST,
                tables::quickTable).keywords("calendar matrix list")), MarkupProfile.Feature.TABLES);
        gate(set.add(new OfficeCommand("insert.spreadsheet", INSERT, "Tables", "Spreadsheet",
                FontImage.MATERIAL_GRID_ON, a -> insert.insert(PartKind.SHEET)).keywords("excel live")),
                MarkupProfile.Feature.EMBEDS);
        gate(set.add(new OfficeCommand("insert.object", INSERT, "Text", "Object", FontImage.MATERIAL_ADD_BOX, a -> {
            Runnable[] acts = new Runnable[OBJECT_KINDS.length];
            String[] labels = new String[OBJECT_KINDS.length];
            for (int i = 0; i < acts.length; i++) {
                final PartKind k = OBJECT_KINDS[i];
                labels[i] = k.getLabel();
                acts[i] = () -> insert.insert(k);
            }
            Ask.choose(a, "Object", labels, -1, acts);
        }).keywords("embed ole part spreadsheet presentation drawing document")
                .arg("the kind of object: Document, Spreadsheet, Presentation or Drawing", this::insertObject)),
                MarkupProfile.Feature.EMBEDS);
        gate(set.add(new OfficeCommand("insert.picture", INSERT, "Illustrations", "Pictures",
                FontImage.MATERIAL_IMAGE, a -> DocInserts.image(view)).keywords("image photo")),
                MarkupProfile.Feature.IMAGES);
        gate(set.add(new OfficeCommand("insert.canvas", INSERT, "Illustrations", "Drawing",
                FontImage.MATERIAL_DRAW, a -> insert.insert(PartKind.DRAWING)).keywords("canvas shapes")),
                MarkupProfile.Feature.EMBEDS);
        gate(set.add(new OfficeCommand("insert.slides", INSERT, "Illustrations", "Slides",
                FontImage.MATERIAL_SLIDESHOW, a -> insert.insert(PartKind.DECK)).keywords("presentation live")),
                MarkupProfile.Feature.EMBEDS);
        gate(set.add(new OfficeCommand("insert.link", INSERT, "Links", "Link", FontImage.MATERIAL_LINK,
                a -> DocInserts.link(view)).keywords("hyperlink url")), MarkupProfile.Feature.LINKS);
        gate(set.add(new OfficeCommand("insert.removeLink", INSERT, "Links", "Remove link",
                FontImage.MATERIAL_LINK_OFF, a -> view.formatSelection(s -> s.link.length() == 0 ? s
                        : s.withLink("").withUnderline(false).withColor(TextStyle.DEFAULT.color)))
                .enabledWhen(() -> DocFormat.caretStyle(view).link.length() > 0 || view.getSelection() != null,
                        "Put the caret in a link")), MarkupProfile.Feature.LINKS);
        gate(set.add(new OfficeCommand("review.newComment", INSERT, "Comments", "Comment",
                FontImage.MATERIAL_ADD_COMMENT, a -> ToolStrips.comment(view))
                .arg("the comment's text", v -> {
                    if (view.getSelection() == null) {
                        return "Select the text to comment on first";
                    }
                    view.commentSelection(v);
                    return null;
                })), MarkupProfile.Feature.COMMENTS);
        headerFooter(set);
        gate(set.add(new OfficeCommand("insert.dateTime", INSERT, "Text", "Date and time",
                FontImage.MATERIAL_EVENT, a -> {
                    final String[] patterns = {"d MMMM yyyy", "MMMM d, yyyy", "dd/MM/yyyy", "MM/dd/yyyy",
                        "yyyy-MM-dd", "EEEE, d MMMM yyyy", "HH:mm", "d MMMM yyyy HH:mm"};
                    String[] labels = new String[patterns.length];
                    Runnable[] acts = new Runnable[patterns.length];
                    Date now = new Date();
                    for (int i = 0; i < patterns.length; i++) {
                        final String text = new com.codename1.l10n.SimpleDateFormat(patterns[i]).format(now);
                        labels[i] = text;
                        acts[i] = () -> view.typeText(text);
                    }
                    Ask.choose(a, "Date and time", labels, -1, acts);
                })), MarkupProfile.Feature.TEXT);
        gate(set.add(new OfficeCommand("insert.field", INSERT, "Text", "Field", FontImage.MATERIAL_DATA_OBJECT,
                a -> {
                    final String[] kinds = {"PAGE", "NUMPAGES", "DATE", "TITLE", "AUTHOR"};
                    String[] labels = {"Page number", "Number of pages", "Date", "Title", "Author"};
                    Runnable[] acts = new Runnable[kinds.length];
                    for (int i = 0; i < kinds.length; i++) {
                        final String k = kinds[i];
                        acts[i] = () -> field(k);
                    }
                    Ask.choose(a, "Field", labels, -1, acts);
                }).arg("a field instruction such as PAGE or DATE", v -> {
                    field(v.trim());
                    return null;
                })), MarkupProfile.Feature.FIELDS);
        set.add(new OfficeCommand("insert.docProperty", INSERT, "Text", "Document title", (char) 0,
                a -> field("TITLE")).hide().keywords("property"));
        set.add(new OfficeCommand("insert.textFromFile", INSERT, "Text", "Text from file", (char) 0,
                a -> DocInserts.textFromFile(view)).hide());
        set.add(new OfficeCommand("insert.symbol", INSERT, "Symbols", "Symbol", FontImage.MATERIAL_FONT_DOWNLOAD,
                a -> {
                    Runnable[] acts = new Runnable[SYMBOLS.length];
                    for (int i = 0; i < SYMBOLS.length; i++) {
                        final String s = SYMBOLS[i];
                        acts[i] = () -> view.typeText(s);
                    }
                    Ask.choose(a, "Symbol", SYMBOLS, -1, acts);
                }).arg("the character", v -> {
                    view.typeText(v);
                    return null;
                }).keywords("special character"));
        set.add(new OfficeCommand("text.nbsp", INSERT, "Symbols", "Nonbreaking space", (char) 0,
                a -> view.typeText("\u00a0")).hide());
        set.add(new OfficeCommand("text.nbHyphen", INSERT, "Symbols", "Nonbreaking hyphen", (char) 0,
                a -> view.typeText("\u2011")).hide());
        set.add(new OfficeCommand("text.optionalHyphen", INSERT, "Symbols", "Optional hyphen", (char) 0,
                a -> view.typeText("\u00ad")).hide());
    }

    private void columnBreak() {
        TextPosition c = view.getCaret();
        if (c == null) {
            return;
        }
        DocumentModel m = model();
        m.beginGroup();
        try {
            TextPosition at = m.splitParagraph(c);
            Paragraph p = m.findParagraph(at.paragraphId);
            if (p != null) {
                m.replaceParagraph(p.withColumnBreak(true));
            }
            view.setCaret(at);
        } finally {
            m.endGroup();
        }
    }

    private void pageBreak() {
        TextPosition c = view.getCaret();
        if (c == null) {
            return;
        }
        DocumentModel m = model();
        m.beginGroup();
        try {
            TextPosition at = m.splitParagraph(c);
            Paragraph p = m.findParagraph(at.paragraphId);
            if (p != null) {
                m.replaceParagraph(p.withPageBreak(true));
            }
            view.setCaret(at);
        } finally {
            m.endGroup();
        }
    }

    private void field(String instruction) {
        TextPosition c = view.getCaret();
        if (c == null) {
            return;
        }
        String result;
        if ("DATE".equalsIgnoreCase(instruction)) {
            result = new com.codename1.l10n.SimpleDateFormat("d MMMM yyyy").format(new Date());
        } else if ("TITLE".equalsIgnoreCase(instruction)) {
            result = doc().title == null || doc().title.length() == 0 ? "Untitled" : doc().title;
        } else if ("AUTHOR".equalsIgnoreCase(instruction)) {
            result = model().getAuthor() == null ? "" : model().getAuthor();
        } else {
            result = "1";
        }
        view.setCaret(model().insertObject(c, new Field(instruction, result, false)));
    }

    private void textToTable() {
        TextPosition[] sel = view.getSelection();
        Document d = doc();
        DocWalk.Place a = DocWalk.place(d, sel[0]);
        DocWalk.Place b = DocWalk.place(d, sel[1]);
        if (a == null || b == null || a.inTable() || b.inTable()) {
            return;
        }
        List<String[]> rows = new ArrayList<String[]>();
        int cols = 1;
        for (int i = a.block; i <= b.block; i++) {
            Block blk = d.blocks.get(i);
            if (!(blk instanceof Paragraph)) {
                return;
            }
            String t = ((Paragraph) blk).text.plainText();
            String[] cells = split(t, t.indexOf('\t') >= 0 ? '\t' : ',');
            cols = Math.max(cols, cells.length);
            rows.add(cells);
        }
        String[][] values = new String[rows.size()][cols];
        for (int r = 0; r < rows.size(); r++) {
            for (int c = 0; c < cols; c++) {
                values[r][c] = c < rows.get(r).length ? rows.get(r)[c].trim() : "";
            }
        }
        DocumentModel m = model();
        m.beginGroup();
        try {
            for (int i = b.block; i >= a.block; i--) {
                m.removeBlock(i);
            }
            m.insertBlock(a.block, Table.ofText(m.newId('t'), values));
        } finally {
            m.endGroup();
        }
    }

    static String[] split(String s, char sep) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i <= s.length(); i++) {
            if (i == s.length() || s.charAt(i) == sep) {
                out.add(s.substring(start, i));
                start = i + 1;
            }
        }
        return out.toArray(new String[0]);
    }

    private void headerFooter(CommandSet set) {
        gate(set.add(new OfficeCommand("insert.header", INSERT, "Header and footer", "Header",
                FontImage.MATERIAL_VERTICAL_ALIGN_TOP, a -> editHeader(true))
                .arg("the header's text", v -> {
                    setHeader(true, v);
                    return null;
                })), MarkupProfile.Feature.PAGE_FEATURES);
        gate(set.add(new OfficeCommand("insert.footer", INSERT, "Header and footer", "Footer",
                FontImage.MATERIAL_VERTICAL_ALIGN_BOTTOM, a -> editHeader(false))
                .arg("the footer's text", v -> {
                    setHeader(false, v);
                    return null;
                })), MarkupProfile.Feature.PAGE_FEATURES);
        set.add(new OfficeCommand("insert.editHeader", INSERT, "Header and footer", "Edit header", (char) 0,
                a -> editHeader(true))).hide();
        set.add(new OfficeCommand("insert.editFooter", INSERT, "Header and footer", "Edit footer", (char) 0,
                a -> editHeader(false))).hide();
        set.add(new OfficeCommand("insert.closeHeader", INSERT, "Header and footer", "Close header and footer",
                (char) 0, a -> view.closeHeaderFooter()).hide()
                .enabledWhen(() -> view.isEditingHeaderFooter(), "No header or footer is being edited"));
        // the in-place mode (a double tap on a page's top or bottom margin) edits the same
        // story the dialog does: the page's section and odd or even variant
        view.setHeaderFooterEditor(new DocumentView.HeaderFooterEditor() {
            @Override
            public List<Block> read(int page, boolean header) {
                caretToPage(page);
                return sections.current(header);
            }

            @Override
            public void write(int page, boolean header, List<Block> blocks) {
                caretToPage(page);
                sections.write(header, blocks);
            }
        });
        set.add(new OfficeCommand("insert.removeHeader", INSERT, "Header and footer", "Remove header", (char) 0,
                a -> setHeader(true, null)).hide()
                .enabledWhen(() -> !sections.current(true).isEmpty(), "There is no header"));
        set.add(new OfficeCommand("insert.removeFooter", INSERT, "Header and footer", "Remove footer", (char) 0,
                a -> setHeader(false, null)).hide()
                .enabledWhen(() -> !sections.current(false).isEmpty(), "There is no footer"));
        gate(set.add(new OfficeCommand("insert.pageNumber", INSERT, "Header and footer", "Page number",
                FontImage.MATERIAL_TAG, a -> {
                    String[] labels = {"Bottom of page, centered", "Bottom of page, right", "Top of page, right",
                        "Page X of Y, bottom"};
                    Runnable bottomCenter = () -> pageNumber(false, Paragraph.CENTER, false);
                    Runnable bottomRight = () -> pageNumber(false, Paragraph.RIGHT, false);
                    Runnable topRight = () -> pageNumber(true, Paragraph.RIGHT, false);
                    Runnable ofTotal = () -> pageNumber(false, Paragraph.CENTER, true);
                    Runnable[] acts = {bottomCenter, bottomRight, topRight, ofTotal};
                    Ask.choose(a, "Page number", labels, -1, acts);
                })), MarkupProfile.Feature.PAGE_FEATURES);
        set.add(new OfficeCommand("layout.differentFirstPage", INSERT, "Header and footer", "Different first page",
                (char) 0, a -> {
                    Document d = doc();
                    boolean on = !differentFirst();
                    List<Block> none = on ? new ArrayList<Block>() : null;
                    model().setDocument(d.withHeaders(d.header, d.footer, on ? none : null, on ? none : null));
                }).on(this::differentFirst).hide());
    }

    private boolean differentFirst() {
        return doc().firstHeader != null;
    }

    // puts the caret on a page's first line, so the section commands resolve that page's set
    private void caretToPage(int page) {
        if (sections.caretPage() == page || view.getLayout() == null
                || page >= view.getLayout().getPageCount()) {
            return;
        }
        for (com.codename1.wordprocessing.LayoutItem it : view.getLayout().getPage(page).getItems()) {
            if (it.paragraphId != null && model().findParagraph(it.paragraphId) != null) {
                view.setCaret(new TextPosition(it.paragraphId, it.start));
                return;
            }
        }
    }

    private void editHeader(boolean top) {
        sections.edit(top, () -> askHeader(top));
    }

    private void askHeader(boolean top) {
        List<Block> cur = sections.current(top);
        StringBuilder sb = new StringBuilder();
        for (Block b : cur) {
            if (b instanceof Paragraph) {
                if (sb.length() > 0) {
                    sb.append(' ');
                }
                sb.append(((Paragraph) b).text.plainText());
            }
        }
        String v = Ask.value(top ? "Header" : "Footer", "Text on every page", sb.toString());
        if (v != null) {
            setHeader(top, v);
        }
    }

    void setHeader(boolean top, String text) {
        List<Block> blocks = new ArrayList<Block>();
        if (text != null) {
            blocks.add(new Paragraph(model().newId('p'), RichText.of(text, TextStyle.DEFAULT.withSize(10)))
                    .withAlign(Paragraph.CENTER));
        }
        sections.write(top, blocks);
    }

    void pageNumber(boolean top, String align, boolean ofTotal) {
        TextStyle st = TextStyle.DEFAULT.withSize(10);
        RichText.Builder b = new RichText.Builder();
        if (ofTotal) {
            b.append("Page ", st).append(new Field("PAGE", "1", false), st).append(" of ", st)
                    .append(new Field("NUMPAGES", "1", false), st);
        } else {
            b.append(new Field("PAGE", "1", false), st);
        }
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph(model().newId('p'), b.build()).withAlign(align));
        sections.write(top, blocks);
    }

    // ---- Layout ----

    private void layoutTab(CommandSet set) {
        gate(set.add(new OfficeCommand("layout.margins", LAYOUT, "Page setup", "Margins",
                FontImage.MATERIAL_BORDER_OUTER, a -> {
                    final float[] m = {72, 36, 54, 144};
                    String[] labels = {"Normal (1 in)", "Narrow (0.5 in)", "Moderate (0.75 in)", "Wide (2 in)"};
                    Runnable[] acts = new Runnable[m.length];
                    for (int i = 0; i < m.length; i++) {
                        final float v = m[i];
                        acts[i] = () -> margins(v, v);
                    }
                    Ask.choose(a, "Margins", labels, -1, acts);
                }).arg("a margin in points", v -> {
                    float f = Ask.number(v, -1);
                    if (f < 0 || f > 288) {
                        return "Not a margin: " + v;
                    }
                    margins(f, f);
                    return null;
                })), MarkupProfile.Feature.PAGE_FEATURES);
        gate(set.add(new OfficeCommand("layout.orientation", LAYOUT, "Page setup", "Orientation",
                FontImage.MATERIAL_CROP_ROTATE, a -> {
                    String[] labels = {"Portrait", "Landscape"};
                    Runnable[] acts = {() -> orient(false), () -> orient(true)};
                    Ask.choose(a, "Orientation", labels, landscape() ? 1 : 0, acts);
                }).arg("portrait or landscape", v -> {
                    orient("landscape".equalsIgnoreCase(v.trim()));
                    return null;
                })), MarkupProfile.Feature.PAGE_FEATURES);
        gate(set.add(new OfficeCommand("layout.size", LAYOUT, "Page setup", "Size", FontImage.MATERIAL_DESCRIPTION,
                a -> {
                    final float[][] sizes = PAGE_SIZES;
                    String[] labels = PAGE_SIZE_NAMES;
                    Runnable[] acts = new Runnable[sizes.length];
                    for (int i = 0; i < sizes.length; i++) {
                        final float[] s = sizes[i];
                        acts[i] = () -> size(s[0], s[1]);
                    }
                    Ask.choose(a, "Page size", labels, pageSizeIndex(doc().page.width, doc().page.height), acts);
                }).arg("Letter, A4, Legal, A5, B5, or width x height in points (in or mm after a number)",
                        this::sizeArg)), MarkupProfile.Feature.PAGE_FEATURES);
        gate(set.add(new OfficeCommand("layout.columns", LAYOUT, "Page setup", "Columns",
                FontImage.MATERIAL_VIEW_COLUMN, a -> {
                    String[] labels = {"One", "Two", "Three"};
                    Runnable[] acts = {() -> columns(1), () -> columns(2), () -> columns(3)};
                    Ask.choose(a, "Columns", labels, doc().page.columns - 1, acts);
                }).arg("1, 2 or 3", v -> {
                    int n = (int) Ask.number(v, -1);
                    if (n < 1 || n > 6) {
                        return "Not a column count: " + v;
                    }
                    columns(n);
                    return null;
                })), MarkupProfile.Feature.PAGE_FEATURES);
        gate(set.add(new OfficeCommand("layout.break", LAYOUT, "Page setup", "Breaks",
                FontImage.MATERIAL_SPLITSCREEN, a -> {
                    String[] labels = {"Page break", "Section break (next page)", "Section break (continuous)"};
                    Runnable[] acts = {this::pageBreak, () -> section(true), () -> section(false)};
                    Ask.choose(a, "Breaks", labels, -1, acts);
                })), MarkupProfile.Feature.PAGE_FEATURES);
        gate(set.add(new OfficeCommand("para.indents", LAYOUT, "Paragraph", "Indent", FontImage.MATERIAL_FORMAT_INDENT_INCREASE,
                a -> {
                    Paragraph p = view.getParagraphAtCaret();
                    String v = Ask.value("Left indent (points)", "Points", p == null ? "0" : DocHome.sizeLabel(p.indent));
                    tellError("Indent", indentArg(v));
                }).arg("the left indent in points", this::indentArg)), MarkupProfile.Feature.INDENT);
        gate(set.add(new OfficeCommand("para.spacing", LAYOUT, "Paragraph", "Spacing",
                FontImage.MATERIAL_FORMAT_LINE_SPACING, a -> {
                    Paragraph p = view.getParagraphAtCaret();
                    String v = Ask.value("Space before and after (points)", "before, after",
                            p == null ? "0, 8" : DocHome.sizeLabel(p.before) + ", " + DocHome.sizeLabel(p.after));
                    tellError("Spacing", spacingArg(v));
                }).arg("before, after in points", this::spacingArg)), MarkupProfile.Feature.LINE_SPACING);
    }

    private String indentArg(String v) {
        if (v == null) {
            return null;
        }
        final float f = Ask.number(v, -1);
        if (f < 0 || f > 400) {
            return "Not an indent: " + v;
        }
        view.formatParagraphs(p -> p.withIndents(f, p.firstLine, p.rightIndent));
        return null;
    }

    private String spacingArg(String v) {
        if (v == null) {
            return null;
        }
        String[] parts = split(v, ',');
        final float before = Ask.number(parts[0], -1);
        final float after = parts.length > 1 ? Ask.number(parts[1], -1) : before;
        if (before < 0 || after < 0) {
            return "Give the spacing as before, after";
        }
        view.formatParagraphs(p -> p.withSpacing(before, after, p.lineSpacing));
        return null;
    }

    private static void tellError(String title, String error) {
        if (error != null) {
            Ask.tell(title, error);
        }
    }

    private boolean landscape() {
        return doc().page.width > doc().page.height;
    }

    private void setPage(PageSpec p) {
        model().setDocument(doc().withPage(p));
    }

    void margins(float vertical, float horizontal) {
        PageSpec p = doc().page;
        setPage(new PageSpec(p.width, p.height, vertical, horizontal, vertical, horizontal)
                .withColumns(p.columns, p.columnGap));
    }

    void orient(boolean wide) {
        if (wide != landscape()) {
            setPage(doc().page.rotated());
        }
    }

    void size(float w, float h) {
        PageSpec p = doc().page;
        boolean wide = landscape();
        setPage(new PageSpec(wide ? h : w, wide ? w : h, p.top, p.right, p.bottom, p.left)
                .withColumns(p.columns, p.columnGap));
    }

    void columns(int n) {
        PageSpec p = doc().page;
        setPage(p.withColumns(n, p.columnGap > 0 ? p.columnGap : 36));
    }

    private void section(boolean newPage) {
        TextPosition c = view.getCaret();
        DocWalk.Place at = DocWalk.place(doc(), c);
        if (at == null || at.inTable()) {
            return;
        }
        DocumentModel m = model();
        m.insertBlock(at.block + 1, new SectionBreak(m.newId('s'), doc().page, newPage));
    }

    // ---- References ----

    private void references(CommandSet set) {
        gate(set.add(new OfficeCommand("references.toc", REFS, "Table of contents", "Table of contents",
                FontImage.MATERIAL_TOC, a -> toc(true))), MarkupProfile.Feature.HEADINGS);
        set.add(new OfficeCommand("references.updateToc", REFS, "Table of contents", "Update table",
                FontImage.MATERIAL_UPDATE, a -> toc(false)).enabledWhen(this::hasToc, "There is no table of contents"));
        gate(set.add(new OfficeCommand("references.customToc", REFS, "Table of contents",
                "Custom table of contents", FontImage.MATERIAL_TOC, a -> customToc()).hide()),
                MarkupProfile.Feature.HEADINGS);
        set.add(new OfficeCommand("references.updateTocField", REFS, "Fields", "Update field",
                FontImage.MATERIAL_UPDATE, a -> toc(false)).hide()
                .enabledWhen(this::hasToc, "There is no table of contents"));
        set.add(new OfficeCommand("references.removeToc", REFS, "Table of contents", "Remove table of contents",
                (char) 0, a -> removeToc()).hide().enabledWhen(this::hasToc, "There is no table of contents"));
        set.add(new OfficeCommand("references.addText", REFS, "Table of contents", "Add text", (char) 0, a -> {
            String[] labels = {"Do not show in table of contents", "Level 1", "Level 2", "Level 3"};
            final String[] styles = {"Normal", "Heading1", "Heading2", "Heading3"};
            Runnable[] acts = new Runnable[styles.length];
            for (int i = 0; i < styles.length; i++) {
                final String s = styles[i];
                acts[i] = () -> view.formatParagraphs(p -> p.withStyle(s));
            }
            Ask.choose(a, "Add text", labels, -1, acts);
        }).hide());
        gate(set.add(new OfficeCommand("references.footnote", REFS, "Footnotes", "Insert footnote",
                FontImage.MATERIAL_SHORT_TEXT, a -> note(Note.FOOTNOTE, null))
                .arg("the note's text", v -> {
                    note(Note.FOOTNOTE, v);
                    return null;
                })), MarkupProfile.Feature.FOOTNOTES);
        gate(set.add(new OfficeCommand("references.endnote", REFS, "Footnotes", "Insert endnote",
                FontImage.MATERIAL_NOTES, a -> note(Note.ENDNOTE, null))
                .arg("the note's text", v -> {
                    note(Note.ENDNOTE, v);
                    return null;
                })), MarkupProfile.Feature.FOOTNOTES);
        set.add(new OfficeCommand("references.researcher", REFS, "Research", "Researcher",
                FontImage.MATERIAL_TRAVEL_EXPLORE, a -> {
                    String topic = Ask.value("Researcher", "A topic to look up", "");
                    if (topic != null && topic.trim().length() > 0) {
                        String why = research(topic.trim());
                        if (why != null) {
                            Ask.tell("Researcher", why);
                        }
                    }
                }).keywords("research lookup ai summary cite source")
                .arg("a topic to look up", v -> research(v.trim())));
        set.add(new OfficeCommand("references.nextFootnote", REFS, "Footnotes", "Next footnote",
                FontImage.MATERIAL_ARROW_DOWNWARD, a -> nextNote()));
        set.add(new OfficeCommand("references.updateFields", REFS, "Fields", "Update fields",
                FontImage.MATERIAL_REFRESH, a -> updateFields()));
    }

    private boolean hasToc() {
        for (Block b : doc().blocks) {
            if (b instanceof Paragraph && ((Paragraph) b).style.startsWith(TOC_STYLE)) {
                return true;
            }
        }
        return false;
    }

    /// Builds a table of contents from the headings, with the page each is on, at the caret or in
    /// place of the one already there.
    void toc(boolean insertNew) {
        toc(insertNew, null);
    }

    // the page each heading lands on, read from the layout on screen
    private static final class LayoutPages
            implements com.codename1.wordprocessing.TableOfContents.PageNumbers {
        private final com.codename1.wordprocessing.DocumentLayout layout;

        LayoutPages(com.codename1.wordprocessing.DocumentLayout layout) {
            this.layout = layout;
        }

        @Override
        public int pageOf(String id) {
            float[] r = layout == null ? null : layout.caretRect(new TextPosition(id, 0));
            return r == null ? 0 : (int) r[0] + 1;
        }
    }

    /// Inserts a table of contents field at the caret, or updates the tables already there.
    /// The table is a real `TOC` field: its switches decide the levels and the look, and Update
    /// regenerates its entries with the page each heading lands on.
    ///
    /// #### Parameters
    ///
    /// - `insertNew`: true to insert a new table when there is none
    ///
    /// - `instruction`: the field instruction for a new table, null for Word's default
    void toc(boolean insertNew, String instruction) {
        final com.codename1.wordprocessing.DocumentLayout layout = view.getLayout();
        com.codename1.wordprocessing.TableOfContents.PageNumbers pages = new LayoutPages(layout);
        Document d = doc();
        Document out;
        if (com.codename1.wordprocessing.TableOfContents.has(d)) {
            out = com.codename1.wordprocessing.TableOfContents.update(d, pages);
        } else {
            if (!insertNew) {
                return;
            }
            DocWalk.Place p = DocWalk.place(d, view.getCaret());
            int at = p == null || p.inTable() ? 0 : p.block;
            out = com.codename1.wordprocessing.TableOfContents.insert(d, at, instruction, pages);
        }
        if (out != d) {
            model().setDocument(out);
        }
    }

    /// Asks for the levels and options of a new table of contents and inserts it.
    void customToc() {
        String levels = Ask.value("Table of contents", "Heading levels, such as 1-3", "1-3");
        if (levels == null) {
            return;
        }
        int style = Ask.pick("Table of contents", "Page numbers", new String[] {
            "Right aligned with dot leaders", "After the entry", "None"});
        if (style < 0) {
            return;
        }
        StringBuilder ins = new StringBuilder("TOC \\o \"").append(levels.trim()).append("\" \\h \\z \\u");
        if (style == 1) {
            ins.append(" \\p \" \"");
        } else if (style == 2) {
            ins.append(" \\n");
        }
        toc(true, ins.toString());
    }

    private void removeToc() {
        DocumentModel m = model();
        for (int i = m.size() - 1; i >= 0; i--) {
            Block b = m.getBlock(i);
            if (b instanceof Paragraph && ((Paragraph) b).style.startsWith(TOC_STYLE)) {
                m.removeBlock(i);
            }
        }
    }

    /// Looks a topic up with the configured model and inserts its summary at the caret, its
    /// source as a footnote. Answers why not when no model is set up.
    private String research(String topic) {
        com.codename1.ai.LlmClient client = com.codenameone.office.ai.AiSettings.client();
        if (client == null) {
            return "No model is set up for the Researcher. Choose one under Tools, Assistant Settings.";
        }
        List<com.codename1.ai.ChatMessage> msgs = new ArrayList<com.codename1.ai.ChatMessage>();
        msgs.add(com.codename1.ai.ChatMessage.user("Summarize what is known about \"" + topic
                + "\" in one short paragraph. On a last line of its own write \"Source: \" and the"
                + " best reference for it (title and address)."));
        com.codename1.util.AsyncResource<com.codename1.ai.ChatResponse> r;
        try {
            r = client.chat(com.codename1.ai.ChatRequest.builder().messages(msgs).build());
        } catch (RuntimeException err) {
            return failure(err);
        }
        if (r == null) {
            return "The model gave no answer.";
        }
        r.ready(resp -> com.codename1.ui.CN.callSerially(
                () -> researched(topic, resp == null ? null : resp.getText())));
        r.except(err -> com.codename1.ui.CN.callSerially(() -> Ask.tell("Researcher", failure(err))));
        return null;
    }

    // what to tell the writer when the model fails; a failure without a message still says so
    static String failure(Throwable err) {
        String why = err == null ? null : err.getMessage();
        if (why == null || why.trim().length() == 0) {
            why = err == null ? "no reason given" : err.getClass().getName();
        }
        return "The model failed: " + why;
    }

    // splits the answer into the summary and its source, inserts both
    void researched(String topic, String answer) {
        String text = answer == null ? "" : answer.trim();
        String source = "Researcher: " + topic;
        int at = text.lastIndexOf("Source:");
        if (at >= 0) {
            String s = text.substring(at + 7).trim();
            if (s.length() > 0) {
                source = s;
            }
            text = text.substring(0, at).trim();
        }
        if (text.length() == 0) {
            Ask.tell("Researcher", "The model found nothing about " + topic + ".");
            return;
        }
        view.typeText(text);
        note(Note.FOOTNOTE, source);
    }

    private void note(String kind, String text) {
        String t = text;
        if (t == null) {
            t = Ask.value(Note.ENDNOTE.equals(kind) ? "Endnote" : "Footnote", "The note's text", "");
            if (t == null) {
                return;
            }
        }
        TextPosition c = view.getCaret();
        if (c == null) {
            return;
        }
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph(model().newId('p'), RichText.of(t, TextStyle.DEFAULT.withSize(10))));
        view.setCaret(model().insertObject(c, new Note(model().newId('n'), kind, null, blocks)));
    }

    private void nextNote() {
        List<Paragraph> all = DocWalk.paragraphs(doc());
        TextPosition c = view.getCaret();
        boolean passed = c == null;
        for (int pass = 0; pass < 2; pass++) {
            for (Paragraph p : all) {
                boolean here = c != null && p.id.equals(c.paragraphId);
                for (int i = 0; i < p.text.length(); i++) {
                    if ((passed || here && i > c.offset) && p.text.objectAt(i) instanceof Note) {
                        view.setCaret(new TextPosition(p.id, i + 1));
                        view.revealCaret();
                        return;
                    }
                }
                if (here) {
                    passed = true;
                }
            }
            passed = true;
        }
        Ask.tell("Footnotes", "The document has no notes.");
    }

    /// Refreshes the date, title and author fields; page fields always show the real number.
    void updateFields() {
        DocumentModel m = model();
        m.beginGroup();
        try {
            for (Paragraph p : DocWalk.paragraphs(doc())) {
                RichText t = p.text;
                boolean changed = false;
                for (int i = 0; i < t.length(); i++) {
                    if (t.objectAt(i) instanceof Field) {
                        Field f = (Field) t.objectAt(i);
                        String now = "=".equals(f.type()) ? tables.formulaValue(f, p) : fieldValue(f);
                        if (!f.locked && now != null && !now.equals(f.result)) {
                            t = t.withObject(i, f.withResult(now));
                            changed = true;
                        }
                    }
                }
                if (changed) {
                    m.replaceParagraph(p.withText(t));
                }
            }
        } finally {
            m.endGroup();
        }
        Bookmarks.update(m, view.getLayout());
        // a table of contents is a field too: Update fields regenerates it
        toc(false);
    }

    private String fieldValue(Field f) {
        String type = f.type();
        if ("DATE".equals(type) || "TIME".equals(type)) {
            return new com.codename1.l10n.SimpleDateFormat("DATE".equals(type) ? "d MMMM yyyy" : "HH:mm")
                    .format(new Date());
        }
        if ("TITLE".equals(type)) {
            return doc().title;
        }
        if ("AUTHOR".equals(type)) {
            return model().getAuthor();
        }
        return null;
    }

    // ---- Review ----

    private void review(CommandSet set) {
        set.add(new OfficeCommand("review.spelling", REVIEW, "Proofing", "Spelling", FontImage.MATERIAL_SPELLCHECK,
                a -> nextIssue()).keywords("grammar proofing"));
        set.add(new OfficeCommand("review.wordCount", REVIEW, "Proofing", "Word count",
                FontImage.MATERIAL_NUMBERS, a -> Ask.tell("Word count", wordCount())));
        gate(set.add(new OfficeCommand("review.deleteComment", REVIEW, "Comments", "Delete comment",
                FontImage.MATERIAL_DELETE_OUTLINE, a -> {
                    for (Comment c : view.getCommentsAtCaret()) {
                        model().removeComment(c.id);
                    }
                }).enabledWhen(() -> !view.getCommentsAtCaret().isEmpty(), "Put the caret in a comment")),
                MarkupProfile.Feature.COMMENTS);
        set.add(new OfficeCommand("review.previousComment", REVIEW, "Comments", "Previous comment",
                FontImage.MATERIAL_ARROW_UPWARD, a -> nextComment(false))
                .enabledWhen(() -> !doc().comments.isEmpty(), "There are no comments"));
        set.add(new OfficeCommand("review.nextComment", REVIEW, "Comments", "Next comment",
                FontImage.MATERIAL_ARROW_DOWNWARD, a -> nextComment(true))
                .enabledWhen(() -> !doc().comments.isEmpty(), "There are no comments"));
        set.add(new OfficeCommand("review.resolveComment", REVIEW, "Comments", "Resolve",
                FontImage.MATERIAL_CHECK_CIRCLE_OUTLINE, a -> {
                    for (Comment c : view.getCommentsAtCaret()) {
                        model().setCommentResolved(c.id, !c.resolved);
                    }
                }).enabledWhen(() -> !view.getCommentsAtCaret().isEmpty(), "Put the caret in a comment"));
        set.add(new OfficeCommand("review.comments", REVIEW, "Comments", "All comments",
                FontImage.MATERIAL_FORUM, a -> listComments()).keywords("show comments pane"));
        gate(set.add(new OfficeCommand("review.trackChanges", REVIEW, "Tracking", "Track changes",
                FontImage.MATERIAL_TRACK_CHANGES, a -> model().setTrackChanges(!doc().trackChanges))
                .on(() -> doc().trackChanges).wide()), MarkupProfile.Feature.TRACKED_CHANGES);
        set.add(new OfficeCommand("review.accept", REVIEW, "Changes", "Accept", FontImage.MATERIAL_DONE,
                a -> resolve(true)).enabledWhen(() -> revisionAtCaret() != null, "Put the caret in a change"));
        set.add(new OfficeCommand("review.reject", REVIEW, "Changes", "Reject", FontImage.MATERIAL_CLOSE,
                a -> resolve(false)).enabledWhen(() -> revisionAtCaret() != null, "Put the caret in a change"));
        set.add(new OfficeCommand("review.acceptAll", REVIEW, "Changes", "Accept all", FontImage.MATERIAL_DONE_ALL,
                a -> model().acceptRevisions(null)).enabledWhen(() -> !model().getRevisions().isEmpty(),
                "There are no changes"));
        set.add(new OfficeCommand("review.rejectAll", REVIEW, "Changes", "Reject all", FontImage.MATERIAL_CLEAR_ALL,
                a -> model().rejectRevisions(null)).enabledWhen(() -> !model().getRevisions().isEmpty(),
                "There are no changes"));
        set.add(new OfficeCommand("review.previousChange", REVIEW, "Changes", "Previous change",
                FontImage.MATERIAL_KEYBOARD_ARROW_UP, a -> nextChange(false)));
        set.add(new OfficeCommand("review.nextChange", REVIEW, "Changes", "Next change",
                FontImage.MATERIAL_KEYBOARD_ARROW_DOWN, a -> nextChange(true)));
    }

    String wordCount() {
        int chars = 0;
        int noSpaces = 0;
        int paragraphs = 0;
        for (Paragraph p : DocWalk.paragraphs(doc())) {
            String t = p.text.plainText();
            if (t.trim().length() > 0) {
                paragraphs++;
            }
            for (int i = 0; i < t.length(); i++) {
                char ch = t.charAt(i);
                chars++;
                if (ch > ' ' && ch != '\u00a0') {
                    noSpaces++;
                }
            }
        }
        // tables, text boxes and shapes too, as the status bar counts them
        int words = DocFormat.words(doc().blocks);
        int pages = view.getLayout() == null ? 1 : Math.max(1, view.getLayout().getPageCount());
        return "Pages: " + pages + "\nWords: " + words + "\nCharacters (no spaces): " + noSpaces
                + "\nCharacters (with spaces): " + chars + "\nParagraphs: " + paragraphs;
    }

    private void nextIssue() {
        if (view.getProofreader() == null) {
            Ask.tell("Spelling", "Spelling is not available on this device.");
            return;
        }
        List<Paragraph> all = DocWalk.paragraphs(doc());
        TextPosition c = view.getCaret();
        boolean passed = c == null;
        for (int pass = 0; pass < 2; pass++) {
            for (Paragraph p : all) {
                boolean here = c != null && p.id.equals(c.paragraphId);
                int from = here && !passed ? c.offset + 1 : 0;
                if (passed || here) {
                    for (int i = from; i < p.text.length(); i++) {
                        com.codename1.spellcheck.ProofIssue issue = view.proofIssueAt(new TextPosition(p.id, i), 0);
                        if (issue != null) {
                            view.setSelection(new TextPosition(p.id, issue.start),
                                    new TextPosition(p.id, issue.end));
                            view.revealCaret();
                            return;
                        }
                    }
                }
                if (here) {
                    passed = true;
                }
            }
            passed = true;
        }
        Ask.tell("Spelling", "No spelling issues found.");
    }

    private void nextComment(boolean forward) {
        List<Comment> cs = doc().comments;
        if (cs.isEmpty()) {
            return;
        }
        List<Paragraph> all = DocWalk.paragraphs(doc());
        TextPosition c = view.getCaret();
        int caretKey = c == null ? -1 : key(all, c.paragraphId, c.offset);
        Comment best = null;
        int bestKey = 0;
        for (Comment x : cs) {
            int k = key(all, x.startId, x.start);
            boolean after = forward ? k > caretKey : k < caretKey;
            if (after && (best == null || (forward ? k < bestKey : k > bestKey))) {
                best = x;
                bestKey = k;
            }
        }
        if (best == null) {
            best = forward ? cs.get(0) : cs.get(cs.size() - 1);
        }
        view.setSelection(new TextPosition(best.startId, best.start), new TextPosition(best.endId, best.end));
        view.revealCaret();
    }

    private static int key(List<Paragraph> all, String id, int offset) {
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id.equals(id)) {
                return i * 100000 + offset;
            }
        }
        return -1;
    }

    private void listComments() {
        List<Comment> cs = doc().comments;
        if (cs.isEmpty()) {
            Ask.tell("Comments", "There are no comments.");
            return;
        }
        String[] labels = new String[cs.size()];
        Runnable[] acts = new Runnable[cs.size()];
        for (int i = 0; i < cs.size(); i++) {
            final Comment c = cs.get(i);
            labels[i] = (c.resolved ? "Resolved: " : "") + c.author + ": " + c.text;
            acts[i] = () -> {
                view.setSelection(new TextPosition(c.startId, c.start), new TextPosition(c.endId, c.end));
                view.revealCaret();
            };
        }
        Ask.choose(null, "Comments", labels, -1, acts);
    }

    private Revision revisionAtCaret() {
        TextPosition c = view.getCaret();
        Paragraph p = view.getParagraphAtCaret();
        if (c == null || p == null || p.text.length() == 0) {
            return null;
        }
        Revision r = p.text.styleAt(Math.max(0, Math.min(p.text.length() - 1, c.offset))).revision;
        if (r == null && c.offset > 0) {
            r = p.text.styleAt(c.offset - 1).revision;
        }
        return r;
    }

    private void resolve(boolean accept) {
        Revision r = revisionAtCaret();
        if (r == null) {
            return;
        }
        if (accept) {
            model().acceptRevisions(r.id);
        } else {
            model().rejectRevisions(r.id);
        }
        nextChange(true);
    }

    private void nextChange(boolean forward) {
        List<Paragraph> all = DocWalk.paragraphs(doc());
        TextPosition c = view.getCaret();
        int caretKey = c == null ? -1 : key(all, c.paragraphId, c.offset);
        int bestKey = -1;
        TextPosition[] best = null;
        for (int pi = 0; pi < all.size(); pi++) {
            Paragraph p = all.get(pi);
            int i = 0;
            while (i < p.text.length()) {
                Revision r = p.text.styleAt(i).revision;
                if (r == null) {
                    i++;
                    continue;
                }
                int e = i;
                while (e < p.text.length() && p.text.styleAt(e).revision == r) { //NOPMD CompareObjectsWithEquals - one revision object marks one change
                    e++;
                }
                int k = pi * 100000 + i;
                boolean ok = forward ? k > caretKey : k + (e - i) < caretKey;
                if (ok && (best == null || (forward ? k < bestKey : k > bestKey))) {
                    best = new TextPosition[] {new TextPosition(p.id, i), new TextPosition(p.id, e)};
                    bestKey = k;
                }
                i = e;
            }
        }
        if (best == null) {
            Ask.tell("Changes", forward ? "There are no more changes after the caret."
                    : "There are no changes before the caret.");
            return;
        }
        view.setSelection(best[0], best[1]);
        view.revealCaret();
    }

    // ---- View ----

    private void viewTab(CommandSet set) {
        set.add(new OfficeCommand("view.zoomIn", VIEW, "Zoom", "Zoom in", FontImage.MATERIAL_ZOOM_IN,
                a -> zoom(view.getZoom() * 1.25f)));
        set.add(new OfficeCommand("view.zoomOut", VIEW, "Zoom", "Zoom out", FontImage.MATERIAL_ZOOM_OUT,
                a -> zoom(view.getZoom() / 1.25f)));
        set.add(new OfficeCommand("view.zoom100", VIEW, "Zoom", "100%", (char) 0, a -> zoom(1))
                .on(() -> !view.isFitWidth() && Math.abs(view.getZoom() - 1) < 0.01f));
        set.add(new OfficeCommand("view.pageWidth", VIEW, "Zoom", "Page width", FontImage.MATERIAL_FIT_SCREEN,
                a -> view.setFitWidth(true)).on(view::isFitWidth));
        set.add(new OfficeCommand("view.zoom", VIEW, "Zoom", "Zoom", (char) 0, a -> {
            final float[] z = {0.5f, 0.75f, 1, 1.25f, 1.5f, 2};
            String[] labels = {"50%", "75%", "100%", "125%", "150%", "200%"};
            Runnable[] acts = new Runnable[z.length];
            for (int i = 0; i < z.length; i++) {
                final float v = z[i];
                acts[i] = () -> zoom(v);
            }
            Ask.choose(a, "Zoom", labels, -1, acts);
        }).hide().arg("a percentage", v -> {
            float f = Ask.number(v, -1);
            if (f < 10 || f > 500) {
                return "Not a zoom: " + v;
            }
            zoom(f / 100);
            return null;
        }));
        set.add(new OfficeCommand("view.navigationPane", VIEW, "Show", "Navigation", FontImage.MATERIAL_LIST,
                a -> navigate()).keywords("headings outline go to"));
        set.add(new OfficeCommand("edit.goto", VIEW, "Show", "Go to page", (char) 0, a -> {
            String v = Ask.value("Go to page", "Page number", "1");
            tellError("Go to page", gotoArg(v));
        }).hide().arg("a page number", this::gotoArg));
        set.add(new OfficeCommand("view.readMode", VIEW, "Views", "Read mode", FontImage.MATERIAL_CHROME_READER_MODE,
                a -> view.setEditable(!view.isEditable())).on(() -> !view.isEditable()));
        set.add(new OfficeCommand("view.printLayout", VIEW, "Views", "Print layout", FontImage.MATERIAL_DESCRIPTION,
                a -> {
                    view.setDraft(false);
                    view.setReflow(false);
                    view.setEditable(true);
                }).on(() -> !view.isReflow() && view.isEditable()));
        set.add(new OfficeCommand("view.webLayout", VIEW, "Views", "Web layout", FontImage.MATERIAL_WEB,
                a -> {
                    view.setDraft(false);
                    view.setReflow(true);
                    view.setEditable(true);
                }).on(() -> view.isReflow() && !view.isDraft()));
        // continuous text with no page boundaries, no headers or footers, pictures in line
        set.add(new OfficeCommand("view.draft", VIEW, "Views", "Draft", FontImage.MATERIAL_SUBJECT,
                a -> {
                    view.setDraft(true);
                    view.setEditable(true);
                }).on(view::isDraft).keywords("normal continuous"));
        view.setNumerals(numerals(com.codename1.io.Preferences.get(NUMERALS, "arabic")));
        set.add(new OfficeCommand("view.numeral", VIEW, "Views", "Numerals", (char) 0, a -> {
            String[] labels = {"Arabic (0123)", "Hindi", "Context"};
            final String[] keys = {"arabic", "hindi", "context"};
            Runnable[] acts = new Runnable[3];
            for (int i = 0; i < 3; i++) {
                final String k = keys[i];
                acts[i] = () -> setNumerals(k);
            }
            Ask.choose(a, "Numerals", labels, view.getNumerals(), acts);
        }).hide().keywords("digits hindi arabic numeral shape")
                .arg("arabic, hindi or context", v -> {
                    if (numerals(v) < 0) {
                        return "Numerals are arabic, hindi or context";
                    }
                    setNumerals(v);
                    return null;
                }));
        set.add(new OfficeCommand("view.onePage", VIEW, "Zoom", "One page", FontImage.MATERIAL_CROP_PORTRAIT,
                a -> onePage()).keywords("whole page fit"));
    }

    // the kept digit shape, an application setting as in the reference word processor
    private static final String NUMERALS = "office.numerals";

    // the digit shape a name stands for, or -1
    static int numerals(String name) {
        String n = name == null ? "" : name.trim();
        if ("arabic".equalsIgnoreCase(n)) {
            return com.codename1.wordprocessing.LayoutPainter.NUMERALS_ARABIC;
        }
        if ("hindi".equalsIgnoreCase(n)) {
            return com.codename1.wordprocessing.LayoutPainter.NUMERALS_HINDI;
        }
        if ("context".equalsIgnoreCase(n)) {
            return com.codename1.wordprocessing.LayoutPainter.NUMERALS_CONTEXT;
        }
        return -1;
    }

    private void setNumerals(String name) {
        com.codename1.io.Preferences.set(NUMERALS, name.trim());
        view.setNumerals(numerals(name));
    }

    /// Zooms so one whole page fits the view's height (and its width).
    private void onePage() {
        view.setReflow(false);
        PageSpec p = doc().page;
        float natural = com.codename1.ui.Display.getInstance().convertToPixels(254f) / 720f;
        int h = view.getHeight();
        int w = view.getWidth();
        if (h <= 0 || w <= 0 || p.height <= 0 || p.width <= 0) {
            zoom(1);
            return;
        }
        // the margin leaves the desk's gap visible around the page
        float margin = com.codename1.ui.Display.getInstance().convertToPixels(4);
        float z = Math.min((h - 2 * margin) / (p.height * natural), (w - 2 * margin) / (p.width * natural));
        zoom(z);
    }

    private void zoom(float z) {
        view.setFitWidth(false);
        view.setZoom(Math.max(0.25f, Math.min(4, z)));
    }

    private void navigate() {
        final List<Paragraph> heads = new ArrayList<Paragraph>();
        for (Paragraph p : DocWalk.paragraphs(doc())) {
            if (p.headingLevel() > 0 && !p.style.startsWith(TOC_STYLE)) {
                heads.add(p);
            }
        }
        if (heads.isEmpty()) {
            Ask.tell("Navigation", "Give some paragraphs a heading style to see them here.");
            return;
        }
        String[] labels = new String[heads.size()];
        Runnable[] acts = new Runnable[heads.size()];
        for (int i = 0; i < heads.size(); i++) {
            final Paragraph p = heads.get(i);
            StringBuilder sb = new StringBuilder();
            for (int k = 1; k < p.headingLevel(); k++) {
                sb.append("    ");
            }
            labels[i] = sb.append(p.text.plainText()).toString();
            acts[i] = () -> {
                view.setCaret(new TextPosition(p.id, 0));
                view.revealCaret();
            };
        }
        Ask.choose(null, "Navigation", labels, -1, acts);
    }

    private String gotoArg(String v) {
        if (v == null) {
            return null;
        }
        int page = (int) Ask.number(v, -1) - 1;
        com.codename1.wordprocessing.DocumentLayout l = view.getLayout();
        if (l == null || page < 0 || page >= l.getPageCount()) {
            return "No page " + v;
        }
        for (com.codename1.wordprocessing.LayoutItem it : l.getPage(page).getItems()) {
            if (it.paragraphId != null) {
                view.setCaret(new TextPosition(it.paragraphId, Math.max(0, it.start)));
                view.revealCaret();
                return null;
            }
        }
        return null;
    }

    // ---- Table ----

    private void tableTab(CommandSet set) {
        set.contextual(TABLE, () -> DocWalk.table(doc(), view.getCaret()) != null);
        set.add(new OfficeCommand("table.insertRowAbove", TABLE, "Rows and columns", "Insert above",
                FontImage.MATERIAL_ADD, a -> tableEdit(0)));
        set.add(new OfficeCommand("table.insertRowBelow", TABLE, "Rows and columns", "Insert below",
                FontImage.MATERIAL_ADD, a -> tableEdit(1)).wide());
        set.add(new OfficeCommand("table.insertColumnLeft", TABLE, "Rows and columns", "Insert left",
                FontImage.MATERIAL_ADD, a -> tableEdit(2)).wide());
        set.add(new OfficeCommand("table.insertColumnRight", TABLE, "Rows and columns", "Insert right",
                FontImage.MATERIAL_ADD, a -> tableEdit(3)).wide());
        set.add(new OfficeCommand("table.deleteRow", TABLE, "Rows and columns", "Delete row",
                FontImage.MATERIAL_DELETE_SWEEP, a -> tableEdit(4)));
        set.add(new OfficeCommand("table.deleteColumn", TABLE, "Rows and columns", "Delete column",
                FontImage.MATERIAL_VIEW_WEEK, a -> tableEdit(5)));
        set.add(new OfficeCommand("table.deleteTable", TABLE, "Rows and columns", "Delete table",
                FontImage.MATERIAL_DELETE_FOREVER, a -> tableEdit(6)));
        gate(set.add(new OfficeCommand("table.merge", TABLE, "Merge", "Merge cells", FontImage.MATERIAL_CALL_MERGE,
                a -> merge()).enabledWhen(this::selectionInOneTable, "Select cells of one table")),
                MarkupProfile.Feature.MERGED_CELLS);
        gate(set.add(new OfficeCommand("table.split", TABLE, "Merge", "Split cells", FontImage.MATERIAL_CALL_SPLIT,
                a -> unmerge())), MarkupProfile.Feature.MERGED_CELLS);
        gate(set.add(new OfficeCommand("table.repeatHeader", TABLE, "Data", "Header row",
                FontImage.MATERIAL_TABLE_ROWS, a -> {
                    Table t = DocWalk.table(doc(), view.getCaret());
                    replaceTable(t.withHeaderRows(t.headerRows > 0 ? 0 : 1));
                }).on(() -> {
                    Table t = DocWalk.table(doc(), view.getCaret());
                    return t != null && t.headerRows > 0;
                })), MarkupProfile.Feature.TABLE_HEADERS);
        set.add(new OfficeCommand("table.sort", TABLE, "Data", "Sort", FontImage.MATERIAL_SORT, a -> {
            String[] labels = {"By this column, A to Z", "By this column, Z to A"};
            Runnable[] acts = {() -> sortTable(true), () -> sortTable(false)};
            Ask.choose(a, "Sort table", labels, -1, acts);
        }));
        set.add(new OfficeCommand("table.toText", TABLE, "Data", "Convert to text", FontImage.MATERIAL_SUBJECT,
                a -> tableToText()));
        set.add(new OfficeCommand("table.distributeColumns", TABLE, "Cell size", "Distribute columns",
                FontImage.MATERIAL_VIEW_COLUMN, a -> {
                    Table t = DocWalk.table(doc(), view.getCaret());
                    float[] w = new float[t.columns()];
                    for (int i = 0; i < w.length; i++) {
                        w[i] = doc().page.contentWidth() / w.length;
                    }
                    replaceTable(t.withColumnWidths(w));
                }));
        int before = set.all().size();
        tables.register(set);
        List<OfficeCommand> all = set.all();
        for (int i = before; i < all.size(); i++) {
            // the formatting is kept by Word, OpenDocument and the native format; a format that
            // cannot keep column widths cannot keep any of it
            gate(all.get(i), MarkupProfile.Feature.COLUMN_WIDTHS);
        }
        requireTable(set);
    }

    /// Every Table command needs the caret in a table: the tab hides outside one, but Tell me, the
    /// menus and agents can still reach the commands.
    private void requireTable(CommandSet set) {
        for (OfficeCommand c : set.all()) {
            if (TABLE.equals(c.getTab()) && !"table.merge".equals(c.getId())) {
                c.enabledWhen(() -> currentTable() != null, "Put the caret in a table");
            }
        }
    }

    private Table currentTable() {
        return DocWalk.table(doc(), view.getCaret());
    }

    private void replaceTable(Table t) {
        DocWalk.Place p = DocWalk.place(doc(), view.getCaret());
        if (p != null && p.inTable()) {
            model().setBlock(p.block, t);
        }
    }

    private void tableEdit(int op) {
        DocWalk.Place p = DocWalk.place(doc(), view.getCaret());
        if (p == null || !p.inTable()) {
            return;
        }
        Table t = (Table) doc().blocks.get(p.block);
        DocumentModel m = model();
        switch (op) {
            case 0:
                m.setBlock(p.block, fill(t.insertRow(p.row)));
                break;
            case 1:
                m.setBlock(p.block, fill(t.insertRow(p.row + 1)));
                break;
            case 2:
                m.setBlock(p.block, fill(t.insertColumn(p.column)));
                break;
            case 3:
                m.setBlock(p.block, fill(t.insertColumn(p.column + 1)));
                break;
            case 4:
                if (t.rows() <= 1) {
                    removeTable(p.block);
                } else {
                    m.setBlock(p.block, t.deleteRow(p.row));
                    caretInto(p.block, Math.min(p.row, t.rows() - 2), p.column);
                }
                break;
            case 5:
                if (t.columns() <= 1) {
                    removeTable(p.block);
                } else {
                    m.setBlock(p.block, t.deleteColumn(p.column));
                    caretInto(p.block, p.row, Math.min(p.column, t.columns() - 2));
                }
                break;
            default:
                removeTable(p.block);
                break;
        }
    }

    /// New rows and columns come with an empty paragraph in each cell, so the caret can go there.
    private Table fill(Table t) {
        Table out = t;
        for (int r = 0; r < t.rows(); r++) {
            for (int c = 0; c < t.columns(); c++) {
                if (!t.covered(r, c) && t.cell(r, c).isEmpty()) {
                    List<Block> cell = new ArrayList<Block>();
                    cell.add(new Paragraph(model().newId('p'), RichText.of("")));
                    out = out.withCell(r, c, cell);
                }
            }
        }
        return out;
    }

    private void caretInto(int block, int row, int column) {
        Block b = doc().blocks.get(block);
        if (b instanceof Table) {
            List<Paragraph> in = new ArrayList<Paragraph>();
            DocWalk.collect(((Table) b).cell(row, column), in);
            if (!in.isEmpty()) {
                view.setCaret(new TextPosition(in.get(0).id, 0));
            }
        }
    }

    private void removeTable(int block) {
        DocumentModel m = model();
        m.beginGroup();
        try {
            m.removeBlock(block);
            if (m.size() == 0 || !(m.getBlock(Math.min(block, m.size() - 1)) instanceof Paragraph)) {
                m.insertBlock(Math.min(block, m.size()), new Paragraph(m.newId('p'), RichText.of("")));
            }
            Block next = m.getBlock(Math.min(block, m.size() - 1));
            if (next instanceof Paragraph) {
                view.setCaret(new TextPosition(((Paragraph) next).id, 0));
            }
        } finally {
            m.endGroup();
        }
    }

    private boolean selectionInOneTable() {
        TextPosition[] sel = view.getSelection();
        if (sel == null) {
            return false;
        }
        DocWalk.Place a = DocWalk.place(doc(), sel[0]);
        DocWalk.Place b = DocWalk.place(doc(), sel[1]);
        return a != null && b != null && a.inTable() && b.inTable() && a.block == b.block
                && (a.row != b.row || a.column != b.column);
    }

    private void merge() {
        TextPosition[] sel = view.getSelection();
        DocWalk.Place a = DocWalk.place(doc(), sel[0]);
        DocWalk.Place b = DocWalk.place(doc(), sel[1]);
        Table t = (Table) doc().blocks.get(a.block);
        int r0 = Math.min(a.row, b.row);
        int c0 = Math.min(a.column, b.column);
        int r1 = Math.max(a.row, b.row);
        int c1 = Math.max(a.column, b.column);
        List<Table.Merge> merges = new ArrayList<Table.Merge>();
        for (Table.Merge m : t.merges) {
            boolean overlaps = m.row <= r1 && m.row + m.rows - 1 >= r0 && m.column <= c1 && m.column + m.columns - 1 >= c0;
            if (!overlaps) {
                merges.add(m);
            }
        }
        merges.add(new Table.Merge(r0, c0, r1 - r0 + 1, c1 - c0 + 1));
        List<Block> joined = new ArrayList<Block>();
        for (int r = r0; r <= r1; r++) {
            for (int c = c0; c <= c1; c++) {
                for (Block x : t.cell(r, c)) {
                    if (!(x instanceof Paragraph) || ((Paragraph) x).text.length() > 0 || joined.isEmpty()) {
                        joined.add(x);
                    }
                }
            }
        }
        Table out = t.withCell(r0, c0, joined).withMerges(merges);
        model().setBlock(a.block, out);
        caretInto(a.block, r0, c0);
    }

    private void unmerge() {
        Table t = currentTable();
        DocWalk.Place p = DocWalk.place(doc(), view.getCaret());
        List<Table.Merge> merges = new ArrayList<Table.Merge>();
        boolean found = false;
        for (Table.Merge m : t.merges) {
            if (m.contains(p.row, p.column)) {
                found = true;
            } else {
                merges.add(m);
            }
        }
        if (found) {
            replaceTable(fill(t.withMerges(merges)));
        }
    }

    private void sortTable(final boolean ascending) {
        DocWalk.Place p = DocWalk.place(doc(), view.getCaret());
        Table t = currentTable();
        final int col = p.column;
        int first = t.headerRows;
        List<Integer> order = new ArrayList<Integer>();
        for (int r = first; r < t.rows(); r++) {
            order.add(r);
        }
        for (int i = 1; i < order.size(); i++) {
            int x = order.get(i);
            int j = i - 1;
            while (j >= 0 && cmp(t.cellText(order.get(j), col), t.cellText(x, col), ascending) > 0) {
                order.set(j + 1, order.get(j));
                j--;
            }
            order.set(j + 1, x);
        }
        Table out = t;
        for (int i = 0; i < order.size(); i++) {
            for (int c = 0; c < t.columns(); c++) {
                out = out.withCell(first + i, c, t.cell(order.get(i), c));
            }
        }
        replaceTable(out);
    }

    static int cmp(String a, String b, boolean ascending) {
        double x = num(a);
        double y = num(b);
        int r;
        if (!Double.isNaN(x) && !Double.isNaN(y)) {
            r = Double.compare(x, y);
        } else {
            r = 0;
            for (int i = 0; i < Math.min(a.length(), b.length()) && r == 0; i++) {
                r = Character.toLowerCase(a.charAt(i)) - Character.toLowerCase(b.charAt(i));
            }
            if (r == 0) {
                r = a.length() - b.length();
            }
        }
        return ascending ? r : -r;
    }

    static double parseNumber(String s) {
        return num(s);
    }

    private static double num(String s) {
        String t = s.trim();
        if (t.length() == 0) {
            return Double.NaN;
        }
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (!(c >= '0' && c <= '9' || c == '.' || c == '-' && i == 0)) {
                return Double.NaN;
            }
        }
        try {
            return Double.parseDouble(t);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private void tableToText() {
        DocWalk.Place p = DocWalk.place(doc(), view.getCaret());
        Table t = currentTable();
        DocumentModel m = model();
        m.beginGroup();
        try {
            m.removeBlock(p.block);
            String firstId = null;
            for (int r = t.rows() - 1; r >= 0; r--) {
                StringBuilder sb = new StringBuilder();
                for (int c = 0; c < t.columns(); c++) {
                    if (c > 0) {
                        sb.append('\t');
                    }
                    sb.append(t.cellText(r, c));
                }
                Paragraph para = new Paragraph(m.newId('p'), RichText.of(sb.toString()));
                m.insertBlock(p.block, para);
                firstId = para.id;
            }
            if (firstId != null) {
                view.setCaret(new TextPosition(firstId, 0));
            }
        } finally {
            m.endGroup();
        }
    }

    /// The named page sizes, portrait, in points; [#PAGE_SIZE_NAMES] names them.
    static final float[][] PAGE_SIZES = {{612, 792}, {595.28f, 841.89f}, {612, 1008}, {419.53f, 595.28f},
        {498.9f, 708.66f}};

    /// The names of [#PAGE_SIZES], as the size command and the inspector offer them.
    static final String[] PAGE_SIZE_NAMES = {"Letter", "A4", "Legal", "A5", "B5"};

    /// Which named size a page is, in either orientation, or -1 for a custom one.
    static int pageSizeIndex(float w, float h) {
        float lo = Math.min(w, h);
        float hi = Math.max(w, h);
        for (int i = 0; i < PAGE_SIZES.length; i++) {
            if (Math.abs(PAGE_SIZES[i][0] - lo) < 1 && Math.abs(PAGE_SIZES[i][1] - hi) < 1) {
                return i;
            }
        }
        return -1;
    }

    // a size name, or "width x height" with an optional in or mm after each number; the page
    // keeps its orientation for a named size
    private String sizeArg(String v) {
        String t = v == null ? "" : v.trim();
        for (int i = 0; i < PAGE_SIZE_NAMES.length; i++) {
            if (PAGE_SIZE_NAMES[i].equalsIgnoreCase(t)) {
                float[] s = PAGE_SIZES[i];
                if (doc().page.width > doc().page.height) {
                    size(s[1], s[0]);
                } else {
                    size(s[0], s[1]);
                }
                return null;
            }
        }
        int x = t.indexOf('x');
        if (x < 0) {
            x = t.indexOf('X');
        }
        if (x <= 0) {
            return "Not a page size: " + v;
        }
        float w = points(t.substring(0, x));
        float h = points(t.substring(x + 1));
        if (!(w >= 72 && w <= 4000 && h >= 72 && h <= 4000)) {
            return "Not a page size: " + v;
        }
        size(w, h);
        return null;
    }

    private static float points(String s) {
        String t = s.trim();
        float scale = 1;
        if (t.endsWith("in")) {
            scale = 72;
            t = t.substring(0, t.length() - 2);
        } else if (t.endsWith("mm")) {
            scale = 72f / 25.4f;
            t = t.substring(0, t.length() - 2);
        } else if (t.endsWith("pt")) {
            t = t.substring(0, t.length() - 2);
        }
        return Ask.number(t.trim(), Float.NaN) * scale;
    }
}
